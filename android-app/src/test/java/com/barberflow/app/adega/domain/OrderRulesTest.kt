package com.barberflow.app.adega.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderRulesTest {
    private val catBeer = Category("cat-cerveja", "Cervejas", sortOrder = 1)
    private val catExtras = Category("cat-extra", "Gelo e carvão", sortOrder = 2)

    private val heineken = Product("p-hnk", catBeer.id, "Heineken", isAlcoholic = true)
    private val skol = Product("p-skol", catBeer.id, "Skol", isAlcoholic = true)
    private val ice = Product("p-gelo", catExtras.id, "Gelo", isAlcoholic = false, temperatureApplies = false)

    private val fardo = ProductVariant(
        id = "v-fardo",
        productId = heineken.id,
        label = "350 ml (fardo c/ 12)",
        naturalPriceCents = 5990L,
        coldPriceCents = 6490L,
    )
    private val litrao = ProductVariant(
        id = "v-litrao",
        productId = skol.id,
        label = "Litrão 1 L",
        naturalPriceCents = null,
        coldPriceCents = 1090L,
        hasReturnableDeposit = true,
        depositPriceCents = 500L,
    )
    private val gelo5 = ProductVariant(
        id = "v-gelo5",
        productId = ice.id,
        label = "5 kg",
        naturalPriceCents = 1200L,
        coldPriceCents = null,
    )

    private val catalog = CatalogSnapshot(
        categories = listOf(catBeer, catExtras),
        products = listOf(heineken, skol, ice),
        variants = listOf(fardo, litrao, gelo5),
    )

    private val centro = Neighborhood("b-centro", "Centro", deliveryFeeCents = 700L)

    private val defaultSettings = StoreSettings(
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
        name = "Lucas",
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

    private val fardoColdItem = OrderDraftItem(
        productId = heineken.id,
        variantId = fardo.id,
        temperature = Temperature.COLD,
        quantity = 1,
        expectedUnitPriceCents = 6490L,
    )

    private val litraoColdItem = OrderDraftItem(
        productId = skol.id,
        variantId = litrao.id,
        temperature = Temperature.COLD,
        quantity = 2,
        expectedUnitPriceCents = 1090L,
    )

    private val geloItem = OrderDraftItem(
        productId = ice.id,
        variantId = gelo5.id,
        temperature = Temperature.NONE,
        quantity = 1,
        expectedUnitPriceCents = 1200L,
    )

    private fun baseDraft(
        orderKey: String = "ord-001",
        clientId: String = adultCustomer.clientId,
        items: List<OrderDraftItem> = listOf(fardoColdItem, geloItem),
        customerBringsDeposit: Boolean? = null,
        neighborhoodId: String = centro.id,
        deliveryAddress: String = "Rua das Flores, 123",
        deliveryReference: String = "Portão azul",
        paymentMethod: PaymentMethod = PaymentMethod.PIX,
        cashChangeForCents: Long? = null,
        expectedTotalCents: Long = 8390L,
    ) = OrderDraft(
        orderKey = orderKey,
        clientId = clientId,
        conversationId = "wa:conv-1",
        items = items,
        customerBringsDeposit = customerBringsDeposit,
        neighborhoodId = neighborhoodId,
        deliveryAddress = deliveryAddress,
        deliveryReference = deliveryReference,
        hasLocationPin = false,
        paymentMethod = paymentMethod,
        cashChangeForCents = cashChangeForCents,
        expectedTotalCents = expectedTotalCents,
    )

    private fun baseInput(
        draft: OrderDraft = baseDraft(),
        catalog: CatalogSnapshot = this.catalog,
        settings: StoreSettings = defaultSettings,
        storeStatus: StoreStatus = openStatus,
        neighborhood: Neighborhood? = centro,
        customer: CustomerProfile? = adultCustomer,
        isNewCustomer: Boolean = false,
        openOrders: List<Order> = emptyList(),
        now: Long = NOW,
    ) = OrderRuleInput(
        draft = draft,
        catalog = catalog,
        settings = settings,
        storeStatus = storeStatus,
        neighborhood = neighborhood,
        customer = customer,
        isNewCustomer = isNewCustomer,
        openOrders = openOrders,
        now = now,
    )

    /** Pedido do cliente do teste ainda em andamento, criado há [ageMs] antes de [NOW]. */
    private fun openOrder(number: Int, ageMs: Long, status: OrderStatus = OrderStatus.NEW) = Order(
        id = "ord-$number",
        orderNumber = number,
        clientId = adultCustomer.clientId,
        conversationId = null,
        status = status,
        subtotalCents = 6490L,
        depositTotalCents = 0L,
        deliveryFeeCents = 700L,
        totalCents = 7190L,
        paymentMethod = PaymentMethod.PIX,
        cashChangeForCents = null,
        pixPrepayRequired = false,
        neighborhoodId = centro.id,
        neighborhoodName = centro.name,
        deliveryAddress = "Rua das Flores, 123",
        deliveryReference = "",
        hasLocationPin = false,
        customerNameSnapshot = adultCustomer.name,
        customerPhoneSnapshot = "",
        isNewCustomer = true,
        containsAlcohol = true,
        age18ConfirmedAt = adultCustomer.age18ConfirmedAt,
        needsBottleExchange = false,
        estimatedDeliveryLabel = "30 a 45 min",
        createdAt = NOW - ageMs,
    )

    @Test
    fun `priced order freezes lines fee deposit and total`() {
        val outcome = OrderRules.price(baseInput())
        val expectedFardo = catalog.offer(heineken.id, fardo.id, Temperature.COLD)!!
        val expectedGelo = catalog.offer(ice.id, gelo5.id, Temperature.NONE)!!

        assertEquals(
            PricingOutcome.Priced(
                lines = listOf(
                    PricedLine(expectedFardo, quantity = 1, lineTotalCents = 6490L, depositLineTotalCents = 0L),
                    PricedLine(expectedGelo, quantity = 1, lineTotalCents = 1200L, depositLineTotalCents = 0L),
                ),
                neighborhood = centro,
                subtotalCents = 7690L,
                depositTotalCents = 0L,
                deliveryFeeCents = 700L,
                totalCents = 8390L,
                containsAlcohol = true,
                needsBottleExchange = false,
                pixPrepayRequired = false,
            ),
            outcome,
        )
    }

    @Test
    fun `deposit charged only when customer has no bottle`() {
        val settingsNoMin = defaultSettings.copy(minOrderCents = 0L)

        val withoutBottle = OrderRules.price(
            baseInput(
                draft = baseDraft(
                    items = listOf(litraoColdItem),
                    customerBringsDeposit = false,
                    expectedTotalCents = 3880L,
                ),
                settings = settingsNoMin,
            ),
        ) as PricingOutcome.Priced
        assertEquals(2180L, withoutBottle.subtotalCents)
        assertEquals(1000L, withoutBottle.depositTotalCents)
        assertEquals(1000L, withoutBottle.lines.single().depositLineTotalCents)
        assertEquals(3880L, withoutBottle.totalCents)
        assertFalse(withoutBottle.needsBottleExchange)

        val withBottle = OrderRules.price(
            baseInput(
                draft = baseDraft(
                    items = listOf(litraoColdItem),
                    customerBringsDeposit = true,
                    expectedTotalCents = 2880L,
                ),
                settings = settingsNoMin,
            ),
        ) as PricingOutcome.Priced
        assertEquals(2180L, withBottle.subtotalCents)
        assertEquals(0L, withBottle.depositTotalCents)
        assertEquals(0L, withBottle.lines.single().depositLineTotalCents)
        assertEquals(2880L, withBottle.totalCents)
        assertTrue(withBottle.needsBottleExchange)

        // Sem linha com casco, a resposta do casco é ignorada.
        val noDepositProduct = OrderRules.price(
            baseInput(draft = baseDraft(customerBringsDeposit = true)),
        ) as PricingOutcome.Priced
        assertEquals(0L, noDepositProduct.depositTotalCents)
        assertFalse(noDepositProduct.needsBottleExchange)
    }

    @Test
    fun `cash payment accepts valid change or no change`() {
        val withChange = OrderRules.price(
            baseInput(
                draft = baseDraft(
                    paymentMethod = PaymentMethod.CASH,
                    cashChangeForCents = 10000L,
                    expectedTotalCents = 8390L,
                ),
            ),
        )
        assertTrue(withChange is PricingOutcome.Priced)

        val withoutChange = OrderRules.price(
            baseInput(
                draft = baseDraft(
                    paymentMethod = PaymentMethod.CASH,
                    cashChangeForCents = null,
                    expectedTotalCents = 8390L,
                ),
            ),
        )
        assertTrue(withoutChange is PricingOutcome.Priced)
    }

    @Test
    fun `rejects unknown, mismatched or anonymized client`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.UnknownClient),
            OrderRules.price(baseInput(customer = null)),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.UnknownClient),
            OrderRules.price(baseInput(customer = adultCustomer.copy(clientId = "cli-outro"))),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.UnknownClient),
            OrderRules.price(baseInput(customer = adultCustomer.copy(anonymizedAt = 1_700_000_000_500L))),
        )
    }

    @Test
    fun `rejects invalid order key`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidDraft("orderKey")),
            OrderRules.price(baseInput(draft = baseDraft(orderKey = ""))),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidDraft("orderKey")),
            OrderRules.price(baseInput(draft = baseDraft(orderKey = "   "))),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidDraft("orderKey")),
            OrderRules.price(baseInput(draft = baseDraft(orderKey = "k".repeat(OrderRules.MAX_KEY_CHARS + 1)))),
        )
        assertTrue(
            OrderRules.price(baseInput(draft = baseDraft(orderKey = "k".repeat(OrderRules.MAX_KEY_CHARS)))) is PricingOutcome.Priced,
        )
    }

    @Test
    fun `rejects invalid delivery address`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidDraft("deliveryAddress")),
            OrderRules.price(baseInput(draft = baseDraft(deliveryAddress = "   "))),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidDraft("deliveryAddress")),
            OrderRules.price(baseInput(draft = baseDraft(deliveryAddress = "a".repeat(OrderRules.MAX_TEXT_CHARS + 1)))),
        )
        assertTrue(
            OrderRules.price(baseInput(draft = baseDraft(deliveryAddress = "a".repeat(OrderRules.MAX_TEXT_CHARS)))) is PricingOutcome.Priced,
        )
    }

    @Test
    fun `rejects delivery reference above limit`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidDraft("deliveryReference")),
            OrderRules.price(baseInput(draft = baseDraft(deliveryReference = "r".repeat(OrderRules.MAX_TEXT_CHARS + 1)))),
        )
        assertTrue(
            OrderRules.price(baseInput(draft = baseDraft(deliveryReference = "r".repeat(OrderRules.MAX_TEXT_CHARS)))) is PricingOutcome.Priced,
        )
    }

    @Test
    fun `rejects cash change outside cash or negative`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidDraft("cashChangeForCents")),
            OrderRules.price(baseInput(draft = baseDraft(paymentMethod = PaymentMethod.PIX, cashChangeForCents = 10000L))),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidDraft("cashChangeForCents")),
            OrderRules.price(baseInput(draft = baseDraft(paymentMethod = PaymentMethod.CARD, cashChangeForCents = 10000L))),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidDraft("cashChangeForCents")),
            OrderRules.price(baseInput(draft = baseDraft(paymentMethod = PaymentMethod.CASH, cashChangeForCents = -1L))),
        )
    }

    @Test
    fun `rejects empty cart`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.EmptyCart),
            OrderRules.price(baseInput(draft = baseDraft(items = emptyList()))),
        )
    }

    @Test
    fun `rejects too many lines`() {
        val thirtyOneLines = List(OrderRules.MAX_LINES + 1) { geloItem }
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.TooManyLines(OrderRules.MAX_LINES + 1, OrderRules.MAX_LINES)),
            OrderRules.price(baseInput(draft = baseDraft(items = thirtyOneLines))),
        )

        val thirtyLines = List(OrderRules.MAX_LINES) { geloItem }
        val expectedTotal = Cents.plus(Cents.times(1200L, OrderRules.MAX_LINES), centro.deliveryFeeCents)
        assertTrue(
            OrderRules.price(baseInput(draft = baseDraft(items = thirtyLines, expectedTotalCents = expectedTotal))) is PricingOutcome.Priced,
        )
    }

    @Test
    fun `rejects when store is closed`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.StoreClosed(StoreClosedReason.MANUALLY_CLOSED)),
            OrderRules.price(
                baseInput(
                    storeStatus = openStatus.copy(open = false, closedReason = StoreClosedReason.MANUALLY_CLOSED),
                ),
            ),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.StoreClosed(StoreClosedReason.OUTSIDE_HOURS)),
            OrderRules.price(
                baseInput(
                    storeStatus = openStatus.copy(open = false, closedReason = StoreClosedReason.OUTSIDE_HOURS),
                ),
            ),
        )
    }

    @Test
    fun `new number with one open order is refused with the number of that order`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.TooManyOpenOrders(open = 1, max = 1, orderNumber = 12)),
            OrderRules.price(baseInput(isNewCustomer = true, openOrders = listOf(openOrder(12, ageMs = 60_000L)))),
        )
        // Vários abertos: cita o mais recente.
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.TooManyOpenOrders(open = 2, max = 1, orderNumber = 13)),
            OrderRules.price(
                baseInput(
                    isNewCustomer = true,
                    openOrders = listOf(openOrder(12, ageMs = 2 * HOUR_MS), openOrder(13, ageMs = 60_000L)),
                ),
            ),
        )
    }

    @Test
    fun `new number with no open order passes the limit`() {
        assertTrue(OrderRules.price(baseInput(isNewCustomer = true)) is PricingOutcome.Priced)
    }

    @Test
    fun `known customer has no limit however many orders are open`() {
        val many = (1..5).map { openOrder(it, ageMs = it * 60_000L) }
        assertTrue(OrderRules.price(baseInput(isNewCustomer = false, openOrders = many)) is PricingOutcome.Priced)
    }

    @Test
    fun `the legacy number saved in the settings no longer decides the limit`() {
        val open = listOf(openOrder(12, ageMs = 60_000L))
        // Legado 20: o número novo continua limitado a 1.
        assertTrue(
            OrderRules.price(
                baseInput(settings = defaultSettings.copy(maxOpenOrdersPerClient = 20), isNewCustomer = true, openOrders = open),
            ) is PricingOutcome.Rejected,
        )
        // Legado 1: o conhecido continua sem limite.
        assertTrue(
            OrderRules.price(
                baseInput(
                    settings = defaultSettings.copy(maxOpenOrdersPerClient = 1),
                    isNewCustomer = false,
                    openOrders = open + openOrder(13, ageMs = 120_000L),
                ),
            ) is PricingOutcome.Priced,
        )
    }

    @Test
    fun `an order open for 11h59 counts, for 12h exactly or 12h01 it does not`() {
        fun outcomeFor(ageMs: Long) =
            OrderRules.price(baseInput(isNewCustomer = true, openOrders = listOf(openOrder(12, ageMs = ageMs))))

        assertTrue(outcomeFor(12 * HOUR_MS - 60_000L) is PricingOutcome.Rejected)
        assertTrue(outcomeFor(12 * HOUR_MS - 1L) is PricingOutcome.Rejected)
        assertTrue(outcomeFor(12 * HOUR_MS) is PricingOutcome.Priced)
        assertTrue(outcomeFor(12 * HOUR_MS + 60_000L) is PricingOutcome.Priced)
    }

    @Test
    fun `the clock is injected, the same order counts or not depending on now`() {
        val open = listOf(openOrder(12, ageMs = 0L))
        assertTrue(OrderRules.price(baseInput(isNewCustomer = true, openOrders = open, now = NOW + 11 * HOUR_MS)) is PricingOutcome.Rejected)
        assertTrue(OrderRules.price(baseInput(isNewCustomer = true, openOrders = open, now = NOW + 13 * HOUR_MS)) is PricingOutcome.Priced)
    }

    @Test
    fun `closed orders never count even if the caller hands them over`() {
        val closed = listOf(
            openOrder(12, ageMs = 60_000L, status = OrderStatus.DELIVERED),
            openOrder(13, ageMs = 60_000L, status = OrderStatus.CANCELLED),
        )
        assertTrue(OrderRules.price(baseInput(isNewCustomer = true, openOrders = closed)) is PricingOutcome.Priced)
    }

    @Test
    fun `rejects missing, inactive or mismatched neighborhood`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.NeighborhoodUnavailable(centro.id)),
            OrderRules.price(baseInput(neighborhood = null)),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.NeighborhoodUnavailable(centro.id)),
            OrderRules.price(baseInput(neighborhood = centro.copy(active = false))),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.NeighborhoodUnavailable(centro.id)),
            OrderRules.price(baseInput(neighborhood = centro.copy(id = "b-outro"))),
        )
    }

    @Test
    fun `rejects invalid quantity`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidQuantity(heineken.id, fardo.id, 0, 50)),
            OrderRules.price(baseInput(draft = baseDraft(items = listOf(fardoColdItem.copy(quantity = 0))))),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidQuantity(heineken.id, fardo.id, -2, 50)),
            OrderRules.price(baseInput(draft = baseDraft(items = listOf(fardoColdItem.copy(quantity = -2))))),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InvalidQuantity(heineken.id, fardo.id, 51, 50)),
            OrderRules.price(baseInput(draft = baseDraft(items = listOf(fardoColdItem.copy(quantity = 51))))),
        )
    }

    @Test
    fun `rejects unavailable item`() {
        val coldOutOfStock = catalog.copy(variants = listOf(fardo.copy(coldInStock = false), litrao, gelo5))
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.ItemUnavailable(heineken.id, fardo.id, Temperature.COLD)),
            OrderRules.price(baseInput(catalog = coldOutOfStock)),
        )
    }

    @Test
    fun `rejects when unit price changed`() {
        val repricedCatalog = catalog.copy(variants = listOf(fardo.copy(coldPriceCents = 6990L), litrao, gelo5))
        assertEquals(
            PricingOutcome.Rejected(
                OrderRejection.PriceChanged(
                    productId = heineken.id,
                    variantId = fardo.id,
                    temperature = Temperature.COLD,
                    expectedUnitPriceCents = 6490L,
                    currentUnitPriceCents = 6990L,
                ),
            ),
            OrderRules.price(baseInput(catalog = repricedCatalog)),
        )
    }

    @Test
    fun `rejects alcohol when age 18 is not confirmed`() {
        val unconfirmed = adultCustomer.copy(age18ConfirmedAt = null)
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.AgeNotConfirmed),
            OrderRules.price(baseInput(customer = unconfirmed)),
        )

        // Pedido sem álcool continua permitido sem confirmação 18+.
        val iceOnly = baseDraft(items = listOf(geloItem.copy(quantity = 3)), expectedTotalCents = 4300L)
        val priced = OrderRules.price(baseInput(draft = iceOnly, customer = unconfirmed)) as PricingOutcome.Priced
        assertFalse(priced.containsAlcohol)
    }

    @Test
    fun `rejects alcohol during cutoff`() {
        val cutoffStatus = openStatus.copy(alcoholAllowed = false)
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.AlcoholCutoff),
            OrderRules.price(baseInput(storeStatus = cutoffStatus)),
        )

        // Pedido sem álcool continua permitido durante o corte de álcool.
        val iceOnly = baseDraft(items = listOf(geloItem.copy(quantity = 3)), expectedTotalCents = 4300L)
        assertTrue(OrderRules.price(baseInput(draft = iceOnly, storeStatus = cutoffStatus)) is PricingOutcome.Priced)
    }

    @Test
    fun `rejects returnable deposit item when answer is missing`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.DepositAnswerMissing),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(
                        items = listOf(litraoColdItem),
                        customerBringsDeposit = null,
                        expectedTotalCents = 3880L,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `overflowing quantity price is refused not wrapped`() {
        val maxVariant = ProductVariant(
            id = "v-max",
            productId = ice.id,
            label = "Lote gigante",
            naturalPriceCents = Cents.MAX,
            coldPriceCents = null,
        )
        val maxCatalog = catalog.copy(variants = catalog.variants + maxVariant)

        assertEquals(
            PricingOutcome.Rejected(OrderRejection.AmountOverflow),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(
                        items = listOf(OrderDraftItem(ice.id, maxVariant.id, Temperature.NONE, 2, Cents.MAX)),
                        expectedTotalCents = Cents.MAX,
                    ),
                    catalog = maxCatalog,
                ),
            ),
        )

        // Subtotal no teto + taxa de entrega ultrapassa Cents.MAX.
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.AmountOverflow),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(
                        items = listOf(OrderDraftItem(ice.id, maxVariant.id, Temperature.NONE, 1, Cents.MAX)),
                        expectedTotalCents = Cents.MAX,
                    ),
                    catalog = maxCatalog,
                ),
            ),
        )

        // Troco acima de Cents.MAX também é recusado como AmountOverflow.
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.AmountOverflow),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(
                        paymentMethod = PaymentMethod.CASH,
                        cashChangeForCents = Cents.MAX + 1L,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `rejects order below minimum ignoring deposit and delivery fee`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.BelowMinimum(subtotalCents = 1200L, minimumCents = 3000L)),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(items = listOf(geloItem), expectedTotalCents = 1900L),
                ),
            ),
        )

        // 2 litrões: subtotal 2180 + casco 1000 + taxa 700 = 3880, mas subtotal continua < 3000.
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.BelowMinimum(subtotalCents = 2180L, minimumCents = 3000L)),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(
                        items = listOf(litraoColdItem),
                        customerBringsDeposit = false,
                        expectedTotalCents = 3880L,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `rejects payment method not accepted`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.PaymentNotAccepted(PaymentMethod.CARD)),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(paymentMethod = PaymentMethod.CARD),
                    settings = defaultSettings.copy(acceptCardOnDelivery = false),
                ),
            ),
        )

        assertEquals(
            PricingOutcome.Rejected(OrderRejection.PaymentNotAccepted(PaymentMethod.PIX)),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(paymentMethod = PaymentMethod.PIX),
                    settings = defaultSettings.copy(pixKey = ""),
                ),
            ),
        )
    }

    @Test
    fun `rejects non-pix for new customer when pix prepay is required`() {
        val pixFirstSettings = defaultSettings.copy(newNumberPixFirst = true)

        assertEquals(
            PricingOutcome.Rejected(OrderRejection.PixPrepayRequired),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(paymentMethod = PaymentMethod.CASH),
                    settings = pixFirstSettings,
                    isNewCustomer = true,
                ),
            ),
        )

        val newClientPix = OrderRules.price(
            baseInput(
                draft = baseDraft(paymentMethod = PaymentMethod.PIX),
                settings = pixFirstSettings,
                isNewCustomer = true,
            ),
        ) as PricingOutcome.Priced
        assertTrue(newClientPix.pixPrepayRequired)

        val returningClientCash = OrderRules.price(
            baseInput(
                draft = baseDraft(paymentMethod = PaymentMethod.CASH),
                settings = pixFirstSettings,
                isNewCustomer = false,
            ),
        ) as PricingOutcome.Priced
        assertFalse(returningClientCash.pixPrepayRequired)
    }

    @Test
    fun `rejects insufficient cash change`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InsufficientCash(totalCents = 8390L, cashChangeForCents = 8390L)),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(paymentMethod = PaymentMethod.CASH, cashChangeForCents = 8390L),
                ),
            ),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InsufficientCash(totalCents = 8390L, cashChangeForCents = 5000L)),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(paymentMethod = PaymentMethod.CASH, cashChangeForCents = 5000L),
                ),
            ),
        )
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InsufficientCash(totalCents = 8390L, cashChangeForCents = 0L)),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(paymentMethod = PaymentMethod.CASH, cashChangeForCents = 0L),
                ),
            ),
        )
    }

    @Test
    fun `rejects when expected total changed`() {
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.TotalChanged(expectedTotalCents = 8190L, currentTotalCents = 8390L)),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(expectedTotalCents = 8190L),
                ),
            ),
        )
    }

    @Test
    fun `first failing rule wins`() {
        // Loja fechada E preço mudado → StoreClosed vem antes de PriceChanged.
        val repricedCatalog = catalog.copy(variants = listOf(fardo.copy(coldPriceCents = 6990L), litrao, gelo5))
        val closedStatus = openStatus.copy(open = false, closedReason = StoreClosedReason.OUTSIDE_HOURS)
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.StoreClosed(StoreClosedReason.OUTSIDE_HOURS)),
            OrderRules.price(baseInput(catalog = repricedCatalog, storeStatus = closedStatus)),
        )

        // Preço mudado E idade 18+ não confirmada → PriceChanged vem antes de AgeNotConfirmed.
        assertEquals(
            PricingOutcome.Rejected(
                OrderRejection.PriceChanged(heineken.id, fardo.id, Temperature.COLD, 6490L, 6990L),
            ),
            OrderRules.price(
                baseInput(
                    catalog = repricedCatalog,
                    customer = adultCustomer.copy(age18ConfirmedAt = null),
                ),
            ),
        )

        // Troco insuficiente E total alterado → InsufficientCash vem antes de TotalChanged.
        assertEquals(
            PricingOutcome.Rejected(OrderRejection.InsufficientCash(totalCents = 8390L, cashChangeForCents = 8000L)),
            OrderRules.price(
                baseInput(
                    draft = baseDraft(
                        paymentMethod = PaymentMethod.CASH,
                        cashChangeForCents = 8000L,
                        expectedTotalCents = 7000L,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `quote matches price total`() {
        val litraoOffer = catalog.offer(skol.id, litrao.id, Temperature.COLD)!!
        val fardoOffer = catalog.offer(heineken.id, fardo.id, Temperature.COLD)!!
        val quote = OrderRules.quote(listOf(fardoOffer to 1, litraoOffer to 2), customerBringsDeposit = false, deliveryFeeCents = 700L)!!
        assertEquals(6490L + 2180L, quote.subtotalCents)
        assertEquals(1000L, quote.depositTotalCents)
        assertEquals(6490L + 2180L + 1000L + 700L, quote.totalCents)
        assertTrue(quote.containsAlcohol)
        assertFalse(quote.needsBottleExchange)
        val draft = baseDraft(items = listOf(fardoColdItem, litraoColdItem), customerBringsDeposit = false, expectedTotalCents = quote.totalCents)
        val priced = OrderRules.price(baseInput(draft = draft)) as PricingOutcome.Priced
        assertEquals(quote.totalCents, priced.totalCents)
        assertEquals(quote.lines, priced.lines)
        val exchange = OrderRules.quote(listOf(litraoOffer to 2), customerBringsDeposit = true, deliveryFeeCents = 0L)!!
        assertEquals(0L, exchange.depositTotalCents)
        assertTrue(exchange.needsBottleExchange)
    }

    @Test
    fun `quote returns null on overflow`() {
        val huge = ProductVariant("v-huge", ice.id, "Lote", naturalPriceCents = Cents.MAX, coldPriceCents = null)
        val offer = catalog.copy(variants = listOf(fardo, litrao, gelo5, huge)).offer(ice.id, huge.id, Temperature.NONE)!!
        assertEquals(null, OrderRules.quote(listOf(offer to 2), customerBringsDeposit = null, deliveryFeeCents = 0L))
        assertEquals(null, OrderRules.quote(listOf(offer to 1), customerBringsDeposit = null, deliveryFeeCents = 1L))
        assertEquals(null, OrderRules.quote(listOf(offer to 0), customerBringsDeposit = null, deliveryFeeCents = 0L))
    }

    private companion object {
        const val NOW = 1_797_552_600_000L
        const val HOUR_MS = 60L * 60_000L
    }
}
