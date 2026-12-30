package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.UltimoPedido
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Habitual
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pausa
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.Tela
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

/** Respostas comuns no fechamento e na entrada da conversa (P82) em [ConversaDoRestaurante]. */
class RespostasComunsConversaTest {
    private class Papo(
        var hora: String = "12:00",
        var cardapio: CardapioDaCasa = SampleRestaurante.cardapio("marmita"),
        var cliente: CustomerProfile = AdegaTestFixture.confirmedCustomer(),
    ) {
        var casa = CasaAgora()
        var abertos: List<Order> = emptyList()
        var entregue: Order? = null
        var cancelado: Order? = null
        var ultimo: UltimoPedido? = null
        var chaves = 0
        var ajuste: (LojaNoTurno) -> LojaNoTurno = { it }
        val conversa = ConversaDoRestaurante { "k${++chaves}" }
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String? get() = (d.reply as OrderReply.Texto?)?.corpo

        private fun ctx(): OrderTurnContext {
            val agora = Instant.parse("2026-12-25T$hora:00-03:00")
            val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 660, 660, 840) } }
            val loja = ajuste(SampleRestaurante.loja(cardapio, agora).copy(casa = casaNoTurno(cardapio, turnos, casa, agora, SampleRestaurante.FUSO)))
            return AdegaTestFixture.context(customer = cliente, openOrders = abertos, now = agora.toEpochMilli()).copy(
                loja = loja,
                ultimo = ultimo,
                cancelado = cancelado,
                lastOrder = entregue?.let { OrderWithItems(it, emptyList()) },
            )
        }

        fun diz(vararg falas: String): Papo {
            for (f in falas) {
                d = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx()) as OrderDecision.Reply
                s = d.next
            }
            return this
        }

        fun confirma(fala: String = "1"): Pedido = (conversa.responder(s, OrderInput(fala, MediaKind.TEXT), ctx()) as OrderDecision.GravarPedido).state.pedido
    }

    private companion object {
        val MEIO_DIA = Instant.parse("2026-12-25T12:00:00-03:00").toEpochMilli()
        val HABITUAL_PIX = Habitual(Recebimento.ENTREGA, Pagamento.PIX, comTroco = false, bairroId = "centro", endereco = "Rua das Flores, 120")
    }

    private fun noCarrinho() = Papo().diz("oi", "1", "1", "2", "1", "1", "pronto").also { assertEquals(Tela.CARRINHO, it.s.pedido.montagem.tela) }
    private fun noEndereco(ajuste: (LojaNoTurno) -> LojaNoTurno = { it }): Papo {
        val p = Papo().apply { this.ajuste = ajuste }.diz("oi", "1", "1", "2", "1", "1", "pronto", "1")
        if (p.s.pedido.parte == Parte.RECEBER) p.diz("1")
        return p.diz("1").also { assertEquals(Parte.ENDERECO, it.s.pedido.parte) }
    }
    private fun noConfereEndereco() = noEndereco().diz("Rua das Flores, 120").also { assertEquals(Parte.CONFERE_ENDERECO, it.s.pedido.parte) }
    private fun noPagamento(total35: Boolean = false) = Papo().apply {
        if (total35) ajuste = { l -> l.copy(bairros = l.bairros.map { if (it.id == "centro") it.copy(taxaCents = 1_300) else it }) }
    }.diz("oi", "1", "1", "2", "1", "1", "pronto", "1", "1", "1", "Rua das Flores, 120", "1").also { assertEquals(Parte.PAGAMENTO, it.s.pedido.parte) }
    private fun noResumo() = noPagamento().diz("1").also { assertEquals(Parte.RESUMO, it.s.pedido.parte) }
    private fun ultimoDeMarmita(obs: String = "") = UltimoPedido(noCarrinho().s.pedido.montagem.carrinho, emptyList(), HABITUAL_PIX, obs)
    private fun chamouACasa(onde: String, p: Papo) {
        assertEquals(onde, OrderStep.HANDOFF, p.s.step)
        assertTrue(onde, OrderEffect.MarkAttention(AttentionReason.HUMAN) in p.d.effects)
    }

    // ---- 1. "ok", "blz", "fechou" no resumo

    @Test fun resumoBlzPodeSerFechouEmSequenciaNaoChamaACasaEDepoisUmConfirma() {
        val p = noResumo()
        for (fala in listOf("blz", "pode ser", "fechou")) {
            p.diz(fala)
            assertEquals(fala, OrderStep.PEDIDO, p.s.step)
            assertEquals(fala, Parte.RESUMO, p.s.pedido.parte)
            assertEquals(fala, 0, p.s.invalidCount)
            assertEquals(fala, emptyList<OrderEffect>(), p.d.effects)
            assertTrue("$fala: ${p.fala}", "Para confirmar, mande 1." in p.fala!!)
        }
        assertEquals(3, p.s.softErrorCount)
        assertEquals(1, p.confirma("1").montagem.carrinho.size)
    }

    @Test fun resumoPassadoOTetoDeDuvidasVoltaAContarErroEChamaACasa() {
        val p = noResumo()
        repeat(5) {
            p.diz("fechou")
            assertEquals(OrderStep.PEDIDO, p.s.step)
            assertEquals(0, p.s.invalidCount)
        }
        p.diz("blz"); assertEquals(1, p.s.invalidCount); assertEquals(OrderStep.PEDIDO, p.s.step)
        p.diz("certinho"); assertEquals(2, p.s.invalidCount); assertEquals(OrderStep.PEDIDO, p.s.step)
        p.diz("pode ser"); chamouACasa("estourou erros", p); assertEquals(TextosDaCasa.DESISTI, p.fala)
    }

    @Test fun resumoOkComRecadoContinuaIndoParaObservacao() {
        val p = noResumo().diz("ok, sem cebola")
        assertEquals(Parte.RESUMO, p.s.pedido.parte)
        assertEquals("ok, sem cebola", p.s.pedido.observacao)
        assertFalse(p.fala!!, "Para confirmar, mande 1." in p.fala!!)
    }

    // ---- 2. Conferir o endereço

    @Test fun confereEnderecoAceitaConfirmacoesComunsERecusaCorrecoes() {
        for (fala in listOf("ta certo", "tá certo", "tudo certo", "ta tudo certo", "ok", "blz", "beleza", "isso mesmo", "certinho")) {
            val p = noConfereEndereco().diz(fala)
            assertEquals(fala, Parte.PAGAMENTO, p.s.pedido.parte)
            assertTrue(fala, p.s.pedido.enderecoConferido)
        }
        for (fala in listOf("ta certo nao", "ok mas e o 45", "certo, casa 45")) {
            val p = noConfereEndereco().diz(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, p.s.pedido.parte)
            assertFalse(fala, p.s.pedido.enderecoConferido)
        }
    }

    // ---- 3. "nao" em "Igual à última vez?"

    @Test fun naoEmIgualAUltimaVezVoltaQuandoTemVoltarEEnsinaNumerosSemErroQuandoNaoTem() {
        for (fala in listOf("não", "não quero", "não, obrigado")) {
            val comVoltar = Papo().apply { ultimo = ultimoDeMarmita() }.diz("oi", "1", "1", "2", "1", "1", "pronto", "1")
            assertEquals(Parte.IGUAL, comVoltar.s.pedido.parte)
            comVoltar.diz(fala)
            assertEquals(fala, Parte.MONTANDO, comVoltar.s.pedido.parte)
            assertEquals(fala, Tela.CARRINHO, comVoltar.s.pedido.montagem.tela)
        }
        val repetido = Papo().apply { ultimo = ultimoDeMarmita() }.diz("oi", "2")
        assertEquals(Parte.IGUAL, repetido.s.pedido.parte)
        for (fala in listOf("não", "não quero", "não, obrigado")) {
            repetido.diz(fala)
            assertEquals(fala, OrderStep.PEDIDO, repetido.s.step)
            assertEquals(fala, Parte.IGUAL, repetido.s.pedido.parte)
            assertEquals(fala, 0, repetido.s.invalidCount)
            assertEquals(fala, emptyList<OrderEffect>(), repetido.d.effects)
            assertTrue("$fala: ${repetido.fala}", "Para mudar, mande 2 para entrega, 3 para pagamento ou 4 para o pedido." in repetido.fala!!)
        }
        // Passado o teto de dúvidas, volta a contar erro.
        repetido.diz("não", "não"); assertEquals(0, repetido.s.invalidCount)
        repetido.diz("não"); assertEquals(1, repetido.s.invalidCount)
    }

    // ---- 4. Pagamento falado (Pix e troco)

    @Test fun pagamentoFaladoNoPixEContraexemplosNaConversa() {
        for (fala in listOf("vou pagar no pix", "vai ser no pix", "vai ser pix", "pago no pix", "quero pagar no pix", "pode ser no pix")) {
            val p = noPagamento().diz(fala)
            assertEquals(fala, Parte.RESUMO, p.s.pedido.parte)
            assertEquals(fala, Pagamento.PIX, p.s.pedido.pagamento)
        }
        for (fala in listOf("pix não", "aceita pix?", "metade no pix")) {
            val p = noPagamento().diz(fala)
            assertEquals(fala, Parte.PAGAMENTO, p.s.pedido.parte)
            assertNull(fala, p.s.pedido.pagamento)
        }
    }

    @Test fun trocoFaladoNoPagamentoTotal35ValidaEContraexemplos() {
        for ((fala, troco) in listOf("troco pra 50" to 5_000L, "dinheiro troco pra 50" to 5_000L, "dinheiro, troco para 100" to 10_000L)) {
            val p = noPagamento(total35 = true).diz(fala)
            assertEquals(fala, Parte.RESUMO, p.s.pedido.parte)
            assertEquals(fala, Pagamento.DINHEIRO, p.s.pedido.pagamento)
            assertEquals(fala, troco, p.s.pedido.trocoCents)
        }
        val menor = noPagamento(total35 = true).diz("troco pra 20")
        assertEquals(Parte.TROCO, menor.s.pedido.parte)
        assertNull(menor.s.pedido.trocoCents)
        assertTrue(menor.fala!!, "O total é R$ 35,00, e R$ 20,00 não cobre." in menor.fala!!)

        val alto = noPagamento(total35 = true).diz("troco pra 5000")
        assertEquals(Parte.TROCO, alto.s.pedido.parte)
        assertNull(alto.s.pedido.trocoCents)
        assertTrue(alto.fala!!, "Para R$ 5.000,00, o troco seria de R$ 4.965,00." in alto.fala!!)

        val dividido = noPagamento(total35 = true).diz("metade no pix e troco pra 50")
        assertEquals(Parte.PAGAMENTO, dividido.s.pedido.parte)
        assertNull(dividido.s.pedido.pagamento)
        assertNull(dividido.s.pedido.trocoCents)
    }

    // ---- 5. Pergunta sem "?" no fechamento

    @Test fun perguntasSemInterrogacaoNoEnderecoRespondemSemVirarEndereco() {
        for (fala in listOf("quanto tempo demora", "demora muito", "onde vocês ficam", "onde fica", "qual o endereço de vocês", "vocês estão abertos", "oi, quanto tempo demora por favor")) {
            val p = noEndereco().diz(fala)
            assertEquals(fala, Parte.ENDERECO, p.s.pedido.parte)
            assertNull(fala, p.s.pedido.endereco)
            assertEquals(fala, 0, p.s.invalidCount)
            assertEquals(fala, emptyList<OrderEffect>(), p.d.effects)
        }
        // Pergunta sem resposta pronta não pode virar endereço.
        for (fala in listOf("onde fica", "tem estacionamento?")) {
            val p = noEndereco { it.copy(enderecoDaCasa = "", retirada = null) }.diz(fala)
            assertEquals(fala, Parte.ENDERECO, p.s.pedido.parte)
            assertNull(fala, p.s.pedido.endereco)
            assertTrue("$fala: ${p.fala}", TextosDaCasa.NAO_SEI_ENDERECO in p.fala!!)
        }
    }

    @Test fun enderecoERecadoComPalavrasDePerguntaContinuamSendoEnderecoOuRecado() {
        for (fala in listOf("onde fica a padaria do Zé, casa 3", "demora pra tocar a campainha", "onde era o bar do João")) {
            val end = noEndereco().diz(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, end.s.pedido.parte)
            assertEquals(fala, fala, end.s.pedido.endereco)

            val obs = noResumo().diz("2", fala)
            assertEquals(fala, Parte.RESUMO, obs.s.pedido.parte)
            assertEquals(fala, fala, obs.s.pedido.observacao)
        }
    }

    // ---- 6. "troca pra dinheiro" no resumo

    @Test fun trocaPraDinheiroNoResumoEnsinaParaMudarSemErroENaoTrocaSozinho() {
        val p = noResumo()
        for (fala in listOf("troca pra dinheiro", "muda pra pix", "vou pagar no cartão")) {
            p.diz(fala)
            assertEquals(fala, OrderStep.PEDIDO, p.s.step)
            assertEquals(fala, Parte.RESUMO, p.s.pedido.parte)
            assertEquals(fala, Pagamento.PIX, p.s.pedido.pagamento)
            assertEquals(fala, 0, p.s.invalidCount)
            assertEquals(fala, emptyList<OrderEffect>(), p.d.effects)
            assertTrue("$fala: ${p.fala}", "Para mudar o endereço ou o pagamento, mande 4 no resumo." in p.fala!!)
        }
        p.diz("troca o endereço", "errei o endereço"); assertEquals(0, p.s.invalidCount)
        p.diz("troca pra dinheiro"); assertEquals(1, p.s.invalidCount)
    }

    @Test fun trocaPraDinheiroComSaudeOuComidaNoResumoContinuaIndoParaOPapel() {
        for (fala in listOf("troca pra dinheiro, sem cebola", "muda pra pix, tenho lúpus", "troca pra dinheiro, bife bem passado")) {
            val p = noResumo().diz(fala)
            assertEquals(fala, Parte.RESUMO, p.s.pedido.parte)
            assertTrue("$fala -> ${p.s.pedido.observacao}", fala in p.s.pedido.observacao)
        }
        val alergia = noResumo().diz("troca pra dinheiro, tenho alergia a camarão")
        chamouACasa("alergia", alergia)
        assertTrue(alergia.fala!!, TextosDaCasa.ALERGIA in alergia.fala!!)
        assertTrue(alergia.s.pedido.observacao, "alergia a camarão" in alergia.s.pedido.observacao)
    }

    // ---- 7. "Oi, vocês estão aí?" na primeira mensagem

    @Test fun oiVocesEstaoAiNaPrimeiraMensagemAbreMenuOuBoasVindasSemChamarACasa() {
        for (fala in listOf("Oi, vocês estão aí?", "vcs tão aí?", "oi, tem alguém aí?", "alguém aí?", "bom dia, vocês estão aí")) {
            val conhecido = Papo().diz(fala)
            assertEquals(fala, OrderStep.MAIN_MENU, conhecido.s.step)
            assertEquals(fala, Papo().diz("oi").d.effects, conhecido.d.effects)
            assertTrue("$fala: ${conhecido.fala}", TextosDaCasa.trazOMenu(conhecido.fala!!))

            val novo = Papo(cliente = AdegaTestFixture.newCustomer()).diz(fala)
            assertEquals(fala, OrderStep.ASK_NAME, novo.s.step)
            assertEquals(fala, Papo(cliente = AdegaTestFixture.newCustomer()).diz("oi").d.effects, novo.d.effects)
            assertTrue("$fala: ${novo.fala}", TextosDaCasa.QUAL_NOME in novo.fala!!)
        }
    }

    @Test fun oiVocesEstaoAiRespondeEChamadoDeNovoChamaACasa() {
        val conhecido = Papo().diz("Oi, vocês estão aí?")
        assertEquals(OrderStep.MAIN_MENU, conhecido.s.step)
        conhecido.diz("Oi, vocês estão aí?")
        assertEquals(OrderStep.MAIN_MENU, conhecido.s.step); assertTrue(conhecido.fala!!, "Estou aqui" in conhecido.fala!!)
        conhecido.diz("Oi, vocês estão aí?")
        chamouACasa("conhecido, chamando de novo", conhecido)

        val novo = Papo(cliente = AdegaTestFixture.newCustomer()).diz("oi, tem alguém aí?")
        assertEquals(OrderStep.ASK_NAME, novo.s.step)
        novo.diz("oi, tem alguém aí?")
        assertEquals(OrderStep.ASK_NAME, novo.s.step); assertTrue(novo.fala!!, "Estou aqui" in novo.fala!!)
        novo.diz("oi, tem alguém aí?")
        chamouACasa("novo, chamando de novo", novo)
    }

    @Test fun oiVocesEstaoAiForaDoComecoLimpoOuComCasaFechadaContinuaChamando() {
        chamouACasa("fechada", Papo(hora = "20:00").diz("Oi, vocês estão aí?"))
        chamouACasa("pausada", Papo().apply { casa = CasaAgora(pausa = Pausa.AteEuVoltar) }.diz("Oi, vocês estão aí?"))
        chamouACasa("aberto", Papo().apply { abertos = listOf(AdegaTestFixture.sampleOrder(orderNumber = 10, status = OrderStatus.ACCEPTED, createdAt = MEIO_DIA - 600_000L)) }.diz("Oi, vocês estão aí?"))
        chamouACasa("entregue ha pouco", Papo().apply {
            entregue = AdegaTestFixture.sampleOrder(orderNumber = 11, status = OrderStatus.DELIVERED, createdAt = MEIO_DIA - 3_600_000L).copy(deliveredAt = MEIO_DIA - 1_800_000L)
        }.diz("Oi, vocês estão aí?"))
        chamouACasa("cancelado ha pouco", Papo().apply {
            cancelado = AdegaTestFixture.sampleOrder(orderNumber = 12, status = OrderStatus.CANCELLED, createdAt = MEIO_DIA - 3_600_000L).copy(cancelledAt = MEIO_DIA - 1_800_000L)
        }.diz("Oi, vocês estão aí?"))
        chamouACasa("com carrinho", Papo().apply { s = s.copy(pedido = noCarrinho().s.pedido) }.diz("Oi, vocês estão aí?"))
        // No meio da conversa o robô responde uma vez (pedido do dono, 30/12/2026); chamando de novo, vai a casa.
        chamouACasa("no menu", Papo().diz("oi", "Oi, vocês estão aí?", "vocês estão aí?"))
        chamouACasa("no resumo", noResumo().diz("Oi, vocês estão aí?", "vocês estão aí?"))
    }

    @Test fun pedirAtendimentoOuQueixaNaPrimeiraMensagemContinuaChamando() {
        for (fala in listOf("tem alguém aí pra me atender", "quero falar com alguém", "oi, vocês estão aí? a comida veio fria", "oi, vocês estão aí? quero reclamar")) {
            chamouACasa(fala, Papo().diz(fala))
        }
    }

    // ---- 8. "O mesmo de sempre, mas pra retirar"

    @Test fun noMenuRepetirComMudancaAvisaNoTopoDeIgualAUltimaVez() {
        val ultimo = ultimoDeMarmita()
        for (fala in listOf(
            "O mesmo de sempre, mas pra retirar", "o mesmo de sempre, só que sem cebola", "o mesmo de sempre, tira a cebola",
            "o mesmo de sempre, troca o frango por bife", "repetir o último, pra retirar",
        )) {
            val p = Papo().apply { this.ultimo = ultimo }.diz("oi", fala)
            assertEquals(fala, Parte.IGUAL, p.s.pedido.parte)
            assertEquals(fala, OrderStep.PEDIDO, p.s.step)
            assertEquals(fala, TextosDaCasa.REPETIR_SEM_MUDANCA, p.fala!!.lineSequence().first())
            assertEquals(fala, emptyList<OrderEffect>(), p.d.effects)
        }
        for (fala in listOf("o mesmo de sempre", "Repetir o último")) {
            val p = Papo().apply { this.ultimo = ultimo }.diz("oi", fala)
            assertEquals(fala, Parte.IGUAL, p.s.pedido.parte)
            assertFalse("$fala: ${p.fala}", TextosDaCasa.REPETIR_SEM_MUDANCA in p.fala!!)
        }
    }

    @Test fun noMenuRepetirComSaudeOuRestricaoMantemOCaminhoDeHojeAntesDoAviso() {
        val ultimo = ultimoDeMarmita()
        for (fala in listOf("o mesmo de sempre, mas tenho alergia a camarão", "o mesmo de sempre, sem glúten", "o mesmo de sempre, mas tenho gastrite", "o mesmo de sempre, mas minha vó tem crohn")) {
            val p = Papo().apply { this.ultimo = ultimo }.diz("oi", fala)
            chamouACasa(fala, p)
            assertTrue(p.fala!!, TextosDaCasa.ALERGIA in p.fala!!)
            assertEquals(fala, fala, p.s.pedido.observacao)
        }
        for (fala in listOf("o mesmo de sempre, mas tenho lúpus", "o mesmo de sempre, mas minha vó tem anemia")) {
            val p = Papo().apply { this.ultimo = ultimo }.diz("oi", fala)
            assertEquals(fala, Parte.IGUAL, p.s.pedido.parte)
            assertEquals(fala, fala, p.s.pedido.observacao)
            assertTrue("$fala: ${p.fala}", TextosDaCasa.vaiComoRecado(fala) in p.fala!!)
            assertFalse("$fala: ${p.fala}", TextosDaCasa.REPETIR_SEM_MUDANCA in p.fala!!)
        }
    }
}
