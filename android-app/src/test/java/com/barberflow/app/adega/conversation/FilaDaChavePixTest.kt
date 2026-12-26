package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.ManualNotifyEcho
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.ReplyPacing
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.testOrderEntity
import org.json.JSONObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * P81: limite de idade na devolução de fila em turno mudo, atualização/cancelamento da fila ao trocar ou
 * apagar a chave Pix da casa e interação entre P77, P80 e P81.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class FilaDaChavePixTest : RestauranteWhatsAppHarness() {

    override val dbName: String = "fila-da-chave-pix.db"

    private val pixAntiga = "pix@bistrodapraca.exemplo"
    /** Não pode conter a antiga: os testes procuram uma e outra no texto. */
    private val pixNova = "caixa@outrobanco.exemplo"

    private suspend fun confirmarPedidoPix(
        conversationId: String = chat,
        label: String = "Lucas",
    ): Order {
        reachSummary(conversationId, label)
        assertEquals(SendResult.Sent, say("1", conversationId = conversationId, label = label))
        fake.sent.clear()
        avisos.clear()
        return allOrders().map { it.order }.maxBy { it.orderNumber }.also {
            assertEquals(PaymentMethod.PIX, it.paymentMethod)
        }
    }

    private suspend fun cancelarPedido(orderId: String) {
        assertTrue(
            OrderStore(db).moveStatus(orderId, OrderStatus.CANCELLED, now, "Acabou um item") is StatusChangeResult.Moved,
        )
    }

    private suspend fun trocarChavePix(novaChave: String) {
        val store = RoomStoreRepository(db)
        store.saveSettings(store.settings().copy(pixKey = novaChave))
    }

    private suspend fun trocarPix(novaChave: String, novoTitular: String) {
        val store = RoomStoreRepository(db)
        store.saveSettings(store.settings().copy(pixKey = novaChave, pixHolderName = novoTitular))
    }

    private suspend fun deixarNaFila(
        body: String,
        id: String = "ev-${++eventSeq}",
        conversationId: String = chat,
        label: String = "Lucas",
    ): Pair<String, OperationalEvent> {
        now += 3_000L
        var valid = true
        val ev = event(body, id = id, time = now)
        val defer = ReplyPacing { valid = false }
        processor(pacing = defer, snapshotCurrent = { valid })
            .process(batch(ev, conversationId = conversationId, label = label))
        val outboxId = "reply:$id"
        assertEquals("PENDING", db.dao().outboxMessage(outboxId)?.state)
        assertTrue(fake.sent.isEmpty())
        return outboxId to ev
    }

    private suspend fun enviarComAcaoNaEspera(
        body: String,
        conversationId: String = chat,
        label: String = "Lucas",
        onWait: suspend (outboxId: String) -> Unit,
    ): Pair<String, SendResult?> {
        now += 3_000L
        val evId = "ev-${++eventSeq}"
        val outboxId = "reply:$evId"
        val result = processor(
            pacing = ReplyPacing { onWait(outboxId) },
        ).process(batch(event(body, id = evId, time = now), conversationId = conversationId, label = label))
        return outboxId to result
    }

    private fun stickerEvent(id: String, time: Long = now): OperationalEvent = event(
        body = "🖼️ Figurinha",
        id = id,
        time = time,
        mediaKind = MediaKind.STICKER,
    )

    // -------------------------------------------------------------------------
    // 1. Resposta velha não volta
    // -------------------------------------------------------------------------

    @Test
    fun `fila com 9 minutos volta no obrigado e envia a resposta`() = runBlocking<Unit> {
        seedCasaDaPraca()
        confirmarPedidoPix()

        val (outboxId, _) = deixarNaFila("manda a chave", id = "fila-9m-1")
        assertEquals(OrderStep.COMPLETE, RoomOrderSessionStore(db).load(chat)?.state?.step)

        now += 9L * 60_000L
        val result = processor().process(batch(event("obrigado", id = "fila-9m-2", time = now)))

        assertEquals(SendResult.Sent, result)
        assertEquals("SENT", db.dao().outboxMessage(outboxId)?.state)
        assertNull(db.dao().outboxMessage("reply:fila-9m-2"))
        assertEquals(listOf(chat to pixAntiga), fake.sent)
    }

    @Test
    fun `fila com 11 minutos nao volta no obrigado e comporta se como antes do P77`() = runBlocking<Unit> {
        seedCasaDaPraca()
        confirmarPedidoPix()

        // Verificação direta no coordenador: exatamente o resultado anterior ao P77 (cancela pendente e cala).
        val (outboxId1, _) = deixarNaFila("manda a chave", id = "fila-11m-coord-1")
        assertEquals(OrderStep.COMPLETE, RoomOrderSessionStore(db).load(chat)?.state?.step)

        now += 11L * 60_000L
        val coord = OrderConversationCoordinator(db, roomOrderTurnRunner(db)) { false }
        val turnResult = coord.process(
            InboundTurn(
                eventId = "fila-11m-coord-2",
                conversationId = chat,
                clientId = "c-lucas",
                body = "obrigado",
                mediaKind = MediaKind.TEXT,
                now = now,
            ),
            preservePendingPrompt = true,
        )

        assertFalse(turnResult.duplicate)
        assertNull(turnResult.reply)
        assertNull(turnResult.outboxId)
        assertFalse(turnResult.unrecognizedInput)
        assertFalse(turnResult.humanRequested)
        assertNull(turnResult.olharPor)
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId1)?.state)
        assertNull(db.dao().outboxMessage("reply:fila-11m-coord-2"))
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
        assertEquals(OrderStep.COMPLETE, RoomOrderSessionStore(db).load(chat)?.state?.step)

        // Ponta a ponta no processador: com 11 min na fila, "obrigado" não devolve nem envia nada.
        val (outboxId2, _) = deixarNaFila("quanto deu?", id = "fila-11m-proc-1")
        assertEquals(OrderStep.COMPLETE, RoomOrderSessionStore(db).load(chat)?.state?.step)

        now += 11L * 60_000L
        val procResult = processor().process(batch(event("obrigado", id = "fila-11m-proc-2", time = now)))

        assertNull(procResult)
        assertTrue("nada deve sair após 11 minutos: ${fake.sent}", fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId2)?.state)
        assertNull(db.dao().outboxMessage("reply:fila-11m-proc-2"))
    }

    @Test
    fun `fila de quanto demora com figurinha volta em 9 minutos e nao volta em 11 minutos`() = runBlocking<Unit> {
        seedCasaDaPraca()
        confirmarPedidoPix()

        val (outbox9m, _) = deixarNaFila("quanto demora?", id = "dem-9m-1")
        val corpo9m = requireNotNull(db.dao().outboxMessage(outbox9m)).body
        assertTrue("deve trazer previsão: $corpo9m", "Previsão:" in corpo9m)
        assertEquals(OrderStep.MAIN_MENU, RoomOrderSessionStore(db).load(chat)?.state?.step)

        now += 9L * 60_000L
        assertEquals(SendResult.Sent, processor().process(batch(stickerEvent("dem-9m-2", time = now))))
        assertEquals("SENT", db.dao().outboxMessage(outbox9m)?.state)
        assertEquals(listOf(chat to corpo9m), fake.sent)
        fake.sent.clear()

        val (outbox11m, _) = deixarNaFila("quanto demora?", id = "dem-11m-1")
        assertTrue("Previsão:" in requireNotNull(db.dao().outboxMessage(outbox11m)).body)

        now += 11L * 60_000L
        assertNull(processor().process(batch(stickerEvent("dem-11m-2", time = now))))
        assertTrue("previsão velha de 11 minutos não pode sair: ${fake.sent}", fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(outbox11m)?.state)
    }

    @Test
    fun `relogio atrasado com diferenca negativa nao trava nem devolve fila`() = runBlocking<Unit> {
        seedCasaDaPraca()
        confirmarPedidoPix()

        val (outboxId, _) = deixarNaFila("manda a chave", id = "relogio-1")
        val criadoEm = requireNotNull(db.dao().outboxMessage(outboxId)).createdAt

        val coord = OrderConversationCoordinator(db, roomOrderTurnRunner(db)) { false }
        val result = coord.process(
            InboundTurn(
                eventId = "relogio-2",
                conversationId = chat,
                clientId = "c-lucas",
                body = "obrigado",
                mediaKind = MediaKind.TEXT,
                now = criadoEm - 60_000L,
            ),
            preservePendingPrompt = true,
        )

        assertFalse(result.duplicate)
        assertNull(result.reply)
        assertNull(result.outboxId)
        assertFalse(result.unrecognizedInput)
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    // -------------------------------------------------------------------------
    // 2. A casa trocou a chave Pix com uma resposta na fila
    // -------------------------------------------------------------------------

    @Test
    fun `chave trocada com resposta na fila sai com a nova e eco nao pausa`() = runBlocking<Unit> {
        seedCasaDaPraca()
        confirmarPedidoPix()

        val (outboxId, result) = enviarComAcaoNaEspera("manda a chave") { id ->
            val pendente = requireNotNull(db.dao().outboxMessage(id))
            assertEquals("PENDING", pendente.state)
            assertEquals(pixAntiga, pendente.body)
            trocarChavePix(pixNova)
        }

        assertEquals(SendResult.Sent, result)
        assertEquals(listOf(chat to pixNova), fake.sent)
        val enviada = requireNotNull(db.dao().outboxMessage(outboxId))
        assertEquals("SENT", enviada.state)
        assertEquals(pixNova, enviada.body)

        // O eco do WhatsApp vem com a chave NOVA e precisa bater com o corpo salvo sem pausar o robô.
        fake.sent.clear()
        now += 1_000L
        assertNull(processor().process(batch(event(pixNova, id = "eco-nova", time = now, own = true))))
        assertFalse("eco da chave nova não pode pausar a conversa", requireNotNull(db.dao().messagingBinding(chat)).paused)

        assertEquals(SendResult.Sent, say("quanto deu?"))
        assertTrue(pixNova in fake.sent.single().second)
        assertFalse(pixAntiga in fake.sent.single().second)
    }

    @Test
    fun `chave trocada atualiza confirmacao pendente na fila`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        fake.sent.clear()

        val (outboxId, result) = enviarComAcaoNaEspera("1") { id ->
            val pendente = requireNotNull(db.dao().outboxMessage(id))
            assertEquals("PENDING", pendente.state)
            assertTrue("deve ser linha confirm: ${pendente.deduplicationKey}", pendente.deduplicationKey.startsWith("confirm:"))
            assertTrue("confirmação inicial deve conter chave antiga: ${pendente.body}", pixAntiga in pendente.body)
            trocarChavePix(pixNova)
        }

        assertEquals(SendResult.Sent, result)
        assertEquals(1, fake.sent.size)
        val textoEnviado = fake.sent.single().second
        assertTrue("confirmação enviada deve trazer chave nova: $textoEnviado", pixNova in textoEnviado)
        assertFalse("confirmação enviada não pode trazer chave antiga: $textoEnviado", pixAntiga in textoEnviado)

        val finalRow = requireNotNull(db.dao().outboxMessage(outboxId))
        assertEquals("SENT", finalRow.state)
        assertTrue(pixNova in finalRow.body)
        assertFalse(pixAntiga in finalRow.body)
    }

    @Test
    fun `chave trocada e depois pedido cancelado nao deixa nada sair`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedido = confirmarPedidoPix()

        val (outboxId, result) = enviarComAcaoNaEspera("manda a chave") { id ->
            trocarChavePix(pixNova)
            assertEquals(pixNova, db.dao().outboxMessage(id)?.body)
            cancelarPedido(pedido.id)
        }

        assertNull("após trocar a chave e cancelar o pedido, nada pode sair", result)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)
    }

    @Test
    fun `chave trocada com coringas de LIKE substitui apenas correspondencia exata`() = runBlocking<Unit> {
        seedCasaDaPraca()
        trocarChavePix("loja_100%@bistro.exemplo")

        db.dao().enqueue(
            OutboxEntity("reply:parecida", chat, "lojaX100abc@bistro.exemplo", "reply:parecida", state = "PENDING", createdAt = now),
        )
        db.dao().enqueue(
            OutboxEntity("reply:exata", chat, "Pague em loja_100%@bistro.exemplo", "reply:exata", state = "PENDING", createdAt = now),
        )

        trocarChavePix(pixNova)

        assertEquals("lojaX100abc@bistro.exemplo", db.dao().outboxMessage("reply:parecida")?.body)
        assertEquals("PENDING", db.dao().outboxMessage("reply:parecida")?.state)
        assertEquals("Pague em $pixNova", db.dao().outboxMessage("reply:exata")?.body)
        assertEquals("PENDING", db.dao().outboxMessage("reply:exata")?.state)
    }

    @Test
    fun `chave igual com espaco em volta nao mexe na fila`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val corpoReply = "Chave: $pixAntiga"
        val corpoConfirm = "Pedido #1 recebido\n$pixAntiga"
        db.dao().enqueue(OutboxEntity("reply:espacos", chat, corpoReply, "reply:espacos", state = "PENDING", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:conf-espacos", chat, corpoConfirm, "confirm:ev-esp|o:ord-1", state = "PENDING", createdAt = now))

        trocarChavePix("  $pixAntiga  ")
        trocarChavePix(pixAntiga)

        val r = requireNotNull(db.dao().outboxMessage("reply:espacos"))
        val c = requireNotNull(db.dao().outboxMessage("reply:conf-espacos"))
        assertEquals("PENDING", r.state)
        assertEquals(corpoReply, r.body)
        assertEquals("PENDING", c.state)
        assertEquals(corpoConfirm, c.body)
    }

    @Test
    fun `chave esvaziada cancela apenas reply pendente com a antiga e preserva confirm e outras linhas`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val confirmBody = "Pedido #1 recebido\n$pixAntiga"
        val rows = listOf(
            OutboxEntity("reply:com-chave", chat, pixAntiga, "reply:com-chave", state = "PENDING", createdAt = now),
            OutboxEntity("reply:sem-chave", chat, "Almoço até 15h", "reply:sem-chave", state = "PENDING", createdAt = now),
            OutboxEntity("reply:conf-pix", chat, confirmBody, "confirm:ev-conf|o:ord-1", state = "PENDING", createdAt = now),
            OutboxEntity("reply:handoff-pix", chat, "Avisei a casa ($pixAntiga)", HumanWaiting.handoffKey(chat, now, "ev-h"), state = "PENDING", createdAt = now),
            OutboxEntity("reply:wait-pix", chat, "Lembrete ($pixAntiga)", HumanWaiting.waitKey(chat, now, "ev-w"), state = "PENDING", createdAt = now),
        )
        for (row in rows) db.dao().enqueue(row)

        trocarChavePix("   ")

        assertEquals("CANCELLED", db.dao().outboxMessage("reply:com-chave")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:sem-chave")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:conf-pix")?.state)
        assertEquals(confirmBody, db.dao().outboxMessage("reply:conf-pix")?.body)
        assertEquals("PENDING", db.dao().outboxMessage("reply:handoff-pix")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:wait-pix")?.state)
    }

    @Test
    fun `trocar ou esvaziar chave nunca mexe em SENT FAILED CANCELLED ou MANUAL_NOTIFY`() = runBlocking<Unit> {
        seedCasaDaPraca()
        db.dao().enqueue(OutboxEntity("reply:sent-1", chat, pixAntiga, "reply:sent-1", state = "SENT", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:fail-1", chat, pixAntiga, "reply:fail-1", state = "FAILED", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:canc-1", chat, pixAntiga, "reply:canc-1", state = "CANCELLED", createdAt = now))
        val manual1 = ManualNotifyEcho.record(db, chat, "Chave manual: $pixAntiga", now = now)
        db.dao().enqueue(OutboxEntity("reply:pend-1", chat, pixAntiga, "reply:pend-1", state = "PENDING", createdAt = now))

        trocarChavePix(pixNova)

        assertEquals("SENT" to pixAntiga, db.dao().outboxMessage("reply:sent-1")?.let { it.state to it.body })
        assertEquals("FAILED" to pixAntiga, db.dao().outboxMessage("reply:fail-1")?.let { it.state to it.body })
        assertEquals("CANCELLED" to pixAntiga, db.dao().outboxMessage("reply:canc-1")?.let { it.state to it.body })
        assertEquals(ManualNotifyEcho.STATE to "Chave manual: $pixAntiga", db.dao().outboxMessage(manual1)?.let { it.state to it.body })
        assertEquals("PENDING" to pixNova, db.dao().outboxMessage("reply:pend-1")?.let { it.state to it.body })

        db.dao().enqueue(OutboxEntity("reply:sent-2", chat, pixNova, "reply:sent-2", state = "SENT", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:fail-2", chat, pixNova, "reply:fail-2", state = "FAILED", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:canc-2", chat, pixNova, "reply:canc-2", state = "CANCELLED", createdAt = now))
        val manual2 = ManualNotifyEcho.record(db, chat, "Chave manual: $pixNova", now = now)

        trocarChavePix("")

        assertEquals("SENT" to pixNova, db.dao().outboxMessage("reply:sent-2")?.let { it.state to it.body })
        assertEquals("FAILED" to pixNova, db.dao().outboxMessage("reply:fail-2")?.let { it.state to it.body })
        assertEquals("CANCELLED" to pixNova, db.dao().outboxMessage("reply:canc-2")?.let { it.state to it.body })
        assertEquals(ManualNotifyEcho.STATE to "Chave manual: $pixNova", db.dao().outboxMessage(manual2)?.let { it.state to it.body })
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:pend-1")?.state)
    }

    @Test
    fun `salvar outra configuracao mantendo a chave nao toca a fila`() = runBlocking<Unit> {
        seedCasaDaPraca()
        db.dao().enqueue(OutboxEntity("reply:cfg-1", chat, pixAntiga, "reply:cfg-1", state = "PENDING", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:cfg-2", chat, "Pedido #1\n$pixAntiga", "confirm:ev-cfg|o:ord-1", state = "PENDING", createdAt = now))

        val store = RoomStoreRepository(db)
        store.saveSettings(
            store.settings().copy(
                storeName = "Bistrô Renovado",
                minOrderCents = 2_000L,
                estimatedDeliveryMaxMinutes = 60,
            ),
        )

        assertEquals("PENDING" to pixAntiga, db.dao().outboxMessage("reply:cfg-1")?.let { it.state to it.body })
        assertEquals("PENDING" to "Pedido #1\n$pixAntiga", db.dao().outboxMessage("reply:cfg-2")?.let { it.state to it.body })
    }

    @Test
    fun `troca de chave atualiza avisoNaFila na sessao e turno seguinte nao vaza chave antiga`() = runBlocking<Unit> {
        seedCasaDaPraca()
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-entregue",
                orderNumber = 1,
                clientId = "c-lucas",
                status = "DELIVERED",
                createdAt = now - 86_400_000L,
            ),
        )
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-pix-aberto",
                orderNumber = 2,
                clientId = "c-lucas",
                status = "NEW",
                createdAt = now - 60_000L,
            ).copy(paymentMethod = "PIX"),
        )

        reachCart()
        assertEquals(SendResult.Sent, say("menu"))
        fake.sent.clear()

        val (outboxId, _) = deixarNaFila("manda a chave", id = "aviso-chave-1")
        val sessaoAntes = requireNotNull(RoomOrderSessionStore(db).load(chat)).state
        assertEquals(outboxId, sessaoAntes.avisoOutboxId)
        assertNotNull(sessaoAntes.avisoNaFila)
        assertTrue("avisoNaFila inicial deve trazer chave antiga", pixAntiga in sessaoAntes.avisoNaFila!!)

        trocarChavePix(pixNova)

        val sessaoDepois = requireNotNull(RoomOrderSessionStore(db).load(chat)).state
        assertTrue("avisoNaFila atualizado deve trazer chave nova", pixNova in sessaoDepois.avisoNaFila.orEmpty())
        assertFalse("avisoNaFila atualizado não pode manter chave antiga", pixAntiga in sessaoDepois.avisoNaFila.orEmpty())

        // Cliente continua o pedido guardado antes de a resposta anterior sair: leva o aviso já com a chave NOVA.
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(1, fake.sent.size)
        val enviada = fake.sent.single().second
        assertTrue("resposta seguinte deve entregar a chave nova: $enviada", pixNova in enviada)
        assertFalse("resposta seguinte não pode vazar a chave antiga: $enviada", pixAntiga in enviada)
    }

    // -------------------------------------------------------------------------
    // 3. Os dois juntos
    // -------------------------------------------------------------------------

    @Test
    fun `manda a chave casa cancela na fila e cliente manda obrigado a chave nao sai`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedido = confirmarPedidoPix()

        val (outboxId, _) = deixarNaFila("manda a chave", id = "juntos-1")
        cancelarPedido(pedido.id)
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)

        now += 2_000L
        val result = processor().process(batch(event("obrigado", id = "juntos-2", time = now)))

        assertNull("com o pedido cancelado, obrigado não pode fazer a chave sair", result)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)
        assertNull(db.dao().outboxMessage("reply:juntos-2"))
    }

    @Test
    fun `chave trocada pedido cancelado e cliente manda obrigado nada sai`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedido = confirmarPedidoPix()

        val (outboxId, _) = deixarNaFila("manda a chave", id = "juntos-troca-1")
        trocarChavePix(pixNova)
        assertEquals(pixNova, db.dao().outboxMessage(outboxId)?.body)
        cancelarPedido(pedido.id)
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)

        now += 2_000L
        val result = processor().process(batch(event("obrigado", id = "juntos-troca-2", time = now)))

        assertNull(result)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)
    }

    @Test
    fun `dois pedidos no Pix com um cancelado cancela confirmacao dele mas deixa a chave do outro sair`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedido1 = confirmarPedidoPix()
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-pix-2",
                orderNumber = pedido1.orderNumber + 1,
                clientId = "c-lucas",
                status = "NEW",
                createdAt = now - 60_000L,
            ).copy(paymentMethod = "PIX"),
        )
        val confirmPedido1Id = "reply:conf-p1"
        db.dao().enqueue(
            OutboxEntity(
                id = confirmPedido1Id,
                conversationId = chat,
                body = "Recebemos seu pedido #${pedido1.orderNumber}.\n\n$pixAntiga",
                deduplicationKey = "confirm:conf-p1|o:${pedido1.id}",
                state = "PENDING",
                createdAt = now,
            ),
        )

        val (chaveOutboxId, result) = enviarComAcaoNaEspera("manda a chave") {
            cancelarPedido(pedido1.id)
        }

        assertEquals("CANCELLED", db.dao().outboxMessage(confirmPedido1Id)?.state)
        assertEquals(SendResult.Sent, result)
        assertEquals(listOf(chat to pixAntiga), fake.sent)
        assertEquals("SENT", db.dao().outboxMessage(chaveOutboxId)?.state)
    }

    // -------------------------------------------------------------------------
    // 4. Titular do Pix na fila e mensagens UNCERTAIN que voltam para retry
    // -------------------------------------------------------------------------

    @Test
    fun `troca de chave e titular juntos atualiza confirmacao valorDoPix adega e avisoNaFila sem alterar nome do cliente`() = runBlocking<Unit> {
        seedCasaDaPraca()
        trocarPix(pixAntiga, "Lucas")

        // 1) Restaurante: confirmação real na fila + troca de chave e titular durante a espera.
        reachSummary()
        fake.sent.clear()
        val (confirmId, confirmResult) = enviarComAcaoNaEspera("1") { id ->
            val pendente = requireNotNull(db.dao().outboxMessage(id))
            assertTrue("confirmação inicial deve ter chave antiga: ${pendente.body}", pixAntiga in pendente.body)
            assertTrue("confirmação inicial deve ter titular antigo: ${pendente.body}", "\nLucas, R$ 40,00\n" in pendente.body)
            trocarPix(pixNova, "Maria Souza")
        }
        assertEquals(SendResult.Sent, confirmResult)
        val confirmEnviada = fake.sent.single().second
        assertTrue(pixNova in confirmEnviada)
        assertFalse(pixAntiga in confirmEnviada)
        assertTrue("\nMaria Souza, R$ 40,00\n" in confirmEnviada)
        assertFalse("\nLucas, R$ 40,00\n" in confirmEnviada)
        assertEquals("SENT", db.dao().outboxMessage(confirmId)?.state)
        fake.sent.clear()

        // 2) Adega legada + avisoNaFila + cliente com o mesmo nome do titular ("Maria Souza").
        val legacyConfirmBody = listOf(
            "✅ *Pedido #9 recebido, Maria Souza!*",
            "",
            "*Total:* R$ 25,00 (Pix)",
            "",
            "💸 *Chave Pix:* $pixNova (Maria Souza)",
            "Envie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega.",
        ).joinToString("\n")
        val valorDoPixBody = listOf(
            "💳 *Pix do pedido #1*",
            "",
            pixNova,
            "",
            "Maria Souza, R$ 40,00",
            "Se você já pagou, não precisa pagar de novo.",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")
        db.dao().enqueue(OutboxEntity("reply:legacy-conf", chat, legacyConfirmBody, "confirm:legacy-conf|o:ord-9", state = "PENDING", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:valor-pix", chat, valorDoPixBody, "reply:valor-pix", state = "PENDING", createdAt = now))
        val semChaveComNomeTitular = "Olá, Maria Souza! Seu pedido já saiu."
        db.dao().enqueue(OutboxEntity("reply:sem-chave-titular", chat, semChaveComNomeTitular, "reply:sem-chave-titular", state = "PENDING", createdAt = now))

        val menuAtual = requireNotNull(db.menus().get(chat))
        val menuJson = JSONObject(menuAtual.itemsJson)
            .put("avisoOutboxId", "reply:valor-pix")
            .put("avisoNaFila", valorDoPixBody)
        db.menus().save(menuAtual.copy(itemsJson = menuJson.toString()))

        trocarPix(pixAntiga, "Carlos Pereira")

        val legacyDepois = requireNotNull(db.dao().outboxMessage("reply:legacy-conf")).body
        assertTrue("nome do cliente igual ao titular nunca muda: $legacyDepois", legacyDepois.startsWith("✅ *Pedido #9 recebido, Maria Souza!*\n"))
        assertTrue("💸 *Chave Pix:* $pixAntiga (Carlos Pereira)\n" in legacyDepois)
        assertFalse(pixNova in legacyDepois)

        val valorDepois = requireNotNull(db.dao().outboxMessage("reply:valor-pix")).body
        assertTrue("\n$pixAntiga\n\nCarlos Pereira, R$ 40,00\n" in valorDepois)
        assertFalse("Maria Souza" in valorDepois)

        val semChaveDepois = requireNotNull(db.dao().outboxMessage("reply:sem-chave-titular")).body
        assertEquals("sem oldKey no corpo nunca mexe", semChaveComNomeTitular, semChaveDepois)

        val avisoDepois = JSONObject(requireNotNull(db.menus().get(chat)).itemsJson).optString("avisoNaFila")
        assertTrue("avisoNaFila deve atualizar chave e titular: $avisoDepois", pixAntiga in avisoDepois && "Carlos Pereira, R$ 40,00" in avisoDepois)
        assertFalse("avisoNaFila não pode manter titular antigo: $avisoDepois", "Maria Souza" in avisoDepois)
    }

    @Test
    fun `troca apenas do titular com a mesma chave atualiza fila do restaurante e da adega`() = runBlocking<Unit> {
        seedCasaDaPraca()
        trocarPix(pixAntiga, "João da Silva")
        confirmarPedidoPix()

        // 1) Restaurante ("quanto deu?" gera valorDoPix com chave + titular).
        val (valorId, valorResult) = enviarComAcaoNaEspera("quanto deu?") { id ->
            val pendente = requireNotNull(db.dao().outboxMessage(id))
            assertTrue("deve conter titular antigo: ${pendente.body}", "\nJoão da Silva, R$ 40,00\n" in pendente.body)
            trocarPix(pixAntiga, "Ana Paula")
        }
        assertEquals(SendResult.Sent, valorResult)
        val enviada = fake.sent.single().second
        assertTrue(pixAntiga in enviada)
        assertTrue("\nAna Paula, R$ 40,00\n" in enviada)
        assertFalse("João da Silva" in enviada)
        assertEquals("SENT", db.dao().outboxMessage(valorId)?.state)

        // 2) Adega legada: mesma chave, troca só o titular, e idempotência ao salvar igual de novo.
        val legacyBody = "💸 *Chave Pix:* $pixAntiga (Ana Paula)\nEnvie o comprovante aqui na conversa."
        db.dao().enqueue(OutboxEntity("reply:legacy-holder", chat, legacyBody, "confirm:legacy-holder|o:ord-2", state = "PENDING", createdAt = now))
        trocarPix(pixAntiga, "Pedro Henrique")
        trocarPix(pixAntiga, "Pedro Henrique")

        val atualizado = requireNotNull(db.dao().outboxMessage("reply:legacy-holder")).body
        assertEquals("💸 *Chave Pix:* $pixAntiga (Pedro Henrique)\nEnvie o comprovante aqui na conversa.", atualizado)
    }

    @Test
    fun `limpar titular remove titular na adega legada e volta ao nome da casa no restaurante`() = runBlocking<Unit> {
        seedCasaDaPraca()
        trocarPix(pixAntiga, "João da Silva")
        confirmarPedidoPix()

        val legacyComTitular = listOf(
            "✅ *Pedido #5 recebido, Lucas!*",
            "",
            "💸 *Chave Pix:* $pixAntiga (João da Silva)",
            "Envie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega.",
        ).joinToString("\n")
        val restauranteComTitular = listOf(
            "💳 *Chave Pix*",
            "",
            pixAntiga,
            "",
            "Para copiar só a chave, mande *chave*.",
            "João da Silva, R$ 40,00",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")
        db.dao().enqueue(OutboxEntity("reply:limpa-adega", chat, legacyComTitular, "confirm:limpa-adega|o:ord-5", state = "PENDING", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:limpa-rest", chat, restauranteComTitular, "confirm:limpa-rest|o:ord-6", state = "PENDING", createdAt = now))

        // Limpa o titular mantendo a chave.
        trocarPix(pixAntiga, "")

        val adegaLimpa = requireNotNull(db.dao().outboxMessage("reply:limpa-adega")).body
        assertTrue("adega legada deve remover sufixo do titular sem espaço sobrando: $adegaLimpa", "💸 *Chave Pix:* $pixAntiga\nEnvie o comprovante" in adegaLimpa)
        assertFalse("João da Silva" in adegaLimpa)

        val restLimpo = requireNotNull(db.dao().outboxMessage("reply:limpa-rest")).body
        assertTrue("restaurante sem titular volta ao nome da casa: $restLimpo", "\nBistrô da Praça, R$ 40,00\n" in restLimpo)
        assertFalse("João da Silva" in restLimpo)

        // Adicionar titular quando antes estava vazio também atualiza os dois formatos.
        trocarPix(pixAntiga, "Novo Titular")
        val adegaComNovo = requireNotNull(db.dao().outboxMessage("reply:limpa-adega")).body
        assertTrue("💸 *Chave Pix:* $pixAntiga (Novo Titular)\n" in adegaComNovo)
        val restComNovo = requireNotNull(db.dao().outboxMessage("reply:limpa-rest")).body
        assertTrue("\nNovo Titular, R$ 40,00\n" in restComNovo)
    }

    @Test
    fun `mensagem em UNCERTAIN com chave apagada e cancelada e nao volta para retry`() = runBlocking<Unit> {
        seedCasaDaPraca()
        db.dao().enqueue(OutboxEntity("reply:unc-apaga", chat, pixAntiga, "reply:unc-apaga", state = "PENDING", createdAt = now))

        val enviados = mutableListOf<String>()
        val adapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                // Linha já está em UNCERTAIN (reivindicada pelo OutboxDispatcher) quando o dono apaga a chave.
                assertEquals("UNCERTAIN", db.dao().outboxMessage("reply:unc-apaga")?.state)
                trocarChavePix("")
                enviados += body
                return SendResult.Unavailable("Notificação indisponível")
            }
        }
        val dispatcher = OutboxDispatcher(
            db = db,
            adapter = adapter,
            pauseGate = { false },
            retryUnavailable = true,
            now = { now },
        )

        assertTrue(dispatcher.dispatch("reply:unc-apaga") is SendResult.Unavailable)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:unc-apaga")?.state)

        // Mesmo depois do prazo de retry, a linha cancelada nunca volta para PENDING nem envia a chave antiga.
        now += 10_000L
        enviados.clear()
        assertNull(dispatcher.dispatch("reply:unc-apaga"))
        assertTrue("nada pode sair no retry após apagar a chave: $enviados", enviados.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:unc-apaga")?.state)
    }

    @Test
    fun `mensagem em UNCERTAIN com chave e titular trocados reenvia com chave e titular novos no retry e em deliverIfCurrent`() = runBlocking<Unit> {
        seedCasaDaPraca()
        trocarPix(pixAntiga, "João da Silva")
        confirmarPedidoPix()

        val corpoValorAntigo = listOf(
            "💳 *Pix do pedido #1*",
            "",
            pixAntiga,
            "",
            "João da Silva, R$ 40,00",
            "Se você já pagou, não precisa pagar de novo.",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")
        db.dao().enqueue(OutboxEntity("reply:unc-retry", chat, corpoValorAntigo, "reply:unc-retry", state = "PENDING", createdAt = now))
        val menuAtual = requireNotNull(db.menus().get(chat))
        db.menus().save(
            menuAtual.copy(
                itemsJson = JSONObject(menuAtual.itemsJson)
                    .put("avisoOutboxId", "reply:unc-retry")
                    .put("avisoNaFila", corpoValorAntigo)
                    .toString(),
            ),
        )

        // 1) Fluxo de retry após SendResult.Unavailable: dono troca chave+titular com a linha em UNCERTAIN.
        var chamadas = 0
        val entregues = mutableListOf<String>()
        val retryAdapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                chamadas++
                if (chamadas == 1) {
                    assertEquals("UNCERTAIN", db.dao().outboxMessage("reply:unc-retry")?.state)
                    trocarPix(pixNova, "Maria Souza")
                    return SendResult.Unavailable("Sem ação")
                }
                entregues += body
                return SendResult.Sent
            }
        }
        val dispatcher = OutboxDispatcher(
            db = db,
            adapter = retryAdapter,
            pauseGate = { false },
            retryUnavailable = true,
            now = { now },
        )

        assertTrue(dispatcher.dispatch("reply:unc-retry") is SendResult.Unavailable)
        val pendenteParaRetry = requireNotNull(db.dao().outboxMessage("reply:unc-retry"))
        assertEquals("PENDING", pendenteParaRetry.state)
        assertTrue(pixNova in pendenteParaRetry.body && "Maria Souza, R$ 40,00" in pendenteParaRetry.body)
        assertFalse(pixAntiga in pendenteParaRetry.body || "João da Silva" in pendenteParaRetry.body)

        val avisoSincronizado = JSONObject(requireNotNull(db.menus().get(chat)).itemsJson).optString("avisoNaFila")
        assertTrue(pixNova in avisoSincronizado && "Maria Souza, R$ 40,00" in avisoSincronizado)
        assertFalse(pixAntiga in avisoSincronizado || "João da Silva" in avisoSincronizado)

        now += 2_000L
        assertEquals(SendResult.Sent, dispatcher.dispatch("reply:unc-retry"))
        assertEquals(1, entregues.size)
        assertTrue(pixNova in entregues.single() && "Maria Souza, R$ 40,00" in entregues.single())
        assertFalse(pixAntiga in entregues.single() || "João da Silva" in entregues.single())

        // 2) Fluxo real com deliverIfCurrent: troca ocorre depois do claim e antes do effect();
        //    deliverIfCurrent bloqueia o texto antigo e OutboxDispatcher reenvia imediatamente com o novo.
        val corpoDeliver = listOf(
            "💳 *Chave Pix*",
            "",
            pixNova,
            "",
            "Para copiar só a chave, mande *chave*.",
            "Maria Souza, R$ 40,00",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")
        db.dao().enqueue(OutboxEntity("reply:unc-deliver", chat, corpoDeliver, "confirm:unc-deliver|o:ord-1", state = "PENDING", createdAt = now))
        val bindingEsperado = requireNotNull(bindings.get(chat))
        var trocouNoVoo = false
        val efetivamenteEntregues = mutableListOf<String>()
        val gatedAdapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                if (!trocouNoVoo) {
                    trocouNoVoo = true
                    trocarPix("final@bancocerto.exemplo", "Carlos Lima")
                }
                return bindings.deliverIfCurrent(bindingEsperado, { true }) {
                    efetivamenteEntregues += body
                    SendResult.Sent
                }
            }
        }
        val gatedDispatcher = OutboxDispatcher(
            db = db,
            adapter = gatedAdapter,
            pauseGate = { false },
            retryUnavailable = true,
            now = { now },
        )

        assertEquals(SendResult.Sent, gatedDispatcher.dispatch("reply:unc-deliver"))
        assertEquals("o texto antigo nunca pode alcançar effect()", 1, efetivamenteEntregues.size)
        assertTrue("final@bancocerto.exemplo" in efetivamenteEntregues.single())
        assertTrue("\nCarlos Lima, R$ 40,00\n" in efetivamenteEntregues.single())
        assertFalse(pixNova in efetivamenteEntregues.single())
        assertFalse("Maria Souza" in efetivamenteEntregues.single())
        assertEquals("SENT", db.dao().outboxMessage("reply:unc-deliver")?.state)
    }

    @Test
    fun `chave com coringas de LIKE em UNCERTAIN e PENDING atualiza e cancela apenas correspondencia exata`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val chaveEspecial = "loja_100%@bistro.exemplo"
        trocarPix(chaveEspecial, "Titular Antigo")

        db.dao().enqueue(OutboxEntity("reply:unc-parecida", chat, "lojaX100abc@bistro.exemplo", "reply:unc-parecida", state = "UNCERTAIN", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:unc-exata", chat, "💸 *Chave Pix:* $chaveEspecial (Titular Antigo)", "reply:unc-exata", state = "UNCERTAIN", createdAt = now))

        trocarPix("nova_50%@banco.exemplo", "Titular Novo")

        assertEquals("UNCERTAIN" to "lojaX100abc@bistro.exemplo", db.dao().outboxMessage("reply:unc-parecida")?.let { it.state to it.body })
        assertEquals("UNCERTAIN" to "💸 *Chave Pix:* nova_50%@banco.exemplo (Titular Novo)", db.dao().outboxMessage("reply:unc-exata")?.let { it.state to it.body })

        // Apagar chave especial cancela apenas correspondência exata (inclusive em UNCERTAIN).
        db.dao().enqueue(OutboxEntity("reply:unc-parecida-2", chat, "novaX50abc@banco.exemplo", "reply:unc-parecida-2", state = "UNCERTAIN", createdAt = now))
        trocarChavePix("")

        assertEquals("UNCERTAIN", db.dao().outboxMessage("reply:unc-parecida-2")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:unc-exata")?.state)
    }

    @Test
    fun `envio combinado de menu com confirmacao nao duplica confirmacao quando Pix muda antes de deliverIfCurrent`() = runBlocking<Unit> {
        seedCasaDaPraca()
        trocarPix(pixAntiga, "João da Silva")
        confirmarPedidoPix()

        val menuBody = "👋 Olá, *Lucas*!\n\n*1*  🍽️ Fazer pedido"
        val confirmBody = listOf(
            "✅ *Recebemos seu pedido #1.*",
            "",
            "💳 *Chave Pix*",
            "",
            pixAntiga,
            "",
            "Para copiar só a chave, mande *chave*.",
            "João da Silva, R$ 40,00",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")
        db.dao().enqueue(OutboxEntity("reply:menu-comb-1", chat, menuBody, "reply:menu-comb-1", state = "PENDING", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:conf-comb-1", chat, confirmBody, "confirm:comb-1|o:ord-1", state = "PENDING", createdAt = now))

        val bindingEsperado = requireNotNull(bindings.get(chat))
        var trocou = false
        val entregues = mutableListOf<String>()
        val adapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                if (!trocou) {
                    trocou = true
                    // Antes da entrega efetiva, o menu no banco não pode estar contaminado com a chave do confirm:.
                    assertEquals(menuBody, db.dao().outboxMessage("reply:menu-comb-1")?.body)
                    trocarPix(pixNova, "Maria Souza")
                }
                return bindings.deliverIfCurrent(bindingEsperado, { true }) {
                    entregues += body
                    SendResult.Sent
                }
            }
        }
        val dispatcher = OutboxDispatcher(db, adapter, pauseGate = { false }, retryUnavailable = true, now = { now })

        assertEquals(SendResult.Sent, dispatcher.dispatch("reply:menu-comb-1", withConfirmations = listOf("reply:conf-comb-1")))
        assertEquals("só o envio atualizado pode sair", 1, entregues.size)
        val enviado = entregues.single()
        assertEquals("confirmação não pode sair duplicada: $enviado", 1, enviado.split("Recebemos seu pedido #1.").size - 1)
        assertEquals("chave nova deve aparecer uma única vez: $enviado", 1, enviado.split(pixNova).size - 1)
        assertTrue("\nMaria Souza, R$ 40,00\n" in enviado)
        assertTrue(menuBody in enviado)
        assertFalse(pixAntiga in enviado)
        assertFalse("João da Silva" in enviado)
        assertEquals("SENT", db.dao().outboxMessage("reply:menu-comb-1")?.state)
        assertEquals(enviado, db.dao().outboxMessage("reply:menu-comb-1")?.body)
        assertEquals("SENT", db.dao().outboxMessage("reply:conf-comb-1")?.state)
    }

    @Test
    fun `envio combinado de menu com confirmacao nao cancela menu nem mata confirmacao quando chave e apagada antes de deliverIfCurrent`() = runBlocking<Unit> {
        seedCasaDaPraca()
        trocarPix(pixAntiga, "João da Silva")
        confirmarPedidoPix()

        val menuBody = "👋 Olá, *Lucas*!\n\n*1*  🍽️ Fazer pedido"
        val confirmBody = listOf(
            "✅ *Recebemos seu pedido #1.*",
            "",
            "💳 *Chave Pix*",
            "",
            pixAntiga,
            "",
            "Para copiar só a chave, mande *chave*.",
            "João da Silva, R$ 40,00",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")
        db.dao().enqueue(OutboxEntity("reply:menu-comb-2", chat, menuBody, "reply:menu-comb-2", state = "PENDING", createdAt = now))
        db.dao().enqueue(OutboxEntity("reply:conf-comb-2", chat, confirmBody, "confirm:comb-2|o:ord-2", state = "PENDING", createdAt = now))

        val bindingEsperado = requireNotNull(bindings.get(chat))
        var apagou = false
        val entregues = mutableListOf<String>()
        val adapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                if (!apagou) {
                    apagou = true
                    assertEquals(menuBody, db.dao().outboxMessage("reply:menu-comb-2")?.body)
                    trocarChavePix("")
                    assertEquals("menu sem chave não pode ser cancelado por confirm: embutido", "UNCERTAIN", db.dao().outboxMessage("reply:menu-comb-2")?.state)
                    assertEquals("UNCERTAIN", db.dao().outboxMessage("reply:conf-comb-2")?.state)
                }
                return bindings.deliverIfCurrent(bindingEsperado, { true }) {
                    entregues += body
                    SendResult.Sent
                }
            }
        }
        val dispatcher = OutboxDispatcher(db, adapter, pauseGate = { false }, retryUnavailable = true, now = { now })

        assertEquals(SendResult.Sent, dispatcher.dispatch("reply:menu-comb-2", withConfirmations = listOf("reply:conf-comb-2")))
        assertEquals(1, entregues.size)
        assertEquals("SENT", db.dao().outboxMessage("reply:menu-comb-2")?.state)
        assertEquals("SENT", db.dao().outboxMessage("reply:conf-comb-2")?.state)
    }

    @Test
    fun `corrida apos effect retornar Sent preserva texto efetivamente enviado e eco nao pausa conversa`() = runBlocking<Unit> {
        seedCasaDaPraca()
        confirmarPedidoPix()
        val bindingEsperado = requireNotNull(bindings.get(chat))

        // 1) Com deliverIfCurrent: saveSettings troca chave logo após deliverIfCurrent retornar Sent.
        db.dao().enqueue(OutboxEntity("reply:race-deliver", chat, pixAntiga, "reply:race-deliver", state = "PENDING", createdAt = now))
        val adapterDeliver = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                val res = bindings.deliverIfCurrent(bindingEsperado, { true }) { SendResult.Sent }
                trocarPix(pixNova, "Maria Souza")
                return res
            }
        }
        assertEquals(SendResult.Sent, OutboxDispatcher(db, adapterDeliver, pauseGate = { false }, now = { now }).dispatch("reply:race-deliver"))
        assertEquals("SENT" to pixAntiga, db.dao().outboxMessage("reply:race-deliver")?.let { it.state to it.body })

        now += 1_000L
        assertNull(processor().process(batch(event(pixAntiga, id = "eco-race-1", time = now, own = true))))
        assertFalse("eco da chave efetivamente enviada não pode pausar", requireNotNull(db.dao().messagingBinding(chat)).paused)

        // 2) Sem deliverIfCurrent: saveSettings troca chave e depois apaga chave entre o envio real e finishOutbox.
        val chave3 = "terceira@banco.exemplo"
        db.dao().enqueue(OutboxEntity("reply:race-swap", chat, pixNova, "reply:race-swap", state = "PENDING", createdAt = now))
        val adapterSwap = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                trocarPix(chave3, "Carlos")
                return SendResult.Sent
            }
        }
        assertEquals(SendResult.Sent, OutboxDispatcher(db, adapterSwap, pauseGate = { false }, now = { now }).dispatch("reply:race-swap"))
        assertEquals("SENT" to pixNova, db.dao().outboxMessage("reply:race-swap")?.let { it.state to it.body })

        now += 1_000L
        assertNull(processor().process(batch(event(pixNova, id = "eco-race-2", time = now, own = true))))
        assertFalse("eco após troca pós-envio não pode pausar", requireNotNull(db.dao().messagingBinding(chat)).paused)

        db.dao().enqueue(OutboxEntity("reply:race-clear", chat, chave3, "reply:race-clear", state = "PENDING", createdAt = now))
        val adapterClear = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                trocarChavePix("")
                assertEquals("CANCELLED", db.dao().outboxMessage("reply:race-clear")?.state)
                return SendResult.Sent
            }
        }
        assertEquals(SendResult.Sent, OutboxDispatcher(db, adapterClear, pauseGate = { false }, now = { now }).dispatch("reply:race-clear"))
        assertEquals("CANCELLED" to chave3, db.dao().outboxMessage("reply:race-clear")?.let { it.state to it.body })

        now += 1_000L
        assertNull(processor().process(batch(event(chave3, id = "eco-race-3", time = now, own = true))))
        assertFalse("eco após apagamento pós-envio não pode pausar", requireNotNull(db.dao().messagingBinding(chat)).paused)

        // 3) Proteção em profundidade em isRobotEcho: crash após envio + cancelamento deixou reply: CANCELLED com attempts > 0.
        val chaveCrash = "quarta@banco.exemplo"
        db.dao().enqueue(OutboxEntity("reply:crash-eco", chat, chaveCrash, "reply:crash-eco", state = "CANCELLED", attempts = 1, createdAt = now))
        now += 1_000L
        assertNull(processor().process(batch(event(chaveCrash, id = "eco-race-4", time = now, own = true))))
        assertFalse("eco de reply cancelada após tentativa já iniciada não pode pausar", requireNotNull(db.dao().messagingBinding(chat)).paused)
    }

    @Test
    fun `markOutboxDelivered nao ressuscita body apagado pela LGPD entre deliverIfCurrent e OutboxDispatcher`() = runBlocking<Unit> {
        seedCasaDaPraca()
        confirmarPedidoPix()
        val bindingEsperado = requireNotNull(bindings.get(chat))

        // 1) Linha entregue em deliverIfCurrent e limpa por clearFinishedOutboxBodiesForClient antes do fim do OutboxDispatcher.
        val textoSensivel = "Olá, Lucas! Chave Pix: $pixAntiga"
        db.dao().enqueue(OutboxEntity("reply:lgpd-race", chat, textoSensivel, "reply:lgpd-race", state = "PENDING", createdAt = now))
        val adapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                val res = bindings.deliverIfCurrent(bindingEsperado, { true }) { SendResult.Sent }
                assertEquals("SENT", db.dao().outboxMessage("reply:lgpd-race")?.state)
                assertEquals(now, db.dao().outboxMessage("reply:lgpd-race")?.nextAttemptAt)
                // LGPD apaga o corpo da linha SENT antes de OutboxDispatcher chamar markOutboxDelivered.
                db.adegaCustomers().clearFinishedOutboxBodiesForClient("c-lucas")
                assertEquals("", db.dao().outboxMessage("reply:lgpd-race")?.body)
                return res
            }
        }
        assertEquals(SendResult.Sent, OutboxDispatcher(db, adapter, pauseGate = { false }, now = { now + 500L }).dispatch("reply:lgpd-race"))

        val finalRow = requireNotNull(db.dao().outboxMessage("reply:lgpd-race"))
        assertEquals("SENT", finalRow.state)
        assertEquals("markOutboxDelivered não pode ressuscitar corpo apagado pela LGPD", "", finalRow.body)
        assertEquals(now + 500L, finalRow.nextAttemptAt)

        // 2) Linha CANCELLED já limpa pela LGPD (body = "") também nunca tem o corpo ressuscitado.
        db.dao().enqueue(OutboxEntity("reply:lgpd-canc", chat, "", "reply:lgpd-canc", state = "CANCELLED", attempts = 1, createdAt = now))
        assertEquals(1, db.dao().markOutboxDelivered("reply:lgpd-canc", textoSensivel, now + 1_000L))
        assertEquals("CANCELLED" to "", db.dao().outboxMessage("reply:lgpd-canc")?.let { it.state to it.body })
    }
}
