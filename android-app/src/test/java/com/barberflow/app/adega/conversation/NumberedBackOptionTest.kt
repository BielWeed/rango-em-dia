package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.Temperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Opção numerada "Voltar" nas listas de produto, embalagem e temperatura:
 * token `"back"` no fim do menu (após `"more"`/`"prev"`), rótulo próprio por passo,
 * comportamento idêntico a `isBackCommand` (mantendo `"voltar"` e `0️⃣ Menu principal`),
 * e compatibilidade com estados antigos sem `"back"`.
 */
class NumberedBackOptionTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "back-${++keyCounter}" }
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    private val catCervejas = Category("cat-cerv", "Cervejas", sortOrder = 1)
    private val catRefris = Category("cat-refri", "Refrigerantes", sortOrder = 2)

    private val pHeineken = Product("p-hnk", catCervejas.id, "Heineken", isAlcoholic = true, sortOrder = 1)
    private val pBrahma = Product("p-brh", catCervejas.id, "Brahma", isAlcoholic = true, sortOrder = 2)
    private val pGuarana = Product("p-gua", catRefris.id, "Guaraná", isAlcoholic = false, sortOrder = 1)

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
    private val vBrahmaLata = ProductVariant(
        id = "v-brh-lata",
        productId = pBrahma.id,
        label = "Lata 350 ml",
        naturalPriceCents = 450L,
        coldPriceCents = 490L,
        sortOrder = 1,
    )
    private val vGuarana2L = ProductVariant(
        id = "v-gua-2l",
        productId = pGuarana.id,
        label = "2 L",
        naturalPriceCents = 890L,
        coldPriceCents = 990L,
        sortOrder = 1,
    )

    private fun baseCatalog(
        products: List<Product> = listOf(pHeineken, pBrahma, pGuarana),
        variants: List<ProductVariant> = listOf(vHnkUn, vHnkFardo, vBrahmaLata, vGuarana2L),
    ) = CatalogSnapshot(
        categories = listOf(catCervejas, catRefris),
        products = products,
        variants = variants,
    )

    private fun ctx(catalog: CatalogSnapshot = baseCatalog()) =
        AdegaTestFixture.context(catalog = catalog)

    private fun mainMenu() = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "back-0")

    private fun send(
        state: OrderConversationState,
        text: String,
        context: OrderTurnContext = ctx(),
    ): OrderDecision.Reply = machine.handle(state, OrderInput(text), context) as OrderDecision.Reply

    @Test
    fun `product list shows numbered back option, choosing it matches voltar, and zero stays in footer`() {
        val c = ctx()
        val cats = send(mainMenu(), "1", c)
        val prods = send(cats.next, "1", c)

        assertEquals(OrderStep.PRODUCT, prods.next.step)
        assertEquals(listOf("prod:p-hnk", "prod:p-brh", "back"), prods.next.menu)

        val emojiText = withEmojis.format(prods.reply!!)
        assertTrue(emojiText, emojiText.contains("1️⃣ Heineken — a partir de R$ 5,90"))
        assertTrue(emojiText, emojiText.contains("2️⃣ Brahma — a partir de R$ 4,50"))
        assertTrue(emojiText, emojiText.contains("\n\n3️⃣ ⬅️ Voltar às categorias\n\n"))
        assertTrue(emojiText, emojiText.endsWith("0️⃣ Menu principal"))

        val plainText = plain.format(prods.reply!!)
        assertTrue(plainText, plainText.contains("\n\n3️⃣ Voltar às categorias\n\n"))
        assertFalse(plainText, plainText.contains("⬅️"))
        assertTrue(plainText, plainText.endsWith("0️⃣ Menu principal"))

        val backByNumber = send(prods.next, "3", c)
        val backByWord = send(prods.next, "voltar", c)
        assertEquals(OrderStep.CATEGORY, backByNumber.next.step)
        assertNull(backByNumber.next.categoryId)
        assertEquals(backByWord, backByNumber)
    }

    @Test
    fun `product list with pagination places back after ver mais and anteriores and chooses it by number`() {
        val twentyProducts = (1..20).map { i ->
            Product("p-$i", catCervejas.id, "Cerveja %02d".format(java.util.Locale.ROOT, i), sortOrder = i)
        }
        val twentyVariants = twentyProducts.map { p ->
            ProductVariant("v-${p.id}", p.id, "Lata", naturalPriceCents = 500L, coldPriceCents = null, sortOrder = 1)
        }
        val c = ctx(baseCatalog(products = twentyProducts + pGuarana, variants = twentyVariants + vGuarana2L))

        val cats = send(mainMenu(), "1", c)
        val page0 = send(cats.next, "1", c)
        assertEquals(OrderStep.PRODUCT, page0.next.step)
        assertEquals(11, page0.next.menu.size)
        assertEquals("more", page0.next.menu[9])
        assertEquals("back", page0.next.menu[10])
        val page0Text = withEmojis.format(page0.reply!!)
        assertTrue(page0Text, page0Text.contains("🔟 Ver mais\n*11.* ⬅️ Voltar às categorias"))
        assertTrue(page0Text, page0Text.endsWith("0️⃣ Menu principal"))
        assertEquals(OrderStep.CATEGORY, send(page0.next, "11", c).next.step)

        val page1 = send(page0.next, "10", c)
        assertEquals(OrderStep.PRODUCT, page1.next.step)
        assertEquals(1, page1.next.page)
        assertEquals(11, page1.next.menu.size)
        assertEquals("more", page1.next.menu[8])
        assertEquals("prev", page1.next.menu[9])
        assertEquals("back", page1.next.menu[10])
        val page1Text = withEmojis.format(page1.reply!!)
        assertTrue(page1Text, page1Text.contains("9️⃣ Ver mais\n🔟 Anteriores\n*11.* ⬅️ Voltar às categorias"))
        assertEquals(OrderStep.CATEGORY, send(page1.next, "11", c).next.step)

        val page2 = send(page1.next, "9", c)
        assertEquals(OrderStep.PRODUCT, page2.next.step)
        assertEquals(2, page2.next.page)
        assertEquals(5, page2.next.menu.size)
        assertEquals("prev", page2.next.menu[3])
        assertEquals("back", page2.next.menu[4])
        val page2Text = withEmojis.format(page2.reply!!)
        assertTrue(page2Text, page2Text.contains("4️⃣ Anteriores\n5️⃣ ⬅️ Voltar às categorias"))
        assertEquals(OrderStep.CATEGORY, send(page2.next, "5", c).next.step)
    }

    @Test
    fun `variant list shows numbered back option with and without pagination and returns to products`() {
        val c = ctx()
        val cats = send(mainMenu(), "1", c)
        val prods = send(cats.next, "1", c)
        val vars = send(prods.next, "1", c)

        assertEquals(OrderStep.VARIANT, vars.next.step)
        assertEquals(listOf("var:v-hnk-un", "var:v-hnk-fardo", "back"), vars.next.menu)

        val emojiText = withEmojis.format(vars.reply!!)
        assertTrue(emojiText, emojiText.contains("\n\n3️⃣ ⬅️ Voltar aos produtos\n\n"))
        assertTrue(emojiText, emojiText.endsWith("0️⃣ Menu principal"))

        val plainText = plain.format(vars.reply!!)
        assertTrue(plainText, plainText.contains("\n\n3️⃣ Voltar aos produtos\n\n"))
        assertFalse(plainText, plainText.contains("⬅️"))

        val backByNumber = send(vars.next, "3", c)
        val backByWord = send(vars.next, "voltar", c)
        assertEquals(OrderStep.PRODUCT, backByNumber.next.step)
        assertEquals(catCervejas.id, backByNumber.next.categoryId)
        assertNull(backByNumber.next.selectedProductId)
        assertEquals(backByWord, backByNumber)

        // Embalagens paginadas (11 opções -> pág. 0 tem Ver mais + 11 Voltar; pág. 1 tem Anteriores + 4 Voltar)
        val elevenVariants = (1..11).map { i ->
            ProductVariant(
                id = "v-hnk-$i",
                productId = pHeineken.id,
                label = "Pack %02d".format(java.util.Locale.ROOT, i),
                naturalPriceCents = 500L * i,
                coldPriceCents = null,
                sortOrder = i,
            )
        }
        val paginatedCtx = ctx(baseCatalog(variants = elevenVariants + listOf(vBrahmaLata, vGuarana2L)))
        val pCats = send(mainMenu(), "1", paginatedCtx)
        val pProds = send(pCats.next, "1", paginatedCtx)
        val vPage0 = send(pProds.next, "1", paginatedCtx)
        assertEquals(OrderStep.VARIANT, vPage0.next.step)
        assertEquals("more", vPage0.next.menu[9])
        assertEquals("back", vPage0.next.menu[10])
        assertTrue(withEmojis.format(vPage0.reply!!).contains("🔟 Ver mais\n*11.* ⬅️ Voltar aos produtos"))
        assertEquals(OrderStep.PRODUCT, send(vPage0.next, "11", paginatedCtx).next.step)

        val vPage1 = send(vPage0.next, "10", paginatedCtx)
        assertEquals(OrderStep.VARIANT, vPage1.next.step)
        assertEquals(listOf("var:v-hnk-10", "var:v-hnk-11", "prev", "back"), vPage1.next.menu)
        assertTrue(withEmojis.format(vPage1.reply!!).contains("3️⃣ Anteriores\n4️⃣ ⬅️ Voltar aos produtos"))
        assertEquals(OrderStep.PRODUCT, send(vPage1.next, "4", paginatedCtx).next.step)
    }

    @Test
    fun `temperature list shows back to variants when product has multiple variants and back to products when it has one`() {
        val c = ctx()
        val cats = send(mainMenu(), "1", c)
        val prods = send(cats.next, "1", c)

        // 1) Produto com 2 embalagens à venda (Heineken) -> "⬅️ Voltar às embalagens" -> VARIANT
        val vars = send(prods.next, "1", c)
        val tempsMulti = send(vars.next, "2", c)
        assertEquals(OrderStep.TEMPERATURE, tempsMulti.next.step)
        assertEquals(listOf("temp:COLD", "temp:NATURAL", "back"), tempsMulti.next.menu)

        val multiEmoji = withEmojis.format(tempsMulti.reply!!)
        assertTrue(multiEmoji, multiEmoji.contains("\n\n3️⃣ ⬅️ Voltar às embalagens\n\n"))
        assertTrue(multiEmoji, multiEmoji.endsWith("0️⃣ Menu principal"))
        val multiPlain = plain.format(tempsMulti.reply!!)
        assertTrue(multiPlain, multiPlain.contains("\n\n3️⃣ Voltar às embalagens\n\n"))
        assertFalse(multiPlain, multiPlain.contains("⬅️"))

        val multiBackByNumber = send(tempsMulti.next, "3", c)
        val multiBackByWord = send(tempsMulti.next, "voltar", c)
        assertEquals(OrderStep.VARIANT, multiBackByNumber.next.step)
        assertEquals(pHeineken.id, multiBackByNumber.next.selectedProductId)
        assertNull(multiBackByNumber.next.selectedVariantId)
        assertEquals(multiBackByWord, multiBackByNumber)

        // 2) Produto com 1 embalagem à venda (Brahma) -> "⬅️ Voltar aos produtos" -> PRODUCT
        val tempsSingle = send(prods.next, "2", c)
        assertEquals(OrderStep.TEMPERATURE, tempsSingle.next.step)
        assertEquals(listOf("temp:COLD", "temp:NATURAL", "back"), tempsSingle.next.menu)

        val singleEmoji = withEmojis.format(tempsSingle.reply!!)
        assertTrue(singleEmoji, singleEmoji.contains("\n\n3️⃣ ⬅️ Voltar aos produtos\n\n"))
        assertTrue(singleEmoji, singleEmoji.endsWith("0️⃣ Menu principal"))
        val singlePlain = plain.format(tempsSingle.reply!!)
        assertTrue(singlePlain, singlePlain.contains("\n\n3️⃣ Voltar aos produtos\n\n"))
        assertFalse(singlePlain, singlePlain.contains("⬅️"))

        val singleBackByNumber = send(tempsSingle.next, "3", c)
        val singleBackByWord = send(tempsSingle.next, "voltar", c)
        assertEquals(OrderStep.PRODUCT, singleBackByNumber.next.step)
        assertEquals(catCervejas.id, singleBackByNumber.next.categoryId)
        assertNull(singleBackByNumber.next.selectedProductId)
        assertEquals(singleBackByWord, singleBackByNumber)

        // 3) Se a 2ª embalagem esgota antes do cliente apertar "3", volta para PRODUCT igual a "voltar"
        val onlyOneVariantLeft = ctx(baseCatalog(variants = listOf(vHnkFardo, vBrahmaLata, vGuarana2L)))
        val dynamicBackByNumber = send(tempsMulti.next, "3", onlyOneVariantLeft)
        val dynamicBackByWord = send(tempsMulti.next, "voltar", onlyOneVariantLeft)
        assertEquals(OrderStep.PRODUCT, dynamicBackByNumber.next.step)
        assertEquals(dynamicBackByWord, dynamicBackByNumber)
    }

    @Test
    fun `invalid input keeps numbered back option without marking menu stale`() {
        val c = ctx()
        val cats = send(mainMenu(), "1", c)
        val prods = send(cats.next, "1", c)
        val vars = send(prods.next, "1", c)
        val temps = send(vars.next, "2", c)

        // Item novo adicionado depois não deve refazer nenhuma lista que tem "back"
        val extraProd = Product("p-extra", catCervejas.id, "Amstel", isAlcoholic = true, sortOrder = 0)
        val extraVar = ProductVariant("v-extra", extraProd.id, "Lata", naturalPriceCents = 400L, coldPriceCents = null)
        val extraHnkVar = ProductVariant("v-hnk-caixa", pHeineken.id, "Caixa", naturalPriceCents = 9990L, coldPriceCents = null, sortOrder = 0)
        val cWithNew = ctx(
            baseCatalog(
                products = listOf(pHeineken, pBrahma, pGuarana, extraProd),
                variants = listOf(vHnkUn, vHnkFardo, vBrahmaLata, vGuarana2L, extraVar, extraHnkVar),
            ),
        )

        val prodInvalid = send(prods.next, "abc", cWithNew)
        assertEquals(prods.next.menu, prodInvalid.next.menu)
        assertFalse(prodInvalid.menuRebuilt)
        val prodRepeated = withEmojis.format(prodInvalid.reply!!)
        assertTrue(prodRepeated, prodRepeated.contains("3️⃣ ⬅️ Voltar às categorias"))
        assertFalse(prodRepeated, prodRepeated.contains("Amstel"))

        val varInvalid = send(vars.next, "abc", cWithNew)
        assertEquals(vars.next.menu, varInvalid.next.menu)
        assertFalse(varInvalid.menuRebuilt)
        val varRepeated = withEmojis.format(varInvalid.reply!!)
        assertTrue(varRepeated, varRepeated.contains("3️⃣ ⬅️ Voltar aos produtos"))
        assertFalse(varRepeated, varRepeated.contains("Caixa"))

        val tempInvalid = send(temps.next, "abc", cWithNew)
        assertEquals(temps.next.menu, tempInvalid.next.menu)
        assertFalse(tempInvalid.menuRebuilt)
        val tempRepeated = withEmojis.format(tempInvalid.reply!!)
        assertTrue(tempRepeated, tempRepeated.contains("3️⃣ ⬅️ Voltar às embalagens"))
    }

    @Test
    fun `legacy saved states without back token keep working across product, variant and temperature`() {
        val c = ctx()

        val legacyProduct = OrderStateCodec.decode(
            """
            {
              "version": 1,
              "step": "PRODUCT",
              "orderKey": "leg-prod",
              "categoryId": "cat-cerv",
              "menu": ["prod:p-hnk", "prod:p-brh"],
              "page": 0,
              "cart": []
            }
            """.trimIndent(),
        ) { "fallback" }
        assertEquals(OrderStep.PRODUCT, legacyProduct.step)
        assertEquals(OrderStep.VARIANT, send(legacyProduct, "1", c).next.step)
        val legacyProdInvalid = send(legacyProduct, "3", c)
        assertEquals(OrderStep.PRODUCT, legacyProdInvalid.next.step)
        assertEquals(listOf("prod:p-hnk", "prod:p-brh"), legacyProdInvalid.next.menu)
        assertFalse(withEmojis.format(legacyProdInvalid.reply!!).contains("Voltar"))
        assertEquals(OrderStep.CATEGORY, send(legacyProduct, "voltar", c).next.step)

        val legacyVariant = OrderStateCodec.decode(
            """
            {
              "version": 1,
              "step": "VARIANT",
              "orderKey": "leg-var",
              "categoryId": "cat-cerv",
              "selectedProductId": "p-hnk",
              "menu": ["var:v-hnk-un", "var:v-hnk-fardo"],
              "page": 0,
              "cart": []
            }
            """.trimIndent(),
        ) { "fallback" }
        assertEquals(OrderStep.TEMPERATURE, send(legacyVariant, "2", c).next.step)
        val legacyVarInvalid = send(legacyVariant, "3", c)
        assertEquals(OrderStep.VARIANT, legacyVarInvalid.next.step)
        assertEquals(listOf("var:v-hnk-un", "var:v-hnk-fardo"), legacyVarInvalid.next.menu)
        assertFalse(withEmojis.format(legacyVarInvalid.reply!!).contains("Voltar"))
        assertEquals(OrderStep.PRODUCT, send(legacyVariant, "voltar", c).next.step)

        val legacyTemperature = OrderStateCodec.decode(
            """
            {
              "version": 1,
              "step": "TEMPERATURE",
              "orderKey": "leg-temp",
              "categoryId": "cat-cerv",
              "selectedProductId": "p-hnk",
              "selectedVariantId": "v-hnk-fardo",
              "menu": ["temp:COLD", "temp:NATURAL"],
              "page": 0,
              "cart": []
            }
            """.trimIndent(),
        ) { "fallback" }
        assertEquals(OrderStep.QUANTITY, send(legacyTemperature, "1", c).next.step)
        assertEquals(Temperature.COLD, send(legacyTemperature, "1", c).next.selectedTemperature)
        val legacyTempInvalid = send(legacyTemperature, "3", c)
        assertEquals(OrderStep.TEMPERATURE, legacyTempInvalid.next.step)
        assertEquals(listOf("temp:COLD", "temp:NATURAL"), legacyTempInvalid.next.menu)
        assertFalse(withEmojis.format(legacyTempInvalid.reply!!).contains("Voltar"))
        assertEquals(OrderStep.VARIANT, send(legacyTemperature, "voltar", c).next.step)

        // Estado novo com "back" serializa e desserializa no codec atual sem mudança de versão.
        val newProductState = send(send(mainMenu(), "1", c).next, "1", c).next
        assertEquals(1, newProductState.version)
        val roundTripped = OrderStateCodec.decode(OrderStateCodec.encode(newProductState)) { "fallback" }
        assertEquals(newProductState, roundTripped)
        assertEquals(OrderStep.CATEGORY, send(roundTripped, "3", c).next.step)
    }
}
