package com.barberflow.app.messaging

import android.app.Notification
import com.barberflow.app.MainActivity
import com.barberflow.app.adega.domain.AttentionReason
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
        assertEquals("Lucas Teste mandou a imagem do Pix", pix.title())
        assertEquals("Confira no banco se o dinheiro caiu antes de aceitar o pedido.", pix.bigText())
        assertEquals("PEDIDOS", shadowOf(pix.contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
        assertEquals("Um cliente precisa da casa", requireNotNull(pix.publicVersion).title())
        chega(AttentionReason.LOOP)
        assertEquals("O robô não entendeu Lucas Teste", requireNotNull(aviso()).title())
        assertEquals("CLIENTES", shadowOf(requireNotNull(aviso()).contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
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
        chega(AttentionReason.MEDIA); assertEquals("a localização que veio depois não toma o lugar do Pix", "Lucas Teste mandou a imagem do Pix", requireNotNull(pix()).title()); assertNotNull(aviso())
        chega(AttentionReason.LOOP); StoreRequestAlerts(context).ownerReturned(chat); assertNull(aviso()); assertNull(pix())
        chega(AttentionReason.LOOP); chega(AttentionReason.PIX_RECEIPT); OwnerNoticeDelivery.cancelAll(context); assertNull(aviso()); assertNull(pix())
        assertTrue(bindings.block(chat)); chega(AttentionReason.LOOP); assertNull(aviso())
    }
}
