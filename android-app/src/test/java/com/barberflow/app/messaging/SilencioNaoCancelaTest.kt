package com.barberflow.app.messaging

import com.barberflow.app.adega.conversation.OrderConversationCoordinator
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RestauranteWhatsAppHarness
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.roomOrderTurnRunner
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.ui.MotivoDaRecusa
import com.barberflow.app.adega.ui.cancelarPedido
import com.barberflow.app.adega.ui.pedidosNowEpochMs
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.data.OutboxEntity
import java.time.Instant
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
 * Provas da regra P77: turno em que o robô decide calar de verdade nunca cancela a resposta
 * que estava na fila, sem abrir brecha nos caminhos de segurança, cancelamento, espera ou adega antiga.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SilencioNaoCancelaTest : RestauranteWhatsAppHarness() {

    override val dbName: String = "silencio-nao-cancela.db"

    private suspend fun binding() = requireNotNull(db.dao().messagingBinding(chat))

    private suspend fun outbox(id: String) = db.dao().outboxMessage(id)

    private suspend fun sessionState() = requireNotNull(RoomOrderSessionStore(db).load(chat)).state

    private fun sentBodies(conversationId: String = chat): List<String> =
        fake.sent.filter { it.first == conversationId }.map { it.second }

    private fun deletedEvent(id: String, time: Long): OperationalEvent = OperationalEvent(
        eventKey = id,
        body = "🚫 Mensagem apagada",
        timestamp = time,
        own = false,
        media = true,
        mediaKind = MediaKind.DELETED,
        mediaFromBodyOnly = true,
    )

    private fun stickerEvent(id: String, time: Long = now): OperationalEvent = event(
        body = "🖼️ Figurinha",
        id = id,
        time = time,
        mediaKind = MediaKind.STICKER,
    )

    /** Confirma um pedido novo no Pix para a conversa e limpa o histórico de envios e avisos (passo COMPLETE). */
    private suspend fun confirmarPedidoNoPix(
        conversationId: String = chat,
        label: String = "Lucas",
    ): String {
        seedCasaDaPraca()
        reachSummary(conversationId = conversationId, label = label)
        assertEquals(SendResult.Sent, say("1", conversationId = conversationId, label = label))
        val pedido = allOrders().maxBy { it.order.orderNumber }.order
        assertEquals(PaymentMethod.PIX, pedido.paymentMethod)
        assertEquals(OrderStep.COMPLETE, requireNotNull(RoomOrderSessionStore(db).load(conversationId)).state.step)
        fake.sent.clear()
        avisos.clear()
        now += 3_000L
        return pedido.id
    }

    /** Deixa "manda a chave" na fila (PENDING) com o pedido em COMPLETE. */
    private suspend fun deixarChaveNaFila(
        id: String,
        conversationId: String = chat,
        label: String = "Lucas",
    ): OperationalEvent {
        var valid = true
        val defer = ReplyPacing { valid = false }
        val ev = event("manda a chave", id = id, time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(ev, conversationId = conversationId, label = label))
        val linha = requireNotNull(outbox("reply:$id"))
        assertEquals("PENDING", linha.state)
        assertEquals("pix@bistrodapraca.exemplo", linha.body)
        assertTrue(linha.deduplicationKey.startsWith("reply:"))
        assertTrue(sentBodies(conversationId).isEmpty())
        return ev
    }

    /** Simula o cancelamento pela casa e devolve o recado pronto enviado por ela no WhatsApp. */
    private suspend fun casaRecusa(
        conversationId: String = chat,
        motivo: MotivoDaRecusa = MotivoDaRecusa.ACABOU,
    ): OperationalEvent {
        now += 3_000L
        val relogio = pedidosNowEpochMs
        pedidosNowEpochMs = { now }
        try {
            cancelarPedido(context, db, allOrders().maxBy { it.order.orderNumber }.order.id, motivo, semMotivo = null)
        } finally {
            pedidosNowEpochMs = relogio
        }
        return event(
            db.dao().outboxMessages().last { it.state == ManualNotifyEcho.STATE && it.conversationId == conversationId }.body,
            time = now,
            own = true,
        )
    }

    // -------------------------------------------------------------------------
    // 1. Silêncio nunca cancela a resposta pendente
    // -------------------------------------------------------------------------

    @Test
    fun `manda a chave e obrigado em lotes separados apos confirmar manda a chave uma vez`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        deixarChaveNaFila("sep-e1")

        // Lote separado só com "obrigado": o silêncio devolve a chave à fila e ela sai uma única vez.
        now += 2_000L
        val e2 = event("obrigado", id = "sep-e2", time = now)
        assertEquals(SendResult.Sent, processor().process(batch(e2)))
        assertEquals("SENT", outbox("reply:sep-e1")?.state)
        assertNull(outbox("reply:sep-e2"))
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
        assertEquals(1, allOrders().size)
    }

    @Test
    fun `manda a chave e obrigado no mesmo lote apos confirmar manda a chave uma vez`() = runBlocking<Unit> {
        confirmarPedidoNoPix()

        val e1 = event("manda a chave", id = "mesmo-e1", time = now)
        now += 2_000L
        val e2 = event("obrigado", id = "mesmo-e2", time = now)
        assertEquals(SendResult.Sent, processor().process(batch(e1, e2)))
        assertEquals("SENT", outbox("reply:mesmo-e1")?.state)
        assertNull(outbox("reply:mesmo-e2"))
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
        assertEquals(1, allOrders().size)
    }

    @Test
    fun `silencio devolve linha pendente com mesmas tentativas e proxima hora`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        deixarChaveNaFila("tent-e1")

        // Simula uma tentativa falhada anterior com espera marcada para daqui a 5 segundos.
        val proximaTentativa = now + 5_000L
        assertEquals(1, db.dao().claimOutbox("reply:tent-e1", now))
        assertEquals(1, db.dao().retryOutbox("reply:tent-e1", proximaTentativa))
        val antes = requireNotNull(outbox("reply:tent-e1"))
        assertEquals("PENDING", antes.state)
        assertEquals(1, antes.attempts)
        assertEquals(proximaTentativa, antes.nextAttemptAt)

        // Um turno mudo no coordenador devolve a linha intacta: mesmo estado, tentativas e hora.
        now += 2_000L
        val coordinator = OrderConversationCoordinator(db, roomOrderTurnRunner(db)) { false }
        val resultado = coordinator.process(
            InboundTurn(
                eventId = "tent-e2",
                conversationId = chat,
                clientId = "c-lucas",
                body = "obrigado",
                mediaKind = MediaKind.TEXT,
                now = now,
            ),
            preservePendingPrompt = true,
        )
        assertFalse(resultado.duplicate)
        assertNull(resultado.reply)
        assertEquals("reply:tent-e1", resultado.outboxId)

        val depois = requireNotNull(outbox("reply:tent-e1"))
        assertEquals("PENDING", depois.state)
        assertEquals(1, depois.attempts)
        assertEquals(proximaTentativa, depois.nextAttemptAt)
        assertNull(outbox("reply:tent-e2"))
    }

    @Test
    fun `outros motivos de calar em complete preservam a resposta na fila`() = runBlocking<Unit> {
        // Voto ("feliz natal"), sim repetido ("sim"), figurinha e elogio com pedido na rua calam de verdade.
        val orderId = confirmarPedidoNoPix()

        // 1) Voto
        deixarChaveNaFila("voto-e1")
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("feliz natal", id = "voto-e2", time = now))))
        assertEquals("SENT", outbox("reply:voto-e1")?.state)
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
        fake.sent.clear()

        // 2) Sim repetido logo após a confirmação (dentro de 1 minuto)
        now += 2_000L
        deixarChaveNaFila("sim-e1")
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("sim", id = "sim-e2", time = now))))
        assertEquals("SENT", outbox("reply:sim-e1")?.state)
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
        fake.sent.clear()

        // 3) Figurinha
        now += 2_000L
        deixarChaveNaFila("fig-e1")
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(stickerEvent("fig-e2", time = now))))
        assertEquals("SENT", outbox("reply:fig-e1")?.state)
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
        fake.sent.clear()

        // 4) Elogio com o entregador já na rua (OUT_FOR_DELIVERY)
        val store = OrderStore(db)
        assertTrue(store.moveStatus(orderId, OrderStatus.ACCEPTED, now) is StatusChangeResult.Moved)
        assertTrue(store.moveStatus(orderId, OrderStatus.OUT_FOR_DELIVERY, now) is StatusChangeResult.Moved)
        now += 2_000L
        deixarChaveNaFila("elogio-e1")
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("tava uma delícia", id = "elogio-e2", time = now))))
        assertEquals("SENT", outbox("reply:elogio-e1")?.state)
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
    }

    // -------------------------------------------------------------------------
    // 2. "quanto demora?" + "valeu" (e "quanto deu?" + "valeu" em COMPLETE)
    // -------------------------------------------------------------------------

    @Test
    fun `quanto demora e valeu em lotes separados e no mesmo lote manda a resposta da demora`() = runBlocking<Unit> {
        confirmarPedidoNoPix()

        // Lotes separados: "quanto demora?" fica na fila e "valeu" deixa a resposta sair.
        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("quanto demora?", id = "dem-sep-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        val linha1 = requireNotNull(outbox("reply:dem-sep-e1"))
        assertEquals("PENDING", linha1.state)
        assertTrue("deve trazer a situação do pedido: ${linha1.body}", "Pedido #1" in linha1.body)
        assertTrue("deve trazer a previsão: ${linha1.body}", "Previsão:" in linha1.body)

        now += 2_000L
        val e2 = event("valeu", id = "dem-sep-e2", time = now)
        assertEquals(SendResult.Sent, processor().process(batch(e2)))
        assertEquals("SENT", outbox("reply:dem-sep-e1")?.state)
        assertNull(outbox("reply:dem-sep-e2"))
        assertEquals(listOf(linha1.body), sentBodies())
        fake.sent.clear()

        // Mesmo lote: "quanto demora?" + "valeu" juntos.
        now += 3_000L
        val m1 = event("quanto demora?", id = "dem-mesmo-e1", time = now)
        now += 2_000L
        val m2 = event("valeu", id = "dem-mesmo-e2", time = now)
        assertEquals(SendResult.Sent, processor().process(batch(m1, m2)))
        assertEquals("SENT", outbox("reply:dem-mesmo-e1")?.state)
        assertNull(outbox("reply:dem-mesmo-e2"))
        assertEquals(1, sentBodies().size)
        assertTrue(sentBodies().single(), "Pedido #1" in sentBodies().single() && "Previsão:" in sentBodies().single())
    }

    @Test
    fun `quanto deu com valeu em complete e quanto demora com figurinha saem sem cancelamento`() = runBlocking<Unit> {
        confirmarPedidoNoPix()

        // Em COMPLETE, "quanto deu?" permanece em COMPLETE; "valeu" passa por cancelSupersededOutbox e cala.
        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("quanto deu?", id = "val-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        assertEquals(OrderStep.COMPLETE, sessionState().step)
        val linha1 = requireNotNull(outbox("reply:val-e1"))
        assertEquals("PENDING", linha1.state)
        assertTrue("deve trazer o total: ${linha1.body}", "R$ 40,00" in linha1.body)

        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("valeu", id = "val-e2", time = now))))
        assertEquals("SENT", outbox("reply:val-e1")?.state)
        assertNull(outbox("reply:val-e2"))
        assertEquals(listOf(linha1.body), sentBodies())
        fake.sent.clear()

        // Em MAIN_MENU com pedido aberto, figurinha após "quanto demora?" também passa por cancelSupersededOutbox e cala.
        now += 3_000L
        valid = true
        val d1 = event("quanto demora?", id = "fig-dem-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(d1))
        assertEquals(OrderStep.MAIN_MENU, sessionState().step)
        val linhaDemora = requireNotNull(outbox("reply:fig-dem-e1"))
        assertEquals("PENDING", linhaDemora.state)

        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(stickerEvent("fig-dem-e2", time = now))))
        assertEquals("SENT", outbox("reply:fig-dem-e1")?.state)
        assertNull(outbox("reply:fig-dem-e2"))
        assertEquals(listOf(linhaDemora.body), sentBodies())
    }

    // -------------------------------------------------------------------------
    // 3. Mesmo cenário com o terceiro balão apagado
    // -------------------------------------------------------------------------

    @Test
    fun `quanto demora com valeu e terceiro balao apagado manda a resposta da demora`() = runBlocking<Unit> {
        confirmarPedidoNoPix()

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("quanto demora?", id = "dem-ap-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        val linha1 = requireNotNull(outbox("reply:dem-ap-e1"))
        assertEquals("PENDING", linha1.state)
        assertTrue("Pedido #1" in linha1.body && "Previsão:" in linha1.body)

        now += 2_000L
        valid = true
        val e2 = event("valeu", id = "dem-ap-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertEquals("PENDING", outbox("reply:dem-ap-e1")?.state)
        assertNull(outbox("reply:dem-ap-e2"))

        now += 2_000L
        valid = true
        val e3 = event("beleza", id = "dem-ap-e3", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2, e3))
        assertEquals("PENDING", outbox("reply:dem-ap-e1")?.state)
        assertNull(outbox("reply:dem-ap-e3"))
        assertTrue(sentBodies().isEmpty())

        // O cliente apaga o terceiro balão: a resposta da demora sai uma única vez.
        now += 1_000L
        val e3Deleted = deletedEvent("dem-ap-e3-del", e3.timestamp)
        assertEquals(SendResult.Sent, processor().process(batch(e1, e2, e3Deleted)))
        assertEquals("SENT", outbox("reply:dem-ap-e1")?.state)
        assertEquals(listOf(linha1.body), sentBodies())
    }

    @Test
    fun `manda a chave com obrigado e terceiro balao apagado manda a chave uma vez`() = runBlocking<Unit> {
        confirmarPedidoNoPix()

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = deixarChaveNaFila("ch-ap-e1")

        now += 2_000L
        valid = true
        val e2 = event("obrigado", id = "ch-ap-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertEquals("PENDING", outbox("reply:ch-ap-e1")?.state)
        assertNull(outbox("reply:ch-ap-e2"))

        now += 2_000L
        valid = true
        val e3 = event("valeu", id = "ch-ap-e3", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2, e3))
        assertEquals("PENDING", outbox("reply:ch-ap-e1")?.state)
        assertNull(outbox("reply:ch-ap-e3"))
        assertTrue(sentBodies().isEmpty())

        // Terceiro balão apagado: a chave Pix sai uma única vez.
        now += 1_000L
        val e3Deleted = deletedEvent("ch-ap-e3-del", e3.timestamp)
        assertEquals(SendResult.Sent, processor().process(batch(e1, e2, e3Deleted)))
        assertEquals("SENT", outbox("reply:ch-ap-e1")?.state)
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
    }

    // -------------------------------------------------------------------------
    // 4. O que NÃO pode mudar (um teste por item)
    // -------------------------------------------------------------------------

    @Test
    fun `pedido cancelado pela casa nao deixa chave pix pendente voltar com obrigado`() = runBlocking<Unit> {
        val orderId = confirmarPedidoNoPix()
        val e1 = deixarChaveNaFila("canc-casa-e1")

        // A casa cancela o pedido enquanto a chave ainda esperava na fila.
        now += 1_000L
        assertTrue(OrderStore(db).moveStatus(orderId, OrderStatus.CANCELLED, now, "Acabou um item") is StatusChangeResult.Moved)

        // Mesmo quando "obrigado" cala, a chave do pedido cancelado nunca pode voltar.
        now += 2_000L
        val e2 = event("obrigado", id = "canc-casa-e2", time = now)
        assertNull(processor().process(batch(e1, e2)))
        assertEquals("CANCELLED", outbox("reply:canc-casa-e1")?.state)
        assertTrue(sentBodies().isEmpty())

        // Mesmo apagando o "obrigado", a chave cancelada continua fora da fila.
        now += 1_000L
        val e2Deleted = deletedEvent("canc-casa-e2-del", e2.timestamp)
        assertNull(processor().process(batch(e1, e2Deleted)))
        assertEquals("CANCELLED", outbox("reply:canc-casa-e1")?.state)
        assertTrue(sentBodies().isEmpty())
    }

    @Test
    fun `quero cancelar nao deixa resposta velha voltar e chama a casa`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        deixarChaveNaFila("qcanc-e1")

        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("quero cancelar", id = "qcanc-e2", time = now))))
        assertEquals("CANCELLED", outbox("reply:qcanc-e1")?.state)
        assertTrue(isWaitingForStoreNow(db, chat))
        assertTrue(sentBodies().isNotEmpty())
        assertTrue("chave velha não pode sair", sentBodies().none { "pix@bistrodapraca.exemplo" in it })
    }

    @Test
    fun `falar com a casa nao deixa resposta velha voltar e chama a casa`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        deixarChaveNaFila("casa-e1")

        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("falar com a casa", id = "casa-e2", time = now))))
        assertEquals("CANCELLED", outbox("reply:casa-e1")?.state)
        assertTrue(isWaitingForStoreNow(db, chat))
        assertTrue(sentBodies().isNotEmpty())
        assertTrue(sentBodies().none { "pix@bistrodapraca.exemplo" in it })
    }

    @Test
    fun `alergia nao deixa resposta velha voltar e chama a casa`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        deixarChaveNaFila("aler-e1")

        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("tenho alergia a camarão", id = "aler-e2", time = now))))
        assertEquals("CANCELLED", outbox("reply:aler-e1")?.state)
        assertTrue(isWaitingForStoreNow(db, chat))
        assertTrue(sentBodies().isNotEmpty())
        assertTrue(sentBodies().none { "pix@bistrodapraca.exemplo" in it })
    }

    @Test
    fun `passou mal nao deixa resposta velha voltar e chama a casa`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        deixarChaveNaFila("mal-e1")

        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("passei mal com a comida de vocês", id = "mal-e2", time = now))))
        assertEquals("CANCELLED", outbox("reply:mal-e1")?.state)
        assertTrue(isWaitingForStoreNow(db, chat))
        assertTrue(sentBodies().any { "192" in it })
        assertTrue(sentBodies().none { "pix@bistrodapraca.exemplo" in it })
    }

    @Test
    fun `ja paguei nao deixa chave pendente voltar e avisa a casa do pix`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        deixarChaveNaFila("pag-e1")

        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("já paguei", id = "pag-e2", time = now))))
        assertEquals("CANCELLED", outbox("reply:pag-e1")?.state)
        assertTrue(sentBodies().isNotEmpty())
        assertTrue(sentBodies().none { "pix@bistrodapraca.exemplo" in it })
        assertTrue(
            "a casa precisa ser avisada para conferir o Pix",
            avisos.any { it is OwnerNotice.PrecisaOlhar && it.motivo == AttentionReason.PIX_RECEIPT },
        )
    }

    @Test
    fun `pix a devolver depois do aviso de cancelamento continua avisando a casa`() = runBlocking<Unit> {
        // Resposta curta ao recado de cancelamento do Pix ("ok, obrigado" / "ok, aguardo") segue chamando a casa
        // e nunca devolve uma chave velha que estava na fila antes da recusa.
        seedClient(otherChat, "c-maria", "Maria")
        val casos = listOf(
            Triple("ok, obrigado", chat, "Lucas"),
            Triple("ok, aguardo", otherChat, "Maria"),
        )
        for ((resposta, conversa, nome) in casos) {
            confirmarPedidoNoPix(conversationId = conversa, label = nome)
            val chaveId = "dev-${resposta.filter { it.isLetter() }}-chave"
            deixarChaveNaFila(chaveId, conversationId = conversa, label = nome)

            val recado = casaRecusa(conversationId = conversa)
            processor().process(batch(recado, conversationId = conversa, label = nome))
            avisos.clear()

            now += 2_000L
            assertEquals(resposta, SendResult.Sent, processor().process(batch(event(resposta), conversationId = conversa, label = nome)))
            assertEquals(resposta, "CANCELLED", outbox("reply:$chaveId")?.state)
            assertTrue(resposta, isWaitingForStoreNow(db, conversa))
            assertTrue(resposta, avisos.any { it is OwnerNotice.StoreRequested && it.conversationId == conversa })
            assertTrue(resposta, sentBodies(conversa).none { "pix@bistrodapraca.exemplo" in it })
        }
    }

    @Test
    fun `chave pix sai no maximo uma vez mesmo com varias cortesias e reenvio de lote`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        val e1 = deixarChaveNaFila("uma-e1")

        now += 2_000L
        val e2 = event("obrigado", id = "uma-e2", time = now)
        assertEquals(SendResult.Sent, processor().process(batch(e1, e2)))
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())

        // Reenvio do mesmo lote e mais cortesias/figurinhas depois de SENT: nunca sai uma segunda chave.
        now += 2_000L
        assertNull(processor().process(batch(e1, e2)))
        now += 2_000L
        assertNull(processor().process(batch(event("valeu", id = "uma-e3", time = now))))
        now += 2_000L
        assertNull(processor().process(batch(stickerEvent("uma-e4", time = now))))
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
    }

    @Test
    fun `total que ja mudou nao volta depois de silencio`() = runBlocking<Unit> {
        seedCasaDaPraca(precoFeijoadaCents = 3_500L, taxaCentroCents = 500L)
        reachCart()
        for (passo in listOf("1", "1", "Rua das Flores, 120, portão azul", "1")) {
            assertEquals(SendResult.Sent, say(passo))
        }
        fake.sent.clear()
        now += 3_000L

        // Escolhe Pix e segura o resumo antigo (R$ 40,00) na fila.
        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("1", id = "tot-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        val resumoAntigo = requireNotNull(outbox("reply:tot-e1"))
        assertEquals("PENDING", resumoAntigo.state)
        assertTrue("resumo antigo deve ter R$ 40,00: ${resumoAntigo.body}", "R$ 40,00" in resumoAntigo.body)
        assertEquals(Parte.RESUMO, pedido().parte)

        // A casa muda o preço da Feijoada para R$ 45,00 (novo total com entrega: R$ 50,00).
        seedCasaDaPraca(precoFeijoadaCents = 4_500L, taxaCentroCents = 500L)
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(stickerEvent("tot-e2", time = now))))
        assertEquals("CANCELLED", outbox("reply:tot-e1")?.state)

        // O resumo repetido ainda é o que ele viu. O primeiro "1" não grava: avisa a mudança e mostra o total novo.
        assertEquals(SendResult.Sent, say("1"))
        assertTrue("nada gravado com o preço velho", allOrders().isEmpty())
        assertTrue("avisa a mudança: ${sentBodies().last()}", "mudou de R$ 35,00 para R$ 45,00" in sentBodies().last() && "R$ 50,00" in sentBodies().last())

        // Confirma o pedido de R$ 50,00, pergunta "quanto deu?" e manda "obrigado": só R$ 50,00 sai.
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(5_000L, allOrders().single().order.totalCents)
        fake.sent.clear()
        now += 3_000L

        valid = true
        val e3 = event("quanto deu?", id = "tot-e3", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e3))
        assertEquals("PENDING", outbox("reply:tot-e3")?.state)
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("obrigado", id = "tot-e4", time = now))))
        assertEquals("CANCELLED", outbox("reply:tot-e1")?.state)
        assertEquals("SENT", outbox("reply:tot-e3")?.state)
        assertEquals(1, sentBodies().size)
        assertTrue("deve mostrar o total atual R$ 50,00", "R$ 50,00" in sentBodies().single())
        assertFalse("total antigo nunca volta", "R$ 40,00" in sentBodies().single())
    }

    @Test
    fun `resposta ja enviada incerta ou cancelada antes deste turno nunca volta`() = runBlocking<Unit> {
        confirmarPedidoNoPix()

        // Cria três linhas anteriores na fila da conversa: já enviada, incerta e cancelada antes deste turno.
        val dao = db.dao()
        dao.enqueue(OutboxEntity("reply:antiga-sent", chat, "já enviada", "reply:antiga-sent", state = "SENT", attempts = 1, nextAttemptAt = now - 10_000L, createdAt = now - 10_000L))
        dao.enqueue(OutboxEntity("reply:antiga-uncertain", chat, "envio incerto", "reply:antiga-uncertain", state = "UNCERTAIN", attempts = 1, nextAttemptAt = 0L, createdAt = now - 9_000L))
        dao.enqueue(OutboxEntity("reply:antiga-cancelled", chat, "cancelada antes", "reply:antiga-cancelled", state = "CANCELLED", attempts = 0, nextAttemptAt = 0L, createdAt = now - 8_000L))

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = deixarChaveNaFila("est-e1")

        // "obrigado" devolve apenas a linha que este turno cancelou; as anteriores ficam intactas.
        now += 2_000L
        valid = true
        val e2 = event("obrigado", id = "est-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertEquals("PENDING", outbox("reply:est-e1")?.state)
        assertEquals("SENT", outbox("reply:antiga-sent")?.state)
        assertEquals("UNCERTAIN", outbox("reply:antiga-uncertain")?.state)
        assertEquals("CANCELLED", outbox("reply:antiga-cancelled")?.state)
    }

    @Test
    fun `espera pela casa em handoff nao muda com silencio`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        assertEquals(SendResult.Sent, say("falar com a casa"))
        assertTrue(isWaitingForStoreNow(db, chat))
        assertEquals(OrderStep.HANDOFF, sessionState().step)
        fake.sent.clear()
        now += 3_000L

        // Qualquer linha pendente solta que não seja aviso de espera continua sendo cancelada em HANDOFF.
        db.dao().enqueue(
            OutboxEntity(
                id = "reply:solta-handoff",
                conversationId = chat,
                body = "resposta solta",
                deduplicationKey = "reply:solta-handoff",
                state = "PENDING",
                createdAt = now,
            ),
        )
        now += 2_000L
        assertNull(processor().process(batch(event("obrigado", id = "hof-e2", time = now))))
        assertEquals("CANCELLED", outbox("reply:solta-handoff")?.state)
        assertTrue(isWaitingForStoreNow(db, chat))
        assertTrue(sentBodies().isEmpty())
    }

    @Test
    fun `pausa do dono nao muda e nao devolve resposta pendente`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        deixarChaveNaFila("pausa-e1")

        // A dona responde manualmente na conversa: pausa o robô e cancela a fila pendente.
        now += 2_000L
        assertNull(processor().process(batch(event("já te envio aqui", id = "pausa-dona", time = now, own = true))))
        assertTrue(binding().paused)
        assertEquals("CANCELLED", outbox("reply:pausa-e1")?.state)

        // Depois da pausa do dono, "obrigado" não devolve nada nem responde.
        now += 2_000L
        assertNull(processor().process(batch(event("obrigado", id = "pausa-e2", time = now))))
        assertTrue(binding().paused)
        assertEquals("CANCELLED", outbox("reply:pausa-e1")?.state)
        assertTrue(sentBodies().isEmpty())
    }

    @Test
    fun `limite por hora nao muda e nao devolve resposta pendente`() = runBlocking<Unit> {
        confirmarPedidoNoPix()
        deixarChaveNaFila("lim-e1")

        val settings = MessagingSettings(context, now = { now }).apply {
            clearLocalData()
            paused = false
        }
        try {
            repeat(MessagingSettings.MAX_HOURLY_REPLIES) { i ->
                assertTrue(settings.claimOperationalReply("wa:outra-conversa-${i / 10}", now))
            }
            now += 2_000L
            val comLimite = OperationalMessageProcessor(
                db = db,
                adapter = fake,
                enabled = { !settings.paused },
                now = { now },
                settings = settings,
                onOwnerNotice = { avisos += it },
            )
            val resultado = comLimite.process(batch(event("obrigado", id = "lim-e2", time = now)))
            assertNull("com o limite cheio nada sai: $resultado", resultado)
            assertTrue(settings.paused)
            assertEquals("CANCELLED", outbox("reply:lim-e1")?.state)
            assertTrue(sentBodies().isEmpty())
        } finally {
            settings.clearLocalData()
        }
    }

    @Test
    fun `confirmacoes confirm seguem o caminho delas intactas`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        fake.sent.clear()
        now += 3_000L

        // Confirma o pedido deixando a mensagem confirm: ainda PENDING na fila.
        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("1", id = "conf-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        val confirmacao = requireNotNull(outbox("reply:conf-e1"))
        assertEquals("PENDING", confirmacao.state)
        assertTrue("deve usar chave confirm:: ${confirmacao.deduplicationKey}", confirmacao.deduplicationKey.startsWith("confirm:"))
        assertEquals(1, allOrders().size)

        // "obrigado" em seguida: a confirmação confirm: segue seu caminho próprio e sai normalmente.
        now += 2_000L
        val e2 = event("obrigado", id = "conf-e2", time = now)
        assertEquals(SendResult.Sent, processor().process(batch(e1, e2)))
        assertEquals("SENT", outbox("reply:conf-e1")?.state)
        assertNull(outbox("reply:conf-e2"))
        assertEquals(1, sentBodies().size)
        assertTrue("deve ser a confirmação do pedido #1", "Recebemos seu pedido #1" in sentBodies().single())
        assertEquals(1, allOrders().size)
    }

    @Test
    fun `adega antiga com restaurante false fica identica`() = runBlocking<Unit> {
        seedAdegaCatalog(db)
        RoomStoreRepository(db).saveSettings(SampleCatalog.adegaDoZe().settings.copy(isOpen = false, useSchedule = false))

        fun adegaProcessor(
            pacing: ReplyPacing = ReplyPacing.None,
            snapshotCurrent: suspend () -> Boolean = { true },
        ) = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { true },
            now = { now },
            replyPacing = pacing,
            snapshotCurrent = snapshotCurrent,
            conversationEngine = adegaRoomEngine(),
            onOwnerNotice = { avisos += it },
        )

        // 1) Aviso de loja fechada sai e abre a janela de silêncio da adega antiga.
        now += 3_000L
        assertEquals(SendResult.Sent, adegaProcessor().process(batch(event("oi", id = "adg-e1", time = now))))
        assertEquals("SENT", outbox("reply:adg-e1")?.state)
        fake.sent.clear()

        // 2) "status" funciona com loja fechada e deixa uma resposta PENDING na fila.
        now += 3_000L
        var valid = true
        val defer = ReplyPacing { valid = false }
        adegaProcessor(pacing = defer, snapshotCurrent = { valid }).process(batch(event("status", id = "adg-e2", time = now)))
        assertEquals("PENDING", outbox("reply:adg-e2")?.state)
        assertTrue(sentBodies().isEmpty())

        // 3) "menu" (comando global) chega na máquina da adega, que cala na janela de loja fechada:
        //    em restaurante = false, nada muda — a linha anterior continua CANCELLED.
        now += 2_000L
        assertNull(adegaProcessor().process(batch(event("menu", id = "adg-e3", time = now))))
        assertEquals("CANCELLED", outbox("reply:adg-e2")?.state)
        assertNull(outbox("reply:adg-e3"))
        assertTrue(sentBodies().isEmpty())
    }

    @Test
    fun `ponteiros da sessao avisoOutboxId e screenOutboxId continuam apontando para a linha devolvida`() = runBlocking<Unit> {
        confirmarPedidoNoPix()

        // 1) avisoOutboxId: "quanto demora?" vai para MAIN_MENU com avisoOutboxId apontando para reply:ptr-e1.
        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("quanto demora?", id = "ptr-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        assertEquals("PENDING", outbox("reply:ptr-e1")?.state)
        val antesAviso = sessionState()
        assertEquals("reply:ptr-e1", antesAviso.avisoOutboxId)
        assertNotNull(antesAviso.avisoNaFila)

        // Figurinha passa por cancelSupersededOutbox e cala: devolve a linha e preserva avisoOutboxId/avisoNaFila.
        now += 2_000L
        valid = true
        val e2 = stickerEvent("ptr-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertEquals("PENDING", outbox("reply:ptr-e1")?.state)
        val depoisAviso = sessionState()
        assertEquals("reply:ptr-e1", depoisAviso.avisoOutboxId)
        assertEquals(antesAviso.avisoNaFila, depoisAviso.avisoNaFila)

        // Despacha reply:ptr-e1 antes da segunda prova.
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(e1, e2)))
        assertEquals("SENT", outbox("reply:ptr-e1")?.state)
        fake.sent.clear()

        // 2) screenOutboxId: "apagar" -> "2" refaz o menu com screenOutboxId e avisoOutboxId apontando para reply:ptr-e3.
        assertEquals(SendResult.Sent, say("apagar"))
        assertEquals(OrderStep.LGPD_CONFIRM, sessionState().step)
        fake.sent.clear()
        now += 3_000L

        valid = true
        val e3 = event("2", id = "ptr-e3", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e3))
        assertEquals("PENDING", outbox("reply:ptr-e3")?.state)
        val antesTela = sessionState()
        assertEquals(OrderStep.MAIN_MENU, antesTela.step)
        assertEquals("reply:ptr-e3", antesTela.screenOutboxId)
        assertEquals("reply:ptr-e3", antesTela.avisoOutboxId)

        // Figurinha cala em MAIN_MENU com pedido aberto: devolve reply:ptr-e3 e preserva screenOutboxId e avisoOutboxId.
        now += 2_000L
        valid = true
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(stickerEvent("ptr-e4", time = now)))
        assertEquals("PENDING", outbox("reply:ptr-e3")?.state)
        val depoisTela = sessionState()
        assertEquals("reply:ptr-e3", depoisTela.screenOutboxId)
        assertEquals("reply:ptr-e3", depoisTela.avisoOutboxId)
    }

    @Test
    fun `ponteiro closedNoticeOutboxId continua apontando para a linha devolvida e nao volta se a casa reabrir`() = runBlocking<Unit> {
        val orderId = confirmarPedidoNoPix()
        val store = OrderStore(db)
        for (status in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            assertTrue(store.moveStatus(orderId, status, now) is StatusChangeResult.Moved)
        }

        // Fecha a casa e deixa o aviso de fechada PENDING em START com closedNoticeOutboxId apontando para ele.
        val casa = RoomCasaRepository(db)
        casa.fechar(soHoje = false, agora = Instant.ofEpochMilli(now))
        now += 3_000L

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("oi", id = "fech-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        assertEquals("PENDING", outbox("reply:fech-e1")?.state)
        assertEquals(OrderStep.START, sessionState().step)
        assertEquals("reply:fech-e1", sessionState().closedNoticeOutboxId)

        // Figurinha após entrega recente cala com a casa ainda fechada: devolve o aviso e preserva closedNoticeOutboxId.
        now += 2_000L
        valid = true
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(stickerEvent("fech-e2", time = now)))
        assertEquals("PENDING", outbox("reply:fech-e1")?.state)
        assertEquals("reply:fech-e1", sessionState().closedNoticeOutboxId)

        // Se a casa reabrir antes de sair o aviso velho, o silêncio seguinte não pode devolver o aviso de fechada.
        casa.abrir()
        now += 2_000L
        assertNull(processor().process(batch(stickerEvent("fech-e3", time = now))))
        assertEquals("CANCELLED", outbox("reply:fech-e1")?.state)
        assertNull(sessionState().closedNoticeOutboxId)
        assertTrue(sentBodies().isEmpty())
    }
}
