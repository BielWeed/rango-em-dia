package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.InboundTurnResult
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.adegaTurnRunner
import com.barberflow.app.messaging.seedAdegaCatalog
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
 * O número que o cliente digita só vale para uma tela que CHEGOU até ele. Coordenador, banco e catálogo de verdade; cada
 * chamada de [turn] é um LOTE novo (um coordenador novo, como o processador faz), salvo quando o teste reaproveita o
 * mesmo para representar mensagens do mesmo lote. Só nomes inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ScreenNotDeliveredTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private var clockMs = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
    private var seq = 0
    private var keySeq = 0

    /** Uma conversa de um cliente. */
    private class Chat(val id: String, val clientId: String)

    private var chatSeq = 0

    @Before
    fun setUp() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        seedAdegaCatalog(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun newChat(nameConfirmed: Boolean = true, adult: Boolean = nameConfirmed): Chat {
        chatSeq++
        val chat = Chat("wa:" + chatSeq.toString(16).padStart(64, '0'), "c-$chatSeq")
        val registeredAt = clockMs - 86_400_000L
        db.dao().saveClient(
            ClientEntity(
                id = chat.clientId,
                name = if (nameConfirmed) "Carlos Mendes" else "Contato",
                phone = "",
                source = "whatsapp",
                nameConfirmed = nameConfirmed,
                age18ConfirmedAt = if (adult) registeredAt else null,
                lgpdNoticeShownAt = if (nameConfirmed) registeredAt else null,
                createdAt = registeredAt,
            ),
        )
        return chat
    }

    private fun coordinator(): OrderConversationCoordinator = OrderConversationCoordinator(
        db,
        adegaTurnRunner(db, newOrderKey = { "k-${++keySeq}" }),
    ) { false }

    private suspend fun turn(
        chat: Chat,
        body: String,
        kind: MediaKind = MediaKind.TEXT,
        batch: OrderConversationCoordinator = coordinator(),
    ): InboundTurnResult {
        clockMs += 1_000L
        return batch.process(
            InboundTurn("ev-${++seq}", chat.id, chat.clientId, body, kind, clockMs, null),
            preservePendingPrompt = true,
        )
    }

    private suspend fun finish(outboxId: String, state: String) {
        if (state == "CANCELLED") {
            assertEquals(1, db.dao().cancelOutboxById(outboxId))
        } else {
            assertEquals(1, db.dao().claimOutbox(outboxId, clockMs + 1_000_000L))
            if (state != "UNCERTAIN") db.dao().finishOutbox(outboxId, state)
        }
    }

    /** O cliente fala e a resposta SAI. */
    private suspend fun say(chat: Chat, body: String, kind: MediaKind = MediaKind.TEXT): InboundTurnResult {
        val result = turn(chat, body, kind)
        if (result.reply != null) finish(requireNotNull(result.outboxId), "SENT")
        return result
    }

    private suspend fun sayEach(chat: Chat, vararg bodies: String) {
        for (body in bodies) say(chat, body)
    }

    /** O cliente fala e a resposta NÃO sai (fica em [state]). */
    private suspend fun lose(chat: Chat, body: String, state: String, kind: MediaKind = MediaKind.TEXT): String {
        val result = turn(chat, body, kind)
        val id = requireNotNull(result.outboxId) { "'$body' não respondeu" }
        assertNotNull(result.reply)
        finish(id, state)
        return id
    }

    private suspend fun state(chat: Chat): OrderConversationState = requireNotNull(RoomOrderSessionStore(db).load(chat.id)).state

    /** Tudo o que uma escolha mexeria. A chave do pedido fica de fora: o resumo refeito ganha chave nova. */
    private suspend fun choices(chat: Chat): List<Any?> {
        val s = state(chat)
        val client = requireNotNull(db.dao().client(chat.clientId))
        return listOf(
            s.step, s.cart, s.categoryId, s.selectedProductId, s.selectedVariantId, s.selectedTemperature,
            s.customerBringsDeposit, s.neighborhoodId, s.address, s.paymentMethod, s.cashChangeForCents,
            s.minorThisSession, client.name, client.nameConfirmed, client.age18ConfirmedAt, client.anonymizedAt,
            OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).size,
        )
    }

    private suspend fun outboxSize(): Int = db.dao().outboxMessages().size

    /**
     * A matriz do defeito: a tela nasce de [trigger], fica em [lostState] e o cliente responde [blind] (num lote seguinte).
     * Nada muda, nenhum erro conta, sai UMA mensagem com a tela inteira ([markers]); entregue ela, [next] escolhe.
     */
    private suspend fun assertLostScreenHoldsTheAnswer(
        chat: Chat,
        trigger: String,
        lostState: String,
        blind: List<String>,
        markers: List<String>,
        next: String,
        triggerKind: MediaKind = MediaKind.TEXT,
        advanced: suspend (OrderConversationState) -> Unit,
    ) {
        lose(chat, trigger, lostState, triggerKind)
        for (answer in blind) {
            val before = choices(chat)
            val rows = outboxSize()
            val result = turn(chat, answer)
            val label = "$lostState, '$answer'"
            assertEquals("$label não escolhe nada", before, choices(chat))
            assertEquals("$label não conta erro", 0, state(chat).invalidCount)
            assertFalse(label, result.unrecognizedInput)
            val reply = requireNotNull(result.reply) { "$label: o cliente precisa receber a tela" }
            assertFalse("$label: é a tela, não 'não entendi': $reply", reply.contains("Não consegui"))
            for (marker in markers) assertTrue("$label: falta '$marker' em: $reply", reply.contains(marker))
            assertEquals("$label: uma mensagem só", rows + 1, outboxSize())
            // A tela reapresentada também se perde: o próximo lote segue sem escolher.
            finish(requireNotNull(result.outboxId), lostState)
        }
        val again = turn(chat, blind.first())
        assertNotNull(again.reply)
        finish(requireNotNull(again.outboxId), "SENT")
        say(chat, next)
        advanced(state(chat))
    }

    private val lostStates = listOf("FAILED", "CANCELLED")

    // ---------- matriz: um teste por passo ----------

    @Test
    fun `main menu not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            assertLostScreenHoldsTheAnswer(
                newChat(), "Oi", lost, listOf("2", "4", "3"), listOf("Como podemos ajudar?", "Fazer pedido"), "1",
            ) { assertEquals(OrderStep.CATEGORY, it.step) }
        }
    }

    @Test
    fun `category list not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            say(chat, "Oi")
            assertLostScreenHoldsTheAnswer(chat, "1", lost, listOf("2"), listOf("Escolha uma categoria", "Cervejas"), "1") {
                assertEquals(OrderStep.PRODUCT, it.step)
                assertEquals("cat-cervejas", it.categoryId)
            }
        }
    }

    @Test
    fun `product list not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1")
            assertLostScreenHoldsTheAnswer(chat, "1", lost, listOf("2"), listOf("*Cervejas*", "Brahma"), "1") {
                assertEquals("p-heineken", it.selectedProductId)
            }
        }
    }

    @Test
    fun `variant list not delivered`() = runBlocking<Unit> {
        RoomCatalogRepository(db).saveVariant(
            ProductVariant("v-brahma-un", "p-brahma", "350 ml (un)", naturalPriceCents = null, coldPriceCents = 450L, sortOrder = 2),
        )
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1")
            assertLostScreenHoldsTheAnswer(chat, "2", lost, listOf("2"), listOf("qual embalagem?", "350 ml (un)"), "1") {
                assertEquals(OrderStep.QUANTITY, it.step)
                assertEquals("v-brahma-fardo", it.selectedVariantId)
            }
        }
    }

    @Test
    fun `temperature question not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1")
            assertLostScreenHoldsTheAnswer(chat, "1", lost, listOf("2"), listOf("Gelada ou natural?", "Natural"), "1") {
                assertEquals(OrderStep.QUANTITY, it.step)
                assertEquals("COLD", it.selectedTemperature?.name)
            }
        }
    }

    @Test
    fun `quantity question not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1")
            assertLostScreenHoldsTheAnswer(chat, "1", lost, listOf("2", "01"), listOf("Heineken", "Quantos você quer?"), "3") {
                assertEquals(listOf(3), it.cart.map { line -> line.quantity })
            }
        }
    }

    @Test
    fun `cart not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1", "1")
            assertLostScreenHoldsTheAnswer(chat, "1", lost, listOf("3", "2", "1"), listOf("Seu carrinho", "Heineken"), "1") {
                assertEquals(OrderStep.NEIGHBORHOOD, it.step)
            }
        }
    }

    @Test
    fun `bottle question not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "3", "3")
            assertEquals(OrderStep.CART, state(chat).step)
            assertLostScreenHoldsTheAnswer(chat, "1", lost, listOf("2", "1", "voltar"), listOf("Troca de casco"), "1") {
                assertEquals(OrderStep.NEIGHBORHOOD, it.step)
                assertEquals(true, it.customerBringsDeposit)
            }
        }
    }

    @Test
    fun `neighborhood list not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1", "1", "1")
            assertLostScreenHoldsTheAnswer(chat, "1", lost, listOf("2", "abc"), listOf("Qual é o seu bairro?", "Vila Nova"), "1") {
                assertEquals("nb-centro", it.neighborhoodId)
            }
        }
    }

    @Test
    fun `address question not delivered - the typed text is not saved`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1", "1", "1", "1")
            assertLostScreenHoldsTheAnswer(
                chat, "1", lost, listOf("Rua Nova, 10, casa azul", "2"), listOf("Endereço em Centro", "ponto de referência"),
                "Rua das Flores, 120",
            ) {
                assertEquals(OrderStep.PAYMENT, it.step)
                assertEquals("Rua das Flores, 120", it.address)
            }
        }
    }

    @Test
    fun `location complement question not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1", "1", "1", "1", "1")
            assertEquals(OrderStep.ADDRESS_TEXT, state(chat).step)
            assertLostScreenHoldsTheAnswer(
                chat, "", lost, listOf("10 portão azul"), listOf("Localização recebida!", "número da casa"), "12 portão azul",
                triggerKind = MediaKind.LOCATION,
            ) {
                assertEquals(OrderStep.PAYMENT, it.step)
                assertTrue(it.address.orEmpty(), it.address.orEmpty().endsWith("12 portão azul"))
            }
        }
    }

    @Test
    fun `payment question not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1", "1", "1", "1", "1")
            assertLostScreenHoldsTheAnswer(chat, "Rua B, 45", lost, listOf("2"), listOf("Como você vai pagar?", "Pix"), "1") {
                assertEquals(OrderStep.REVIEW, it.step)
                assertEquals("PIX", it.paymentMethod?.name)
            }
        }
    }

    @Test
    fun `change question not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1", "1", "1", "1", "1", "Rua B, 45")
            assertLostScreenHoldsTheAnswer(chat, "4", lost, listOf("1", "100"), listOf("Troco para quanto?"), "100") {
                assertEquals(OrderStep.REVIEW, it.step)
                assertEquals(10_000L, it.cashChangeForCents)
            }
        }
    }

    @Test
    fun `order summary not delivered - 1, 2, 3 and text only get the summary again`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1", "1", "1", "1", "1", "Rua B, 45")
            assertLostScreenHoldsTheAnswer(
                chat, "1", lost, listOf("2", "3", "pode mandar", "1"), listOf("Heineken", "Rua B, 45", "Confirmar pedido"), "1",
            ) { assertEquals(OrderStep.COMPLETE, it.step) }
        }
    }

    @Test
    fun `name question not delivered - the text is not saved as the name`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat(nameConfirmed = false)
            assertLostScreenHoldsTheAnswer(
                chat, "Oi", lost, listOf("Diego Costa", "2"), listOf("Bem-vindo", "qual é o seu *nome*?"), "Bruno Lima",
            ) {
                assertEquals(OrderStep.ASK_AGE_18, it.step)
                assertEquals("Bruno Lima", db.dao().client(chat.clientId)?.name)
            }
        }
    }

    @Test
    fun `adult question not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat(adult = false)
            assertLostScreenHoldsTheAnswer(chat, "Oi", lost, listOf("2", "1"), listOf("18 anos ou mais"), "1") {
                assertEquals(OrderStep.MAIN_MENU, it.step)
                assertNotNull(db.dao().client(chat.clientId)?.age18ConfirmedAt)
            }
        }
    }

    @Test
    fun `erase data question not delivered - 1 does not erase anything`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            say(chat, "Oi")
            assertLostScreenHoldsTheAnswer(chat, "APAGAR", lost, listOf("1"), listOf("apagar meus dados", "Cancelar"), "2") {
                assertEquals(OrderStep.MAIN_MENU, it.step)
                assertNull(db.dao().client(chat.clientId)?.anonymizedAt)
            }
        }
    }

    /** Um pedido inteiro, já ENTREGUE: número novo com pedido em andamento não começa o segundo. */
    private suspend fun completeOrder(chat: Chat) {
        sayEach(chat, "Oi", "1", "1", "1", "1", "1", "1", "1", "Rua B, 45", "1", "1")
        assertEquals(OrderStep.COMPLETE, state(chat).step)
        val store = OrderStore(db)
        val order = store.openOrdersForClient(chat.clientId).single()
        for (to in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            assertTrue(store.moveStatus(order.id, to, clockMs, null) is StatusChangeResult.Moved)
        }
    }

    @Test
    fun `repeat last order screen not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            completeOrder(chat)
            say(chat, "Oi")
            assertLostScreenHoldsTheAnswer(chat, "2", lost, listOf("1", "3"), listOf("Seu último pedido", "Rua B, 45"), "1") {
                assertEquals(OrderStep.PAYMENT, it.step)
            }
        }
    }

    @Test
    fun `saved address question not delivered`() = runBlocking<Unit> {
        for (lost in lostStates) {
            val chat = newChat()
            completeOrder(chat)
            sayEach(chat, "Oi", "1", "1", "1", "1", "1")
            assertEquals(OrderStep.CART, state(chat).step)
            assertLostScreenHoldsTheAnswer(chat, "1", lost, listOf("1", "2"), listOf("Último endereço", "Rua B, 45"), "1") {
                assertEquals(OrderStep.PAYMENT, it.step)
            }
        }
    }

    // ---------- lote anterior ainda na fila ----------

    @Test
    fun `screen still queued from an earlier batch - the same row goes out and nothing is chosen`() = runBlocking<Unit> {
        val chat = newChat()
        say(chat, "Oi")
        val screen = requireNotNull(turn(chat, "1").outboxId) // categorias, presas na fila
        for (answer in listOf("2", "abc", "voltar", "3")) {
            val before = state(chat)
            val rows = outboxSize()
            val result = turn(chat, answer)
            assertNull("'$answer' não cria outra resposta", result.reply)
            assertEquals("'$answer' manda a tela presa", screen, result.outboxId)
            assertEquals(before, state(chat))
            assertEquals(rows, outboxSize())
            assertEquals("PENDING", db.dao().outboxMessage(screen)?.state)
        }
        finish(screen, "SENT")
        say(chat, "1")
        assertEquals(OrderStep.PRODUCT, state(chat).step)
    }

    @Test
    fun `address typed while the address question is still queued from an earlier batch is not saved`() = runBlocking<Unit> {
        val chat = newChat()
        sayEach(chat, "Oi", "1", "1", "1", "1", "1", "1")
        val screen = requireNotNull(turn(chat, "1").outboxId)
        val result = turn(chat, "Rua Nova, 10")
        assertEquals(screen, result.outboxId)
        assertNull(result.reply)
        assertNull(state(chat).address)
    }

    // ---------- digitar adiantado no mesmo lote ----------

    @Test
    fun `typing ahead in the same batch still works`() = runBlocking<Unit> {
        val chat = newChat()
        say(chat, "Oi")
        val batch = coordinator()
        turn(chat, "1", batch = batch)
        val second = turn(chat, "1", batch = batch)
        assertNotNull(second.reply)
        assertEquals(OrderStep.PRODUCT, state(chat).step)
        val third = turn(chat, "1", batch = batch)
        assertNotNull(third.reply)
        assertEquals("p-heineken", state(chat).selectedProductId)
    }

    @Test
    fun `two answers in one batch over a lost screen - one reprint and the second one chooses nothing either`() = runBlocking<Unit> {
        val chat = newChat()
        say(chat, "Oi")
        lose(chat, "1", "FAILED")
        val batch = coordinator()
        val first = turn(chat, "2", batch = batch)
        assertNotNull(first.reply)
        val before = state(chat)
        val second = turn(chat, "2", batch = batch)
        assertNull("o cliente ainda não viu a tela reapresentada", second.reply)
        assertEquals(first.outboxId, second.outboxId)
        assertEquals(before, state(chat))
        assertEquals(OrderStep.CATEGORY, state(chat).step)
    }

    // ---------- respostas laterais ----------

    @Test
    fun `a side reply over a delivered screen does not turn it into not delivered`() = runBlocking<Unit> {
        for (side in listOf("status", "abc", "figurinha")) {
            val chat = newChat()
            sayEach(chat, "Oi", "1")
            val kind = if (side == "figurinha") MediaKind.STICKER else MediaKind.TEXT
            lose(chat, side, "FAILED", kind)
            say(chat, "1")
            assertEquals("$side: a lista já vista continua valendo", OrderStep.PRODUCT, state(chat).step)
        }
    }

    @Test
    fun `status over a lost erase question brings the question back, and 1 only erases after it goes out`() = runBlocking<Unit> {
        val chat = newChat()
        say(chat, "Oi")
        lose(chat, "APAGAR", "FAILED")
        lose(chat, "status", "FAILED")
        val result = turn(chat, "1")
        assertNull("o 1 não apaga: a pergunta nunca chegou", db.dao().client(chat.clientId)?.anonymizedAt)
        assertEquals(OrderStep.LGPD_CONFIRM, state(chat).step)
        assertTrue(result.reply.orEmpty(), result.reply.orEmpty().contains("apagar meus dados"))

        val shown = newChat()
        say(shown, "Oi")
        lose(shown, "APAGAR", "FAILED")
        val again = say(shown, "status")
        assertTrue(again.reply.orEmpty(), again.reply.orEmpty().contains("apagar meus dados"))
        say(shown, "1")
        assertNotNull(db.dao().client(shown.clientId)?.anonymizedAt)
    }

    @Test
    fun `media over a lost erase question does not let 1 erase`() = runBlocking<Unit> {
        val chat = newChat()
        say(chat, "Oi")
        lose(chat, "APAGAR", "CANCELLED")
        say(chat, "", MediaKind.STICKER)
        turn(chat, "1")
        assertNull(db.dao().client(chat.clientId)?.anonymizedAt)
        assertEquals(OrderStep.LGPD_CONFIRM, state(chat).step)
    }

    @Test
    fun `a sticker over a lost saved address question does not let 1 use an address the client never saw`() = runBlocking<Unit> {
        val chat = newChat()
        completeOrder(chat)
        sayEach(chat, "Oi", "1", "1", "1", "1", "1")
        lose(chat, "1", "FAILED")
        say(chat, "", MediaKind.STICKER)
        val result = turn(chat, "1")
        assertEquals(OrderStep.ADDRESS_CHOICE, state(chat).step)
        assertTrue(result.reply.orEmpty(), result.reply.orEmpty().contains("Rua B, 45"))
    }

    @Test
    fun `a sticker over a lost cart does not let 1 close a cart the client never saw`() = runBlocking<Unit> {
        for (kind in listOf(MediaKind.STICKER, MediaKind.LOCATION)) {
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1", "1")
            lose(chat, "1", "FAILED")
            say(chat, "", kind)
            val result = turn(chat, "1")
            assertEquals("$kind", OrderStep.CART, state(chat).step)
            assertTrue(result.reply.orEmpty(), result.reply.orEmpty().contains("Seu carrinho"))
        }
    }

    @Test
    fun `media over a lost cart with a category gone still does not count as the cart`() = runBlocking<Unit> {
        val catalog = RoomCatalogRepository(db)
        val spirits = Category("cat-destilados", "Destilados e Combos", sortOrder = 2)
        for (kind in listOf(MediaKind.STICKER, MediaKind.LOCATION)) {
            catalog.saveCategory(spirits)
            val chat = newChat()
            sayEach(chat, "Oi", "1", "1", "1", "1")
            lose(chat, "1", "FAILED")
            assertTrue("o carrinho oferece a categoria que vai sumir", "cat:cat-destilados" in state(chat).menu)
            catalog.saveCategory(spirits.copy(active = false))
            say(chat, "", kind)
            assertFalse("a resposta refez as categorias", "cat:cat-destilados" in state(chat).menu)
            val result = turn(chat, "1")
            assertEquals("$kind", OrderStep.CART, state(chat).step)
            assertTrue(result.reply.orEmpty(), result.reply.orEmpty().contains("Seu carrinho"))
        }
    }

    @Test
    fun `a location over a lost neighborhood list shows the whole list, so the next number chooses`() = runBlocking<Unit> {
        val chat = newChat()
        sayEach(chat, "Oi", "1", "1", "1", "1", "1")
        lose(chat, "1", "FAILED")
        val shown = say(chat, "", MediaKind.LOCATION)
        assertTrue(shown.reply.orEmpty(), shown.reply.orEmpty().contains("Vila Nova"))
        say(chat, "1")
        assertEquals("nb-centro", state(chat).neighborhoodId)
    }

    @Test
    fun `media over a lost main menu shows the four options, so the next number chooses`() = runBlocking<Unit> {
        for (kind in listOf(MediaKind.STICKER, MediaKind.LOCATION)) {
            val chat = newChat()
            lose(chat, "Oi", "FAILED")
            val shown = say(chat, "", kind)
            assertTrue(shown.reply.orEmpty(), shown.reply.orEmpty().contains("Fazer pedido"))
            say(chat, "1")
            assertEquals("$kind", OrderStep.CATEGORY, state(chat).step)
        }
    }

    @Test
    fun `a screen still queued when the store closes gives the closed notice, not the old screen`() = runBlocking<Unit> {
        val store = RoomStoreRepository(db)
        val openStore = store.settings()
        for (answer in listOf("1", "abc")) {
            store.saveSettings(openStore)
            val chat = newChat()
            say(chat, "Oi")
            val screen = requireNotNull(turn(chat, "1").outboxId)
            store.saveSettings(openStore.copy(isOpen = false))
            val result = turn(chat, answer)
            assertTrue("$answer: ${result.reply}", result.reply.orEmpty().contains("Assim que abrirmos"))
            assertEquals("a tela velha não sai depois", "CANCELLED", db.dao().outboxMessage(screen)?.state)
            assertEquals(OrderStep.START, state(chat).step)
        }
        // O APAGAR roda mesmo com a loja fechada: a pergunta presa é que sai, sem apagar.
        val chat = newChat()
        val question = requireNotNull(turn(chat, "APAGAR").outboxId)
        assertEquals(question, turn(chat, "1").outboxId)
        assertNull(db.dao().client(chat.clientId)?.anonymizedAt)
    }

    @Test
    fun `asking again with 0 over a lost name question counts the new question as the screen`() = runBlocking<Unit> {
        val chat = newChat(nameConfirmed = false)
        lose(chat, "Oi", "FAILED")
        say(chat, "0")
        say(chat, "Bruno Lima")
        assertEquals("Bruno Lima", db.dao().client(chat.clientId)?.name)
    }

    // ---------- o que não muda ----------

    @Test
    fun `global commands over a lost screen keep working`() = runBlocking<Unit> {
        for ((word, step) in listOf("0" to OrderStep.MAIN_MENU, "loja" to OrderStep.HANDOFF, "APAGAR" to OrderStep.LGPD_CONFIRM)) {
            val chat = newChat()
            say(chat, "Oi")
            lose(chat, "1", "FAILED")
            assertNotNull(turn(chat, word).reply)
            assertEquals(word, step, state(chat).step)
        }
    }

    @Test
    fun `uncertain counts as delivered`() = runBlocking<Unit> {
        val chat = newChat()
        say(chat, "Oi")
        lose(chat, "1", "UNCERTAIN")
        say(chat, "1")
        assertEquals(OrderStep.PRODUCT, state(chat).step)
    }

    @Test
    fun `acknowledging uncertain replies does not turn them into not delivered`() = runBlocking<Unit> {
        val chats = List(3) { newChat() }
        for (chat in chats) {
            say(chat, "Oi")
            lose(chat, "1", "UNCERTAIN")
        }
        // "Já conferi" nas telas de saúde: as três viram FAILED, sem eco nenhum.
        assertEquals(3, db.dao().acknowledgeUncertainOutbox())
        for (chat in chats) {
            say(chat, "1")
            assertEquals(OrderStep.PRODUCT, state(chat).step)
        }
    }

    @Test
    fun `summary acknowledged as uncertain - the first 1 confirms the order`() = runBlocking<Unit> {
        val chat = newChat()
        sayEach(chat, "Oi", "1", "1", "1", "1", "1", "1", "1", "Rua B, 45")
        lose(chat, "1", "UNCERTAIN")
        assertEquals(OrderStep.REVIEW, state(chat).step)
        assertEquals(1, db.dao().acknowledgeUncertainOutbox())

        say(chat, "1")
        assertEquals(OrderStep.COMPLETE, state(chat).step)
    }

    @Test
    fun `a reply that really failed is still shown again after the acknowledgement`() = runBlocking<Unit> {
        val chat = newChat()
        say(chat, "Oi")
        lose(chat, "1", "FAILED")
        val other = newChat()
        say(other, "Oi")
        lose(other, "1", "UNCERTAIN")
        assertEquals(1, db.dao().acknowledgeUncertainOutbox())

        val again = turn(chat, "1")
        assertEquals(OrderStep.CATEGORY, state(chat).step)
        assertTrue(again.reply.orEmpty(), again.reply.orEmpty().contains("Escolha uma categoria"))
    }

    @Test
    fun `screen row that no longer exists - reprinted once, then the answer counts`() = runBlocking<Unit> {
        val chat = newChat()
        say(chat, "Oi")
        val screen = requireNotNull(say(chat, "1").outboxId)
        db.openHelper.writableDatabase.execSQL("DELETE FROM outbox WHERE id = '$screen'")

        val first = turn(chat, "1")
        assertEquals(OrderStep.CATEGORY, state(chat).step)
        assertTrue(first.reply.orEmpty(), first.reply.orEmpty().contains("Escolha uma categoria"))
        finish(requireNotNull(first.outboxId), "SENT")
        say(chat, "1")
        assertEquals(OrderStep.PRODUCT, state(chat).step)
    }

    @Test
    fun `state saved by the previous version counts as delivered`() = runBlocking<Unit> {
        val chat = newChat()
        say(chat, "Oi")
        lose(chat, "1", "FAILED")
        val menu = requireNotNull(db.menus().get(chat.id))
        val legacy = org.json.JSONObject(menu.itemsJson).apply {
            remove("screenOutboxId")
            remove("rebuiltOutboxId")
        }
        db.menus().save(menu.copy(itemsJson = legacy.toString()))
        say(chat, "1")
        assertEquals("ninguém fica preso na atualização", OrderStep.PRODUCT, state(chat).step)
    }

    @Test
    fun `the reprinted screen shows the price and stock of now`() = runBlocking<Unit> {
        val chat = newChat()
        sayEach(chat, "Oi", "1")
        lose(chat, "1", "FAILED")
        RoomCatalogRepository(db).setProductInStock("p-brahma", false)

        val result = turn(chat, "2")
        val reply = result.reply.orEmpty()
        assertFalse(reply, reply.contains("Brahma"))
        assertTrue(reply, reply.contains("2️⃣ Skol Litrão"))
        assertNull(state(chat).selectedProductId)
        finish(requireNotNull(result.outboxId), "SENT")
        say(chat, "2")
        assertEquals("p-skol-litrao", state(chat).selectedProductId)
    }

    @Test
    fun `a closed store and a timeout keep their own replies over a lost screen`() = runBlocking<Unit> {
        val late = newChat()
        say(late, "Oi")
        lose(late, "1", "FAILED")
        clockMs += 121 * 60_000L
        val expired = turn(late, "2")
        assertEquals(OrderStep.MAIN_MENU, state(late).step)
        assertTrue(expired.reply.orEmpty(), expired.reply.orEmpty().contains("recomeçamos"))

        val closed = newChat()
        say(closed, "Oi")
        lose(closed, "1", "FAILED")
        val store = RoomStoreRepository(db)
        store.saveSettings(store.settings().copy(isOpen = false))
        val notice = turn(closed, "2")
        assertEquals(OrderStep.START, state(closed).step)
        assertTrue(notice.reply.orEmpty(), notice.reply.orEmpty().contains("Assim que abrirmos"))
    }
}
