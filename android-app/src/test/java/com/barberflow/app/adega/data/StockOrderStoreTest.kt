package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StockOrderStoreTest {
    private lateinit var db: AppDatabase
    private lateinit var orderStore: OrderStore
    private lateinit var catalogRepo: RoomCatalogRepository
    private lateinit var storeRepo: RoomStoreRepository
    private lateinit var customerRepo: RoomCustomerRepository

    private var clock = 1_797_500_000_000L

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
    private val centro = Neighborhood("b-centro", "Centro", deliveryFeeCents = 700L, sortOrder = 1)
    private val openSettings = StoreSettings(
        storeName = "Adega Teste",
        isOpen = true,
        minOrderCents = 3000L,
        pixKey = "adega-teste@exemplo.com",
        pixHolderName = "Adega Teste LTDA",
    )

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        orderStore = OrderStore(db)
        catalogRepo = RoomCatalogRepository(db, now = { clock })
        storeRepo = RoomStoreRepository(db)
        customerRepo = RoomCustomerRepository(db)

        catalogRepo.saveCategory(catBeer)
        catalogRepo.saveCategory(catExtras)
        assertTrue(catalogRepo.saveProduct(heineken))
        assertTrue(catalogRepo.saveProduct(ice))
        assertTrue(catalogRepo.saveVariant(fardo))
        assertTrue(catalogRepo.saveVariant(gelo5))

        storeRepo.saveNeighborhood(centro)
        storeRepo.saveSettings(openSettings)

        db.dao().saveClient(
            ClientEntity(
                id = "cli-1",
                name = "Maria Teste",
                phone = "11900000001",
                nameConfirmed = true,
                age18ConfirmedAt = clock - 60_000L,
                lgpdNoticeShownAt = clock - 60_000L,
                createdAt = clock - 120_000L,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-2",
                name = "João Teste",
                phone = "11900000002",
                nameConfirmed = true,
                age18ConfirmedAt = clock - 60_000L,
                lgpdNoticeShownAt = clock - 60_000L,
                createdAt = clock - 120_000L,
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun fardoCold(quantity: Int = 1) = OrderDraftItem(
        productId = heineken.id,
        variantId = fardo.id,
        temperature = Temperature.COLD,
        quantity = quantity,
        expectedUnitPriceCents = 6490L,
    )

    private fun fardoNatural(quantity: Int = 1) = OrderDraftItem(
        productId = heineken.id,
        variantId = fardo.id,
        temperature = Temperature.NATURAL,
        quantity = quantity,
        expectedUnitPriceCents = 5990L,
    )

    private fun geloItem(quantity: Int = 1) = OrderDraftItem(
        productId = ice.id,
        variantId = gelo5.id,
        temperature = Temperature.NONE,
        quantity = quantity,
        expectedUnitPriceCents = 1200L,
    )

    private fun draft(
        orderKey: String,
        items: List<OrderDraftItem>,
        expectedTotalCents: Long,
        clientId: String = "cli-1",
    ) = OrderDraft(
        orderKey = orderKey,
        clientId = clientId,
        conversationId = null,
        items = items,
        customerBringsDeposit = null,
        neighborhoodId = centro.id,
        deliveryAddress = "Rua das Flores, 123",
        paymentMethod = PaymentMethod.PIX,
        expectedTotalCents = expectedTotalCents,
    )

    @Test
    fun `saveVariant stamps stockSetAt only when stockCount changes and clears both when turned off`() = runBlocking {
        // Sem contagem ao criar: ambos nulos.
        val initial = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertNull(initial.stockCount)
        assertNull(initial.stockSetAt)

        // Ligar contagem (null -> 10) grava stockSetAt = now.
        val tEnable = clock + 1_000L
        clock = tEnable
        assertTrue(catalogRepo.saveVariant(initial.copy(stockCount = 10)))
        val enabled = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(10, enabled.stockCount)
        assertEquals(tEnable, enabled.stockSetAt)

        // Editar preço sem mexer na contagem preserva stockSetAt.
        clock = tEnable + 5_000L
        assertTrue(catalogRepo.saveVariant(enabled.copy(coldPriceCents = 6990L)))
        val editedPrice = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(10, editedPrice.stockCount)
        assertEquals(tEnable, editedPrice.stockSetAt)

        // Alterar stockCount (10 -> 25) atualiza stockSetAt.
        val tRestock = tEnable + 10_000L
        clock = tRestock
        assertTrue(catalogRepo.saveVariant(editedPrice.copy(stockCount = 25)))
        val restocked = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(25, restocked.stockCount)
        assertEquals(tRestock, restocked.stockSetAt)

        // Desligar contagem (25 -> null) zera ambos, mesmo se o objeto veio com stockSetAt antigo.
        clock = tRestock + 5_000L
        assertTrue(catalogRepo.saveVariant(restocked.copy(stockCount = null)))
        val turnedOff = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertNull(turnedOff.stockCount)
        assertNull(turnedOff.stockSetAt)
    }

    @Test
    fun `createOrder decrements stockCount without changing stockSetAt and hides variant at zero`() = runBlocking {
        val tSet = clock
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 3)))
        assertEquals(tSet, catalogRepo.snapshot().variant(fardo.id)?.stockSetAt)

        val first = orderStore.createOrder(
            draft("ord-dec-1", listOf(fardoCold(2)), expectedTotalCents = 13_680L),
            now = tSet + 1_000L,
        )
        assertTrue(first is CreateOrderResult.Created)
        val afterFirst = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(1, afterFirst.stockCount)
        assertEquals(tSet, afterFirst.stockSetAt)
        assertFalse(afterFirst.isSoldOut)

        // Mesmo cliente (número novo): o 1º pedido tem de já ter 12 h ou mais para não contar no limite de 1 em andamento.
        val second = orderStore.createOrder(
            draft("ord-dec-2", listOf(fardoCold(1)), expectedTotalCents = 7190L),
            now = tSet + 13L * 60L * 60_000L,
        )
        assertTrue(second is CreateOrderResult.Created)
        val afterSecond = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(0, afterSecond.stockCount)
        assertEquals(tSet, afterSecond.stockSetAt)
        assertTrue(afterSecond.isSoldOut)

        val snapshot = catalogRepo.snapshot()
        assertNull(snapshot.offer(heineken.id, fardo.id, Temperature.COLD))
        assertNull(snapshot.offer(heineken.id, fardo.id, Temperature.NATURAL))
        assertTrue(snapshot.offers().none { it.variant.id == fardo.id })
    }

    @Test
    fun `rejection by StockShortage writes nothing and leaves other variants untouched`() = runBlocking {
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 5)))
        assertTrue(catalogRepo.saveVariant(gelo5.copy(stockCount = 2)))
        val counterBefore = db.store().settings()!!.nextOrderNumber

        val result = orderStore.createOrder(
            draft("ord-short", listOf(fardoCold(1), geloItem(5)), expectedTotalCents = 13_190L),
            now = clock + 1_000L,
        )
        assertEquals(
            CreateOrderResult.Rejected(
                OrderRejection.StockShortage(
                    productId = ice.id,
                    variantId = gelo5.id,
                    requested = 5,
                    available = 2,
                ),
            ),
            result,
        )

        assertNull(db.orders().order("ord-short"))
        assertTrue(db.orders().items("ord-short").isEmpty())
        assertTrue(db.orders().eventsForOrder("ord-short").isEmpty())
        assertTrue(db.orders().recentEventsFlow().first().isEmpty())
        assertEquals(counterBefore, db.store().settings()!!.nextOrderNumber)
        assertNull(customerRepo.profile("cli-1")?.savedAddress)
        assertEquals(5, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
        assertEquals(2, catalogRepo.snapshot().variant(gelo5.id)?.stockCount)
    }

    @Test
    fun `cold and natural of the same variant sum together on validation and decrement`() = runBlocking {
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 3)))

        // 2 geladas + 2 naturais = 4 > 3 -> rejeita sem descontar.
        val rejected = orderStore.createOrder(
            draft("ord-mix-reject", listOf(fardoCold(2), fardoNatural(2)), expectedTotalCents = 25_660L),
            now = clock + 1_000L,
        )
        assertEquals(
            CreateOrderResult.Rejected(
                OrderRejection.StockShortage(
                    productId = heineken.id,
                    variantId = fardo.id,
                    requested = 4,
                    available = 3,
                ),
            ),
            rejected,
        )
        assertEquals(3, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        // 2 geladas + 1 natural = 3 == 3 -> grava e desconta 3 de uma vez (zera).
        val created = orderStore.createOrder(
            draft("ord-mix-ok", listOf(fardoCold(2), fardoNatural(1)), expectedTotalCents = 19_670L),
            now = clock + 2_000L,
        )
        assertTrue(created is CreateOrderResult.Created)
        assertEquals(0, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
    }

    @Test
    fun `two concurrent orders competing for the last units accept one and reject the second with exact available`() = runBlocking {
        // Caso 1: estoque 3, dois pedidos pedem 2 -> um vence (sobra 1) e o segundo recebe StockShortage(available = 1).
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 3)))
        val gate1 = CompletableDeferred<Unit>()
        val results1 = coroutineScope {
            val first = async(Dispatchers.IO) {
                gate1.await()
                orderStore.createOrder(
                    draft("ord-race-a", listOf(fardoCold(2)), expectedTotalCents = 13_680L, clientId = "cli-1"),
                    now = clock + 1_000L,
                )
            }
            val second = async(Dispatchers.IO) {
                gate1.await()
                orderStore.createOrder(
                    draft("ord-race-b", listOf(fardoCold(2)), expectedTotalCents = 13_680L, clientId = "cli-2"),
                    now = clock + 1_000L,
                )
            }
            gate1.complete(Unit)
            listOf(first.await(), second.await())
        }
        assertEquals(1, results1.filterIsInstance<CreateOrderResult.Created>().size)
        assertEquals(
            listOf(
                CreateOrderResult.Rejected(
                    OrderRejection.StockShortage(
                        productId = heineken.id,
                        variantId = fardo.id,
                        requested = 2,
                        available = 1,
                    ),
                ),
            ),
            results1.filterIsInstance<CreateOrderResult.Rejected>(),
        )
        assertEquals(1, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        // Caso 2: estoque 2, dois pedidos pedem 2 -> um vence (zera para 0) e o segundo recebe StockShortage(available = 0).
        // 13 h depois: quem venceu o caso 1 já não conta como pedido em andamento (limite de 1 do número novo), então a
        // recusa do segundo continua sendo só de estoque.
        clock += 13L * 60L * 60_000L
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 2)))
        val gate2 = CompletableDeferred<Unit>()
        val results2 = coroutineScope {
            val first = async(Dispatchers.IO) {
                gate2.await()
                orderStore.createOrder(
                    draft("ord-race-c", listOf(fardoCold(2)), expectedTotalCents = 13_680L, clientId = "cli-1"),
                    now = clock + 1_000L,
                )
            }
            val second = async(Dispatchers.IO) {
                gate2.await()
                orderStore.createOrder(
                    draft("ord-race-d", listOf(fardoCold(2)), expectedTotalCents = 13_680L, clientId = "cli-2"),
                    now = clock + 1_000L,
                )
            }
            gate2.complete(Unit)
            listOf(first.await(), second.await())
        }
        assertEquals(1, results2.filterIsInstance<CreateOrderResult.Created>().size)
        assertEquals(
            listOf(
                CreateOrderResult.Rejected(
                    OrderRejection.StockShortage(
                        productId = heineken.id,
                        variantId = fardo.id,
                        requested = 2,
                        available = 0,
                    ),
                ),
            ),
            results2.filterIsInstance<CreateOrderResult.Rejected>(),
        )
        assertEquals(0, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
    }

    @Test
    fun `idempotent retry returns AlreadyCreated without decrementing stock twice`() = runBlocking {
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 2)))
        val d = draft("ord-idem-stock", listOf(fardoCold(2)), expectedTotalCents = 13_680L)

        val created = (orderStore.createOrder(d, now = clock + 1_000L) as CreateOrderResult.Created).order
        assertEquals(0, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        // Repetir a mesma confirmação (mesmo com estoque agora em 0) devolve AlreadyCreated e não desconta.
        val retry = orderStore.createOrder(d, now = clock + 2_000L)
        assertEquals(CreateOrderResult.AlreadyCreated(created), retry)
        assertEquals(0, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
    }

    @Test
    fun `cancellation restores stock only when createdAt is strictly greater than stockSetAt and never twice`() = runBlocking {
        val tSet = clock
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 3)))

        // Pedido criado DEPOIS de stockSetAt zera o estoque (2 geladas + 1 natural = 3).
        val orderAfter = (
            orderStore.createOrder(
                draft("ord-cancel-after", listOf(fardoCold(2), fardoNatural(1)), expectedTotalCents = 19_670L),
                now = tSet + 1_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals(0, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
        assertTrue(catalogRepo.snapshot().offers().none { it.variant.id == fardo.id })

        // Cancelar devolve os 3, preserva stockSetAt e faz o produto voltar ao cardápio.
        assertTrue(orderStore.moveStatus(orderAfter.id, OrderStatus.CANCELLED, tSet + 2_000L) is StatusChangeResult.Moved)
        val restored = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(3, restored.stockCount)
        assertEquals(tSet, restored.stockSetAt)
        assertTrue(catalogRepo.snapshot().offers().any { it.variant.id == fardo.id })

        // Cancelar segunda vez (Unchanged) NÃO devolve de novo.
        assertTrue(orderStore.moveStatus(orderAfter.id, OrderStatus.CANCELLED, tSet + 3_000L) is StatusChangeResult.Unchanged)
        assertEquals(3, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        // Fronteira exata createdAt == stockSetAt: NÃO devolve.
        val orderEqual = (
            orderStore.createOrder(
                draft("ord-cancel-eq", listOf(fardoCold(1)), expectedTotalCents = 7190L),
                now = tSet,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals(2, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
        assertTrue(orderStore.moveStatus(orderEqual.id, OrderStatus.CANCELLED, tSet + 4_000L) is StatusChangeResult.Moved)
        assertEquals(2, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        // Dono reconta DEPOIS do pedido (stockSetAt > order.createdAt): cancelar pedido antigo NÃO devolve.
        val orderBeforeRecount = (
            orderStore.createOrder(
                draft("ord-before-recount", listOf(fardoCold(1)), expectedTotalCents = 7190L),
                now = tSet + 5_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals(1, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        clock = tSet + 6_000L
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 10)))
        assertEquals(tSet + 6_000L, catalogRepo.snapshot().variant(fardo.id)?.stockSetAt)

        assertTrue(orderStore.moveStatus(orderBeforeRecount.id, OrderStatus.CANCELLED, tSet + 7_000L) is StatusChangeResult.Moved)
        assertEquals(10, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
    }

    @Test
    fun `cancellation caps restored stock at the maximum and skips when count was turned off or order delivered`() = runBlocking {
        val tSet = clock
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = ProductVariant.MAX_STOCK_COUNT)))

        val bigOrder = (
            orderStore.createOrder(
                draft("ord-cap", listOf(fardoCold(10)), expectedTotalCents = 65_600L),
                now = tSet + 1_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals(ProductVariant.MAX_STOCK_COUNT - 10, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        // Simula reposição parcial sem mudar stockSetAt (ex.: 99_995) para testar o teto na devolução de +10.
        db.openHelper.writableDatabase.execSQL(
            "UPDATE product_variants SET stockCount = ? WHERE id = ?",
            arrayOf<Any>(ProductVariant.MAX_STOCK_COUNT - 4, fardo.id),
        )
        assertTrue(orderStore.moveStatus(bigOrder.id, OrderStatus.ACCEPTED, tSet + 2_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(bigOrder.id, OrderStatus.CANCELLED, tSet + 3_000L) is StatusChangeResult.Moved)
        assertEquals(ProductVariant.MAX_STOCK_COUNT, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        // Contagem desligada antes do cancelamento: continua null.
        val orderThenDisabled = (
            orderStore.createOrder(
                draft("ord-disable", listOf(fardoCold(2)), expectedTotalCents = 13_680L),
                now = tSet + 4_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = null)))
        assertTrue(orderStore.moveStatus(orderThenDisabled.id, OrderStatus.CANCELLED, tSet + 5_000L) is StatusChangeResult.Moved)
        assertNull(catalogRepo.snapshot().variant(fardo.id)?.stockCount)
        assertNull(catalogRepo.snapshot().variant(fardo.id)?.stockSetAt)

        // Pedido já ENTREGUE não pode cancelar nem devolver estoque.
        clock = tSet + 6_000L
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 5)))
        val deliveredOrder = (
            orderStore.createOrder(
                draft("ord-delivered", listOf(fardoCold(2)), expectedTotalCents = 13_680L),
                now = tSet + 7_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals(3, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
        assertTrue(orderStore.moveStatus(deliveredOrder.id, OrderStatus.ACCEPTED, tSet + 8_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(deliveredOrder.id, OrderStatus.OUT_FOR_DELIVERY, tSet + 9_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(deliveredOrder.id, OrderStatus.DELIVERED, tSet + 10_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(deliveredOrder.id, OrderStatus.CANCELLED, tSet + 11_000L) is StatusChangeResult.NotAllowed)
        assertEquals(3, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
    }

    @Test
    fun `disabled stock count keeps existing order and cancel behavior untouched`() = runBlocking {
        assertNull(catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        val created = (
            orderStore.createOrder(
                draft("ord-off", listOf(fardoCold(3)), expectedTotalCents = 20_170L),
                now = clock + 1_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertNull(catalogRepo.snapshot().variant(fardo.id)?.stockCount)
        assertNull(catalogRepo.snapshot().variant(fardo.id)?.stockSetAt)

        assertTrue(orderStore.moveStatus(created.id, OrderStatus.CANCELLED, clock + 2_000L) is StatusChangeResult.Moved)
        assertNull(catalogRepo.snapshot().variant(fardo.id)?.stockCount)
        assertNull(catalogRepo.snapshot().variant(fardo.id)?.stockSetAt)
    }

    @Test
    fun `saving the sheet without touching the count keeps what the robot sold meanwhile`() = runBlocking {
        val tSet = clock
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 5)))
        // A folha abre e lê 5. Enquanto ela está aberta, o robô vende 2.
        val sheetRead = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(5, sheetRead.stockCount)
        val sold = (
            orderStore.createOrder(
                draft("ord-sheet-open", listOf(fardoCold(2)), expectedTotalCents = 13_680L),
                now = tSet + 1_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertEquals(3, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        // A dona só muda o preço e salva: a contagem enviada (5) é a que a folha leu, então o 3 gravado vence.
        clock = tSet + 60_000L
        assertTrue(catalogRepo.saveVariant(sheetRead.copy(coldPriceCents = 6990L), stockCountSeen = 5))
        val afterPrice = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(6990L, afterPrice.coldPriceCents)
        assertEquals(3, afterPrice.stockCount)
        assertEquals(tSet, afterPrice.stockSetAt)

        // Tirar uma embalagem pela folha (desativar a cópia lida ao abrir) também não devolve as 2 unidades vendidas.
        assertTrue(catalogRepo.saveVariant(sheetRead.copy(active = false), stockCountSeen = 5))
        val deactivated = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertFalse(deactivated.active)
        assertEquals(3, deactivated.stockCount)
        assertEquals(tSet, deactivated.stockSetAt)

        // E como o stockSetAt não andou, cancelar o pedido vendido durante a edição ainda devolve as 2.
        assertTrue(orderStore.moveStatus(sold.id, OrderStatus.CANCELLED, tSet + 70_000L) is StatusChangeResult.Moved)
        assertEquals(5, catalogRepo.snapshot().variant(fardo.id)?.stockCount)
    }

    @Test
    fun `saving the sheet with a count the owner changed wins over the sale and restamps`() = runBlocking {
        val tSet = clock
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 5)))
        val sheetRead = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        val sold = (
            orderStore.createOrder(
                draft("ord-sheet-edit", listOf(fardoCold(2)), expectedTotalCents = 13_680L),
                now = tSet + 1_000L,
            ) as CreateOrderResult.Created
            ).order.order

        // A dona contou 8 na prateleira: vale o que ela digitou, e o carimbo é de agora.
        clock = tSet + 60_000L
        assertTrue(catalogRepo.saveVariant(sheetRead.copy(stockCount = 8), stockCountSeen = 5))
        val recounted = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(8, recounted.stockCount)
        assertEquals(tSet + 60_000L, recounted.stockSetAt)

        // O pedido é anterior à recontagem: cancelar NÃO soma por cima do que ela contou.
        assertTrue(orderStore.moveStatus(sold.id, OrderStatus.CANCELLED, tSet + 70_000L) is StatusChangeResult.Moved)
        assertEquals(8, catalogRepo.snapshot().variant(fardo.id)?.stockCount)

        // Digitar de propósito o mesmo número que já está gravado (viu 5, digitou 8 de novo) é contagem nova.
        clock = tSet + 80_000L
        assertTrue(catalogRepo.saveVariant(sheetRead.copy(stockCount = 8), stockCountSeen = 5))
        assertEquals(tSet + 80_000L, catalogRepo.snapshot().variant(fardo.id)?.stockSetAt)

        // Desligar pela folha zera os dois, qualquer que seja o que a folha leu.
        assertTrue(catalogRepo.saveVariant(sheetRead.copy(stockCount = null), stockCountSeen = 5))
        assertNull(catalogRepo.snapshot().variant(fardo.id)?.stockCount)
        assertNull(catalogRepo.snapshot().variant(fardo.id)?.stockSetAt)

        // Ligar de novo (a folha leu "desligado") carimba de agora.
        clock = tSet + 90_000L
        assertTrue(catalogRepo.saveVariant(sheetRead.copy(stockCount = 4), stockCountSeen = null))
        val reEnabled = requireNotNull(catalogRepo.snapshot().variant(fardo.id))
        assertEquals(4, reEnabled.stockCount)
        assertEquals(tSet + 90_000L, reEnabled.stockSetAt)
    }

    @Test
    fun `takeStock never goes negative and gives back earlier lines when a later one is short`() = runBlocking {
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 5)))
        assertTrue(catalogRepo.saveVariant(gelo5.copy(stockCount = 2)))
        val dao = db.catalog()

        // Direto no UPDATE: pedir mais do que há não pega linha e não mexe em nada.
        assertEquals(0, dao.decrementStock(gelo5.id, 3))
        assertEquals(2, dao.variant(gelo5.id)?.stockCount)
        assertEquals(1, dao.decrementStock(gelo5.id, 2))
        assertEquals(0, dao.variant(gelo5.id)?.stockCount)
        assertEquals(0, dao.decrementStock(gelo5.id, 1))
        assertEquals(0, dao.variant(gelo5.id)?.stockCount)
        assertEquals(1, dao.revertStockDecrement(gelo5.id, 2))
        assertEquals(2, dao.variant(gelo5.id)?.stockCount)

        // A segunda linha não tem o bastante: a primeira (já descontada) volta e a recusa diz quanto resta.
        val shortage = db.withTransaction {
            dao.takeStock(
                linkedMapOf(
                    fardo.id to (heineken.id to 3),
                    gelo5.id to (ice.id to 9),
                ),
            )
        }
        assertEquals(OrderRejection.StockShortage(ice.id, gelo5.id, requested = 9, available = 2), shortage)
        assertEquals(5, dao.variant(fardo.id)?.stockCount)
        assertEquals(2, dao.variant(gelo5.id)?.stockCount)

        // Tudo cabendo: desconta as duas e não devolve recusa.
        val ok = db.withTransaction {
            dao.takeStock(linkedMapOf(fardo.id to (heineken.id to 3), gelo5.id to (ice.id to 2)))
        }
        assertNull(ok)
        assertEquals(2, dao.variant(fardo.id)?.stockCount)
        assertEquals(0, dao.variant(gelo5.id)?.stockCount)

        // Contagem desligada nunca é descontada (a linha não pega, e quem monta o mapa só inclui as contadas).
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = null)))
        assertEquals(0, dao.decrementStock(fardo.id, 1))
        assertNull(dao.variant(fardo.id)?.stockCount)
    }

    @Test
    fun `a rejected order leaves the counts of every variant untouched`() = runBlocking {
        assertTrue(catalogRepo.saveVariant(fardo.copy(stockCount = 2)))
        val before = db.catalog().variants().map { it.id to (it.stockCount to it.stockSetAt) }

        // Preço velho no segundo item: recusa por PriceChanged depois de o primeiro item caber na contagem.
        val result = orderStore.createOrder(
            draft(
                "ord-price",
                listOf(fardoCold(2), geloItem(1).copy(expectedUnitPriceCents = 1100L)),
                expectedTotalCents = 14_680L,
            ),
            now = clock + 1_000L,
        )
        assertTrue(result is CreateOrderResult.Rejected)
        assertEquals(before, db.catalog().variants().map { it.id to (it.stockCount to it.stockSetAt) })
        assertNull(db.orders().order("ord-price"))
    }
}
