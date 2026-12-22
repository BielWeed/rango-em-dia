package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_NAME
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderRejection
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A gravação do pedido com "Outro bairro": o banco é quem manda no valor. A taxa vem das configurações de
 * AGORA (nunca de um bairro gravado), e o total que o cliente viu precisa bater ou o pedido é recusado.
 * Dinheiro: Heineken gelada 64,90 + gelo 12,00 = 76,90 de itens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CityFeeOrderStoreTest {
    private lateinit var db: AppDatabase
    private lateinit var orderStore: OrderStore
    private lateinit var storeRepo: RoomStoreRepository

    private val now = 1_797_500_000_000L
    private val items = 6490L + 1200L

    private val centro = Neighborhood("b-centro", "Centro", deliveryFeeCents = 700L, sortOrder = 1)

    private val openSettings = StoreSettings(
        storeName = "Adega Teste",
        isOpen = true,
        minOrderCents = 3000L,
        pixKey = "adega-teste@exemplo.com",
        pixHolderName = "Adega Teste LTDA",
    )

    private val draftItems = listOf(
        OrderDraftItem("p-hnk", "v-fardo", Temperature.COLD, 1, 6490L),
        OrderDraftItem("p-gelo", "v-gelo5", Temperature.NONE, 1, 1200L),
    )

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        orderStore = OrderStore(db)
        storeRepo = RoomStoreRepository(db)
        val catalog = RoomCatalogRepository(db)
        catalog.saveCategory(Category("cat-cerveja", "Cervejas", sortOrder = 1))
        catalog.saveCategory(Category("cat-extra", "Gelo", sortOrder = 2))
        assertTrue(catalog.saveProduct(Product("p-hnk", "cat-cerveja", "Heineken", isAlcoholic = true)))
        assertTrue(catalog.saveProduct(Product("p-gelo", "cat-extra", "Gelo", temperatureApplies = false)))
        assertTrue(catalog.saveVariant(ProductVariant("v-fardo", "p-hnk", "350 ml", naturalPriceCents = 5990L, coldPriceCents = 6490L)))
        assertTrue(catalog.saveVariant(ProductVariant("v-gelo5", "p-gelo", "5 kg", naturalPriceCents = 1200L, coldPriceCents = null)))
        storeRepo.saveNeighborhood(centro)
        storeRepo.saveSettings(openSettings.copy(cityDeliveryFeeCents = 900L))
        db.dao().saveClient(
            ClientEntity(
                id = "cli-1",
                name = "Cliente Teste",
                phone = "34999990000",
                nameConfirmed = true,
                age18ConfirmedAt = now - 60_000L,
                lgpdNoticeShownAt = now - 60_000L,
                createdAt = now - 120_000L,
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun draft(
        orderKey: String = "ord-city",
        neighborhoodId: String = CITY_NEIGHBORHOOD_ID,
        expectedTotalCents: Long = items + 900L,
    ) = OrderDraft(
        orderKey = orderKey,
        clientId = "cli-1",
        conversationId = null,
        items = draftItems,
        customerBringsDeposit = null,
        neighborhoodId = neighborhoodId,
        deliveryAddress = "Rua das Palmeiras, 123, Centro",
        paymentMethod = PaymentMethod.PIX,
        expectedTotalCents = expectedTotalCents,
    )

    @Test
    fun `order for Outro bairro freezes the city fee and a readable name`() = runBlocking {
        val created = orderStore.createOrder(draft(), now) as CreateOrderResult.Created
        val order = created.order.order

        assertEquals(900L, order.deliveryFeeCents)
        assertEquals(items, order.subtotalCents)
        assertEquals(items + 900L, order.totalCents)
        assertEquals(CITY_NEIGHBORHOOD_NAME, order.neighborhoodName)
        assertEquals(CITY_NEIGHBORHOOD_ID, order.neighborhoodId)

        // O que foi gravado é o que se lê de volta, e o endereço lembrado do cliente também.
        val stored = requireNotNull(orderStore.order("ord-city")).order
        assertEquals(order, stored)
        assertEquals(CITY_NEIGHBORHOOD_ID, db.dao().client("cli-1")?.savedNeighborhoodId)
    }

    @Test
    fun `city fee of zero charges nothing and still places the order`() = runBlocking {
        storeRepo.saveSettings(openSettings.copy(cityDeliveryFeeCents = 0L))

        val created = orderStore.createOrder(draft(expectedTotalCents = items), now) as CreateOrderResult.Created
        assertEquals(0L, created.order.order.deliveryFeeCents)
        assertEquals(items, created.order.order.totalCents)
    }

    @Test
    fun `order is refused when the city fee was removed`() = runBlocking {
        storeRepo.saveSettings(openSettings.copy(cityDeliveryFeeCents = null))

        val result = orderStore.createOrder(draft(), now)
        assertEquals(
            CreateOrderResult.Rejected(OrderRejection.NeighborhoodUnavailable(CITY_NEIGHBORHOOD_ID)),
            result,
        )
        assertNull(db.orders().order("ord-city"))
    }

    @Test
    fun `order is refused with the total change when the city fee was edited after the summary`() = runBlocking {
        storeRepo.saveSettings(openSettings.copy(cityDeliveryFeeCents = 1200L))

        val result = orderStore.createOrder(draft(expectedTotalCents = items + 900L), now)
        assertEquals(
            CreateOrderResult.Rejected(OrderRejection.TotalChanged(items + 900L, items + 1200L)),
            result,
        )
        assertNull(db.orders().order("ord-city"))
        // Recusado não gasta número de pedido.
        assertEquals(1, db.store().settings()?.nextOrderNumber)
    }

    @Test
    fun `registered neighborhood still charges its own fee when a city fee exists`() = runBlocking {
        val created = orderStore.createOrder(
            draft(orderKey = "ord-centro", neighborhoodId = centro.id, expectedTotalCents = items + 700L),
            now,
        ) as CreateOrderResult.Created
        assertEquals(700L, created.order.order.deliveryFeeCents)
        assertEquals("Centro", created.order.order.neighborhoodName)
    }

    @Test
    fun `city fee never leaks into the neighborhood table`() = runBlocking {
        assertEquals(listOf("b-centro"), db.store().neighborhoods().map { it.id })
        orderStore.createOrder(draft(), now)
        assertEquals(listOf("b-centro"), db.store().neighborhoods().map { it.id })
    }
}
