package com.barberflow.app.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Banco 3 -> 4: a coluna `messaging_bindings.pausedAt` (a pausa da conversa volta sozinha 1 hora depois da última fala do
 * dono). O banco de "antes" é montado a partir do `3.json` SELADO, com conversas reais dentro: nenhuma linha se perde, as
 * pausas que já existem ganham 1 hora a partir da atualização e o resto fica em 0 (nunca volta sozinho).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PauseAutoResumeMigrationTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val name = "migration-pause-auto-resume.db"

    private val pausedChat = "wa:" + "1".repeat(64)
    private val unpausedChat = "wa:" + "2".repeat(64)
    private val blockedChat = "wa:" + "3".repeat(64)
    private val pausedUnlinkedChat = "wa:" + "4".repeat(64)
    private val waitingChat = "wa:" + "5".repeat(64)
    // Pedido da loja sem resposta que a 0.2.x pausou por limite (pause(needsAttention = true) deixa invalidStreak >= 3).
    private val limitedHandoffChat = "wa:" + "6".repeat(64)
    private val limitedHumanChat = "wa:" + "7".repeat(64)
    // Mesma pausa por limite, mas a sessão está num passo normal: não é pedido da loja, ganha a hora.
    private val limitedMenuChat = "wa:" + "8".repeat(64)

    private fun schemaFile(version: Int): File {
        val relative = "schemas/com.barberflow.app.data.AppDatabase/$version.json"
        return File(relative).takeIf { it.isFile } ?: File("android-app/$relative")
    }

    @Before fun setUp() {
        context.deleteDatabase(name)
    }

    @After fun tearDown() {
        context.deleteDatabase(name)
    }

    /** Cria o banco exatamente como a versão 3 o criava (SQL tirado do esquema selado). */
    private fun createVersion3(): SupportSQLiteOpenHelper {
        val schema = JSONObject(schemaFile(3).readText(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(3, schema.getInt("version"))
        val statements = ArrayList<String>()
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            statements += entity.getString("createSql").replace("\${TABLE_NAME}", table)
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    statements += indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table)
                }
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) statements += setup.getString(i)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        statements.forEach(db::execSQL)
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        helper.writableDatabase // força o onCreate
        return helper
    }

    private fun binding(
        db: SupportSQLiteDatabase,
        id: String,
        label: String,
        clientId: String?,
        paused: Int,
        lastSeenAt: Long,
        automationSince: Long,
        lastProcessedAt: Long,
        blocked: Int,
        invalidStreak: Int,
        attentionReason: String? = null,
        attentionAt: Long? = null,
    ) {
        db.execSQL(
            "INSERT INTO messaging_bindings(conversationId, displayLabel, clientId, paused, lastSeenAt, automationSince, " +
                "lastProcessedAt, blocked, invalidStreak, attentionReason, attentionAt) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            arrayOf<Any?>(id, label, clientId, paused, lastSeenAt, automationSince, lastProcessedAt, blocked, invalidStreak, attentionReason, attentionAt),
        )
    }

    private fun seedVersion3(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT INTO clients (id, name, phone, nameConfirmed, createdAt) VALUES ('c1', 'Maria', '34999990001', 1, 10)")
        db.execSQL("INSERT INTO clients (id, name, phone, nameConfirmed, createdAt) VALUES ('c2', 'Carlos', '34999990002', 1, 10)")
        db.execSQL("INSERT INTO clients (id, name, phone, nameConfirmed, createdAt) VALUES ('c3', 'Bloqueado', '34999990003', 1, 10)")
        db.execSQL("INSERT INTO clients (id, name, phone, nameConfirmed, createdAt) VALUES ('c5', 'Esperando', '34999990005', 1, 10)")
        binding(db, pausedChat, "Maria", "c1", 1, 1000L, 500L, 900L, 0, 2)
        binding(db, unpausedChat, "Carlos", "c2", 0, 2000L, 600L, 1900L, 0, 0)
        binding(db, blockedChat, "Bloqueado", "c3", 1, 3000L, 700L, 2900L, 1, 0)
        binding(db, pausedUnlinkedChat, "Sem Cliente", null, 1, 4000L, 800L, 3900L, 0, 3)
        // Pedido que está com a loja e ainda sem resposta: vínculo NÃO pausado, motivo HUMAN, sessão em HANDOFF.
        binding(db, waitingChat, "Esperando", "c5", 0, 5000L, 900L, 4900L, 0, 0, attentionReason = "HUMAN", attentionAt = 4800L)
        db.execSQL("INSERT INTO conversation_sessions (conversationId, clientId, step, updatedAt, orderKey) VALUES ('$waitingChat', 'c5', 'HANDOFF', 4800, 'ok-1')")
        // Pedido da loja ainda sem resposta que o limite por conversa pausou: pausado, invalidStreak >= 3, sessão HANDOFF/HUMAN.
        db.execSQL("INSERT INTO clients (id, name, phone, nameConfirmed, createdAt) VALUES ('c6', 'Limite Handoff', '34999990006', 1, 10)")
        db.execSQL("INSERT INTO clients (id, name, phone, nameConfirmed, createdAt) VALUES ('c7', 'Limite Human', '34999990007', 1, 10)")
        db.execSQL("INSERT INTO clients (id, name, phone, nameConfirmed, createdAt) VALUES ('c8', 'Limite Menu', '34999990008', 1, 10)")
        binding(db, limitedHandoffChat, "Limite Handoff", "c6", 1, 6000L, 1000L, 5900L, 0, 3, attentionReason = "HUMAN", attentionAt = 5800L)
        db.execSQL("INSERT INTO conversation_sessions (conversationId, clientId, step, updatedAt, orderKey) VALUES ('$limitedHandoffChat', 'c6', 'HANDOFF', 5800, 'ok-2')")
        binding(db, limitedHumanChat, "Limite Human", "c7", 1, 7000L, 1100L, 6900L, 0, 4)
        db.execSQL("INSERT INTO conversation_sessions (conversationId, clientId, step, updatedAt, orderKey) VALUES ('$limitedHumanChat', 'c7', 'HUMAN', 6800, 'ok-3')")
        binding(db, limitedMenuChat, "Limite Menu", "c8", 1, 8000L, 1200L, 7900L, 0, 3)
        db.execSQL("INSERT INTO conversation_sessions (conversationId, clientId, step, updatedAt, orderKey) VALUES ('$limitedMenuChat', 'c8', 'MAIN_MENU', 7800, 'ok-4')")
    }

    private fun columns(db: SupportSQLiteDatabase, table: String): List<String> =
        db.query("PRAGMA table_info($table)").use { c ->
            val names = ArrayList<String>()
            while (c.moveToNext()) names += c.getString(c.getColumnIndexOrThrow("name"))
            names
        }

    private fun pausedAtOf(db: SupportSQLiteDatabase, id: String): Long =
        db.query("SELECT pausedAt FROM messaging_bindings WHERE conversationId = ?", arrayOf<Any>(id)).use { c ->
            assertTrue(c.moveToFirst())
            c.getLong(0)
        }

    @Test
    fun `v3 migration gives existing unblocked pauses one hour from the update and keeps zero for unpaused and blocked`() = runBlocking {
        val v3 = createVersion3()
        seedVersion3(v3.writableDatabase)
        assertFalse("pausedAt" in columns(v3.writableDatabase, "messaging_bindings"))
        v3.close()

        val before = System.currentTimeMillis()
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .build()
        try {
            assertEquals(4, db.openHelper.readableDatabase.version)
            val after = System.currentTimeMillis()
            val expectedRange = (before - 1_000L)..(after + 1_000L)

            val paused = requireNotNull(db.dao().messagingBinding(pausedChat))
            assertTrue("pausa existente deve receber 1h a partir da atualização; veio ${paused.pausedAt}", paused.pausedAt in expectedRange)
            assertEquals("Maria", paused.displayLabel)
            assertEquals("c1", paused.clientId)
            assertTrue(paused.paused)
            assertFalse(paused.blocked)
            assertEquals(1000L, paused.lastSeenAt)
            assertEquals(500L, paused.automationSince)
            assertEquals(900L, paused.lastProcessedAt)
            assertEquals(2, paused.invalidStreak)

            val pausedUnlinked = requireNotNull(db.dao().messagingBinding(pausedUnlinkedChat))
            assertTrue(pausedUnlinked.pausedAt in expectedRange)
            assertEquals("Sem Cliente", pausedUnlinked.displayLabel)
            assertNull(pausedUnlinked.clientId)
            assertTrue(pausedUnlinked.paused)
            assertEquals(3, pausedUnlinked.invalidStreak)

            val unpaused = requireNotNull(db.dao().messagingBinding(unpausedChat))
            assertEquals(0L, unpaused.pausedAt)
            assertFalse(unpaused.paused)
            assertEquals("Carlos", unpaused.displayLabel)
            assertEquals(600L, unpaused.automationSince)

            val blocked = requireNotNull(db.dao().messagingBinding(blockedChat))
            assertEquals(0L, blocked.pausedAt)
            assertTrue(blocked.paused)
            assertTrue(blocked.blocked)

            // O caso que dói: pedido que está com a loja e ainda sem resposta não ganha hora, e a sessão continua intacta.
            val waiting = requireNotNull(db.dao().messagingBinding(waitingChat))
            assertEquals(0L, waiting.pausedAt)
            assertFalse(waiting.paused)
            assertEquals("HUMAN", waiting.attentionReason)
            assertEquals(4800L, waiting.attentionAt)
            assertEquals("HANDOFF", db.dao().conversation(waitingChat)?.step)

            // O que dói de verdade: pausa por limite da 0.2.x sobre pedido da loja sem resposta continua permanente (0),
            // senão uma hora depois da atualização o robô voltaria e responderia por cima do pedido.
            val limitedHandoff = requireNotNull(db.dao().messagingBinding(limitedHandoffChat))
            assertEquals("pausa por limite sobre pedido da loja (HANDOFF) não ganha hora", 0L, limitedHandoff.pausedAt)
            assertTrue(limitedHandoff.paused)
            assertEquals(3, limitedHandoff.invalidStreak)
            assertEquals("HUMAN", limitedHandoff.attentionReason)
            assertEquals("HANDOFF", db.dao().conversation(limitedHandoffChat)?.step)
            val limitedHuman = requireNotNull(db.dao().messagingBinding(limitedHumanChat))
            assertEquals("passo legado HUMAN também fica permanente", 0L, limitedHuman.pausedAt)
            assertTrue(limitedHuman.paused)
            assertEquals("HUMAN", db.dao().conversation(limitedHumanChat)?.step)
            // Pausa por limite fora de pedido da loja ganha a hora normalmente.
            val limitedMenu = requireNotNull(db.dao().messagingBinding(limitedMenuChat))
            assertTrue("limite em conversa normal ganha 1h; veio ${limitedMenu.pausedAt}", limitedMenu.pausedAt in expectedRange)

            assertEquals("nenhuma linha some", 8, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM messaging_bindings").use { it.moveToFirst(); it.getInt(0) })
        } finally {
            db.close()
        }
    }

    @Test
    fun `running the migration twice does not stamp again and does not touch data`() {
        val v3 = createVersion3()
        val sqlite = v3.writableDatabase
        seedVersion3(sqlite)

        AppMigrations.MIGRATION_3_4.migrate(sqlite)
        val firstStamp = pausedAtOf(sqlite, pausedChat)
        assertTrue("a primeira passada carimba a pausa existente", firstStamp > 0L)

        // Depois da migração o app já está gravando: uma pausa com hora própria e uma pausa permanente (0).
        sqlite.execSQL("UPDATE messaging_bindings SET pausedAt = 123 WHERE conversationId = '$pausedChat'")
        sqlite.execSQL("UPDATE messaging_bindings SET paused = 1, pausedAt = 0 WHERE conversationId = '$unpausedChat'")

        AppMigrations.MIGRATION_3_4.migrate(sqlite)

        assertEquals("a segunda passada não reescreve a hora", 123L, pausedAtOf(sqlite, pausedChat))
        assertEquals("a segunda passada não transforma pausa permanente em pausa de 1 hora", 0L, pausedAtOf(sqlite, unpausedChat))
        assertEquals(1, columns(sqlite, "messaging_bindings").count { it == "pausedAt" })
        sqlite.query("SELECT displayLabel, clientId FROM messaging_bindings WHERE conversationId = ?", arrayOf<Any>(pausedChat)).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Maria", c.getString(0))
            assertEquals("c1", c.getString(1))
        }
        v3.close()
    }

    @Test
    fun `database with no conversations migrates and opens`() = runBlocking {
        val v3 = createVersion3()
        v3.close()
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .build()
        try {
            assertEquals(4, db.openHelper.readableDatabase.version)
            assertNull(db.dao().messagingBinding(pausedChat))
        } finally {
            db.close()
        }
    }

    @Test
    fun `fresh install creates the same messaging_bindings columns as the sealed 4 json`() {
        val schema = JSONObject(schemaFile(4).readText(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(4, schema.getInt("version"))
        val fresh = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val cols = columns(fresh.openHelper.writableDatabase, "messaging_bindings")
            assertTrue("pausedAt" in cols)
            val entity = (0 until schema.getJSONArray("entities").length())
                .map { schema.getJSONArray("entities").getJSONObject(it) }
                .first { it.getString("tableName") == "messaging_bindings" }
            val declared = (0 until entity.getJSONArray("fields").length())
                .map { entity.getJSONArray("fields").getJSONObject(it).getString("columnName") }
            assertEquals(declared.toSet(), cols.toSet())
        } finally {
            fresh.close()
        }
    }
}
