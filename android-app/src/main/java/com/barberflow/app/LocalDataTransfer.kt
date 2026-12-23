package com.barberflow.app

import android.content.Context
import android.database.Cursor
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import android.util.MalformedJsonException
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.barberflow.app.adega.data.CategoryEntity
import com.barberflow.app.adega.data.ErasedClientEntity
import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.adega.data.OrderEventEntity
import com.barberflow.app.adega.data.OrderItemEntity
import com.barberflow.app.adega.data.ProductEntity
import com.barberflow.app.adega.data.ProductVariantEntity
import com.barberflow.app.adega.data.StoreHoursEntity
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.data.reapplyErasure
import com.barberflow.app.adega.data.toDomain
import com.barberflow.app.adega.data.toEntity
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.PAUSE_AUTO_RESUME_MS
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Reader
import java.io.StringReader
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class BackupValidationError(val userMessage: String) {
    FILE_TOO_LARGE("Arquivo grande demais para restaurar (limite de 25 MB)."),
    TOO_MANY_RECORDS("Esta cópia passa do limite de 60 mil registros e não pode ser restaurada nesta versão."),
    NOT_RANGO_EM_DIA("Arquivo não é uma cópia do Rango em Dia."),
    NEWER_APP_VERSION("Esta cópia foi feita numa versão mais nova do app."),
    OLDER_UNSUPPORTED_VERSION("Esta cópia é de uma versão antiga demais e não pode ser restaurada."),
    CORRUPTED_DATA("Arquivo de cópia inválido ou corrompido. Nada foi alterado."),
    OUT_OF_MEMORY("Faltou memória no celular para restaurar esta cópia. Feche outros apps e tente novamente. Nada foi alterado."),
}

class BackupValidationException(
    val error: BackupValidationError,
    detail: String = error.userMessage,
    cause: Throwable? = null,
) : IllegalArgumentException(detail, cause) {
    val userMessage: String get() = error.userMessage
}

class LocalDataTransfer(
    private val db: AppDatabase,
    private val now: () -> Long = { Instant.now().toEpochMilli() },
    @Suppress("UNUSED_PARAMETER")
    private val context: Context? = null,
) {
    companion object {
        const val BACKUP_FORMAT_VERSION = 1
        const val MAX_RESTORE_BYTES = 25 * 1024 * 1024
        const val MAX_RESTORE_RECORDS = 60_000
        private const val APPLICATION_NAME = "Rango em Dia"
        private const val MIN_SUPPORTED_SCHEMA_VERSION = BACKUP_FORMAT_VERSION.toLong()
        private const val MAX_SUPPORTED_SCHEMA_VERSION = BACKUP_FORMAT_VERSION.toLong()
        // Banco das versões de teste (Fases 0–4, herdado do Barber Flow): número maior, cópia MAIS ANTIGA que o v1.
        // Rever antes de o banco novo da adega chegar à versão 13.
        private val LEGACY_TEST_SCHEMA_VERSIONS = 13L..14L
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private val WA_CONVERSATION_ID = Regex("wa:[0-9a-f]{64}")

        private val EXPORT_TABLES = listOf(
            "clients",
            "erased_clients",
            "categories",
            "products",
            "product_variants",
            "neighborhoods",
            "store_settings",
            "store_hours",
            "restaurante",
            "orders",
            "order_items",
            "order_events",
            "messaging_bindings",
            "bot_settings",
            "conversation_preferences",
        )
        private val REQUIRED_TABLES = setOf(
            "clients",
            "categories",
            "products",
            "product_variants",
            "neighborhoods",
            "store_hours",
            "orders",
            "order_items",
            "order_events",
        )
        private val ALLOWED_TABLES = EXPORT_TABLES.toSet()

        // Os dois motivos que levam a sessão a HANDOFF (`humanHandoff` e `loopBreaker`): o robô só se cala por causa da sessão.
        private val HANDOFF_ATTENTION_REASONS = setOf(AttentionReason.HUMAN.name, AttentionReason.LOOP.name)

        // Ordem de exclusão na restauração respeitando FKs (filhas antes de mães).
        private val RESTORE_REQUIRED_WIPE_TABLES = listOf(
            "conversation_menus",
            "conversation_sessions",
            "outbox",
            "inbound_events",
            "order_events",
            "order_items",
            "orders",
            "product_variants",
            "products",
            "categories",
            "store_hours",
            "store_settings",
            "restaurante",
            "neighborhoods",
            "messaging_bindings",
            "conversation_preferences",
            "clients",
            "erased_clients",
            "bot_settings",
        )

        /** Lê o arquivo de cópia respeitando o teto de 25 MB antes de qualquer alteração local. */
        fun readBackupStream(input: InputStream): String = try {
            input.use { stream ->
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count == -1) break
                    if (bytes.size() + count > MAX_RESTORE_BYTES) {
                        throw BackupValidationException(BackupValidationError.FILE_TOO_LARGE)
                    }
                    bytes.write(buffer, 0, count)
                }
                bytes.toString("UTF-8")
            }
        } catch (oom: OutOfMemoryError) {
            throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
        }
    }

    /** Size/record eligibility for streaming export; restore still validates row contents before changing any data. */
    data class ExportSummary(
        val byteCount: Long,
        val restorableRecordCount: Long,
        val supportsRestore: Boolean,
    )

    /** Size/record eligibility only; restore still validates row contents before changing any data. */
    data class ExportReport(val json: String, val supportsRestore: Boolean)

    class ValidatedBackup internal constructor(
        internal val clients: List<ClientEntity>,
        internal val erasedClients: List<ErasedClientEntity>,
        internal val categories: List<CategoryEntity>,
        internal val products: List<ProductEntity>,
        internal val variants: List<ProductVariantEntity>,
        internal val neighborhoods: List<NeighborhoodEntity>,
        internal val storeSettings: StoreSettingsEntity,
        internal val storeHours: List<StoreHoursEntity>,
        internal val restaurante: RestauranteEntity?,
        internal val orders: List<OrderEntity>,
        internal val orderItems: List<OrderItemEntity>,
        internal val orderEvents: List<OrderEventEntity>,
        internal val bindings: List<MessagingBindingEntity>,
        internal val restoredPreferences: ConversationPreferencesEntity?,
        internal val botSettings: BotSettingsEntity,
    )

    private data class RawBinding(
        val conversationId: String,
        val displayLabel: String,
        val clientId: String?,
        val wasPaused: Boolean,
        val blocked: Boolean,
        val lastSeenAt: Long,
        val detectedPhone: String? = null,
        val attentionReason: String? = null,
        val attentionAt: Long? = null,
        /** null = cópia anterior à pausa de 1 hora (sem o campo); 0 = pausa que só sai com "Devolver"; > 0 = pausa de 1 hora. */
        val pausedAt: Long? = null,
    )

    private class ParsedTables(
        val clients: List<ClientEntity>,
        val clientIds: Set<String>,
        val erasedClients: List<ErasedClientEntity>,
        val categories: List<CategoryEntity>,
        val categoryIds: Set<String>,
        val products: List<ProductEntity>,
        val productIds: Set<String>,
        val variants: List<ProductVariantEntity>,
        val neighborhoods: List<NeighborhoodEntity>,
        val neighborhoodIds: Set<String>,
        val storeSettings: StoreSettingsEntity?,
        val storeHours: List<StoreHoursEntity>,
        val restaurante: RestauranteEntity?,
        val orders: List<OrderEntity>,
        val orderIds: Set<String>,
        val orderItems: List<OrderItemEntity>,
        val orderEvents: List<OrderEventEntity>,
        val rawBindings: List<RawBinding>,
        val restoredPreferences: ConversationPreferencesEntity?,
        val botSettings: BotSettingsEntity?,
    )

    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var byteCount: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            byteCount += 1L
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            byteCount += len.toLong()
        }

        override fun flush() {
            delegate.flush()
        }

        override fun close() {
            delegate.close()
        }
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private val maxBytes: Int,
    ) : InputStream() {
        private var bytesRead: Long = 0L

        override fun read(): Int {
            val value = delegate.read()
            if (value != -1) {
                bytesRead += 1L
                if (bytesRead > maxBytes.toLong()) {
                    throw BackupValidationException(BackupValidationError.FILE_TOO_LARGE)
                }
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) {
                bytesRead += count.toLong()
                if (bytesRead > maxBytes.toLong()) {
                    throw BackupValidationException(BackupValidationError.FILE_TOO_LARGE)
                }
            }
            return count
        }

        override fun close() {
            delegate.close()
        }
    }

    private class JsonStream(private val reader: JsonReader) {
        var depth: Int = 0
            private set

        fun peek(): JsonToken = reader.peek()
        fun hasNext(): Boolean = reader.hasNext()
        fun nextName(): String = reader.nextName()
        fun nextString(): String = reader.nextString()
        fun nextBoolean(): Boolean = reader.nextBoolean()
        fun nextNull() = reader.nextNull()
        fun skipValue() = reader.skipValue()

        fun beginObject() {
            reader.beginObject()
            depth += 1
        }

        fun endObject() {
            reader.endObject()
            depth -= 1
        }

        fun beginArray() {
            reader.beginArray()
            depth += 1
        }

        fun endArray() {
            reader.endArray()
            depth -= 1
        }

        fun drainToDepth(targetDepth: Int) {
            while (depth > targetDepth) {
                when (reader.peek()) {
                    JsonToken.BEGIN_OBJECT -> beginObject()
                    JsonToken.END_OBJECT -> endObject()
                    JsonToken.BEGIN_ARRAY -> beginArray()
                    JsonToken.END_ARRAY -> endArray()
                    JsonToken.NAME -> reader.nextName()
                    JsonToken.END_DOCUMENT -> return
                    else -> reader.skipValue()
                }
            }
        }
    }

    /** Explicit export contains customer data; caller must use a user-selected destination. */
    suspend fun exportJson(context: Context? = null): String = exportReport(context).json

    /** Exports all data even when the report must warn that restoration limits are exceeded. */
    suspend fun exportReport(context: Context? = null): ExportReport {
        val buffer = ByteArrayOutputStream()
        val summary = exportToStream(buffer, context)
        return ExportReport(
            json = buffer.toString("UTF-8"),
            supportsRestore = summary.supportsRestore,
        )
    }

    /**
     * Writes the full v1 backup JSON directly to [output] using streaming [JsonWriter] inside a
     * single consistent read transaction, without building the whole document in memory.
     */
    suspend fun exportToStream(
        output: OutputStream,
        @Suppress("UNUSED_PARAMETER") context: Context? = null,
    ): ExportSummary {
        coroutineContext.ensureActive()
        return withContext(Dispatchers.IO + NonCancellable) {
            val counting = CountingOutputStream(output)
            val buffered = BufferedOutputStream(counting, STREAM_BUFFER_BYTES)
            val restorableRecordCount = db.withTransaction {
                val readable = db.openHelper.readableDatabase
                val writer = JsonWriter(OutputStreamWriter(buffered, Charsets.UTF_8))
                writer.setIndent("  ")
                var restorableCount = 0L
                writer.beginObject()
                writer.name("application").value(APPLICATION_NAME)
                writer.name("databaseVersion").value(BACKUP_FORMAT_VERSION.toLong())
                writer.name("exportedAt").value(Instant.ofEpochMilli(now().coerceAtLeast(0L)).toString())
                writer.name("tables").beginObject()
                for (name in EXPORT_TABLES) {
                    writer.name(name).beginArray()
                    readable.query("SELECT * FROM $name").use { cursor ->
                        val columns = cursor.columnNames
                        val columnCount = columns.size
                        while (cursor.moveToNext()) {
                            writer.beginObject()
                            for (index in 0 until columnCount) {
                                writer.name(columns[index])
                                when (cursor.getType(index)) {
                                    Cursor.FIELD_TYPE_NULL -> writer.nullValue()
                                    Cursor.FIELD_TYPE_INTEGER -> writer.value(cursor.getLong(index))
                                    Cursor.FIELD_TYPE_FLOAT -> {
                                        val value = cursor.getDouble(index)
                                        if (value.isFinite()) writer.value(value) else writer.nullValue()
                                    }
                                    else -> writer.value(cursor.getString(index))
                                }
                            }
                            writer.endObject()
                            restorableCount += 1L
                        }
                    }
                    writer.endArray()
                }
                writer.endObject()
                writer.endObject()
                writer.flush()
                buffered.flush()
                restorableCount
            }
            val totalBytes = counting.byteCount
            ExportSummary(
                byteCount = totalBytes,
                restorableRecordCount = restorableRecordCount,
                supportsRestore = restorableRecordCount <= MAX_RESTORE_RECORDS.toLong() &&
                    totalBytes <= MAX_RESTORE_BYTES.toLong(),
            )
        }
    }

    /** Valida a cópia inteira sem alterar o banco nem pausar nada. Lança [BackupValidationException] se inválida. */
    fun validateBackup(json: String) {
        parseAndValidate(json)
    }

    /**
     * Valida a cópia diretamente de [input] em streaming (sem carregar a string inteira em memória)
     * e devolve o resultado pronto para [restoreValidated] sem precisar fazer parse uma segunda vez.
     */
    internal fun validateBackupStream(input: InputStream): ValidatedBackup = try {
        val bounded = BoundedInputStream(input, MAX_RESTORE_BYTES)
        val reader = BufferedReader(InputStreamReader(bounded, Charsets.UTF_8), STREAM_BUFFER_BYTES)
        parseAndValidateReader(reader)
    } catch (oom: OutOfMemoryError) {
        throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
    }

    /** Replaces business data atomically from a stream in a single parse pass. */
    suspend fun restoreStream(input: InputStream, context: Context? = null) {
        withContext(Dispatchers.IO) {
            val validated = validateBackupStream(input)
            restoreValidated(validated, context)
        }
    }

    /** Replaces business data atomically. Runtime delivery state is never replayed from a backup. */
    suspend fun restoreJson(json: String, context: Context? = null) {
        withContext(Dispatchers.IO) {
            val validated = parseAndValidate(json)
            restoreValidated(validated, context)
        }
    }

    internal suspend fun restoreValidated(
        validated: ValidatedBackup,
        @Suppress("UNUSED_PARAMETER") context: Context? = null,
        beforeTransactionCommit: () -> Unit = {},
    ): RestoreCompletion = withContext(Dispatchers.IO) {
        DataMaintenanceLock.withMaintenance {
            try {
                db.withTransaction {
                    val writable = db.openHelper.writableDatabase
                    val customers = db.adegaCustomers()
                    val catalog = db.catalog()
                    val store = db.store()
                    val ordersDao = db.orders()
                    val dao = db.dao()

                    // Lê as lápides atuais ANTES de limpar para nunca desfazer um APAGAR já concluído.
                    val currentTombstones = customers.erasedClients()

                    // Table identifiers are fixed in code; no SQL is ever assembled from backup keys.
                    for (name in RESTORE_REQUIRED_WIPE_TABLES) {
                        writable.execSQL("DELETE FROM ${quoteIdentifier(name)}")
                    }

                    validated.categories.forEach { catalog.upsertCategory(it) }
                    validated.products.forEach { catalog.upsertProduct(it) }
                    validated.variants.forEach { catalog.upsertVariant(it) }
                    validated.neighborhoods.forEach { store.upsertNeighborhood(it) }
                    store.upsertSettings(validated.storeSettings)
                    validated.storeHours.forEach { store.upsertHours(it) }
                    validated.restaurante?.let { db.restaurante().salvar(it) }
                    validated.clients.forEach { dao.saveClient(it) }
                    validated.orders.forEach { ordersDao.insertOrder(it) }
                    if (validated.orderItems.isNotEmpty()) {
                        ordersDao.insertItems(validated.orderItems)
                    }
                    validated.orderEvents.forEach { ordersDao.insertEvent(it) }
                    validated.bindings.forEach { dao.saveMessagingBinding(it) }
                    validated.restoredPreferences?.let { dao.saveConversationPreferences(it) }
                    dao.saveSettings(validated.botSettings)

                    // União de lápides (atuais ∪ cópia), grava todas e reaplica a anonimização.
                    val mergedTombstones = mergeTombstones(currentTombstones, validated.erasedClients)
                    for (tombstone in mergedTombstones) {
                        customers.insertErasedClient(tombstone)
                    }
                    for (tombstone in mergedTombstones) {
                        reapplyErasure(db, tombstone.clientId, tombstone.erasedAt)
                    }

                    beforeTransactionCommit()
                }
            } catch (oom: OutOfMemoryError) {
                throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
            }
            RestoreCompletion.COMPLETE
        }
    }

    private fun parseAndValidate(json: String): ValidatedBackup {
        if (json.length > MAX_RESTORE_BYTES || utf8ByteLength(json) > MAX_RESTORE_BYTES.toLong()) {
            throw BackupValidationException(BackupValidationError.FILE_TOO_LARGE)
        }
        return parseAndValidateReader(StringReader(json))
    }

    private fun parseAndValidateReader(inputReader: Reader): ValidatedBackup {
        var identifiedRangoEmDia = false
        try {
            val stream = JsonStream(JsonReader(inputReader))
            val firstToken = try {
                stream.peek()
            } catch (e: MalformedJsonException) {
                throw BackupValidationException(BackupValidationError.NOT_RANGO_EM_DIA, cause = e)
            } catch (e: EOFException) {
                throw BackupValidationException(BackupValidationError.NOT_RANGO_EM_DIA, cause = e)
            } catch (e: java.io.IOException) {
                // android.util.JsonReader (modo estrito) recusa documento que não começa com { ou [
                // ("null", número, texto) com IOException simples, não MalformedJsonException.
                throw BackupValidationException(BackupValidationError.NOT_RANGO_EM_DIA, cause = e)
            }
            if (firstToken != JsonToken.BEGIN_OBJECT) {
                throw BackupValidationException(BackupValidationError.NOT_RANGO_EM_DIA)
            }

            val nowMs = now().coerceAtLeast(0L)
            var seenApplication = false
            var application: String? = null
            var seenVersion = false
            var databaseVersion: Long? = null
            var versionInvalid = false
            var seenExportedAt = false
            var exportedAt: String? = null
            var exportedAtInvalid = false
            var seenTables = false
            var tablesData: ParsedTables? = null
            var deferredTablesError: BackupValidationException? = null
            val seenRootKeys = HashSet<String>(8)

            fun headerKnownInvalid(): Boolean {
                val version = databaseVersion
                return (seenApplication && application != APPLICATION_NAME) ||
                    (seenVersion && (versionInvalid || version == null ||
                        version > MAX_SUPPORTED_SCHEMA_VERSION ||
                        version < MIN_SUPPORTED_SCHEMA_VERSION))
            }

            fun headerKnownValid(): Boolean {
                val version = databaseVersion
                return seenApplication && application == APPLICATION_NAME &&
                    seenVersion && !versionInvalid && version != null &&
                    version in MIN_SUPPORTED_SCHEMA_VERSION..MAX_SUPPORTED_SCHEMA_VERSION
            }

            stream.beginObject()
            while (stream.hasNext()) {
                val key = stream.nextName()
                if (!seenRootKeys.add(key)) {
                    if (headerKnownValid()) {
                        throw BackupValidationException(BackupValidationError.CORRUPTED_DATA)
                    }
                    if (deferredTablesError == null) {
                        deferredTablesError = BackupValidationException(BackupValidationError.CORRUPTED_DATA)
                    }
                    stream.skipValue()
                    continue
                }
                when (key) {
                    "application" -> {
                        seenApplication = true
                        if (stream.peek() == JsonToken.STRING) {
                            application = stream.nextString()
                            if (application == APPLICATION_NAME) {
                                identifiedRangoEmDia = true
                            }
                        } else {
                            stream.skipValue()
                            application = null
                        }
                    }
                    "databaseVersion" -> {
                        seenVersion = true
                        if (stream.peek() == JsonToken.NUMBER) {
                            val parsed = stream.nextString().toLongOrNull()
                            if (parsed != null) {
                                databaseVersion = parsed
                            } else {
                                versionInvalid = true
                            }
                        } else {
                            stream.skipValue()
                            versionInvalid = true
                        }
                    }
                    "exportedAt" -> {
                        seenExportedAt = true
                        if (stream.peek() == JsonToken.STRING) {
                            exportedAt = stream.nextString()
                        } else {
                            stream.skipValue()
                            exportedAtInvalid = true
                        }
                    }
                    "tables" -> {
                        seenTables = true
                        if (headerKnownInvalid()) {
                            stream.skipValue()
                        } else {
                            try {
                                tablesData = readTables(stream, nowMs)
                            } catch (e: BackupValidationException) {
                                if (e.error == BackupValidationError.FILE_TOO_LARGE ||
                                    e.error == BackupValidationError.OUT_OF_MEMORY ||
                                    headerKnownValid()
                                ) {
                                    throw e
                                }
                                deferredTablesError = e
                                finishSkippedPropertyValue(stream)
                            } catch (e: IllegalArgumentException) {
                                val wrapped = BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
                                if (headerKnownValid()) {
                                    throw wrapped
                                }
                                deferredTablesError = wrapped
                                finishSkippedPropertyValue(stream)
                            } catch (e: ArithmeticException) {
                                val wrapped = BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
                                if (headerKnownValid()) {
                                    throw wrapped
                                }
                                deferredTablesError = wrapped
                                finishSkippedPropertyValue(stream)
                            }
                        }
                    }
                    else -> stream.skipValue()
                }
            }
            stream.endObject()

            val trailing = try {
                stream.peek()
            } catch (e: MalformedJsonException) {
                throw BackupValidationException(
                    if (identifiedRangoEmDia) BackupValidationError.CORRUPTED_DATA else BackupValidationError.NOT_RANGO_EM_DIA,
                    cause = e,
                )
            }
            if (trailing != JsonToken.END_DOCUMENT) {
                throw BackupValidationException(
                    if (identifiedRangoEmDia) BackupValidationError.CORRUPTED_DATA else BackupValidationError.NOT_RANGO_EM_DIA,
                )
            }

            if (application != APPLICATION_NAME) {
                throw BackupValidationException(BackupValidationError.NOT_RANGO_EM_DIA)
            }
            val resolvedVersion = if (!seenVersion || versionInvalid) null else databaseVersion
            if (resolvedVersion == null) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA)
            }
            when {
                resolvedVersion in LEGACY_TEST_SCHEMA_VERSIONS ->
                    throw BackupValidationException(BackupValidationError.OLDER_UNSUPPORTED_VERSION)
                resolvedVersion > MAX_SUPPORTED_SCHEMA_VERSION ->
                    throw BackupValidationException(BackupValidationError.NEWER_APP_VERSION)
                resolvedVersion < MIN_SUPPORTED_SCHEMA_VERSION ->
                    throw BackupValidationException(BackupValidationError.OLDER_UNSUPPORTED_VERSION)
            }
            val resolvedExportedAt = exportedAt
            if (!seenExportedAt || exportedAtInvalid || resolvedExportedAt.isNullOrBlank()) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA)
            }
            val exportedAtMs = try {
                Instant.parse(resolvedExportedAt).toEpochMilli()
            } catch (e: DateTimeException) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
            } catch (e: ArithmeticException) {
                // Data válida para o Instant mas fora da faixa de milissegundos (ex.: "+300000000-01-01T00:00:00Z").
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
            }
            deferredTablesError?.let { throw it }
            val parsedTables = tablesData
            if (!seenTables || parsedTables == null) {
                throw BackupValidationException(BackupValidationError.CORRUPTED_DATA)
            }

            return buildValidatedBackup(parsedTables, nowMs, exportedAtMs)
        } catch (e: BackupValidationException) {
            throw e
        } catch (oom: OutOfMemoryError) {
            throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
        } catch (e: MalformedJsonException) {
            throw BackupValidationException(
                if (identifiedRangoEmDia) BackupValidationError.CORRUPTED_DATA else BackupValidationError.NOT_RANGO_EM_DIA,
                cause = e,
            )
        } catch (e: EOFException) {
            throw BackupValidationException(
                if (identifiedRangoEmDia) BackupValidationError.CORRUPTED_DATA else BackupValidationError.NOT_RANGO_EM_DIA,
                cause = e,
            )
        } catch (e: IllegalArgumentException) {
            throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
        } catch (e: ArithmeticException) {
            throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
        } catch (e: IllegalStateException) {
            throw BackupValidationException(BackupValidationError.CORRUPTED_DATA, cause = e)
        }
    }

    private fun finishSkippedPropertyValue(stream: JsonStream) {
        if (stream.depth > 1) {
            stream.drainToDepth(1)
        } else {
            val next = stream.peek()
            if (next != JsonToken.NAME && next != JsonToken.END_OBJECT && next != JsonToken.END_DOCUMENT) {
                stream.skipValue()
            }
        }
    }

    private fun readTables(stream: JsonStream, nowMs: Long): ParsedTables {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup tables" }
        val seenTables = HashSet<String>(EXPORT_TABLES.size)
        val clients = ArrayList<ClientEntity>()
        val clientIds = HashSet<String>()
        val erasedClients = ArrayList<ErasedClientEntity>()
        val erasedClientIds = HashSet<String>()
        val categories = ArrayList<CategoryEntity>()
        val categoryIds = HashSet<String>()
        val products = ArrayList<ProductEntity>()
        val productIds = HashSet<String>()
        val variants = ArrayList<ProductVariantEntity>()
        val variantIds = HashSet<String>()
        val neighborhoods = ArrayList<NeighborhoodEntity>()
        val neighborhoodIds = HashSet<String>()
        var storeSettings: StoreSettingsEntity? = null
        val storeHours = ArrayList<StoreHoursEntity>()
        val storeHoursIds = HashSet<String>()
        var restaurante: RestauranteEntity? = null
        val orders = ArrayList<OrderEntity>()
        val orderIds = HashSet<String>()
        val orderNumbers = HashSet<Int>()
        val orderItems = ArrayList<OrderItemEntity>()
        val orderItemIds = HashSet<String>()
        val orderEvents = ArrayList<OrderEventEntity>()
        val orderEventIds = HashSet<String>()
        val rawBindings = ArrayList<RawBinding>()
        var restoredPreferences: ConversationPreferencesEntity? = null
        var botSettings: BotSettingsEntity? = null
        var restorableCount = 0

        fun countRestorableRow() {
            restorableCount += 1
            if (restorableCount > MAX_RESTORE_RECORDS) {
                throw BackupValidationException(BackupValidationError.TOO_MANY_RECORDS)
            }
        }

        stream.beginObject()
        while (stream.hasNext()) {
            val tableName = stream.nextName()
            require(tableName in ALLOWED_TABLES) { "Invalid backup tables" }
            require(seenTables.add(tableName)) { "Duplicate backup table" }
            require(stream.peek() == JsonToken.BEGIN_ARRAY) { "Invalid backup table" }
            when (tableName) {
                "clients" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readClientRow(stream)
                        require(clientIds.add(item.id)) { "Duplicate backup identity" }
                        clients.add(item)
                    }
                    stream.endArray()
                }
                "erased_clients" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readErasedClientRow(stream)
                        require(erasedClientIds.add(item.clientId)) { "Duplicate backup identity" }
                        erasedClients.add(item)
                    }
                    stream.endArray()
                }
                "categories" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readCategoryRow(stream)
                        require(categoryIds.add(item.id)) { "Duplicate backup identity" }
                        categories.add(item)
                    }
                    stream.endArray()
                }
                "products" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readProductRow(stream)
                        require(productIds.add(item.id)) { "Duplicate backup identity" }
                        products.add(item)
                    }
                    stream.endArray()
                }
                "product_variants" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readProductVariantRow(stream)
                        require(variantIds.add(item.id)) { "Duplicate backup identity" }
                        variants.add(item)
                    }
                    stream.endArray()
                }
                "neighborhoods" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readNeighborhoodRow(stream)
                        require(neighborhoodIds.add(item.id)) { "Duplicate backup identity" }
                        neighborhoods.add(item)
                    }
                    stream.endArray()
                }
                "store_settings" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        require(storeSettings == null) { "Duplicate store settings" }
                        storeSettings = readStoreSettingsRow(stream)
                    }
                    stream.endArray()
                }
                "store_hours" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readStoreHoursRow(stream)
                        require(storeHoursIds.add(item.id)) { "Duplicate backup identity" }
                        storeHours.add(item)
                    }
                    stream.endArray()
                }
                "restaurante" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        require(restaurante == null) { "Duplicate restaurant" }
                        restaurante = readRestauranteRow(stream)
                    }
                    stream.endArray()
                }
                "orders" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readOrderRow(stream)
                        require(orderIds.add(item.id)) { "Duplicate backup identity" }
                        require(orderNumbers.add(item.orderNumber)) { "Duplicate order number" }
                        orders.add(item)
                    }
                    stream.endArray()
                }
                "order_items" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readOrderItemRow(stream)
                        require(orderItemIds.add(item.id)) { "Duplicate backup identity" }
                        orderItems.add(item)
                    }
                    stream.endArray()
                }
                "order_events" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        val item = readOrderEventRow(stream)
                        require(orderEventIds.add(item.id)) { "Duplicate backup identity" }
                        orderEvents.add(item)
                    }
                    stream.endArray()
                }
                "messaging_bindings" -> {
                    val seenConversationIds = HashSet<String>()
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        readMessagingBindingRow(stream, seenConversationIds, nowMs)?.let { rawBindings.add(it) }
                    }
                    stream.endArray()
                }
                "bot_settings" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        require(botSettings == null) { "Duplicate bot settings" }
                        botSettings = readBotSettingsRow(stream)
                    }
                    stream.endArray()
                }
                "conversation_preferences" -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        countRestorableRow()
                        require(restoredPreferences == null) { "Duplicate conversation preferences" }
                        restoredPreferences = readConversationPreferencesRow(stream)
                    }
                    stream.endArray()
                }
                else -> throw IllegalArgumentException("Invalid backup table")
            }
        }
        stream.endObject()
        require(seenTables.containsAll(REQUIRED_TABLES)) { "Invalid backup tables" }
        return ParsedTables(
            clients = clients,
            clientIds = clientIds,
            erasedClients = erasedClients,
            categories = categories,
            categoryIds = categoryIds,
            products = products,
            productIds = productIds,
            variants = variants,
            neighborhoods = neighborhoods,
            neighborhoodIds = neighborhoodIds,
            storeSettings = storeSettings,
            storeHours = storeHours,
            restaurante = restaurante,
            orders = orders,
            orderIds = orderIds,
            orderItems = orderItems,
            orderEvents = orderEvents,
            rawBindings = rawBindings,
            restoredPreferences = restoredPreferences,
            botSettings = botSettings,
        )
    }

    private fun buildValidatedBackup(parsed: ParsedTables, nowMs: Long, exportedAtMs: Long): ValidatedBackup {
        val categoryIds = parsed.categoryIds
        val productIds = parsed.productIds
        val neighborhoodIds = parsed.neighborhoodIds
        val clientIds = parsed.clientIds
        val orderIds = parsed.orderIds

        require(parsed.products.all { it.categoryId in categoryIds }) { "Missing category reference" }
        require(parsed.variants.all { it.productId in productIds }) { "Missing product reference" }
        require(parsed.orderItems.all { it.orderId in orderIds }) { "Missing order reference" }
        require(parsed.orderEvents.all { it.orderId == null || it.orderId in orderIds }) {
            "Missing order event reference"
        }

        val resolvedClients = parsed.clients.map { client ->
            val resolvedNeighborhood = client.savedNeighborhoodId?.takeIf { it in neighborhoodIds || it == CITY_NEIGHBORHOOD_ID }
            if (resolvedNeighborhood == client.savedNeighborhoodId) {
                client
            } else {
                client.copy(savedNeighborhoodId = resolvedNeighborhood)
            }
        }

        val resolvedOrders = parsed.orders.map { order ->
            val resolvedClient = order.clientId?.takeIf { it in clientIds }
            if (resolvedClient == order.clientId) {
                order
            } else {
                order.copy(clientId = resolvedClient)
            }
        }

        val maxOrderNumber = resolvedOrders.maxOfOrNull { it.orderNumber } ?: 0
        require(maxOrderNumber < Int.MAX_VALUE) { "Order number overflow" }
        val minNextOrderNumber = maxOrderNumber + 1
        val resolvedStoreSettings = when (val existing = parsed.storeSettings) {
            null -> StoreSettings().toEntity(nextOrderNumber = minNextOrderNumber)
            else -> if (existing.nextOrderNumber <= maxOrderNumber) {
                existing.copy(nextOrderNumber = minNextOrderNumber)
            } else {
                existing
            }
        }

        val bindings = parsed.rawBindings.mapNotNull { raw ->
            val resolvedClientId = raw.clientId?.takeIf { id -> id in clientIds }
            // Pausa de 1 hora que já tinha vencido quando a cópia foi feita: na tela ela já aparecia como "robô ativo"
            // (a volta no banco só acontece quando o cliente escreve). Restaurar não pode pausar de novo por mais 1 hora.
            // Bloqueada, pausa sem prazo (pausedAt = 0) e cópia antiga sem o campo (null) seguem como estavam.
            val pauseAlreadyExpired = !raw.blocked && raw.wasPaused && raw.pausedAt != null && raw.pausedAt > 0L &&
                exportedAtMs - raw.pausedAt >= PAUSE_AUTO_RESUME_MS
            val wasPaused = raw.wasPaused && !pauseAlreadyExpired
            val manuallyPausedUnlinked = raw.clientId == null && wasPaused
            if (!raw.blocked && resolvedClientId == null && !manuallyPausedUnlinked) return@mapNotNull null
            MessagingBindingEntity(
                conversationId = raw.conversationId,
                displayLabel = raw.displayLabel,
                clientId = resolvedClientId,
                // Troca de celular: guarda o estado salvo. Bloqueada, pausada pela dona ou parada na sessão `HANDOFF` (cliente
                // pediu uma pessoa, HUMAN, ou o robô parou por laço, LOOP: nenhum dos dois pausa o vínculo, e a sessão não vai na
                // cópia, então só a pausa segura o robô) continua pausada; o resto volta respondendo. Mensagem antiga não é
                // reprocessada (`automationSince` abaixo). Exceção, igual ao celular de origem: se a dona respondeu e a pausa
                // dela já tinha vencido, a próxima mensagem do cliente devolvia a conversa ao robô (`autoResumeIfExpired` apaga
                // a sessão e zera a atenção), então ela também volta respondendo, sem o motivo de atenção.
                paused = raw.blocked || wasPaused || (raw.attentionReason in HANDOFF_ATTENTION_REASONS && !pauseAlreadyExpired),
                lastSeenAt = raw.lastSeenAt,
                // Nunca herda automationSince no futuro (relógio adiantado) nem reprocessa histórico anterior ao restore.
                automationSince = nowMs,
                lastProcessedAt = 0L,
                blocked = raw.blocked,
                invalidStreak = 0,
                detectedPhone = raw.detectedPhone,
                attentionReason = if (pauseAlreadyExpired) null else raw.attentionReason,
                attentionAt = if (pauseAlreadyExpired) null else raw.attentionAt,
                // Pausa de 1 hora restaurada recomeça o prazo a partir da restauração; pausa que só sai com "Devolver"
                // (pausedAt = 0 na cópia, ou conversa que nem estava pausada) continua assim; cópia antiga sem o campo trata
                // a pausa como de 1 hora; conversa bloqueada nunca expira.
                pausedAt = if (!raw.blocked && wasPaused && (raw.pausedAt == null || raw.pausedAt > 0L)) nowMs else 0L,
            )
        }

        return ValidatedBackup(
            clients = resolvedClients,
            erasedClients = parsed.erasedClients,
            categories = parsed.categories,
            products = parsed.products,
            variants = parsed.variants,
            neighborhoods = parsed.neighborhoods,
            storeSettings = resolvedStoreSettings,
            storeHours = parsed.storeHours,
            restaurante = parsed.restaurante,
            orders = resolvedOrders,
            orderItems = parsed.orderItems,
            orderEvents = parsed.orderEvents,
            bindings = bindings,
            restoredPreferences = parsed.restoredPreferences,
            botSettings = parsed.botSettings ?: BotSettingsEntity(paused = true),
        )
    }

    private fun readClientRow(stream: JsonStream): ClientEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var name: String? = null
        var phone: String? = null
        var source: String? = null
        var nameConfirmed = true
        var savedAddress: String? = null
        var savedReference: String? = null
        var savedNeighborhoodId: String? = null
        var age18ConfirmedAt: Long? = null
        var lgpdNoticeShownAt: Long? = null
        var createdAt = 0L
        var lastOrderAt: Long? = null
        var anonymizedAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "name" -> name = readStrictString(stream, "name")
                "phone" -> phone = readStrictString(stream, "phone", allowBlank = true)
                "source" -> source = readOptionalText(stream, "source")
                "nameConfirmed" -> {
                    nameConfirmed = if (skipIfNull(stream)) true else readStrictFlag(stream, "nameConfirmed")
                }
                "savedAddress" -> savedAddress = readOptionalText(stream, "savedAddress")
                "savedReference" -> savedReference = readOptionalText(stream, "savedReference")
                "savedNeighborhoodId" -> savedNeighborhoodId = readOptionalText(stream, "savedNeighborhoodId")
                "age18ConfirmedAt" -> age18ConfirmedAt = readOptionalEpoch(stream, "age18ConfirmedAt")
                "lgpdNoticeShownAt" -> lgpdNoticeShownAt = readOptionalEpoch(stream, "lgpdNoticeShownAt")
                "createdAt" -> createdAt = readOptionalEpoch(stream, "createdAt") ?: 0L
                "lastOrderAt" -> lastOrderAt = readOptionalEpoch(stream, "lastOrderAt")
                "anonymizedAt" -> anonymizedAt = readOptionalEpoch(stream, "anonymizedAt")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return ClientEntity(
            id = requireField(id, "id"),
            name = requireField(name, "name"),
            phone = requireField(phone, "phone"),
            source = source,
            nameConfirmed = nameConfirmed,
            savedAddress = savedAddress,
            savedReference = savedReference,
            savedNeighborhoodId = savedNeighborhoodId,
            age18ConfirmedAt = age18ConfirmedAt,
            lgpdNoticeShownAt = lgpdNoticeShownAt,
            createdAt = createdAt,
            lastOrderAt = lastOrderAt,
            anonymizedAt = anonymizedAt,
        )
    }

    private fun readErasedClientRow(stream: JsonStream): ErasedClientEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var clientId: String? = null
        var erasedAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "clientId" -> clientId = readStrictString(stream, "clientId")
                "erasedAt" -> erasedAt = readStrictLong(stream, "erasedAt")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return ErasedClientEntity(
            clientId = requireField(clientId, "clientId"),
            erasedAt = requireField(erasedAt, "erasedAt"),
        )
    }

    private fun readCategoryRow(stream: JsonStream): CategoryEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var name: String? = null
        var sortOrder: Int? = null
        var active: Boolean? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "name" -> name = readStrictString(stream, "name")
                "sortOrder" -> sortOrder = readStrictInt(stream, "sortOrder")
                "active" -> active = readStrictFlag(stream, "active")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return CategoryEntity(
            id = requireField(id, "id"),
            name = requireField(name, "name"),
            sortOrder = requireField(sortOrder, "sortOrder"),
            active = requireField(active, "active"),
        ).also { it.toDomain() }
    }

    private fun readProductRow(stream: JsonStream): ProductEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var categoryId: String? = null
        var name: String? = null
        var description: String? = null
        var isCombo: Boolean? = null
        var isAlcoholic: Boolean? = null
        var temperatureApplies: Boolean? = null
        var inStock: Boolean? = null
        var active: Boolean? = null
        var sortOrder: Int? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "categoryId" -> categoryId = readStrictString(stream, "categoryId")
                "name" -> name = readStrictString(stream, "name")
                "description" -> description = readStrictString(stream, "description", allowBlank = true)
                "isCombo" -> isCombo = readStrictFlag(stream, "isCombo")
                "isAlcoholic" -> isAlcoholic = readStrictFlag(stream, "isAlcoholic")
                "temperatureApplies" -> temperatureApplies = readStrictFlag(stream, "temperatureApplies")
                "inStock" -> inStock = readStrictFlag(stream, "inStock")
                "active" -> active = readStrictFlag(stream, "active")
                "sortOrder" -> sortOrder = readStrictInt(stream, "sortOrder")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return ProductEntity(
            id = requireField(id, "id"),
            categoryId = requireField(categoryId, "categoryId"),
            name = requireField(name, "name"),
            description = requireField(description, "description"),
            isCombo = requireField(isCombo, "isCombo"),
            isAlcoholic = requireField(isAlcoholic, "isAlcoholic"),
            temperatureApplies = requireField(temperatureApplies, "temperatureApplies"),
            inStock = requireField(inStock, "inStock"),
            active = requireField(active, "active"),
            sortOrder = requireField(sortOrder, "sortOrder"),
        ).also { it.toDomain() }
    }

    private fun readProductVariantRow(stream: JsonStream): ProductVariantEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var productId: String? = null
        var label: String? = null
        var naturalPriceCents: Long? = null
        var coldPriceCents: Long? = null
        var naturalInStock: Boolean? = null
        var coldInStock: Boolean? = null
        var hasReturnableDeposit: Boolean? = null
        var depositPriceCents: Long? = null
        var active: Boolean? = null
        var sortOrder: Int? = null
        // Campos novos (banco v3): cópia antiga não tem as chaves; ambos nulos = contagem desligada.
        var stockCount: Int? = null
        var stockSetAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "productId" -> productId = readStrictString(stream, "productId")
                "label" -> label = readStrictString(stream, "label")
                "naturalPriceCents" -> {
                    naturalPriceCents = if (skipIfNull(stream)) null else readStrictLong(stream, "naturalPriceCents")
                }
                "coldPriceCents" -> {
                    coldPriceCents = if (skipIfNull(stream)) null else readStrictLong(stream, "coldPriceCents")
                }
                "naturalInStock" -> naturalInStock = readStrictFlag(stream, "naturalInStock")
                "coldInStock" -> coldInStock = readStrictFlag(stream, "coldInStock")
                "hasReturnableDeposit" -> hasReturnableDeposit = readStrictFlag(stream, "hasReturnableDeposit")
                "depositPriceCents" -> depositPriceCents = readStrictLong(stream, "depositPriceCents")
                "active" -> active = readStrictFlag(stream, "active")
                "sortOrder" -> sortOrder = readStrictInt(stream, "sortOrder")
                "stockCount" -> {
                    stockCount = if (skipIfNull(stream)) null else readStrictInt(stream, "stockCount")
                }
                "stockSetAt" -> stockSetAt = readOptionalEpoch(stream, "stockSetAt")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        if (stockCount != null) {
            require(stockCount in 0..ProductVariant.MAX_STOCK_COUNT) { "Invalid stockCount" }
        }
        val resolvedStockSetAt = if (stockCount == null) null else stockSetAt
        return ProductVariantEntity(
            id = requireField(id, "id"),
            productId = requireField(productId, "productId"),
            label = requireField(label, "label"),
            naturalPriceCents = naturalPriceCents,
            coldPriceCents = coldPriceCents,
            naturalInStock = requireField(naturalInStock, "naturalInStock"),
            coldInStock = requireField(coldInStock, "coldInStock"),
            hasReturnableDeposit = requireField(hasReturnableDeposit, "hasReturnableDeposit"),
            depositPriceCents = requireField(depositPriceCents, "depositPriceCents"),
            active = requireField(active, "active"),
            sortOrder = requireField(sortOrder, "sortOrder"),
            stockCount = stockCount,
            stockSetAt = resolvedStockSetAt,
        ).also { it.toDomain() }
    }

    private fun readNeighborhoodRow(stream: JsonStream): NeighborhoodEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var name: String? = null
        var deliveryFeeCents: Long? = null
        var sortOrder: Int? = null
        var active: Boolean? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "name" -> name = readStrictString(stream, "name")
                "deliveryFeeCents" -> deliveryFeeCents = readStrictLong(stream, "deliveryFeeCents")
                "sortOrder" -> sortOrder = readStrictInt(stream, "sortOrder")
                "active" -> active = readStrictFlag(stream, "active")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return NeighborhoodEntity(
            id = requireField(id, "id"),
            name = requireField(name, "name"),
            deliveryFeeCents = requireField(deliveryFeeCents, "deliveryFeeCents"),
            sortOrder = requireField(sortOrder, "sortOrder"),
            active = requireField(active, "active"),
        ).also { it.toDomain() }
    }

    private fun readStoreSettingsRow(stream: JsonStream): StoreSettingsEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var singleton: Int? = null
        var storeName: String? = null
        var isOpen: Boolean? = null
        var useSchedule: Boolean? = null
        var alcoholCutoffEnabled: Boolean? = null
        var alcoholStartMinute: Int? = null
        var alcoholEndMinute: Int? = null
        var minOrderCents: Long? = null
        var estimatedDeliveryMinMinutes: Int? = null
        var estimatedDeliveryMaxMinutes: Int? = null
        var acceptPix: Boolean? = null
        var acceptCardOnDelivery: Boolean? = null
        var acceptCash: Boolean? = null
        var pixKey: String? = null
        var pixHolderName: String? = null
        var newNumberPixFirst: Boolean? = null
        var maxOpenOrdersPerClient: Int? = null
        var maxUnitsPerItem: Int? = null
        var inactiveClientRetentionDays: Int? = null
        var nextOrderNumber: Int? = null
        // Campo novo (banco v2): backup antigo não tem a chave, e `null` é "taxa em branco" (0 é entrega grátis).
        var cityDeliveryFeeCents: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "singleton" -> singleton = readStrictInt(stream, "singleton")
                "storeName" -> storeName = readStrictString(stream, "storeName", allowBlank = true)
                "isOpen" -> isOpen = readStrictFlag(stream, "isOpen")
                "useSchedule" -> useSchedule = readStrictFlag(stream, "useSchedule")
                "alcoholCutoffEnabled" -> alcoholCutoffEnabled = readStrictFlag(stream, "alcoholCutoffEnabled")
                "alcoholStartMinute" -> alcoholStartMinute = readStrictInt(stream, "alcoholStartMinute")
                "alcoholEndMinute" -> alcoholEndMinute = readStrictInt(stream, "alcoholEndMinute")
                "minOrderCents" -> minOrderCents = readStrictLong(stream, "minOrderCents")
                "estimatedDeliveryMinMinutes" -> {
                    estimatedDeliveryMinMinutes = readStrictInt(stream, "estimatedDeliveryMinMinutes")
                }
                "estimatedDeliveryMaxMinutes" -> {
                    estimatedDeliveryMaxMinutes = readStrictInt(stream, "estimatedDeliveryMaxMinutes")
                }
                "acceptPix" -> acceptPix = readStrictFlag(stream, "acceptPix")
                "acceptCardOnDelivery" -> acceptCardOnDelivery = readStrictFlag(stream, "acceptCardOnDelivery")
                "acceptCash" -> acceptCash = readStrictFlag(stream, "acceptCash")
                "pixKey" -> pixKey = readStrictString(stream, "pixKey", allowBlank = true)
                "pixHolderName" -> pixHolderName = readStrictString(stream, "pixHolderName", allowBlank = true)
                "newNumberPixFirst" -> newNumberPixFirst = readStrictFlag(stream, "newNumberPixFirst")
                "maxOpenOrdersPerClient" -> maxOpenOrdersPerClient = readStrictInt(stream, "maxOpenOrdersPerClient")
                "maxUnitsPerItem" -> maxUnitsPerItem = readStrictInt(stream, "maxUnitsPerItem")
                "inactiveClientRetentionDays" -> {
                    inactiveClientRetentionDays = readStrictInt(stream, "inactiveClientRetentionDays")
                }
                "nextOrderNumber" -> nextOrderNumber = readStrictInt(stream, "nextOrderNumber")
                "cityDeliveryFeeCents" -> {
                    cityDeliveryFeeCents = if (skipIfNull(stream)) null else readStrictLong(stream, "cityDeliveryFeeCents")
                }
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        // Só a linha 1 é lida pelo app (AdegaDaos: WHERE singleton = 1); outra chave é arquivo adulterado.
        require(requireField(singleton, "singleton") == 1) { "Invalid store settings identity" }
        return StoreSettingsEntity(
            singleton = 1,
            storeName = requireField(storeName, "storeName"),
            isOpen = requireField(isOpen, "isOpen"),
            useSchedule = requireField(useSchedule, "useSchedule"),
            alcoholCutoffEnabled = requireField(alcoholCutoffEnabled, "alcoholCutoffEnabled"),
            alcoholStartMinute = requireField(alcoholStartMinute, "alcoholStartMinute"),
            alcoholEndMinute = requireField(alcoholEndMinute, "alcoholEndMinute"),
            minOrderCents = requireField(minOrderCents, "minOrderCents"),
            estimatedDeliveryMinMinutes = requireField(estimatedDeliveryMinMinutes, "estimatedDeliveryMinMinutes"),
            estimatedDeliveryMaxMinutes = requireField(estimatedDeliveryMaxMinutes, "estimatedDeliveryMaxMinutes"),
            acceptPix = requireField(acceptPix, "acceptPix"),
            acceptCardOnDelivery = requireField(acceptCardOnDelivery, "acceptCardOnDelivery"),
            acceptCash = requireField(acceptCash, "acceptCash"),
            pixKey = requireField(pixKey, "pixKey"),
            pixHolderName = requireField(pixHolderName, "pixHolderName"),
            newNumberPixFirst = requireField(newNumberPixFirst, "newNumberPixFirst"),
            maxOpenOrdersPerClient = requireField(maxOpenOrdersPerClient, "maxOpenOrdersPerClient"),
            maxUnitsPerItem = requireField(maxUnitsPerItem, "maxUnitsPerItem"),
            inactiveClientRetentionDays = requireField(inactiveClientRetentionDays, "inactiveClientRetentionDays"),
            nextOrderNumber = requireField(nextOrderNumber, "nextOrderNumber"),
            cityDeliveryFeeCents = cityDeliveryFeeCents,
        ).also { it.toDomain() }
    }

    /** O texto do cardápio volta como estava, mesmo se não abrir: recusar a cópia inteira por ele perderia clientes e pedidos. */
    private fun readRestauranteRow(stream: JsonStream): RestauranteEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var singleton: Int? = null
        var cardapioJson: String? = null
        var entregaAtiva: Boolean? = null
        var retiradaAtiva: Boolean? = null
        var retiradaMinMinutes: Int? = null
        var retiradaMaxMinutes: Int? = null
        var enderecoDaCasa: String? = null
        var fechadaPelaCasa: String? = null
        var pausadaAte: Long? = null
        var umPorVez: Boolean? = null
        // Cópia feita antes do "+15 min" não traz estes quatro: a casa volta com o normal.
        var atrasoMinutes = 0
        var atrasoAte: Long? = null
        var mandarParaCozinha = true
        var telefoneDaCozinha = ""
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "singleton" -> singleton = readStrictInt(stream, "singleton")
                "cardapioJson" -> cardapioJson = readOptionalText(stream, "cardapioJson")
                "entregaAtiva" -> entregaAtiva = readStrictFlag(stream, "entregaAtiva")
                "retiradaAtiva" -> retiradaAtiva = readStrictFlag(stream, "retiradaAtiva")
                "retiradaMinMinutes" -> retiradaMinMinutes = readStrictInt(stream, "retiradaMinMinutes")
                "retiradaMaxMinutes" -> retiradaMaxMinutes = readStrictInt(stream, "retiradaMaxMinutes")
                "enderecoDaCasa" -> enderecoDaCasa = readStrictString(stream, "enderecoDaCasa", allowBlank = true)
                "fechadaPelaCasa" -> fechadaPelaCasa = readOptionalText(stream, "fechadaPelaCasa")
                "pausadaAte" -> pausadaAte = if (skipIfNull(stream)) null else readStrictLong(stream, "pausadaAte")
                "umPorVez" -> umPorVez = readStrictFlag(stream, "umPorVez")
                "mandarParaCozinha" -> mandarParaCozinha = readStrictFlag(stream, "mandarParaCozinha")
                "telefoneDaCozinha" -> telefoneDaCozinha = readStrictString(stream, "telefoneDaCozinha", allowBlank = true)
                "atrasoMinutes" -> atrasoMinutes = readStrictInt(stream, "atrasoMinutes")
                "atrasoAte" -> atrasoAte = if (skipIfNull(stream)) null else readStrictLong(stream, "atrasoAte")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return RestauranteEntity(
            singleton = requireField(singleton, "singleton"),
            cardapioJson = cardapioJson,
            entregaAtiva = requireField(entregaAtiva, "entregaAtiva"),
            retiradaAtiva = requireField(retiradaAtiva, "retiradaAtiva"),
            retiradaMinMinutes = requireField(retiradaMinMinutes, "retiradaMinMinutes"),
            retiradaMaxMinutes = requireField(retiradaMaxMinutes, "retiradaMaxMinutes"),
            enderecoDaCasa = requireField(enderecoDaCasa, "enderecoDaCasa"),
            fechadaPelaCasa = fechadaPelaCasa,
            pausadaAte = pausadaAte,
            umPorVez = requireField(umPorVez, "umPorVez"),
            atrasoMinutes = atrasoMinutes,
            atrasoAte = atrasoAte,
            mandarParaCozinha = mandarParaCozinha,
            telefoneDaCozinha = telefoneDaCozinha,
        )
    }

    private fun readStoreHoursRow(stream: JsonStream): StoreHoursEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var dayOfWeek: Int? = null
        var openMinute: Int? = null
        var closeMinute: Int? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "dayOfWeek" -> dayOfWeek = readStrictInt(stream, "dayOfWeek")
                "openMinute" -> openMinute = readStrictInt(stream, "openMinute")
                "closeMinute" -> closeMinute = readStrictInt(stream, "closeMinute")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return StoreHoursEntity(
            id = requireField(id, "id"),
            dayOfWeek = requireField(dayOfWeek, "dayOfWeek"),
            openMinute = requireField(openMinute, "openMinute"),
            closeMinute = requireField(closeMinute, "closeMinute"),
        ).also { it.toDomain() }
    }

    private fun readOrderRow(stream: JsonStream): OrderEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var orderNumber: Int? = null
        var clientId: String? = null
        var conversationId: String? = null
        var status: String? = null
        var subtotalCents: Long? = null
        var depositTotalCents: Long? = null
        var deliveryFeeCents: Long? = null
        var totalCents: Long? = null
        var paymentMethod: String? = null
        var cashChangeForCents: Long? = null
        var pixPrepayRequired: Boolean? = null
        var neighborhoodId: String? = null
        var neighborhoodName: String? = null
        var deliveryAddress: String? = null
        var deliveryReference: String? = null
        var hasLocationPin: Boolean? = null
        var customerNameSnapshot: String? = null
        var customerPhoneSnapshot: String? = null
        var isNewCustomer: Boolean? = null
        var containsAlcohol: Boolean? = null
        var age18ConfirmedAt: Long? = null
        var needsBottleExchange: Boolean? = null
        var estimatedDeliveryLabel: String? = null
        var createdAt: Long? = null
        var acceptedAt: Long? = null
        var dispatchedAt: Long? = null
        var deliveredAt: Long? = null
        var cancelledAt: Long? = null
        var cancelReason: String? = null
        var recebimento: String = Recebimento.ENTREGA.name
        var observacao = ""
        var previsaoDe: Long? = null
        var previsaoAte: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "orderNumber" -> orderNumber = readStrictInt(stream, "orderNumber")
                "clientId" -> clientId = readOptionalText(stream, "clientId")
                "conversationId" -> conversationId = readOptionalText(stream, "conversationId")
                "status" -> status = readStrictString(stream, "status")
                "subtotalCents" -> subtotalCents = readStrictLong(stream, "subtotalCents")
                "depositTotalCents" -> depositTotalCents = readStrictLong(stream, "depositTotalCents")
                "deliveryFeeCents" -> deliveryFeeCents = readStrictLong(stream, "deliveryFeeCents")
                "totalCents" -> totalCents = readStrictLong(stream, "totalCents")
                "paymentMethod" -> paymentMethod = readStrictString(stream, "paymentMethod")
                "cashChangeForCents" -> {
                    cashChangeForCents = if (skipIfNull(stream)) {
                        null
                    } else {
                        val parsed = readStrictLong(stream, "cashChangeForCents")
                        require(Cents.isValid(parsed)) { "Invalid cashChangeForCents" }
                        parsed
                    }
                }
                "pixPrepayRequired" -> pixPrepayRequired = readStrictFlag(stream, "pixPrepayRequired")
                "neighborhoodId" -> neighborhoodId = readOptionalText(stream, "neighborhoodId")
                "neighborhoodName" -> neighborhoodName = readStrictString(stream, "neighborhoodName", allowBlank = true)
                "deliveryAddress" -> deliveryAddress = readStrictString(stream, "deliveryAddress", allowBlank = true)
                "deliveryReference" -> {
                    deliveryReference = readStrictString(stream, "deliveryReference", allowBlank = true)
                }
                "hasLocationPin" -> hasLocationPin = readStrictFlag(stream, "hasLocationPin")
                "customerNameSnapshot" -> {
                    customerNameSnapshot = readStrictString(stream, "customerNameSnapshot", allowBlank = true)
                }
                "customerPhoneSnapshot" -> {
                    customerPhoneSnapshot = readStrictString(stream, "customerPhoneSnapshot", allowBlank = true)
                }
                "isNewCustomer" -> isNewCustomer = readStrictFlag(stream, "isNewCustomer")
                "containsAlcohol" -> containsAlcohol = readStrictFlag(stream, "containsAlcohol")
                "age18ConfirmedAt" -> age18ConfirmedAt = readOptionalEpoch(stream, "age18ConfirmedAt")
                "needsBottleExchange" -> needsBottleExchange = readStrictFlag(stream, "needsBottleExchange")
                "estimatedDeliveryLabel" -> {
                    estimatedDeliveryLabel = readStrictString(stream, "estimatedDeliveryLabel", allowBlank = true)
                }
                "createdAt" -> createdAt = readStrictLong(stream, "createdAt")
                "acceptedAt" -> acceptedAt = readOptionalEpoch(stream, "acceptedAt")
                "dispatchedAt" -> dispatchedAt = readOptionalEpoch(stream, "dispatchedAt")
                "deliveredAt" -> deliveredAt = readOptionalEpoch(stream, "deliveredAt")
                "cancelledAt" -> cancelledAt = readOptionalEpoch(stream, "cancelledAt")
                "cancelReason" -> {
                    cancelReason = if (skipIfNull(stream)) {
                        null
                    } else {
                        readStrictString(stream, "cancelReason", allowBlank = true)
                    }
                }
                "recebimento" -> recebimento = readStrictString(stream, "recebimento")
                "observacao" -> observacao = readStrictString(stream, "observacao", allowBlank = true)
                "previsaoDe" -> previsaoDe = readOptionalEpoch(stream, "previsaoDe")
                "previsaoAte" -> previsaoAte = readOptionalEpoch(stream, "previsaoAte")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return OrderEntity(
            id = requireField(id, "id"),
            orderNumber = requireField(orderNumber, "orderNumber"),
            clientId = clientId,
            conversationId = conversationId,
            status = requireField(status, "status"),
            subtotalCents = requireField(subtotalCents, "subtotalCents"),
            depositTotalCents = requireField(depositTotalCents, "depositTotalCents"),
            deliveryFeeCents = requireField(deliveryFeeCents, "deliveryFeeCents"),
            totalCents = requireField(totalCents, "totalCents"),
            paymentMethod = requireField(paymentMethod, "paymentMethod"),
            cashChangeForCents = cashChangeForCents,
            pixPrepayRequired = requireField(pixPrepayRequired, "pixPrepayRequired"),
            neighborhoodId = neighborhoodId,
            neighborhoodName = requireField(neighborhoodName, "neighborhoodName"),
            deliveryAddress = requireField(deliveryAddress, "deliveryAddress"),
            deliveryReference = requireField(deliveryReference, "deliveryReference"),
            hasLocationPin = requireField(hasLocationPin, "hasLocationPin"),
            customerNameSnapshot = requireField(customerNameSnapshot, "customerNameSnapshot"),
            customerPhoneSnapshot = requireField(customerPhoneSnapshot, "customerPhoneSnapshot"),
            isNewCustomer = requireField(isNewCustomer, "isNewCustomer"),
            containsAlcohol = requireField(containsAlcohol, "containsAlcohol"),
            age18ConfirmedAt = age18ConfirmedAt,
            needsBottleExchange = requireField(needsBottleExchange, "needsBottleExchange"),
            estimatedDeliveryLabel = requireField(estimatedDeliveryLabel, "estimatedDeliveryLabel"),
            createdAt = requireField(createdAt, "createdAt"),
            acceptedAt = acceptedAt,
            dispatchedAt = dispatchedAt,
            deliveredAt = deliveredAt,
            cancelledAt = cancelledAt,
            cancelReason = cancelReason,
            recebimento = recebimento,
            observacao = observacao,
            previsaoDe = previsaoDe,
            previsaoAte = previsaoAte,
        ).also { it.toDomain() }
    }

    private fun readOrderItemRow(stream: JsonStream): OrderItemEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var orderId: String? = null
        var productId: String? = null
        var variantId: String? = null
        var productNameSnapshot: String? = null
        var variantLabelSnapshot: String? = null
        var temperature: String? = null
        var quantity: Int? = null
        var unitPriceCents: Long? = null
        var lineTotalCents: Long? = null
        var isAlcoholicSnapshot: Boolean? = null
        var hasReturnableDepositSnapshot: Boolean? = null
        var customerBringsDeposit: Boolean? = null
        var depositUnitCentsSnapshot: Long? = null
        var depositLineTotalCents: Long? = null
        var detailsJson: String? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "orderId" -> orderId = readStrictString(stream, "orderId")
                "productId" -> productId = readOptionalText(stream, "productId")
                "variantId" -> variantId = readOptionalText(stream, "variantId")
                "productNameSnapshot" -> {
                    productNameSnapshot = readStrictString(stream, "productNameSnapshot", allowBlank = true)
                }
                "variantLabelSnapshot" -> {
                    variantLabelSnapshot = readStrictString(stream, "variantLabelSnapshot", allowBlank = true)
                }
                "temperature" -> temperature = readStrictString(stream, "temperature")
                "quantity" -> quantity = readStrictInt(stream, "quantity")
                "unitPriceCents" -> unitPriceCents = readStrictLong(stream, "unitPriceCents")
                "lineTotalCents" -> lineTotalCents = readStrictLong(stream, "lineTotalCents")
                "isAlcoholicSnapshot" -> isAlcoholicSnapshot = readStrictFlag(stream, "isAlcoholicSnapshot")
                "hasReturnableDepositSnapshot" -> {
                    hasReturnableDepositSnapshot = readStrictFlag(stream, "hasReturnableDepositSnapshot")
                }
                "customerBringsDeposit" -> {
                    customerBringsDeposit = if (skipIfNull(stream)) {
                        null
                    } else {
                        readStrictFlag(stream, "customerBringsDeposit")
                    }
                }
                "depositUnitCentsSnapshot" -> depositUnitCentsSnapshot = readStrictLong(stream, "depositUnitCentsSnapshot")
                "depositLineTotalCents" -> depositLineTotalCents = readStrictLong(stream, "depositLineTotalCents")
                "detailsJson" -> detailsJson = readOptionalText(stream, "detailsJson")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return OrderItemEntity(
            id = requireField(id, "id"),
            orderId = requireField(orderId, "orderId"),
            productId = productId,
            variantId = variantId,
            productNameSnapshot = requireField(productNameSnapshot, "productNameSnapshot"),
            variantLabelSnapshot = requireField(variantLabelSnapshot, "variantLabelSnapshot"),
            temperature = requireField(temperature, "temperature"),
            quantity = requireField(quantity, "quantity"),
            unitPriceCents = requireField(unitPriceCents, "unitPriceCents"),
            lineTotalCents = requireField(lineTotalCents, "lineTotalCents"),
            isAlcoholicSnapshot = requireField(isAlcoholicSnapshot, "isAlcoholicSnapshot"),
            hasReturnableDepositSnapshot = requireField(hasReturnableDepositSnapshot, "hasReturnableDepositSnapshot"),
            customerBringsDeposit = customerBringsDeposit,
            depositUnitCentsSnapshot = requireField(depositUnitCentsSnapshot, "depositUnitCentsSnapshot"),
            depositLineTotalCents = requireField(depositLineTotalCents, "depositLineTotalCents"),
            detailsJson = detailsJson,
        ).also { it.toDomain() }
    }

    private fun readOrderEventRow(stream: JsonStream): OrderEventEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var id: String? = null
        var kind: String? = null
        var orderId: String? = null
        var occurredAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "id" -> id = readStrictString(stream, "id")
                "kind" -> kind = readStrictString(stream, "kind")
                "orderId" -> orderId = if (skipIfNull(stream)) null else readStrictString(stream, "orderId")
                "occurredAt" -> occurredAt = readStrictLong(stream, "occurredAt")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        return OrderEventEntity(
            id = requireField(id, "id"),
            kind = requireField(kind, "kind"),
            orderId = orderId,
            occurredAt = requireField(occurredAt, "occurredAt"),
        )
    }

    private fun readBotSettingsRow(stream: JsonStream): BotSettingsEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var singleton: Long? = null
        var pausedPresent = false
        var timezone: String? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "singleton" -> singleton = readStrictLong(stream, "singleton")
                "paused" -> {
                    readStrictFlag(stream, "paused") // Validate stored value even though restored automation always stays paused.
                    pausedPresent = true
                }
                "timezone" -> timezone = readStrictString(stream, "timezone")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        require(requireField(singleton, "singleton") == 1L) { "Invalid settings identity" }
        require(pausedPresent) { "Invalid boolean field: paused" }
        val resolvedTimezone = requireField(timezone, "timezone")
        try {
            ZoneId.of(resolvedTimezone)
        } catch (_: DateTimeException) {
            throw IllegalArgumentException("Invalid business timezone")
        }
        return BotSettingsEntity(paused = true, timezone = resolvedTimezone)
    }

    private fun readMessagingBindingRow(
        stream: JsonStream,
        seenConversationIds: MutableSet<String>,
        nowMs: Long,
    ): RawBinding? {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        var conversationId: String? = null
        var displayLabel: String? = null
        var clientId: String? = null
        var wasPaused = false
        var blocked = false
        var lastSeenAt = 0L
        var detectedPhone: String? = null
        var attentionReason: String? = null
        var attentionAt: Long? = null
        var pausedAt: Long? = null
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "conversationId" -> conversationId = readStrictString(stream, "conversationId")
                "displayLabel" -> displayLabel = readStrictString(stream, "displayLabel", allowBlank = true).take(120)
                "clientId" -> clientId = readOptionalText(stream, "clientId")
                "paused" -> wasPaused = if (skipIfNull(stream)) false else readStrictFlag(stream, "paused")
                "blocked" -> blocked = if (skipIfNull(stream)) false else readStrictFlag(stream, "blocked")
                "lastSeenAt" -> lastSeenAt = if (skipIfNull(stream)) 0L else readStrictLong(stream, "lastSeenAt").coerceIn(0L, nowMs)
                "automationSince" -> if (!skipIfNull(stream)) readStrictLong(stream, "automationSince")
                "lastProcessedAt" -> if (!skipIfNull(stream)) readStrictLong(stream, "lastProcessedAt")
                "invalidStreak" -> if (!skipIfNull(stream)) readStrictInt(stream, "invalidStreak")
                "detectedPhone" -> detectedPhone = readOptionalText(stream, "detectedPhone")
                // Motivo desconhecido (versão futura) vira "sem atenção" em vez de recusar a cópia inteira.
                "attentionReason" -> attentionReason = readOptionalText(stream, "attentionReason")
                    ?.takeIf { reason -> AttentionReason.entries.any { it.name == reason } }
                "attentionAt" -> attentionAt = readOptionalEpoch(stream, "attentionAt")
                "pausedAt" -> pausedAt = if (skipIfNull(stream)) null else readStrictLong(stream, "pausedAt")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        val resolvedId = requireField(conversationId, "conversationId")
        require(seenConversationIds.add(resolvedId)) { "Duplicate backup identity" }
        if (!WA_CONVERSATION_ID.matches(resolvedId)) return null
        return RawBinding(
            conversationId = resolvedId,
            displayLabel = requireField(displayLabel, "displayLabel"),
            clientId = clientId,
            wasPaused = wasPaused,
            blocked = blocked,
            lastSeenAt = lastSeenAt,
            detectedPhone = detectedPhone,
            attentionReason = attentionReason,
            attentionAt = if (attentionReason == null) null else attentionAt,
            pausedAt = pausedAt,
        )
    }

    private fun readConversationPreferencesRow(stream: JsonStream): ConversationPreferencesEntity {
        require(stream.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup row" }
        stream.beginObject()
        val defaults = ConversationPreferencesEntity()
        var singleton: Long? = null
        var timeoutMinutes = defaults.timeoutMinutes
        var stylePresetId = defaults.stylePresetId
        while (stream.hasNext()) {
            when (stream.nextName()) {
                "singleton" -> singleton = readStrictLong(stream, "singleton")
                "timeoutMinutes" -> if (!skipIfNull(stream)) timeoutMinutes = readStrictInt(stream, "timeoutMinutes")
                "stylePresetId" -> if (!skipIfNull(stream)) stylePresetId = readStrictString(stream, "stylePresetId")
                else -> stream.skipValue()
            }
        }
        stream.endObject()
        require(requireField(singleton, "singleton") == 1L) { "Invalid conversation preferences identity" }
        return ConversationPreferencesEntity(
            singleton = 1,
            timeoutMinutes = timeoutMinutes,
            stylePresetId = stylePresetId,
        )
    }

    private fun mergeTombstones(
        current: List<ErasedClientEntity>,
        imported: List<ErasedClientEntity>,
    ): List<ErasedClientEntity> {
        if (current.isEmpty() && imported.isEmpty()) return emptyList()
        val byClient = LinkedHashMap<String, ErasedClientEntity>(current.size + imported.size)
        for (item in current) {
            byClient[item.clientId] = item
        }
        for (item in imported) {
            val existing = byClient[item.clientId]
            if (existing == null || item.erasedAt < existing.erasedAt) {
                byClient[item.clientId] = item
            }
        }
        return byClient.values.toList()
    }

    private fun queryUserTables(sqlite: SupportSQLiteDatabase): List<String> {
        val tables = ArrayList<String>()
        sqlite.query(
            "SELECT name FROM sqlite_master " +
                "WHERE type = 'table' " +
                "AND name NOT IN ('android_metadata', 'room_master_table', 'sqlite_sequence') " +
                "AND name NOT LIKE 'sqlite_%' " +
                "ORDER BY name",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                tables.add(cursor.getString(0))
            }
        }
        return tables
    }

    private fun quoteIdentifier(name: String): String = "\"${name.replace("\"", "\"\"")}\""

    /**
     * Ordena tabelas para exclusão garantindo que toda tabela filha (com FK) seja limpa ANTES da
     * tabela pai (evita violação de `ON DELETE RESTRICT` como `products -> categories`).
     */
    private fun sortTablesForDeletion(sqlite: SupportSQLiteDatabase, tables: List<String>): List<String> {
        val tableSet = tables.toSet()
        val childrenByParent = HashMap<String, ArrayList<String>>()
        for (table in tables) {
            sqlite.query("PRAGMA foreign_key_list(${quoteIdentifier(table)})").use { cursor ->
                val parentCol = cursor.getColumnIndex("table")
                if (parentCol >= 0) {
                    while (cursor.moveToNext()) {
                        val parent = cursor.getString(parentCol)
                        if (parent != null && parent != table && parent in tableSet) {
                            childrenByParent.getOrPut(parent) { ArrayList() }.add(table)
                        }
                    }
                }
            }
        }
        val visited = HashSet<String>(tables.size)
        val ordered = ArrayList<String>(tables.size)
        fun visit(table: String) {
            if (!visited.add(table)) return
            val children = childrenByParent[table]
            if (children != null) {
                for (child in children) {
                    visit(child)
                }
            }
            ordered.add(table)
        }
        for (table in tables) {
            visit(table)
        }
        return ordered
    }

    private fun skipIfNull(stream: JsonStream): Boolean {
        if (stream.peek() == JsonToken.NULL) {
            stream.nextNull()
            return true
        }
        return false
    }

    private fun <T> requireField(value: T?, fieldName: String): T =
        value ?: throw IllegalArgumentException("Missing field: $fieldName")

    private fun readStrictString(stream: JsonStream, fieldName: String, allowBlank: Boolean = false): String {
        if (stream.peek() != JsonToken.STRING) {
            throw IllegalArgumentException("Invalid text field: $fieldName")
        }
        val value = stream.nextString()
        require(allowBlank || value.isNotBlank()) { "Invalid text field: $fieldName" }
        return value
    }

    private fun readOptionalText(stream: JsonStream, fieldName: String): String? =
        if (skipIfNull(stream)) null else readStrictString(stream, fieldName, allowBlank = true).takeIf { it.isNotBlank() }

    private fun readOptionalEpoch(stream: JsonStream, fieldName: String): Long? {
        if (skipIfNull(stream)) return null
        val value = readStrictLong(stream, fieldName)
        require(value >= 0L) { "Invalid date field: $fieldName" }
        return value
    }

    private fun readStrictLong(stream: JsonStream, fieldName: String): Long {
        if (stream.peek() != JsonToken.NUMBER) {
            throw IllegalArgumentException("Invalid integer field: $fieldName")
        }
        return stream.nextString().toLongOrNull()
            ?: throw IllegalArgumentException("Invalid integer field: $fieldName")
    }

    private fun readStrictInt(stream: JsonStream, fieldName: String): Int {
        val value = readStrictLong(stream, fieldName)
        require(value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "Integer out of range: $fieldName" }
        return value.toInt()
    }

    private fun readStrictFlag(stream: JsonStream, fieldName: String): Boolean = when (stream.peek()) {
        JsonToken.BOOLEAN -> stream.nextBoolean()
        JsonToken.NUMBER -> {
            val number = readStrictLong(stream, fieldName)
            require(number == 0L || number == 1L) { "Invalid boolean field: $fieldName" }
            number == 1L
        }
        else -> throw IllegalArgumentException("Invalid boolean field: $fieldName")
    }

    private fun utf8ByteLength(text: String): Long {
        var bytes = 0L
        var i = 0
        val length = text.length
        while (i < length) {
            val c = text[i].code
            when {
                c < 0x80 -> bytes += 1L
                c < 0x800 -> bytes += 2L
                c in 0xD800..0xDBFF && i + 1 < length && text[i + 1].code in 0xDC00..0xDFFF -> {
                    bytes += 4L
                    i += 1
                }
                else -> bytes += 3L
            }
            i += 1
        }
        return bytes
    }

    internal suspend fun erase(@Suppress("UNUSED_PARAMETER") context: Context? = null): RestoreCompletion = withContext(Dispatchers.IO) {
        DataMaintenanceLock.withMaintenance {
            db.withTransaction {
                val writable = db.openHelper.writableDatabase
                val tables = queryUserTables(writable)
                // A lápide do APAGAR fica: guarda só um id e uma data, e sem ela uma cópia antiga
                // restaurada depois do "Apagar dados" devolveria o cliente que pediu para ser apagado.
                for (name in sortTablesForDeletion(writable, tables).filter { it != "erased_clients" }) {
                    writable.execSQL("DELETE FROM ${quoteIdentifier(name)}")
                }
            }
            // Rebuild the file and then fold the write-ahead log into it, so deleted client data does not
            // linger in old pages. The rows are already gone at this point: a failure here (database busy)
            // must not surface as "your data was preserved", so it is best effort.
            // Must not be called from inside a caller's transaction (VACUUM would wait on its connection).
            val file = runCatching { db.openHelper.writableDatabase }.getOrNull()
            if (file != null) runCatching { if (!file.inTransaction()) file.execSQL("VACUUM") }
            if (file != null) runCatching { file.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() } }
            RestoreCompletion.COMPLETE
        }
    }
}
