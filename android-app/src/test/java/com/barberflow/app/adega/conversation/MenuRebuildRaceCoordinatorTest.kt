package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.toEntity
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.CustomerRepository
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.InboundTurnResult
import com.barberflow.app.messaging.MediaKind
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
import java.time.ZoneId

/**
 * Porte da corrida do menu do Barber Flow (2137f5b, 05a9e04, 37f2bae) para a adega, no coordenador de verdade (Room):
 * o número que o cliente digita da lista que está NA TELA nunca cai num item que ele não viu. Quando um item mostrado
 * deixou de valer a lista é refeita; enquanto a lista refeita não SAIU, número digitado não escolhe nada; depois que
 * saiu, o número vale para a lista nova. Item novo não refaz a lista. Só dados e telefones fictícios.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MenuRebuildRaceCoordinatorTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var adega: InMemoryAdega
    private lateinit var coord: OrderConversationCoordinator

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val baseNow: Long = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
    private val chat: String = "wa:" + "a".repeat(64)
    private var seq = 0
    private var clockMs = 0L

    private class RoomBackedAdegaCustomers(
        private val db: AppDatabase,
        private val adega: InMemoryAdega,
    ) : CustomerRepository by adega {
        override suspend fun profile(clientId: String): CustomerProfile? {
            val room = db.dao().client(clientId) ?: return adega.profile(clientId)
            return (adega.profile(clientId) ?: CustomerProfile(
                clientId = room.id, name = room.name, phone = room.phone, nameConfirmed = room.nameConfirmed,
                savedAddress = room.savedAddress, savedReference = room.savedReference,
                savedNeighborhoodId = room.savedNeighborhoodId, age18ConfirmedAt = room.age18ConfirmedAt,
                lgpdNoticeShownAt = room.lgpdNoticeShownAt, createdAt = room.createdAt,
                lastOrderAt = room.lastOrderAt, anonymizedAt = room.anonymizedAt,
            )).copy(name = room.name, nameConfirmed = room.nameConfirmed)
        }
    }

    @Before
    fun setUp() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        adega = SampleCatalog.adegaDoZe().toInMemory(nextOrderNumber = 14, zone = zone)
        db.store().upsertSettings(adega.settings().toEntity(nextOrderNumber = 14))
        var counter = 0
        val runner = OrderTurnRunner(
            catalog = adega,
            store = adega,
            orders = adega,
            customers = RoomBackedAdegaCustomers(db, adega),
            writes = RoomOrderCustomerWrites(db),
            sessions = RoomOrderSessionStore(db),
            storeStatus = DefaultStoreStatusProvider,
            newOrderKey = { "rr-${++counter}" },
        )
        coord = OrderConversationCoordinator(db, runner) { false }
        val registeredAt = baseNow - 86_400_000L
        db.dao().saveClient(
            ClientEntity(
                id = "c-1", name = "Lucas", phone = "", source = "whatsapp", nameConfirmed = true,
                age18ConfirmedAt = registeredAt, lgpdNoticeShownAt = registeredAt, createdAt = registeredAt,
            ),
        )
        adega.addCustomer(
            clientId = "c-1", name = "Lucas", phone = "", nameConfirmed = true, savedAddress = null,
            savedReference = null, savedNeighborhoodId = null, age18ConfirmedAt = registeredAt,
            lgpdNoticeShownAt = registeredAt, createdAt = registeredAt, anonymizedAt = null,
        )
        seq = 0
        clockMs = baseNow
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun turn(body: String): InboundTurn {
        clockMs += 1_000L
        return InboundTurn(
            eventId = "ev-${++seq}", conversationId = chat, clientId = "c-1", body = body,
            mediaKind = MediaKind.TEXT, now = clockMs, detectedPhone = null,
        )
    }

    private suspend fun markSent(outboxId: String) {
        assertEquals(1, db.dao().claimOutbox(outboxId, clockMs + 1_000_000L))
        db.dao().finishOutbox(outboxId, "SENT")
    }

    /** O cliente diz [text] e a resposta SAI (como no uso normal, sem rajada). */
    private suspend fun say(text: String): InboundTurnResult {
        val result = coord.process(turn(text), preservePendingPrompt = true)
        result.outboxId?.let { if (result.reply != null) markSent(it) }
        return result
    }

    /** O cliente diz [text] e a resposta fica na fila (o próximo balão chega antes do envio: rajada). */
    private suspend fun burst(text: String): InboundTurnResult = coord.process(turn(text), preservePendingPrompt = true)

    private suspend fun state(): OrderConversationState = requireNotNull(RoomOrderSessionStore(db).load(chat)).state

    private suspend fun pendingIds(): List<String> = db.dao().pendingOutboxForConversation(chat).map { it.id }

    private suspend fun toProductList() {
        say("Oi")
        say("1")
        say("1")
        assertEquals(OrderStep.PRODUCT, state().step)
        assertEquals("prod:p-heineken", state().menu[0])
    }

    private suspend fun toNeighborhoodList() {
        toProductList()
        say("1") // Heineken → TEMPERATURE
        say("1") // Gelada → QUANTITY
        say("1") // 1x → CART
        say("1") // Fechar → NEIGHBORHOOD
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertEquals(listOf("nb:nb-centro", "nb:nb-vila-nova", "nb:nb-jardim-america", "nb:nb-sao-jose"), state().menu)
    }

    private suspend fun toPaymentList() {
        toNeighborhoodList()
        say("1")
        say("Rua B, 45")
        assertEquals(OrderStep.PAYMENT, state().step)
        assertEquals(listOf("pay:PIX", "pay:CARD", "pay:CASH", "pay:CASH_CHANGE"), state().menu)
    }

    private suspend fun heinekenOff() = adega.setProductInStock("p-heineken", false)

    private suspend fun centroOff() {
        val centro = adega.neighborhoods().first { it.id == "nb-centro" }
        adega.saveNeighborhood(centro.copy(active = false))
    }

    // ---------- Produtos ----------

    @Test
    fun `product list - the number typed right after the repeated list is the item that list showed`() = runBlocking<Unit> {
        toProductList()
        heinekenOff()

        val repeated = say("abc")
        assertTrue(repeated.reply!!.contains("1️⃣ Brahma"))
        assertTrue(repeated.reply!!.contains("2️⃣ Skol Litrão"))

        say("2")
        assertEquals(OrderStep.QUANTITY, state().step)
        assertEquals("p-skol-litrao", state().selectedProductId)
        say("1")
        assertEquals("o 2 da lista repetida é a Skol Litrão", listOf("p-skol-litrao"), state().cart.map { it.productId })
    }

    @Test
    fun `product list - a number typed from the old list while the rebuilt one is still queued picks nothing`() = runBlocking<Unit> {
        toProductList()
        heinekenOff()

        val rebuilt = burst("abc")
        val rebuiltId = requireNotNull(rebuilt.outboxId)
        assertFalse(rebuilt.reply!!.contains("1️⃣ Heineken"))
        assertTrue(rebuilt.reply!!.contains("1️⃣ Brahma"))

        val old = burst("2")
        assertNull("o 2 da tela velha não vira resposta", old.reply)
        assertEquals("a fila segue com a lista refeita", rebuiltId, old.outboxId)
        assertEquals(listOf(rebuiltId), pendingIds())
        assertTrue("nada foi escolhido", state().cart.isEmpty())
        assertNull(state().selectedProductId)
        assertEquals(OrderStep.PRODUCT, state().step)

        val stored = requireNotNull(db.menus().get(chat)).itemsJson
        assertTrue("o id da lista refeita viaja dentro do estado salvo: $stored", stored.contains("\"rebuiltOutboxId\":\"$rebuiltId\""))

        markSent(rebuiltId)
        say("2")
        assertEquals("p-skol-litrao", state().selectedProductId)
        say("1")
        assertEquals("depois de ver a lista nova, o 2 é a Skol Litrão", listOf("p-skol-litrao"), state().cart.map { it.productId })
    }

    @Test
    fun `product list - the rebuilt list was cancelled before it left, so the number does not choose and the list is sent again`() = runBlocking<Unit> {
        toProductList()
        heinekenOff()

        val rebuiltId = requireNotNull(burst("abc").outboxId)
        assertEquals(1, db.dao().cancelOutboxById(rebuiltId))

        val again = burst("2")
        assertNotNull("repete a lista em vez de escolher", again.reply)
        assertTrue(again.reply!!.contains("2️⃣ Skol Litrão"))
        assertTrue("nada foi escolhido", state().cart.isEmpty())
        val resentId = requireNotNull(again.outboxId)
        assertTrue(resentId != rebuiltId)

        // E a lista reenviada vale o mesmo que a primeira: enquanto não sair, o número da tela velha não escolhe.
        val whilePending = burst("2")
        assertNull(whilePending.reply)
        assertTrue(state().cart.isEmpty())
        assertEquals(OrderStep.PRODUCT, state().step)

        markSent(resentId)
        say("2")
        say("1")
        assertEquals("depois da lista nova, o 2 é a Skol", listOf("p-skol-litrao"), state().cart.map { it.productId })
    }

    @Test
    fun `product list - a rebuilt list that may have reached the client (claimed, uncertain) already counts as seen`() = runBlocking<Unit> {
        toProductList()
        heinekenOff()

        val rebuiltId = requireNotNull(burst("abc").outboxId)
        assertEquals(1, db.dao().claimOutbox(rebuiltId, clockMs + 1_000_000L))
        assertEquals("UNCERTAIN", db.dao().outboxMessage(rebuiltId)?.state)

        say("1")
        say("1")
        assertEquals(listOf("p-brahma"), state().cart.map { it.productId })
    }

    @Test
    fun `product list - the item the client picked is gone - the refreshed list is not chosen from until it leaves`() = runBlocking<Unit> {
        toProductList()
        heinekenOff()

        // O cliente digita 1 (a Heineken que acabou): o robô avisa e mostra a lista de agora.
        val refreshed = burst("1")
        assertTrue(refreshed.reply!!.contains("Heineken"))
        assertTrue(refreshed.reply!!.contains("acabou de ficar em falta"))
        val refreshedId = requireNotNull(refreshed.outboxId)

        // O 2 da tela velha era a Brahma; na lista nova o 2 é a Skol: não pode escolher nenhuma das duas.
        val old = burst("2")
        assertNull(old.reply)
        assertTrue(state().cart.isEmpty())
        assertEquals(OrderStep.PRODUCT, state().step)

        markSent(refreshedId)
        say("2")
        say("1")
        assertEquals("o 2 da lista nova é a Skol", listOf("p-skol-litrao"), state().cart.map { it.productId })
    }

    @Test
    fun `product list - an item added later does not rebuild the list, the number from the screen keeps its item`() = runBlocking<Unit> {
        toProductList()
        assertTrue(adega.saveProduct(Product("p-amstel", "cat-cervejas", "Amstel", isAlcoholic = true, sortOrder = 0)))
        assertTrue(adega.saveVariant(ProductVariant("v-amstel", "p-amstel", "350 ml", naturalPriceCents = null, coldPriceCents = 4000L)))

        val repeated = burst("abc")
        assertTrue(repeated.reply!!.contains("2️⃣ Brahma"))
        assertFalse("o item novo não aparece na lista que o cliente tem", repeated.reply!!.contains("Amstel"))

        val picked = burst("3")
        assertNotNull(picked.reply)
        assertEquals(OrderStep.QUANTITY, state().step)
        assertEquals("o 3 da tela é a Skol, mesmo com Amstel criada depois", "p-skol-litrao", state().selectedProductId)
        say("1")
        assertEquals(listOf("p-skol-litrao"), state().cart.map { it.productId })
    }

    // ---------- Bairros ----------

    @Test
    fun `neighborhood list - a number typed from the old list while the rebuilt one is queued picks no neighborhood`() = runBlocking<Unit> {
        toNeighborhoodList()
        centroOff()

        val rebuilt = burst("abc")
        val rebuiltId = requireNotNull(rebuilt.outboxId)
        assertFalse(rebuilt.reply!!.contains("Centro"))
        assertTrue(rebuilt.reply!!.contains("1️⃣ Vila Nova"))

        val old = burst("2")
        assertNull(old.reply)
        assertNull("nenhum bairro escolhido (a taxa muda com o bairro)", state().neighborhoodId)
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)

        markSent(rebuiltId)
        say("2")
        assertEquals("o 2 da lista nova é Jardim América", "nb-jardim-america", state().neighborhoodId)
    }

    @Test
    fun `neighborhood list - the number typed right after the repeated list is the neighborhood that list showed`() = runBlocking<Unit> {
        toNeighborhoodList()
        centroOff()
        val repeated = say("abc")
        assertTrue(repeated.reply!!.contains("1️⃣ Vila Nova"))
        say("1")
        assertEquals("nb-vila-nova", state().neighborhoodId)
    }

    @Test
    fun `neighborhood list - the neighborhood picked was deactivated - the refreshed list is not chosen from until it leaves`() = runBlocking<Unit> {
        toNeighborhoodList()
        centroOff()

        val refreshed = burst("1")
        val refreshedId = requireNotNull(refreshed.outboxId)
        assertFalse(refreshed.reply!!.contains("Centro"))

        // O 2 da tela velha era Vila Nova; na lista nova o 2 é Jardim América: não pode escolher nenhum dos dois.
        assertNull(burst("2").reply)
        assertNull(state().neighborhoodId)
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)

        markSent(refreshedId)
        say("2")
        assertEquals("nb-jardim-america", state().neighborhoodId)
    }

    // ---------- Pagamento ----------

    @Test
    fun `payment list - a number typed from the old list while the rebuilt one is queued picks no payment method`() = runBlocking<Unit> {
        toPaymentList()
        adega.saveSettings(adega.settings().copy(acceptPix = false))

        val rebuilt = burst("abc")
        val rebuiltId = requireNotNull(rebuilt.outboxId)
        assertFalse(rebuilt.reply!!.contains("*Pix*"))
        assertTrue(rebuilt.reply!!.contains("1️⃣ *Cartão"))

        assertNull(burst("2").reply)
        assertNull("nenhuma forma de pagamento escolhida", state().paymentMethod)
        assertEquals(OrderStep.PAYMENT, state().step)

        markSent(rebuiltId)
        say("1")
        assertEquals("o 1 da lista nova é o cartão", PaymentMethod.CARD, state().paymentMethod)
    }

    // ---------- Mídia no menu refeito ----------

    @Test
    fun `an audio sent on a stale product list repeats the list the state really has`() = runBlocking<Unit> {
        toProductList()
        heinekenOff()
        val media = coord.process(
            InboundTurn("ev-media", chat, "c-1", "", MediaKind.AUDIO, clockMs + 5_000L, null),
            preservePendingPrompt = true,
        )
        media.outboxId?.let { markSent(it) }
        assertFalse(media.reply!!.contains("1️⃣ Heineken"))
        assertTrue(media.reply!!.contains("1️⃣ Brahma"))
        say("1")
        say("1")
        assertEquals(listOf("p-brahma"), state().cart.map { it.productId })
    }
}
