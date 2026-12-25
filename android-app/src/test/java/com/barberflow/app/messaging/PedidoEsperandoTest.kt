package com.barberflow.app.messaging

import android.app.AlarmManager
import android.app.Notification
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** O celular parou de tocar porque alguém encostou nele, e o pedido continuou sem resposta: toca de novo, mas não para sempre. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PedidoEsperandoTest : OwnerNoticeHarness() {
    private val alarmes get() = shadowOf(context.getSystemService(AlarmManager::class.java))
    private suspend fun pede(): Long { say(chat, *untilReview, "1"); return allOrders().single().order.createdAt }

    @Test fun `an order nobody accepted rings again after 5 and 15 minutes and then stops`() = runBlocking {
        val chegou = pede()
        assertNotNull("o pedido novo já deixa o lembrete marcado", alarmes.peekNextScheduledAlarm())
        PedidoEsperando.conferir(context, db, chegou + 5 * 60_000L)
        val aviso = requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO))
        assertEquals("1 pedido esperando a casa", aviso.title())
        assertTrue("toca até alguém reagir", aviso.flags and Notification.FLAG_INSISTENT != 0)
        assertTrue("nada do cliente no lembrete", "Lucas" !in aviso.extras.toString())
        OrderAlerts(context).calar()
        assertTrue("encostou em outra tela: cala, mas o aviso fica", requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO)).flags and Notification.FLAG_INSISTENT == 0)
        OrderAlerts(context).tirarLembrete(); assertNull("abriu a fila de Pedidos", orderPosted(PedidoEsperando.TAG_AVISO))
        PedidoEsperando.conferir(context, db, chegou + 15 * 60_000L); assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO))
        assertNull("depois do segundo, silêncio", alarmes.peekNextScheduledAlarm())
    }

    /** O Android matou o app depois de gravar o pedido e antes de avisar: sem isto, a casa não ficava sabendo de jeito nenhum. */
    @Test fun `the robot coming back arms the reminder of an order that never warned`() = runBlocking {
        val chegou = pede()
        fun lembretes() = alarmes.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == PedidoEsperando.ACTION }
        lembretes().forEach { context.getSystemService(AlarmManager::class.java).cancel(requireNotNull(it.operation)) }
        assertTrue(lembretes().isEmpty())
        MessagingSettings(context).apply { operationalEnabled = true; paused = false }
        val servico = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            servico.get().databaseProvider = { db }
            servico.get().clock = { chegou + 60_000L }
            servico.get().activeNotificationsProvider = { emptyArray() }
            servico.get().onListenerConnected()
            var vezes = 0
            while (lembretes().isEmpty() && vezes++ < 200) Thread.sleep(25)
            assertEquals(1, lembretes().size)
        } finally {
            servico.destroy()
        }
    }

    @Test fun `a ring already due when the robot comes back is heard once, not lost and not repeated`() = runBlocking {
        val min = 60_000L; val chegou = pede()
        PedidoEsperando.aoVoltar(context, db, chegou + 3 * min); assertNull("ainda não venceu nada", orderPosted(PedidoEsperando.TAG_AVISO))
        PedidoEsperando.aoVoltar(context, db, chegou + 6 * min); assertNotNull("o alarme dos 5 min não tinha chegado", orderPosted(PedidoEsperando.TAG_AVISO))
        OrderAlerts(context).tirarLembrete()
        PedidoEsperando.aoVoltar(context, db, chegou + 7 * min); assertNull("caiu e voltou: não toca de novo", orderPosted(PedidoEsperando.TAG_AVISO))
        PedidoEsperando.aoVoltar(context, db, chegou + 20 * min); assertNotNull("voltou depois dos 15 min", orderPosted(PedidoEsperando.TAG_AVISO))
        OrderAlerts(context).tirarLembrete()
        PedidoEsperando.aoVoltar(context, db, chegou + 40 * min); assertNull(orderPosted(PedidoEsperando.TAG_AVISO))
    }

    @Test fun `accepted or refused orders never ring again`() = runBlocking {
        val chegou = pede()
        OrderStore(db).moveStatus(allOrders().single().order.id, OrderStatus.ACCEPTED, chegou + 60_000L)
        PedidoEsperando.conferir(context, db, chegou + 5 * 60_000L)
        assertNull(orderPosted(PedidoEsperando.TAG_AVISO)); assertNull(alarmes.peekNextScheduledAlarm())
    }

    @Test fun `turning the phone back on rings for a recent order and arms the next ring`() = runBlocking {
        val chegou = pede()
        PedidoEsperando.aoLigar(context, db, chegou + 2 * 60_000L)
        assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO)); assertNotNull(alarmes.peekNextScheduledAlarm())
        OrderAlerts(context).tirarLembrete()
        PedidoEsperando.aoLigar(context, db, chegou + 2 * 3_600_000L)
        assertNull("pedido de horas atrás não toca toda vez que o celular liga", orderPosted(PedidoEsperando.TAG_AVISO))
    }

    /** O de 72 minutos não faz tocar sozinho, mas também espera: "1 pedido" faria a casa aceitar um e esquecer o outro. */
    @Test fun `the warning counts every waiting order and tells the wait of the oldest`() = runBlocking {
        val min = 60_000L; val agora = clock
        db.orders().insertOrder(testOrderEntity("velho", 1, createdAt = agora - 72 * min)); db.orders().insertOrder(testOrderEntity("esquecido", 2, createdAt = agora - 13 * 60 * min))
        for (toca in listOf<suspend () -> Unit>({ PedidoEsperando.aoLigar(context, db, agora) }, { PedidoEsperando.aoVoltar(context, db, agora) })) {
            toca(); assertNull("só pedido de mais de uma hora não toca", orderPosted(PedidoEsperando.TAG_AVISO))
        }
        db.orders().insertOrder(testOrderEntity("novo", 3, createdAt = agora - 7 * min))
        for (toca in listOf<suspend () -> Unit>({ PedidoEsperando.aoVoltar(context, db, agora) }, { PedidoEsperando.aoLigar(context, db, agora) })) {
            toca()
            val aviso = requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO))
            assertEquals("2 pedidos esperando a casa", aviso.title())
            assertTrue("a espera do mais antigo", "há 72 min" in aviso.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            OrderAlerts(context).tirarLembrete()
        }
    }

    @Test fun `the reminder check forgets who saw an order that no longer waits`() = runBlocking {
        val chegou = pede(); val id = allOrders().single().order.id
        PedidoVisto.ver(context, id, chegou); PedidoVisto.ver(context, "recusado", chegou)
        PedidoEsperando.conferir(context, db, chegou + 5 * 60_000L)
        assertEquals(chegou, PedidoVisto.vistoEm(context, id)); assertNull(PedidoVisto.vistoEm(context, "recusado"))
        PedidoEsperando.conferir(context, db, chegou + 12 * 3_600_000L + 1)
        assertNull("depois de 12 horas não toca mais: a marca não serve para nada", PedidoVisto.vistoEm(context, id))
    }

    @Test fun `the next ring is the first one still ahead`() {
        val min = 60_000L
        assertEquals(5 * min, PedidoEsperando.proximoToque(listOf(0L), 0L))
        assertEquals(15 * min, PedidoEsperando.proximoToque(listOf(0L), 5 * min))
        assertEquals(8 * min, PedidoEsperando.proximoToque(listOf(0L, 3 * min), 5 * min))
        assertNull(PedidoEsperando.proximoToque(listOf(0L), 15 * min))
        assertNull(PedidoEsperando.proximoToque(emptyList(), 0L))
    }
}
