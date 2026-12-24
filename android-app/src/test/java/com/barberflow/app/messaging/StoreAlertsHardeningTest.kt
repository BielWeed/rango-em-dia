package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Três bordas dos avisos ao dono, vindas do Barber Flow (89ded08, 89468c8, bf65366), na forma da adega:
 * 1. canal de aviso desligado nas configurações do celular: o Android descarta o aviso sem erro, e quem avisa não pode contar
 *    isso como "avisei" (gastaria a guarda de som e a janela de 30 min de toque);
 * 2. sem nome de verdade ("Conversa", "Contato", "Cliente WhatsApp" são rótulos que o próprio app inventa), o aviso não chama
 *    a pessoa por esse rótulo;
 * 3. "Trocar cliente" confirmado sem trocar ninguém não tira da bandeja o aviso de quem espera a loja.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoreAlertsHardeningTest : OwnerNoticeHarness() {
    private val watch get() = context.getSharedPreferences("robot_watch", android.content.Context.MODE_PRIVATE)
    private val minute = 60_000L

    private fun block(channel: String) {
        manager.deleteNotificationChannel(channel)
        manager.createNotificationChannel(NotificationChannel(channel, "bloqueado", NotificationManager.IMPORTANCE_NONE))
    }

    @Before fun enableRobot() {
        MessagingSettings(context).apply { operationalEnabled = true; paused = false }
    }

    @After fun restoreChannels() {
        listOf(RobotAlerts.CHANNEL_PARADO, RobotAlerts.CHANNEL_PAUSA, StoreRequestAlerts.CHANNEL_ID, OrderAlerts.CHANNEL_ID)
            .forEach { manager.deleteNotificationChannel(it) }
        watch.edit().clear().commit()
        context.getSharedPreferences("store_request_throttle", android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun robotAlerts() = RobotAlerts(context, now = { clock }, zone = { zone })
    private fun robotPosted(): Notification? = shadowOf(manager).getNotification(RobotAlerts.NOTIFICATION_ID)

    // ---------- 1. canal desligado ----------

    @Test fun `a blocked loud channel posts nothing and burns neither the active alert nor the sound guard`() {
        block(RobotAlerts.CHANNEL_PARADO)

        assertFalse("o Android descarta o aviso: não é \"avisei\"", robotAlerts().raise(RobotAlertKind.FALHAS))

        assertNull(robotPosted())
        assertNull(watch.getString("alert_active_kind", null))
        assertEquals(0L, watch.getLong("alert_last_sound_at", 0L))
        assertFalse(RobotAlerts(context).hasActiveAlert())
    }

    @Test fun `a blocked hourly pause channel posts nothing and keeps the pause notice pending`() {
        block(RobotAlerts.CHANNEL_PARADO)

        assertFalse(robotAlerts().raise(RobotAlertKind.PAUSA_HORA, clock + 47 * minute))

        assertNull(robotPosted())
        assertNull(watch.getString("alert_active_kind", null))
        assertEquals(0L, watch.getLong("alert_active_resume_at", 0L))
    }

    @Test fun `a blocked loud channel does not stop a silent alert that goes to the open pause channel`() {
        watch.edit().putLong("alert_last_sound_at", clock - 5 * minute).commit()
        block(RobotAlerts.CHANNEL_PARADO)

        assertTrue(robotAlerts().raise(RobotAlertKind.DESCONECTADO))
        assertEquals(RobotAlerts.CHANNEL_PAUSA, requireNotNull(robotPosted()).channelId)
    }

    @Test fun `the Avisos desligados check still reports a blocked loud channel`() {
        assertTrue(RobotAlerts.areAlertsEnabled(context))
        block(RobotAlerts.CHANNEL_PARADO)
        assertFalse(RobotAlerts.areAlertsEnabled(context))
    }

    @Test fun `a blocked store request channel posts nothing and reports it, so the thirty minute ring window is kept`() = runBlocking {
        block(StoreRequestAlerts.CHANNEL_ID)

        assertFalse("false é o que impede o limite de 30 min de ser gasto no vazio", StoreRequestAlerts(context).raise(chat, "Lucas Teste"))
        assertNull(storeRequestPosted())

        // Pelo caminho de verdade (aviso da fila): nada é gravado no limite de toque.
        processor().process(batch(chat, event("ask", "loja")))
        assertNull(storeRequestPosted())
        assertTrue("o limite de toque não foi gasto", StoreRequestThrottle(context).allows(chat, clock))
    }

    @Test fun `a blocked order channel posts nothing and reports it`() {
        block(OrderAlerts.CHANNEL_ID)
        val notice = OrderNotice(OrderNoticeKind.CREATED, "ord-1", 14, "Lucas Teste", 6990L, "Centro")

        assertFalse(OrderAlerts(context).raise(notice))
        assertNull(orderPosted("novo:ord-1"))
    }

    // ---------- 2. sem nome de verdade ----------

    @Test fun `labels the robot invents are never shown as the customer name`() {
        for (label in listOf("", "   ", "Conversa", "Contato", "Cliente WhatsApp")) {
            assertTrue(StoreRequestAlerts(context).raise(chat, label))
            val notification = requireNotNull(storeRequestPosted())
            assertEquals("\"$label\"", StoreRequestAlerts.PUBLIC_TITLE, notification.title())
            assertEquals(
                "\"$label\"",
                "Até você devolver, o robô só avisa essa pessoa que a casa vai responder. Responda no WhatsApp e, quando terminar, devolva ao robô na tela Clientes.",
                notification.bigText(),
            )
        }
    }

    @Test fun `a real name keeps the personal title and first name`() {
        assertTrue(StoreRequestAlerts(context).raise(chat, "Marcos Alves"))
        val notification = requireNotNull(storeRequestPosted())
        assertEquals("Marcos Alves quer falar com a casa", notification.title())
        assertTrue(notification.bigText().startsWith("Até você devolver, o robô só avisa Marcos que a casa vai responder."))
    }

    @Test fun `a contact whose real name only starts like a placeholder keeps its name`() {
        assertTrue(StoreRequestAlerts(context).raise(chat, "Conversa Fiada Adega"))
        assertEquals("Conversa Fiada Adega quer falar com a casa", requireNotNull(storeRequestPosted()).title())
    }

    // ---------- 3. "Trocar cliente" sem trocar ----------

    private val leftWaiting = mutableListOf<String>()
    private suspend fun linkedBindings(): ConversationBindings {
        db.dao().saveClient(ClientEntity("client-other", "Pedro Teste", "", nameConfirmed = true))
        return ConversationBindings(db, onLeftWaiting = { leftWaiting += it })
    }

    @Test fun `relinking to the client it already has keeps the notice and the waiting state`() = runBlocking {
        val relinkBindings = linkedBindings()
        processor().process(batch(chat, event("ask", "loja")))
        assertEquals("HANDOFF", db.dao().conversation(chat)?.step)
        assertNotNull(storeRequestPosted())
        leftWaiting.clear()

        assertTrue("confirmar o mesmo cliente continua sendo sucesso", relinkBindings.relink(chat, "client"))

        assertEquals("HANDOFF", db.dao().conversation(chat)?.step)
        assertTrue("nada mudou: ninguém deixou de esperar", leftWaiting.isEmpty())
        assertNotNull(storeRequestPosted())
    }

    @Test fun `relinking to another client still takes the notice away`() = runBlocking {
        val relinkBindings = linkedBindings()
        processor().process(batch(chat, event("ask", "loja")))
        leftWaiting.clear()

        assertTrue(relinkBindings.relink(chat, "client-other"))

        assertEquals(listOf(chat), leftWaiting)
        assertNull(db.dao().conversation(chat))
    }

    @Test fun `a rejected relink never reports that the conversation left the waiting state`() = runBlocking {
        val relinkBindings = linkedBindings()
        processor().process(batch(chat, event("ask", "loja")))
        leftWaiting.clear()

        assertFalse(relinkBindings.relink(chat, "does-not-exist"))

        assertTrue(leftWaiting.isEmpty())
    }
}
