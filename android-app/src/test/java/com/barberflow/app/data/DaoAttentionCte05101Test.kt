package com.barberflow.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.conversationStatusCounts
import com.barberflow.app.messaging.evaluateStatusAttentionRows
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Cobertura da reescrita CTE/UNION + soma disjunta `blocked < 0` + `blocked > 0` em
 * [ClientesDao.robotStatusAttentionRows], preservando `HUMAN`, `HANDOFF`, `attentionReason` e `attentionAt`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DaoAttentionCte05101Test {
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val t0 = 1_750_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        db.openHelper.writableDatabase
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun binding(
        id: String,
        clientId: String? = "c-$id",
        paused: Boolean = false,
        blocked: Boolean = false,
        invalidStreak: Int = 0,
        pausedAt: Long = 0L,
        attentionReason: String? = null,
        attentionAt: Long? = null,
    ) = MessagingBindingEntity(
        conversationId = id,
        displayLabel = "Label-$id",
        clientId = clientId,
        paused = paused,
        lastSeenAt = t0,
        blocked = blocked,
        invalidStreak = invalidStreak,
        pausedAt = pausedAt,
        attentionReason = attentionReason,
        attentionAt = attentionAt,
    )

    private fun session(
        id: String,
        step: String,
        clientId: String = "c-$id",
    ) = ConversationSessionEntity(
        conversationId = id,
        clientId = clientId,
        step = step,
        updatedAt = t0,
        orderKey = "ord-$id",
    )

    @Test(timeout = 30_000)
    fun `tabela vazia e apenas bloqueados com valores crus nao-zero retornam contagem exata`() = runBlocking {
        val emptyRows = db.clientesDao().robotStatusAttentionRows(OperationalMessageProcessor.LOOP_BREAKER_LIMIT)
        assertEquals(1, emptyRows.size)
        assertTrue(emptyRows.single().blocked)
        assertEquals(0, emptyRows.single().rowCount)

        val sql = db.openHelper.writableDatabase
        for ((idx, rawBlocked) in listOf(1, 2, -1, -5, 999).withIndex()) {
            sql.execSQL(
                "INSERT INTO messaging_bindings (conversationId, displayLabel, clientId, paused, lastSeenAt, " +
                    "automationSince, lastProcessedAt, blocked, invalidStreak, pausedAt) " +
                    "VALUES ('blk-$idx', 'B$idx', 'c-blk', 1, $t0, 0, 0, $rawBlocked, 9, $t0)",
            )
        }
        sql.execSQL(
            "INSERT INTO conversation_sessions (conversationId, clientId, step, updatedAt, orderKey) " +
                "VALUES ('blk-0', 'c-blk', 'HANDOFF', $t0, 'ord-blk-0')",
        )

        val blockedOnly = db.clientesDao().robotStatusAttentionRows(OperationalMessageProcessor.LOOP_BREAKER_LIMIT)
        assertEquals(1, blockedOnly.size)
        assertTrue(blockedOnly.single().blocked)
        assertEquals(5, blockedOnly.single().rowCount)
    }

    @Test(timeout = 30_000)
    fun `deduplica conversa presente nos 3 ramos, preserva HANDOFF HUMAN attention e ignora clientId nulo`() = runBlocking {
        val limit = OperationalMessageProcessor.LOOP_BREAKER_LIMIT
        val bindings = listOf(
            binding("act-normal", clientId = "c-normal"),
            binding("null-1", clientId = null),
            binding("null-2", clientId = null),
            binding("paused-only", clientId = "c-p1", paused = true, pausedAt = t0 - 5_000L),
            binding("streak-only", clientId = "c-s1", invalidStreak = limit),
            binding("human-only", clientId = "c-h1", attentionReason = AttentionReason.HUMAN.name, attentionAt = t0 - 1_000L),
            binding("handoff-only", clientId = "c-ho1", attentionReason = AttentionReason.LOOP.name, attentionAt = t0 - 2_000L),
            binding("dup-clean", clientId = "c-dup"),
            binding(
                "dup-all-branches",
                clientId = "c-dup",
                paused = true,
                invalidStreak = limit + 2,
                pausedAt = t0 - 3_000L,
                attentionReason = AttentionReason.HUMAN.name,
                attentionAt = t0 - 3_000L,
            ),
            binding("dup-blocked-peer", clientId = "c-single-active", blocked = true),
            binding("single-active", clientId = "c-single-active"),
        )
        val sessions = listOf(
            session("act-normal", "MENU", "c-normal"),
            session("human-only", "HUMAN", "c-h1"),
            session("handoff-only", "HANDOFF", "c-ho1"),
            session("dup-all-branches", "HANDOFF", "c-dup"),
            session("orphan-session", "HANDOFF", "c-orphan"),
        )
        bindings.forEach { db.dao().saveMessagingBinding(it) }
        sessions.forEach { db.dao().saveConversation(it) }

        val rows = db.clientesDao().robotStatusAttentionRows(limit)
        val activeRows = rows.filter { !it.blocked }
        val blockedRow = rows.single { it.blocked }

        assertEquals(1, blockedRow.rowCount)
        assertEquals(6, activeRows.size)
        val dupAll = activeRows.single { it.clientId == "c-dup" && it.paused }
        assertEquals("HANDOFF", dupAll.sessionStep)
        assertEquals(AttentionReason.HUMAN.name, dupAll.attentionReason)
        assertEquals(t0 - 3_000L, dupAll.attentionAt)

        val expected = conversationStatusCounts(bindings, sessions, t0)
        val evaluated = evaluateStatusAttentionRows(rows, t0).counts
        assertEquals(expected, evaluated)
    }

    @Test(timeout = 30_000)
    fun `plano de execucao usa indice clientId em dup_clients sem temp B-tree para GROUP BY antes e apos ANALYZE`() {
        val query =
            "EXPLAIN QUERY PLAN " +
                "WITH dup_clients AS (" +
                "SELECT clientId FROM messaging_bindings " +
                "WHERE clientId IS NOT NULL AND +blocked = 0 " +
                "GROUP BY clientId HAVING COUNT(*) > 1" +
                "), " +
                "matched_ids AS (" +
                "SELECT conversationId FROM messaging_bindings " +
                "WHERE blocked = 0 AND (paused != 0 OR invalidStreak >= 3) " +
                "UNION " +
                "SELECT b.conversationId FROM conversation_sessions s " +
                "CROSS JOIN messaging_bindings b " +
                "WHERE s.step IN ('HUMAN', 'HANDOFF') AND b.conversationId = s.conversationId AND b.blocked = 0 " +
                "UNION " +
                "SELECT b.conversationId FROM dup_clients d " +
                "CROSS JOIN messaging_bindings b " +
                "WHERE b.clientId = d.clientId AND b.blocked = 0" +
                ") " +
                "SELECT b.blocked AS blocked, b.clientId AS clientId, b.paused AS paused, b.invalidStreak AS invalidStreak, " +
                "b.pausedAt AS pausedAt, b.attentionReason AS attentionReason, b.attentionAt AS attentionAt, " +
                "s.step AS sessionStep, 1 AS rowCount " +
                "FROM matched_ids m " +
                "INNER JOIN messaging_bindings b ON b.conversationId = m.conversationId " +
                "LEFT JOIN conversation_sessions s ON s.conversationId = b.conversationId AND s.step IN ('HUMAN', 'HANDOFF') " +
                "UNION ALL " +
                "SELECT 1 AS blocked, CAST(NULL AS TEXT) AS clientId, 0 AS paused, 0 AS invalidStreak, " +
                "0 AS pausedAt, CAST(NULL AS TEXT) AS attentionReason, CAST(NULL AS INTEGER) AS attentionAt, " +
                "CAST(NULL AS TEXT) AS sessionStep, " +
                "(SELECT COUNT(*) FROM messaging_bindings WHERE blocked < 0) + " +
                "(SELECT COUNT(*) FROM messaging_bindings WHERE blocked > 0) AS rowCount"

        fun readPlan(): List<String> {
            val details = mutableListOf<String>()
            db.openHelper.writableDatabase.query(query).use { cursor ->
                while (cursor.moveToNext()) {
                    details += cursor.getString(3)
                }
            }
            return details
        }

        val before = readPlan()
        assertTrue("antes de ANALYZE deve usar index_messaging_bindings_clientId: $before", before.any { "index_messaging_bindings_clientId" in it })
        assertFalse("nao deve usar USE TEMP B-TREE FOR GROUP BY: $before", before.any { "USE TEMP B-TREE FOR GROUP BY" in it })

        db.openHelper.writableDatabase.execSQL("ANALYZE")
        val after = readPlan()
        assertTrue("apos ANALYZE deve usar index_messaging_bindings_clientId: $after", after.any { "index_messaging_bindings_clientId" in it })
        assertFalse("nao deve usar USE TEMP B-TREE FOR GROUP BY apos ANALYZE: $after", after.any { "USE TEMP B-TREE FOR GROUP BY" in it })
    }
}
