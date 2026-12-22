package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.MenuOffer
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.Temperature
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As bordas do pedido em etapas: estado salvo antes da mudança, menu velho, idade/álcool que muda no meio do
 * caminho, contagem que zera enquanto o cliente decide, e o limite de 4096 caracteres das mensagens novas.
 */
class StagedOrderBoundaryTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "bnd-${++keyCounter}" }
    private val withEmojis = OrderReplyFormatter(withEmojis = true)

    private val cat = Category("cat-cerv", "Cervejas", sortOrder = 1)
    private val beer = Product("p-hnk", cat.id, "Heineken lata", isAlcoholic = true, sortOrder = 1)
    private val juice = Product("p-suco", cat.id, "Suco de uva", isAlcoholic = false, sortOrder = 2)
    private val fardo = ProductVariant(
        id = "v-fardo",
        productId = beer.id,
        label = "Fardo com 12",
        naturalPriceCents = 6490L,
        coldPriceCents = 6990L,
    )
    private val suco = ProductVariant(
        id = "v-suco",
        productId = juice.id,
        label = "1 L",
        naturalPriceCents = 900L,
        coldPriceCents = null,
    )

    private fun catalog(vararg variants: ProductVariant) = CatalogSnapshot(
        categories = listOf(cat),
        products = listOf(beer, juice),
        variants = variants.toList(),
    )

    private fun ctx(
        catalog: CatalogSnapshot = catalog(fardo, suco),
        storeStatus: com.barberflow.app.adega.domain.StoreStatus = AdegaTestFixture.openStatus,
    ) = AdegaTestFixture.context(catalog = catalog, storeStatus = storeStatus)

    private fun send(state: OrderConversationState, text: String, context: OrderTurnContext = ctx()): OrderDecision.Reply =
        machine.handle(state, OrderInput(text), context) as OrderDecision.Reply

    // ---------- estado salvo ----------

    @Test
    fun `new steps sit at the end of the enum, the version does not move and old states keep decoding`() {
        val steps = OrderStep.entries
        assertEquals(listOf(OrderStep.VARIANT, OrderStep.TEMPERATURE, OrderStep.PEDIDO), steps.takeLast(3))
        assertEquals("o último passo antigo continua logo antes dos novos", OrderStep.HANDOFF, steps[steps.size - 4])
        assertEquals(1, OrderConversationState.CURRENT_VERSION)
        assertEquals(1, OrderConversationState(orderKey = "k").version)
    }

    @Test
    fun `a state without the staged fields encodes with no new keys, so the saved format did not change`() {
        val state = OrderConversationState(
            step = OrderStep.PRODUCT,
            orderKey = "k-1",
            categoryId = "cat-cerv",
            menu = listOf("prod:p-hnk", "more"),
        )
        val keys = JSONObject(OrderStateCodec.encode(state)).keys().asSequence().toSet()
        assertFalse(keys.toString(), keys.any { it.startsWith("selected") })
        assertEquals(1, JSONObject(OrderStateCodec.encode(state)).getInt("version"))
    }

    @Test
    fun `a quantity state saved by the old app (edit of the last cart line) still edits the last line`() {
        val oldJson = """
            {"version":1,"step":"QUANTITY","orderKey":"k-old","cart":[
              {"productId":"p-hnk","variantId":"v-fardo","temperature":"COLD","quantity":1,"unitPriceCents":6990,
               "productName":"Heineken lata","variantLabel":"Fardo com 12","isAlcoholic":true,
               "hasReturnableDeposit":false,"depositUnitCents":0,"priceUpdated":false}],
             "menu":[],"page":0,"minorThisSession":false,"hasLocationPin":false,"addressLocked":false,
             "invalidCount":0,"mediaCount":0,"softErrorCount":0,"firstContact":false,"priceUpdatePending":false}
        """.trimIndent()
        val decoded = OrderStateCodec.decode(oldJson) { "fresh" }
        assertEquals(OrderStep.QUANTITY, decoded.step)
        assertNull(decoded.selectedProductId)

        val done = send(decoded, "4")
        assertEquals(OrderStep.CART, done.next.step)
        assertEquals(4, done.next.cart.single().quantity)
        assertTrue(withEmojis.format(done.reply!!).contains("Quantidade atualizada: 4x"))
    }

    @Test
    fun `an old menu with Ver mais still moves on to the new list instead of failing`() {
        val oldMenu = OrderConversationState(
            step = OrderStep.PRODUCT,
            orderKey = "k-old-menu",
            categoryId = cat.id,
            page = 0,
            menu = listOf("offer:p-hnk|v-fardo|COLD", "offer:p-hnk|v-fardo|NATURAL", "more"),
        )
        val next = send(oldMenu, "3")
        assertEquals(OrderStep.PRODUCT, next.next.step)
        assertTrue(next.next.menu.all { it.startsWith("prod:") || it == "more" || it == "prev" || it == "back" })
    }

    // ---------- idade e álcool no meio do caminho ----------

    @Test
    fun `a minor session can never reach the quantity of an alcoholic product through a stale selection`() {
        val minor = OrderConversationState(
            step = OrderStep.PRODUCT,
            orderKey = "k-minor",
            categoryId = cat.id,
            minorThisSession = true,
            menu = listOf("prod:p-hnk"),
        )
        val viaProduct = send(minor, "1")
        assertTrue(viaProduct.next.cart.isEmpty())
        assertTrue("não pode abrir a pergunta de quantidade", viaProduct.next.step != OrderStep.QUANTITY)
        assertTrue(viaProduct.next.step != OrderStep.TEMPERATURE && viaProduct.next.step != OrderStep.VARIANT)

        val staleQuantity = OrderConversationState(
            step = OrderStep.QUANTITY,
            orderKey = "k-minor-qty",
            categoryId = cat.id,
            minorThisSession = true,
            selectedProductId = beer.id,
            selectedVariantId = fardo.id,
            selectedTemperature = Temperature.COLD,
        )
        val viaQuantity = send(staleQuantity, "2")
        assertTrue("menor não leva bebida alcoólica", viaQuantity.next.cart.isEmpty())
    }

    @Test
    fun `when alcohol stops being sold mid-flow the chosen offer is not added`() {
        val noAlcohol = ctx(storeStatus = AdegaTestFixture.openStatus.copy(alcoholAllowed = false))
        val inQuantity = OrderConversationState(
            step = OrderStep.QUANTITY,
            orderKey = "k-cut",
            categoryId = cat.id,
            selectedProductId = beer.id,
            selectedVariantId = fardo.id,
            selectedTemperature = Temperature.COLD,
        )
        val decision = send(inQuantity, "2", noAlcohol)
        assertTrue(decision.next.cart.isEmpty())
    }

    // ---------- contagem zerando enquanto o cliente decide ----------

    @Test
    fun `quantity exactly equal to the remaining units is accepted and the next ask in the same variant is refused`() {
        val c = ctx(catalog(fardo.copy(stockCount = 3), suco))
        val inQuantity = OrderConversationState(
            step = OrderStep.QUANTITY,
            orderKey = "k-exact",
            categoryId = cat.id,
            selectedProductId = beer.id,
            selectedVariantId = fardo.id,
            selectedTemperature = Temperature.COLD,
        )
        val ok = send(inQuantity, "3", c)
        assertEquals(OrderStep.CART, ok.next.step)
        assertEquals(3, ok.next.cart.single().quantity)

        // O mesmo fardo na natural: não sobra nada, então nem pergunta quantidade.
        val again = openQuantityForOffer(
            ok.next,
            c,
            requireNotNull(c.catalog.offer(beer.id, fardo.id, Temperature.NATURAL)),
        )
        assertEquals(OrderStep.CART, again.next.step)
        assertTrue(withEmojis.format(again.reply!!).contains("Você já tem no carrinho todas as unidades"))
    }

    @Test
    fun `count at zero with nothing of it in the cart says it ran out, never that the cart already has it all`() {
        val soldOutFardo = fardo.copy(stockCount = 0, stockSetAt = 1L)
        val c = ctx(catalog(soldOutFardo, suco))
        val offer = MenuOffer(cat, beer, soldOutFardo, Temperature.COLD, 6990L)
        val state = OrderConversationState(
            step = OrderStep.PRODUCT,
            orderKey = "k-zero",
            categoryId = cat.id,
            cart = listOf(toCartLine(MenuOffer(cat, juice, suco, Temperature.NONE, 900L), quantity = 2)),
        )
        val decision = openQuantityForOffer(state, c, offer)
        val text = withEmojis.format(decision.reply!!)
        assertFalse(text, text.contains("Você já tem no carrinho"))
        assertTrue(text, text.contains("acabou de ficar em falta"))
        assertEquals(2, decision.next.cart.single().quantity)
    }

    @Test
    fun `non numeric and zero-ish quantities never reach the cart or the stock check`() {
        val c = ctx(catalog(fardo.copy(stockCount = 5), suco))
        val inQuantity = OrderConversationState(
            step = OrderStep.QUANTITY,
            orderKey = "k-garbage",
            categoryId = cat.id,
            selectedProductId = beer.id,
            selectedVariantId = fardo.id,
            selectedTemperature = Temperature.COLD,
        )
        for (text in listOf("abc", "-2", "1,5", "dois")) {
            val d = send(inQuantity, text, c)
            assertTrue("'$text' não pode entrar no carrinho", d.next.cart.isEmpty())
            assertEquals(OrderStep.QUANTITY, d.next.step)
        }
    }

    // ---------- confirmação: a corrida de verdade, com o banco em memória ----------

    @Test
    fun `a real race in memory ends with the customer seeing the new summary and confirming exactly what was shown`() = kotlinx.coroutines.runBlocking {
        val adega = InMemoryAdega(zone = AdegaTestFixture.zone)
        adega.seed(com.barberflow.app.adega.conversation.sample.SampleCatalog.adegaDoZe())
        val fardoId = com.barberflow.app.adega.conversation.sample.SampleCatalog.VAR_HEINEKEN_FARDO_ID
        val productId = com.barberflow.app.adega.conversation.sample.SampleCatalog.PROD_HEINEKEN_ID
        adega.saveVariant(requireNotNull(adega.snapshot().variant(fardoId)).copy(stockCount = 3))
        for (id in listOf("c-ana", "c-bia")) {
            adega.addCustomer(
                clientId = id,
                name = id,
                nameConfirmed = true,
                age18ConfirmedAt = 1L,
                lgpdNoticeShownAt = 1L,
                createdAt = 1L,
            )
        }
        val now = AdegaTestFixture.NOW
        val c = AdegaTestFixture.context(catalog = adega.snapshot(), storeStatus = AdegaTestFixture.openStatus)
        val cart = listOf(toCartLine(requireNotNull(c.catalog.offer(productId, fardoId, Temperature.COLD)), quantity = 3))
        val review = OrderConversationState(
            step = OrderStep.REVIEW,
            orderKey = "k-ana",
            cart = cart,
            neighborhoodId = AdegaTestFixture.nbCentro.id,
            address = "Rua das Flores, 120",
            paymentMethod = PaymentMethod.PIX,
            reviewedTotalCents = 3 * 6490L + AdegaTestFixture.nbCentro.deliveryFeeCents,
        )
        val ana = machine.handle(review, OrderInput("1"), c) as OrderDecision.PlaceOrder

        // Bia confirma 2 antes da Ana: sobra 1.
        val biaDraft = ana.draft.copy(
            orderKey = "k-bia",
            clientId = "c-bia",
            items = ana.draft.items.map { it.copy(quantity = 2) },
            expectedTotalCents = 2 * 6490L + AdegaTestFixture.nbCentro.deliveryFeeCents,
        )
        assertTrue(adega.createOrder(biaDraft, now) is CreateOrderResult.Created)
        assertEquals(1, adega.snapshot().variant(fardoId)?.stockCount)

        val result = adega.createOrder(ana.draft.copy(clientId = "c-ana"), now + 1_000L)
        assertTrue(result is CreateOrderResult.Rejected)
        val after = machine.afterOrder(ana.state, ana.draft, result, c)
        val shortage = after.reply as OrderReply.StockShortageConfirm
        assertEquals(1, shortage.available)
        assertEquals(1, after.next.cart.single().quantity)
        assertEquals(OrderStep.REVIEW, after.next.step)

        val again = machine.handle(after.next, OrderInput("1"), c) as OrderDecision.PlaceOrder
        assertEquals(1, again.draft.items.single().quantity)
        assertEquals(after.next.reviewedTotalCents, again.draft.expectedTotalCents)
        val created = adega.createOrder(again.draft.copy(clientId = "c-ana"), now + 2_000L)
        assertTrue(created is CreateOrderResult.Created)
        assertEquals(0, adega.snapshot().variant(fardoId)?.stockCount)
    }

    // ---------- limite de 4096 ----------

    @Test
    fun `the shortage summary with a full cart of long names stays under the 4096 message limit`() {
        val longName = "N".repeat(78)
        val lines = (1..OrderConversationState.MAX_CART_LINES).map { i ->
            CartLine(
                productId = "p-$i",
                variantId = "v-$i",
                temperature = Temperature.COLD,
                quantity = 99,
                unitPriceCents = 9_999_99L,
                productName = longName,
                variantLabel = "V".repeat(60),
                isAlcoholic = true,
            )
        }
        val review = OrderReply.Review(
            cart = lines,
            neighborhood = "B".repeat(60),
            deliveryFeeCents = 500L,
            addressDisplay = "A".repeat(240),
            paymentMethod = PaymentMethod.PIX,
            eta = "30 a 45 min",
        )
        for (emojis in listOf(true, false)) {
            val text = OrderReplyFormatter(emojis).format(OrderReply.StockShortageConfirm(available = 98, review = review))
            assertTrue("Tamanho ${text.length} estoura 4096 (emojis=$emojis)", text.length < 4096)
        }
        val baseline = OrderReplyFormatter(true).format(OrderReply.PriceChangedConfirm(emptyList(), review))
        assertTrue("o aviso novo não pode ser maior que o do preço mudado por mais que uma frase", withEmojis.format(OrderReply.StockShortageConfirm(98, review)).length - baseline.length < 200)
    }

    @Test
    fun `variant and temperature pages with 80 char labels fit in one message`() {
        val offers = (1..10).map { OfferLine("L".repeat(200), 9_999_99L, hasReturnableDeposit = true, fromPrice = true) }
        val text = withEmojis.format(OrderReply.ChooseVariant(productName = "P".repeat(300), variants = offers, hasMore = true))
        assertTrue("Tamanho ${text.length}", text.length < 4096)
        val temp = withEmojis.format(
            OrderReply.ChooseTemperature(
                productName = "P".repeat(300),
                variantLabel = "V".repeat(300),
                options = listOf(TemperatureOption(Temperature.COLD, 9_999_99L), TemperatureOption(Temperature.NATURAL, 9_999_99L)),
            ),
        )
        assertTrue("Tamanho ${temp.length}", temp.length < 4096)
    }
}
