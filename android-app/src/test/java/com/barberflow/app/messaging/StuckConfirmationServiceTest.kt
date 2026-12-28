package com.barberflow.app.messaging

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Intent
import android.os.Process
import android.provider.Settings
import android.service.notification.StatusBarNotification
import androidx.room.Room
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.testOrderEntity
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * A confirmação que ficaria PENDING para sempre no serviço: notificação dispensada entre tentativas, bandeja ilegível até a
 * última, robô desligado com nova tentativa na fila e processo morto com a notificação já sumida.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [OperationalPendingIntentShadow::class])
class StuckConfirmationServiceTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var keysDir: File
    private lateinit var settings: MessagingSettings
    private lateinit var db: AppDatabase
    private lateinit var controller: ServiceController<WhatsAppNotificationService>
    private val service: WhatsAppNotificationService get() = controller.get()
    private var now = 0L
    private var chatId = ""
    private val originalListenerBackground = WhatsAppNotificationService.background

    @Before fun setup() = runBlocking<Unit> {
        WhatsAppNotificationService.background = { it.run() }
        File(context.noBackupFilesDir, "activation.v1").delete()
        File(context.noBackupFilesDir, ActivationRuntime.CLOCK_FILE_NAME).delete()
        ActivationRuntime.resetForTest()
        keysDir = File(context.cacheDir, "stuck-keys-${System.nanoTime()}").apply { mkdirs() }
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
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also { it.openHelper.writableDatabase }
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedMarmitaria()
        now = System.currentTimeMillis()
        val registeredAt = now - 86_400_000L
        db.dao().saveClient(
            ClientEntity(
                id = "client", name = "Carlos Mendes", phone = "", source = "whatsapp", nameConfirmed = true,
                age18ConfirmedAt = registeredAt, lgpdNoticeShownAt = registeredAt, createdAt = registeredAt,
            ),
        )
        chatId = parse(sbn("oi" to now - 50_000L)).identityHash
        val bindings = ConversationBindings(db)
        bindings.observe(chatId, "Carlos Mendes", now - 60_000L)
        assertTrue(bindings.link(chatId, "client"))
        assertTrue(bindings.resume(chatId, 0L))

        controller = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        service.databaseProvider = { db }
        service.profileSerialProvider = { 7L }
    }

    @After fun teardown() {
        WhatsAppNotificationService.background = originalListenerBackground
        controller.destroy()
        db.close()
        settings.setListenerConnected(false)
        settings.clearLocalData()
        ActivationRuntime.resetForTest()
        File(context.noBackupFilesDir, "activation.v1").delete()
        File(context.noBackupFilesDir, ActivationRuntime.CLOCK_FILE_NAME).delete()
        keysDir.deleteRecursively()
    }

    /** O serviço usa o motor de produção, que aqui é o do restaurante: marmitaria de exemplo, aberta o dia todo. */
    private suspend fun seedMarmitaria() {
        val cardapio = SampleRestaurante.cardapio("marmita")
        val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
            .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
        val store = RoomStoreRepository(db)
        store.saveSettings(StoreSettings(storeName = "Cantina da Vila", isOpen = true, pixKey = "pix@cantinadavila.exemplo"))
        store.saveNeighborhood(Neighborhood("centro", "Centro", 500L))
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to turnos })
    }

    private fun sbn(vararg messages: Pair<String, Long>): StatusBarNotification {
        val self = Person.Builder().setName("Loja").setKey("self").build()
        val peer = Person.Builder().setName("Carlos Mendes").setKey("peer-stuck").build()
        val pending = PendingIntent.getBroadcast(context, 0, Intent("local.test.reply.stuck"), PendingIntent.FLAG_UPDATE_CURRENT)
        shadowOf(pending).setCreatorPackage("com.whatsapp.w4b")
        val reply = Notification.Action.Builder(null, "Responder", pending)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .addRemoteInput(RemoteInput.Builder("reply").build())
            .build()
        val style = Notification.MessagingStyle(self).setGroupConversation(false)
        for ((body, at) in messages) style.addMessage(Notification.MessagingStyle.Message(body, at, peer))
        val at = messages.last().second
        return StatusBarNotification(
            "com.whatsapp.w4b", "com.whatsapp.w4b", 1, null, 0, 0, 0,
            Notification.Builder(context, "test")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setShortcutId("chat-stuck")
                .addAction(reply)
                .setStyle(style)
                .build(),
            Process.myUserHandle(),
            at,
        )
    }

    private fun parse(value: StatusBarNotification): OperationalBatch =
        requireNotNull(OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, value.notification))

    private fun lineIds(value: StatusBarNotification): List<String> = parse(value).events.map { "reply:${it.eventKey}" }

    /** Leva a conversa até o resumo: o próximo "1" grava o pedido. */
    private suspend fun goToReview() {
        val steps = listOf("Oi", "1", "1", "2", "1", "1", "pronto", "1", "1", "Rua das Flores, 120, portão azul", "1", "1")
        steps.forEachIndexed { index, body ->
            // 3 s entre as falas: resposta até 2 s depois da pergunta conta como balão que já vinha a caminho.
            val at = now - 45_000L + index * 3_000L
            val result = OperationalMessageProcessor(
                db = db,
                adapter = FakeMessagingAdapter(),
                enabled = { true },
                now = { at },
            ).process(
                OperationalBatch(
                    chatId, OperationalIdentitySource.SHORTCUT, "Carlos Mendes",
                    listOf(OperationalEvent("pre-$index", body, at, own = false)),
                ),
            )
            assertEquals("passo $index ($body)", SendResult.Sent, result)
        }
        assertEquals("PEDIDO", db.dao().conversation(chatId)?.step)
        assertEquals(Parte.RESUMO, RoomOrderSessionStore(db).load(chatId)?.state?.pedido?.parte)
    }

    /** Pedido gravado com a confirmação ainda na fila, como ficou antes de o processo morrer. */
    private suspend fun queuedConfirmation(
        lineId: String,
        orderedAt: Long = now - OpenOrderPolicy.OPEN_ORDER_WINDOW_MS - 1000,
    ) {
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-old", orderNumber = 900, clientId = "client", status = "NEW",
                createdAt = orderedAt,
            ),
        )
        val eventKey = lineId.removePrefix("reply:")
        db.dao().enqueue(OutboxEntity(lineId, chatId, "Pedido #900 recebido", "confirm:$eventKey|o:ord-old"))
    }

    /** Ouvinte ligado sem a varredura da reconexão (ela tem os testes próprios abaixo). */
    private fun connect() = settings.setListenerConnected(true)

    private fun reconnect() {
        service.activeNotificationsProvider = { emptyArray() }
        service.onListenerConnected()
    }

    private suspend fun state(id: String): String? = db.dao().outboxMessage(id)?.state

    private suspend fun awaitState(id: String, expected: String) {
        withTimeoutOrNull(10_000) { while (state(id) != expected) delay(20) }
        assertEquals("linha $id", expected, state(id))
    }

    private suspend fun assertClosedAndWarned(id: String) {
        awaitState(id, "CANCELLED")
        withTimeoutOrNull(5_000) { while (!settings.isConfirmationWarningRecorded(id)) delay(20) }
        assertTrue("a dona precisa saber", settings.isConfirmationWarningRecorded(id))
    }

    /** Posta o "1" do resumo com a bandeja falhando logo depois da espera; [after] diz o que ela responde depois. */
    private fun postWithTrayFailing(
        value: StatusBarNotification,
        failures: Int,
        after: () -> Array<StatusBarNotification>,
    ): AtomicInteger {
        val failTray = AtomicBoolean(false)
        val failed = AtomicInteger(0)
        val pacing = AtomicBoolean(true)
        service.replyPacing = ReplyPacing { if (pacing.getAndSet(false)) failTray.set(true) }
        service.activeNotificationsProvider = {
            if (failTray.get() && failed.get() < failures) {
                failed.incrementAndGet()
                throw SecurityException("ouvinte indisponível")
            }
            if (failed.get() == 0) arrayOf(value) else after()
        }
        service.onNotificationPosted(value)
        return failed
    }

    @Test(timeout = 60_000)
    fun `a notification dismissed between tries closes the confirmation and warns`() = runBlocking<Unit> {
        goToReview()
        connect()
        val value = sbn("1" to now - 1_000L)

        postWithTrayFailing(value, failures = 2) { emptyArray() }

        assertClosedAndWarned(lineIds(value).single())
        assertEquals(0, shadowOf(context).broadcastIntents.size)
    }

    @Test(timeout = 60_000)
    fun `a tray unreadable until the last try closes the confirmation and warns`() = runBlocking<Unit> {
        goToReview()
        connect()
        val value = sbn("1" to now - 1_000L)

        postWithTrayFailing(value, failures = Int.MAX_VALUE) { emptyArray() }

        assertClosedAndWarned(lineIds(value).single())
        assertEquals(0, shadowOf(context).broadcastIntents.size)
    }

    @Test(timeout = 60_000)
    fun `the robot turned off with a retry queued closes the confirmation and warns`() = runBlocking<Unit> {
        goToReview()
        connect()
        val value = sbn("1" to now - 1_000L)

        val failed = postWithTrayFailing(value, failures = 2) { arrayOf(value) }
        withTimeoutOrNull(10_000) { while (failed.get() < 2) delay(20) }
        delay(300) // a nova tentativa já está marcada para dali a 1 s
        assertEquals("PENDING", state(lineIds(value).single()))
        settings.operationalEnabled = false

        assertClosedAndWarned(lineIds(value).single())
        assertEquals(0, shadowOf(context).broadcastIntents.size)
    }

    /** Uma confirmação antiga na fila e o "1" do pedido novo, na mesma notificação. */
    private suspend fun twoConfirmations(): StatusBarNotification {
        goToReview()
        val value = sbn("beleza" to now - 2_000L, "1" to now - 1_000L)
        val first = lineIds(value).first()
        db.dao().insertEvent(InboundEventEntity(first.removePrefix("reply:"), now - 2_000L))
        queuedConfirmation(first)
        connect()
        return value
    }

    @Test(timeout = 60_000)
    fun `an unreadable tray between two confirmations retries and sends the second once`() = runBlocking<Unit> {
        val value = twoConfirmations()
        val (first, second) = lineIds(value)
        val failed = AtomicInteger(0)
        service.replyPacing = ReplyPacing.None
        service.activeNotificationsProvider = {
            if (shadowOf(context).broadcastIntents.isNotEmpty() && failed.incrementAndGet() <= 2) {
                throw SecurityException("ouvinte indisponível")
            }
            arrayOf(value)
        }

        service.onNotificationPosted(value)

        awaitState(second, "SENT")
        assertEquals("SENT", state(first))
        delay(300)
        assertEquals("cada uma sai uma vez", 2, shadowOf(context).broadcastIntents.size)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test(timeout = 60_000)
    fun `a tray that stays unreadable after the first confirmation closes the second and warns`() = runBlocking<Unit> {
        val value = twoConfirmations()
        val (first, second) = lineIds(value)
        service.replyPacing = ReplyPacing.None
        service.activeNotificationsProvider = {
            if (shadowOf(context).broadcastIntents.isNotEmpty()) throw SecurityException("ouvinte indisponível")
            arrayOf(value)
        }

        service.onNotificationPosted(value)

        assertClosedAndWarned(second)
        assertEquals("SENT", state(first))
        assertEquals(1, shadowOf(context).broadcastIntents.size)
    }

    @Test(timeout = 30_000)
    fun `control - a newer notification of the same chat keeps the confirmation queued`() = runBlocking<Unit> {
        val old = sbn("1" to now - 2_000L)
        val newer = sbn("1" to now - 2_000L, "oi" to now - 500L)
        val line = lineIds(old).single()
        db.dao().insertEvent(InboundEventEntity(line.removePrefix("reply:"), now - 2_000L))
        queuedConfirmation(line)
        service.activeNotificationsProvider = { arrayOf(newer) }
        settings.setListenerConnected(true)

        service.onNotificationPosted(old)
        delay(1_500)

        assertEquals("PENDING", state(line))
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test(timeout = 30_000)
    fun `a notification dismissed before the robot got to it closes the confirmation and warns`() = runBlocking<Unit> {
        val value = sbn("1" to now - 2_000L)
        val line = lineIds(value).single()
        db.dao().insertEvent(InboundEventEntity(line.removePrefix("reply:"), now - 2_000L))
        queuedConfirmation(line)
        connect()
        service.activeNotificationsProvider = { emptyArray() }

        service.onNotificationPosted(value)

        assertClosedAndWarned(line)
    }

    @Test(timeout = 30_000)
    fun `a notification that comes back within a second is answered instead of reported as unsent`() = runBlocking<Unit> {
        val value = sbn("1" to now - 2_000L)
        val line = lineIds(value).single()
        db.dao().insertEvent(InboundEventEntity(line.removePrefix("reply:"), now - 2_000L))
        queuedConfirmation(line)
        connect()
        val gone = AtomicBoolean(true)
        service.replyPacing = ReplyPacing.None
        service.activeNotificationsProvider = { if (gone.get()) emptyArray() else arrayOf(value) }

        service.onNotificationPosted(value)
        delay(400)
        gone.set(false) // o WhatsApp só tinha tirado para repor

        awaitState(line, "SENT")
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test(timeout = 30_000)
    fun `reconnecting with the notification gone closes the orphan confirmation and warns`() = runBlocking<Unit> {
        queuedConfirmation("reply:orfa")

        reconnect()

        assertClosedAndWarned("reply:orfa")
    }

    @Test(timeout = 30_000)
    fun `reconnecting closes the confirmation of an order from days ago without a warning`() = runBlocking<Unit> {
        queuedConfirmation("reply:velha", orderedAt = now - 3 * 86_400_000L)

        reconnect()

        awaitState("reply:velha", "CANCELLED")
        delay(300)
        assertTrue("aviso velho não ajuda", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test(timeout = 60_000)
    fun `a notification replaced during a retry is answered by the new one instead of reported as unsent`() = runBlocking<Unit> {
        goToReview()
        connect()
        val value = sbn("1" to now - 2_000L)
        val newer = sbn("1" to now - 2_000L, "oi" to now - 500L)
        val gone = AtomicBoolean(true)

        val failed = postWithTrayFailing(value, failures = 2) { if (gone.get()) emptyArray() else arrayOf(newer) }
        withTimeoutOrNull(10_000) { while (failed.get() < 2) delay(20) }
        delay(1_400) // a 2ª tentativa (1 s depois) já viu a bandeja vazia
        gone.set(false)
        service.onNotificationPosted(newer)

        awaitState(lineIds(value).single(), "SENT")
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test(timeout = 60_000)
    fun `a notification swapped right after the order was saved sends the confirmation without a false warning`() = runBlocking<Unit> {
        goToReview()
        connect()
        val value = sbn("1" to now - 2_000L)
        val newer = sbn("1" to now - 2_000L, "obrigado" to now - 500L)
        val gone = AtomicBoolean(false)
        val swapped = AtomicBoolean(false)
        val pacing = AtomicBoolean(true)
        service.replyPacing = ReplyPacing { if (pacing.getAndSet(false)) gone.set(true) }
        service.activeNotificationsProvider = {
            when {
                swapped.get() -> arrayOf(newer)
                gone.get() -> emptyArray()
                else -> arrayOf(value)
            }
        }

        service.onNotificationPosted(value)
        withTimeoutOrNull(10_000) { while (!gone.get()) delay(20) }
        assertTrue("o pedido precisa ter chegado ao envio", gone.get())
        delay(300)
        swapped.set(true)
        service.onNotificationPosted(newer)

        awaitState(lineIds(value).single(), "SENT")
        assertTrue("a confirmação saiu: não há o que avisar", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test(timeout = 30_000)
    fun `control - reconnecting with the notification still there sends the confirmation instead of closing it`() = runBlocking<Unit> {
        val value = sbn("1" to now - 2_000L)
        val line = lineIds(value).single()
        db.dao().insertEvent(InboundEventEntity(line.removePrefix("reply:"), now - 2_000L))
        queuedConfirmation(line)
        service.replyPacing = ReplyPacing.None
        service.activeNotificationsProvider = { arrayOf(value) }

        service.onListenerConnected()

        awaitState(line, "SENT")
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test(timeout = 60_000)
    fun `an unreadable tray on all tries closes an older confirmation not in the new batch only on the last try and warns once`() = runBlocking<Unit> {
        val oldId = "reply:lote-anterior"
        queuedConfirmation(oldId)
        connect()
        val value = sbn("oi" to now - 1_000L)
        assertTrue("o evento antigo não está no lote novo", oldId !in lineIds(value))
        val reads = AtomicInteger(0)
        val lastTryReached = CountDownLatch(1)
        val releaseLastTry = CountDownLatch(1)
        service.activeNotificationsProvider = {
            if (reads.incrementAndGet() > OperationalEventDispatcher.MAX_RETRIES) {
                lastTryReached.countDown()
                releaseLastTry.await(10, TimeUnit.SECONDS)
            }
            throw SecurityException("ouvinte indisponível")
        }

        try {
            service.onNotificationPosted(value)

            // Só chega na última tentativa depois que as tentativas anteriores (0 e 1) já rodaram sem encerrar nada.
            assertTrue("a última tentativa precisa rodar", lastTryReached.await(15, TimeUnit.SECONDS))
            assertEquals("enquanto há tentativa sobrando nada é encerrado", "PENDING", state(oldId))
            assertTrue("sem aviso antes da última tentativa", settings.dismissedConfirmationWarnings.isEmpty())
        } finally {
            releaseLastTry.countDown()
        }

        assertClosedAndWarned(oldId)
        assertEquals("o aviso de confirmação não enviada sai uma vez", 1, settings.dismissedConfirmationWarnings.size)
        assertEquals(0, shadowOf(context).broadcastIntents.size)
    }
}
