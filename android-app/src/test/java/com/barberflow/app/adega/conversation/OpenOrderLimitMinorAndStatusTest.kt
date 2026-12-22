package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Achados do revisor sobre o lote do limite de pedidos:
 * 1) o MENOR de idade (opção 2 da pergunta "tem 18?") nunca passa pelo menu principal, então o aviso do começo tinha de
 *    sair dali também, e não só na rede da confirmação (que joga o carrinho fora);
 * 2) cliente conhecido não tem limite, então a lista do STATUS tem teto e continua cabendo em uma mensagem.
 */
class OpenOrderLimitMinorAndStatusTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "min-${++keyCounter}" }
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    private val hourMs = 60L * 60_000L
    private val now = AdegaTestFixture.NOW

    private fun askAge() = OrderConversationState(step = OrderStep.ASK_AGE_18, orderKey = "min-0", firstContact = true)

    private fun open(number: Int, ageMs: Long, status: OrderStatus = OrderStatus.NEW): Order =
        AdegaTestFixture.sampleOrder(id = "ord-$number", orderNumber = number, status = status, createdAt = now - ageMs)

    private fun newNumber(vararg openOrders: Order) =
        AdegaTestFixture.context(isNewCustomer = true, openOrders = openOrders.toList())

    private fun knownCustomer(vararg openOrders: Order) =
        AdegaTestFixture.context(
            customer = AdegaTestFixture.confirmedCustomer(
                savedAddress = "Rua das Flores, 120",
                savedNeighborhoodId = AdegaTestFixture.nbCentro.id,
            ),
            isNewCustomer = false,
            openOrders = openOrders.toList(),
        )

    private fun reply(text: String, ctx: OrderTurnContext, state: OrderConversationState): OrderDecision.Reply =
        machine.handle(state, OrderInput(text), ctx) as OrderDecision.Reply

    private fun blockedText(number: Int) =
        "Seu pedido *#$number* ainda está em andamento.\n" +
            "Como é seu primeiro pedido com a gente, o próximo fica liberado assim que este for entregue. " +
            "Para acrescentar algo, fale com a loja:\n\n" +
            "3️⃣ Ver meu pedido\n" +
            "4️⃣ Falar com a loja\n" +
            "0️⃣ Menu principal"

    private fun noticeLine(number: Int) =
        "Você já tem o pedido *#$number* em andamento. Este será um *pedido separado*, com entrega própria."

    // ---------- menor de idade ----------

    @Test
    fun `minor with a new number and an open order is stopped at the menu and no catalog is sent`() {
        val r = reply("2", newNumber(open(12, ageMs = hourMs)), askAge())

        assertEquals(OrderStep.MAIN_MENU, r.next.step)
        assertTrue("segue menor na sessão", r.next.minorThisSession)
        assertTrue(r.next.menu.isEmpty())
        assertEquals(0, r.next.page)
        assertEquals(blockedText(12), withEmojis.format(r.reply!!))
        assertEquals(blockedText(12), plain.format(r.reply!!))
        assertFalse(withEmojis.format(r.reply!!).contains("Escolha uma categoria"))
    }

    @Test
    fun `the numbers 3 4 and 0 work from the minor's blocked menu and the minor stays restricted`() {
        val ctx = newNumber(open(12, ageMs = hourMs))
        val blocked = reply("2", ctx, askAge())

        assertTrue(reply("3", ctx, blocked.next).reply is OrderReply.OrderStatusReply)
        assertEquals(OrderStep.HANDOFF, reply("4", ctx, blocked.next).next.step)
        val menu = reply("0", ctx, blocked.next)
        assertTrue(menu.reply is OrderReply.MainMenu)
        assertTrue("0 não tira a restrição de menor", menu.next.minorThisSession)
        // E o 1 do mesmo menu continua barrado (não abre cardápio nenhum).
        val again = reply("1", ctx, blocked.next)
        assertEquals(blockedText(12), withEmojis.format(again.reply!!))
    }

    @Test
    fun `minor with a new number is released once the order is delivered and still sees only items without alcohol`() {
        val r = reply("2", newNumber(open(12, ageMs = hourMs, status = OrderStatus.DELIVERED)), askAge())
        assertEquals(OrderStep.CATEGORY, r.next.step)
        assertTrue(r.reply is OrderReply.MinorRestricted)
    }

    @Test
    fun `minor with a new number whose open order is 12 hours old is not stopped`() {
        val r = reply("2", newNumber(open(12, ageMs = 12 * hourMs)), askAge())
        assertTrue(r.reply is OrderReply.MinorRestricted)
    }

    @Test
    fun `known minor with an open order gets the notice line on top of the same restricted message`() {
        val baseline = reply("2", knownCustomer(), askAge())
        assertTrue(baseline.reply is OrderReply.MinorRestricted)
        val r = reply("2", knownCustomer(open(12, ageMs = hourMs)), askAge())

        assertEquals(OrderStep.CATEGORY, r.next.step)
        assertEquals(baseline.next, r.next)
        assertEquals(noticeLine(12) + "\n\n" + withEmojis.format(baseline.reply!!), withEmojis.format(r.reply!!))
        assertEquals(noticeLine(12) + "\n\n" + plain.format(baseline.reply!!), plain.format(r.reply!!))
    }

    @Test
    fun `minor without an open order goes on as before with no line`() {
        val r = reply("2", newNumber(), askAge())
        assertEquals(OrderStep.CATEGORY, r.next.step)
        assertTrue(r.reply is OrderReply.MinorRestricted)
        assertFalse(withEmojis.format(r.reply!!).contains("pedido separado"))
    }

    @Test
    fun `closed store is answered before the limit for the minor`() {
        val closed = newNumber(open(12, ageMs = hourMs)).copy(storeStatus = AdegaTestFixture.context().storeStatus.copy(open = false))
        val r = reply("2", closed, askAge())
        assertTrue(r.reply is OrderReply.StoreClosed)
    }

    // ---------- STATUS com teto ----------

    @Test
    fun `status with thirty open orders shows the five most recent and fits one message with the final hint`() {
        val orders = (1..30).map { open(it, ageMs = it * 60_000L) }
        val ctx = knownCustomer(*orders.toTypedArray())
        val mainMenu = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "min-1")
        val r = reply("3", ctx, mainMenu)

        for (f in listOf(withEmojis, plain)) {
            val text = f.format(r.reply!!)
            assertTrue("tamanho ${text.length}", text.length <= 4096)
            assertTrue(text.contains("Você tem *30 pedidos* em andamento:"))
            for (n in 1..5) assertTrue("pedido #$n aparece", text.contains("*Pedido #$n*"))
            assertFalse("o sexto não aparece", text.contains("*Pedido #6*"))
            assertTrue(text.contains("e mais 25 em andamento"))
            assertTrue("a dica final do menu continua no fim", text.trimEnd().endsWith(f.format(OrderReply.OrderStatusReply(1, OrderStatus.NEW, com.barberflow.app.adega.domain.PaymentMethod.PIX, 1L, "x", menuHint = true)).lines().last()))
        }
        assertTrue(withEmojis.format(r.reply!!).contains("responda *4*"))
    }

    @Test
    fun `status with five or fewer open orders has no extra line`() {
        val ctx = knownCustomer(*(1..5).map { open(it, ageMs = it * 60_000L) }.toTypedArray())
        val r = reply("3", ctx, OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "min-2"))
        val text = withEmojis.format(r.reply!!)
        assertTrue(text.contains("Você tem *5 pedidos* em andamento:"))
        assertFalse(text.contains("e mais"))
    }

    @Test
    fun `in a list step the extra line points to zero then four because the number would pick an item`() {
        val ctx = knownCustomer(*(1..8).map { open(it, ageMs = it * 60_000L) }.toTypedArray())
        val inCategory = OrderConversationState(step = OrderStep.CATEGORY, orderKey = "min-3", menu = listOf("cat:c1"))
        val r = machine.handle(inCategory, OrderInput("status"), ctx) as OrderDecision.Reply
        val text = withEmojis.format(r.reply!!)
        assertTrue(text.contains("e mais 3 em andamento"))
        assertTrue(text, text.contains("(mande *0* e depois *4*)"))
        assertFalse(text.contains("*loja*"))
        assertFalse(text.contains("responda *4*"))
    }
}
