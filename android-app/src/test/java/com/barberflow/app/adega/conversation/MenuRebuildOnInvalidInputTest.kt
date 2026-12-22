package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.messaging.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Porte da caça H do Barber Flow (7cdb2ae) para a adega: resposta inválida num menu numerado refaz a lista com o
 * cardápio/bairros/pagamentos de AGORA, e o próximo número que o cliente digita bate com a lista que ele acabou de ver
 * (os `menu` do estado e a lista impressa nunca divergem). Item novo não mexe na numeração. Só dados fictícios.
 */
class MenuRebuildOnInvalidInputTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "rb-${++keyCounter}" }

    private fun start() = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "rb-0")

    private fun step(state: OrderConversationState, text: String, ctx: OrderTurnContext) =
        machine.handle(state, OrderInput(text), ctx) as OrderDecision.Reply

    private fun options(d: OrderDecision.Reply): String = OrderReplyFormatter(true).options(requireNotNull(d.reply))

    private fun withoutHeineken(catalog: CatalogSnapshot = AdegaTestFixture.catalog) = catalog.copy(
        products = catalog.products.map { if (it.id == "p-heineken") it.copy(inStock = false) else it },
    )

    private fun withoutColdHeineken(catalog: CatalogSnapshot = AdegaTestFixture.catalog) = catalog.copy(
        variants = catalog.variants.map { if (it.id == "v-heineken-fardo") it.copy(coldInStock = false) else it },
    )

    private fun inProducts(ctx: OrderTurnContext = AdegaTestFixture.context()): OrderDecision.Reply {
        val cats = step(start(), "1", ctx)
        return step(cats.next, "1", ctx)
    }

    private fun addFirstBeerToCart(ctx: OrderTurnContext = AdegaTestFixture.context()): OrderDecision.Reply {
        val products = inProducts(ctx)
        val temp = step(products.next, "1", ctx)
        val qty = step(temp.next, "1", ctx)
        return step(qty.next, "1", ctx)
    }

    // ---------- Produtos ----------

    @Test
    fun `product list - a deactivated item disappears from the repeated list and the next number matches what was just shown`() {
        val products = inProducts()
        assertEquals(OrderStep.PRODUCT, products.next.step)
        assertEquals("prod:p-heineken", products.next.menu[0])

        val now = AdegaTestFixture.context(catalog = withoutHeineken())
        val retry = step(products.next, "abc", now)
        val shown = options(retry)
        assertFalse(shown, shown.contains("1️⃣ Heineken"))
        assertTrue(shown, shown.contains("1️⃣ Brahma"))
        assertTrue(shown, shown.contains("2️⃣ Skol Litrão"))
        assertEquals("prod:p-brahma", retry.next.menu[0])
        assertEquals("prod:p-skol-litrao", retry.next.menu[1])
        assertTrue(retry.unrecognizedInput)
        assertEquals(1, retry.next.invalidCount)

        // O cliente leu "2️⃣ Skol Litrão" na lista nova: o 2 tem de ser Skol Litrão, não a Brahma que estava na posição 2 da lista velha.
        val qty = step(retry.next, "2", now)
        assertEquals(OrderStep.QUANTITY, qty.next.step)
        assertEquals("p-skol-litrao", qty.next.selectedProductId)
        val picked = step(qty.next, "1", now)
        assertEquals(OrderStep.CART, picked.next.step)
        assertEquals(listOf("p-skol-litrao"), picked.next.cart.map { it.productId })
    }

    @Test
    fun `product list - an out-of-stock or deactivated product never shows up again`() {
        val products = inProducts()
        val noBrahma = AdegaTestFixture.catalog.copy(
            products = AdegaTestFixture.catalog.products.map { if (it.id == "p-brahma") it.copy(active = false) else it },
        )
        val retry = step(products.next, "xyz", AdegaTestFixture.context(catalog = noBrahma))
        assertFalse(options(retry), options(retry).contains("Brahma"))
        assertFalse(retry.next.menu.any { it.contains("p-brahma") })
    }

    @Test
    fun `product list - a new item added later does not renumber the list the client has`() {
        val products = inProducts()
        val extraProd = Product("p-amstel", AdegaTestFixture.catCervejas.id, "Amstel", isAlcoholic = true, sortOrder = 0)
        val extraVar = ProductVariant("v-amstel", extraProd.id, "350 ml", naturalPriceCents = null, coldPriceCents = 4200L)
        val withNew = AdegaTestFixture.catalog.copy(
            products = AdegaTestFixture.catalog.products + extraProd,
            variants = AdegaTestFixture.catalog.variants + extraVar,
        )
        val now = AdegaTestFixture.context(catalog = withNew)
        val retry = step(products.next, "abc", now)
        assertEquals("a numeração que o cliente tem na tela não muda", products.next.menu, retry.next.menu)
        assertFalse(options(retry).contains("Amstel"))
        val qty = step(retry.next, "2", now)
        assertEquals(OrderStep.QUANTITY, qty.next.step)
        val picked = step(qty.next, "1", now)
        assertEquals(listOf("p-brahma"), picked.next.cart.map { it.productId })
    }

    @Test
    fun `temperature list - when cold goes out of stock, invalid input advances to quantity with only natural notice`() {
        val products = inProducts()
        val temp = step(products.next, "1", AdegaTestFixture.context())
        assertEquals(OrderStep.TEMPERATURE, temp.next.step)
        assertEquals(listOf("temp:COLD", "temp:NATURAL", "back"), temp.next.menu)

        val retry = step(temp.next, "abc", AdegaTestFixture.context(catalog = withoutColdHeineken()))
        assertEquals(OrderStep.QUANTITY, retry.next.step)
        val reply = retry.reply as OrderReply.AskQuantity
        assertTrue(reply.onlyNaturalNotice)
        assertEquals(5990L, reply.unitPriceCents)
    }

    @Test
    fun `product list - a price change alone keeps the numbers and shows the new price`() {
        val products = inProducts()
        val repriced = AdegaTestFixture.catalog.copy(
            variants = AdegaTestFixture.catalog.variants.map { if (it.id == "v-brahma-fardo") it.copy(coldPriceCents = 5000L) else it },
        )
        val retry = step(products.next, "abc", AdegaTestFixture.context(catalog = repriced))
        assertEquals(products.next.menu, retry.next.menu)
        assertTrue(options(retry), options(retry).contains("R$ 50,00"))
    }

    @Test
    fun `product list - every item of the category gone falls back to the categories without a dead menu`() {
        val products = inProducts()
        val noBeer = AdegaTestFixture.catalog.copy(
            products = AdegaTestFixture.catalog.products.map { if (it.categoryId == "cat-cervejas") it.copy(active = false) else it },
        )
        val retry = step(products.next, "abc", AdegaTestFixture.context(catalog = noBeer))
        assertEquals(OrderStep.CATEGORY, retry.next.step)
        assertTrue(retry.next.menu.none { it.startsWith("prod:") || it.startsWith("offer:") })
        assertFalse(retry.next.menu.contains("cat:cat-cervejas"))
        val shown = options(retry)
        assertFalse(shown, shown.contains("Cervejas"))
        assertTrue(shown, shown.contains("1️⃣ Destilados e Combos"))
        val picked = step(retry.next, "1", AdegaTestFixture.context(catalog = noBeer))
        assertEquals(OrderStep.PRODUCT, picked.next.step)
        assertEquals("cat-destilados", picked.next.categoryId)
    }

    @Test
    fun `product list - a list that nobody can see anymore says there is nothing to order and stops offering numbers`() {
        val products = inProducts()
        val nothing = AdegaTestFixture.catalog.copy(products = AdegaTestFixture.catalog.products.map { it.copy(active = false) })
        val retry = step(products.next, "abc", AdegaTestFixture.context(catalog = nothing))
        // Sem nada para vender a conversa fica no menu principal: o texto manda responder *4* (falar com a loja), e o 4 só vale lá.
        assertEquals(OrderStep.MAIN_MENU, retry.next.step)
        assertTrue(retry.next.menu.isEmpty())
        assertEquals(OrderReply.NoItemsAvailable, retry.reply)
    }

    // ---------- Categorias e carrinho ----------

    @Test
    fun `category list - a category that lost every item disappears and the numbers follow the new list`() {
        val cats = step(start(), "1", AdegaTestFixture.context())
        assertEquals(OrderStep.CATEGORY, cats.next.step)
        assertEquals("cat:cat-cervejas", cats.next.menu[0])

        val noBeer = AdegaTestFixture.catalog.copy(
            products = AdegaTestFixture.catalog.products.map { if (it.categoryId == "cat-cervejas") it.copy(inStock = false) else it },
        )
        val now = AdegaTestFixture.context(catalog = noBeer)
        val retry = step(cats.next, "abc", now)
        assertFalse(options(retry), options(retry).contains("Cervejas"))
        assertEquals("cat:cat-destilados", retry.next.menu[0])
        val picked = step(retry.next, "1", now)
        assertEquals("cat-destilados", picked.next.categoryId)
    }

    @Test
    fun `cart categories - a category that is gone leaves the cart list and the numbers from 4 follow the new list`() {
        val cart = addFirstBeerToCart()
        assertEquals(OrderStep.CART, cart.next.step)
        assertEquals(listOf("p-heineken"), cart.next.cart.map { it.productId })
        assertEquals("cat:cat-cervejas", cart.next.menu[0])

        val noDestilados = AdegaTestFixture.catalog.copy(
            products = AdegaTestFixture.catalog.products.map { if (it.categoryId == "cat-destilados") it.copy(active = false) else it },
        )
        val now = AdegaTestFixture.context(catalog = noDestilados)
        val retry = step(cart.next, "xyz", now)
        assertFalse(options(retry), options(retry).contains("Destilados"))
        assertEquals(listOf("cat:cat-cervejas", "cat:cat-refris", "cat:cat-gelo", "cat:cat-petiscos"), retry.next.menu)
        val picked = step(retry.next, "5", now)
        assertEquals(OrderStep.PRODUCT, picked.next.step)
        assertEquals("cat-refris", picked.next.categoryId)
    }

    // ---------- Bairros ----------

    private fun inNeighborhoods(ctx: OrderTurnContext = AdegaTestFixture.context()): OrderDecision.Reply {
        val cart = addFirstBeerToCart(ctx)
        return step(cart.next, "1", ctx)
    }

    @Test
    fun `neighborhood list - a deactivated neighborhood leaves the repeated list and the next number matches what was just shown`() {
        val list = inNeighborhoods()
        assertEquals(OrderStep.NEIGHBORHOOD, list.next.step)
        assertEquals(listOf("nb:nb-centro", "nb:nb-vila-nova", "nb:nb-jardim-america", "nb:nb-sao-jose"), list.next.menu)

        val without = AdegaTestFixture.neighborhoods.map { if (it.id == "nb-centro") it.copy(active = false) else it }
        val now = AdegaTestFixture.context(neighborhoods = without)
        val retry = step(list.next, "abc", now)
        val shown = options(retry)
        assertFalse(shown, shown.contains("Centro"))
        assertTrue(shown, shown.contains("1️⃣ Vila Nova"))
        assertEquals(listOf("nb:nb-vila-nova", "nb:nb-jardim-america", "nb:nb-sao-jose"), retry.next.menu)

        val picked = step(retry.next, "1", now)
        assertEquals(OrderStep.ADDRESS_TEXT, picked.next.step)
        assertEquals("nb-vila-nova", picked.next.neighborhoodId)
    }

    @Test
    fun `neighborhood list - a fee change alone keeps the numbers and shows the new fee`() {
        val list = inNeighborhoods()
        val repriced = AdegaTestFixture.neighborhoods.map { if (it.id == "nb-vila-nova") it.copy(deliveryFeeCents = 1234L) else it }
        val retry = step(list.next, "abc", AdegaTestFixture.context(neighborhoods = repriced))
        assertEquals(list.next.menu, retry.next.menu)
        assertTrue(options(retry), options(retry).contains("R$ 12,34"))
    }

    @Test
    fun `neighborhood list - a neighborhood created later does not renumber the list the client has`() {
        val list = inNeighborhoods()
        val more = AdegaTestFixture.neighborhoods + Neighborhood("nb-novo", "Bairro Novo", 900L, sortOrder = 0)
        val retry = step(list.next, "abc", AdegaTestFixture.context(neighborhoods = more))
        assertEquals(list.next.menu, retry.next.menu)
    }

    // ---------- Pagamento ----------

    @Test
    fun `payment list - a method the store stopped accepting leaves the repeated list and the next number matches what was just shown`() {
        val ctx = AdegaTestFixture.context()
        val list = inNeighborhoods(ctx)
        val address = step(list.next, "1", ctx)
        val payment = step(address.next, "Rua das Flores, 120", ctx)
        assertEquals(OrderStep.PAYMENT, payment.next.step)
        assertEquals(listOf("pay:PIX", "pay:CARD", "pay:CASH", "pay:CASH_CHANGE"), payment.next.menu)

        val noPix = AdegaTestFixture.settings.copy(acceptPix = false)
        val now = AdegaTestFixture.context(settings = noPix)
        val retry = step(payment.next, "abc", now)
        val shown = options(retry)
        assertFalse(shown, shown.contains("Pix"))
        assertTrue(shown, shown.contains("1️⃣ *Cartão"))
        assertEquals(listOf("pay:CARD", "pay:CASH", "pay:CASH_CHANGE"), retry.next.menu)

        val picked = step(retry.next, "1", now)
        assertEquals(PaymentMethod.CARD, picked.next.paymentMethod)
    }

    // ---------- Lista repetida sai do que o estado guarda, nunca do que a loja aceita agora ----------

    private fun paymentWith(settings: com.barberflow.app.adega.domain.StoreSettings): OrderDecision.Reply {
        val ctx = AdegaTestFixture.context(settings = settings)
        val list = inNeighborhoods(ctx)
        val address = step(list.next, "1", ctx)
        val payment = step(address.next, "Rua das Flores, 120", ctx)
        assertEquals(OrderStep.PAYMENT, payment.next.step)
        return payment
    }

    @Test
    fun `payment list - a method the store started accepting does not appear in the repeated list nor shift the numbers`() {
        val payment = paymentWith(AdegaTestFixture.settings.copy(acceptPix = false))
        assertEquals(listOf("pay:CARD", "pay:CASH", "pay:CASH_CHANGE"), payment.next.menu)

        val withPix = AdegaTestFixture.context(settings = AdegaTestFixture.settings.copy(acceptPix = true))
        val retry = step(payment.next, "abc", withPix)
        val shown = options(retry)
        assertFalse(shown, shown.contains("Pix"))
        assertTrue(shown, shown.contains("1️⃣ *Cartão"))
        assertEquals("a lista guardada segue a que o cliente tem", payment.next.menu, retry.next.menu)

        val picked = step(retry.next, "1", withPix)
        assertEquals("o 1 é o cartão porque o cartão é o 1 que ele viu", PaymentMethod.CARD, picked.next.paymentMethod)
    }

    @Test
    fun `payment list - card started being accepted again, the repeated list still shows only what the client saw`() {
        val payment = paymentWith(AdegaTestFixture.settings.copy(acceptCardOnDelivery = false))
        assertEquals(listOf("pay:PIX", "pay:CASH", "pay:CASH_CHANGE"), payment.next.menu)

        val withCard = AdegaTestFixture.context(settings = AdegaTestFixture.settings.copy(acceptCardOnDelivery = true))
        val media = machine.handle(payment.next, OrderInput("", MediaKind.AUDIO), withCard) as OrderDecision.Reply
        val shown = (media.reply as OrderReply.MediaNotSupported).currentOptions
        assertFalse(shown, shown.contains("Cartão"))
        assertTrue(shown, shown.contains("2️⃣ *Dinheiro* (sem troco)"))

        val retry = step(payment.next, "abc", withCard)
        val picked = step(retry.next, "2", withCard)
        assertEquals("o 2 é o dinheiro porque o dinheiro é o 2 que ele viu", PaymentMethod.CASH, picked.next.paymentMethod)
    }

    @Test
    fun `payment list - cash with change after the neighborhood was deactivated sends the new neighborhood list and holds the numbers`() {
        val payment = paymentWith(AdegaTestFixture.settings)
        assertEquals("pay:CASH_CHANGE", payment.next.menu[3])
        val without = AdegaTestFixture.neighborhoods.map { if (it.id == "nb-centro") it.copy(active = false) else it }
        val now = AdegaTestFixture.context(neighborhoods = without)
        val picked = step(payment.next, "4", now)
        assertEquals(OrderStep.NEIGHBORHOOD, picked.next.step)
        assertTrue("a lista de bairros refeita segura os números até sair", picked.menuRebuilt)
    }

    @Test
    fun `payment list - the Pix-only list forced by the store stays Pix-only when repeated`() {
        val payment = paymentWith(AdegaTestFixture.settings)
        val forced = payment.next.copy(menu = listOf("pay:PIX"))
        val retry = step(forced, "abc", AdegaTestFixture.context())
        val shown = options(retry)
        assertTrue(shown, shown.contains("Continuar com Pix"))
        assertFalse(shown, shown.contains("Cartão"))
        assertEquals(listOf("pay:PIX"), retry.next.menu)
    }

    @Test
    fun `cart list - the categories under the cart are the ones the state keeps, even when the catalog has more now`() {
        val cart = addFirstBeerToCart()
        assertEquals(OrderStep.CART, cart.next.step)
        val empty = cart.next.copy(menu = emptyList())
        val retry = step(empty, "abc", AdegaTestFixture.context())
        val shown = options(retry)
        assertFalse("sem categorias guardadas não há 4️⃣ para o número bater: $shown", shown.contains("4️⃣"))
    }

    // ---------- Mídia e localização no menu desatualizado ----------

    @Test
    fun `audio on a stale product list repeats the list with the same numbers it keeps in the state`() {
        val products = inProducts()
        val now = AdegaTestFixture.context(catalog = withoutHeineken())
        val media = machine.handle(products.next, OrderInput("", MediaKind.AUDIO), now) as OrderDecision.Reply
        val shown = (media.reply as OrderReply.MediaNotSupported).currentOptions
        assertFalse(shown, shown.contains("1️⃣ Heineken"))
        assertTrue(shown, shown.contains("1️⃣ Brahma"))
        assertEquals("prod:p-brahma", media.next.menu[0])
        assertNotEquals(products.next.menu, media.next.menu)
    }
}
