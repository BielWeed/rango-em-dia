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
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_NAME
import com.barberflow.app.adega.domain.PaymentMethod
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * "Taxa para o resto da cidade" de ponta a ponta, sem nenhuma imitação: processador real, motor da adega e o
 * Room de verdade. Itens do exemplo (a): Heineken gelada + gelo 5 kg = R$ 86,90 (sem taxa de bairro).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CityFeeRealDatabaseFlowTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val clock: Long = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
    private val chat: String = "wa:" + "d".repeat(64)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var fake: FakeMessagingAdapter
    private var now: Long = clock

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

    private fun send(proc: OperationalMessageProcessor, id: String, body: String) {
        now += 20_000L
        runBlocking { proc.process(batch(id, body, now)) }
    }

    private fun sendAll(proc: OperationalMessageProcessor, prefix: String, messages: List<String>) {
        messages.forEachIndexed { index, body -> send(proc, "$prefix-$index", body) }
    }

    private fun orders() = runBlocking { OrderStore(db).ordersBetween(0L, Long.MAX_VALUE) }

    private fun processor() = OperationalMessageProcessor(db, fake, { true }, now = { now }, conversationEngine = engine())

    private val untilCart = listOf("Oi, boa noite", "Lucas", "1", "1", "1", "1", "1", "7", "1", "1")

    @Test fun `city fee only - no neighborhood question and the order is saved with the city fee`() {
        seed(cityFeeCents = 900L, withNeighborhoods = false)
        val proc = processor()

        // ... fechar pedido vai direto ao endereço (nada de lista de bairros), depois pagamento e troco.
        sendAll(proc, "c1", untilCart + listOf("1"))
        val askAddress = fake.sent.last().second
        assertTrue(askAddress, askAddress.contains("rua, número, bairro e ponto de referência"))
        assertTrue(askAddress, !askAddress.contains("Qual é o seu bairro"))

        sendAll(proc, "c1b", listOf("Rua das Palmeiras, 123, Centro", "4", "100"))
        val summary = fake.sent.last().second
        assertTrue(summary, summary.contains("Confira seu pedido") && summary.contains("R$ 95,90"))
        assertTrue(summary, summary.contains("R$ 9,00"))

        send(proc, "c1c", "1")
        val order = orders().single()
        assertEquals(8690L, order.subtotalCents)
        assertEquals(900L, order.deliveryFeeCents)
        assertEquals(9590L, order.totalCents)
        assertEquals(CITY_NEIGHBORHOOD_NAME, order.neighborhoodName)
        assertEquals(CITY_NEIGHBORHOOD_ID, order.neighborhoodId)
        assertEquals(PaymentMethod.CASH, order.paymentMethod)
        assertEquals("Rua das Palmeiras, 123, Centro", order.deliveryAddress)
        assertTrue(fake.sent.last().second.contains("R$ 95,90"))
    }

    @Test fun `neighborhoods plus city fee - the last option charges the city fee`() {
        seed(cityFeeCents = 900L, withNeighborhoods = true)
        val proc = processor()

        sendAll(proc, "m1", untilCart + listOf("1"))
        val list = fake.sent.last().second
        assertTrue(list, list.contains("4️⃣ São José — taxa R$ 8,00\n5️⃣ Outro bairro — taxa R$ 9,00"))
        assertTrue(list, list.contains("procure *Outro bairro* no fim da lista"))

        sendAll(proc, "m1b", listOf("5", "Rua das Palmeiras, 123, Jardim Novo", "4", "100", "1"))
        val order = orders().single()
        assertEquals(900L, order.deliveryFeeCents)
        assertEquals(9590L, order.totalCents)
        assertEquals(CITY_NEIGHBORHOOD_NAME, order.neighborhoodName)
    }

    @Test fun `neighborhoods plus city fee - a listed neighborhood keeps its own fee`() {
        seed(cityFeeCents = 900L, withNeighborhoods = true)
        val proc = processor()

        sendAll(proc, "m2", untilCart + listOf("1", "1", "Rua das Flores, 120, portão azul", "4", "100", "1"))
        val order = orders().single()
        assertEquals(500L, order.deliveryFeeCents)
        assertEquals(9190L, order.totalCents)
        assertEquals("Centro", order.neighborhoodName)
    }

    @Test fun `blank city fee - same list as before and no Outro bairro`() {
        seed(cityFeeCents = null, withNeighborhoods = true)
        val proc = processor()

        sendAll(proc, "b1", untilCart + listOf("1"))
        val list = fake.sent.last().second
        assertTrue(list, !list.contains("Outro bairro"))
        assertTrue(list, list.contains("mande *0* e depois *4* para falar com a gente."))
    }

    @Test fun `owner edits the city fee after the summary - nothing is saved until the customer sees the new total`() {
        seed(cityFeeCents = 900L, withNeighborhoods = false)
        val proc = processor()
        sendAll(proc, "e1", untilCart + listOf("1", "Rua das Palmeiras, 123, Centro", "4", "100"))
        assertTrue(fake.sent.last().second.contains("R$ 95,90"))

        runBlocking {
            val store = RoomStoreRepository(db)
            store.saveSettings(store.settings().copy(cityDeliveryFeeCents = 1200L))
        }
        send(proc, "e1-confirm", "1")

        assertEquals("o pedido não pode sair com o total antigo", 0, orders().size)
        assertTrue("o cliente recebe o resumo novo", fake.sent.last().second.contains("R$ 98,90"))

        send(proc, "e1-confirm2", "1")
        val order = orders().single()
        assertEquals(1200L, order.deliveryFeeCents)
        assertEquals(9890L, order.totalCents)
    }

    @Test fun `owner removes the city fee after the summary - no stale fee is ever saved`() {
        seed(cityFeeCents = 900L, withNeighborhoods = false)
        val proc = processor()
        sendAll(proc, "r1", untilCart + listOf("1", "Rua das Palmeiras, 123, Centro", "4", "100"))

        runBlocking {
            val store = RoomStoreRepository(db)
            store.saveSettings(store.settings().copy(cityDeliveryFeeCents = null))
        }
        send(proc, "r1-confirm", "1")

        assertEquals(0, orders().size)
        assertTrue(runBlocking { db.dao().outboxForConversation(chat, 100) }.none { it.deduplicationKey.startsWith("confirm:") })
    }

    private companion object {
        const val DB_NAME = "city-fee-real-order.db"
    }
}
