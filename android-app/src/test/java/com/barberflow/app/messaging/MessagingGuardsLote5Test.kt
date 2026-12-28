package com.barberflow.app.messaging

import android.app.Notification
import android.app.Person
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import java.util.concurrent.atomic.AtomicInteger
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
import org.robolectric.annotation.Config

/**
 * Cobertura dos hardening do Lote 5 em Parser, MessagingSettings, deliverOperationalReply,
 * sanitizacao de nomes em avisos e StoppedWithoutWarning.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MessagingGuardsLote5Test {
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var settings: MessagingSettings
    private val convId = "wa:" + "b".repeat(64)
    private val t0 = 1_750_000_000_000L
    private val originalBootCountProvider = StoppedWithoutWarning.bootCountProvider

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        settings = MessagingSettings(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        db.openHelper.writableDatabase
    }

    @After
    fun tearDown() {
        StoppedWithoutWarning.bootCountProvider = originalBootCountProvider
        settings.setListenerConnected(false)
        db.close()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test(timeout = 30_000)
    fun `OperationalNotificationParser ignora ZWJ isolado mas preserva emoji ZWJ e rejeita JID nao pessoal`() {
        val zwjOnly = WhatsAppTestNotifications.build(
            context,
            WhatsAppTestNotifications.customer("\u200D", t0),
        )
        assertNull("ZWJ isolado nao conta como corpo visivel", OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, zwjOnly))

        val zwjWithSpaces = WhatsAppTestNotifications.build(
            context,
            WhatsAppTestNotifications.customer("\u200E\u200D \uFE0F\u200D", t0),
        )
        assertNull(OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, zwjWithSpaces))

        val familyEmoji = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val validZwj = WhatsAppTestNotifications.build(
            context,
            WhatsAppTestNotifications.customer(familyEmoji, t0),
        )
        val parsed = OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, validZwj)
        assertNotNull("emoji ZWJ continua valido", parsed)
        assertEquals(familyEmoji, parsed?.events?.single()?.body)

        for (nonPersonal in listOf("12036301@g.us", "status@broadcast", "12345@newsletter", "123@\u200Bg.us")) {
            val notif = WhatsAppTestNotifications.build(
                context,
                WhatsAppTestNotifications.customer("Oi", t0),
                shortcut = nonPersonal,
            )
            assertNull("JID nao pessoal $nonPersonal deve ser recusado", OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, notif))
        }
    }

    @Test(timeout = 30_000)
    fun `NotificationParser rejeita JID nao pessoal em shortcut, person e EXTRA_MESSAGING_PERSON`() {
        val groupShortcut = WhatsAppTestNotifications.build(
            context,
            WhatsAppTestNotifications.customer("Oi", t0),
            shortcut = "12036301@g.us",
        )
        assertNull(NotificationParser.parse("com.whatsapp.w4b", "k1", groupShortcut, t0))

        val self = Person.Builder().setName("Você").setKey("self").build()
        val peerNewsletter = Person.Builder().setName("Canal").setKey("canal@newsletter").build()
        val style = Notification.MessagingStyle(self)
            .setGroupConversation(false)
            .addMessage(Notification.MessagingStyle.Message("Oi", t0, peerNewsletter))
        val notifPeer = Notification.Builder(context, "test")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId("553499990001@s.whatsapp.net")
            .setStyle(style)
            .build()
        assertNull(NotificationParser.parse("com.whatsapp.w4b", "k2", notifPeer, t0))

        val normal = WhatsAppTestNotifications.build(
            context,
            WhatsAppTestNotifications.customer("Oi", t0),
        )
        val parsed = NotificationParser.parse("com.whatsapp.w4b", "k3", normal, t0)
        assertNotNull(parsed)
        assertEquals("Oi", parsed?.body)

        // EXTRA_MESSAGING_PERSON com tipo invalido nao lanca e retorna null
        val corrupted = WhatsAppTestNotifications.build(
            context,
            WhatsAppTestNotifications.customer("Oi", t0),
        )
        corrupted.extras.putString(Notification.EXTRA_MESSAGING_PERSON, "invalido")
        assertNull(NotificationParser.parse("com.whatsapp.w4b", "k4", corrupted, t0))
    }

    @Test(timeout = 30_000)
    fun `deliverOperationalReply chama extraPermitted uma vez e nao consome cota se inativo`() = runBlocking {
        db.dao().saveClient(ClientEntity("cli-q", "Ana", "(34) 99999-3333"))
        val binding = MessagingBindingEntity(
            conversationId = convId,
            displayLabel = "Ana",
            clientId = "cli-q",
            paused = false,
            lastSeenAt = t0,
            automationSince = 100L,
        )
        db.dao().saveMessagingBinding(binding)
        settings.operationalEnabled = true
        settings.paused = false
        settings.setListenerConnected(true)

        val extraCalls = AtomicInteger(0)
        val bindings = ConversationBindings(db)

        // Caso 1: extraPermitted pausa o robo antes de claimOperationalReplyOutcomeIfActive -> nao consome cota
        val blocked = deliverOperationalReply(
            bindings = bindings,
            settings = settings,
            expected = binding,
            conversationId = convId,
            now = { t0 },
            extraPermitted = {
                extraCalls.incrementAndGet()
                settings.paused = true
                true
            },
            effect = { SendResult.Sent },
        )
        assertTrue(blocked is SendResult.Unavailable)
        assertEquals("extraPermitted deve ser chamado apenas uma vez", 1, extraCalls.get())
        assertEquals(
            "cota global nao pode ter sido consumida quando claimOperationalReplyOutcomeIfActive retornou null",
            0,
            context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).getInt("op_hour_count", 0),
        )

        // Caso 2: ativo -> envia e chama extraPermitted exatamente uma vez
        settings.paused = false
        extraCalls.set(0)
        val sent = deliverOperationalReply(
            bindings = bindings,
            settings = settings,
            expected = binding,
            conversationId = convId,
            now = { t0 },
            extraPermitted = {
                extraCalls.incrementAndGet()
                true
            },
            effect = { SendResult.Sent },
        )
        assertEquals(SendResult.Sent, sent)
        assertEquals(1, extraCalls.get())
    }

    @Test(timeout = 30_000)
    fun `alertStillApplies FALHAS respeita isPausedForFailures e claim trata recuo de relogio`() {
        settings.operationalEnabled = true
        settings.paused = false
        assertFalse(settings.alertStillApplies(RobotAlertKind.FALHAS))

        // Pausa manual nao ativa FALHAS
        settings.paused = true
        assertFalse("pausa manual nao deve ativar alerta FALHAS", settings.alertStillApplies(RobotAlertKind.FALHAS))

        // Pausa horaria nao ativa FALHAS
        settings.paused = false
        settings.pauseForGlobalHourlyLimit()
        assertFalse("pausa horaria nao deve ativar alerta FALHAS", settings.alertStillApplies(RobotAlertKind.FALHAS))

        // 3 falhas ou pauseForSafety ativam FALHAS; pausa manual subsequente desativa
        settings.paused = false
        repeat(3) { settings.recordOperationalResult(SendResult.Failed("erro")) }
        assertTrue(settings.alertStillApplies(RobotAlertKind.FALHAS))
        settings.paused = true
        assertFalse("pausa manual apos 3 falhas deve limpar estado de falha", settings.alertStillApplies(RobotAlertKind.FALHAS))

        settings.paused = false
        assertTrue(settings.pauseForSafety("fatal"))
        assertTrue("pauseForSafety deve manter pausedForFailures()", settings.pausedForFailures())
        assertTrue("pauseForSafety deve ativar alerta FALHAS", settings.alertStillApplies(RobotAlertKind.FALHAS))
        // Segunda chamada a pauseForSafety preserva marca de falha e primeiro diagnostico
        assertFalse(settings.pauseForSafety("segundo"))
        assertTrue(settings.pausedForFailures())
        assertTrue(settings.alertStillApplies(RobotAlertKind.FALHAS))
        assertEquals("fatal", settings.lastDiagnostic)
        // Pausa manual subsequente limpa estado de falha
        settings.paused = true
        assertFalse(settings.pausedForFailures())
        assertFalse(settings.alertStillApplies(RobotAlertKind.FALHAS))

        // claim com recuo de relogio nao bloqueia nova mensagem
        val msg1 = IncomingMessage("ev-1", "chat-1", "Joao", "oi", t0)
        val msg2 = IncomingMessage("ev-2", "chat-1", "Joao", "oi", t0 - 10_000L)
        assertTrue(settings.claim(msg1, t0))
        assertTrue("recuo de relogio nao deve bloquear claim", settings.claim(msg2, t0 - 10_000L))
    }

    @Test(timeout = 30_000)
    fun `sanitizacao de nomes remove C0 DEL C1 bidi NEL e rejeita wa e ZWJ isolado em avisos`() {
        assertEquals("Maria Silva", sanitizeClientDisplayNameOrNull("\u202EMaria\u0007\u0085\u009BSilva\u200B"))
        assertNull(sanitizeClientDisplayNameOrNull("wa:1234567890"))
        assertNull(sanitizeClientDisplayNameOrNull("\u200D\u200B\u0007\u009B"))
        assertEquals(
            "A resposta do pedido de cliente já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp.",
            respostaNaoEnviada("\u202E\u0007\u200D"),
        )
        assertEquals(
            "Pedido novo de Ana — R$ 10,00",
            OrderAlerts.title(OrderNoticeKind.CREATED, "\u202EAna\u0007\u009B", 1_000L),
        )
        assertEquals(
            "Pedido cancelado: Cliente — R$ 10,00",
            OrderAlerts.title(OrderNoticeKind.CANCELLED, "wa:abcdef", 1_000L),
        )
    }

    @Test(timeout = 30_000)
    fun `esquecerNomes apaga aviso e diagnostico legados gravados com nome cru antes da sanitizacao`() {
        val rawName = "\u200BMaria"
        val legacyMessage = "A resposta do pedido de $rawName já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        assertTrue(settings.recordDismissedConfirmationWarning(legacyMessage, atEpochMs = t0, clientId = "cli-leg"))
        settings.diagnostic(legacyMessage)

        settings.esquecerNomes(listOf(rawName))

        val warnings = settings.dismissedConfirmationWarnings
        assertEquals(1, warnings.size)
        assertEquals(respostaNaoEnviada(null), warnings.single().message)
        assertEquals("cli-leg", warnings.single().clientId)
        assertEquals(respostaNaoEnviada(null), settings.lastDiagnostic)
    }

    @Test(timeout = 30_000)
    fun `StoppedWithoutWarning preserva lastBootCount valido quando bootCountProvider retorna negativo`() {
        val watch = RobotWatchState(context)
        watch.lastVersionCode = 10
        watch.lastBootCount = 42
        StoppedWithoutWarning.bootCountProvider = { -1 }

        StoppedWithoutWarning.onAppCreate(context, versionCode = 10, now = t0, keepAliveOn = true)

        assertEquals(42, watch.lastBootCount)
    }
}
