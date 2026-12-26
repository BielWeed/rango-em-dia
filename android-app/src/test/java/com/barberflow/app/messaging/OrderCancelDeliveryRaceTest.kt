package com.barberflow.app.messaging

import android.content.Context
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.testOrderEntity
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

/**
 * A corrida entre a reserva da linha e a entrega: a loja cancela (ou recusa) o pedido, ou a dona apaga os dados do cliente,
 * DEPOIS de o despachante reivindicar a linha e ANTES de o WhatsApp receber o texto (porte do Barber Flow 8e86c2b + 9810a61).
 * O "no meio" é o adaptador [racing]: faz a ação da loja e só então entrega pela porta de verdade ([deliverOperationalReply]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrderCancelDeliveryRaceTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private var t: Long = clock
    private var expected: ConversationBinding? = null

    private val notice =
        "Certo! Já avisei a *Adega do Zé*. Alguém vai te responder por aqui em breve. " +
            "Se quiser voltar ao atendimento automático, é só mandar o número 0. 👋"

    /** Falso = a notificação do lote já não é a atual (no serviço real, `currentMatches()` entra no portão de envio). */
    private var notificationCurrent = true
    private var sendCalls = 0

    private val gated = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult = deliverOperationalReply(
            bindings = bindings,
            settings = settings,
            expected = expected,
            conversationId = conversationId,
            now = { t },
            extraPermitted = { notificationCurrent },
            effect = {
                fake.sent += conversationId to body
                SendResult.Sent
            },
        )
    }

    /** Faz [midFlight] com a linha já reservada, só no PRIMEIRO envio; depois entrega pela porta de verdade. */
    private fun racing(midFlight: suspend () -> Unit) = racingWithBody { midFlight() }

    /** Como [racing], recebendo o texto efetivo (`body`) entregue ao adaptador. */
    private fun racingWithBody(midFlight: suspend (String) -> Unit) = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult {
            sendCalls++
            if (sendCalls == 1) midFlight(body)
            return gated.send(conversationId, body)
        }
    }

    private fun proc(
        adapter: MessagingAdapter = gated,
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { notificationCurrent },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { !settings.paused },
        now = { t },
        onDispatch = { expected = it },
        settings = settings,
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = orderEngine(),
        onOwnerNotice = { n -> OwnerNoticeDelivery.deliver(context, db, n) },
    )

    private val safetyPrefs get() = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
    private fun hourQuota(): Int = safetyPrefs.getInt("op_hour_count", 0)
    private fun chatQuota(): Int = safetyPrefs.getInt("op_count_${NotificationParser.digest(chat)}", 0)
    private fun failures(): Int = safetyPrefs.getInt("op_failures", 0)

    private fun sent(): List<String> = fake.sent.map { it.second }
    private suspend fun row(id: String): OutboxEntity = requireNotNull(db.dao().outboxMessage(id)) { "sem linha $id" }
    private suspend fun orderId(): String = allOrders().single().order.id

    private suspend fun cancelOrder(id: String? = null) {
        val target = id ?: orderId()
        assertTrue(OrderStore(db).moveStatus(target, OrderStatus.CANCELLED, t, "Recusado pela loja") is StatusChangeResult.Moved)
    }

    private suspend fun ownerErases() {
        assertTrue(RoomCustomerRepository(db).eraseClientByOwner("client", t) is EraseResult.Erased)
    }

    private suspend fun assertNoRowOfTheChatKeepsText() {
        for (r in db.dao().outboxMessages().filter { it.conversationId == chat }) {
            assertEquals("texto de ${r.id} (${r.state}) continua guardado", "", r.body)
        }
    }

    /** Leva a conversa até a revisão do pedido ("1" confirma). */
    private suspend fun goToReview() {
        say(chat, *untilReview)
        assertEquals("REVIEW", db.dao().conversation(chat)?.step)
        fake.sent.clear()
        t = clock + 60_000L
    }

    @Before fun setupRace() {
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        t = clock
        expected = null
        notificationCurrent = true
        sendCalls = 0
    }

    @After fun teardownRace() {
        settings.setListenerConnected(false)
    }

    // ---- Loja cancela o pedido com a resposta em voo -----------------------------------------------------------------

    @Test fun `control - the confirmation that nobody cancels goes out once and costs one reply`() = runBlocking {
        goToReview()
        val hour = hourQuota()
        val minute = chatQuota()

        assertEquals(SendResult.Sent, proc().process(batch(chat, event("c1", "1", t))))

        assertEquals(1, sent().size)
        assertTrue(sent().single().contains("Pedido #14"))
        assertEquals("SENT", row("reply:c1").state)
        assertEquals(1, row("reply:c1").attempts)
        assertEquals(hour + 1, hourQuota())
        assertEquals(minute + 1, chatQuota())
    }

    @Test fun `an order cancelled between the claim and the delivery sends no confirmation and costs nothing`() = runBlocking {
        goToReview()
        val hour = hourQuota()
        val minute = chatQuota()
        val events = batch(chat, event("c1", "1", t))

        proc(adapter = racing {
            assertEquals("a linha já está reservada", "UNCERTAIN", row("reply:c1").state)
            cancelOrder()
        }).process(events)

        assertEquals("\"Pedido recebido\" de pedido cancelado não sai", emptyList<String>(), sent())
        assertEquals("CANCELLED", row("reply:c1").state)
        assertEquals(1, row("reply:c1").attempts)
        assertEquals(hour, hourQuota())
        assertEquals(minute, chatQuota())
        assertTrue("a loja cancelou: nada de alerta", settings.dismissedConfirmationWarnings.isEmpty())
        assertEquals(0, failures())
        assertNull(findOperationalPendingRetryAt(db, events, orderEngine()))
        // Reprocessar o mesmo lote não ressuscita a confirmação.
        proc().process(events)
        assertEquals(emptyList<String>(), sent())
    }

    @Test fun `combined with the store notice, only the notice goes out, once, in the same processing`() = runBlocking {
        goToReview()
        t += 2000
        val hour = hourQuota()
        val minute = chatQuota()
        val events = batch(chat, event("c1", "1", t - 1), event("c2", "atendente", t))

        val result = proc(adapter = racing {
            assertEquals("UNCERTAIN", row("reply:c1").state)
            assertEquals("UNCERTAIN", row("reply:c2").state)
            cancelOrder()
        }).process(events)

        assertEquals("o aviso não espera a próxima mensagem do cliente", SendResult.Sent, result)
        assertEquals(listOf(notice), sent())
        assertEquals("CANCELLED", row("reply:c1").state)
        assertEquals("SENT", row("reply:c2").state)
        assertEquals("a volta barrada não gasta tentativa", 1, row("reply:c2").attempts)
        assertEquals("a linha guarda o texto que saiu", notice, row("reply:c2").body)
        assertEquals("uma resposta só na cota", hour + 1, hourQuota())
        assertEquals(minute + 1, chatQuota())
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        assertEquals(0, failures())
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
        proc().process(events)
        assertEquals("reprocessar não duplica", listOf(notice), sent())
    }

    @Test fun `combined with the menu of the client who came back with 0, only the menu goes out, once`() = runBlocking {
        goToReview()
        t += 3000
        val hour = hourQuota()
        val minute = chatQuota()
        val events = batch(chat, event("c1", "1", t - 2), event("c2", "atendente", t - 1), event("c3", "0", t))
        var menu = ""

        val result = proc(adapter = racingWithBody { combined ->
            assertEquals("UNCERTAIN", row("reply:c1").state)
            assertTrue("o envio é o combinado", combined.startsWith(row("reply:c1").body + "\n\n"))
            menu = combined.removePrefix(row("reply:c1").body + "\n\n")
            assertEquals("o banco mantém o menu puro antes da entrega", menu, row("reply:c3").body)
            cancelOrder()
        }).process(events)

        assertEquals(SendResult.Sent, result)
        assertEquals(listOf(menu), sent())
        assertEquals("CANCELLED", row("reply:c1").state)
        assertEquals("SENT", row("reply:c3").state)
        assertEquals(1, row("reply:c3").attempts)
        assertEquals(menu, row("reply:c3").body)
        assertEquals(hour + 1, hourQuota())
        assertEquals(minute + 1, chatQuota())
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    @Test fun `with two confirmations in one notice, only the cancelled one is left out`() = runBlocking {
        t = clock + 60_000L
        proc().process(batch(chat, event("ask", "atendente", t)))
        assertEquals(listOf(notice), sent())
        fake.sent.clear()
        t += 11 * 60_000L
        expected = bindings.get(chat)
        db.dao().enqueue(OutboxEntity("reply:a", chat, "Pedido A recebido", "confirm:a|o:ord-a"))
        db.dao().enqueue(OutboxEntity("reply:b", chat, "Pedido B recebido", "confirm:b|o:ord-b"))
        db.dao().enqueue(OutboxEntity("reply:w", chat, HumanWaiting.REMINDER, HumanWaiting.waitKey(chat, t, "w")))
        val hour = hourQuota()
        val adapter = racing {
            assertEquals(1, db.orders().cancelConfirmationsForOrder("client", "ord-a"))
        }
        val dispatcher = OutboxDispatcher(db, adapter, pauseGate = { false }, retryUnavailable = true, now = { t })

        assertEquals(SendResult.Sent, dispatcher.dispatch("reply:w", listOf("reply:a", "reply:b")))

        assertEquals(2, sendCalls)
        assertEquals(listOf("Pedido B recebido\n\n" + HumanWaiting.REMINDER), sent())
        assertEquals("CANCELLED", row("reply:a").state)
        assertEquals("SENT", row("reply:b").state)
        assertEquals("SENT", row("reply:w").state)
        assertEquals(1, row("reply:b").attempts)
        assertEquals(1, row("reply:w").attempts)
        assertEquals(hour + 1, hourQuota())
        assertNull("repetir a chamada não duplica", dispatcher.dispatch("reply:w", listOf("reply:a", "reply:b")))
        assertEquals(2, sendCalls)
    }

    @Test fun `the notice on its last attempt still goes out when the partner is cancelled in flight`() = runBlocking {
        t = clock + 60_000L
        proc().process(batch(chat, event("ask", "atendente", t)))
        fake.sent.clear()
        t += 11 * 60_000L
        expected = bindings.get(chat)
        db.dao().enqueue(OutboxEntity("reply:a", chat, "Pedido A recebido", "confirm:a|o:ord-a", attempts = 2))
        db.dao().enqueue(OutboxEntity("reply:w", chat, HumanWaiting.REMINDER, HumanWaiting.waitKey(chat, t, "w"), attempts = 2))
        val dispatcher = OutboxDispatcher(
            db,
            racing { db.orders().cancelConfirmationsForOrder("client", "ord-a") },
            pauseGate = { false },
            retryUnavailable = true,
            now = { t },
        )

        assertEquals(SendResult.Sent, dispatcher.dispatch("reply:w", listOf("reply:a")))

        assertEquals(listOf(HumanWaiting.REMINDER), sent())
        assertEquals("SENT", row("reply:w").state)
        assertEquals(3, row("reply:w").attempts)
    }

    @Test fun `a combined send that ends unavailable for good keeps the line's own text, not the combined one`() = runBlocking {
        t = clock + 60_000L
        proc().process(batch(chat, event("ask", "atendente", t)))
        t += 11 * 60_000L
        db.dao().enqueue(OutboxEntity("reply:a", chat, "Pedido A recebido", "confirm:a|o:ord-a"))
        db.dao().enqueue(OutboxEntity("reply:w", chat, HumanWaiting.REMINDER, HumanWaiting.waitKey(chat, t, "w")))
        val closed = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult =
                SendResult.Unavailable("Notificação indisponível")
        }

        OutboxDispatcher(db, closed, pauseGate = { false }, now = { t }, cancelOnUnavailable = true)
            .dispatch("reply:w", listOf("reply:a"))

        assertEquals("CANCELLED", row("reply:w").state)
        assertEquals("o histórico não pode mostrar uma confirmação que não saiu", HumanWaiting.REMINDER, row("reply:w").body)
    }

    @Test fun `the notification changing at the same moment keeps the notice for the next one, without losing an attempt`() = runBlocking {
        goToReview()
        t += 2000
        val events = arrayOf(event("c1", "1", t - 1), event("c2", "atendente", t))
        val hour = hourQuota()

        proc(adapter = racing { cancelOrder(); notificationCurrent = false }).process(batch(chat, *events))

        assertEquals(emptyList<String>(), sent())
        assertEquals("CANCELLED", row("reply:c1").state)
        assertEquals("PENDING", row("reply:c2").state)
        assertEquals(0, row("reply:c2").attempts)
        assertEquals(notice, row("reply:c2").body)
        assertEquals(hour, hourQuota())
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        notificationCurrent = true
        t += 2000
        proc().process(batch(chat, *events))
        assertEquals(listOf(notice), sent())
        assertEquals(1, row("reply:c2").attempts)
        assertEquals(hour + 1, hourQuota())
    }

    @Test fun `an isolated confirmation cancelled in flight does not strand the next answer of the same batch`() = runBlocking {
        goToReview()
        t += 2000
        val hour = hourQuota()
        val minute = chatQuota()
        var pacings = 0
        val events = batch(chat, event("c1", "1", t - 1), event("c2", "obrigado", t))
        var menu = ""

        val result = proc(
            adapter = racing {
                assertEquals("UNCERTAIN", row("reply:c1").state)
                assertEquals("PENDING", row("reply:c2").state)
                menu = row("reply:c2").body
                cancelOrder()
            },
            pacing = ReplyPacing { pacings++ },
        ).process(events)

        assertEquals(SendResult.Sent, result)
        assertEquals(listOf(menu), sent())
        assertEquals("CANCELLED", row("reply:c1").state)
        assertEquals("SENT", row("reply:c2").state)
        assertEquals(1, row("reply:c2").attempts)
        assertEquals("a espera humanizada é uma por lote", 1, pacings)
        assertEquals(hour + 1, hourQuota())
        assertEquals(minute + 1, chatQuota())
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        proc().process(events)
        assertEquals(listOf(menu), sent())
    }

    @Test fun `an isolated confirmation cancelled during the pacing wait does not strand the next answer either`() = runBlocking {
        goToReview()
        t += 2000
        val hour = hourQuota()
        var menu = ""
        var pacings = 0

        val result = proc(
            pacing = ReplyPacing {
                pacings++
                if (pacings == 1) {
                    menu = row("reply:c2").body
                    cancelOrder()
                }
            },
        ).process(batch(chat, event("c1", "1", t - 1), event("c2", "obrigado", t)))

        assertEquals(SendResult.Sent, result)
        assertEquals(listOf(menu), sent())
        assertEquals("CANCELLED", row("reply:c1").state)
        assertEquals("SENT", row("reply:c2").state)
        assertEquals(1, pacings)
        assertEquals(hour + 1, hourQuota())
    }

    @Test fun `the confirmation of another order in the same batch still goes out when the first one is cancelled in flight`() = runBlocking {
        goToReview()
        db.orders().insertOrder(testOrderEntity(id = "ord-old", orderNumber = 3, clientId = "client", status = "NEW", createdAt = t - OpenOrderPolicy.OPEN_ORDER_WINDOW_MS - 1000))
        t += 2000
        db.dao().insertEvent(InboundEventEntity("old", t - 500))
        db.dao().enqueue(OutboxEntity("reply:old", chat, "Pedido #3 recebido", "confirm:old|o:ord-old"))
        val hour = hourQuota()

        val result = proc(adapter = racing {
            assertEquals("UNCERTAIN", row("reply:old").state)
            cancelOrder("ord-old")
        }).process(batch(chat, event("old", "1", t - 500), event("c1", "1", t)))

        assertEquals(SendResult.Sent, result)
        assertEquals(1, sent().size)
        assertTrue("sai a do pedido que vale: ${sent()}", sent().single().contains("Pedido #14"))
        assertEquals("CANCELLED", row("reply:old").state)
        assertEquals("SENT", row("reply:c1").state)
        assertEquals(hour + 1, hourQuota())
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `a line scheduled again without spending an attempt is found by the service retry`() = runBlocking {
        db.dao().enqueue(OutboxEntity("reply:z", chat, "Oi", "reply:z", attempts = 0, nextAttemptAt = clock + 5_000L))

        assertEquals(clock + 5_000L, findOperationalPendingRetryAt(db, batch(chat, event("z", "oi")), orderEngine()))
    }

    // ---- Pausa ou conversa assumida entre duas confirmações (porte do Barber Flow eab29b6) ----------------------------

    /** Um pedido antigo com a confirmação ainda na fila e o "1" do pedido novo: duas confirmações no mesmo lote. */
    private suspend fun twoConfirmations(oldAttempts: Int = 0): OperationalBatch {
        goToReview()
        db.orders().insertOrder(testOrderEntity(id = "ord-old", orderNumber = 3, clientId = "client", status = "NEW", createdAt = t - OpenOrderPolicy.OPEN_ORDER_WINDOW_MS - 1000))
        t += 2000
        db.dao().insertEvent(InboundEventEntity("old", t - 500))
        db.dao().enqueue(OutboxEntity("reply:old", chat, "Pedido #3 recebido", "confirm:old|o:ord-old", attempts = oldAttempts))
        return batch(chat, event("old", "1", t - 500), event("c1", "1", t))
    }

    /** Faz [midFlight] com a linha do envio número [call] já reservada. */
    private fun racingAt(call: Int, midFlight: suspend () -> Unit) = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult {
            sendCalls++
            if (sendCalls == call) midFlight()
            return gated.send(conversationId, body)
        }
    }

    private suspend fun assertLeftoverCancelledAndWarned(events: OperationalBatch, vararg lost: String) {
        assertTrue("o \"1\" tem de ter gravado o pedido novo", row("reply:c1").deduplicationKey.startsWith("confirm:c1|o:"))
        for (id in lost) {
            assertEquals("$id não pode ficar na fila", "CANCELLED", row(id).state)
            assertTrue("a dona precisa saber de $id", settings.isConfirmationWarningRecorded(id))
        }
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
        assertNull(findOperationalPendingRetryAt(db, events, orderEngine()))
        assertTrue(settings.dismissedConfirmationWarnings.any { it.message.contains("não foi enviada") })
        assertEquals("o pedido segue gravado", 2, allOrders().count { it.order.status == OrderStatus.NEW })
        assertEquals(0, failures())
    }

    @Test fun `the robot paused during the second confirmation cancels it and warns the owner`() = runBlocking {
        val events = twoConfirmations()

        proc(adapter = racingAt(2) {
            assertEquals("UNCERTAIN", row("reply:c1").state)
            settings.paused = true
        }).process(events)

        assertEquals("só a primeira saiu: ${sent()}", 1, sent().size)
        assertEquals("SENT", row("reply:old").state)
        assertLeftoverCancelledAndWarned(events, "reply:c1")
    }

    @Test fun `the owner taking over during the second confirmation cancels it and warns`() = runBlocking {
        val events = twoConfirmations()

        proc(adapter = racingAt(2) { assertTrue(bindings.pause(chat, now = t)) }).process(events)

        assertEquals(1, sent().size)
        assertEquals("SENT", row("reply:old").state)
        assertLeftoverCancelledAndWarned(events, "reply:c1")
    }

    @Test fun `the robot paused between the gate and the claim of the second confirmation cancels it and warns`() = runBlocking {
        val events = twoConfirmations()
        var paused = false

        val result = proc(snapshotCurrent = {
            // Depois de a primeira sair, o portão da segunda já passou pela conferência da pausa quando olha a notificação.
            if (fake.sent.size == 1 && !paused) {
                paused = true
                settings.paused = true
            }
            true
        }).process(events)

        assertTrue(paused)
        assertEquals(SendResult.Sent, result)
        assertEquals(1, sent().size)
        assertLeftoverCancelledAndWarned(events, "reply:c1")
    }

    @Test fun `the owner taking over during the first confirmation warns about both unsent ones`() = runBlocking {
        val events = twoConfirmations()

        proc(adapter = racingAt(1) { assertTrue(bindings.pause(chat, now = t)) }).process(events)

        assertEquals(emptyList<String>(), sent())
        assertLeftoverCancelledAndWarned(events, "reply:old", "reply:c1")
    }

    @Test fun `control - a notification that changes during the second confirmation keeps it queued for the next try`() = runBlocking {
        val events = twoConfirmations()

        proc(adapter = racingAt(2) { notificationCurrent = false }).process(events)

        assertEquals(1, sent().size)
        assertTrue(row("reply:c1").deduplicationKey.startsWith("confirm:c1|o:"))
        assertEquals("PENDING", row("reply:c1").state)
        assertTrue("não é pausa: nada de cancelar nem avisar", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `a pause on the second confirmation after the first went out does not count as a failure`() = runBlocking {
        repeat(2) { settings.recordOperationalResult(SendResult.Failed("falha anterior $it")) }
        assertEquals(2, failures())
        val events = twoConfirmations()

        val result = proc(adapter = racingAt(2) { assertTrue(bindings.pause(chat, now = t)) }).process(events)

        assertEquals("a primeira saiu: o lote entregou", SendResult.Sent, result)
        finalizeOperationalAttempt(
            result = result,
            work = QueuedOperationalWork(events, "key-pause", attempt = 0),
            settings = settings,
            canRetry = { true },
            findPendingRetryAt = { findOperationalPendingRetryAt(db, events, orderEngine()) },
        )
        assertEquals(0, failures())
        assertFalse(settings.lastDiagnostic.startsWith("Resposta não concluída"))
        assertTrue("o alerta da confirmação não enviada fica", settings.dismissedConfirmationWarnings.any { it.message.contains("não foi enviada") })
    }

    @Test fun `a paused last attempt of a cancelled order is not reported as unsent`() = runBlocking {
        val events = twoConfirmations(oldAttempts = 2)

        proc(adapter = racingAt(1) {
            settings.paused = true
            // O pedido é cancelado depois de a linha já ter virado FAILED: a fila não muda mais, só o pedido.
            val old = requireNotNull(db.orders().order("ord-old"))
            db.orders().updateOrder(old.copy(status = "CANCELLED"))
        }).process(events)

        assertEquals(emptyList<String>(), sent())
        assertEquals("FAILED", row("reply:old").state)
        assertFalse("a loja cancelou: nada de alerta deste pedido", settings.isConfirmationWarningRecorded("reply:old"))
        assertTrue("o pedido que vale continua avisado", settings.isConfirmationWarningRecorded("reply:c1"))
    }

    @Test fun `control - a paused last attempt of an order that stands is reported as unsent`() = runBlocking {
        val events = twoConfirmations(oldAttempts = 2)

        proc(adapter = racingAt(1) { settings.paused = true }).process(events)

        assertEquals("FAILED", row("reply:old").state)
        assertTrue(settings.isConfirmationWarningRecorded("reply:old"))
    }

    // ---- "Apagar dados" pela dona ------------------------------------------------------------------------------------

    /** Deixa a conversa a um passo do resumo do pedido (o texto do resumo leva o endereço). */
    private suspend fun goToBeforeSummary() {
        say(chat, *untilReview.copyOfRange(0, untilReview.size - 1))
        fake.sent.clear()
        t = clock + 60_000L
    }

    @Test fun `the owner erasing while the summary waits to be sent sends nothing and keeps no text`() = runBlocking {
        goToBeforeSummary()
        val hour = hourQuota()

        proc(pacing = ReplyPacing {
            assertTrue("o resumo leva o endereço", row("reply:r1").body.contains("Rua das Flores"))
            ownerErases()
        }).process(batch(chat, event("r1", untilReview.last(), t)))

        assertEquals("nada sai depois de apagar", emptyList<String>(), sent())
        assertEquals("CANCELLED", row("reply:r1").state)
        assertEquals(hour, hourQuota())
        assertNoRowOfTheChatKeepsText()
    }

    @Test fun `the owner erasing with the summary already reserved sends nothing and keeps no text`() = runBlocking {
        goToBeforeSummary()
        val hour = hourQuota()
        val events = batch(chat, event("r1", untilReview.last(), t))

        proc(adapter = racing {
            assertEquals("UNCERTAIN", row("reply:r1").state)
            ownerErases()
        }).process(events)

        assertEquals(emptyList<String>(), sent())
        assertEquals("CANCELLED", row("reply:r1").state)
        assertEquals(hour, hourQuota())
        assertNoRowOfTheChatKeepsText()
        assertNull("nada fica agendado", findOperationalPendingRetryAt(db, events, orderEngine()))
    }

    @Test fun `the owner erasing with a combined send reserved sends neither part and writes no text back`() = runBlocking {
        goToReview()
        t += 2000

        proc(adapter = racing {
            assertEquals("UNCERTAIN", row("reply:c1").state)
            assertEquals("UNCERTAIN", row("reply:c2").state)
            ownerErases()
        }).process(batch(chat, event("c1", "1", t - 1), event("c2", "atendente", t)))

        assertEquals(emptyList<String>(), sent())
        assertEquals("CANCELLED", row("reply:c1").state)
        assertEquals("CANCELLED", row("reply:c2").state)
        assertNoRowOfTheChatKeepsText()
    }

    @Test fun `the order stays when the owner erases, so the unsent confirmation is still warned`() = runBlocking {
        goToReview()

        proc(adapter = racing { ownerErases() }).process(batch(chat, event("c1", "1", t)))

        assertEquals(emptyList<String>(), sent())
        assertEquals("o pedido vale", OrderStatus.NEW, allOrders().single().order.status)
        val warning = settings.dismissedConfirmationWarnings.singleOrNull()
        assertNotNull("a loja precisa saber que o cliente não recebeu", warning)
        assertTrue(warning!!.message.contains("não foi enviada"))
    }

    @Test fun `the owner erasing one client leaves the other client's queued reply alone`() = runBlocking {
        db.dao().enqueue(OutboxEntity("reply:other", otherChat, "Oi, Marina", "reply:other"))
        db.dao().enqueue(OutboxEntity("reply:mine", chat, "Oi, Lucas", "reply:mine"))

        ownerErases()

        assertEquals("CANCELLED", row("reply:mine").state)
        assertEquals("", row("reply:mine").body)
        assertEquals("PENDING", row("reply:other").state)
        assertEquals("Oi, Marina", row("reply:other").body)
    }

    @Test fun `the owner erasing right after the client asked to erase does not cancel the client's confirmation`() = runBlocking {
        t = clock + 60_000L
        proc().process(batch(chat, event("e1", "APAGAR", t)))
        fake.sent.clear()
        t += 2000
        var owner: EraseResult? = null

        // A tela da dona leu o cadastro antes de o cliente confirmar; o toque dela chega com a resposta dele já na fila.
        val result = proc(pacing = ReplyPacing {
            assertNotNull(db.dao().client("client")?.anonymizedAt)
            owner = RoomCustomerRepository(db).eraseClientByOwner("client", t)
        }).process(batch(chat, event("e2", "1", t)))

        assertTrue(owner is EraseResult.Erased)
        assertEquals(SendResult.Sent, result)
        assertTrue("a resposta saiu: ${sent()}", sent().single().contains("Seus dados foram apagados"))
        assertEquals("SENT", row("reply:e2").state)
    }

    @Test fun `control - the client asking to erase on WhatsApp still receives the confirmation of the erasure`() = runBlocking {
        t = clock + 60_000L
        proc().process(batch(chat, event("e1", "APAGAR", t)))
        fake.sent.clear()
        t += 2000

        assertEquals(SendResult.Sent, proc().process(batch(chat, event("e2", "1", t))))

        assertNotNull(db.dao().client("client")?.anonymizedAt)
        assertTrue("a resposta saiu: ${sent()}", sent().single().contains("Seus dados foram apagados"))
        assertEquals("SENT", row("reply:e2").state)
    }
}
