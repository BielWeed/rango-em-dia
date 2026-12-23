package com.barberflow.app.messaging

import android.app.AlarmManager
import android.app.Notification
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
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
        OrderAlerts(context).calar(); assertNull(orderPosted(PedidoEsperando.TAG_AVISO))
        PedidoEsperando.conferir(context, db, chegou + 15 * 60_000L); assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO))
        assertNull("depois do segundo, silêncio", alarmes.peekNextScheduledAlarm())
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
        OrderAlerts(context).calar()
        PedidoEsperando.aoLigar(context, db, chegou + 2 * 3_600_000L)
        assertNull("pedido de horas atrás não toca toda vez que o celular liga", orderPosted(PedidoEsperando.TAG_AVISO))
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
