package com.barberflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.CategoryEntity
import com.barberflow.app.adega.data.ErasedClientEntity
import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.adega.data.OrderEventEntity
import com.barberflow.app.adega.data.OrderItemEntity
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.PAUSE_AUTO_RESUME_MS
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BackupHardeningAndBatchRestoreTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private class TrackingInputStream(
        private val delegate: InputStream,
        private val closeFailure: IOException? = null,
    ) : InputStream() {
        var closeCalls: Int = 0
            private set

        override fun read(): Int = delegate.read()

        override fun read(b: ByteArray, off: Int, len: Int): Int = delegate.read(b, off, len)

        override fun close() {
            closeCalls += 1
            delegate.close()
            if (closeFailure != null) {
                throw closeFailure
            }
        }
    }

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    private suspend fun seedBasic(db: AppDatabase) {
        db.catalog().upsertCategory(CategoryEntity("cat-1", "Marmitas", sortOrder = 1, active = true))
        db.dao().saveClient(ClientEntity("client", "Pessoa fictícia", "+5511999999999"))
        db.restaurante().salvar(RestauranteEntity(singleton = 1, enderecoDaCasa = "Rua das Flores, 10"))
        db.dao().saveSettings(BotSettingsEntity())
    }

    @Test
    fun `single UTF-8 BOM is accepted and double UTF-8 BOM is rejected across stream and string entry points`() = withDatabase { db ->
        seedBasic(db)
        val transfer = LocalDataTransfer(db, context = context)
        val valid = transfer.exportJson()
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val singleBomBytes = bom + valid.toByteArray(Charsets.UTF_8)
        val doubleBomBytes = bom + bom + valid.toByteArray(Charsets.UTF_8)

        assertEquals(valid, LocalDataTransfer.readBackupStream(ByteArrayInputStream(singleBomBytes)))
        assertEquals("\uFEFF$valid", LocalDataTransfer.readBackupStream(ByteArrayInputStream(doubleBomBytes)))

        transfer.validateBackup("\uFEFF$valid")
        transfer.validateBackupStream(ByteArrayInputStream(singleBomBytes))

        transfer.erase()
        assertTrue(db.dao().clients().first().isEmpty())

        transfer.restoreStream(ByteArrayInputStream(singleBomBytes))
        assertEquals("Pessoa fictícia", db.dao().client("client")?.name)

        val validateErr = runCatching { transfer.validateBackup("\uFEFF\uFEFF$valid") }.exceptionOrNull() as? BackupValidationException
        assertEquals(BackupValidationError.NOT_RANGO_EM_DIA, validateErr?.error)

        val streamErr = runCatching { transfer.validateBackupStream(ByteArrayInputStream(doubleBomBytes)) }.exceptionOrNull() as? BackupValidationException
        assertEquals(BackupValidationError.NOT_RANGO_EM_DIA, streamErr?.error)

        val restoreErr = runCatching { transfer.restoreStream(ByteArrayInputStream(doubleBomBytes)) }.exceptionOrNull() as? BackupValidationException
        assertEquals(BackupValidationError.NOT_RANGO_EM_DIA, restoreErr?.error)
    }

    @Test
    fun `invalid UTF-8 bytes and unpaired UTF-16 surrogates fail closed as CORRUPTED_DATA while valid emoji passes`() = withDatabase { db ->
        seedBasic(db)
        val transfer = LocalDataTransfer(db, context = context)
        val exported = transfer.exportJson()
        val marker = "\"Pessoa fictícia\""
        assertTrue(marker in exported)

        // Bytes UTF-8 malformados devem falhar fechado em readBackupStream e validateBackupStream.
        val badUtf8 = byteArrayOf(0xC3.toByte(), 0x28.toByte())
        val readErr = runCatching { LocalDataTransfer.readBackupStream(ByteArrayInputStream(badUtf8)) }.exceptionOrNull() as? BackupValidationException
        assertEquals(BackupValidationError.CORRUPTED_DATA, readErr?.error)
        val streamUtf8Err = runCatching { transfer.validateBackupStream(ByteArrayInputStream(badUtf8)) }.exceptionOrNull() as? BackupValidationException
        assertEquals(BackupValidationError.CORRUPTED_DATA, streamUtf8Err?.error)

        // Controle positivo: par surrogate válido (emoji 😀).
        val validEmoji = exported.replace(marker, "\"Cliente \\uD83D\\uDE00\"")
        transfer.validateBackup(validEmoji)

        val invalidSurrogates = listOf(
            exported.replace(marker, "\"Cliente \\uD800\""),
            exported.replace(marker, "\"Cliente \\uDC00\""),
            exported.replace(marker, "\"Cliente \\uD83D X\""),
            exported.replace(marker, "\"Cliente \\uDC00\\uD800\""),
        )
        for (badJson in invalidSurrogates) {
            val err = runCatching { transfer.validateBackup(badJson) }.exceptionOrNull() as? BackupValidationException
            assertEquals(BackupValidationError.CORRUPTED_DATA, err?.error)
        }
    }

    @Test
    fun `validateBackupStream and restoreStream close input stream once on success error OOM and close failure`() = withDatabase { db ->
        seedBasic(db)
        val transfer = LocalDataTransfer(db, context = context)
        val validBytes = transfer.exportJson().toByteArray(Charsets.UTF_8)

        val okStream = TrackingInputStream(ByteArrayInputStream(validBytes))
        transfer.validateBackupStream(okStream)
        assertEquals(1, okStream.closeCalls)

        val corruptedStream = TrackingInputStream(ByteArrayInputStream("""{"application":"Rango em Dia",}""".toByteArray(Charsets.UTF_8)))
        val corruptedErr = runCatching { transfer.validateBackupStream(corruptedStream) }.exceptionOrNull() as? BackupValidationException
        assertEquals(BackupValidationError.CORRUPTED_DATA, corruptedErr?.error)
        assertEquals(1, corruptedStream.closeCalls)

        val oomStream = TrackingInputStream(
            object : InputStream() {
                override fun read(): Int = throw OutOfMemoryError("simulated OOM")
                override fun read(b: ByteArray, off: Int, len: Int): Int = throw OutOfMemoryError("simulated OOM")
            },
        )
        val oomErr = runCatching { transfer.validateBackupStream(oomStream) }.exceptionOrNull() as? BackupValidationException
        assertEquals(BackupValidationError.OUT_OF_MEMORY, oomErr?.error)
        assertEquals(1, oomStream.closeCalls)

        val closeFailStream = TrackingInputStream(ByteArrayInputStream(validBytes), closeFailure = IOException("close error"))
        val closeFailErr = runCatching { transfer.validateBackupStream(closeFailStream) }.exceptionOrNull() as? BackupValidationException
        assertEquals(BackupValidationError.READ_FAILED, closeFailErr?.error)
        assertEquals(1, closeFailStream.closeCalls)

        val restoreStream = TrackingInputStream(ByteArrayInputStream(validBytes))
        transfer.restoreStream(restoreStream)
        assertEquals(1, restoreStream.closeCalls)
    }

    @Test
    fun `pre-1970 exportedAt is rejected while epoch zero is accepted and pausedAt after exportedAtMs does not underflow`() = withDatabase { db ->
        seedBasic(db)
        val dao = db.dao()
        dao.saveClient(ClientEntity("c-futuro", "Cliente Futuro", "+5511999990001"))
        dao.saveClient(ClientEntity("c-max", "Cliente Máximo", "+5511999990002"))
        dao.saveClient(ClientEntity("c-vencida", "Cliente Vencida", "+5511999990003"))

        val exportMs = Instant.parse("2026-12-20T12:00:00Z").toEpochMilli()
        val restoreMs = exportMs + 60_000L
        val chatFuturo = "wa:" + "a1".repeat(32)
        val chatMax = "wa:" + "b2".repeat(32)
        val chatVencida = "wa:" + "c3".repeat(32)

        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatFuturo,
                displayLabel = "Cliente Futuro",
                clientId = "c-futuro",
                paused = true,
                lastSeenAt = exportMs - 1_000L,
                pausedAt = exportMs + 60_000L,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatMax,
                displayLabel = "Cliente Máximo",
                clientId = "c-max",
                paused = true,
                lastSeenAt = 0L,
                pausedAt = Long.MAX_VALUE,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatVencida,
                displayLabel = "Cliente Vencida",
                clientId = "c-vencida",
                paused = true,
                lastSeenAt = exportMs - PAUSE_AUTO_RESUME_MS,
                pausedAt = exportMs - PAUSE_AUTO_RESUME_MS,
            ),
        )

        val baseJson = LocalDataTransfer(db, now = { exportMs }, context = context).exportJson()
        for (preEpoch in listOf("1969-12-31T23:59:59.999Z", "1969-01-01T00:00:00Z", "-0001-01-01T00:00:00Z")) {
            val bad = JSONObject(baseJson).put("exportedAt", preEpoch).toString()
            val err = runCatching { LocalDataTransfer(db, context = context).restoreJson(bad) }.exceptionOrNull() as? BackupValidationException
            assertEquals("deveria recusar $preEpoch", BackupValidationError.CORRUPTED_DATA, err?.error)
        }

        // Epoch 0 com pausedAt = Long.MAX_VALUE não pode dar underflow.
        val epochZeroJson = JSONObject(baseJson).put("exportedAt", "1970-01-01T00:00:00Z").toString()
        LocalDataTransfer(db, now = { restoreMs }, context = context).restoreJson(epochZeroJson)
        val maxRestored = requireNotNull(dao.messagingBinding(chatMax))
        assertTrue(maxRestored.paused)
        assertEquals(restoreMs, maxRestored.pausedAt)

        // Restore normal: futuro continua pausado, vencida volta ativa.
        LocalDataTransfer(db, now = { restoreMs }, context = context).restoreJson(baseJson)
        val futuro = requireNotNull(dao.messagingBinding(chatFuturo))
        assertTrue(futuro.paused)
        assertEquals(restoreMs, futuro.pausedAt)

        val vencida = requireNotNull(dao.messagingBinding(chatVencida))
        assertFalse(vencida.paused)
        assertEquals(0L, vencida.pausedAt)
    }

    @Test
    fun `batch restore handles over 1200 records preserving Rango entities and LGPD tombstones and rejects duplicate row fields`() = withDatabase { db ->
        val nowMs = 1_750_000_000_000L
        db.catalog().upsertCategory(CategoryEntity("cat-1", "Marmitas", sortOrder = 1, active = true))
        db.restaurante().salvar(RestauranteEntity(singleton = 1, enderecoDaCasa = "Av. Central, 42", pausadaAte = RestauranteEntity.ATE_EU_VOLTAR))
        db.dao().saveSettings(BotSettingsEntity())

        // Mais de 1.200 linhas (> 2 lotes de 500) entre clientes, pedidos, itens, eventos e lápides LGPD.
        val clients = (1..620).map { i -> ClientEntity("cli-$i", "Cliente $i", "+55119999${i.toString().padStart(5, '0')}") }
        db.dao().saveClients(clients)
        val orders = (1..620).map { i ->
            OrderEntity(
                id = "ord-$i",
                orderNumber = i,
                clientId = "cli-$i",
                conversationId = null,
                status = OrderStatus.DELIVERED.name,
                subtotalCents = 2500L,
                depositTotalCents = 0L,
                deliveryFeeCents = 500L,
                totalCents = 3000L,
                paymentMethod = PaymentMethod.PIX.name,
                cashChangeForCents = null,
                pixPrepayRequired = false,
                neighborhoodId = null,
                neighborhoodName = "Centro",
                deliveryAddress = "Rua $i",
                deliveryReference = "",
                hasLocationPin = false,
                customerNameSnapshot = "Cliente $i",
                customerPhoneSnapshot = "",
                isNewCustomer = false,
                containsAlcohol = false,
                age18ConfirmedAt = null,
                needsBottleExchange = false,
                estimatedDeliveryLabel = "30-45 min",
                createdAt = nowMs - (620 - i) * 1_000L,
                deliveredAt = nowMs - (620 - i) * 1_000L + 500L,
            )
        }
        db.orders().insertOrders(orders)
        val items = (1..620).map { i ->
            OrderItemEntity(
                id = "item-$i",
                orderId = "ord-$i",
                productId = null,
                variantId = null,
                productNameSnapshot = "Marmita P",
                variantLabelSnapshot = "P",
                temperature = Temperature.NONE.name,
                quantity = 1,
                unitPriceCents = 2500L,
                lineTotalCents = 2500L,
                isAlcoholicSnapshot = false,
                hasReturnableDepositSnapshot = false,
                customerBringsDeposit = null,
                depositUnitCentsSnapshot = 0L,
                depositLineTotalCents = 0L,
            )
        }
        db.orders().insertItems(items)
        val events = (1..620).map { i ->
            OrderEventEntity(
                id = "ev-$i",
                kind = "ORDER_CREATED",
                orderId = "ord-$i",
                occurredAt = nowMs - (620 - i) * 1_000L,
            )
        }
        db.orders().insertEvents(events)
        db.adegaCustomers().insertErasedClients(listOf(ErasedClientEntity("cli-1", erasedAt = nowMs - 10_000L)))

        val transfer = LocalDataTransfer(db, now = { nowMs }, context = context)
        val exported = transfer.exportJson()

        // Campo duplicado em linha JSON deve ser rejeitado (reuso de rowSeenKeys).
        val duplicateFieldJson = exported.replace("\"name\":\"Cliente 2\"", "\"name\":\"Cliente 2\",\"name\":\"Outro\"")
        val dupErr = runCatching { transfer.validateBackup(duplicateFieldJson) }.exceptionOrNull() as? BackupValidationException
        assertEquals(BackupValidationError.CORRUPTED_DATA, dupErr?.error)

        val targetDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            // Lápide pré-existente no destino sobrevive e é reaplicada na restauração em lotes.
            targetDb.adegaCustomers().insertErasedClient(ErasedClientEntity("cli-2", erasedAt = nowMs - 5_000L))
            LocalDataTransfer(targetDb, now = { nowMs + 1_000L }, context = context).restoreJson(exported)

            assertEquals(620, targetDb.dao().clients().first().size)
            assertNotNull(targetDb.dao().client("cli-620"))
            assertNotNull(targetDb.orders().order("ord-620"))
            assertEquals(1, targetDb.orders().items("ord-620").size)
            assertEquals(1, targetDb.orders().eventsForOrder("ord-620").size)
            assertEquals(RestauranteEntity.ATE_EU_VOLTAR, targetDb.restaurante().casa()?.pausadaAte)
            // Clientes com lápide LGPD (da cópia e do destino) voltam anonimizados.
            assertNotNull(targetDb.dao().client("cli-1")?.anonymizedAt)
            assertNotNull(targetDb.dao().client("cli-2")?.anonymizedAt)
            assertNull(targetDb.dao().client("cli-3")?.anonymizedAt)
        } finally {
            targetDb.close()
        }
    }
}
