package com.barberflow.app.messaging

import android.Manifest
import android.content.Context
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.AppStartup
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.contatos.devolvidaEventKey
import com.barberflow.app.contatos.juntoEventKey
import com.barberflow.app.contatos.marcadoEventKey
import com.barberflow.app.contatos.outraEventKey
import com.barberflow.app.contatos.separadaEventKey
import com.barberflow.app.contatos.soltaEventKey
import com.barberflow.app.contatos.variosEventKey
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.DatabasePruner
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.testOrderEntity
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Testes da poda diária de `outbox` e `inbound_events`:
 * - apaga o velho encerrado e preserva cada caso proibido;
 * - trata `createdAt = 0` esperando N linhas mais novas na mesma conversa;
 * - roda no máximo uma vez por dia (inclusive pelo `RobotWatchdog.run`);
 * - mensagem velha ainda na bandeja continua ignorada após a poda.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DatabasePrunerTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val utc: ZoneId = ZoneId.of("UTC")
    private val dayMs = 24L * 60L * 60L * 1000L
    private val baseNow = Instant.parse("2026-12-23T15:00:00Z").toEpochMilli()
    private val oldAt = baseNow - 31L * dayMs
    private val recentAt = baseNow - 5L * dayMs

    private val chatNormal = "wa:" + "a".repeat(64)
    private val chatHandoff = "wa:" + "b".repeat(64)
    private val chatOpenOrder = "wa:" + "c".repeat(64)

    private lateinit var db: AppDatabase

    private val originalRebinder = AppStartup.listenerRebinder
    private val originalLicense = robotLicenseProvider
    private val originalEnabled = KeepAlive.enabled
    private val originalStarter = KeepAlive.starter
    private val originalBackground = RobotWatchdog.background
    private val originalClock = RobotWatchdog.clock

    @Before fun setUp() {
        clearPrefs()
        DatabasePruner.resetForTest()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After fun tearDown() {
        AppStartup.listenerRebinder = originalRebinder
        robotLicenseProvider = originalLicense
        KeepAlive.enabled = originalEnabled
        KeepAlive.starter = originalStarter
        RobotWatchdog.background = originalBackground
        RobotWatchdog.clock = originalClock
        MessagingSettings(context).setListenerConnected(false)
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
        DatabasePruner.resetForTest()
        db.close()
        clearPrefs()
    }

    private fun clearPrefs() {
        context.getSharedPreferences(DatabasePruner.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_diary", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(BatteryReminder.PREFS_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("banco_danificado", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `poda apaga outbox velha encerrada e preserva todos os casos proibidos`() = runBlocking {
        val dao = db.dao()
        val orders = db.orders()
        val settings = MessagingSettings(context, now = { baseNow })

        // Pedidos abertos e encerrados.
        orders.insertOrder(testOrderEntity("ord-new", orderNumber = 1, status = "NEW", createdAt = oldAt).copy(conversationId = chatOpenOrder))
        orders.insertOrder(testOrderEntity("ord-acc", orderNumber = 2, status = "ACCEPTED", createdAt = oldAt).copy(conversationId = chatOpenOrder))
        orders.insertOrder(testOrderEntity("ord-out", orderNumber = 3, status = "OUT_FOR_DELIVERY", createdAt = oldAt).copy(conversationId = chatOpenOrder))
        orders.insertOrder(testOrderEntity("ord-del", orderNumber = 4, status = "DELIVERED", createdAt = oldAt).copy(conversationId = chatNormal))
        orders.insertOrder(testOrderEntity("ord-can", orderNumber = 5, status = "CANCELLED", createdAt = oldAt).copy(conversationId = chatNormal))

        // Conversa ainda esperando a loja em HANDOFF.
        dao.saveConversation(ConversationSessionEntity(chatHandoff, "cli-h", "HANDOFF", oldAt, "ok-h"))

        // --- Casos que DEVEM ser apagados ---
        dao.enqueue(OutboxEntity("del-sent", chatNormal, "Oi", "reply:old-sent", state = "SENT", attempts = 1, nextAttemptAt = oldAt, createdAt = oldAt))
        dao.enqueue(OutboxEntity("del-failed", chatNormal, "Oi", "reply:old-failed", state = "FAILED", attempts = 3, createdAt = oldAt))
        dao.enqueue(OutboxEntity("del-cancelled", chatNormal, "Oi", "reply:old-cancel", state = "CANCELLED", createdAt = oldAt))
        dao.enqueue(OutboxEntity("manual:old-echo", chatNormal, "Aviso", "manual:old-echo", state = ManualNotifyEcho.STATE, createdAt = oldAt))
        dao.enqueue(OutboxEntity("del-confirm-delivered", chatNormal, "Pedido 4", "confirm:ev-d|o:ord-del", state = "SENT", createdAt = oldAt))
        dao.enqueue(OutboxEntity("del-confirm-cancelled", chatNormal, "Pedido 5", "confirm:ev-c|o:ord-can", state = "SENT", createdAt = oldAt))
        dao.enqueue(OutboxEntity("del-handoff-ended", chatNormal, "Espera", HumanWaiting.handoffKey(chatNormal, oldAt, "ev-h0"), state = "SENT", createdAt = oldAt))

        // --- Casos PROIBIDOS de apagar ---
        dao.enqueue(OutboxEntity("keep-pending", chatNormal, "Fila", "reply:pending", state = "PENDING", createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-uncertain", chatNormal, "Incerto", "reply:uncertain", state = "UNCERTAIN", attempts = 1, createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-unknown", chatNormal, "Outro", "reply:unknown", state = "CUSTOM_STATE", createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-failed-shown", chatNormal, "Confirmação", "confirm:ev-warn|o:ord-del", state = "FAILED", attempts = 3, createdAt = oldAt))
        settings.recordDismissedConfirmationWarning(
            message = respostaNaoEnviada("Maria"),
            atEpochMs = oldAt,
            warnedOutboxIds = listOf("keep-failed-shown"),
        )
        dao.enqueue(OutboxEntity("keep-confirm-new", chatOpenOrder, "Pedido 1", "confirm:ev-1|o:ord-new", state = "SENT", createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-confirm-acc", chatOpenOrder, "Pedido 2", "confirm:ev-2|o:ord-acc", state = "SENT", createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-confirm-out", chatOpenOrder, "Pedido 3", "confirm:ev-3|o:ord-out", state = "SENT", createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-confirm-noid", chatOpenOrder, "Pedido", "confirm:ev-noid", state = "SENT", createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-pix-open", chatOpenOrder, "Pix", "reply:ev-pix|pix:ord-new", state = "SENT", createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-handoff-active", chatHandoff, "Aguarde", HumanWaiting.handoffKey(chatHandoff, oldAt, "ev-h1"), state = "SENT", createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-wait-active", chatHandoff, "Lembrete", HumanWaiting.waitKey(chatHandoff, oldAt, "ev-w1"), state = "SENT", createdAt = oldAt))
        dao.enqueue(OutboxEntity("keep-recent-sent", chatNormal, "Recente", "reply:recent", state = "SENT", createdAt = recentAt))

        DatabasePruner.databaseProvider = { db }
        val first = DatabasePruner.runIfDue(context, now = { baseNow }, zone = { utc })
        assertTrue(first.ran)
        assertEquals(7, first.deletedOutbox)

        // Apagadas.
        for (id in listOf("del-sent", "del-failed", "del-cancelled", "manual:old-echo", "del-confirm-delivered", "del-confirm-cancelled", "del-handoff-ended")) {
            assertNull("deveria ter apagado $id", dao.outboxMessage(id))
        }
        // Preservadas.
        for (id in listOf(
            "keep-pending",
            "keep-uncertain",
            "keep-unknown",
            "keep-failed-shown",
            "keep-confirm-new",
            "keep-confirm-acc",
            "keep-confirm-out",
            "keep-confirm-noid",
            "keep-pix-open",
            "keep-handoff-active",
            "keep-wait-active",
            "keep-recent-sent",
        )) {
            assertNotNull("não podia apagar $id", dao.outboxMessage(id))
        }

        // Quando a dona toca "Já conferi", a FAILED antiga (de pedido já entregue) pode ser podada no dia seguinte.
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        val nextDay = DatabasePruner.runIfDue(context, now = { baseNow + dayMs }, zone = { utc })
        assertTrue(nextDay.ran)
        assertEquals(1, nextDay.deletedOutbox)
        assertNull(dao.outboxMessage("keep-failed-shown"))
    }

    @Test
    fun `outbox legada com createdAt zero so e podada depois de N linhas mais novas na mesma conversa`() = runBlocking {
        val dao = db.dao()
        val n = DatabasePruner.LEGACY_OUTBOX_MIN_NEWER

        dao.enqueue(OutboxEntity("legacy-a", chatNormal, "Antiga A", "reply:legacy-a", state = "SENT", createdAt = 0L))
        dao.enqueue(OutboxEntity("legacy-b", chatOpenOrder, "Antiga B", "reply:legacy-b", state = "SENT", createdAt = 0L))

        // chatNormal recebe N - 1 linhas novas; chatOpenOrder recebe N linhas novas.
        for (i in 1 until n) {
            dao.enqueue(OutboxEntity("a-$i", chatNormal, "Nova $i", "reply:a-$i", state = "SENT", createdAt = recentAt))
        }
        for (i in 1..n) {
            dao.enqueue(OutboxEntity("b-$i", chatOpenOrder, "Nova $i", "reply:b-$i", state = "SENT", createdAt = recentAt))
        }

        val first = DatabasePruner.pruneNow(db, baseNow)
        assertTrue(first.ran)
        assertEquals(1, first.deletedOutbox)
        assertNotNull("com N-1 linhas mais novas na mesma conversa deve ficar", dao.outboxMessage("legacy-a"))
        assertNull("com N linhas mais novas na mesma conversa pode ser podada", dao.outboxMessage("legacy-b"))

        // Chegando à N-ésima linha mais nova em chatNormal, legacy-a passa a ser podada.
        dao.enqueue(OutboxEntity("a-$n", chatNormal, "Nova $n", "reply:a-$n", state = "SENT", createdAt = recentAt))
        val second = DatabasePruner.pruneNow(db, baseNow)
        assertEquals(1, second.deletedOutbox)
        assertNull(dao.outboxMessage("legacy-a"))
    }

    @Test
    fun `poda de inbound_events apaga chaves de mensagem velhas e preserva todas as marcas permanentes da dona`() = runBlocking {
        val dao = db.dao()
        val oldShaKey = "e".repeat(64)
        val oldSimpleKey = "msg-velha-1"
        val recentShaKey = "f".repeat(64)
        val marcadorId = "wa:" + "9".repeat(64)

        val ownerMarks = listOf(
            devolvidaEventKey(chatNormal, 1_000L),
            separadaEventKey(chatNormal),
            soltaEventKey(chatNormal),
            variosEventKey(marcadorId),
            marcadoEventKey(marcadorId),
            juntoEventKey(marcadorId, chatNormal),
            outraEventKey(marcadorId, chatNormal),
        )

        dao.insertEvent(InboundEventEntity(oldShaKey, oldAt))
        dao.insertEvent(InboundEventEntity(oldSimpleKey, oldAt))
        dao.insertEvent(InboundEventEntity(recentShaKey, recentAt))
        for (mark in ownerMarks) {
            dao.insertEvent(InboundEventEntity(mark, oldAt))
        }

        val result = DatabasePruner.pruneNow(db, baseNow)
        assertTrue(result.ran)
        assertEquals(2, result.deletedInboundEvents)
        assertEquals(0, dao.inboundEventCount(oldShaKey))
        assertEquals(0, dao.inboundEventCount(oldSimpleKey))
        assertEquals(1, dao.inboundEventCount(recentShaKey))
        for (mark in ownerMarks) {
            assertEquals("marca permanente não pode ser podada: $mark", 1, dao.inboundEventCount(mark))
        }
    }

    @Test
    fun `poda roda no maximo uma vez por dia e integra com RobotWatchdog`() = runBlocking<Unit> {
        val dao = db.dao()
        DatabasePruner.databaseProvider = { db }

        val day1Morning = Instant.parse("2026-12-23T10:00:00Z").toEpochMilli()
        val day1Afternoon = Instant.parse("2026-12-23T18:00:00Z").toEpochMilli()
        val day2Morning = Instant.parse("2026-12-24T09:00:00Z").toEpochMilli()
        val day3Morning = Instant.parse("2026-12-25T12:00:00Z").toEpochMilli()

        dao.insertEvent(InboundEventEntity("9".repeat(64), day1Morning - dayMs))
        dao.enqueue(OutboxEntity("d1-old", chatNormal, "Oi", "reply:d1", state = "SENT", createdAt = day1Morning - 31L * dayMs))
        dao.insertEvent(InboundEventEntity("1".repeat(64), day1Morning - 31L * dayMs))

        val r1 = DatabasePruner.runIfDue(context, now = { day1Morning }, zone = { utc })
        assertTrue(r1.ran)
        assertEquals(1, r1.deletedOutbox)
        assertEquals(1, r1.deletedInboundEvents)

        // Mesma data civil: não roda de novo.
        dao.enqueue(OutboxEntity("d1-later", chatNormal, "Oi", "reply:d1-2", state = "SENT", createdAt = day1Morning - 31L * dayMs))
        dao.insertEvent(InboundEventEntity("2".repeat(64), day1Morning - 31L * dayMs))
        val r2 = DatabasePruner.runIfDue(context, now = { day1Afternoon }, zone = { utc })
        assertFalse(r2.ran)
        assertNotNull(dao.outboxMessage("d1-later"))
        assertEquals(1, dao.inboundEventCount("2".repeat(64)))

        // Dia seguinte: roda de novo e apaga.
        val r3 = DatabasePruner.runIfDue(context, now = { day2Morning }, zone = { utc })
        assertTrue(r3.ran)
        assertEquals(1, r3.deletedOutbox)
        assertEquals(1, r3.deletedInboundEvents)
        assertNull(dao.outboxMessage("d1-later"))
        assertEquals(0, dao.inboundEventCount("2".repeat(64)))

        // Integração via RobotWatchdog.run: roda uma vez no dia 3 e não repete na rodada seguinte do mesmo dia.
        val listener = "${RuntimeEnvironment.getApplication().packageName}/com.barberflow.app.messaging.WhatsAppNotificationService"
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", listener)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        KeepAlive.resetPendingForTest()
        MessagingSettings(context).apply { setListenerConnected(true); operationalEnabled = true; paused = false }
        robotLicenseProvider = { true }
        KeepAlive.enabled = { false }
        KeepAlive.starter = { _, _ -> }
        AppStartup.listenerRebinder = {}
        RobotWatchdog.background = { it.run() }

        var watchdogNow = day3Morning
        RobotWatchdog.clock = { watchdogNow }
        dao.enqueue(OutboxEntity("d3-first", chatNormal, "Oi", "reply:d3-1", state = "SENT", createdAt = day3Morning - 31L * dayMs))
        RobotWatchdog.run(context)
        assertNull("vigia deve rodar a poda no novo dia", dao.outboxMessage("d3-first"))

        watchdogNow += RobotWatchdog.INTERVAL_MS
        dao.enqueue(OutboxEntity("d3-second", chatNormal, "Oi", "reply:d3-2", state = "SENT", createdAt = day3Morning - 31L * dayMs))
        RobotWatchdog.run(context)
        assertNotNull("vigia não pode repetir a poda no mesmo dia", dao.outboxMessage("d3-second"))
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
    }

    @Test
    fun `relogio adiantado 40 dias nao apaga as mensagens de hoje`() = runBlocking {
        val dao = db.dao()
        dao.enqueue(OutboxEntity("hoje", chatNormal, "Oi", "reply:hoje", state = "SENT", createdAt = baseNow))
        dao.insertEvent(InboundEventEntity("7".repeat(64), baseNow))
        dao.insertEvent(InboundEventEntity(soltaEventKey(chatNormal), baseNow + 39L * dayMs))

        val adiantado = DatabasePruner.pruneNow(db, baseNow + 40L * dayMs)
        assertTrue(adiantado.ran)
        assertEquals(0, adiantado.deletedOutbox)
        assertEquals(0, adiantado.deletedInboundEvents)
        assertNotNull(dao.outboxMessage("hoje"))
        assertEquals(1, dao.inboundEventCount("7".repeat(64)))
    }

    @Test
    fun `mensagem velha ainda na bandeja continua ignorada depois da poda de inbound_events`() = runBlocking {
        val t0 = Instant.parse("2026-11-01T12:00:00Z").toEpochMilli()
        val t1 = t0 + 31L * dayMs
        val fake = FakeMessagingAdapter()
        val bindings = ConversationBindings(db)

        db.dao().saveSettings(BotSettingsEntity(paused = true))
        db.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste"))
        db.dao().saveClient(ClientEntity("cli-1", "Maria", ""))
        bindings.observe(chatNormal, "Maria", t0)
        assertTrue(bindings.link(chatNormal, "cli-1"))
        assertTrue(bindings.resume(chatNormal, 0L))

        val oldEventKey = "a".repeat(64)
        val oldEvent = OperationalEvent(oldEventKey, "oi", t0, own = false)
        val oldBatch = OperationalBatch(chatNormal, OperationalIdentitySource.SHORTCUT, "Maria", listOf(oldEvent))

        // 1) Em t0 a mensagem é atendida normalmente e entra em inbound_events.
        val firstResult = OperationalMessageProcessor(db, fake, { true }, now = { t0 }).process(oldBatch)
        assertEquals(SendResult.Sent, firstResult)
        assertEquals(1, fake.sent.size)
        assertEquals(1, db.dao().inboundEventCount(oldEventKey))
        assertEquals(t0, bindings.get(chatNormal)?.lastProcessedAt)

        // 2) 31 dias depois, com a casa ainda recebendo mensagem, a poda remove a chave antiga de inbound_events.
        db.dao().insertEvent(InboundEventEntity("b".repeat(64), t1 - dayMs))
        val pruned = DatabasePruner.pruneNow(db, t1)
        assertTrue(pruned.ran)
        assertEquals(0, db.dao().inboundEventCount(oldEventKey))

        // 3) A mesma mensagem velha continua na bandeja: sem janela de cegueira é ignorada por OperationalEventAge.
        val replayNormal = OperationalMessageProcessor(db, fake, { true }, now = { t1 }).process(oldBatch)
        assertNull(replayNormal)
        assertEquals(1, fake.sent.size)

        // 4) Mesmo com uma janela de cegueira ampla cobrindo t0..t1, não responde (> 60 min) nem dispara falso aviso de atrasada (lastProcessedAt >= t0).
        var overdueNotices = 0
        val replayBlind = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { true },
            now = { t1 },
            blindWindow = { (t0 - 60_000L) to t1 },
            onBlindOverdue = { _, _, _ -> overdueNotices++ },
        ).process(oldBatch)
        assertNull(replayBlind)
        assertEquals(1, fake.sent.size)
        assertEquals(0, overdueNotices)

        // 5) Controle positivo: mensagem nova em t1 continua sendo respondida normalmente.
        val freshEvent = OperationalEvent("b".repeat(64), "oi", t1, own = false)
        val freshBatch = OperationalBatch(chatNormal, OperationalIdentitySource.SHORTCUT, "Maria", listOf(freshEvent))
        val freshResult = OperationalMessageProcessor(db, fake, { true }, now = { t1 }).process(freshBatch)
        assertEquals(SendResult.Sent, freshResult)
        assertEquals(2, fake.sent.size)
    }
}
