package com.barberflow.app.messaging

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings
import androidx.room.InvalidationTracker
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.RobotStatusAttentionRow
import com.barberflow.licensing.DeviceCode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Equivalência semântica, leitura enxuta e cache `InvalidationTracker` + `PRAGMA schema_version` + TTL monotônico
 * de [readRobotStatus] / [readConversationStatusCounts] adaptado às tabelas e estados do Rango em Dia
 * (`messaging_bindings`, `conversation_sessions`, `HUMAN`, `HANDOFF`, `AttentionReason.LOOP`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RobotStatusPerf0596Test {
    @get:Rule val temporary = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val t0 = 1_750_000_000_000L

    @Before
    fun setUp() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val keys = TestKeys(temporary.newFolder("vault"))
        val token = keys.issuer().issue(deviceId)
        ActivationRuntime.setForTest(
            ActivationController(MemoryActivationStore(token), keys.verifier, { deviceId }, MemoryClockStore()),
        )
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
        )
        val info = PackageInfo().apply {
            packageName = WHATSAPP_BUSINESS_PACKAGE
            applicationInfo = ApplicationInfo().apply { packageName = WHATSAPP_BUSINESS_PACKAGE }
        }
        shadowOf(context.packageManager).installPackage(info)
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        MessagingSettings(context).apply {
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        db.openHelper.writableDatabase
        db.store().upsertSettings(StoreSettingsEntity(storeName = "Cantina Teste", isOpen = true))
    }

    @After
    fun tearDown() {
        ActivationRuntime.resetForTest()
        MessagingSettings(context).setListenerConnected(false)
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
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

    private fun waitForInvalidation(table: String, action: suspend () -> Unit) = runBlocking {
        val latch = CountDownLatch(1)
        val observer = object : InvalidationTracker.Observer(arrayOf(table)) {
            override fun onInvalidated(tables: Set<String>) {
                latch.countDown()
            }
        }
        db.invalidationTracker.addObserver(observer)
        try {
            action()
            assertTrue("InvalidationTracker deve notificar tabela $table", latch.await(5, TimeUnit.SECONDS))
        } finally {
            db.invalidationTracker.removeObserver(observer)
        }
    }

    @Test
    fun `robotStatusAttentionRows e evaluateStatusAttentionRows equivalem a conversationStatusCounts em todos os estados do Rango`() = runBlocking {
        val bindings = listOf(
            binding("active", clientId = "c-active"),
            binding("blocked-1", clientId = "c-blk1", blocked = true),
            binding("blocked-2", clientId = "c-blk2", blocked = true),
            binding("paused-active", paused = true, pausedAt = t0 - 10 * 60_000L),
            binding("paused-expired", paused = true, pausedAt = t0 - PAUSE_AUTO_RESUME_MS - 1_000L),
            binding("paused-permanent", paused = true, pausedAt = 0L),
            binding("handoff-human", attentionReason = AttentionReason.HUMAN.name, attentionAt = t0 - 2 * PAUSE_AUTO_RESUME_MS),
            binding("handoff-loop-active", attentionReason = AttentionReason.LOOP.name, attentionAt = t0 - 15 * 60_000L),
            binding("handoff-loop-expired", attentionReason = AttentionReason.LOOP.name, attentionAt = t0 - PAUSE_AUTO_RESUME_MS - 1_000L),
            binding("legacy-human", clientId = "c-leg"),
            binding("shared-1", clientId = "c-shared"),
            binding("shared-2", clientId = "c-shared"),
        )
        val sessions = listOf(
            session("active", "MENU", "c-active"),
            session("handoff-human", "HANDOFF", "c-handoff-human"),
            session("handoff-loop-active", "HANDOFF", "c-handoff-loop-active"),
            session("handoff-loop-expired", "HANDOFF", "c-handoff-loop-expired"),
            session("legacy-human", "HUMAN", "c-leg"),
        )
        bindings.forEach { db.dao().saveMessagingBinding(it) }
        sessions.forEach { db.dao().saveConversation(it) }

        val expected = conversationStatusCounts(bindings, sessions, t0)
        val actual = readConversationStatusCounts(db, t0)
        assertEquals(expected, actual)
        assertEquals(2, actual.blocked)
        // needsYou: paused-active, paused-permanent, handoff-human, handoff-loop-active, legacy-human, shared-1, shared-2 = 7
        assertEquals(7, actual.needsYou)
    }

    @Test
    fun `cache reaproveita leitura dentro do TTL e janela de expiracao e invalida via InvalidationTracker, TTL e fronteira`() = runBlocking {
        db.dao().saveMessagingBinding(binding("p1", paused = true, pausedAt = t0))
        val fetchCount = AtomicInteger(0)
        val fetch: suspend () -> List<RobotStatusAttentionRow> = {
            fetchCount.incrementAndGet()
            db.clientesDao().robotStatusAttentionRows(OperationalMessageProcessor.LOOP_BREAKER_LIMIT)
        }

        val c1 = readConversationStatusCounts(db, now = t0 + 1_000L, monotonicNowMs = 1_000L, fetchRows = fetch)
        assertEquals(ConversationStatusCounts(needsYou = 1, blocked = 0), c1)
        assertEquals(1, fetchCount.get())

        // Mesma janela e dentro do TTL de 5 s -> hit de cache
        val c2 = readConversationStatusCounts(db, now = t0 + 2_000L, monotonicNowMs = 3_000L, fetchRows = fetch)
        assertEquals(c1, c2)
        assertEquals(1, fetchCount.get())

        // Ultrapassou fronteira de vencimento da pausa (t0 + PAUSE_AUTO_RESUME_MS) -> miss de cache
        val c3 = readConversationStatusCounts(db, now = t0 + PAUSE_AUTO_RESUME_MS, monotonicNowMs = 4_000L, fetchRows = fetch)
        assertEquals(ConversationStatusCounts(needsYou = 0, blocked = 0), c3)
        assertEquals(2, fetchCount.get())

        // Ultrapassou TTL monotônico (>= 5 s) -> miss de cache (autocura para escrita fora dos DAOs)
        val c4 = readConversationStatusCounts(
            db,
            now = t0 + PAUSE_AUTO_RESUME_MS + 1_000L,
            monotonicNowMs = 4_000L + STATUS_COUNTS_CACHE_MAX_TTL_MS,
            fetchRows = fetch,
        )
        assertEquals(ConversationStatusCounts(needsYou = 0, blocked = 0), c4)
        assertEquals(3, fetchCount.get())

        // Escrita via DAO invalida o cache imediatamente via InvalidationTracker
        waitForInvalidation("messaging_bindings") {
            db.dao().saveMessagingBinding(binding("b1", blocked = true))
        }
        val c5 = readConversationStatusCounts(
            db,
            now = t0 + PAUSE_AUTO_RESUME_MS + 1_500L,
            monotonicNowMs = 4_000L + STATUS_COUNTS_CACHE_MAX_TTL_MS + 100L,
            fetchRows = fetch,
        )
        assertEquals(ConversationStatusCounts(needsYou = 0, blocked = 1), c5)
        assertEquals(4, fetchCount.get())
    }

    @Test
    fun `pausedAt proximo de Long MAX_VALUE e negativo nao causam overflow e respeitam cache`() = runBlocking {
        db.dao().saveMessagingBinding(binding("max", paused = true, pausedAt = Long.MAX_VALUE - 10L))
        db.dao().saveMessagingBinding(binding("neg", paused = true, pausedAt = -5_000L))
        val fetchCount = AtomicInteger(0)
        val fetch: suspend () -> List<RobotStatusAttentionRow> = {
            fetchCount.incrementAndGet()
            db.clientesDao().robotStatusAttentionRows(OperationalMessageProcessor.LOOP_BREAKER_LIMIT)
        }

        val first = readConversationStatusCounts(db, now = t0, monotonicNowMs = 100L, fetchRows = fetch)
        val second = readConversationStatusCounts(db, now = t0 + 10_000L, monotonicNowMs = 500L, fetchRows = fetch)
        assertEquals(ConversationStatusCounts(needsYou = 2, blocked = 0), first)
        assertEquals(first, second)
        assertEquals(1, fetchCount.get())
    }

    @Test
    fun `execSQL cru fora dos DAOs recupera apos TTL monotonico e readRobotStatus retorna contagens corretas`() = runBlocking {
        val status1 = readRobotStatus(context, db, now = t0)
        assertEquals(0, status1.pausedConversations)
        assertEquals(0, status1.blockedConversations)

        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO messaging_bindings (conversationId, displayLabel, clientId, paused, lastSeenAt, automationSince, lastProcessedAt, blocked, invalidStreak, pausedAt) " +
                "VALUES ('wa:raw1', 'Cru', 'c-raw', 0, $t0, 0, 0, 1, 0, 0)",
        )
        val afterTtl = readConversationStatusCounts(
            db,
            now = t0 + 1_000L,
            monotonicNowMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) + STATUS_COUNTS_CACHE_MAX_TTL_MS + 1_000L,
        )
        assertEquals(1, afterTtl.blocked)
    }
}
