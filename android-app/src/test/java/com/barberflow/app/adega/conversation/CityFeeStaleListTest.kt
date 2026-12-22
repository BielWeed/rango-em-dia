package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_NAME
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Temperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O dono mexe na taxa do resto da cidade DEPOIS que o cliente recebeu a lista de bairros: o rodapé repetido
 * ("procure Outro bairro" ou "responda loja") tem de combinar com a lista que o cliente de fato tem na mão,
 * não com a configuração de agora. Cliente e endereços fictícios.
 */
class CityFeeStaleListTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "stale-${++keyCounter}" }

    private val heineken = toCartLine(
        AdegaTestFixture.catalog.offer("p-heineken", "v-heineken-fardo", Temperature.COLD)!!,
        quantity = 1,
    )

    private fun cartState() = OrderConversationState(step = OrderStep.CART, orderKey = "k-stale", cart = listOf(heineken))

    private fun ctx(cityFee: Long?, neighborhoods: List<Neighborhood> = AdegaTestFixture.neighborhoods) =
        AdegaTestFixture.context(
            settings = AdegaTestFixture.settings.copy(cityDeliveryFeeCents = cityFee),
            neighborhoods = neighborhoods,
            customer = AdegaTestFixture.confirmedCustomer(),
        )

    private fun manyNeighborhoods(count: Int) =
        (1..count).map { Neighborhood("nb-$it", "Bairro $it", 100L * it, sortOrder = it) }

    private fun reply(d: OrderDecision): OrderDecision.Reply = d as OrderDecision.Reply

    private fun step(state: OrderConversationState, text: String, c: OrderTurnContext) =
        reply(machine.handle(state, OrderInput(text), c))

    private fun options(d: OrderDecision.Reply): String = (d.reply as OrderReply.InvalidInput).currentOptions

    private val cityFooter = "procure *Outro bairro* no fim da lista"
    private val storeFooter = "mande *0* e depois *4* para falar com a gente."

    // ---------- A taxa nasce depois da lista ----------

    @Test
    fun `fee saved after a list without Outro bairro - the repeated list and footer stay consistent`() {
        val list = step(cartState(), "1", ctx(cityFee = null))
        assertFalse((list.reply as OrderReply.ChooseNeighborhood).hasCityOption)

        val now = ctx(cityFee = 900L)
        for (typed in listOf("abc", "9")) {
            val text = options(step(list.next, typed, now))
            assertFalse(typed + ": " + text, text.contains(CITY_NEIGHBORHOOD_NAME))
            assertTrue(typed + ": " + text, text.contains(storeFooter))
            assertFalse(typed + ": " + text, text.contains(cityFooter))
        }
    }

    // ---------- A taxa some depois da lista ----------

    @Test
    fun `fee removed after a list with Outro bairro - the repeated list drops it and offers loja`() {
        val list = step(cartState(), "1", ctx(cityFee = 900L))
        assertTrue("city" in list.next.menu)

        val gone = ctx(cityFee = null)
        val text = options(step(list.next, "abc", gone))
        assertFalse(text, text.contains(CITY_NEIGHBORHOOD_NAME))
        assertTrue(text, text.contains(storeFooter))
        assertFalse(text, text.contains(cityFooter))
    }

    @Test
    fun `fee removed after a list with Outro bairro - picking it shows the list again and charges nothing`() {
        val list = step(cartState(), "1", ctx(cityFee = 900L))
        val cityNumber = list.next.menu.indexOf("city") + 1

        val picked = step(list.next, "$cityNumber", ctx(cityFee = null))
        assertEquals(OrderStep.NEIGHBORHOOD, picked.next.step)
        assertEquals(null, picked.next.neighborhoodId)
        val shown = picked.reply as OrderReply.ChooseNeighborhood
        assertFalse(shown.hasCityOption)
        assertTrue(shown.neighborhoods.none { it.isCityFallback })
    }

    // ---------- Lista de mais de uma página: o "Outro bairro" está no fim da lista, não na página ----------

    @Test
    fun `first page of a long list keeps the city footer while the fee is still there`() {
        val c = ctx(cityFee = 800L, neighborhoods = manyNeighborhoods(12))
        val page1 = step(cartState(), "1", c)
        assertTrue("more" in page1.next.menu)
        assertFalse("city" in page1.next.menu)

        val text = options(step(page1.next, "abc", c))
        assertTrue(text, text.contains(cityFooter))
        assertFalse(text, text.contains(storeFooter))
    }

    @Test
    fun `first page of a long list drops the city footer when the fee was removed`() {
        val page1 = step(cartState(), "1", ctx(cityFee = 800L, neighborhoods = manyNeighborhoods(12)))

        val text = options(step(page1.next, "abc", ctx(cityFee = null, neighborhoods = manyNeighborhoods(12))))
        assertFalse(text, text.contains(CITY_NEIGHBORHOOD_NAME))
        assertTrue(text, text.contains(storeFooter))
    }

    @Test
    fun `first page of a long list built without the fee gets the city footer once the fee exists and the last page shows it`() {
        val many = manyNeighborhoods(12)
        val page1 = step(cartState(), "1", ctx(cityFee = null, neighborhoods = many))
        assertTrue("more" in page1.next.menu)

        val now = ctx(cityFee = 800L, neighborhoods = many)
        val text = options(step(page1.next, "abc", now))
        assertTrue(text, text.contains(cityFooter))

        // "Ver mais" refaz a lista com a configuração de agora: o Outro bairro aparece no fim, como o rodapé promete.
        val more = step(page1.next, "${page1.next.menu.indexOf("more") + 1}", now)
        assertTrue("city" in more.next.menu)
        val shown = more.reply as OrderReply.ChooseNeighborhood
        assertEquals(CITY_NEIGHBORHOOD_NAME, shown.neighborhoods.last().name)
    }

    @Test
    fun `last page built without the fee never promises Outro bairro after the fee is saved`() {
        val many = manyNeighborhoods(12)
        val page1 = step(cartState(), "1", ctx(cityFee = null, neighborhoods = many))
        val last = step(page1.next, "${page1.next.menu.indexOf("more") + 1}", ctx(cityFee = null, neighborhoods = many))
        assertFalse("more" in last.next.menu)

        val text = options(step(last.next, "abc", ctx(cityFee = 800L, neighborhoods = many)))
        assertFalse(text, text.contains(CITY_NEIGHBORHOOD_NAME))
        assertTrue(text, text.contains(storeFooter))
    }
}
