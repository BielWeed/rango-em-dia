package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.OrderRejection
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.Temperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cobertura do pedido em etapas no WhatsApp (produto → embalagem → temperatura → quantidade),
 * limites de estoque no carrinho e na confirmação (`OrderRejection.StockShortage`),
 * compatibilidade com estado/menu legados, texto sem emoji e predicado único de retorno ao menu.
 */
class StagedOrderAndStockTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "stg-${++keyCounter}" }
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    private val catCervejas = Category("cat-cerv", "Cervejas", sortOrder = 1)
    private val catDestilados = Category("cat-dest", "Destilados", sortOrder = 2)
    private val catGelo = Category("cat-gelo", "Gelo e Carvão", sortOrder = 3)

    private val pHeineken = Product("p-hnk", catCervejas.id, "Heineken lata", isAlcoholic = true, sortOrder = 1)
    private val pBrahma = Product("p-brh", catCervejas.id, "Brahma lata", isAlcoholic = true, sortOrder = 2)
    private val pVodka = Product("p-vodka", catDestilados.id, "Vodka Absolut", isAlcoholic = true, sortOrder = 1)
    private val pGelo = Product("p-gelo", catGelo.id, "Gelo filtrado", isAlcoholic = false, temperatureApplies = false, sortOrder = 1)

    private val vHnkUn = ProductVariant(
        id = "v-hnk-un",
        productId = pHeineken.id,
        label = "Unidade",
        naturalPriceCents = 590L,
        coldPriceCents = 650L,
        sortOrder = 1,
    )
    private val vHnkFardo = ProductVariant(
        id = "v-hnk-fardo",
        productId = pHeineken.id,
        label = "Fardo com 12",
        naturalPriceCents = 6490L,
        coldPriceCents = 6990L,
        sortOrder = 2,
    )
    private val vBrahmaUn = ProductVariant(
        id = "v-brh-un",
        productId = pBrahma.id,
        label = "Unidade",
        naturalPriceCents = null,
        coldPriceCents = 490L,
        sortOrder = 1,
    )
    private val vVodka1L = ProductVariant(
        id = "v-vodka-1l",
        productId = pVodka.id,
        label = "1 L",
        naturalPriceCents = 8990L,
        coldPriceCents = null,
        sortOrder = 1,
    )
    private val vGelo5kg = ProductVariant(
        id = "v-gelo-5kg",
        productId = pGelo.id,
        label = "5 kg",
        naturalPriceCents = 2200L,
        coldPriceCents = null,
        sortOrder = 1,
    )

    private fun stagedCatalog(
        variants: List<ProductVariant> = listOf(vHnkUn, vHnkFardo, vBrahmaUn, vVodka1L, vGelo5kg),
    ) = CatalogSnapshot(
        categories = listOf(catCervejas, catDestilados, catGelo),
        products = listOf(pHeineken, pBrahma, pVodka, pGelo),
        variants = variants,
    )

    private fun ctx(
        catalog: CatalogSnapshot = stagedCatalog(),
        withEmojis: Boolean = true,
        storeStatus: com.barberflow.app.adega.domain.StoreStatus = AdegaTestFixture.openStatus,
        openOrders: List<com.barberflow.app.adega.domain.Order> = emptyList(),
    ) = AdegaTestFixture.context(
        catalog = catalog,
        storeStatus = storeStatus,
        openOrders = openOrders,
        withEmojis = withEmojis,
    )

    private fun mainMenuState() = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "stg-0")

    private fun reply(state: OrderConversationState, text: String, context: OrderTurnContext = ctx()): OrderDecision.Reply =
        machine.handle(state, OrderInput(text), context) as OrderDecision.Reply

    // ---------- 1. Fluxo completo cerveja (3 etapas: embalagem -> temperatura -> quantidade) ----------

    @Test
    fun `beer with multiple variants and temperatures goes through product, variant, temperature, quantity and adds same CartLine`() {
        val c = ctx()

        val cats = reply(mainMenuState(), "1", c)
        val prods = reply(cats.next, "1", c)
        assertEquals(OrderStep.PRODUCT, prods.next.step)
        assertEquals(listOf("prod:p-hnk", "prod:p-brh", "back"), prods.next.menu)

        val prodText = withEmojis.format(prods.reply!!)
        assertTrue(prodText, prodText.contains("1️⃣ Heineken lata — a partir de R$ 5,90"))
        assertTrue(prodText, prodText.contains("2️⃣ Brahma lata — R$ 4,90"))

        // Etapa 1: EMBALAGEM
        val variants = reply(prods.next, "1", c)
        assertEquals(OrderStep.VARIANT, variants.next.step)
        assertEquals("p-hnk", variants.next.selectedProductId)
        assertNull(variants.next.selectedVariantId)
        assertEquals(listOf("var:v-hnk-un", "var:v-hnk-fardo", "back"), variants.next.menu)
        val varText = withEmojis.format(variants.reply!!)
        assertTrue(varText, varText.startsWith("*Heineken lata* — qual embalagem?"))
        assertTrue(varText, varText.contains("1️⃣ Unidade — a partir de R$ 5,90"))
        assertTrue(varText, varText.contains("2️⃣ Fardo com 12 — a partir de R$ 64,90"))

        // Etapa 2: TEMPERATURA
        val temps = reply(variants.next, "2", c)
        assertEquals(OrderStep.TEMPERATURE, temps.next.step)
        assertEquals("p-hnk", temps.next.selectedProductId)
        assertEquals("v-hnk-fardo", temps.next.selectedVariantId)
        assertEquals(listOf("temp:COLD", "temp:NATURAL", "back"), temps.next.menu)
        val tempText = withEmojis.format(temps.reply!!)
        assertTrue(tempText, tempText.startsWith("*Heineken lata · Fardo com 12*\nGelada ou natural?"))
        assertTrue(tempText, tempText.contains("1️⃣ Gelada — R$ 69,90"))
        assertTrue(tempText, tempText.contains("2️⃣ Natural — R$ 64,90"))

        // Etapa 3: QUANTIDADE
        val qty = reply(temps.next, "1", c)
        assertEquals(OrderStep.QUANTITY, qty.next.step)
        assertEquals("p-hnk", qty.next.selectedProductId)
        assertEquals("v-hnk-fardo", qty.next.selectedVariantId)
        assertEquals(Temperature.COLD, qty.next.selectedTemperature)
        val qtyText = withEmojis.format(qty.reply!!)
        assertTrue(qtyText, qtyText.startsWith("*Heineken lata · Fardo com 12 · Gelada*\nR$ 69,90 cada"))
        assertTrue(qtyText, qtyText.contains("Quantos você quer? Responda com o número."))
        assertFalse(qtyText, qtyText.contains("restam"))

        // Fim: mesma CartLine no carrinho e campos selected* limpos
        val cart = reply(qty.next, "2", c)
        assertEquals(OrderStep.CART, cart.next.step)
        assertNull(cart.next.selectedProductId)
        assertNull(cart.next.selectedVariantId)
        assertNull(cart.next.selectedTemperature)
        val line = cart.next.cart.single()
        assertEquals(
            CartLine(
                productId = "p-hnk",
                variantId = "v-hnk-fardo",
                temperature = Temperature.COLD,
                quantity = 2,
                unitPriceCents = 6990L,
                productName = "Heineken lata",
                variantLabel = "Fardo com 12",
                isAlcoholic = true,
            ),
            line,
        )
        assertEquals(13_980L, cart.next.subtotalCents)
    }

    // ---------- 2. Vodka (1 embalagem, 1 temperatura -> pula direto para QUANTIDADE) ----------

    @Test
    fun `vodka with single variant and single natural price skips variant and temperature without cold-out-of-stock notice`() {
        val c = ctx()
        val cats = reply(mainMenuState(), "1", c)
        val prods = reply(cats.next, "2", c) // Destilados
        assertEquals(OrderStep.PRODUCT, prods.next.step)
        assertTrue(withEmojis.format(prods.reply!!).contains("1️⃣ Vodka Absolut — R$ 89,90"))

        val qty = reply(prods.next, "1", c)
        assertEquals(OrderStep.QUANTITY, qty.next.step)
        val ask = qty.reply as OrderReply.AskQuantity
        assertEquals("Vodka Absolut · 1 L · Natural", ask.itemLabel)
        assertEquals(8990L, ask.unitPriceCents)
        assertFalse("gelada nunca foi cadastrada: não deve avisar falta de gelada", ask.onlyNaturalNotice)
        val qtyText = withEmojis.format(ask)
        assertTrue(qtyText, qtyText.startsWith("*Vodka Absolut · 1 L · Natural*\nR$ 89,90 cada"))
        assertFalse(qtyText, qtyText.contains("Agora só temos"))

        val cart = reply(qty.next, "1", c)
        assertEquals(OrderStep.CART, cart.next.step)
        assertEquals(Temperature.NATURAL, cart.next.cart.single().temperature)
    }

    // ---------- 3. Gelo (sem temperatura: Temperature.NONE) ----------

    @Test
    fun `ice without temperature skips variant and temperature and records Temperature NONE`() {
        val c = ctx()
        val cats = reply(mainMenuState(), "1", c)
        val prods = reply(cats.next, "3", c) // Gelo e Carvão
        assertEquals(OrderStep.PRODUCT, prods.next.step)
        assertTrue(withEmojis.format(prods.reply!!).contains("1️⃣ Gelo filtrado — R$ 22,00"))

        val qty = reply(prods.next, "1", c)
        assertEquals(OrderStep.QUANTITY, qty.next.step)
        val ask = qty.reply as OrderReply.AskQuantity
        assertEquals("Gelo filtrado · 5 kg", ask.itemLabel)
        assertEquals(2200L, ask.unitPriceCents)
        assertFalse(ask.onlyNaturalNotice)

        val cart = reply(qty.next, "3", c)
        assertEquals(OrderStep.CART, cart.next.step)
        assertEquals(Temperature.NONE, cart.next.cart.single().temperature)
        assertEquals(3, cart.next.cart.single().quantity)
        assertEquals(6600L, cart.next.subtotalCents)
    }

    // ---------- 4. Gelada cadastrada mas em falta -> pula TEMPERATURA e avisa na QUANTIDADE ----------

    @Test
    fun `cold registered but out of stock skips temperature and warns only natural in quantity prompt`() {
        val coldOutCatalog = stagedCatalog(
            variants = listOf(
                vHnkUn,
                vHnkFardo.copy(coldInStock = false, stockCount = 6),
                vBrahmaUn,
                vVodka1L,
                vGelo5kg,
            ),
        )
        val c = ctx(catalog = coldOutCatalog)
        val cats = reply(mainMenuState(), "1", c)
        val prods = reply(cats.next, "1", c)
        val variants = reply(prods.next, "1", c)
        assertEquals(OrderStep.VARIANT, variants.next.step)
        // Fardo agora só tem 1 preço vendável (natural R$ 64,90): mostra preço exato, sem "a partir de"
        val varText = withEmojis.format(variants.reply!!)
        assertTrue(varText, varText.contains("2️⃣ Fardo com 12 — R$ 64,90"))
        assertFalse(varText, varText.contains("2️⃣ Fardo com 12 — a partir de"))

        val qty = reply(variants.next, "2", c)
        assertEquals(OrderStep.QUANTITY, qty.next.step)
        assertEquals(Temperature.NATURAL, qty.next.selectedTemperature)
        val ask = qty.reply as OrderReply.AskQuantity
        assertTrue(ask.onlyNaturalNotice)
        assertEquals(6, ask.remainingStock)
        val qtyText = withEmojis.format(ask)
        assertTrue(qtyText, qtyText.contains("Agora só temos *natural* — R$ 64,90 cada. (restam 6)"))
        assertTrue(qtyText, qtyText.contains("Quantos você quer? Responda com o número."))
    }

    // ---------- 5 e 6. Quantidade acima do restante e desconto do que já está no carrinho (gelada + natural) ----------

    @Test
    fun `quantity above remaining stock warns and stays in step, discounting same-variant units already in cart`() {
        val limitedCatalog = stagedCatalog(
            variants = listOf(
                vHnkUn,
                vHnkFardo.copy(stockCount = 5),
                vBrahmaUn,
                vVodka1L,
                vGelo5kg,
            ),
        )
        val c = ctx(catalog = limitedCatalog)

        // Vai até QUANTIDADE de Heineken · Fardo com 12 · Gelada (restam 5)
        val cats = reply(mainMenuState(), "1", c)
        val prods = reply(cats.next, "1", c)
        val vars = reply(prods.next, "1", c)
        val temps = reply(vars.next, "2", c)
        val qtyCold = reply(temps.next, "1", c)
        assertEquals(OrderStep.QUANTITY, qtyCold.next.step)
        assertEquals(5, (qtyCold.reply as OrderReply.AskQuantity).remainingStock)
        assertTrue(withEmojis.format(qtyCold.reply!!).contains("R$ 69,90 cada (restam 5)"))

        // Pede 6 > 5: avisa "Só temos *5*. Quantas você quer?" e continua na etapa QUANTITY
        val tooMany1 = reply(qtyCold.next, "6", c)
        assertEquals(OrderStep.QUANTITY, tooMany1.next.step)
        assertEquals(OrderReply.QuantityAboveStock(5), tooMany1.reply)
        assertTrue(withEmojis.format(tooMany1.reply!!).startsWith("Só temos *5*. Quantas você quer?"))
        assertEquals(0, tooMany1.next.invalidCount)
        assertFalse(tooMany1.unrecognizedInput)

        // Pede 3: entra no carrinho (restam 2 na embalagem Fardo com 12)
        val inCart1 = reply(tooMany1.next, "3", c)
        assertEquals(OrderStep.CART, inCart1.next.step)
        assertEquals(3, inCart1.next.cart.single().quantity)

        // Volta a Cervejas (opção 4 no CART) -> Heineken -> Fardo com 12 -> Natural: precisa ver (restam 2)!
        val prods2 = reply(inCart1.next, "4", c)
        val vars2 = reply(prods2.next, "1", c)
        val temps2 = reply(vars2.next, "2", c)
        val qtyNatural = reply(temps2.next, "2", c)
        assertEquals(OrderStep.QUANTITY, qtyNatural.next.step)
        assertEquals(2, (qtyNatural.reply as OrderReply.AskQuantity).remainingStock)
        assertTrue(withEmojis.format(qtyNatural.reply!!).contains("R$ 64,90 cada (restam 2)"))

        // Tenta pedir 3 naturais (3 geladas + 3 naturais = 6 > 5): recusa com *2*
        val tooManyNatural = reply(qtyNatural.next, "3", c)
        assertEquals(OrderStep.QUANTITY, tooManyNatural.next.step)
        assertEquals(OrderReply.QuantityAboveStock(2), tooManyNatural.reply)
        assertTrue(withEmojis.format(tooManyNatural.reply!!).startsWith("Só temos *2*. Quantas você quer?"))

        // Pede 2 naturais: carrinho fica com 3x Gelada + 2x Natural (total 5 da embalagem)
        val inCart2 = reply(tooManyNatural.next, "2", c)
        assertEquals(OrderStep.CART, inCart2.next.step)
        assertEquals(2, inCart2.next.cart.size)
        assertEquals(5, inCart2.next.cart.filter { it.variantId == "v-hnk-fardo" }.sumOf { it.quantity })

        // Tentar adicionar mais do mesmo Fardo com 0 restante não deixa pedir quantidade e volta ao CART avisando
        val prods3 = reply(inCart2.next, "4", c)
        val vars3 = reply(prods3.next, "1", c)
        val temps3 = reply(vars3.next, "2", c)
        val zeroRemaining = reply(temps3.next, "1", c)
        assertEquals(OrderStep.CART, zeroRemaining.next.step)
        assertTrue(withEmojis.format(zeroRemaining.reply!!).contains("todas as unidades disponíveis"))

        // Editar quantidade da última linha (Natural, opção 2 no CART) desconta as 3 Geladas: restam 2
        val editQty = reply(zeroRemaining.next, "2", c)
        assertEquals(OrderStep.QUANTITY, editQty.next.step)
        assertEquals(2, (editQty.reply as OrderReply.AskQuantity).remainingStock)
        val editTooHigh = reply(editQty.next, "3", c)
        assertEquals(OrderStep.QUANTITY, editTooHigh.next.step)
        assertEquals(OrderReply.QuantityAboveStock(2), editTooHigh.reply)
        val editOk = reply(editTooHigh.next, "1", c)
        assertEquals(OrderStep.CART, editOk.next.step)
        assertEquals(1, editOk.next.cart.last().quantity)
    }

    // ---------- 7. OrderRejection.StockShortage na confirmação (N > 0 e N = 0) ----------

    @Test
    fun `stock shortage on confirmation with available greater than zero adjusts cart, shows summary and never saves unseen quantity`() {
        val c = ctx(
            catalog = stagedCatalog(
                variants = listOf(vHnkUn, vHnkFardo.copy(stockCount = 2), vBrahmaUn, vVodka1L, vGelo5kg),
            ),
        )
        val fardoCold = toCartLine(c.catalog.offer("p-hnk", "v-hnk-fardo", Temperature.COLD)!!, quantity = 5)
        val gelo = toCartLine(c.catalog.offer("p-gelo", "v-gelo-5kg", Temperature.NONE)!!, quantity = 1)
        val initialTotal = 5 * 6990L + 2200L + 500L
        val inReview = OrderConversationState(
            step = OrderStep.REVIEW,
            orderKey = "key-before-shortage",
            cart = listOf(fardoCold, gelo),
            neighborhoodId = AdegaTestFixture.nbCentro.id,
            address = "Rua das Flores, 120",
            paymentMethod = PaymentMethod.PIX,
            reviewedTotalCents = initialTotal,
        )

        val firstPlace = machine.handle(inReview, OrderInput("1"), c) as OrderDecision.PlaceOrder
        val shortage = CreateOrderResult.Rejected(
            OrderRejection.StockShortage(
                productId = "p-hnk",
                variantId = "v-hnk-fardo",
                requested = 5,
                available = 2,
            ),
        )
        val after = machine.afterOrder(firstPlace.state, firstPlace.draft, shortage, c)

        assertEquals(OrderStep.REVIEW, after.next.step)
        assertFalse(after.isConfirmation)
        assertNull(after.orderId)
        assertNotEquals("key-before-shortage", after.next.orderKey)
        assertEquals(2, after.next.cart[0].quantity)
        assertEquals(1, after.next.cart[1].quantity)
        val expectedNewTotal = 2 * 6990L + 2200L + 500L
        assertEquals(expectedNewTotal, after.next.reviewedTotalCents)

        val confirmReply = after.reply as OrderReply.StockShortageConfirm
        assertEquals(2, confirmReply.available)
        assertEquals(expectedNewTotal, confirmReply.review.totalCents)
        val text = withEmojis.format(confirmReply)
        assertTrue(text, text.startsWith("Enquanto você confirmava, outro cliente levou algumas. Agora só tem *2*."))
        assertTrue(text, text.contains("• 2x Heineken lata Fardo com 12 · gelada — R$ 139,80"))
        assertTrue(text, text.contains("1️⃣ *Confirmar pedido*"))
        assertTrue(text, text.contains("2️⃣ *Alterar itens*"))

        // Próximo "1" envia PlaceOrder com exatamente as 2 unidades e o total que o cliente acabou de ver.
        val secondPlace = machine.handle(after.next, OrderInput("1"), c) as OrderDecision.PlaceOrder
        assertEquals(after.next.orderKey, secondPlace.draft.orderKey)
        assertEquals(expectedNewTotal, secondPlace.draft.expectedTotalCents)
        assertEquals(2, secondPlace.draft.items[0].quantity)
    }

    @Test
    fun `stock shortage splits across cold and natural lines of same variant when available is positive`() {
        val c = ctx(
            catalog = stagedCatalog(
                variants = listOf(vHnkUn, vHnkFardo.copy(stockCount = 2), vBrahmaUn, vVodka1L, vGelo5kg),
            ),
        )
        val cold3 = toCartLine(c.catalog.offer("p-hnk", "v-hnk-fardo", Temperature.COLD)!!, quantity = 3)
        val natural2 = toCartLine(c.catalog.offer("p-hnk", "v-hnk-fardo", Temperature.NATURAL)!!, quantity = 2)
        val inReview = OrderConversationState(
            step = OrderStep.REVIEW,
            orderKey = "key-split",
            cart = listOf(cold3, natural2),
            neighborhoodId = AdegaTestFixture.nbCentro.id,
            address = "Rua das Flores, 120",
            paymentMethod = PaymentMethod.PIX,
            reviewedTotalCents = 3 * 6990L + 2 * 6490L + 500L,
        )

        val place = machine.handle(inReview, OrderInput("1"), c) as OrderDecision.PlaceOrder
        val after = machine.afterOrder(
            place.state,
            place.draft,
            CreateOrderResult.Rejected(
                OrderRejection.StockShortage(
                    productId = "p-hnk",
                    variantId = "v-hnk-fardo",
                    requested = 5,
                    available = 2,
                ),
            ),
            c,
        )

        assertEquals(OrderStep.REVIEW, after.next.step)
        assertEquals(1, after.next.cart.size)
        assertEquals(Temperature.COLD, after.next.cart.single().temperature)
        assertEquals(2, after.next.cart.single().quantity)
        assertEquals(2 * 6990L + 500L, after.next.reviewedTotalCents)
    }

    @Test
    fun `stock shortage with available zero removes variant via unavailable item flow`() {
        val c = ctx()
        val fardoCold = toCartLine(c.catalog.offer("p-hnk", "v-hnk-fardo", Temperature.COLD)!!, quantity = 2)
        val fardoNatural = toCartLine(c.catalog.offer("p-hnk", "v-hnk-fardo", Temperature.NATURAL)!!, quantity = 1)
        val gelo = toCartLine(c.catalog.offer("p-gelo", "v-gelo-5kg", Temperature.NONE)!!, quantity = 1)

        // Com outro item no carrinho -> volta ao CART (OUT_OF_STOCK_CONFIRM) removendo gelada + natural da embalagem
        val mixedReview = OrderConversationState(
            step = OrderStep.REVIEW,
            orderKey = "key-zero-mixed",
            cart = listOf(fardoCold, fardoNatural, gelo),
            neighborhoodId = AdegaTestFixture.nbCentro.id,
            address = "Rua das Flores, 120",
            paymentMethod = PaymentMethod.PIX,
            reviewedTotalCents = 2 * 6990L + 6490L + 2200L + 500L,
        )
        val placeMixed = machine.handle(mixedReview, OrderInput("1"), c) as OrderDecision.PlaceOrder
        val afterMixed = machine.afterOrder(
            placeMixed.state,
            placeMixed.draft,
            CreateOrderResult.Rejected(
                OrderRejection.StockShortage(
                    productId = "p-hnk",
                    variantId = "v-hnk-fardo",
                    requested = 3,
                    available = 0,
                ),
            ),
            c,
        )
        assertEquals(OrderStep.CART, afterMixed.next.step)
        assertFalse(afterMixed.isConfirmation)
        assertEquals(listOf("p-gelo"), afterMixed.next.cart.map { it.productId })
        val summary = afterMixed.reply as OrderReply.CartSummary
        assertEquals(CartVariant.OUT_OF_STOCK_CONFIRM, summary.variant)
        assertEquals(2, summary.removedItems.size)

        // Único item no carrinho -> esvazia e vai para CATEGORY (CartEmptied)
        val singleReview = mixedReview.copy(
            orderKey = "key-zero-single",
            cart = listOf(fardoCold),
            reviewedTotalCents = 2 * 6990L + 500L,
        )
        val placeSingle = machine.handle(singleReview, OrderInput("1"), c) as OrderDecision.PlaceOrder
        val afterSingle = machine.afterOrder(
            placeSingle.state,
            placeSingle.draft,
            CreateOrderResult.Rejected(
                OrderRejection.StockShortage(
                    productId = "p-hnk",
                    variantId = "v-hnk-fardo",
                    requested = 2,
                    available = 0,
                ),
            ),
            c,
        )
        assertEquals(OrderStep.CATEGORY, afterSingle.next.step)
        assertTrue(afterSingle.next.cart.isEmpty())
        assertTrue(afterSingle.reply is OrderReply.CartEmptied)
    }

    // ---------- 8 e 9. Menu antigo salvo (`offer:...`) decodificado do codec ----------

    @Test
    fun `legacy saved offer menu in PRODUCT respects exact typed offer and proceeds directly to QUANTITY`() {
        val c = ctx()
        val legacyJson = """
            {
              "version": 1,
              "step": "PRODUCT",
              "orderKey": "legacy-menu-1",
              "categoryId": "cat-cerv",
              "menu": [
                "offer:p-hnk|v-hnk-un|COLD",
                "offer:p-hnk|v-hnk-fardo|NATURAL",
                "offer:p-brh|v-brh-un|COLD"
              ],
              "page": 0,
              "cart": []
            }
        """.trimIndent()
        val decoded = OrderStateCodec.decode(legacyJson) { "fallback" }
        assertEquals(OrderStep.PRODUCT, decoded.step)
        assertEquals("legacy-menu-1", decoded.orderKey)

        // Digitar "2" escolhe exatamente `Heineken lata · Fardo com 12 · Natural` sem passar por VARIANT nem TEMPERATURE
        val qty = reply(decoded, "2", c)
        assertEquals(OrderStep.QUANTITY, qty.next.step)
        assertEquals("p-hnk", qty.next.selectedProductId)
        assertEquals("v-hnk-fardo", qty.next.selectedVariantId)
        assertEquals(Temperature.NATURAL, qty.next.selectedTemperature)
        val ask = qty.reply as OrderReply.AskQuantity
        assertEquals(6490L, ask.unitPriceCents)

        val cart = reply(qty.next, "2", c)
        assertEquals(OrderStep.CART, cart.next.step)
        val line = cart.next.cart.single()
        assertEquals("v-hnk-fardo", line.variantId)
        assertEquals(Temperature.NATURAL, line.temperature)
        assertEquals(2, line.quantity)
        assertEquals(12_980L, cart.next.subtotalCents)
    }

    // ---------- Navegação voltar e 0 ----------

    @Test
    fun `voltar steps back one stage and zero returns to main menu clearing staged selection`() {
        val c = ctx()
        val cats = reply(mainMenuState(), "1", c)
        val prods = reply(cats.next, "1", c)
        val vars = reply(prods.next, "1", c)
        val temps = reply(vars.next, "2", c)
        val qty = reply(temps.next, "1", c)

        // QUANTITY -> TEMPERATURE -> VARIANT -> PRODUCT -> CATEGORY
        val backToTemp = reply(qty.next, "voltar", c)
        assertEquals(OrderStep.TEMPERATURE, backToTemp.next.step)
        assertNull(backToTemp.next.selectedTemperature)

        val backToVar = reply(backToTemp.next, "voltar", c)
        assertEquals(OrderStep.VARIANT, backToVar.next.step)
        assertNull(backToVar.next.selectedVariantId)

        val backToProd = reply(backToVar.next, "voltar", c)
        assertEquals(OrderStep.PRODUCT, backToProd.next.step)
        assertNull(backToProd.next.selectedProductId)

        val backToCat = reply(backToProd.next, "voltar", c)
        assertEquals(OrderStep.CATEGORY, backToCat.next.step)

        // "0" em qualquer etapa nova volta ao menu principal sem manter selected*
        for (state in listOf(vars.next, temps.next, qty.next)) {
            val reset = reply(state, "0", c)
            assertEquals(OrderStep.MAIN_MENU, reset.next.step)
            assertNull(reset.next.selectedProductId)
            assertNull(reset.next.selectedVariantId)
            assertNull(reset.next.selectedTemperature)
        }
    }

    // ---------- 10. Texto sem emoji (modo prefix / plain) ----------

    @Test
    fun `plain no-emoji mode formats all staged and stock replies without decorative emojis`() {
        val review = OrderReply.Review(
            cart = listOf(toCartLine(stagedCatalog().offer("p-hnk", "v-hnk-fardo", Temperature.COLD)!!, quantity = 2)),
            neighborhood = "Centro",
            deliveryFeeCents = 500L,
            addressDisplay = "Rua das Flores, 120 — Centro",
            paymentMethod = PaymentMethod.PIX,
            eta = "30 a 45 min",
        )
        val replies = listOf(
            OrderReply.ChooseProduct("Cervejas", listOf(OfferLine("Heineken lata", 590L, fromPrice = true)), hasBack = true),
            OrderReply.ChooseVariant("Heineken lata", listOf(OfferLine("Unidade", 590L, fromPrice = true), OfferLine("Fardo com 12", 6490L)), hasBack = true),
            OrderReply.ChooseTemperature("Heineken lata", "Fardo com 12", listOf(TemperatureOption(Temperature.COLD, 6990L), TemperatureOption(Temperature.NATURAL, 6490L)), hasBack = true, backToVariants = true),
            OrderReply.AskQuantity("Heineken lata · Fardo com 12 · Gelada", unitPriceCents = 6990L, remainingStock = 4),
            OrderReply.AskQuantity("Heineken lata · Fardo com 12 · Natural", unitPriceCents = 6490L, remainingStock = 2, onlyNaturalNotice = true),
            OrderReply.QuantityAboveStock(2),
            OrderReply.StockShortageConfirm(2, review),
            OrderReply.OrderStatusReply(
                orderNumber = 14,
                status = OrderStatus.ACCEPTED,
                paymentMethod = PaymentMethod.PIX,
                totalCents = 14_480L,
                eta = "30 a 45 min",
                resumeHint = true,
                menuHint = false,
            ),
        )
        val decorativeEmojis = listOf("🍻", "🛒", "⚠️", "📋", "✅", "📦", "📍", "💳", "💵", "🔄", "🕒", "💸", "👋", "⬅️")
        for (item in replies) {
            val formatted = plain.format(item)
            for (emoji in decorativeEmojis) {
                assertFalse("Emoji decorativo $emoji vazou em modo sem emoji: $formatted", formatted.contains(emoji))
            }
        }
        assertTrue(plain.format(replies[0]).contains("1️⃣ Heineken lata — a partir de R$ 5,90"))
        assertTrue(plain.format(replies[1]).contains("1️⃣ Unidade — a partir de R$ 5,90"))
        assertTrue(plain.format(replies[2]).contains("1️⃣ Gelada — R$ 69,90"))
        assertTrue(plain.format(replies[3]).contains("R$ 69,90 cada (restam 4)"))
        assertTrue(plain.format(replies[4]).contains("Agora só temos *natural* — R$ 64,90 cada. (restam 2)"))
        assertTrue(plain.format(replies[5]).startsWith("Só temos *2*. Quantas você quer?"))
        assertTrue(plain.format(replies[6]).startsWith("Enquanto você confirmava, outro cliente levou algumas. Agora só tem *2*."))
        assertTrue(plain.format(replies[7]).endsWith("Seu carrinho continua salvo."))
        assertFalse(plain.format(replies[7]).contains("*0*"))
    }
}
