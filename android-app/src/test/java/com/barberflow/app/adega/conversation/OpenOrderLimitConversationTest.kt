package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderRejection
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.Temperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regra aprovada pelo dono em 18/12 ("Aprovo", por voz): número NOVO (nenhum pedido entregue) tem no máximo 1 pedido
 * em andamento; cliente CONHECIDO não tem limite; pedido aberto há 12 h ou mais deixa de contar. O aviso vem NO COMEÇO,
 * no menu principal (opções 1 e 2), e o cliente conhecido recebe só uma linha no topo da MESMA mensagem.
 */
class OpenOrderLimitConversationTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "lim-${++keyCounter}" }
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    private val hourMs = 60L * 60_000L
    private val now = AdegaTestFixture.NOW

    private fun mainMenu() = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "lim-0")

    private fun open(number: Int, ageMs: Long, status: OrderStatus = OrderStatus.NEW): Order =
        AdegaTestFixture.sampleOrder(
            id = "ord-$number",
            orderNumber = number,
            status = status,
            createdAt = now - ageMs,
        )

    private fun newNumber(vararg openOrders: Order, lastOrder: OrderWithItems? = null) =
        AdegaTestFixture.context(isNewCustomer = true, openOrders = openOrders.toList(), lastOrder = lastOrder)

    private fun knownCustomer(vararg openOrders: Order, lastOrder: OrderWithItems? = null) =
        AdegaTestFixture.context(
            customer = AdegaTestFixture.confirmedCustomer(
                savedAddress = "Rua das Flores, 120",
                savedNeighborhoodId = AdegaTestFixture.nbCentro.id,
            ),
            isNewCustomer = false,
            openOrders = openOrders.toList(),
            lastOrder = lastOrder,
        )

    private fun lastOrderWithItems(): OrderWithItems {
        val order = AdegaTestFixture.sampleOrder(id = "ord-7", orderNumber = 7, status = OrderStatus.DELIVERED)
        val item = OrderItem(
            id = "ord-7:0",
            orderId = order.id,
            productId = AdegaTestFixture.pHeineken.id,
            variantId = AdegaTestFixture.vHeinekenFardo.id,
            productNameSnapshot = "Heineken",
            variantLabelSnapshot = AdegaTestFixture.vHeinekenFardo.label,
            temperature = Temperature.COLD,
            quantity = 1,
            unitPriceCents = 6490L,
            lineTotalCents = 6490L,
            isAlcoholicSnapshot = true,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
        )
        return OrderWithItems(order, listOf(item))
    }

    private fun reply(text: String, ctx: OrderTurnContext, state: OrderConversationState = mainMenu()): OrderDecision.Reply =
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

    // ---------- número novo: barrado NO MENU ----------

    @Test
    fun `new number with an open order is stopped at the menu on option 1 and the menu is not sent`() {
        val ctx = newNumber(open(12, ageMs = 5 * 60_000L))
        val r = reply("1", ctx)

        assertEquals(OrderStep.MAIN_MENU, r.next.step)
        assertEquals(blockedText(12), withEmojis.format(r.reply!!))
        assertEquals(blockedText(12), plain.format(r.reply!!))
        val text = withEmojis.format(r.reply!!)
        assertFalse("o cardápio não pode sair", text.contains("Escolha uma categoria"))
        assertTrue(r.next.menu.isEmpty())
        assertTrue(r.next.cart.isEmpty())
    }

    @Test
    fun `new number with an open order is stopped at the menu on option 2 even with a last order`() {
        val ctx = newNumber(open(12, ageMs = 5 * 60_000L), lastOrder = lastOrderWithItems())
        val r = reply("2", ctx)

        assertEquals(OrderStep.MAIN_MENU, r.next.step)
        assertEquals(blockedText(12), withEmojis.format(r.reply!!))
        assertEquals(blockedText(12), plain.format(r.reply!!))
        assertTrue("o carrinho do repetir não pode abrir", r.next.cart.isEmpty())
    }

    @Test
    fun `the numbers the blocked message offers keep working from the same state`() {
        val ctx = newNumber(open(12, ageMs = 5 * 60_000L))
        val blocked = reply("1", ctx)

        val status = reply("3", ctx, blocked.next)
        assertTrue(status.reply is OrderReply.OrderStatusReply)

        val store = reply("4", ctx, blocked.next)
        assertEquals(OrderStep.HANDOFF, store.next.step)

        val menu = reply("0", ctx, blocked.next)
        assertTrue(menu.reply is OrderReply.MainMenu)
    }

    @Test
    fun `new number without an open order gets the menu as before`() {
        val r = reply("1", newNumber())
        assertEquals(OrderStep.CATEGORY, r.next.step)
        assertTrue(r.reply is OrderReply.ChooseCategory)
    }

    @Test
    fun `new number whose only order is delivered or cancelled is not stopped`() {
        // O contexto só carrega pedidos em andamento, mas a regra não pode depender disso.
        val delivered = open(12, ageMs = 5 * 60_000L, status = OrderStatus.DELIVERED)
        val cancelled = open(13, ageMs = 5 * 60_000L, status = OrderStatus.CANCELLED)
        val r = reply("1", newNumber(delivered, cancelled))
        assertEquals(OrderStep.CATEGORY, r.next.step)
    }

    // ---------- 12 horas ----------

    @Test
    fun `an order open for 11h59 still counts and one open for 12h01 does not`() {
        val counts = reply("1", newNumber(open(12, ageMs = 12 * hourMs - 60_000L)))
        assertEquals(OrderStep.MAIN_MENU, counts.next.step)
        assertEquals(blockedText(12), withEmojis.format(counts.reply!!))

        val forgotten = reply("1", newNumber(open(12, ageMs = 12 * hourMs + 60_000L)))
        assertEquals(OrderStep.CATEGORY, forgotten.next.step)
        assertTrue(forgotten.reply is OrderReply.ChooseCategory)
    }

    @Test
    fun `an order open for exactly 12 hours no longer counts (counts only while younger than 12 hours)`() {
        val exactly = reply("1", newNumber(open(12, ageMs = 12 * hourMs)))
        assertEquals(OrderStep.CATEGORY, exactly.next.step)
        val oneMsYounger = reply("1", newNumber(open(12, ageMs = 12 * hourMs - 1L)))
        assertEquals(OrderStep.MAIN_MENU, oneMsYounger.next.step)
    }

    @Test
    fun `a forgotten order older than 12h is skipped and a recent one still blocks the new number`() {
        val r = reply("1", newNumber(open(10, ageMs = 30 * hourMs), open(12, ageMs = hourMs)))
        assertEquals(blockedText(12), withEmojis.format(r.reply!!))
    }

    // ---------- cliente conhecido: segue, com a linha no topo da MESMA mensagem ----------

    @Test
    fun `known customer with an open order gets the notice line on top of the same category message`() {
        val ctx = knownCustomer(open(12, ageMs = 5 * 60_000L))
        val baseline = withEmojis.format(reply("1", knownCustomer()).reply!!)
        val r = reply("1", ctx)

        assertEquals(OrderStep.CATEGORY, r.next.step)
        assertEquals(noticeLine(12) + "\n\n" + baseline, withEmojis.format(r.reply!!))
        val plainBaseline = plain.format(reply("1", knownCustomer()).reply!!)
        assertEquals(noticeLine(12) + "\n\n" + plainBaseline, plain.format(r.reply!!))
        assertEquals("o resto do estado é o mesmo do fluxo sem aviso", reply("1", knownCustomer()).next, r.next)
    }

    @Test
    fun `known customer repeating the last order gets the notice line on top of the repeat summary`() {
        val last = lastOrderWithItems()
        val baselineReply = reply("2", knownCustomer(lastOrder = last)).reply!!
        assertTrue("sem aviso, o repetir mostra o resumo", baselineReply is OrderReply.RepeatLastOrder)
        val r = reply("2", knownCustomer(open(12, ageMs = 5 * 60_000L), lastOrder = last))

        assertEquals(OrderStep.REPEAT_ADDRESS, r.next.step)
        assertEquals(noticeLine(12) + "\n\n" + withEmojis.format(baselineReply), withEmojis.format(r.reply!!))
    }

    @Test
    fun `known customer without an open order gets no notice line`() {
        val text = withEmojis.format(reply("1", knownCustomer()).reply!!)
        assertFalse(text.contains("pedido separado"))
        assertFalse(text.contains("em andamento"))
    }

    @Test
    fun `known customer whose open order is older than 12h gets no notice line`() {
        val text = withEmojis.format(reply("1", knownCustomer(open(12, ageMs = 13 * hourMs))).reply!!)
        assertFalse(text.contains("pedido separado"))
    }

    @Test
    fun `known customer with two open orders is told about the most recent one`() {
        val r = reply("1", knownCustomer(open(12, ageMs = 2 * hourMs), open(13, ageMs = 30 * 60_000L)))
        val text = withEmojis.format(r.reply!!)
        assertTrue(text, text.startsWith(noticeLine(13) + "\n\n"))
        assertFalse(text.contains("#12"))
    }

    @Test
    fun `the notice appears only on the first message of the flow, not on the next steps`() {
        val ctx = knownCustomer(open(12, ageMs = 5 * 60_000L))
        val categories = reply("1", ctx)
        val products = reply("1", ctx, categories.next)
        assertEquals(OrderStep.PRODUCT, products.next.step)
        assertFalse(withEmojis.format(products.reply!!).contains("pedido separado"))
    }

    // ---------- rede de segurança na confirmação ----------

    @Test
    fun `the safety net on confirmation sends the same text and goes back to the menu`() {
        val ctx = newNumber(open(12, ageMs = 5 * 60_000L))
        val place = machine.handle(reviewState(), OrderInput("1"), AdegaTestFixture.context()) as OrderDecision.PlaceOrder
        val rejected = machine.afterOrder(
            place.state,
            place.draft,
            CreateOrderResult.Rejected(OrderRejection.TooManyOpenOrders(open = 1, max = 1)),
            ctx,
        )
        assertEquals(OrderStep.MAIN_MENU, rejected.next.step)
        assertEquals(blockedText(12), withEmojis.format(rejected.reply!!))
        assertEquals(blockedText(12), plain.format(rejected.reply!!))
        assertNotEquals(OrderStep.CART, rejected.next.step)
    }

    // ---------- tamanho: nenhuma mensagem nova passa de 4096 ----------

    @Test
    fun `the new texts stay under 4096 characters even with the longest category names and a huge order number`() {
        val longNames = (1..10).map { "C".repeat(300) + it }
        val reply = OrderReply.WithOpenOrderNotice(
            Int.MAX_VALUE,
            OrderReply.ChooseCategory(storeName = "L".repeat(300), categories = longNames, hasMore = true, hasPrevious = true),
        )
        val limit = OrderReply.OpenOrdersLimit(Int.MAX_VALUE)
        for (f in listOf(withEmojis, plain)) {
            val wrapped = f.format(reply)
            assertTrue("aviso+categorias: ${wrapped.length}", wrapped.length < 4096)
            val blocked = f.format(limit)
            assertTrue("bloqueio: ${blocked.length}", blocked.length < 4096)
        }
    }

    private fun reviewState(): OrderConversationState {
        val item = toCartLine(AdegaTestFixture.catalog.offer("p-heineken", "v-heineken-fardo", Temperature.COLD)!!, quantity = 1)
        return OrderConversationState(
            step = OrderStep.REVIEW,
            orderKey = "lim-review",
            cart = listOf(item),
            neighborhoodId = AdegaTestFixture.nbCentro.id,
            address = "Rua das Flores, 120, portão azul",
            paymentMethod = com.barberflow.app.adega.domain.PaymentMethod.CASH,
            cashChangeForCents = 10_000L,
            reviewedTotalCents = item.lineTotalCents + AdegaTestFixture.nbCentro.deliveryFeeCents,
        )
    }
}
