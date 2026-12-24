package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationManager
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Com um pedido tocando sem parar, o que é calado por isso não gasta limite de toque; o cancelamento sabe quem estava tocando. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PedidoTocandoEntregaTest : OwnerNoticeHarness() {
    @Before fun semNaoPerturbe() = manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)

    private fun Notification.toca() = groupAlertBehavior != Notification.GROUP_ALERT_SUMMARY
    private fun Notification.insiste() = flags and Notification.FLAG_INSISTENT != 0
    private val lembrete get() = orderPosted(PedidoEsperando.TAG_AVISO)

    private suspend fun pedidoChega(id: String, numero: Int) {
        db.orders().insertOrder(testOrderEntity(id, numero, createdAt = clock))
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated(id))
    }

    private suspend fun cancela(id: String) {
        OrderStore(db).moveStatus(id, OrderStatus.CANCELLED, clock + 1, "teste")
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCancelled(id))
    }

    @Test fun `quer falar com a casa calado pelo pedido nao gasta os 30 minutos`() = runBlocking {
        pedidoChega("p", 7)
        processor().process(batch(chat, event("ask", "loja")))
        assertTrue("aparece, calado", !requireNotNull(storeRequestPosted()).toca())
        assertTrue("a janela não foi gasta", StoreRequestThrottle(context).allows(chat, clock + 1_000L))
        OrderAlerts(context).tirarAtendidos(setOf("p"))
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.StoreRequested(chat, clock + 1_000L))
        assertTrue("o próximo toca", requireNotNull(storeRequestPosted()).toca())
        assertTrue("e agora gasta", !StoreRequestThrottle(context).allows(chat, clock + 2_000L))
    }

    @Test fun `foto do Pix e robo parado calados pelo pedido tambem nao gastam`() = runBlocking {
        pedidoChega("p", 7)
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.PrecisaOlhar(chat, AttentionReason.PIX_RECEIPT, at = clock))
        assertTrue(!requireNotNull(shadowOf(manager).getNotification(chat, AvisoDeOlhar.PIX_ID)).toca())
        assertTrue(StoreRequestThrottle(context).allows(StoreRequestThrottle.pix(chat), clock + 1_000L, StoreRequestThrottle.PIX_WINDOW_MS))
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.RoboParou(chat, false, false, clock))
        assertTrue(!requireNotNull(storeRequestPosted()).toca())
        assertTrue(StoreRequestThrottle(context).allows(chat, clock + 1_000L))
    }

    @Test fun `cancelado o pedido que tocava, o toque acaba e o cancelamento toca`() = runBlocking {
        pedidoChega("p", 7)
        cancela("p")
        val velho = requireNotNull(orderPosted("novo:p"))
        assertTrue("calado e sem insistir", !velho.insiste() && !velho.toca())
        assertTrue(!velho.extras.getBoolean(MARCA_TOCANDO))
        assertTrue("o cancelamento toca", requireNotNull(orderPosted("cancelado:p")).toca())
    }

    @Test fun `cancelado outro pedido enquanto um toca, o cancelamento sai calado`() = runBlocking {
        pedidoChega("a", 7)
        pedidoChega("b", 8)
        OrderAlerts(context).calar()
        pedidoChega("c", 9)
        val tocando = requireNotNull(orderPosted("novo:c"))
        cancela("a")
        assertTrue(!requireNotNull(orderPosted("cancelado:a")).toca())
        assertSame(tocando, orderPosted("novo:c"))
        assertTrue(tocando.insiste())
    }

    @Test fun `o lembrete do unico pedido esperando sai quando ele e cancelado, e o cancelamento toca`() = runBlocking {
        pedidoChega("p", 7)
        OrderAlerts(context).calar()
        PedidoEsperando.conferir(context, db, clock + 5 * 60_000L)
        assertTrue(requireNotNull(lembrete).insiste())
        cancela("p")
        assertNull("o lembrete falava só dele", lembrete)
        assertTrue(requireNotNull(orderPosted("cancelado:p")).toca())
    }

    @Test fun `com outro pedido esperando o lembrete segue tocando e o cancelamento sai calado`() = runBlocking {
        pedidoChega("p", 7)
        pedidoChega("q", 8)
        OrderAlerts(context).calar()
        PedidoEsperando.conferir(context, db, clock + 5 * 60_000L)
        val tocando = requireNotNull(lembrete)
        cancela("p")
        assertSame(tocando, lembrete)
        assertTrue(tocando.insiste())
        assertNotNull(orderPosted("cancelado:p"))
        assertTrue(!orderPosted("cancelado:p")!!.toca())
        assertEquals("o pedido que segue esperando continua na bandeja", true, orderPosted("novo:q") != null)
    }
}
