package com.barberflow.app.adega.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainContractTest {
    private val beer = Category("cat-cerveja", "Cervejas", sortOrder = 1)
    private val extras = Category("cat-extra", "Gelo e carvão", sortOrder = 2)
    private val heineken = Product("p-hnk", beer.id, "Heineken", isAlcoholic = true)
    private val ice = Product("p-gelo", extras.id, "Gelo", temperatureApplies = false)
    private val fardo = ProductVariant("v-fardo", heineken.id, "350 ml (fardo c/ 12)", naturalPriceCents = 5990, coldPriceCents = 6490)
    private val litrao = ProductVariant(
        "v-litrao", heineken.id, "Litrão 1 L", naturalPriceCents = null, coldPriceCents = 1090,
        hasReturnableDeposit = true, depositPriceCents = 500, sortOrder = 1,
    )
    private val gelo5 = ProductVariant("v-gelo5", ice.id, "5 kg", naturalPriceCents = 1200, coldPriceCents = 9999)
    private val catalog = CatalogSnapshot(listOf(extras, beer), listOf(ice, heineken), listOf(gelo5, litrao, fardo))

    @Test
    fun `cents arithmetic is exact and refuses overflow`() {
        assertEquals(9190L, Cents.sum(listOf(6490L, 1200L, 1500L)))
        assertEquals(12980L, Cents.times(6490L, 2))
        assertThrows(ArithmeticException::class.java) { Cents.plus(Long.MAX_VALUE, 1L) }
        assertThrows(ArithmeticException::class.java) { Cents.times(Long.MAX_VALUE / 2, 3) }
        assertTrue(Cents.isValid(0L) && Cents.isValid(Cents.MAX))
        assertFalse(Cents.isValid(-1L) || Cents.isValid(Cents.MAX + 1))
    }

    @Test
    fun `each variant and temperature with a price becomes one menu line in menu order`() {
        val lines = catalog.offers().map { "${it.product.name} ${it.variant.label} ${it.temperature} ${it.unitPriceCents}" }
        assertEquals(
            listOf(
                "Heineken 350 ml (fardo c/ 12) COLD 6490",
                "Heineken 350 ml (fardo c/ 12) NATURAL 5990",
                "Heineken Litrão 1 L COLD 1090",
                "Gelo 5 kg NONE 1200",
            ),
            lines,
        )
        assertEquals(500L, catalog.offer(heineken.id, litrao.id, Temperature.COLD)!!.depositUnitCents)
        assertEquals(0L, catalog.offer(heineken.id, fardo.id, Temperature.COLD)!!.depositUnitCents)
    }

    @Test
    fun `names sort in portuguese order ignoring case and accents`() {
        val water = Category("c-agua", "Água e refrigerante")
        val whisky = Category("c-whisky", "Whisky")
        val lower = Category("c-cerveja", "cervejas")
        val products = listOf(
            Product("p1", whisky.id, "Red Label"),
            Product("p2", water.id, "Água mineral", temperatureApplies = false),
            Product("p3", lower.id, "Brahma"),
        )
        val variants = products.map { ProductVariant("v-${it.id}", it.id, "un", naturalPriceCents = 100, coldPriceCents = null) }
        val names = CatalogSnapshot(listOf(whisky, lower, water), products, variants).visibleCategories().map { it.name }
        assertEquals(listOf("Água e refrigerante", "cervejas", "Whisky"), names)
    }

    @Test
    fun `out of stock per temperature hides only that line`() {
        val coldGone = catalog.copy(variants = listOf(gelo5, litrao, fardo.copy(coldInStock = false)))
        assertNull(coldGone.offer(heineken.id, fardo.id, Temperature.COLD))
        assertEquals(5990L, coldGone.offer(heineken.id, fardo.id, Temperature.NATURAL)!!.unitPriceCents)
    }

    @Test
    fun `product out of stock, inactive pieces and wrong pairs are not sellable`() {
        assertNull(catalog.copy(products = listOf(ice, heineken.copy(inStock = false))).offer(heineken.id, fardo.id, Temperature.COLD))
        assertNull(catalog.copy(categories = listOf(extras, beer.copy(active = false))).offer(heineken.id, fardo.id, Temperature.COLD))
        assertNull(catalog.copy(variants = listOf(gelo5, litrao, fardo.copy(active = false))).offer(heineken.id, fardo.id, Temperature.COLD))
        assertNull(catalog.offer(ice.id, fardo.id, Temperature.COLD))
        assertNull(catalog.offer(heineken.id, litrao.id, Temperature.NATURAL))
        assertNull(catalog.offer(heineken.id, fardo.id, Temperature.NONE))
        assertNull(catalog.offer(ice.id, gelo5.id, Temperature.COLD))
        assertNull(catalog.offer("nao-existe", fardo.id, Temperature.COLD))
    }

    @Test
    fun `under 18 menu hides alcoholic products and their categories`() {
        assertEquals(listOf("Gelo"), catalog.offers(includeAlcohol = false).map { it.product.name })
        assertEquals(listOf(extras), catalog.visibleCategories(includeAlcohol = false))
        assertEquals(listOf(beer, extras), catalog.visibleCategories())
        assertEquals(3, catalog.offersInCategory(beer.id).size)
    }

    @Test
    fun `invalid catalog values are refused at construction`() {
        assertThrows(IllegalArgumentException::class.java) { ProductVariant("v", "p", "lata", null, null) }
        assertThrows(IllegalArgumentException::class.java) { ProductVariant("v", "p", "lata", -1L, null) }
        assertThrows(IllegalArgumentException::class.java) { ProductVariant("v", "p", "lata", 100L, null, depositPriceCents = 50L) }
        assertThrows(IllegalArgumentException::class.java) { Neighborhood("b", "Centro", Cents.MAX + 1) }
        assertThrows(IllegalArgumentException::class.java) { StoreHours("h", 8, 900, 180) }
        assertThrows(IllegalArgumentException::class.java) { StoreHours("h", 5, 900, 900) }
    }

    @Test
    fun `store settings defaults match the partner decision`() {
        val settings = StoreSettings()
        assertFalse(settings.isOpen)
        assertFalse(settings.newNumberPixFirst)
        assertEquals(2, settings.maxOpenOrdersPerClient)
        assertEquals(50, settings.maxUnitsPerItem)
        assertEquals("30 a 45 min", settings.estimatedDeliveryLabel)
        assertEquals("40 min", settings.copy(estimatedDeliveryMinMinutes = 40, estimatedDeliveryMaxMinutes = 40).estimatedDeliveryLabel)
        assertFalse("Pix sem chave não vale", settings.accepts(PaymentMethod.PIX))
        assertTrue(settings.copy(pixKey = "adega@exemplo.com").accepts(PaymentMethod.PIX))
        assertFalse(settings.copy(acceptCash = false).accepts(PaymentMethod.CASH))
        assertTrue(StoreHours("h", 5, 900, 180).crossesMidnight)
        assertThrows(IllegalArgumentException::class.java) { StoreSettings(estimatedDeliveryMinMinutes = 50, estimatedDeliveryMaxMinutes = 40) }
    }

    @Test
    fun `order status follows the queue and only accepted, out and delivered count in cashier`() {
        assertTrue(OrderStatus.NEW.canMoveTo(OrderStatus.ACCEPTED))
        assertTrue(OrderStatus.ACCEPTED.canMoveTo(OrderStatus.OUT_FOR_DELIVERY))
        assertTrue(OrderStatus.OUT_FOR_DELIVERY.canMoveTo(OrderStatus.DELIVERED))
        assertTrue(OrderStatus.OUT_FOR_DELIVERY.canMoveTo(OrderStatus.CANCELLED))
        assertFalse(OrderStatus.NEW.canMoveTo(OrderStatus.DELIVERED))
        assertFalse(OrderStatus.DELIVERED.canMoveTo(OrderStatus.CANCELLED))
        assertFalse(OrderStatus.CANCELLED.canMoveTo(OrderStatus.NEW))
        assertEquals(
            listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED),
            OrderStatus.entries.filter { it.countsInCashier },
        )
        assertEquals(
            listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY),
            OrderStatus.entries.filter { it.isOpen },
        )
    }

    @Test
    fun `order and item refuse totals that do not add up`() {
        val ok = order(subtotal = 6490, deposit = 500, fee = 700, total = 7690)
        assertEquals(7690L, ok.totalCents)
        assertThrows(IllegalArgumentException::class.java) { order(subtotal = 6490, deposit = 0, fee = 700, total = 7000) }
        assertEquals(2310L, order(6490, 500, 700, 7690, method = PaymentMethod.CASH, change = 10000).changeDueCents)
        assertThrows(IllegalArgumentException::class.java) { order(6490, 500, 700, 7690, method = PaymentMethod.CASH, change = 7690) }
        assertThrows(IllegalArgumentException::class.java) { order(6490, 500, 700, 7690, method = PaymentMethod.PIX, change = 10000) }

        val item = OrderItem("i", "o", "p", "v", "Skol", "Litrão", Temperature.COLD, 2, 1090, 2180, true, true, false, 500, 1000)
        assertEquals(1000L, item.depositLineTotalCents)
        assertThrows(IllegalArgumentException::class.java) {
            item.copy(customerBringsDeposit = true)
        }
        assertThrows(IllegalArgumentException::class.java) { item.copy(lineTotalCents = 2000) }
    }

    private fun order(
        subtotal: Long,
        deposit: Long,
        fee: Long,
        total: Long,
        method: PaymentMethod = PaymentMethod.PIX,
        change: Long? = null,
    ) = Order(
        id = "ok", orderNumber = 1, clientId = "c", conversationId = "wa:1", status = OrderStatus.NEW,
        subtotalCents = subtotal, depositTotalCents = deposit, deliveryFeeCents = fee, totalCents = total,
        paymentMethod = method, cashChangeForCents = change, pixPrepayRequired = false,
        neighborhoodId = "b", neighborhoodName = "Centro", deliveryAddress = "Rua A, 10", deliveryReference = "",
        hasLocationPin = false, customerNameSnapshot = "Lucas", customerPhoneSnapshot = "", isNewCustomer = true,
        containsAlcohol = true, age18ConfirmedAt = 1L, needsBottleExchange = false,
        estimatedDeliveryLabel = "30 a 45 min", createdAt = 10L,
    )
}
