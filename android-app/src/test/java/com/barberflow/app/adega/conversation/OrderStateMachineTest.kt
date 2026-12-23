package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreClosedReason
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.StoreStatus
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.messaging.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

internal object AdegaTestFixture {
    val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    const val NOW: Long = 1_797_552_600_000L

    val catCervejas = Category("cat-cervejas", "Cervejas", sortOrder = 1)
    val catDestilados = Category("cat-destilados", "Destilados e Combos", sortOrder = 2)
    val catRefris = Category("cat-refris", "Refrigerantes e Águas", sortOrder = 3)
    val catGelo = Category("cat-gelo", "Gelo e Carvão", sortOrder = 4)
    val catPetiscos = Category("cat-petiscos", "Petiscos", sortOrder = 5)

    val pHeineken = Product("p-heineken", catCervejas.id, "Heineken", isAlcoholic = true, sortOrder = 1)
    val pBrahma = Product("p-brahma", catCervejas.id, "Brahma", isAlcoholic = true, sortOrder = 2)
    val pSkolLitrao = Product("p-skol-litrao", catCervejas.id, "Skol Litrão", isAlcoholic = true, sortOrder = 3)
    val pHeinekenLn = Product("p-heineken-ln", catCervejas.id, "Heineken Long Neck", isAlcoholic = true, sortOrder = 4)
    val pComboGin = Product(
        "p-combo-gin",
        catDestilados.id,
        "Combo Gin + Energético",
        isCombo = true,
        isAlcoholic = true,
        temperatureApplies = false,
        sortOrder = 1,
    )
    val pAguaTonica = Product("p-tonica", catRefris.id, "Água tônica", isAlcoholic = false, sortOrder = 1)
    val pGeloFiltrado = Product(
        "p-gelo-filtrado",
        catGelo.id,
        "Gelo filtrado",
        isAlcoholic = false,
        temperatureApplies = false,
        sortOrder = 1,
    )
    val pGeloCoco = Product(
        "p-gelo-coco",
        catGelo.id,
        "Gelo de coco",
        isAlcoholic = false,
        temperatureApplies = false,
        sortOrder = 2,
    )
    val pCarvao = Product(
        "p-carvao",
        catGelo.id,
        "Carvão",
        isAlcoholic = false,
        temperatureApplies = false,
        sortOrder = 3,
    )
    val pAmendoim = Product(
        "p-amendoim",
        catPetiscos.id,
        "Amendoim",
        isAlcoholic = false,
        temperatureApplies = false,
        sortOrder = 1,
    )

    val vHeinekenFardo = ProductVariant(
        "v-heineken-fardo",
        pHeineken.id,
        "350 ml (fardo c/ 12)",
        naturalPriceCents = 5990L,
        coldPriceCents = 6490L,
    )
    val vBrahmaFardo = ProductVariant(
        "v-brahma-fardo",
        pBrahma.id,
        "350 ml (fardo c/ 12)",
        naturalPriceCents = null,
        coldPriceCents = 4490L,
    )
    val vSkol1L = ProductVariant(
        "v-skol-1l",
        pSkolLitrao.id,
        "1 L",
        naturalPriceCents = null,
        coldPriceCents = 1090L,
        hasReturnableDeposit = true,
        depositPriceCents = 500L,
    )
    val vHeinekenLn = ProductVariant(
        "v-heineken-ln",
        pHeinekenLn.id,
        "330 ml (un)",
        naturalPriceCents = null,
        coldPriceCents = 750L,
    )
    val vComboGin = ProductVariant(
        "v-combo-gin",
        pComboGin.id,
        "2 L + Gelo de Coco",
        naturalPriceCents = 8990L,
        coldPriceCents = null,
    )
    val vTonica15L = ProductVariant(
        "v-tonica-15l",
        pAguaTonica.id,
        "1,5 L",
        naturalPriceCents = null,
        coldPriceCents = 900L,
    )
    val vGelo5Kg = ProductVariant(
        "v-gelo-5kg",
        pGeloFiltrado.id,
        "5 kg",
        naturalPriceCents = 2200L,
        coldPriceCents = null,
    )
    val vGeloCoco1Kg = ProductVariant(
        "v-gelo-coco-1kg",
        pGeloCoco.id,
        "1 kg",
        naturalPriceCents = 1200L,
        coldPriceCents = null,
    )
    val vCarvao3Kg = ProductVariant(
        "v-carvao-3kg",
        pCarvao.id,
        "3 kg",
        naturalPriceCents = 1800L,
        coldPriceCents = null,
    )
    val vAmendoim200g = ProductVariant(
        "v-amendoim-200g",
        pAmendoim.id,
        "200 g",
        naturalPriceCents = 800L,
        coldPriceCents = null,
    )

    val nbCentro = Neighborhood("nb-centro", "Centro", 500L, sortOrder = 1)
    val nbVilaNova = Neighborhood("nb-vila-nova", "Vila Nova", 700L, sortOrder = 2)
    val nbJardimAmerica = Neighborhood("nb-jardim-america", "Jardim América", 600L, sortOrder = 3)
    val nbSaoJose = Neighborhood("nb-sao-jose", "São José", 800L, sortOrder = 4)

    val neighborhoods = listOf(nbCentro, nbVilaNova, nbJardimAmerica, nbSaoJose)

    val catalog = CatalogSnapshot(
        categories = listOf(catCervejas, catDestilados, catRefris, catGelo, catPetiscos),
        products = listOf(
            pHeineken,
            pBrahma,
            pSkolLitrao,
            pHeinekenLn,
            pComboGin,
            pAguaTonica,
            pGeloFiltrado,
            pGeloCoco,
            pCarvao,
            pAmendoim,
        ),
        variants = listOf(
            vHeinekenFardo,
            vBrahmaFardo,
            vSkol1L,
            vHeinekenLn,
            vComboGin,
            vTonica15L,
            vGelo5Kg,
            vGeloCoco1Kg,
            vCarvao3Kg,
            vAmendoim200g,
        ),
    )

    val settings = StoreSettings(
        storeName = "Adega do Zé",
        isOpen = true,
        minOrderCents = 3000L,
        estimatedDeliveryMinMinutes = 30,
        estimatedDeliveryMaxMinutes = 45,
        acceptPix = true,
        acceptCardOnDelivery = true,
        acceptCash = true,
        pixKey = "12.345.678/0001-90",
        pixHolderName = "Adega do Zé Ltda",
    )

    val hours = (1..7).map { day -> StoreHours("h-$day", day, openMinute = 900, closeMinute = 180) }

    val openStatus = StoreStatus(open = true, closedReason = null, alcoholAllowed = true, nextOpeningAt = null)
    val closedStatus = StoreStatus(
        open = false,
        closedReason = StoreClosedReason.MANUALLY_CLOSED,
        alcoholAllowed = true,
        nextOpeningAt = null,
    )
    val cutoffStatus = StoreStatus(open = true, closedReason = null, alcoholAllowed = false, nextOpeningAt = null)

    fun newCustomer(clientId: String = "c-new") = CustomerProfile(
        clientId = clientId,
        name = "",
        phone = "",
        nameConfirmed = false,
        savedAddress = null,
        savedReference = null,
        savedNeighborhoodId = null,
        age18ConfirmedAt = null,
        lgpdNoticeShownAt = null,
        createdAt = NOW,
        lastOrderAt = null,
        anonymizedAt = null,
    )

    fun confirmedCustomer(
        clientId: String = "c-rafael",
        name: String = "Rafael",
        savedAddress: String? = null,
        savedNeighborhoodId: String? = null,
    ) = CustomerProfile(
        clientId = clientId,
        name = name,
        phone = "",
        nameConfirmed = true,
        savedAddress = savedAddress,
        savedReference = null,
        savedNeighborhoodId = savedNeighborhoodId,
        age18ConfirmedAt = NOW - 86_400_000L,
        lgpdNoticeShownAt = NOW - 86_400_000L,
        createdAt = NOW - 86_400_000L,
        lastOrderAt = null,
        anonymizedAt = null,
    )

    fun context(
        catalog: CatalogSnapshot = this.catalog,
        settings: StoreSettings = this.settings,
        storeStatus: StoreStatus = openStatus,
        hours: List<StoreHours> = this.hours,
        neighborhoods: List<Neighborhood> = this.neighborhoods,
        customer: CustomerProfile = confirmedCustomer(),
        isNewCustomer: Boolean = false,
        openOrders: List<Order> = emptyList(),
        lastOrder: OrderWithItems? = null,
        timedOut: Boolean = false,
        reviewUndelivered: Boolean = false,
        withEmojis: Boolean = true,
        now: Long = NOW,
    ) = OrderTurnContext(
        catalog = catalog,
        settings = settings,
        storeStatus = storeStatus,
        hours = hours,
        neighborhoods = neighborhoods,
        customer = customer,
        isNewCustomer = isNewCustomer,
        openOrders = openOrders,
        lastOrder = lastOrder,
        now = now,
        zone = zone,
        timedOut = timedOut,
        reviewUndelivered = reviewUndelivered,
        withEmojis = withEmojis,
    )

    fun sampleOrder(
        id: String = "ord-14",
        orderNumber: Int = 14,
        status: OrderStatus = OrderStatus.NEW,
        paymentMethod: PaymentMethod = PaymentMethod.PIX,
        subtotalCents: Long = 6490L,
        depositTotalCents: Long = 0L,
        deliveryFeeCents: Long = 500L,
        cashChangeForCents: Long? = null,
        createdAt: Long = NOW - 60_000L,
        customerName: String = "Mariana",
        neighborhood: Neighborhood = nbVilaNova,
        address: String = "Av. Brasil, 450, ap 32",
        needsBottleExchange: Boolean = false,
    ): Order = Order(
        id = id,
        orderNumber = orderNumber,
        clientId = "c-1",
        conversationId = "wa:1",
        status = status,
        subtotalCents = subtotalCents,
        depositTotalCents = depositTotalCents,
        deliveryFeeCents = deliveryFeeCents,
        totalCents = subtotalCents + depositTotalCents + deliveryFeeCents,
        paymentMethod = paymentMethod,
        cashChangeForCents = cashChangeForCents,
        pixPrepayRequired = false,
        neighborhoodId = neighborhood.id,
        neighborhoodName = neighborhood.name,
        deliveryAddress = address,
        deliveryReference = "",
        hasLocationPin = false,
        customerNameSnapshot = customerName,
        customerPhoneSnapshot = "",
        isNewCustomer = false,
        containsAlcohol = true,
        age18ConfirmedAt = NOW - 86_400_000L,
        needsBottleExchange = needsBottleExchange,
        estimatedDeliveryLabel = "30 a 45 min",
        createdAt = createdAt,
    )

    fun orderFromDraft(
        draft: OrderDraft,
        orderNumber: Int,
        ctx: OrderTurnContext,
    ): OrderWithItems {
        val nb = ctx.neighborhoods.first { it.id == draft.neighborhoodId }
        val items = draft.items.mapIndexed { idx, item ->
            val offer = ctx.catalog.offer(item.productId, item.variantId, item.temperature)!!
            val lineTotal = offer.unitPriceCents * item.quantity
            val depTotal = if (offer.variant.hasReturnableDeposit && draft.customerBringsDeposit == false) {
                offer.depositUnitCents * item.quantity
            } else {
                0L
            }
            OrderItem(
                id = "${draft.orderKey}-i$idx",
                orderId = draft.orderKey,
                productId = offer.product.id,
                variantId = offer.variant.id,
                productNameSnapshot = offer.product.name,
                variantLabelSnapshot = offer.variant.label,
                temperature = offer.temperature,
                quantity = item.quantity,
                unitPriceCents = offer.unitPriceCents,
                lineTotalCents = lineTotal,
                isAlcoholicSnapshot = offer.product.isAlcoholic,
                hasReturnableDepositSnapshot = offer.variant.hasReturnableDeposit,
                customerBringsDeposit = if (offer.variant.hasReturnableDeposit) draft.customerBringsDeposit else null,
                depositUnitCentsSnapshot = offer.depositUnitCents,
                depositLineTotalCents = depTotal,
            )
        }
        val subtotal = items.sumOf { it.lineTotalCents }
        val deposit = items.sumOf { it.depositLineTotalCents }
        val total = subtotal + deposit + nb.deliveryFeeCents
        val order = Order(
            id = draft.orderKey,
            orderNumber = orderNumber,
            clientId = draft.clientId,
            conversationId = draft.conversationId,
            status = OrderStatus.NEW,
            subtotalCents = subtotal,
            depositTotalCents = deposit,
            deliveryFeeCents = nb.deliveryFeeCents,
            totalCents = total,
            paymentMethod = draft.paymentMethod,
            cashChangeForCents = draft.cashChangeForCents,
            pixPrepayRequired = ctx.settings.newNumberPixFirst && ctx.isNewCustomer,
            neighborhoodId = nb.id,
            neighborhoodName = nb.name,
            deliveryAddress = draft.deliveryAddress,
            deliveryReference = draft.deliveryReference,
            hasLocationPin = draft.hasLocationPin,
            customerNameSnapshot = ctx.customer.name,
            customerPhoneSnapshot = ctx.customer.phone,
            isNewCustomer = ctx.isNewCustomer,
            containsAlcohol = items.any { it.isAlcoholicSnapshot },
            age18ConfirmedAt = ctx.customer.age18ConfirmedAt,
            needsBottleExchange = items.any { it.hasReturnableDepositSnapshot } && draft.customerBringsDeposit == true,
            estimatedDeliveryLabel = ctx.settings.estimatedDeliveryLabel,
            createdAt = ctx.now,
        )
        return OrderWithItems(order, items)
    }
}

class OrderStateMachineTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "key-${++keyCounter}" }
    private val formatter = OrderReplyFormatter(withEmojis = true)

    private fun startState() = OrderConversationState(orderKey = "key-0")

    @Test
    fun `apagar beats status`() {
        val openOrder = AdegaTestFixture.sampleOrder(orderNumber = 14, status = OrderStatus.ACCEPTED)
        val ctx = AdegaTestFixture.context(
            storeStatus = AdegaTestFixture.closedStatus,
            openOrders = listOf(openOrder),
            timedOut = true,
        )
        val state = startState().copy(step = OrderStep.MAIN_MENU)

        val apagar = machine.handle(state, OrderInput("APAGAR"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.LGPD_CONFIRM, apagar.next.step)
        assertEquals(OrderReply.LgpdConfirm, apagar.reply)

        // Também confirma exclusão mesmo com a loja fechada
        val confirmed = machine.handle(
            apagar.next,
            OrderInput("1"),
            ctx.copy(timedOut = false),
        ) as OrderDecision.Reply
        assertEquals(OrderStep.START, confirmed.next.step)
        assertEquals(OrderReply.LgpdDeleted(openOrderNumber = 14), confirmed.reply)
        assertEquals(listOf(OrderEffect.EraseCustomer), confirmed.effects)
    }

    @Test
    fun `loja works in quantity step and sends one handoff`() {
        val ctx = AdegaTestFixture.context()
        val line = toCartLine(AdegaTestFixture.catalog.offer("p-skol-litrao", "v-skol-1l", Temperature.COLD)!!)
        val inQuantity = startState().copy(step = OrderStep.QUANTITY, cart = listOf(line))

        val decision = machine.handle(inQuantity, OrderInput("loja"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, decision.next.step)
        assertEquals(OrderReply.HandoffHuman("Adega do Zé"), decision.reply)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), decision.effects)
        assertFalse(decision.unrecognizedInput)
    }

    @Test
    fun `zero returns to main menu keeping minor flag`() {
        val minorCustomer = AdegaTestFixture.newCustomer().copy(name = "Pedro", nameConfirmed = true)
        val ctx = AdegaTestFixture.context(customer = minorCustomer)
        val askAge = startState().copy(step = OrderStep.ASK_AGE_18, firstContact = true)

        val under18 = machine.handle(askAge, OrderInput("2"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.CATEGORY, under18.next.step)
        assertTrue(under18.next.minorThisSession)
        val restricted = under18.reply as OrderReply.MinorRestricted
        assertEquals(listOf("Refrigerantes e Águas", "Gelo e Carvão", "Petiscos"), restricted.categories)

        // Manda 0 → volta ao menu principal mantendo minorThisSession = true
        val toMenu = machine.handle(under18.next, OrderInput("0"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, toMenu.next.step)
        assertTrue(toMenu.next.minorThisSession)

        // Escolhe 1 (Fazer pedido) → continua sem ver álcool
        val backToCatalog = machine.handle(toMenu.next, OrderInput("1"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.CATEGORY, backToCatalog.next.step)
        assertTrue(backToCatalog.next.minorThisSession)
        val categoriesReply = backToCatalog.reply as OrderReply.ChooseCategory
        assertEquals(listOf("Refrigerantes e Águas", "Gelo e Carvão", "Petiscos"), categoriesReply.categories)
        assertNull(categoriesReply.alcoholCutoff)

        // Quando a conversa expira (timedOut), minorThisSession zera e volta a perguntar 18+
        val expired = machine.handle(backToCatalog.next, OrderInput("oi"), ctx.copy(timedOut = true)) as OrderDecision.Reply
        assertEquals(OrderStep.ASK_AGE_18, expired.next.step)
        assertFalse(expired.next.minorThisSession)
    }

    @Test
    fun `handoff is silent afterwards`() {
        val ctx = AdegaTestFixture.context()
        val handoff = machine.handle(startState().copy(step = OrderStep.MAIN_MENU), OrderInput("4"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, handoff.next.step)
        assertEquals(OrderReply.HandoffHuman("Adega do Zé"), handoff.reply)

        // Qualquer entrada depois fica em silêncio absoluto (mesmo APAGAR, STATUS, mídia ou 0)
        for (input in listOf(OrderInput("oi"), OrderInput("0"), OrderInput("STATUS"), OrderInput("APAGAR"), OrderInput("", MediaKind.AUDIO))) {
            val silent = machine.handle(handoff.next, input, ctx) as OrderDecision.Reply
            assertEquals(OrderStep.HANDOFF, silent.next.step)
            assertNull(silent.reply)
            assertTrue(silent.effects.isEmpty())
            assertFalse(silent.unrecognizedInput)
        }

        // Devolução pelo dono volta para START com orderKey novo
        val resumed = machine.resumed(handoff.next)
        assertEquals(OrderStep.START, resumed.step)
        assertNotEquals(handoff.next.orderKey, resumed.orderKey)
    }

    @Test
    fun `third invalid sends loop breaker and stops`() {
        val ctx = AdegaTestFixture.context()
        val s0 = startState().copy(step = OrderStep.MAIN_MENU)

        val d1 = machine.handle(s0, OrderInput("xyz"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, d1.next.step)
        assertEquals(1, d1.next.invalidCount)
        assertTrue(d1.unrecognizedInput)
        assertTrue(d1.reply is OrderReply.InvalidInput)

        val d2 = machine.handle(d1.next, OrderInput("???"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, d2.next.step)
        assertEquals(2, d2.next.invalidCount)
        assertTrue(d2.unrecognizedInput)
        assertTrue(d2.reply is OrderReply.InvalidInput)

        val d3 = machine.handle(d2.next, OrderInput("bla"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, d3.next.step)
        assertEquals(OrderReply.LoopBreakerHandoff("Adega do Zé"), d3.reply)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.LOOP)), d3.effects)
        assertFalse(d3.unrecognizedInput)

        val d4 = machine.handle(d3.next, OrderInput("oi"), ctx) as OrderDecision.Reply
        assertNull(d4.reply)
    }

    @Test
    fun `sticker three times`() {
        val ctx = AdegaTestFixture.context()
        val sticker = OrderInput("", MediaKind.STICKER)

        // 1ª figurinha em START com cadastro completo → MAIN_MENU, resposta curta, unrecognized = false
        val d1 = machine.handle(startState(), sticker, ctx) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, d1.next.step)
        assertTrue(d1.reply is OrderReply.MediaNotSupported)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), d1.effects)
        assertFalse(d1.unrecognizedInput)
        assertEquals(1, d1.next.mediaCount)
        assertEquals(1, d1.next.invalidCount)

        // 2ª figurinha → resposta curta, unrecognized = true
        val d2 = machine.handle(d1.next, sticker, ctx) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, d2.next.step)
        assertTrue(d2.reply is OrderReply.MediaNotSupported)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), d2.effects)
        assertTrue(d2.unrecognizedInput)
        assertEquals(2, d2.next.mediaCount)
        assertEquals(2, d2.next.invalidCount)

        // 3ª figurinha → LoopBreakerHandoff + HANDOFF + LOOP
        val d3 = machine.handle(d2.next, sticker, ctx) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, d3.next.step)
        assertEquals(OrderReply.LoopBreakerHandoff("Adega do Zé"), d3.reply)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.LOOP)), d3.effects)
        assertFalse(d3.unrecognizedInput)

        // 4ª figurinha → silêncio
        val d4 = machine.handle(d3.next, sticker, ctx) as OrderDecision.Reply
        assertNull(d4.reply)
        assertTrue(d4.effects.isEmpty())
    }

    @Test
    fun `deleted message is ignored`() {
        val ctx = AdegaTestFixture.context()
        val state = startState().copy(step = OrderStep.MAIN_MENU, invalidCount = 1)

        val decision = machine.handle(state, OrderInput("", MediaKind.DELETED), ctx) as OrderDecision.Reply
        assertEquals(state, decision.next)
        assertNull(decision.reply)
        assertTrue(decision.effects.isEmpty())
        assertFalse(decision.unrecognizedInput)
    }

    @Test
    fun `reaction message is ignored without touching counters or effects`() {
        val ctx = AdegaTestFixture.context()
        // invalidCount e mediaCount já > 0: reação não pode somar nem zerar nada (a próxima mídia real ainda conta).
        val state = startState().copy(step = OrderStep.MAIN_MENU, invalidCount = 1, mediaCount = 1)

        val decision = machine.handle(state, OrderInput("Reagiu com 👍 a: \"Oi\"", MediaKind.REACTION), ctx) as OrderDecision.Reply
        assertEquals(state, decision.next)
        assertNull(decision.reply)
        assertTrue(decision.effects.isEmpty())
        assertFalse(decision.unrecognizedInput)

        // Controle: a mesma posição com um áudio de verdade ainda soma entrada inválida e responde.
        val audio = machine.handle(state, OrderInput("", MediaKind.AUDIO), ctx) as OrderDecision.Reply
        assertTrue(audio.reply is OrderReply.MediaNotSupported)
        assertEquals(2, audio.next.invalidCount)
    }

    @Test
    fun `pix receipt only with open pix order`() {
        val pixNew = AdegaTestFixture.sampleOrder(orderNumber = 15, status = OrderStatus.NEW, paymentMethod = PaymentMethod.PIX)
        val pixOut = AdegaTestFixture.sampleOrder(orderNumber = 16, status = OrderStatus.OUT_FOR_DELIVERY, paymentMethod = PaymentMethod.PIX)
        val cashNew = AdegaTestFixture.sampleOrder(orderNumber = 17, status = OrderStatus.NEW, paymentMethod = PaymentMethod.CASH)

        // IMAGE em COMPLETE com Pix NEW → MediaPixReceipt + PIX_RECEIPT
        val ok = machine.handle(
            startState().copy(step = OrderStep.COMPLETE),
            OrderInput("", MediaKind.IMAGE),
            AdegaTestFixture.context(openOrders = listOf(pixNew)),
        ) as OrderDecision.Reply
        assertEquals(OrderReply.MediaPixReceipt(15), ok.reply)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)), ok.effects)

        // DOCUMENT em START com Pix ACCEPTED → MediaPixReceipt
        val okDoc = machine.handle(
            startState(),
            OrderInput("", MediaKind.DOCUMENT),
            AdegaTestFixture.context(openOrders = listOf(pixNew.copy(status = OrderStatus.ACCEPTED))),
        ) as OrderDecision.Reply
        assertEquals(OrderReply.MediaPixReceipt(15), okDoc.reply)

        // IMAGE com Pix OUT_FOR_DELIVERY → não é mais comprovante, cai em MediaNotSupported
        val notAllowedOut = machine.handle(
            startState().copy(step = OrderStep.COMPLETE),
            OrderInput("", MediaKind.IMAGE),
            AdegaTestFixture.context(openOrders = listOf(pixOut)),
        ) as OrderDecision.Reply
        assertTrue(notAllowedOut.reply is OrderReply.MediaNotSupported)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), notAllowedOut.effects)

        // IMAGE com pedido em DINHEIRO → MediaNotSupported
        val notAllowedCash = machine.handle(
            startState().copy(step = OrderStep.MAIN_MENU),
            OrderInput("", MediaKind.IMAGE_WITH_CAPTION),
            AdegaTestFixture.context(openOrders = listOf(cashNew)),
        ) as OrderDecision.Reply
        assertTrue(notAllowedCash.reply is OrderReply.MediaNotSupported)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), notAllowedCash.effects)

        // IMAGE no meio do CART mesmo com Pix NEW → MediaNotSupported
        val line = toCartLine(AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", Temperature.NONE)!!)
        val inCart = machine.handle(
            startState().copy(step = OrderStep.CART, cart = listOf(line)),
            OrderInput("", MediaKind.IMAGE),
            AdegaTestFixture.context(openOrders = listOf(pixNew)),
        ) as OrderDecision.Reply
        assertEquals(OrderStep.CART, inCart.next.step)
        assertTrue(inCart.reply is OrderReply.MediaNotSupported)
    }

    @Test
    fun `minor never sees alcohol`() {
        val minorCustomer = AdegaTestFixture.newCustomer().copy(name = "João", nameConfirmed = true)
        val alcoholOnlyCatalog = CatalogSnapshot(
            categories = listOf(AdegaTestFixture.catCervejas),
            products = listOf(AdegaTestFixture.pHeineken),
            variants = listOf(AdegaTestFixture.vHeinekenFardo),
        )

        val dNoItems = machine.handle(
            startState().copy(step = OrderStep.ASK_AGE_18, firstContact = true),
            OrderInput("2"),
            AdegaTestFixture.context(catalog = alcoholOnlyCatalog, customer = minorCustomer),
        ) as OrderDecision.Reply
        // Sem nada para vender a conversa fica no menu principal: o texto manda responder *4* (falar com a loja), e o 4 só vale lá.
        assertEquals(OrderStep.MAIN_MENU, dNoItems.next.step)
        assertTrue(dNoItems.next.minorThisSession)
        assertEquals(OrderReply.MinorNoItems, dNoItems.reply)

        // Com catálogo completo, vê apenas categorias sem álcool e não consegue selecionar item alcoólico
        val dWithItems = machine.handle(
            startState().copy(step = OrderStep.ASK_AGE_18, firstContact = true),
            OrderInput("2"),
            AdegaTestFixture.context(customer = minorCustomer),
        ) as OrderDecision.Reply
        assertEquals(OrderStep.CATEGORY, dWithItems.next.step)
        val reply = dWithItems.reply as OrderReply.MinorRestricted
        assertFalse(reply.categories.contains("Cervejas"))
        assertFalse(reply.categories.contains("Destilados e Combos"))
        assertEquals(listOf("Refrigerantes e Águas", "Gelo e Carvão", "Petiscos"), reply.categories)
    }

    @Test
    fun `alcohol cutoff hides alcoholic categories with banner`() {
        val ctx = AdegaTestFixture.context(
            settings = AdegaTestFixture.settings.copy(alcoholCutoffEnabled = true, alcoholEndMinute = 1380),
            storeStatus = AdegaTestFixture.cutoffStatus,
        )

        val decision = machine.handle(startState().copy(step = OrderStep.MAIN_MENU), OrderInput("1"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.CATEGORY, decision.next.step)
        val reply = decision.reply as OrderReply.ChooseCategory
        assertEquals("23:00", reply.alcoholCutoff)
        assertEquals(listOf("Refrigerantes e Águas", "Gelo e Carvão", "Petiscos"), reply.categories)
        assertFalse(decision.next.menu.any { it == "cat:cat-cervejas" || it == "cat:cat-destilados" })
    }

    @Test
    fun `closed store warns once and then stays silent for 60 minutes without pausing or handing off`() {
        val closed = AdegaTestFixture.context(storeStatus = AdegaTestFixture.closedStatus)
        val first = machine.handle(startState(), OrderInput("bom dia"), closed) as OrderDecision.Reply
        assertTrue(first.reply is OrderReply.StoreClosed)
        assertEquals(AdegaTestFixture.NOW + 3_600_000L, first.next.closedNoticeUntil)
        assertTrue("aviso novo: o coordenador grava a outbox dele", first.closedNoticeIssued)
        assertNull(first.next.closedNoticeOutboxId)

        // O aviso saiu (o coordenador gravou o id e a outbox consta como entregue).
        var state = first.next.copy(closedNoticeOutboxId = "reply:e1")
        repeat(10) { i ->
            val later = closed.copy(now = AdegaTestFixture.NOW + (i + 1) * 3_000L, closedNoticeDelivered = true)
            val d = machine.handle(state, OrderInput("texto aleatorio $i"), later) as OrderDecision.Reply
            assertNull("texto $i com aviso já dado fica em silêncio", d.reply)
            assertTrue(d.effects.isEmpty())
            assertFalse(d.unrecognizedInput)
            assertEquals(OrderStep.START, d.next.step)
            assertFalse(d.closedNoticeIssued)
            assertEquals(first.next.closedNoticeUntil, d.next.closedNoticeUntil)
            assertEquals("reply:e1", d.next.closedNoticeOutboxId)
            state = d.next
        }

        val after = machine.handle(
            state,
            OrderInput("e agora?"),
            closed.copy(now = AdegaTestFixture.NOW + 3_600_000L, closedNoticeDelivered = true),
        ) as OrderDecision.Reply
        assertTrue("no minuto 60 o aviso volta", after.reply is OrderReply.StoreClosed)
        assertEquals(AdegaTestFixture.NOW + 7_200_000L, after.next.closedNoticeUntil)
    }

    @Test
    fun `closed notice that was not delivered never silences the next text`() {
        val closed = AdegaTestFixture.context(storeStatus = AdegaTestFixture.closedStatus)
        val first = machine.handle(startState(), OrderInput("oi"), closed) as OrderDecision.Reply
        // Aviso ainda na fila, cancelado ou falho: closedNoticeDelivered = false (padrão).
        val pending = first.next.copy(closedNoticeOutboxId = "reply:e1")
        val second = machine.handle(
            pending,
            OrderInput("tem cerveja?"),
            closed.copy(now = AdegaTestFixture.NOW + 1_000L),
        ) as OrderDecision.Reply
        assertTrue(second.reply is OrderReply.StoreClosed)
        assertTrue(second.closedNoticeIssued)
        assertNull("o id antigo não vale para o aviso novo", second.next.closedNoticeOutboxId)

        // Estado salvo antes de existir o id (só com a janela): também lê como não entregue.
        val legacy = startState().copy(closedNoticeUntil = AdegaTestFixture.NOW + 3_600_000L)
        val third = machine.handle(legacy, OrderInput("oi"), closed.copy(now = AdegaTestFixture.NOW + 1_000L)) as OrderDecision.Reply
        assertTrue(third.reply is OrderReply.StoreClosed)
    }

    @Test
    fun `closed notice window ends at the next opening when it comes before 60 minutes`() {
        val reopensAt = java.time.Instant.ofEpochMilli(AdegaTestFixture.NOW + 600_000L).atZone(AdegaTestFixture.zone)
        val closed = AdegaTestFixture.context(
            storeStatus = AdegaTestFixture.closedStatus.copy(
                closedReason = StoreClosedReason.OUTSIDE_HOURS,
                nextOpeningAt = reopensAt,
            ),
        )
        val first = machine.handle(startState(), OrderInput("oi"), closed) as OrderDecision.Reply
        assertEquals(AdegaTestFixture.NOW + 600_000L, first.next.closedNoticeUntil)
        // A loja abriu e fechou de novo sem este cliente escrever: passou da abertura, avisa outra vez.
        val again = machine.handle(
            first.next.copy(closedNoticeOutboxId = "reply:e1"),
            OrderInput("oi"),
            closed.copy(now = AdegaTestFixture.NOW + 11 * 60_000L, closedNoticeDelivered = true),
        ) as OrderDecision.Reply
        assertTrue(again.reply is OrderReply.StoreClosed)
    }

    @Test
    fun `a turn with the store open clears the closed notice and the next closing warns again`() {
        val closed = AdegaTestFixture.context(storeStatus = AdegaTestFixture.closedStatus)
        val warned = (machine.handle(startState(), OrderInput("oi"), closed) as OrderDecision.Reply).next
            .copy(closedNoticeOutboxId = "reply:e1")
        val open = machine.handle(
            warned,
            OrderInput("oi"),
            AdegaTestFixture.context(now = AdegaTestFixture.NOW + 60_000L),
        ) as OrderDecision.Reply
        assertTrue(open.reply is OrderReply.MainMenu)
        assertNull(open.next.closedNoticeUntil)
        assertNull(open.next.closedNoticeOutboxId)
        val closedAgain = machine.handle(
            open.next,
            OrderInput("oi"),
            closed.copy(now = AdegaTestFixture.NOW + 120_000L),
        ) as OrderDecision.Reply
        assertTrue(closedAgain.reply is OrderReply.StoreClosed)
    }

    @Test
    fun `silent closed store still applies the effects of the turn and keeps the window on other replies`() {
        val closed = AdegaTestFixture.context(storeStatus = AdegaTestFixture.closedStatus)
        val warned = startState().copy(
            closedNoticeUntil = AdegaTestFixture.NOW + 3_600_000L,
            closedNoticeOutboxId = "reply:e1",
        )
        val delivered = closed.copy(now = AdegaTestFixture.NOW + 1_000L, closedNoticeDelivered = true)

        val age = machine.handle(warned.copy(step = OrderStep.ASK_AGE_18), OrderInput("1"), delivered) as OrderDecision.Reply
        assertNull(age.reply)
        assertEquals(listOf(OrderEffect.ConfirmAge18), age.effects)
        assertEquals(warned.closedNoticeUntil, age.next.closedNoticeUntil)
        assertEquals(warned.closedNoticeOutboxId, age.next.closedNoticeOutboxId)

        val human = machine.handle(warned, OrderInput("loja"), delivered) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, human.next.step)
        assertEquals(warned.closedNoticeUntil, human.next.closedNoticeUntil)
        assertEquals(warned.closedNoticeOutboxId, human.next.closedNoticeOutboxId)
    }

    @Test
    fun `store closed after age answer`() {
        val customer = AdegaTestFixture.newCustomer().copy(name = "Lucas", nameConfirmed = true)
        val ctx = AdegaTestFixture.context(storeStatus = AdegaTestFixture.closedStatus, customer = customer)

        val decision = machine.handle(
            startState().copy(step = OrderStep.ASK_AGE_18, firstContact = true),
            OrderInput("1"),
            ctx,
        ) as OrderDecision.Reply
        assertEquals(OrderStep.START, decision.next.step)
        assertEquals(listOf(OrderEffect.ConfirmAge18), decision.effects)
        assertEquals(OrderReply.StoreClosed("todos os dias, das 15:00 às 03:00"), decision.reply)
    }

    @Test
    fun `first message never becomes the name`() {
        val ctx = AdegaTestFixture.context(customer = AdegaTestFixture.newCustomer(), isNewCustomer = true)

        // Mesmo que o cliente já mande "Lucas" na 1ª mensagem, nunca vira nome
        val first = machine.handle(startState(), OrderInput("Lucas"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.ASK_NAME, first.next.step)
        assertTrue(first.next.firstContact)
        assertEquals(OrderReply.AskName("Adega do Zé"), first.reply)
        assertEquals(listOf(OrderEffect.MarkLgpdNoticeShown), first.effects)

        // Só na 2ª mensagem o nome é confirmado
        val second = machine.handle(first.next, OrderInput("Lucas"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.ASK_AGE_18, second.next.step)
        assertEquals(OrderReply.AskAge18("Lucas"), second.reply)
        assertEquals(listOf(OrderEffect.ConfirmName("Lucas")), second.effects)
    }

    @Test
    fun `out of stock item chosen shows refreshed list`() {
        val ctxOpen = AdegaTestFixture.context()
        val cats = machine.handle(startState().copy(step = OrderStep.MAIN_MENU), OrderInput("1"), ctxOpen) as OrderDecision.Reply
        val products = machine.handle(cats.next, OrderInput("1"), ctxOpen) as OrderDecision.Reply
        assertEquals(OrderStep.PRODUCT, products.next.step)
        assertEquals("prod:p-heineken", products.next.menu[0])

        // Dono marca Heineken como em falta entre os dois turnos
        val updatedCatalog = AdegaTestFixture.catalog.copy(
            products = AdegaTestFixture.catalog.products.map {
                if (it.id == "p-heineken") it.copy(inStock = false) else it
            },
        )
        val refreshed = machine.handle(
            products.next,
            OrderInput("1"),
            ctxOpen.copy(catalog = updatedCatalog),
        ) as OrderDecision.Reply
        assertEquals(OrderStep.PRODUCT, refreshed.next.step)
        val reply = refreshed.reply as OrderReply.ChooseProduct
        assertEquals("Heineken", reply.outOfStockItem)
        assertEquals(3, reply.offers.size)
        assertEquals("Brahma", reply.offers[0].label)
        assertEquals("prod:p-brahma", refreshed.next.menu[0])
    }

    @Test
    fun `status shows latest open order and keeps cart with resume hint`() {
        val older = AdegaTestFixture.sampleOrder(id = "o-1", orderNumber = 10, status = OrderStatus.ACCEPTED, createdAt = 1000L)
        val newer = AdegaTestFixture.sampleOrder(id = "o-2", orderNumber = 11, status = OrderStatus.OUT_FOR_DELIVERY, createdAt = 2000L)
        val line = toCartLine(AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", Temperature.NONE)!!)
        val inCart = startState().copy(step = OrderStep.CART, cart = listOf(line), menu = listOf("cat:cat-cervejas"))

        val decision = machine.handle(
            inCart,
            OrderInput("cadê meu pedido?"),
            AdegaTestFixture.context(storeStatus = AdegaTestFixture.closedStatus, openOrders = listOf(older, newer)),
        ) as OrderDecision.Reply
        assertEquals(OrderStep.CART, decision.next.step)
        assertEquals(inCart.cart, decision.next.cart)
        assertEquals(inCart.menu, decision.next.menu)
        val reply = decision.reply as OrderReply.OrderStatusReply
        assertEquals(11, reply.orderNumber)
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, reply.status)
        assertTrue(reply.resumeHint)
        assertFalse("com loja fechada não promete *0* para o menu", reply.menuHint)
        assertFalse(formatter.format(reply).contains("*0*"))
        assertTrue(formatter.format(reply).endsWith("Seu carrinho continua salvo."))
        assertEquals(
            listOf(
                OrderStatusLine(
                    orderNumber = 10,
                    status = OrderStatus.ACCEPTED,
                    paymentMethod = PaymentMethod.PIX,
                    totalCents = 6990L,
                    eta = "30 a 45 min",
                    deliveredAt = null,
                ),
            ),
            reply.others,
        )

        // Com a loja aberta, o carrinho salvo oferece continuar ou *0* para o menu.
        val openDecision = machine.handle(
            inCart,
            OrderInput("STATUS"),
            AdegaTestFixture.context(storeStatus = AdegaTestFixture.openStatus, openOrders = listOf(newer)),
        ) as OrderDecision.Reply
        val openReply = openDecision.reply as OrderReply.OrderStatusReply
        assertTrue(openReply.resumeHint)
        assertTrue(openReply.menuHint)
        assertTrue(formatter.format(openReply).contains("*0* para o menu"))
    }

    @Test
    fun `status lists all open orders newest first and excludes delivered or cancelled`() {
        val firstOpen = AdegaTestFixture.sampleOrder(
            id = "o-1",
            orderNumber = 1,
            status = OrderStatus.OUT_FOR_DELIVERY,
            paymentMethod = PaymentMethod.PIX,
            subtotalCents = 8490L,
            deliveryFeeCents = 500L,
            createdAt = 1000L,
        )
        val secondOpen = AdegaTestFixture.sampleOrder(
            id = "o-2",
            orderNumber = 2,
            status = OrderStatus.ACCEPTED,
            paymentMethod = PaymentMethod.CARD,
            subtotalCents = 44_140L,
            deliveryFeeCents = 500L,
            createdAt = 2000L,
        )
        val delivered = AdegaTestFixture.sampleOrder(
            id = "o-3",
            orderNumber = 3,
            status = OrderStatus.DELIVERED,
            createdAt = 3000L,
        )
        val cancelled = AdegaTestFixture.sampleOrder(
            id = "o-4",
            orderNumber = 4,
            status = OrderStatus.CANCELLED,
            createdAt = 4000L,
        )
        val ctx = AdegaTestFixture.context(
            openOrders = listOf(firstOpen, delivered, secondOpen, cancelled),
        )

        for (input in listOf(OrderInput("Status"), OrderInput("3"))) {
            val decision = machine.handle(
                startState().copy(step = OrderStep.MAIN_MENU),
                input,
                ctx,
            ) as OrderDecision.Reply
            assertEquals(OrderStep.MAIN_MENU, decision.next.step)
            val reply = decision.reply as OrderReply.OrderStatusReply
            assertEquals(2, reply.orderNumber)
            assertEquals(OrderStatus.ACCEPTED, reply.status)
            assertEquals(PaymentMethod.CARD, reply.paymentMethod)
            assertEquals(44_640L, reply.totalCents)
            assertFalse(reply.resumeHint)
            assertTrue(reply.menuHint)
            assertEquals(
                listOf(
                    OrderStatusLine(
                        orderNumber = 1,
                        status = OrderStatus.OUT_FOR_DELIVERY,
                        paymentMethod = PaymentMethod.PIX,
                        totalCents = 8990L,
                        eta = "30 a 45 min",
                        deliveredAt = null,
                    ),
                ),
                reply.others,
            )
        }
    }

    @Test
    fun `status then zero returns to main menu when store is open and registration is complete`() {
        val openOrder = AdegaTestFixture.sampleOrder(id = "o-1", orderNumber = 1, status = OrderStatus.ACCEPTED)
        val ctx = AdegaTestFixture.context(openOrders = listOf(openOrder))

        val initialStates = listOf(
            startState() to OrderInput("Status"),
            startState().copy(step = OrderStep.COMPLETE) to OrderInput("Status"),
            startState().copy(step = OrderStep.MAIN_MENU) to OrderInput("3"),
            startState().copy(step = OrderStep.CATEGORY, menu = listOf("cat:cat-cervejas")) to OrderInput("Status"),
        )
        for ((initial, statusInput) in initialStates) {
            val statusDecision = machine.handle(initial, statusInput, ctx) as OrderDecision.Reply
            val statusReply = statusDecision.reply as OrderReply.OrderStatusReply
            assertFalse(statusReply.resumeHint)
            assertTrue("Esperava menuHint = true após STATUS em ${initial.step}", statusReply.menuHint)
            assertTrue(formatter.format(statusReply).endsWith("Para voltar ao menu, responda *0*."))

            val backToMenu = machine.handle(statusDecision.next, OrderInput("0"), ctx) as OrderDecision.Reply
            assertEquals(OrderStep.MAIN_MENU, backToMenu.next.step)
            assertEquals(OrderReply.MainMenu("Rafael", expired = false), backToMenu.reply)
            val menuText = formatter.format(backToMenu.reply!!)
            assertTrue(menuText.contains("1️⃣ *Fazer pedido*"))
            assertTrue(menuText.contains("2️⃣ *Repetir último pedido*"))
            assertTrue(menuText.contains("3️⃣ *Meu pedido* (status)"))
            assertTrue(menuText.contains("4️⃣ *Falar com a loja*"))
        }
    }

    @Test
    fun `status omits back to menu hint when zero would not open main menu`() {
        val openOrder = AdegaTestFixture.sampleOrder(id = "o-1", orderNumber = 1, status = OrderStatus.OUT_FOR_DELIVERY)

        // 1) Loja fechada: "0" avisa loja fechada, não abre o menu principal.
        val closedCtx = AdegaTestFixture.context(
            storeStatus = AdegaTestFixture.closedStatus,
            openOrders = listOf(openOrder),
        )
        val closedStatus = machine.handle(
            startState().copy(step = OrderStep.MAIN_MENU),
            OrderInput("Status"),
            closedCtx,
        ) as OrderDecision.Reply
        val closedReply = closedStatus.reply as OrderReply.OrderStatusReply
        assertFalse(closedReply.resumeHint)
        assertFalse(closedReply.menuHint)
        assertFalse(formatter.format(closedReply).contains("responda *0*"))
        val zeroWhenClosed = machine.handle(closedStatus.next, OrderInput("0"), closedCtx) as OrderDecision.Reply
        assertTrue(zeroWhenClosed.reply is OrderReply.StoreClosed)

        // 2) Cadastro sem nome confirmado: "0" pede o nome, não abre o menu principal.
        val noNameCtx = AdegaTestFixture.context(
            customer = AdegaTestFixture.newCustomer(),
            openOrders = listOf(openOrder),
        )
        val noNameStatus = machine.handle(startState(), OrderInput("Status"), noNameCtx) as OrderDecision.Reply
        val noNameReply = noNameStatus.reply as OrderReply.OrderStatusReply
        assertFalse(noNameReply.menuHint)
        val zeroNoName = machine.handle(noNameStatus.next, OrderInput("0"), noNameCtx) as OrderDecision.Reply
        assertTrue(zeroNoName.reply is OrderReply.AskName)

        // 3) Cadastro sem 18+ e sem minorThisSession: "0" pergunta 18+, não abre o menu principal.
        val noAgeCustomer = AdegaTestFixture.newCustomer().copy(name = "Pedro", nameConfirmed = true)
        val noAgeCtx = AdegaTestFixture.context(
            customer = noAgeCustomer,
            openOrders = listOf(openOrder),
        )
        val noAgeStatus = machine.handle(startState(), OrderInput("Status"), noAgeCtx) as OrderDecision.Reply
        val noAgeReply = noAgeStatus.reply as OrderReply.OrderStatusReply
        assertFalse(noAgeReply.menuHint)
        val zeroNoAge = machine.handle(noAgeStatus.next, OrderInput("0"), noAgeCtx) as OrderDecision.Reply
        assertTrue(zeroNoAge.reply is OrderReply.AskAge18)

        // 4) Menor nesta sessão com nome confirmado e loja aberta: "0" leva ao menu principal mantendo minorThisSession.
        val minorState = startState().copy(step = OrderStep.CATEGORY, minorThisSession = true)
        val minorStatus = machine.handle(minorState, OrderInput("Status"), noAgeCtx) as OrderDecision.Reply
        val minorReply = minorStatus.reply as OrderReply.OrderStatusReply
        assertTrue(minorReply.menuHint)
        val zeroMinor = machine.handle(minorStatus.next, OrderInput("0"), noAgeCtx) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, zeroMinor.next.step)
        assertTrue(zeroMinor.next.minorThisSession)
        assertEquals(OrderReply.MainMenu("Pedro", expired = false), zeroMinor.reply)

        // 5) Loja fechada + carrinho salvo: não promete *0* no RESUME_HINT porque "0" devolve loja fechada.
        val line = toCartLine(AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", Temperature.NONE)!!)
        val closedCartState = startState().copy(step = OrderStep.CART, cart = listOf(line))
        assertFalse(menuResetOpensMainMenu(closedCartState, closedCtx))
        val closedCartStatus = machine.handle(closedCartState, OrderInput("Status"), closedCtx) as OrderDecision.Reply
        val closedCartReply = closedCartStatus.reply as OrderReply.OrderStatusReply
        assertTrue(closedCartReply.resumeHint)
        assertFalse(closedCartReply.menuHint)
        val closedCartText = formatter.format(closedCartReply)
        assertTrue(closedCartText.contains("Seu carrinho continua salvo."))
        assertFalse(closedCartText.contains("*0*"))
        val zeroClosedCart = machine.handle(closedCartStatus.next, OrderInput("0"), closedCtx) as OrderDecision.Reply
        assertTrue(zeroClosedCart.reply is OrderReply.StoreClosed)
    }

    @Test
    fun `timeout clears cart and sets expired intro`() {
        val line = toCartLine(AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", Temperature.NONE)!!)
        val inCart = startState().copy(step = OrderStep.CART, cart = listOf(line))
        val ctx = AdegaTestFixture.context(timedOut = true)

        val decision = machine.handle(inCart, OrderInput("1"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, decision.next.step)
        assertTrue(decision.next.cart.isEmpty())
        assertNotEquals(inCart.orderKey, decision.next.orderKey)
        assertEquals(OrderReply.MainMenu("Rafael", expired = true), decision.reply)

        // Em COMPLETE, nova mensagem comum limpa e abre MainMenu sem intro expired
        val afterComplete = machine.handle(
            startState().copy(step = OrderStep.COMPLETE),
            OrderInput("Oi"),
            AdegaTestFixture.context(timedOut = false),
        ) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, afterComplete.next.step)
        assertEquals(OrderReply.MainMenu("Rafael", expired = false), afterComplete.reply)
    }

    @Test
    fun `roteiro example a full flow produces exact sequence of steps and replies`() {
        var customer = AdegaTestFixture.newCustomer(clientId = "c-lucas")
        fun ctx() = AdegaTestFixture.context(customer = customer, isNewCustomer = true, withEmojis = true)
        var state = OrderConversationState(orderKey = "order-14")

        fun step(text: String): OrderDecision {
            val decision = machine.handle(state, OrderInput(text), ctx())
            if (decision is OrderDecision.Reply) {
                state = decision.next
                for (effect in decision.effects) {
                    when (effect) {
                        is OrderEffect.ConfirmName -> customer = customer.copy(name = effect.name, nameConfirmed = true)
                        OrderEffect.ConfirmAge18 -> customer = customer.copy(age18ConfirmedAt = AdegaTestFixture.NOW)
                        OrderEffect.MarkLgpdNoticeShown -> customer = customer.copy(lgpdNoticeShownAt = AdegaTestFixture.NOW)
                        else -> Unit
                    }
                }
            }
            return decision
        }

        // #1 Oi, boa noite → ASK_NAME
        val r1 = step("Oi, boa noite") as OrderDecision.Reply
        assertEquals(OrderStep.ASK_NAME, state.step)
        assertEquals(OrderReply.AskName("Adega do Zé"), r1.reply)

        // #2 Lucas → ASK_AGE_18
        val r2 = step("Lucas") as OrderDecision.Reply
        assertEquals(OrderStep.ASK_AGE_18, state.step)
        assertEquals(OrderReply.AskAge18("Lucas"), r2.reply)

        // #3 1 → CATEGORY (primeiro contato: "Tudo certo, *Lucas*!")
        val r3 = step("1") as OrderDecision.Reply
        assertEquals(OrderStep.CATEGORY, state.step)
        assertTrue(formatter.format(r3.reply!!).startsWith("Tudo certo, *Lucas*! 🍻"))

        // #4 1 (Cervejas) → PRODUCT (1 linha por produto)
        val r4 = step("1") as OrderDecision.Reply
        assertEquals(OrderStep.PRODUCT, state.step)
        assertTrue(formatter.format(r4.reply!!).startsWith("*Cervejas*"))
        assertTrue(formatter.format(r4.reply!!).contains("1️⃣ Heineken — a partir de R$ 59,90"))

        // #5 1 (Heineken) → TEMPERATURE (1 embalagem, 2 temperaturas)
        val r5Temp = step("1") as OrderDecision.Reply
        assertEquals(OrderStep.TEMPERATURE, state.step)
        assertTrue(formatter.format(r5Temp.reply!!).contains("Gelada ou natural?"))

        // #6 1 (Gelada) → QUANTITY
        val r5Qty = step("1") as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, state.step)
        assertTrue(formatter.format(r5Qty.reply!!).contains("R$ 64,90 cada"))

        // #7 1 (1 unidade) → CART
        val r5 = step("1") as OrderDecision.Reply
        assertEquals(OrderStep.CART, state.step)
        assertTrue(formatter.format(r5.reply!!).contains("🛒 *Adicionado: 1x Heineken 350 ml (fardo c/ 12) · gelada*"))

        // #8 7 (Gelo e Carvão) → PRODUCT
        val r6 = step("7") as OrderDecision.Reply
        assertEquals(OrderStep.PRODUCT, state.step)
        assertTrue(formatter.format(r6.reply!!).startsWith("*Gelo e Carvão*"))

        // #9 1 (Gelo filtrado — 1 embalagem, sem temperatura) → QUANTITY
        val r7Qty = step("1") as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, state.step)
        assertTrue(formatter.format(r7Qty.reply!!).contains("R$ 22,00 cada"))

        // #10 1 (1 unidade) → CART
        val r7 = step("1") as OrderDecision.Reply
        assertEquals(OrderStep.CART, state.step)
        assertEquals(8690L, state.subtotalCents)
        assertTrue(formatter.format(r7.reply!!).contains("*Subtotal:* R$ 86,90"))

        // #8 1 (Fechar pedido) → NEIGHBORHOOD (sem casco, sem endereço salvo)
        val r8 = step("1") as OrderDecision.Reply
        assertEquals(OrderStep.NEIGHBORHOOD, state.step)
        assertTrue(formatter.format(r8.reply!!).contains("1️⃣ Centro — taxa R$ 5,00"))

        // #9 1 (Centro) → ADDRESS_TEXT
        val r9 = step("1") as OrderDecision.Reply
        assertEquals(OrderStep.ADDRESS_TEXT, state.step)
        assertEquals(OrderReply.AskAddressText("Centro"), r9.reply)

        // #10 Rua das Flores, 120, portão azul → PAYMENT
        val r10 = step("Rua das Flores, 120, portão azul") as OrderDecision.Reply
        assertEquals(OrderStep.PAYMENT, state.step)
        assertTrue(formatter.format(r10.reply!!).contains("*Total com entrega:* R$ 91,90"))

        // #11 4 (Dinheiro preciso de troco) → CHANGE
        val r11 = step("4") as OrderDecision.Reply
        assertEquals(OrderStep.CHANGE, state.step)
        assertEquals(OrderReply.AskChange(9190L), r11.reply)

        // #12 100 → REVIEW (exibição do resumo gera nova orderKey)
        val r12 = step("100") as OrderDecision.Reply
        assertEquals(OrderStep.REVIEW, state.step)
        assertNotEquals("order-14", state.orderKey)
        val reviewKey = state.orderKey
        val reviewText = formatter.format(r12.reply!!)
        assertTrue(reviewText.contains("*Total:* R$ 91,90"))
        assertTrue(reviewText.contains("*Troco para:* R$ 100,00 (levar R$ 8,10)"))
        assertTrue(reviewText.contains("*Endereço:* Rua das Flores, 120, portão azul — Centro"))

        // #13 1 → PlaceOrder → afterOrder(Created #14) → COMPLETE
        val place = step("1") as OrderDecision.PlaceOrder
        assertEquals(reviewKey, place.draft.orderKey)
        assertEquals(9190L, place.draft.expectedTotalCents)
        assertEquals(10_000L, place.draft.cashChangeForCents)
        val created = AdegaTestFixture.orderFromDraft(place.draft, orderNumber = 14, ctx = ctx())
        val r13 = machine.afterOrder(place.state, place.draft, CreateOrderResult.Created(created), ctx())
        assertEquals(OrderStep.COMPLETE, r13.next.step)
        assertTrue(r13.isConfirmation)
        assertEquals(reviewKey, r13.orderId)
        val confirmedText = formatter.format(r13.reply!!)
        assertTrue(confirmedText.startsWith("✅ *Pedido #14 recebido, Lucas!*"))
        assertTrue(confirmedText.contains("*Total:* R$ 91,90 (Dinheiro)"))
        assertTrue(confirmedText.contains("*Troco para:* R$ 100,00 (levar R$ 8,10)"))
    }

    @Test
    fun `roteiro example b full flow produces exact sequence of steps and replies`() {
        val mariana = AdegaTestFixture.confirmedCustomer(
            clientId = "c-mariana",
            name = "Mariana",
            savedAddress = "Av. Brasil, 450, ap 32",
            savedNeighborhoodId = AdegaTestFixture.nbVilaNova.id,
        )
        val pastOrder = OrderWithItems(
            order = AdegaTestFixture.sampleOrder(
                id = "ord-old",
                orderNumber = 9,
                status = OrderStatus.DELIVERED,
                subtotalCents = 9890L,
                deliveryFeeCents = 700L,
            ),
            items = listOf(
                OrderItem(
                    id = "oi-1",
                    orderId = "ord-old",
                    productId = AdegaTestFixture.pComboGin.id,
                    variantId = AdegaTestFixture.vComboGin.id,
                    productNameSnapshot = AdegaTestFixture.pComboGin.name,
                    variantLabelSnapshot = AdegaTestFixture.vComboGin.label,
                    temperature = Temperature.NONE,
                    quantity = 1,
                    unitPriceCents = 8990L,
                    lineTotalCents = 8990L,
                    isAlcoholicSnapshot = true,
                    hasReturnableDepositSnapshot = false,
                    customerBringsDeposit = null,
                    depositUnitCentsSnapshot = 0L,
                    depositLineTotalCents = 0L,
                ),
                OrderItem(
                    id = "oi-2",
                    orderId = "ord-old",
                    productId = AdegaTestFixture.pAguaTonica.id,
                    variantId = AdegaTestFixture.vTonica15L.id,
                    productNameSnapshot = AdegaTestFixture.pAguaTonica.name,
                    variantLabelSnapshot = AdegaTestFixture.vTonica15L.label,
                    temperature = Temperature.COLD,
                    quantity = 1,
                    unitPriceCents = 900L,
                    lineTotalCents = 900L,
                    isAlcoholicSnapshot = false,
                    hasReturnableDepositSnapshot = false,
                    customerBringsDeposit = null,
                    depositUnitCentsSnapshot = 0L,
                    depositLineTotalCents = 0L,
                ),
            ),
        )
        val ctx = AdegaTestFixture.context(customer = mariana, isNewCustomer = false, lastOrder = pastOrder)
        var state = OrderConversationState(orderKey = "order-15")

        val r1 = machine.handle(state, OrderInput("Oi"), ctx) as OrderDecision.Reply
        state = r1.next
        assertEquals(OrderStep.MAIN_MENU, state.step)
        assertEquals(OrderReply.MainMenu("Mariana"), r1.reply)

        val r2 = machine.handle(state, OrderInput("2"), ctx) as OrderDecision.Reply
        state = r2.next
        assertEquals(OrderStep.REPEAT_ADDRESS, state.step)
        assertTrue(formatter.format(r2.reply!!).contains("• 1x Combo Gin + Energético 2 L + Gelo de Coco — R$ 89,90"))

        val r3 = machine.handle(state, OrderInput("1"), ctx) as OrderDecision.Reply
        state = r3.next
        assertEquals(OrderStep.PAYMENT, state.step)
        assertTrue(state.addressLocked)
        assertTrue(formatter.format(r3.reply!!).contains("*Total com entrega:* R$ 105,90"))

        val r4 = machine.handle(state, OrderInput("1"), ctx) as OrderDecision.Reply
        state = r4.next
        assertEquals(OrderStep.REVIEW, state.step)
        assertTrue(formatter.format(r4.reply!!).contains("*Pagamento:* Pix (a chave vai na confirmação)"))

        val place = machine.handle(state, OrderInput("1"), ctx) as OrderDecision.PlaceOrder
        assertEquals(10_590L, place.draft.expectedTotalCents)
        val created = AdegaTestFixture.orderFromDraft(place.draft, orderNumber = 15, ctx = ctx)
        val r5 = machine.afterOrder(place.state, place.draft, CreateOrderResult.Created(created), ctx)
        assertEquals(OrderStep.COMPLETE, r5.next.step)
        val text = formatter.format(r5.reply!!)
        assertTrue(text.startsWith("✅ *Pedido #15 recebido, Mariana!*"))
        assertTrue(text.contains("💸 *Chave Pix:* 12.345.678/0001-90 (Adega do Zé Ltda)"))
    }

    @Test
    fun `roteiro example c full flow produces exact sequence of steps and replies`() {
        val rafael = AdegaTestFixture.confirmedCustomer(clientId = "c-rafael", name = "Rafael")
        val ctx = AdegaTestFixture.context(customer = rafael, isNewCustomer = false)
        var state = OrderConversationState(orderKey = "order-16")

        // #1 Áudio em START → MediaNotSupported + MAIN_MENU
        val r1 = machine.handle(state, OrderInput("🎤 Mensagem de voz (0:12)", MediaKind.AUDIO), ctx) as OrderDecision.Reply
        state = r1.next
        assertEquals(OrderStep.MAIN_MENU, state.step)
        assertTrue(r1.reply is OrderReply.MediaNotSupported)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), r1.effects)

        // #2 1 → CATEGORY
        val r2 = machine.handle(state, OrderInput("1"), ctx) as OrderDecision.Reply
        state = r2.next
        assertEquals(OrderStep.CATEGORY, state.step)
        assertTrue(formatter.format(r2.reply!!).startsWith("🍻 *Cardápio — Adega do Zé*"))

        // #3 1 → PRODUCT (Cervejas)
        val r3 = machine.handle(state, OrderInput("1"), ctx) as OrderDecision.Reply
        state = r3.next
        assertEquals(OrderStep.PRODUCT, state.step)

        // #4 3 (Skol Litrão — 1 embalagem, 1 temperatura) → QUANTITY
        val r4Qty = machine.handle(state, OrderInput("3"), ctx) as OrderDecision.Reply
        state = r4Qty.next
        assertEquals(OrderStep.QUANTITY, state.step)
        assertEquals(
            OrderReply.AskQuantity("Skol Litrão · 1 L · Gelada", unitPriceCents = 1090L),
            r4Qty.reply,
        )

        // #5 1 (1 unidade) → CART (abaixo do mínimo)
        val r4 = machine.handle(state, OrderInput("1"), ctx) as OrderDecision.Reply
        state = r4.next
        assertEquals(OrderStep.CART, state.step)
        assertTrue(formatter.format(r4.reply!!).contains("Pedido mínimo: R$ 30,00 (faltam R$ 19,10)."))

        // #5 2 → QUANTITY
        val r5 = machine.handle(state, OrderInput("2"), ctx) as OrderDecision.Reply
        state = r5.next
        assertEquals(OrderStep.QUANTITY, state.step)
        assertEquals(OrderReply.AskQuantity("Skol Litrão 1 L · gelada"), r5.reply)

        // #6 3 → CART (3x = R$ 32,70)
        val r6 = machine.handle(state, OrderInput("3"), ctx) as OrderDecision.Reply
        state = r6.next
        assertEquals(OrderStep.CART, state.step)
        assertTrue(formatter.format(r6.reply!!).contains("🛒 *Quantidade atualizada: 3x Skol Litrão 1 L · gelada*"))
        assertEquals(3270L, state.subtotalCents)

        // #7 1 (Fechar) → RETURNABLE_BOTTLE
        val r7 = machine.handle(state, OrderInput("1"), ctx) as OrderDecision.Reply
        state = r7.next
        assertEquals(OrderStep.RETURNABLE_BOTTLE, state.step)
        assertEquals(OrderReply.AskBottleReturn(3, listOf("Skol Litrão 1 L"), 1500L), r7.reply)

        // #8 1 (Tenho 3 cascos) → NEIGHBORHOOD
        val r8 = machine.handle(state, OrderInput("1"), ctx) as OrderDecision.Reply
        state = r8.next
        assertEquals(OrderStep.NEIGHBORHOOD, state.step)
        assertEquals(true, state.customerBringsDeposit)

        // #9 3 (Jardim América) → ADDRESS_TEXT
        val r9 = machine.handle(state, OrderInput("3"), ctx) as OrderDecision.Reply
        state = r9.next
        assertEquals(OrderStep.ADDRESS_TEXT, state.step)
        assertEquals(OrderReply.AskAddressText("Jardim América"), r9.reply)

        // #10 📍 Localização → ADDRESS_LOCATION_COMPLEMENT
        val r10 = machine.handle(state, OrderInput("📍 Localização", MediaKind.LOCATION), ctx) as OrderDecision.Reply
        state = r10.next
        assertEquals(OrderStep.ADDRESS_LOCATION_COMPLEMENT, state.step)
        assertTrue(state.hasLocationPin)
        assertEquals(OrderReply.LocationReceivedAskComplement, r10.reply)

        // #11 Complemento → PAYMENT
        val r11 = machine.handle(state, OrderInput("Casa 48, em frente à padaria Pão Quente"), ctx) as OrderDecision.Reply
        state = r11.next
        assertEquals(OrderStep.PAYMENT, state.step)
        assertTrue(formatter.format(r11.reply!!).contains("*Total com entrega:* R$ 38,70"))

        // #12 2 (Cartão) → REVIEW
        val r12 = machine.handle(state, OrderInput("2"), ctx) as OrderDecision.Reply
        state = r12.next
        assertEquals(OrderStep.REVIEW, state.step)
        val reviewText = formatter.format(r12.reply!!)
        assertTrue(reviewText.contains("*Casco:* trocar 3 cascos na entrega"))
        assertTrue(reviewText.contains("*Endereço:* Localização na conversa — Casa 48, em frente à padaria Pão Quente — Jardim América"))

        // #13 1 → PlaceOrder → afterOrder(Created #16) → COMPLETE
        val place = machine.handle(state, OrderInput("1"), ctx) as OrderDecision.PlaceOrder
        assertEquals(3870L, place.draft.expectedTotalCents)
        assertTrue(place.draft.hasLocationPin)
        assertEquals(true, place.draft.customerBringsDeposit)
        val created = AdegaTestFixture.orderFromDraft(place.draft, orderNumber = 16, ctx = ctx)
        val r13 = machine.afterOrder(place.state, place.draft, CreateOrderResult.Created(created), ctx)
        assertEquals(OrderStep.COMPLETE, r13.next.step)
        val text = formatter.format(r13.reply!!)
        assertTrue(text.startsWith("✅ *Pedido #16 recebido, Rafael!*"))
        assertTrue(text.contains("*Total:* R$ 38,70 (Cartão na maquininha)"))
        assertTrue(text.contains("*Casco:* trocar 3 cascos na entrega"))
    }

    @Test
    fun `cart paginates nine categories without key 11 and reaches eighth and ninth`() {
        val nineCategories = (1..9).map { i -> Category("cat-$i", "Categoria $i", sortOrder = i) }
        val nineProducts = nineCategories.mapIndexed { idx, cat ->
            Product("prod-${idx + 1}", cat.id, "Item ${idx + 1}", temperatureApplies = false, sortOrder = 1)
        }
        val nineVariants = nineProducts.mapIndexed { idx, prod ->
            ProductVariant("var-${idx + 1}", prod.id, "un", naturalPriceCents = 1500L, coldPriceCents = null)
        }
        val bigCatalog = CatalogSnapshot(nineCategories, nineProducts, nineVariants)
        val ctx = AdegaTestFixture.context(catalog = bigCatalog)

        // Adiciona item da categoria 1 para abrir CART com 9 categorias
        val item1 = toCartLine(bigCatalog.offer("prod-1", "var-1", Temperature.NONE)!!)
        val opened = openCart(startState(), listOf(item1), ctx, feedback = "Adicionado: 1x Item 1 un")
        val page0Reply = opened.reply as OrderReply.CartSummary
        assertEquals(6, page0Reply.categoriesFrom4.size)
        assertTrue(page0Reply.hasMore)
        assertFalse(page0Reply.hasPrevious)
        val page0Text = formatter.format(page0Reply)
        assertFalse(page0Text.contains("*11.*"))
        assertTrue(page0Text.contains("🔟 Ver mais"))

        // Avança para página 2 pelo número 10
        val page1 = machine.handle(opened.next, OrderInput("10"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.CART, page1.next.step)
        val page1Reply = page1.reply as OrderReply.CartSummary
        assertEquals(listOf("Categoria 7", "Categoria 8", "Categoria 9"), page1Reply.categoriesFrom4)
        assertFalse(page1Reply.hasMore)
        assertTrue(page1Reply.hasPrevious)
        val page1Text = formatter.format(page1Reply)
        assertFalse(page1Text.contains("*11.*"))
        assertTrue(page1Text.contains("7️⃣ Anteriores"))

        // 8ª categoria está na opção 5️⃣ e 9ª categoria na opção 6️⃣
        val pick8 = machine.handle(page1.next, OrderInput("5"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.PRODUCT, pick8.next.step)
        assertEquals("Categoria 8", (pick8.reply as OrderReply.ChooseProduct).categoryName)

        val pick9 = machine.handle(page1.next, OrderInput("6"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.PRODUCT, pick9.next.step)
        assertEquals("Categoria 9", (pick9.reply as OrderReply.ChooseProduct).categoryName)

        // Também aceita "Anteriores" e "Ver mais" por texto no CART
        val backByText = machine.handle(page1.next, OrderInput("Anteriores"), ctx) as OrderDecision.Reply
        assertEquals(0, backByText.next.page)
        assertTrue((backByText.reply as OrderReply.CartSummary).hasMore)

        val nextByText = machine.handle(backByText.next, OrderInput("Ver mais"), ctx) as OrderDecision.Reply
        assertEquals(1, nextByText.next.page)
        assertEquals(listOf("Categoria 7", "Categoria 8", "Categoria 9"), (nextByText.reply as OrderReply.CartSummary).categoriesFrom4)
    }

    @Test
    fun `quantity too high three times hands off`() {
        val ctx = AdegaTestFixture.context()
        val line = toCartLine(AdegaTestFixture.catalog.offer("p-skol-litrao", "v-skol-1l", Temperature.COLD)!!)

        // 1) Em QUANTITY após AskQuantity: 1ª vez não conta, a partir da 2ª conta e no 3º erro acumulado faz LoopBreakerHandoff
        val inQty = startState().copy(step = OrderStep.QUANTITY, cart = listOf(line))
        val q1 = machine.handle(inQty, OrderInput("99"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, q1.next.step)
        assertEquals(0, q1.next.invalidCount)
        assertFalse(q1.unrecognizedInput)
        assertEquals(OrderReply.QuantityTooHigh(50), q1.reply)

        val q2 = machine.handle(q1.next, OrderInput("99"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, q2.next.step)
        assertEquals(1, q2.next.invalidCount)
        assertTrue(q2.unrecognizedInput)
        assertEquals(OrderReply.QuantityTooHigh(50), q2.reply)

        val q3 = machine.handle(q2.next, OrderInput("99"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, q3.next.step)
        assertEquals(2, q3.next.invalidCount)
        assertTrue(q3.unrecognizedInput)
        assertEquals(OrderReply.QuantityTooHigh(50), q3.reply)

        val q4 = machine.handle(q3.next, OrderInput("99"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, q4.next.step)
        assertEquals(OrderReply.LoopBreakerHandoff("Adega do Zé"), q4.reply)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.LOOP)), q4.effects)
        assertFalse(q4.unrecognizedInput)

        // 2) Vindo de PRODUCT (menu legado) com item já no teto (50 un): segue para QUANTITY e tentar somar +1 emite 1ª QuantityTooHigh; 3x depois faz handoff
        val maxedLine = line.copy(quantity = 50)
        val inProduct = startState().copy(
            step = OrderStep.PRODUCT,
            cart = listOf(maxedLine),
            categoryId = AdegaTestFixture.catCervejas.id,
            menu = listOf("offer:p-skol-litrao|v-skol-1l|COLD"),
        )
        val fromProd = machine.handle(inProduct, OrderInput("1"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, fromProd.next.step)
        assertEquals(
            OrderReply.AskQuantity("Skol Litrão · 1 L · Gelada", unitPriceCents = 1090L),
            fromProd.reply,
        )

        val p0 = machine.handle(fromProd.next, OrderInput("1"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, p0.next.step)
        assertEquals(0, p0.next.invalidCount)
        assertFalse(p0.unrecognizedInput)
        assertEquals(OrderReply.QuantityTooHigh(50), p0.reply)

        val p1 = machine.handle(p0.next, OrderInput("1"), ctx) as OrderDecision.Reply
        assertEquals(1, p1.next.invalidCount)
        assertTrue(p1.unrecognizedInput)

        val p2 = machine.handle(p1.next, OrderInput("1"), ctx) as OrderDecision.Reply
        assertEquals(2, p2.next.invalidCount)
        assertTrue(p2.unrecognizedInput)

        val p3 = machine.handle(p2.next, OrderInput("1"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, p3.next.step)
        assertEquals(OrderReply.LoopBreakerHandoff("Adega do Zé"), p3.reply)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.LOOP)), p3.effects)

        // 3) Erro suave nunca zera invalidCount acumulado antes
        val inv1 = machine.handle(inQty, OrderInput("abc"), ctx) as OrderDecision.Reply
        assertEquals(1, inv1.next.invalidCount)
        val softAfterInv = machine.handle(inv1.next, OrderInput("99"), ctx) as OrderDecision.Reply
        assertEquals(1, softAfterInv.next.invalidCount)
        assertFalse(softAfterInv.unrecognizedInput)
        val soft2AfterInv = machine.handle(softAfterInv.next, OrderInput("99"), ctx) as OrderDecision.Reply
        assertEquals(2, soft2AfterInv.next.invalidCount)
        assertTrue(soft2AfterInv.unrecognizedInput)
        val soft3AfterInv = machine.handle(soft2AfterInv.next, OrderInput("99"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, soft3AfterInv.next.step)
        assertEquals(OrderReply.LoopBreakerHandoff("Adega do Zé"), soft3AfterInv.reply)
    }

    @Test
    fun `no visible category answers no items and stays automatic`() {
        val emptyCatalog = AdegaTestFixture.catalog.copy(
            products = AdegaTestFixture.catalog.products.map { it.copy(inStock = false) },
        )
        val ctxEmpty = AdegaTestFixture.context(catalog = emptyCatalog)

        val decision = machine.handle(
            startState().copy(step = OrderStep.MAIN_MENU),
            OrderInput("1"),
            ctxEmpty,
        ) as OrderDecision.Reply
        // Sem nada para vender a conversa fica no menu principal: o texto manda responder *4* (falar com a loja), e o 4 só vale lá.
        assertEquals(OrderStep.MAIN_MENU, decision.next.step)
        assertEquals(OrderReply.NoItemsAvailable, decision.reply)
        assertTrue("Não deve marcar atenção nem fazer handoff", decision.effects.isEmpty())

        // Conversa continua automática no próximo turno (não ficou silenciada em HANDOFF)
        // (Agora a conversa fica no menu principal, então um texto solto repete o menu como "não entendi" em vez de
        // recomeçar do zero; o 3 e o 4 do menu valem de verdade, e o terceiro texto solto segue indo para a loja.)
        val nextTurn = machine.handle(decision.next, OrderInput("Oi"), ctxEmpty) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, nextTurn.next.step)
        assertEquals(1, nextTurn.next.invalidCount)
        val repeated = nextTurn.reply as OrderReply.InvalidInput
        assertTrue(repeated.currentOptions.contains("4️⃣ *Falar com a loja*"))
        val viaFour = machine.handle(decision.next, OrderInput("4"), ctxEmpty) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, viaFour.next.step)

        // Também durante corte de álcool quando a loja só tem bebidas alcoólicas
        val alcoholOnlyCatalog = CatalogSnapshot(
            categories = listOf(AdegaTestFixture.catCervejas),
            products = listOf(AdegaTestFixture.pHeineken),
            variants = listOf(AdegaTestFixture.vHeinekenFardo),
        )
        val ctxCutoffEmpty = AdegaTestFixture.context(
            catalog = alcoholOnlyCatalog,
            storeStatus = AdegaTestFixture.cutoffStatus,
        )
        val cutoffDecision = machine.handle(
            startState().copy(step = OrderStep.MAIN_MENU),
            OrderInput("1"),
            ctxCutoffEmpty,
        ) as OrderDecision.Reply
        // Sem nada para vender a conversa fica no menu principal: o texto manda responder *4* (falar com a loja), e o 4 só vale lá.
        assertEquals(OrderStep.MAIN_MENU, cutoffDecision.next.step)
        assertEquals(OrderReply.NoItemsAvailable, cutoffDecision.reply)
        assertTrue(cutoffDecision.effects.isEmpty())
    }

    @Test
    fun `payment and change prompts omit total when quote fails`() {
        val heineken = toCartLine(AdegaTestFixture.catalog.offer("p-heineken", "v-heineken-fardo", Temperature.COLD)!!)
        val gelo = toCartLine(AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", Temperature.NONE)!!)
        val catalogMissingHeineken = AdegaTestFixture.catalog.copy(
            variants = AdegaTestFixture.catalog.variants.map {
                if (it.id == "v-heineken-fardo") it.copy(coldInStock = false) else it
            },
        )
        val ctxMissing = AdegaTestFixture.context(catalog = catalogMissingHeineken)

        // Em CHANGE com item em falta (Missing), prompt de mídia não pode mostrar state.subtotalCents (R$ 86,90) como total
        val inChange = startState().copy(
            step = OrderStep.CHANGE,
            cart = listOf(heineken, gelo),
            neighborhoodId = AdegaTestFixture.nbCentro.id,
            address = "Rua das Flores, 120",
            paymentMethod = PaymentMethod.CASH,
        )
        val changeMedia = machine.handle(inChange, OrderInput("", MediaKind.AUDIO), ctxMissing) as OrderDecision.Reply
        val changeReply = changeMedia.reply as OrderReply.MediaNotSupported
        assertFalse(changeReply.currentOptions.contains("R$ 86,90"))
        assertFalse(changeReply.currentOptions.contains("O total do pedido é"))
        assertTrue(changeReply.currentOptions.contains("Digite o valor que vai entregar"))

        // Com cotação válida, mostra o total oficial com taxa (R$ 91,90), nunca apenas o subtotal
        val changeOk = machine.handle(inChange, OrderInput("", MediaKind.AUDIO), AdegaTestFixture.context()) as OrderDecision.Reply
        val changeOkReply = changeOk.reply as OrderReply.MediaNotSupported
        assertTrue(changeOkReply.currentOptions.contains("R$ 91,90"))

        // Em PAYMENT com item em falta (Missing), prompt de inválido não exibe subtotal como total
        val inPayment = inChange.copy(
            step = OrderStep.PAYMENT,
            menu = listOf("pay:PIX", "pay:CARD", "pay:CASH", "pay:CASH_CHANGE"),
            paymentMethod = null,
        )
        val paymentInvalid = machine.handle(inPayment, OrderInput("xyz"), ctxMissing) as OrderDecision.Reply
        val paymentReply = paymentInvalid.reply as OrderReply.InvalidInput
        assertFalse(paymentReply.currentOptions.contains("R$ 86,90"))
        assertTrue(paymentReply.currentOptions.contains("1️⃣ *Pix*"))
    }

    @Test
    fun `pagination marks menuRebuilt only when displayed page changes`() {
        val elevenCategories = (1..11).map { i -> Category("cat-$i", "Categoria $i", sortOrder = i) }
        val elevenProducts = elevenCategories.mapIndexed { idx, cat ->
            Product("prod-${idx + 1}", cat.id, "Item ${idx + 1}", temperatureApplies = false, sortOrder = 1)
        }
        val elevenVariants = elevenProducts.mapIndexed { idx, prod ->
            ProductVariant("var-${idx + 1}", prod.id, "un", naturalPriceCents = 1500L, coldPriceCents = null)
        }
        val bigCatalog = CatalogSnapshot(elevenCategories, elevenProducts, elevenVariants)
        val ctx = AdegaTestFixture.context(catalog = bigCatalog)

        // Mudança real de página (0 -> 1 e 1 -> 0) marca menuRebuilt = true.
        val page0 = machine.handle(startState().copy(step = OrderStep.MAIN_MENU), OrderInput("1"), ctx) as OrderDecision.Reply
        assertFalse("abertura inicial do menu não marca menuRebuilt", page0.menuRebuilt)

        val page1 = machine.handle(page0.next, OrderInput("10"), ctx) as OrderDecision.Reply
        assertEquals(1, page1.next.page)
        assertTrue("avançar para página 2 deve marcar menuRebuilt", page1.menuRebuilt)

        val backTo0 = machine.handle(page1.next, OrderInput("3"), ctx) as OrderDecision.Reply
        assertEquals(0, backTo0.next.page)
        assertTrue("voltar para página 1 deve marcar menuRebuilt", backTo0.menuRebuilt)

        // Quando o catálogo esvazia e sai da lista selecionável, menuRebuilt permanece false.
        val emptyCatalog = bigCatalog.copy(products = bigCatalog.products.map { it.copy(inStock = false) })
        val emptied = machine.handle(page0.next, OrderInput("10"), AdegaTestFixture.context(catalog = emptyCatalog)) as OrderDecision.Reply
        // Sem nada para vender a conversa fica no menu principal: o texto manda responder *4* (falar com a loja), e o 4 só vale lá.
        assertEquals(OrderStep.MAIN_MENU, emptied.next.step)
        assertFalse("sem lista selecionável, não marca menuRebuilt", emptied.menuRebuilt)

        // Quando step, page e menu permanecem idênticos, menuRebuilt permanece false.
        val samePageState = page0.next.copy(page = 0, menu = listOf("cat:cat-1", "prev"))
        val oneCategoryCatalog = CatalogSnapshot(
            categories = listOf(elevenCategories.first()),
            products = listOf(elevenProducts.first()),
            variants = listOf(elevenVariants.first()),
        )
        val unchanged = openCategories(samePageState, AdegaTestFixture.context(catalog = oneCategoryCatalog), page = 0)
            .let { it.copy(next = samePageState) }
            .asPageChangeFrom(samePageState)
        assertFalse("página exibida idêntica não marca menuRebuilt", unchanged.menuRebuilt)
    }

    @Test
    fun `decorated menu numbers work across lists, shortcuts, zero and keep quantity strict`() {
        val openOrder = AdegaTestFixture.sampleOrder(id = "o-dec", orderNumber = 14, status = OrderStatus.ACCEPTED)
        val ctx = AdegaTestFixture.context(openOrders = listOf(openOrder))

        val cats = machine.handle(startState().copy(step = OrderStep.MAIN_MENU), OrderInput("1."), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.CATEGORY, cats.next.step)

        val prods = machine.handle(cats.next, OrderInput("1)"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.PRODUCT, prods.next.step)

        val temps = machine.handle(prods.next, OrderInput("1-"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.TEMPERATURE, temps.next.step)

        val askQty = machine.handle(temps.next, OrderInput("*1*"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, askQty.next.step)

        // Em QUANTITY, ponto e parêntese continuam recusados; negrito e emoji de tecla funcionam.
        val badQtyDot = machine.handle(askQty.next, OrderInput("1."), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, badQtyDot.next.step)
        assertEquals(OrderReply.QuantityInvalid, badQtyDot.reply)

        val badQtyParen = machine.handle(badQtyDot.next, OrderInput("1)"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.QUANTITY, badQtyParen.next.step)
        assertEquals(OrderReply.QuantityInvalid, badQtyParen.reply)

        val cart = machine.handle(badQtyParen.next, OrderInput("*2*"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.CART, cart.next.step)
        assertEquals(2, cart.next.cart.single().quantity)

        val backToMenu = machine.handle(cart.next, OrderInput("0)"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.MAIN_MENU, backToMenu.next.step)

        val status = machine.handle(backToMenu.next, OrderInput("opção 3"), ctx) as OrderDecision.Reply
        assertTrue(status.reply is OrderReply.OrderStatusReply)

        val statusAfterComplete = machine.handle(startState().copy(step = OrderStep.COMPLETE), OrderInput("3."), ctx) as OrderDecision.Reply
        assertTrue(statusAfterComplete.reply is OrderReply.OrderStatusReply)

        val handoff = machine.handle(backToMenu.next, OrderInput("4️⃣"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, handoff.next.step)
        assertTrue(handoff.reply is OrderReply.HandoffHuman)

        val handoffAfterComplete = machine.handle(startState().copy(step = OrderStep.COMPLETE), OrderInput("*4*"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.HANDOFF, handoffAfterComplete.next.step)
    }

    @Test
    fun `address text with zero in a phrase does not reset to main menu`() {
        val ctx = AdegaTestFixture.context()
        val line = toCartLine(AdegaTestFixture.catalog.offer("p-heineken", "v-heineken-fardo", Temperature.COLD)!!)
        val inAddress = startState().copy(
            step = OrderStep.ADDRESS_TEXT,
            cart = listOf(line),
            neighborhoodId = AdegaTestFixture.nbCentro.id,
        )

        val bloco = machine.handle(inAddress, OrderInput("bloco 0"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.PAYMENT, bloco.next.step)
        assertEquals("bloco 0", bloco.next.address)

        val zeroTwelve = machine.handle(inAddress, OrderInput("0 12"), ctx) as OrderDecision.Reply
        assertEquals(OrderStep.ADDRESS_TEXT, zeroTwelve.next.step)
        assertEquals(OrderReply.AddressInvalid, zeroTwelve.reply)
    }
}
