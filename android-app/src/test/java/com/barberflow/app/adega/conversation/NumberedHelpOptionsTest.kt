package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.RobotSimulator
import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.messaging.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pedido do dono (18/12): onde o robô mandava escrever "STATUS" ou "loja", agora manda responder um NÚMERO, e o número
 * tem de funcionar de verdade no estado em que a conversa cai depois daquela mensagem. "3" e "4" são os mesmos do menu
 * principal (Meu pedido / Falar com a loja). Dentro de uma etapa em que o número já é escolha de item, quantidade ou
 * bairro, o número NUNCA vira atalho; o texto manda "0" e depois "4" (a palavra *loja* segue sendo ENTENDIDA, mas não é mais pedida).
 */
class NumberedHelpOptionsTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "num-${++keyCounter}" }
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    private fun startState(step: OrderStep = OrderStep.START) = OrderConversationState(orderKey = "k-0", step = step)

    private fun handle(state: OrderConversationState, text: String, ctx: OrderTurnContext = AdegaTestFixture.context()) =
        machine.handle(state, OrderInput(text), ctx) as OrderDecision.Reply

    private fun advancingClock(): () -> Long {
        var current = BASE_NOW_MS - 60_000L
        return {
            current += 60_000L
            current
        }
    }

    private suspend fun RobotSimulator.sendAll(vararg texts: String) = texts.forEach { send(it) }

    private fun RobotSimulator.lastBot(): String = bubbles.value.last().text

    // Exemplo (a) do roteiro até o pedido confirmado (o último "1" confirma).
    private val untilConfirmed = arrayOf(
        "Oi, boa noite", "Lucas", "1", "1", "1", "1", "1", "7", "1", "1", "1", "1",
        "Rua das Flores, 120, portão azul", "4", "100", "1",
    )

    // ---------- depois do pedido confirmado: o "3" que a mensagem promete vale ----------

    @Test
    fun `after the confirmed order the text says 3 and typing 3 shows the order status`() = runBlocking {
        for (emojis in listOf(true, false)) {
            val sim = RobotSimulator(clock = advancingClock())
            sim.withEmojis = emojis
            sim.sendAll(*untilConfirmed)
            val confirmed = sim.lastBot()
            assertTrue(confirmed, confirmed.contains("Pedido #1 recebido"))
            assertTrue(confirmed, confirmed.endsWith("Para acompanhar, responda *3*."))
            assertFalse(confirmed, confirmed.contains("STATUS"))

            sim.send("3")
            val status = sim.lastBot()
            assertTrue(status, status.contains("*Pedido #1*"))
            assertTrue(status, status.contains("*Recebido*"))
            assertFalse("não é o menu principal de volta", status.contains("Que bom ter você"))
        }
    }

    @Test
    fun `after the confirmed order typing 4 reaches the store, and the words still work`() = runBlocking {
        val four = RobotSimulator(clock = advancingClock())
        four.sendAll(*untilConfirmed)
        four.send("4")
        assertTrue(four.lastBot(), four.lastBot().contains("a loja assume a conversa"))

        val statusWord = RobotSimulator(clock = advancingClock())
        statusWord.sendAll(*untilConfirmed)
        statusWord.send("STATUS")
        assertTrue(statusWord.lastBot(), statusWord.lastBot().contains("*Pedido #1*"))

        val storeWord = RobotSimulator(clock = advancingClock())
        storeWord.sendAll(*untilConfirmed)
        storeWord.send("loja")
        assertTrue(storeWord.lastBot(), storeWord.lastBot().contains("a loja assume a conversa"))
    }

    @Test
    fun `typing 3 at the end of an order does not break the next order - other numbers still open the menu`() = runBlocking {
        val sim = RobotSimulator(clock = advancingClock())
        sim.sendAll(*untilConfirmed)
        // Controle: um texto qualquer depois do pedido continua levando ao menu principal, como sempre levou.
        sim.send("obrigado")
        assertTrue(sim.lastBot(), sim.lastBot().contains("Falar com a loja"))
        sim.send("1")
        // Regra de 18/12: este número é novo (nada entregue) e o pedido #1 segue em andamento, então o "1" do menu
        // avisa em vez de abrir o cardápio (o aviso oferece 3, 4 e 0, que valem no menu principal).
        assertTrue(sim.lastBot(), sim.lastBot().startsWith("Seu pedido *#1* ainda está em andamento."))
        assertFalse(sim.lastBot(), sim.lastBot().contains("Cervejas"))
        sim.send("3")
        assertTrue("o 3 do aviso acompanha o pedido", sim.lastBot().contains("*Pedido #1*"))
    }

    @Test
    fun `COMPLETE without a confirmed registration never reads 3 or 4 as shortcuts`() {
        val erased = AdegaTestFixture.context(customer = AdegaTestFixture.newCustomer())
        val state = startState(OrderStep.COMPLETE)
        assertFalse(menuNumberShortcutsActive(state, erased))
        for (n in listOf("3", "4")) {
            val d = handle(state, n, erased)
            assertTrue("$n: ${d.reply}", d.reply is OrderReply.AskName)
            assertNotEquals(OrderStep.HANDOFF, d.next.step)
        }
    }

    // ---------- o número NUNCA é atalho dentro de uma etapa ----------

    @Test
    fun `the shortcuts exist only where the main menu numbers do`() {
        val ctx = AdegaTestFixture.context()
        for (step in OrderStep.entries) {
            val active = menuNumberShortcutsActive(startState(step), ctx)
            val expected = step == OrderStep.MAIN_MENU || step == OrderStep.COMPLETE
            assertEquals("passo $step", expected, active)
        }
    }

    @Test
    fun `inside a step 3 and 4 keep their own meaning`() = runBlocking {
        // Quantidade: "4" são 4 unidades, não "falar com a loja".
        val qty = RobotSimulator(clock = advancingClock())
        qty.sendAll("Oi, boa noite", "Lucas", "1", "1", "1", "1")
        assertTrue(qty.lastBot(), qty.lastBot().contains("Quantos você quer"))
        qty.send("4")
        assertTrue(qty.lastBot(), qty.lastBot().contains("Adicionado: 4x"))

        val qty3 = RobotSimulator(clock = advancingClock())
        qty3.sendAll("Oi, boa noite", "Lucas", "1", "1", "1", "1")
        qty3.send("3")
        assertTrue(qty3.lastBot(), qty3.lastBot().contains("Adicionado: 3x"))

        // Carrinho e bairro: o número é item de lista, nunca status nem loja.
        for (steps in listOf(
            arrayOf("Oi, boa noite", "Lucas", "1", "1", "1", "1", "1"), // CART
            arrayOf("Oi, boa noite", "Lucas", "1", "1", "1", "1", "1", "1"), // NEIGHBORHOOD
        )) {
            for (n in listOf("3", "4")) {
                val sim = RobotSimulator(clock = advancingClock())
                sim.sendAll(*steps)
                sim.send(n)
                val text = sim.lastBot()
                assertFalse("$n em ${steps.size}: $text", text.contains("a loja assume a conversa"))
                assertFalse("$n em ${steps.size}: $text", text.contains("*Pedido #"))
            }
        }
    }

    // ---------- sem item nenhum para vender: o 4 é a saída ----------

    @Test
    fun `with nothing to sell the text says 4 and 4 reaches the store`() {
        val empty = AdegaTestFixture.context(catalog = CatalogSnapshot(emptyList(), emptyList(), emptyList()))
        val start = handle(startState(OrderStep.MAIN_MENU), "1", empty)
        assertEquals(OrderReply.NoItemsAvailable, start.reply)
        assertEquals(OrderStep.MAIN_MENU, start.next.step)
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(start.reply!!)
            assertTrue(text, text.contains("Se precisar de ajuda, responda *4* para falar com a loja."))
            assertFalse(text, text.contains("*loja*"))
        }
        val four = handle(start.next, "4", empty)
        assertEquals(OrderStep.HANDOFF, four.next.step)
        assertTrue(four.reply is OrderReply.HandoffHuman)
    }

    @Test
    fun `a minor with only alcohol to sell gets the same numbered way out`() {
        val minor = AdegaTestFixture.newCustomer().copy(name = "João", nameConfirmed = true)
        val alcoholOnly = CatalogSnapshot(
            categories = listOf(AdegaTestFixture.catCervejas),
            products = listOf(AdegaTestFixture.pHeineken),
            variants = listOf(AdegaTestFixture.vHeinekenFardo),
        )
        val ctx = AdegaTestFixture.context(catalog = alcoholOnly, customer = minor)
        val d = handle(startState(OrderStep.ASK_AGE_18).copy(firstContact = true), "2", ctx)
        assertEquals(OrderReply.MinorNoItems, d.reply)
        assertEquals(OrderStep.MAIN_MENU, d.next.step)
        assertTrue(d.next.minorThisSession)
        assertTrue(withEmojis.format(d.reply!!).contains("responda *4* para falar com a loja."))
        val four = handle(d.next, "4", ctx)
        assertEquals(OrderStep.HANDOFF, four.next.step)
    }

    // ---------- comprovante Pix: o "3" vale em qualquer ponto de partida ----------

    @Test
    fun `pix receipt text says 3 and 3 shows the status from the start of a conversation too`() {
        val pix = AdegaTestFixture.sampleOrder(orderNumber = 15, status = OrderStatus.NEW, paymentMethod = PaymentMethod.PIX)
        val ctx = AdegaTestFixture.context(openOrders = listOf(pix))
        for (from in listOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE)) {
            val receipt = machine.handle(startState(from), OrderInput("", MediaKind.IMAGE), ctx) as OrderDecision.Reply
            assertEquals("de $from", OrderReply.MediaPixReceipt(15), receipt.reply)
            assertTrue(withEmojis.format(receipt.reply!!), withEmojis.format(receipt.reply!!).endsWith("Para acompanhar, responda *3*."))
            val status = handle(receipt.next, "3", ctx)
            val reply = status.reply as OrderReply.OrderStatusReply
            assertEquals("de $from", 15, reply.orderNumber)
        }
    }

    // ---------- áudio/foto: a frase da loja só some onde o menu já traz o 4 ----------

    @Test
    fun `media notice drops the loja word only where the menu already offers 4`() {
        val ctx = AdegaTestFixture.context()
        val inMenu = machine.handle(startState(OrderStep.MAIN_MENU), OrderInput("", MediaKind.AUDIO), ctx) as OrderDecision.Reply
        val menuText = withEmojis.format(inMenu.reply!!)
        assertTrue(menuText, menuText.contains("4️⃣ *Falar com a loja*"))
        assertFalse(menuText, menuText.contains("*loja*"))

        val fromStart = machine.handle(startState(OrderStep.START), OrderInput("", MediaKind.AUDIO), ctx) as OrderDecision.Reply
        assertFalse(withEmojis.format(fromStart.reply!!), withEmojis.format(fromStart.reply!!).contains("responda *loja*"))

        // Num passo de lista o número é escolha de item: o texto manda voltar com 0 e depois pedir o 4.
        val line = toCartLine(AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", com.barberflow.app.adega.domain.Temperature.NONE)!!)
        val inCart = machine.handle(
            startState(OrderStep.CART).copy(cart = listOf(line)),
            OrderInput("", MediaKind.AUDIO),
            ctx,
        ) as OrderDecision.Reply
        assertTrue(withEmojis.format(inCart.reply!!), withEmojis.format(inCart.reply!!).contains("mande *0* e depois *4* para falar com alguém"))
    }

    // ---------- status: o aviso só promete o 4 onde o 4 vale ----------

    @Test
    fun `status marks the numbered shortcuts only where the conversation lands on the main menu`() {
        val open = AdegaTestFixture.sampleOrder(orderNumber = 20, status = OrderStatus.NEW, paymentMethod = PaymentMethod.CASH)
        val ctx = AdegaTestFixture.context(openOrders = listOf(open))

        for (from in listOf(OrderStep.MAIN_MENU, OrderStep.COMPLETE, OrderStep.START)) {
            val d = handle(startState(from), "STATUS", ctx)
            assertEquals("de $from", OrderStep.MAIN_MENU, d.next.step)
            assertTrue("de $from", (d.reply as OrderReply.OrderStatusReply).menuShortcuts)
        }

        // No meio do carrinho a conversa NÃO muda de passo: o 4 seria escolha de categoria.
        val line = toCartLine(AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", com.barberflow.app.adega.domain.Temperature.NONE)!!)
        val midCart = handle(startState(OrderStep.CART).copy(cart = listOf(line)), "STATUS", ctx)
        assertEquals(OrderStep.CART, midCart.next.step)
        assertFalse((midCart.reply as OrderReply.OrderStatusReply).menuShortcuts)
    }

    @Test
    fun `cancelled order help says 4 only when the shortcuts are active`() {
        fun cancelled(shortcuts: Boolean) = OrderReply.OrderStatusReply(
            orderNumber = 14,
            status = OrderStatus.CANCELLED,
            paymentMethod = PaymentMethod.CASH,
            totalCents = 9190L,
            eta = "30 a 45 min",
            menuShortcuts = shortcuts,
        )
        for (f in listOf(withEmojis, plain)) {
            val numbered = f.format(cancelled(true))
            assertTrue(numbered, numbered.contains("Este pedido foi cancelado. Se precisar de ajuda, responda *4* para falar com a loja."))
            assertFalse(numbered, numbered.contains("*loja*"))
            val word = f.format(cancelled(false))
            assertTrue(word, word.contains("Este pedido foi cancelado. Se precisar de ajuda, mande *0* e depois *4* para falar com a loja."))
        }
    }

    // ---------- nenhuma frase do robô manda escrever STATUS ----------

    @Test
    fun `no robot text tells the client to write STATUS and the numbered ones never mix emoji into plain mode`() {
        val confirmed = OrderReply.OrderConfirmed(
            orderNumber = 14,
            name = "Lucas",
            cart = emptyList(),
            totalCents = 9190L,
            paymentMethod = PaymentMethod.CASH,
            addressDisplay = "Rua das Flores, 120 — Centro",
            eta = "30 a 45 min",
        )
        val replies = listOf(
            confirmed,
            OrderReply.OpenOrdersLimit(12),
            OrderReply.WithOpenOrderNotice(12, OrderReply.ChooseCategory("Adega Teste", listOf("Cervejas"))),
            OrderReply.MediaPixReceipt(15),
            OrderReply.MinorNoItems,
            OrderReply.NoItemsAvailable,
        )
        for (reply in replies) {
            for (f in listOf(withEmojis, plain)) {
                assertFalse("${reply::class.simpleName} format", f.format(reply).contains("STATUS"))
                assertFalse("${reply::class.simpleName} options", f.options(reply).contains("STATUS"))
            }
        }
        // O aviso do limite oferece só números que valem no menu principal: 3 (ver pedido), 4 (loja) e 0 (menu).
        val limit = withEmojis.format(OrderReply.OpenOrdersLimit(12))
        assertTrue(limit, limit.endsWith("3️⃣ Ver meu pedido\n4️⃣ Falar com a loja\n0️⃣ Menu principal"))
        assertEquals(limit, plain.format(OrderReply.OpenOrdersLimit(12)))
        // Comprovante Pix de quem NÃO tem o 3 como atalho (cadastro incompleto em START): só aí o texto manda escrever STATUS.
        val receiptWithoutShortcut = OrderReply.MediaPixReceipt(15, trackByNumber = false)
        assertTrue(withEmojis.format(receiptWithoutShortcut).endsWith("Para acompanhar, escreva *STATUS*."))
        assertEquals("Para acompanhar, escreva *STATUS*.", withEmojis.options(receiptWithoutShortcut))
        assertFalse(withEmojis.format(OrderReply.MediaPixReceipt(15)).contains("STATUS"))
        assertEquals("Para acompanhar, responda *3*.", withEmojis.options(confirmed))
    }

    private companion object {
        val BASE_NOW_MS: Long = LocalDate.of(2026, 12, 17)
            .atTime(21, 10)
            .atZone(ZoneId.of("America/Sao_Paulo"))
            .toInstant()
            .toEpochMilli()
    }
}
