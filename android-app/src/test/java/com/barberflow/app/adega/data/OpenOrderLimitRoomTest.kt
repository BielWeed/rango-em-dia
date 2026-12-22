package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderRejection
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O banco de verdade tem de aplicar a MESMA regra do robô (aprovada pelo dono em 18/12): número novo = 1 pedido em
 * andamento, conhecido = sem limite, aberto há 12 h ou mais não conta, e o valor antigo `maxOpenOrdersPerClient`
 * (legado, ainda gravado em lojas existentes e nos backups) não manda mais nada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OpenOrderLimitRoomTest {
    private lateinit var db: AppDatabase
    private lateinit var orderStore: OrderStore
    private lateinit var customers: RoomCustomerRepository
    private lateinit var storeRepo: RoomStoreRepository

    private val t0 = 1_797_500_000_000L
    private val hourMs = 60L * 60_000L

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
    private fun settings(legacyMax: Int) = StoreSettings(
        storeName = "Adega Teste",
        isOpen = true,
        minOrderCents = 3000L,
        pixKey = "adega-teste@exemplo.com",
        pixHolderName = "Adega Teste LTDA",
        maxOpenOrdersPerClient = legacyMax,
    )

    @Before
    fun setUp() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        orderStore = OrderStore(db)
        customers = RoomCustomerRepository(db)
        storeRepo = RoomStoreRepository(db)
        val catalogRepo = RoomCatalogRepository(db)
        catalogRepo.saveCategory(catBeer)
        assertTrue(catalogRepo.saveProduct(heineken))
        assertTrue(catalogRepo.saveVariant(fardo))
        storeRepo.saveNeighborhood(centro)
        storeRepo.saveSettings(settings(legacyMax = 2))
        for (id in listOf("cli-a", "cli-b")) {
            db.dao().saveClient(
                ClientEntity(
                    id = id,
                    name = "Cliente $id",
                    phone = "1190000000${id.last().code % 10}",
                    nameConfirmed = true,
                    age18ConfirmedAt = t0 - 1_000L,
                    lgpdNoticeShownAt = t0 - 1_000L,
                    createdAt = t0 - 2_000L,
                ),
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun draft(key: String, clientId: String = "cli-a") = OrderDraft(
        orderKey = key,
        clientId = clientId,
        conversationId = null,
        items = listOf(OrderDraftItem(heineken.id, fardo.id, Temperature.COLD, 1, 6490L)),
        customerBringsDeposit = null,
        neighborhoodId = centro.id,
        deliveryAddress = "Rua das Flores, 123",
        paymentMethod = PaymentMethod.PIX,
        expectedTotalCents = 6490L + 700L,
    )

    private suspend fun place(key: String, now: Long, clientId: String = "cli-a") =
        orderStore.createOrder(draft(key, clientId), now)

    private suspend fun deliver(key: String, now: Long) {
        for (to in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            val result = orderStore.moveStatus(key, to, now)
            assertTrue("$to: $result", result is StatusChangeResult.Moved || result is StatusChangeResult.Unchanged)
        }
    }

    @Test
    fun `new number gets one open order, the second is refused and delivering the first frees it`() = runBlocking {
        assertTrue(place("k-1", t0) is CreateOrderResult.Created)

        val refused = place("k-2", t0 + 60_000L)
        val reason = (refused as CreateOrderResult.Rejected).reason as OrderRejection.TooManyOpenOrders
        assertEquals(1, reason.open)
        assertEquals(1, reason.max)
        assertEquals("nada gravado na recusa", 1, orderStore.openOrdersForClient("cli-a").size)

        deliver("k-1", t0 + 30 * 60_000L)
        assertTrue(place("k-2", t0 + hourMs) is CreateOrderResult.Created)
    }

    @Test
    fun `the database and the robot agree on who is a known customer`() = runBlocking {
        assertTrue(customers.isNewCustomer("cli-a"))
        val first = (place("k-1", t0) as CreateOrderResult.Created).order.order
        assertTrue("o pedido nasce marcado como CLIENTE NOVO", first.isNewCustomer)
        assertTrue("aberto ainda não é entregue", customers.isNewCustomer("cli-a"))
        assertTrue(orderStore.moveStatus("k-1", OrderStatus.ACCEPTED, t0 + 1L) is StatusChangeResult.Moved)
        assertTrue("aceito ainda não é entregue", customers.isNewCustomer("cli-a"))

        deliver("k-1", t0 + 2L)
        assertFalse(customers.isNewCustomer("cli-a"))
        val second = (place("k-2", t0 + hourMs) as CreateOrderResult.Created).order.order
        assertFalse("depois da entrega o pedido já não é de cliente novo", second.isNewCustomer)
    }

    @Test
    fun `known customer has no limit, whatever the legacy number saved in the settings`() = runBlocking {
        assertTrue(place("k-0", t0) is CreateOrderResult.Created)
        deliver("k-0", t0 + 1_000L)
        // Com o legado em 1 (por último) o banco antigo recusaria o 3º pedido aberto; agora o valor não manda mais nada.
        for ((index, legacy) in listOf(20, 2, 1).withIndex()) {
            storeRepo.saveSettings(settings(legacyMax = legacy))
            val result = place("k-open-$index", t0 + hourMs + index)
            assertTrue("legado=$legacy: $result", result is CreateOrderResult.Created)
        }
        assertEquals(3, orderStore.openOrdersForClient("cli-a").size)
    }

    @Test
    fun `an order open for 12 hours or more no longer blocks a new number`() = runBlocking {
        assertTrue(place("k-1", t0) is CreateOrderResult.Created)
        assertTrue(place("k-2", t0 + 12 * hourMs - 60_000L) is CreateOrderResult.Rejected)
        assertTrue(place("k-2", t0 + 12 * hourMs) is CreateOrderResult.Created)
    }

    @Test
    fun `cancelling the open order frees the new number`() = runBlocking {
        assertTrue(place("k-1", t0) is CreateOrderResult.Created)
        assertTrue(place("k-2", t0 + 1_000L) is CreateOrderResult.Rejected)
        assertTrue(orderStore.moveStatus("k-1", OrderStatus.CANCELLED, t0 + 2_000L, "teste") is StatusChangeResult.Moved)
        assertTrue(place("k-2", t0 + 3_000L) is CreateOrderResult.Created)
    }

    @Test
    fun `an open order of another client does not hold a new number back`() = runBlocking {
        assertTrue(place("k-1", t0, "cli-a") is CreateOrderResult.Created)
        assertTrue(place("k-2", t0 + 1_000L, "cli-b") is CreateOrderResult.Created)
    }

    @Test
    fun `retrying the confirmation of the order already open is not stopped by the limit`() = runBlocking {
        assertTrue(place("k-1", t0) is CreateOrderResult.Created)
        assertTrue(place("k-1", t0 + 5_000L) is CreateOrderResult.AlreadyCreated)
    }

    @Test
    fun `a backup saved with the old limit 2 restores without error and the rule stays the new one`() = runBlocking {
        assertTrue(place("k-0", t0) is CreateOrderResult.Created)
        deliver("k-0", t0 + 1_000L)
        val transfer = LocalDataTransfer(db)
        val json = transfer.exportJson()
        val savedValue = JSONObject(json).getJSONObject("tables").getJSONArray("store_settings")
            .getJSONObject(0).getInt("maxOpenOrdersPerClient")
        assertEquals("o backup antigo carrega o valor legado", 2, savedValue)

        transfer.restoreJson(json)

        assertEquals(2, storeRepo.settings().maxOpenOrdersPerClient)
        // Conhecido segue sem limite depois de restaurar; número novo segue com 1.
        for (i in 1..3) assertTrue(place("k-r$i", t0 + 2 * hourMs + i) is CreateOrderResult.Created)
        assertTrue(place("k-b1", t0 + 3 * hourMs, "cli-b") is CreateOrderResult.Created)
        assertFalse(place("k-b2", t0 + 3 * hourMs + 1L, "cli-b") is CreateOrderResult.Created)
    }

    // ---------- etiqueta "OUTRO PEDIDO ABERTO": calculada na hora de exibir, sem coluna nova ----------

    private suspend fun numberOf(key: String) = requireNotNull(orderStore.order(key)).order.orderNumber

    @Test
    fun `badge number points to the other order that was open when this one arrived`() = runBlocking {
        assertTrue(place("k-0", t0) is CreateOrderResult.Created)
        deliver("k-0", t0 + 1_000L)
        assertTrue(place("k-1", t0 + hourMs) is CreateOrderResult.Created)
        assertTrue(place("k-2", t0 + 2 * hourMs) is CreateOrderResult.Created)

        assertNull("o primeiro pedido não tinha outro aberto", orderStore.otherOpenOrderNumberAtCreation("k-0"))
        assertNull("o #k-0 já tinha sido entregue quando k-1 chegou", orderStore.otherOpenOrderNumberAtCreation("k-1"))
        assertEquals(numberOf("k-1"), orderStore.otherOpenOrderNumberAtCreation("k-2"))
    }

    @Test
    fun `badge keeps pointing to the other order after that one is delivered`() = runBlocking {
        assertTrue(place("k-0", t0) is CreateOrderResult.Created)
        deliver("k-0", t0 + 1_000L)
        assertTrue(place("k-1", t0 + hourMs) is CreateOrderResult.Created)
        assertTrue(place("k-2", t0 + 2 * hourMs) is CreateOrderResult.Created)
        deliver("k-1", t0 + 3 * hourMs)

        assertEquals("no momento da criação o k-1 estava aberto", numberOf("k-1"), orderStore.otherOpenOrderNumberAtCreation("k-2"))
    }

    @Test
    fun `badge does not appear when the other order was already forgotten or from another client or missing`() = runBlocking {
        assertTrue(place("k-0", t0) is CreateOrderResult.Created)
        deliver("k-0", t0 + 1_000L)
        assertTrue(place("k-1", t0 + hourMs) is CreateOrderResult.Created)
        assertTrue(place("k-2", t0 + hourMs + 12 * hourMs) is CreateOrderResult.Created)
        assertNull("k-1 aberto há 12 h ou mais não conta", orderStore.otherOpenOrderNumberAtCreation("k-2"))

        assertTrue(place("k-b", t0 + 14 * hourMs, "cli-b") is CreateOrderResult.Created)
        assertNull("pedido de outro cliente não marca", orderStore.otherOpenOrderNumberAtCreation("k-b"))
        assertNull("pedido que não existe", orderStore.otherOpenOrderNumberAtCreation("nao-existe"))
    }
}
