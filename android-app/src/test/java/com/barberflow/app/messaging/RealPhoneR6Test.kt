package com.barberflow.app.messaging

import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.StatusChangeResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * Condições reais de aparelho (r6) adaptadas à adega: processo morto durante espera de envio (J2), serviço
 * desconectado no instante do despacho (J3) e reenvio de prompt/lista reconstruída carregado por outro balão (J6/K6).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RealPhoneR6Test : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private var t: Long = clock
    private var expected: ConversationBinding? = null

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
                SendResult.Sent
            },
        )
    }

    private fun proc(
        adapter: MessagingAdapter = gated,
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
        notificationDismissed: suspend () -> Boolean = { false },
        enabled: suspend () -> Boolean = { settings.operationalEnabled && !settings.paused && settings.listenerConnected },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = enabled,
        now = { t },
        onDispatch = { expected = it },
        settings = settings,
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        notificationDismissed = notificationDismissed,
        conversationEngine = orderEngine(),
        onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
    )

    private fun sent(): List<String> = fake.sent.map { it.second }

    private suspend fun clientSays(id: String, body: String, atMinutes: Long) {
        t = clock + atMinutes * 60_000L
        proc().process(batch(chat, event(id, body, t)))
    }

    private suspend fun goToReview(chatId: String = chat) {
        say(chatId, *untilReview)
        assertEquals("REVIEW", db.dao().conversation(chatId)?.step)
        fake.sent.clear()
        if (t < clock + 60_000L) t = clock + 60_000L
    }

    private inner class UnavailableOnce : MessagingAdapter {
        var refuse = true
        override suspend fun send(conversationId: String, body: String): SendResult =
            if (refuse) {
                refuse = false
                SendResult.Unavailable("Sem ação de resposta compatível")
            } else {
                gated.send(conversationId, body)
            }
    }

    @Before
    fun setupR6() {
        settings = MessagingSettings(context).apply {
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        t = clock
        expected = null
    }

    @After
    fun teardownR6() {
        settings.setListenerConnected(false)
    }

    // ---------- J2: processo morto durante ReplyPacing ----------

    @Test(timeout = 30_000)
    fun `J2 - fresh process re-reading confirmation 10 minutes after kill during pacing still sends it`() = runBlocking {
        goToReview()
        t += 1_000L
        val confirmTs = t
        val confirmEvent = event("j2-confirm", "1", confirmTs)

        // Processo #1: grava o pedido, inbound_events (receivedAt=confirmTs) e reply:j2-confirm PENDING,
        // e morre durante ReplyPacing antes de enviar.
        var snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, confirmEvent)),
        )
        assertEquals(1, allOrders().size)
        assertEquals("PENDING", db.dao().outboxMessage("reply:j2-confirm")?.state)
        assertTrue(sent().isEmpty())

        // Processo #2: 10 minutos depois, dispatcher novo (memória firstSeenAt vazia) relê a notificação.
        t = confirmTs + 10 * 60_000L
        val taken = CompletableDeferred<QueuedOperationalWork>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val freshDispatcher = OperationalEventDispatcher(
            scope = scope,
            now = { t },
            processAttempt = { work ->
                taken.complete(work)
                null
            },
        )
        try {
            assertTrue(freshDispatcher.enqueue(batch(chat, confirmEvent), "key-after-restart"))
            val work = withTimeout(10_000) { taken.await() }
            // Confirma que a memória nova marcou a chegada como agora (+10 min).
            assertEquals(t, work.receivedAt[confirmEvent.eventKey])
            val effective = resolveOperationalReceivedAt(db, work.batch.events, work.receivedAt)
            assertEquals("adaptador e processador devem enxergar o receivedAt gravado", confirmTs, effective[confirmEvent.eventKey])

            val result = proc().process(work.batch, work.receivedAt, work.carriedOwnEvents)
            assertEquals(SendResult.Sent, result)
            assertEquals("SENT", db.dao().outboxMessage("reply:j2-confirm")?.state)
            assertEquals(1, sent().size)
            assertTrue("confirmação deve sair dentro da janela de 30 min: ${sent()}", sent().single().contains("Pedido #14 recebido"))
            assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        } finally {
            freshDispatcher.stopAndJoin()
            scope.cancel()
        }
    }

    @Test
    fun `J2 - confirmation still pending past 30-minute window warns owner instead of disappearing silently`() = runBlocking {
        goToReview()
        t += 1_000L
        val confirmTs = t
        val confirmEvent = event("j2-expired", "1", confirmTs)

        var snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, confirmEvent)),
        )
        assertEquals("PENDING", db.dao().outboxMessage("reply:j2-expired")?.state)
        assertTrue(sent().isEmpty())

        // 31 minutos depois (> ANSWER_LIMIT_MS): não envia, cancela a linha expirada e avisa o dono.
        t = confirmTs + 31 * 60_000L
        assertNull(proc().process(batch(chat, confirmEvent), receivedAt = mapOf(confirmEvent.eventKey to t)))
        assertTrue(sent().isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:j2-expired")?.state)
        val expectedWarning =
            "A resposta do pedido de Lucas Teste já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        assertEquals(
            listOf(DismissedConfirmationWarning(expectedWarning, t)),
            settings.dismissedConfirmationWarnings.map { it.copy(clientId = null) },
        )
        assertEquals(expectedWarning, settings.lastDiagnostic)

        // Releitura posterior não dispara erro nem duplica o aviso.
        t += 60_000L
        assertNull(proc().process(batch(chat, confirmEvent), receivedAt = mapOf(confirmEvent.eventKey to t)))
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
    }

    /** Deixa a confirmação do pedido PENDING (o processo "morreu" no ritmo de envio) e devolve a hora da mensagem. */
    private suspend fun leavePendingConfirmation(id: String): Pair<OperationalEvent, Long> {
        goToReview()
        t += 1_000L
        val confirmEvent = event(id, "1", t)
        var snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, confirmEvent)),
        )
        assertEquals("PENDING", db.dao().outboxMessage("reply:$id")?.state)
        assertTrue(sent().isEmpty())
        return confirmEvent to t
    }

    @Test
    fun `J2 - the 30-minute limit is inclusive, the confirmation goes out once and a second read never resends it`() = runBlocking {
        val (confirmEvent, confirmTs) = leavePendingConfirmation("j2-edge-in")

        // Processo novo (memória vazia: chegada = agora) exatamente no limite de 30 min da mensagem.
        t = confirmTs + OperationalEventAge.ANSWER_LIMIT_MS
        assertEquals(SendResult.Sent, proc().process(batch(chat, confirmEvent), receivedAt = mapOf(confirmEvent.eventKey to t)))
        assertEquals("SENT", db.dao().outboxMessage("reply:j2-edge-in")?.state)
        assertEquals(1, sent().size)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        // Idempotência: ler a mesma notificação de novo não reenvia nem avisa.
        t += 1_000L
        assertNull(proc().process(batch(chat, confirmEvent), receivedAt = mapOf(confirmEvent.eventKey to t)))
        assertEquals(1, sent().size)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test
    fun `J2 - one millisecond past the 30-minute limit the confirmation is cancelled and the owner is warned exactly once`() = runBlocking {
        val (confirmEvent, confirmTs) = leavePendingConfirmation("j2-edge-out")

        t = confirmTs + OperationalEventAge.ANSWER_LIMIT_MS + 1L
        assertNull(proc().process(batch(chat, confirmEvent), receivedAt = mapOf(confirmEvent.eventKey to t)))
        assertTrue(sent().isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:j2-edge-out")?.state)
        assertEquals(1, settings.dismissedConfirmationWarnings.size)

        // Outra leitura (de outro lote sem o evento já visto) não gera segundo aviso nem envia.
        t += 1_000L
        assertNull(proc().process(batch(chat, confirmEvent), receivedAt = mapOf(confirmEvent.eventKey to t)))
        assertTrue(sent().isEmpty())
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
    }

    @Test
    fun `J2 - a read with the in-memory arrival already fresh does not need the stored receivedAt and does not touch other rows`() = runBlocking {
        // Chegada fresca em memória (dentro de 5 min da mensagem): o prazo de 30 min já vale, sem consultar o banco.
        goToReview()
        t += 1_000L
        val e = event("j2-fresh", "1", t)
        assertEquals(mapOf(e.eventKey to t + 1_000L), resolveOperationalReceivedAt(db, listOf(e), mapOf(e.eventKey to t + 1_000L)))
        // Evento nunca visto e sem memória: continua sem receivedAt (regra antiga de 5 min contados de agora).
        assertEquals(emptyMap<String, Long>(), resolveOperationalReceivedAt(db, listOf(e), emptyMap()))
    }

    // ---------- J3: serviço desconectado no instante do despacho ----------

    @Test
    fun `J3 - listener disconnect right after outbox claim unclaims back to PENDING and sends on reconnect`() = runBlocking {
        goToReview()
        t += 1_000L
        val confirmEvent = event("j3-disconnect", "1", t)

        // Simula o ouvinte desconectando exatamente após claimOutbox (quando a linha vira UNCERTAIN).
        val racingProc = proc(
            enabled = {
                if (db.dao().outboxMessage("reply:j3-disconnect")?.state == "UNCERTAIN") {
                    settings.setListenerConnected(false)
                }
                settings.operationalEnabled && !settings.paused && settings.listenerConnected
            },
        )
        assertNull(racingProc.process(batch(chat, confirmEvent)))
        assertTrue("nada deve sair com o ouvinte desconectado", sent().isEmpty())
        val unclaimed = requireNotNull(db.dao().outboxMessage("reply:j3-disconnect"))
        assertEquals("queda temporária do ouvinte deve devolver a linha para PENDING, não CANCELLED", "PENDING", unclaimed.state)
        assertEquals(0, unclaimed.attempts)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        // Ouvinte reconecta: reprocessar a notificação envia a confirmação normalmente.
        settings.setListenerConnected(true)
        t += 2_000L
        assertEquals(SendResult.Sent, proc().process(batch(chat, confirmEvent)))
        assertEquals("SENT", db.dao().outboxMessage("reply:j3-disconnect")?.state)
        assertEquals(1, sent().size)
        assertTrue(sent().single().contains("Pedido #14 recebido"))

        // Controle: pausa real da dona continua cancelando a resposta.
        t += 2_000L
        val ownerPausedEvent = event("j3-owner-paused", "oi", t)
        assertNull(
            proc(pacing = ReplyPacing { settings.paused = true }).process(batch(chat, ownerPausedEvent)),
        )
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:j3-owner-paused")?.state)
        assertEquals(1, sent().size)
    }

    // ---------- J6/K6: prompt/lista reconstruída carregado por outro balão ----------

    @Test
    fun `J6-K6 - reprinted product list carried by a new number schedules retry after Unavailable and sends on retry`() = runBlocking {
        clientSays("k1", "oi", 0)
        clientSays("k2", "1", 1)
        clientSays("k3", "1", 2)
        assertEquals(OrderStep.PRODUCT, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Heineken — a partir de R$ 59,90"))
        assertTrue(sent().last(), sent().last().contains("2️⃣ Brahma"))

        // A Heineken some da lista: a Brahma passa a ser o 1, e o 1 da tela velha não pode escolhê-la.
        assertTrue(RoomCatalogRepository(db).setProductInStock("p-heineken", false))
        val before = sent().size
        var snapshotValid = true
        t = clock + 5 * 60_000L
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, event("k6", "abc", t))),
        )
        assertEquals("PENDING", db.dao().outboxMessage("reply:k6")?.state)
        assertEquals(0, db.dao().outboxMessage("reply:k6")?.attempts)

        // Notificação nova traz apenas o "1" (sem k6): carrega a lista reconstruída reply:k6, que falha 1 vez com Unavailable.
        val adapter = UnavailableOnce()
        t = clock + 5 * 60_000L + 1_000L
        val second = batch(chat, event("k7", "1", t))
        val firstProc = proc(adapter = adapter)
        val firstResult = firstProc.process(second)
        assertTrue(firstResult is SendResult.Unavailable)
        val afterFirst = requireNotNull(RoomOrderSessionStore(db).load(chat)).state
        assertEquals(OrderStep.PRODUCT, afterFirst.step)
        assertTrue("1 da lista velha não pode escolher item da lista nova", afterFirst.cart.isEmpty())
        assertNull("nem deixar produto da lista nova pendente de escolha", afterFirst.selectedProductId)
        assertEquals("reply:k6", firstProc.lastCarriedOutboxId)
        val tried = requireNotNull(db.dao().outboxMessage("reply:k6"))
        assertEquals("PENDING", tried.state)
        assertEquals(1, tried.attempts)
        assertEquals(before, sent().size)

        assertEquals(tried.nextAttemptAt, findOperationalPendingRetryAt(db, second, orderEngine(), firstProc.lastCarriedOutboxId))
        assertEquals(tried.nextAttemptAt, findOperationalPendingRetryAt(db, second, orderEngine()))
        val directive = finalizeOperationalAttempt(
            result = firstResult,
            work = QueuedOperationalWork(second, "key-j6", attempt = 0),
            settings = settings,
            canRetry = { true },
            findPendingRetryAt = { findOperationalPendingRetryAt(db, second, orderEngine(), firstProc.lastCarriedOutboxId) },
        )
        assertEquals(RetryDirective(tried.nextAttemptAt), directive)

        // Temporizador de reenvio reprocessa a mesma notificação (k7 já foi lido): a lista reconstruída sai.
        t += 1_000L
        assertEquals(SendResult.Sent, proc(adapter = adapter).process(second))
        assertEquals("SENT", db.dao().outboxMessage("reply:k6")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Brahma"))
        assertFalse(sent().last(), sent().last().contains("Heineken —"))

        // Reprocessar de novo não duplica o envio.
        assertNull(proc(adapter = adapter).process(second))
        assertEquals(before + 1, sent().size)
    }

    @Test
    fun `J6-K6 - ASK_NAME prompt carried by a follow-up balloon schedules retry after Unavailable and sends on retry`() = runBlocking {
        val newChat = "wa:" + "c".repeat(64)
        var snapshotValid = true
        t = clock
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(newChat, event("a1", "Oi", t))),
        )
        assertEquals("PENDING", db.dao().outboxMessage("reply:a1")?.state)
        assertEquals("ASK_NAME", db.dao().conversation(newChat)?.step)

        val adapter = UnavailableOnce()
        t += 1_000L
        val second = batch(newChat, event("a2", "Quero cerveja", t))
        val firstProc = proc(adapter = adapter)
        val firstResult = firstProc.process(second)
        assertTrue(firstResult is SendResult.Unavailable)
        assertEquals("reply:a1", firstProc.lastCarriedOutboxId)
        val tried = requireNotNull(db.dao().outboxMessage("reply:a1"))
        assertEquals("PENDING", tried.state)
        assertEquals(1, tried.attempts)
        assertEquals(tried.nextAttemptAt, findOperationalPendingRetryAt(db, second, orderEngine(), firstProc.lastCarriedOutboxId))
        assertEquals(tried.nextAttemptAt, findOperationalPendingRetryAt(db, second, orderEngine()))

        t += 1_000L
        assertEquals(SendResult.Sent, proc(adapter = adapter).process(second))
        assertEquals("SENT", db.dao().outboxMessage("reply:a1")?.state)
        assertEquals(1, sent().size)
        assertTrue(sent().single().contains("nome", ignoreCase = true))
    }

    // ---------- B2: confirmacao pendente descartada por lote novo / editado / apagado ----------

    @Test
    fun `pending confirmation missing from the new batch warns the owner`() = runBlocking {
        goToReview()
        t += 1_000L
        val confirmEvent = event("b2-confirm", "1", t)
        var snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, confirmEvent)),
        )
        assertEquals(1, allOrders().count { it.order.clientId == "client" && it.order.status == OrderStatus.NEW })
        assertEquals("PENDING", db.dao().outboxMessage("reply:b2-confirm")?.state)
        assertTrue(sent().isEmpty())
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        // Novo lote traz apenas "valeu" (sem o "1"): a confirmacao pendente morre e o dono precisa ser avisado.
        t += 1_000L
        val thanksEvent = event("b2-valeu", "valeu", t)
        assertEquals(SendResult.Sent, proc().process(batch(chat, thanksEvent)))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:b2-confirm")?.state)
        val expectedWarning =
            "A resposta do pedido de Lucas Teste já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        assertEquals(
            listOf(DismissedConfirmationWarning(expectedWarning, t)),
            settings.dismissedConfirmationWarnings.map { it.copy(clientId = null) },
        )

        // Controle 1: se a confirmacao ja gerou aviso de notificacao dispensada, cancelar depois nao avisa de novo.
        settings.clearDismissedConfirmationWarnings()
        val chatDismissed = "wa:" + "c".repeat(64)
        registerLinkedClient(chatDismissed, "client-b2-dismissed", "Carlos Lima")
        goToReview(chatDismissed)

        t += 1_000L
        val dismissedConfirm = event("b2-d-confirm", "1", t)
        var snapshotValidD = true
        var dismissedD = false
        val dismissedProc = proc(
            pacing = ReplyPacing {
                snapshotValidD = false
                dismissedD = true
            },
            snapshotCurrent = { snapshotValidD },
            notificationDismissed = { dismissedD },
        )
        assertNull(dismissedProc.process(batch(chatDismissed, dismissedConfirm)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:b2-d-confirm")?.state)
        assertEquals(1, settings.dismissedConfirmationWarnings.size)

        // Dono tocou "Ja conferi": quando o lote novo sem o "1" cancela a linha, nao reabre o aviso.
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        t += 1_000L
        assertEquals(SendResult.Sent, proc().process(batch(chatDismissed, event("b2-d-valeu", "valeu", t))))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:b2-d-confirm")?.state)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        // Controle 2: se o dono cancela o pedido no app antes do lote novo, a confirmacao anterior ja caiu pelo
        // cancelamento (`OrderStore.moveStatus`) e nao gera aviso falso.
        val chatOrders = "wa:" + "d".repeat(64)
        registerLinkedClient(chatOrders, "client-b2-orders", "Rita Souza")
        goToReview(chatOrders)

        t += 1_000L
        var snapshotValidO = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValidO = false },
                snapshotCurrent = { snapshotValidO },
            ).process(batch(chatOrders, event("b2-o-confirm", "1", t))),
        )
        val order = allOrders().single { it.order.clientId == "client-b2-orders" }.order
        assertEquals("PENDING", db.dao().outboxMessage("reply:b2-o-confirm")?.state)

        t += 1_000L
        assertTrue(OrderStore(db).moveStatus(order.id, OrderStatus.CANCELLED, t, "teste") is StatusChangeResult.Moved)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:b2-o-confirm")?.state)
        assertEquals(SendResult.Sent, proc().process(batch(chatOrders, event("b2-o-valeu", "valeu", t))))
        assertTrue(
            "cancelamento do pedido pelo dono no app nao deve gerar aviso de confirmacao nao enviada",
            settings.dismissedConfirmationWarnings.isEmpty(),
        )
    }

    @Test
    fun `edited or deleted confirmation during pacing cancels pending row and warns the owner`() = runBlocking {
        // Parte A: cliente edita o "1" durante a espera (mesmo timestamp, nova chave).
        goToReview()
        t += 1_000L
        val editTs = t
        var snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, event("b2-edit-1", "1", editTs))),
        )
        assertEquals(1, allOrders().count { it.order.clientId == "client" && it.order.status == OrderStatus.NEW })
        assertEquals("PENDING", db.dao().outboxMessage("reply:b2-edit-1")?.state)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        assertNull(proc().process(batch(chat, event("b2-edit-replaced", "opa", editTs))))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:b2-edit-1")?.state)
        assertTrue(sent().isEmpty())
        val expectedEditWarning =
            "A resposta do pedido de Lucas Teste já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        assertEquals(
            listOf(DismissedConfirmationWarning(expectedEditWarning, editTs)),
            settings.dismissedConfirmationWarnings.map { it.copy(clientId = null) },
        )

        // Parte B: cliente apaga o "1" durante a espera (mesmo timestamp, marcador de mensagem apagada).
        settings.clearDismissedConfirmationWarnings()
        val chatDel = "wa:" + "e".repeat(64)
        registerLinkedClient(chatDel, "client-b2-del", "Maria Souza")
        goToReview(chatDel)

        t += 1_000L
        val delTs = t
        var snapshotValidDel = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValidDel = false },
                snapshotCurrent = { snapshotValidDel },
            ).process(batch(chatDel, event("b2-del-1", "1", delTs))),
        )
        assertEquals("PENDING", db.dao().outboxMessage("reply:b2-del-1")?.state)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        val deletedEvent = OperationalEvent(
            eventKey = "b2-del-gone",
            body = "🚫 Mensagem apagada",
            timestamp = delTs,
            own = false,
            media = true,
            mediaKind = MediaKind.DELETED,
            mediaFromBodyOnly = true,
        )
        assertNull(proc().process(batch(chatDel, deletedEvent)))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:b2-del-1")?.state)
        val expectedDelWarning =
            "A resposta do pedido de Maria Souza já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        assertEquals(
            listOf(DismissedConfirmationWarning(expectedDelWarning, delTs)),
            settings.dismissedConfirmationWarnings.map { it.copy(clientId = null) },
        )
    }

    // ---------- Caca A, achado 1: balao apagado durante a espera nao pode prender a confirmacao do primeiro ----------

    private fun deletedBalloon(id: String, at: Long) = OperationalEvent(
        eventKey = id, body = "🚫 Mensagem apagada", timestamp = at, own = false,
        media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true,
    )

    @Test fun `caca A1 - second balloon deleted during the wait still sends the confirmation of the first`() = runBlocking {
        goToReview()
        t += 1_000L
        val firstTs = t
        val first = event("a1-m1", "1", firstTs)

        // Balao 1 ("1" = confirmar): grava o pedido e a confirmacao fica PENDING (a bandeja mudou durante a espera).
        var valid = true
        assertNull(
            proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, first)),
        )
        assertEquals(1, allOrders().count { it.order.status == OrderStatus.NEW })
        assertEquals("PENDING", db.dao().outboxMessage("reply:a1-m1")?.state)

        // Balao 2 (toque duplo): repetido, nao gera 2a resposta, mas avanca a marca de leitura da conversa.
        t = firstTs + 2_000L
        val secondTs = t
        valid = true
        assertNull(
            proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(
                batch(chat, first, event("a1-m2", "1", secondTs)),
            ),
        )
        assertEquals(secondTs, db.dao().messagingBinding(chat)?.lastProcessedAt)
        assertEquals("PENDING", db.dao().outboxMessage("reply:a1-m1")?.state)
        assertTrue(sent().isEmpty())

        // O cliente apaga o balao 2 para todos: o 1 segue intacto na notificacao e a confirmacao ainda vale.
        t = secondTs + 1_000L
        assertEquals(SendResult.Sent, proc().process(batch(chat, first, deletedBalloon("a1-m2-gone", secondTs))))
        assertEquals("SENT", db.dao().outboxMessage("reply:a1-m1")?.state)
        assertEquals(1, sent().size)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        // Nunca sai duas vezes: reler a mesma notificacao nao reenvia, nem duplica o pedido.
        t += 1_000L
        assertNull(proc().process(batch(chat, first, deletedBalloon("a1-m2-gone", secondTs))))
        assertEquals(1, sent().size)
        assertEquals(1, allOrders().count { it.order.status == OrderStatus.NEW })
    }

    @Test fun `caca A1 - control - the first balloon deleted too still cancels the confirmation and warns`() = runBlocking {
        goToReview()
        t += 1_000L
        val firstTs = t
        val first = event("a1c-m1", "1", firstTs)
        var valid = true
        assertNull(proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, first)))
        t = firstTs + 2_000L
        val secondTs = t
        valid = true
        assertNull(
            proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(
                batch(chat, first, event("a1c-m2", "1", secondTs)),
            ),
        )
        // Os dois baloes viram "apagada": nada da confirmacao pode sair, e a dona e avisada.
        t = secondTs + 1_000L
        assertNull(
            proc().process(batch(chat, deletedBalloon("a1c-m1-gone", firstTs), deletedBalloon("a1c-m2-gone", secondTs))),
        )
        assertTrue(sent().isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:a1c-m1")?.state)
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
    }

    // ---------- Caca A, achado 5: queda do ouvinte DENTRO da transacao nao pode queimar a mensagem do cliente ----------

    private fun eventRecorded(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            androidx.sqlite.db.SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { it.moveToFirst() }

    @Test fun `caca A5 - listener dropping inside the transaction leaves the message to be answered on reconnect`() = runBlocking {
        t += 1_000L
        val message = event("a5-m1", "oi", t)
        var enabledCalls = 0
        val racing = OperationalMessageProcessor(
            db = db,
            adapter = gated,
            enabled = {
                // 1a chamada: antes da transacao; 2a: dentro dela. O Android derruba o ouvinte neste instante.
                if (++enabledCalls == 2) settings.setListenerConnected(false)
                settings.operationalEnabled && !settings.paused && settings.listenerConnected
            },
            now = { t },
            onDispatch = { expected = it },
            settings = settings,
        )
        assertNull(racing.process(batch(chat, message)))
        assertTrue("nada sai com o ouvinte caido", sent().isEmpty())
        assertFalse("a mensagem do cliente nao pode ser queimada em inbound_events", eventRecorded("a5-m1"))

        // O ouvinte volta, a bandeja e relida e a mesma mensagem chega de novo: agora responde.
        settings.setListenerConnected(true)
        t += 2_000L
        assertEquals(SendResult.Sent, proc().process(batch(chat, message)))
        assertEquals(1, sent().size)

        // Nunca sai duas vezes.
        t += 1_000L
        assertNull(proc().process(batch(chat, message)))
        assertEquals(1, sent().size)
    }

    @Test fun `caca A5 - control - robot paused by the owner inside the transaction still burns the message`() = runBlocking {
        t += 1_000L
        val message = event("a5c-m1", "oi", t)
        var enabledCalls = 0
        val racing = OperationalMessageProcessor(
            db = db,
            adapter = gated,
            enabled = {
                if (++enabledCalls == 2) settings.paused = true
                settings.operationalEnabled && !settings.paused && settings.listenerConnected
            },
            now = { t },
            onDispatch = { expected = it },
            settings = settings,
        )
        assertNull(racing.process(batch(chat, message)))
        assertTrue(sent().isEmpty())
        assertTrue("pausa da dona e definitiva: o que chegou pausado nao ressuscita", eventRecorded("a5c-m1"))
        settings.paused = false
        t += 2_000L
        assertNull(proc().process(batch(chat, message)))
        assertTrue(sent().isEmpty())
    }

    @Test fun `caca A5 - listener dropping before the transaction does not burn the message either`() = runBlocking {
        t += 1_000L
        val message = event("a5b-m1", "oi", t)
        val racing = OperationalMessageProcessor(
            db = db,
            adapter = gated,
            enabled = {
                settings.setListenerConnected(false)
                false
            },
            now = { t },
            onDispatch = { expected = it },
            settings = settings,
        )
        assertNull(racing.process(batch(chat, message)))
        assertTrue(sent().isEmpty())
        assertFalse(eventRecorded("a5b-m1"))
        settings.setListenerConnected(true)
        t += 2_000L
        assertEquals(SendResult.Sent, proc().process(batch(chat, message)))
        assertEquals(1, sent().size)
    }
}
