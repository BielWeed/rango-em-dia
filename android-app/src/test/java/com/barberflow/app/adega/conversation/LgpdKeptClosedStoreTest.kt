package com.barberflow.app.adega.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * APAGAR -> 2 (Cancelar) com a loja FECHADA (Adega 0.3.6). O menu principal oferecia "1 Fazer pedido" etc. e, com a loja
 * fechada, esses números caem no aviso de loja fechada, que depois da primeira vez sai calado: o cliente ficava num menu mudo.
 * Agora responde "não apaguei nada" com o aviso de loja fechada e o horário. Loja aberta e cadastro incompleto seguem iguais.
 */
class LgpdKeptClosedStoreTest {
    private var keySeq = 0
    private val machine = OrderStateMachine { "key-${++keySeq}" }
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    private val closed = AdegaTestFixture.context(storeStatus = AdegaTestFixture.closedStatus)
    private val start = OrderConversationState(orderKey = "key-0")

    private fun handle(state: OrderConversationState, text: String, ctx: OrderTurnContext) =
        machine.handle(state, OrderInput(text), ctx) as OrderDecision.Reply

    /** "apagar" e depois "2": devolve a decisão do "2". */
    private fun apagarThenCancel(from: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        val ask = handle(from, "apagar", ctx)
        assertEquals(OrderReply.LgpdConfirm, ask.reply)
        assertEquals(OrderStep.LGPD_CONFIRM, ask.next.step)
        return handle(ask.next, "2", ctx.copy(now = ctx.now + 1_000L))
    }

    @Test
    fun `closed store without a previous notice answers that nothing was erased and opens the window, then stays silent`() {
        val kept = apagarThenCancel(start, closed)

        val reply = kept.reply as OrderReply.LgpdKept
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(reply)
            assertTrue(text, text.startsWith("Pronto, não apaguei nada: seus dados continuam guardados."))
            assertTrue(text, text.contains("No momento estamos fechados."))
            assertTrue(text, text.contains("*Horário de funcionamento:* todos os dias, das 15:00 às 03:00"))
            assertFalse(text, text.contains("Fazer pedido"))
            assertEquals("sem opções", "", f.options(reply))
        }
        assertEquals(OrderStep.START, kept.next.step)
        assertNotEquals("orderKey novo", "key-0", kept.next.orderKey)
        assertTrue("nada foi apagado", kept.effects.none { it == OrderEffect.EraseCustomer })
        assertTrue(kept.effects.isEmpty())
        assertEquals("a janela abriu", closed.now + 1_000L + 3_600_000L, kept.next.closedNoticeUntil)
        assertTrue("o coordenador guarda o id da outbox do aviso", kept.closedNoticeIssued)

        // O aviso saiu; o turno seguinte ("oi", loja ainda fechada) fica calado: o aviso não repete.
        val delivered = kept.next.copy(closedNoticeOutboxId = "reply:e2")
        val third = handle(delivered, "oi", closed.copy(now = closed.now + 5_000L, closedNoticeDelivered = true))
        assertNull("a janela aberta pelo LgpdKept vale", third.reply)
        assertFalse(third.closedNoticeIssued)
    }

    @Test
    fun `closed store with the notice already delivered still answers the cancel`() {
        val warned = start.copy(closedNoticeUntil = closed.now + 3_600_000L, closedNoticeOutboxId = "reply:e1")
        val ctx = closed.copy(closedNoticeDelivered = true)

        val kept = apagarThenCancel(warned, ctx)

        assertTrue("o aviso entregue não cala o LgpdKept", kept.reply is OrderReply.LgpdKept)
        assertTrue(kept.closedNoticeIssued)
        assertEquals("a janela renova a partir de agora", ctx.now + 1_000L + 3_600_000L, kept.next.closedNoticeUntil)
        assertNull("o id antigo não vale para o aviso novo", kept.next.closedNoticeOutboxId)

        // Controle: o mesmo contexto cala o aviso comum de loja fechada (o teste enxerga a diferença).
        val control = handle(warned, "tem cerveja?", ctx)
        assertNull(control.reply)
    }

    @Test
    fun `open store still goes back to the main menu`() {
        val open = AdegaTestFixture.context()
        val kept = apagarThenCancel(start, open)
        assertTrue(kept.reply is OrderReply.MainMenu)
        assertEquals(OrderStep.MAIN_MENU, kept.next.step)
    }

    @Test
    fun `closed store with only the manual switch (no opening hours) answers without the hours line`() {
        val noGrid = AdegaTestFixture.context(storeStatus = AdegaTestFixture.closedStatus, hours = emptyList())
        val kept = apagarThenCancel(start, noGrid)

        val reply = kept.reply as OrderReply.LgpdKept
        assertEquals("", reply.openingHours)
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(reply)
            assertTrue(text, text.contains("não apaguei nada"))
            assertTrue(text, text.contains("No momento estamos fechados."))
            assertFalse(text, text.contains("Horário de funcionamento"))
        }
        assertTrue(kept.closedNoticeIssued)
    }

    @Test
    fun `after a finished order the cancel with the store closed starts a new order key`() {
        val complete = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "k-previous")
        val kept = apagarThenCancel(complete, closed)

        assertTrue(kept.reply is OrderReply.LgpdKept)
        assertNotEquals("k-previous", kept.next.orderKey)
        assertNotNull(kept.next.orderKey)
        assertEquals(OrderStep.START, kept.next.step)
    }

    @Test
    fun `the cancel keeps the minor flag of the session`() {
        val kept = apagarThenCancel(start.copy(minorThisSession = true), closed.copy(customer = AdegaTestFixture.confirmedCustomer().copy(age18ConfirmedAt = null)))
        assertTrue(kept.reply is OrderReply.LgpdKept)
        assertTrue(kept.next.minorThisSession)
    }

    @Test
    fun `closed store with incomplete registration keeps asking the missing data`() {
        val noName = AdegaTestFixture.context(storeStatus = AdegaTestFixture.closedStatus, customer = AdegaTestFixture.newCustomer())
        val kept = apagarThenCancel(start, noName)
        assertTrue(kept.reply is OrderReply.AskName)
        assertEquals(OrderStep.ASK_NAME, kept.next.step)
    }
}
