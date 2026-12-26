package com.barberflow.app.messaging

import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RestauranteWhatsAppHarness
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Tela
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Provas na conversa real do restaurante (P75b) para o reenvio quando o balão mais novo é apagado
 * (`survivorRetry` em `OperationalMessageProcessor`): banco Room, processador e motor de produção
 * herdados de [RestauranteWhatsAppHarness], com dados inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MensagemApagadaRestauranteTest : RestauranteWhatsAppHarness() {

    override val dbName: String = "mensagem-apagada-restaurante.db"

    private suspend fun binding() = requireNotNull(db.dao().messagingBinding(chat))

    private suspend fun outbox(id: String) = db.dao().outboxMessage(id)

    private suspend fun stepAtual(): OrderStep? = RoomOrderSessionStore(db).load(chat)?.state?.step

    private fun sentBodies(): List<String> = fake.sent.filter { it.first == chat }.map { it.second }

    private fun deletedEvent(id: String, time: Long): OperationalEvent = OperationalEvent(
        eventKey = id,
        body = "🚫 Mensagem apagada",
        timestamp = time,
        own = false,
        media = true,
        mediaKind = MediaKind.DELETED,
        mediaFromBodyOnly = true,
    )

    /**
     * Caso 1 (menu principal com pedido aberto no Pix): "manda a chave" gera linha `reply:` (não `confirm:`),
     * os dois balões de cortesia seguintes são engolidos sem criar linha própria e o terceiro é apagado.
     * A chave sai uma única vez pelo ramo de sobrevivente sem linha própria (`survivorRetry`).
     */
    @Test
    fun `chave de pedido aberto no pix sai uma vez quando o terceiro balao e apagado`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(1, allOrders().size)
        assertEquals(PaymentMethod.PIX, allOrders().single().order.paymentMethod)

        // Volta ao menu principal com o pedido #1 no Pix ainda aberto (em COMPLETE a chave também sai; ver teste abaixo).
        assertEquals(SendResult.Sent, say("oi"))
        assertEquals(OrderStep.MAIN_MENU, stepAtual())
        fake.sent.clear()
        now += 3_000L

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("manda a chave", id = "pix-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        val outbox1 = requireNotNull(outbox("reply:pix-e1"))
        assertEquals("PENDING", outbox1.state)
        assertEquals("pix@bistrodapraca.exemplo", outbox1.body)
        assertTrue("a chave deve ficar em linha reply:: ${outbox1.deduplicationKey}", outbox1.deduplicationKey.startsWith("reply:"))
        assertFalse("a chave não pode sair pelo caminho confirm:: ${outbox1.deduplicationKey}", outbox1.deduplicationKey.startsWith("confirm:"))
        assertTrue(sentBodies().isEmpty())

        // Segundo balão engolido: não cria linha `reply:` e mantém a chave pendente.
        now += 2_000L
        valid = true
        val e2 = event("obrigado", id = "pix-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertNull("o segundo balão engolido não pode criar linha reply:", outbox("reply:pix-e2"))
        assertEquals("PENDING", outbox("reply:pix-e1")?.state)
        assertEquals(e2.timestamp, binding().lastProcessedAt)
        assertTrue(sentBodies().isEmpty())

        // Terceiro balão também engolido; em seguida é apagado pelo cliente.
        now += 2_000L
        valid = true
        val e3 = event("beleza", id = "pix-e3", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2, e3))
        assertNull("o terceiro balão engolido não cria linha reply:", outbox("reply:pix-e3"))
        assertEquals("PENDING", outbox("reply:pix-e1")?.state)
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertTrue(sentBodies().isEmpty())

        now += 1_000L
        val e3Deleted = deletedEvent("pix-e3-del", e3.timestamp)
        val resultado = processor().process(batch(e1, e2, e3Deleted))
        assertEquals("a chave pendente do primeiro balão precisa sair: ${outbox("reply:pix-e1")?.state}", SendResult.Sent, resultado)
        val enviada = requireNotNull(outbox("reply:pix-e1"))
        assertEquals("SENT", enviada.state)
        assertTrue(enviada.deduplicationKey.startsWith("reply:"))
        assertFalse(enviada.deduplicationKey.startsWith("confirm:"))
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
        assertEquals("o pedido continua um só", 1, allOrders().size)

        // O mesmo lote de novo: nada sai.
        now += 1_000L
        assertNull(processor().process(batch(e1, e2, e3Deleted)))
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
        assertEquals(1, allOrders().size)
    }

    /**
     * Caso 1 logo após confirmar (ainda em `OrderStep.COMPLETE`): "obrigado" passa por `cancelSupersededOutbox`,
     * mas o turno cala de verdade e devolve a chave pendente à fila. Quando o segundo balão é apagado,
     * a chave sai uma única vez pelo ramo de sobrevivente (`survivorRetry`).
     */
    @Test
    fun `chave logo apos confirmar o pedido em complete sai mesmo com segundo balao de silencio apagado`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(OrderStep.COMPLETE, stepAtual())
        fake.sent.clear()
        now += 3_000L

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("manda a chave", id = "comp-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        val outbox1 = requireNotNull(outbox("reply:comp-e1"))
        assertEquals("PENDING", outbox1.state)
        assertEquals("pix@bistrodapraca.exemplo", outbox1.body)
        assertTrue(outbox1.deduplicationKey.startsWith("reply:"))
        assertEquals(OrderStep.COMPLETE, stepAtual())

        // Em COMPLETE, "obrigado" cala de verdade: não cancela a chave pendente e não cria linha nova.
        now += 2_000L
        valid = true
        val e2 = event("obrigado", id = "comp-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertEquals("PENDING", outbox("reply:comp-e1")?.state)
        assertNull(outbox("reply:comp-e2"))
        assertEquals(e2.timestamp, binding().lastProcessedAt)
        assertTrue(sentBodies().isEmpty())

        now += 1_000L
        val e2Deleted = deletedEvent("comp-e2-del", e2.timestamp)
        assertEquals(SendResult.Sent, processor().process(batch(e1, e2Deleted)))
        assertEquals("SENT", outbox("reply:comp-e1")?.state)
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
        assertEquals(1, allOrders().size)

        // O mesmo lote de novo: a chave não sai duas vezes.
        now += 1_000L
        assertNull(processor().process(batch(e1, e2Deleted)))
        assertEquals(listOf("pix@bistrodapraca.exemplo"), sentBodies())
    }

    /**
     * Caso 2: o balão 1 escolhe o bairro e pede o endereço (PENDING); o balão 2 envia a rua, altera o pedido,
     * cancela a resposta 1 e cria a conferência de endereço (PENDING); o balão 3 é cortesia engolida e depois
     * apagada. Só a resposta do balão 2 sai; a resposta 1 nunca sai.
     */
    @Test
    fun `balao do meio que mexeu no pedido cancela a resposta anterior e so a dele sai quando o terceiro e apagado`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(Parte.BAIRRO, pedido().parte)
        fake.sent.clear()
        now += 3_000L

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("1", id = "end-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        val outbox1 = requireNotNull(outbox("reply:end-e1"))
        assertEquals("PENDING", outbox1.state)
        assertTrue(outbox1.deduplicationKey.startsWith("reply:"))
        assertEquals(Parte.ENDERECO, pedido().parte)
        assertTrue(sentBodies().isEmpty())

        // Balão 2 muda o pedido, cancela a resposta 1 e cria a resposta própria (conferência do endereço).
        now += 2_000L
        valid = true
        val e2 = event("Rua das Acácias, 45", id = "end-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertEquals("CANCELLED", outbox("reply:end-e1")?.state)
        val outbox2 = requireNotNull(outbox("reply:end-e2"))
        assertEquals("PENDING", outbox2.state)
        assertTrue("a resposta 2 precisa trazer o endereço novo: ${outbox2.body}", "Rua das Acácias, 45" in outbox2.body)
        assertEquals("Rua das Acácias, 45", pedido().endereco)
        assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        assertTrue(sentBodies().isEmpty())

        // Balão 3 é cortesia: não gruda no endereço e é engolido enquanto a conferência ainda não saiu.
        now += 2_000L
        valid = true
        val e3 = event("obrigado", id = "end-e3", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2, e3))
        assertNull("o terceiro balão engolido não cria linha reply:", outbox("reply:end-e3"))
        assertEquals("CANCELLED", outbox("reply:end-e1")?.state)
        assertEquals("PENDING", outbox("reply:end-e2")?.state)
        assertEquals("Rua das Acácias, 45", pedido().endereco)
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertTrue(sentBodies().isEmpty())

        now += 1_000L
        val e3Deleted = deletedEvent("end-e3-del", e3.timestamp)
        val resultado = processor().process(batch(e1, e2, e3Deleted))
        assertEquals("só a resposta do segundo balão precisa sair: ${outbox("reply:end-e2")?.state}", SendResult.Sent, resultado)
        assertEquals("CANCELLED", outbox("reply:end-e1")?.state)
        assertEquals("SENT", outbox("reply:end-e2")?.state)
        assertEquals(listOf(outbox2.body), sentBodies())

        // O mesmo lote de novo: nada sai.
        now += 1_000L
        assertNull(processor().process(batch(e1, e2, e3Deleted)))
        assertEquals(listOf(outbox2.body), sentBodies())
    }

    /**
     * Caso 3: o cliente pede a chave Pix, depois manda um cancelamento já lido pelo robô (que cancela
     * a resposta da chave em `cancelSupersededOutbox` e passa para `HANDOFF`) e apaga esse balão.
     * A chave não pode sair.
     */
    @Test
    fun `balao apagado que ja tinha cancelado o pedido impede a chave anterior de sair`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("oi"))
        assertEquals(OrderStep.MAIN_MENU, stepAtual())
        fake.sent.clear()
        now += 3_000L

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("manda a chave", id = "canc-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        assertEquals("PENDING", outbox("reply:canc-e1")?.state)
        assertEquals("pix@bistrodapraca.exemplo", outbox("reply:canc-e1")?.body)

        // O robô lê o pedido de cancelamento, cancela a chave pendente e chama a casa.
        now += 2_000L
        valid = true
        val e2 = event("quero cancelar", id = "canc-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertEquals("CANCELLED", outbox("reply:canc-e1")?.state)
        assertEquals("PENDING", outbox("reply:canc-e2")?.state)
        assertEquals(OrderStep.HANDOFF, stepAtual())
        assertEquals(e2.timestamp, binding().lastProcessedAt)
        assertTrue(sentBodies().isEmpty())

        // O cliente apaga o balão do cancelamento: a chave já cancelada não volta a sair.
        now += 1_000L
        val e2Deleted = deletedEvent("canc-e2-del", e2.timestamp)
        assertNull(processor().process(batch(e1, e2Deleted)))
        assertEquals("CANCELLED", outbox("reply:canc-e1")?.state)
        assertEquals(OrderStep.HANDOFF, stepAtual())
        assertTrue("a chave não pode sair depois do cancelamento: ${sentBodies()}", sentBodies().isEmpty())
    }

    /**
     * Caso 3 com um balão engolido no meio (exercita o ramo sem linha própria de `survivorRetry`):
     * "manda a chave" -> "obrigado" (engolido) -> "quero cancelar" (lido e depois apagado).
     * Como `cancelSupersededOutbox` já cancelou a chave, nada sai.
     */
    @Test
    fun `balao apagado que ja tinha cancelado impede a chave mesmo com balao engolido no meio`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("oi"))
        assertEquals(OrderStep.MAIN_MENU, stepAtual())
        fake.sent.clear()
        now += 3_000L

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("manda a chave", id = "canc3-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        assertEquals("PENDING", outbox("reply:canc3-e1")?.state)

        now += 2_000L
        valid = true
        val e2 = event("obrigado", id = "canc3-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertNull("o balão do meio foi engolido sem criar linha reply:", outbox("reply:canc3-e2"))
        assertEquals("PENDING", outbox("reply:canc3-e1")?.state)

        now += 2_000L
        valid = true
        val e3 = event("quero cancelar", id = "canc3-e3", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2, e3))
        assertEquals("CANCELLED", outbox("reply:canc3-e1")?.state)
        assertEquals("PENDING", outbox("reply:canc3-e3")?.state)
        assertEquals(OrderStep.HANDOFF, stepAtual())
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertTrue(sentBodies().isEmpty())

        now += 1_000L
        val e3Deleted = deletedEvent("canc3-e3-del", e3.timestamp)
        assertNull(processor().process(batch(e1, e2, e3Deleted)))
        assertEquals("CANCELLED", outbox("reply:canc3-e1")?.state)
        assertEquals(OrderStep.HANDOFF, stepAtual())
        assertTrue("nem a chave cancelada nem o aviso do balão apagado podem sair: ${sentBodies()}", sentBodies().isEmpty())
    }

    /**
     * Caso 4: marmita em montagem. O cliente escolhe a mistura (resposta 1 mostra o que já foi anotado e
     * pergunta os acompanhamentos, ficando PENDING); o segundo e o terceiro balões chegam antes de a pergunta
     * sair e são engolidos sem alterar o rascunho; o terceiro é apagado. A resposta 1 sai uma única vez e
     * a marmita não ganha nem perde nenhuma escolha.
     */
    @Test
    fun `marmita em montagem entrega o que ja foi anotado uma vez sem ganhar nem perder escolha`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val cardapioMarmita = SampleRestaurante.cardapio("marmita")
        val principalId = cardapioMarmita.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }.id
        assertEquals(
            ResultadoDaMudanca.Gravada,
            RoomCasaRepository(db).mudar { _, _ ->
                cardapioMarmita to (1..7).map { Turno("marmita-$it", principalId, it, 360, 360, 1_800) }
            },
        )

        // Oi -> menu; 1 -> itens (Marmita); 1 -> tamanho (P/M/G); 2 -> Marmita M (etapa de mistura).
        assertEquals(SendResult.Sent, say("Oi"))
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("2"))
        assertEquals(Parte.MONTANDO, pedido().parte)
        assertEquals(Tela.ETAPA, pedido().montagem.tela)
        assertEquals(1, pedido().montagem.limite.max)
        assertTrue("esperava a lista de misturas: ${fake.sent.last().second}", "Frango grelhado" in fake.sent.last().second)
        fake.sent.clear()
        now += 3_000L

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("1", id = "marm-e1", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1))
        val outbox1 = requireNotNull(outbox("reply:marm-e1"))
        assertEquals("PENDING", outbox1.state)
        assertTrue(outbox1.deduplicationKey.startsWith("reply:"))
        assertFalse(outbox1.deduplicationKey.startsWith("confirm:"))
        assertTrue(
            "a resposta 1 precisa mostrar o que já foi anotado na marmita: ${outbox1.body}",
            "Montando: Marmita M" in outbox1.body && "✓ Frango grelhado" in outbox1.body,
        )
        val montagemApos1 = pedido().montagem
        assertEquals(Tela.ETAPA, montagemApos1.tela)
        assertEquals("tamanho e mistura anotados", 2, requireNotNull(montagemApos1.rascunho).escolhas.porEtapa.size)
        assertTrue("nenhum acompanhamento marcado ainda", montagemApos1.marcados.isEmpty())
        assertTrue(montagemApos1.carrinho.isEmpty())
        assertTrue(sentBodies().isEmpty())

        // Segundo balão chega com a pergunta nova ainda PENDING: é engolido sem adicionar acompanhamento.
        now += 2_000L
        valid = true
        val e2 = event("1", id = "marm-e2", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2))
        assertNull("o segundo balão engolido não pode criar linha reply:", outbox("reply:marm-e2"))
        assertEquals("PENDING", outbox("reply:marm-e1")?.state)
        assertEquals(e2.timestamp, binding().lastProcessedAt)
        assertEquals("o segundo balão engolido não muda as escolhas", montagemApos1, pedido().montagem)

        // Terceiro balão também é engolido e depois apagado.
        now += 2_000L
        valid = true
        val e3 = event("2", id = "marm-e3", time = now)
        processor(pacing = defer, snapshotCurrent = { valid }).process(batch(e1, e2, e3))
        assertNull("o terceiro balão engolido não cria linha reply:", outbox("reply:marm-e3"))
        assertEquals("PENDING", outbox("reply:marm-e1")?.state)
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertEquals("o terceiro balão engolido não muda as escolhas", montagemApos1, pedido().montagem)
        assertTrue(sentBodies().isEmpty())

        now += 1_000L
        val e3Deleted = deletedEvent("marm-e3-del", e3.timestamp)
        val resultado = processor().process(batch(e1, e2, e3Deleted))
        assertEquals("a resposta pendente da montagem precisa sair: ${outbox("reply:marm-e1")?.state}", SendResult.Sent, resultado)
        assertEquals("SENT", outbox("reply:marm-e1")?.state)
        assertEquals(listOf(outbox1.body), sentBodies())
        assertEquals("a marmita não ganha nem perde escolha", montagemApos1, pedido().montagem)

        // O mesmo lote de novo: nada sai e a marmita continua intacta.
        now += 1_000L
        assertNull(processor().process(batch(e1, e2, e3Deleted)))
        assertEquals(listOf(outbox1.body), sentBodies())
        assertEquals(montagemApos1, pedido().montagem)
    }
}
