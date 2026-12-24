package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderRejection
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreClosedReason
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.adega.domain.summarizeOrders
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OrderStoreTest {
    private lateinit var db: AppDatabase
    private lateinit var orderStore: OrderStore
    private lateinit var catalogRepo: RoomCatalogRepository
    private lateinit var storeRepo: RoomStoreRepository
    private lateinit var customerRepo: RoomCustomerRepository

    private val baseNow = 1_797_500_000_000L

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

    private val centro = Neighborhood("b-centro", "Centro", deliveryFeeCents = 700L, sortOrder = 1)
    private val jardins = Neighborhood("b-jardins", "Jardins", deliveryFeeCents = 1200L, sortOrder = 2)

    private val openSettings = StoreSettings(
        storeName = "Adega Teste",
        isOpen = true,
        minOrderCents = 3000L,
        estimatedDeliveryMinMinutes = 30,
        estimatedDeliveryMaxMinutes = 45,
        pixKey = "adega-teste@exemplo.com",
        pixHolderName = "Adega Teste LTDA",
    )

    private val fardoColdItem = OrderDraftItem(
        productId = heineken.id,
        variantId = fardo.id,
        temperature = Temperature.COLD,
        quantity = 1,
        expectedUnitPriceCents = 6490L,
    )
    private val geloItem = OrderDraftItem(
        productId = ice.id,
        variantId = gelo5.id,
        temperature = Temperature.NONE,
        quantity = 1,
        expectedUnitPriceCents = 1200L,
    )

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        orderStore = OrderStore(db)
        catalogRepo = RoomCatalogRepository(db)
        storeRepo = RoomStoreRepository(db)
        customerRepo = RoomCustomerRepository(db)

        catalogRepo.saveCategory(catBeer)
        catalogRepo.saveCategory(catExtras)
        assertTrue(catalogRepo.saveProduct(heineken))
        assertTrue(catalogRepo.saveProduct(skol))
        assertTrue(catalogRepo.saveProduct(ice))
        assertTrue(catalogRepo.saveVariant(fardo))
        assertTrue(catalogRepo.saveVariant(litrao))
        assertTrue(catalogRepo.saveVariant(gelo5))

        storeRepo.saveNeighborhood(centro)
        storeRepo.saveNeighborhood(jardins)
        storeRepo.saveSettings(openSettings)

        db.dao().saveClient(
            ClientEntity(
                id = "cli-1",
                name = "Maria Teste",
                phone = "11900000001",
                nameConfirmed = true,
                age18ConfirmedAt = baseNow - 60_000L,
                lgpdNoticeShownAt = baseNow - 60_000L,
                createdAt = baseNow - 120_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = "wa:conv-1",
                displayLabel = "Maria Teste",
                clientId = "cli-1",
                paused = false,
                lastSeenAt = baseNow,
                detectedPhone = "11900000001",
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun baseDraft(
        orderKey: String = "ord-1",
        clientId: String = "cli-1",
        conversationId: String? = "wa:conv-1",
        items: List<OrderDraftItem> = listOf(fardoColdItem, geloItem),
        customerBringsDeposit: Boolean? = null,
        neighborhoodId: String = centro.id,
        deliveryAddress: String = "Rua das Flores, 123",
        deliveryReference: String = "Portão azul",
        hasLocationPin: Boolean = false,
        paymentMethod: PaymentMethod = PaymentMethod.PIX,
        cashChangeForCents: Long? = null,
        expectedTotalCents: Long = 8390L,
    ) = OrderDraft(
        orderKey = orderKey,
        clientId = clientId,
        conversationId = conversationId,
        items = items,
        customerBringsDeposit = customerBringsDeposit,
        neighborhoodId = neighborhoodId,
        deliveryAddress = deliveryAddress,
        deliveryReference = deliveryReference,
        hasLocationPin = hasLocationPin,
        paymentMethod = paymentMethod,
        cashChangeForCents = cashChangeForCents,
        expectedTotalCents = expectedTotalCents,
    )

    @Test
    fun `creates order with frozen values and sequential numbers`() = runBlocking {
        val firstResult = orderStore.createOrder(baseDraft(orderKey = "ord-1"), baseNow)
        val first = (firstResult as CreateOrderResult.Created).order
        assertEquals(1, first.order.orderNumber)
        assertEquals(OrderStatus.NEW, first.order.status)
        assertEquals(7690L, first.order.subtotalCents)
        assertEquals(0L, first.order.depositTotalCents)
        assertEquals(700L, first.order.deliveryFeeCents)
        assertEquals(8390L, first.order.totalCents)
        assertEquals("Centro", first.order.neighborhoodName)
        assertEquals("30 a 45 min", first.order.estimatedDeliveryLabel)
        assertEquals("Maria Teste", first.order.customerNameSnapshot)
        assertEquals("11900000001", first.order.customerPhoneSnapshot)
        assertTrue(first.order.isNewCustomer)
        assertTrue(first.order.containsAlcohol)
        assertEquals(baseNow - 60_000L, first.order.age18ConfirmedAt)
        assertEquals(listOf("ord-1:0", "ord-1:1"), first.items.map { it.id })
        assertEquals(listOf(6490L, 1200L), first.items.map { it.unitPriceCents })

        val events = db.orders().eventsForOrder("ord-1")
        assertEquals(1, events.size)
        assertEquals("created:ord-1", events.single().id)
        assertEquals("ORDER_CREATED", events.single().kind)
        assertEquals(baseNow, events.single().occurredAt)

        // Altera preço, taxa do bairro e prazo da loja depois do primeiro pedido.
        assertTrue(catalogRepo.saveVariant(fardo.copy(coldPriceCents = 6990L)))
        storeRepo.saveNeighborhood(centro.copy(name = "Centro Novo", deliveryFeeCents = 1000L))
        storeRepo.saveSettings(openSettings.copy(estimatedDeliveryMinMinutes = 40, estimatedDeliveryMaxMinutes = 60))

        val secondDraft = baseDraft(
            orderKey = "ord-2",
            items = listOf(fardoColdItem.copy(expectedUnitPriceCents = 6990L), geloItem),
            expectedTotalCents = 9190L,
        )
        // 13 h depois: o 1º pedido já não conta como "em andamento" (número novo tem limite de 1) e segue aberto.
        val second = (orderStore.createOrder(secondDraft, baseNow + 13L * 60L * 60_000L) as CreateOrderResult.Created).order
        assertEquals(2, second.order.orderNumber)
        assertEquals(8190L, second.order.subtotalCents)
        assertEquals(1000L, second.order.deliveryFeeCents)
        assertEquals(9190L, second.order.totalCents)
        assertEquals("Centro Novo", second.order.neighborhoodName)
        assertEquals("40 a 60 min", second.order.estimatedDeliveryLabel)

        // O primeiro pedido permanece congelado com os valores originais.
        val reloadedFirst = requireNotNull(orderStore.order("ord-1"))
        assertEquals(first, reloadedFirst)
        assertEquals(6490L, reloadedFirst.items[0].unitPriceCents)
        assertEquals(700L, reloadedFirst.order.deliveryFeeCents)
        assertEquals(8390L, reloadedFirst.order.totalCents)
        assertEquals("Centro", reloadedFirst.order.neighborhoodName)
        assertEquals("30 a 45 min", reloadedFirst.order.estimatedDeliveryLabel)

        assertEquals(listOf("ord-2", "ord-1"), orderStore.observeOrdersSince(baseNow).first().map { it.id })
        assertEquals(listOf("ord-1"), orderStore.ordersBetween(baseNow, baseNow + 5_000L).map { it.id })
        assertEquals(listOf("ord-2", "ord-1"), orderStore.openOrdersForClient("cli-1").map { it.id })
        assertEquals(second, orderStore.lastOrderForClient("cli-1"))
    }

    @Test
    fun `same key twice returns the stored order without spending a number`() = runBlocking {
        val draft = baseDraft(orderKey = "ord-idem")
        val created = (orderStore.createOrder(draft, baseNow) as CreateOrderResult.Created).order
        assertEquals(1, created.order.orderNumber)
        assertEquals(2, db.store().settings()!!.nextOrderNumber)

        val immediateRetry = orderStore.createOrder(draft, baseNow + 1_000L)
        assertEquals(CreateOrderResult.AlreadyCreated(created), immediateRetry)
        assertEquals(2, db.store().settings()!!.nextOrderNumber)

        // Fecha a loja e muda o preço: repetir a mesma chave ainda devolve o pedido gravado sem revalidar.
        storeRepo.setOpen(false)
        assertTrue(catalogRepo.saveVariant(fardo.copy(coldPriceCents = 7990L)))

        val retryAfterChanges = orderStore.createOrder(draft, baseNow + 2_000L)
        assertEquals(CreateOrderResult.AlreadyCreated(created), retryAfterChanges)
        assertEquals(2, db.store().settings()!!.nextOrderNumber)

        // Reabrindo a loja, o próximo pedido inédito ganha o número 2 sem pular.
        storeRepo.setOpen(true)
        val nextDraft = baseDraft(
            orderKey = "ord-next",
            items = listOf(fardoColdItem.copy(expectedUnitPriceCents = 7990L), geloItem),
            expectedTotalCents = 9890L,
        )
        // 13 h depois: o 1º pedido já não conta como "em andamento" (número novo tem limite de 1).
        val next = (orderStore.createOrder(nextDraft, baseNow + 13L * 60L * 60_000L) as CreateOrderResult.Created).order
        assertEquals(2, next.order.orderNumber)
    }

    @Test
    fun `same key with other cart is a conflict`() = runBlocking {
        val original = baseDraft(orderKey = "ord-conflict")
        assertTrue(orderStore.createOrder(original, baseNow) is CreateOrderResult.Created)

        db.dao().saveClient(
            ClientEntity(
                id = "cli-2",
                name = "João Teste",
                phone = "11900000002",
                age18ConfirmedAt = baseNow,
            ),
        )

        val otherQuantity = original.copy(items = listOf(fardoColdItem.copy(quantity = 2), geloItem))
        assertEquals(
            CreateOrderResult.Rejected(OrderRejection.OrderKeyConflict),
            orderStore.createOrder(otherQuantity, baseNow + 1_000L),
        )

        val reversedLines = original.copy(items = listOf(geloItem, fardoColdItem))
        assertEquals(
            CreateOrderResult.Rejected(OrderRejection.OrderKeyConflict),
            orderStore.createOrder(reversedLines, baseNow + 1_000L),
        )

        val otherPayment = original.copy(paymentMethod = PaymentMethod.CARD)
        assertEquals(
            CreateOrderResult.Rejected(OrderRejection.OrderKeyConflict),
            orderStore.createOrder(otherPayment, baseNow + 1_000L),
        )

        val otherClient = original.copy(clientId = "cli-2")
        assertEquals(
            CreateOrderResult.Rejected(OrderRejection.OrderKeyConflict),
            orderStore.createOrder(otherClient, baseNow + 1_000L),
        )

        assertEquals(2, db.store().settings()!!.nextOrderNumber)
    }

    @Test
    fun `rejection writes nothing`() = runBlocking {
        assertTrue(catalogRepo.saveVariant(fardo.copy(coldPriceCents = 6990L)))
        val counterBefore = db.store().settings()!!.nextOrderNumber

        val result = orderStore.createOrder(baseDraft(orderKey = "ord-rejected"), baseNow)
        assertEquals(
            CreateOrderResult.Rejected(
                OrderRejection.PriceChanged(
                    productId = heineken.id,
                    variantId = fardo.id,
                    temperature = Temperature.COLD,
                    expectedUnitPriceCents = 6490L,
                    currentUnitPriceCents = 6990L,
                ),
            ),
            result,
        )

        assertNull(db.orders().order("ord-rejected"))
        assertTrue(db.orders().items("ord-rejected").isEmpty())
        assertTrue(db.orders().eventsForOrder("ord-rejected").isEmpty())
        assertTrue(db.orders().recentEventsFlow().first().isEmpty())
        assertEquals(counterBefore, db.store().settings()!!.nextOrderNumber)
        val profile = requireNotNull(customerRepo.profile("cli-1"))
        assertNull(profile.savedAddress)
        assertNull(profile.lastOrderAt)

        // Sem linha em store_settings, uma recusa também não cria a linha padrão.
        db.openHelper.writableDatabase.execSQL("DELETE FROM store_settings")
        val closedResult = orderStore.createOrder(baseDraft(orderKey = "ord-no-settings"), baseNow)
        assertEquals(
            CreateOrderResult.Rejected(OrderRejection.StoreClosed(StoreClosedReason.MANUALLY_CLOSED)),
            closedResult,
        )
        assertNull(db.store().settings())
    }

    @Test
    fun `concurrent confirmations of the same key create one order`() = runBlocking {
        val draft = baseDraft(orderKey = "ord-concurrent")
        val gate = CompletableDeferred<Unit>()

        val results = coroutineScope {
            val first = async(Dispatchers.IO) {
                gate.await()
                orderStore.createOrder(draft, baseNow)
            }
            val second = async(Dispatchers.IO) {
                gate.await()
                orderStore.createOrder(draft, baseNow)
            }
            gate.complete(Unit)
            listOf(first.await(), second.await())
        }

        val created = results.filterIsInstance<CreateOrderResult.Created>()
        val already = results.filterIsInstance<CreateOrderResult.AlreadyCreated>()
        assertEquals(1, created.size)
        assertEquals(1, already.size)
        assertEquals(created.single().order, already.single().order)
        assertEquals(1, created.single().order.order.orderNumber)
        assertEquals(2, db.store().settings()!!.nextOrderNumber)
        assertEquals(1, db.orders().eventsForOrder("ord-concurrent").size)
    }

    @Test
    fun `saves customer address after order`() = runBlocking {
        val before = requireNotNull(customerRepo.profile("cli-1"))
        assertNull(before.savedAddress)
        assertNull(before.savedReference)
        assertNull(before.savedNeighborhoodId)
        assertNull(before.lastOrderAt)

        val first = orderStore.createOrder(
            baseDraft(
                orderKey = "ord-addr-1",
                deliveryAddress = "  Rua das Palmeiras, 42  ",
                deliveryReference = "  Casa de esquina  ",
                neighborhoodId = centro.id,
            ),
            baseNow,
        )
        assertTrue(first is CreateOrderResult.Created)

        val afterFirst = requireNotNull(customerRepo.profile("cli-1"))
        assertEquals("Rua das Palmeiras, 42", afterFirst.savedAddress)
        assertEquals("Casa de esquina", afterFirst.savedReference)
        assertEquals(centro.id, afterFirst.savedNeighborhoodId)
        assertEquals(baseNow, afterFirst.lastOrderAt)

        val second = orderStore.createOrder(
            baseDraft(
                orderKey = "ord-addr-2",
                deliveryAddress = "Av. Brasil, 500",
                deliveryReference = "",
                neighborhoodId = jardins.id,
                expectedTotalCents = 8890L,
            ),
            // 13 h depois: o 1º pedido já não conta como "em andamento" (número novo tem limite de 1).
            baseNow + 13L * 60L * 60_000L,
        )
        assertTrue(second is CreateOrderResult.Created)

        val afterSecond = requireNotNull(customerRepo.profile("cli-1"))
        assertEquals("Av. Brasil, 500", afterSecond.savedAddress)
        assertNull(afterSecond.savedReference)
        assertEquals(jardins.id, afterSecond.savedNeighborhoodId)
        assertEquals(baseNow + 13L * 60L * 60_000L, afterSecond.lastOrderAt)
    }

    @Test
    fun `status queue stamps times and cancel drops pending confirmation`() = runBlocking {
        assertEquals(
            StatusChangeResult.NotFound,
            orderStore.moveStatus("inexistente", OrderStatus.ACCEPTED, baseNow),
        )

        val orderA = (orderStore.createOrder(baseDraft(orderKey = "ord-a"), baseNow) as CreateOrderResult.Created).order.order
        // 13 h depois: o pedido A (número novo, limite de 1 em andamento) já não conta.
        val orderB = (orderStore.createOrder(baseDraft(orderKey = "ord-b"), baseNow + 13L * 60L * 60_000L) as CreateOrderResult.Created).order.order

        assertEquals(
            StatusChangeResult.NotAllowed(OrderStatus.NEW, OrderStatus.DELIVERED),
            orderStore.moveStatus(orderA.id, OrderStatus.DELIVERED, baseNow + 2_000L),
        )

        val accepted = (orderStore.moveStatus(orderA.id, OrderStatus.ACCEPTED, baseNow + 2_000L) as StatusChangeResult.Moved).order
        assertEquals(OrderStatus.ACCEPTED, accepted.status)
        assertEquals(baseNow + 2_000L, accepted.acceptedAt)
        assertNull(accepted.dispatchedAt)

        // Toque duplo no mesmo status devolve Unchanged e mantém a data original.
        val unchanged = orderStore.moveStatus(orderA.id, OrderStatus.ACCEPTED, baseNow + 2_500L)
        assertEquals(StatusChangeResult.Unchanged(accepted), unchanged)

        val dispatched = (orderStore.moveStatus(orderA.id, OrderStatus.OUT_FOR_DELIVERY, baseNow + 3_000L) as StatusChangeResult.Moved).order
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, dispatched.status)
        assertEquals(baseNow + 2_000L, dispatched.acceptedAt)
        assertEquals(baseNow + 3_000L, dispatched.dispatchedAt)

        val delivered = (orderStore.moveStatus(orderA.id, OrderStatus.DELIVERED, baseNow + 4_000L) as StatusChangeResult.Moved).order
        assertEquals(OrderStatus.DELIVERED, delivered.status)
        assertEquals(baseNow + 4_000L, delivered.deliveredAt)

        assertEquals(
            StatusChangeResult.NotAllowed(OrderStatus.DELIVERED, OrderStatus.CANCELLED),
            orderStore.moveStatus(orderA.id, OrderStatus.CANCELLED, baseNow + 5_000L),
        )
        assertEquals(
            StatusChangeResult.Unchanged(delivered),
            orderStore.moveStatus(orderA.id, OrderStatus.DELIVERED, baseNow + 5_000L),
        )

        val eventsA = db.orders().eventsForOrder(orderA.id)
        assertEquals(
            listOf("created:ord-a", "ORDER_ACCEPTED:ord-a", "ORDER_DISPATCHED:ord-a", "ORDER_DELIVERED:ord-a"),
            eventsA.map { it.id },
        )

        // Cancela pedido B: derruba a confirmação pendente dele na outbox e preserva a do outro pedido.
        db.dao().enqueue(
            OutboxEntity(
                id = "out-b",
                conversationId = "wa:conv-1",
                body = "Pedido confirmado",
                deduplicationKey = "confirm:e1|o:${orderB.id}",
                state = "PENDING",
            ),
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "out-other",
                conversationId = "wa:conv-1",
                body = "Outro pedido confirmado",
                deduplicationKey = "confirm:e2|o:outro",
                state = "PENDING",
            ),
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "out-reply",
                conversationId = "wa:conv-1",
                body = "Menu",
                deduplicationKey = "reply:e3",
                state = "PENDING",
            ),
        )

        val longReason = "  " + "m".repeat(260) + "  "
        val cancelled = (
            orderStore.moveStatus(orderB.id, OrderStatus.CANCELLED, baseNow + 13L * 60L * 60_000L + 6_000L, longReason)
                as StatusChangeResult.Moved
            ).order
        assertEquals(OrderStatus.CANCELLED, cancelled.status)
        assertEquals(baseNow + 13L * 60L * 60_000L + 6_000L, cancelled.cancelledAt)
        assertEquals("m".repeat(240), cancelled.cancelReason)

        assertEquals("CANCELLED", db.dao().outboxMessage("out-b")!!.state)
        assertEquals("PENDING", db.dao().outboxMessage("out-other")!!.state)
        assertEquals("PENDING", db.dao().outboxMessage("out-reply")!!.state)
        assertEquals(
            listOf("created:ord-b", "ORDER_CANCELLED:ord-b"),
            db.orders().eventsForOrder(orderB.id).map { it.id },
        )

        // lastOrderForClient ignora cancelados e devolve o pedido A.
        assertEquals(orderA.id, orderStore.lastOrderForClient("cli-1")?.order?.id)
    }

    @Test
    fun `delivered order turns customer into returning customer`() = runBlocking {
        assertTrue(customerRepo.isNewCustomer("cli-1"))

        val first = (orderStore.createOrder(baseDraft(orderKey = "ord-first"), baseNow) as CreateOrderResult.Created).order.order
        assertTrue(first.isNewCustomer)
        assertTrue(customerRepo.isNewCustomer("cli-1"))

        assertTrue(orderStore.moveStatus(first.id, OrderStatus.ACCEPTED, baseNow + 1_000L) is StatusChangeResult.Moved)
        assertTrue(customerRepo.isNewCustomer("cli-1"))
        assertTrue(orderStore.moveStatus(first.id, OrderStatus.OUT_FOR_DELIVERY, baseNow + 2_000L) is StatusChangeResult.Moved)
        assertTrue(customerRepo.isNewCustomer("cli-1"))

        // Pedido cancelado também não transforma o cliente em recorrente.
        // 13 h depois: o 1º pedido (ainda em andamento) já não conta no limite de 1 do número novo.
        val cancelledAt = baseNow + 13L * 60L * 60_000L
        val cancelled = (orderStore.createOrder(baseDraft(orderKey = "ord-cancel"), cancelledAt) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(cancelled.id, OrderStatus.CANCELLED, cancelledAt + 300L) is StatusChangeResult.Moved)
        assertTrue(customerRepo.isNewCustomer("cli-1"))

        // Só ao entregar vira cliente recorrente.
        assertTrue(orderStore.moveStatus(first.id, OrderStatus.DELIVERED, baseNow + 3_000L) is StatusChangeResult.Moved)
        assertFalse(customerRepo.isNewCustomer("cli-1"))

        // Com "número novo paga Pix antes" ligado, cliente recorrente já pode pagar em dinheiro.
        storeRepo.saveSettings(openSettings.copy(newNumberPixFirst = true))
        val returningOrder = (
            orderStore.createOrder(
                baseDraft(
                    orderKey = "ord-returning",
                    paymentMethod = PaymentMethod.CASH,
                    cashChangeForCents = 10_000L,
                ),
                baseNow + 4_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertFalse(returningOrder.isNewCustomer)
        assertFalse(returningOrder.pixPrepayRequired)
    }

    @Test
    fun `phone falls back to detected phone of the conversation`() = runBlocking {
        db.dao().saveClient(
            ClientEntity(
                id = "cli-no-phone",
                name = "Carlos Teste",
                phone = "",
                age18ConfirmedAt = baseNow,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = "wa:conv-detected",
                displayLabel = "Carlos Teste",
                clientId = "cli-no-phone",
                paused = false,
                lastSeenAt = baseNow,
                detectedPhone = "11900000002",
            ),
        )

        val fallbackOrder = (
            orderStore.createOrder(
                baseDraft(
                    orderKey = "ord-fallback",
                    clientId = "cli-no-phone",
                    conversationId = "wa:conv-detected",
                ),
                baseNow,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals("11900000002", fallbackOrder.customerPhoneSnapshot)

        // Sem binding (ou sem detectedPhone), grava vazio.
        val noBindingOrder = (
            orderStore.createOrder(
                baseDraft(
                    orderKey = "ord-empty-phone",
                    clientId = "cli-no-phone",
                    conversationId = "wa:conv-missing",
                ),
                // 13 h depois: o pedido anterior deste número novo já não conta no limite de 1 em andamento.
                baseNow + 13L * 60L * 60_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals("", noBindingOrder.customerPhoneSnapshot)

        // Quando o perfil já tem telefone, ele prevalece sobre o detectedPhone do binding.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = "wa:conv-1",
                displayLabel = "Maria Teste",
                clientId = "cli-1",
                paused = false,
                lastSeenAt = baseNow,
                detectedPhone = "11900000099",
            ),
        )
        val profilePhoneOrder = (
            orderStore.createOrder(
                baseDraft(
                    orderKey = "ord-profile-phone",
                    clientId = "cli-1",
                    conversationId = "wa:conv-1",
                ),
                baseNow + 2_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals("11900000001", profilePhoneOrder.customerPhoneSnapshot)
    }

    @Test
    fun `profile phone without area code uses detected phone when both are the same number`() = runBlocking {
        db.dao().saveClient(
            ClientEntity(
                id = "cli-no-ddd",
                name = "Lucas Teste",
                phone = "99999-1111",
                age18ConfirmedAt = baseNow,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = "wa:conv-no-ddd",
                displayLabel = "Lucas Teste",
                clientId = "cli-no-ddd",
                paused = false,
                lastSeenAt = baseNow,
                detectedPhone = "5534999991111",
            ),
        )

        val order = (
            orderStore.createOrder(
                baseDraft(
                    orderKey = "ord-no-ddd-same",
                    clientId = "cli-no-ddd",
                    conversationId = "wa:conv-no-ddd",
                ),
                baseNow,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals("5534999991111", order.customerPhoneSnapshot)
    }

    @Test
    fun `profile phone without area code stays when detected phone is another number or lacks area code`() = runBlocking {
        db.dao().saveClient(
            ClientEntity(
                id = "cli-no-ddd-other",
                name = "Lucas Teste",
                phone = "99999-1111",
                age18ConfirmedAt = baseNow,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = "wa:conv-no-ddd-other",
                displayLabel = "Lucas Teste",
                clientId = "cli-no-ddd-other",
                paused = false,
                lastSeenAt = baseNow,
                detectedPhone = "5534988882222",
            ),
        )

        val differentOrder = (
            orderStore.createOrder(
                baseDraft(
                    orderKey = "ord-no-ddd-different",
                    clientId = "cli-no-ddd-other",
                    conversationId = "wa:conv-no-ddd-other",
                ),
                baseNow,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals("99999-1111", differentOrder.customerPhoneSnapshot)

        // Quando o detectado também não serve para wa.me (sem DDD), o telefone do cadastro permanece.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = "wa:conv-no-ddd-other",
                displayLabel = "Lucas Teste",
                clientId = "cli-no-ddd-other",
                paused = false,
                lastSeenAt = baseNow + 13L * 60L * 60_000L,
                detectedPhone = "999991111",
            ),
        )
        // 13 h depois: o pedido anterior deste número novo já não conta no limite de 1 em andamento.
        val noDddDetectedOrder = (
            orderStore.createOrder(
                baseDraft(
                    orderKey = "ord-no-ddd-detected",
                    clientId = "cli-no-ddd-other",
                    conversationId = "wa:conv-no-ddd-other",
                ),
                baseNow + 13L * 60L * 60_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals("99999-1111", noDddDetectedOrder.customerPhoneSnapshot)
    }

    @Test
    fun `erase anonymizes closed orders keeps open one until delivered and clears conversation`() = runBlocking {
        // Sessão e menu da conversa vinculada por binding + segunda conversa vinculada só em conversation_sessions.
        db.dao().saveConversation(
            ConversationSessionEntity(
                conversationId = "wa:conv-1",
                clientId = "cli-1",
                step = "CART",
                updatedAt = baseNow,
                orderKey = "bk-1",
            ),
        )
        db.menus().save(ConversationMenuEntity("wa:conv-1", "CATEGORIES", "[]", baseNow))

        db.dao().saveConversation(
            ConversationSessionEntity(
                conversationId = "wa:conv-session-only",
                clientId = "cli-1",
                step = "CART",
                updatedAt = baseNow,
                orderKey = "bk-2",
            ),
        )
        db.menus().save(ConversationMenuEntity("wa:conv-session-only", "CATEGORIES", "[]", baseNow))

        // Segundo cliente não pode ser afetado pelo APAGAR do cli-1.
        db.dao().saveClient(
            ClientEntity(
                id = "cli-2",
                name = "Ana Teste",
                phone = "11900000005",
                age18ConfirmedAt = baseNow,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = "wa:conv-2",
                displayLabel = "Ana Teste",
                clientId = "cli-2",
                paused = false,
                lastSeenAt = baseNow,
                detectedPhone = "11900000005",
            ),
        )
        db.dao().saveConversation(
            ConversationSessionEntity(
                conversationId = "wa:conv-2",
                clientId = "cli-2",
                step = "IDLE",
                updatedAt = baseNow,
                orderKey = "bk-other",
            ),
        )
        db.menus().save(ConversationMenuEntity("wa:conv-2", "CATEGORIES", "[]", baseNow))

        // Pedido 1 (entregue antes do APAGAR).
        val closedBefore = (orderStore.createOrder(baseDraft(orderKey = "ord-closed"), baseNow) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(closedBefore.id, OrderStatus.ACCEPTED, baseNow + 1_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(closedBefore.id, OrderStatus.OUT_FOR_DELIVERY, baseNow + 2_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(closedBefore.id, OrderStatus.DELIVERED, baseNow + 3_000L) is StatusChangeResult.Moved)

        // Pedido 2 (aceito, ainda em andamento na hora do APAGAR).
        val openBefore = (orderStore.createOrder(baseDraft(orderKey = "ord-open"), baseNow + 4_000L) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(openBefore.id, OrderStatus.ACCEPTED, baseNow + 5_000L) is StatusChangeResult.Moved)

        // Pedido entregue do outro cliente (deve ficar intacto).
        val otherOrder = (
            orderStore.createOrder(
                baseDraft(orderKey = "ord-other-client", clientId = "cli-2", conversationId = "wa:conv-2"),
                baseNow + 5_500L,
            ) as CreateOrderResult.Created
            ).order.order
        assertTrue(orderStore.moveStatus(otherOrder.id, OrderStatus.ACCEPTED, baseNow + 5_600L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(otherOrder.id, OrderStatus.OUT_FOR_DELIVERY, baseNow + 5_700L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(otherOrder.id, OrderStatus.DELIVERED, baseNow + 5_800L) is StatusChangeResult.Moved)

        val eraseAt = baseNow + 6_000L
        assertEquals(EraseResult.NotFound, customerRepo.eraseClient("inexistente", eraseAt))

        val eraseResult = customerRepo.eraseClient("cli-1", eraseAt)
        assertEquals(EraseResult.Erased(anonymizedOrders = 1, openOrdersKept = 1), eraseResult)

        // Perfil anonimizado, mas ainda existente.
        val erasedProfile = requireNotNull(customerRepo.profile("cli-1"))
        assertEquals("Cliente removido", erasedProfile.name)
        assertEquals("", erasedProfile.phone)
        assertFalse(erasedProfile.nameConfirmed)
        assertNull(erasedProfile.savedAddress)
        assertNull(erasedProfile.savedReference)
        assertNull(erasedProfile.savedNeighborhoodId)
        assertNull(erasedProfile.age18ConfirmedAt)
        assertNull(erasedProfile.lgpdNoticeShownAt)
        assertEquals(eraseAt, erasedProfile.anonymizedAt)

        // Pedido entregue anonimizado na hora, com valores financeiros intactos.
        val closedAfter = requireNotNull(orderStore.order("ord-closed")).order
        assertEquals("Cliente removido", closedAfter.customerNameSnapshot)
        assertEquals("", closedAfter.customerPhoneSnapshot)
        assertEquals("", closedAfter.deliveryAddress)
        assertEquals("", closedAfter.deliveryReference)
        assertNull(closedAfter.clientId)
        assertNull(closedAfter.conversationId)
        assertEquals(closedBefore.subtotalCents, closedAfter.subtotalCents)
        assertEquals(closedBefore.depositTotalCents, closedAfter.depositTotalCents)
        assertEquals(closedBefore.deliveryFeeCents, closedAfter.deliveryFeeCents)
        assertEquals(closedBefore.totalCents, closedAfter.totalCents)

        // Pedido aceito mantém dados de entrega até fechar.
        val openAfterErase = requireNotNull(orderStore.order("ord-open")).order
        assertEquals("cli-1", openAfterErase.clientId)
        assertEquals("wa:conv-1", openAfterErase.conversationId)
        assertEquals("Maria Teste", openAfterErase.customerNameSnapshot)
        assertEquals("11900000001", openAfterErase.customerPhoneSnapshot)
        assertEquals("Rua das Flores, 123", openAfterErase.deliveryAddress)
        assertEquals("Portão azul", openAfterErase.deliveryReference)

        // Sessões e menus apagados; binding limpo sem perder clientId.
        assertNull(db.dao().conversation("wa:conv-1"))
        assertNull(db.menus().get("wa:conv-1"))
        assertNull(db.dao().conversation("wa:conv-session-only"))
        assertNull(db.menus().get("wa:conv-session-only"))

        val bindingAfter = requireNotNull(db.dao().messagingBinding("wa:conv-1"))
        assertEquals("Conversa", bindingAfter.displayLabel)
        assertNull(bindingAfter.detectedPhone)
        assertEquals("cli-1", bindingAfter.clientId)

        // Evento CLIENT_ERASED gravado com orderId = null.
        val erasedEvent = db.orders().recentEventsFlow().first().firstOrNull { it.id == "erased:cli-1:$eraseAt" }
        assertNotNull(erasedEvent)
        assertEquals("CLIENT_ERASED", erasedEvent!!.kind)
        assertNull(erasedEvent.orderId)
        assertEquals(eraseAt, erasedEvent.occurredAt)

        // Repetir eraseClient com o mesmo instante é idempotente (IGNORE no evento).
        assertEquals(EraseResult.Erased(anonymizedOrders = 0, openOrdersKept = 1), customerRepo.eraseClient("cli-1", eraseAt))

        // Novo pedido para cliente apagado é recusado como UnknownClient.
        assertEquals(
            CreateOrderResult.Rejected(OrderRejection.UnknownClient),
            orderStore.createOrder(baseDraft(orderKey = "ord-after-erase"), eraseAt + 1_000L),
        )

        // Ao sair para entrega o pedido aberto ainda mantém o endereço; ao entregar é anonimizado na mesma transação.
        val outForDelivery = (
            orderStore.moveStatus("ord-open", OrderStatus.OUT_FOR_DELIVERY, eraseAt + 2_000L)
                as StatusChangeResult.Moved
            ).order
        assertEquals("Rua das Flores, 123", outForDelivery.deliveryAddress)
        assertEquals("cli-1", outForDelivery.clientId)

        val deliveredAfterErase = (
            orderStore.moveStatus("ord-open", OrderStatus.DELIVERED, eraseAt + 3_000L)
                as StatusChangeResult.Moved
            ).order
        assertEquals("Cliente removido", deliveredAfterErase.customerNameSnapshot)
        assertEquals("", deliveredAfterErase.customerPhoneSnapshot)
        assertEquals("", deliveredAfterErase.deliveryAddress)
        assertEquals("", deliveredAfterErase.deliveryReference)
        assertNull(deliveredAfterErase.clientId)
        assertNull(deliveredAfterErase.conversationId)
        assertEquals(openBefore.totalCents, deliveredAfterErase.totalCents)
        assertEquals(deliveredAfterErase, orderStore.order("ord-open")?.order)

        // Outro cliente, conversa e pedido continuam intactos.
        assertEquals("Ana Teste", customerRepo.profile("cli-2")?.name)
        assertEquals("Ana Teste", db.dao().messagingBinding("wa:conv-2")?.displayLabel)
        assertEquals("11900000005", db.dao().messagingBinding("wa:conv-2")?.detectedPhone)
        assertNotNull(db.dao().conversation("wa:conv-2"))
        assertNotNull(db.menus().get("wa:conv-2"))
        assertEquals("Ana Teste", orderStore.order("ord-other-client")?.order?.customerNameSnapshot)
    }

    @Test
    fun `observeOrdersSince includes previous day orders accepted delivered or cancelled since from and excludes earlier closed ones`() =
        runBlocking {
            val from = baseNow
            val yesterday = baseNow - 60L * 60_000L

            // Entregue antes de from (e torna cli-1 cliente conhecido para criar os demais pedidos abertos sem limite).
            val finishedDelivered = (
                orderStore.createOrder(baseDraft(orderKey = "ord-finished-delivered"), yesterday)
                    as CreateOrderResult.Created
                ).order.order
            assertTrue(orderStore.moveStatus(finishedDelivered.id, OrderStatus.ACCEPTED, yesterday + 1_000L) is StatusChangeResult.Moved)
            assertTrue(orderStore.moveStatus(finishedDelivered.id, OrderStatus.OUT_FOR_DELIVERY, yesterday + 2_000L) is StatusChangeResult.Moved)
            assertTrue(orderStore.moveStatus(finishedDelivered.id, OrderStatus.DELIVERED, from - 1L) is StatusChangeResult.Moved)

            val finishedCancelled = (
                orderStore.createOrder(baseDraft(orderKey = "ord-finished-cancelled"), yesterday + 10_000L)
                    as CreateOrderResult.Created
                ).order.order
            assertTrue(orderStore.moveStatus(finishedCancelled.id, OrderStatus.CANCELLED, from - 1L) is StatusChangeResult.Moved)

            val acceptedAfter = (
                orderStore.createOrder(baseDraft(orderKey = "ord-accepted-after"), yesterday + 20_000L)
                    as CreateOrderResult.Created
                ).order.order
            assertTrue(orderStore.moveStatus(acceptedAfter.id, OrderStatus.ACCEPTED, from) is StatusChangeResult.Moved)

            val deliveredAfter = (
                orderStore.createOrder(baseDraft(orderKey = "ord-delivered-after"), yesterday + 30_000L)
                    as CreateOrderResult.Created
                ).order.order
            assertTrue(orderStore.moveStatus(deliveredAfter.id, OrderStatus.ACCEPTED, yesterday + 31_000L) is StatusChangeResult.Moved)
            assertTrue(orderStore.moveStatus(deliveredAfter.id, OrderStatus.OUT_FOR_DELIVERY, yesterday + 32_000L) is StatusChangeResult.Moved)
            assertTrue(orderStore.moveStatus(deliveredAfter.id, OrderStatus.DELIVERED, from + 1_000L) is StatusChangeResult.Moved)

            val cancelledAfter = (
                orderStore.createOrder(baseDraft(orderKey = "ord-cancelled-after"), yesterday + 40_000L)
                    as CreateOrderResult.Created
                ).order.order
            assertTrue(orderStore.moveStatus(cancelledAfter.id, OrderStatus.CANCELLED, from + 2_000L) is StatusChangeResult.Moved)

            val createdAfter = (
                orderStore.createOrder(baseDraft(orderKey = "ord-created-after"), from + 3_000L)
                    as CreateOrderResult.Created
                ).order.order

            val sinceFrom = orderStore.observeOrdersSince(from).first()
            assertEquals(
                listOf(createdAfter.id, cancelledAfter.id, deliveredAfter.id, acceptedAfter.id),
                sinceFrom.map { it.id },
            )
        }

    @Test
    fun `voltarParaAFila reopens delivered order of today, keeps cashier total and allows delivering again`() = runBlocking<Unit> {
        val zone = ZoneId.of("America/Sao_Paulo")
        val day = LocalDate.of(2026, 12, 17)
        fun at(date: LocalDate, hour: Int, minute: Int): Long =
            ZonedDateTime.of(date, LocalTime.of(hour, minute), zone).toInstant().toEpochMilli()

        val createdAt = at(day, 21, 0)
        val acceptedAt = at(day, 21, 5)
        val dispatchedAt = at(day, 21, 15)
        val deliveredAt = at(day, 21, 30)
        val reopenAt = at(day, 21, 35)
        val redeliveredAt = at(day, 21, 45)

        val created = (orderStore.createOrder(baseDraft(orderKey = "ord-reabrir"), createdAt) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(created.id, OrderStatus.ACCEPTED, acceptedAt) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(created.id, OrderStatus.OUT_FOR_DELIVERY, dispatchedAt) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(created.id, OrderStatus.DELIVERED, deliveredAt) is StatusChangeResult.Moved)

        val window = CashierDay.window(day, zone)
        val summaryBefore = summarizeOrders(orderStore.ordersBetween(window.fromEpochMs, window.untilEpochMs), day, zone)
        assertEquals(1, summaryBefore.cashierOrderCount)
        assertEquals(8390L, summaryBefore.cashierTotalCents)

        val reopened = (orderStore.voltarParaAFila(created.id, reopenAt) as StatusChangeResult.Moved).order
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, reopened.status)
        assertEquals(createdAt, reopened.createdAt)
        assertEquals(acceptedAt, reopened.acceptedAt)
        assertEquals(dispatchedAt, reopened.dispatchedAt)
        assertNull(reopened.deliveredAt)

        val eventsAfterReopen = db.orders().eventsForOrder(created.id)
        assertEquals(
            listOf("ORDER_CREATED", "ORDER_ACCEPTED", "ORDER_DISPATCHED"),
            eventsAfterReopen.map { it.kind },
        )

        // O total vendido do caixa não muda: OUT_FOR_DELIVERY continua contando como venda.
        val summaryWhileOpen = summarizeOrders(orderStore.ordersBetween(window.fromEpochMs, window.untilEpochMs), day, zone)
        assertEquals(summaryBefore, summaryWhileOpen)

        val redelivered = (orderStore.moveStatus(created.id, OrderStatus.DELIVERED, redeliveredAt) as StatusChangeResult.Moved).order
        assertEquals(OrderStatus.DELIVERED, redelivered.status)
        assertEquals(redeliveredAt, redelivered.deliveredAt)

        val deliveredEvents = db.orders().eventsForOrder(created.id).filter { it.kind == "ORDER_DELIVERED" }
        assertEquals(1, deliveredEvents.size)
        assertEquals(redeliveredAt, deliveredEvents.single().occurredAt)

        val summaryAfter = summarizeOrders(orderStore.ordersBetween(window.fromEpochMs, window.untilEpochMs), day, zone)
        assertEquals(summaryBefore, summaryAfter)

        // Sem dispatchedAt gravado, voltar para a fila usa a hora em que o pedido tinha sido entregue.
        val legacy = (orderStore.createOrder(baseDraft(orderKey = "ord-sem-saida"), at(day, 21, 50)) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(legacy.id, OrderStatus.ACCEPTED, at(day, 21, 51)) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(legacy.id, OrderStatus.OUT_FOR_DELIVERY, at(day, 21, 52)) is StatusChangeResult.Moved)
        val legacyDeliveredAt = at(day, 21, 55)
        assertTrue(orderStore.moveStatus(legacy.id, OrderStatus.DELIVERED, legacyDeliveredAt) is StatusChangeResult.Moved)
        db.openHelper.writableDatabase.execSQL("UPDATE orders SET dispatchedAt = NULL WHERE id = ?", arrayOf<Any>(legacy.id))

        val reopenedLegacy = (orderStore.voltarParaAFila(legacy.id, at(day, 21, 58)) as StatusChangeResult.Moved).order
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, reopenedLegacy.status)
        assertEquals(legacyDeliveredAt, reopenedLegacy.dispatchedAt)
        assertNull(reopenedLegacy.deliveredAt)
    }

    @Test
    fun `voltarParaAFila refuses cancelled, previous business day, erased client and missing order`() = runBlocking<Unit> {
        val zone = ZoneId.of("America/Sao_Paulo")
        val thursday = LocalDate.of(2026, 12, 17)
        val friday = LocalDate.of(2026, 12, 18)
        fun at(date: LocalDate, hour: Int, minute: Int): Long =
            ZonedDateTime.of(date, LocalTime.of(hour, minute), zone).toInstant().toEpochMilli()

        assertEquals(StatusChangeResult.NotFound, orderStore.voltarParaAFila("inexistente", at(friday, 10, 0)))

        // Cancelado hoje: não volta e nada muda no banco.
        val cancelled = (orderStore.createOrder(baseDraft(orderKey = "ord-canc"), at(friday, 9, 0)) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(cancelled.id, OrderStatus.CANCELLED, at(friday, 9, 5), "Cliente desistiu") is StatusChangeResult.Moved)
        val cancelledBefore = orderStore.order(cancelled.id)
        val cancelledEventsBefore = db.orders().eventsForOrder(cancelled.id)
        assertEquals(
            StatusChangeResult.NotAllowed(OrderStatus.CANCELLED, OrderStatus.OUT_FOR_DELIVERY),
            orderStore.voltarParaAFila(cancelled.id, at(friday, 9, 10)),
        )
        assertEquals(cancelledBefore, orderStore.order(cancelled.id))
        assertEquals(cancelledEventsBefore, db.orders().eventsForOrder(cancelled.id))

        // Entregue antes das 6h de sexta (dia de quinta) e tentativa às 6h (virou o dia): não volta.
        val yesterdayOrder = (orderStore.createOrder(baseDraft(orderKey = "ord-ontem"), at(thursday, 23, 0)) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(yesterdayOrder.id, OrderStatus.ACCEPTED, at(thursday, 23, 5)) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(yesterdayOrder.id, OrderStatus.OUT_FOR_DELIVERY, at(thursday, 23, 20)) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(yesterdayOrder.id, OrderStatus.DELIVERED, at(friday, 5, 50)) is StatusChangeResult.Moved)
        val yesterdayBefore = orderStore.order(yesterdayOrder.id)
        val yesterdayEventsBefore = db.orders().eventsForOrder(yesterdayOrder.id)
        assertEquals(
            StatusChangeResult.NotAllowed(OrderStatus.DELIVERED, OrderStatus.OUT_FOR_DELIVERY),
            orderStore.voltarParaAFila(yesterdayOrder.id, at(friday, 6, 0)),
        )
        assertEquals(yesterdayBefore, orderStore.order(yesterdayOrder.id))
        assertEquals(yesterdayEventsBefore, db.orders().eventsForOrder(yesterdayOrder.id))

        // Entregue hoje, mas cliente apagado (clientId nulo): não volta e nada muda no banco.
        val erasedOrder = (orderStore.createOrder(baseDraft(orderKey = "ord-apagado"), at(friday, 10, 0)) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(erasedOrder.id, OrderStatus.ACCEPTED, at(friday, 10, 5)) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(erasedOrder.id, OrderStatus.OUT_FOR_DELIVERY, at(friday, 10, 15)) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(erasedOrder.id, OrderStatus.DELIVERED, at(friday, 10, 20)) is StatusChangeResult.Moved)
        assertTrue(customerRepo.eraseClient("cli-1", at(friday, 10, 25)) is EraseResult.Erased)
        val erasedBefore = requireNotNull(orderStore.order(erasedOrder.id))
        assertNull(erasedBefore.order.clientId)
        val erasedEventsBefore = db.orders().eventsForOrder(erasedOrder.id)
        assertEquals(
            StatusChangeResult.NotAllowed(OrderStatus.DELIVERED, OrderStatus.OUT_FOR_DELIVERY),
            orderStore.voltarParaAFila(erasedOrder.id, at(friday, 10, 30)),
        )
        assertEquals(erasedBefore, orderStore.order(erasedOrder.id))
        assertEquals(erasedEventsBefore, db.orders().eventsForOrder(erasedOrder.id))
    }

    @Test
    fun `markLocationPin marks only open delivery orders and ignores pickup, delivered or cancelled`() = runBlocking<Unit> {
        val openDelivery = (orderStore.createOrder(baseDraft(orderKey = "ord-pin-open"), baseNow) as CreateOrderResult.Created).order.order
        assertFalse(openDelivery.hasLocationPin)
        assertTrue(orderStore.markLocationPin(openDelivery.id))
        assertTrue(requireNotNull(orderStore.order(openDelivery.id)).order.hasLocationPin)

        // Contraexemplo 1: pedido já entregue não é marcado.
        val delivered = (orderStore.createOrder(baseDraft(orderKey = "ord-pin-deliv"), baseNow + 13L * 3_600_000L) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(delivered.id, OrderStatus.ACCEPTED, baseNow + 13L * 3_600_000L + 1_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(delivered.id, OrderStatus.OUT_FOR_DELIVERY, baseNow + 13L * 3_600_000L + 2_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(delivered.id, OrderStatus.DELIVERED, baseNow + 13L * 3_600_000L + 3_000L) is StatusChangeResult.Moved)
        assertFalse(orderStore.markLocationPin(delivered.id))
        assertFalse(requireNotNull(orderStore.order(delivered.id)).order.hasLocationPin)

        // Contraexemplo 2: pedido cancelado não é marcado.
        val cancelled = (orderStore.createOrder(baseDraft(orderKey = "ord-pin-canc"), baseNow + 14L * 3_600_000L) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(cancelled.id, OrderStatus.CANCELLED, baseNow + 14L * 3_600_000L + 1_000L, "Desistiu") is StatusChangeResult.Moved)
        assertFalse(orderStore.markLocationPin(cancelled.id))
        assertFalse(requireNotNull(orderStore.order(cancelled.id)).order.hasLocationPin)

        // Contraexemplo 3: pedido de retirada aberto não é marcado.
        val pickup = (orderStore.createOrder(baseDraft(orderKey = "ord-pin-pickup"), baseNow + 15L * 3_600_000L) as CreateOrderResult.Created).order.order
        db.orders().updateOrder(requireNotNull(db.orders().order(pickup.id)).copy(recebimento = Recebimento.RETIRADA.name))
        assertFalse(orderStore.markLocationPin(pickup.id))
        assertFalse(requireNotNull(orderStore.order(pickup.id)).order.hasLocationPin)
    }
}
