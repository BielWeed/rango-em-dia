package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.ui.MotivoDaRecusa
import com.barberflow.app.adega.ui.recadoDaRecusa
import com.barberflow.app.adega.ui.recadoDaRecusaDeNovo
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pausa
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.cardapio.trocoDoPedido
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** O Pix do pedido ao comprovante: quem pede a chave antes da hora, e a foto que chega em qualquer momento do pedido aberto. */
class OPixInteiroTest {
    private class Papo(var hora: String = "12:00") {
        val cardapio = SampleRestaurante.cardapio("marmita")
        var casa = CasaAgora()
        var abertos: List<Order> = emptyList()
        var pixCancelado: Order? = null
        var cancelado: Order? = null
        var naoSaiu = false
        var ajuste: (LojaNoTurno) -> LojaNoTurno = { it }
        private var chaves = 0
        private val conversa = ConversaDoRestaurante { "k${++chaves}" }
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String? get() = (d.reply as OrderReply.Texto?)?.corpo
        val agora: Long get() = Instant.parse("2026-12-25T$hora:00-03:00").toEpochMilli()

        private fun ctx(): OrderTurnContext {
            val instante = Instant.ofEpochMilli(agora)
            val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 660, 660, 840) } }
            val loja = ajuste(SampleRestaurante.loja(cardapio, instante).copy(casa = casaNoTurno(cardapio, turnos, casa, instante, SampleRestaurante.FUSO)))
            return AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer(), openOrders = abertos, now = agora)
                .copy(loja = loja, closedNoticeDelivered = true, pixCancelado = pixCancelado, cancelado = cancelado, screenUndelivered = naoSaiu)
        }

        fun diz(vararg falas: String) = apply { for (f in falas) vai(OrderInput(f, MediaKind.TEXT)) }
        fun manda(tipo: MediaKind, legenda: String = "") = vai(OrderInput(legenda, tipo))
        private fun vai(i: OrderInput) = apply { d = conversa.responder(s, i, ctx()) as OrderDecision.Reply; s = d.next }
    }

    private fun noPagamento(semPix: Boolean = false, hora: String = "12:00") = Papo(hora).apply { if (semPix) ajuste = SEM_PIX }.diz("oi", "1", "1", "2", "1", "1", "pronto", "1", "2")
        .also { assertEquals(Parte.PAGAMENTO, it.s.pedido.parte) }
    private fun noResumo(forma: String, semPix: Boolean = false) = noPagamento(semPix).diz(forma).also { assertEquals(Parte.RESUMO, it.s.pedido.parte) }

    /** "Manda a chave" virava "para mandar um recado, mande 2", e o pedido da chave ia parar no papel da cozinha. */
    @Test fun quemPedeAChaveAntesDeConfirmarSabeQueElaVemDepois() {
        val depois = "A chave Pix vai na próxima mensagem, assim que você confirmar"
        val semPix = "A casa não está aceitando Pix agora."
        for (fala in PEDEM_A_CHAVE) {
            confere("pagamento", fala, noPagamento(), "$depois o pedido.", "💳 *Como vai pagar?*")
            confere("resumo no Pix", fala, noResumo("Pix"), "$depois. Para confirmar, mande 1.", "*1*  ✅ Confirmar pedido")
            for ((forma, dito) in listOf("cartão" to "no cartão", "sem troco" to "em dinheiro"))
                confere("resumo $forma", fala, noResumo(forma), "Este pedido está $dito. Para pagar no Pix, mande 4 e mude o pagamento. $depois.", "*4*  🔁 Mudar entrega ou pagamento")
            confere("observação", fala, noResumo("Pix").diz("2", "sem cebola", "2"), "$depois. Para confirmar, mande 1.", "Observação: sem cebola", ficaNaParte = false)
            confere("observação, sem Pix", fala, noResumo("cartão", semPix = true).diz("2"), semPix, "*1*  ✅ Confirmar pedido", ficaNaParte = false)
            confere("pagamento, sem Pix", fala, noPagamento(semPix = true), semPix, "💳 *Como vai pagar?*")
            confere("resumo, sem Pix", fala, noResumo("cartão", semPix = true), semPix, "*1*  ✅ Confirmar pedido")
        }
    }

    /** Na pergunta do endereço, "manda a chave" virava a rua dele. O que só fala de chave continua sendo endereço. */
    @Test fun pedirAChaveNoEnderecoNaoViraARua() {
        fun noEndereco() = Papo().diz("oi", "1", "1", "2", "1", "1", "pronto", "1", "1", "1").also { assertEquals(Parte.ENDERECO, it.s.pedido.parte) }
        // Ele ainda não escolheu como paga: prometer a chave seria escolher por ele.
        val depois = "Se você pagar no Pix, a chave vai assim que você confirmar o pedido."
        for (fala in PEDEM_A_CHAVE) {
            confere("endereço", fala, noEndereco(), depois, "Rua, número e um ponto de referência?")
            confere("conferência", fala, noEndereco().diz("Rua das Flores, 120"), depois, "Rua das Flores, 120")
        }
        val noPix = noResumo("Pix").diz("4", "1", "1", "1"); assertEquals(Parte.ENDERECO, noPix.s.pedido.parte); assertEquals(Pagamento.PIX, noPix.s.pedido.pagamento)
        confere("endereço, já no Pix", "manda a chave", noPix, "A chave Pix vai na próxima mensagem, assim que você confirmar o pedido.", "Rua, número e um ponto de referência?")
        confere("casa sem Pix", "manda a chave", noEndereco().apply { ajuste = SEM_PIX }, "A casa não está aceitando Pix agora.", "Rua, número e um ponto de referência?")
        for (rua in listOf("Rua das Chaves, 10", "Rua X, 10, portão da chave quebrada", "Rua X, 10, deixa a chave com o porteiro")) assertEquals(rua, noEndereco().diz(rua).s.pedido.endereco)
    }

    private fun confere(onde: String, fala: String, p: Papo, resposta: String, tela: String, ficaNaParte: Boolean = true) {
        val antes = p.s.pedido; p.diz(fala); val nome = "$onde: $fala: ${p.fala}"
        assertTrue(nome, p.fala!!.startsWith("$resposta\n")); assertTrue(nome, tela in p.fala!!)
        assertEquals(nome, if (ficaNaParte) antes else antes.copy(parte = Parte.RESUMO, mostrados = p.s.pedido.mostrados), p.s.pedido)
        assertEquals("não é erro: $nome", 0, p.s.invalidCount); assertFalse(nome, p.d.unrecognizedInput); assertTrue(nome, p.d.effects.isEmpty())
    }

    /** O outro robô que repete "manda a chave" não vira laço, e passado o teto a frase continua fora do papel da cozinha. */
    @Test fun pedirAChaveTemOTetoDasDuvidas() {
        val p = noResumo("Pix").diz("2"); repeat(5) { p.diz("manda a chave"); assertEquals(0, p.s.invalidCount) }
        p.diz("manda a chave"); assertEquals(1, p.s.invalidCount); assertEquals("", p.s.pedido.observacao)
        p.diz("manda a chave", "manda a chave"); assertEquals("a casa é chamada", OrderStep.HANDOFF, p.s.step); assertEquals("", p.s.pedido.observacao)
    }

    @Test fun outraChaveContinuaSendoRecado() {
        val p = noResumo("Pix").diz("2", "a chave do portão está com o porteiro"); assertEquals("a chave do portão está com o porteiro", p.s.pedido.observacao)
        val junto = noResumo("Pix").diz("2", "sem cebola e manda a chave do cadeado"); assertEquals("sem cebola e manda a chave do cadeado", junto.s.pedido.observacao)
        val noResumo = noResumo("Pix").diz("a chave do portão está com o porteiro"); assertEquals("a chave do portão está com o porteiro", noResumo.s.pedido.observacao)
        for (fala in listOf("pix", "no pix")) assertEquals(fala, Pagamento.PIX, noPagamento().diz(fala).s.pedido.pagamento)
    }

    /** O pedido da chave chegou antes de a tela sair, ou depois que a casa fechou: a tela volta e nada é confirmado. */
    @Test fun chavePedidaComATelaPresaOuComACasaFechada() {
        val presa = noResumo("Pix").apply { naoSaiu = true }.diz("manda a chave"); assertTrue(presa.fala, presa.fala!!.startsWith("A chave Pix vai na próxima mensagem"))
        assertTrue("a tela nova precisa sair antes de valer", presa.d.menuRebuilt); assertEquals(Parte.RESUMO, presa.s.pedido.parte)
        val fechou = noPagamento().apply { hora = "14:20" }.diz("manda a chave"); assertTrue(fechou.fala, fechou.fala!!.startsWith("🕐 Estamos fechados agora."))
    }

    // ---- O comprovante

    private fun comPix(p: Papo, status: OrderStatus = OrderStatus.NEW, jeito: Recebimento = Recebimento.ENTREGA, forma: PaymentMethod = PaymentMethod.PIX) = p.apply {
        abertos = listOf(AdegaTestFixture.sampleOrder(orderNumber = 14, status = status, createdAt = agora - 1_800_000L).copy(paymentMethod = forma, recebimento = jeito))
    }
    private fun parado(passo: OrderStep) = Papo().apply { s = OrderConversationState(step = passo, orderKey = "k0") }
    private fun montando() = mapOf(
        "na lista" to { Papo().diz("oi", "1", "1") }, "no carrinho" to { Papo().diz("oi", "1", "1", "2", "1", "1", "pronto") }, "no pagamento" to { noPagamento() },
        "no resumo" to { noResumo("Pix") }, "na observação" to { noResumo("Pix").diz("2") }, "apagando os dados" to { Papo().diz("oi", "5") },
    )

    /** Com o pedido na rua ou pronto no balcão, a foto do Pix virava "não consigo ver foto", e no meio de outro pedido também. */
    @Test fun comprovanteValeParaTodoPedidoAbertoNoPix() {
        val casas = mapOf<String, Papo.() -> Unit>("aberta" to {}, "fechada" to { hora = "14:20" }, "em pausa" to { casa = CasaAgora(pausa = Pausa.AteEuVoltar) })
        val conversas = listOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE).associate { passo -> "$passo" to { parado(passo) } } + montando()
        for (status in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) for (jeito in Recebimento.entries) for ((casa, muda) in casas) for ((conversa, faz) in conversas)
            for (tipo in listOf(MediaKind.IMAGE, MediaKind.DOCUMENT, MediaKind.IMAGE_WITH_CAPTION)) {
                val nome = "$status $jeito $casa $conversa $tipo"
                val p = comPix(faz().apply(muda), status, jeito); val antes = p.s
                p.manda(tipo, if (tipo == MediaKind.IMAGE_WITH_CAPTION) "📷 segue o pix" else "")
                // Com o pedido na rua, a foto sem legenda pode ser da comida que chegou.
                val resposta = if (status == OrderStatus.OUT_FOR_DELIVERY) "Recebi sua imagem e avisei a casa. Quem confere o Pix do pedido #14 é ela." + if (tipo == MediaKind.IMAGE) " Se a foto é de outra coisa, escreva aqui." else ""
                    else "Recebi sua imagem e avisei a casa. Quem confere o Pix do pedido #14 é ela."
                val fala = p.fala.orEmpty()
                assertEquals("$nome: carrinho", antes.pedido.montagem.carrinho, p.s.pedido.montagem.carrinho)
                assertFalse(nome, "não consigo" in fala); assertEquals(nome, listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)), p.d.effects)
                assertEquals(nome, 0, p.s.invalidCount); assertEquals(nome, 0, p.s.mediaCount)
                // A casa fechou no meio do pedido: não há pergunta a repetir. Ele lê o recibo e o aviso, e o carrinho espera.
                if (antes.step == OrderStep.PEDIDO && casa == "fechada") {
                    assertTrue("$nome: $fala", fala.startsWith("$resposta\n\n") && "pedido continua valendo" in fala); assertEquals(nome, OrderStep.START, p.s.step); continue
                }
                if (antes.step == OrderStep.PEDIDO || antes.step == OrderStep.LGPD_CONFIRM) assertTrue("$nome: a pergunta volta: $fala", fala.startsWith("$resposta\n") && fala.length > resposta.length + 10)
                else assertEquals(nome, resposta, fala)
                assertEquals(nome, antes.step, p.s.step); assertEquals(nome, antes.pedido.parte, p.s.pedido.parte); assertEquals(nome, antes.pedido.montagem.tela, p.s.pedido.montagem.tela)
            }
    }

    /** No meio de outro pedido, o "1" que vem logo depois da foto continua respondendo à pergunta, e o recibo dela não se perde. */
    @Test fun comprovanteNoMeioDeOutroPedidoNaoSeguraAResposta() {
        val p = comPix(noPagamento(), OrderStatus.ACCEPTED).manda(MediaKind.IMAGE)
        assertNull((p.d.reply as OrderReply.Texto).comprovanteDe); assertEquals("Recebi sua imagem e avisei a casa. Quem confere o Pix do pedido #14 é ela.", p.d.aviso)
        assertTrue(p.fala, "💳 *Como vai pagar?*" in p.fala!!); assertEquals(Parte.RESUMO, p.diz("1").s.pedido.parte)
        assertEquals("parado, a resposta segura o que vem atrás dela", 14, (comPix(parado(OrderStep.COMPLETE)).manda(MediaKind.IMAGE).d.reply as OrderReply.Texto).comprovanteDe)
    }

    @Test fun fotoQueNaoEDeUmPixAbertoContinuaComoAntes() {
        val dinheiro = comPix(noPagamento(), forma = PaymentMethod.CASH).manda(MediaKind.IMAGE); assertTrue(dinheiro.fala, "não consigo ouvir áudio nem ver foto" in dinheiro.fala!!)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), dinheiro.d.effects)
        val velho = comPix(parado(OrderStep.START)).apply { abertos = abertos.map { it.copy(createdAt = agora - 13 * 3_600_000L) } }.manda(MediaKind.IMAGE)
        assertTrue("o que a casa esqueceu aberto ontem não é assunto: ${velho.fala}", "não consigo" in velho.fala!!)
        // Dois Pix: a casa é avisada do comprovante, e o robô não escolhe um dos números.
        val dois = comPix(parado(OrderStep.COMPLETE)).apply { abertos = abertos + abertos.single().copy(id = "outro", orderNumber = 15, status = OrderStatus.OUT_FOR_DELIVERY, createdAt = agora - 60_000L) }
        assertEquals("Recebi sua imagem e avisei a casa. Quem confere o Pix é ela.", dois.manda(MediaKind.IMAGE).fala); assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)), dois.d.effects)
        dois.abertos = dois.abertos.map { it.copy(status = OrderStatus.OUT_FOR_DELIVERY) }
        assertEquals("Recebi sua imagem e avisei a casa. Quem confere o Pix é ela. Se a foto é de outra coisa, escreva aqui.", dois.manda(MediaKind.IMAGE).fala)
        // Com um Pix cancelado, quem decide de qual pedido é o dinheiro é uma pessoa.
        for ((nome, p) in listOf("na rua" to comPix(parado(OrderStep.COMPLETE), OrderStatus.OUT_FOR_DELIVERY), "montando" to comPix(noPagamento()))) {
            p.pixCancelado = p.abertos.single().copy(id = "cancelado", orderNumber = 9, status = OrderStatus.CANCELLED); p.manda(MediaKind.IMAGE)
            assertEquals(nome, OrderStep.HANDOFF, p.s.step); assertFalse(nome, "#" in p.fala!!)
        }
    }

    @Test fun legendaComQueixaChamaACasaComOPixAvisado() {
        val efeitos = listOf(AttentionReason.PIX_RECEIPT, AttentionReason.HUMAN).map { OrderEffect.MarkAttention(it) }
        for ((nome, p) in listOf("parado" to comPix(parado(OrderStep.COMPLETE), OrderStatus.OUT_FOR_DELIVERY), "montando" to comPix(noPagamento(), OrderStatus.OUT_FOR_DELIVERY))) {
            p.manda(MediaKind.IMAGE_WITH_CAPTION, "📷 segue o pix, e veio errado"); assertEquals("$nome: ${p.fala}", OrderStep.HANDOFF, p.s.step); assertEquals(nome, efeitos, p.d.effects)
        }
        val alergia = comPix(parado(OrderStep.COMPLETE), OrderStatus.OUT_FOR_DELIVERY).manda(MediaKind.IMAGE_WITH_CAPTION, "📷 o pix, e tenho alergia a camarão"); assertEquals(efeitos, alergia.d.effects)
    }

    // ---- "Chave", com o pedido já na casa

    /** Copiar só a chave no celular é impossível dentro da mensagem do pedido: ela sai sozinha, e a conversa fica onde estava. */
    @Test fun comPedidoNoPixAChaveSaiSozinha() {
        val conversas = listOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE).associate { passo -> "$passo" to { parado(passo) } } + montando()
        for ((conversa, faz) in conversas) for (fala in listOf("chave", "manda a chave", "manda a chave pix de novo", "qual a chave pix?", "Chave!")) for (status in listOf(OrderStatus.NEW, OrderStatus.OUT_FOR_DELIVERY)) for (hora in listOf("12:00", "20:00")) {
            // Já no Pix ou escolhendo como paga, o segundo pedido muda a resposta em qualquer hora: [aChaveComOutroPedidoGuardadoNoPixTemDono].
            if (conversa in listOf("no pagamento", "no resumo", "na observação")) continue
            val p = comPix(faz().apply { this.hora = hora }, status); val antes = p.s; p.diz(fala); val nome = "$conversa $fala $status $hora: ${p.fala}"
            assertEquals(nome, "pix@cantinadavila.exemplo", p.fala); assertEquals(nome, antes.step, p.s.step); assertTrue(nome, p.d.effects.isEmpty())
            if (antes.step != OrderStep.COMPLETE) assertEquals(nome, antes, p.s)
        }
        val dois = comPix(parado(OrderStep.COMPLETE)).apply { abertos = abertos + abertos.single().copy(id = "outro", orderNumber = 15) }; assertEquals("pix@cantinadavila.exemplo", dois.diz("chave").fala)
        assertEquals("a casa parou de aceitar, mas ele ainda precisa pagar", "pix@cantinadavila.exemplo", comPix(parado(OrderStep.COMPLETE)).apply { ajuste = SEM_PIX }.diz("chave").fala)
    }

    /** Com o #14 aberto e o segundo pedido por confirmar, mandar a chave faria ele pagar um pedido que ninguém gravou. */
    @Test fun aChaveDoSegundoPedidoSoVemDepoisDeConfirmar() {
        val doNovo = "A chave deste pedido novo vai na próxima mensagem, assim que você confirmar."
        for (fala in listOf("chave", "manda a chave pix de novo", "qual a chave pix?", "qual o pix?")) for (status in listOf(OrderStatus.NEW, OrderStatus.OUT_FOR_DELIVERY)) for (dois in listOf(false, true)) {
            fun aberto(p: Papo) = comPix(p, status).apply { if (dois) abertos = abertos + abertos.single().copy(id = "outro", orderNumber = 15) }
            // Com dois abertos no Pix, o robô não escolhe um número.
            val aviso = "$doNovo " + if (dois) "Para a chave dos outros pedidos, mande 0 e depois *chave*." else "Para a chave do pedido #14, mande 0 e depois *chave*."
            confere("pagamento", fala, aberto(noPagamento()), aviso, "💳 *Como vai pagar?*")
            confere("resumo", fala, aberto(noResumo("Pix")), aviso, "*1*  ✅ Confirmar pedido")
            confere("observação", fala, aberto(noResumo("Pix").diz("2", "sem cebola", "2")), aviso, "Observação: sem cebola", ficaNaParte = false)
        }
        // O outro não é no Pix: não há duas chaves a confundir, e o texto é o de sempre.
        confere("outro em dinheiro", "chave", comPix(noResumo("Pix"), forma = PaymentMethod.CASH), "A chave Pix vai na próxima mensagem, assim que você confirmar. Para confirmar, mande 1.", "*1*  ✅ Confirmar pedido")
        assertFalse(comPix(noResumo("Pix")).diz("chave").fala!!, "pix@" in comPix(noResumo("Pix")).diz("chave").fala!!)
    }

    /** Todas as telas a que se chega do resumo sem desfazer o Pix escolhido: as de "Mudar o pedido" e as de "Mudar entrega ou pagamento". */
    private fun depoisDoResumoNoPix(): Map<String, Papo> {
        val vistas = linkedMapOf<String, Papo>(); val fila = ArrayDeque(listOf(noResumo("Pix")))
        while (fila.isNotEmpty()) {
            val p = fila.removeFirst(); val pedido = p.s.pedido
            if (p.s.step != OrderStep.PEDIDO || pedido.pagamento != Pagamento.PIX) continue
            val onde = if (pedido.parte == Parte.MONTANDO) "MONTANDO ${pedido.montagem.tela}" else "${pedido.parte}"
            if (vistas.putIfAbsent(onde, p) != null) continue
            // No resumo o 1 confirma, e aí já não falta nada.
            for (fala in if (pedido.parte == Parte.ENDERECO) listOf("Rua das Flores, 120") else ((if (pedido.parte == Parte.RESUMO) 2 else 1)..9).map { "$it" } + "pronto")
                fila += Papo().apply { s = p.s.copy(invalidCount = 0) }.diz(fala)
        }
        return vistas
    }

    /** Ele já escolheu Pix e voltou do resumo para mudar alguma coisa: o pedido continua sem estar gravado, e a chave na mão seria dinheiro pago por nada. */
    @Test fun quemJaEscolheuPixEVoltouDoResumoNaoRecebeAChave() {
        val telas = depoisDoResumoNoPix(); val partes = telas.values.map { it.s.pedido.parte }.toSet()
        assertEquals("${telas.keys}", setOf(Parte.RESUMO, Parte.OBSERVACAO, Parte.MUDAR, Parte.RECEBER, Parte.BAIRRO, Parte.ENDERECO, Parte.CONFERE_ENDERECO, Parte.MONTANDO), partes)
        assertTrue("a montagem tem mais de uma tela: ${telas.keys}", telas.keys.count { it.startsWith("MONTANDO") } >= 3)
        for ((onde, parada) in telas) for (fala in listOf("chave", "manda a chave pix de novo", "qual o pix?")) for (outro in listOf(true, false)) {
            val p = Papo().apply { s = parada.s }.let { if (outro) comPix(it) else it }; val antes = p.s.pedido; val tela = parada.fala!!.trim().lines().last(); p.diz(fala)
            val nome = "$onde, outro=$outro, $fala: ${p.fala}"
            assertFalse(nome, "pix@" in p.fala!!); assertTrue(nome, "assim que você confirmar" in p.fala!!.lines().first()); assertTrue(nome, p.d.effects.isEmpty()); assertEquals(nome, 0, p.s.invalidCount)
            if (antes.parte != Parte.OBSERVACAO) { assertEquals(nome, antes, p.s.pedido); assertTrue("a pergunta volta: $nome", p.fala!!.trim().endsWith(tela)) } else assertEquals(nome, Parte.RESUMO, p.s.pedido.parte)
        }
    }

    /** Sem Pix neste pedido, a chave só pode ser a do #14: antes de escolher o pagamento, e depois de trocar o Pix por dinheiro. */
    @Test fun semPixNestePedidoAChaveContinuaSendoADoAberto() {
        val passos = listOf("oi", "1", "1", "2", "1", "1", "pronto", "1", "1", "1", "Rua das Flores, 120"); val partes = mutableSetOf<Parte>()
        for (n in 3..passos.size) {
            val p = comPix(Papo().diz(*passos.take(n).toTypedArray())); val antes = p.s; partes += antes.pedido.parte
            assertNull("${antes.pedido.parte}", antes.pedido.pagamento); p.diz("chave"); assertEquals("${antes.pedido.parte}", "pix@cantinadavila.exemplo", p.fala); assertEquals(antes, p.s)
        }
        assertEquals(setOf(Parte.MONTANDO, Parte.RECEBER, Parte.BAIRRO, Parte.ENDERECO, Parte.CONFERE_ENDERECO), partes)
        for (volta in listOf("3", "4")) {
            val p = comPix(noResumo("Pix").diz("4", "2", "sem troco")); assertEquals(Pagamento.DINHEIRO, p.s.pedido.pagamento)
            p.diz(volta); assertTrue("${p.s.pedido.parte}", p.s.pedido.parte in setOf(Parte.MONTANDO, Parte.MUDAR)); assertEquals(volta, "pix@cantinadavila.exemplo", p.diz("chave").fala)
        }
    }

    /** O segundo pedido, no Pix, ficou guardado. Aqui ele pode querer pagar o #14: a chave sai, dizendo de quem é e que o outro não foi enviado. */
    @Test fun aChaveComOutroPedidoGuardadoNoPixTemDono() {
        val naoFoi = "O pedido que você estava montando ainda não foi enviado."
        val umSo = "💳 *Chave Pix do pedido #14:*\n\npix@cantinadavila.exemplo\n\n$naoFoi"; val varios = "💳 *Chave Pix dos pedidos que você já confirmou:*\n\npix@cantinadavila.exemplo\n\n$naoFoi"
        fun reabriu(p: Papo) = p.apply { hora = "14:20" }.diz("oi").apply { hora = "12:00"; assertEquals(OrderStep.START, s.step) }
        val paradas = mapOf(
            "0 no resumo" to { noResumo("Pix").diz("0") }, "0 em mudar o pedido" to { noResumo("Pix").diz("3", "0") }, "0 em mudar a entrega" to { noResumo("Pix").diz("4", "0") },
            "depois de meu pedido" to { comPix(noResumo("Pix").diz("0")).diz("meu pedido") }, "começo da conversa" to { reabriu(noResumo("Pix")) },
            // Sem escolher como paga, ele ainda pode achar que a chave é a deste.
            "0 em como vai pagar" to { noPagamento().diz("0") }, "0 no carrinho" to { Papo().diz("oi", "1", "1", "2", "1", "1", "pronto", "0") },
        )
        for ((onde, faz) in paradas) for (fala in listOf("chave", "manda a chave do meu pedido", "qual o pix?")) for (dois in listOf(false, true)) {
            val p = comPix(faz()).apply { if (dois) abertos = abertos + abertos.single().copy(id = "outro", orderNumber = 15) }; val pedido = p.s.pedido
            assertEquals(onde, Pagamento.PIX.takeIf { "como vai" !in onde && "carrinho" !in onde }, pedido.pagamento); p.diz(fala); val nome = "$onde, dois=$dois, $fala: ${p.fala}"
            assertTrue(nome, p.fala!!.startsWith((if (dois) varios else umSo) + "\n\n")); assertTrue("o menu volta: $nome", "\n*1*  🍽️ Fazer pedido\n" in p.fala!!)
            assertEquals(nome, OrderStep.MAIN_MENU, p.s.step); assertEquals(nome, pedido, p.s.pedido); assertEquals(nome, 0, p.s.invalidCount); assertTrue(nome, p.d.effects.isEmpty())
        }
        // Com a casa fechada não há menu a repetir, e a conversa fica onde estava.
        for ((onde, faz) in mapOf("fechou no resumo" to { noResumo("Pix").apply { hora = "14:20" } }, "já avisado" to { noResumo("Pix").apply { hora = "14:20" }.diz("oi") }, "já avisado, sem pagamento" to { noPagamento().apply { hora = "14:20" }.diz("oi") },
            // Parado em "Como vai pagar?", a chave sem dono parece a deste pedido.
            "fechou no pagamento" to { noPagamento().apply { hora = "14:20" } })) {
            val p = comPix(faz()); val antes = p.s; assertEquals(onde, umSo, p.diz("chave").fala); assertEquals(onde, antes, p.s)
        }
        // Quem já escolheu dinheiro só pode estar pedindo a do outro, com a pergunta do troco aberta também.
        val troco = comPix(noPagamento().diz("4").apply { hora = "14:20" }); assertEquals(Parte.TROCO, troco.s.pedido.parte); assertEquals(Pagamento.DINHEIRO, troco.s.pedido.pagamento)
        assertEquals("pix@cantinadavila.exemplo", troco.diz("chave").fala)
        // Pausa não fecha para quem já está montando: a chave deste vem depois do "1".
        val pausa = comPix(noPagamento()).apply { casa = CasaAgora(pausa = Pausa.AteEuVoltar) }.diz("qual a chave pix?"); assertTrue(pausa.fala, pausa.fala!!.startsWith("A chave deste pedido novo vai"))
        val apagando = comPix(noResumo("Pix").diz("0", "5")).diz("chave"); assertEquals(OrderStep.LGPD_CONFIRM, apagando.s.step); assertTrue(apagando.fala, apagando.fala!!.startsWith("$umSo\n\n"))
    }

    /** O guardado não vai no Pix, ou não há guardado: não há duas chaves a confundir. */
    @Test fun semPedidoGuardadoNoPixAChaveVaiSozinhaNoMenu() {
        for ((onde, faz) in mapOf("em dinheiro" to { noResumo("sem troco").diz("0") }, "no cartão" to { noResumo("cartão").diz("0") }, "esvaziado" to { noResumo("Pix").diz("cancelar") })) {
            val p = comPix(faz()); val antes = p.s; assertEquals(onde, OrderStep.MAIN_MENU, antes.step); assertEquals(onde, "pix@cantinadavila.exemplo", p.diz("chave").fala); assertEquals(onde, antes, p.s)
        }
    }

    /** O segundo vai em dinheiro ou no cartão: a chave só pode ser a do #14, e a pergunta de agora não se perde. */
    @Test fun comOSegundoEmDinheiroAChaveEDoPedidoAberto() {
        val chave = "💳 *Chave Pix do pedido #14:*\n\npix@cantinadavila.exemplo"
        for (forma in listOf("cartão", "sem troco")) {
            confere("resumo $forma", "chave", comPix(noResumo(forma)), chave, "*1*  ✅ Confirmar pedido")
            confere("observação $forma", "manda a chave", comPix(noResumo(forma).diz("2")), chave, "*1*  ✅ Confirmar pedido", ficaNaParte = false)
        }
        val troco = comPix(noPagamento().diz("4")); assertEquals(Parte.TROCO, troco.s.pedido.parte); confere("troco", "chave", troco, chave, "roco")
        confere("sem Pix agora", "chave", comPix(noPagamento(semPix = true)), chave, "💳 *Como vai pagar?*")
        val dois = comPix(noResumo("cartão")).apply { abertos = abertos + abertos.single().copy(id = "outro", orderNumber = 15) }
        confere("dois", "chave", dois, "💳 *Chave Pix dos pedidos #14 e #15:*\n\npix@cantinadavila.exemplo", "*1*  ✅ Confirmar pedido")
        confere("sem chave cadastrada", "chave", comPix(noResumo("cartão")).apply { ajuste = { it.copy(pixChave = "") } }, "Este pedido está no cartão. Para pagar no Pix, mande 4 e mude o pagamento. A chave Pix vai na próxima mensagem, assim que você confirmar.", "*1*  ✅ Confirmar pedido")
    }

    /** A foto é da tela de erro do banco, e não um comprovante. */
    @Test fun legendaDizendoQueAChaveDaErroChamaACasa() {
        for ((nome, p) in listOf("parado" to comPix(parado(OrderStep.COMPLETE)), "montando" to comPix(noPagamento()))) {
            p.manda(MediaKind.IMAGE_WITH_CAPTION, "📷 a chave tá dando erro"); assertEquals("$nome: ${p.fala}", OrderStep.HANDOFF, p.s.step); assertTrue(nome, "#14" in p.fala!!)
            assertEquals(nome, listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects)
        }
    }

    /** Com um Pix a devolver, "pode mandar o pix" é ele pedindo o dinheiro de volta. */
    @Test fun comPixADevolverSoAChaveDitaRecebeAChave() {
        fun devolver(p: Papo) = p.apply { pixCancelado = AdegaTestFixture.sampleOrder(orderNumber = 9, status = OrderStatus.CANCELLED).copy(id = "cancelado", paymentMethod = PaymentMethod.PIX) }
        for (fala in listOf("pode mandar o pix", "manda o pix", "me manda o pix por favor")) {
            for ((nome, p) in listOf("com outro aberto" to devolver(comPix(parado(OrderStep.MAIN_MENU))), "sem outro" to devolver(parado(OrderStep.MAIN_MENU)), "montando" to devolver(noPagamento()), "no resumo" to devolver(noResumo("Pix")))) {
                p.diz(fala); assertEquals("$nome $fala: ${p.fala}", OrderStep.HANDOFF, p.s.step); assertFalse("$nome $fala", "pix@" in p.fala!!)
            }
            assertEquals("sem Pix a devolver, é a chave", "pix@cantinadavila.exemplo", comPix(parado(OrderStep.MAIN_MENU)).diz(fala).fala)
        }
        for (fala in listOf("manda a chave", "manda o qr code", "tem copia e cola?")) assertEquals(fala, "pix@cantinadavila.exemplo", devolver(comPix(parado(OrderStep.MAIN_MENU))).diz(fala).fala)
        assertTrue(devolver(noPagamento()).diz("manda a chave").fala!!.startsWith("A chave Pix vai na próxima mensagem"))
    }

    // ---- O Pix do #13 recusado e o #14 aberto, também no Pix

    private fun doisPix(p: Papo, haMinutos: Long = 10) = comPix(p).apply { doisPixDe(haMinutos) }
    private fun Papo.doisPixDe(haMinutos: Long) {
        pixCancelado = abertos.single().copy(id = "o13", orderNumber = 13, status = OrderStatus.CANCELLED, cancelledAt = agora - haMinutos * 60_000L)
    }
    private val convite = "O pedido #13 foi cancelado.\nSe você já fez o Pix, responda aqui para a casa devolver o valor."
    private val chaveDele = listOf("34999990000", "123.456.789-09", "ana@exemplo.com", "minha chave é 34 99999-0000")
    private fun telas() = montando() + mapOf(
        "no começo" to { parado(OrderStep.START) }, "no menu" to { parado(OrderStep.MAIN_MENU) }, "pedido confirmado" to { parado(OrderStep.COMPLETE) }, "guardado no Pix" to { noResumo("Pix").diz("0") },
        "no endereço" to { Papo().diz("oi", "1", "1", "2", "1", "1", "pronto", "1", "1", "1") }, "na conferência" to { Papo().diz("oi", "1", "1", "2", "1", "1", "pronto", "1", "1", "1", "Rua das Flores, 120") },
        "no troco" to { noPagamento().diz("4") }, "resumo no cartão" to { noResumo("cartão") },
    )
    private fun foiParaACasa(onde: String, p: Papo, itens: Int, comPix: Boolean = false) {
        assertEquals("$onde: ${p.fala}", OrderStep.HANDOFF, p.s.step); assertEquals(onde, listOfNotNull(AttentionReason.PIX_RECEIPT.takeIf { comPix }, AttentionReason.HUMAN).map { OrderEffect.MarkAttention(it) }, p.d.effects)
        assertFalse("de qual dos dois é o dinheiro, quem diz é a casa: $onde: ${p.fala}", "#" in p.fala!!); assertEquals("o carrinho espera: $onde", itens, p.s.pedido.montagem.carrinho.size)
    }

    private val naoFoiEnviado = "O pedido que você estava montando está guardado e ainda não foi enviado."
    /** Quem estava fechando o segundo pedido leria só "avisei a casa", e ficaria esperando uma comida que ninguém recebeu. */
    private fun respondeuAoConvite(onde: String, p: Papo, itens: Int) {
        foiParaACasa(onde, p, itens); assertEquals("$onde: ${p.fala}", if (itens > 0) 1 else 0, p.fala!!.split(naoFoiEnviado).size - 1)
        assertTrue("$onde: ${p.fala}", p.fala!!.endsWith("\n\nPara voltar ao atendimento automático, mande 0."))
    }

    /** O robô pediu "responda aqui para a casa devolver": a chave dele, o "sim" e o "manda a chave" querem coisas diferentes na mesma tela. */
    @Test fun respostaAoConviteComOutroPixAbertoNaoSeConfundeComPedirAChave() {
        for ((onde, faz) in telas()) {
            fun convidou() = doisPix(faz()).diz("meu pedido").also { assertTrue("$onde: ${it.fala}", convite in it.fala!!) }
            val itens = convidou().s.pedido.montagem.carrinho.size
            for (dele in chaveDele) respondeuAoConvite("$onde, $dele", convidou().diz(dele), itens)
            // A chave da casa sai para o #14, ou diz que a do novo vem depois. Nada foi pedido à casa, e o convite continua valendo.
            for (fala in listOf("chave", "manda a chave", "ok, manda a chave")) {
                val p = convidou(); val antes = p.s; p.diz(fala); val nome = "$onde, $fala: ${p.fala}"
                assertEquals(nome, antes.step, p.s.step); assertTrue(nome, p.d.effects.isEmpty()); assertEquals(nome, itens, p.s.pedido.montagem.carrinho.size)
                val porConfirmar = onde in setOf("no pagamento", "no resumo", "na observação")
                assertEquals(nome, !porConfirmar, "pix@cantinadavila.exemplo" in p.fala!!)
                if (porConfirmar) assertTrue(nome, p.fala!!.startsWith("A chave deste pedido novo vai na próxima mensagem, assim que você confirmar. Para a chave do pedido #14, mande 0 e depois *chave*."))
                respondeuAoConvite("$onde, $fala e a chave dele", p.diz(chaveDele.first()), itens)
            }
            respondeuAoConvite("$onde, manda o pix", convidou().diz("manda o pix"), itens)
            for (fala in listOf("sim", "isso", "já fiz")) {
                val p = convidou(); val antes = p.s; p.diz(fala); val nome = "$onde, $fala: ${p.fala}"
                // No resumo ele gravaria o segundo pedido, na observação iria para o papel da cozinha, e na lista ele não escolhe nada.
                if (onde == "na lista" || antes.step == OrderStep.MAIN_MENU || onde in setOf("no resumo", "resumo no cartão", "na observação") || fala == "já fiz" && antes.step == OrderStep.PEDIDO) respondeuAoConvite(nome, p, itens)
                else if (onde != "apagando os dados") { assertEquals(nome, OrderStep.PEDIDO, p.s.step); assertEquals(nome, itens, p.s.pedido.montagem.carrinho.size) }
            }
        }
        for (onde in listOf("no menu", "guardado no Pix")) for (fala in listOf("sim, manda o pix", "isso, pode mandar o pix")) { val p = doisPix(telas().getValue(onde)()).diz("meu pedido"); respondeuAoConvite("$onde, $fala", p.diz(fala), p.s.pedido.montagem.carrinho.size) }
    }

    /** O "ok" que confirma o resumo não pode fechar o segundo pedido quando o robô acabou de perguntar do Pix cancelado. */
    @Test fun okAoConviteNoResumoVaiParaACasaENaoFechaOPedido() {
        for (onde in listOf("no resumo", "resumo no cartão")) for (fala in listOf("ok", "pode", "beleza", "pode seguir", "fechado", "👍")) {
            val p = doisPix(telas().getValue(onde)()).diz("meu pedido"); val itens = p.s.pedido.montagem.carrinho.size
            assertTrue("$onde: ${p.fala}", convite in p.fala!!)
            respondeuAoConvite("$onde, $fala", p.diz(fala), itens)
        }
    }

    /** O recado da recusa saiu pelo aplicativo e a conversa está no começo: ainda não houve convite do robô, e vale o mesmo. */
    @Test fun recadoDaRecusaComOutroPixAbertoValeComoConvite() {
        for (fala in chaveDele + listOf("sim", "manda o pix")) respondeuAoConvite(fala, doisPix(parado(OrderStep.START)).diz(fala), 0)
        assertEquals("pix@cantinadavila.exemplo", doisPix(parado(OrderStep.START)).diz("manda a chave").fala)
        // Passadas 2 horas não responde mais ao Pix cancelado, mas com pedido aberto a casa lê o que o robô não entende.
        assertEquals(TextosDaCasa.recado(14), doisPix(parado(OrderStep.START), haMinutos = 121).diz("sim").fala)
    }

    /** "Sim" quase nunca vem sozinho. No resumo o resto virava "não entendi", e na observação ia para o papel da cozinha. */
    @Test fun simComMaisPalavrasTambemRespondeAoConvite() {
        val onde = listOf("no menu", "pedido confirmado", "guardado no Pix", "no resumo", "resumo no cartão", "na observação")
        fun convidou(tela: String) = doisPix(telas().getValue(tela)()).diz("meu pedido")
        val dizemSim = listOf(
            "sim", "sim, pode devolver", "sim, me devolve", "Sim! Pode me devolver o valor, por favor", "sim, devolve no 34 99999-0000", "sim, manda o pix", "já, manda o pix", "já fiz, manda o pix",
            "aham, manda o pix", "uhum, pode mandar o pix", "ok, sim, manda o pix", "sim, qual a chave?", "já, manda a chave", "pode devolver", "me devolve o dinheiro",
        )
        val perdidas = onde.associateWith { tela -> dizemSim.filter { convidou(tela).diz(it).s.step != OrderStep.HANDOFF } }.filterValues { it.isNotEmpty() }
        assertEquals("viraram outra coisa", emptyMap<String, List<String>>(), perdidas)
        for (tela in onde) {
            val itens = convidou(tela).s.pedido.montagem.carrinho.size
            for (fala in dizemSim) respondeuAoConvite("$tela, $fala", convidou(tela).diz(fala), itens)
            // Quem só concorda e pede a chave quer pagar o #14, e quem escreve "já manda" está com pressa.
            for (fala in listOf("ok, manda a chave", "já manda a chave")) { val p = convidou(tela).diz(fala); assertTrue("$tela, $fala: ${p.fala}", p.s.step != OrderStep.HANDOFF && ("pix@cantinadavila.exemplo" in p.fala!! || "a chave" in p.fala!!.lowercase())) }
        }
        // Com o pedido no Pix não há troco: o robô diz isso, e a conversa não para.
        for (recado in listOf("sem cebola, pode devolver o troco em moeda", "sim, pode devolver o troco em moeda")) { val p = convidou("na observação").diz(recado); assertEquals("$recado: ${p.fala}", OrderStep.PEDIDO, p.s.step); assertTrue(p.fala, "não tem troco" in p.fala!!) }
        for (recado in listOf("sem cebola, pode devolver a sacola depois", "sim, pode devolver a sacola depois", "sim, sem cebola")) {
            val p = convidou("na observação").diz(recado); assertEquals("$recado: ${p.fala}", OrderStep.PEDIDO, p.s.step); assertEquals("$recado: ${p.fala}", recado, p.s.pedido.observacao)
        }
        // Sem convite, "sim, pode devolver" na observação não responde a nada que o robô perguntou.
        assertEquals("sim, pode devolver", comPix(noResumo("Pix").diz("2")).diz("sim, pode devolver").s.pedido.observacao)
    }

    /** Só o #13, cancelado, e o segundo por confirmar: o recado diz o número, e que o novo não foi. */
    @Test fun respostaAoConviteSemOutroAbertoTambemDizQueONovoNaoFoi() {
        for (tela in listOf("no resumo", "na observação", "no carrinho", "no pagamento")) for (fala in if (tela == "no resumo" || tela == "na observação") listOf("sim", "sim, pode devolver", "manda o pix", "já paguei") else listOf("34999990000", "manda o pix", "já paguei")) {
            val p = doisPix(telas().getValue(tela)()).apply { abertos = emptyList(); s = s.copy(convidouPix = true) }.diz(fala)
            assertEquals("$tela, $fala", OrderStep.HANDOFF, p.s.step); assertEquals("$tela, $fala", listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects)
            assertEquals("$tela, $fala", "Avisei a casa para ler sua mensagem sobre o pedido #13.\n\n$naoFoiEnviado\n\nPara voltar ao atendimento automático, mande 0.", p.fala)
        }
        assertEquals("sem carrinho", "Avisei a casa para ler sua mensagem sobre o pedido #13.\n\nPara fazer outro pedido, mande 0.", doisPix(parado(OrderStep.MAIN_MENU)).apply { abertos = emptyList(); s = s.copy(convidouPix = true) }.diz("sim").fala)
    }

    private val semCarrinho = listOf("no começo", "no menu", "pedido confirmado")
    private val comCarrinho = listOf("guardado no Pix", "no carrinho", "no pagamento", "no resumo", "resumo no cartão", "na observação")

    /** O #13 pode ter Pix a devolver: nenhum jeito de dizer que pagou pode ser lido como "é do #14". */
    @Test fun dizerQuePagouComDoisPixNuncaEscolheUmDeles() {
        for (tela in semCarrinho + comCarrinho) for (comConvite in listOf(true, false)) for (fala in listOf("já paguei", "já paguei, quero fazer outro pedido") + listOf("pix feito", "segue o comprovante", "acabei de transferir")) {
            val p = doisPix(telas().getValue(tela)()); if (comConvite) p.diz("meu pedido")
            val itens = p.s.pedido.montagem.carrinho.size; val nome = "$tela, $fala, convite=$comConvite"; p.diz(fala)
            respondeuAoConvite(nome, p, itens)
        }
    }

    /** "Quanto deu?" entrega a chave e o valor do #14. Com outro pedido por confirmar, a chave na mão pagaria o que ninguém gravou. */
    @Test fun valorDoPixNaoSaiComPedidoPorConfirmarENaoGastaOConvite() {
        for (fala in listOf("quanto deu?", "qual o valor do pix?")) {
            for (tela in semCarrinho) {
                val p = doisPix(telas().getValue(tela)()).diz("meu pedido"); val antes = p.s.step; p.diz(fala); val nome = "$tela, $fala: ${p.fala}"
                assertTrue(nome, p.fala!!.startsWith("💳 *Pix do pedido #14*\n\npix@cantinadavila.exemplo\n")); assertEquals(nome, antes, p.s.step); assertTrue(nome, p.d.effects.isEmpty())
                respondeuAoConvite("$nome e a chave dele", p.diz("34999990000"), 0)
            }
            for (tela in comCarrinho) { val p = doisPix(telas().getValue(tela)()).diz("meu pedido", fala); assertFalse("$tela, $fala: ${p.fala}", "pix@" in p.fala.orEmpty() || "*Pix do pedido" in p.fala.orEmpty()) }
        }
    }

    /** O #14 é o que a casa ainda faz: ela lê, e a compra abre. Montando outro, "esse" é o que está na tela: nada some e nada se cancela. */
    @Test fun naoQuerMaisEsseEQuerOutroNuncaCancelaCalado() {
        val fala = "não quero mais esse pedido, quero fazer outro pedido"
        for (tela in semCarrinho) { val p = doisPix(telas().getValue(tela)()).diz("meu pedido", fala); assertTrue("$tela: ${p.fala}", p.fala!!.startsWith(TextosDaCasa.avisei(14) + "\n\n" + TextosDaCasa.outroAberto(14))); assertEquals(tela, OrderStep.PEDIDO, p.s.step); assertEquals(tela, listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects) }
        for (tela in comCarrinho) {
            val p = doisPix(telas().getValue(tela)()).diz("meu pedido"); val itens = p.s.pedido.montagem.carrinho.size; p.diz(fala)
            assertEquals("$tela: ${p.fala}", OrderStep.PEDIDO, p.s.step); assertEquals("$tela: ${p.fala}", itens, p.s.pedido.montagem.carrinho.size); assertFalse(tela, "pix@" in p.fala!!)
        }
    }

    private val respostasLivres = listOf(
        "já enviei", "já passei", "enviei", "já efetuei", "acabei de fazer", "mandei os 40 reais", "tá quitado", "debitou da minha conta", "o valor saiu da conta", "enviei o valor",
        "da minha parte tá resolvido", "deu certo aqui no banco", "foi pelo aplicativo do meu filho",
    )

    /** A casa fechada cala o robô para quem só cumprimenta, e não para quem responde ao que ele perguntou. */
    @Test fun comACasaFechadaARespostaAoConviteTambemChega() {
        /** Convite às [convite], resposta às [resposta]. O #13 foi cancelado [haMinutos] antes do convite. */
        fun convidou(tela: String, comO14: Boolean, convite: String, haMinutos: Long, resposta: String) = telas().getValue(tela)().apply {
            hora = convite; comPix(this); abertos = abertos.map { it.copy(createdAt = agora - 60_000L) }; doisPixDe(haMinutos)
            if (!comO14) { abertos = emptyList(); cancelado = pixCancelado }
        }.diz("meu pedido").also { assertTrue("$tela às $convite: ${it.fala}", "Se você já fez o Pix, responda aqui" in it.fala.orEmpty()); it.hora = resposta }
        val casos = mapOf<String, (String) -> Papo>(
            "fechada, 3 horas depois" to { convidou(it, comO14 = false, convite = "15:30", haMinutos = 180, resposta = "15:31") },
            "fechada, com o #14" to { convidou(it, comO14 = true, convite = "15:30", haMinutos = 60, resposta = "15:31") },
            "fechou no meio" to { convidou(it, comO14 = false, convite = "13:58", haMinutos = 60, resposta = "14:20") },
            "fechou no meio, com o #14" to { convidou(it, comO14 = true, convite = "13:58", haMinutos = 60, resposta = "14:20") },
        )
        for ((caso, abre) in casos) for (tela in listOf("no menu", "guardado no Pix")) {
            for (fala in respostasLivres) {
                val p = abre(tela); val itens = p.s.pedido.montagem.carrinho.size; p.diz(fala); val onde = "$caso, $tela, $fala: ${p.fala}"
                assertEquals(onde, OrderStep.HANDOFF, p.s.step); assertEquals(onde, listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects); assertEquals(onde, itens, p.s.pedido.montagem.carrinho.size)
                assertEquals(onde, itens > 0, naoFoiEnviado in p.fala!!)
            }
            for (fala in listOf("1", "ok", "cardápio", "marmita", "quero uma marmita", "que horas abre?")) { val p = abre(tela).diz(fala); assertTrue("$caso, $tela, $fala: ${p.fala}", p.s.step != OrderStep.HANDOFF) }
            // Quem só cumprimenta lê o aviso de fechada, e uma vez.
            val oi = abre(tela); val avisos = listOf(oi.fala, oi.diz("oi").fala, oi.diz("oi").fala).count { "🕐 Estamos fechados" in it.orEmpty() }
            assertTrue("$caso, $tela: avisou $avisos vezes", avisos <= 1 && oi.s.step != OrderStep.HANDOFF)
        }
    }

    /**
     * "Passei aí" e "meus 30 reais" também são de quem quer comprar: com o pedido junto, a compra abre. Menos no menu vazio, logo depois da
     * recusa: ali só a compra inteira abre a lista, e "já passei aí" é uma palavra a mais. Passadas 2 horas, ou com itens guardados, abre.
     */
    @Test fun dinheiroNaMesmaFraseDaCompraAbreACompra() {
        val passei = "já passei aí, quero uma marmita"
        val erradas = mutableListOf<String>()
        for (tela in listOf("no menu", "guardado no Pix")) for (fala in listOf(passei, "quero gastar meus 30 reais, o que tem?")) {
            fun confere(cena: String, esperado: OrderStep, p: Papo) { if (p.s.step != esperado) erradas += "$tela, $cena, $fala: esperava $esperado e veio ${p.s.step} -> ${p.fala}" }
            // Com o #14 aberto vale o que já valia sem o #13: quem escreve pode estar falando dele.
            confere("com o #14", comPix(telas().getValue(tela)()).diz("meu pedido", fala).s.step, doisPix(telas().getValue(tela)()).diz("meu pedido", fala))
            for (haMinutos in listOf(10L, 121L)) {
                val p = doisPix(telas().getValue(tela)(), haMinutos).apply { abertos = emptyList(); cancelado = pixCancelado }.diz("meu pedido", fala)
                confere("só o #13, há $haMinutos minutos", if (tela == "no menu" && fala == passei && haMinutos == 10L) OrderStep.HANDOFF else OrderStep.PEDIDO, p)
            }
        }
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(260) })
    }

    /** Só o #13, cancelado agora há pouco. [comConvite]: o robô já escreveu "responda aqui". */
    private fun soO13(tela: String, comConvite: Boolean, fechada: Boolean = false) = doisPix(telas().getValue(tela)()).apply {
        abertos = emptyList(); cancelado = pixCancelado; s = s.copy(convidouPix = comConvite); if (fechada) hora = "14:20"
    }
    private val foraDoPedido = listOf("no começo", "no menu", "pedido confirmado", "guardado no Pix")
    private fun naoAvisou(p: Papo, itens: Int): Boolean =
        p.s.step != OrderStep.HANDOFF || p.d.effects != listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)) || p.s.pedido.montagem.carrinho.size != itens

    /** "Qual", "tem" e "outro pedido" também são de quem cobra o dinheiro dele: ali a lista de comida calava a cobrança. */
    @Test fun perguntaSobreODinheiroNuncaAbreAListaDeComida() {
        val falas = listOf("qual a previsão dos meus 40 reais?", "tem como mandar meus 40 reais hoje?", "já enviei os 40 reais do outro pedido", "meus 40 reais saíram da conta e quero uma marmita") + listOf(
            // Como o cliente fala, sem olhar as palavras da regra.
            "paguei o outro pedido", "fiz o pix do outro pedido", "transferi os 40 reais do outro pedido", "mandei o pix do outro pedido", "acabei de pagar o outro pedido", "paguei, quero fazer outro pedido",
            "qual a previsão do pix?", "qual o prazo da devolução?", "tem previsão do reembolso?", "vocês receberam o pix?", "chegou o pix aí?", "e o meu pagamento?", "o pix que eu fiz", "quero de volta o que paguei",
            "vão me devolver?", "quando vocês devolvem?", "e o dinheiro?", "cadê o dinheiro do pix?", "o que eu paguei vai voltar?", "tem como estornar?",
        )
        val calou = mutableListOf<String>()
        for (fala in falas) for (comConvite in listOf(true, false)) for (fechada in listOf(false, true)) for (tela in foraDoPedido) {
            val p = soO13(tela, comConvite, fechada); val itens = p.s.pedido.montagem.carrinho.size
            if (naoAvisou(p.diz(fala), itens)) calou += "$tela, convite=$comConvite, fechada=$fechada, $fala"
        }
        for (tela in listOf("no resumo", "na observação")) for (comConvite in listOf(true, false)) for (fala in listOf("já enviei os 40 reais do outro pedido", "paguei o outro pedido"))
            if (naoAvisou(soO13(tela, comConvite).diz(fala), 1)) calou += "$tela, convite=$comConvite, $fala"
        assertEquals(calou.joinToString("; "), 0, calou.size)
    }

    /** Mandar a localização ou passar na porta não é dinheiro. O cancelamento tem 3 horas: logo depois dele, tudo o que ele escreve a casa lê. */
    @Test fun mandarEnderecoOuMensagemNaoEDinheiro() {
        val falas = listOf(
            "já mandei a localização", "já enviei meu endereço", "já mandei mensagem ontem", "passei aí ontem", "já passei o endereço", "já mandei as mensagens", "já mandei msg", "já enviei o cep",
            "já passei meu bairro", "já mandei o complemento",
        )
        val chamou = mutableListOf<String>()
        for (fala in falas) for (tela in foraDoPedido) for (fechada in listOf(false, true)) {
            val p = soO13(tela, comConvite = false, fechada = fechada).apply { cancelado = cancelado!!.copy(cancelledAt = agora - 180 * 60_000L); pixCancelado = cancelado }
            if (p.diz(fala).s.step == OrderStep.HANDOFF) chamou += "$tela, fechada=$fechada, $fala"
        }
        assertEquals(chamou.joinToString("; "), 0, chamou.size)
        assertEquals("foto pode ser o comprovante", OrderStep.HANDOFF, soO13("no menu", comConvite = false).diz("já mandei a foto").s.step)
    }

    /** "Pago dinheiro" e "pix ok" respondem a "Como vai pagar?", com um Pix cancelado, com outro aberto ou sem nada. */
    @Test fun dizerComoVaiPagarNaoEDizerQuePagou() {
        val escolhas = listOf("pago dinheiro", "pago cartão", "pago pix", "pix ok", "pix certo", "eu pago no cartão de crédito", "pago em dinheiro mesmo", "pix pf", "pago", "ok, pix certo", "pix pronto", "paga no pix", "pago no débito")
        val casos = mapOf<String, (String) -> Papo>("só o #13" to { soO13(it, comConvite = false) }, "o #14 no Pix" to { comPix(telas().getValue(it)()) }, "os dois" to { doisPix(telas().getValue(it)()) })
        val chamou = mutableListOf<String>()
        for ((caso, abre) in casos) for (tela in listOf("no pagamento", "no resumo", "na observação", "no troco", "no carrinho")) for (fala in escolhas)
            if (abre(tela).diz(fala).let { it.s.step == OrderStep.HANDOFF || it.d.effects.isNotEmpty() }) chamou += "$caso, $tela, $fala"
        assertEquals(chamou.joinToString("; "), 0, chamou.size)
        for (tela in listOf("no pagamento", "no resumo", "na observação")) for (fala in listOf("paguei o outro pedido", "acabei de pagar o outro", "já tá pago", "pix pago", "pagamento ok", "já paguei", "pix feito", "tá pago", "a conta tá paga"))
            for ((caso, abre) in casos) assertTrue("$caso, $tela, $fala", abre(tela).diz(fala).d.effects.isNotEmpty())
        // O prazo da entrega é dúvida; o do dinheiro dele é com a casa.
        for (tela in listOf("no menu", "guardado no Pix")) {
            for (fala in listOf("qual o prazo e o valor da entrega?", "qual a previsão e o valor do frete?")) assertTrue("$tela, $fala", soO13(tela, comConvite = false).diz(fala).s.step != OrderStep.HANDOFF)
            for (fala in listOf("qual o prazo do meu valor?", "qual a previsão do pix?")) assertEquals("$tela, $fala", OrderStep.HANDOFF, soO13(tela, comConvite = false).diz(fala).s.step)
        }
    }

    /** O recado que vem junto do "já paguei" é do pedido que está com a casa, e o carrinho espera. */
    @Test fun jaPagueiComUmaMudancaChegaInteiroNaCasa() {
        for (tela in listOf("no carrinho", "no pagamento", "no resumo")) for (fala in listOf("já paguei o outro, muda o endereço dele", "paguei o outro, troca o endereço pra rua das flores 12")) {
            val p = comPix(telas().getValue(tela)()).diz(fala); val nome = "$tela, $fala: ${p.fala}"
            assertEquals(nome, OrderStep.HANDOFF, p.s.step); assertEquals(nome, listOf(AttentionReason.PIX_RECEIPT, AttentionReason.HUMAN).map { OrderEffect.MarkAttention(it) }, p.d.effects)
            assertEquals(nome, 1, p.s.pedido.montagem.carrinho.size); assertTrue(nome, naoFoiEnviado in p.fala!!)
        }
    }

    @Test fun quemPagaEODepositoDaEsquinaNaoSaoPagamentoFeito() {
        for (recado in listOf("quem paga é minha mãe", "o porteiro paga")) for (abre in listOf<(Papo) -> Papo>({ comPix(it) }, { doisPix(it) }))
            assertTrue(recado, abre(noResumo("Pix").diz("2")).diz(recado).d.effects.isEmpty())
        val rua = "em frente ao depósito que foi do João, 45"; assertEquals(rua, comPix(telas().getValue("no endereço")()).diz(rua).s.pedido.endereco)
        // Com o #13 a devolver, o robô não diz que o Pix é do #14.
        val apagando = doisPix(telas().getValue("apagando os dados")()).diz("já paguei"); assertEquals(avisaDoPix, apagando.d.effects); assertFalse(apagando.fala, "#" in apagando.fala!!)
    }

    /** Dinheiro que saiu da conta dele avisa a casa, com qualquer compra na mesma frase. */
    @Test fun dinheiroQueSaiuJuntoDeQualquerCompraSempreAvisa() {
        val saiu = listOf(
            "já enviei", "já mandei", "já mandamos", "enviei os 40 reais", "mandei os 40 reais", "passei os 40 reais", "os 40 reais já foram", "saíram 40 reais da minha conta",
            "descontou da minha conta", "debitou aqui", "já quitei", "meus 40 reais saíram da conta", "paguei", "fiz o pix", "mandei o pix", "transferi", "acabei de pagar", "fiz o pagamento",
        )
        val compra = listOf(
            "quero uma marmita", "quero fazer outro pedido", "quero pedir", "me vê duas marmitas", "2 marmitas", "qual o cardápio?", "tem marmita hoje?", "o que tem hoje?", "vou querer mais uma",
            "aceita cartão?", "quais as opções?", "quero gastar o resto", "o do outro pedido", "quero outro pedido",
        )
        val calou = mutableListOf<String>()
        for (dinheiro in saiu) for (c in compra) for (fala in listOf("$dinheiro, $c", "$dinheiro e $c", "$c $dinheiro")) {
            for (tela in foraDoPedido) for (comConvite in listOf(true, false)) if (soO13(tela, comConvite).diz(fala).s.step != OrderStep.HANDOFF) calou += "$tela, convite=$comConvite: $fala"
            for (tela in listOf("no resumo", "na observação")) for (comConvite in listOf(true, false)) if (soO13(tela, comConvite).diz(fala).s.step != OrderStep.HANDOFF) calou += "$tela, convite=$comConvite: $fala"
        }
        assertEquals("${calou.size} sem aviso", emptyList<String>(), calou.take(12))
    }

    /** "Qual o motivo?" começa como quem pergunta do cardápio: a resposta era a lista de comida, ou o aviso de fechada. */
    @Test fun quemPerguntaOMotivoDoCancelamentoChegaACasa() {
        val falas = listOf(
            "tem como explicar por que cancelaram?", "qual o motivo do cancelamento?", "qual o motivo do cancelamento? quero pedir outro", "qual foi o motivo?", "cancelaram por qual motivo?",
            "queria entender por que cancelaram", "por que cancelaram? quero pedir de novo",
        )
        fun recusado(tela: String, forma: PaymentMethod, fechada: Boolean, haMinutos: Long = 10) = soO13(tela, comConvite = forma == PaymentMethod.PIX, fechada = fechada)
            .apply { cancelado = cancelado!!.copy(paymentMethod = forma, cancelledAt = agora - haMinutos * 60_000L); pixCancelado = cancelado.takeIf { forma == PaymentMethod.PIX } }
        val calou = mutableListOf<String>()
        for (forma in listOf(PaymentMethod.PIX, PaymentMethod.CASH)) for (fechada in listOf(false, true)) for (tela in foraDoPedido) {
            for (fala in falas) for (haMinutos in if ("cancel" in fala) listOf(10L, 300L) else listOf(10L)) {
                val p = recusado(tela, forma, fechada, haMinutos); val itens = p.s.pedido.montagem.carrinho.size; if (naoAvisou(p.diz(fala), itens)) calou += "$forma, há $haMinutos, fechada=$fechada, $tela, $fala"
            }
        }
        assertEquals(calou.joinToString("; "), 0, calou.size)
        // Quem só quer pedir de novo continua com o robô.
        for (tela in foraDoPedido) for (fala in listOf("quero pedir outro", "quero pedir de novo porque cancelaram o outro", "tem marmita hoje?", "qual o cardápio?"))
            recusado(tela, PaymentMethod.CASH, fechada = false).diz(fala).let { assertTrue("$tela, $fala: ${it.fala}", it.s.step != OrderStep.HANDOFF) }
    }

    /** O robô acabou de escrever "mande 1 para continuar". */
    @Test fun continuarComItensGuardadosEAOpcaoUm() {
        for (fala in listOf("continuar", "continua", "quero continuar", "Continuar!")) {
            for (abre in listOf({ noResumo("Pix").diz("0") }, { comPix(noResumo("Pix").diz("0")) }, { doisPix(noResumo("Pix").diz("0")).diz("meu pedido") })) {
                assertTrue(abre().fala, "mande 1 para continuar" in abre().fala!!); val um = abre().diz("1"); val p = abre().diz(fala)
                assertEquals(fala, um.fala, p.fala); assertEquals(fala, OrderStep.PEDIDO, p.s.step); assertEquals(fala, 1, p.s.pedido.montagem.carrinho.size)
            }
        }
        // Com a casa fechada não há o que continuar agora, e a resposta é o aviso, e não uma pessoa.
        for (fala in listOf("continuar", "quero continuar")) for (comO14 in listOf(true, false)) {
            val p = doisPix(noResumo("Pix").diz("0")).apply { if (!comO14) { abertos = emptyList(); cancelado = pixCancelado } }.diz("meu pedido").apply { hora = "14:20" }.diz(fala)
            assertTrue("$fala, com o #14=$comO14: ${p.fala}", p.s.step != OrderStep.HANDOFF && ("🕐 Estamos fechados" in p.fala.orEmpty() || "continua valendo" in p.fala.orEmpty()))
        }
        for (fala in listOf("continuar", "quero continuar")) {
            val p = comPix(noResumo("Pix").diz("0")).apply { hora = "14:20"; s = s.copy(step = OrderStep.START) }.diz(fala)
            assertTrue("no começo, com o #14, $fala: ${p.fala}", p.s.step != OrderStep.HANDOFF && p.fala != null)
        }
        assertEquals("sem nada guardado, não há o que continuar", OrderStep.MAIN_MENU, parado(OrderStep.MAIN_MENU).diz("continuar").s.step)
    }

    /** O robô pediu uma resposta: o que ele não entende logo depois é a resposta, e não um erro. Não há lista de verbos que chegue. */
    @Test fun depoisDoConviteOQueORoboNaoEntendeVaiParaACasa() {
        // Sem pedido aberto, "meu pedido" deixa a conversa no menu.
        val noMenu = listOf("no menu", "guardado no Pix")
        fun soO13(tela: String) = doisPix(telas().getValue(tela)()).apply { abertos = emptyList(); s = s.copy(convidouPix = true) }
        for (tela in semCarrinho + "guardado no Pix") {
            for (fala in respostasLivres) {
                val dois = doisPix(telas().getValue(tela)()).diz("meu pedido"); val itens = dois.s.pedido.montagem.carrinho.size
                respondeuAoConvite("$tela, $fala", dois.diz(fala), itens)
                if (tela in noMenu) { val um = soO13(tela).diz(fala); assertEquals("$tela, só o #13, $fala: ${um.fala}", OrderStep.HANDOFF, um.s.step); assertEquals("$tela, $fala", itens, um.s.pedido.montagem.carrinho.size) }
            }
            // O que ele pede ao robô continua com o robô, igual a quem não tem convite nenhum.
            for (fala in listOf("1", "0", "7", "oi", "cardápio", "marmita", "frango grelhado", "frango grelhado com arroz", "quero uma marmita", "ok", "certo", "obrigada", "obrigado, boa noite", "feliz natal!", "aceita cartão?")) {
                val sem = comPix(telas().getValue(tela)()).diz("meu pedido", fala); val com = doisPix(telas().getValue(tela)()).diz("meu pedido", fala)
                assertEquals("$tela, $fala: ${com.fala}", sem.s.step, com.s.step)
                // Com o #14 aberto, "7" e "frango grelhado" soltos já iam para a casa, por causa dele. A resposta só perde o número.
                if (sem.s.step != OrderStep.HANDOFF) assertEquals("$tela, $fala", sem.fala, com.fala)
                if (fala in listOf("1", "0", "oi", "cardápio", "quero uma marmita", "ok", "certo", "obrigada")) assertTrue("$tela, $fala: ${com.fala}", com.s.step != OrderStep.HANDOFF)
                if (tela in noMenu) { val um = soO13(tela).diz(fala); assertTrue("$tela, só o #13, $fala: ${um.fala}", um.s.step != OrderStep.HANDOFF) }
            }
        }
        // O recado da recusa saiu pelo aplicativo, e o #14 passou da hora há muito tempo.
        val esquecido = doisPix(parado(OrderStep.START)).apply { abertos = abertos.map { it.copy(createdAt = agora - 7 * 3_600_000L) } }
        foiParaACasa("no começo, com o #14 esquecido", esquecido.diz("foi pelo aplicativo do meu filho"), 0)
    }

    /** O #14 é o único que se paga agora: a chave da casa com erro é dele, mesmo com o dinheiro do #13 a devolver. */
    @Test fun chaveDaCasaComErroDepoisDoConviteEDoPedidoAberto() {
        for (tela in semCarrinho + comCarrinho) {
            val p = doisPix(telas().getValue(tela)()).diz("meu pedido"); val itens = p.s.pedido.montagem.carrinho.size; p.diz("a chave está dando erro")
            assertEquals("$tela: ${p.fala}", TextosDaCasa.recado(14), p.fala); assertEquals(tela, OrderStep.HANDOFF, p.s.step); assertEquals(tela, itens, p.s.pedido.montagem.carrinho.size)
        }
    }

    /** Voto e espera junto do convite: "feliz natal" não responde a nada, e "vou aguardar" pode ser de quem pagou. */
    @Test fun votoNaoGastaOConviteEVouAguardarChamaACasa() {
        for (tela in semCarrinho + "guardado no Pix") {
            val p = doisPix(telas().getValue(tela)()).diz("meu pedido"); val itens = p.s.pedido.montagem.carrinho.size
            p.diz("feliz natal!"); assertEquals(tela, null, p.fala); respondeuAoConvite("$tela, voto e sim", p.diz("sim"), itens)
            respondeuAoConvite("$tela, vou aguardar", doisPix(telas().getValue(tela)()).diz("meu pedido", "vou aguardar"), itens)
            assertEquals("sem Pix a devolver: $tela", null, comPix(telas().getValue(tela)()).diz("vou aguardar").fala)
        }
    }

    /** O menu, a foto e a montagem respondem por caminhos diferentes, e nenhum pode deixar ele esperando uma comida que ninguém recebeu. */
    @Test fun dinheiroDoCanceladoComCarrinhoSempreDizQueONovoNaoFoi() {
        for (tela in comCarrinho) for (so13 in listOf(false, true)) {
            fun papo() = doisPix(telas().getValue(tela)()).apply { if (so13) abertos = emptyList() }
            val itens = papo().s.pedido.montagem.carrinho.size
            val falas = listOf("já paguei", "cadê meu pix de volta?").filter { tela == "guardado no Pix" }.map { it to papo().diz(it) } + listOf(MediaKind.IMAGE, MediaKind.DOCUMENT).map { "$it" to papo().manda(it) }
            for ((nome, p) in falas) {
                assertEquals("$tela, $nome: ${p.fala}", OrderStep.HANDOFF, p.s.step); assertEquals("$tela, $nome", itens, p.s.pedido.montagem.carrinho.size)
                assertTrue("$tela, $nome, só o #13=$so13: ${p.fala}", p.fala!!.endsWith("\n\n$naoFoiEnviado\n\nPara voltar ao atendimento automático, mande 0.")); assertEquals("$tela, $nome: ${p.fala}", so13, "#13" in p.fala!!)
            }
        }
        // O mais novo é em dinheiro e o outro no Pix: "já paguei" ainda pode ser de qualquer um dos dois.
        for (fala in listOf("já paguei", "cadê meu pix de volta?", "o valor saiu da conta")) {
            val p = doisPix(parado(OrderStep.MAIN_MENU)).apply { abertos = listOf(abertos.single().copy(id = "o16", orderNumber = 16, paymentMethod = PaymentMethod.CASH)) + abertos }
            foiParaACasa("dinheiro, Pix e cancelado, $fala", p.diz(fala), 0)
        }
    }

    /** O WhatsApp aceita texto enorme, e a conversa é lida dentro da gravação: uma regra lenta pararia o robô para todos. */
    @Test fun textoEnormeDepoisDoConviteNaoPrendeORobo() {
        fun String.ate(n: Int) = repeat(n / length + 1).take(n)
        val enormes = listOf(120, 300, 600, 4_000).flatMap { n ->
            listOf("1 ", "1", "1. ", "a@a.", "a.", "ja ", "sim ", "ok sim ", "o ", "  ", "11 99999-0000 ", "devolve ").map { it.ate(n) }
        } + listOf("a.".ate(2_000) + "@" + "a.".ate(1_900) + "\n!", "a@a." .ate(3_000) + "\n!")
        val lentas = mutableListOf<String>()
        for (tela in listOf("no menu", "no resumo", "na observação", "no carrinho")) for (antes in listOf("", "devolve ", "sim, devolve no ", "já, ", "minha chave é ")) for (cauda in enormes) {
            val p = doisPix(telas().getValue(tela)()).apply { s = s.copy(convidouPix = true) }
            // À parte e sem esperar o fim: a regra lenta levaria horas, e nada a interrompe. A pilha é grande porque aqui se mede só o tempo.
            val lido = CountDownLatch(1); val turno = Thread(null, { p.diz((antes + cauda).take(4_096)); lido.countDown() }, "turno", 256L shl 20).apply { isDaemon = true; start() }
            if (!lido.await(1, TimeUnit.SECONDS)) lentas += "$tela: '$antes' e ${cauda.length} letras de '${cauda.take(12)}' em " + turno.stackTrace.filter { "barberflow" in it.className }.take(3)
            assertTrue(lentas.joinToString("\n"), lentas.size < 3)
        }
        assertEquals(emptyList<String>(), lentas)
    }

    /** A foto que responde ao convite é do #13: dizer "recebi, a casa vai liberar o #14" apagaria o dinheiro a devolver. */
    @Test fun fotoDepoisDoConviteNaoViraComprovanteDoOutro() {
        for (onde in listOf("no começo", "no menu", "pedido confirmado", "guardado no Pix")) for (tipo in listOf(MediaKind.IMAGE, MediaKind.DOCUMENT)) {
            val p = doisPix(telas().getValue(onde)()).diz("meu pedido"); foiParaACasa("$onde $tipo", p.manda(tipo), p.s.pedido.montagem.carrinho.size, comPix = true)
        }
        foiParaACasa("logo depois do recado", doisPix(parado(OrderStep.START)).manda(MediaKind.IMAGE), 0, comPix = true)
        val sem = doisPix(parado(OrderStep.COMPLETE)).manda(MediaKind.IMAGE); assertEquals("sem convite, a casa confere, e o robô não escolhe o número", "Recebi sua imagem e avisei a casa. Quem confere o Pix é ela.", sem.fala)
        assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)), sem.d.effects)
    }

    // ---- "Já paguei" no meio de outro pedido

    private val avisaDoPix = listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT))
    private val dizemQuePagou = listOf("já paguei", "pix feito", "segue o comprovante", "acabei de transferir", "já paguei o outro", "já paguei os 40 reais", "tá pago")
    private val noMeio = listOf("na lista", "no carrinho", "no pagamento", "no resumo", "resumo no cartão", "na observação", "no troco", "no endereço", "na conferência", "apagando os dados")

    /** A frase virava a rua, a observação do pedido novo ou "não entendi", e a casa não sabia do Pix do #14. */
    @Test fun jaPagueiNoMeioDeOutroPedidoAvisaACasaEAPerguntaVolta() {
        for (tela in noMeio) for (fala in dizemQuePagou) for (dois in listOf(false, true)) {
            val p = comPix(telas().getValue(tela)()).apply { if (dois) abertos = abertos + abertos.single().copy(id = "outro", orderNumber = 15) }
            val antes = p.s; val pergunta = p.fala!!.trim().lines().last(); p.diz(fala); val nome = "$tela, dois=$dois, $fala: ${p.fala}"
            assertTrue(nome, p.fala!!.startsWith(if (dois) "Avisei a casa para conferir o Pix." else "Avisei a casa para conferir o Pix do pedido #14."))
            assertTrue("a pergunta volta: $nome", p.fala!!.trim().endsWith(pergunta)); assertEquals(nome, avisaDoPix, p.d.effects)
            assertEquals(nome, antes.step, p.s.step); assertEquals(nome, antes.pedido, p.s.pedido); assertEquals(nome, 0, p.s.invalidCount); assertFalse(nome, p.d.unrecognizedInput)
            assertEquals(nome, tela == "na observação", "não entrou na observação" in p.fala!!)
        }
    }

    @Test fun jaPagueiComACasaFechadaOuComOutraCoisaJunto() {
        val fechou = comPix(noPagamento()).apply { hora = "14:20" }.diz("já paguei"); assertEquals(avisaDoPix, fechou.d.effects); assertEquals(1, fechou.s.pedido.montagem.carrinho.size)
        assertTrue(fechou.fala, fechou.fala!!.startsWith("Avisei a casa para conferir o Pix do pedido #14.\n\n") && "pedido continua valendo" in fechou.fala!!)
        // Cancelar e reclamar é com a casa, e o carrinho espera.
        for (tela in noMeio - "apagando os dados" - "na lista") for (fala in listOf("já paguei e quero cancelar", "já paguei e não chegou nada", "já paguei e veio errado", "paguei o pix, cancela o pedido")) {
            val p = comPix(telas().getValue(tela)()).diz(fala); val nome = "$tela, $fala: ${p.fala}"
            assertEquals(nome, OrderStep.HANDOFF, p.s.step); assertEquals(nome, 1, p.s.pedido.montagem.carrinho.size); assertTrue(nome, OrderEffect.MarkAttention(AttentionReason.HUMAN) in p.d.effects)
        }
        val junto = comPix(noResumo("Pix").diz("2")).diz("já paguei o outro, sem cebola nesse"); assertEquals("a casa leria que o novo já está pago", "", junto.s.pedido.observacao)
        assertTrue(junto.fala, "não entrou na observação" in junto.fala!!); assertEquals("sem cebola", junto.diz("sem cebola").s.pedido.observacao)
    }

    /** Junção do 23: o recado de quem passou mal fica no pedido novo, mas "já paguei" é do outro, e a casa leria que o novo está pago. */
    @Test fun passouMalEJaPagouOOutroNaoVaiParaOPapelDoNovo() {
        val fala = "já paguei o outro, e a marmita de ontem me fez mal"
        fun naObservacao() = noResumo("Pix").diz("2", "sem cebola", "2")
        val p = comPix(naObservacao()).diz(fala)
        assertEquals(OrderStep.HANDOFF, p.s.step); assertEquals("sem cebola", p.s.pedido.observacao)
        assertEquals("Não anotei esse recado. ${TextosDaCasa.PASSOU_MAL}\n\nSe tem algo que você não pode comer, escreva assim: *não posso comer camarão*.", p.fala)
        assertTrue("a casa confere o Pix e lê a queixa", p.d.effects.containsAll(avisaDoPix + OrderEffect.MarkAttention(AttentionReason.HUMAN)))
        // Citando comida, a frase vai inteira: o que ele não pode comer fica no papel, e o Pix do outro continua por conferir.
        val camarao = comPix(naObservacao()).diz("já paguei o outro, da última vez passei mal com o camarão, sem camarão"); assertEquals("sem cebola; já paguei o outro, da última vez passei mal com o camarão, sem camarão", camarao.s.pedido.observacao)
        assertEquals(TextosDaCasa.PASSOU_MAL, camarao.fala); assertTrue(camarao.d.effects.containsAll(avisaDoPix + OrderEffect.MarkAttention(AttentionReason.HUMAN)))
        // Sem Pix em aberto, e com o Pix em aberto mas sem falar de pagamento, o recado continua guardado.
        for ((nome, q) in listOf("sem falar de Pix" to comPix(naObservacao()).diz("a marmita de ontem me fez mal"), "sem outro" to naObservacao().diz("a marmita de ontem me fez mal"))) {
            assertEquals(nome, OrderStep.HANDOFF, q.s.step); assertEquals(nome, "sem cebola; a marmita de ontem me fez mal", q.s.pedido.observacao); assertFalse(nome, avisaDoPix.single() in q.d.effects)
        }
    }

    /** No 22 a queixa com "já paguei" avisava do Pix. A guarda da queixa, que veio com o P59, passava na frente. */
    @Test fun queixaComJaPagueiOOutroTambemAvisaDoPix() {
        fun caso(nome: String, fala: String, ajuste: Papo.() -> Unit) = Triple(nome, fala, ajuste)
        val casos = listOf(
            caso("a pergunta não saiu", "já paguei o outro e veio errado") { naoSaiu = true }, caso("casa fechada", "já paguei o outro e veio errado") { hora = "14:20" },
            caso("outro dia", "já paguei o outro, a de ontem veio errada, entrega amanhã") {},
        )
        for ((nome, fala, ajuste) in casos) for (comOutro in listOf(true, false)) {
            val p = noResumo("Pix").diz("2").let { if (comOutro) comPix(it) else it }.apply(ajuste).diz(fala)
            assertEquals("$nome: ${p.fala}", OrderStep.HANDOFF, p.s.step); assertEquals(nome, "", p.s.pedido.observacao)
            assertTrue(nome, OrderEffect.MarkAttention(AttentionReason.HUMAN) in p.d.effects); assertEquals("$nome, outro=$comOutro", comOutro, avisaDoPix.single() in p.d.effects)
        }
    }

    /** Mensagem que fala de alergia nunca é cortada: tirar o "já paguei o outro" levava junto o amendoim, e o papel parecia completo. */
    @Test fun alergiaComOPixDoOutroVaiInteiraEOTrocoFica() {
        val falas = listOf(
            "já fiz o pix do outro, sou alérgica a camarão", "sou alérgica a camarão, já fiz o pix do outro", "já fiz o pix do outro sou alérgica a camarão", "já fiz o pix do outro e sou alérgica a camarão",
            "sou alérgica a camarão, já paguei o outro e a amendoim também", "já paguei o outro e nada de camarão nesse, tenho alergia", "já paguei o outro sem cebola nesse, sou alérgica a camarão",
            "paguei o pix do outro, sou alérgica a camarão", "tenho alergia, já paguei o outro mas nesse tira o amendoim", "sou alérgica a camarão, amendoim, já paguei o outro, leite", "sem cebola, já fiz o pix do outro, sou alérgica a camarão",
        )
        for (naObservacao in listOf(false, true)) for (fala in falas) {
            val novo = noPagamento().diz("4", "100").apply { assertEquals(fala, Parte.RESUMO, s.pedido.parte); if (naObservacao) diz("2") }
            val p = comPix(novo).diz(fala); val nome = "$fala, obs=$naObservacao: ${p.fala}"
            assertEquals(nome, OrderStep.HANDOFF, p.s.step); assertEquals(nome, if (naObservacao) fala else "$fala (pagamento: a casa confere)", p.s.pedido.observacao); assertEquals("sem dividir, e com o troco do novo: $nome", 10_000L, p.s.pedido.trocoDoPedido)
            assertTrue(nome, p.d.effects.containsAll(avisaDoPix + OrderEffect.MarkAttention(AttentionReason.HUMAN))); assertTrue(nome, p.fala!!.endsWith(TextosDaCasa.ALERGIA))
        }
        // Parte da conta divide, e sem outro Pix a casa só é chamada.
        val parte = comPix(noPagamento().diz("4", "100")).diz("já mandei 20 no pix, sou alérgica a camarão"); assertEquals("já mandei 20 no pix, sou alérgica a camarão (pagamento: a casa confere)", parte.s.pedido.observacao); assertEquals(null, parte.s.pedido.trocoDoPedido)
        val semOutro = noPagamento().diz("4", "100").diz("já paguei, sou alérgica a camarão"); assertEquals("já paguei, sou alérgica a camarão (pagamento: a casa confere)", semOutro.s.pedido.observacao); assertFalse(avisaDoPix.single() in semOutro.d.effects)
    }

    /** Fora da observação também: a queixa saía sem o aviso do Pix. */
    @Test fun queixaComJaPagueiEmQualquerTelaAvisaDoPix() {
        for (tela in listOf("no pagamento", "no resumo", "no endereço")) for (comOutro in listOf(true, false)) {
            val p = telas().getValue(tela)().let { if (comOutro) comPix(it) else it }.diz("já paguei o outro e veio errado"); val nome = "$tela, outro=$comOutro: ${p.fala}"
            assertEquals(nome, OrderStep.HANDOFF, p.s.step); assertTrue(nome, OrderEffect.MarkAttention(AttentionReason.HUMAN) in p.d.effects); assertEquals(nome, comOutro, avisaDoPix.single() in p.d.effects)
        }
    }

    /** Fora do papel, quem entrega leria R$ 0,00. A casa confere o Pix do outro, e a conta dividida deste fica escrita. */
    @Test fun contaDivididaComJaPagueiEOutroPixFicaNoPapelEAvisa() {
        val fala = "já paguei metade, a Maria paga o resto na entrega"
        val p = comPix(noResumo("Pix").diz("2")).diz(fala)
        assertEquals(fala, p.s.pedido.observacao); assertEquals(Parte.RESUMO, p.s.pedido.parte); assertEquals(avisaDoPix, p.d.effects)
        assertTrue(p.fala, p.fala!!.startsWith("Avisei a casa para conferir o Pix do pedido #14.\n") && "Pagamento dividido" in p.fala!!); assertFalse(p.fala, "não entrou na observação" in p.fala!!)
        // Outro dia, a pergunta ainda na fila e a casa fechada: nada se anota, e a casa é avisada do mesmo jeito.
        for ((nome, q) in listOf("outro dia" to comPix(noResumo("Pix").diz("2")).diz("já paguei metade, a Maria paga o resto na entrega amanhã"), "na fila" to comPix(noResumo("Pix").diz("2")).apply { naoSaiu = true }.diz(fala), "fechada" to comPix(noResumo("Pix").diz("2")).apply { hora = "14:20" }.diz(fala))) {
            assertEquals("$nome: ${q.fala}", "", q.s.pedido.observacao); assertTrue(nome, avisaDoPix.single() in q.d.effects)
        }
        assertTrue(comPix(noResumo("Pix").diz("2")).diz(fala, "2").let { it.s.pedido.parte == Parte.OBSERVACAO && it.s.pedido.observacao == fala })
        val semPagar = comPix(noResumo("Pix").diz("2")).diz("a Maria paga o resto na entrega"); assertEquals("a Maria paga o resto na entrega", semPagar.s.pedido.observacao); assertEquals(Parte.RESUMO, semPagar.s.pedido.parte)
    }

    @Test fun quemAindaVaiPagarOuNaoTemOutroPixSegueComoAntes() {
        assertEquals(Pagamento.PIX, comPix(noPagamento()).diz("pix").s.pedido.pagamento)
        for (tela in noMeio) for (fala in listOf("vou pagar no pix", "pago no pix", "como pago?", "posso pagar no pix?")) assertFalse("$tela, $fala", avisaDoPix.single() in comPix(telas().getValue(tela)()).diz(fala).d.effects)
        for (rua in listOf("Rua Pix Feito", "Rua Pix Feito, 12", "Av. do Pagamento Feito, 30", "Travessa Comprovante, 8")) {
            val p = comPix(telas().getValue("no endereço")()).diz(rua); assertEquals(rua, p.s.pedido.endereco); assertTrue(rua, p.d.effects.isEmpty())
        }
        for (tela in noMeio) for (fala in dizemQuePagou) {
            val sem = telas().getValue(tela)().diz(fala); val dinheiro = comPix(telas().getValue(tela)(), forma = PaymentMethod.CASH).diz(fala)
            for (p in listOf(sem, dinheiro)) { assertFalse("$tela, $fala", avisaDoPix.single() in p.d.effects); assertFalse("$tela, $fala: ${p.fala}", "conferir o Pix" in p.fala.orEmpty()) }
        }
    }

    private val metadeNoPix = "metade no pix e metade em dinheiro"
    /** O #14, escolhido em dinheiro ou cartão, com [recado] na observação. */
    private fun comRecado(p: Papo, recado: String, forma: PaymentMethod = PaymentMethod.CASH) = comPix(p, forma = forma).apply { abertos = abertos.map { it.copy(observacao = recado) } }
    private val naoTemPix = listOf(
        "" to PaymentMethod.CASH, "sem cebola" to PaymentMethod.CASH, "metade no cartão e metade em dinheiro" to PaymentMethod.CASH, "a Maria paga em dinheiro" to PaymentMethod.CARD, "não vou pagar no pix" to PaymentMethod.CASH,
        "já fiz o pix do outro" to PaymentMethod.CASH, "cada um paga a sua" to PaymentMethod.CASH,
    )

    /** Escolheu dinheiro, escreveu "metade no pix", fez o Pix e disse "já paguei": o robô só repetia a situação, e a casa não sabia. */
    @Test fun parteNoPixValeComoOPixInteiro() {
        for (passo in listOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE)) for ((recado, forma) in listOf(metadeNoPix to PaymentMethod.CASH, "20 no pix" to PaymentMethod.CASH, "a Maria paga no pix" to PaymentMethod.CARD)) {
            val p = comRecado(parado(passo), recado, forma).diz("já paguei"); val nome = "$passo, $recado: ${p.fala}"
            assertEquals(nome, avisaDoPix, p.d.effects); assertFalse(nome, p.s.step == OrderStep.HANDOFF); assertTrue(nome, "Avisei a casa para conferir o Pix do pedido #14." in p.fala!!)
            // O robô nunca diz que o dinheiro caiu: "Recebido." se leria assim, também em "meu pedido".
            for (f in listOf(p.fala!!, comRecado(parado(passo), recado, forma).diz("meu pedido").fala!!)) { assertFalse(f, "Recebido" in f); assertTrue(f, "Seu pedido está com a casa." in f && "pagamento dividido" in f) }
            assertEquals(nome, "pix@cantinadavila.exemplo", comRecado(parado(passo), recado, forma).diz("manda a chave").fala)
            assertEquals(nome, avisaDoPix, comRecado(parado(passo), recado, forma).manda(MediaKind.IMAGE).d.effects)
        }
        for (tela in noMeio) for (fala in dizemQuePagou) { val p = comRecado(telas().getValue(tela)(), metadeNoPix); val antes = p.s.pedido; p.diz(fala); assertEquals("$tela, $fala: ${p.fala}", avisaDoPix, p.d.effects); assertEquals("$tela, $fala", antes, p.s.pedido) }
        val novo = comRecado(noResumo("Pix").diz("2"), metadeNoPix).diz("já paguei o outro"); assertEquals("o papel do novo diria que ele está pago", "", novo.s.pedido.observacao); assertEquals(avisaDoPix, novo.d.effects)
        for ((recado, forma) in naoTemPix) for (tela in listOf("pedido confirmado", "no menu", "no resumo")) {
            val p = comRecado(telas().getValue(tela)(), recado, forma).diz("já paguei"); assertFalse("$tela, $recado: ${p.fala}", avisaDoPix.single() in p.d.effects)
        }
    }

    /** Cancelado com parte no Pix: a casa pode ter o que devolver. Dividido sem Pix não oferece devolver um Pix que ninguém fez. */
    @Test fun canceladoComParteNoPixTambemOfereceDevolver() {
        val oferta = "Se você já fez o Pix, responda aqui para a casa devolver o valor."
        fun recusado(recado: String, forma: PaymentMethod) = AdegaTestFixture.sampleOrder(orderNumber = 13, status = OrderStatus.CANCELLED).copy(id = "recusado", paymentMethod = forma, observacao = recado)
        fun Papo.comRecusado(recado: String, forma: PaymentMethod, noPix: Boolean) = apply { cancelado = recusado(recado, forma).copy(cancelledAt = agora - 600_000L); if (noPix) pixCancelado = cancelado }
        for ((recado, forma) in listOf(metadeNoPix to PaymentMethod.CASH, "a Maria paga no pix" to PaymentMethod.CARD)) {
            assertTrue(recado, recadoDaRecusa(recusado(recado, forma), MotivoDaRecusa.CHEIA).endsWith(oferta))
            val p = parado(OrderStep.START).comRecusado(recado, forma, true).diz("meu pedido"); assertTrue(p.fala, oferta in p.fala!!)
            for (fala in listOf("34999990000", "manda o pix de volta", "já paguei")) { val q = parado(OrderStep.START).comRecusado(recado, forma, true).diz(fala); assertEquals("$recado, $fala: ${q.fala}", OrderStep.HANDOFF, q.s.step) }
        }
        for ((recado, forma) in naoTemPix) {
            assertFalse(recado, "Pix" in recadoDaRecusa(recusado(recado, forma), MotivoDaRecusa.CHEIA))
            val p = parado(OrderStep.START).comRecusado(recado, forma, false).diz("meu pedido"); assertTrue(p.fala, "O pedido #13 foi cancelado." in p.fala!!); assertFalse("$recado: ${p.fala}", oferta in p.fala!!)
        }
    }

    /** Quem escolheu dinheiro e cita um Pix que não vai fazer: "quanto deu?" responde o total. A chave o chamaria para o Pix. */
    @Test fun quantoDeuEmDinheiroNaoTrazAChave() {
        for (recado in listOf("era pra ser no pix mas vai em dinheiro", metadeNoPix)) for (passo in listOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE)) {
            val p = comRecado(parado(passo), recado).diz("quanto deu?"); val nome = "$passo, $recado: ${p.fala}"
            assertTrue(nome, "Total: " in p.fala!!); assertFalse(nome, "pix@cantinadavila.exemplo" in p.fala!!)
            val chave = comRecado(parado(passo), recado).diz("qual o valor do pix?"); assertTrue(chave.fala, "pix@cantinadavila.exemplo" in chave.fala!!)
        }
        val noPix = comPix(parado(OrderStep.COMPLETE)).diz("quanto deu?"); assertTrue(noPix.fala, "pix@cantinadavila.exemplo" in noPix.fala!!)
    }

    /** Decidido: na dúvida a oferta aparece, porque calar esconderia o dinheiro de quem pagou. Ela é condicional, e o robô não diz que houve Pix. */
    @Test fun recusadoQueSoCitaPixAindaLeAOfertaCondicional() {
        val o = AdegaTestFixture.sampleOrder(orderNumber = 13, status = OrderStatus.CANCELLED).copy(paymentMethod = PaymentMethod.CASH, observacao = "era pra ser no pix mas vai em dinheiro")
        val linhas = recadoDaRecusa(o, MotivoDaRecusa.CHEIA).lines().filter { "Pix" in it }; assertEquals(listOf("Se você já fez o Pix, responda aqui para a casa devolver o valor."), linhas)
    }

    /** Na folha do cancelado, o mesmo recado com o mesmo motivo, só enquanto o robô ainda contaria: 4 horas, ou um dia com parte no Pix. */
    @Test fun aFolhaRefazORecadoDaRecusaNoPrazo() {
        val hora = 3_600_000L; val agora = 100 * hora
        fun de(forma: PaymentMethod, haHoras: Int, motivo: String?, recado: String = "") = AdegaTestFixture.sampleOrder(orderNumber = 13, status = OrderStatus.CANCELLED)
            .copy(paymentMethod = forma, observacao = recado, cancelReason = motivo, cancelledAt = agora - haHoras * hora)
        for (m in MotivoDaRecusa.entries) { val o = de(PaymentMethod.CASH, 3, m.rotulo); assertEquals(recadoDaRecusa(o, m), recadoDaRecusaDeNovo(o, agora)) }
        val cheia = MotivoDaRecusa.CHEIA.rotulo
        for ((o, tem) in listOf(de(PaymentMethod.CASH, 5, cheia) to false, de(PaymentMethod.CARD, 5, cheia) to false, de(PaymentMethod.PIX, 5, cheia) to true, de(PaymentMethod.CASH, 5, cheia, metadeNoPix) to true, de(PaymentMethod.PIX, 25, cheia) to false,
            de(PaymentMethod.PIX, 1, null) to false, de(PaymentMethod.PIX, 1, "Recusado pela casa") to false, de(PaymentMethod.PIX, 1, cheia).copy(status = OrderStatus.NEW) to false, de(PaymentMethod.PIX, 1, cheia).copy(clientId = null, conversationId = null) to false))
            assertEquals("${o.paymentMethod} ${o.cancelReason} ${o.observacao}", tem, recadoDaRecusaDeNovo(o, agora) != null)
    }

    /** Com um Pix a devolver e outro aberto, a foto com alergia calava o "já paguei o outro" da legenda. */
    @Test fun alergiaNaLegendaComPixADevolverEOutroAbertoAvisaUmaVez() {
        for (tela in listOf("no resumo", "no carrinho")) for ((legenda, avisa) in listOf("📷 já paguei o outro, sou alérgica a camarão" to true, "📷 sou alérgica a camarão" to false)) {
            val p = doisPix(telas().getValue(tela)()).manda(MediaKind.IMAGE_WITH_CAPTION, legenda); val nome = "$tela, $legenda: ${p.fala}"
            assertEquals(nome, OrderStep.HANDOFF, p.s.step); assertEquals(nome, if (avisa) 1 else 0, p.d.effects.count { it == avisaDoPix.single() }); assertTrue(nome, OrderEffect.MarkAttention(AttentionReason.HUMAN) in p.d.effects)
        }
        val umSo = comPix(noResumo("Pix")).manda(MediaKind.IMAGE_WITH_CAPTION, "📷 já paguei o outro, sou alérgica a camarão"); assertEquals("sem repetir o aviso", 1, umSo.d.effects.count { it == avisaDoPix.single() })
    }

    /** O outro robô que repete "pagamento feito" não vira laço: passado o teto das dúvidas, uma pessoa assume. */
    @Test fun repetirQuePagouAcabaComACasa() {
        val p = comPix(noResumo("Pix")); repeat(5) { p.diz("pagamento feito"); assertEquals(OrderStep.PEDIDO, p.s.step) }
        p.diz("pagamento feito"); assertEquals(OrderStep.HANDOFF, p.s.step); assertEquals(1, p.s.pedido.montagem.carrinho.size); assertTrue(p.fala, naoFoiEnviado in p.fala!!)
    }

    /** O Pix do #13 recusado depois de o #14 ser feito: "ok, aguardo" responde ao recado, e não ao pedido novo. */
    @Test fun recusadoDepoisDoPedidoNovoACasaLeAResposta() {
        for (forma in listOf(PaymentMethod.PIX, PaymentMethod.CASH)) for (fala in listOf("ok, aguardo", "isso", "certo", "ok", "vou aguardar", "fico esperando", "sim", "👍")) {
            val depois = doisPix(parado(OrderStep.COMPLETE)).apply { abertos = abertos.map { it.copy(paymentMethod = forma) } }.diz(fala)
            assertEquals("$forma, $fala: ${depois.fala}", OrderStep.HANDOFF, depois.s.step); assertEquals("$forma, $fala: ${depois.fala}", forma == PaymentMethod.CASH, "#13" in depois.fala!!)
            // Recusado antes de o #14 existir: a conversa seguiu, e a cortesia é sobre o pedido novo.
            if (fala != "sim") { val antes = doisPix(parado(OrderStep.COMPLETE), haMinutos = 40).diz(fala); assertNull("$forma, $fala: ${antes.fala}", antes.d.reply); assertEquals(OrderStep.COMPLETE, antes.s.step) }
        }
        for (fala in listOf("obrigado", "obrigada!", "feliz natal")) assertNull(fala, doisPix(parado(OrderStep.COMPLETE)).diz(fala).d.reply)
    }

    /** A legenda abre a compra e traz um recado: a casa recebia só o aviso do Pix. */
    @Test fun fotoDoPixComRecadoECompraChegaInteiraNaCasa() {
        val p = comPix(parado(OrderStep.COMPLETE)).manda(MediaKind.IMAGE_WITH_CAPTION, "📷 muda o endereço, quero fazer outro pedido")
        assertEquals(p.fala, OrderStep.HANDOFF, p.s.step); assertEquals(listOf(AttentionReason.PIX_RECEIPT, AttentionReason.HUMAN).map { OrderEffect.MarkAttention(it) }, p.d.effects)
    }

    @Test fun aChaveSoSaiParaQuemTemPedidoNoPix() {
        for (forma in listOf(PaymentMethod.CASH, PaymentMethod.CARD)) for (passo in listOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE)) for (fala in listOf("chave", "qual a chave pix?")) {
            val p = comPix(parado(passo), forma = forma).diz(fala); assertFalse("$forma $passo $fala: ${p.fala}", "pix@" in p.fala.orEmpty())
        }
        assertFalse("pix@" in Papo().diz("oi", "qual a chave pix?").fala!!)
        assertFalse("sem chave cadastrada segue a regra de sempre", comPix(parado(OrderStep.MAIN_MENU)).apply { ajuste = { it.copy(pixChave = "") } }.diz("chave").fala.isNullOrBlank())
        for (passo in listOf(OrderStep.MAIN_MENU, OrderStep.COMPLETE)) for (fala in listOf("a chave do portão está com o porteiro", "a chave tá dando erro", "a chave pix tá dando erro", "essa chave não funciona", "a chave está errada")) {
            val p = comPix(parado(passo)).diz(fala); assertEquals("$passo $fala: ${p.fala}", OrderStep.HANDOFF, p.s.step); assertTrue(p.fala, "#14" in p.fala!!)
            assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)), p.d.effects)
        }
        val montando = comPix(noPagamento()).diz("a chave tá dando erro"); assertEquals(OrderStep.HANDOFF, montando.s.step); assertEquals(1, montando.s.pedido.montagem.carrinho.size)
        val recado = comPix(noResumo("Pix").diz("2")).diz("a chave do portão está com o porteiro"); assertEquals("a chave do portão está com o porteiro", recado.s.pedido.observacao)
    }

    private companion object {
        val SEM_PIX = { l: LojaNoTurno -> l.copy(pagamentos = setOf(Pagamento.CARTAO, Pagamento.DINHEIRO)) }
        val PEDEM_A_CHAVE = listOf(
            "qual a chave pix?", "manda a chave pix", "qual a chave pra pagar?", "manda a chave", "manda o qr code", "tem pix copia e cola?", "chave", "qual o pix de vocês?", "a chave não chegou",
        )
    }
}
