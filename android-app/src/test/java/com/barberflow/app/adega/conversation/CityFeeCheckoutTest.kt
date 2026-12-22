package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_NAME
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderRejection
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.messaging.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Taxa para o resto da cidade": os três modos (só a taxa da cidade, bairros + cidade, só bairros), o
 * dinheiro do "Outro bairro" e o que acontece quando o dono mexe na taxa no meio da conversa.
 * Cliente de teste, endereço fictício; carrinho = Heineken gelada (64,90) + gelo 5 kg (22,00) = 86,90.
 */
class CityFeeCheckoutTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "city-${++keyCounter}" }

    private val heineken = toCartLine(
        AdegaTestFixture.catalog.offer("p-heineken", "v-heineken-fardo", Temperature.COLD)!!,
        quantity = 1,
    )
    private val gelo = toCartLine(
        AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", Temperature.NONE)!!,
        quantity = 1,
    )
    private val litrao = toCartLine(
        AdegaTestFixture.catalog.offer("p-skol-litrao", "v-skol-1l", Temperature.COLD)!!,
        quantity = 3,
    )
    private val subtotal = 6490L + 2200L

    private fun cartState(cart: List<CartLine> = listOf(heineken, gelo)) =
        OrderConversationState(step = OrderStep.CART, orderKey = "k-city", cart = cart)

    private fun ctx(
        cityFee: Long?,
        neighborhoods: List<Neighborhood> = AdegaTestFixture.neighborhoods,
        customer: com.barberflow.app.adega.domain.CustomerProfile = AdegaTestFixture.confirmedCustomer(),
    ) = AdegaTestFixture.context(
        settings = AdegaTestFixture.settings.copy(cityDeliveryFeeCents = cityFee),
        neighborhoods = neighborhoods,
        customer = customer,
    )

    private fun reply(d: OrderDecision): OrderDecision.Reply = d as OrderDecision.Reply

    private fun step(state: OrderConversationState, text: String, c: OrderTurnContext) =
        machine.handle(state, OrderInput(text), c)

    /** Do carrinho até o resumo, pagando no Pix, num contexto de "só a taxa da cidade". */
    private fun reviewFromCityOnly(c: OrderTurnContext): OrderDecision.Reply {
        val address = reply(step(cartState(), "1", c))
        val payment = reply(step(address.next, "Rua das Palmeiras, 123, Centro", c))
        return reply(step(payment.next, "1", c))
    }

    // ---------- Modo 1: só a taxa da cidade, nenhum bairro ativo ----------

    @Test
    fun `only city fee skips the neighborhood list and charges the city fee`() {
        val c = ctx(cityFee = 900L, neighborhoods = emptyList())

        val toAddress = reply(step(cartState(), "1", c))
        assertEquals(OrderStep.ADDRESS_TEXT, toAddress.next.step)
        assertEquals(CITY_NEIGHBORHOOD_ID, toAddress.next.neighborhoodId)
        assertEquals(OrderReply.AskAddressText(CITY_NEIGHBORHOOD_NAME, askNeighborhood = true), toAddress.reply)

        val toPayment = reply(step(toAddress.next, "Rua das Palmeiras, 123, Centro", c))
        assertEquals(OrderStep.PAYMENT, toPayment.next.step)
        assertEquals(subtotal + 900L, (toPayment.reply as OrderReply.ChoosePayment).totalCents)

        val review = reply(step(toPayment.next, "1", c))
        assertEquals(OrderStep.REVIEW, review.next.step)
        assertEquals(subtotal + 900L, review.next.reviewedTotalCents)
        val shown = review.reply as OrderReply.Review
        assertEquals(900L, shown.deliveryFeeCents)
        assertEquals(CITY_NEIGHBORHOOD_NAME, shown.neighborhood)
        assertEquals(subtotal + 900L, shown.totalCents)

        // O total que o cliente viu é o total que vai para a gravação.
        val place = step(review.next, "1", c) as OrderDecision.PlaceOrder
        assertEquals(CITY_NEIGHBORHOOD_ID, place.draft.neighborhoodId)
        assertEquals(subtotal + 900L, place.draft.expectedTotalCents)
        assertEquals("Rua das Palmeiras, 123, Centro", place.draft.deliveryAddress)
    }

    @Test
    fun `only city fee also applies when every listed neighborhood is paused`() {
        val paused = AdegaTestFixture.neighborhoods.map { it.copy(active = false) }
        val c = ctx(cityFee = 900L, neighborhoods = paused)

        val toAddress = reply(step(cartState(), "1", c))
        assertEquals(OrderStep.ADDRESS_TEXT, toAddress.next.step)
        assertEquals(CITY_NEIGHBORHOOD_ID, toAddress.next.neighborhoodId)
    }

    @Test
    fun `city fee of zero is free delivery and is not treated as blank`() {
        val c = ctx(cityFee = 0L, neighborhoods = emptyList())

        val review = reviewFromCityOnly(c)
        val shown = review.reply as OrderReply.Review
        assertEquals(0L, shown.deliveryFeeCents)
        assertEquals(subtotal, shown.totalCents)
        assertEquals(subtotal, review.next.reviewedTotalCents)
    }

    @Test
    fun `no city fee and no neighborhood still hands over to the store`() {
        val c = ctx(cityFee = null, neighborhoods = emptyList())

        val d = reply(step(cartState(), "1", c))
        assertTrue(d.reply is OrderReply.HandoffHuman)
        assertEquals(OrderStep.HANDOFF, d.next.step)
    }

    @Test
    fun `going back from the address in city only mode returns to the cart or the bottle question`() {
        val c = ctx(cityFee = 900L, neighborhoods = emptyList())

        val toAddress = reply(step(cartState(), "1", c))
        val backToCart = reply(step(toAddress.next, "voltar", c))
        assertEquals(OrderStep.CART, backToCart.next.step)

        val bottle = reply(step(cartState(listOf(litrao)), "1", c))
        assertEquals(OrderStep.RETURNABLE_BOTTLE, bottle.next.step)
        val bottleToAddress = reply(step(bottle.next, "1", c))
        assertEquals(OrderStep.ADDRESS_TEXT, bottleToAddress.next.step)
        val backToBottle = reply(step(bottleToAddress.next, "voltar", c))
        assertEquals(OrderStep.RETURNABLE_BOTTLE, backToBottle.next.step)
    }

    @Test
    fun `location pin in city only mode asks only the complement and keeps the city fee`() {
        val customer = AdegaTestFixture.confirmedCustomer(
            savedAddress = "Rua das Palmeiras, 123",
            savedNeighborhoodId = CITY_NEIGHBORHOOD_ID,
        )
        val c = ctx(cityFee = 900L, neighborhoods = emptyList(), customer = customer)

        val choice = reply(step(cartState(), "1", c))
        assertEquals(OrderStep.ADDRESS_CHOICE, choice.next.step)
        assertEquals(
            OrderReply.AddressChoice("Rua das Palmeiras, 123", CITY_NEIGHBORHOOD_NAME, 900L),
            choice.reply,
        )

        val pin = machine.handle(choice.next, OrderInput("", MediaKind.LOCATION), c) as OrderDecision.Reply
        assertEquals(OrderStep.ADDRESS_LOCATION_COMPLEMENT, pin.next.step)
        assertEquals(CITY_NEIGHBORHOOD_ID, pin.next.neighborhoodId)
        assertTrue(pin.next.hasLocationPin)
    }

    // ---------- Endereço salvo como "Outro bairro" ----------

    @Test
    fun `saved city address is charged at the current city fee`() {
        val customer = AdegaTestFixture.confirmedCustomer(
            savedAddress = "Rua das Palmeiras, 123",
            savedNeighborhoodId = CITY_NEIGHBORHOOD_ID,
        )
        val c = ctx(cityFee = 1100L, customer = customer)

        val choice = reply(step(cartState(), "1", c))
        assertEquals(
            OrderReply.AddressChoice("Rua das Palmeiras, 123", CITY_NEIGHBORHOOD_NAME, 1100L),
            choice.reply,
        )
        val payment = reply(step(choice.next, "1", c))
        assertEquals(subtotal + 1100L, (payment.reply as OrderReply.ChoosePayment).totalCents)
    }

    @Test
    fun `saved city address is dropped when the city fee was removed`() {
        val customer = AdegaTestFixture.confirmedCustomer(
            savedAddress = "Rua das Palmeiras, 123",
            savedNeighborhoodId = CITY_NEIGHBORHOOD_ID,
        )
        val c = ctx(cityFee = null, customer = customer)

        val d = reply(step(cartState(), "1", c))
        assertEquals(OrderStep.NEIGHBORHOOD, d.next.step)
        assertTrue(d.reply is OrderReply.ChooseNeighborhood)
    }

    // ---------- Modo 2: bairros + taxa da cidade ----------

    @Test
    fun `listed neighborhoods end with the Outro bairro option that charges the city fee`() {
        val c = ctx(cityFee = 1300L)

        val list = reply(step(cartState(), "1", c))
        assertEquals(OrderStep.NEIGHBORHOOD, list.next.step)
        assertEquals(
            listOf("nb:nb-centro", "nb:nb-vila-nova", "nb:nb-jardim-america", "nb:nb-sao-jose", "city"),
            list.next.menu,
        )
        val shown = list.reply as OrderReply.ChooseNeighborhood
        assertTrue(shown.hasCityOption)
        assertEquals(
            NeighborhoodLine(CITY_NEIGHBORHOOD_NAME, 1300L, isCityFallback = true),
            shown.neighborhoods.last(),
        )
        assertEquals(5, shown.neighborhoods.size)

        val city = reply(step(list.next, "5", c))
        assertEquals(OrderStep.ADDRESS_TEXT, city.next.step)
        assertEquals(CITY_NEIGHBORHOOD_ID, city.next.neighborhoodId)
        assertEquals(OrderReply.AskAddressText(CITY_NEIGHBORHOOD_NAME, askNeighborhood = true), city.reply)

        val payment = reply(step(city.next, "Rua das Palmeiras, 123, Jardim Novo", c))
        assertEquals(subtotal + 1300L, (payment.reply as OrderReply.ChoosePayment).totalCents)
        val review = reply(step(payment.next, "1", c))
        assertEquals(subtotal + 1300L, review.next.reviewedTotalCents)
        val place = step(review.next, "1", c) as OrderDecision.PlaceOrder
        assertEquals(CITY_NEIGHBORHOOD_ID, place.draft.neighborhoodId)
        assertEquals(subtotal + 1300L, place.draft.expectedTotalCents)
    }

    @Test
    fun `listed neighborhoods keep their own fee when a city fee exists`() {
        val c = ctx(cityFee = 1300L)

        val list = reply(step(cartState(), "1", c))
        val centro = reply(step(list.next, "1", c))
        assertEquals(OrderStep.ADDRESS_TEXT, centro.next.step)
        assertEquals("nb-centro", centro.next.neighborhoodId)
        assertEquals(OrderReply.AskAddressText("Centro", askNeighborhood = false), centro.reply)

        val payment = reply(step(centro.next, "Rua das Flores, 120", c))
        assertEquals(subtotal + 500L, (payment.reply as OrderReply.ChoosePayment).totalCents)
    }

    @Test
    fun `cash with change uses the city fee in the total asked to the customer`() {
        val c = ctx(cityFee = 900L, neighborhoods = emptyList())
        val address = reply(step(cartState(), "1", c))
        val payment = reply(step(address.next, "Rua das Palmeiras, 123, Centro", c))

        // pix, cartão, dinheiro, dinheiro com troco
        val change = reply(step(payment.next, "4", c))
        assertEquals(OrderStep.CHANGE, change.next.step)
        assertEquals(OrderReply.AskChange(subtotal + 900L), change.reply)
    }

    @Test
    fun `option zero never picks the city option`() {
        val c = ctx(cityFee = 1300L)
        val list = reply(step(cartState(), "1", c))

        val zero = reply(step(list.next, "0", c))
        assertNotEquals(CITY_NEIGHBORHOOD_ID, zero.next.neighborhoodId)
        assertEquals(OrderStep.MAIN_MENU, zero.next.step)
    }

    // ---------- Paginação ----------

    private fun manyNeighborhoods(count: Int) =
        (1..count).map { Neighborhood("nb-$it", "Bairro $it", 100L * it, sortOrder = it) }

    @Test
    fun `city option rides the last page with 13 items and never exceeds ten numbered options`() {
        val c = ctx(cityFee = 800L, neighborhoods = manyNeighborhoods(12))

        val page1 = reply(step(cartState(), "1", c))
        assertEquals(10, page1.next.menu.size)
        assertEquals("more", page1.next.menu.last())
        assertFalse("city" in page1.next.menu)
        assertTrue((page1.reply as OrderReply.ChooseNeighborhood).hasCityOption)

        val page2 = reply(step(page1.next, "10", c))
        assertEquals(listOf("nb:nb-10", "nb:nb-11", "nb:nb-12", "city", "prev"), page2.next.menu)
        val shown = page2.reply as OrderReply.ChooseNeighborhood
        assertEquals(CITY_NEIGHBORHOOD_NAME, shown.neighborhoods.last().name)
        assertTrue(shown.hasPrevious)

        val city = reply(step(page2.next, "4", c))
        assertEquals(CITY_NEIGHBORHOOD_ID, city.next.neighborhoodId)
        assertEquals(OrderStep.ADDRESS_TEXT, city.next.step)

        // O último número da página é "Anteriores", nunca a taxa da cidade.
        val back = reply(step(page2.next, "5", c))
        assertEquals(OrderStep.NEIGHBORHOOD, back.next.step)
        assertEquals(0, back.next.page)
    }

    @Test
    fun `city option is only on the final of three pages`() {
        val c = ctx(cityFee = 800L, neighborhoods = manyNeighborhoods(19))

        val page1 = reply(step(cartState(), "1", c))
        val page2 = reply(step(page1.next, "10", c))
        assertEquals(10, page2.next.menu.size)
        assertFalse("city" in page2.next.menu)
        val page3 = reply(step(page2.next, "9", c))
        assertEquals(listOf("nb:nb-18", "nb:nb-19", "city", "prev"), page3.next.menu.takeLast(4))
        assertEquals(1, page3.next.menu.count { it == "city" })

        val city = reply(step(page3.next, "${page3.next.menu.indexOf("city") + 1}", c))
        assertEquals(CITY_NEIGHBORHOOD_ID, city.next.neighborhoodId)
    }

    // ---------- Modo 3: sem taxa da cidade (igual a hoje) ----------

    @Test
    fun `blank city fee behaves exactly as before`() {
        val c = ctx(cityFee = null)

        val list = reply(step(cartState(), "1", c))
        assertEquals(listOf("nb:nb-centro", "nb:nb-vila-nova", "nb:nb-jardim-america", "nb:nb-sao-jose"), list.next.menu)
        val shown = list.reply as OrderReply.ChooseNeighborhood
        assertFalse(shown.hasCityOption)
        assertTrue(shown.neighborhoods.none { it.isCityFallback })

        // Um número fora da lista não vira "Outro bairro".
        val outside = reply(step(list.next, "5", c))
        assertNotEquals(CITY_NEIGHBORHOOD_ID, outside.next.neighborhoodId)
        assertEquals(OrderStep.NEIGHBORHOOD, outside.next.step)
    }

    // ---------- O dono mexe na taxa no meio da conversa ----------

    @Test
    fun `fee changed between the summary and the one reopens the summary with the new total`() {
        val before = ctx(cityFee = 900L, neighborhoods = emptyList())
        val review = reviewFromCityOnly(before)
        val reviewedTotal = subtotal + 900L
        assertEquals(reviewedTotal, review.next.reviewedTotalCents)

        val after = ctx(cityFee = 1200L, neighborhoods = emptyList())
        // O pedido sai com o total que o cliente VIU, nunca com o recalculado...
        val place = step(review.next, "1", after) as OrderDecision.PlaceOrder
        assertEquals(reviewedTotal, place.draft.expectedTotalCents)

        // ...e a regra do pedido recusa com TotalChanged, que reabre o resumo com a taxa nova.
        val rejected = machine.afterOrder(
            place.state,
            place.draft,
            CreateOrderResult.Rejected(OrderRejection.TotalChanged(reviewedTotal, subtotal + 1200L)),
            after,
        )
        assertEquals(OrderStep.REVIEW, rejected.next.step)
        assertFalse(rejected.isConfirmation)
        assertEquals(subtotal + 1200L, rejected.next.reviewedTotalCents)
        val confirm = rejected.reply as OrderReply.PriceChangedConfirm
        assertEquals(1200L, confirm.review.deliveryFeeCents)
        assertEquals(subtotal + 1200L, confirm.review.totalCents)

        val second = step(rejected.next, "1", after) as OrderDecision.PlaceOrder
        assertEquals(subtotal + 1200L, second.draft.expectedTotalCents)
    }

    @Test
    fun `fee removed between the summary and the one never places a stale order`() {
        val review = reviewFromCityOnly(ctx(cityFee = 900L, neighborhoods = emptyList()))

        // Ainda há bairros: o cliente volta a escolher o bairro.
        val withList = ctx(cityFee = null)
        val backToList = step(review.next, "1", withList)
        assertTrue("não pode gravar com taxa que não existe mais", backToList is OrderDecision.Reply)
        assertEquals(OrderStep.NEIGHBORHOOD, (backToList as OrderDecision.Reply).next.step)
        assertTrue(backToList.reply is OrderReply.ChooseNeighborhood)

        // Não sobrou nada para atender: fala com a loja.
        val nothing = step(review.next, "1", ctx(cityFee = null, neighborhoods = emptyList()))
        assertTrue(nothing is OrderDecision.Reply)
        assertTrue((nothing as OrderDecision.Reply).reply is OrderReply.HandoffHuman)
    }

    @Test
    fun `fee removed while choosing payment sends the customer back to the neighborhood`() {
        val c = ctx(cityFee = 900L, neighborhoods = emptyList())
        val address = reply(step(cartState(), "1", c))
        val payment = reply(step(address.next, "Rua das Palmeiras, 123, Centro", c))

        val removed = ctx(cityFee = null)
        val d = reply(step(payment.next, "1", removed))
        assertEquals(OrderStep.NEIGHBORHOOD, d.next.step)
        assertNull(d.next.reviewedTotalCents)
    }

    private fun assertNull(value: Any?) = org.junit.Assert.assertNull(value)
}
