package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Porte do 0.5.19 do Barber Flow (C5a) para a máquina do pedido, sem rede nem banco:
 * "Alterar itens/endereço" no resumo reabre uma tela numerada; número digitado ANTES de ela sair vem da tela velha
 * (o resumo) e não pode remover item do carrinho nem escolher/trocar o endereço salvo. Só dados fictícios.
 */
class ReviewCorrectionHoldsNumbersTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "rc-${++keyCounter}" }

    private fun heinekenLine() = toCartLine(
        AdegaTestFixture.catalog.offer("p-heineken", "v-heineken-fardo", Temperature.COLD)!!,
        quantity = 1,
    )

    private fun reviewState() = OrderConversationState(
        step = OrderStep.REVIEW,
        orderKey = "rc-review",
        cart = listOf(heinekenLine()),
        neighborhoodId = AdegaTestFixture.nbVilaNova.id,
        address = "Av. Brasil, 450",
        paymentMethod = PaymentMethod.PIX,
        reviewedTotalCents = 7190L,
    )

    private fun step(state: OrderConversationState, text: String, ctx: OrderTurnContext) =
        machine.handle(state, OrderInput(text), ctx) as OrderDecision.Reply

    private val saved = AdegaTestFixture.confirmedCustomer(
        savedAddress = "Av. Brasil, 450, ap 32",
        savedNeighborhoodId = AdegaTestFixture.nbVilaNova.id,
    )

    // ---------- C5a: Alterar itens ----------

    @Test
    fun `alter items from review marks the reopened cart as rebuilt`() {
        val cart = step(reviewState(), "2", AdegaTestFixture.context())
        assertEquals(OrderStep.CART, cart.next.step)
        assertTrue("o carrinho reaberto segura os números até sair", cart.menuRebuilt)
    }

    @Test
    fun `cart number typed before the reopened cart was sent never removes the last item`() {
        val cart = step(reviewState(), "2", AdegaTestFixture.context())
        val held = AdegaTestFixture.context().copy(rebuiltMenuUndelivered = true)

        // O 3 do cliente é o "3" do RESUMO antigo (alterar endereço), não o "Tirar último item" do carrinho novo.
        val attempt = step(cart.next, "3", held)
        assertEquals(OrderStep.CART, attempt.next.step)
        assertEquals("o carrinho segue com o item", 1, attempt.next.cart.size)
        assertTrue("reenvia a tela e segue segurando", attempt.menuRebuilt)
        assertFalse(attempt.unrecognizedInput)

        // O 1 e o 2 também são da tela velha.
        assertEquals(OrderStep.CART, step(cart.next, "1", held).next.step)
        assertEquals(OrderStep.CART, step(cart.next, "2", held).next.step)
        assertEquals(1, step(cart.next, "2", held).next.cart.size)

        // Controle: com a tela já entregue, o mesmo "3" tira o item.
        val delivered = step(cart.next, "3", AdegaTestFixture.context())
        assertTrue("sem a trava o 3 esvazia o carrinho", delivered.next.cart.isEmpty())
        assertEquals(OrderStep.CATEGORY, delivered.next.step)
    }

    @Test
    fun `cart pagination words are also held while the reopened cart is unsent`() {
        val cart = step(reviewState(), "2", AdegaTestFixture.context())
        val held = AdegaTestFixture.context().copy(rebuiltMenuUndelivered = true)
        assertTrue(isListDependentChoice(cart.next, "ver mais", "ver mais"))
        assertTrue(isListDependentChoice(cart.next, "anteriores", "anteriores"))
        assertEquals(OrderStep.CART, step(cart.next, "ver mais", held).next.step)
    }

    // ---------- C5a: Alterar endereço (com endereço salvo) ----------

    @Test
    fun `change address from review with a saved address marks the reopened choice as rebuilt`() {
        val ctx = AdegaTestFixture.context(customer = saved)
        val choice = step(reviewState(), "3", ctx)
        assertEquals(OrderStep.ADDRESS_CHOICE, choice.next.step)
        assertTrue("a escolha do endereço reaberta segura os números até sair", choice.menuRebuilt)
    }

    @Test
    fun `address choice numbers typed before the reopened choice was sent change nothing`() {
        val ctx = AdegaTestFixture.context(customer = saved)
        val choice = step(reviewState(), "3", ctx)
        val held = ctx.copy(rebuiltMenuUndelivered = true)

        // O "1" do cliente é o "1" do resumo antigo (confirmar): não pode virar "usar o endereço salvo".
        val one = step(choice.next, "1", held)
        assertEquals(OrderStep.ADDRESS_CHOICE, one.next.step)
        assertFalse("não escolheu o endereço salvo", one.next.addressLocked)
        assertTrue(one.menuRebuilt)

        val two = step(choice.next, "2", held)
        assertEquals("o 2 não abre a lista de bairros", OrderStep.ADDRESS_CHOICE, two.next.step)

        // Controle: com a tela entregue, o 1 usa o endereço salvo e o fluxo segue para o pagamento.
        val delivered = step(choice.next, "1", ctx)
        assertEquals(OrderStep.PAYMENT, delivered.next.step)
        assertTrue(delivered.next.addressLocked)
    }

    @Test
    fun `numbers of steps with fixed options are not list dependent`() {
        // Só CART e ADDRESS_CHOICE entraram na regra; passos de opção fixa seguem como antes.
        for (stepName in listOf(OrderStep.REPEAT_ADDRESS, OrderStep.RETURNABLE_BOTTLE, OrderStep.REVIEW, OrderStep.MAIN_MENU)) {
            val state = OrderConversationState(step = stepName, orderKey = "rc-fixed")
            assertFalse("$stepName", isListDependentChoice(state, "1", "1"))
        }
        // Comando sem número no ADDRESS_CHOICE (voltar) não é escolha de lista.
        val choice = OrderConversationState(step = OrderStep.ADDRESS_CHOICE, orderKey = "rc-ac")
        assertFalse(isListDependentChoice(choice, "voltar", "voltar"))
        assertTrue(isListDependentChoice(choice, "2", "2"))
    }
}
