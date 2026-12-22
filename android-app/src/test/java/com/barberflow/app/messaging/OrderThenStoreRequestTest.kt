package com.barberflow.app.messaging

import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.data.OutboxEntity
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
 * O cliente confirma o pedido ("1") e pede a loja logo em seguida (no mesmo lote, ou no lote seguinte, com a confirmação
 * ainda na fila). O pedido JÁ está gravado: o cliente TEM de saber, e o aviso "Já avisei a loja" também. Numa notificação
 * real o WhatsApp troca ou fecha a notificação logo depois da PRIMEIRA resposta, então duas respostas seguidas perdem a
 * segunda: tem de sair UMA mensagem só, com a confirmação e o aviso (porte do Barber Flow 5ee31ea para a adega, só com a
 * confirmação de PEDIDO GRAVADO, `confirm:...|o:<pedido>`). O adaptador destes testes reproduz isso: depois do primeiro envio
 * a notificação deixa de ser a atual (o adaptador falso das outras suítes nunca muda a notificação e não enxerga o defeito).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrderThenStoreRequestTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private var t: Long = clock
    private var expected: ConversationBinding? = null

    private val confirmation =
        "Certo! Já avisei a *Adega do Zé*. Alguém vai te responder por aqui em breve. " +
            "Se quiser voltar ao atendimento automático, é só mandar o número 0. 👋"
    private val reminder = "A loja já foi avisada e vai te responder em breve. Para voltar ao atendimento automático, mande 0."

    /** Falso até o primeiro envio: depois dele a notificação do lote já não é a atual. */
    private var notificationCurrent = true

    private val gated = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult = deliverOperationalReply(
            bindings = bindings,
            settings = settings,
            expected = expected,
            conversationId = conversationId,
            now = { t },
            extraPermitted = { true },
            effect = {
                fake.sent += conversationId to body
                notificationCurrent = false
                SendResult.Sent
            },
        )
    }

    private fun proc(
        adapter: MessagingAdapter = gated,
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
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
        onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
    )

    private fun sent(): List<String> = fake.sent.map { it.second }
    private suspend fun step(): String? = db.dao().conversation(chat)?.step

    /** Uma notificação NOVA chega: ela é a atual até o primeiro envio. */
    private suspend fun deliver(vararg events: OperationalEvent, pacing: ReplyPacing = ReplyPacing.None) {
        notificationCurrent = true
        proc(pacing = pacing, snapshotCurrent = { notificationCurrent }).process(batch(chat, *events))
    }

    private suspend fun clientSays(id: String, body: String, atMinutes: Long) {
        t = clock + atMinutes * 60_000L
        proc().process(batch(chat, event(id, body, t)))
    }

    /** Leva a conversa até a revisão do pedido ("1" confirma). */
    private suspend fun goToReview() {
        say(chat, *untilReview)
        assertEquals("REVIEW", step())
        fake.sent.clear()
        t = clock + 60_000L
    }

    @Before fun setupWaiting() {
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        t = clock
        expected = null
        notificationCurrent = true
    }

    @After fun teardownWaiting() {
        settings.setListenerConnected(false)
    }

    private suspend fun orderId(): String = allOrders().single().order.id

    /** O texto da confirmação do pedido, como o robô o redigiu. */
    private suspend fun confirmationText(): String = requireNotNull(db.dao().outboxMessage("reply:c1")).body

    private suspend fun assertOneMessageWithBoth() {
        val row = requireNotNull(db.dao().outboxMessage("reply:c1"))
        assertEquals("confirm:c1|o:${orderId()}", row.deduplicationKey)
        assertTrue("a confirmação diz o número do pedido: ${row.body}", row.body.contains("Pedido #14"))
        assertEquals("UMA mensagem só, com a confirmação e o aviso", listOf(row.body + "\n\n" + confirmation), sent())
        assertEquals("SENT", row.state)
        val handoff = requireNotNull(db.dao().outboxMessage("reply:c2"))
        assertEquals("o aviso conta como enviado: abre a espera", "SENT", handoff.state)
        assertTrue(handoff.deduplicationKey.startsWith("handoff:"))
    }

    @Test fun `confirming the order and asking for the store in the same batch sends ONE message with both even if the notification changes after the first send`() = runBlocking {
        goToReview()
        t += 2000
        deliver(event("c1", "1", t - 1), event("c2", "atendente", t))
        assertOneMessageWithBoth()
        assertTrue(confirmationText().isNotBlank())
        assertEquals("HANDOFF", step())
        assertEquals("o pedido foi gravado", 1, allOrders().size)
        assertNotNull("o dono é avisado do pedido", orderPosted("novo:" + orderId()))
        assertNotNull("e do pedido de pessoa", storeRequestPosted())
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    @Test fun `the combined send opens the wait window, no reminder after 1 minute and one after 10`() = runBlocking {
        goToReview()
        t += 2000
        deliver(event("c1", "1", t - 1), event("c2", "atendente", t))
        assertOneMessageWithBoth()
        val sentAt = t
        clientSays("m1", "alô?", atMinutes = (sentAt - clock) / 60_000L + 1)
        assertEquals("1 min depois não há lembrete", 1, sent().size)
        clientSays("m2", "alô??", atMinutes = (sentAt - clock) / 60_000L + 11)
        assertEquals("10 min depois sai o lembrete", listOf(reminder), sent().drop(1))
    }

    @Test fun `a confirmation that was deferred goes out in ONE message with the notice when the client asks for the store in the next batch`() = runBlocking {
        goToReview()
        t += 2000
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("c1", "1", t)))
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:c1")?.state)
        assertEquals("o pedido já foi gravado", 1, allOrders().size)
        // A notificação nova traz o "1" de antes e o pedido da loja.
        t += 2000
        deliver(event("c1", "1", t - 2000), event("c2", "atendente", t))
        assertOneMessageWithBoth()
        assertEquals("HANDOFF", step())
        val sentAt = t
        clientSays("m1", "alô?", atMinutes = (sentAt - clock) / 60_000L + 1)
        assertEquals("sem lembrete 1 min depois", 1, sent().size)
    }

    @Test fun `the echo of the combined text is the robot's own and does not pause the conversation`() = runBlocking {
        goToReview()
        t += 2000
        deliver(event("c1", "1", t - 1), event("c2", "atendente", t))
        assertOneMessageWithBoth()
        val combined = sent().single()
        t += 1000
        proc().process(batch(chat, event("echo", combined, t, own = true)))
        assertFalse("o eco do próprio robô não é o dono falando", bindings.get(chat)?.paused == true)
        assertEquals("HANDOFF", step())
        // Controle: uma fala do dono de verdade, no mesmo ponto, PAUSA (o teste enxerga a diferença).
        t += 1000
        proc().process(batch(chat, event("human", "Oi, já te respondo", t, own = true)))
        assertTrue(bindings.get(chat)?.paused == true)
    }

    @Test fun `the echo with the markers WhatsApp strips still matches the combined text`() = runBlocking {
        goToReview()
        t += 2000
        deliver(event("c1", "1", t - 1), event("c2", "atendente", t))
        assertOneMessageWithBoth()
        val withMarkdown = "*" + sent().single().replace("Heineken", "_Heineken_") + "*"
        t += 1000
        proc().process(batch(chat, event("echo", withMarkdown, t, own = true)))
        assertFalse(bindings.get(chat)?.paused == true)
    }

    @Test fun `bubbles that follow the request in the same batch add neither a reminder nor a second message`() = runBlocking {
        goToReview()
        t += 3000
        deliver(event("c1", "1", t - 2), event("c2", "atendente", t - 1), event("c3", "alô?", t))
        assertOneMessageWithBoth()
        assertNull(db.dao().outboxMessage("reply:c3"))
    }

    @Test fun `the owner's pause while the reply waits for pacing silences both the confirmation and the notice`() = runBlocking {
        goToReview()
        t += 2000
        deliver(event("c1", "1", t - 1), event("c2", "atendente", t), pacing = ReplyPacing { bindings.pause(chat) })
        assertTrue(sent().isEmpty())
        assertEquals("o pedido segue gravado", 1, allOrders().size)
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
        assertTrue(db.dao().outboxMessage("reply:c1")?.state != "SENT")
        assertTrue(db.dao().outboxMessage("reply:c2")?.state != "SENT")
    }

    @Test fun `the owner already paused before the batch arrives, nothing goes out`() = runBlocking {
        goToReview()
        bindings.pause(chat)
        t += 2000
        deliver(event("c1", "1", t - 1), event("c2", "atendente", t))
        assertTrue(sent().isEmpty())
    }

    @Test fun `replaying the same batch never sends the confirmation or the notice twice`() = runBlocking {
        goToReview()
        t += 2000
        val events = arrayOf(event("c1", "1", t - 1), event("c2", "atendente", t))
        deliver(*events)
        deliver(*events)
        assertOneMessageWithBoth()
    }

    @Test fun `replaying a batch whose combined send was deferred sends ONE message when it is finally delivered`() = runBlocking {
        goToReview()
        t += 2000
        val events = arrayOf(event("c1", "1", t - 1), event("c2", "atendente", t))
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, *events))
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:c1")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:c2")?.state)
        t += 5000
        deliver(*events)
        assertOneMessageWithBoth()
    }

    @Test fun `when the first send of the combined message is unavailable the retry sends ONE message with both`() = runBlocking {
        goToReview()
        t += 2000
        val events = arrayOf(event("c1", "1", t - 1), event("c2", "atendente", t))
        var refuse = true
        val flaky = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                if (refuse) {
                    refuse = false
                    return SendResult.Unavailable("Notificação indisponível")
                }
                return gated.send(conversationId, body)
            }
        }
        notificationCurrent = true
        proc(adapter = flaky, snapshotCurrent = { notificationCurrent }).process(batch(chat, *events))
        assertTrue("o primeiro envio falhou: nada saiu", sent().isEmpty())
        val tried = requireNotNull(db.dao().outboxMessage("reply:c2"))
        assertEquals("PENDING", tried.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:c1")?.state)
        assertEquals("a tentativa falha não deixa o texto combinado gravado", confirmation, tried.body)
        assertEquals(
            "o reenvio está agendado para a hora do backoff",
            tried.nextAttemptAt,
            findOperationalPendingRetryAt(db, batch(chat, *events), orderEngine()),
        )
        t = tried.nextAttemptAt + 1
        notificationCurrent = true
        proc(snapshotCurrent = { notificationCurrent }).process(batch(chat, *events))
        assertOneMessageWithBoth()
    }

    @Test fun `asking for the store alone still sends only the notice`() = runBlocking {
        goToReview()
        t += 2000
        deliver(event("c2", "atendente", t))
        assertEquals(listOf(confirmation), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:c2")?.state)
        assertEquals("HANDOFF", step())
        assertTrue("nenhum pedido foi gravado", allOrders().isEmpty())
    }

    @Test fun `an old confirmation left in a waiting conversation is dropped, not sent when the client writes again`() = runBlocking {
        clientSays("ask", "atendente", 0)
        db.dao().enqueue(OutboxEntity("reply:old", chat, "Pedido confirmado (velho)", "confirm:old|o:x"))
        clientSays("m1", "oi", 11)
        assertEquals("só o lembrete sai: a confirmação velha não está neste lote", listOf(confirmation, reminder), sent())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:old")?.state)
    }

    @Test fun `a confirmation without a saved order is never folded into the notice`() = runBlocking {
        clientSays("ask", "atendente", 0)
        // Uma confirmação SEM pedido gravado (recusa), de uma mensagem do lote que o robô já leu, ficou pendente na espera.
        db.dao().enqueue(OutboxEntity("reply:r", chat, "Recusa qualquer", "confirm:r"))
        db.dao().insertEvent(com.barberflow.app.data.InboundEventEntity("r", clock))
        t = clock + 11 * 60_000L
        proc().process(batch(chat, event("r", "oi", t - 1), event("m", "oi", t)))
        assertEquals("só o lembrete sai, a recusa não viaja no aviso", listOf(confirmation, reminder), sent())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:r")?.state)
    }

    @Test fun `if the owner cancels the order while the reply waits, the stale confirmation is not sent, only the notice`() = runBlocking {
        goToReview()
        t += 2000
        deliver(
            event("c1", "1", t - 1), event("c2", "atendente", t),
            pacing = ReplyPacing { assertTrue(OrderStore(db).moveStatus(orderId(), OrderStatus.CANCELLED, t, "teste") is com.barberflow.app.adega.domain.StatusChangeResult.Moved) },
        )
        assertEquals("o pedido foi cancelado: ninguém recebe a confirmação dele", listOf(confirmation), sent())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:c1")?.state)
        assertEquals("SENT", db.dao().outboxMessage("reply:c2")?.state)
    }

    @Test fun `a deferred confirmation of an order the owner cancelled before the next batch is not resurrected by the notice`() = runBlocking {
        goToReview()
        t += 2000
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("c1", "1", t)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:c1")?.state)
        assertTrue(OrderStore(db).moveStatus(orderId(), OrderStatus.CANCELLED, t, "teste") is com.barberflow.app.adega.domain.StatusChangeResult.Moved)
        assertEquals("o dono cancelou: a confirmação pendente morre", "CANCELLED", db.dao().outboxMessage("reply:c1")?.state)
        t += 2000
        deliver(event("c1", "1", t - 2000), event("c2", "atendente", t))
        assertEquals("só o aviso sai", listOf(confirmation), sent())
    }

    @Test fun `after the combined message zero returns to the menu`() = runBlocking {
        goToReview()
        t += 2000
        deliver(event("c1", "1", t - 1), event("c2", "atendente", t))
        assertOneMessageWithBoth()
        val after = sent().size
        clientSays("z1", "0", atMinutes = (t - clock) / 60_000L + 1)
        assertTrue(step() != "HANDOFF")
        assertTrue("o menu saiu", sent().size > after)
    }

    @Test fun `the store answering after the combined message keeps the robot silent`() = runBlocking {
        goToReview()
        t += 2000
        deliver(event("c1", "1", t - 1), event("c2", "atendente", t))
        assertOneMessageWithBoth()
        val after = sent().size
        t += 60_000
        proc().process(batch(chat, event("store", "Oi, já vou te atender", t, own = true)))
        clientSays("m1", "ok", atMinutes = (t - clock) / 60_000L + 30)
        assertEquals(after, sent().size)
    }

    @Test fun `order, request for the store and zero in the same batch still tell the customer the order went in, in ONE message with the menu`() = runBlocking {
        goToReview()
        t += 3000
        deliver(event("c1", "1", t - 2), event("c2", "atendente", t - 1), event("c3", "0", t))
        assertEquals("o pedido foi gravado", 1, allOrders().size)
        val out = sent()
        assertEquals("UMA mensagem só: $out", 1, out.size)
        assertTrue("diz que o pedido entrou: ${out[0]}", out[0].contains("Pedido #14"))
        assertTrue("e traz o menu depois: ${out[0]}", out[0].length > requireNotNull(db.dao().outboxMessage("reply:c1")).body.length + 20)
        assertFalse("o aviso da loja não sai (o cliente voltou ao robô)", out[0].contains("Já avisei"))
        assertTrue(step() != "HANDOFF")
        assertEquals("SENT", db.dao().outboxMessage("reply:c1")?.state)
        assertEquals("SENT", db.dao().outboxMessage("reply:c3")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:c2")?.state)
    }

    // --- o despachante, direto: a mesma mensagem leva várias confirmações e o aviso ---

    private suspend fun seedPair(vararg confirmIds: String) {
        clientSays("ask", "atendente", 0)
        fake.sent.clear()
        for (id in confirmIds) db.dao().enqueue(OutboxEntity("reply:$id", chat, "Pedido $id confirmado", "confirm:$id|o:$id"))
        db.dao().enqueue(OutboxEntity("reply:n", chat, confirmation, HumanWaiting.handoffKey(chat, t, "n")))
    }

    @Test fun `the dispatcher sends several confirmations and the notice as one message and finishes every row`() = runBlocking {
        seedPair("a", "b")
        val result = OutboxDispatcher(db, fake, pauseGate = { false }, now = { t }).dispatch("reply:n", listOf("reply:a", "reply:b"))
        assertEquals(SendResult.Sent, result)
        assertEquals(listOf("Pedido a confirmado\n\nPedido b confirmado\n\n$confirmation"), sent())
        for (id in listOf("a", "b", "n")) assertEquals("SENT", db.dao().outboxMessage("reply:$id")?.state)
        assertEquals("o corpo gravado é o que foi entregue (o eco casa com ele)", sent().single(), db.dao().outboxMessage("reply:n")?.body)
    }

    @Test fun `the dispatcher cancels the whole group when the owner pauses after the claim`() = runBlocking {
        seedPair("a")
        var checks = 0
        val result = OutboxDispatcher(db, fake, pauseGate = { ++checks > 1 }, now = { t }).dispatch("reply:n", listOf("reply:a"))
        assertNull(result)
        assertTrue(sent().isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:n")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:a")?.state)
    }

    @Test fun `when the send is unavailable the group is retried together, with the original text, and never doubled`() = runBlocking {
        seedPair("a")
        var attempts = 0
        val flaky = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                attempts++
                if (attempts == 1) return SendResult.Unavailable("sem notificação")
                fake.sent += conversationId to body
                return SendResult.Sent
            }
        }
        val dispatcher = { OutboxDispatcher(db, flaky, pauseGate = { false }, retryUnavailable = true, now = { t }) }
        assertTrue(dispatcher().dispatch("reply:n", listOf("reply:a")) is SendResult.Unavailable)
        assertEquals("PENDING", db.dao().outboxMessage("reply:n")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:a")?.state)
        assertEquals("a tentativa falha não deixa o texto combinado gravado", confirmation, db.dao().outboxMessage("reply:n")?.body)
        t += 10_000
        assertEquals(SendResult.Sent, dispatcher().dispatch("reply:n", listOf("reply:a")))
        assertEquals(listOf("Pedido a confirmado\n\n$confirmation"), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:a")?.state)
    }

    @Test fun `when combined confirmation and notice exceeds 4000 chars the dispatcher sends only the notice and keeps confirmation pending`() = runBlocking {
        clientSays("ask", "atendente", 0)
        fake.sent.clear()
        val bigConfirmation = "C".repeat(MAX_OUTBOUND_BODY_LENGTH - confirmation.length - 1)
        assertEquals(MAX_OUTBOUND_BODY_LENGTH + 1, bigConfirmation.length + 2 + confirmation.length)
        db.dao().enqueue(OutboxEntity("reply:big", chat, bigConfirmation, "confirm:big|o:big"))
        db.dao().enqueue(OutboxEntity("reply:n", chat, confirmation, HumanWaiting.handoffKey(chat, t, "n")))

        val result = OutboxDispatcher(db, fake, pauseGate = { false }, now = { t }).dispatch("reply:n", listOf("reply:big"))
        assertEquals(SendResult.Sent, result)
        assertEquals("passou de 4000: sai SÓ o aviso", listOf(confirmation), sent())
        val noticeRow = requireNotNull(db.dao().outboxMessage("reply:n"))
        assertEquals("SENT", noticeRow.state)
        assertEquals("o corpo gravado no aviso continua sendo só o aviso", confirmation, noticeRow.body)
        val confirmRow = requireNotNull(db.dao().outboxMessage("reply:big"))
        assertEquals("a confirmação permanece como linha própria pendente", "PENDING", confirmRow.state)
        assertEquals(0, confirmRow.attempts)
        assertEquals(bigConfirmation, confirmRow.body)
    }

    @Test fun `when combined confirmation and notice is exactly 4000 chars it still sends as one combined message`() = runBlocking {
        clientSays("ask", "atendente", 0)
        fake.sent.clear()
        val exactConfirmation = "C".repeat(MAX_OUTBOUND_BODY_LENGTH - confirmation.length - 2)
        assertEquals(MAX_OUTBOUND_BODY_LENGTH, exactConfirmation.length + 2 + confirmation.length)
        db.dao().enqueue(OutboxEntity("reply:fit", chat, exactConfirmation, "confirm:fit|o:fit"))
        db.dao().enqueue(OutboxEntity("reply:n", chat, confirmation, HumanWaiting.handoffKey(chat, t, "n")))

        val result = OutboxDispatcher(db, fake, pauseGate = { false }, now = { t }).dispatch("reply:n", listOf("reply:fit"))
        assertEquals(SendResult.Sent, result)
        assertEquals(listOf("$exactConfirmation\n\n$confirmation"), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:n")?.state)
        assertEquals("SENT", db.dao().outboxMessage("reply:fit")?.state)
    }

    @Test fun `end to end E1 over 4000 chars sends only the notice, keeps confirmation as its own row, and replay never duplicates or cancels it`() = runBlocking {
        goToReview()
        t += 2000
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("c1", "1", t)))
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:c1")?.state)

        // Simula confirmação de pedido cujo texto somado ao aviso passaria de 4000 caracteres.
        val bigConfirmation = "C".repeat(3950)
        db.openHelper.writableDatabase.execSQL(
            "UPDATE outbox SET body = ? WHERE id = ?",
            arrayOf<Any>(bigConfirmation, "reply:c1"),
        )

        t += 2000
        val events = arrayOf(event("c1", "1", t - 2000), event("c2", "atendente", t))
        deliver(*events)

        assertEquals("E1 > 4000: envia SÓ o aviso", listOf(confirmation), sent())
        val noticeRow = requireNotNull(db.dao().outboxMessage("reply:c2"))
        assertEquals("SENT", noticeRow.state)
        assertEquals(confirmation, noticeRow.body)
        val confirmRow = requireNotNull(db.dao().outboxMessage("reply:c1"))
        assertEquals("a confirmação fica como linha própria pendente", "PENDING", confirmRow.state)
        assertEquals(0, confirmRow.attempts)
        assertEquals(bigConfirmation, confirmRow.body)
        assertEquals("HANDOFF", step())

        // Reenvio da mesma notificação não duplica o aviso nem cancela a linha própria da confirmação.
        t += 5000
        deliver(*events)
        assertEquals(listOf(confirmation), sent())
        assertEquals("PENDING", db.dao().outboxMessage("reply:c1")?.state)
    }

    @Test fun `replaying a deferred E1 batch over 4000 chars sends only the notice and keeps confirmation pending`() = runBlocking {
        goToReview()
        t += 2000
        val events = arrayOf(event("c1", "1", t - 1), event("c2", "atendente", t))
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, *events))
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:c1")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:c2")?.state)

        val bigConfirmation = "C".repeat(3950)
        db.openHelper.writableDatabase.execSQL(
            "UPDATE outbox SET body = ? WHERE id = ?",
            arrayOf<Any>(bigConfirmation, "reply:c1"),
        )

        // Reprocessa o mesmo lote já com os eventos lidos (caminho eligibleInbound.isEmpty com stillWaitingForStore).
        t += 5000
        deliver(*events)
        assertEquals(listOf(confirmation), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:c2")?.state)
        assertEquals(confirmation, db.dao().outboxMessage("reply:c2")?.body)
        val confirmRow = requireNotNull(db.dao().outboxMessage("reply:c1"))
        assertEquals("PENDING", confirmRow.state)
        assertEquals(0, confirmRow.attempts)
        assertEquals(bigConfirmation, confirmRow.body)
    }

    @Test fun `order, request for the store and zero over 4000 chars does not merge confirmation into menu and sends confirmation on its own row`() = runBlocking {
        goToReview()
        t += 2000
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("c1", "1", t)))
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:c1")?.state)

        val bigConfirmation = "C".repeat(3950)
        db.openHelper.writableDatabase.execSQL(
            "UPDATE outbox SET body = ? WHERE id = ?",
            arrayOf<Any>(bigConfirmation, "reply:c1"),
        )

        t += 2000
        deliver(event("c1", "1", t - 2000), event("c2", "atendente", t - 1000), event("c3", "0", t))
        assertEquals("passou de 4000: a confirmação sai na própria linha antes do menu", listOf(bigConfirmation), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:c1")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:c2")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:c3")?.state)
        assertTrue(step() != "HANDOFF")
    }

    // K1 (porte do Barber Flow 0.5.15): o "0" que vem num lote POSTERIOR, com a confirmação de um pedido já gravado ainda na fila
    // como linha própria, não pode apagá-la. Na adega isso é `cancelPendingOutboxExceptCommittedConfirmations` (só poupa
    // `confirm:...|o:<pedido>`). A notificação real traz o histórico recente: o lote posterior repete as mensagens já lidas
    // (a confirmação só vale enquanto o balão que a gerou está na notificação) e acrescenta o "0".
    @Test fun `K1 - zero in a LATER batch keeps the committed confirmation that was still pending and sends it`() = runBlocking {
        goToReview()
        t += 2000
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("c1", "1", t)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:c1")?.state)
        val bigConfirmation = "C".repeat(3950)
        db.openHelper.writableDatabase.execSQL(
            "UPDATE outbox SET body = ? WHERE id = ?",
            arrayOf<Any>(bigConfirmation, "reply:c1"),
        )
        t += 2000
        val c1At = t - 2000
        val c2At = t
        deliver(event("c1", "1", c1At), event("c2", "atendente", c2At))
        assertEquals("HANDOFF", step())
        assertEquals("passou de 4000: só o aviso saiu", listOf(confirmation), sent())
        assertEquals("a confirmação do pedido gravado segue pendente", "PENDING", db.dao().outboxMessage("reply:c1")?.state)

        // Lote POSTERIOR (notificação com o histórico + o "0"): o cliente devolve ao robô.
        t += 60_000L
        deliver(event("c1", "1", c1At), event("c2", "atendente", c2At), event("z1", "0", t))
        assertTrue("saiu do atendimento da loja", step() != "HANDOFF")
        assertEquals("a confirmação do pedido gravado NÃO foi cancelada pelo 0", "SENT", db.dao().outboxMessage("reply:c1")?.state)
        assertTrue("o cliente recebeu a confirmação: ${sent().map { it.take(30) }}", sent().contains(bigConfirmation))
        assertEquals("a confirmação sai uma vez só", 1, sent().count { it == bigConfirmation })
    }

    @Test fun `K1 - the cancel used when the client returns with zero spares only a confirmation with a saved order`() = runBlocking {
        clientSays("ask", "atendente", 0)
        db.dao().enqueue(OutboxEntity("reply:committed", chat, "Pedido gravado", "confirm:committed|o:ord-1"))
        db.dao().enqueue(OutboxEntity("reply:ghost", chat, "Sem pedido", "confirm:ghost"))
        db.dao().enqueue(OutboxEntity("reply:other", chat, "Qualquer outra", "reply:other"))
        db.dao().cancelPendingOutboxExceptCommittedConfirmations(chat)
        assertEquals("PENDING", db.dao().outboxMessage("reply:committed")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:ghost")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:other")?.state)
    }
}
