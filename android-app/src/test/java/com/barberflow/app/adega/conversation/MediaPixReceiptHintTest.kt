package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.messaging.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O comprovante Pix só pode prometer "responda *3*" onde o 3 de fato acompanha o pedido (menu principal, ou logo depois
 * do pedido de quem já tem cadastro completo). Quem ficou em START sem cadastro completo (ex.: menor de idade depois de a
 * loja devolver a conversa ao robô) cai em `handleStart` com o 3; aí o texto manda escrever STATUS, que vale em qualquer passo.
 */
class MediaPixReceiptHintTest {
    private val machine = OrderStateMachine { "pix-key" }
    private val formatter = OrderReplyFormatter(withEmojis = true)
    private val pixOrder = AdegaTestFixture.sampleOrder(orderNumber = 14, status = OrderStatus.NEW)

    private fun receipt(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply =
        machine.handle(state, OrderInput("[foto]", MediaKind.IMAGE), ctx) as OrderDecision.Reply

    @Test
    fun `receipt from a client without complete registration in START does not promise the number 3`() {
        val ctx = AdegaTestFixture.context(
            customer = AdegaTestFixture.confirmedCustomer().copy(age18ConfirmedAt = null),
            openOrders = listOf(pixOrder),
        )
        val state = OrderConversationState(step = OrderStep.START, orderKey = "pix-0")
        val r = receipt(state, ctx)

        val text = formatter.format(r.reply!!)
        assertTrue(text, text.contains("*#14*") || text.contains("#14"))
        assertFalse(text, text.contains("responda *3*"))
        assertTrue(text, text.contains("*STATUS*"))
        assertEquals("continua em START: o 3 não é atalho aqui", OrderStep.START, r.next.step)

        // E o que a mensagem promete funciona de verdade nesse estado.
        val status = machine.handle(r.next, OrderInput("STATUS"), ctx) as OrderDecision.Reply
        assertTrue(status.reply is OrderReply.OrderStatusReply)
        // Enquanto o 3 NÃO acompanha (cai no cadastro): é exatamente por isso que o texto não pode prometê-lo.
        val three = machine.handle(r.next, OrderInput("3"), ctx) as OrderDecision.Reply
        assertFalse(three.reply is OrderReply.OrderStatusReply)
    }

    @Test
    fun `receipt in the main menu keeps promising the number 3, and it works`() {
        val ctx = AdegaTestFixture.context(openOrders = listOf(pixOrder))
        val state = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "pix-1")
        val r = receipt(state, ctx)

        val text = formatter.format(r.reply!!)
        assertTrue(text, text.contains("responda *3*"))
        assertFalse(text, text.contains("STATUS"))
        val status = machine.handle(r.next, OrderInput("3"), ctx) as OrderDecision.Reply
        assertTrue(status.reply is OrderReply.OrderStatusReply)
    }

    @Test
    fun `receipt from a registered client still in START is taken to the menu and promises the number 3`() {
        val ctx = AdegaTestFixture.context(openOrders = listOf(pixOrder))
        val state = OrderConversationState(step = OrderStep.START, orderKey = "pix-2")
        val r = receipt(state, ctx)

        assertEquals(OrderStep.MAIN_MENU, r.next.step)
        assertTrue(formatter.format(r.reply!!).contains("responda *3*"))
    }

    @Test
    fun `receipt after a confirmed order of a complete registration promises the number 3`() {
        val ctx = AdegaTestFixture.context(openOrders = listOf(pixOrder))
        val state = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "pix-3")
        val r = receipt(state, ctx)

        assertTrue(formatter.format(r.reply!!).contains("responda *3*"))
        val status = machine.handle(r.next, OrderInput("3"), ctx) as OrderDecision.Reply
        assertTrue(status.reply is OrderReply.OrderStatusReply)
    }

    @Test
    fun `receipt in COMPLETE without complete registration does not promise the number 3`() {
        val ctx = AdegaTestFixture.context(
            customer = AdegaTestFixture.confirmedCustomer().copy(age18ConfirmedAt = null),
            openOrders = listOf(pixOrder),
        )
        val state = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "pix-4")
        val r = receipt(state, ctx)

        val text = formatter.format(r.reply!!)
        assertFalse(text, text.contains("responda *3*"))
        assertTrue(text, text.contains("*STATUS*"))
    }
}
