package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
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
import org.junit.Assert.assertNotEquals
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
 * O pedido que o cliente largou no meio não pode ser confirmado sem querer: nem pelo "1 Fazer pedido" que o "meu pedido"
 * mostra, nem por um áudio ou figurinha mandado horas depois. Só nomes inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AbandonedOrderTest {
    private var keySeq = 0
    private val machine = OrderStateMachine { "aband-${++keySeq}" }
    private val formatter = OrderReplyFormatter(withEmojis = true)

    private lateinit var db: AppDatabase
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private var clockMs = LocalDate.of(2026, 12, 17).atTime(19, 0).atZone(zone).toInstant().toEpochMilli()
    private var seq = 0
    private val chat = "wa:" + "a".repeat(64)
    private val client = "c-abandono"

    @Before
    fun setUp() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        seedAdegaCatalog(db)
        db.dao().saveClient(
            ClientEntity(
                id = client,
                name = "Carlos Mendes",
                phone = "",
                source = "whatsapp",
                nameConfirmed = true,
                age18ConfirmedAt = clockMs - 86_400_000L,
                lgpdNoticeShownAt = clockMs - 86_400_000L,
                createdAt = clockMs - 86_400_000L,
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun say(body: String, kind: MediaKind = MediaKind.TEXT): InboundTurnResult {
        clockMs += 1_000L
        val coordinator = OrderConversationCoordinator(db, adegaTurnRunner(db, newOrderKey = { "k-${++keySeq}" })) { false }
        val result = coordinator.process(
            InboundTurn("ev-${++seq}", chat, client, body, kind, clockMs, null),
            preservePendingPrompt = true,
        )
        if (result.reply != null) {
            val id = requireNotNull(result.outboxId)
            assertEquals(1, db.dao().claimOutbox(id, clockMs + 1_000_000L))
            db.dao().finishOutbox(id, "SENT")
        }
        return result
    }

    private suspend fun upToReview() {
        for (body in listOf("Oi", "1", "1", "1", "1", "1", "1", "1", "Rua B, 45", "1")) say(body)
        assertEquals("o roteiro precisa parar no resumo", "REVIEW", db.dao().conversation(chat)?.step)
    }

    private suspend fun orders() = OrderStore(db).openOrdersForClient(client)

    private fun cart() = listOf(toCartLine(AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", Temperature.NONE)!!))

    private fun draftAt(step: OrderStep, pin: Boolean = false) = OrderConversationState(
        step = step,
        orderKey = "aband-0",
        cart = cart(),
        neighborhoodId = AdegaTestFixture.nbCentro.id,
        address = "Rua das Flores, 120",
        hasLocationPin = pin,
        paymentMethod = PaymentMethod.CARD,
        reviewedTotalCents = cart().sumOf { it.lineTotalCents } + AdegaTestFixture.nbCentro.deliveryFeeCents,
    )

    private fun reply(state: OrderConversationState, input: OrderInput, ctx: OrderTurnContext) =
        machine.handle(state, input, ctx) as OrderDecision.Reply

    // ---------- "meu pedido" sem pedido feito ----------

    @Test
    fun `status at the summary shows the summary again, never the main menu whose 1 would place the order`() {
        val status = reply(draftAt(OrderStep.REVIEW), OrderInput("meu pedido"), AdegaTestFixture.context())
        val text = formatter.format(status.reply!!) + "\n" + formatter.options(status.reply!!)
        assertFalse(text, text.contains("Fazer pedido"))
        assertTrue(text, text.contains("Confira seu pedido"))
        assertEquals(OrderStep.REVIEW, status.next.step)
        assertEquals(cart(), status.next.cart)
        assertTrue("um 1 digitado antes de o resumo sair não vale", status.menuRebuilt)
    }

    @Test
    fun `status at the age question and at the erase question repeats the question instead of the main menu`() {
        val noAge = AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer().copy(age18ConfirmedAt = null))
        val age = reply(OrderConversationState(step = OrderStep.ASK_AGE_18, orderKey = "aband-0"), OrderInput("status"), noAge)
        assertEquals(OrderStep.ASK_AGE_18, age.next.step)
        assertTrue("${age.reply}", age.reply is OrderReply.AskAge18)

        val erase = reply(
            OrderConversationState(step = OrderStep.LGPD_CONFIRM, orderKey = "aband-0"),
            OrderInput("status"),
            AdegaTestFixture.context(),
        )
        assertEquals(OrderStep.LGPD_CONFIRM, erase.next.step)
        assertEquals(OrderReply.LgpdConfirm, erase.reply)
        assertTrue(erase.effects.isEmpty())
    }

    @Test
    fun `status while choosing products still answers that there is no order and keeps the cart`() {
        val status = reply(draftAt(OrderStep.CART), OrderInput("status"), AdegaTestFixture.context())
        assertEquals(OrderReply.OrderStatusNone, status.reply)
        assertEquals(OrderStep.CART, status.next.step)
        assertEquals(cart(), status.next.cart)
    }

    // ---------- áudio, figurinha, foto, localização ou "status" depois do tempo esgotado ----------

    @Test
    fun `media or status after the time ran out drops the draft at every step, and the next 1 does not place it`() {
        val expired = AdegaTestFixture.context(timedOut = true)
        val now = AdegaTestFixture.context()
        val inputs = listOf(MediaKind.AUDIO, MediaKind.STICKER, MediaKind.IMAGE, MediaKind.LOCATION).map { OrderInput("", it) } +
            OrderInput("status")
        for (step in OrderStep.entries.filter { it.holdsDraft() }) {
            for (input in inputs) {
                val where = "$step / ${input.text.ifEmpty { input.mediaKind.name }}"
                val answer = reply(draftAt(step), input, expired)
                assertTrue(where, answer.next.cart.isEmpty())
                assertNull(where, answer.next.address)
                assertNotEquals(where, "aband-0", answer.next.orderKey)
                assertEquals(where, OrderStep.MAIN_MENU, answer.next.step)
                val one = machine.handle(answer.next, OrderInput("1"), now)
                assertTrue("$where: o 1 abre o cardápio, nunca faz pedido", one is OrderDecision.Reply)
                assertTrue(where, (one as OrderDecision.Reply).effects.none { it is OrderEffect.EraseCustomer })
            }
        }
    }

    @Test
    fun `media inside the time keeps the draft`() {
        for (step in listOf(OrderStep.CART, OrderStep.ADDRESS_TEXT, OrderStep.REVIEW)) {
            val answer = reply(draftAt(step), OrderInput("", MediaKind.STICKER), AdegaTestFixture.context())
            assertEquals("$step", cart(), answer.next.cart)
            assertEquals("$step", step, answer.next.step)
        }
    }

    @Test
    fun `an audio hours later does not bring yesterday's summary back for a 1 to confirm`() = runBlocking<Unit> {
        upToReview()
        clockMs += 3 * 3_600_000L
        say("", MediaKind.AUDIO)
        say("1")
        assertTrue("nenhum pedido pode nascer sem o resumo na tela", orders().isEmpty())
        assertEquals("CATEGORY", db.dao().conversation(chat)?.step)
    }

    @Test
    fun `the summary shown again by meu pedido still confirms with 1, once`() = runBlocking<Unit> {
        upToReview()
        val again = say("meu pedido")
        assertTrue(again.reply.orEmpty(), again.reply.orEmpty().contains("Confira seu pedido"))
        assertTrue(orders().isEmpty())
        say("1")
        assertEquals(1, orders().size)
    }

    // ---------- trocar o endereço no resumo ----------

    @Test
    fun `changing the address at the summary drops the location sent for the old one`() {
        val ctx = AdegaTestFixture.context()
        val change = reply(draftAt(OrderStep.REVIEW, pin = true), OrderInput("3"), ctx)
        assertEquals(OrderStep.NEIGHBORHOOD, change.next.step)
        assertFalse("a localização era do endereço antigo", change.next.hasLocationPin)
        assertNull(change.next.address)
        assertEquals(cart(), change.next.cart)
        val typed = reply(change.next, OrderInput("1"), ctx)
        assertEquals("pede o endereço novo", OrderStep.ADDRESS_TEXT, typed.next.step)
    }

    @Test
    fun `changing the address at the summary drops the old location for who has a saved address too`() {
        val ctx = AdegaTestFixture.context(
            customer = AdegaTestFixture.confirmedCustomer(
                savedAddress = "Av. Brasil, 450",
                savedNeighborhoodId = AdegaTestFixture.nbVilaNova.id,
            ),
        )
        // Duas unidades: acima do pedido mínimo, senão o carrinho não fecha.
        val twoBags = listOf(toCartLine(AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", Temperature.NONE)!!, 2))
        val change = reply(draftAt(OrderStep.REVIEW, pin = true).copy(cart = twoBags), OrderInput("3"), ctx)
        assertEquals(OrderStep.ADDRESS_CHOICE, change.next.step)
        assertFalse("a localização era do endereço antigo", change.next.hasLocationPin)

        // "voltar" e fechar de novo: a localização abandonada não pode voltar sozinha.
        val back = reply(change.next, OrderInput("voltar"), ctx)
        assertEquals(OrderStep.CART, back.next.step)
        val closing = reply(back.next, OrderInput("1"), ctx)
        assertEquals("pergunta o endereço de novo", OrderStep.ADDRESS_CHOICE, closing.next.step)
        assertFalse(closing.next.hasLocationPin)
        assertNull(closing.next.address)
    }
}
