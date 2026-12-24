package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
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
        var cancelado: Order? = null
            set(novo) { field = novo; pixCancelado = novo?.takeIf { it.paymentMethod == PaymentMethod.PIX } }
        /** O Pix cancelado continua sendo assunto quando o cliente já fez outro pedido. */
        var pixCancelado: Order? = null
        var chaves = 0
        var avisoSaiu = true
        var venceu = false
        var ultimoErro = false
        var ajuste: (LojaNoTurno) -> LojaNoTurno = { it }
        val conversa = ConversaDoRestaurante { "k${++chaves}" }
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String? get() = (d.reply as OrderReply.Texto?)?.corpo

        private fun ctx(): OrderTurnContext {
            val agora = Instant.parse("2026-12-25T$hora:00-03:00")
            val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 660, 660, 840) } }
            val loja: LojaNoTurno = ajuste(SampleRestaurante.loja(cardapio, agora).copy(casa = casaNoTurno(cardapio, turnos, casa, agora, SampleRestaurante.FUSO)))
            return AdegaTestFixture.context(customer = cliente, openOrders = abertos, now = agora.toEpochMilli()).copy(
                loja = loja,
                closedNoticeDelivered = avisoSaiu,
                cancelado = cancelado,
                pixCancelado = pixCancelado,
                timedOut = venceu,
                ultimoErro = ultimoErro,
            )
        }

        fun diz(vararg falas: String): Papo {
            for (f in falas) vai(OrderInput(f, MediaKind.TEXT))
            return this
        }
        fun manda(tipo: MediaKind) = vai(OrderInput("", tipo))
        fun legenda(texto: String) = vai(OrderInput(texto, MediaKind.IMAGE_WITH_CAPTION))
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
        val antes = Papo("13:50").diz("oi", "1", "1", "2", "1", "1", "pronto"); antes.casa = CasaAgora(pausa = Pausa.AteEuVoltar)
        antes.diz("1"); assertEquals("fechar o carrinho na pausa também continua", Parte.RECEBER, antes.s.pedido.parte)
    }

    @Test fun audioComACasaFechadaNaoContaComoErro() {
        val p = Papo("20:00").diz("oi"); assertTrue(p.fala, p.fala!!.startsWith("Estamos fechados agora."))
        repeat(4) {
            p.manda(MediaKind.AUDIO); assertNull(p.fala); assertEquals(OrderStep.START, p.s.step); assertEquals(0, p.s.invalidCount)
            assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), p.d.effects)
        }
    }

    /** O aviso saiu com o celular horas adiantado; corrigido o relógio, a casa fechada ficava muda até lá. */
    @Test fun relogioCorrigidoNaoCalaOAvisoDeFechada() {
        val p = Papo("23:30").diz("oi"); assertTrue(p.fala, p.fala!!.startsWith("Estamos fechados agora."))
        p.hora = "20:00"; p.diz("oi"); assertTrue("${p.fala}", p.fala.orEmpty().startsWith("Estamos fechados agora."))
        p.hora = "20:30"; p.diz("oi"); assertNull("dentro da janela não repete", p.fala)
        p.hora = "20:25"; p.diz("oi"); assertNull("acerto de minutos não repete", p.fala)
        p.hora = "21:01"; p.diz("oi"); assertTrue("${p.fala}", p.fala.orEmpty().startsWith("Estamos fechados agora."))
    }

    /** Antes o áudio sumia: as boas-vindas pediam o nome e não diziam que o robô não ouve. */
    @Test fun clienteNovoQueMandaAudioSabeQueORoboNaoOuve() {
        val p = Papo("12:00", cliente = AdegaTestFixture.newCustomer()); p.manda(MediaKind.AUDIO)
        assertTrue(p.fala, "áudio" in p.fala!!); assertTrue(p.fala, "nome" in p.fala!!); assertEquals(OrderStep.ASK_NAME, p.s.step)
    }

    @Test fun depoisDeVoltarDaPausaOFimDosQuinzeMinutosEDito() {
        val p = naEntrega().diz("2", "1"); assertEquals(Parte.RESUMO, p.s.pedido.parte); p.hora = "14:05"; p.casa = CasaAgora(pausa = Pausa.AteEuVoltar); p.diz("1"); assertTrue(p.fala, "fechados" in p.fala.orEmpty())
        p.casa = CasaAgora(); p.hora = "14:08"; p.diz("oi", "1"); assertTrue("voltou a atender", p.fala != null)
        p.hora = "14:16"; p.diz("1"); assertTrue("ficou mudo", p.fala.orEmpty().contains("Estamos fechados agora."))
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
        assertTrue(atrasado.fala, "Passou da hora prevista." in atrasado.fala!!); assertTrue(atrasado.fala, "Avisei a casa" in atrasado.fala!!); chamouACasa("atrasado", atrasado)
        val montando = naEntrega().apply { abertos = atrasado.abertos.map { it.copy(createdAt = MEIO_DIA + 3_600_000L) } }.diz("meu pedido")
        assertEquals("no meio de outro pedido a conversa segue", OrderStep.PEDIDO, montando.s.step); assertTrue(montando.fala, "mande *falar com a casa*" in montando.fala!!)
        assertTrue(montando.d.effects.isEmpty())
        chamouACasa("saiu e não chegou", pergunta("11:50", OrderStatus.OUT_FOR_DELIVERY))
        val aCaminho = pergunta("12:30", OrderStatus.OUT_FOR_DELIVERY)
        assertTrue(aCaminho.fala, "Saiu para entrega." in aCaminho.fala!!); assertTrue(aCaminho.d.effects.isEmpty())
        // Pronto para retirar espera pelo cliente, e não pela casa.
        val pronto = depoisDoPedido().apply {
            abertos = abertos.map { it.copy(status = OrderStatus.OUT_FOR_DELIVERY, recebimento = Recebimento.RETIRADA, previsaoAte = MEIO_DIA - 600_000L) }
        }.diz("cadê meu pedido?")
        assertFalse(pronto.fala, "hora prevista" in pronto.fala!!); assertTrue(pronto.d.effects.isEmpty())
    }

    /** O "oi" com a casa em pausa leva a conversa ao começo, e o recado seguinte sumia sem ninguém ler. */
    @Test fun recadoDoPedidoComACasaEmPausaChegaNela() {
        fun emPausa() = depoisDoPedido().apply { casa = CasaAgora(pausa = Pausa.AteEuVoltar) }.diz("oi").also { assertEquals(OrderStep.START, it.s.step) }
        for (fala in listOf("pode deixar na portaria", "manda talher", "o interfone está quebrado")) chamouACasa(fala, emPausa().diz(fala))
        for (fala in listOf("boa noite", "tudo bem?", "ok obrigada", "oi", "vocês abrem amanhã?", "o mesmo de sempre")) assertTrue(fala, emPausa().diz(fala).d.effects.isEmpty())
        val semPedido = Papo("12:00").apply { casa = CasaAgora(pausa = Pausa.AteEuVoltar) }.diz("oi", "pode deixar na portaria")
        assertTrue("sem pedido não há o que avisar", semPedido.d.effects.isEmpty())
    }

    /** Passadas 2 horas, ou devolvida pela casa, a conversa está no começo; o recado do pedido aberto recebia só o menu. */
    @Test fun recadoComAConversaNoComecoChegaACasa() {
        fun noComeco() = depoisDoPedido().apply { s = OrderConversationState(orderKey = "k0") }
        for (fala in listOf("tira a cebola, por favor", "tira o tomate também", "manda talher por favor", "pode deixar na portaria", "leva troco pra 100")) chamouACasa(fala, noComeco().diz(fala))
        for (fala in listOf("oi", "boa noite", "quero fazer outro pedido", "vocês aceitam cartão?", "uma marmita")) assertTrue(fala, noComeco().diz(fala).d.effects.isEmpty())
        assertEquals("o menu também entende", OrderStep.PEDIDO, noComeco().diz("oi", "quero fazer outro pedido").s.step)
    }

    /** A mudança vinha junto de "já paguei" ou "vai demorar?", e o robô respondia só a situação do pedido. */
    @Test fun mudancaJuntoDeOutraPerguntaChegaACasa() {
        for (fala in listOf("Já paguei, troca o endereço pra Rua Nova, 50", "Vai demorar? Dá tempo de tirar a cebola?", "Já saiu? Esqueci de pedir uma coca", "quero pedir pra tirar a cebola", "pode retirar a cebola?")) {
            chamouACasa(fala, depoisDoPedido().diz(fala)); chamouACasa("no menu: $fala", depoisDoPedido().diz("oi", fala))
        }
    }

    /** "Aceita cartão?", a resposta, e "obrigada": antes vinha "Não entendi". A tela volta igual, e um laço de cortesia tem fim. */
    @Test fun agradecerNoMeioRepeteATelaSemDizerQueNaoEntendeu() {
        for ((nome, papo) in listOf("menu" to Papo("12:00").diz("oi"), "montagem" to Papo("12:00").diz("oi", "1", "1"), "entrega" to naEntrega())) {
            val parte = papo.s.pedido.parte; val passo = papo.s.step
            papo.diz("aceita cartão?", "muito obrigada!")
            assertFalse("$nome: ${papo.fala}", "entendi" in papo.fala!!); assertTrue("$nome: ${papo.fala}", "1" in papo.fala!!)
            assertEquals(nome, parte, papo.s.pedido.parte); assertEquals(nome, passo, papo.s.step); assertEquals(nome, 0, papo.s.invalidCount)
            repeat(6) { if (papo.s.step == passo) papo.diz("obrigada") }
            assertTrue("$nome: com o teto cheio volta a contar como erro", papo.s.invalidCount > 0 || papo.s.step != passo)
        }
        val resumo = naEntrega().diz("2", "1"); assertEquals(Parte.RESUMO, resumo.s.pedido.parte); resumo.diz("certo, obrigada")
        assertTrue(resumo.fala, "Falta confirmar o pedido: mande 1." in resumo.fala!!); assertTrue(resumo.fala, "1 Confirmar" in resumo.fala!!)
        assertEquals("agradecer não confirma", Parte.RESUMO, resumo.s.pedido.parte)
        assertTrue(soAgradece("ok obrigada")); assertFalse("pode ser resposta", soAgradece("ok")); assertFalse(soAgradece("obrigada quero uma coca"))
    }

    /** "Avisei a casa" e, resolvido, "ok, obrigado": com a conversa devolvida, a resposta era o menu inteiro. */
    @Test fun agradecerComAConversaNoComecoNaoTrazOMenu() {
        val p = depoisDoPedido().apply { s = OrderConversationState(orderKey = "k0") }.diz("ok, obrigado!"); assertNull(p.fala); assertTrue(p.d.effects.isEmpty())
        assertTrue("sem pedido, o menu ajuda", "1 Fazer pedido" in Papo("12:00").diz("obrigado").fala!!)
        // O segundo pedido, largado no endereço, já venceu: agradecer não pode trazê-lo de volta para a mensagem seguinte.
        val velho = naEntrega().apply { abertos = p.abertos; venceu = true }.diz("obrigado"); assertNull(velho.fala)
        assertEquals(OrderStep.START, velho.s.step); assertTrue(velho.s.pedido.montagem.carrinho.isEmpty())
    }

    /** O pino mandado mais tarde virava "vai junto com o endereço", e ninguém ficava sabendo. */
    @Test fun localizacaoMaisTardeAindaEhDoPedidoAberto() {
        for (passo in listOf(OrderStep.MAIN_MENU, OrderStep.START)) for (hora in listOf("12:00", "20:00")) {
            val p = depoisDoPedido().apply { s = OrderConversationState(step = passo, orderKey = "k0"); this.hora = hora }.manda(MediaKind.LOCATION)
            assertEquals("$passo $hora", "Recebi sua localização para o pedido #14. A casa vai ver por aqui.", p.fala)
            assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA), OrderEffect.MarkOrderLocationPin(p.abertos.single().id)), p.d.effects)
        }
    }

    @Test fun legendaDaFotoTambemEhRecado() {
        val pix = depoisDoPedido().apply { abertos = abertos.map { it.copy(paymentMethod = PaymentMethod.PIX) } }.legenda("📷 segue o pix, e sem cebola por favor")
        assertEquals(OrderStep.HANDOFF, pix.s.step); assertEquals(listOf(AttentionReason.PIX_RECEIPT, AttentionReason.HUMAN).map { OrderEffect.MarkAttention(it) }, pix.d.effects)
        val so = depoisDoPedido().apply { abertos = abertos.map { it.copy(paymentMethod = PaymentMethod.PIX) } }.legenda("📷 segue o pix"); assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)), so.d.effects)
        chamouACasa("foto da comida", depoisDoPedido().apply { abertos = abertos.map { it.copy(paymentMethod = PaymentMethod.CASH) } }.legenda("📷 olha como chegou fria"))
    }

    @Test fun comidaQueChegouRuimChamaACasa() {
        for (fala in listOf("a marmita chegou fria", "veio tudo frio", "chegou sem a coca", "o frango está cru", "a pizza veio toda queimada")) chamouACasa(fala, depoisDoPedido().diz("oi", fala))
        chamouACasa("montando outro", naEntrega().diz("a de ontem chegou fria"))
    }

    /** Entrou em "Entregar" ou em "com troco" por engano: o 0 voltava ao menu, mas a escolha errada continuava. */
    @Test fun zeroSoltaAEscolhaQueNaoChegouAoFim() {
        assertEquals(Parte.RECEBER, naEntrega().diz("1", "0", "1", "1").s.pedido.parte)
        val p = naEntrega().diz("2"); val troco = p.fala!!.lines().first { "troco" in it.lowercase() && "sem" !in it.lowercase() }.substringBefore(' ')
        p.diz(troco); assertEquals(Parte.TROCO, p.s.pedido.parte)
        p.diz("0", "1", "1"); assertEquals(p.fala, Parte.PAGAMENTO, p.s.pedido.parte); assertEquals("a retirada fica", Recebimento.RETIRADA, p.s.pedido.recebimento)
    }

    @Test fun observacaoEmFormaDePerguntaEhGravada() {
        for (fala in listOf("Pode entregar na portaria?", "Pode retirar a cebola?")) {
            val p = naEntrega().diz("2", "1"); assertEquals(Parte.RESUMO, p.s.pedido.parte)
            p.diz("2"); assertEquals(Parte.OBSERVACAO, p.s.pedido.parte); p.diz(fala)
            assertEquals(fala, p.s.pedido.observacao); assertEquals(Parte.RESUMO, p.s.pedido.parte)
        }
    }

    @Test fun pedidoEsquecidoDeOutroDiaNaoEhMaisAssunto() {
        val p = depoisDoPedido().apply { abertos = abertos.map { it.copy(createdAt = MEIO_DIA - 13 * 3_600_000L) }; s = OrderConversationState(orderKey = "k0") }
        p.diz("cadê meu pedido?"); assertFalse(p.fala, "#14" in p.fala!!)
        p.diz("obrigado"); assertFalse("a casa não é chamada por ele", p.d.effects.contains(OrderEffect.MarkAttention(AttentionReason.HUMAN)))
    }

    @Test fun cancelarEReclamarChamamACasa() {
        for (fala in listOf("quero cancelar", "veio errado", "faltou a coca", "não chegou ainda")) {
            val p = depoisDoPedido().diz(fala)
            chamouACasa(fala, p)
        }
    }

    /** Só com a conversa entregue à casa a resposta sai e o aviso toca: marcar atenção sozinho não avisa ninguém. */
    private fun chamouACasa(fala: String, p: Papo) {
        assertEquals(fala, OrderStep.HANDOFF, p.s.step); assertEquals(fala, listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects)
    }

    private fun canceladoPelaCasa(pagamento: PaymentMethod = PaymentMethod.PIX, haMinutos: Long = 10) = Papo("12:00").apply {
        cancelado = AdegaTestFixture.sampleOrder(orderNumber = 14, status = OrderStatus.CANCELLED, paymentMethod = pagamento, createdAt = MEIO_DIA - 86_000_000L).copy(cancelledAt = MEIO_DIA - haMinutos * 60_000L)
        s = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "gravado")
    }

    @Test fun quemPagouUmPedidoCanceladoFalaComACasa() {
        for (fala in listOf("já fiz o pix", "quero meu dinheiro de volta", "sim", "vocês vão devolver?", "paguei")) chamouACasa(fala, canceladoPelaCasa().diz(fala))
        for (fala in listOf("tem como mandar o pix de volta?", "vocês têm que mandar meu dinheiro de volta", "qual o prazo pra cair meu pix?", "quero pedir meu dinheiro de volta")) {
            chamouACasa(fala, canceladoPelaCasa(haMinutos = 300).apply { s = OrderConversationState(orderKey = "k0") }.diz(fala))
        }
        for (fala in listOf("vocês aceitam pix?", "outro pedido, pago no pix")) assertTrue(fala, OrderStep.HANDOFF != canceladoPelaCasa().diz(fala).s.step)
        val horasDepois = canceladoPelaCasa(haMinutos = 600).apply { s = OrderConversationState(orderKey = "k0") }
        chamouACasa("pix, horas depois", horasDepois.diz("e o meu pix?"))
        val foto = canceladoPelaCasa().manda(MediaKind.IMAGE); chamouACasa("foto", foto)
        assertEquals("Recebi sua imagem. O pedido #14 foi cancelado, e avisei a casa para conferir o Pix.\n\nPara fazer outro pedido, mande 0.", foto.fala)
        chamouACasa("dinheiro também tem dúvida", canceladoPelaCasa(PaymentMethod.CASH).diz("por que cancelou?"))
        assertTrue(canceladoPelaCasa().diz("meu pedido").fala!!.startsWith("O pedido #14 foi cancelado."))
    }

    /** Dois pedidos, um recusado no Pix: "sim" é a resposta ao recado da casa. Se o recusado é o mais antigo, a conversa nem sabe dele. */
    @Test fun simDepoisDeUmDosDoisPedidosRecusadoChegaACasa() {
        val aberto = depoisDoPedido().abertos
        chamouACasa("recusado o mais novo", canceladoPelaCasa().apply { abertos = aberto }.diz("sim"))
        chamouACasa("recusado o mais antigo", depoisDoPedido().diz("sim"))
        val agora = depoisDoPedido().apply { abertos = abertos.map { it.copy(createdAt = MEIO_DIA - 10_000L) } }.diz("sim")
        assertNull("o sim repetido da confirmação não pede resposta", agora.fala); assertEquals(OrderStep.COMPLETE, agora.s.step)
    }

    /** A casa cancelou o Pix #14 e ele já pediu de novo, ou está pedindo: o dinheiro do primeiro continua com uma pessoa. */
    @Test fun pixCanceladoContinuaSendoAssuntoComPedidoNovo() {
        val pix = canceladoPelaCasa().cancelado!!
        val outro = depoisDoPedido().abertos.map { it.copy(orderNumber = 15, paymentMethod = PaymentMethod.CARD) }
        fun comOutro() = depoisDoPedido().apply { abertos = outro; pixCancelado = pix }
        for (fala in listOf("já paguei", "mandei o comprovante", "cadê meu pix de volta?")) chamouACasa(fala, comOutro().diz(fala))
        val foto = comOutro().manda(MediaKind.IMAGE); chamouACasa("comprovante", foto); assertTrue(foto.fala, "#14" in foto.fala!!)
        assertTrue("cadê? é do pedido novo", "#15" in comOutro().diz("cadê meu pedido?").fala!!)
        // O pedido novo já foi entregue: "paguei" continua sendo do Pix que a casa cancelou.
        chamouACasa("com o outro entregue", depoisDoPedido().apply { abertos = emptyList(); pixCancelado = pix }.diz("paguei"))
        for (fala in listOf("já fiz o pix", "paguei", "já fiz o pix desse pedido", "já mandei o pix no número de vocês", "já transferi, meu nome é Ana", "fiz o pix agora", "mandei o pix")) chamouACasa("montando: $fala", naEntrega().apply { pixCancelado = pix }.diz(fala))
        val montando = naEntrega().apply { pixCancelado = pix }.manda(MediaKind.IMAGE); chamouACasa("montando: foto", montando)
        // Com outro Pix aberto o pagamento pode ser dos dois: chama a casa sem dizer o número do cancelado.
        val dois = naEntrega().apply { abertos = outro.map { it.copy(paymentMethod = PaymentMethod.PIX, createdAt = MEIO_DIA + 3_600_000L) }; pixCancelado = pix }
        dois.diz("já paguei"); chamouACasa("dois Pix", dois); assertFalse(dois.fala, "#${pix.orderNumber}" in dois.fala!!)
        val rua = naEntrega().apply { pixCancelado = pix }.diz("1", "1", "já mandei a localização, casa 12")
        assertEquals("não é pagamento", OrderStep.PEDIDO, rua.s.step)
        assertEquals("o pedido começado fica guardado", 1, montando.s.pedido.montagem.carrinho.size)
        assertEquals("sem Pix cancelado, foto no meio do pedido não para o robô", OrderStep.PEDIDO, naEntrega().manda(MediaKind.IMAGE).s.step)
        for (chave in listOf("11999998888", "123.456.789-00")) chamouACasa(chave, canceladoPelaCasa().diz(chave))
        assertEquals("número curto ainda é menu", OrderStep.MAIN_MENU, canceladoPelaCasa().diz("1").s.step)
    }

    @Test fun depoisDoCanceladoAindaDaParaPedir() {
        for (fala in listOf("oi", "0", "1", "quero fazer outro pedido")) assertTrue(fala, "1 Fazer pedido" in canceladoPelaCasa().diz(fala).fala!!)
        val outroDia = canceladoPelaCasa(haMinutos = 300).apply { s = OrderConversationState(orderKey = "k0") }
        assertTrue("1 Fazer pedido" in outroDia.diz("quero uma marmita").fala!!)
        assertEquals("foto sem Pix é só foto", OrderStep.MAIN_MENU, canceladoPelaCasa(PaymentMethod.CASH).diz("oi").manda(MediaKind.IMAGE).s.step)
    }

    @Test fun recadoDeEntregaNaoViraPerguntaDePrazo() {
        for (fala in listOf("quando chegar buzina que o interfone quebrou", "a casa fica atrás do mercado", "é pra pagar no cartão")) chamouACasa(fala, depoisDoPedido().diz(fala))
        assertNull(depoisDoPedido().diz("ok, estou no aguardo").fala)
    }

    @Test fun cancelarMontandoOSegundoNaoCancelaOPrimeiro() {
        val p = naEntrega().apply { abertos = depoisDoPedido().abertos }.diz("cancelar o pedido")
        assertTrue(p.fala, "O pedido #14 continua com a casa." in p.fala!!); assertFalse(p.fala, "nada foi enviado" in p.fala!!); assertTrue(p.s.pedido.montagem.carrinho.isEmpty())
    }

    @Test fun figurinhaNaoTocaOCelularDaCasa() {
        val saudou = Papo("12:00").diz("oi", "boa tarde", "tudo bem?")
        assertTrue(saudou.fala, "1 Fazer pedido" in saudou.fala!!); assertFalse("saudação não é erro", "Não entendi" in saudou.fala!!)
        assertEquals(0, saudou.s.invalidCount)
        val p = Papo("12:00").diz("oi").manda(MediaKind.STICKER)
        assertTrue(p.fala, p.fala!!.startsWith(TextosDaCasa.FIGURINHA + "\n\n1 Fazer pedido")); assertTrue(p.d.effects.isEmpty())
        p.manda(MediaKind.STICKER); chamouACasa("terceira seguida", p.manda(MediaKind.STICKER))
        assertNull("figurinha de obrigado depois do pedido", Papo("12:00").apply { s = s.copy(step = OrderStep.COMPLETE) }.manda(MediaKind.STICKER).fala)
    }

    @Test fun menuEntendeAOpcaoEmPalavras() {
        for (fala in listOf("quero ver o cardápio", "quero uma marmita", "Fazer pedido")) assertEquals(fala, OrderStep.PEDIDO, Papo("12:00").diz("oi", fala).s.step)
        chamouACasa("pessoa", Papo("12:00").diz("oi", "queria falar com alguém"))
        assertTrue(Papo("12:00").diz("oi", "repetir").fala!!.startsWith("Ainda não tenho um pedido seu"))
    }

    @Test fun naoQueroMaisNaoApagaOPedido() {
        val p = naEntrega().diz("não quero mais"); assertTrue("o carrinho sumiu", p.s.pedido.montagem.carrinho.isNotEmpty())
        val c = naEntrega().diz("cancelar"); assertTrue(c.s.pedido.montagem.carrinho.isEmpty())
    }

    @Test fun zeroNoEnderecoDeixaEscolherDeNovoComoReceber() {
        val p = naEntrega().diz("1", "1"); assertEquals(Parte.ENDERECO, p.s.pedido.parte)
        p.diz("0"); assertNull(p.s.pedido.recebimento); assertNull(p.s.pedido.bairroId); assertTrue(p.s.pedido.montagem.carrinho.isNotEmpty())
    }

    @Test fun duvidaFixaERespondidaSemContarErro() {
        val p = Papo("12:00").diz("oi", "vocês aceitam cartão?")
        assertTrue(p.fala, p.fala!!.startsWith("Aceitamos Pix, cartão e dinheiro.\n\n1 Fazer pedido")); assertEquals(0, p.s.invalidCount)
        assertTrue("logo na primeira mensagem", Papo("12:00").diz("vocês entregam?").fala!!.startsWith("Entregamos em "))
        val meio = naEntrega().diz("qual a taxa?"); assertEquals(Parte.RECEBER, meio.s.pedido.parte); assertTrue(meio.fala, meio.fala!!.startsWith("Entregamos em "))
        val ok = naEntrega().diz("1", "1", "Rua das Flores, 120, bairro Centro, ok?"); assertTrue(ok.fala, ok.s.pedido.parte != Parte.ENDERECO)
        val pagar = naEntrega().diz("2", "dinheiro"); assertEquals(Parte.PAGAMENTO, pagar.s.pedido.parte); assertFalse(pagar.fala, pagar.fala!!.startsWith("Aceitamos "))
        val rua = naEntrega().diz("1", "1", "aceita cartão?"); assertEquals("pergunta não vira endereço", Parte.ENDERECO, rua.s.pedido.parte); assertTrue(rua.fala, rua.fala!!.startsWith("Aceitamos "))
        val novo = Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("vocês entregam?")
        assertTrue(novo.fala, Regex("Olá! Aqui é .*\n\nEntregamos em .*\n\nUsamos seu nome.*Qual é o seu nome\\?\\*", RegexOption.DOT_MATCHES_ALL).matches(novo.fala!!))
        novo.diz("aceita pix?"); assertEquals("Aceitamos Pix, cartão e dinheiro.\n\n*Qual é o seu nome?*", novo.fala)
        novo.diz("onde fica?", "até que horas?"); assertEquals("dúvida não é erro", OrderStep.ASK_NAME, novo.s.step); assertEquals(OrderStep.PEDIDO, novo.diz("Ana").s.step)
    }

    @Test fun horaMarcadaNaoFicaNoAr() {
        val menu = Papo("12:00").diz("quero uma marmita pra 13h30"); assertTrue(menu.fala, menu.fala!!.startsWith(TextosDaCasa.OUTRA_HORA)); assertTrue(menu.d.effects.isEmpty())
        val pedindo = Papo("12:00").diz("oi", "quero uma marmita pra mais tarde"); assertEquals(OrderStep.PEDIDO, pedindo.s.step); assertTrue(pedindo.fala, TextosDaCasa.OUTRA_HORA in pedindo.fala!!)
        chamouACasa("e a frase ensinada funciona", pedindo.diz("falar com a casa"))
    }

    @Test fun outroRoboFalandoDeHorarioNaoViraLaco() {
        val p = Papo("12:00").diz("oi"); var vezes = 0
        while (p.s.step != OrderStep.HANDOFF) { p.diz("Nosso horário de funcionamento é das 8h às 18h."); assertTrue("para sozinho", vezes++ < 12) }
    }

    @Test fun palavraDeComidaNaoViraNome() {
        for (fala in listOf("marmita", "Pizza grande", "tem açaí?", "pronto", "quanto é a marmita")) {
            val p = Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("oi").diz(fala); assertEquals(fala, OrderStep.ASK_NAME, p.s.step); assertEquals(TextosDaCasa.NOME_RUIM, p.fala)
        }
    }

    @Test fun recadoDepoisDoPedidoVaiParaACasa() {
        val p = depoisDoPedido().diz("esqueci de falar, é sem cebola")
        assertEquals("Avisei a casa para ler sua mensagem sobre o pedido #14.\n\nPara fazer outro pedido, mande 0.", p.fala)
        chamouACasa("recado", p)
        assertNull("não repete", p.diz("e manda talher por favor").fala)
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
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA), OrderEffect.MarkOrderLocationPin(aberto.id)), p.d.effects)
        assertEquals(OrderStep.COMPLETE, p.s.step)
        assertTrue("chave do pedido gravado nunca segue adiante", p.s.orderKey != "gravado")
        assertFalse("não contamina pedido futuro com temLocalizacao", p.s.pedido.temLocalizacao)
        assertEquals(0, p.s.invalidCount)
        assertFalse(p.d.unrecognizedInput)

        // Mesmo se a casa fechar logo depois de confirmar, o pino ainda avisa a casa e marca o pedido de entrega.
        p.hora = "20:00"
        p.manda(MediaKind.LOCATION)
        assertEquals("Recebi sua localização para o pedido #14. A casa vai ver por aqui.", p.fala)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA), OrderEffect.MarkOrderLocationPin(aberto.id)), p.d.effects)

        // Contraexemplo: pedido de retirada nunca recebe MarkOrderLocationPin.
        val retirada = Papo("12:00").apply {
            abertos = listOf(aberto.copy(recebimento = Recebimento.RETIRADA))
            s = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "gravado")
        }.manda(MediaKind.LOCATION)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), retirada.d.effects)
    }

    /** No menu com pedido aberto, correções de endereço e recados vão para a casa; opções do menu e novo pedido seguem normais. */
    @Test fun correcaoERecadoNoMenuComPedidoAbertoVaoParaACasa() {
        fun noMenuComPedido() = Papo("12:00", cardapio = SampleRestaurante.cardapio("pizza")).apply {
            abertos = listOf(AdegaTestFixture.sampleOrder(orderNumber = 14, status = OrderStatus.ACCEPTED, createdAt = MEIO_DIA - 1_800_000L))
            s = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "k0")
        }

        for (fala in listOf(
            "errei o número, é 125",
            "o endereço certo é Rua Nova, 45",
            "passei o endereço errado, é 125",
            "o endereço novo é Rua Nova, 45",
            "pode deixar na portaria",
            "pode deixar com o vizinho",
        )) {
            val p = noMenuComPedido().diz(fala)
            assertEquals(fala, TextosDaCasa.recado(14), p.fala)
            chamouACasa(fala, p)
        }

        // "Endereço errado" junto de "outro pedido" ou "o mesmo" ainda chama a casa, no menu e logo depois de confirmar.
        for (fala in listOf("passei o endereço errado, quero fazer outro pedido", "mandei o mesmo endereço errado da outra vez")) {
            chamouACasa("menu: $fala", noMenuComPedido().diz(fala))
            chamouACasa("completo: $fala", noMenuComPedido().apply { s = s.copy(step = OrderStep.COMPLETE) }.diz(fala))
        }
        // Falar com o menu, ou "errei" sem dizer o quê, não para o robô.
        for (fala in listOf("1 por favor", "pode ser o 1", "bom dia pessoal", "errei")) {
            assertTrue(fala, noMenuComPedido().diz(fala).d.effects.isEmpty())
        }

        // Contraexemplos: números do menu, saudação, agradecimento, pedido pelo nome do cardápio e dúvida da casa continuam como hoje.
        val um = noMenuComPedido().diz("1")
        assertEquals(OrderStep.PEDIDO, um.s.step); assertTrue(um.d.effects.isEmpty())

        val oi = noMenuComPedido().diz("oi")
        assertEquals(OrderStep.MAIN_MENU, oi.s.step); assertTrue(oi.fala, "1 Fazer pedido" in oi.fala!!); assertTrue(oi.d.effects.isEmpty())

        val obrigada = noMenuComPedido().diz("obrigada")
        assertNull("agradecimento no menu com pedido aberto continua calado", obrigada.fala); assertTrue(obrigada.d.effects.isEmpty())

        val pizza = noMenuComPedido().diz("quero uma pizza")
        assertEquals("nome do cardápio abre outro pedido", OrderStep.PEDIDO, pizza.s.step); assertTrue(pizza.d.effects.isEmpty())

        val duvida = noMenuComPedido().diz("vocês aceitam cartão?")
        assertEquals(OrderStep.MAIN_MENU, duvida.s.step); assertTrue(duvida.fala, "Aceitamos " in duvida.fala!!); assertTrue(duvida.d.effects.isEmpty())

        val veioErrado = noMenuComPedido().diz("meu pedido veio errado")
        assertEquals(TextosDaCasa.PESSOA, veioErrado.fala); chamouACasa("veio errado", veioErrado)

        // Quem já começou OUTRO pedido (carrinho preenchido no menu) não é desviado para recado.
        val outro = naEntrega().apply { abertos = noMenuComPedido().abertos }.diz("0")
        assertEquals(OrderStep.MAIN_MENU, outro.s.step); assertTrue(outro.s.pedido.montagem.carrinho.isNotEmpty())
        val segue = outro.diz("1")
        assertEquals(OrderStep.PEDIDO, segue.s.step); assertTrue(segue.d.effects.isEmpty())
    }

    private val passosComPedidoFeito = listOf(OrderStep.MAIN_MENU, OrderStep.START, OrderStep.COMPLETE)

    private fun pedidoFeito(passo: OrderStep, recebimento: Recebimento) = depoisDoPedido().apply {
        abertos = abertos.map { it.copy(recebimento = recebimento) }; s = OrderConversationState(step = passo, orderKey = "k0")
    }

    @Test fun comEntregaAbertaAvisarQueVaiBuscarChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf("vou buscar aí", "posso retirar?", "vou passar aí pra pegar", "prefiro buscar")) {
            val p = pedidoFeito(passo, Recebimento.ENTREGA).diz(fala)
            assertEquals("$passo $fala", TextosDaCasa.recado(14), p.fala); chamouACasa("$passo $fala", p)
        }
        for (fala in listOf("qual a taxa de entrega?", "entrega no Centro?", "onde fica?", "vocês entregam?", "quero fazer um pedido pra retirar", "quero 2 marmitas pra buscar")) {
            assertTrue(fala, pedidoFeito(OrderStep.MAIN_MENU, Recebimento.ENTREGA).diz(fala).d.effects.isEmpty())
        }
    }

    @Test fun comRetiradaAbertaBuscarMostraASituacaoEPedirEntregaChamaACasa() {
        for (passo in passosComPedidoFeito) {
            for (fala in listOf("já posso ir buscar?", "posso buscar?", "vou buscar")) {
                val p = pedidoFeito(passo, Recebimento.RETIRADA).diz(fala)
                assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("*Pedido #14*\nEm preparo.")); assertTrue("$passo $fala", p.d.effects.isEmpty())
            }
            for (fala in listOf("pode entregar aqui em casa?", "manda entregar")) {
                val p = pedidoFeito(passo, Recebimento.RETIRADA).diz(fala)
                assertEquals("$passo $fala", TextosDaCasa.recado(14), p.fala); chamouACasa("$passo $fala", p)
            }
        }
        // O recado junto do "vou buscar" não pode ser engolido pela situação.
        chamouACasa("com recado", pedidoFeito(OrderStep.COMPLETE, Recebimento.RETIRADA).diz("vou buscar, separa talher"))
    }

    @Test fun comDoisPedidosSoChamaSeNenhumForDoJeitoFalado() {
        fun dois(a: Recebimento, b: Recebimento) = pedidoFeito(OrderStep.MAIN_MENU, a).apply {
            abertos = abertos + AdegaTestFixture.sampleOrder(orderNumber = 15, status = OrderStatus.ACCEPTED, createdAt = MEIO_DIA - 600_000L).copy(recebimento = b)
        }
        val um = dois(Recebimento.ENTREGA, Recebimento.RETIRADA).diz("vou buscar"); assertTrue(um.d.effects.isEmpty()); assertTrue(um.fala, "#15" in um.fala!!)
        chamouACasa("as duas de entrega", dois(Recebimento.ENTREGA, Recebimento.ENTREGA).diz("vou buscar"))
        chamouACasa("as duas de retirada", dois(Recebimento.RETIRADA, Recebimento.RETIRADA).diz("manda entregar"))
    }

    @Test fun pedidoQueJaSaiuOuFoiEntregueSegueARegraDoRecado() {
        val saiu = pedidoFeito(OrderStep.MAIN_MENU, Recebimento.ENTREGA).apply { abertos = abertos.map { it.copy(status = OrderStatus.OUT_FOR_DELIVERY) } }.diz("vou buscar")
        chamouACasa("saiu", saiu)
        val entregue = pedidoFeito(OrderStep.MAIN_MENU, Recebimento.ENTREGA).apply { abertos = emptyList() }.diz("vou buscar")
        assertTrue(entregue.d.effects.isEmpty())
    }

    @Test fun noMeioDoPedidoNovoVouBuscarEscolheARetirada() {
        val p = naEntrega().apply { abertos = depoisDoPedido().abertos }.diz("vou buscar")
        assertEquals(Parte.PAGAMENTO, p.s.pedido.parte); assertEquals(Recebimento.RETIRADA, p.s.pedido.recebimento); assertTrue(p.d.effects.isEmpty())
        val menu = naEntrega().apply { abertos = depoisDoPedido().abertos }.diz("0", "vou buscar")
        assertTrue("menu com carrinho", menu.d.effects.isEmpty())
    }

    @Test fun semRetiradaVouBuscarContaComoNaoEntendido() {
        val p = Papo("13:50").apply { ajuste = { it.copy(retirada = null) } }.diz("oi", "1", "1", "2", "1", "1", "pronto", "1")
        assertEquals(Parte.BAIRRO, p.s.pedido.parte)
        p.diz("vou buscar"); assertEquals(Parte.BAIRRO, p.s.pedido.parte); assertEquals(1, p.s.invalidCount)
        assertTrue(p.fala, TextosDaCasa.SEM_RETIRADA in p.fala!!); assertFalse(p.fala, "Não achei" in p.fala!!)
        p.diz("posso retirar aí?"); assertTrue(p.fala, TextosDaCasa.SEM_RETIRADA in p.fala!!); assertFalse(p.fala, "Ficamos em" in p.fala!!)
        p.diz("1"); assertEquals(Parte.ENDERECO, p.s.pedido.parte)
        p.diz("vou buscar"); assertEquals(Parte.ENDERECO, p.s.pedido.parte); assertNull(p.s.pedido.endereco); assertEquals(1, p.s.invalidCount)
        assertNull("o balão seguinte não cola no vou buscar", p.s.balao)
    }

    @Test fun boasVindasDeCasaSemEntrega() {
        fun novo() = Papo("12:00", cliente = AdegaTestFixture.newCustomer())
        assertTrue("só para a entrega" in novo().diz("oi").fala!!)
        for (sem in listOf<(LojaNoTurno) -> LojaNoTurno>({ it.copy(entrega = null) }, { it.copy(bairros = emptyList()) })) {
            val fala = novo().apply { ajuste = sem }.diz("oi").fala!!
            assertTrue(fala, "só para retirar na casa" in fala); assertTrue("o endereço fica avisado", "endereço só se ele for para entrega" in fala)
        }
    }

    @Test fun falarComACasaComPontuacaoChamaPessoa() {
        val p = Papo("12:00").diz("*Falar com a casa!*")
        assertEquals(OrderStep.HANDOFF, p.s.step)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects)
    }

    /** Pedido inteiro numa frase abre o cardápio no menu e conta erro na montagem; dúvidas e recados seguem como hoje. */
    @Test fun pedidoInteiroNumaMensagemNoMenuENaMontagem() {
        val frase = "quero 2 marmitas de frango, rua das flores 120, pix"

        // No menu: abre o cardápio (PEDIDO) em vez de responder "Aceitamos Pix...".
        val noMenu = Papo("12:00").diz("oi", frase)
        assertEquals(OrderStep.PEDIDO, noMenu.s.step)
        assertFalse(noMenu.fala.orEmpty(), "Aceitamos " in noMenu.fala.orEmpty())

        // Na primeira mensagem: o menu de sempre, sem "Aceitamos Pix..." em cima; pergunta de verdade continua respondida.
        val primeira = Papo("12:00").diz(frase)
        assertEquals(OrderStep.MAIN_MENU, primeira.s.step)
        assertFalse(primeira.fala.orEmpty(), "Aceitamos " in primeira.fala.orEmpty())
        assertTrue("Aceitamos " in Papo("12:00").diz("aceita pix?").fala.orEmpty())

        // Na montagem (Parte.MONTANDO): a resposta pronta não entra e conta erro com o aviso de sempre.
        val montando = Papo("12:00").diz("oi", "1")
        assertEquals(Parte.MONTANDO, montando.s.pedido.parte)
        montando.diz(frase)
        assertEquals(OrderStep.PEDIDO, montando.s.step)
        assertEquals(Parte.MONTANDO, montando.s.pedido.parte)
        assertTrue(montando.fala.orEmpty(), "Não entendi. Responda só com o número." in montando.fala.orEmpty())
        assertFalse(montando.fala.orEmpty(), "Aceitamos " in montando.fala.orEmpty())
        assertEquals(1, montando.s.invalidCount)
        assertTrue(montando.d.unrecognizedInput)

        // Contraexemplos: perguntas reais respondem como hoje no menu e na montagem, sem contar erro.
        val duvidas = listOf(
            "aceita pix?" to "Aceitamos ",
            "quero saber se aceita cartão" to "Aceitamos ",
            "qual a taxa de entrega" to "Entregamos em ",
            "entrega no centro?" to "Entregamos em ",
        )
        for ((pergunta, esperado) in duvidas) {
            val menu = Papo("12:00").diz("oi", pergunta)
            assertEquals("menu: $pergunta", OrderStep.MAIN_MENU, menu.s.step)
            assertTrue("menu: $pergunta -> ${menu.fala}", esperado in menu.fala.orEmpty())
            assertEquals("menu sem erro: $pergunta", 0, menu.s.invalidCount)

            val naMontagem = Papo("12:00").diz("oi", "1", pergunta)
            assertEquals("montagem: $pergunta", Parte.MONTANDO, naMontagem.s.pedido.parte)
            assertTrue("montagem: $pergunta -> ${naMontagem.fala}", esperado in naMontagem.fala.orEmpty())
            assertEquals("montagem sem erro: $pergunta", 0, naMontagem.s.invalidCount)
        }

        // Com pedido aberto, recado e alergia continuam vindo antes.
        val recado = depoisDoPedido().diz("oi", "quero sem cebola")
        assertEquals(TextosDaCasa.recado(14), recado.fala)
        chamouACasa("quero sem cebola", recado)

        val alergia = Papo("12:00").diz("oi", "tenho alergia a amendoim, quero 2 marmitas, pix")
        assertEquals(TextosDaCasa.ALERGIA, alergia.fala)
        chamouACasa("alergia antes de pedido inteiro", alergia)
    }

    /** No último erro antes do anti-laço, texto e o segundo áudio já desistem com DESISTI; figurinha e o primeiro áudio não contam no anti-laço; resposta certa segue normal. */
    @Test fun ultimoErroDesisteAvisandoSemImpedirRespostaCerta() {
        val texto = Papo("12:00").diz("oi").apply { ultimoErro = true }.diz("99")
        assertEquals(TextosDaCasa.DESISTI, texto.fala)
        chamouACasa("texto no último erro", texto)
        assertFalse(texto.d.unrecognizedInput)

        val audio = Papo("12:00").diz("oi").apply { ultimoErro = true }.manda(MediaKind.AUDIO)
        assertEquals(OrderStep.MAIN_MENU, audio.s.step)
        audio.manda(MediaKind.AUDIO)
        assertEquals(TextosDaCasa.DESISTI, audio.fala)
        chamouACasa("áudio no último erro", audio)

        val figurinha = Papo("12:00").diz("oi").apply { ultimoErro = true }.manda(MediaKind.STICKER)
        assertEquals(OrderStep.MAIN_MENU, figurinha.s.step)

        // Contraexemplo: resposta entendida com ultimoErro = true segue o pedido normalmente.
        val certo = Papo("12:00").diz("oi").apply { ultimoErro = true }.diz("1")
        assertEquals(OrderStep.PEDIDO, certo.s.step)
        assertTrue(certo.d.effects.isEmpty())
    }
}
