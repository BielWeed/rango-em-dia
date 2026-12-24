package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pausa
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

/** A conversa do restaurante com a casa abrindo, fechando e pausando no meio. */
class ConversaDoRestauranteTest {
    /** Almoço das 11h às 14h, todo dia. */
    private class Papo(var hora: String, var cardapio: CardapioDaCasa = SampleRestaurante.cardapio("marmita"), var cliente: CustomerProfile = AdegaTestFixture.confirmedCustomer()) {
        var casa = CasaAgora()
        var abertos: List<Order> = emptyList()
        var entregue: Order? = null
        var cancelado: Order? = null
            set(novo) { field = novo; pixCancelado = novo?.takeIf { it.paymentMethod == PaymentMethod.PIX } }
        /** O Pix cancelado continua sendo assunto quando o cliente já fez outro pedido. */
        var pixCancelado: Order? = null
        var chaves = 0
        var avisoSaiu = true
        var naoSaiu = false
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
                screenUndelivered = naoSaiu,
                cancelado = cancelado,
                pixCancelado = pixCancelado,
                lastOrder = entregue?.let { OrderWithItems(it, emptyList()) },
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
        assertEquals("pede de novo sem chamar a casa", OrderStep.PEDIDO, outroDia.diz("quero uma marmita").s.step)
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
        val menu = Papo("12:00").diz("quero uma marmita pra 13h30"); assertTrue(menu.fala, TextosDaCasa.OUTRA_HORA in menu.fala!!); assertTrue(menu.d.effects.isEmpty())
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

        // Na primeira mensagem: o cardápio também, sem "Aceitamos Pix..." em cima; pergunta de verdade continua respondida.
        val primeira = Papo("12:00").diz(frase)
        assertEquals(OrderStep.PEDIDO, primeira.s.step)
        assertFalse(primeira.fala.orEmpty(), "Aceitamos " in primeira.fala.orEmpty())
        assertTrue("Aceitamos " in Papo("12:00").diz("aceita pix?").fala.orEmpty())

        // Na montagem (Parte.MONTANDO): a resposta pronta não entra, e o aviso de que nada foi anotado só conta erro na segunda vez.
        val montando = Papo("12:00").diz("oi", "1")
        assertEquals(Parte.MONTANDO, montando.s.pedido.parte)
        montando.diz(frase); assertEquals(0, montando.s.invalidCount); assertFalse(montando.d.unrecognizedInput)
        montando.diz(frase)
        assertEquals(OrderStep.PEDIDO, montando.s.step)
        assertEquals(Parte.MONTANDO, montando.s.pedido.parte)
        assertTrue(montando.fala.orEmpty(), TextosDaCasa.NAO_ANOTEI in montando.fala.orEmpty())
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

    // ---- Depois da entrega

    /** O #14 marcado "Entregue" há [haMinutos], sem outro pedido aberto. */
    private fun recemEntregue(passo: OrderStep = OrderStep.MAIN_MENU, hora: String = "12:00", haMinutos: Long = 10) = Papo(hora).apply {
        val agora = Instant.parse("2026-12-25T$hora:00-03:00").toEpochMilli()
        entregue = AdegaTestFixture.sampleOrder(orderNumber = 14, status = OrderStatus.DELIVERED, createdAt = agora - (haMinutos + 40) * 60_000L)
            .copy(deliveredAt = agora - haMinutos * 60_000L)
        s = OrderConversationState(step = passo, orderKey = "k0")
    }

    /** A casa aberta, fechada (14h30) e em pausa. */
    private fun recemEntregueEmQualquerCasa(passo: OrderStep) = listOf(
        "aberta" to recemEntregue(passo),
        "fechada" to recemEntregue(passo, hora = "14:30"),
        "pausa" to recemEntregue(passo).apply { casa = CasaAgora(pausa = Pausa.AteEuVoltar) },
    )

    @Test fun entregueQueNaoChegouChamaACasa() {
        val esperado = "O pedido #14 consta como entregue. Avisei a casa para conferir e falar com você por aqui.\n\nPara fazer outro pedido, mande 0."
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "Cadê meu pedido?", "cadê?", "ninguém apareceu", "o motoboy não achou minha casa", "não entregaram", "tá demorando muito", "tá atrasado", "já saiu?",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) {
            p.diz(fala); assertEquals("$casa $passo $fala", esperado, p.fala); chamouACasa("$casa $passo $fala", p)
        }
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "Quanto tempo demora a entrega?", "que horas abre?", "qual a previsão pra entregar no Centro?", "quanto tempo tá demorando a entrega?", "cadê o cardápio?",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) assertTrue("$casa $passo $fala", p.diz(fala).d.effects.isEmpty())
        // A opção do menu só informa.
        for (fala in listOf("3", "meu pedido", "status")) {
            val p = recemEntregue().diz(fala)
            assertTrue("$fala: ${p.fala}", p.fala!!.startsWith("O pedido #14 consta como entregue.\n")); assertTrue(fala, "1 Fazer pedido" in p.fala!!)
            assertTrue(fala, p.d.effects.isEmpty()); assertEquals(fala, OrderStep.MAIN_MENU, p.s.step)
        }
        val fechada = recemEntregue(hora = "14:30").diz("3"); assertTrue(fechada.fala, fechada.fala!!.startsWith("O pedido #14 consta como entregue.")); assertTrue(fechada.d.effects.isEmpty())
        // Passada a janela de 4 horas, como antes.
        val velho = recemEntregue(haMinutos = 241).diz("cadê meu pedido?")
        assertTrue(velho.fala, "Você não tem pedido em andamento." in velho.fala!!); assertTrue(velho.d.effects.isEmpty())
        // Montando outro pedido, ou com carrinho guardado, não é sobre o entregue.
        val montando = naEntrega().apply { entregue = recemEntregue(hora = "13:50").entregue }.diz("cadê?")
        assertEquals(OrderStep.PEDIDO, montando.s.step); assertTrue(montando.d.effects.isEmpty())
        montando.diz("0", "ninguém apareceu"); assertFalse(montando.fala.orEmpty(), "consta" in montando.fala.orEmpty())
        // Alergia e "falar com a casa" continuam na frente, e o Pix continua sendo Pix.
        assertEquals(TextosDaCasa.ALERGIA, recemEntregue().diz("cadê? tenho alergia").fala)
        assertEquals(TextosDaCasa.PESSOA, recemEntregue().diz("cadê meu pix?").fala)
        assertEquals(TextosDaCasa.PESSOA, recemEntregue().diz("falar com a casa").fala)
    }

    @Test fun queixaDoQueChegouChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "Achei um cabelo na comida", "passei mal", "a comida estava ruim", "veio vazando", "esqueceram a coca", "veio trocado", "trocaram meu pedido",
            "pedi sem cebola e veio com cebola", "veio só uma marmita", "tinha um cabelo na marmita",
            "o frango tava duro", "o pedido estava ruim", "só chegou uma marmita", "tem um cabelo na marmita", "mandaram uma marmita a menos",
            "recebi uma marmita que não é minha", "oi, a marmita tava muito salgada", "não achei bom", "não tava bom",
            "eu tinha pedido sem cebola", "tinha pedido frango", "tinha pedido a marmita grande", "tinha pedido uma coca", "tinha pedido pra tirar a cebola",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) {
            p.diz(fala); assertEquals("$casa $passo $fala", TextosDaCasa.PESSOA, p.fala); chamouACasa("$casa $passo $fala", p)
        }
        for (fala in listOf(
            "quero mais uma marmita", "me vê uma coca", "tem pizza hoje?", "quero 2 marmitas", "vou querer outra igual", "Veio muito boa, quero outra",
        )) {
            val p = recemEntregue().diz(fala); assertEquals("$fala: ${p.fala}", OrderStep.PEDIDO, p.s.step); assertTrue(fala, p.d.effects.isEmpty())
        }
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "o mesmo de ontem", "uma marmita", "achei caro o frete", "achei o frete muito caro", "repetir", "quero ver o cardápio", "vocês aceitam cartão?", "que horas fecha?",
            "oi", "boa noite pessoal", "não, obrigado", "1", "1 por favor", "pode ser o 1",
        )) assertTrue("$passo $fala", recemEntregue(passo).diz(fala).d.effects.isEmpty())
        // Com o pedido ainda aberto e o menu na tela, a queixa vence o nome do prato; com a casa fechada também.
        fun aberto(passo: OrderStep, hora: String = "12:00") = depoisDoPedido().apply { s = OrderConversationState(step = passo, orderKey = "k0"); this.hora = hora }
        for (passo in passosComPedidoFeito) for (hora in listOf("12:00", "20:00")) for (fala in listOf(
            "tinha um cabelo na marmita", "veio só uma marmita", "veio vazando", "passei mal", "esqueceram a coca", "trocaram a marmita",
        )) {
            val p = aberto(passo, hora).diz(fala); assertEquals("$passo $hora $fala", TextosDaCasa.PESSOA, p.fala); chamouACasa("$passo $hora $fala", p)
        }
        for (fala in listOf("achei caro o frete", "meu dinheiro tá trocado", "quero mais uma marmita")) {
            assertTrue(fala, aberto(OrderStep.MAIN_MENU).diz(fala).d.effects.isEmpty())
        }
        // Com o pedido na casa, "quero outra" é recado dele, como antes: ela ainda pode acrescentar. Não é a queixa.
        val outra = aberto(OrderStep.MAIN_MENU).diz("veio muito boa, quero outra")
        assertEquals(TextosDaCasa.recado(14), outra.fala); chamouACasa("veio muito boa, quero outra", outra)
        // Sem pedido aberto nem entrega recente, como antes.
        for (fala in listOf("veio vazando", "tinha um cabelo na marmita")) assertTrue(fala, Papo("12:00").diz("oi", fala).d.effects.isEmpty())
        assertTrue(recemEntregue(haMinutos = 241).diz("a comida estava ruim").d.effects.isEmpty())
        // Com a resposta anterior ainda saindo, o coordenador não pode engolir a queixa; legenda de foto também é recado.
        for (fala in listOf("passei mal", "veio vazando", "ninguém apareceu")) assertTrue(fala, temAssunto(normalizeCommand(fala)))
        chamouACasa("foto", recemEntregue().legenda("📷 olha o cabelo que veio"))
    }

    @Test fun naoQueroMaisComOPedidoNaCasaChamaElaSemDizerQueCancelou() {
        val um = "Avisei a casa que você quer cancelar o pedido #14. Ele só está cancelado quando ela confirmar por aqui.\n\nPara voltar ao atendimento automático, mande 0."
        val varios = "Avisei a casa que você quer cancelar. O pedido só está cancelado quando ela confirmar por aqui.\n\nPara voltar ao atendimento automático, mande 0."
        fun aberto(passo: OrderStep, hora: String = "12:00") = depoisDoPedido().apply { s = OrderConversationState(step = passo, orderKey = "k0"); this.hora = hora }
        for (passo in passosComPedidoFeito) for (hora in listOf("12:00", "20:00")) for (fala in listOf(
            "não quero mais", "não quero mais a marmita", "não vou querer mais", "não precisa mais", "esquece o pedido", "deixa pra lá o pedido",
            "moça, não quero mais não", "cancela", "desisti", "quero cancelar", "pode cancelar",
        )) {
            val p = aberto(passo, hora).diz(fala); assertEquals("$passo $hora $fala", um, p.fala); chamouACasa("$passo $hora $fala", p)
        }
        for (fala in listOf("não quero mais", "cancela")) {
            val dois = aberto(OrderStep.MAIN_MENU).apply { abertos = abertos + AdegaTestFixture.sampleOrder(id = "o15", orderNumber = 15, createdAt = MEIO_DIA - 600_000L) }.diz(fala)
            assertEquals(fala, varios, dois.fala)
        }
        // Tirar uma coisa é mudança: recado do pedido, como antes.
        for (passo in listOf(OrderStep.MAIN_MENU, OrderStep.COMPLETE)) for (fala in listOf("não quero mais cebola", "não quero mais coca, quero guaraná")) {
            val p = aberto(passo).diz(fala); assertEquals("$passo $fala", TextosDaCasa.recado(14), p.fala); chamouACasa("$passo $fala", p)
        }
        for (fala in listOf("não esquece o pedido", "não precisa mais de talher", "não quero mais a marmita de frango, quero a de carne", "não quero mais a marmita, quero a pizza")) {
            assertTrue(fala, "quer cancelar" !in aberto(OrderStep.MAIN_MENU).diz(fala).fala.orEmpty())
        }
        // Quem pergunta se foi cancelado, ou diz para não cancelar, não pediu cancelamento.
        for (fala in listOf("o pedido foi cancelado?", "vocês cancelaram?", "não quero cancelar", "não cancela")) {
            val p = aberto(OrderStep.MAIN_MENU).diz(fala); assertEquals(fala, TextosDaCasa.PESSOA, p.fala); chamouACasa(fala, p)
        }
        // Montando outro pedido, nada muda.
        val montando = naEntrega().apply { abertos = depoisDoPedido().abertos }.diz("não quero mais")
        assertEquals(OrderStep.PEDIDO, montando.s.step); assertTrue(montando.d.effects.isEmpty()); assertTrue(montando.s.pedido.montagem.carrinho.isNotEmpty())
        assertTrue(montando.diz("0", "não quero mais").d.effects.isEmpty()); assertTrue(montando.s.pedido.montagem.carrinho.isNotEmpty())
        assertTrue(querMexerNoPedido(normalizeCommand("não quero mais a marmita"))); assertTrue(temAssunto(normalizeCommand("esquece o pedido")))
    }

    @Test fun naoQueroMaisComOMotivoJuntoChamaACasa() {
        fun aberto(passo: OrderStep, hora: String = "12:00") = depoisDoPedido().apply { s = OrderConversationState(step = passo, orderKey = "k0"); this.hora = hora }
        for (passo in passosComPedidoFeito) for (hora in listOf("12:00", "20:00")) for (fala in listOf(
            "não quero mais pq ta demorando", "não quero mais porque demorou muito", "não quero mais a marmita pq demorou", "demorou muito não quero mais",
            "não vou querer mais ta demorando", "já paguei mas não quero mais", "não quero mais a marmita grande", "não quero mais a pizza calabresa",
            "não quero mais as duas marmitas", "n quero mais pq demorou",
        )) {
            val p = aberto(passo, hora).diz(fala); assertEquals("$passo $hora $fala", TextosDaCasa.recado(14), p.fala); chamouACasa("$passo $hora $fala", p)
        }
        // Trocar por outra coisa continua como estava, e com outro pedido em montagem nada muda.
        assertTrue(aberto(OrderStep.MAIN_MENU).diz("não quero mais a marmita, quero a pizza").d.effects.isEmpty())
        val montando = naEntrega().apply { abertos = depoisDoPedido().abertos }.diz("não quero mais pq demorou")
        assertTrue(montando.d.effects.isEmpty()); assertTrue(montando.s.pedido.montagem.carrinho.isNotEmpty())
        // Com a resposta anterior ainda saindo, o coordenador não pode engolir.
        for (fala in listOf("não quero mais a pizza calabresa", "n quero mais pq demorou")) assertTrue(fala, querMexerNoPedido(normalizeCommand(fala)) && temAssunto(normalizeCommand(fala)))
    }

    @Test fun pedidoNovoDitoComTinhaOuAcheiNaoViraQueixa() {
        fun aberto() = depoisDoPedido().apply { s = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "k0") }
        for (fala in listOf(
            "achei o cardápio, quero uma marmita", "tinha esquecido, quero uma coca", "já tinha pedido hoje, quero pedir mais uma marmita",
            "ontem tinha pizza, tem hoje?", "tinha uma promoção, ainda tem?", "achei vocês no insta, tem pizza?", "quero 2 marmitas a menos de 20 reais",
        )) {
            for (passo in passosComPedidoFeito) assertTrue("$passo $fala", recemEntregue(passo).diz(fala).d.effects.isEmpty())
            assertTrue(fala, aberto().diz(fala).fala != TextosDaCasa.PESSOA)
        }
        for (fala in listOf(
            "tinha um cabelo, quero outra", "tinha um cabelo na marmita, vocês têm outra?", "achei a comida ruim", "ontem tinha um cabelo na marmita",
            "tinha pedido sem cebola e tinha cebola", "veio uma marmita a menos",
        )) for (p in listOf(recemEntregue(), aberto())) {
            p.diz(fala); assertEquals(fala, TextosDaCasa.PESSOA, p.fala); chamouACasa(fala, p)
        }
    }

    @Test fun depoisDaEntregaPedidoContadoEElogioNaoChamamACasa() {
        for (fala in listOf("mais duas cocas", "mais 2 marmitas", "duas cocas")) {
            val p = recemEntregue().diz(fala); assertEquals("$fala: ${p.fala}", OrderStep.PEDIDO, p.s.step); assertTrue(fala, p.d.effects.isEmpty())
            for (passo in passosComPedidoFeito) assertTrue("$passo $fala", recemEntregue(passo).diz(fala).d.effects.isEmpty())
        }
        for (passo in passosComPedidoFeito) for (fala in listOf("só isso", "depois eu peço", "já saiu o almoço de hoje?", "cadê a promoção de hoje?")) {
            val p = recemEntregue(passo).diz(fala); assertTrue("$passo $fala", p.d.effects.isEmpty()); assertTrue("$passo $fala", "consta como entregue" !in p.fala.orEmpty())
        }
        for (passo in passosComPedidoFeito) for (fala in listOf("obrigado, bom trabalho", "kkk muito bom", "veio muito bem servido")) {
            val p = recemEntregue(passo).diz(fala); assertNull("$passo $fala", p.fala); assertTrue("$passo $fala", p.d.effects.isEmpty())
        }
        for (fala in listOf("já saiu meu almoço de hoje?", "cadê meu almoço?")) chamouACasa(fala, recemEntregue().diz(fala))
        for (fala in listOf("veio só duas cocas", "veio mal servido")) chamouACasa(fala, recemEntregue().diz(fala))
    }

    @Test fun sobrasDaEntregaTambemChamamACasa() {
        val naoChegou = "O pedido #14 consta como entregue. Avisei a casa para conferir e falar com você por aqui.\n\nPara fazer outro pedido, mande 0."
        for (passo in passosComPedidoFeito) for (fala in listOf("estou aguardando", "tô esperando", "ainda aguardando")) {
            val p = recemEntregue(passo).diz(fala); assertEquals("$passo $fala", naoChegou, p.fala); chamouACasa("$passo $fala", p)
        }
        for (passo in passosComPedidoFeito) for (fala in listOf("o entregador foi grosso", "o motoboy foi mal educado", "o entregador deixou no portão errado")) {
            val p = recemEntregue(passo).diz(fala); assertEquals("$passo $fala", TextosDaCasa.PESSOA, p.fala); chamouACasa("$passo $fala", p)
        }
        for (fala in listOf("vocês têm entregador?", "quanto é a entrega?")) assertTrue(fala, recemEntregue().diz(fala).d.effects.isEmpty())
        // Antes da entrega, quem espera continua sem resposta de casa chamada.
        assertNull(depoisDoPedido().diz("estou aguardando").fala)
        // Com o menu ainda na fila, o coordenador deixa passar.
        for (fala in listOf("passei mal", "achei um cabelo na comida", "não quero mais", "estou aguardando", "o entregador foi grosso")) {
            assertTrue(fala, naoPodeSumir(normalizeCommand(fala)))
        }
        for (fala in listOf("boa noite", "vocês entregam no centro?", "1")) assertFalse(fala, naoPodeSumir(normalizeCommand(fala)))
    }

    @Test fun glutenELactoseChamamAPessoa() {
        val texto = "Para sua segurança, quem responde sobre alergia ou restrição alimentar é uma pessoa da casa. Já avisei, e alguém vai falar " +
            "com você por aqui.\n\nPara voltar ao atendimento automático, mande 0."
        for (fala in listOf("tem gluten?", "isso tem lactose?", "não posso comer cebola", "sou celíaco", "tenho intolerância a lactose")) {
            val p = Papo("12:00").diz("oi", fala); assertEquals(fala, texto, p.fala); chamouACasa(fala, p)
            val montando = naEntrega().diz(fala); assertEquals(fala, texto, montando.fala)
        }
        assertEquals(texto, recemEntregue().diz("cadê? era sem lactose").fala)
        for (fala in listOf("não posso comer agora, que horas fecha?", "tem leite?", "tem opção sem carne?")) {
            assertTrue(fala, Papo("12:00").diz("oi", fala).d.effects.isEmpty())
        }
    }

    @Test fun perguntaNaMontagemContaENaTerceiraChamaACasa() {
        val p = Papo("12:00").diz("oi", "1", "1")
        repeat(2) { p.diz("serve quantas pessoas?"); assertTrue(p.fala, "Essa eu não sei responder." in p.fala!!); assertEquals(OrderStep.PEDIDO, p.s.step) }
        p.diz("serve quantas pessoas?"); chamouACasa("terceira", p)
    }

    @Test fun perguntaDePromocaoRespondeERepeteATelaSemContarErro() {
        val linha = "Sobre promoção e desconto, mande *falar com a casa*."
        val telas = listOf(
            "menu" to { Papo("12:00").diz("oi") }, "montagem" to { Papo("12:00").diz("oi", "1") },
            "quantidade" to { Papo("12:00").diz("oi", "1", "2", "1").also { assertEquals(Tela.QUANTAS, it.s.pedido.montagem.tela) } },
        )
        for (fala in listOf("tem promoção?", "faz desconto?", "vi no status a 20 reais", "no iFood tá mais barato")) for ((onde, tela) in telas) {
            val p = tela(); val antes = p.s
            p.diz(fala)
            assertTrue("$onde $fala: ${p.fala}", linha in p.fala!!); assertEquals("$onde $fala", 0, p.s.invalidCount); assertEquals("$onde $fala", antes.step, p.s.step)
            assertEquals("$onde $fala", antes.pedido.montagem.rascunho, p.s.pedido.montagem.rascunho); assertEquals(antes.pedido.montagem.carrinho, p.s.pedido.montagem.carrinho)
            assertTrue("$onde $fala", p.d.effects.isEmpty())
        }
        assertTrue(linha in recemEntregue().diz("tem promoção?").fala!!)
        for (fala in listOf("tem promoção?", "faz desconto?", "oi, tem promoção?")) for (passo in listOf(OrderStep.COMPLETE, OrderStep.MAIN_MENU)) {
            val p = depoisDoPedido().apply { s = s.copy(step = passo) }.diz(fala)
            chamouACasa("$passo $fala", p)
        }
        assertTrue(temAssunto(normalizeCommand("faz desconto?")))
    }

    @Test fun promocaoComPedidoJuntoAbreOCardapioComALinha() {
        val linha = "Sobre promoção e desconto, mande *falar com a casa*."
        for (fala in listOf(
            "qual a marmita mais barata?", "qual é a mais barata?", "manda a mais barata", "quanto custa a mais barata?", "tem marmita em promoção?", "marmita com desconto",
        )) {
            val p = Papo("12:00").diz("oi", fala)
            assertEquals(fala, OrderStep.PEDIDO, p.s.step); assertEquals(fala, Parte.MONTANDO, p.s.pedido.parte)
            assertTrue("$fala: ${p.fala}", linha in p.fala!!); assertTrue(fala, p.s.pedido.montagem.carrinho.isEmpty())
            // Só quem já escreve o pedido pula o menu na primeira mensagem.
            val passo = if (fala == "marmita com desconto") OrderStep.PEDIDO else OrderStep.MAIN_MENU
            Papo("12:00").diz(fala).let { assertEquals("primeira: $fala", passo, it.s.step); assertTrue(it.fala, linha in it.fala!!) }
        }
        for (fala in listOf("tem promoção?", "faz desconto?", "tem cupom?")) {
            val p = Papo("12:00").diz("oi", fala); assertEquals(fala, OrderStep.MAIN_MENU, p.s.step); assertTrue(fala, linha in p.fala!!)
        }
        // Com pedido na casa, o cardápio abre como antes, só com o aviso do outro pedido.
        val outro = depoisDoPedido().apply { s = s.copy(step = OrderStep.MAIN_MENU) }.diz("quero uma marmita com desconto")
        assertEquals(OrderStep.PEDIDO, outro.s.step); assertFalse(outro.fala, linha in outro.fala!!)
    }

    @Test fun depoisDaEntregaQueixaDeDescontoQueCitaOPratoChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "cobraram a marmita sem o desconto", "paguei a marmita sem desconto", "a marmita era pra ter desconto", "vi no insta a marmita a 20 reais e cobraram 25",
            "quero meu desconto", "e o desconto da marmita?", "não deram o desconto",
        )) chamouACasa("$passo $fala", recemEntregue(passo).diz(fala))
        for (passo in passosComPedidoFeito) for (fala in listOf("quero mais uma marmita com desconto", "tem promoção?", "tem marmita em promoção?")) {
            assertTrue("$passo $fala", recemEntregue(passo).diz(fala).d.effects.isEmpty())
        }
        assertEquals(OrderStep.PEDIDO, recemEntregue().diz("quero mais uma marmita com desconto").s.step)
    }

    @Test fun dizerQueViuNoInstagramNaoPerguntaPromocao() {
        val primeira = Papo("12:00").diz("oi").fala
        for (fala in listOf("oi, vi no instagram, queria fazer um pedido", "boa noite, vi vocês no instagram", "vi no insta, tem marmita?", "vi no status, ainda tem feijoada?")) {
            val p = Papo("12:00").diz(fala); assertEquals(fala, OrderStep.MAIN_MENU, p.s.step); assertEquals(fala, primeira, p.fala)
        }
        for (fala in listOf("oi, vi no instagram, queria fazer um pedido", "vi no insta, tem marmita?", "vi no instagram, qual o valor da marmita?", "vi no status, ainda tem feijoada?")) {
            val p = Papo("12:00").diz("oi", fala); assertEquals(fala, OrderStep.PEDIDO, p.s.step); assertFalse(p.fala, "Sobre promoção" in p.fala!!)
        }
        assertFalse("Sobre promoção" in Papo("12:00").diz("oi", "boa noite, vi vocês no instagram").fala!!)
    }

    @Test fun pedidoNumaFraseAbreOCardapioESoSemPedidoNaCasa() {
        val pizzaria = SampleRestaurante.cardapio("pizza")
        for (fala in listOf("2 marmitas g, pix", "uma marmita m pra entregar no centro", "quero uma marmita m de frango, não precisa de talher", "boa noite, quero uma marmita m. não precisa de troco")) {
            val p = Papo("12:00").diz("oi", fala); assertEquals(fala, OrderStep.PEDIDO, p.s.step); assertEquals(fala, 0, p.s.invalidCount)
        }
        val sabor = "manda uma calabresa grande e um guaraná 2l, troco pra 100"
        assertEquals(OrderStep.PEDIDO, Papo("12:00", pizzaria).diz("oi", sabor).s.step)
        // A promoção perguntada junto continua respondida, na primeira mensagem e na montagem.
        for (p in listOf(Papo("12:00"), Papo("12:00").diz("oi", "1"))) assertTrue("Sobre promoção" in p.diz("uma marmita com desconto, pix").fala!!)
        for (fala in listOf("aceita pix?", "quanto a entrega no centro?")) assertEquals(fala, OrderStep.MAIN_MENU, Papo("12:00").diz("oi", fala).s.step)
        // O sabor sem outro pedido é compra; com pedido na casa, ou logo depois da entrega, é recado para ela.
        for (passo in listOf(OrderStep.COMPLETE, OrderStep.MAIN_MENU)) for (fala in listOf("uma calabresa só, eram duas", "uma calabresa", "uma calabresa, não precisa de talher")) {
            for (situacao in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
                val p = depoisDoPedido().apply { cardapio = pizzaria; s = s.copy(step = passo); abertos = abertos.map { it.copy(status = situacao) } }
                chamouACasa("$passo $situacao $fala", p.diz(fala))
            }
            chamouACasa("entregue $passo $fala", recemEntregue(passo).apply { cardapio = pizzaria }.diz(fala))
        }
    }

    @Test fun fraseComOPedidoAbreOCardapioEAvisaQueNaoAnotou() {
        val aviso = TextosDaCasa.NAO_ANOTEI
        assertEquals("Ainda não anotei o que você escreveu: aqui o pedido é pelos números. Recado para a casa, como *sem cebola*, vai no fim, antes de confirmar.", aviso)
        val frase = "quero 2 marmitas de frango sem cebola"
        val lista = Papo("12:00").diz("oi", "1").fala!!
        // Cliente conhecido: pula o menu, sem perder o "Olá". O menu, com o "Repetir o último", continua a um 0 de distância.
        val primeira = Papo("12:00").diz(frase)
        assertEquals("Olá, Rafael!\n$aviso\n\n$lista", primeira.fala); assertEquals(OrderStep.PEDIDO, primeira.s.step); assertEquals(aviso, primeira.d.aviso)
        assertTrue(primeira.fala, "0 Menu principal" in primeira.fala!!); assertTrue("2 Repetir o último" in primeira.diz("0").fala!!)
        assertTrue("o número escolhe na lista", Papo("12:00").diz(frase, "1").s.pedido.montagem.rascunho != null)
        // No menu.
        assertEquals("$aviso\n\n$lista", Papo("12:00").diz("oi", frase).fala)
        // Cliente novo: o aviso vai nas boas-vindas, e não volta depois do nome.
        val novo = Papo("12:00", cliente = AdegaTestFixture.confirmedCustomer().copy(nameConfirmed = false)).diz(frase)
        assertEquals(OrderStep.ASK_NAME, novo.s.step); assertTrue(novo.fala, aviso in novo.fala!! && "*Qual é o seu nome?*" in novo.fala!!)
        novo.diz("Ana Paula"); assertEquals(OrderStep.PEDIDO, novo.s.step); assertFalse(novo.fala, aviso in novo.fala!!)
        // Sem quantidade, "sem", "com", vírgula nem frase comprida, tudo como antes.
        for (fala in listOf("marmita", "cardápio", "quero pedir", "tem marmita?")) {
            assertEquals(fala, lista, Papo("12:00").diz("oi", fala).fala); assertEquals(fala, OrderStep.MAIN_MENU, Papo("12:00").diz(fala).s.step)
        }
        // O que já se avisava vai junto.
        for (p in listOf(Papo("12:00"), Papo("12:00").diz("oi"))) p.diz("quero 2 marmitas amanhã").let { assertTrue(it.fala, TextosDaCasa.OUTRA_HORA in it.fala!! && aviso in it.fala!!) }
        for (p in listOf(Papo("12:00"), Papo("12:00").diz("oi"))) p.diz("uma marmita com desconto").let { assertTrue(it.fala, TextosDaCasa.PROMOCAO in it.fala!! && aviso in it.fala!!) }
        assertEquals(TextosDaCasa.ALERGIA, Papo("12:00").diz("quero uma marmita, tenho alergia a ovo").fala)
        assertFalse("quem só repete não lê o aviso", aviso in Papo("12:00").diz("oi", "quero 2 marmitas, o mesmo de sempre").fala!!)
    }

    @Test fun fraseNaMontagemAvisaENaSegundaContaComoNaoEntendida() {
        val aviso = TextosDaCasa.NAO_ANOTEI; val frase = "quero 2 marmitas de frango sem cebola"
        val p = Papo("12:00").diz("oi", "1"); val lista = p.fala!!
        p.diz(frase); assertEquals("$aviso\n\n$lista", p.fala); assertEquals(0, p.s.invalidCount); assertTrue(p.s.pedido.montagem.carrinho.isEmpty())
        p.diz(frase); assertEquals("$aviso\n\n$lista", p.fala); assertEquals(1, p.s.invalidCount)
        p.diz(frase); assertEquals(2, p.s.invalidCount); p.diz(frase); assertEquals(OrderStep.HANDOFF, p.s.step)
        // Escolher zera: a próxima frase volta a ser a primeira.
        val q = Papo("12:00").diz("oi", "1", frase, "1"); assertEquals(0, q.s.invalidCount); q.diz(frase); assertEquals(0, q.s.invalidCount); assertTrue(aviso in q.fala!!)
        // Sem quantidade, o pedido ainda vence o "aceitamos cartão".
        for (r in listOf(Papo("12:00"), Papo("12:00").diz("oi"), Papo("12:00").diz("oi", "1"))) r.diz("marmita grande, frango, arroz. cartão na entrega").let {
            assertTrue(it.fala, aviso in it.fala!! && "Aceitamos" !in it.fala!!); assertEquals(OrderStep.PEDIDO, it.s.step)
        }
        // Outra coisa continua "não entendi", e pergunta continua pergunta.
        assertTrue("Não entendi." in Papo("12:00").diz("oi", "1", "abacate").fala!!); assertTrue("Aceitamos " in Papo("12:00").diz("oi", "1", "2 marmitas, aceita pix?").fala!!)
        // Com um item no carrinho, nada muda nele.
        val cheio = Papo("13:00").diz("oi", "1", "1", "2", "1", "1", "pronto"); val carrinho = cheio.s.pedido.montagem.carrinho; assertEquals(1, carrinho.size)
        cheio.diz(frase); assertTrue(cheio.fala, aviso in cheio.fala!!); assertEquals(carrinho, cheio.s.pedido.montagem.carrinho)
        cheio.diz("0", frase); assertTrue(cheio.fala, aviso in cheio.fala!!); assertEquals(carrinho, cheio.s.pedido.montagem.carrinho)
        // A frase que é o nome de uma opção escolhe, sem aviso.
        val base = SampleRestaurante.cardapio("marmita")
        val composto = base.copy(itens = base.itens + base.itens.first().copy(id = "cc", nome = "Calabresa com catupiry", ondeFicaOPreco = OndeFicaOPreco.ITEM, precoCents = 1_000))
        val escolheu = Papo("12:00", composto).diz("oi", "1", "calabresa com catupiry")
        assertFalse(escolheu.fala, aviso in escolheu.fala!!); assertTrue(escolheu.s.pedido.montagem.rascunho != null || escolheu.s.pedido.montagem.carrinho.isNotEmpty())
    }

    @Test fun fraseComPedidoNaCasaOuCasaFechadaSegueComoAntes() {
        val aviso = TextosDaCasa.NAO_ANOTEI
        for (passo in OrderStep.entries.filter { it in setOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE) }) {
            val p = depoisDoPedido().apply { s = s.copy(step = passo) }.diz("marmita sem cebola"); chamouACasa("$passo", p)
            val q = depoisDoPedido().apply { s = s.copy(step = passo) }.diz("quero 2 marmitas de frango"); assertFalse("$passo ${q.fala}", aviso in q.fala!!)
        }
        val outro = depoisDoPedido().diz("0", "1"); assertEquals(OrderStep.PEDIDO, outro.s.step)
        outro.diz("quero 2 marmitas de frango"); assertFalse(outro.fala, aviso in outro.fala!!); assertEquals(1, outro.s.invalidCount)
        // Fechada, em pausa ou com dia marcado para voltar: o aviso é o dela.
        for (casaAgora in listOf(CasaAgora(pausa = Pausa.AteEuVoltar), null)) for (conhecido in listOf(true, false)) {
            val p = Papo(if (casaAgora == null) "15:30" else "12:00", cliente = AdegaTestFixture.confirmedCustomer().copy(nameConfirmed = conhecido)).apply { casaAgora?.let { casa = it } }
            p.diz("quero 2 marmitas de frango"); assertFalse(p.fala, aviso in p.fala!!)
            if (conhecido) assertTrue(p.fala, "Demos uma pausa" in p.fala!! || "Estamos fechados agora." in p.fala!!)
        }
    }

    /** "Rua das Flores" no pedido e, depois de confirmar, o número que faltou: a casa precisa saber antes de o entregador sair. */
    @Test fun numeroDaCasaDepoisDeConfirmarChamaACasa() {
        val recado = TextosDaCasa.recado(14)
        for (passo in listOf(OrderStep.COMPLETE, OrderStep.MAIN_MENU)) for (situacao in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
            fun p() = depoisDoPedido().apply { s = s.copy(step = passo); abertos = abertos.map { it.copy(status = situacao) } }
            for (fala in listOf(
                "120", "n 120", "nº 120", "n° 120", "número 120", "Numero: 120", "casa 3", "apto 3", "ap 12 bloco 2", "é o número 120", "casa 120, apto 2", "nº 2", "120b", "6", "100", "50,00", "R$ 50",
            )) { val q = p().diz(fala); assertEquals("$passo $fala", recado, q.fala); chamouACasa("$passo $fala", q) }
            // "2 marmitas" na tela final já era recado: ali nada mudou.
            for (fala in listOf("1", "2", "3", "0", "opção 2") + (if (passo == OrderStep.MAIN_MENU) listOf("2 marmitas") else emptyList())) p().diz(fala).let { assertFalse("$passo $fala: ${it.fala}", recado == it.fala) }
        }
        // O 5 apaga os dados no menu; na tela final não há lista, e ele é o número da casa.
        assertEquals(OrderStep.LGPD_CONFIRM, depoisDoPedido().apply { s = s.copy(step = OrderStep.MAIN_MENU) }.diz("5").s.step)
        chamouACasa("5 na tela final", depoisDoPedido().diz("5"))
        // Montando outro pedido, com itens guardados, depois da entrega ou sem pedido, tudo como antes.
        val guardado = naEntrega().diz("0").apply { abertos = depoisDoPedido().abertos }.diz("120"); assertTrue(guardado.fala, guardado.d.effects.isEmpty())
        for (fala in listOf("120", "número 120")) for (p in listOf(recemEntregue(), recemEntregue(OrderStep.COMPLETE), Papo("12:00"), Papo("12:00").diz("oi"))) assertTrue(fala, p.diz(fala).d.effects.isEmpty())
    }

    @Test fun naoChegouDepoisDeEntregueDizQueConstaComoEntregue() {
        val esperado = TextosDaCasa.entregueNaoChegou(14)
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "não chegou ainda", "não chegou", "Não chegou nada", "ainda não chegou", "oi, ainda não chegou!", "meu pedido não chegou", "não chegou a comida", "não chegou nada ainda",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) { p.diz(fala); assertEquals("$casa $passo $fala", esperado, p.fala); chamouACasa("$casa $passo $fala", p) }
        // Falta de um item é outra conversa.
        for (fala in listOf("não chegou a coca", "não chegou o refrigerante", "a coca não chegou", "não chegou a coca ainda")) assertEquals(fala, TextosDaCasa.PESSOA, recemEntregue().diz(fala).fala)
        // Com o pedido aberto ou na rua, o texto é o de antes.
        for (situacao in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) for (fala in listOf("não chegou ainda", "não chegou"))
            assertEquals("$situacao $fala", TextosDaCasa.PESSOA, depoisDoPedido().apply { abertos = abertos.map { it.copy(status = situacao) } }.diz(fala).fala)
    }

    @Test fun aMesmaMisturaAbreOCardapioSemTrocarOCarrinho() {
        for (fala in listOf("quero 2 marmitas, a mesma mistura nas duas", "coloca a mesma salada", "quero 3 marmitas, tudo igual a outra")) {
            val p = naEntrega().diz("0"); val carrinho = p.s.pedido.montagem.carrinho; assertEquals(1, carrinho.size)
            p.diz(fala); assertEquals(fala, OrderStep.PEDIDO, p.s.step); assertEquals(fala, carrinho, p.s.pedido.montagem.carrinho); assertFalse(fala, TextosDaCasa.SEM_ULTIMO in p.fala!!)
        }
    }

    @Test fun oMesmoDeSempreRepeteComQualquerComeco() {
        // Quem nunca pediu lê que não há o que repetir: é o caminho do "2", e não o do cardápio.
        for (fala in listOf("hoje é o mesmo de sempre", "o meu é o mesmo", "almoço é o mesmo de sempre", "coca e o mesmo de sempre", "obrigada é o mesmo")) {
            assertTrue(fala, TextosDaCasa.SEM_ULTIMO in Papo("12:00").diz("oi", fala).fala!!)
        }
        for (fala in listOf("a carne é a mesma de ontem", "o feijão é o mesmo", "o preço é o mesmo de sempre")) assertEquals(fala, OrderStep.PEDIDO, Papo("12:00").diz("oi", fala).s.step)
    }

    @Test fun bairroComARuaNaMesmaFraseSegueParaOEndereco() {
        for (fala in listOf("Centro, rua das flores 120", "moro no centro", "é no centro, pix", "bairro centro por favor", "Centro obrigado")) {
            val p = naEntrega().diz("1", fala)
            assertEquals(fala, Parte.ENDERECO, p.s.pedido.parte); assertEquals(fala, "centro", p.s.pedido.bairroId); assertNull(fala, p.s.pedido.endereco); assertEquals(fala, 0, p.s.invalidCount)
        }
        for (fala in listOf("entrega no centro?", "centro, quanto fica a entrega", "centro, aceita pix?")) {
            val p = naEntrega().diz("1", fala); assertEquals(fala, Parte.BAIRRO, p.s.pedido.parte); assertTrue("$fala: ${p.fala}", "Entregamos em" in p.fala!! || "Aceitamos" in p.fala!!)
        }
    }

    @Test fun descontoPerguntadoNoBairroENoEnderecoNaoEscolheNada() {
        val bairro = naEntrega().diz("1")
        assertEquals(Parte.BAIRRO, bairro.s.pedido.parte)
        bairro.diz("tem promoção?")
        assertTrue(bairro.fala, "Essa eu não sei responder." in bairro.fala!!); assertFalse(bairro.fala, "Sobre promoção" in bairro.fala!!)
        val rua = naEntrega().diz("1", "1")
        assertEquals(Parte.ENDERECO, rua.s.pedido.parte)
        rua.diz("tem promoção?")
        assertTrue(rua.fala, "Para seguir, mande o endereço." in rua.fala!!); assertNull(rua.s.pedido.endereco)
        rua.diz("tem desconto no pix?")
        assertTrue(rua.fala, "Aceitamos " in rua.fala!! && "Sobre promoção e desconto" in rua.fala!!); assertNull(rua.s.pedido.endereco)
    }

    @Test fun cobrancaDeDinheiroChamaACasa() {
        for (fala in listOf(
            "quero meu dinheiro", "quero o meu dinheiro", "quero meu pix", "paguei duas vezes", "paguei 2x", "paguei a mais", "mandei o pix duas vezes",
            "fiz o pix duas vezes", "cobraram a mais", "cobraram a mais no cartão", "cobraram duas vezes", "me cobraram errado",
        )) {
            assertTrue(fala, cobraDinheiro(normalizeCommand(fala)))
            for ((onde, p) in listOf("aberto" to depoisDoPedido(), "entregue" to recemEntregue(), "sem pedido" to Papo("12:00"), "montando" to naEntrega())) {
                p.diz(fala); assertEquals("$onde $fala", TextosDaCasa.PESSOA, p.fala); chamouACasa("$onde $fala", p)
            }
        }
        for (fala in listOf(
            "já paguei", "paguei", "quero pagar no dinheiro", "meu dinheiro tá trocado", "vou pagar em dinheiro", "pago duas marmitas no pix",
            "quanto fica a mais o bacon?", "paguei em 2x", "mandei o endereço duas vezes", "quero a chave do meu pix pra pagar",
        )) assertFalse(fala, cobraDinheiro(normalizeCommand(fala)))
    }

    @Test fun quemContestaOCancelamentoChegaACasaTambemNoMenu() {
        for (passo in passosComPedidoFeito) for (fala in listOf("por que cancelou?", "por que?", "como assim?", "não pedi pra cancelar", "eu não cancelei", "mas pq cancelaram?")) {
            val p = canceladoPelaCasa(PaymentMethod.CASH).apply { s = OrderConversationState(step = passo, orderKey = "k0") }.diz(fala)
            assertEquals("$passo $fala", TextosDaCasa.recado(14), p.fala); chamouACasa("$passo $fala", p)
        }
        fun noMenu(haMinutos: Long = 10) = canceladoPelaCasa(PaymentMethod.CASH, haMinutos).apply { s = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "k0") }
        for (fala in listOf("quero fazer outro pedido", "vocês aceitam pix?", "tem pizza hoje?", "1", "3", "por que demora tanto a entrega?")) {
            assertTrue(fala, noMenu().diz(fala).d.effects.isEmpty())
        }
        assertTrue("passada a janela", noMenu(haMinutos = 300).diz("por que?").d.effects.isEmpty())
        val pix = canceladoPelaCasa().diz("meu pedido")
        assertTrue(pix.fala, pix.fala!!.startsWith("O pedido #14 foi cancelado.\nSe você já fez o Pix, responda aqui para a casa devolver o valor."))
        val dinheiro = noMenu().diz("meu pedido"); assertFalse(dinheiro.fala, "Se você já fez o Pix" in dinheiro.fala!!)
    }

    @Test fun notaDezDepoisDaEntregaNaoPedeResposta() {
        for (passo in passosComPedidoFeito) for (fala in listOf("Nota 10", "nota dez", "nota mil", "tava uma delícia, nota 10", "Nota 10!! 👏")) {
            val p = recemEntregue(passo).diz(fala); assertNull("$passo $fala", p.fala); assertTrue(p.d.effects.isEmpty())
        }
        for (fala in listOf("chegou 1", "nota 2", "nota 100", "10")) assertTrue(fala, recemEntregue().diz(fala).fala != null)
        fun aCaminho(passo: OrderStep) = depoisDoPedido().apply {
            abertos = abertos.map { it.copy(status = OrderStatus.OUT_FOR_DELIVERY) }; s = OrderConversationState(step = passo, orderKey = "k0")
        }
        for (passo in passosComPedidoFeito) {
            for (fala in listOf("chegou, obrigada", "nota 10", "tava uma delícia", "recebi")) {
                val p = aCaminho(passo).diz(fala); assertNull("$passo $fala", p.fala); assertTrue("$passo $fala", p.d.effects.isEmpty())
            }
            for (fala in listOf("chegou a marmita errada", "chegou mas a marmita é de outra pessoa", "recebi só metade")) chamouACasa("$passo $fala", aCaminho(passo).diz(fala))
        }
        assertTrue("chegou 1 continua com resposta", aCaminho(OrderStep.MAIN_MENU).diz("chegou 1").fala != null)
    }

    private fun coxinhas() = CardapioDaCasa(
        listOf(Cardapio("c", "Lanches")), listOf(Categoria("cat", "c", "Lanches", variosDeUmaVez = true)),
        listOf(Item("i0", "cat", "10 mini coxinhas", precoCents = 1_200, ordem = 0), Item("i1", "cat", "Refrigerante lata", precoCents = 600, ordem = 1)),
    )

    /** "10" para "10 mini coxinhas" pergunta antes; a pergunta precisa ter saído para valer outro número. */
    @Test fun dezVezesEConfirmadoAntesDeEntrarNoPedido() {
        fun perguntado() = Papo("12:00", coxinhas()).diz("oi", "1", "1", "10").also {
            assertTrue(it.fala, "*10 mini coxinhas*: 10 vezes mesmo?" in it.fala!!); assertTrue(it.s.pedido.montagem.carrinho.isEmpty())
            assertTrue("o 10 mandado antes de ela sair não confirma", it.d.menuRebuilt); assertEquals("não é erro", 0, it.s.invalidCount)
        }
        fun Papo.levou() = s.pedido.montagem.carrinho.map { it.quantidade }
        for (dito in listOf("10", "sim", "sim, 10")) assertEquals(dito, listOf(10), perguntado().diz(dito).levou())
        assertEquals(listOf(1), perguntado().diz("1").levou())

        val p = perguntado(); p.naoSaiu = true; p.diz("10")
        assertTrue(p.fala, "10 vezes mesmo?" in p.fala!!); assertTrue(p.s.pedido.montagem.carrinho.isEmpty())
        p.naoSaiu = false; assertEquals(listOf(10), p.diz("10").levou())

        val d = perguntado().diz("aceita cartão?")
        assertTrue(d.fala, "10 vezes mesmo?" in d.fala!!); assertEquals(listOf(10), d.s.pedido.montagem.aConfirmar); assertEquals(listOf(10), d.diz("sim").levou())

        for (dito in listOf("isso", "isso mesmo", "certo", "ok")) assertEquals(dito, listOf(10), perguntado().diz(dito).levou())
        for (dito in listOf("só 1", "quero 1", "só uma")) assertEquals(dito, listOf(1), perguntado().diz(dito).levou())
        // Antes de a pergunta sair, "ok" e "não" também não valem.
        for (dito in listOf("ok", "não", "só 1")) {
            val q = perguntado(); q.naoSaiu = true; q.diz(dito)
            assertEquals(dito, listOf(10), q.s.pedido.montagem.aConfirmar); assertTrue(q.s.pedido.montagem.carrinho.isEmpty())
        }
        // "Não" repete a pergunta de quantas vezes, sem contar erro.
        val n = perguntado().diz("não")
        assertTrue(n.fala, "quantas vezes?" in n.fala!!); assertEquals(0, n.s.invalidCount); assertTrue(n.d.menuRebuilt); assertEquals(listOf(3), n.diz("3").levou())
        // O preço subiu com a pergunta na tela: pergunta de novo, e só o "sim" seguinte grava.
        val caro = perguntado()
        caro.cardapio = coxinhas().let { c -> c.copy(itens = c.itens.map { it.copy(precoCents = 1_500) }) }
        caro.diz("sim")
        assertTrue(caro.fala, "Dá R$ 150,00." in caro.fala!!); assertTrue(caro.s.pedido.montagem.carrinho.isEmpty()); assertTrue(caro.d.menuRebuilt)
        assertEquals(listOf(10), caro.diz("sim").levou())
    }

    /** Pedido feito às 11h30, prometido para entre [de] e [ate], visto ao meio-dia. */
    private fun comPromessa(passo: OrderStep, ate: String, status: OrderStatus = OrderStatus.ACCEPTED, recebimento: Recebimento = Recebimento.ENTREGA, de: String = "11:40") =
        pedidoFeito(passo, recebimento).apply {
            fun em(h: String) = Instant.parse("2026-12-25T$h:00-03:00").toEpochMilli()
            abertos = abertos.map { it.copy(status = status, previsaoDe = em(de), previsaoAte = em(ate)) }
        }

    private val cadeComOutrasPalavras = listOf(
        "falta muito?", "quanto falta?", "tá vindo?", "saiu?", "saiu pra entrega?", "tá pronta?", "tá pronta a marmita?", "minha marmita já tá pronta?", "já estão prontas?", "foi aceito?",
        "já aceitaram meu pedido?", "faz duas horas que pedi", "faz duas horas que pedi e nada", "pedi 11h30 e até agora nada", "estou esperando", "estou esperando há 1 hora", "to esperando a 40 minutos",
        "nada ainda", "kd meu pedido", "kd", "e o pedido?", "oi, e meu pedido?", "boa tarde, tá a caminho?", "será que já tá vindo?",
    )

    /** "Falta muito?" recebia o menu com a conversa no começo, e tocava o celular da casa logo depois de confirmar. */
    @Test fun cadeComOutrasPalavrasRecebeASituacaoENoAtrasoChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in cadeComOutrasPalavras) for (status in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
            val noPrazo = comPromessa(passo, "12:30", status).diz(fala)
            assertTrue("$passo $status $fala: ${noPrazo.fala}", noPrazo.fala!!.startsWith("*Pedido #14*\n") && "\nPrevisão: entre 11h40 e 12h30.\n" in noPrazo.fala!!)
            assertTrue("$passo $status $fala", noPrazo.d.effects.isEmpty())
            val atrasado = comPromessa(passo, "11:50", status).diz(fala)
            assertTrue("$passo $status $fala: ${atrasado.fala}", "Passou da hora prevista." in atrasado.fala!! && "Avisei a casa" in atrasado.fala!!); chamouACasa("$passo $status $fala", atrasado)
        }
        // Sem pedido aberto, "tá pronta a marmita?" pode ser de quem vai comprar.
        for (fala in cadeComOutrasPalavras) for (passo in listOf(OrderStep.MAIN_MENU, OrderStep.START)) {
            val p = Papo("12:00").apply { s = OrderConversationState(step = passo, orderKey = "k0") }.diz(fala)
            assertFalse("$passo $fala: ${p.fala}", "Previsão" in p.fala.orEmpty()); assertTrue("$passo $fala", p.d.effects.isEmpty())
        }
        for (fala in listOf("falta muito?", "kd meu pedido", "e o pedido?")) assertTrue("o balão seguinte ao menu não some: $fala", temAssunto(normalizeCommand(fala)))
    }

    /** As mesmas palavras com outra coisa junto são recado, e o robô não pode responder por cima. */
    @Test fun recadoComPalavraDeCadeContinuaChegandoNaCasa() {
        for (status in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) for (fala in listOf(
            "estou esperando na esquina", "esperando na porta", "estou esperando o troco", "estou esperando vocês responderem", "falta a coca", "falta muito tempero", "kd o talher", "saiu errado", "saiu caro",
            "foi aceito o pix?", "tá faltando a coca", "não chegou", "nao vem?", "pedi 13h", "faz duas horas que pedi, cancela", "e a sobremesa?", "receberam o pix?",
        )) chamouACasa("$status $fala", comPromessa(OrderStep.COMPLETE, "12:30", status).diz(fala))
    }

    @Test fun jaPossoIrRespondeQuemVaiBuscarEAvisaQuandoEEntrega() {
        for (passo in passosComPedidoFeito) for (fala in listOf("já posso ir?", "posso passar aí?", "oi, já posso ir?")) {
            val preparo = comPromessa(passo, "12:30", recebimento = Recebimento.RETIRADA).diz(fala)
            assertTrue("$passo $fala: ${preparo.fala}", "Em preparo.\nPrevisão: entre 11h40 e 12h30." in preparo.fala!!); assertTrue(preparo.d.effects.isEmpty())
            val pronto = comPromessa(passo, "11:50", OrderStatus.OUT_FOR_DELIVERY, Recebimento.RETIRADA).diz(fala)
            assertTrue("$passo $fala: ${pronto.fala}", "Pronto para retirar." in pronto.fala!!); assertTrue(pronto.d.effects.isEmpty())
            val entrega = comPromessa(passo, "12:30").diz(fala); assertEquals("$passo $fala", TextosDaCasa.recado(14), entrega.fala); chamouACasa("$passo $fala", entrega)
        }
        // Montando outro pedido, o assunto é o de agora.
        assertTrue(naEntrega().apply { abertos = depoisDoPedido().abertos }.diz("0", "já posso ir?").d.effects.isEmpty())
    }

    /** O robô diz "pronto para retirar" e ele continua esperando: pode estar no balcão, ou achar que vão levar. */
    @Test fun quemEsperaPedidoProntoParaRetirarRecebeASituacaoEChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf("estou esperando", "faz duas horas que pedi e nada", "nada ainda")) {
            val p = comPromessa(passo, "12:30", OrderStatus.OUT_FOR_DELIVERY, Recebimento.RETIRADA).diz(fala)
            assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("*Pedido #14*\nPronto para retirar.\n") && "Avisei a casa" in p.fala!!); chamouACasa("$passo $fala", p)
        }
        for (passo in passosComPedidoFeito) for (status in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) for (fala in listOf("tá vindo?", "tá a caminho?", "kd o motoboy", "esperando o entregador", "tô aqui esperando"))
            chamouACasa("$passo $status $fala", comPromessa(passo, "12:30", status, Recebimento.RETIRADA).diz(fala))
        for (status in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) for (fala in listOf("tá pronta?", "falta muito?", "e o pedido?"))
            assertTrue("$status $fala", comPromessa(OrderStep.COMPLETE, "12:30", status, Recebimento.RETIRADA).diz(fala).d.effects.isEmpty())
    }

    /** "Estou aguardando" era calado como cortesia mesmo depois da hora prometida. */
    @Test fun estouAguardandoDepoisDaHoraChamaACasa() {
        for (passo in passosComPedidoFeito) for (status in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
            for (fala in listOf("estou aguardando", "aguardando", "no aguardo", "estou no aguardo", "ok obrigada, estou aguardando")) {
                val p = comPromessa(passo, "11:50", status).diz(fala)
                assertTrue("$passo $status $fala: ${p.fala}", "Passou da hora prevista." in p.fala.orEmpty()); chamouACasa("$passo $status $fala", p)
                val noPrazo = comPromessa(passo, "12:30", status).diz(fala); assertNull("$passo $status $fala", noPrazo.fala); assertTrue(noPrazo.d.effects.isEmpty())
            }
            chamouACasa("esperando", comPromessa(passo, "11:50", status).diz("esperando"))
            for (fala in listOf("ok, aguardo", "obrigada", "👍")) assertNull("$passo $status $fala", comPromessa(passo, "11:50", status).diz(fala).fala)
        }
        // Basta um dos pedidos ter passado da hora.
        val dois = comPromessa(OrderStep.COMPLETE, "12:30").apply { abertos = abertos + comPromessa(OrderStep.COMPLETE, "11:50").abertos.map { it.copy(id = "outro", orderNumber = 15) } }
        chamouACasa("dois", dois.diz("aguardando"))
    }

    /** "Demos uma pausa nos pedidos" embaixo de "Em preparo" parecia dizer que o pedido dele também parou. */
    @Test fun comPedidoNaCasaFechadaOuEmPausaDizQueEleContinuaValendo() {
        val continua = "Seu pedido continua valendo. Só não estamos recebendo pedido novo agora."
        val buscar = "\nPara saber até que horas dá para buscar, mande *falar com a casa*."
        val paradas = listOf("pausa" to CasaAgora(pausa = Pausa.AteEuVoltar), "fechada" to CasaAgora(fechada = Acabou(null)))
        for (passo in passosComPedidoFeito) for ((nome, casa) in paradas) {
            for (fala in listOf("cadê meu pedido?", "meu pedido", "falta muito?")) {
                val p = comPromessa(passo, "12:30").apply { this.casa = casa }.diz(fala)
                assertTrue("$passo $nome $fala: ${p.fala}", p.fala!!.startsWith("*Pedido #14*\nEm preparo.\nPrevisão: entre 11h40 e 12h30.\nTotal: ") && p.fala!!.endsWith("\n\n$continua"))
                assertTrue(p.d.effects.isEmpty()); assertEquals(OrderStep.START, p.s.step)
                assertTrue("o balão seguinte não pode sumir atrás desta resposta", p.d.closedNoticeIssued)
            }
            val pronto = comPromessa(passo, "11:50", OrderStatus.OUT_FOR_DELIVERY, Recebimento.RETIRADA).apply { this.casa = casa }.diz("já posso buscar?")
            assertTrue("$passo $nome: ${pronto.fala}", "Pronto para retirar." in pronto.fala!! && pronto.fala!!.endsWith(continua + if (nome == "fechada") buscar else ""))
            assertTrue(pronto.d.effects.isEmpty())
            chamouACasa("atrasado", comPromessa(passo, "11:50").apply { this.casa = casa }.diz("falta muito?"))
        }
        // Fora do horário: o "oi" conta quando a casa volta, sem dizer que o pedido parou.
        val noite = comPromessa(OrderStep.COMPLETE, "14:40").apply { hora = "14:30" }
        noite.diz("cadê?"); assertTrue(noite.fala, noite.fala!!.endsWith("\n\n$continua"))
        noite.diz("oi"); assertEquals("$continua\nMarmitas: amanhã a partir das 11h", noite.fala)
        noite.diz("oi"); assertNull("o aviso sai uma vez só", noite.fala)
        noite.diz("que horas vocês abrem?"); assertEquals("a pergunta da hora não fica sem resposta", "$continua\nMarmitas: amanhã a partir das 11h", noite.fala)
        chamouACasa("recado", noite.diz("pode deixar na portaria"))
        // Sem pedido na casa, o aviso é o de antes.
        assertEquals("Estamos fechados agora.\nMarmitas: amanhã a partir das 11h", Papo("14:30").diz("oi").fala)
        assertTrue(recemEntregue(hora = "14:30").diz("3").fala!!.endsWith("Estamos fechados agora.\nMarmitas: amanhã a partir das 11h"))
    }

    /** "Que horas chega?" depois de "Entregue" recebia o horário da casa. */
    @Test fun depoisDeEntreguePerguntarQueHorasChegaChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "que horas chega?", "que horas chega na minha casa?", "que horas vai chegar?", "que horas meu pedido chega?", "chega que horas?", "quando chega?", "meu pedido é pra que horas?", "pedido atrasado", "meu pedido tá atrasado", "tá atrasado", "kd meu pedido", "kd",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) { p.diz(fala); assertEquals("$casa $passo $fala", TextosDaCasa.entregueNaoChegou(14), p.fala); chamouACasa("$casa $passo $fala", p) }
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "quanto tempo demora?", "que horas vocês entregam?", "que horas chega se eu pedir agora?", "pedindo agora chega que horas?", "que horas chega no Centro?", "que horas chega a entrega no Centro?", "que horas vocês fecham?", "kd o cardápio?",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) assertTrue("$casa $passo $fala", p.diz(fala).d.effects.isEmpty())
    }

    @Test fun demorouMasChegouEhElogioEChegouComQueixaNao() {
        fun naRua(passo: OrderStep, ate: String) = comPromessa(passo, ate, OrderStatus.OUT_FOR_DELIVERY)
        for (passo in passosComPedidoFeito) {
            for (fala in listOf("demorou mas chegou", "Demorou, mas chegou, obrigada!", "demorou um pouco mas chegou, obrigada", "demorou mas finalmente chegou", "demorou mas chegou, boa tarde", "demorou, chegou, delícia", "atrasou mas chegou tudo certinho 👍"))
                for ((nome, p) in listOf("entregue" to recemEntregue(passo), "na rua" to naRua(passo, "12:30"), "na rua, atrasado" to naRua(passo, "11:50"))) {
                    assertNull("$passo $nome $fala: ${p.diz(fala).fala}", p.fala); assertTrue("$passo $nome $fala", p.d.effects.isEmpty())
                }
            for (fala in listOf(
                "demorou e chegou frio", "demorou mas chegou frio", "chegou, demorou muito", "chegou mas demorou demais", "chegou, obrigada, mas demorou demais", "demorou mas chegou pouco", "demorou mas não chegou tudo", "demorou muito", "demorou e chegou", "demorou, chegou tarde, obrigada",
            )) { chamouACasa("$passo entregue $fala", recemEntregue(passo).diz(fala)); chamouACasa("$passo atrasado $fala", naRua(passo, "11:50").diz(fala)) }
        }
    }

    @Test fun horarioDaCasaComPedidoAbertoRecebeOHorario() {
        for (passo in passosComPedidoFeito) {
            for (fala in listOf("que horas vocês fecham?", "até que horas vocês ficam abertos?", "vocês fecham que horas?", "que horas abre?")) {
                val p = comPromessa(passo, "12:30").diz(fala)
                assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("Marmitas: agora, até as 14h.")); assertTrue(p.d.effects.isEmpty())
            }
            for (fala in listOf("que horas vocês entregam?", "que horas chega?", "cadê meu pedido? que horas vocês fecham?")) {
                val p = comPromessa(passo, "12:30").diz(fala); assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("*Pedido #14*\nEm preparo.\nPrevisão: entre 11h40 e 12h30."))
            }
        }
    }

    /** A cobrança vinha junto da pergunta do horário, e o robô respondia só o horário. */
    @Test fun cobrancaJuntoDaPerguntaDoHorarioNaoSePerde() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "que horas vocês fecham? to esperando", "que horas fecham? e meu pedido", "que horas vocês fecham? kd meu pedido", "que horas vocês fecham? falta muito?", "que horas vocês fecham? já faz 2 horas que pedi",
            "vocês fecham que horas? e nada do pedido", "que horas vocês fecham? não chegou nada ainda", "to esperando, que horas vocês fecham?", "que horas fecham? passou da hora",
        )) {
            chamouACasa("$passo $fala", comPromessa(passo, "11:50").diz(fala))
            val noPrazo = comPromessa(passo, "12:30").diz(fala)
            if ("não chegou" !in fala) assertTrue("$passo $fala: ${noPrazo.fala}", noPrazo.fala!!.startsWith("*Pedido #14*\nEm preparo.\nPrevisão: ") && noPrazo.d.effects.isEmpty())
        }
    }

    @Test fun horarioDaCasaComPedidoAtrasadoTrazASituacaoSemCalarORobo() {
        val doPedido = "*Pedido #14*\nEm preparo.\nPassou da hora prevista.\nTotal: "
        val chamar = "Para chamar a casa, mande *falar com a casa*."
        for (passo in passosComPedidoFeito) for (fala in listOf("que horas vocês fecham?", "vocês fecham que horas?")) {
            val p = comPromessa(passo, "11:50").diz(fala)
            assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("Marmitas: agora, até as 14h.\n\n$doPedido") && "\n\n$chamar\n\n1 Fazer pedido" in p.fala!!)
            assertEquals(OrderStep.MAIN_MENU, p.s.step); assertTrue(p.d.effects.isEmpty())
            chamouACasa("a frase ensinada funciona", p.diz("falar com a casa"))
            val fechada = comPromessa(passo, "11:50").apply { hora = "14:30" }.diz(fala)
            assertTrue("$passo $fala: ${fechada.fala}", fechada.fala!!.startsWith("Estamos fechados agora.\nMarmitas: amanhã a partir das 11h\n\n$doPedido") && fechada.fala!!.endsWith(chamar))
            assertEquals(OrderStep.START, fechada.s.step); assertTrue(fechada.d.effects.isEmpty())
        }
    }

    @Test fun compraNovaDepoisDeEntregueNaoCalaORobo() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "quero outra marmita, que horas chega?", "quero fazer outro pedido, que horas chega?", "quero pedir de novo, que horas chega?", "fazendo o pedido agora chega que horas?", "mais uma marmita chega que horas?",
            "se eu quiser outra que horas chega?", "vou querer outra, chega que horas?", "caso eu peça agora que horas chega?",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) { p.diz(fala); assertTrue("$casa $passo $fala: ${p.fala}", p.d.effects.isEmpty()); assertTrue("$casa $passo $fala", p.s.step != OrderStep.HANDOFF) }
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "que horas chega?", "quando chega?", "meu outro pedido não chegou", "que horas chega meu outro pedido?", "quero saber que horas chega", "quero meu pedido, que horas chega?", "pedi mais uma marmita, que horas chega?", "mais uma vez, que horas chega?",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) chamouACasa("$casa $passo $fala", p.diz(fala))
    }

    /** Horas depois a conversa está no começo, e quem cobrava o pedido atrasado recebia só o menu. */
    @Test fun cobrancaDePedidoAtrasadoNoComecoENoMenuChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "e aí meu pedido?", "status do pedido", "como ta meu pedido?", "que hrs chega?", "era pra ter chegado", "passou da hora", "pedi e nada", "esperando meu almoço", "ninguém apareceu", "1 hora esperando", "mais de 1 hora e nada",
            "nada do entregador", "nada da marmita", "passou do horário", "já tem 1 hora", "falta muito pra entregar?", "qual horário chega?", "como está o pedido?", "mais de uma hora", "fiz pedido e nada", "vai entregar?", "vão entregar hoje?", "vcs vão entregar?", "já entregaram?", "entregou?", "mandaram?", "e a entrega?", "o pedido?", "pedido 12?", "oi, o pedido?", "e o motoboy?", "e a comida?", "nada?", "e aí, nada?", "queria saber do meu pedido", "tem alguém aí?", "tem como ver meu pedido?", "bom dia, esqueceram de mim?",
        )) chamouACasa("$passo $fala", comPromessa(passo, "11:50").diz(fala))
        for (passo in listOf(OrderStep.START, OrderStep.MAIN_MENU)) {
            val p = comPromessa(passo, "11:50").diz("era pra ter chegado"); assertTrue(p.fala, "Passou da hora prevista." in p.fala!!)
            assertNull("no prazo, \"nada\" é cortesia", comPromessa(passo, "12:30").diz("nada?").fala)
        }
    }

    /** A casa esqueceu de marcar "Entregue", e à noite ele volta para comprar: só a cobrança clara chama. */
    @Test fun pedidoEsquecidoPelaCasaNaoCalaQuemVoltaParaComprar() {
        fun atrasadoHa(passo: OrderStep, ate: String) = comPromessa(passo, ate, de = "06:30")
        for (ate in listOf("11:50", "07:00")) for (passo in listOf(OrderStep.START, OrderStep.MAIN_MENU)) for (fala in listOf("oi, é a joana", "oi sou a Maria", "bom dia flor do dia")) {
            val p = atrasadoHa(passo, ate).diz(fala)
            assertTrue("$ate $passo $fala: ${p.fala}", p.d.effects.isEmpty() && p.s.step == OrderStep.MAIN_MENU && "1 Fazer pedido" in p.fala!!)
        }
        for (fala in listOf("sou a Maria", "aqui é a Maria", "aqui é o Pedro", "boa noite, aqui é o Pedro", "oi, eu sou o Pedro", "bom dia flor")) assertTrue(fala, atrasadoHa(OrderStep.START, "11:50").diz(fala).d.effects.isEmpty())
        for (fala in listOf("uma grande", "um pf", "me passa a lista", "rua das flores, 120")) {
            val p = atrasadoHa(OrderStep.START, "07:00").diz(fala)
            assertTrue("$fala: ${p.fala}", p.d.effects.isEmpty() && p.s.step == OrderStep.MAIN_MENU && "1 Fazer pedido" in p.fala!!)
        }
        for (passo in passosComPedidoFeito) for (fala in listOf("cadê meu pedido?", "e aí meu pedido?", "vai entregar?", "passou da hora", "1 hora esperando")) chamouACasa("$passo $fala", atrasadoHa(passo, "07:00").diz(fala))
        // O limite: 3 horas depois da hora prometida (agora são 12h).
        chamouACasa("até 3 horas", atrasadoHa(OrderStep.START, "09:00").diz("ninguém me avisou"))
        assertTrue(atrasadoHa(OrderStep.START, "08:59").diz("ninguém me avisou").d.effects.isEmpty())
    }

    /** O "oi" na frente não pode esconder a cobrança: só sai da regra quem diz o nome e nada mais. */
    @Test fun cumprimentoNaFrenteNaoEscondeACobranca() {
        for (passo in listOf(OrderStep.START, OrderStep.MAIN_MENU)) for (fala in listOf(
            "oi, to aqui na frente esperando", "boa noite, esperando na esquina", "oi, falta a coca", "oi, num chegou", "oi, não vem mais?", "boa noite, estou esperando desde as 11h", "oi, ninguém responde",
            "oi, e a coca", "oi, e a sobremesa", "oi, e o motoboy", "oi, sou a Maria e não chegou nada",
        )) chamouACasa("$passo $fala", comPromessa(passo, "11:50").diz(fala))
    }

    @Test fun quemEstaComprandoComPedidoAtrasadoContinuaComORobo() {
        for (fala in listOf(
            "oi", "boa tarde", "bom dia pessoal", "oi, tudo bem?", "boa tarde quero uma marmita", "quero uma marmita", "uma marmita", "duas marmitas", "marmita", "bebidas", "quero pedir", "quero fazer outro pedido", "quero fazer meu pedido", "gostaria de fazer um pedido",
            "o mesmo de sempre", "tem coca?", "tem feijoada hoje?", "ainda tem marmita?", "vocês têm sobremesa?", "o que tem hoje?", "o que vem na marmita?", "qual o cardápio de hoje?", "quais os sabores?", "meu pedido é uma marmita", "anota meu pedido", "me vê uma marmita", "manda uma marmita",
            "quanto custa a marmita?", "qual o valor da grande?", "vocês entregam no centro?", "aceita cartão?", "que horas abre?", "vocês fazem marmita fitness?", "tem promoção?", "serve quantas pessoas?", "vem talher?", "x salada", "o que dá pra comer?", "obrigado, bom trabalho", "vocês entregam hoje?", "vai entregar no centro?", "pedido", "1", "2", "frango grelhado", "coca cola", "10 mini coxinhas", "boa noite, quentinha, obrigada", "uma pizza grande", "duas quentinhas pra já",
        )) {
            val p = comPromessa(OrderStep.START, "11:50").diz(fala)
            assertTrue("$fala: ${p.fala}", p.d.effects.isEmpty() && p.s.step != OrderStep.HANDOFF && p.fala != null)
        }
    }

    @Test fun avisoDeFechadaComPedidoAtrasadoOuCarrinhoComecado() {
        val continua = "Seu pedido continua valendo."
        val guardado = "O pedido que você estava montando está guardado por 2 horas."
        val atrasado = comPromessa(OrderStep.START, "11:50").apply { hora = "14:30" }.diz("oi")
        assertEquals("Estamos fechados agora.\nMarmitas: amanhã a partir das 11h", atrasado.fala)
        val dois = comPromessa(OrderStep.START, "14:40").apply { hora = "14:30"; abertos = abertos + comPromessa(OrderStep.START, "11:50").abertos.map { it.copy(id = "outro", orderNumber = 15) } }.diz("oi")
        assertFalse(dois.fala, continua in dois.fala!!)
        for (casa in listOf(CasaAgora(pausa = Pausa.AteEuVoltar), CasaAgora(fechada = Acabou(null)))) {
            val p = naEntrega().apply { abertos = comPromessa(OrderStep.START, "14:30").abertos; diz("0"); this.casa = casa; s = s.copy(step = OrderStep.START) }.diz("cadê meu pedido?")
            assertTrue(p.fala, continua in p.fala!! && p.fala!!.endsWith("\n$guardado")); assertEquals(1, p.s.pedido.montagem.carrinho.size)
        }
    }
}
