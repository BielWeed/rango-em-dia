package com.barberflow.app.messaging

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.BadParcelableException
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.service.notification.StatusBarNotification
import androidx.room.Room
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.licensing.DeviceCode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

/**
 * Testes de confiabilidade do listener WhatsApp, cache persistido, orçamento próprio `trayAttempt`,
 * reentrega idêntica, travas sem deadlock em `RobotWatchState`/`KeepAlive`, e regressão da
 * Seção 4 #1 (Caminho A, Caminho B com > 25 msgs rejeitadas limpamente e controle negativo `BadParcelableException`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [OperationalPendingIntentShadow::class])
class WhatsAppNotificationReliability0587Test {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val originalListenerBackground = WhatsAppNotificationService.background
    private lateinit var keysDir: File
    private lateinit var settings: MessagingSettings
    private lateinit var db: AppDatabase
    private lateinit var controller: ServiceController<WhatsAppNotificationService>
    private val service: WhatsAppNotificationService get() = controller.get()
    private var now = 0L
    private var chatId = ""

    @Before
    fun setup() = runBlocking<Unit> {
        WhatsAppNotificationService.background = { it.run() }
        FileDispatcherCacheStore.clear(context)
        File(context.noBackupFilesDir, "activation.v1").delete()
        File(context.noBackupFilesDir, ActivationRuntime.CLOCK_FILE_NAME).delete()
        ActivationRuntime.resetForTest()
        keysDir = File(context.cacheDir, "rel-keys-${System.nanoTime()}").apply { mkdirs() }
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val keys = TestKeys(keysDir)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val activation = ActivationRuntime.newController(context, keys.verifier)
        activation.initialize()
        assertEquals(ActivationResult.ACTIVATED, activation.activate(keys.issuer().issue(deviceId)))
        ActivationRuntime.setForTest(activation)

        settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        val cardapio = SampleRestaurante.cardapio("marmita")
        val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
            .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
        val store = RoomStoreRepository(db)
        store.saveSettings(StoreSettings(storeName = "Cantina da Vila", isOpen = true, pixKey = "pix@cantinadavila.exemplo"))
        store.saveNeighborhood(Neighborhood("centro", "Centro", 500L))
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to turnos })

        now = System.currentTimeMillis()
        val registeredAt = now - 86_400_000L
        db.dao().saveClient(
            ClientEntity(
                id = "client",
                name = "Carlos Mendes",
                phone = "",
                source = "whatsapp",
                nameConfirmed = true,
                age18ConfirmedAt = registeredAt,
                lgpdNoticeShownAt = registeredAt,
                createdAt = registeredAt,
            ),
        )
        chatId = requireNotNull(OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, sbn("oi" to now - 50_000L).notification)).identityHash
        val bindings = ConversationBindings(db)
        bindings.observe(chatId, "Carlos Mendes", now - 60_000L)
        assertTrue(bindings.link(chatId, "client"))
        assertTrue(bindings.resume(chatId, 0L))

        controller = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        service.databaseProvider = { db }
        service.profileSerialProvider = { 7L }
        service.replyPacing = ReplyPacing.None
    }

    @After
    fun teardown() {
        WhatsAppNotificationService.background = originalListenerBackground
        controller.destroy()
        db.close()
        FileDispatcherCacheStore.clear(context)
        settings.setListenerConnected(false)
        settings.clearLocalData()
        ActivationRuntime.resetForTest()
        File(context.noBackupFilesDir, "activation.v1").delete()
        File(context.noBackupFilesDir, ActivationRuntime.CLOCK_FILE_NAME).delete()
        keysDir.deleteRecursively()
        AppDatabase.resetForTest()
    }

    private fun sbn(vararg messages: Pair<String, Long>, id: Int = 701): StatusBarNotification {
        val pending = PendingIntent.getBroadcast(
            context,
            id,
            Intent("local.test.rel0587.$id").setPackage("com.whatsapp.w4b"),
            PendingIntent.FLAG_UPDATE_CURRENT,
        )
        shadowOf(pending).setCreatorPackage("com.whatsapp.w4b")
        val input = RemoteInput.Builder("reply_key").setAllowFreeFormInput(true).build()
        val action = Notification.Action.Builder(null, "Responder", pending)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .addRemoteInput(input)
            .build()
        val self = Person.Builder().setName("Loja").setKey("self").build()
        val peer = Person.Builder().setName("Carlos Mendes").setKey("peer-carlos").build()
        val style = Notification.MessagingStyle(self).setGroupConversation(false)
        for ((text, at) in messages) {
            style.addMessage(Notification.MessagingStyle.Message(text, at, peer))
        }
        val notification = Notification.Builder(context, "wa_ch")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId("shortcut-carlos")
            .setStyle(style)
            .addAction(action)
            .build()
        return StatusBarNotification(
            "com.whatsapp.w4b",
            "com.whatsapp.w4b",
            id,
            null,
            0,
            0,
            0,
            notification,
            Process.myUserHandle(),
            messages.last().second,
        )
    }

    private fun connectEmpty() {
        service.activeNotificationsProvider = { emptyArray() }
        service.onListenerConnected()
    }

    private suspend fun queuePendingConfirmation(outboxId: String = "reply:conf-1") {
        db.dao().enqueue(
            OutboxEntity(
                id = outboxId,
                conversationId = chatId,
                body = "Pedido #1 confirmado!",
                deduplicationKey = "confirm:ev-conf-1",
                state = "PENDING",
                attempts = 0,
                nextAttemptAt = 0L,
                createdAt = now - 5_000L,
            ),
        )
    }

    private suspend fun awaitOutboxState(outboxId: String, expected: String, timeoutMs: Long = 10_000L) {
        val reached = withTimeoutOrNull(timeoutMs) {
            while (db.dao().outboxMessage(outboxId)?.state != expected) delay(25)
            true
        }
        assertEquals(expected, db.dao().outboxMessage(outboxId)?.state)
        assertTrue(reached == true)
    }

    @Test
    fun `dispatcher separa trayAttempt do orcamento attempt e trata reentrega identica como no-op`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val clockMs = AtomicInteger(0)
            val baseTime = 1_760_000_000_000L
            val seen = CopyOnWriteArrayList<Triple<Int, Int, Int>>()
            val done = CountDownLatch(1)
            val batch = OperationalBatch(
                identityHash = chatId,
                identitySource = OperationalIdentitySource.SHORTCUT,
                displayLabel = "Carlos Mendes",
                events = listOf(OperationalEvent("ev-1", "Oi", baseTime, own = false)),
            )
            lateinit var dispatcher: OperationalEventDispatcher
            dispatcher = OperationalEventDispatcher(
                scope = scope,
                now = { baseTime + clockMs.get() * 10L },
                processAttempt = { work ->
                    seen += Triple(work.attempt, work.skewAttempt, work.trayAttempt)
                    // Durante inFlight, reentrega idêntica não cria 2ª entrada nem marca superseded
                    dispatcher.enqueue(batch, "k1")
                    if (work.trayAttempt < OperationalEventDispatcher.MAX_TRAY_RETRIES) {
                        RetryDirective(baseTime + 5L, trayRetry = true)
                    } else if (work.attempt == 0) {
                        RetryDirective(baseTime + 5L)
                    } else {
                        done.countDown()
                        null
                    }
                },
            )
            assertTrue(dispatcher.enqueue(batch, "k1"))
            assertTrue("reentrega idêntica deve retornar true como no-op", dispatcher.enqueue(batch, "k1"))
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(
                listOf(Triple(0, 0, 0), Triple(0, 0, 1), Triple(0, 0, 2), Triple(1, 0, 2)),
                seen.toList(),
            )
            dispatcher.stopAndJoin()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `RobotWatchState recordDisconnectedStrike e setDisconnectedStrikeIf sao atomicos com estado em memoria`() {
        val state = RobotWatchState(context)
        state.disconnectedStrikes = 0

        assertEquals(0, state.recordDisconnectedStrike(countsAsRound = true) { true })
        assertEquals(1, state.disconnectedStrikes)
        // Reconectou concorrentemente -> zera e retorna 0
        assertEquals(0, state.recordDisconnectedStrike(countsAsRound = true) { false })
        assertEquals(0, state.disconnectedStrikes)

        assertTrue(state.setDisconnectedStrikeIf(1) { true })
        assertEquals(1, state.disconnectedStrikes)
        assertFalse(state.setDisconnectedStrikeIf(1) { false })
        assertEquals(0, state.disconnectedStrikes)
    }

    @Test(timeout = 30_000)
    fun `Secao 4 #1 Caminho A - notificacao some entre initialLookup e snapshotCurrent fecha confirmacao PENDING e grava aviso`() = runBlocking {
        val confId = "reply:conf-caminho-a"
        queuePendingConfirmation(confId)
        connectEmpty()

        val notif = sbn("oi" to now - 2_000L)
        val vanished = AtomicBoolean(false)
        val firstPass = AtomicBoolean(true)
        service.replyPacing = ReplyPacing {
            // Simula sumiço da notificação entre initialLookup e snapshotCurrent dentro de processor.process
            if (firstPass.getAndSet(false)) vanished.set(true)
        }
        service.activeNotificationsProvider = {
            if (vanished.get()) emptyArray() else arrayOf(notif)
        }

        service.onNotificationPosted(notif)

        awaitOutboxState(confId, "CANCELLED")
        withTimeoutOrNull(5_000L) {
            while (settings.dismissedConfirmationWarnings.isEmpty()) delay(25)
        }
        assertEquals(
            "Caminho A deve gravar dismissedConfirmationWarnings sem perda silenciosa",
            1,
            settings.dismissedConfirmationWarnings.size,
        )
    }

    @Test(timeout = 30_000)
    fun `Secao 4 #1 Caminho B - mesma key atualizada para mais de 25 msgs rejeitadas limpamente fecha confirmacao PENDING e avisa`() = runBlocking {
        val confId = "reply:conf-caminho-b"
        queuePendingConfirmation(confId)
        connectEmpty()

        val initial = sbn("oi" to now - 30_000L, id = 702)
        // > 25 mensagens na mesma key em EXTRA_MESSAGES (MessagingStyle.addMessage limita a 25 no SDK):
        // OperationalNotificationParser.parse retorna null limpamente sem lançar exceção.
        val rejectedCleanly = sbn("msg 1" to now - 26_000L, id = 702)
        val rawOver25 = Array(26) { idx ->
            Bundle().apply {
                putCharSequence("text", "msg ${idx + 1}")
                putLong("time", now - (26 - idx) * 1_000L)
                putCharSequence("sender", "Carlos Mendes")
            }
        }
        rejectedCleanly.notification.extras.putParcelableArray(Notification.EXTRA_MESSAGES, rawOver25)
        assertEquals("mesma key de notificação", initial.key, rejectedCleanly.key)
        assertEquals(null, OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, rejectedCleanly.notification))

        // Na bandeja já está a notificação atualizada com 26 mensagens (Found, mas parse == null)
        service.activeNotificationsProvider = { arrayOf(rejectedCleanly) }
        service.onNotificationPosted(initial)

        awaitOutboxState(confId, "CANCELLED")
        withTimeoutOrNull(5_000L) {
            while (settings.dismissedConfirmationWarnings.isEmpty()) delay(25)
        }
        assertEquals(
            "Caminho B (> 25 msgs) deve gravar dismissedConfirmationWarnings sem deixar confirmação órfã",
            1,
            settings.dismissedConfirmationWarnings.size,
        )
    }

    @Test(timeout = 30_000)
    fun `Secao 4 #1 controle negativo - BadParcelableException na leitura nao fecha confirmacao prematuramente como sumida`() = runBlocking {
        val notif = sbn("1" to now - 2_000L, id = 703)
        val eventKey = requireNotNull(
            OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, notif.notification),
        ).events.single().eventKey
        val confId = "reply:$eventKey"
        db.dao().insertEvent(InboundEventEntity(eventKey, now - 2_000L))
        db.dao().enqueue(
            OutboxEntity(
                id = confId,
                conversationId = chatId,
                body = "Pedido #900 confirmado!",
                deduplicationKey = "confirm:$eventKey",
                state = "PENDING",
                attempts = 0,
                nextAttemptAt = 0L,
                createdAt = now - 2_000L,
            ),
        )
        connectEmpty()

        val reads = AtomicInteger(0)
        val reachedTry2 = CountDownLatch(1)
        val releaseTry2 = CountDownLatch(1)
        service.activeNotificationsProvider = {
            val count = reads.incrementAndGet()
            if (count <= 2) {
                throw BadParcelableException("parcel corrompido")
            }
            reachedTry2.countDown()
            releaseTry2.await(5, TimeUnit.SECONDS)
            arrayOf(notif)
        }

        try {
            service.onNotificationPosted(notif)
            assertTrue("deve tentar novamente via trayRetry antes de encerrar", reachedTry2.await(10, TimeUnit.SECONDS))
            assertEquals("BadParcelableException não pode fechar confirmação antes do fim das tentativas", "PENDING", db.dao().outboxMessage(confId)?.state)
            assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        } finally {
            releaseTry2.countDown()
        }

        awaitOutboxState(confId, "SENT")
        assertTrue("após recuperar da falha de parcel, confirmação sai sem falso aviso", settings.dismissedConfirmationWarnings.isEmpty())
    }
}
