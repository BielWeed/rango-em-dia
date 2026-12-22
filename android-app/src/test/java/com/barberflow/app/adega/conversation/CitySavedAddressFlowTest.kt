package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Endereço salvo como "Outro bairro" quando o dono cadastra (ou reativa) um bairro: o cliente escolhe o bairro de
 * novo UMA vez e o atalho volta com a taxa certa. Processador real, motor da adega e Room de verdade, sem imitação.
 * Endereços e nomes fictícios; o carrinho do 1º pedido tem Heineken + gelo; o dos seguintes só Heineken (o teste confere pelo subtotal gravado, não por valor fixo).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CitySavedAddressFlowTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val clock: Long = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
    private val chat: String = "wa:" + "e".repeat(64)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var fake: FakeMessagingAdapter
    private var now: Long = clock

    private val address = "Rua das Palmeiras, 123, Jardim"
    private val jardim = Neighborhood("nb-jardim", "Jardim", 1_000L, sortOrder = 1)

    private fun engine(): OrderInboundEngine = OrderInboundEngine { database ->
        OrderTurnRunner(
            catalog = RoomCatalogRepository(database),
            store = RoomStoreRepository(database),
            orders = OrderStore(database),
            customers = RoomCustomerRepository(database),
            writes = RoomOrderCustomerWrites(database),
            sessions = RoomOrderSessionStore(database),
        )
    }

    private fun batch(id: String, body: String, time: Long) = OperationalBatch(
        identityHash = chat,
        identitySource = OperationalIdentitySource.SHORTCUT,
        displayLabel = "Lu",
        events = listOf(OperationalEvent(id, body, time, false)),
        detectedPhone = "+55 11 90000-0000",
    )

    /** [withNeighborhoods] = false é o modo "só a taxa da cidade" (nenhum bairro cadastrado). */
    private fun seed(cityFeeCents: Long?, withNeighborhoods: Boolean) = runBlocking<Unit> {
        context.deleteDatabase(DB_NAME)
        db = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Manaus"))

        val sample = SampleCatalog.adegaDoZe()
        val catalog = RoomCatalogRepository(db)
        val store = RoomStoreRepository(db)
        store.saveSettings(sample.settings.copy(useSchedule = true, cityDeliveryFeeCents = cityFeeCents))
        store.saveHours(StoreHours("qui", 4, 20 * 60, 21 * 60))
        if (withNeighborhoods) sample.neighborhoods.forEach { store.saveNeighborhood(it) }
        sample.categories.forEach { catalog.saveCategory(it) }
        sample.products.forEach { assertTrue("produto ${it.id}", catalog.saveProduct(it)) }
        sample.variants.forEach { assertTrue("variante ${it.id}", catalog.saveVariant(it)) }
        bindings.observe(chat, "Lu", clock - 60_000L)
        assertTrue(bindings.resume(chat, 0))
    }

    @After fun teardown() {
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    private fun processor() = OperationalMessageProcessor(db, fake, { true }, now = { now }, conversationEngine = engine())

    private fun send(proc: OperationalMessageProcessor, id: String, body: String) {
        now += 20_000L
        runBlocking { proc.process(batch(id, body, now)) }
    }

    private fun sendAll(proc: OperationalMessageProcessor, prefix: String, messages: List<String>) {
        messages.forEachIndexed { index, body -> send(proc, "$prefix-$index", body) }
    }

    private fun last(): String = fake.sent.last().second

    private fun orders(): List<Order> = runBlocking { OrderStore(db).ordersBetween(0L, Long.MAX_VALUE) }

    private fun store() = RoomStoreRepository(db)

    private fun owner(block: suspend RoomStoreRepository.() -> Unit) = runBlocking { store().block() }

    private fun client(order: Order) = runBlocking { db.adegaCustomers().client(order.clientId!!) }!!

    private val untilCart = listOf("Oi, boa noite", "Lucas", "1", "1", "1", "1", "1", "7", "1", "1")

    /** Primeiro pedido como "Outro bairro". [cityPick] = número do "Outro bairro" na lista (null = modo só-cidade). */
    private fun firstOrderAsCity(proc: OperationalMessageProcessor, cityPick: String?, prefix: String = "o1"): Order {
        sendAll(proc, "$prefix-a", untilCart + listOf("1"))
        if (cityPick != null) send(proc, "$prefix-pick", cityPick)
        sendAll(proc, "$prefix-b", listOf(address, "4", "100", "1"))
        return finishOrder()
    }

    /** O último pedido gravado sai entregue (e some do limite de pedidos abertos). */
    private fun finishOrder(): Order {
        val order = orders().maxByOrNull { it.orderNumber }!!
        val store = OrderStore(db)
        runBlocking {
            store.moveStatus(order.id, OrderStatus.ACCEPTED, now)
            store.moveStatus(order.id, OrderStatus.OUT_FOR_DELIVERY, now)
            store.moveStatus(order.id, OrderStatus.DELIVERED, now)
        }
        return order
    }

    /** Cliente que já pediu volta, monta o mesmo carrinho e fecha o pedido: devolve a resposta do robô. */
    private fun nextOrderUntilClose(proc: OperationalMessageProcessor, prefix: String): String {
        sendAll(proc, prefix, listOf("Oi, boa noite", "1", "1", "1", "1", "1", "1"))
        return last()
    }

    private fun assertShortcut(text: String, neighborhood: String, fee: String) {
        assertTrue(text, text.contains("*Último endereço:* $address — $neighborhood (taxa $fee)"))
        assertTrue(text, text.contains("Entregar neste endereço"))
    }

    private fun assertListWithoutShortcut(text: String) {
        assertFalse(text, text.contains("Último endereço"))
        assertFalse(text, text.contains("Entregar neste endereço"))
        assertTrue(text, text.contains("Jardim — taxa R$ 10,00"))
        assertTrue(text, text.contains("Outro bairro — taxa R$ 5,00"))
    }

    // ---------- (a) o dono cadastra o Jardim: o cliente escolhe o Jardim e o atalho volta com R$ 10 ----------

    @Test fun `owner registers Jardim - customer picks it once and the shortcut returns with the right fee`() {
        seed(cityFeeCents = 500L, withNeighborhoods = false)
        val proc = processor()
        val first = firstOrderAsCity(proc, cityPick = null)
        assertEquals(500L, first.deliveryFeeCents)
        assertEquals(CITY_NEIGHBORHOOD_ID, first.neighborhoodId)

        // Antes do dono mexer: o robô oferece o atalho do "Outro bairro" a R$ 5,00.
        assertShortcut(nextOrderUntilClose(proc, "n0"), "Outro bairro", "R$ 5,00")
        send(proc, "n0-menu", "0")

        owner { saveNeighborhood(jardim) }

        // Depois: nada de atalho; a lista traz o Jardim e o Outro bairro.
        assertListWithoutShortcut(nextOrderUntilClose(proc, "n1"))
        val after = client(first)
        assertNull("o atalho some", after.savedNeighborhoodId)
        assertEquals("o endereço fica", address, after.savedAddress)

        // O cliente escolhe o Jardim, informa o endereço e a revisão cobra R$ 10,00.
        sendAll(proc, "n1-b", listOf("1", address, "4", "100"))
        val review = last()
        assertTrue(review, review.contains("Confira seu pedido"))
        assertTrue(review, review.contains("*Entrega (Jardim):* R$ 10,00"))
        send(proc, "n1-confirm", "1")
        val second = orders().maxByOrNull { it.orderNumber }!!
        assertEquals(1_000L, second.deliveryFeeCents)
        assertEquals(second.subtotalCents + 1_000L, second.totalCents)
        assertEquals("nb-jardim", second.neighborhoodId)
        finishOrder()

        // O pedido seguinte já oferece o atalho do Jardim a R$ 10,00.
        assertShortcut(nextOrderUntilClose(proc, "n2"), "Jardim", "R$ 10,00")
    }

    // ---------- (b) o cliente escolhe "Outro bairro" de novo: o atalho volta, com a taxa da cidade ----------

    @Test fun `customer picks Outro bairro again - the shortcut comes back with the city fee`() {
        seed(cityFeeCents = 500L, withNeighborhoods = false)
        val proc = processor()
        val first = firstOrderAsCity(proc, cityPick = null)

        owner { saveNeighborhood(jardim) }
        assertListWithoutShortcut(nextOrderUntilClose(proc, "n1"))

        // "Outro bairro" é o 2º da lista [Jardim, Outro bairro].
        sendAll(proc, "n1-b", listOf("2", address, "4", "100", "1"))
        val second = orders().maxByOrNull { it.orderNumber }!!
        assertEquals(500L, second.deliveryFeeCents)
        assertEquals(CITY_NEIGHBORHOOD_ID, second.neighborhoodId)
        assertEquals(CITY_NEIGHBORHOOD_ID, client(first).savedNeighborhoodId)
        finishOrder()

        assertShortcut(nextOrderUntilClose(proc, "n2"), "Outro bairro", "R$ 5,00")
    }

    // ---------- (c) "repetir último pedido" com o cliente invalidado vai ao carrinho, sem atalho ----------

    @Test fun `repeat last order offers the city shortcut before and the plain cart after the owner registers a neighborhood`() {
        seed(cityFeeCents = 500L, withNeighborhoods = false)
        val proc = processor()
        firstOrderAsCity(proc, cityPick = null)

        // Controle: sem o Jardim, repetir oferece "mesmo endereço" com o Outro bairro.
        sendAll(proc, "r0", listOf("Oi, boa noite", "2"))
        val control = last()
        assertTrue(control, control.contains("Entregar no mesmo endereço"))
        assertTrue(control, control.contains("$address — Outro bairro (entrega R\$ 5,00)"))
        send(proc, "r0-menu", "0")

        owner { saveNeighborhood(jardim) }

        sendAll(proc, "r1", listOf("Oi, boa noite", "2"))
        val cart = last()
        assertFalse(cart, cart.contains("Entregar no mesmo endereço"))
        assertFalse(cart, cart.contains("Endereço salvo"))
        assertTrue(cart, cart.contains("Fechar pedido"))
        assertTrue(cart, cart.contains("Heineken"))

        // Fechar pedido leva à lista de bairros (Jardim + Outro bairro), não a um atalho.
        send(proc, "r1-close", "1")
        assertListWithoutShortcut(last())
    }

    // ---------- (d) o que NÃO apaga o atalho ----------

    @Test fun `editing the fee of an existing neighborhood does not touch the city shortcut`() {
        seed(cityFeeCents = 500L, withNeighborhoods = true)
        val proc = processor()
        val first = firstOrderAsCity(proc, cityPick = "5")
        assertEquals(CITY_NEIGHBORHOOD_ID, first.neighborhoodId)

        owner { saveNeighborhood(neighborhoods().first { it.id == "nb-centro" }.copy(deliveryFeeCents = 650L, name = "Centro Velho", sortOrder = 9)) }

        assertEquals(CITY_NEIGHBORHOOD_ID, client(first).savedNeighborhoodId)
        assertShortcut(nextOrderUntilClose(proc, "n1"), "Outro bairro", "R$ 5,00")
    }

    @Test fun `pausing a neighborhood does not touch the city shortcut`() {
        seed(cityFeeCents = 500L, withNeighborhoods = true)
        val proc = processor()
        val first = firstOrderAsCity(proc, cityPick = "5")

        owner { saveNeighborhood(neighborhoods().first { it.id == "nb-centro" }.copy(active = false)) }

        assertEquals(CITY_NEIGHBORHOOD_ID, client(first).savedNeighborhoodId)
        assertShortcut(nextOrderUntilClose(proc, "n1"), "Outro bairro", "R$ 5,00")
    }

    @Test fun `changing the city fee does not touch the city shortcut and the shortcut shows the new fee`() {
        seed(cityFeeCents = 500L, withNeighborhoods = true)
        val proc = processor()
        val first = firstOrderAsCity(proc, cityPick = "5")

        owner { saveSettings(settings().copy(cityDeliveryFeeCents = 700L)) }

        assertEquals(CITY_NEIGHBORHOOD_ID, client(first).savedNeighborhoodId)
        assertShortcut(nextOrderUntilClose(proc, "n1"), "Outro bairro", "R$ 7,00")
    }

    @Test fun `a customer saved with a real neighborhood keeps the shortcut when Jardim is registered`() {
        seed(cityFeeCents = 500L, withNeighborhoods = true)
        val proc = processor()
        val first = firstOrderAsCity(proc, cityPick = "1")
        assertEquals("nb-centro", first.neighborhoodId)

        owner { saveNeighborhood(jardim) }

        assertEquals("nb-centro", client(first).savedNeighborhoodId)
        assertShortcut(nextOrderUntilClose(proc, "n1"), "Centro", "R$ 5,00")
    }

    // ---------- (e) reativar um bairro pausado apaga o atalho; cadastrar pausado, não ----------

    @Test fun `a neighborhood registered paused leaves the shortcut and reactivating it clears it`() {
        seed(cityFeeCents = 500L, withNeighborhoods = false)
        val proc = processor()
        val first = firstOrderAsCity(proc, cityPick = null)

        owner { saveNeighborhood(jardim.copy(active = false)) }
        assertEquals("cadastrar pausado não muda nada", CITY_NEIGHBORHOOD_ID, client(first).savedNeighborhoodId)
        assertShortcut(nextOrderUntilClose(proc, "n1"), "Outro bairro", "R$ 5,00")
        send(proc, "n1-menu", "0")

        owner { saveNeighborhood(jardim.copy(active = true)) }
        assertNull("reativar apaga o atalho", client(first).savedNeighborhoodId)
        assertEquals(address, client(first).savedAddress)
        assertListWithoutShortcut(nextOrderUntilClose(proc, "n2"))
    }

    // ---------- (f) endereço que veio de uma localização ----------

    @Test fun `a location based address saved as Outro bairro follows the same rule and nothing else is lost`() {
        seed(cityFeeCents = 500L, withNeighborhoods = false)
        val proc = processor()
        val first = firstOrderAsCity(proc, cityPick = null)
        // O que o pedido por localização grava (OrderCheckout: "Localização na conversa — complemento").
        val stored = "Localização na conversa — portão azul"
        runBlocking {
            db.adegaCustomers().rememberDelivery(first.clientId!!, stored, "ao lado da padaria", CITY_NEIGHBORHOOD_ID, 1_234L)
        }

        owner { saveNeighborhood(jardim) }

        val after = client(first)
        assertNull(after.savedNeighborhoodId)
        assertEquals(stored, after.savedAddress)
        assertEquals("ao lado da padaria", after.savedReference)
        assertEquals(1_234L, after.lastOrderAt)
        sendAll(proc, "n1", listOf("Oi, boa noite", "1", "1", "1", "1", "1", "1"))
        val list = last()
        assertFalse(list, list.contains("Último endereço"))
        assertTrue(list, list.contains("Jardim — taxa R$ 10,00"))
    }

    private companion object {
        const val DB_NAME = "city-saved-address-flow.db"
    }
}
