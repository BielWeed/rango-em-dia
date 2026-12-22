package com.barberflow.app.adega.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StockDomainTest {
    private val catBeer = Category("cat-cerveja", "Cervejas", sortOrder = 1)
    private val catExtras = Category("cat-extra", "Gelo e carvão", sortOrder = 2)

    private val heineken = Product("p-hnk", catBeer.id, "Heineken", isAlcoholic = true)
    private val ice = Product("p-gelo", catExtras.id, "Gelo", isAlcoholic = false, temperatureApplies = false)

    private val fardo = ProductVariant(
        id = "v-fardo",
        productId = heineken.id,
        label = "350 ml (fardo c/ 12)",
        naturalPriceCents = 5990L,
        coldPriceCents = 6490L,
    )
    private val gelo5 = ProductVariant(
        id = "v-gelo5",
        productId = ice.id,
        label = "5 kg",
        naturalPriceCents = 1200L,
        coldPriceCents = null,
    )

    private val centro = Neighborhood("b-centro", "Centro", deliveryFeeCents = 700L)
    private val settings = StoreSettings(
        storeName = "Adega Central",
        isOpen = true,
        minOrderCents = 3000L,
        pixKey = "adega@exemplo.com",
    )
    private val openStatus = StoreStatus(
        open = true,
        closedReason = null,
        alcoholAllowed = true,
        nextOpeningAt = null,
    )
    private val adultCustomer = CustomerProfile(
        clientId = "cli-1",
        name = "Lucas Teste",
        phone = "+5511999990001",
        nameConfirmed = true,
        savedAddress = null,
        savedReference = null,
        savedNeighborhoodId = null,
        age18ConfirmedAt = 1_700_000_000_000L,
        lgpdNoticeShownAt = 1_700_000_000_000L,
        createdAt = 1_700_000_000_000L,
        lastOrderAt = null,
        anonymizedAt = null,
    )

    private fun snapshotWith(variants: List<ProductVariant>) = CatalogSnapshot(
        categories = listOf(catBeer, catExtras),
        products = listOf(heineken, ice),
        variants = variants,
    )

    private fun ruleInput(
        catalog: CatalogSnapshot,
        items: List<OrderDraftItem>,
        expectedTotalCents: Long,
    ) = OrderRuleInput(
        draft = OrderDraft(
            orderKey = "ord-stock",
            clientId = adultCustomer.clientId,
            conversationId = "wa:conv-1",
            items = items,
            customerBringsDeposit = null,
            neighborhoodId = centro.id,
            deliveryAddress = "Rua das Flores, 123",
            paymentMethod = PaymentMethod.PIX,
            expectedTotalCents = expectedTotalCents,
        ),
        catalog = catalog,
        settings = settings,
        storeStatus = openStatus,
        neighborhood = centro,
        customer = adultCustomer,
        isNewCustomer = false,
        openOrders = emptyList(),
        now = 1_800_000_000_000L,
    )

    @Test
    fun `sold out variant disappears from offer offers and visibleCategories`() {
        val soldOutFardo = fardo.copy(stockCount = 0, stockSetAt = 1_000L)
        val soldOutGelo = gelo5.copy(stockCount = 0, stockSetAt = 1_000L)
        assertTrue(soldOutFardo.isSoldOut)
        assertTrue(soldOutGelo.isSoldOut)

        val onlyFardoSoldOut = snapshotWith(listOf(soldOutFardo, gelo5))
        assertNull(onlyFardoSoldOut.offer(heineken.id, fardo.id, Temperature.COLD))
        assertNull(onlyFardoSoldOut.offer(heineken.id, fardo.id, Temperature.NATURAL))
        assertEquals(listOf(gelo5.id), onlyFardoSoldOut.offers().map { it.variant.id })
        assertTrue(onlyFardoSoldOut.offersInCategory(catBeer.id).isEmpty())
        assertEquals(listOf(catExtras), onlyFardoSoldOut.visibleCategories())

        val bothSoldOut = snapshotWith(listOf(soldOutFardo, soldOutGelo))
        assertNull(bothSoldOut.offer(ice.id, gelo5.id, Temperature.NONE))
        assertTrue(bothSoldOut.offers().isEmpty())
        assertTrue(bothSoldOut.visibleCategories().isEmpty())
    }

    @Test
    fun `positive stock count and disabled stock count stay sellable`() {
        val countedFardo = fardo.copy(stockCount = 1, stockSetAt = 1_000L)
        assertFalse(countedFardo.isSoldOut)
        assertFalse(gelo5.isSoldOut)

        val catalog = snapshotWith(listOf(countedFardo, gelo5))
        assertEquals(6490L, catalog.offer(heineken.id, fardo.id, Temperature.COLD)?.unitPriceCents)
        assertEquals(5990L, catalog.offer(heineken.id, fardo.id, Temperature.NATURAL)?.unitPriceCents)
        assertEquals(1200L, catalog.offer(ice.id, gelo5.id, Temperature.NONE)?.unitPriceCents)
        assertEquals(3, catalog.offers().size)
    }

    @Test
    fun `order rules sum cold and natural of the same variant against stockCount`() {
        val catalog = snapshotWith(listOf(fardo.copy(stockCount = 3, stockSetAt = 1_000L), gelo5))
        val cold2 = OrderDraftItem(heineken.id, fardo.id, Temperature.COLD, quantity = 2, expectedUnitPriceCents = 6490L)
        val natural1 = OrderDraftItem(heineken.id, fardo.id, Temperature.NATURAL, quantity = 1, expectedUnitPriceCents = 5990L)
        val natural2 = natural1.copy(quantity = 2)

        // 2 geladas + 1 natural = 3 == stockCount -> permitido.
        val exact = OrderRules.price(ruleInput(catalog, listOf(cold2, natural1), expectedTotalCents = 19_670L))
        assertTrue(exact is PricingOutcome.Priced)

        // 2 geladas + 2 naturais = 4 > stockCount(3) -> StockShortage com soma = 4 e disponível = 3.
        val shortage = OrderRules.price(ruleInput(catalog, listOf(cold2, natural2), expectedTotalCents = 25_660L))
        assertEquals(
            PricingOutcome.Rejected(
                OrderRejection.StockShortage(
                    productId = heineken.id,
                    variantId = fardo.id,
                    requested = 4,
                    available = 3,
                ),
            ),
            shortage,
        )
    }

    @Test
    fun `sold out variant rejects with StockShortage zero while out of stock temperature stays ItemUnavailable`() {
        val soldOutCatalog = snapshotWith(listOf(fardo.copy(stockCount = 0, stockSetAt = 1_000L), gelo5))
        val cold1 = OrderDraftItem(heineken.id, fardo.id, Temperature.COLD, quantity = 1, expectedUnitPriceCents = 6490L)
        val natural2 = OrderDraftItem(heineken.id, fardo.id, Temperature.NATURAL, quantity = 2, expectedUnitPriceCents = 5990L)

        assertEquals(
            PricingOutcome.Rejected(
                OrderRejection.StockShortage(
                    productId = heineken.id,
                    variantId = fardo.id,
                    requested = 3,
                    available = 0,
                ),
            ),
            OrderRules.price(ruleInput(soldOutCatalog, listOf(cold1, natural2), expectedTotalCents = 19_170L)),
        )

        // Se a temperatura gelada foi marcada em falta (além de zerada), continua ItemUnavailable.
        val tempOffCatalog = snapshotWith(listOf(fardo.copy(coldInStock = false, stockCount = 0, stockSetAt = 1_000L), gelo5))
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.ItemUnavailable(heineken.id, fardo.id, Temperature.COLD)),
            OrderRules.price(ruleInput(tempOffCatalog, listOf(cold1), expectedTotalCents = 7190L)),
        )
    }

    @Test
    fun `disabled stock count behaves like before and invalid quantity wins over shortage`() {
        val catalog = snapshotWith(listOf(fardo.copy(stockCount = 2, stockSetAt = 1_000L), gelo5))
        val aboveMax = OrderDraftItem(heineken.id, fardo.id, Temperature.COLD, quantity = 51, expectedUnitPriceCents = 6490L)
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidQuantity(heineken.id, fardo.id, 51, 50)),
            OrderRules.price(ruleInput(catalog, listOf(aboveMax), expectedTotalCents = 7190L)),
        )

        // Gelo com contagem desligada (null) aceita qualquer quantidade dentro do limite do item.
        val fiveIce = OrderDraftItem(ice.id, gelo5.id, Temperature.NONE, quantity = 5, expectedUnitPriceCents = 1200L)
        assertTrue(OrderRules.price(ruleInput(catalog, listOf(fiveIce), expectedTotalCents = 6700L)) is PricingOutcome.Priced)
    }

    @Test
    fun `rejection order is preserved when stock count is on - first offending item wins like before`() {
        // Item 1 com preço velho e item 2 esgotado: a recusa é a do item 1 (PriceChanged), como era antes da contagem.
        val catalog = snapshotWith(
            listOf(fardo.copy(coldPriceCents = 6990L), gelo5.copy(stockCount = 0, stockSetAt = 1_000L)),
        )
        val staleCold = OrderDraftItem(heineken.id, fardo.id, Temperature.COLD, quantity = 1, expectedUnitPriceCents = 6490L)
        val ice1 = OrderDraftItem(ice.id, gelo5.id, Temperature.NONE, quantity = 1, expectedUnitPriceCents = 1200L)
        assertEquals(
            PricingOutcome.Rejected(
                OrderRejection.PriceChanged(heineken.id, fardo.id, Temperature.COLD, 6490L, 6990L),
            ),
            OrderRules.price(ruleInput(catalog, listOf(staleCold, ice1), expectedTotalCents = 8390L)),
        )
        // Invertida, o item esgotado vem primeiro e vence.
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.StockShortage(ice.id, gelo5.id, requested = 1, available = 0)),
            OrderRules.price(ruleInput(catalog, listOf(ice1, staleCold), expectedTotalCents = 8390L)),
        )
    }

    @Test
    fun `stock shortage with a positive count reports the sum asked and what is left`() {
        val catalog = snapshotWith(listOf(fardo, gelo5.copy(stockCount = 4, stockSetAt = 1_000L)))
        val ice5 = OrderDraftItem(ice.id, gelo5.id, Temperature.NONE, quantity = 5, expectedUnitPriceCents = 1200L)
        val cold1 = OrderDraftItem(heineken.id, fardo.id, Temperature.COLD, quantity = 1, expectedUnitPriceCents = 6490L)
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.StockShortage(ice.id, gelo5.id, requested = 5, available = 4)),
            OrderRules.price(ruleInput(catalog, listOf(cold1, ice5), expectedTotalCents = 14_190L)),
        )
        // O produto em falta (inStock = false) continua vencendo: o zero não o disfarça de "esgotado".
        val outOfStock = snapshotWith(listOf(fardo.copy(stockCount = 0, stockSetAt = 1L), gelo5))
            .let { it.copy(products = it.products.map { p -> if (p.id == heineken.id) p.copy(inStock = false) else p }) }
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.ItemUnavailable(heineken.id, fardo.id, Temperature.COLD)),
            OrderRules.price(ruleInput(outOfStock, listOf(cold1), expectedTotalCents = 7190L)),
        )
    }
}
