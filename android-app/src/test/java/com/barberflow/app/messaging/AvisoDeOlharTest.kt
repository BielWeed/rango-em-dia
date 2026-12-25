package com.barberflow.app.messaging

import android.app.Notification
import com.barberflow.app.MainActivity
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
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

/** "Já avisei a casa" precisa ser verdade: áudio, comprovante e "não entendi" chegam no celular do dono. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AvisoDeOlharTest : OwnerNoticeHarness() {
    private fun aviso(id: String = chat): Notification? = shadowOf(manager).getNotification(id, AvisoDeOlhar.NOTIFICATION_ID)
    private fun pix(): Notification? = shadowOf(manager).getNotification(chat, AvisoDeOlhar.PIX_ID)
    private suspend fun chega(motivo: AttentionReason, at: Long = clock) = OwnerNoticeDelivery.deliver(context, db, OwnerNotice.PrecisaOlhar(chat, motivo, at))
    private val Notification.mudo get() = groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY

    @Test fun `each reason says who and what to do and opens the right tab`() = runBlocking {
        chega(AttentionReason.PIX_RECEIPT)
        val pix = requireNotNull(pix())
        assertEquals("Lucas Teste mandou uma imagem", pix.title())
        assertEquals("Pode ser o comprovante do Pix. Confira no banco se o dinheiro caiu antes de liberar.", pix.bigText())
        assertEquals("PEDIDOS", shadowOf(pix.contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
        assertEquals("Um cliente precisa da casa", requireNotNull(pix.publicVersion).title())
        chega(AttentionReason.LOOP)
        assertEquals("O robô não entendeu Lucas Teste", requireNotNull(aviso()).title())
        assertEquals("CLIENTES", shadowOf(requireNotNull(aviso()).contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
    }

    /** A casa com dez pedidos no Pix precisa saber de qual é a foto, e o aviso vale também para o pedido que ela já aceitou. */
    @Test fun `pix receipt says which order it is when there is only one`() = runBlocking {
        fun texto() = requireNotNull(pix()).bigText()
        suspend fun pixOrder(numero: Int, status: OrderStatus = OrderStatus.NEW, forma: PaymentMethod = PaymentMethod.PIX, at: Long = clock) =
            db.orders().insertOrder(testOrderEntity("o-$numero", numero, clientId = "client", status = status.name, createdAt = at).copy(paymentMethod = forma.name))
        pixOrder(12); pixOrder(9, status = OrderStatus.DELIVERED); pixOrder(10, forma = PaymentMethod.CASH); pixOrder(7, at = clock - 13 * 3_600_000L)
        for (status in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED)) {
            db.orders().updateOrder(requireNotNull(db.orders().order("o-12")).copy(status = status.name)); chega(AttentionReason.PIX_RECEIPT)
            assertEquals("$status", "Pode ser o comprovante do Pix do pedido #12. Confira no banco se o dinheiro caiu antes de liberar.", texto())
        }
        // Na rua já não há o que liberar, e a foto pode ser da comida: o aviso manda olhar, sem dizer que é o Pix.
        db.orders().updateOrder(requireNotNull(db.orders().order("o-12")).copy(status = "OUT_FOR_DELIVERY")); chega(AttentionReason.PIX_RECEIPT)
        assertEquals("Abra a conversa: pode ser o comprovante do Pix do pedido #12.", texto()); assertEquals("Lucas Teste mandou uma imagem", requireNotNull(pix()).title())
        pixOrder(14, status = OrderStatus.OUT_FOR_DELIVERY); chega(AttentionReason.PIX_RECEIPT); assertEquals("Abra a conversa: pode ser o comprovante do Pix.", texto())
        pixOrder(15); chega(AttentionReason.PIX_RECEIPT); assertEquals("mais de um no Pix: não dá para saber", "Pode ser o comprovante do Pix. Confira no banco se o dinheiro caiu antes de liberar.", texto())
    }

    @Test fun `pix receipt of an order with a part on pix says its number`() = runBlocking {
        val divide = testOrderEntity("o-12", 12, clientId = "client", createdAt = clock).copy(paymentMethod = PaymentMethod.CASH.name)
        db.orders().insertOrder(divide.copy(observacao = "metade no pix e metade em dinheiro")); chega(AttentionReason.PIX_RECEIPT)
        assertEquals("Pode ser o comprovante do Pix do pedido #12. Confira no banco se o dinheiro caiu antes de liberar.", requireNotNull(pix()).bigText())
        db.orders().updateOrder(divide.copy(observacao = "metade no cartão e metade em dinheiro")); chega(AttentionReason.PIX_RECEIPT)
        assertEquals("Pode ser o comprovante do Pix. Confira no banco se o dinheiro caiu antes de liberar.", requireNotNull(pix()).bigText())
    }

    /** A foto pode ser do Pix que a casa cancelou: dizer o número do outro mandaria ela conferir o pedido errado. */
    @Test fun `pix receipt has no number while a cancelled pix may be the one`() = runBlocking {
        suspend fun cancelado(id: String, forma: PaymentMethod, ha: Long) = db.orders().insertOrder(testOrderEntity(id, id.hashCode(), clientId = "client", status = "CANCELLED", createdAt = clock - ha).copy(paymentMethod = forma.name, cancelledAt = clock - ha))
        suspend fun texto(): String { chega(AttentionReason.PIX_RECEIPT); return requireNotNull(pix()).bigText() }
        db.orders().insertOrder(testOrderEntity("o-12", 12, clientId = "client", createdAt = clock))
        cancelado("dinheiro", PaymentMethod.CASH, 60_000L); cancelado("ontem", PaymentMethod.PIX, 25 * 3_600_000L); assertEquals("Pode ser o comprovante do Pix do pedido #12. Confira no banco se o dinheiro caiu antes de liberar.", texto())
        cancelado("agora", PaymentMethod.PIX, 60_000L); assertEquals("Pode ser o comprovante do Pix. Confira no banco se o dinheiro caiu antes de liberar.", texto())
        db.orders().updateOrder(requireNotNull(db.orders().order("o-12")).copy(status = "OUT_FOR_DELIVERY")); assertEquals("Abra a conversa: pode ser o comprovante do Pix.", texto())
    }

    /** "Já paguei" não traz imagem nenhuma, e "é apto 32, quero outro pedido" não parou o robô: o aviso não pode dizer o contrário. */
    @Test fun `a written payment or note is not announced as a photo nor as a robot that came back`() = runBlocking {
        suspend fun escreveu(motivo: AttentionReason, pedido: Int? = null) = OwnerNoticeDelivery.deliver(context, db, OwnerNotice.PrecisaOlhar(chat, motivo, clock, pedido, escrito = true))
        fun texto() = requireNotNull(pix()).bigText()
        db.orders().insertOrder(testOrderEntity("o-12", 12, clientId = "client", createdAt = clock)); escreveu(AttentionReason.PIX_RECEIPT)
        assertEquals("Lucas Teste avisou do Pix", requireNotNull(pix()).title()); assertEquals("Pedido #12: confira no banco se o dinheiro caiu antes de liberar.", texto())
        db.orders().updateOrder(requireNotNull(db.orders().order("o-12")).copy(status = "OUT_FOR_DELIVERY")); escreveu(AttentionReason.PIX_RECEIPT); assertEquals("Confira no banco se o Pix do pedido #12 caiu.", texto())
        db.orders().insertOrder(testOrderEntity("o-13", 13, clientId = "client", createdAt = clock).copy(status = "OUT_FOR_DELIVERY")); escreveu(AttentionReason.PIX_RECEIPT); assertEquals("Confira no banco se o Pix caiu.", texto())
        escreveu(AttentionReason.HUMAN, 12)
        assertEquals("O último pedido é o #12. Leia a conversa no WhatsApp: o robô continua atendendo.", requireNotNull(shadowOf(manager).getNotification(chat, AvisoDeOlhar.RECADO_ID)).bigText())
    }

    @Test fun `many audios ring once but a pix receipt always rings`() = runBlocking {
        chega(AttentionReason.MEDIA); assertFalse(requireNotNull(aviso()).mudo)
        chega(AttentionReason.MEDIA, clock + 60_000L); assertTrue(requireNotNull(aviso()).mudo)
        chega(AttentionReason.PIX_RECEIPT, clock + 61_000L); assertFalse(requireNotNull(pix()).mudo)
        chega(AttentionReason.PIX_RECEIPT, clock + 65_000L); assertTrue("cinco fotos juntas tocam uma vez", requireNotNull(pix()).mudo)
        chega(AttentionReason.PIX_RECEIPT, clock + 61_000L + StoreRequestThrottle.PIX_WINDOW_MS); assertFalse(requireNotNull(pix()).mudo)
        chega(AttentionReason.MEDIA, clock + StoreRequestThrottle.WINDOW_MS); assertFalse(requireNotNull(aviso()).mudo)
    }

    /** O 0 que o próprio robô sugere apagava o recado antes de a casa ler. O aviso dele não pode tomar o lugar do comprovante. */
    @Test fun `a note left behind has its own notice next to the pix receipt`() = runBlocking {
        fun recado() = shadowOf(manager).getNotification(chat, AvisoDeOlhar.RECADO_ID)
        chega(AttentionReason.PIX_RECEIPT); OwnerNoticeDelivery.deliver(context, db, OwnerNotice.LeftWaiting(chat))
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.PrecisaOlhar(chat, AttentionReason.HUMAN, clock, pedido = 12))
        assertNotNull(pix()); val r = requireNotNull(recado())
        assertEquals("Lucas Teste quis falar com a casa", r.title()); assertEquals("O último pedido é o #12. Leia a conversa no WhatsApp: o robô já voltou a atender.", r.bigText())
        assertEquals("PEDIDOS", shadowOf(r.contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB)); assertFalse("nada tocou ainda", r.mudo)
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.PrecisaOlhar(chat, AttentionReason.HUMAN, clock + 60_000L)); assertTrue("já tocou uma vez", requireNotNull(recado()).mudo)
        StoreRequestAlerts(context).ownerReturned(chat); assertNull(recado()); assertNull(pix())
    }

    @Test fun `giving the conversation back and erasing data clear it, and a blocked contact never warns`() = runBlocking {
        chega(AttentionReason.PIX_RECEIPT); OwnerNoticeDelivery.deliver(context, db, OwnerNotice.LeftWaiting(chat)); assertNotNull("o 0 do cliente não some com o comprovante", pix())
        chega(AttentionReason.MEDIA); assertEquals("a localização que veio depois não toma o lugar do Pix", "Lucas Teste mandou uma imagem", requireNotNull(pix()).title()); assertNotNull(aviso())
        chega(AttentionReason.LOOP); StoreRequestAlerts(context).ownerReturned(chat); assertNull(aviso()); assertNull(pix())
        chega(AttentionReason.LOOP); chega(AttentionReason.PIX_RECEIPT); OwnerNoticeDelivery.cancelAll(context); assertNull(aviso()); assertNull(pix())
        assertTrue(bindings.block(chat)); chega(AttentionReason.LOOP); assertNull(aviso())
    }
}
