package com.barberflow.app.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Banco 7 -> 8: coluna `outbox.createdAt` (0 = linha antiga sem data) e índices em `outbox` e `messaging_bindings`.
 * O banco v7 é montado a partir do `7.json` selado, garantindo preservação de dados e uso dos índices no SQLite.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class IndicesAndOutboxCreatedAtMigrationTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val name = "migration-indices-outbox.db"

    private val chatA = "wa:" + "1".repeat(64)
    private val chatB = "wa:" + "2".repeat(64)

    @Before fun setUp() {
        context.deleteDatabase(name)
    }

    @After fun tearDown() {
        context.deleteDatabase(name)
    }

    private fun schemaFile(version: Int): File {
        val relative = "schemas/com.barberflow.app.data.AppDatabase/$version.json"
        return File(relative).takeIf { it.isFile } ?: File("android-app/$relative")
    }

    private fun createVersion7(): SupportSQLiteOpenHelper {
        val schema = JSONObject(schemaFile(7).readText(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(7, schema.getInt("version"))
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
                .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        statements.forEach(db::execSQL)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        helper.writableDatabase
        return helper
    }

    private fun seedVersion7(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT INTO clients (id, name, phone, nameConfirmed, createdAt) VALUES ('cli-1', 'Maria', '34999990001', 1, 1000)")
        db.execSQL(
            "INSERT INTO messaging_bindings (conversationId, displayLabel, clientId, paused, lastSeenAt, automationSince, lastProcessedAt, blocked, invalidStreak, pausedAt) " +
                "VALUES ('$chatA', 'Maria', 'cli-1', 0, 2000, 1500, 1900, 0, 0, 0)",
        )
        db.execSQL(
            "INSERT INTO messaging_bindings (conversationId, displayLabel, clientId, paused, lastSeenAt, automationSince, lastProcessedAt, blocked, invalidStreak, pausedAt) " +
                "VALUES ('$chatB', 'Bloqueado', 'cli-1', 1, 2100, 0, 0, 1, 0, 0)",
        )
        db.execSQL(
            "INSERT INTO outbox (id, conversationId, body, deduplicationKey, state, attempts, nextAttemptAt) " +
                "VALUES ('reply:1', '$chatA', 'Olá!', 'reply:1', 'SENT', 1, 2050)",
        )
        db.execSQL(
            "INSERT INTO outbox (id, conversationId, body, deduplicationKey, state, attempts, nextAttemptAt) " +
                "VALUES ('reply:2', '$chatA', 'Confirmado', 'confirm:2|o:ord-1', 'PENDING', 0, 0)",
        )
        db.execSQL("INSERT INTO inbound_events (eventKey, receivedAt) VALUES ('${"a".repeat(64)}', 1800)")
        db.execSQL("INSERT INTO inbound_events (eventKey, receivedAt) VALUES ('solta:$chatA', 1850)")
    }

    private fun columns(db: SupportSQLiteDatabase, table: String): List<String> =
        db.query("PRAGMA table_info(`$table`)").use { c ->
            val out = ArrayList<String>()
            while (c.moveToNext()) out += c.getString(c.getColumnIndexOrThrow("name"))
            out
        }

    private fun indexNames(db: SupportSQLiteDatabase, table: String): Set<String> =
        db.query("PRAGMA index_list(`$table`)").use { c ->
            val out = LinkedHashSet<String>()
            val idx = c.getColumnIndexOrThrow("name")
            while (c.moveToNext()) out += c.getString(idx)
            out
        }

    private fun indexColumns(db: SupportSQLiteDatabase, indexName: String): List<String> =
        db.query("PRAGMA index_info(`$indexName`)").use { c ->
            val out = ArrayList<String>()
            val idx = c.getColumnIndexOrThrow("name")
            while (c.moveToNext()) out += c.getString(idx)
            out
        }

    private fun explainQueryPlan(db: SupportSQLiteDatabase, sql: String, args: Array<Any>): String =
        db.query("EXPLAIN QUERY PLAN $sql", args).use { c ->
            val detailIdx = c.getColumnIndex("detail").takeIf { it >= 0 } ?: (c.columnCount - 1)
            buildList {
                while (c.moveToNext()) add(c.getString(detailIdx))
            }.joinToString("\n")
        }

    @Test
    fun `migracao 7 para 8 preserva dados cria createdAt e os tres indices`() = runBlocking {
        val v7 = createVersion7()
        seedVersion7(v7.writableDatabase)
        assertFalse("createdAt" in columns(v7.writableDatabase, "outbox"))
        assertFalse("index_outbox_conversationId_state" in indexNames(v7.writableDatabase, "outbox"))
        assertFalse("index_outbox_state" in indexNames(v7.writableDatabase, "outbox"))
        assertFalse("index_messaging_bindings_clientId" in indexNames(v7.writableDatabase, "messaging_bindings"))
        v7.close()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val sqlite = db.openHelper.writableDatabase
            assertEquals(8, sqlite.version)
            assertTrue("createdAt" in columns(sqlite, "outbox"))

            val outboxIndices = indexNames(sqlite, "outbox")
            assertTrue("index_outbox_deduplicationKey" in outboxIndices)
            assertTrue("index_outbox_conversationId_state" in outboxIndices)
            assertTrue("index_outbox_state" in outboxIndices)
            assertEquals(listOf("conversationId", "state"), indexColumns(sqlite, "index_outbox_conversationId_state"))
            assertEquals(listOf("state"), indexColumns(sqlite, "index_outbox_state"))

            val bindingIndices = indexNames(sqlite, "messaging_bindings")
            assertTrue("index_messaging_bindings_clientId" in bindingIndices)
            assertEquals(listOf("clientId"), indexColumns(sqlite, "index_messaging_bindings_clientId"))

            // Dados pré-existentes intactos e linhas antigas da outbox com createdAt = 0.
            val sent = requireNotNull(db.dao().outboxMessage("reply:1"))
            assertEquals("SENT", sent.state)
            assertEquals(2050L, sent.nextAttemptAt)
            assertEquals(0L, sent.createdAt)
            val pending = requireNotNull(db.dao().outboxMessage("reply:2"))
            assertEquals("PENDING", pending.state)
            assertEquals(0L, pending.createdAt)
            assertEquals(listOf(chatA), db.dao().bindingsForClient("cli-1").map { it.conversationId })
            assertEquals(1800L, db.dao().inboundEventAt("a".repeat(64)))
            assertEquals(1850L, db.dao().inboundEventAt("solta:$chatA"))

            // Novas linhas gravam createdAt normalmente.
            assertTrue(db.dao().enqueue(OutboxEntity("reply:3", chatA, "Nova", "reply:3", createdAt = 9_999L)) != -1L)
            assertEquals(9_999L, db.dao().outboxMessage("reply:3")?.createdAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun `rodar migracao 7 para 8 duas vezes e idempotente e nao altera dados`() {
        val v7 = createVersion7()
        val sqlite = v7.writableDatabase
        seedVersion7(sqlite)

        AppMigrations.MIGRATION_7_8.migrate(sqlite)
        sqlite.execSQL("UPDATE outbox SET createdAt = 5555 WHERE id = 'reply:1'")
        AppMigrations.MIGRATION_7_8.migrate(sqlite)

        sqlite.query("SELECT createdAt, body FROM outbox WHERE id = 'reply:1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(5555L, c.getLong(0))
            assertEquals("Olá!", c.getString(1))
        }
        assertEquals(1, columns(sqlite, "outbox").count { it == "createdAt" })
        assertTrue("index_outbox_conversationId_state" in indexNames(sqlite, "outbox"))
        assertTrue("index_outbox_state" in indexNames(sqlite, "outbox"))
        assertTrue("index_messaging_bindings_clientId" in indexNames(sqlite, "messaging_bindings"))
        v7.close()
    }

    @Test
    fun `explain query plan usa indice em outboxForConversation pendingOutboxForConversation e bindingsForClient`() = runBlocking {
        val v7 = createVersion7()
        seedVersion7(v7.writableDatabase)
        v7.close()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val sqlite = db.openHelper.readableDatabase
            assertNotNull(db.dao().outboxMessage("reply:1"))

            val planOutboxForConversation = explainQueryPlan(
                sqlite,
                "SELECT * FROM outbox WHERE conversationId=? ORDER BY rowid DESC LIMIT MIN(MAX(?,0),100)",
                arrayOf<Any>(chatA, 30),
            )
            assertTrue(
                "esperava uso do índice index_outbox_conversationId_state; veio:\n$planOutboxForConversation",
                planOutboxForConversation.contains("USING INDEX index_outbox_conversationId_state"),
            )
            assertFalse("não pode varrer outbox inteira:\n$planOutboxForConversation", planOutboxForConversation.contains("SCAN TABLE outbox") || planOutboxForConversation.contains("SCAN outbox"))

            val planPendingOutbox = explainQueryPlan(
                sqlite,
                "SELECT * FROM outbox WHERE conversationId=? AND state='PENDING' ORDER BY rowid LIMIT 100",
                arrayOf<Any>(chatA),
            )
            assertTrue(
                "esperava uso do índice index_outbox_conversationId_state; veio:\n$planPendingOutbox",
                planPendingOutbox.contains("USING INDEX index_outbox_conversationId_state"),
            )
            assertFalse("não pode varrer outbox inteira:\n$planPendingOutbox", planPendingOutbox.contains("SCAN TABLE outbox") || planPendingOutbox.contains("SCAN outbox"))

            val planBindingsForClient = explainQueryPlan(
                sqlite,
                "SELECT * FROM messaging_bindings WHERE clientId=? AND blocked = 0",
                arrayOf<Any>("cli-1"),
            )
            assertTrue(
                "esperava uso do índice index_messaging_bindings_clientId; veio:\n$planBindingsForClient",
                planBindingsForClient.contains("USING INDEX index_messaging_bindings_clientId"),
            )
            val planPedidosDoDia = explainQueryPlan(sqlite, "SELECT * FROM orders WHERE id IN (SELECT id FROM orders WHERE createdAt >= ? UNION SELECT id FROM orders WHERE acceptedAt >= ? " +
                "UNION SELECT id FROM orders WHERE deliveredAt >= ? UNION SELECT id FROM orders WHERE cancelledAt >= ?) ORDER BY createdAt DESC, orderNumber DESC", arrayOf<Any>(1L, 1L, 1L, 1L))
            for (data in listOf("createdAt", "acceptedAt", "deliveredAt", "cancelledAt")) {
                assertTrue("esperava o índice de $data; veio:\n$planPedidosDoDia", planPedidosDoDia.contains("index_orders_$data"))
            }
            assertFalse("não pode varrer orders inteira:\n$planPedidosDoDia", planPedidosDoDia.contains("SCAN TABLE orders") || planPedidosDoDia.contains("SCAN orders"))

            assertFalse(
                "não pode varrer messaging_bindings inteira:\n$planBindingsForClient",
                planBindingsForClient.contains("SCAN TABLE messaging_bindings") || planBindingsForClient.contains("SCAN messaging_bindings"),
            )
        } finally {
            db.close()
        }
    }
}
