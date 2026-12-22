package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.ManualNotifyEcho
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OpenOrdersAndEraseNotifyTest {
    private lateinit var db: AppDatabase
    private lateinit var orderStore: OrderStore
    private lateinit var customerRepo: RoomCustomerRepository

    private val baseNow = 1_797_500_000_000L
    private val tenDaysMs = 10L * 24L * 60L * 60L * 1000L
    private val twoDaysMs = 2L * 24L * 60L * 60L * 1000L
    private val oneHourMs = 60L * 60L * 1000L

    private val chatMaria = "wa:" + "a".repeat(64)
    private val chatJoao = "wa:" + "b".repeat(64)
    private val chatMariaSessionOnly = "wa:" + "c".repeat(64)

    private val catBeer = Category("cat-cerveja", "Cervejas", sortOrder = 1)
    private val heineken = Product("p-hnk", catBeer.id, "Heineken", isAlcoholic = true)
    private val fardo = ProductVariant(
        id = "v-fardo",
        productId = heineken.id,
        label = "350 ml (fardo c/ 12)",
        naturalPriceCents = 5990L,
        coldPriceCents = 6490L,
    )
    private val centro = Neighborhood("b-centro", "Centro", deliveryFeeCents = 700L, sortOrder = 1)
    private val openSettings = StoreSettings(
        storeName = "Adega Teste",
        isOpen = true,
        minOrderCents = 3000L,
        pixKey = "adega-teste@exemplo.com",
        pixHolderName = "Adega Teste LTDA",
        maxOpenOrdersPerClient = 10,
    )
    private val fardoColdItem = OrderDraftItem(
        productId = heineken.id,
        variantId = fardo.id,
        temperature = Temperature.COLD,
        quantity = 1,
        expectedUnitPriceCents = 6490L,
    )

    @Before
    fun setUp() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        orderStore = OrderStore(db)
        customerRepo = RoomCustomerRepository(db)

        val catalogRepo = RoomCatalogRepository(db)
        val storeRepo = RoomStoreRepository(db)
        catalogRepo.saveCategory(catBeer)
        assertTrue(catalogRepo.saveProduct(heineken))
        assertTrue(catalogRepo.saveVariant(fardo))
        storeRepo.saveNeighborhood(centro)
        storeRepo.saveSettings(openSettings)

        db.dao().saveClient(
            ClientEntity(
                id = "cli-maria",
                name = "Maria Teste",
                phone = "11900000001",
                nameConfirmed = true,
                age18ConfirmedAt = baseNow - tenDaysMs - 60_000L,
                lgpdNoticeShownAt = baseNow - tenDaysMs - 60_000L,
                createdAt = baseNow - tenDaysMs - 120_000L,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-joao",
                name = "Joao Teste",
                phone = "11900000002",
                nameConfirmed = true,
                age18ConfirmedAt = baseNow - tenDaysMs - 60_000L,
                lgpdNoticeShownAt = baseNow - tenDaysMs - 60_000L,
                createdAt = baseNow - tenDaysMs - 120_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatMaria,
                displayLabel = "Maria Teste",
                clientId = "cli-maria",
                paused = false,
                lastSeenAt = baseNow,
                detectedPhone = "11900000001",
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatJoao,
                displayLabel = "Joao Teste",
                clientId = "cli-joao",
                paused = false,
                lastSeenAt = baseNow,
                detectedPhone = "11900000002",
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun draft(
        orderKey: String,
        clientId: String = "cli-maria",
        conversationId: String = chatMaria,
    ) = OrderDraft(
        orderKey = orderKey,
        clientId = clientId,
        conversationId = conversationId,
        items = listOf(fardoColdItem),
        customerBringsDeposit = null,
        neighborhoodId = centro.id,
        deliveryAddress = "Rua das Flores, 123",
        deliveryReference = "Portão azul",
        hasLocationPin = false,
        paymentMethod = PaymentMethod.PIX,
        cashChangeForCents = null,
        expectedTotalCents = 7190L,
    )

    @Test
    fun `open orders include a ten day old order`() = runBlocking<Unit> {
        val deliveredToday = (orderStore.createOrder(draft("ord-delivered-today"), baseNow) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(deliveredToday.id, OrderStatus.ACCEPTED, baseNow + 1_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(deliveredToday.id, OrderStatus.OUT_FOR_DELIVERY, baseNow + 2_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(deliveredToday.id, OrderStatus.DELIVERED, baseNow + 3_000L) is StatusChangeResult.Moved)

        val cancelledToday = (orderStore.createOrder(draft("ord-cancelled-today"), baseNow + 4_000L) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(cancelledToday.id, OrderStatus.CANCELLED, baseNow + 5_000L) is StatusChangeResult.Moved)

        val outRecent = (orderStore.createOrder(draft("ord-out-recent"), baseNow - oneHourMs) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(outRecent.id, OrderStatus.ACCEPTED, baseNow - oneHourMs + 1_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(outRecent.id, OrderStatus.OUT_FOR_DELIVERY, baseNow - oneHourMs + 2_000L) is StatusChangeResult.Moved)

        // Pedido NEW de 10 dias atrás (com orderNumber maior que o recente) tem de aparecer primeiro.
        val oldNew = (orderStore.createOrder(draft("ord-old-new"), baseNow - tenDaysMs) as CreateOrderResult.Created).order.order

        // Dois pedidos no mesmo instante desempata por orderNumber ASC.
        val tieFirst = (orderStore.createOrder(draft("ord-tie-first"), baseNow - twoDaysMs) as CreateOrderResult.Created).order.order
        assertTrue(orderStore.moveStatus(tieFirst.id, OrderStatus.ACCEPTED, baseNow - twoDaysMs + 1_000L) is StatusChangeResult.Moved)
        val tieSecond = (orderStore.createOrder(draft("ord-tie-second"), baseNow - twoDaysMs) as CreateOrderResult.Created).order.order

        val open = orderStore.observeOpenOrders().first()
        assertEquals(
            listOf(oldNew.id, tieFirst.id, tieSecond.id, outRecent.id),
            open.map { it.id },
        )
        assertEquals(
            listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.NEW, OrderStatus.OUT_FOR_DELIVERY),
            open.map { it.status },
        )
        assertFalse(open.any { it.id == deliveredToday.id || it.id == cancelledToday.id })

        // Janela recente não enxerga o pedido de 10 dias atrás, mas observeOpenOrders enxerga.
        val recentOnly = orderStore.observeOrdersSince(baseNow - oneHourMs).first()
        assertFalse(recentOnly.any { it.id == oldNew.id })

        // Fechar o pedido antigo tira ele da fila aberta imediatamente.
        assertTrue(orderStore.moveStatus(oldNew.id, OrderStatus.CANCELLED, baseNow + 6_000L) is StatusChangeResult.Moved)
        val openAfterCancel = orderStore.observeOpenOrders().first()
        assertEquals(
            listOf(tieFirst.id, tieSecond.id, outRecent.id),
            openAfterCancel.map { it.id },
        )
    }

    @Test
    fun `erase clears manual notify text of the client conversation`() = runBlocking<Unit> {
        db.dao().saveConversation(
            ConversationSessionEntity(
                conversationId = chatMariaSessionOnly,
                clientId = "cli-maria",
                step = "CART",
                updatedAt = baseNow,
                orderKey = "bk-session-only",
            ),
        )

        val mariaManualId = ManualNotifyEcho.record(
            db,
            chatMaria,
            "Seu pedido *#12* saiu para entrega! Maria Teste, Rua das Flores 123",
        )
        val mariaSessionManualId = ManualNotifyEcho.record(
            db,
            chatMariaSessionOnly,
            "Seu pedido *#13* foi aceito!",
        )
        val joaoManualId = ManualNotifyEcho.record(
            db,
            chatJoao,
            "Seu pedido *#14* saiu para entrega! Joao Teste",
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "pending-maria",
                conversationId = chatMaria,
                body = "Seus dados foram apagados.",
                deduplicationKey = "reply:erase-maria",
                state = "PENDING",
            ),
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "uncertain-maria",
                conversationId = chatMaria,
                body = "Em envio",
                deduplicationKey = "reply:in-flight-maria",
                state = "UNCERTAIN",
            ),
        )

        val result = customerRepo.eraseClient("cli-maria", baseNow + 1_000L)

        assertTrue(result is EraseResult.Erased)

        val mariaManual = requireNotNull(db.dao().outboxMessage(mariaManualId))
        assertEquals("", mariaManual.body)
        assertEquals(ManualNotifyEcho.STATE, mariaManual.state)

        val mariaSessionManual = requireNotNull(db.dao().outboxMessage(mariaSessionManualId))
        assertEquals("", mariaSessionManual.body)
        assertEquals(ManualNotifyEcho.STATE, mariaSessionManual.state)

        val joaoManual = requireNotNull(db.dao().outboxMessage(joaoManualId))
        assertEquals("Seu pedido *#14* saiu para entrega! Joao Teste", joaoManual.body)
        assertEquals(ManualNotifyEcho.STATE, joaoManual.state)

        val pending = requireNotNull(db.dao().outboxMessage("pending-maria"))
        assertEquals("Seus dados foram apagados.", pending.body)
        assertEquals("PENDING", pending.state)

        val uncertain = requireNotNull(db.dao().outboxMessage("uncertain-maria"))
        assertEquals("Em envio", uncertain.body)
        assertEquals("UNCERTAIN", uncertain.state)
    }
}
