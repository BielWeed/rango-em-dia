package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pausa
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A conversa do restaurante com a casa abrindo, fechando e pausando no meio. */
class ConversaDoRestauranteTest {
    /** Almoço das 11h às 14h, todo dia. */
    private class Papo(var hora: String, var cardapio: CardapioDaCasa = SampleRestaurante.cardapio("marmita"), var cliente: CustomerProfile = AdegaTestFixture.confirmedCustomer()) {
        var casa = CasaAgora()
        var abertos: List<Order> = emptyList()
        var chaves = 0
        var avisoSaiu = true
        val conversa = ConversaDoRestaurante { "k${++chaves}" }
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String? get() = (d.reply as OrderReply.Texto?)?.corpo

        private fun ctx(): OrderTurnContext {
            val agora = Instant.parse("2026-12-25T$hora:00-03:00")
            val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 660, 660, 840) } }
            val loja: LojaNoTurno = SampleRestaurante.loja(cardapio, agora).copy(casa = casaNoTurno(cardapio, turnos, casa, agora, SampleRestaurante.FUSO))
            return AdegaTestFixture.context(customer = cliente, openOrders = abertos, now = agora.toEpochMilli()).copy(loja = loja, closedNoticeDelivered = avisoSaiu)
        }

        fun diz(vararg falas: String): Papo {
            for (f in falas) vai(OrderInput(f, MediaKind.TEXT))
            return this
        }
        fun manda(tipo: MediaKind) = vai(OrderInput("", tipo))
        private fun vai(i: OrderInput): Papo { d = conversa.responder(s, i, ctx()) as OrderDecision.Reply; s = d.next; return this }
    }

    private companion object { val MEIO_DIA = Instant.parse("2026-12-25T12:00:00-03:00").toEpochMilli() }

    private fun naEntrega() = Papo("13:50").diz("oi", "1", "1", "2", "1", "1", "pronto", "1").also { assertEquals(Parte.RECEBER, it.s.pedido.parte) }

    @Test fun depoisDosQuinzeMinutosNaoPerguntaMaisNada() {
        val p = naEntrega(); p.hora = "14:10"; p.diz("1"); assertEquals("dentro dos 15 minutos segue", Parte.BAIRRO, p.s.pedido.parte)
        p.hora = "14:20"; p.diz("1"); assertTrue(p.fala, p.fala!!.startsWith("Estamos fechados agora.")); assertTrue(p.fala, p.fala!!.endsWith("Seu pedido está guardado por 2 horas."))
        assertEquals(1, p.s.pedido.montagem.carrinho.size)
    }

    @Test fun fechadaNaMaoParaNaHoraEPausaSoNoFim() {
        val f = naEntrega(); f.casa = CasaAgora(fechada = Acabou(null)); f.diz("1"); assertTrue(f.fala, f.fala!!.startsWith("Estamos fechados agora."))
        val p = naEntrega(); p.casa = CasaAgora(pausa = Pausa.AteEuVoltar); p.diz("2", "1"); assertEquals("quem está montando continua", Parte.RESUMO, p.s.pedido.parte)
        p.diz("1"); assertTrue(p.fala, p.fala!!.startsWith("Demos uma pausa nos pedidos."))
    }

    @Test fun audioComACasaFechadaNaoContaComoErro() {
        val p = Papo("20:00").diz("oi"); assertTrue(p.fala, p.fala!!.startsWith("Estamos fechados agora."))
        repeat(4) {
            p.manda(MediaKind.AUDIO); assertNull(p.fala); assertEquals(OrderStep.START, p.s.step); assertEquals(0, p.s.invalidCount)
            assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), p.d.effects)
        }
    }

    @Test fun nomeComNadaAVendaNaoPerguntaDeNovo() {
        val vazio = SampleRestaurante.cardapio("marmita").let { c -> c.copy(itens = c.itens.map { it.copy(ativo = false) }) }
        val p = Papo("12:00", vazio, AdegaTestFixture.newCustomer()).diz("oi", "Ana Paula")
        assertEquals("Prazer, Ana Paula!\nNão temos nada à venda agora.\n\n1 Fazer pedido\n2 Repetir o último\n3 Meu pedido\n4 Falar com a casa\n5 Apagar meus dados", p.fala)
        assertEquals(OrderStep.MAIN_MENU, p.s.step); assertEquals(listOf(OrderEffect.ConfirmName("Ana Paula")), p.d.effects)
    }

    @Test fun chaveDoPedidoGravadoNuncaSegueAdiante() {
        for (fala in listOf("0", "menu", "oi", "meu pedido", "apagar", "falar com a casa")) {
            val p = Papo("12:00"); p.s = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "gravado"); p.diz(fala); assertTrue(fala, p.s.orderKey != "gravado")
        }
        for (tipo in listOf(MediaKind.AUDIO, MediaKind.LOCATION, MediaKind.IMAGE)) {
            val p = Papo("12:00"); p.s = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "gravado"); p.manda(tipo); assertTrue("$tipo", p.s.orderKey != "gravado")
        }
    }

    private fun depoisDoPedido() = Papo("12:00").apply {
        abertos = listOf(AdegaTestFixture.sampleOrder(orderNumber = 14, status = OrderStatus.ACCEPTED, createdAt = MEIO_DIA - 1_800_000L))
        s = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "gravado")
    }

    @Test fun agradecerDepoisDoPedidoNaoTrazOMenu() {
        for (fala in listOf("obrigado", "Obrigada!", "ok", "muito obrigada, valeu", "tá bom", "👍", "🙏🙏")) {
            val p = depoisDoPedido().diz(fala)
            assertNull(fala, p.fala); assertEquals(fala, OrderStep.COMPLETE, p.s.step)
        }
        for (fala in listOf("quero fazer outro pedido", "0", "1")) assertTrue(fala, depoisDoPedido().diz(fala).fala!!.contains("1 Fazer pedido"))
        assertTrue("saudação ainda abre o menu", depoisDoPedido().diz("boa noite").fala!!.contains("1 Fazer pedido"))
    }

    @Test fun quemPerguntaDoPedidoRecebeASituacao() {
        for (fala in listOf("cadê?", "vai demorar muito?", "já saiu?", "que horas chega", "já paguei")) assertTrue(fala, depoisDoPedido().diz(fala).fala!!.startsWith("*Pedido #14*\nEm preparo."))
    }

    @Test fun cadeDizAHoraPrometidaEAtrasoChamaACasa() {
        fun pergunta(prometido: String, status: OrderStatus = OrderStatus.ACCEPTED) = depoisDoPedido().apply {
            abertos = abertos.map { it.copy(status = status, previsaoAte = Instant.parse("2026-12-25T$prometido:00-03:00").toEpochMilli()) }
        }.diz("cadê meu pedido?")
        val noPrazo = pergunta("12:30")
        assertTrue(noPrazo.fala, noPrazo.fala!!.startsWith("*Pedido #14*\nEm preparo.\nPrevisão: até 12h30.\nTotal:")); assertTrue(noPrazo.d.effects.isEmpty())
        val atrasado = pergunta("11:50")
        assertTrue(atrasado.fala, "Passou da hora prevista. Avisei a casa." in atrasado.fala!!); assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), atrasado.d.effects)
        val saiu = pergunta("11:50", OrderStatus.OUT_FOR_DELIVERY)
        assertFalse(saiu.fala, "hora prevista" in saiu.fala!!); assertTrue(saiu.d.effects.isEmpty())
    }

    @Test fun pedidoEsquecidoDeOutroDiaNaoEhMaisAssunto() {
        val p = depoisDoPedido().apply { abertos = abertos.map { it.copy(createdAt = MEIO_DIA - 13 * 3_600_000L) }; s = OrderConversationState(orderKey = "k0") }
        p.diz("cadê meu pedido?"); assertFalse(p.fala, "#14" in p.fala!!)
        p.diz("obrigado"); assertFalse("a casa não é chamada por ele", p.d.effects.contains(OrderEffect.MarkAttention(AttentionReason.HUMAN)))
    }

    @Test fun cancelarEReclamarChamamACasa() {
        for (fala in listOf("quero cancelar", "veio errado", "faltou a coca", "não chegou ainda")) {
            val p = depoisDoPedido().diz(fala)
            assertEquals(fala, OrderStep.HANDOFF, p.s.step); assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects)
        }
    }

    @Test fun palavraDeComidaNaoViraNome() {
        for (fala in listOf("marmita", "Pizza grande", "tem açaí?", "pronto", "quanto é a marmita")) {
            val p = Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("oi").diz(fala); assertEquals(fala, OrderStep.ASK_NAME, p.s.step); assertEquals(TextosDaCasa.NOME_RUIM, p.fala)
        }
    }

    @Test fun recadoDepoisDoPedidoAvisaACasaUmaVez() {
        val p = depoisDoPedido().diz("esqueci de falar, é sem cebola")
        assertEquals("Avisei a casa para ler sua mensagem sobre o pedido #14.\n\nPara fazer outro pedido, mande 0.", p.fala)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects)
        p.diz("e manda talher por favor"); assertNull("não repete", p.fala); assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects)
        assertTrue(p.diz("0").fala!!.contains("1 Fazer pedido"))
    }

    @Test fun desistirNoMeioEsvaziaOCarrinho() {
        val p = naEntrega().diz("cancelar")
        assertTrue(p.fala, p.fala!!.startsWith("Pronto, cancelei: nada foi enviado para a casa.")); assertTrue(p.s.pedido.montagem.carrinho.isEmpty())
    }

    @Test fun retiradaProntaNaoSaiParaEntrega() {
        val pronto = AdegaTestFixture.sampleOrder(status = OrderStatus.OUT_FOR_DELIVERY, createdAt = MEIO_DIA - 1_800_000L)
        fun situacao(r: Recebimento): String {
            val agora = Instant.parse("2026-12-25T12:00:00-03:00")
            val ctx = AdegaTestFixture.context(openOrders = listOf(pronto.copy(recebimento = r)), now = agora.toEpochMilli()).copy(loja = SampleRestaurante.loja(SampleRestaurante.cardapio("marmita"), agora))
            val d = ConversaDoRestaurante { "k" }.responder(OrderConversationState(orderKey = "k0"), OrderInput("meu pedido", MediaKind.TEXT), ctx) as OrderDecision.Reply
            return (d.reply as OrderReply.Texto).corpo
        }
        assertTrue(situacao(Recebimento.RETIRADA).contains("Pronto para retirar.")); assertTrue(situacao(Recebimento.ENTREGA).contains("Saiu para entrega."))
    }

    @Test fun localizacaoLogoDepoisDeConfirmarAvisaACasaSemAbrirOutroPedido() {
        val aberto = AdegaTestFixture.sampleOrder(orderNumber = 14, status = OrderStatus.NEW, createdAt = MEIO_DIA - 1_800_000L)
        val p = Papo("12:00")
        p.abertos = listOf(aberto)
        p.s = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "gravado")

        p.manda(MediaKind.LOCATION)

        assertEquals("Recebi sua localização para o pedido #14. A casa vai ver por aqui.", p.fala)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), p.d.effects)
        assertEquals(OrderStep.COMPLETE, p.s.step)
        assertTrue("chave do pedido gravado nunca segue adiante", p.s.orderKey != "gravado")
        assertFalse("não contamina pedido futuro com temLocalizacao", p.s.pedido.temLocalizacao)
        assertEquals(0, p.s.invalidCount)
        assertFalse(p.d.unrecognizedInput)

        // Mesmo se a casa fechar logo depois de confirmar, o pino ainda avisa a casa.
        p.hora = "20:00"
        p.manda(MediaKind.LOCATION)
        assertEquals("Recebi sua localização para o pedido #14. A casa vai ver por aqui.", p.fala)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), p.d.effects)
    }

    @Test fun falarComACasaComPontuacaoChamaPessoa() {
        val p = Papo("12:00").diz("*Falar com a casa!*")
        assertEquals(OrderStep.HANDOFF, p.s.step)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects)
    }
}
