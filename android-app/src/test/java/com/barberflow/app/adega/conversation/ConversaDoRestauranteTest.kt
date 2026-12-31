package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Pedido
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
import com.barberflow.app.cardapio.ALERGIA_INCOMPLETA
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.json.JSONObject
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
        /** O cancelado que o robô ainda não contou. */
        var porContar: List<Order> = emptyList()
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
                porContar = porContar,
                lastOrder = entregue?.let { OrderWithItems(it, emptyList()) },
                timedOut = venceu,
                ultimoErro = ultimoErro,
            )
        }

        fun diz(vararg falas: String): Papo {
            for (f in falas) vai(OrderInput(f, MediaKind.TEXT))
            return this
        }
        fun confirma(fala: String = "1"): Pedido = (conversa.responder(s, OrderInput(fala, MediaKind.TEXT), ctx()) as OrderDecision.GravarPedido).state.pedido
        fun anota(texto: String): Pedido? = alergiaNoPedido(s, texto, requireNotNull(ctx().loja), semPedidoNaCasa = abertos.isEmpty())?.first
        fun complemento(texto: String, depois: Int = 0): Pedido? = complementoDeAlergia(s, texto, requireNotNull(ctx().loja).agora.toEpochMilli() + depois * 60_000L)?.first
        fun manda(tipo: MediaKind, texto: String = "") = vai(OrderInput(texto, tipo))
        fun legenda(texto: String) = vai(OrderInput(texto, MediaKind.IMAGE_WITH_CAPTION))
        private fun vai(i: OrderInput): Papo { d = conversa.responder(s, i, ctx()) as OrderDecision.Reply; s = d.next; return this }
    }

    private companion object {
        val OPCAO_NA_TELA = Regex("^\\*(\\d+)\\)?\\*  ")
        val MEIO_DIA = Instant.parse("2026-12-25T12:00:00-03:00").toEpochMilli()
        val COMPRA_COM_FIM = listOf("quero uma marmita pra hoje", "quero uma marmita pra viagem", "quero uma marmita pra entrega", "quero uma marmita pra retirar", "me vê uma marmita aí")
        /**
         * Cita comida e quantidade logo depois da recusa, e não é outra compra: quer a que foi recusada, ou o dinheiro dela. São as 72 frases
         * medidas na revisão, menos "2 marmitas", que sozinha abre a lista, e mais quatro.
         */
        val QUEIXA_COM_COMIDA = listOf(
            "quero minhas 2 marmitas ou meu dinheiro", "então faz 1 só e devolve o resto", "então manda 1 marmita só", "então faz uma marmita só", "manda as 2 marmitas que eu paguei",
            "quero as 2 marmitas que eu comprei", "quero minhas 2 marmitas", "queria só minhas 2 marmitas", "cadê minhas 2 marmitas, quero comer", "preciso das 2 marmitas pro almoço, já descontou",
            "eu quero as 2 marmitas, tá pago", "eu queria 2 marmitas e vocês cancelaram", "queria 2 marmitas e ninguém avisou nada", "quero 2 marmitas como combinado",
            "preciso de 2 marmitas agora, tenho criança com fome", "então manda pelo menos 1 marmita", "manda pelo menos uma marmita", "faz pelo menos uma marmita, estou esperando faz uma hora",
            "quero 1 marmita e o troco de volta", "quero 1 marmita e o resto de volta", "faz 1 marmita e me devolve a outra", "faz 1 marmita e me dá a diferença",
            "manda uma marmita e o restante vocês devolvem", "quero 2 marmitas ou o reembolso", "quero 2 marmitas ou estorna", "quero 2 marmitas ou vou no procon",
            "quero as 2 marmitas ou os 40 reais", "quero uma marmita no lugar da que cancelaram", "manda outra marmita no lugar", "faz uma marmita sem frango então, já que acabou",
            "troca por uma marmita de carne", "pode trocar por 2 marmitas de carne", "faz 2 marmitas de carne no lugar do frango", "manda 2 marmitas de carne no lugar",
            "quero 2 marmitas iguais as que cancelaram", "quero mais uma marmita, só veio uma", "queria saber das 2 marmitas que cancelaram", "queria entender, eram 2 marmitas",
            "quero saber quem vai pagar as 2 marmitas", "quero ver minhas 2 marmitas", "não quero mais, eram 2 marmitas", "quero 2 marmitas, vocês me devem", "vocês me devem 2 marmitas",
            "quero outra marmita então", "quero mais respeito, eram 2 marmitas", "quero 2 marmitas, mandei o comprovante", "quero 2 marmitas, o valor já saiu da conta",
            "quero 2 marmitas, tá debitado", "quero 2 marmitas, já acertei", "quero 2 marmitas do mesmo pix", "quero 2 marmitas, usa o valor que já tá aí", "quero 2 marmitas, usa o crédito do outro",
            "quero 2 marmitas com o dinheiro que já mandei", "faz 2 marmitas e desconta do que eu já dei", "quero 1 marmita, o resto deixa de crédito", "então 1 marmita", "então quero 1 marmita só",
            "só 1 marmita então", "as 2 marmitas", "faz só 1 marmita então", "quero 2 marmitas já", "esperei 1 hora por 2 marmitas", "preciso de 2 marmitas, por que cancelou",
            "quanto tá demorando a marmita?", "quanto tá a devolução das 2 marmitas?",
            "tinha pedido 2 marmitas", "comprei 2 marmitas, quero comer", "quero as minhas 2 pizzas", "quero que faça as 2 marmitas", "quero que vocês mandem as 2 marmitas",
            "pode fazer as 2 marmitas sim", "manda 2 marmitas sem o frango que acabou", "manda 2 marmitas de carne então", "manda a marmita mesmo assim",
            "eu pedi 2 marmitas pra minha família, e agora", "mandei fazer 2 marmitas pra visita, e agora", "quero uma marmita, já paguei",
        )
    }

    /** O carinho no fim da frase não é o enfeite da linha: "2 coca 😊" entrava como uma Coca, calado. */
    @Test fun duasCocasComEmojiNaoViramUma() {
        val principal = SampleRestaurante.cardapio("marmita").cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }
        val comPreco = CardapioDaCasa(listOf(principal), listOf(Categoria("beb", principal.id, "Bebidas")), listOf("Água", "Coca", "Filé").mapIndexed { i, n -> Item("i$i", "beb", n, precoCents = 500, ordem = i) })
        // Categoria de um item só: a escolha já põe um no carrinho.
        val semPreco = CardapioDaCasa(listOf(principal), listOf("Água", "Coca", "Filé").mapIndexed { i, n -> Categoria("c$i", principal.id, n, ordem = i) }, listOf("Água", "Coca", "Filé").mapIndexed { i, n -> Item("i$i", "c$i", n, precoCents = 500) })
        val copias = mapOf(
            comPreco to listOf("*2*  Coca · R$ 5,00", "2  Coca · R$ 5,00", "2 Coca · R$ 5,00", "*2* Coca · R$ 5,00"),
            semPreco to listOf("*2*  🥤 Coca", "2  🥤 Coca", "*2* 🥤 Coca", "2 🥤 Coca", "🥤 Coca", "*2*  Coca", "2  Coca", "*2* Coca"),
        )
        val erradas = ArrayList<String>()
        for ((carta, certas) in copias) {
            val lista = Papo("12:00", carta).diz("oi", "1"); assertTrue(lista.fala!!, certas[0] in lista.fala!!.lines())
            if (carta == semPreco) assertTrue("*2*  Coca" in Estilo.naSaida(lista.fala!!, comEmojis = false).lines())
            erradas += (enfeitadas("2 coca") + enfeitadas("2 Coca") + "2 coca" + "2 Coca" + "*2 cocas*" + "2 Coca · R$ 10,00" + "2 coca, R$ 5,00").mapNotNull { f ->
                Papo("12:00", carta).diz("oi", "1", f).s.pedido.montagem.let { m -> if (m.carrinho.isEmpty() && (m.tela == Tela.BUSCA || m.mostrados == lista.s.pedido.montagem.mostrados)) null else "$f: ${m.carrinho.map { "${it.quantidade}x ${it.retrato.nome}" }}" }
            }
            for (f in certas) assertEquals(f, Papo("12:00", carta).diz("oi", "1", "2").fala, Papo("12:00", carta).diz("oi", "1", f).fala)
        }
        assertEquals("escolheram calado", emptyList<String>(), erradas)
    }
    private fun enfeitadas(fala: String) = listOf("$fala 😊", "$fala 🥤", "$fala 🍕", "$fala🥤", "🍕 $fala", "🥤 $fala", "$fala R$ 10", "*$fala*", "*$fala* 😊")

    /** Na tela o número vai em negrito, e quem copia só ele manda "*1*". Marca nas pontas não muda resposta nenhuma; no meio, "2*3" não é número. */
    @Test fun aMarcaNasPontasNaoMudaAResposta() {
        val ateEndereco = listOf("oi", "1", "1", "2", "1", "1", "pronto", "1", "1", "1", "Rua das Flores, 120"); val erros = ArrayList<String>()
        val casos = mapOf(
            "MAIN_MENU" to (listOf("oi") to listOf("1", "4")), "ITENS" to (listOf("oi", "1") to listOf("1", "2", "10", "0")), "VARIOS" to (listOf("oi", "1", "2") to listOf("1", "2", "10")),
            "QUANTAS" to (listOf("oi", "1", "2", "1") to listOf("1", "2", "10")), "CONFERE_ENDERECO" to (ateEndereco to listOf("1", "2", "sim", "não", "voltar")),
            "PAGAMENTO" to (ateEndereco + "1" to listOf("1", "2")), "TROCO" to (ateEndereco + "1" + "4" to listOf("100", "100,00", "R$ 100", "sem troco")), "RESUMO" to (ateEndereco + "1" + "1" to listOf("1", "2", "sim", "confirmar", "10")),
        )
        for ((onde, caso) in casos) {
            val (caminho, falas) = caso; fun la() = Papo("12:00").diz(*caminho.toTypedArray())
            val s = la().s; assertEquals(onde, if (s.step != OrderStep.PEDIDO) "${s.step}" else if (s.pedido.parte == Parte.MONTANDO) "${s.pedido.montagem.tela}" else "${s.pedido.parte}")
            for (f in falas) for (marcada in listOf("*$f*", "_${f}_", "*_${f}_*", " *$f* ")) {
                if (onde == "RESUMO" && f in listOf("1", "sim", "confirmar")) { if (runCatching { la().confirma(marcada) }.getOrNull()?.montagem?.carrinho != la().confirma().montagem.carrinho) erros += "$onde: $marcada não confirmou"; continue }
                val certo = la().diz(f); val veio = la().diz(marcada)
                if (veio.d.reply != certo.d.reply || veio.s.pedido != certo.s.pedido || veio.s.step != certo.s.step) erros += "$onde: \"$marcada\" veio ${veio.fala?.take(80)}"
            }
            for (f in listOf("2*3", "*2*3", "1*")) la().diz(f).let { if (it.s.pedido.montagem.carrinho != s.pedido.montagem.carrinho || (onde == "QUANTAS" && it.s.pedido.montagem.tela != Tela.QUANTAS)) erros += "$onde: \"$f\" virou número" }
        }
        assertTrue("${erros.size}:\n" + erros.joinToString("\n").replace("\n\n", "\n"), erros.isEmpty())
    }

    /** Riscado pode querer dizer "desisti", e o robô nunca escreve riscado: "~sim~" não confirma, "~1~" não escolhe, "~100~" não é troco. Ele pergunta de novo. */
    @Test fun oRiscadoNaoValeEmTelaNenhuma() {
        val passos = emCadaPasso(); val menu = "menu" to { Papo("13:50").diz("oi") }; val erros = ArrayList<String>()
        val falas = mapOf(
            "lista" to listOf("~1~"), "carrinho" to listOf("~1~"), "quantidade" to listOf("~2~"), "receber" to listOf("~1~", "~Entregar~"), "bairro" to listOf("~1~"), "confere o endereco" to listOf("~1~", "~sim~", "~não~"),
            "pagamento" to listOf("~1~", "~pix~"), "troco" to listOf("~100~", "~R$ 100~", "~sem troco~"), "resumo" to listOf("~1~", "~sim~", "~confirmar~", "~1  ✅ Confirmar~", "*~sim~*"), "menu" to listOf("~1~"),
        )
        for ((onde, abre) in passos + menu) for (f in falas[onde].orEmpty()) {
            val antes = abre().s; val p = runCatching { abre().diz(f) }.getOrNull()
            if (p == null) { erros += "$onde: \"$f\" gravou o pedido"; continue }
            fun oQueEscolheu(s: OrderConversationState) = s.pedido.run { listOf(s.step, parte, montagem.tela, montagem.carrinho, recebimento, bairroId, enderecoConferido, pagamento, comTroco, trocoCents, observacao) }
            if (oQueEscolheu(p.s) != oQueEscolheu(antes)) erros += "$onde: \"$f\" valeu: ${p.fala?.take(80)}"
            if (p.fala.isNullOrBlank()) erros += "$onde: \"$f\" ficou sem resposta"
        }
        assertEquals("", erros.joinToString("\n"))
        // Quem conta uma alergia riscada continua sendo ouvido.
        val p = noResumoDaEntrega().diz("~tenho alergia a leite~"); chamouACasa("alergia riscada", p); assertTrue(p.fala, TextosDaCasa.ALERGIA in p.fala!!)
    }

    /** "2 bebidas", com Bebidas no 2, pode ser duas: escolher calado faria o cliente achar que anotou. A linha copiada, com o enfeite dela, escolhe. */
    @Test fun duasBebidasNaoEscolhemAOpcaoDois() {
        val base = SampleRestaurante.cardapio("marmita"); val principal = base.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }
        val tres = CardapioDaCasa(
            listOf(principal), listOf("Pizzas", "Marmitas", "Bebidas").mapIndexed { i, n -> Categoria("cat$i", principal.id, n, ordem = i) },
            (0..2).flatMap { c -> (1..2).map { Item("i$c$it", "cat$c", "Prato $c$it", precoCents = 1_000L * it) } },
        )
        for ((carta, fala, copia) in listOf(Triple(base, "2 bebidas", "*2*  🥤 Bebidas"), Triple(tres, "2 marmitas", "*2*  🍱 Marmitas"), Triple(tres, "3 bebidas", "*3*  🥤 Bebidas"))) {
            fun naLista() = Papo("12:00", carta).diz("oi", "1")
            val lista = naLista(); assertTrue(lista.fala!!, copia in lista.fala!!.lines())
            val dito = naLista().diz(fala)
            assertTrue(dito.fala!!, dito.fala!!.startsWith(TextosDaCasa.NAO_ANOTEI)); assertEquals(fala, Tela.BUSCA, dito.s.pedido.montagem.tela)
            for (f in listOf(fala) + enfeitadas(fala)) naLista().diz(f).let { assertTrue("$f: ${it.fala}", TextosDaCasa.NAO_ANOTEI in it.fala!!); assertTrue(f, it.s.pedido.montagem.carrinho.isEmpty()) }
            val escolhido = naLista().diz(copia); assertEquals(copia, naLista().diz(copia.substring(1, 2)).fala, escolhido.fala); assertTrue(escolhido.fala!!, escolhido.s.pedido.montagem.mostrados != lista.s.pedido.montagem.mostrados)
        }
    }

    /**
     * O cliente segura a linha da opção, copia e manda. Do menu ao resumo, em cada tela, com o enfeite ou sem ele, a conversa fica igual a quem
     * mandou só o número.
     */
    @Test fun aLinhaCopiadaValeOMesmoQueONumero() {
        val caminho = listOf("oi", "1", "1", "2", "1", "1", "pronto", "1", "1", "1", "Rua das Flores, 120", "1", "1"); val erros = ArrayList<String>(); var linhas = 0; val telas = LinkedHashSet<String>()
        fun ate(quantas: Int) = Papo("12:00").diz(*caminho.take(quantas).toTypedArray())
        val chegadas = (1..caminho.size).map { n -> "passo $n" to { ate(n) } } + ("apagar" to { Papo("12:00").diz("oi", "5") }) + ("no meio, o menu" to { ate(4).diz("0") })
        for ((nome, chega) in chegadas) {
            val tela = chega(); telas += if (tela.s.step == OrderStep.PEDIDO) "${tela.s.pedido.parte}" else "${tela.s.step}"
            for (linha in tela.fala!!.lines()) {
                val n = Regex("^\\*(\\d+)\\)?\\*  .+").find(linha)?.groupValues?.get(1) ?: continue
                // Sem enfeite nenhum, "2 Coca" na lista de itens pode ser duas, e segue como antes.
                val simples = listOf(Estilo.semEnfeite(linha)).filterNot { tela.s.pedido.parte == Parte.MONTANDO && tela.s.step == OrderStep.PEDIDO }
                for (copia in listOf(linha, linha.replace("*", "")) + simples) {
                    linhas++
                    // Confirmar grava o pedido: a volta é outra, e quem confere é a gravação.
                    if ("Confirmar" in linha) { if (runCatching { chega().confirma(copia) }.getOrNull()?.montagem?.carrinho != chega().confirma().montagem.carrinho) erros += "$nome: $copia"; continue }
                    val certo = chega().diz(n); val veio = chega().diz(copia)
                    if (veio.d.reply != certo.d.reply || veio.s.step != certo.s.step || veio.s.pedido != certo.s.pedido || veio.d.effects != certo.d.effects) erros += "$nome: \"$copia\", esperado:\n${certo.d.reply}\nveio:\n${veio.d.reply}"
                }
            }
        }
        assertTrue("${erros.size} de $linhas:\n" + erros.take(12).joinToString("\n---\n"), erros.isEmpty()); assertTrue("$linhas $telas", linhas > 100 && telas.containsAll(listOf("MAIN_MENU", "MONTANDO", "RECEBER", "PAGAMENTO", "RESUMO")))
    }

    private fun naEntrega() = Papo("13:50").diz("oi", "1", "1", "2", "1", "1", "pronto", "1").also { assertEquals(Parte.RECEBER, it.s.pedido.parte) }

    @Test fun depoisDosQuinzeMinutosNaoPerguntaMaisNada() {
        val p = naEntrega(); p.hora = "14:10"; p.diz("1"); assertEquals("dentro dos 15 minutos segue", Parte.BAIRRO, p.s.pedido.parte)
        p.hora = "14:20"; p.diz("1"); assertTrue(p.fala, p.fala!!.startsWith("🕐 Estamos fechados agora.")); assertTrue(p.fala, p.fala!!.endsWith("Seu pedido está guardado por 2 horas."))
        assertEquals(1, p.s.pedido.montagem.carrinho.size)
    }

    @Test fun fechadaNaMaoParaNaHoraEPausaSoNoFim() {
        val f = naEntrega(); f.casa = CasaAgora(fechada = Acabou(null)); f.diz("1"); assertTrue(f.fala, f.fala!!.startsWith("🕐 Estamos fechados agora."))
        val p = naEntrega(); p.casa = CasaAgora(pausa = Pausa.AteEuVoltar); p.diz("2", "1"); assertEquals("quem está montando continua", Parte.RESUMO, p.s.pedido.parte)
        p.diz("1"); assertTrue(p.fala, p.fala!!.startsWith("🕐 Demos uma pausa nos pedidos."))
        val antes = Papo("13:50").diz("oi", "1", "1", "2", "1", "1", "pronto"); antes.casa = CasaAgora(pausa = Pausa.AteEuVoltar)
        antes.diz("1"); assertEquals("fechar o carrinho na pausa também continua", Parte.RECEBER, antes.s.pedido.parte)
    }

    @Test fun audioComACasaFechadaNaoContaComoErro() {
        val p = Papo("20:00").diz("oi"); assertTrue(p.fala, p.fala!!.startsWith("🕐 Estamos fechados agora."))
        repeat(4) {
            p.manda(MediaKind.AUDIO); assertNull(p.fala); assertEquals(OrderStep.START, p.s.step); assertEquals(0, p.s.invalidCount)
            assertEquals(listOf(OrderEffect.MarkAttention(AttentionReason.MEDIA)), p.d.effects)
        }
    }

    /** O aviso saiu com o celular horas adiantado; corrigido o relógio, a casa fechada ficava muda até lá. */
    @Test fun relogioCorrigidoNaoCalaOAvisoDeFechada() {
        val p = Papo("23:30").diz("oi"); assertTrue(p.fala, p.fala!!.startsWith("🕐 Estamos fechados agora."))
        p.hora = "20:00"; p.diz("oi"); assertTrue("${p.fala}", p.fala.orEmpty().startsWith("🕐 Estamos fechados agora."))
        p.hora = "20:30"; p.diz("oi"); assertNull("dentro da janela não repete", p.fala)
        p.hora = "20:25"; p.diz("oi"); assertNull("acerto de minutos não repete", p.fala)
        p.hora = "21:01"; p.diz("oi"); assertTrue("${p.fala}", p.fala.orEmpty().startsWith("🕐 Estamos fechados agora."))
    }

    /** Antes o áudio sumia: as boas-vindas pediam o nome e não diziam que o robô não ouve. */
    @Test fun clienteNovoQueMandaAudioSabeQueORoboNaoOuve() {
        val p = Papo("12:00", cliente = AdegaTestFixture.newCustomer()); p.manda(MediaKind.AUDIO)
        assertTrue(p.fala, "áudio" in p.fala!!); assertTrue(p.fala, "nome" in p.fala!!); assertEquals(OrderStep.ASK_NAME, p.s.step)
    }

    @Test fun depoisDeVoltarDaPausaOFimDosQuinzeMinutosEDito() {
        val p = naEntrega().diz("2", "1"); assertEquals(Parte.RESUMO, p.s.pedido.parte); p.hora = "14:05"; p.casa = CasaAgora(pausa = Pausa.AteEuVoltar); p.diz("1"); assertTrue(p.fala, "fechados" in p.fala.orEmpty())
        p.casa = CasaAgora(); p.hora = "14:08"; p.diz("oi", "1"); assertTrue("voltou a atender", p.fala != null)
        p.hora = "14:16"; p.diz("1"); assertTrue("ficou mudo", p.fala.orEmpty().contains("🕐 Estamos fechados agora."))
    }

    @Test fun nomeComNadaAVendaNaoPerguntaDeNovo() {
        val vazio = SampleRestaurante.cardapio("marmita").let { c -> c.copy(itens = c.itens.map { it.copy(ativo = false) }) }
        val p = Papo("12:00", vazio, AdegaTestFixture.newCustomer()).diz("oi", "Ana Paula")
        assertEquals("Prazer, *Ana Paula*! 😊\nNão temos nada à venda agora.\n\n*1*  🍽️ Fazer pedido\n*2*  🔁 Repetir o último\n*3*  📦 Meu pedido\n*4*  💬 Falar com a casa\n*5*  🔒 Apagar meus dados", p.fala)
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
        for (fala in listOf("quero fazer outro pedido", "0", "1")) assertTrue(fala, depoisDoPedido().diz(fala).fala!!.contains("*1*  🍽️ Fazer pedido"))
        assertTrue("saudação ainda abre o menu", depoisDoPedido().diz("boa noite").fala!!.contains("*1*  🍽️ Fazer pedido"))
    }

    @Test fun quemPerguntaDoPedidoRecebeASituacao() {
        for (fala in listOf("cadê?", "vai demorar muito?", "já saiu?", "que horas chega", "já paguei")) assertTrue(fala, depoisDoPedido().diz(fala).fala!!.startsWith("📦 *Pedido #14*\nEm preparo."))
    }

    @Test fun cadeDizAHoraPrometidaEAtrasoChamaACasa() {
        fun pergunta(prometido: String, status: OrderStatus = OrderStatus.ACCEPTED) = depoisDoPedido().apply {
            abertos = abertos.map { it.copy(status = status, previsaoAte = Instant.parse("2026-12-25T$prometido:00-03:00").toEpochMilli()) }
        }.diz("cadê meu pedido?")
        val noPrazo = pergunta("12:30")
        assertTrue(noPrazo.fala, noPrazo.fala!!.startsWith("📦 *Pedido #14*\nEm preparo.\n🕐 Previsão: até 12h30.\n*Total:")); assertTrue(noPrazo.d.effects.isEmpty())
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
        assertTrue(resumo.fala, "Falta confirmar o pedido: mande 1." in resumo.fala!!); assertTrue(resumo.fala, "*1*  ✅ Confirmar" in resumo.fala!!)
        assertEquals("agradecer não confirma", Parte.RESUMO, resumo.s.pedido.parte)
        assertTrue(soAgradece("ok obrigada")); assertFalse("pode ser resposta", soAgradece("ok")); assertFalse(soAgradece("obrigada quero uma coca"))
    }

    /** "Avisei a casa" e, resolvido, "ok, obrigado": com a conversa devolvida, a resposta era o menu inteiro. */
    @Test fun agradecerComAConversaNoComecoNaoTrazOMenu() {
        val p = depoisDoPedido().apply { s = OrderConversationState(orderKey = "k0") }.diz("ok, obrigado!"); assertNull(p.fala); assertTrue(p.d.effects.isEmpty())
        assertTrue("sem pedido, o menu ajuda", "*1*  🍽️ Fazer pedido" in Papo("12:00").diz("obrigado").fala!!)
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
        val p = naEntrega().diz("2"); val troco = p.fala!!.lines().map(Estilo::semEnfeite).first { "troco" in it.lowercase() && "sem" !in it.lowercase() }.substringBefore(' ')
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

    // ---- O recado chega certo

    private fun noResumoDaEntrega() = naEntrega().diz("1", "1", "Rua das Flores, 120", "1", "1").also { assertEquals(it.fala, Parte.RESUMO, it.s.pedido.parte) }

    @Test fun vouBuscarNaObservacaoViraRetiradaSemResponderOutraCoisa() {
        val p = noResumoDaEntrega().diz("2", "vou buscar")
        assertEquals(p.fala, Recebimento.RETIRADA, p.s.pedido.recebimento); assertEquals(Parte.RESUMO, p.s.pedido.parte); assertEquals("", p.s.pedido.observacao)
    }

    @Test fun oSegundoRecadoSomaEOkNaoViraRecado() {
        val p = noResumoDaEntrega().diz("2", "sem cebola", "2", "manda talher", "2", "ok")
        assertEquals("sem cebola; manda talher", p.s.pedido.observacao); assertEquals(Parte.RESUMO, p.s.pedido.parte)
    }

    private fun emDinheiroNoResumo() = naEntrega().diz("1", "1", "Rua das Flores, 120", "1", "3").also { assertEquals(it.fala, Parte.RESUMO, it.s.pedido.parte) }

    @Test fun alergiaComTrocoGravaOsDois() {
        val p = emDinheiroNoResumo().diz("2", "tenho alergia a ovo e troco pra 200")
        assertEquals(OrderStep.HANDOFF, p.s.step); assertEquals("tenho alergia a ovo", p.s.pedido.observacao)
        assertEquals(20_000L, p.s.pedido.trocoCents); assertTrue(p.s.pedido.comTroco); assertEquals(TextosDaCasa.ALERGIA, p.fala)
        val alto = emDinheiroNoResumo().diz("2", "tenho alergia a ovo e troco pra 1000")
        assertEquals(OrderStep.HANDOFF, alto.s.step); assertNull(alto.s.pedido.trocoCents); assertTrue(alto.s.pedido.observacao, "alergia a ovo" in alto.s.pedido.observacao)
        assertTrue(alto.fala, "O troco não ficou anotado" in alto.fala!!)
        val junto = emDinheiroNoResumo().diz("2", "tenho alergia a ovo troco pra 500")
        assertEquals("tenho alergia a ovo troco pra 500", junto.s.pedido.observacao); assertNull(junto.s.pedido.trocoCents)
        assertTrue(junto.fala, "O troco não ficou anotado" in junto.fala!!); assertTrue(junto.fala, junto.fala!!.endsWith(TextosDaCasa.ALERGIA))
    }

    @Test fun alergiaNaLegendaDaFotoValeComoEscrita() {
        val p = naEntrega().legenda("📷 sou alérgica a camarão")
        assertEquals(OrderStep.HANDOFF, p.s.step); assertEquals(TextosDaCasa.ALERGIA, p.fala); assertEquals("sou alérgica a camarão", p.s.pedido.observacao)
        val pergunta = naEntrega().legenda("📷 esse tem glúten?")
        assertEquals(OrderStep.HANDOFF, pergunta.s.step); assertEquals("", pergunta.s.pedido.observacao)
    }

    /** A regra que o coordenador usa com o robô calado, esperando a pessoa. */
    @Test fun alergiaDitaNaEsperaEntraNoPedidoGuardado() {
        val montando = Papo("13:50").diz("oi", "1", "tem glúten?")
        assertEquals(OrderStep.HANDOFF, montando.s.step); assertTrue(montando.s.pedido.montagem.carrinho.isEmpty())
        assertEquals("é que sou celíaca", montando.anota("é que sou celíaca")?.observacao)
        assertNull(montando.anota("esse vai lactose?")); assertNull(montando.anota("tá bom, obrigada"))
        val noMenu = Papo("13:50").diz("oi", "tem glúten?"); assertEquals("", noMenu.s.pedido.observacao)
        assertEquals("vale para o pedido que ele montar", "sou celíaca", noMenu.anota("sou celíaca")?.observacao)
        assertNull("é sobre o pedido que já está na casa", noMenu.apply { abertos = depoisDoPedido().abertos }.anota("sou celíaca"))
        assertNull("pedido gravado não muda", depoisDoPedido().anota("sou celíaca"))
    }

    @Test fun fraseDeAlergiaGravaSempreComOuSemInterrogacao() {
        for (fala in listOf(
            "o bebê tem alergia a leite", "a criança é alérgica a amendoim", "a Maria é alérgica a camarão", "o João é celíaco",
            "as crianças têm intolerância à lactose", "a gente tem alergia a leite", "esse pedido é para uma pessoa alérgica a camarão",
            "tem uma pessoa alérgica a camarão aqui", "alergia a camarão, pode mandar sem?", "alérgica a camarão, ok?",
            "vocês podem tirar o leite? alergia grave", "não como camarão, passo mal", "camarão me faz mal", "não posso leite", "não posso glúten",
        )) {
            val p = naEntrega().diz(fala)
            assertEquals(fala, OrderStep.HANDOFF, p.s.step); assertEquals(fala, fala, p.s.pedido.observacao)
            assertEquals(fala, fala, Papo("13:50").diz("oi", "1", "tem glúten?").anota(fala)?.observacao)
            assertEquals(fala, fala, naEntrega().legenda("📷 $fala").s.pedido.observacao)
        }
        assertEquals("", naEntrega().diz("tem glúten?").s.pedido.observacao)
    }

    /** Só a negação inteira. Com qualquer pessoa ou comida a mais, a casa lê. */
    @Test fun quemNaoTemAlergiaANadaSegueComOPedido() {
        for (fala in listOf("não tenho alergia a nada", "não tenho alergia", "a gente não temos alergia", "ninguém tem alergia", "ninguém aqui tem alergia, obrigada")) {
            val p = noResumoDaEntrega().diz("2", fala)
            assertEquals(fala, OrderStep.PEDIDO, p.s.step); assertEquals(fala, Parte.RESUMO, p.s.pedido.parte); assertEquals(fala, fala, p.s.pedido.observacao)
        }
        for (fala in listOf("não tenho alergia a nada, só a camarão", "não tenho alergia mas meu filho tem", "ninguém tem alergia, só minha mãe a ovo", "tenho alergia")) {
            val p = noResumoDaEntrega().diz("2", fala); assertEquals(fala, OrderStep.HANDOFF, p.s.step); assertEquals(fala, fala, p.s.pedido.observacao)
        }
    }

    @Test fun marmitaQueFezMalChamaACasaENaoViraRecado() {
        val p = recemEntregue().diz("a marmita me fez mal")
        assertEquals(OrderStep.HANDOFF, p.s.step); assertEquals("", p.s.pedido.observacao)
    }

    @Test fun alergiaQueNaoCoubeEhDitaAoCliente() {
        val p = noResumoDaEntrega().diz("2", "tenho alergia a camarão " + "e ostra ".repeat(90))
        assertTrue(p.fala, "A alergia não coube inteira" in p.fala!!); assertTrue(p.fala, p.fala!!.endsWith(TextosDaCasa.ALERGIA))
    }

    @Test fun oComplementoDaAlergiaNaMensagemSeguinteEntraNoRecado() {
        val p = naEntrega().diz("tenho alergia")
        assertEquals("tenho alergia a camarão", p.complemento("a camarão")?.observacao)
        for (fala in listOf("obrigada", "0", "3", "cancelar", "ok", "falar com a casa")) assertNull(fala, p.complemento(fala))
        assertNull("passou dos 2 minutos", p.complemento("a camarão", depois = 3))
        assertNull("sem alergia antes", naEntrega().diz("tem glúten?").complemento("a camarão"))
    }

    @Test fun gluteneLactoseAfirmadosEntramNoRecado() {
        for (fala in listOf(
            "o bebê não pode glúten", "a moça não pode lactose", "tem que ser sem glúten", "a minha tem que ser sem glúten",
            "a marmita sem glúten por favor", "o meu sem lactose por favor",
        )) assertEquals(fala, fala, naEntrega().diz(fala).s.pedido.observacao)
        for (fala in listOf("tem opção sem glúten", "vocês têm sem lactose", "esse vai lactose", "essa marmita é sem glúten", "a marmita sem glúten por favor?"))
            assertEquals(fala, "", naEntrega().diz(fala).s.pedido.observacao)
    }

    /** O que o robô calado faz, mensagem por mensagem: guarda o recado e mantém o prazo contado da primeira. */
    private fun Papo.esperando(vararg falas: String): Papo {
        for (f in falas) s = s.copy(pedido = anota(f) ?: complemento(f) ?: s.pedido)
        return this
    }

    @Test fun alergiaContadaEmTresMensagensFicaInteira() {
        val p = naEntrega().diz("tenho alergia").esperando("camarão", "amendoim")
        assertEquals("tenho alergia, camarão, amendoim", p.s.pedido.observacao)
    }

    @Test fun naDuvidaOComplementoAnota() {
        for (falas in listOf(
            listOf("amendoim", "leite"), listOf("amendoim também"), listOf("ovo e leite também"), listOf("e amendoim, não coloca nada com isso"),
            listOf("não pode vir nada disso"), listOf("tira o coentro"), listOf("e quero que capriche sem ele"),
        )) {
            val obs = naEntrega().diz("sou alérgica a camarão").esperando(*falas.toTypedArray()).s.pedido.observacao
            for (dito in falas) assertTrue("$falas: $obs", dito in obs)
        }
        for (dito in listOf("a camarão e amendoim, pode ver isso pra mim", "de camarão, não pode nem encostar")) {
            val obs = naEntrega().diz("tenho alergia").esperando(dito).s.pedido.observacao
            assertTrue(obs, dito in obs)
        }
    }

    @Test fun oComplementoNaoEngoleOutraConversa() {
        val aberta = naEntrega().diz("tenho alergia")
        val fechada = naEntrega().diz("sou alérgica a camarão")
        for (fala in listOf(
            "quero 2 marmitas", "manda duas cocas", "me vê um suco", "Rua A 10", "casa 2", "avenida Brasil",
            "entrega amanhã às 19h", "pra ceia", "pro réveillon", "entregar depois da meia-noite",
            "kkkk", "rsrs", "quero cancelar", "cancelar", "menu", "voltar", "falar com a casa", "obrigada", "de nada", "ok", "0", "3",
        )) {
            assertNull(fala, aberta.complemento(fala)); assertNull(fala, fechada.complemento(fala))
        }
    }

    @Test fun quemPedeParaTirarAlgoCompletaAAlergia() {
        val falas = listOf(
            "quero sem camarão", "manda sem camarão", "vou querer sem camarão", "queria sem leite", "traz sem amendoim", "me vê sem ovo",
            "quero que tire o ovo", "gostaria que não viesse camarão", "mandem sem nada de leite",
            "castanha, cancela se tiver", "leite, casa 2", "entrega às 19h, é a leite", "camarão da praça",
            "jiló, é pra ceia", "bacon, é pro réveillon", "shoyu, entrega meia-noite", "quiabo, pra virada do ano", "abóbora, é pra 01/01", "jiló, entrega amanhã",
            "bacon, pago amanhã", "jiló, pago sexta", "bacon, casa 2", "quiabo, rua A 10",
        )
        for (antes in listOf("tenho alergia", "sou alérgica a camarão")) for (fala in falas) {
            val obs = naEntrega().diz(antes).esperando(fala).s.pedido.observacao
            assertTrue("$antes, $fala: $obs", fala in obs)
        }
        for (fala in listOf("quero 2 marmitas", "manda duas cocas", "quero cancelar", "Rua A 10", "Rua A 10, casa 2", "pago amanhã, ok?", "obrigada, casa 2", "moça, cancela o pedido", "12")) {
            assertNull(fala, naEntrega().diz("tenho alergia").complemento(fala)); assertNull(fala, naEntrega().diz("sou alérgica a camarão").complemento(fala))
        }
    }

    @Test fun comORecadoJaCortadoUmComplementoNaoApagaOOutro() {
        val inicio = "sou alérgica a camarão, "
        val longa = inicio + "capricha ".repeat(200).take(1023 - inicio.length)
        assertEquals(1023, longa.length)
        for (antes in listOf(longa, "capricha ".repeat(200).take(1023 - 24) + ", sou alérgica a camarão")) {
            val obs = naEntrega().diz(antes).esperando("e amendoim", "leite").s.pedido.observacao
            for (dito in listOf("camarão", "amendoim", "leite")) assertTrue("$dito: $obs", dito in obs)
            assertTrue(obs, obs.endsWith(ALERGIA_INCOMPLETA)); assertEquals(obs, 1, obs.split(ALERGIA_INCOMPLETA).size - 1); assertTrue(obs.length <= 600)
            // Outra alergia afirmada depois não derruba as que já chegaram.
            val depois = naEntrega().diz(antes).esperando("e amendoim", "leite", "sou alérgica a soja").s.pedido.observacao
            for (dito in listOf("camarão", "amendoim", "leite", "soja")) assertTrue("$dito: $depois", dito in depois)
        }
        // Sem corte ainda, o complemento que estoura o limite entra inteiro, na frente.
        val quase = inicio + "capricha ".repeat(100).take(580 - inicio.length)
        val obs = naEntrega().diz(quase).esperando("e amendoim e castanha de caju também").s.pedido.observacao
        assertTrue(obs, "castanha de caju" in obs && "camarão" in obs && obs.endsWith(ALERGIA_INCOMPLETA))
    }

    @Test fun vouBuscarComOkOuComOPedidoJuntoTrocaParaRetirada() {
        for (fala in listOf("ok, vou buscar", "vou buscar, 2 marmitas", "beleza, vou retirar")) {
            for (p in listOf(naEntrega(), naEntrega().diz("1", "1"), noResumoDaEntrega().diz("2"))) {
                p.diz(fala)
                assertEquals(fala, Recebimento.RETIRADA, p.s.pedido.recebimento); assertEquals(fala, "", p.s.pedido.observacao); assertNull(fala, p.s.pedido.endereco)
                assertEquals(fala, listOf(1), p.s.pedido.montagem.carrinho.map { it.quantidade })
                assertEquals(fala, "2 marmitas" in fala, "Os itens não mudaram." in p.fala!!)
            }
        }
    }

    /** A ordem junto da queixa não é anotada: a cozinha leria "quero mais uma marmita" e só uma seria cobrada. A queixa não some com ela: a casa é chamada. */
    @Test fun queixaJuntoDeOrdemNaObservacaoNuncaSome() {
        val ordens = listOf("quero mais uma marmita", "quero 2 marmitas", "manda mais uma marmita", "tira a marmita", "troca o endereço", "troco pra 100", "muda pra pix", "vou buscar")
        val queixas = listOf("a de ontem me fez mal", "a de ontem tinha bicho", "essa veio com cabelo", "a de ontem veio estragada", "a marmita de ontem veio azeda")
        val sumiram = mutableListOf<String>()
        // Cartão, dinheiro sem troco e dinheiro com troco (que pergunta a nota antes do resumo).
        for (pagar in listOf(listOf("2"), listOf("3"), listOf("4", "100"))) for (ordem in ordens) for (queixa in queixas) for (fala in listOf("$ordem, $queixa", "$queixa, $ordem")) {
            val p = naEntrega().diz("1", "1", "Rua das Flores, 120", "1", *pagar.toTypedArray())
            assertEquals(p.fala, Parte.RESUMO, p.s.pedido.parte)
            p.diz("2", fala)
            val chamou = p.s.step == OrderStep.HANDOFF && p.d.effects == listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN))
            // Fica para o teste-21: defeito leve ("veio azeda", "veio fria") em frase com número não chama a casa. O cliente é avisado.
            val avisou = "azeda" in queixa && fala.any { it.isDigit() } && avisouQueNaoAnotou(p)
            // A queixa leve ("veio azeda") com a ordem depois continua indo inteira no recado, sem chamar a casa.
            val ordemNoPapel = chamou && ordem !in listOf("troco pra 100", "vou buscar") && ordem in p.s.pedido.observacao
            if ((!chamou && queixa !in p.s.pedido.observacao && !avisou) || ordemNoPapel) sumiram += "$pagar $fala -> ${p.fala}"
        }
        assertEquals(sumiram.take(12).joinToString("\n"), 0, sumiram.size)
    }

    private fun avisouQueNaoAnotou(p: Papo) = p.fala.orEmpty().let { "Não anotei" in it || "não foi anotado" in it }

    /** Queixa leve junto de ordem: a casa é chamada, ou a frase é gravada, ou o cliente fica sabendo que não foi. */
    @Test fun queixaLeveJuntoDeOrdemNuncaSomeCalada() {
        val ordens = listOf("muda o endereço para rua b 10", "troca o endereço", "errei o endereço", "muda pra pix", "muda para cartão", "quero trocar o pagamento", "quero 2 marmitas", "troco pra 100")
        val queixas = listOf("a de ontem veio fria", "faltou a coca", "a de ontem demorou muito", "a de ontem veio azeda")
        val sumiram = mutableListOf<String>()
        for (pagar in listOf(listOf("2"), listOf("3"), listOf("4", "100"))) for (ordem in ordens) for (queixa in queixas) for (fala in listOf("$ordem, $queixa", "$queixa, $ordem")) {
            val p = naEntrega().diz("1", "1", "Rua das Flores, 120", "1", *pagar.toTypedArray())
            assertEquals(p.fala, Parte.RESUMO, p.s.pedido.parte)
            p.diz("2", fala)
            if (p.s.step != OrderStep.HANDOFF && queixa !in p.s.pedido.observacao && !avisouQueNaoAnotou(p)) sumiram += "$pagar $fala -> ${p.fala}"
        }
        assertEquals(sumiram.take(12).joinToString("\n"), 0, sumiram.size)
    }

    @Test fun ordemSemQueixaNaObservacaoContinuaNoResumo() {
        for (pagar in listOf("2", "3")) {
            val p = naEntrega().diz("1", "1", "Rua das Flores, 120", "1", pagar).diz("2", "quero mais uma marmita sem cebola")
            assertEquals(p.fala, OrderStep.PEDIDO, p.s.step); assertEquals(p.fala, Parte.RESUMO, p.s.pedido.parte)
            assertTrue(p.fala, "mande 3" in p.fala!!); assertEquals("", p.s.pedido.observacao)
        }
    }

    /** Na quantidade o número é quantidade, mas quem fala em buscar ou em Pix junto quer a resposta, e não "Não entendi". */
    @Test fun nasTelasDeQuantidadeRetiradaEPagamentoSaoRespondidos() {
        val telas = listOf(
            Tela.QUANTIDADE to { naEntrega().diz("0", "1", "3") },
            Tela.QUANTAS to { Papo("12:00").diz("oi", "1", "2", "1") },
        )
        for ((tela, abrir) in telas) for ((fala, resposta) in listOf("vou buscar, 2 marmitas" to "retirar", "2 marmitas, pix" to "Aceitamos")) {
            val p = abrir(); assertEquals(p.fala, tela, p.s.pedido.montagem.tela)
            val antes = p.s.pedido.montagem.carrinho
            p.diz(fala)
            assertTrue("$tela $fala: ${p.fala}", resposta in p.fala!!); assertTrue("$tela $fala: ${p.fala}", "Não entendi" !in p.fala!!)
            assertEquals("$tela $fala", OrderStep.PEDIDO, p.s.step); assertEquals("$tela $fala", tela, p.s.pedido.montagem.tela)
            assertEquals("$tela $fala", antes, p.s.pedido.montagem.carrinho)
        }
    }

    @Test fun recadoComHoraFicaInteiroEAvisaQueNaoMarca() {
        for (fala in listOf("sem cebola e entrega às 20h", "João frango, Maria bife, chegar 12h em ponto", "pode chegar meio-dia?", "pode entregar mais tarde?")) {
            val p = noResumoDaEntrega().diz("2", fala)
            assertEquals(fala, Parte.RESUMO, p.s.pedido.parte); assertEquals(fala, p.s.pedido.observacao)
            assertTrue(p.fala, p.fala!!.startsWith("Anotei o recado, mas não marco hora: vale a previsão abaixo. Para combinar, mande *falar com a casa*.\n\n📋 *Confira seu pedido*"))
        }
        for (fala in listOf("entregar no setor de encomendas", "pode deixar no setor de encomendas?")) noResumoDaEntrega().diz("2", fala).let {
            assertEquals(fala, it.s.pedido.observacao); assertFalse(it.fala, "não marco hora" in it.fala!!); assertFalse(it.fala, TextosDaCasa.OUTRA_HORA in it.fala!!)
        }
        for (fala in listOf("sem cebola e entrega amanhã às 20h", "pode entregar amanhã?", "vou buscar amanhã", "pode entregar na sexta?", "entregar na sexta")) noResumoDaEntrega().diz("2", fala).let {
            assertEquals(fala, Parte.OBSERVACAO, it.s.pedido.parte); assertEquals(fala, "", it.s.pedido.observacao); assertTrue(it.fala, TextosDaCasa.OUTRA_HORA in it.fala!!)
        }
    }

    /** Já no resumo, o balão seguinte com outro dia é respondido, e o recado de antes fica. */
    @Test fun outroDiaNoResumoEhRespondido() {
        for (fala in listOf("entregar na sexta", "é pra amanhã", "vou buscar amanhã")) {
            val p = noResumoDaEntrega().diz("2", "sem cebola", fala); assertTrue("$fala: ${p.fala}", TextosDaCasa.OUTRA_HORA in p.fala!!); assertEquals("sem cebola", p.s.pedido.observacao); assertEquals(Parte.RESUMO, p.s.pedido.parte)
        }
    }

    /** Saúde antes de tudo: quem passou mal chama a casa sempre, com ou sem dia, e na observação o que escreveu fica no pedido. */
    @Test fun quemPassouMalChamaACasaMesmoFalandoDeOutroDia() {
        for (fala in listOf("amanhã eu vou ao médico, passei mal com a marmita", "recebi a marmita no sábado e passei mal", "a que recebi sexta me fez mal", "a marmita de ontem me fez mal, amanhã passo aí", "a marmita me fez mal", "amanhã vou pro médico, passei mal com a marmita", "sem cebola, da última vez a marmita me fez mal")) {
            val resumo = noResumoDaEntrega().diz(fala); assertEquals("resumo: $fala", TextosDaCasa.PASSOU_MAL, resumo.fala); chamouACasa("resumo: $fala", resumo)
            val nota = noResumoDaEntrega().diz("2", fala); assertEquals("observação: $fala", TextosDaCasa.PASSOU_MAL, nota.fala); assertEquals("fica no pedido", fala, nota.s.pedido.observacao); chamouACasa("observação: $fala", nota)
            val muitas = noResumoDaEntrega().diz("2", "entregar na sexta", "entregar na sexta", "entregar na sexta", "entregar na sexta", fala); assertEquals("depois do teto: $fala", TextosDaCasa.PASSOU_MAL, muitas.fala)
            val semTela = noResumoDaEntrega().diz("2").apply { naoSaiu = true }.diz(fala); assertEquals("a tela não saiu: $fala", TextosDaCasa.PASSOU_MAL, semTela.fala)
        }
        val pergunta = noResumoDaEntrega().diz("2", "passei mal com a marmita de ontem, vocês entregam no centro?"); assertEquals(TextosDaCasa.PASSOU_MAL, pergunta.fala); chamouACasa("com pergunta junto", pergunta)
        val naoAnotei = "Não anotei esse recado. ${TextosDaCasa.PASSOU_MAL}\n\nSe tem algo que você não pode comer, escreva assim: *não posso comer camarão*."
        for (fala in listOf("a marmita com camarão me fez mal, sem camarão, quero mais uma marmita", "quero mais uma marmita, a de ontem me fez mal", "muda pra pix, a de ontem me fez mal", "entregar amanhã, a de ontem me fez mal", "a de ontem me fez mal, é pra amanhã", "a de ontem me fez mal e quero mais uma marmita", "vou buscar amanhã, a de ontem me fez mal")) {
            val p = noResumoDaEntrega().diz("2", "sem alface", "2", fala); assertEquals(fala, naoAnotei, p.fala); chamouACasa(fala, p); assertEquals("a ordem não vai para o papel", "sem alface", p.s.pedido.observacao)
        }
        // Queixa sem saúde: guardada, não diz que não anotou; com a ordem ou com outro dia, diz.
        for (fala in listOf("muda o endereço, a de ontem veio fria", "a marmita de ontem veio fria, entregar amanhã")) noResumoDaEntrega().diz("2", fala).let { assertEquals(fala, "Não anotei esse recado. Já avisei a casa. Alguém vai responder por aqui.\n\nPara voltar ao atendimento automático, mande 0.", it.fala); assertEquals("", it.s.pedido.observacao) }
        noResumoDaEntrega().diz("2", "a marmita de ontem veio fria, capricha").let { assertEquals("a marmita de ontem veio fria, capricha", it.s.pedido.observacao); assertFalse(it.fala, "Não anotei" in it.fala!!) }
        val soma = noResumoDaEntrega().diz("2", "sem alface", "2", "a marmita me fez mal"); assertTrue(soma.s.pedido.observacao, "sem alface" in soma.s.pedido.observacao); assertTrue(soma.s.pedido.observacao, "me fez mal" in soma.s.pedido.observacao)
        val troco = emDinheiroNoResumo().diz("2", "da última vez a marmita me fez mal, troco pra 100"); assertEquals(TextosDaCasa.PASSOU_MAL, troco.fala); assertEquals(10_000L, troco.s.pedido.trocoCents)
        for (fala in listOf("camarão me faz mal", "sem pimenta que me faz mal")) noResumoDaEntrega().diz("2", fala).let { assertEquals(fala, it.s.pedido.observacao); assertTrue("$fala: ${it.fala}", it.fala != TextosDaCasa.PESSOA && it.fala != TextosDaCasa.PASSOU_MAL) }
    }

    /** Em qualquer tela a resposta é a mesma, sem prometer nada, e a pergunta de agora volta. Na observação, a frase é o próprio recado. */
    @Test fun pagarDepoisRespondeEmQualquerTela() {
        val depois = "Sobre pagar depois, mande *falar com a casa*."
        fun pagando() = naEntrega().diz("1", "1", "Rua das Flores, 120", "1").also { assertEquals(it.fala, Parte.PAGAMENTO, it.s.pedido.parte) }
        for (fala in listOf("vende fiado?", "bota na conta da firma", "posso pagar sexta?", "pago no cartão dia 5", "posso pagar no fim do mês?")) for ((tela, abre) in listOf("menu" to { Papo("12:00").diz("oi") }, "pagamento" to ::pagando, "resumo" to { noResumoDaEntrega() })) {
            val p = abre(); val antes = p.s.pedido.pagamento; p.diz(fala); val onde = "$tela, $fala: ${p.fala}"
            assertTrue(onde, depois in p.fala!!); assertFalse(onde, "Aceitamos" in p.fala!!); assertFalse(onde, TextosDaCasa.OUTRA_HORA in p.fala!!); assertFalse(onde, "Não entendi" in p.fala!!)
            assertEquals(onde, antes, p.s.pedido.pagamento)
        }
        val recado = noResumoDaEntrega().diz("2", "a firma paga no fim do mês"); assertEquals("a firma paga no fim do mês", recado.s.pedido.observacao); assertFalse(recado.fala, depois in recado.fala!!)
    }

    /** A lista da firma, colada de uma vez, não diz "marmita": sem o aviso, quem colou acha que pediu. */
    @Test fun listaColadaAbreOCardapioDizendoQueNaoAnotou() {
        val lista = "João: frango\nMaria: bife sem cebola"; val aviso = TextosDaCasa.NAO_ANOTEI
        for ((onde, p) in listOf("chegando" to Papo("12:00"), "no menu" to Papo("12:00").diz("oi"), "na lista de tamanhos" to Papo("12:00").diz("oi", "1"))) {
            p.diz(lista); assertTrue("$onde: ${p.fala}", aviso in p.fala!!); assertEquals("$onde: ${p.fala}", OrderStep.PEDIDO, p.s.step); assertTrue(p.s.pedido.montagem.carrinho.isEmpty()); assertTrue(p.d.effects.isEmpty())
        }
        val doze = List(12) { "Pessoa $it: ${if (it % 2 == 0) "frango" else "bife"}" }.joinToString("\n"); assertTrue(aviso in Papo("12:00").diz(doze).fala!!)
        for (outra in listOf("Sem cebola", "frango", "João: frango", "Rua das Flores, 120\nCentro", "bom dia\ntudo bem", "tem frango?\ntem bife?", "quanto custa\nfrango\nbife")) Papo("12:00").diz(outra).let { assertFalse("$outra: ${it.fala}", aviso in it.fala.orEmpty()) }
        val comPedido = Papo("12:00").diz("oi").apply { abertos = comPromessa(OrderStep.COMPLETE, "12:30").abertos }.diz(lista); assertFalse("com pedido na casa pode ser recado dele", aviso in comPedido.fala.orEmpty())
    }

    @Test fun trocoNaObservacaoNaoEhRespondidoComOutraCoisa() {
        fun emDinheiro() = naEntrega().diz("1", "1", "Rua das Flores, 120", "1", "3", "2").also { assertEquals(it.fala, Parte.OBSERVACAO, it.s.pedido.parte) }
        val p = emDinheiro().diz("troco pra 200")
        assertEquals(p.fala, Parte.RESUMO, p.s.pedido.parte); assertEquals("", p.s.pedido.observacao); assertEquals(20_000L, p.s.pedido.trocoCents)
        assertNotNull("o balão seguinte se junta a este", p.s.balao)
        val pouco = emDinheiro().diz("troco pra 1")
        assertEquals(Parte.OBSERVACAO, pouco.s.pedido.parte); assertTrue(pouco.fala, "não cobre" in pouco.fala!!)
        val pix = noResumoDaEntrega().diz("2", "troco pra 100")
        assertTrue(pix.fala, "não tem troco" in pix.fala!!); assertEquals("", pix.s.pedido.observacao)
    }

    /** O "0" devolve a conversa ao robô; aqui sem o coordenador, do mesmo jeito que [OrderStateMachine.resumed] devolve. */
    private fun Papo.volta() = apply { s = OrderConversationState(step = OrderStep.START, orderKey = "k9", pedido = s.pedido) }

    @Test fun alergiaEscritaNaMontagemChegaAoPedidoGravado() {
        val p = Papo("13:50").diz("oi", "1", "1", "Sou alérgica a camarão")
        assertEquals(OrderStep.HANDOFF, p.s.step); assertEquals(TextosDaCasa.ALERGIA, p.fala)
        p.volta().diz("oi", "1")
        assertEquals(p.fala, OrderStep.PEDIDO, p.s.step)
        p.diz("2", "1", "1", "pronto", "1", "1", "1", "Rua das Flores, 120", "1", "1")
        assertEquals(p.fala, Parte.RESUMO, p.s.pedido.parte)
        assertTrue(p.fala, "Observação: Sou alérgica a camarão" in p.fala!!)
        assertEquals("Sou alérgica a camarão", p.confirma().observacao)
        // O pedido seguinte nasce sem ela.
        p.s = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "k8", pedido = p.s.pedido)
        assertEquals("", p.diz("oi", "1").s.pedido.observacao)
    }

    @Test fun alergiaNaObservacaoSomaEEmQualquerTelaDoPedidoTambem() {
        val p = noResumoDaEntrega().diz("2", "sem cebola", "2", "tenho alergia a leite")
        assertEquals(OrderStep.HANDOFF, p.s.step); assertEquals("sem cebola; tenho alergia a leite", p.s.pedido.observacao)
        for (fala in listOf("não posso comer glúten", "minha filha é celíaca", "quero sem lactose", "o meu filho tem alergia a ovo", "tenho alergia a leite, tem como tirar?")) {
            val naTela = naEntrega().diz(fala)
            assertEquals(fala, OrderStep.HANDOFF, naTela.s.step); assertEquals(fala, fala, naTela.s.pedido.observacao)
        }
    }

    @Test fun perguntaDeSaudeChamaAPessoaENaoGrava() {
        for (fala in listOf("tem glúten?", "tem gluten", "esse vai lactose", "vocês tem opção sem glúten", "a pizza tem glúten?")) {
            val p = naEntrega().diz(fala)
            assertEquals(fala, OrderStep.HANDOFF, p.s.step); assertEquals(fala, "", p.s.pedido.observacao)
        }
    }

    /** "Cancela porque já paguei" não esvazia o carrinho calado nem vira rua, e "o pedido 12 veio errado" é queixa mesmo com número. */
    @Test fun cancelarContandoMaisEQueixaComNumeroVaoParaACasa() {
        for ((passo, abre) in emCadaPasso()) for (fala in listOf("cancela porque já paguei", "cancela o pedido, já paguei", "não quero mais, já paguei", "desisto, já fiz o pix", "quero cancelar, o de ontem veio errado", "o pedido 12 veio errado", "o pedido nº 12 chegou frio", "o #12 veio sem a coca")) {
            val p = abre(); val rua = p.s.pedido.endereco; val itens = p.s.pedido.montagem.carrinho; p.diz(fala); val onde = "$passo | $fala: ${p.fala}"
            if (passo == "observacao" && fala in p.s.pedido.observacao) { assertTrue(onde, "já" !in fala); continue }
            chamouACasa(onde, p); assertEquals(onde, itens, p.s.pedido.montagem.carrinho); assertEquals(onde, rua, p.s.pedido.endereco); assertFalse(onde, fala in p.s.pedido.observacao)
        }
        // Continuam como eram: item, rua com número e quem só desiste.
        for (fala in listOf("cancela a coca", "não cancela não")) assertTrue(fala, noResumoDaEntrega().diz(fala).s.step != OrderStep.HANDOFF)
        assertEquals("Rua Pedido Novo, 12", naEntrega().diz("1", "1", "Rua Pedido Novo, 12").s.pedido.endereco)
        assertTrue(noResumoDaEntrega().diz("cancela").s.pedido.montagem.carrinho.isEmpty())
    }

    /** O dinheiro que já saiu só a casa vê: no menu, com ou sem itens guardados, e depois da entrega. Sem o pagamento, nada muda. */
    @Test fun naoQuerMaisEJaPagouChamaACasaForaDaMontagem() {
        val telas = mapOf("menu" to { Papo("13:50").diz("oi") }, "menu com itens" to { naEntrega().diz("0") }, "entregue" to { recemEntregue(OrderStep.COMPLETE, haMinutos = 60) }, "entregue, no menu" to { recemEntregue(haMinutos = 60) })
        val erros = mutableListOf<String>()
        for ((tela, abre) in telas) for (fala in listOf("cancela porque já paguei", "não quero mais, já paguei", "não quero mais ja paguei", "desisto, já fiz o pix")) {
            val p = abre(); val itens = p.s.pedido.montagem.carrinho; p.diz(fala)
            if (p.s.step != OrderStep.HANDOFF || p.s.pedido.montagem.carrinho != itens) erros += "$tela, $fala: ${p.s.step} ${p.fala}"
        }
        for (tela in listOf("menu", "menu com itens")) for (fala in listOf("não quero mais", "não quero mais, ainda não paguei", "cancela")) {
            val p = telas.getValue(tela)().diz(fala); if (p.s.step == OrderStep.HANDOFF) erros += "não devia, $tela, $fala"
        }
        assertEquals(emptyList<String>(), erros)
    }

    /** Depois da entrega, o elogio na mesma frase apagava o "passou mal": ele lia o cardápio. E com um Pix a devolver, o telefone junto virava chave. */
    @Test fun passouMalLeODoSamuComElogioEComPixADevolver() {
        val erros = mutableListOf<String>()
        fun confere(onde: String, p: Papo, fala: String) { p.diz(fala); if (p.s.step != OrderStep.HANDOFF || "192" !in p.fala.orEmpty()) erros += "$onde, $fala: ${p.s.step} ${p.fala}" }
        for (passo in listOf(OrderStep.MAIN_MENU, OrderStep.COMPLETE, OrderStep.START)) for (fala in listOf("a marmita veio gostosa e meu filho passou mal", "tava uma delícia a marmita, passei mal a noite toda", "ela comeu e tá devolvendo tudo", "comi, tô devolvendo tudo, quero meu dinheiro"))
            confere("entregue $passo", recemEntregue(passo, haMinutos = 60), fala)
        for (fala in listOf("tô passando mal, me liga 34 99999-0000", "tô passando mal, manda o pix de volta")) {
            confere("convidado", canceladoPelaCasa().diz("cadê meu pedido?"), fala); confere("recusa recente", canceladoPelaCasa(), fala)
        }
        val exagero = recemEntregue(haMinutos = 60).diz("a marmita tava tão boa que passei mal"); if ("192" in exagero.fala.orEmpty()) erros += "exagero: ${exagero.fala}"
        assertEquals(emptyList<String>(), erros)
    }

    /** Uma conversa parada em cada passo do pedido, com um item no carrinho. */
    private fun emCadaPasso(): Map<String, () -> Papo> = mapOf(
        "carrinho" to { Papo("13:50").diz("oi", "1", "1", "2", "1", "1", "pronto").also { assertEquals(Tela.CARRINHO, it.s.pedido.montagem.tela) } },
        "lista" to { Papo("13:50").diz("oi", "1", "1") },
        "quantidade" to { Papo("13:50").diz("oi", "1", "1", "2", "1", "1", "pronto").apply { s = s.copy(pedido = s.pedido.copy(montagem = s.pedido.montagem.copy(tela = Tela.QUANTIDADE, linha = 0))) } },
        "igual a ultima vez" to { naEntrega().apply { s = s.copy(pedido = s.pedido.copy(parte = Parte.IGUAL)) } },
        "receber" to { naEntrega() },
        "bairro" to { naEntrega().diz("1").also { assertEquals(Parte.BAIRRO, it.s.pedido.parte) } },
        "endereco" to { naEntrega().diz("1", "1").also { assertEquals(Parte.ENDERECO, it.s.pedido.parte) } },
        "confere o endereco" to { naEntrega().diz("1", "1", "Rua das Flores, 120").also { assertEquals(Parte.CONFERE_ENDERECO, it.s.pedido.parte) } },
        "pagamento" to { naEntrega().diz("1", "1", "Rua das Flores, 120", "1").also { assertEquals(Parte.PAGAMENTO, it.s.pedido.parte) } },
        "troco" to { naEntrega().diz("1", "1", "Rua das Flores, 120", "1", "4").also { assertEquals(it.fala, Parte.TROCO, it.s.pedido.parte) } },
        "resumo" to { noResumoDaEntrega() },
        "observacao" to { noResumoDaEntrega().diz("2").also { assertEquals(Parte.OBSERVACAO, it.s.pedido.parte) } },
    )

    /** Como as pessoas contam uma alergia: pela palavra, com erro de digitação, e pelo que a comida causa. */
    private val alergiasEscritas = listOf(
        "tenho alergia a camarao", "sou alergica a amendoim ta", "minha filha tem alergia de leite", "se eu comer camarao vou parar no hospital",
        "meu menino e celiaco", "sou intolerante a lactose", "nao posso comer gluten de jeito nenhum", "minha esposa nao pode com pimenta q ela passa mal",
        "cuidado com o amendoim pq meu filho incha todo", "a ultima vez que comi ovo fechou minha garganta", "sou alergico", "tenho alergiaa a corante",
        "tenho alegia a frutos do mar", "lactose me faz muito mal", "meu marido e diabetico nao pode acucar", "sou hipertensa, pouco sal por favor nao posso",
        "castanha me da coceira no corpo todo", "o bebe tem aplv nao pode ter nada de leite", "eu empolo toda se tiver camarao",
        "nao pode ter nem traco de amendoim, e grave", "minha mae tem doenca celiaca", "queijo me ataca o estomago feio, nao posso",
        "tenho choque anafilatico com amendoim", "meu filho tem alergia alimentar severa a ovo", "tenho intolerancia a gluten", "soja me faz mal",
        "qualquer coisa com leite eu vou parar na upa", "nao coloca cebola pq sou alergica", "eu tenho problema com lactose",
        "a crianca nao pode comer nada com ovo, da reacao nela", "passo muito mal com leite", "tenho rinite e se tiver corante amarelo eu fico sem ar",
        "minha vo tem problema de rim nao pode sal nenhum", "sou alergico a pimentao moco nao esquece", "ovo me da urticaria", "n posso camarao, alergia",
        "to gravida e o medico proibiu carne mal passada", "se tiver amendoim ele morre, serio", "meu neto tem alergia aquele negocio do trigo",
        "da ultima vez veio camarao e eu fiquei toda inchada",
    )

    /** Destas, só duas contam algo que aconteceu: quem pode estar passando mal lê do SAMU. As outras contam o costume. */
    private val contamOQueAconteceu = setOf("a ultima vez que comi ovo fechou minha garganta", "da ultima vez veio camarao e eu fiquei toda inchada")
    private fun textoDaAlergia(fala: String) = if (fala in contamOQueAconteceu) TextosDaCasa.PASSOU_MAL else TextosDaCasa.ALERGIA

    @Test fun alergiaContadaPeloQueAComidaCausaChamaACasaEVaiAoPapelEmQualquerPasso() {
        val passos = emCadaPasso()
        for (fala in alergiasEscritas) for (passo in listOf("carrinho", "endereco", "observacao")) {
            val p = passos.getValue(passo)(); val rua = p.s.pedido.endereco
            chamouACasa("$passo | $fala", p.diz(fala))
            assertEquals("$passo | $fala", fala, p.s.pedido.observacao); assertEquals("$passo | $fala", textoDaAlergia(fala), p.fala)
            assertEquals("a alergia não vira rua", rua, p.s.pedido.endereco); assertEquals(1, p.s.pedido.montagem.carrinho.size)
        }
        // Os outros passos, com um exemplo de cada jeito de contar.
        val umaDeCada = listOf(
            "se tiver amendoim ele morre, sério", "tenho alegia a frutos do mar", "castanha me dá coceira no corpo todo", "ovo me dá urticária",
            "não pode ter nem traço de amendoim, é grave", "sou hipertensa, pouco sal por favor não posso", "passo muito mal com leite", "o médico proibiu carne mal passada",
        )
        for (fala in umaDeCada) for ((passo, abre) in passos) {
            val p = abre().diz(fala); chamouACasa("$passo | $fala", p); assertEquals("$passo | $fala", fala, p.s.pedido.observacao); assertEquals(TextosDaCasa.ALERGIA, p.fala)
        }
    }

    /** "Castanha me dá coceira" não manda ligar para o SAMU; "comi e minha garganta fechou" manda. A casa e o papel são os mesmos. */
    @Test fun costumeLeOTextoDaAlergiaEOQueAconteceLeODoSamu() {
        val costume = listOf("fica empolado com amendoim", "castanha me dá coceira", "minha garganta fecha se comer camarão", "ovo me dá bolinhas na pele", "Meu filho fica todo empolado com amendoim")
        val acontece = listOf("comi camarão e minha garganta fechou", "minha garganta tá fechando, foi o camarão", "não consigo respirar, sou alérgica a camarão", "tô toda empolada, tinha amendoim")
        for ((passo, abre) in emCadaPasso()) for (fala in costume + acontece) {
            val p = abre(); val itens = p.s.pedido.montagem.carrinho.size; p.diz(fala); val onde = "$passo | $fala"
            chamouACasa(onde, p); assertEquals(onde, fala, p.s.pedido.observacao); assertEquals(onde, itens, p.s.pedido.montagem.carrinho.size)
            assertEquals(onde, if (fala in costume) TextosDaCasa.ALERGIA else TextosDaCasa.PASSOU_MAL, p.fala)
        }
        for (fala in costume) { val foto = noResumoDaEntrega().legenda("📷 $fala"); assertEquals(fala, TextosDaCasa.ALERGIA, foto.fala); assertEquals(fala, foto.s.pedido.observacao) }
        for (fala in acontece) { val foto = noResumoDaEntrega().legenda("📷 $fala"); assertEquals(fala, TextosDaCasa.PASSOU_MAL, foto.fala); assertEquals(fala, foto.s.pedido.observacao) }
        // Com uma ordem junto, a frase não vai inteira para a cozinha, e o cliente fica sabendo.
        val ordem = Papo("13:50").diz("oi", "1", "1", "2", "1", "1", "pronto").diz("quero mais uma marmita, ovo me dá bolinhas na pele")
        chamouACasa("ordem junto", ordem); assertTrue(ordem.fala, ordem.fala!!.startsWith("Não anotei esse recado. ")); assertEquals("", ordem.s.pedido.observacao)
        assertEquals("montando, vai ao papel também sem citar comida", "vomitei tudo", naEntrega().diz("vomitei tudo").s.pedido.observacao)
        assertEquals("fora do pedido não há papel", "", Papo("13:50").diz("oi", "vomitei tudo").s.pedido.observacao)
    }

    @Test fun alergiaForaDaMontagemChamaACasaEANaFotoValeComoEscrita() {
        for (fala in alergiasEscritas) chamouACasa("menu | $fala", Papo("12:00").diz("oi", fala))
        val fala = "camarão me empola inteiro"
        chamouACasa("primeira mensagem", Papo("12:00").diz(fala))
        chamouACasa("nome", Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("oi", fala))
        chamouACasa("fechada", Papo("20:00").diz("oi", fala))
        val foto = noResumoDaEntrega().legenda("📷 $fala"); assertEquals(OrderStep.HANDOFF, foto.s.step); assertEquals(fala, foto.s.pedido.observacao)
        // A casa já foi chamada, e ele conta o resto: a regra do robô calado é a mesma.
        assertEquals("tenho alergia; se tiver camarão eu incho toda", naEntrega().diz("tenho alergia").anota("se tiver camarão eu incho toda")?.observacao)
    }

    /** O que chamou a casa por alergia vai ao papel, com pergunta junto ou não. Só fica de fora a pergunta sem ninguém dito. */
    @Test fun alergiaComPerguntaJuntoVaiAoPapelEAPerguntaPuraNao() {
        for (fala in listOf(
            "alguma coisa aí tem soja? me faz muito mal", "sou diabético tipo 1, essa farofa tem açúcar?", "tem glúten? é pra minha filha", "esse tem lactose? é pro bebê",
            "meu menino tem APLV, pode mandar sem queijo?", "gergelim me faz mal de verdade, o pão tem?", "tem lactose nisso? eu não como",
        )) assertEquals(fala, fala, naEntrega().diz(fala).also { chamouACasa(fala, it) }.s.pedido.observacao)
        for (fala in listOf("esse prato tem glúten?", "tem lactose no purê?", "moça, tem glúten?", "essa pizza, ela tem glúten?"))
            assertEquals(fala, "", naEntrega().diz(fala).also { chamouACasa(fala, it) }.s.pedido.observacao)
    }

    @Test fun gostoBrincadeiraERuaNaoSaoAlergia() {
        val inocentes = listOf(
            "tô morrendo de fome", "não pode faltar a farofa hein", "esse feijão de vocês é de matar de bom", "tô sem ar condicionado manda um suco bem gelado",
            "capricha no molho que hoje é dia de alegria", "não posso buscar o frango agora", "não pode vir com cebola que a criança não come", "ovo com gema mole",
            "bife bem passado, odeio carne vermelhinha", "não posso pagar agora a carne", "tô com o pé inchado, manda o frango", "não tem crise, pode ser frango mesmo",
            "nao pode falta queijo hein", "voces fazem um frango de morrer", "essa demora me mata, cade meu frango", "vou morrer se nao chegar logo essa carne", "Dona Alegria",
        )
        for (fala in inocentes) for ((passo, abre) in emCadaPasso()) {
            val p = abre().diz(fala); assertTrue("$passo | $fala | ${p.fala}", p.fala != TextosDaCasa.ALERGIA)
            if (passo == "carrinho" || passo == "observacao") assertTrue("$passo | $fala", p.s.step != OrderStep.HANDOFF)
        }
        for (rua in listOf("Rua do Morro, 12, perto da peixaria", "Recepção do Hospital São José, ala B", "Rua Alegria, 40", "UPA do centro, portão 2"))
            assertEquals(rua, naEntrega().diz("1", "1", rua).s.pedido.endereco)
    }

    /** Antes só valia no menu: no endereço, "quero falar com um atendente" virava a rua. */
    @Test fun pedirGentePorEscritoChamaACasaEmQualquerPassoEGuardaOCarrinho() {
        val passos = emCadaPasso()
        for (fala in listOf(
            "quero falar com um atendente", "quero falar com uma pessoa", "chama o dono", "não quero falar com robô", "me liga por favor", "atendente",
            "vocês têm telefone? prefiro ligar", "quero fazer uma reclamação", "chama alguém da cozinha pra mim", "me passa pra uma pessoa",
        )) for ((passo, abre) in passos) {
            val p = abre(); val antes = p.s.pedido; p.diz(fala); val onde = "$passo | $fala"
            chamouACasa(onde, p); assertEquals(onde, TextosDaCasa.PESSOA, p.fala)
            assertEquals(onde, antes.endereco, p.s.pedido.endereco); assertEquals(onde, if (passo == "observacao" && fala != "atendente") fala else "", p.s.pedido.observacao); assertEquals(onde, antes.montagem.carrinho, p.s.pedido.montagem.carrinho)
        }
        // De volta com 0, o carrinho ainda está lá.
        val p = naEntrega().diz("1", "1", "quero falar com um atendente").volta().diz("oi", "1"); assertEquals(1, p.s.pedido.montagem.carrinho.size)
        chamouACasa("nome", Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("oi", "quero falar com um atendente"))
        chamouACasa("primeira mensagem", Papo("12:00").diz("quero falar com uma pessoa"))
    }

    private val recadosDaEntrega = listOf(
        "quando o rapaz chegar pede pra buzinar duas vezes", "o portão tá quebrado, pede pro moço empurrar", "se eu não atender liga pro meu marido",
        "deixa na mesa da secretária do dentista", "entregar pra Cida do salão, ela paga", "fala pro rapaz subir que o elevador tá funcionando",
        "pede pro motoqueiro me ligar que eu saio na calçada", "tem gente em casa sim, pode vir", "é na escola, chamar a diretora na entrada",
        "quero que o pessoal da obra receba, tô trabalhando", "cuidado com a cachorra, chama no portão antes de entrar",
        "não tem ninguém na recepção, sobe direto", "moço entrega na lojinha de costura do lado", "pode deixar com o segurança do mercado",
        "bate palma que alguém aparece", "na oficina do Zeca, é só perguntar pelo dono", "quero para o pessoal do escritório, vem com talher",
        "se demorar me avisa que eu espero lá fora", "quando tiver perto me dá um toque no telefone", "entrega pro funcionário do caixa do posto",
        "a campainha não funciona, grita meu nome", "tem uma pessoa com deficiência aqui, sobe até a porta por favor", "chama o zelador que ele abre",
        "clínica veterinária, falar com a moça do balcão", "quero uma comida pra uma pessoa que come bem", "preciso que o entregador traga troco",
        "quarto da frente, chamar por Neide", "me liga assim que sair daí", "a gente tá com pressa, capricha",
        "minha mãe vai receber, ela é meio surda, fala alto com ela", "se não achar a casa me liga", "qualquer problema me liga", "me liga que eu desço",
        "buzina ou me liga", "entregar para a atendente Ana", "clínica sorriso, procurar a atendente", "bate palma e chama alguém",
        "quero moço uma marmita de frango", "queria moça uma marmita", "quero pessoal uma marmita grande", "ajuda a subir a caixa, moço",
        "moça me responde, vocês aceitam cartão?", "me ajuda, quanto é a entrega?", "chama a dona Maria, ela recebe", "falar com a dona Maria no portão",
    )
    private val pedidosDeGente = listOf(
        "oi, dá pra falar com alguém da loja?", "queria trocar uma ideia com o dono", "não tô entendendo nada, me põe pra falar com uma pessoa",
        "quero atendimento humano", "moça, você pode me ajudar?", "alguém pode me atender por favor", "para com esse robô e me passa pra alguém",
        "preciso falar com o gerente agora", "liga pra mim, é mais fácil", "quem é o responsável aí? quero conversar com ele", "isso é gente ou máquina?",
        "esse robô não me entende, cadê o atendente", "me transfere pra uma atendente", "quero falar com quem faz a comida",
        "tem como falar com vocês direto?", "chama uma pessoa de verdade", "qual o telefone de vocês? quero ligar", "quero reclamar do atendimento",
        "oi tem alguem ai pra me atender", "preciso de ajuda de uma pessoa", "posso falar com a cozinheira?", "eu queria falar com alguem sobre meu pedido",
        "não quero responder número, quero falar com gente", "vocês podem me ligar?", "chama a moça que me atendeu ontem", "atendente por favor",
        "quero conversar com um funcionário", "por favor alguém me responde", "cansei desse robô", "me passa o contato do dono",
        "prefiro falar por telefone", "quero tirar uma dúvida com alguém", "transfere pro atendimento", "alguém da cozinha pode me responder?",
        "pede pro gerente me ligar", "quero falar com alguém da casa", "quero falar com o dono, o motoboy foi grosso", "quero reclamar do entregador",
        "deixa eu falar com o dono, qualquer dúvida é com ele", "quero falar com um atendente, não acho o bairro", "quero falar com uma pessoa, moro na vila e não aparece",
        "quero falar com a dona, o motoboy me xingou", "chama a dona, por favor",
    )

    /** O recado de sempre da entrega segue o passo, e quem quer uma pessoa chama a casa. A falha lista todas as erradas. */
    @Test fun recadoDaEntregaSegueEQuemQuerGenteChamaACasa() {
        val passos = emCadaPasso()
        val erradas = listOf("carrinho", "endereco", "observacao").flatMap { passo ->
            recadosDaEntrega.filter { passos.getValue(passo)().diz(it).s.step == OrderStep.HANDOFF }.map { "chamou à toa | $passo | $it" } +
                pedidosDeGente.filter { passos.getValue(passo)().diz(it).s.step != OrderStep.HANDOFF }.map { "não chamou | $passo | $it" }
        }
        assertEquals("", erradas.joinToString("\n"))
    }

    /** Na observação, a casa é chamada e a frase fica no papel: volta com 0, confirma, e a cozinha lê. */
    @Test fun pedirGenteNaObservacaoNaoPerdeORecado() {
        for (fala in listOf("sem cebola, e me liga por favor", "tenho lúpus, nada cru, quero falar com uma pessoa", "caprichar no arroz e quero falar com alguém")) {
            val p = noResumoDaEntrega().diz("2", fala); chamouACasa(fala, p); assertEquals(fala, fala, p.s.pedido.observacao); assertEquals(fala, TextosDaCasa.PESSOA, p.fala)
            p.volta().diz("oi", "1"); for (vez in 1..6) if (p.s.pedido.parte != Parte.RESUMO) p.diz("1")
            assertEquals(p.fala, Parte.RESUMO, p.s.pedido.parte); assertTrue(p.fala, "\nObservação: $fala\n" in p.fala!!); assertEquals(fala, p.confirma().observacao)
        }
        // "Já paguei o outro" no papel diria que este está pago.
        val pix = noResumoDaEntrega().diz("2").apply { abertos = depoisDoPedido().abertos.map { it.copy(paymentMethod = PaymentMethod.PIX) } }.diz("já paguei o outro, quero falar com uma pessoa")
        assertEquals(OrderStep.HANDOFF, pix.s.step); assertEquals("", pix.s.pedido.observacao); assertTrue(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT) in pix.d.effects)
    }

    /** No endereço, quem dá um lugar deu o endereço, mesmo citando quem atende. */
    @Test fun lugarNoEnderecoEOEnderecoMesmoCitandoQuemAtende() {
        for (rua in listOf("Clínica Sorriso, falar com a gerente", "clínica sorriso, chamar a atendente", "Alameda das Rosas, falar com a gerente", "hospital, ala B, me liga", "salão da Rita, atendente Ana"))
            assertEquals(rua, naEntrega().diz("1", "1", rua).s.pedido.endereco)
    }

    @Test fun oRecadoDaEntregaQueCitaGenteNaoChamaACasa() {
        for (fala in listOf(
            "pode falar com o porteiro", "me liga quando chegar", "chama no interfone que eu desço", "deixa com alguém da portaria", "quando chegar grita que alguém atende",
            "avisa o entregador que o cachorro é bravo", "é pra uma pessoa só", "minha gente tá com fome", "deixa com a atendente da recepção", "leva a máquina de cartão", "vou falar com meu marido",
        )) {
            val obs = noResumoDaEntrega().diz("2", fala); assertEquals(fala, Parte.RESUMO, obs.s.pedido.parte); assertEquals(fala, fala, obs.s.pedido.observacao)
            for (passo in listOf("carrinho", "pagamento", "endereco")) assertTrue("$passo | $fala", emCadaPasso().getValue(passo)().diz(fala).s.step != OrderStep.HANDOFF)
        }
        // Com número pode ser o endereço ou o telefone dele.
        assertEquals("Rua Nova, 10, chama a gerente", naEntrega().diz("1", "1", "Rua Nova, 10, chama a gerente").s.pedido.endereco)
    }

    /** O que o robô não reconhece vai no recado do pedido em qualquer passo, ele lê isso, e a frase ensinada chama a casa. */
    @Test fun oQueORoboNaoReconheceVaiNoRecadoEmQualquerPasso() {
        val fala = "tenho lúpus, nada de verdura crua"; val vai = "Vai como recado junto com o seu pedido: \"$fala\""
        for ((passo, abre) in emCadaPasso() - "observacao" + ("menu" to { Papo("12:00").diz("oi") })) {
            val p = abre().diz(fala); assertEquals(passo, fala, p.s.pedido.observacao); assertTrue(passo, p.s.step != OrderStep.HANDOFF)
            assertTrue("$passo: ${p.fala}", (if (passo == "endereco") "Se era um recado, ele já vai com o pedido." else vai) in p.fala!!)
            if (passo != "endereco") { assertEquals("$passo conta como não entendida", 1, p.s.invalidCount); assertTrue("se a tela não sair, a próxima conta", vai in p.d.aviso!!) }
            chamouACasa(passo, p.diz("falar com a casa")); assertEquals("$passo: chamar a casa não apaga", fala, p.s.pedido.observacao)
        }
        for (passo in listOf("carrinho", "bairro", "pagamento", "resumo")) chamouACasa("três seguidas, $passo", emCadaPasso().getValue(passo)().diz(fala, "quero aquele la", fala))
    }

    /** Quem lê a mensagem primeiro: saúde, gente e dinheiro (os dois chamam a casa), a linha copiada da tela, e só o que sobrou vai no recado. */
    @Test fun guardarNoRecadoEOUltimoALer() {
        val recado = "minha avó só come coisa mole"; val passos = listOf("carrinho", "pagamento", "resumo").associateWith { emCadaPasso().getValue(it) }
        fun opcoes(p: Papo) = p.fala!!.lines().filter { OPCAO_NA_TELA.containsMatchIn(it) }
        for ((passo, abre) in passos) {
            val alergia = abre().diz("tenho alergia a leite, quero falar com alguém, quero meu dinheiro de volta, $recado")
            chamouACasa("$passo, alergia", alergia); assertTrue(alergia.fala, listOf(TextosDaCasa.ALERGIA, TextosDaCasa.PASSOU_MAL).any { it in alergia.fala!! }); assertTrue(passo, "alergia a leite" in alergia.s.pedido.observacao)
            val mal = abre().diz("passei muito mal, quero falar com alguém, quero meu dinheiro de volta"); chamouACasa("$passo, passou mal", mal); assertTrue(mal.fala, TextosDaCasa.PASSOU_MAL in mal.fala!!)
            for (fala in listOf("quero falar com alguém, quero meu dinheiro de volta, $recado", "quero falar com alguém, $recado", "quero meu dinheiro de volta, $recado")) {
                val p = abre().diz(fala); chamouACasa("$passo, $fala", p); assertEquals("$passo, $fala", TextosDaCasa.PESSOA, p.fala); assertEquals("$passo, $fala", if ("dinheiro" in fala) "" else fala, p.s.pedido.observacao)
            }
            val linhas = opcoes(abre()); assertTrue("$passo: $linhas", linhas.size >= 3)
            for (linha in linhas.filter { "Confirmar" !in it }) {
                val copia = abre().diz(linha); val numero = abre().diz(OPCAO_NA_TELA.find(linha)!!.groupValues[1])
                assertEquals("$passo, $linha", numero.d.reply, copia.d.reply); assertEquals("$passo, $linha", numero.s.pedido, copia.s.pedido); assertEquals("$passo, $linha", "", copia.s.pedido.observacao)
            }
            for ((outro, abreOutro) in passos - passo) for (linha in opcoes(abreOutro()) - linhas.toSet()) assertEquals("$passo, linha de $outro: $linha", "", abre().diz(linha).s.pedido.observacao)
            val sobrou = abre().diz("*$recado*"); assertEquals(passo, recado, sobrou.s.pedido.observacao); assertTrue(sobrou.fala, TextosDaCasa.vaiComoRecado(recado) in sobrou.fala!!); assertTrue(passo, sobrou.d.effects.isEmpty())
            val saida = Estilo.naSaida(sobrou.fala!!); assertTrue(saida, TextosDaCasa.vaiComoRecado(recado) in saida); assertEquals(saida, emptyList<String>(), Estilo.EMOJIS.filter { it in saida })
        }
    }

    /** No fim do trecho que fala de dinheiro. O texto do cliente nunca é cortado. */
    private val MARCA = " (pagamento: a casa confere)"
    /** Cada caso que falha entra na lista, e o teste conta todos no fim. */
    private val falhou = mutableListOf<String>()
    private fun tenta(caso: () -> Unit) { try { caso() } catch (e: Throwable) { falhou += e.message ?: "$e" } }
    @org.junit.After fun contaOQueFalhou() = assertEquals("falharam ${falhou.size}", "", falhou.joinToString("\n"))

    /** Os passos em que uma frase solta vai no recado. No endereço, ela aparece também na conferência. */
    private fun ondeGuarda() = emCadaPasso() - listOf("observacao", "quantidade", "igual a ultima vez")
    private fun guarda(falas: List<String>, onde: Map<String, () -> Papo> = ondeGuarda()) {
        for ((passo, abre) in onde) for (fala in falas) tenta { val p = abre().diz(fala); assertEquals("$passo | $fala | ${p.fala}", fala, p.s.pedido.observacao) }
    }
    private fun naoGuarda(falas: List<String>, onde: Map<String, () -> Papo> = ondeGuarda()) {
        for ((passo, abre) in onde) for (fala in falas) tenta { val p = abre().diz(fala); assertEquals("$passo | $fala", "", p.s.pedido.observacao); assertFalse("$passo | $fala | ${p.fala}", "Vai como recado" in p.fala!! || "Se era um recado" in p.fala!!) }
    }

    @Test fun soCumprimentoNaoVaiAoPapelEOQueVemComEleVai() {
        naoGuarda(listOf("boa tarde minha gente", "feliz ano novo pra toda a equipe", "bom domingo pra vcs", "boa noite, obrigada viu", "um feliz natal pra todos aí"))
        guarda(listOf("boa noite, feijão com pouco caldo", "bom dia, capricha na salada", "oi moça, hoje é aniversário da minha mãe", "boa tarde, o molho separado", "feliz natal, manda bastante guardanapo"))
        val p = Papo("13:50").diz("oi", "boa tarde minha gente"); assertEquals("", p.s.pedido.observacao); assertEquals("no menu não conta como erro", 0, p.s.invalidCount)
        // "Chefe" e "patrão" também são jeito de chamar: agradecer não toca.
        for ((passo, abre) in ondeGuarda()) for (fala in listOf("obrigado chefe", "valeu patrão")) tenta { val q = abre().diz(fala); assertTrue("$passo | $fala", q.s.step != OrderStep.HANDOFF); assertEquals("$passo | $fala", "", q.s.pedido.observacao) }
    }
    @Test fun dinheiroNaoVaiAoPapelEDividirAComidaVai() {
        naoGuarda(listOf("racha a conta em três", "quero parcelar isso", "me passa o pix aí", "vou acertar em dinheiro", "divide o valor em duas vezes"))
        guarda(listOf("divide a marmita em dois potinhos", "o molho em duas vasilhas", "separa o feijão em outro copo", "corta o bife em quatro", "parte a carne em pedacinhos"), ondeGuarda() - listOf("bairro", "confere o endereco"))
        guarda(listOf("divide em duas embalagens", "a chave do portão fica com o porteiro"), ondeGuarda().filterKeys { it in listOf("carrinho", "pagamento", "resumo") })
        // A restrição vale mais que o dinheiro, com as palavras de quem não come.
        for ((passo, abre) in ondeGuarda().filterKeys { it in listOf("carrinho", "pagamento", "resumo") }) for (fala in listOf("pago no pix, e não como carne vermelha", "vou pagar em dinheiro, nada de porco", "parcela pra mim, evito glúten", "no cartão, sou vegana", "minha sogra tem crohn e já paguei o pix")) tenta {
            val p = abre().diz(fala); assertEquals("$passo | $fala | ${p.fala}", fala + MARCA, p.s.pedido.observacao)
        }
    }
    @Test fun oCargoComGentilezaChamaACasaEQuemFalaDeleNao() {
        val chama = listOf("a gerente está por aí", "bom dia, o responsável por favor", "o proprietário por gentileza", "alguém da loja, por favor", "o patrão se encontra")
        for ((passo, abre) in ondeGuarda() + ("menu" to { Papo("13:50").diz("oi") })) for (fala in chama) tenta { val p = abre().diz(fala); chamouACasa("$passo | $fala", p); assertEquals("$passo | $fala", "", p.s.pedido.observacao) }
        guarda(listOf("o dono é meu primo", "a gerente já me conhece", "o patrão gosta bem passado", "a dona do salão recebe pra mim", "alguém da família vai descer"), ondeGuarda() - listOf("bairro", "endereco", "confere o endereco", "receber"))
        for (fala in listOf("o chefe tá aí?", "o gerente por favor", "o dono ta ai")) tenta { chamouACasa(fala, ondeGuarda().getValue("resumo")().diz(fala)) }
        guarda(listOf("o dono é meu amigo"), ondeGuarda().filterKeys { it in listOf("carrinho", "pagamento", "resumo") })
        // A restrição dita junto do pedido de gente vai também ao papel.
        for (passo in listOf("carrinho", "pagamento", "resumo")) tenta { val p = ondeGuarda().getValue(passo)().diz("chama o dono, tenho doença renal"); chamouACasa(passo, p); assertEquals(passo, "chama o dono, tenho doença renal", p.s.pedido.observacao) }
    }
    /** O pior erro das regras acima: comer uma restrição. Ou vai ao papel, ou a casa é chamada e ele lê que não foi anotada. */
    @Test fun restricaoComCumprimentoDinheiroGenteOuTrocaNuncaSome() {
        val falas = listOf(
            "boa noite, sou celíaca", "oi gente, meu neto tem refluxo", "feliz natal, minha avó só come papinha", "bom dia, nada de pimenta que me ataca a gastrite", "boa tarde, o vô é diabético",
            "pago no pix, minha sogra tem crohn", "racha a conta em dois e nada de glúten pra mim", "vou pagar em dinheiro, meu pai não pode sal", "manda a chave, e é sem açúcar por causa do diabetes", "parcela em 2x, tenho intolerância a leite",
            "o gerente por favor, meu filho é alérgico a ovo", "chama o dono, tenho doença renal", "me liga, minha mãe engasga com pedaço grande", "quero falar com alguém, sou transplantada", "moça me ajuda, meu bebê vai comer junto",
            "na verdade são três marmitas, uma sem lactose", "troca a coca por suco, minha tia é hipertensa", "aumenta pra 3 marmitas, uma é de quem tem gota", "tira o refrigerante que meu marido fez bariátrica", "muda pra G sem leite",
        )
        val sumiram = mutableListOf<String>(); val semPapel = mutableListOf<String>(); val soChamou = mutableListOf<String>()
        for ((passo, abre) in emCadaPasso() - listOf("quantidade", "igual a ultima vez") + ("menu" to { Papo("13:50").diz("oi") })) for (fala in falas) {
            val p = abre().diz(fala); if (fala in p.s.pedido.observacao) continue
            if (passo == "menu" && p.s.step == OrderStep.HANDOFF) { soChamou += fala; continue }
            if (p.s.step == OrderStep.HANDOFF && "Não anotei" in p.fala!!) semPapel += "$passo | $fala" else sumiram += "$passo | $fala | ${p.s.step} | ${p.s.pedido.observacao} | ${p.fala}"
        }
        // O pedido de gente já chama a casa na hora, e ela pergunta.
        assertEquals("no menu, sem papel", "me liga, minha mãe engasga com pedaço grande", soChamou.joinToString("\n"))
        assertEquals("sumiram ${sumiram.size}, só avisadas: $semPapel", "", sumiram.joinToString("\n"))
    }
    @Test fun barrigaRoncandoNaoLeO192EBarrigaRuimLe() {
        for (fala in listOf("minha barriga já tá roncando de novo", "meu estômago agradece essa delícia")) for (p in listOf(entregueHa(60), depoisDoPedido())) tenta { assertFalse("$fala | ${p.diz(fala).fala}", "192" in p.fala.orEmpty()) }
        for (fala in listOf("a comida tava ótima mas minha barriga virou", "tô com fome mas minha barriga tá estranha")) tenta { assertTrue(fala, "192" in entregueHa(60).diz(fala).fala.orEmpty()) }
        for (fala in listOf("tava uma delícia, mas minha barriga não gostou", "a comida é maravilhosa e minha barriga virou um nó")) tenta { assertEquals(fala, TextosDaCasa.PASSOU_MAL, entregueHa(60).diz(fala).fala) }
    }
    @Test fun queixaDePedidoAntigoNaoVaiParaUmPedidoQueNaoExiste() {
        val queixas = listOf("não mandaram o talher", "chegou sem o refri", "veio sem guardanapo", "não mandaram o canudo", "a tampa do pote veio solta", "esqueceram o guardanapo", "o caldo entornou na sacola", "chegou tudo revirado")
        for (fala in queixas) tenta {
            for ((onde, p) in listOf("entregue há 5 h" to entregueHa(300).diz("oi"), "sem pedido" to Papo("13:50").diz("oi"))) {
                p.diz(fala); assertEquals("$onde | $fala", "", p.s.pedido.observacao); assertFalse("$onde | $fala | ${p.fala}", "Vai como recado" in p.fala!!); assertTrue("$onde | $fala | ${p.fala}", "falar com a casa" in p.fala!! || p.s.step == OrderStep.HANDOFF)
            }
        }
        // O que é do próximo pedido continua indo, e a restrição dita junto também.
        for (fala in listOf("capricha no molho hoje", "meu sogro só come coisa mole", "arroz bem soltinho por favor", "dessa vez põe o molho separado", "da última vez veio com cebola, manda sem cebola")) tenta { val p = entregueHa(300).diz("oi", fala); assertEquals("$fala | ${p.fala}", fala, p.s.pedido.observacao) }
        assertEquals("o obstetra falou pra evitar peixe cru", Papo("13:50").diz("oi", "o obstetra falou pra evitar peixe cru").s.pedido.observacao)
        // Quem escolhe o tamanho da primeira marmita também tem o carrinho vazio.
        val primeira = Papo("13:50").diz("oi", "1", "1"); assertTrue(primeira.s.pedido.montagem.carrinho.isEmpty()); assertEquals("tenho gastrite", primeira.diz("tenho gastrite").s.pedido.observacao)
        val comItem = emCadaPasso().getValue("resumo")().diz("não mandaram o canudo"); assertTrue(comItem.fala, comItem.s.step == OrderStep.HANDOFF || comItem.s.pedido.observacao == "não mandaram o canudo")
    }
    @Test fun quemAchaQueConfirmouNaoConfirma() {
        for (fala in listOf("confirmado pode fazer", "pode preparar", "fechou então", "bora", "tá certo", "manda ver")) tenta {
            val p = ondeGuarda().getValue("resumo")().diz(fala); assertEquals("$fala | ${p.fala}", OrderStep.PEDIDO, p.s.step); assertEquals(fala, Parte.RESUMO, p.s.pedido.parte)
            assertEquals(fala, "", p.s.pedido.observacao); assertTrue("$fala | ${p.fala}", "Para confirmar, mande 1." in p.fala!!)
        }
    }
    /** No papel, a comida que ele escreveu apareceria sem a conta cobrar, e ele acharia que pediu. */
    @Test fun pedidoEscritoNaoViraRecado() {
        val passos = ondeGuarda().filterKeys { it !in listOf("bairro", "endereco", "confere o endereco") } + ("menu" to { Papo("13:50").diz("oi") }) + ("escolhendo o prato" to { Papo("13:50").diz("oi", "1") })
        for ((passo, abre) in passos) for (fala in listOf("quero uma pequena de bife", "meia dúzia de marmitas pra galera aqui", "me vê três marmitas grandes de frango", "marmita grande de bife com ovo", "manda uma dúzia de guaraná pro pessoal")) tenta {
            val p = abre().diz(fala); assertEquals("$passo | $fala | ${p.fala}", "", p.s.pedido.observacao); assertFalse("$passo | $fala | ${p.fala}", "Vai como recado" in p.fala!!)
            assertTrue("$passo | $fala | ${p.fala}", listOf("Ainda não anotei", "Para mudar o pedido", "pelos números", "resumo").any { it in p.fala!! })
        }
        guarda(listOf("capricha no feijão", "manda bastante farofa", "as duas marmitas são pro vizinho", "o bife bem passado", "arroz só um tiquinho"), ondeGuarda().filterKeys { it in listOf("carrinho", "pagamento", "resumo") })
        // Com restrição, vai ao papel e ele lê que a comida ainda não foi pedida.
        for ((passo, abre) in passos) for (fala in listOf("uma pequena de bife pra minha vó que tem lúpus", "marmita grande de frango pra quem fez bariátrica", "me vê duas marmitas, minha avó opera amanhã")) tenta {
            val p = abre().diz(fala); assertEquals("$passo | $fala | ${p.fala}", fala, p.s.pedido.observacao); assertTrue("$passo | $fala | ${p.fala}", TextosDaCasa.FALTA_PEDIR in p.fala!! || "Para mudar o pedido" in p.fala!!)
        }
    }
    /** "Rua das Flores, 120, sem cebola, troco pra 100" derrubava o turno: a casa era chamada, e o pedido parava. */
    @Test fun restricaoETrocoNoEnderecoNaoDerrubamAConversa() {
        for (fala in listOf("Rua das Flores, 120, sem cebola, troco pra 100", "sem cebola, troco pra 100", "Rua das Flores, 120, tenho lúpus, troco pra 100", "nada de porco, troco pra 100")) tenta {
            val p = emCadaPasso().getValue("endereco")().diz(fala)
            assertEquals("$fala | ${p.fala}", Parte.CONFERE_ENDERECO, p.s.pedido.parte); assertEquals(fala + MARCA, p.s.pedido.observacao); assertTrue(p.fala, "troco não ficou anotado" in p.fala!!)
        }
    }

    /** Nenhum passo pode cair, seja o que for que ele escreva junto. */
    @Test fun nenhumPassoCaiComRestricaoEDinheiroJuntos() {
        val comeco = listOf("", "Rua das Flores, 120, ", "2 marmitas ", "bom dia, ", "da última vez veio frio, ")
        val restricao = listOf("sem cebola", "tenho gastrite", "minha sogra tem crohn", "sou alérgica a camarão", "nada de porco", "passei mal")
        val fim = listOf("", ", troco pra 100", ", preciso de troco", ", já paguei", ", metade no pix e metade em dinheiro", ", manda a chave", ", entrega amanhã", ", vou buscar", "?", ", cancela", ", quero falar com alguém")
        for ((passo, abre) in emCadaPasso()) {
            // Abre uma vez só por passo: a conversa volta ao mesmo ponto antes de cada frase.
            val p = abre(); val ali = p.s
            for (c in comeco) for (r in restricao) for (f in fim) {
                val fala = c + r + f; p.s = ali
                try { assertTrue("$passo | $fala | sem resposta", !p.diz(fala).fala.isNullOrBlank()) } catch (e: Throwable) { falhou += "$passo | $fala | $e" }
            }
        }
    }

    private fun noFechamento() = ondeGuarda().filterKeys { it in listOf("carrinho", "pagamento", "troco", "resumo") }
    @Test fun dinheiroQueNaoBateuNaoViraRecadoNemPagamentoDividido() {
        naoGuarda(listOf("traz a maquininha", "esqueceu a maquininha", "no picpay", "devolve minha grana", "me devolve", "quero o resto de volta", "debitou da minha conta", "o banco debitou e nada", "tiraram 30 da minha conta", "dei 100 e voltou 20", "era 40 e cobraram 50", "passou 50 e era 40",
            "o motoboy veio sem maquininha", "quero reembolso", "cobraram a taxa e eu fui buscar", "meu banco bloqueou", "passaram 80 e era 60"), noFechamento())
        for (fala in listOf("traz a maquininha", "esqueceu a maquininha", "vou dar uma de 100", "levo uma de 50", "leva a maquininha por favor", "te dou uma de cem")) tenta {
            val p = ondeGuarda().getValue("troco")().diz(fala); assertEquals("$fala | ${p.fala}", Parte.TROCO, p.s.pedido.parte); assertEquals(fala, "", p.s.pedido.observacao)
        }
        guarda(listOf("a chave do portão tá com o vizinho", "devolvo o pote depois", "põe o molho no pote de vidro", "foi caprichado da outra vez, faz igual", "passa a carne no ponto pra mais"), noFechamento())
    }
    @Test fun restricaoJuntoDeDinheiroFazAsDuasCoisas() {
        for ((passo, abre) in noFechamento() + ("menu" to { Papo("13:50").diz("oi") })) for (fala in listOf("sem cebola e já paguei", "já fiz o pix, minha filha não come pimenta", "sem lactose, o pagamento já foi")) tenta {
            val p = abre().diz(fala); chamouACasa("$passo | $fala", p); assertEquals("$passo | $fala | ${p.fala}", fala + MARCA, p.s.pedido.observacao)
        }
        for ((fala, recado) in listOf("Sem cebola, troco pra 100" to "Sem cebola", "troco pra 100, sem pimenta" to "sem pimenta", "bem passado, troco pra 100" to "bem passado")) tenta {
            val p = ondeGuarda().getValue("troco")().diz(fala); assertEquals("$fala | ${p.fala}", recado, p.s.pedido.observacao); assertEquals("$fala | ${p.fala}", Parte.RESUMO, p.s.pedido.parte)
            assertEquals(fala, 10_000L, p.s.pedido.trocoCents); assertTrue("$fala | ${p.fala}", "Vai como recado" in p.fala!!)
        }
        // A maquininha no papel dividiria a conta, e a pergunta do troco sumiria.
        for (fala in listOf("sem cebola e traz a maquininha", "tenho lúpus, leva a maquininha")) tenta {
            val p = ondeGuarda().getValue("troco")().diz(fala); assertEquals("$fala | ${p.fala}", Parte.TROCO, p.s.pedido.parte); assertEquals(fala + MARCA, p.s.pedido.observacao); assertTrue(p.fala, "Troco" in p.fala!!)
        }
    }
    @Test fun chaveQueFalhouChamaACasa() {
        for ((passo, abre) in noFechamento()) for (fala in listOf("já mandei, manda a chave de novo", "manda a chave de novo que deu erro", "mandei pra chave errada", "a chave tá dando erro", "paguei e a chave sumiu, manda outra", "essa chave não vai")) tenta {
            val p = abre().diz(fala); chamouACasa("$passo | $fala", p); assertEquals("$passo | $fala", "", p.s.pedido.observacao)
        }
        for ((passo, abre) in noFechamento()) for (fala in listOf("manda a chave de novo", "qual a chave?", "a chave do portão não abre direito, toca o interfone")) tenta { val p = abre().diz(fala); assertTrue("$passo | $fala | ${p.fala}", p.s.step == OrderStep.PEDIDO) }
    }
    private fun quemPedeEPassos() = ondeGuarda().filterKeys { it in listOf("carrinho", "lista", "pagamento", "troco", "resumo") } + ("menu" to { Papo("13:50").diz("oi") })
    @Test fun quemSePresentaOuTemPressaNaoContaRestricao() {
        for ((passo, abre) in quemPedeEPassos()) for (fala in listOf("oi, sou a Ana, quero 2 marmitas", "tenho fome, quero uma marmita", "quero uma marmita pra minha filha", "já paguei, tenho o comprovante", "já paguei, não posso esperar", "já fiz o pix, sou a Ana")) tenta {
            val p = abre().diz(fala); assertEquals("$passo | $fala | ${p.fala}", "", p.s.pedido.observacao)
        }
        for (passo in listOf("carrinho", "pagamento", "troco", "resumo")) for (fala in listOf("já fiz o pix, sou a Ana", "já fiz o pix, sou Ana", "já paguei, não posso esperar", "já paguei, tenho o comprovante")) tenta { chamouACasa("$passo | $fala", ondeGuarda().getValue(passo)().diz(fala)) }
        // As mesmas palavras, com restrição de verdade.
        for ((passo, abre) in quemPedeEPassos()) for (fala in listOf("sou a Ana, tenho alergia a camarão", "sou celíaca", "não posso com pimenta")) tenta { val p = abre().diz(fala); assertTrue("$passo | $fala | ${p.fala}", fala in p.s.pedido.observacao) }
    }
    @Test fun trocarOBifeBemPassadoEnsinaOCaminho() {
        for (passo in listOf("carrinho", "resumo")) tenta { val p = ondeGuarda().getValue(passo)().diz("troca o bife bem passado por frango"); assertEquals("$passo | ${p.fala}", "", p.s.pedido.observacao); assertTrue("$passo | ${p.fala}", "Para mudar o pedido" in p.fala!!) }
    }
    @Test fun jaFizOPedidoMandaAChaveContinuaNoPedido() {
        for (passo in listOf("pagamento", "resumo")) for (fala in listOf("já fiz o pedido, me manda a chave", "já fiz o pedido, qual a chave pix?", "já mandei o endereço, manda a chave", "já enviei o endereço, pode mandar o qr code", "já fiz tudo, manda a chave")) tenta {
            val so = ondeGuarda().getValue(passo)().diz("manda a chave"); val p = ondeGuarda().getValue(passo)().diz(fala); assertEquals("$passo | $fala", OrderStep.PEDIDO, p.s.step); assertEquals("$passo | $fala", so.fala, p.fala); assertEquals("$passo | $fala", "", p.s.pedido.observacao)
        }
        tenta { val p = ondeGuarda().getValue("resumo")().diz("a chave do condomínio não abre"); assertEquals(p.fala, "a chave do condomínio não abre", p.s.pedido.observacao) }
    }
    @Test fun trocoQueNaoCobreJuntoDeUmRecado() {
        // Troco que não cobre a conta: o recado vai, e a pergunta volta com o aviso de sempre.
        val so = ondeGuarda().getValue("troco")().diz("1"); val p = ondeGuarda().getValue("troco")().diz("sem cebola, troco pra 1")
        assertEquals("sem cebola", p.s.pedido.observacao); assertEquals(Parte.TROCO, p.s.pedido.parte); assertEquals(null, p.s.pedido.trocoCents); assertTrue("${p.fala} | ${so.fala}", so.fala!!.lineSequence().first() in p.fala!!)
    }
    /** Cortar o dinheiro de dentro da frase já deixou o camarão fora do papel: a frase vai inteira, e a casa confere o pagamento. */
    @Test fun aFraseComDinheiroVaiInteiraEComAMarca() {
        val passos = noFechamento() + ("menu" to { Papo("13:50").diz("oi") })
        val alimentos = mapOf("tenho alergia a amendoim e camarão pago no pix" to listOf("amendoim", "camarão"), "alergia a ovo e camarão troco pra 100" to listOf("ovo", "camarão"), "tenho alergia, já paguei pra tirar o camarão" to listOf("camarão"),
            "não posso com leite e queijo já fiz o pix" to listOf("leite", "queijo"), "sem cebola, tomate e pimentão pago no pix" to listOf("cebola", "tomate", "pimentão"))
        for ((passo, abre) in passos) for ((fala, todos) in alimentos) tenta {
            val p = abre().diz(fala); val papel = p.s.pedido.observacao; assertTrue("$passo | $fala | $papel | ${p.fala}", todos.all { it in papel }); assertTrue("$passo | $fala | $papel", papel == fala + MARCA || (papel == "alergia a ovo e camarão" && "troco" in fala))
        }
        for ((passo, abre) in passos) for (fala in listOf("sem cebola traz a maquininha", "sou vegana traz a maquininha", "sou celíaca pago no cartão", "sou vegana já transferi", "não como cebola já depositei", "minha filha não come pimenta o pix já foi", 
            "pago no pix minha sogra tem crohn", "minha filha não come pimenta e já pagou")) tenta { val p = abre().diz(fala); assertEquals("$passo | $fala | ${p.fala}", fala + MARCA, p.s.pedido.observacao) }
        for ((passo, abre) in passos) for (fala in listOf("metade sem cebola", "as duas sem cebola, metade sem pimenta", "não como porco manda a chave")) tenta { val p = abre().diz(fala); assertTrue("$passo | $fala | ${p.s.pedido.observacao} | ${p.fala}", p.s.pedido.observacao.startsWith(fala)) }
        for ((passo, abre) in passos) for (fala in listOf("sem cebola", "minha sogra tem crohn", "sou celíaca")) tenta { assertEquals("$passo | $fala", fala, abre().diz(fala).s.pedido.observacao) }
        // Quem paga não é quem come.
        for ((passo, abre) in passos) for (fala in listOf("meu filho já pagou", "minha filha fez o pix", "meu filho já transferiu", "minha neta pagou agora", "meu filho vai pagar no cartão", "minha filha leva a maquininha")) tenta { val p = abre().diz(fala); assertEquals("$passo | $fala | ${p.fala}", "", p.s.pedido.observacao) }
    }
    @Test fun aMarcaNaoMudaComoSePagaEADivisaoDitaMuda() {
        for (fala in listOf("sem cebola traz a maquininha", "sou vegana traz a maquininha", "sem cebola; traz a maquininha")) tenta {
            val p = ondeGuarda().getValue("troco")().diz(fala); assertEquals(fala, fala.replace(";", ",") + MARCA, p.s.pedido.observacao); assertEquals("$fala | ${p.fala}", Parte.TROCO, p.s.pedido.parte); assertTrue(p.fala, "Troco" in p.fala!!)
            assertFalse(fala, com.barberflow.app.cardapio.divideAConta(p.s.pedido))
        }
        // O complemento da alergia entra no mesmo trecho, e a marca fica no fim.
        tenta { val p = ondeGuarda().getValue("troco")().diz("tenho alergia a ovo, traz a maquininha"); val junto = requireNotNull(p.complemento("amendoim")); assertEquals("só o recado muda", p.s.pedido.copy(observacao = "tenho alergia a ovo, traz a maquininha, amendoim" + MARCA), junto); assertFalse(com.barberflow.app.cardapio.divideAConta(junto)) }
        for (passo in listOf("carrinho", "resumo")) tenta {
            val fala = "sem cebola, metade no pix e metade em dinheiro"; val p = ondeGuarda().getValue(passo)().diz(fala)
            assertEquals("$passo | ${p.fala}", fala + MARCA, p.s.pedido.observacao); assertTrue(passo, com.barberflow.app.cardapio.divideAConta(p.s.pedido))
        }
        // Fora da pergunta do troco, ele sabe que o valor não ficou anotado.
        tenta { val p = ondeGuarda().getValue("carrinho")().diz("sem cebola, troco pra 100"); assertEquals("sem cebola, troco pra 100" + MARCA, p.s.pedido.observacao); assertTrue(p.fala, "troco não ficou anotado" in p.fala!!) }
        tenta { val p = Papo("13:50").diz("oi", "da última vez veio sem pimenta, minha vó tem refluxo"); assertEquals(p.fala, "da última vez veio sem pimenta, minha vó tem refluxo", p.s.pedido.observacao) }
        for (fala in listOf("da última vez veio sem pimenta minha vó tem refluxo", "minha vó também tem crohn", "meu irmão mais novo tem lúpus")) tenta { assertEquals(fala, Papo("13:50").diz("oi", fala).s.pedido.observacao) }
        // A queixa do que já veio não vai ao papel do próximo.
        for (fala in listOf("veio sem talher", "chegou sem o refri", "da última vez veio frio")) tenta { assertEquals(fala, "", Papo("13:50").diz("oi", fala).s.pedido.observacao) }
        for ((passo, abre) in noFechamento()) tenta { for (fala in listOf("já paguei, deixa na portaria", "já paguei, deixa na porta", "pago no pix, pode deixar com o vizinho")) { val p = abre().diz(fala); assertEquals("$passo | $fala | ${p.fala}", fala + MARCA, p.s.pedido.observacao) } }
        tenta { chamouACasa("foto", ondeGuarda().getValue("pagamento")().diz("já mandei a foto do pix, manda a chave de novo")) }
    }
    @Test fun oRecadoGuardadoChegaACozinhaESoSaiQuandoDeve() {
        val fala = "minha avó só come coisa mole"
        val p = Papo("13:50").diz("oi", fala, "1", "1", "2", "1", "1", "pronto", "1", "1", "1", "Rua das Flores, 120", "1", "1")
        assertEquals(p.fala, Parte.RESUMO, p.s.pedido.parte); assertTrue(p.fala, "\nObservação: $fala\n" in p.fala!!); assertEquals(fala, p.confirma().observacao)
        // "0" e voltar não mexem nele. Cancelar antes de confirmar leva o comum e deixa a alergia.
        val volta = noResumoDaEntrega().diz(fala, "0"); assertEquals(fala, volta.s.pedido.observacao)
        val cancela = noResumoDaEntrega().diz(fala, "cancelar"); assertEquals("", cancela.s.pedido.observacao)
        val comAlergia = noResumoDaEntrega().diz(fala, "tenho alergia a leite").volta().diz("oi", "1", "cancelar"); assertEquals("tenho alergia a leite", comAlergia.s.pedido.observacao)
        // Duas horas parado, com e sem item no carrinho.
        for (parado in listOf(noResumoDaEntrega().diz(fala), Papo("13:50").diz("oi", fala))) { assertEquals(fala, parado.s.pedido.observacao); parado.venceu = true; parado.diz("oi"); assertEquals("", parado.s.pedido.observacao) }
        assertEquals("ele pode tirar", "", noResumoDaEntrega().diz(fala, "2", "1").s.pedido.observacao)
    }

    /** O pedido escrito no lugar do nome vai só neste pedido: quem some, cancela ou volta depois não o encontra de novo. */
    @Test fun oQueFoiEscritoAntesDoNomeNaoSobraParaOutroPedido() {
        val f = "quero uma marmita sem cebola"
        fun antes() = Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("oi", f).also { assertEquals(it.fala, listOf(f), it.s.frasesAntesDoNome); assertEquals("", it.s.pedido.observacao) }
        val nada = Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("oi", "Ana Paula")
        val some = antes(); some.venceu = true; some.diz("oi"); some.venceu = false
        assertEquals(some.fala, emptyList<String>(), some.s.frasesAntesDoNome); assertEquals(nada.fala, some.diz("Ana Paula").fala)
        val cancela = antes().diz("cancelar"); assertEquals(cancela.fala, emptyList<String>(), cancela.s.frasesAntesDoNome); assertEquals(nada.fala, cancela.diz("Ana Paula").fala)
        val errou = antes().diz("123", "Ana Paula"); assertTrue("errar o nome não perde a frase: ${errou.fala}", "Marmita" in errou.fala!! && errou.fala != nada.fala)
        val p = antes().diz("Ana Paula"); assertEquals(emptyList<String>(), p.s.frasesAntesDoNome)
        assertEquals("daqui em diante é o pedido de quem escreveu no menu", Papo("12:00").diz("oi", f).s.pedido, p.s.pedido)
        val depois = Papo("12:00").apply { s = p.s.copy(step = OrderStep.COMPLETE) }.diz("oi"); assertEquals(depois.fala, "", depois.s.pedido.observacao); assertEquals(emptyList<String>(), depois.s.frasesAntesDoNome)
    }

    /** O "1" que chega antes do resumo com a observação sair não confirma. */
    @Test fun oUmNaoConfirmaAntesDeEleLerOResumoNovo() {
        val p = noResumoDaEntrega().diz("tenho lúpus"); assertTrue(p.d.menuRebuilt); p.naoSaiu = true
        p.diz("1"); assertEquals(Parte.RESUMO, p.s.pedido.parte); assertEquals(OrderStep.PEDIDO, p.s.step); assertEquals("tenho lúpus", p.s.pedido.observacao)
        p.naoSaiu = false; assertEquals("tenho lúpus", p.confirma().observacao)
    }

    /** Com pedido na casa ou entregue há pouco, a frase no menu pode ser dele: não entra calada no próximo. */
    @Test fun noMenuComOutroPedidoAFraseNaoEntraNoProximo() {
        val p = depoisDoPedido().diz("0", "minha avó só come coisa mole"); assertEquals("", p.s.pedido.observacao)
    }

    /** Chamou por saúde montando, vai ao papel, cite ou não a comida. Dinheiro sem comida é que fica de fora, e ele lê isso. */
    @Test fun oQueChamaPorSaudeMontandoVaiAoPapelTambemSemCitarComida() {
        for (fala in listOf("vovó não consegue mastigar direito, engasga fácil", "meu tio engasga com qualquer pedaço grande", "minha irmã desmaia se ficar sem comer")) for (passo in listOf("carrinho", "endereco", "pagamento", "resumo")) {
            val p = emCadaPasso().getValue(passo)(); val rua = p.s.pedido.endereco; chamouACasa("$passo | $fala", p.diz(fala)); assertEquals("$passo | $fala", fala, p.s.pedido.observacao); assertEquals(rua, p.s.pedido.endereco)
        }
        for (passo in listOf("lista", "carrinho", "resumo")) {
            val p = emCadaPasso().getValue(passo)().diz("passei mal da outra vez, a Maria paga em dinheiro"); chamouACasa(passo, p); assertEquals(passo, "", p.s.pedido.observacao)
            assertTrue("$passo: ${p.fala}", p.fala!!.startsWith("Não anotei esse recado. ${TextosDaCasa.PASSOU_MAL}"))
        }
    }

    /** A casa lê "passou mal" pela palavra do corpo; quem escreveu lê do SAMU junto, qualquer que seja a regra que chamou. */
    @Test fun quemACasaLeQuePassouMalLeDoSamu() {
        val doente = listOf("desde que almoçamos aí minha mãe não segura nada no estômago", "minha barriga não é mais a mesma depois de domingo", "o estômago dele não tá aceitando nem água")
        for (fala in doente) {
            assertTrue(fala, AssuntoGrave.PASSOU_MAL in assuntosGraves(normalizeCommand(fala)))
            val p = entregueHa(60).diz(fala); chamouACasa(fala, p); assertEquals(fala, TextosDaCasa.PASSOU_MAL, p.fala)
        }
        for (fala in listOf("camarão sempre me dá coceira", "a sacola veio rasgada")) assertFalse(fala, "192" in entregueHa(60).diz(fala).fala!!)
    }
    private fun entregueHa(minutos: Long) = Papo("12:00").apply { entregue = AdegaTestFixture.sampleOrder(orderNumber = 31, status = OrderStatus.DELIVERED, createdAt = MEIO_DIA - 9_000_000L).copy(deliveredAt = MEIO_DIA - minutos * 60_000L) }

    /** "Sem cebola" que veio na frase do dinheiro não ficou no pedido, e ele precisa saber. */
    @Test fun dinheiroDeVoltaNaObservacaoDizQueNaoAnotou() {
        for (fala in listOf("sem cebola, quero meu dinheiro de volta", "bem passado, e cadê meu troco de ontem que não voltou")) {
            val p = emCadaPasso().getValue("observacao")().diz(fala); chamouACasa(fala, p); assertEquals(fala, "", p.s.pedido.observacao); assertTrue("$fala: ${p.fala}", p.fala!!.startsWith("Não anotei esse recado. Já avisei a casa."))
        }
        assertEquals(TextosDaCasa.PESSOA, emCadaPasso().getValue("resumo")().diz("quero meu dinheiro de volta").fala)
    }

    @Test fun reconhecidaContinuaChamandoEVaiAoPapelENaoViraRua() {
        for (fala in listOf("se tiver amendoim ele morre, serio", "alguma coisa ai tem soja? me faz muito mal")) for (passo in listOf("carrinho", "endereco", "resumo")) {
            val p = emCadaPasso().getValue(passo)(); val rua = p.s.pedido.endereco; chamouACasa("$passo | $fala", p.diz(fala)); assertEquals("$passo | $fala", fala, p.s.pedido.observacao); assertEquals(rua, p.s.pedido.endereco)
        }
        for (fala in listOf("tira a coca", "ja paguei o outro", "sim, pode mandar")) for (passo in listOf("carrinho", "endereco", "pagamento", "resumo")) assertEquals("$passo | $fala", "", emCadaPasso().getValue(passo)().diz(fala).s.pedido.observacao)
    }

    /** Quem conta a alergia antes de escolher a comida não pode mandar um pedido sem ela. */
    @Test fun alergiaDitaAntesDoPrimeiroItemVaiNoPedidoQueEleMontar() {
        val fala = "sou alérgica a camarão"; val nova = AdegaTestFixture.newCustomer()
        val antes = mapOf(
            "primeira mensagem" to { Papo("13:50") }, "nome" to { Papo("13:50", cliente = nova).diz("oi") }, "menu" to { Papo("13:50").diz("oi") },
            "lista" to { Papo("13:50").diz("oi", "1") }, "fechada" to { Papo("20:00").diz("oi") },
        )
        for ((onde, abre) in antes) {
            val p = abre().diz(fala); chamouACasa(onde, p); assertEquals(onde, fala, p.s.pedido.observacao); assertEquals(onde, TextosDaCasa.ALERGIA, p.fala)
            assertTrue(onde, p.s.pedido.montagem.carrinho.isEmpty()); assertEquals("$onde: só na lista havia pedido", onde == "lista", p.s.emMontagem)
            assertFalse("$onde: ${p.fala}", "confirmado" in p.fala!!)
            // A observação sozinha não é pedido: o menu não oferece continuar, e "fechado" não diz que guardou.
            p.volta(); p.hora = "13:50"; p.cliente = AdegaTestFixture.confirmedCustomer(); p.diz("oi")
            assertEquals("$onde: ${p.fala}", Papo("13:50").diz("oi").fala, p.fala)
            val fechou = Papo("20:00").apply { s = p.s.copy(step = OrderStep.START) }.diz("oi"); assertEquals(onde, Papo("20:00").diz("oi").fala, fechou.fala)
        }
        val p = Papo("13:50").diz("oi", fala).volta().diz("oi", "1", "1", "2", "1", "1", "pronto", "1", "1", "1", "Rua das Flores, 120", "1", "1")
        assertEquals(p.fala, Parte.RESUMO, p.s.pedido.parte); assertTrue(p.fala, "\nObservação: $fala\n" in p.fala!!)
        assertEquals(fala, p.confirma().observacao)
        p.diz("2", "1"); assertEquals("ele pode tirar", "", p.s.pedido.observacao); assertFalse(p.fala, fala in p.fala!!)
    }

    @Test fun alergiaSemItemNaoGravaPerguntaPuraNemRepeteENaoPassaDoPrazo() {
        val fala = "sou alérgica a camarão"
        for (pergunta in listOf("tem glúten?", "vocês têm opção sem lactose?")) assertEquals(pergunta, "", Papo("13:50").diz("oi", pergunta).also { chamouACasa(pergunta, it) }.s.pedido.observacao)
        val p = Papo("13:50").diz("oi", fala); p.volta().diz("oi", fala); assertEquals(fala, p.s.pedido.observacao)
        p.volta().diz("apagar meus dados", "1"); assertEquals("", p.s.pedido.observacao)
        val velha = Papo("13:50").diz("oi", fala).volta(); velha.venceu = true; velha.diz("oi"); assertEquals("depois do prazo", "", velha.s.pedido.observacao)
        val feita = OrderConversationState(step = OrderStep.COMPLETE, orderKey = "k9", pedido = Pedido(observacao = fala))
        assertEquals("confirmou: o próximo começa limpo", "", Papo("13:50").apply { s = feita }.diz("oi").s.pedido.observacao)
    }

    /** Com pedido na casa, a alergia é sobre ele: a casa lê a conversa, e o próximo pedido não herda. */
    @Test fun comPedidoNaCasaAAlergiaNaoEntraNoProximo() {
        for (inicio in listOf(emptyArray(), arrayOf("0"))) {
            val p = depoisDoPedido().diz(*inicio, "sou alérgica a camarão"); chamouACasa("com #14", p); assertEquals("", p.s.pedido.observacao)
        }
    }

    @Test fun cancelarLimpaOsRecadosEMantemAAlergia() {
        val p = noResumoDaEntrega().diz("2", "tocar a campainha", "tenho alergia a leite").volta().diz("oi", "1")
        assertEquals("tenho alergia a leite; tocar a campainha".split("; ").toSet(), p.s.pedido.observacao.split("; ").toSet())
        p.diz("cancelar"); assertTrue(p.fala, p.fala!!.startsWith("Pronto, cancelei")); assertEquals(Pedido(observacao = "tenho alergia a leite"), p.s.pedido)
        val so = noResumoDaEntrega().diz("2", "tocar a campainha", "cancelar"); assertEquals(Pedido(), so.s.pedido)
    }

    /** A lista em três balões fica inteira; o recado comprido de antes sai. */
    @Test fun cancelarMantemAListaDaAlergia() {
        fun cancela(recado: String) = noResumoDaEntrega().apply { s = s.copy(pedido = s.pedido.copy(observacao = recado)) }.diz("cancelar").s.pedido.observacao
        assertEquals("tenho alergia; camarão; amendoim", cancela("pode deixar na portaria do prédio; tenho alergia; camarão; amendoim"))
        assertEquals("sou celíaca; e a leite também viu moça", cancela("sou celíaca; e a leite também viu moça; pode tocar a campainha do vizinho"))
        val lista = "camarão, amendoim, leite e " + "castanha do pará, ".repeat(12).trim(); assertEquals("$lista; tenho alergia", cancela("$lista; tenho alergia; manda dois garfos e guardanapo"))
        assertEquals("", cancela("sem cebola; tocar a campainha"))
        for (pagar in listOf("metade no pix", "troco pra 50", "pago no cartão")) assertEquals(pagar, "tenho alergia a leite", cancela("tenho alergia a leite; $pagar"))
    }

    /** Alergia dita no menu e, em seguida, o pedido escrito: na observação ele seria outra comida para a cozinha. */
    @Test fun pedidoEscritoLogoDepoisDaAlergiaNaoViraRecado() {
        val alergia = "sou alérgica a camarão"
        for (fala in listOf("quero 1 marmita de frango", "me vê duas marmitas de carne", "manda uma feijoada", "vou querer 2 bifes com arroz", "oi quero mais um suco de abacaxi"))
            assertNull(fala, Papo("13:50").diz("oi", alergia).complemento(fala))
        for (fala in listOf("quero uma marmita, camarão também", "manda duas marmitas, amendoim é proibido pra ela", "quero uma marmita longe do camarão", "quero um prato livre de leite"))
            assertTrue(fala, fala in Papo("13:50").diz("oi", alergia).complemento(fala)!!.observacao)
        for (fala in listOf("e leite também", "camarão e lula", "amendoim", "quero uma marmita sem leite", "quero um cuidado com o leite", "manda um prato que não tenha ovo"))
            assertTrue(fala, fala in Papo("13:50").diz("oi", alergia).complemento(fala)!!.observacao)
        // Com item escolhido, todo alimento escrito continua chegando ao pedido.
        assertTrue("de frango" in naEntrega().diz(alergia).complemento("quero 1 marmita de frango")!!.observacao)
    }

    /** O que a revisão achou: garganta e hospital com outras palavras, e os parentes que faltavam. */
    @Test fun gloteHospitalDeOutraPessoaEParentesVaoAoPapel() {
        val passos = emCadaPasso()
        for (fala in listOf(
            "se vier amendoim minha glote fecha", "cuidado com castanha que meu marido fecha a glote", "se tiver amendoim minha filha vai pro hospital na hora",
            "ela foi pro hospital por causa do camarão", "fui internada por causa de amendoim", "meu filho ficou internado por causa de leite", "camarão me dá placas vermelhas",
            "quando como carne fico toda vermelha", "carne de porco me deixa toda vermelha", "camarão me mata, sério", "passo mal cada vez que como leite",
            "tem lactose? não posso", "tem glúten? eu não posso", "tem glúten? ela pode comer?", "ela pode comer glúten?", "tem glúten? é pra minha tia", "tem lactose? é pro meu primo",
            "tem glúten? é pra minha cunhada", "tem lactose? é pra minha filhinha", "tem lactose? é pro meu neném", "tem glúten? é pra uma amiga",
        )) for (passo in listOf("carrinho", "endereco")) {
            val p = passos.getValue(passo)(); val rua = p.s.pedido.endereco; chamouACasa("$passo | $fala", p.diz(fala))
            assertEquals("$passo | $fala", fala, p.s.pedido.observacao); assertEquals("$passo | $fala", rua, p.s.pedido.endereco)
        }
        for (fala in listOf(
            "essa pimenta me mata, pode caprichar", "esse chocolate me mata", "a carne veio toda vermelha da outra vez, quero bem passada", "não quero a carne toda vermelha por dentro",
            "a tampa fica mal fechada e o molho vaza", "o feijão fica mal temperado", "vou pro hospital ficar com minha mãe, manda uma de frango",
        )) for (passo in listOf("carrinho", "endereco")) {
            val p = passos.getValue(passo)().diz(fala); assertTrue("$passo | $fala | ${p.fala}", p.s.step != OrderStep.HANDOFF)
        }
    }

    @Test fun alergiaQueNaoCabeVaiNaFrenteComAvisoEApagarMeusDadosLevaJunto() {
        val alergia = "tenho alergia a leite, " + "e nata ".repeat(65).trim()
        val p = noResumoDaEntrega().diz("2", "a".repeat(190), "2", alergia)
        assertTrue(p.s.pedido.observacao, p.s.pedido.observacao.startsWith("$alergia; aaa")); assertEquals(600, p.s.pedido.observacao.length)
        assertTrue(p.fala, "foi cortado" in p.fala!!); assertTrue(p.fala, p.fala!!.endsWith(TextosDaCasa.ALERGIA))
        p.volta().diz("apagar meus dados", "1")
        assertEquals("", p.s.pedido.observacao)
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

    /** O pedido foi cancelado e ele ainda espera a comida: antes o robô dizia que não entendeu, falava da taxa ou abria o cardápio. */
    @Test fun quemEsperaUmPedidoCanceladoSabeQueFoiCancelado() {
        fun cancelou(passo: OrderStep, pagamento: PaymentMethod, haMinutos: Long = 10) =
            canceladoPelaCasa(pagamento, haMinutos).apply { s = OrderConversationState(step = passo, orderKey = "k0") }
        val linhaDoPix = "O pedido #14 foi cancelado.\nSe você já fez o Pix, responda aqui para a casa devolver o valor.\n\n"
        val pergunta = listOf("cadê?", "cadê minha marmita?", "kd meu pedido", "vai demorar?", "vai demorar muito?", "tá demorando", "já saiu?", "que horas chega?", "tá vindo?", "e minha marmita?") +
            listOf("", "o pedido ", "meu pedido ").flatMap { o -> listOf("foi cancelado?", "já foi cancelado?", "tá cancelado?").map { o + it } } +
            listOf("cancelou?", "cancelaram?", "vocês cancelaram meu pedido?", "oi, cancelaram a marmita?")
        for (passo in passosComPedidoFeito) for (pagamento in PaymentMethod.entries) for (fala in pergunta) {
            val p = cancelou(passo, pagamento).diz(fala); val onde = "$passo $pagamento $fala"
            assertTrue("$onde: ${p.fala}", p.fala.orEmpty().startsWith(if (pagamento == PaymentMethod.PIX) linhaDoPix else "O pedido #14 foi cancelado.\n\n"))
            assertTrue(onde, "*1*  🍽️ Fazer pedido" in p.fala!!); assertTrue(onde, p.d.effects.isEmpty())
        }
        // O motivo, o dinheiro e a queixa continuam com a casa, mesmo junto da pergunta.
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "por que cancelou?", "cancelou por quê?", "cancelaram por que?", "foi cancelado por qual motivo? já paguei", "cadê? já paguei", "cadê meu pix?", "já fiz o pix, vai demorar?",
        )) chamouACasa("$passo $fala", cancelou(passo, PaymentMethod.PIX).diz(fala))
        for (passo in listOf(OrderStep.START, OrderStep.COMPLETE)) for (fala in listOf("vocês cancelaram sem me avisar", "cancelaram e eu esperando com visita em casa")) {
            chamouACasa("$passo $fala", cancelou(passo, PaymentMethod.CASH).diz(fala))
        }
        // Quem já quer comprar de novo não ouve do cancelado.
        for (fala in listOf("quanto tempo demora a entrega?", "se eu pedir agora vai demorar?", "cadê o cardápio?", "quero outra marmita", "já saiu o almoço de hoje?")) {
            assertFalse(fala, "foi cancelado" in cancelou(OrderStep.MAIN_MENU, PaymentMethod.CASH).diz(fala).fala.orEmpty())
        }
        assertFalse("passadas 2 horas", "foi cancelado" in cancelou(OrderStep.MAIN_MENU, PaymentMethod.CASH, haMinutos = 121).diz("vai demorar?").fala.orEmpty())
        assertEquals("com outro aberto, a pergunta é dele", "📦 *Pedido #15*", cancelou(OrderStep.MAIN_MENU, PaymentMethod.CASH).apply {
            cancelado = null; abertos = depoisDoPedido().abertos.map { it.copy(orderNumber = 15) }
        }.diz("vai demorar?").fala!!.lines().first())
    }

    /**
     * O recado do cancelamento acabou com a espera. No Pix, ele leu "se você já fez o Pix, responda aqui": "ok, aguardo" é a resposta, e calado
     * ninguém devolvia o dinheiro. No dinheiro e no cartão, "ok" é só um "ok".
     */
    @Test fun respostaCurtaAoCancelamentoChamaACasaSoNoPix() {
        val noMenuTambem = listOf("aguardo", "ok, aguardo", "estou no aguardo", "estou aguardando", "tô aguardando", "beleza, aguardo", "isso", "feito", "pronto", "Pronto, fiz")
        val foraDoMenu = listOf("ok", "certo", "tá bom", "👍", "beleza", "combinado", "ok, obrigada")
        val obrigado = listOf("obrigada", "valeu", "obrigado, boa noite", "muito obrigada!", "obrigada 🙏", "valeu, tchau", "obrigada, moça")
        val calaSemPix = listOf("aguardo", "ok, aguardo", "estou no aguardo", "estou aguardando", "beleza, aguardo", "isso") + foraDoMenu
        fun em(passo: OrderStep, pagamento: PaymentMethod, haMinutos: Long = 10) = canceladoPelaCasa(pagamento, haMinutos).apply { s = OrderConversationState(step = passo, orderKey = "k0") }
        fun calou(onde: String, p: Papo) { assertNull(onde, p.fala); assertTrue(onde, p.d.effects.isEmpty()); assertTrue(onde, p.s.step != OrderStep.HANDOFF) }
        for (passo in listOf(OrderStep.START, OrderStep.COMPLETE)) for (pagamento in PaymentMethod.entries) {
            val pix = pagamento == PaymentMethod.PIX
            for (fala in obrigado) calou("$passo $pagamento $fala", em(passo, pagamento).diz(fala))
            if (!pix) for (fala in calaSemPix) calou("$passo $pagamento $fala", em(passo, pagamento).diz(fala))
            if (pix) for (fala in noMenuTambem + foraDoMenu) {
                val p = em(passo, pagamento).diz(fala); val onde = "$passo $fala"
                chamouACasa(onde, p); assertEquals(onde, TextosDaCasa.recado(14), p.fala)
                for (outra in listOf("ok", "aguardo", fala)) { p.diz(outra); assertNull("$onde e logo $outra", p.fala); assertTrue("um aviso só", p.d.effects.isEmpty()) }
            }
            // Com queixa ou pagamento junto, a casa precisa ler. O obrigado calado não encerra o assunto.
            for (fala in listOf("ok, mas já paguei", "obrigada por nada", "tá bom, e meu dinheiro?", "ok, mas veio errado ontem", "por que cancelou?", "ok?? que absurdo")) {
                chamouACasa("$passo $pagamento $fala", em(passo, pagamento).diz(fala))
            }
            chamouACasa("$passo $pagamento", em(passo, pagamento).diz("obrigada", "vocês vão devolver?"))
            if (pix) chamouACasa("$passo", em(passo, pagamento).diz("obrigada", "ok, aguardo"))
            // O que não responde ao recado segue com o robô.
            for (fala in listOf("boa tarde", "1", "0", "cadê?", "quero fazer outro pedido")) assertTrue("$passo $pagamento $fala", "*1*  🍽️ Fazer pedido" in em(passo, pagamento).diz(fala).fala!!)
        }
        // No menu, "ok" pode ser da lista de opções; o que só responde ao convite chega à casa, se foi a última coisa que ele leu.
        for (fala in noMenuTambem) {
            chamouACasa("menu: $fala", em(OrderStep.MAIN_MENU, PaymentMethod.PIX).diz("cadê?", fala))
            // "Fiz", com um Pix cancelado, já falava de pagamento mesmo sem o convite.
            if ("fiz" !in fala) for (p in listOf(em(OrderStep.MAIN_MENU, PaymentMethod.CARD).diz("cadê?", fala), em(OrderStep.MAIN_MENU, PaymentMethod.PIX).diz("cadê?", "0", fala))) assertTrue("menu: $fala", p.s.step != OrderStep.HANDOFF)
        }
        for (fala in foraDoMenu + obrigado) {
            val com = em(OrderStep.MAIN_MENU, PaymentMethod.PIX).diz("cadê?", fala); val sem = em(OrderStep.MAIN_MENU, PaymentMethod.PIX).diz("oi", fala)
            assertEquals("menu: $fala", sem.fala, com.fala); assertEquals("menu: $fala", sem.s.step, com.s.step)
        }
        // Passadas 2 horas é outra conversa. Com outro pedido aberto o "ok" é dele, se foi feito depois do recado; antes, é a resposta ao recado.
        assertTrue("*1*  🍽️ Fazer pedido" in em(OrderStep.START, PaymentMethod.PIX, haMinutos = 121).diz("ok").fala.orEmpty())
        calou("confirmado, 2 horas", em(OrderStep.COMPLETE, PaymentMethod.PIX, haMinutos = 121).diz("ok"))
        for (passo in listOf(OrderStep.START, OrderStep.COMPLETE)) {
            fun comOutro(depoisDoRecado: Long) = em(passo, PaymentMethod.PIX).apply { abertos = depoisDoPedido().abertos.map { it.copy(id = "o15", orderNumber = 15, createdAt = cancelado!!.cancelledAt!! + depoisDoRecado) } }.diz("ok")
            calou("com outro aberto: $passo", comOutro(60_000L)); chamouACasa("recusado depois do outro: $passo", comOutro(-60_000L))
        }
        // O último cancelado foi no cartão, mas há pouco houve outro no Pix.
        val dois = em(OrderStep.START, PaymentMethod.CARD).apply { pixCancelado = canceladoPelaCasa().cancelado!!.copy(id = "o13", orderNumber = 13) }.diz("ok, aguardo")
        chamouACasa("dois cancelados", dois); assertEquals(TextosDaCasa.recado(13), dois.fala)
    }

    /** Dois pedidos, um recusado no Pix: "sim" é a resposta ao recado da casa. Se o recusado é o mais antigo, a conversa nem sabe dele. */
    @Test fun simDepoisDeUmDosDoisPedidosRecusadoChegaACasa() {
        val aberto = depoisDoPedido().abertos
        chamouACasa("recusado o mais novo", canceladoPelaCasa().apply { abertos = aberto }.diz("sim"))
        chamouACasa("recusado o mais antigo", depoisDoPedido().diz("sim"))
        val agora = depoisDoPedido().apply { abertos = abertos.map { it.copy(createdAt = MEIO_DIA - 10_000L) } }.diz("sim")
        assertNull("o sim repetido da confirmação não pede resposta", agora.fala); assertEquals(OrderStep.COMPLETE, agora.s.step)
    }

    /** Dito antes do recado de cancelamento, é dinheiro que pode ter saído: um aviso a menos custa o dinheiro dele. */
    @Test fun todoJeitoDeDizerQuePagouAvisaACasa() {
        val verbos = listOf("enviei", "já enviei", "mandei", "já mandei", "passei", "enviamos", "mandamos")
        val quantia = listOf("o valor", "os 40 reais", "40 reais", "R$ 40,00", "os 40,00", "a quantia", "a grana")
        val combinadas = verbos.flatMap { v -> quantia.map { "$v $it" } } + quantia.flatMap { q -> listOf("$q já enviei", "$q já foi", "$q saiu da minha conta", "$q foi debitado", "já descontou $q da conta") }
        val soltas = listOf(
            "já enviei", "já enviei sim", "já passei", "enviado o valor", "valor enviado", "saiu da minha conta", "descontou da minha conta", "foi debitado", "já debitou", "debitaram aqui",
            "e meus 40 reais?", "e os meus R$ 40?", "cadê meus 40,00", "e o meu valor?", "tá quitado", "já quitei", "está quitada", "o pedido tá quitado",
        )
        for (fala in combinadas + soltas) assertTrue(fala, queixaOuPagamento(normalizeCommand(fala)))
        val contrarias = listOf(
            "qual o valor?", "qual foi o valor?", "quanto deu?", "a conta, por favor", "me manda a conta", "manda o valor", "passa o valor", "quanto ficou o valor total?", "40 reais a marmita?", "a marmita é 40 reais?",
            "tem troco pra 50 reais?", "troco para 50 reais", "é no débito", "aceita cartão de débito?", "já enviei a localização", "já enviei o endereço", "mandei a mensagem agora", "enviei meu nome", "já passei o número da casa",
            "passei aí na frente agora", "ok", "obrigada", "tudo bem", "poxa", "meus 2 filhos adoram", "são 40 marmitas",
        )
        for (fala in contrarias) assertFalse(fala, queixaOuPagamento(normalizeCommand(fala)))
    }

    /** Dois pedidos, a casa cancela um: sem dizer, ele espera duas entregas e chega uma. */
    @Test fun meuPedidoCitaOAbertoEOCanceladoHaPouco() {
        val aberto = depoisDoPedido().abertos.map { it.copy(id = "o13", orderNumber = 13) }
        for (pagamento in PaymentMethod.entries) for (passo in passosComPedidoFeito) for (fala in listOf("meu pedido", "cadê?")) {
            val p = canceladoPelaCasa(pagamento).apply { abertos = aberto; s = OrderConversationState(step = passo, orderKey = "k0") }.diz(fala)
            val fim = "\n\nO pedido #14 foi cancelado." + (if (pagamento == PaymentMethod.PIX) "\nSe você já fez o Pix, responda aqui para a casa devolver o valor." else "") + "\n\n*1*  🍽️ Fazer pedido"
            assertTrue("$pagamento $passo $fala: ${p.fala}", p.fala!!.startsWith("📦 *Pedido #13*\nEm preparo.") && fim in p.fala!!); assertTrue(p.d.effects.isEmpty())
        }
        val montando = naEntrega().apply { abertos = aberto.map { it.copy(createdAt = MEIO_DIA + 3_600_000L) }; cancelado = canceladoPelaCasa().cancelado!!.copy(cancelledAt = MEIO_DIA + 6_000_000L) }.diz("meu pedido")
        assertEquals(OrderStep.PEDIDO, montando.s.step); assertTrue(montando.fala, "O pedido #14 foi cancelado." in montando.fala!!)
        val ontem = canceladoPelaCasa(haMinutos = 121).apply { abertos = aberto }.diz("meu pedido")
        assertFalse("passadas 2 horas não é mais novidade", "foi cancelado" in ontem.fala!!)
    }

    /** "Se você já fez o Pix, responda aqui para a casa devolver": ele respondia "sim" ou a chave no menu, e a casa nunca sabia. */
    @Test fun respostaAoConviteDoPixCanceladoChegaACasa() {
        val convite = "Se você já fez o Pix, responda aqui para a casa devolver o valor."
        val pix = canceladoPelaCasa().cancelado!!
        val outro = depoisDoPedido().abertos.map { it.copy(id = "o15", orderNumber = 15, paymentMethod = PaymentMethod.CARD) }
        fun nada() = canceladoPelaCasa().apply { pixCancelado = pix; s = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "k0") }
        val casos: Map<String, () -> Papo> = mapOf(
            "nada aberto" to { nada() }, "outro mais antigo" to { nada().apply { abertos = outro } }, "outro mais novo" to { nada().apply { abertos = outro; cancelado = null; pixCancelado = pix } },
        )
        val chaves = listOf("34999990000", "(34) 99999-0000", "+55 34 99999-0000", "123.456.789-09", "12.345.678/0001-95", "ana.silva@exemplo.com", "123e4567-e89b-12d3-a456-426614174000", "minha chave é ana@exemplo.com", "Meu cpf: 123.456.789-09, Ana")
        val sim = listOf("sim", "Sim!", "já", "fiz", "sim, já fiz", "já sim", "eu fiz", "sim por favor", "fiz sim, moça", "isso", "sim, 34999990000")
        for ((caso, abre) in casos) {
            for (pergunta in listOf("cadê?", "meu pedido")) for (fala in sim + chaves) {
                val p = abre().diz(pergunta); assertTrue("$caso: ${p.fala}", convite in p.fala!!); assertEquals(OrderStep.MAIN_MENU, p.s.step)
                p.diz(fala); chamouACasa("$caso, $pergunta $fala", p); assertTrue("$caso $fala: ${p.fala}", "#14" in p.fala!!)
            }
            // O número da opção, o pedido novo e a dúvida seguem com o robô, como sem o convite.
            for (fala in listOf("1", "2", "3", "4", "5", "0", "quero uma marmita", "quero fazer outro pedido", "aceita cartão?", "ok", "obrigada")) {
                val com = abre().diz("cadê?", fala); val sem = abre().diz("oi", fala)
                assertEquals("$caso $fala", sem.fala, com.fala); assertEquals("$caso $fala", sem.s.step, com.s.step)
            }
            // Sem o convite logo antes, "sim" no menu não é do Pix cancelado. Com outro pedido aberto, a casa lê o que o robô não entende.
            for (p in listOf(abre().diz("oi", "sim"), abre().diz("cadê?", "0", "sim"))) {
                if (caso == "nada aberto") assertEquals(caso, OrderStep.MAIN_MENU, p.s.step) else assertEquals(caso, TextosDaCasa.recado(15), p.fala)
            }
            val gravada = abre().diz("cadê?"); gravada.s = OrderStateCodec.decode(OrderStateCodec.encode(gravada.s)) { "outra" }
            chamouACasa("$caso, depois de gravada", gravada.diz("sim"))
        }
        chamouACasa("o ok calado não apaga o convite", casos.getValue("outro mais novo")().diz("cadê?", "ok", "sim"))
        assertEquals("cartão não tem o que devolver", OrderStep.MAIN_MENU, canceladoPelaCasa(PaymentMethod.CARD).diz("cadê?", "sim").s.step)
        // O recado de recusa acabou de sair e a conversa está no começo, com o outro pedido aberto.
        fun recusado(haMinutos: Long) = depoisDoPedido().apply { abertos = outro; pixCancelado = canceladoPelaCasa(haMinutos = haMinutos).cancelado; s = OrderConversationState(orderKey = "k0") }
        for (fala in sim + chaves) chamouACasa("no começo: $fala", recusado(10).diz(fala))
        assertEquals("passadas 2 horas", TextosDaCasa.recado(15), recusado(121).diz("sim").fala)
        // Montando outro pedido, só a chave é resposta certa: "sim" pode ser da pergunta de agora, e o CEP é da rua.
        fun montando() = naEntrega().apply { cancelado = pix.copy(cancelledAt = MEIO_DIA + 6_000_000L); pixCancelado = cancelado }
        for (fala in chaves) { val p = montando().diz("meu pedido", fala); chamouACasa("montando: $fala", p); assertTrue(fala, p.s.pedido.montagem.carrinho.isNotEmpty()) }
        assertEquals(OrderStep.PEDIDO, montando().diz("meu pedido", "sim").s.step)
        for (rua in listOf("Rua das Flores, 120, cep 38400-000", "38400-000, Rua das Flores 1200")) assertEquals(rua, Parte.CONFERE_ENDERECO, montando().diz("1", "1", "meu pedido", rua).s.pedido.parte)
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

    private fun chamou(p: Papo) = p.s.step == OrderStep.HANDOFF && p.d.effects.any { it is OrderEffect.MarkAttention }

    /** Recusado há 10 minutos, "quero uma marmita" abre a lista. Só a compra inteira: com uma palavra a mais, a casa lê. A falha diz todas de uma vez. */
    @Test fun depoisDoCanceladoSoACompraInteiraAbreALista() {
        val erradas = mutableListOf<String>()
        for (passo in listOf(OrderStep.START, OrderStep.COMPLETE)) for (pagamento in PaymentMethod.entries) {
            fun em() = canceladoPelaCasa(pagamento).apply { s = OrderConversationState(step = passo, orderKey = "k0") }
            for (fala in listOf("quero uma marmita", "queria 2 marmitas de frango sem cebola", "me vê 3 marmitas", "manda uma marmita de carne", "me vê uma marmita", "2 marmitas", "eu quero uma marmita", "eu queria 2 marmitas") + COMPRA_COM_FIM) {
                val p = em().diz(fala); if (p.s.step != OrderStep.PEDIDO || p.d.effects.isNotEmpty()) erradas += "$passo $pagamento, não abriu a lista: $fala -> ${p.fala}"
            }
            for (fala in QUEIXA_COM_COMIDA) { val p = em().diz(fala); if (!chamou(p)) erradas += "$passo $pagamento, não chamou a casa: $fala -> ${p.fala}" }
        }
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(220) })
    }

    /** O robô acabou de contar o cancelamento e mostrou o menu: a mesma queixa ali abria a lista. O que é do menu continua com o robô. */
    @Test fun noMenuDepoisDoCanceladoAQueixaComComidaChamaACasa() {
        val doMenu = listOf(
            "1", "3", "oi", "bom dia", "cardápio", "me manda o cardápio", "quero fazer um pedido", "quero fazer outro pedido", "que horas fecha?", "qual a taxa de entrega?", "vocês entregam no centro?", "aceita cartão?",
            "tem marmita de frango?", "quanto custa a marmita?", "marmita", "quanto tá a marmita?",
        )
        val erradas = mutableListOf<String>()
        for (pagamento in PaymentMethod.entries) {
            fun em(haMinutos: Long = 10) = canceladoPelaCasa(pagamento, haMinutos).apply { s = OrderConversationState(orderKey = "k0"); porContar = listOfNotNull(cancelado) }.diz("oi").apply { porContar = emptyList() }
            assertEquals("$pagamento", OrderStep.MAIN_MENU, em().s.step)
            for (fala in QUEIXA_COM_COMIDA) { val p = em().diz(fala); if (!chamou(p)) erradas += "$pagamento, não chamou a casa: $fala -> ${p.fala}" }
            for (fala in doMenu) { val p = em().diz(fala); if (p.s.step == OrderStep.HANDOFF || p.d.effects.isNotEmpty()) erradas += "$pagamento, chamou à toa: $fala -> ${p.fala}" }
            for (fala in listOf("quero uma marmita", "eu quero uma marmita", "2 marmitas") + COMPRA_COM_FIM) { val p = em().diz(fala); if (p.s.step != OrderStep.PEDIDO) erradas += "$pagamento, não abriu a lista: $fala -> ${p.fala}" }
        }
        val depois = canceladoPelaCasa(PaymentMethod.CASH, 300).apply { s = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = "k0") }.diz("quero minhas 2 marmitas")
        if (chamou(depois)) erradas += "passada a janela, chamou à toa -> ${depois.fala}"
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(220) })
    }

    /** O robô convida ("se já fez o Pix, responda aqui") e mostra a lista. Ali "sim" e "fiz" não escolhem item: são a resposta. */
    @Test fun naListaOSimAoConviteDaDevolucaoChamaACasa() {
        fun convidado(pagamento: PaymentMethod, falas: List<String>): Papo {
            val p = canceladoPelaCasa(pagamento).apply { s = OrderConversationState(orderKey = "k0"); porContar = listOfNotNull(cancelado) }.diz(falas.first())
            assertEquals("$pagamento $falas: ${p.fala}", pagamento == PaymentMethod.PIX, TextosDaCasa.PIX_A_DEVOLVER in p.fala.orEmpty())
            p.porContar = emptyList()
            for (f in falas.drop(1)) p.diz(f)
            assertEquals("$pagamento $falas: ${p.fala}", OrderStep.PEDIDO, p.s.step)
            return p
        }
        val erradas = mutableListOf<String>()
        for (caminho in listOf(listOf("quero uma marmita"), listOf("oi", "1"), listOf("oi", "1", "1"))) {
            for (fala in listOf("sim", "fiz", "eu fiz", "já tinha feito", "já paguei")) { val p = convidado(PaymentMethod.PIX, caminho).diz(fala); if (!chamou(p)) erradas += "$caminho, não chamou a casa: $fala -> ${p.fala}" }
            for ((pagamento, fala) in listOf(PaymentMethod.PIX to "1", PaymentMethod.CASH to "sim")) { val p = convidado(pagamento, caminho).diz(fala); if (p.s.step != OrderStep.PEDIDO) erradas += "$caminho $pagamento, saiu da lista: $fala -> ${p.fala}" }
        }
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(220) })
    }

    /** Quem não tinha pago e compra de novo: "pronto" e "sim" na montagem respondem à tela, e não ao convite. */
    @Test fun oConviteNaoAtrapalhaOProntoDaMontagem() {
        fun convidado(cardapio: String) = canceladoPelaCasa().apply {
            this.cardapio = SampleRestaurante.cardapio(cardapio); s = OrderConversationState(orderKey = "k0"); porContar = listOfNotNull(cancelado)
        }.diz("oi").apply { porContar = emptyList() }.diz("1")
        fun Papo.escolhe(nome: String): Papo = diz(fala.orEmpty().lines().map(Estilo::semEnfeite).first { nome in it && it.first().isDigit() }.substringBefore(' '))
        val acompanhamentos = { convidado("marmita").diz("1", "2", "1", "1") }
        // Voltar aos adicionais com tudo marcado: é onde a tela pergunta "Está certo assim?" antes do primeiro item entrar.
        val tudoMarcado = {
            val p = convidado("hamburguer"); if ("X-salada" !in p.fala.orEmpty()) p.diz("1")
            p.escolhe("X-salada").escolhe("Colocar"); for (n in 1..9) if ("Mudar" !in p.fala.orEmpty()) p.diz("$n")
            p.escolhe("Mudar")
        }
        assertTrue(acompanhamentos().fala, "Pronto, pode seguir" in acompanhamentos().fala!!); assertTrue(tudoMarcado().fala, "Está certo assim?" in tudoMarcado().fala!!)
        val erradas = mutableListOf<String>()
        fun confere(fala: String, p: Papo, seguiu: (Papo) -> Boolean) { p.diz(fala); if (p.s.step != OrderStep.PEDIDO || p.d.effects.isNotEmpty() || !seguiu(p)) erradas += "$fala -> ${p.s.step}, ${p.fala}" }
        confere("pronto", acompanhamentos()) { it.s.pedido.montagem.carrinho.size == 1 }
        for (fala in listOf("sim", "certo", "isso", "pronto")) confere(fala, tudoMarcado()) { "Está certo assim?" !in it.fala.orEmpty() }
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(260) })
    }

    /** "Socorro" sozinho chama a casa onde ele estiver. Dito de brincadeira, no nome dela ou no da rua, não. */
    @Test fun socorroChamaACasaEmTodoEstado() {
        fun nome() = Papo("13:50", cliente = AdegaTestFixture.newCustomer()).diz("oi")
        val lugares = emCadaPasso() + mapOf(
            "começo" to { Papo("13:50") }, "nome" to ::nome, "menu" to { Papo("13:50").diz("oi") }, "fechada" to { Papo("23:30") }, "apagar" to { Papo("13:50").diz("oi", "5") }, "entregue" to { recemEntregue(OrderStep.COMPLETE, haMinutos = 60) },
        )
        val erradas = mutableListOf<String>()
        for ((onde, abre) in lugares) for (fala in listOf("socorro", "SOCORRO!!!", "socorrooo", "socorro moça", "me acode", "ajuda urgente", "socorro, minha mãe caiu")) {
            // "Socorro" é nome de gente: na pergunta do nome, sozinho, é a resposta.
            if (onde == "nome" && fala == "socorro") continue
            val p = abre().diz(fala); if (!chamou(p)) erradas += "$onde: $fala -> ${p.s.step}, ${p.fala}"
        }
        for ((onde, abre) in lugares) for (fala in listOf("socorro que delícia", "socorro que fome", "socorro kkkk", "socorro amei a marmita", "socorro manda 2 marmitas")) {
            val p = abre(); if (onde == "entregue") continue; p.diz(fala); if (chamou(p)) erradas += "$onde: $fala chamou"
        }
        assertEquals(OrderStep.HANDOFF, nome().diz("socorro!").s.step); assertTrue(nome().diz("Socorro").s.step != OrderStep.HANDOFF); assertTrue(nome().diz("Socorro Lima").s.step != OrderStep.HANDOFF)
        val rua = emCadaPasso().getValue("endereco")().diz("Rua do Socorro, 120"); assertEquals(rua.fala, Parte.CONFERE_ENDERECO, rua.s.pedido.parte)
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(200) })
    }

    /** O nome do prato vira "comida" antes da regra de saúde: o pedido abre, e quem culpa o prato lê o 192. */
    @Test fun compraDeDentroDoHospitalComONomeDoPrato() {
        val cardapio = SampleRestaurante.cardapio("marmita"); val prato = cardapio.itens.first { it.ativo }.nome
        val erradas = listOf("quero uma $prato", "me vê 2 $prato", "manda $prato").filter { adoeceu(normalizeCommand("tô no hospital, $it"), cardapio) } +
            listOf("a $prato me derrubou, quero uma $prato", "por causa da $prato, manda uma $prato", "foi a $prato de ontem, quero uma $prato", "comi $prato, quero $prato").filterNot { adoeceu(normalizeCommand("tô no hospital, $it"), cardapio) }
        assertEquals(emptyList<String>(), erradas)
        val p = Papo("13:50").diz("oi", "tô no hospital, quero uma $prato"); assertEquals(p.fala, OrderStep.PEDIDO, p.s.step); assertFalse(p.fala, chamou(p))
    }

    /** "Tira a cebola que me dá azia" é um recado para a cozinha. Azia com alergia, com outro mal ou que já aconteceu continua chamando. */
    @Test fun tirarOQueDaAziaVaiParaOPapelESegue() {
        val erradas = listOf("tira a cebola que me dá azia", "sem pimentão que me dá azia", "tira o molho, me dá azia", "sem alho por favor porque me da azia", "não coloca cebola, dá azia no meu marido").mapNotNull { fala ->
            val p = noResumoDaEntrega().diz("2", fala); if (p.s.pedido.parte == Parte.RESUMO && p.s.pedido.observacao == fala && p.d.effects.isEmpty() && fala in p.fala.orEmpty()) null else "$fala -> ${p.fala}"
        } + listOf(
            "tira a cebola que me dá azia e sou alérgica a camarão", "tira a cebola, tô com azia desde ontem", "tira a cebola, a de ontem me deu azia", "tira a cebola que me dá azia e falta de ar", "tira a cebola que me dá azia, passei mal",
            "tira o camarão que me dá alergia", "tira a cebola que me dá coceira", "tira a cebola que me dá azia, e tinha um cabelo na comida",
        ).filterNot { chamou(noResumoDaEntrega().diz("2", it)) }.map { "$it não chamou" }
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(250) })
        assertTrue("fora da observação, a casa resolve", chamou(naEntrega().diz("tira a cebola que me dá azia")))
    }

    /** Na observação, passar mal com dinheiro junto: o dinheiro não toma o lugar do 192. A frase não vai para o papel, onde mudaria o pagamento, e ele fica sabendo. */
    @Test fun naObservacaoPassarMalComDinheiroJuntoLeODoSamu() {
        val comDinheiro = listOf("passei mal com a de ontem, quero meu dinheiro de volta", "não quero mais nada, já paguei e tô vomitando", "passei mal, devolve meu pix", "passei mal, devolve o dinheiro do pix", "tô passando mal, pago em dinheiro")
        val semDinheiro = listOf("tô devolvendo tudo desde ontem", "passei mal com a de ontem"); val alergia = "sou alérgica a camarão e pago em dinheiro"
        val erradas = (comDinheiro + semDinheiro + alergia).mapNotNull { fala ->
            val p = noResumoDaEntrega().diz("2"); assertEquals(Parte.OBSERVACAO, p.s.pedido.parte); val itens = p.s.pedido.montagem.carrinho.size; p.diz(fala)
            val certa = if (fala in comDinheiro) "Não anotei esse recado. ${TextosDaCasa.PASSOU_MAL}\n\nSe tem algo que você não pode comer, escreva assim: *não posso comer camarão*." to "" else (if (fala == alergia) TextosDaCasa.ALERGIA else TextosDaCasa.PASSOU_MAL) to fala
            if (chamou(p) && (p.fala to p.s.pedido.observacao) == certa && itens == p.s.pedido.montagem.carrinho.size) null else "$fala -> ${p.fala}, papel: ${p.s.pedido.observacao}"
        }
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ") })
    }

    /** "Não quero mais, já paguei" chama a casa no menu e montando, mas não toma o lugar da alergia, do 192 nem de quem pede uma pessoa. */
    @Test fun naoQueroMaisJaPagueiNaoTomaOLugarDaSaude() {
        val erradas = mutableListOf<String>()
        for (caminho in listOf(listOf("oi"), listOf("oi", "1", "1", "2", "1", "1", "pronto"), listOf("oi", "1", "1", "2", "1", "1", "pronto", "0"))) for ((fala, texto) in listOf(
            "sou alérgica a camarão, não quero mais, já paguei" to TextosDaCasa.ALERGIA, "passei mal, não quero mais, já paguei" to TextosDaCasa.PASSOU_MAL,
            "quero falar com a dona, não quero mais, já paguei" to TextosDaCasa.PESSOA, "não quero mais, já paguei" to TextosDaCasa.PESSOA,
        )) {
            val p = Papo("12:00").diz(*caminho.toTypedArray()); val itens = p.s.pedido.montagem.carrinho.size; p.diz(fala)
            if (!chamou(p) || texto !in p.fala.orEmpty() || itens != p.s.pedido.montagem.carrinho.size || (texto == TextosDaCasa.ALERGIA) != ("camarão" in p.s.pedido.observacao)) erradas += "$caminho, $fala -> ${p.fala}, papel: ${p.s.pedido.observacao}"
        }
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(300) })
    }

    /** O robô convidou para a devolução do Pix, e ele conta que passou mal: saúde vem antes do dinheiro, e a casa é chamada do mesmo jeito. */
    @Test fun passarMalVenceOConviteDaDevolucao() {
        val erradas = mutableListOf<String>()
        for (caminho in listOf(listOf("oi"), listOf("oi", "1"), listOf("quero uma marmita"))) for ((fala, texto) in listOf(
            "passei mal, quero meu dinheiro de volta" to TextosDaCasa.PASSOU_MAL, "devolve meu pix, vomitei a noite toda" to TextosDaCasa.PASSOU_MAL, "sou alérgica a camarão, me devolve o pix" to TextosDaCasa.ALERGIA,
        )) {
            val p = canceladoPelaCasa().apply { s = OrderConversationState(orderKey = "k0"); porContar = listOfNotNull(cancelado) }.diz(*caminho.take(1).toTypedArray()).apply { porContar = emptyList() }
            for (f in caminho.drop(1)) p.diz(f)
            assertTrue("$caminho: o convite vale", p.s.convidouPix); p.diz(fala)
            if (!chamou(p) || texto !in p.fala.orEmpty()) erradas += "$caminho, $fala -> ${p.fala}"
        }
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(260) })
    }

    /** Fala de saúde sai limpa: a notícia do cancelamento espera a próxima resposta. */
    @Test fun aNoticiaNuncaVaiEmCimaDaFalaDeSaude() {
        val erradas = mutableListOf<String>()
        for (pagamento in PaymentMethod.entries) {
            fun em() = canceladoPelaCasa(pagamento).apply { s = OrderConversationState(orderKey = "k0"); porContar = listOfNotNull(cancelado) }
            for (fala in listOf("tô esperando, sou alérgica a camarão", "estou aguardando, a comida me fez mal", "tô esperando, passei mal")) { val p = em().diz(fala); if (!chamou(p) || "foi cancelado" in p.fala.orEmpty()) erradas += "$pagamento, $fala -> ${p.fala}" }
            val espera = em().diz("estou esperando faz 1 hora"); if ("O pedido #14 foi cancelado." !in espera.fala.orEmpty()) erradas += "$pagamento, quem só espera não ficou sabendo -> ${espera.fala}"
        }
        assertEquals("", erradas.joinToString("\n") { it.replace("\n", " / ").take(220) })
    }

    @Test fun depoisDoCanceladoAindaDaParaPedir() {
        for (fala in listOf("oi", "0", "1", "quero fazer outro pedido")) assertTrue(fala, "*1*  🍽️ Fazer pedido" in canceladoPelaCasa().diz(fala).fala!!)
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

    /** "Quero cancelar" virava rua no endereço e "não entendi" no resto. Todo jeito de cancelar o pedido inteiro vale o mesmo que "cancelar". */
    @Test fun cancelarOPedidoInteiroValeEmQualquerTelaComoCancelar() {
        val frases = listOf("", "quero ", "pode ", "queria ", "gostaria de ", "vou ").flatMap { quer -> listOf("cancelar", "cancela", "desistir").flatMap { verbo ->
            listOf("", " meu pedido", " o pedido", " tudo", " esse pedido", " o pedido inteiro").flatMap { o -> listOf("", " por favor").map { "$quer$verbo$o$it" } }
        } } + listOf("desisti do pedido", "desisto de tudo", "moça, cancela", "não, pode cancelar", "Cancela meu pedido, obrigada!", "por favor cancela aí", "cancela porque vai demorar", "tem como cancelar?")
        val telas: Map<String, () -> Papo> = mapOf(
            "lista" to { Papo("12:00").diz("oi", "1", "1", "2", "1", "1", "pronto") }, "receber" to { naEntrega() }, "bairro" to { naEntrega().diz("1") },
            "endereço" to { naEntrega().diz("1", "1") }, "confere" to { naEntrega().diz("1", "1", "Rua das Flores, 120") }, "pagamento" to { naEntrega().diz("2") },
            "troco" to { naEntrega().diz("2", "4") }, "resumo" to { naEntrega().diz("2", "1") }, "observação" to { naEntrega().diz("2", "1", "2") }, "menu, com itens" to { naEntrega().diz("0") },
        )
        val partes = telas.mapValues { (_, abre) -> abre().s }
        assertEquals(listOf(Parte.MONTANDO, Parte.RECEBER, Parte.BAIRRO, Parte.ENDERECO, Parte.CONFERE_ENDERECO, Parte.PAGAMENTO, Parte.TROCO, Parte.RESUMO, Parte.OBSERVACAO), partes.values.take(9).map { it.pedido.parte })
        assertEquals(OrderStep.MAIN_MENU, partes.getValue("menu, com itens").step)
        for (comOutro in listOf(false, true)) for ((tela, abre) in telas) {
            fun papo() = abre().apply { if (comOutro) abertos = depoisDoPedido().abertos }
            val certo = papo().diz("cancelar"); assertEquals(tela, comOutro && tela.startsWith("menu"), certo.s.step == OrderStep.HANDOFF)
            for (fala in frases) {
                val p = papo().diz(fala); val onde = "$tela, outro=$comOutro: $fala"
                assertEquals(onde, certo.fala, p.fala); assertEquals(onde, certo.s.step, p.s.step); assertEquals(onde, certo.s.pedido.montagem.carrinho, p.s.pedido.montagem.carrinho)
            }
        }
        // Só uma parte, ou nem é cancelar: o carrinho fica.
        for ((tela, abre) in telas) for (fala in listOf(
            "não quero mais", "cancela a coca", "quero cancelar a cebola", "não cancela", "não quero cancelar", "se não tiver coca cancela", "cancela a marmita de frango",
            "cancela só a segunda marmita", "até quando posso cancelar?", "Rua Cancela, 12", "Rua do Cancela",
        )) assertTrue("$tela: $fala", abre().diz(fala).s.pedido.montagem.carrinho.isNotEmpty())
        // "Cancela" no meio da rua ou do recado não mexe no carrinho, e a palavra dele fica como veio.
        for (rua in listOf("Rua Cancela, 12", "Rua do Cancela, 40, casa 2", "Av Cancela Preta, 900")) assertEquals(rua, telas.getValue("endereço")().diz(rua).s.pedido.endereco)
        for (recado in listOf("se não tiver coca cancela", "cancela a cebola", "se demorar muito cancela o pedido", "a rua é a do Cancela")) assertTrue(recado, recado in telas.getValue("observação")().diz(recado).s.pedido.observacao)
        // O motivo é uma queixa, ou dinheiro que já saiu: quem lê é a casa, e o carrinho espera.
        for ((tela, abre) in telas) if (!tela.startsWith("menu")) {
            // Na observação, a frase vai para a casa como recado do pedido.
            val queixa = abre().diz("cancela porque o de ontem veio errado"); if (tela != "observação") chamouACasa(tela, queixa); assertTrue(tela, queixa.s.pedido.montagem.carrinho.isNotEmpty())
            val pago = abre().apply { pixCancelado = canceladoPelaCasa().cancelado }.diz("cancela porque já paguei o outro"); chamouACasa(tela, pago)
        }
        assertFalse("não é complemento da alergia", desiste(normalizeCommand("cancela se tiver leite")))
    }

    /** O que ele lê ao mandar cancelar o pedido da casa com outro em montagem: sem dizer que o carrinho ficou, ele acha que perdeu os dois. */
    private fun avisou(qual: String?) = "Avisei a casa que você quer cancelar${qual?.let { " $it" } ?: ". O pedido"} só está cancelado quando ela confirmar por aqui.\n\n" +
        "O pedido que você estava montando está guardado e ainda não foi enviado.\n\nPara voltar ao atendimento automático, mande 0."

    /** Montando outro, "cancela o pedido 14" é o que já está com a casa: ela é chamada, e o carrinho espera. Sem pedido na casa, só há o carrinho. */
    @Test fun cancelarOPedidoJaFeitoNaoEsvaziaOQueEstaMontando() {
        val telas: List<() -> Papo> = listOf(
            { Papo("12:00").diz("oi", "1", "1", "2", "1", "1", "pronto") }, { naEntrega() }, { naEntrega().diz("1") }, { naEntrega().diz("1", "1") }, { naEntrega().diz("1", "1", "Rua das Flores, 120") },
            { naEntrega().diz("2") }, { naEntrega().diz("2", "4") }, { naEntrega().diz("2", "1") }, { naEntrega().diz("2", "1", "2") },
        )
        val oPedido = listOf("o pedido 14", "o pedido #14", "o pedido número 14", "o pedido nº 14", "o pedido anterior", "meu pedido antigo", "o pedido que fiz", "o pedido que eu fiz", "o pedido que já fiz hoje")
        val soltas = listOf("o anterior", "o que fiz", "o que eu já pedi", "o outro", "o outro pedido", "aquele pedido", "meu último pedido", "o #14")
        val frases = listOf("cancela", "quero cancelar", "pode cancelar", "queria cancelar").flatMap { v -> (oPedido + soltas).map { "$v $it" } } +
            listOf("Moça, cancela o pedido 14 por favor", "desisto do pedido 14", "cancela o pedido 14 porque vai demorar", "cancela o anterior, obrigada")
        for ((i, abre) in telas.withIndex()) {
            val antes = abre().s.pedido
            for (fala in frases) {
                val p = abre().apply { abertos = depoisDoPedido().abertos }.diz(fala); val onde = "tela $i: $fala"
                chamouACasa(onde, p); assertEquals(onde, avisou("o pedido #14. Ele"), p.fala); assertEquals(onde, antes.guardado(), p.s.pedido); assertTrue(onde, p.s.emMontagem)
            }
            for (fala in oPedido.filter { "já" !in it && "nº" !in it }) assertTrue("tela $i, nada na casa: $fala", abre().diz("cancela $fala").s.pedido.montagem.carrinho.isEmpty())
            for (fala in soltas) assertTrue("tela $i, nada na casa: $fala", abre().diz("cancela $fala").s.pedido.montagem.carrinho.isNotEmpty())
            // O de agora, dito como de agora, ainda esvazia com outro na casa.
            for (fala in listOf("cancela", "cancela esse pedido", "cancela o pedido atual", "cancela tudo")) {
                val p = abre().apply { abertos = depoisDoPedido().abertos }.diz(fala); assertEquals(fala, OrderStep.MAIN_MENU, p.s.step); assertTrue(fala, p.s.pedido.montagem.carrinho.isEmpty())
            }
            // Nome de coisa do pedido depois de "o outro" ou número solto é outro assunto.
            for (fala in listOf("cancela o 2", "cancela o outro refrigerante", "não cancela o pedido 14")) assertTrue("tela $i: $fala", abre().apply { abertos = depoisDoPedido().abertos }.diz(fala).fala?.startsWith("Avisei a casa que você quer cancelar") != true)
        }
        val dois = depoisDoPedido().abertos + depoisDoPedido().abertos.map { it.copy(id = "o15", orderNumber = 15) }
        fun comDois(fala: String) = naEntrega().apply { abertos = dois }.diz(fala).fala
        assertEquals(avisou("o pedido #15. Ele"), comDois("cancela o pedido 15")); assertEquals(avisou(null), comDois("cancela o anterior"))
        assertEquals("esse número não está aberto: a casa vê qual é", avisou(null), comDois("cancela o pedido 99"))
        assertEquals("só o #14 aberto, e ele diz outro número", avisou(null), naEntrega().apply { abertos = depoisDoPedido().abertos }.diz("cancela o pedido 99").fala)
        // De volta ao menu os itens também estão guardados.
        assertEquals(avisou("o pedido #14. Ele"), naEntrega().apply { abertos = depoisDoPedido().abertos }.diz("0", "cancelar").fala)
        // Sem item escolhido não há o que guardar, e o robô não fala de um pedido que não existe.
        for (fala in listOf("cancela o pedido 14", "cancela o anterior")) {
            val p = Papo("12:00").apply { abertos = depoisDoPedido().abertos }.diz("oi", "1", fala); chamouACasa(fala, p)
            assertEquals(fala, "Avisei a casa que você quer cancelar o pedido #14. Ele só está cancelado quando ela confirmar por aqui.\n\nPara voltar ao atendimento automático, mande 0.", p.fala)
        }
    }

    @Test fun figurinhaNaoTocaOCelularDaCasa() {
        val saudou = Papo("12:00").diz("oi", "boa tarde", "tudo bem?")
        assertTrue(saudou.fala, "*1*  🍽️ Fazer pedido" in saudou.fala!!); assertFalse("saudação não é erro", "Não entendi" in saudou.fala!!)
        assertEquals(0, saudou.s.invalidCount)
        val p = Papo("12:00").diz("oi").manda(MediaKind.STICKER)
        assertTrue(p.fala, p.fala!!.startsWith(TextosDaCasa.FIGURINHA + "\n\n*1*  🍽️ Fazer pedido")); assertTrue(p.d.effects.isEmpty())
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
        assertTrue(p.fala, p.fala!!.startsWith("💳 Aceitamos Pix, cartão e dinheiro.\n\n*1*  🍽️ Fazer pedido")); assertEquals(0, p.s.invalidCount)
        assertTrue("logo na primeira mensagem", Papo("12:00").diz("vocês entregam?").fala!!.startsWith("🛵 Entregamos em "))
        val meio = naEntrega().diz("qual a taxa?"); assertEquals(Parte.RECEBER, meio.s.pedido.parte); assertTrue(meio.fala, meio.fala!!.startsWith("🛵 Entregamos em "))
        val ok = naEntrega().diz("1", "1", "Rua das Flores, 120, bairro Centro, ok?"); assertTrue(ok.fala, ok.s.pedido.parte != Parte.ENDERECO)
        val pagar = naEntrega().diz("2", "dinheiro"); assertEquals(Parte.PAGAMENTO, pagar.s.pedido.parte); assertFalse(pagar.fala, pagar.fala!!.startsWith("💳 Aceitamos "))
        val rua = naEntrega().diz("1", "1", "aceita cartão?"); assertEquals("pergunta não vira endereço", Parte.ENDERECO, rua.s.pedido.parte); assertTrue(rua.fala, rua.fala!!.startsWith("💳 Aceitamos "))
        val novo = Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("vocês entregam?")
        assertTrue(novo.fala, Regex("👋 \\*Olá! Que bom ter você aqui\\.\\*\nEste é .*\n\n🛵 Entregamos em .*\n\n🔒 _Usamos seu nome.*Qual é o seu nome\\?\\*", RegexOption.DOT_MATCHES_ALL).matches(novo.fala!!))
        novo.diz("aceita pix?"); assertEquals("💳 Aceitamos Pix, cartão e dinheiro.\n\n*Qual é o seu nome?*", novo.fala)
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
            val p = Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("oi").diz(fala); assertEquals(fala, OrderStep.ASK_NAME, p.s.step)
            assertTrue("$fala | ${p.fala}", p.fala == TextosDaCasa.NOME_RUIM || "Antes, qual é o seu nome?" in p.fala!!)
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
        chamouACasa("errei", noMenuComPedido().diz("errei"))
        // Falar com o menu não para o robô.
        for (fala in listOf("1 por favor", "pode ser o 1", "bom dia pessoal")) {
            assertTrue(fala, noMenuComPedido().diz(fala).d.effects.isEmpty())
        }

        // Contraexemplos: números do menu, saudação, agradecimento, pedido pelo nome do cardápio e dúvida da casa continuam como hoje.
        val um = noMenuComPedido().diz("1")
        assertEquals(OrderStep.PEDIDO, um.s.step); assertTrue(um.d.effects.isEmpty())

        val oi = noMenuComPedido().diz("oi")
        assertEquals(OrderStep.MAIN_MENU, oi.s.step); assertTrue(oi.fala, "*1*  🍽️ Fazer pedido" in oi.fala!!); assertTrue(oi.d.effects.isEmpty())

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
                assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("📦 *Pedido #14*\nEm preparo.")); assertTrue("$passo $fala", p.d.effects.isEmpty())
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
            "aceita pix?" to "💳 Aceitamos ",
            "quero saber se aceita cartão" to "💳 Aceitamos ",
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
            assertTrue("$fala: ${p.fala}", p.fala!!.startsWith("O pedido #14 consta como entregue.\n")); assertTrue(fala, "*1*  🍽️ Fazer pedido" in p.fala!!)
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

    /** Quem conta o que houve com o pedido entregue precisa da casa, mesmo com "entrega", "troco" ou o nome do prato na frase. */
    @Test fun quemContaOQueHouveDepoisDaEntregaChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "ele levou meu troco", "não me deu o troco", "faltou troco", "ficou me devendo 5 reais", "levou o troco", "valeu motoboy, levou meu troco", "troco veio errado", "cadê meu troco",
            "o pix saiu duas vezes da minha conta", "o pix saiu duas vezes da minha conta, olha ai", "o rapaz da entrega deixou no vizinho e o vizinho viajou", "o entregador ligou e caiu, não consigo retornar",
            "já faz mais de uma hora e nada", "ja faz mais de uma hora e nada, meus filho ta chorando de fome", "a marmita dela tá com bacon", "descobri agora que minha visita é vegetariana e a marmita dela ta com bacon",
            "o menino da entrega largou a marmita na chuva", "a entrega foi parar na outra rua", "o cachorro comeu a marmita que ele deixou no portão", "ele deixou a entrega no portão, tem muita gente passando",
            "o moço da entrega não esperou eu descer", "o rapaz deixou a marmita no vizinho. pode ver isso?", "o motoboy não entregou certo a marmita", "o vizinho comeu minha marmita", "alguém pegou a marmita na portaria", "o rapaz deixou no vizinho, quero uma solução", "minha marmita tá sem talher", "o entregador cobrou 10 reais de taxa",
            "quero meu troco", "quero meu troco de volta", "preciso do meu troco", "e o troco?", "e o meu troco?", "falta meu troco", "tô sem meu troco", "manda meu troco no pix", "não voltou com o troco", "ele não voltou com o troco",
            "o rapaz foi buscar troco e não voltou", "paguei 50 e ele não voltou com o troco", "cadê o troco?", "e o troco", "paguei 2 marmitas, e o troco?", "ele deixou 2 marmitas, e o troco nada", "fiquei sem troco", "ele falou que não tem troco", "troco", "passei o cartão e foi duas vezes", "o pix foi descontado duas vezes",
            "o cachorro comeu a marmita", "o cachorro do vizinho comeu a marmita toda", "meu filho não comeu a marmita toda, tava fria", "a marmita nem matou a fome", "o entregador perguntou o endereço e foi embora com a marmita",
            "quando o entregador traz o troco?", "o rapaz leva o troco hoje ainda?", "vocês trazem o troco amanhã?",
            // A compra na mesma mensagem não cala o troco que faltou.
            "ele saiu sem dar troco e quero mais uma marmita", "fiquei sem troco, quero uma marmita", "o troco sumiu, quero uma marmita no lugar", "sem troco de novo, quero outra marmita", "manda mais uma marmita, desconta o troco",
            "chegou uma marmita sem troco", "veio 2 marmitas sem troco", "entregaram uma marmita sem troco", "Quero uma marmita, e o troco?", "deixa meu troco com o porteiro",
            // Elogio com outra coisa junto não é só elogio.
            "a gente devorou a marmita e a coca ficou com o entregador", "a marmita rendeu e o entregador quebrou meu vaso", "a marmita deu pra dois mas pedi pra quatro", "meu filho comeu a marmita toda, só que o entregador foi embora com a sacola",
            "manda talher", "manda sachê", "manda mais um talher", "manda 2 talher", "uai, ocês pode mandar um guardanapo a mais e uma colher? aqui num tem nada",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) chamouACasa("$casa $passo $fala", p.diz(fala))
    }

    /** Quem comeu tudo e adoeceu não está elogiando: a saúde vem antes do elogio e do relato, e o cliente lê do SAMU. */
    @Test fun comeuTudoEAdoeceuNaoEElogio() {
        for (passo in passosComPedidoFeito) for (fala in listOf("meu filho comeu a marmita toda e tá com diarreia", "comeu tudo e vomitou", "ele levou meu troco e a marmita me fez mal")) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) {
            chamouACasa("$casa $passo $fala", p.diz(fala)); assertEquals("$casa $passo $fala", TextosDaCasa.PASSOU_MAL, p.fala)
        }
    }

    /** O outro lado, que é venda: pergunta e pedido novo depois da entrega continuam com o robô. */
    @Test fun perguntaECompraDepoisDaEntregaSeguemComORobo() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "vocês aceitam pix?", "aceita cartão", "qual a taxa pro centro", "entrega no jardim américa?", "tem marmita hoje", "quero outra marmita", "leva troco pra 100", "manda mais uma igual", "tem promoção", "que horas fecham",
            "tem troco pra 100?", "preciso de troco pra 100", "troco pra 50", "troco para R$ 200,00", "troco, é pra 50", "troco pra cinquenta", "tem troco?", "tem troco", "vocês têm troco?", "vocês levam troco?", "o entregador leva troco?", "leva troco", "boa noite, quero uma marmita m. não precisa de troco", "2 marmitas sem troco", "manda mais uma marmita, preciso de troco", "taxa de entrega",
            "meu filho comeu a marmita toda", "a gente devorou a marmita", "meu marido repetiu a marmita", "a marmita rendeu", "a marmita matou a fome", "vocês capricharam na marmita", "a entrega surpreendeu", "a marmita deu pra dois",
            "minha filha escolheu a marmita de frango", "ela preferiu marmita de carne", "minha amiga indicou a marmita de vocês", "meu irmão perguntou o preço da marmita", "o pessoal resolveu almoçar marmita",
            "manda mais duas com talher", "manda outra igual com talher", "manda uma coca e talher", "manda uma marmita com talher", "ontem comi aí e adorei, tem hoje?", "minha irmã pediu e gostou, quero igual", "entregam no centro", "pix ou cartão",
            "já acabou a marmita", "acabou a marmita de frango", "a taxa mudou", "vocês mudaram o horário", "aumentou a entrega",
            "meu marido adorou a marmita, manda mais uma", "meu filho gostou da marmita quero mais 2", "minha sogra chegou de repente, da pra acrescentar mais uma marmita de qualquer coisa",
            "minha vizinha comprou aí, vocês entregam no centro", "meu cartão tá sem limite, aceita pix", "minha filha tá querendo uma marmita", "meu filho pediu uma marmita", "bateu aquela fome", "é pra minha filha que tá com fome", "meu filho tá doido pra comer a marmita de vocês", "meu dinheiro tá trocado", "deu saudade da marmita", "minha amiga falou que a marmita é boa", "esqueceu de mandar o cardápio",
            "meu bairro tá na área de entrega", "a visita ficou, manda mais 2 marmitas", "meu irmão chegou quero 3 marmitas", "o preço da marmita aumentou", "voltou a entrega no centro", "minha mãe amou a marmita", "a entrega chegou certinho",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) {
            p.diz(fala); assertTrue("$casa $passo $fala: ${p.fala}", p.d.effects.isEmpty()); assertTrue("$casa $passo $fala", p.s.step != OrderStep.HANDOFF)
        }
    }

    /** O troco que não voltou e o Pix que saiu duas vezes são dinheiro dele em qualquer momento; o troco que ele pede para levar, não. */
    @Test fun trocoQueNaoVoltouEDinheiroDele() {
        for (fala in listOf(
            "ele levou meu troco", "o motoboy ficou com o troco", "ficaram com meu troco", "não me deu o troco", "o rapaz nao devolveu meu troco", "não voltou com o troco", "faltou o meu troco", "faltou troco ontem", "da outra vez esqueceram o troco", "quero meu troco", "manda meu troco no pix", "passei o cartão e foi duas vezes", "o pix foi descontado duas vezes", "ficou me devendo 5 reais",
            "vocês me devem 10 reais", "troco veio errado", "o troco veio a menos", "cadê meu troco", "cadê o meu troco?", "levou o troco", "o pix saiu duas vezes da minha conta", "o valor foi duas vezes",
        )) assertTrue(fala, cobraDinheiro(normalizeCommand(fala)))
        for (fala in listOf(
            "leva troco pra 100", "levou troco?", "ele levou o troco pra 100?", "ele levou o troco?", "tem troco?", "o entregador tem troco?", "preciso de troco pra 100", "não precisa de troco", "nao precisa levar troco", "faltou o troco pra 100", "faltou o troco, é pra 100", "troco errado, é pra 50", "deixa meu troco com o porteiro", "meu troco é de 100", "não esquece meu troco", "meu troco pode ser no pix", "não quero meu troco", "quero mudar meu troco", "metade no pix e metade em dinheiro, meu troco é de 100", "coloquei o troco errado", "esqueceu o troco", "cadê o troco", "faltou troco", "meu troco é pra 50", "quanto é meu troco?",
            "não tenho troco", "da outra vez ele não tinha troco", "nao tem troco pra 50?", "quanto eu tô devendo", "esqueci de pedir troco", "sem troco", "estou esperando o troco", "o pix foi", "o pix saiu agora", "paguei em 2x",
        )) assertFalse(fala, cobraDinheiro(normalizeCommand(fala)))
        chamouACasa("primeira conversa", Papo("12:00").diz("ele levou meu troco"))
    }

    /** Quem corrige o troco antes de confirmar está comprando: a conversa segue. O troco de outro dia é cobrança, e o "pra 50" não fica anotado. */
    @Test fun corrigirOTrocoNoMeioDoPedidoNaoParaOPedido() {
        val telas = mapOf("resumo" to { emDinheiroNoResumo() }, "observação" to { emDinheiroNoResumo().diz("2") }, "pagamento" to { naEntrega().diz("1", "1", "Rua das Flores, 120", "1") }, "troco" to { naEntrega().diz("1", "1", "Rua das Flores, 120", "1", "4") })
        for ((tela, abre) in telas) {
            for (fala in listOf("troco errado, é pra 500", "faltou o troco, é pra 500", "coloquei o troco errado", "esqueceu o troco", "cadê o troco", "faltou troco")) {
                val p = abre().diz(fala); assertEquals("$tela $fala: ${p.fala}", OrderStep.PEDIDO, p.s.step); assertTrue("$tela $fala", p.d.effects.isEmpty())
            }
            for (fala in listOf("ele levou meu troco", "cadê meu troco", "vocês me devem 5 reais", "faltou troco ontem", "da outra vez esqueceram o troco", "quero meu troco", "preciso do meu troco", "falta meu troco", "tô sem meu troco")) chamouACasa("$tela $fala", abre().diz(fala))
            // Recado sobre o troco deste pedido não é cobrança.
            for (fala in listOf("deixa meu troco com o porteiro", "meu troco é de 100", "não esquece meu troco", "meu troco pode ser no pix")) {
                val p = abre().diz(fala); assertEquals("$tela $fala: ${p.fala}", OrderStep.PEDIDO, p.s.step); assertTrue("$tela $fala", p.d.effects.isEmpty())
            }
            val p = abre().diz("ele não trouxe troco ontem, manda troco pra 500"); chamouACasa(tela, p)
            assertEquals(tela, "O troco não ficou anotado: confira antes de confirmar o pedido.\n\n" + TextosDaCasa.PESSOA, p.fala); assertTrue(tela, p.s.pedido.montagem.carrinho.isNotEmpty())
        }
        assertEquals("depois da entrega não há troco a anotar", TextosDaCasa.PESSOA, recemEntregue().diz("ele não trouxe troco ontem, manda troco pra 500").fala)
    }

    @Test fun queixaDoQueChegouChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "Achei um cabelo na comida", "a comida estava ruim", "veio vazando", "esqueceram a coca", "veio trocado", "trocaram meu pedido",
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
            "tinha um cabelo na marmita", "veio só uma marmita", "veio vazando", "esqueceram a coca", "trocaram a marmita",
        )) {
            val p = aberto(passo, hora).diz(fala); assertEquals("$passo $hora $fala", TextosDaCasa.PESSOA, p.fala); chamouACasa("$passo $hora $fala", p)
        }
        assertTrue(aberto(OrderStep.MAIN_MENU).diz("quero mais uma marmita").d.effects.isEmpty())
        // Não é queixa, mas o robô também não respondeu: a casa lê.
        for (fala in listOf("achei caro o frete", "meu dinheiro tá trocado")) chamouACasa(fala, aberto(OrderStep.MAIN_MENU).diz(fala))
        // Com o pedido na casa, "quero outra" é recado dele, como antes: ela ainda pode acrescentar. Não é a queixa.
        val outra = aberto(OrderStep.MAIN_MENU).diz("veio muito boa, quero outra")
        assertEquals(TextosDaCasa.recado(14), outra.fala); chamouACasa("veio muito boa, quero outra", outra)
        // Sem pedido aberto nem entrega recente, como antes.
        assertTrue(Papo("12:00").diz("oi", "veio vazando").d.effects.isEmpty())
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

    /** Cancelar uma parte não é cancelar o pedido: a casa é chamada, e o robô não diz que ele quer cancelar tudo. */
    @Test fun cancelarUmaParteNaoDizQueQuerCancelarOPedido() {
        fun aberto(passo: OrderStep) = depoisDoPedido().apply { s = OrderConversationState(step = passo, orderKey = "k0") }
        val parte = listOf("marmita", "pizza", "quentinha").flatMap { prato -> listOf(
            "cancela só a segunda $prato", "cancela só a $prato", "cancela a $prato de frango", "pode cancelar a $prato grande", "quero cancelar uma $prato", "cancela uma das ${prato}s",
            "cancela somente a $prato com ovo", "cancela duas ${prato}s", "desisti da $prato de frango", "cancela minha $prato de carne por favor",
        ) } + listOf("cancela só a coca", "cancela a coca", "cancela coca", "quero cancelar o suco", "cancela apenas o refrigerante")
        val inteiro = listOf("marmita", "pizza", "quentinha").flatMap { prato -> listOf(
            "cancela a $prato", "cancela minha $prato", "cancela a $prato por favor", "cancela a $prato que eu pedi", "cancela a $prato, vai demorar muito", "desisti da $prato",
        ) } + listOf("cancela", "cancela só o pedido", "cancela só esse pedido", "cancela tudo", "quero cancelar o pedido de ontem")
        for (passo in passosComPedidoFeito) {
            for (fala in parte) { val p = aberto(passo).diz(fala); assertEquals("$passo $fala", TextosDaCasa.PESSOA, p.fala); chamouACasa("$passo $fala", p) }
            for (fala in inteiro) { val p = aberto(passo).diz(fala); assertEquals("$passo $fala", TextosDaCasa.pediuParaCancelar(14), p.fala); chamouACasa("$passo $fala", p) }
        }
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
        // Trocar por outra coisa também é com a casa. Com outro pedido em montagem, nada muda.
        chamouACasa("troca", aberto(OrderStep.MAIN_MENU).diz("não quero mais a marmita, quero a pizza"))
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

    @Test fun perguntaNaMontagemRespeitaFolgaDeDuvidasEDepoisChamaACasa() {
        val p = Papo("12:00").diz("oi", "1", "1")
        repeat(5) {
            p.diz("serve quantas pessoas?")
            assertTrue(p.fala, "Essa eu não sei responder." in p.fala!!)
            assertEquals(OrderStep.PEDIDO, p.s.step)
            assertEquals(0, p.s.invalidCount)
        }
        repeat(2) {
            p.diz("serve quantas pessoas?")
            assertTrue(p.fala, "Essa eu não sei responder." in p.fala!!)
            assertEquals(OrderStep.PEDIDO, p.s.step)
        }
        p.diz("serve quantas pessoas?"); chamouACasa("depois da folga", p)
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
        assertEquals("👋 Olá, *Rafael*!\n\n$aviso\n\n$lista", primeira.fala); assertEquals(OrderStep.PEDIDO, primeira.s.step); assertEquals(aviso, primeira.d.aviso)
        assertTrue(primeira.fala, "*0*  Menu principal" in primeira.fala!!); assertTrue("*2*  🔁 Repetir o último" in primeira.diz("0").fala!!)
        assertTrue("o número escolhe na lista", Papo("12:00").diz(frase, "1").s.pedido.montagem.rascunho != null)
        // No menu.
        assertEquals("$aviso\n\n$lista", Papo("12:00").diz("oi", frase).fala)
        // Cliente novo: o aviso vai nas boas-vindas, e não volta depois do nome.
        val novo = Papo("12:00", cliente = AdegaTestFixture.confirmedCustomer().copy(nameConfirmed = false)).diz(frase)
        assertEquals(OrderStep.ASK_NAME, novo.s.step); assertTrue(novo.fala, aviso !in novo.fala!! && novo.fala!!.endsWith("${TextosDaCasa.NAO_ANOTEI_CURTO} *Qual é o seu nome?*"))
        novo.diz("Ana Paula"); assertEquals(OrderStep.PEDIDO, novo.s.step); assertFalse(novo.fala, aviso in novo.fala!!)
        // Sem quantidade, "sem", "com", vírgula nem frase comprida, tudo como antes.
        for (fala in listOf("marmita", "tem marmita?")) Papo("12:00").diz("oi", fala).let { assertTrue(it.fala, "É esse?" in it.fala!!); assertFalse(it.fala, aviso in it.fala!!) }
        for (fala in listOf("cardápio", "quero pedir")) {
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

    /** Casa que só tem duas Portuguesas: a pergunta chega ao cliente, a pizza dele não anda e a casa só é chamada depois do teto das dúvidas. */
    @Test fun saborQueServeParaDoisPerguntaQualNaConversa() {
        val base = SampleRestaurante.cardapio("pizza")
        val duas = base.copy(lista = base.lista.map { when (it.nome) { "Portuguesa" -> it.copy(nome = "Portuguesa especial"); "Muçarela" -> it.copy(nome = "Portuguesa paulista"); else -> it } })
        for (fala in listOf("portuguesa", "calabresa e portuguesa")) {
            val p = Papo("12:00", duas).diz("oi", "1", "1"); if (p.s.pedido.montagem.tela != Tela.ETAPA) p.diz("1")
            p.diz("grande"); assertTrue(p.fala, "Portuguesa paulista" in p.fala!!)
            val etapa = p.s.pedido.montagem.etapaId
            p.diz(fala)
            assertTrue(p.fala, "Tem mais de uma opção com \"portuguesa\":" in p.fala!!)
            assertTrue(p.fala, "Portuguesa especial · R$ 56,00: número " in p.fala!! && "Portuguesa paulista · R$ 48,00: número " in p.fala!!)
            assertFalse(p.fala, "não está nesta lista" in p.fala!!)
            assertEquals(etapa, p.s.pedido.montagem.etapaId); assertTrue(p.s.pedido.montagem.marcados.isEmpty()); assertEquals("", p.s.pedido.observacao)
            assertEquals("a pergunta de volta não é erro", 0, p.s.invalidCount); assertEquals(OrderStep.PEDIDO, p.s.step)
            p.diz("portuguesa especial"); assertEquals(1, p.s.pedido.montagem.marcados.size)
            // Insistir sempre no mesmo nome não prende ninguém: passado o teto, a casa é chamada.
            repeat(5) { p.diz("portuguesa") }; assertEquals(OrderStep.PEDIDO, p.s.step); assertEquals(0, p.s.invalidCount)
            repeat(4) { if (p.s.step == OrderStep.PEDIDO) p.diz("portuguesa") }
            assertEquals(OrderStep.HANDOFF, p.s.step)
        }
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
            if (conhecido) assertTrue(p.fala, "🕐 Demos uma pausa" in p.fala!! || "🕐 Estamos fechados agora." in p.fala!!)
        }
    }

    /** "Rua das Flores" no pedido e, depois de confirmar, o número que faltou: a casa precisa saber antes de o entregador sair. */
    @Test fun numeroDaCasaDepoisDeConfirmarChamaACasa() {
        val recado = TextosDaCasa.recado(14)
        for (passo in listOf(OrderStep.COMPLETE, OrderStep.MAIN_MENU)) for (situacao in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
            fun p() = depoisDoPedido().apply { s = s.copy(step = passo); abertos = abertos.map { it.copy(status = situacao) } }
            for (fala in listOf(
                "120", "n 120", "nº 120", "n° 120", "número 120", "Numero: 120", "casa 3", "apto 3", "ap 12 bloco 2", "é o número 120", "casa 120, apto 2", "casa 2", "apto 3", "bloco 2", "número 6", "120b", "6", "100", "50,00", "R$ 50",
            )) { val q = p().diz(fala); assertEquals("$passo $fala", recado, q.fala); chamouACasa("$passo $fala", q) }
            // "Nº 2" no menu é a opção; na tela final não há lista, e é o endereço.
            for (fala in listOf("n 2", "nº 2", "número 2", "Numero: 3")) p().diz(fala).let { q ->
                if (passo == OrderStep.COMPLETE) { assertEquals(fala, recado, q.fala); chamouACasa(fala, q) } else { assertFalse("$fala: ${q.fala}", recado == q.fala); assertTrue(fala, q.d.effects.isEmpty()) }
            }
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

    @Test fun queixaQueCitaOPratoDepoisDaEntregaChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "marmita com bicho", "marmita com cabelo", "uma marmita azeda", "duas marmitas estragadas", "marmita fria, sem tempero, horrível", "muito ruim, marmita sem carne", "chegou uma marmita só",
            "mandaram 2 marmitas, pedi 3",
        )) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) { p.diz(fala); assertEquals("$casa $passo $fala", TextosDaCasa.PESSOA, p.fala); chamouACasa("$casa $passo $fala", p) }
        for (passo in passosComPedidoFeito) for (fala in listOf("x bacon frio", "x-bacon frio", "x bacon murcho", "x-tudo amassado", "era x salada")) chamouACasa("$passo $fala", recemEntregue(passo).apply { cardapio = SampleRestaurante.cardapio("hamburguer") }.diz(fala))
        // Entregue há pouco: o aviso é só para quem está pedindo.
        for (passo in passosComPedidoFeito) {
            val sem = recemEntregue(passo).diz("marmita sem salada"); assertFalse("$passo ${sem.fala}", TextosDaCasa.NAO_ANOTEI in sem.fala!!)
            val com = recemEntregue(passo).diz("quero 2 marmitas sem salada"); assertTrue("$passo ${com.fala}", TextosDaCasa.NAO_ANOTEI in com.fala!!); assertEquals(OrderStep.PEDIDO, com.s.step)
        }
        for (fala in listOf("quero uma coca bem gelada", "a marmita era uma delícia", "me vê uma água bem fria", "quero uma pizza de frios", "adorei, manda outra marmita", "2 marmitas g, pix")) recemEntregue().diz(fala).let { assertTrue("$fala: ${it.fala}", it.d.effects.isEmpty()) }
    }

    /** Queixa é a comida, ou o que ele recebeu, com defeito. O defeito da geladeira dele não passa para a marmita que ele pede. */
    @Test fun defeitoDeOutraCoisaNaoCalaOPedido() {
        for (fala in listOf(
            "minha geladeira está estragada, quero 2 marmitas", "o micro-ondas aqui de casa estragado, manda uma marmita", "a geladeira estragada manda uma marmita", "minha comida ficou estragada, quero uma marmita",
            "2 marmitas, a geladeira tá estragada",
        )) for ((onde, p) in listOf("primeira" to Papo("12:00"), "menu" to Papo("12:00").diz("oi"), "montagem" to Papo("12:00").diz("oi", "1"), "entregue há dias" to recemEntregue(haMinutos = 3_000)))
            assertTrue("$onde $fala: ${p.diz(fala).fala}", p.d.effects.isEmpty())
        for (fala in listOf("bolo com bichinhos", "vocês fazem bolo com bichinhos?")) for (p in listOf(Papo("12:00", SampleRestaurante.cardapio("doces")), Papo("12:00", SampleRestaurante.cardapio("doces")).diz("oi")))
            assertTrue("$fala: ${p.diz(fala).fala}", p.d.effects.isEmpty())
        for (fala in listOf("Rua A 10, portão branco que está estragado", "Rua A 10, tem bicho solto no quintal")) {
            val p = naEntrega().diz("1", "1"); assertEquals(Parte.ENDERECO, p.s.pedido.parte); p.diz(fala)
            assertTrue("$fala: ${p.fala}", p.d.effects.isEmpty()); assertTrue(fala, p.s.pedido.parte != Parte.ENDERECO)
        }
    }

    @Test fun quemPedeDeNovoDepoisDaEntregaNaoViraQueixa() {
        for (passo in passosComPedidoFeito) for ((casa, falas) in listOf(
            "marmita" to listOf(
                "era só isso, quero marmita", "queria uma marmita, era pra levar", "já era hora, quero marmita", "tava com uma fome horrível, quero marmita", "tava com uma fome horrível quero marmita",
                "recebi um cupom só hoje, quero 2 marmitas", "recebi ontem e pedi 2, adorei, quero mais 2", "quero marmita com salada fria", "marmita fria pra congelar", "vende carne crua?",
            ),
            "salgados" to listOf("tem coxinha crua pra fritar?"), "pastel" to listOf("quero 10 pastel de carne cru"), "japonesa" to listOf("quero sem peixe cru", "quero sashimi, peixe cru"), "doces" to listOf("bolo com bichinhos"),
        )) for (fala in falas) {
            val p = recemEntregue(passo).apply { cardapio = SampleRestaurante.cardapio(casa) }.diz(fala)
            assertTrue("$passo $casa $fala: ${p.fala}", p.d.effects.isEmpty()); assertTrue("$passo $fala", p.s.step != OrderStep.HANDOFF)
            // Com pedido na casa, o que ele escreve pode ir para ela como recado, nunca como queixa.
            val aberto = depoisDoPedido().apply { cardapio = SampleRestaurante.cardapio(casa); s = s.copy(step = passo) }.diz(fala); assertTrue("aberto $passo $fala", aberto.fala != TextosDaCasa.PESSOA)
        }
    }

    @Test fun pedirOutraContandoODefeitoContinuaQueixa() {
        for (passo in passosComPedidoFeito) for (fala in listOf(
            "veio estragada, quero outra", "a marmita tá estragada, quero outra", "a marmita tava horrível, quero outra", "mandaram a marmita amassada, manda outra", "comi a marmita, passei mal", "quero uma marmita, a de ontem me fez mal",
            "marmita sem gosto", "marmita vazia", "marmita toda revirada", "a marmita abriu na sacola", "a marmita vazou", "pedi 3 marmitas, mandaram 2",
        )) {
            chamouACasa("entregue $passo $fala", recemEntregue(passo).diz(fala))
            chamouACasa("aberto $passo $fala", depoisDoPedido().apply { s = s.copy(step = passo) }.diz(fala))
        }
        // "E minha marmita?" no prazo pergunta do pedido. Entregue ou atrasado, é quem não recebeu.
        for (passo in passosComPedidoFeito) {
            chamouACasa("entregue $passo", recemEntregue(passo).diz("e minha marmita?")); chamouACasa("atrasado $passo", comPromessa(passo, "11:50").diz("e minha marmita?"))
            // O x-bacon da hamburgueria vale o mesmo que a marmita.
            fun xBacon(ate: String) = comPromessa(passo, ate).apply { cardapio = SampleRestaurante.cardapio("hamburguer") }.diz("e meu x-bacon?")
            chamouACasa("x-bacon atrasado $passo", xBacon("11:50")); assertTrue(xBacon("12:30").fala!!.startsWith("📦 *Pedido #14*"))
            val p = comPromessa(passo, "12:30").diz("e minha marmita?"); assertTrue(p.fala, p.fala!!.startsWith("📦 *Pedido #14*\nEm preparo.\n🕐 Previsão: ") && p.d.effects.isEmpty())
        }
        for (passo in passosComPedidoFeito) for ((casa, fala) in listOf("pizza" to "pizza de calabresa fria", "japonesa" to "temaki estragado")) chamouACasa("$passo $fala", depoisDoPedido().apply { cardapio = SampleRestaurante.cardapio(casa); s = s.copy(step = passo) }.diz(fala))
        for (fala in listOf("veio estragada, quero outra", "a marmita de ontem me fez mal, quero 2 marmitas", "passei mal com a marmita", "comi a marmita, passei mal")) chamouACasa(fala, Papo("12:00").diz("oi", fala))
    }

    @Test fun comidaQueFezMalChamaACasaEmQualquerMomento() {
        for (fala in listOf("marmita com bicho", "marmita com cabelo", "tinha um cabelo na marmita", "duas marmitas estragadas", "a marmita de ontem me fez mal", "a comida fez mal pra minha filha")) {
            for ((onde, p) in listOf(
                "primeira" to Papo("12:00"), "menu" to Papo("12:00").diz("oi"), "sem nome" to Papo("12:00", cliente = AdegaTestFixture.confirmedCustomer().copy(nameConfirmed = false)), "montagem" to Papo("12:00").diz("oi", "1"),
                "endereço" to naEntrega(), "fechada" to Papo("15:30"), "aberto" to depoisDoPedido(), "aberto no menu" to depoisDoPedido().apply { s = s.copy(step = OrderStep.MAIN_MENU) }, "entregue há dias" to recemEntregue(haMinutos = 3_000),
            )) chamouACasa("$onde $fala", p.diz(fala))
        }
        for (fala in listOf("marmita sem carne", "marmita sem cebola", "marmita com cabelo de anjo", "frango com quiabo", "não faz mal, quero uma marmita", "quero uma marmita, a campainha está estragada")) for (p in listOf(Papo("12:00"), Papo("12:00").diz("oi")))
            assertTrue(fala, p.diz(fala).d.effects.none { it is OrderEffect.MarkAttention })
        assertEquals(OrderStep.PEDIDO, Papo("12:00", SampleRestaurante.cardapio("hamburguer")).diz("x-salada sem cebola").s.step)
        // O nome do prato da casa não é queixa.
        val c = SampleRestaurante.cardapio("marmita"); val prato = c.itens.first { it.ativo }
        val casa = c.copy(itens = c.itens.map { if (it.id == prato.id) it.copy(nome = "Macarrão com cabelo de milho") else it })
        assertTrue(Papo("12:00", casa).diz("oi", "quero macarrão com cabelo de milho").d.effects.none { it is OrderEffect.MarkAttention })
        // Na observação é o próprio recado, e "Cabelo" pode ser o nome dele.
        assertTrue(Papo("12:00", cliente = AdegaTestFixture.confirmedCustomer().copy(nameConfirmed = false)).diz("oi", "João Cabelo").d.effects.none { it is OrderEffect.MarkAttention })
    }

    @Test fun eraComONomeDoPratoCorrigeOPedidoFeito() {
        val recado = TextosDaCasa.recado(14)
        for (passo in passosComPedidoFeito) for (situacao in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
            fun p(casa: String) = depoisDoPedido().apply { cardapio = SampleRestaurante.cardapio(casa); s = s.copy(step = passo); abertos = abertos.map { it.copy(status = situacao) } }
            for ((casa, fala) in listOf("hamburguer" to "era x salada", "hamburguer" to "era x-salada", "marmita" to "era marmita g", "marmita" to "a marmita era g", "marmita" to "eram 2 marmitas")) {
                val q = p(casa).diz(fala); assertEquals("$passo $situacao $fala", recado, q.fala); chamouACasa("$passo $situacao $fala", q)
            }
        }
    }

    @Test fun cobrarOuNegarOPratoDoPedidoFeitoChamaACasa() {
        val falas = listOf("hamburguer" to listOf("e o x bacon", "e o x-bacon?", "x bacon não é", "x-bacon não é", "não é x bacon", "não é o x-bacon"), "marmita" to listOf("e a marmita?", "e a marmita", "marmita não é", "não é marmita"))
        for ((casa, frases) in falas) for (fala in frases) {
            for (passo in passosComPedidoFeito) {
                for (situacao in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
                    val p = depoisDoPedido().apply { cardapio = SampleRestaurante.cardapio(casa); s = s.copy(step = passo); abertos = abertos.map { it.copy(status = situacao) } }.diz(fala)
                    assertEquals("$passo $situacao $fala", TextosDaCasa.recado(14), p.fala); chamouACasa("$passo $situacao $fala", p)
                }
                chamouACasa("entregue $passo $fala", recemEntregue(passo).apply { cardapio = SampleRestaurante.cardapio(casa) }.diz(fala))
            }
            // Sem pedido, ou com a entrega de ontem, não há o que cobrar.
            assertTrue(fala, Papo("12:00").apply { cardapio = SampleRestaurante.cardapio(casa) }.diz("oi", fala).d.effects.isEmpty())
            assertTrue(fala, recemEntregue(haMinutos = 1_500).apply { cardapio = SampleRestaurante.cardapio(casa) }.diz(fala).d.effects.isEmpty())
        }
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

        for (dito in listOf("sim, isso mesmo", "ok ok")) assertEquals(dito, listOf(10), perguntado().diz(dito).levou())
        for (dito in listOf("não, 1", "não, só 1")) assertEquals(dito, listOf(1), perguntado().diz(dito).levou())
        val mesmo = perguntado().diz("não, 10")
        assertTrue(mesmo.fala, "10 vezes mesmo?" in mesmo.fala!!); assertTrue(mesmo.s.pedido.montagem.carrinho.isEmpty()); assertEquals(0, mesmo.s.invalidCount)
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

    /** Da lista aberta ao resumo, retirando no balcão. */
    private fun Papo.ateOResumo(): Papo = diz("1", "2", "1", "1", "pronto", "1", "2", "1").also { assertEquals(it.fala, Parte.RESUMO, it.s.pedido.parte) }
    private fun Papo.lembra() = "Você escreveu no começo" in fala!!

    /** "Sem cebola" escrito no começo volta no alto do resumo, e nunca vira recado da casa sozinho. */
    @Test fun oResumoLembraOPedidoEspecialDaFraseDoComeco() {
        val frase = "quero 2 marmitas de bife sem cebola"
        val lembrete = "Você escreveu no começo: \"$frase\". Se faltou algum recado, como *sem cebola*, mande *2* e escreva só o recado."
        for ((onde, p) in listOf(
            "primeira mensagem" to Papo("12:00").diz(frase),
            "no menu" to Papo("12:00").diz("oi", frase),
            "na lista" to Papo("12:00").diz("oi", "1", frase),
            "antes do nome" to Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz(frase, "Ana Paula"),
            "com 0 no meio" to Papo("12:00").diz(frase, "0", "1"),
        )) {
            val r = p.ateOResumo()
            assertTrue("$onde: ${r.fala}", lembrete in r.fala!!); assertEquals(onde, "", r.s.pedido.observacao)
        }
        // A primeira frase vale: a segunda não troca.
        assertTrue(lembrete in Papo("12:00").diz(frase, "marmita sem arroz").ateOResumo().fala!!)
        // O que ele fez no meio.
        val feito = Papo("12:00").diz(frase).ateOResumo().diz("2", "sem cebola"); assertFalse(feito.fala, feito.lembra())
        val outro = Papo("12:00").diz(frase).ateOResumo().diz("2", "mandar talher"); assertTrue(outro.fala, outro.lembra())
        // Copiou a frase inteira: a observação vai como ele escreveu.
        val comCoca = "quero 2 marmitas de bife sem cebola e 1 coca"
        val copiou = Papo("12:00").diz(comCoca).ateOResumo().diz("2", comCoca)
        assertEquals(comCoca, copiou.s.pedido.observacao); assertFalse(copiou.fala, copiou.lembra())
    }

    /** Os números da casa: conversas em que dava para pedir, quantas começaram numa frase e quantas de cada viraram pedido. */
    @Test fun contaAsConversasEAsQueComecaramComOPedidoNumaFrase() {
        val frase = "quero 2 marmitas de bife sem cebola"
        /** O que cada mensagem soma, como o coordenador faz: o estado de antes contra o que ficou. */
        fun somas(p: Papo, vararg falas: String) = falas.fold(emptyList<ContagemDeConversas>()) { achadas, fala ->
            val antes = p.s.takeUnless { p.venceu }
            p.diz(fala)
            achadas + listOfNotNull(somaDaContagem(antes, p.s, criouPedido = false))
        }
        val conversa = ContagemDeConversas(conversa = true)
        val frasePrimeiro = ContagemDeConversas(conversa = true, comFrase = true)
        assertEquals(listOf(conversa), somas(Papo("12:00"), "oi", "1", "0", "cancelar", "1"))
        assertEquals(listOf(frasePrimeiro), somas(Papo("12:00"), frase, "0", "1"))
        assertEquals("sem pedido especial também é frase", listOf(frasePrimeiro), somas(Papo("12:00"), "quero 2 marmitas de frango"))
        assertEquals(listOf(conversa, ContagemDeConversas(comFrase = true)), somas(Papo("12:00"), "oi", frase, frase))
        assertEquals(listOf(frasePrimeiro), somas(Papo("12:00", cliente = AdegaTestFixture.newCustomer()), frase, "Ana Paula"))
        assertEquals("casa fechada não conta", emptyList<ContagemDeConversas>(), somas(Papo("20:00"), "oi", frase))
        val comPedidoNaCasa = Papo("12:00").also { it.abertos = listOf(AdegaTestFixture.sampleOrder(orderNumber = 14, status = OrderStatus.ACCEPTED, createdAt = MEIO_DIA - 1_800_000L)) }
        assertEquals("quem fala do pedido dele não é conversa nova", emptyList<ContagemDeConversas>(), somas(comPedidoNaCasa, "oi", frase))
        // Duas horas parado: é outra conversa.
        val parado = Papo("12:00").diz("oi").also { it.venceu = true }
        assertEquals(listOf(conversa), somas(parado, "oi"))
        // Virou pedido: conta conforme o que a conversa era antes de confirmar.
        fun confirmada(p: Papo) = somaDaContagem(p.s, OrderConversationState(step = OrderStep.COMPLETE, orderKey = "x"), criouPedido = true)
        assertEquals(ContagemDeConversas(virouPedido = true), confirmada(Papo("12:00").diz("oi")))
        assertEquals(ContagemDeConversas(virouPedido = true, pedidoDeFrase = true), confirmada(Papo("12:00").diz(frase).ateOResumo()))
        assertEquals("conversa de antes da conta não vira pedido sem ter entrado", null, confirmada(Papo("12:00")))
        // Sobrevive à gravação, e conversa gravada antes abre sem a marca.
        val s = Papo("12:00").diz(frase).s
        assertEquals(s, OrderStateCodec.decode(OrderStateCodec.encode(s)) { "outra" })
        val antiga = JSONObject(OrderStateCodec.encode(s)).apply { remove("naConta"); remove("comecouComFrase") }
        assertEquals(s.copy(naConta = false, comecouComFrase = false), OrderStateCodec.decode(antiga.toString()) { "outra" })
    }

    @Test fun aFraseNaoPassaDeUmPedidoParaOOutro() {
        val frase = "quero 2 marmitas de bife sem cebola"
        fun guardada(p: Papo) = p.s.pedido.fraseDoComeco
        assertEquals(frase, guardada(Papo("12:00").diz(frase)))
        // Sem pedido especial, pergunta, casa fechada ou pedido já na casa: nada é guardado.
        for (dito in listOf("quero 2 marmitas de frango", "tem marmita sem cebola?", "sem cebola")) assertEquals(dito, "", guardada(Papo("12:00").diz(dito)))
        assertEquals("", guardada(Papo("20:00").diz(frase)))
        assertEquals("", guardada(Papo("12:00").also { it.abertos = listOf(AdegaTestFixture.sampleOrder(orderNumber = 14, status = OrderStatus.ACCEPTED, createdAt = MEIO_DIA - 1_800_000L)) }.diz(frase)))
        // Desistiu, apagou os dados, a conversa venceu ou o pedido anterior foi confirmado.
        for ((como, p) in listOf(
            "cancelar" to Papo("12:00").diz(frase, "cancelar"),
            "apagar" to Papo("12:00").diz(frase, "apagar", "1"),
            "venceu" to Papo("12:00").diz(frase).also { it.venceu = true }.diz("oi"),
            "confirmado" to Papo("12:00").diz(frase).also { it.s = it.s.copy(step = OrderStep.COMPLETE) }.diz("oi"),
        )) assertEquals(como, "", guardada(p))
        val novo = Papo("12:00").diz(frase, "cancelar", "1").ateOResumo(); assertFalse(novo.fala, novo.lembra())
        // Esvaziou o carrinho pelo "Tirar um item": o que ele escreveu era daquele pedido.
        val vazio = Papo("12:00").diz(frase, "1", "2", "1", "1", "pronto"); assertEquals(1, vazio.s.pedido.montagem.carrinho.size)
        vazio.diz("4"); assertTrue(vazio.fala, vazio.s.pedido.montagem.carrinho.isEmpty()); assertEquals("", guardada(vazio))
    }

    /** O emoji de queixa sozinho era calado como um "ok", com o pedido aberto, atrasado ou cancelado. */
    @Test fun emojiDeQueixaSozinhoNuncaECalado() {
        val queixas = listOf("👎", "👎🏽", "😡", "😠", "🤬", "🤢", "🤮", "😤", "😢", "😞", "😒", "🙄", "💩", "😡😡😡", "👍😡")
        val seguemCalados = listOf("👍", "🙏", "😂", "🥳", "🍕", "😭", "👍🏽", "❤️")
        for (passo in passosComPedidoFeito) for (status in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) for (ate in listOf("12:30", "11:50")) {
            for (fala in queixas) comPromessa(passo, ate, status).diz(fala).let { assertEquals("$passo $status $ate $fala", TextosDaCasa.recado(14), it.fala); chamouACasa("$passo $status $ate $fala", it) }
            for (fala in seguemCalados) comPromessa(passo, ate, status).diz(fala).let { assertNull("$passo $status $ate $fala: ${it.fala}", it.fala); assertTrue(fala, it.d.effects.isEmpty()) }
        }
        fun cancelou(passo: OrderStep, pagamento: PaymentMethod) = canceladoPelaCasa(pagamento).apply { s = OrderConversationState(step = passo, orderKey = "k0") }
        for (passo in listOf(OrderStep.START, OrderStep.COMPLETE)) {
            for (fala in queixas) for (pagamento in PaymentMethod.entries) chamouACasa("cancelado $passo $pagamento $fala", cancelou(passo, pagamento).diz(fala))
            for (fala in seguemCalados) cancelou(passo, PaymentMethod.CASH).diz(fala).let { assertNull("cancelado $passo $fala: ${it.fala}", it.fala); assertTrue(fala, it.d.effects.isEmpty()) }
        }
        cancelou(OrderStep.MAIN_MENU, PaymentMethod.CASH).diz("😡").let { assertTrue(it.fala, "*1*  🍽️ Fazer pedido" in it.fala.orEmpty()) }
        // Na espera a casa já foi chamada, e o robô segue quieto.
        val espera = comPromessa(OrderStep.HANDOFF, "11:50").diz("😡"); assertNull(espera.fala); assertTrue(espera.d.effects.isEmpty())
    }

    /** No endereço o emoji nunca vira a rua: o de queixa recebe o aviso do endereço curto, e o "👍" só a pergunta de novo, como antes. */
    @Test fun emojiDeQueixaNoEnderecoNaoViraARua() {
        for (fala in listOf("😡", "👍")) {
            val p = naEntrega().diz("1", "1"); assertEquals(Parte.ENDERECO, p.s.pedido.parte); p.diz(fala)
            assertEquals(fala, Parte.ENDERECO, p.s.pedido.parte); assertNull(fala, p.s.balao); assertNull(fala, p.s.pedido.endereco)
            assertEquals("$fala: ${p.fala}", fala == "😡", "Preciso do endereço completo" in p.fala.orEmpty())
            p.diz("Rua das Flores, 120"); assertEquals(fala, "Rua das Flores, 120", p.s.pedido.endereco)
        }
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
            assertTrue("$passo $status $fala: ${noPrazo.fala}", noPrazo.fala!!.startsWith("📦 *Pedido #14*\n") && "\n🕐 Previsão: entre 11h40 e 12h30.\n" in noPrazo.fala!!)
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
            assertTrue("$passo $fala: ${preparo.fala}", "Em preparo.\n🕐 Previsão: entre 11h40 e 12h30." in preparo.fala!!); assertTrue(preparo.d.effects.isEmpty())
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
            assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("📦 *Pedido #14*\nPronto para retirar.\n") && "Avisei a casa" in p.fala!!); chamouACasa("$passo $fala", p)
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

    /** "🕐 Demos uma pausa nos pedidos" embaixo de "Em preparo" parecia dizer que o pedido dele também parou. */
    @Test fun comPedidoNaCasaFechadaOuEmPausaDizQueEleContinuaValendo() {
        val continua = "Seu pedido continua valendo. Só não estamos recebendo pedido novo agora."
        val buscar = "\nPara saber até que horas dá para buscar, mande *falar com a casa*."
        val paradas = listOf("pausa" to CasaAgora(pausa = Pausa.AteEuVoltar), "fechada" to CasaAgora(fechada = Acabou(null)))
        for (passo in passosComPedidoFeito) for ((nome, casa) in paradas) {
            for (fala in listOf("cadê meu pedido?", "meu pedido", "falta muito?")) {
                val p = comPromessa(passo, "12:30").apply { this.casa = casa }.diz(fala)
                assertTrue("$passo $nome $fala: ${p.fala}", p.fala!!.startsWith("📦 *Pedido #14*\nEm preparo.\n🕐 Previsão: entre 11h40 e 12h30.\n*Total: ") && p.fala!!.endsWith("\n\n$continua"))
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
        noite.diz("oi"); assertEquals("🕐 $continua\nMarmitas: amanhã a partir das 11h", noite.fala)
        noite.diz("oi"); assertNull("o aviso sai uma vez só", noite.fala)
        noite.diz("que horas vocês abrem?"); assertEquals("a pergunta da hora não fica sem resposta", "🕐 $continua\nMarmitas: amanhã a partir das 11h", noite.fala)
        chamouACasa("recado", noite.diz("pode deixar na portaria"))
        // Sem pedido na casa, o aviso é o de antes.
        assertEquals("🕐 Estamos fechados agora.\nMarmitas: amanhã a partir das 11h", Papo("14:30").diz("oi").fala)
        assertTrue(recemEntregue(hora = "14:30").diz("3").fala!!.endsWith("🕐 Estamos fechados agora.\nMarmitas: amanhã a partir das 11h"))
    }

    /** Cliente novo, casa fechada: a pergunta mais comum virava "Não entendi seu nome" três vezes e chamava a casa. */
    @Test
    fun perguntaDaHoraAntesDoNomeComACasaFechada() {
        val aviso = "🕐 Estamos fechados agora.\nMarmitas: amanhã a partir das 11h"
        fun novo(hora: String = "23:30") = Papo(hora, cliente = AdegaTestFixture.newCustomer())
        for (fala in listOf("que horas abre?", "abre hoje?", "qual o horário de vocês?", "estão abertos?")) {
            val p = novo().diz(fala)
            assertTrue("$fala: ${p.fala}", p.fala!!.startsWith("👋") && "\n\n$aviso\n\n" in p.fala!! && p.fala!!.endsWith(TextosDaCasa.QUAL_NOME))
            p.diz(fala); assertEquals("$fala, de novo", "$aviso\n\n${TextosDaCasa.QUAL_NOME}", p.fala)
            assertEquals("segue esperando o nome, sem contar erro", OrderStep.ASK_NAME to 0, p.s.step to p.s.invalidCount)
            p.diz("Bruna Souza"); assertTrue("o nome ainda vale: ${p.fala}", "Prazer, *Bruna Souza*!" in p.fala!! && p.fala!!.endsWith(aviso))
        }
        val depoisDoOi = novo().diz("oi", "que horas abre?")
        assertEquals("$aviso\n\n${TextosDaCasa.QUAL_NOME}", depoisDoOi.fala)
        // Tem teto: outro robô repetindo a pergunta não vira laço.
        val laco = novo(); repeat(12) { laco.diz("que horas abre?") }
        assertEquals(OrderStep.HANDOFF, laco.s.step)
        // Aberta, a resposta é a de sempre, e "oi" fechado continua igual.
        assertTrue("Marmitas: agora, até as 14h." in novo("12:00").diz("oi", "que horas abre?").fala!!)
        assertFalse("Estamos fechados" in novo().diz("oi").fala!!)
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
                assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("🕐 Marmitas: agora, até as 14h.")); assertTrue(p.d.effects.isEmpty())
            }
            for (fala in listOf("que horas vocês entregam?", "que horas chega?", "cadê meu pedido? que horas vocês fecham?")) {
                val p = comPromessa(passo, "12:30").diz(fala); assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("📦 *Pedido #14*\nEm preparo.\n🕐 Previsão: entre 11h40 e 12h30."))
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
            if ("não chegou" !in fala) assertTrue("$passo $fala: ${noPrazo.fala}", noPrazo.fala!!.startsWith("📦 *Pedido #14*\nEm preparo.\n🕐 Previsão: ") && noPrazo.d.effects.isEmpty())
        }
    }

    @Test fun horarioDaCasaComPedidoAtrasadoTrazASituacaoSemCalarORobo() {
        val doPedido = "📦 *Pedido #14*\nEm preparo.\nPassou da hora prevista.\n*Total: "
        val chamar = "Para chamar a casa, mande *falar com a casa*."
        for (passo in passosComPedidoFeito) for (fala in listOf("que horas vocês fecham?", "vocês fecham que horas?")) {
            val p = comPromessa(passo, "11:50").diz(fala)
            assertTrue("$passo $fala: ${p.fala}", p.fala!!.startsWith("🕐 Marmitas: agora, até as 14h.\n\n$doPedido") && "\n\n$chamar\n\n*1*  🍽️ Fazer pedido" in p.fala!!)
            assertEquals(OrderStep.MAIN_MENU, p.s.step); assertTrue(p.d.effects.isEmpty())
            chamouACasa("a frase ensinada funciona", p.diz("falar com a casa"))
            val fechada = comPromessa(passo, "11:50").apply { hora = "14:30" }.diz(fala)
            assertTrue("$passo $fala: ${fechada.fala}", fechada.fala!!.startsWith("🕐 Estamos fechados agora.\nMarmitas: amanhã a partir das 11h\n\n$doPedido") && fechada.fala!!.endsWith(chamar))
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
            assertTrue("$ate $passo $fala: ${p.fala}", p.d.effects.isEmpty() && p.s.step == OrderStep.MAIN_MENU && "*1*  🍽️ Fazer pedido" in p.fala!!)
        }
        for (fala in listOf("sou a Maria", "aqui é a Maria", "aqui é o Pedro", "boa noite, aqui é o Pedro", "oi, eu sou o Pedro", "bom dia flor")) assertTrue(fala, atrasadoHa(OrderStep.START, "11:50").diz(fala).d.effects.isEmpty())
        for (fala in listOf("uma grande", "um pf", "me passa a lista", "rua das flores, 120")) {
            val p = atrasadoHa(OrderStep.START, "07:00").diz(fala)
            assertTrue("$fala: ${p.fala}", p.d.effects.isEmpty() && p.s.step == OrderStep.MAIN_MENU && "*1*  🍽️ Fazer pedido" in p.fala!!)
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
            "o mesmo de sempre", "tem coca?", "tem feijoada hoje?", "ainda tem marmita?", "vocês têm sobremesa?", "o que tem hoje?", "o que vem na marmita?", "qual o cardápio de hoje?", "quais os sabores?", "anota meu pedido", "me vê uma marmita", "manda uma marmita",
            "quanto custa a marmita?", "qual o valor da grande?", "vocês entregam no centro?", "aceita cartão?", "que horas abre?", "vocês fazem marmita fitness?", "serve quantas pessoas?", "x salada", "o que dá pra comer?", "obrigado, bom trabalho", "vocês entregam hoje?", "vai entregar no centro?", "pedido", "1", "2", "coca cola", "10 mini coxinhas", "boa noite, quentinha, obrigada", "uma pizza grande", "duas quentinhas pra já",
        )) {
            val p = comPromessa(OrderStep.START, "11:50").diz(fala)
            assertTrue("$fala: ${p.fala}", p.d.effects.isEmpty() && p.s.step != OrderStep.HANDOFF && p.fala != null)
        }
        // Podem ser do pedido que já existe: na dúvida, a casa lê.
        for (fala in listOf("vem talher?", "tem promoção?", "meu pedido é uma marmita", "frango grelhado")) chamouACasa(fala, comPromessa(OrderStep.START, "11:50").diz(fala))
    }

    @Test fun avisoDeFechadaComPedidoAtrasadoOuCarrinhoComecado() {
        val continua = "Seu pedido continua valendo."
        val guardado = "O pedido que você estava montando está guardado por 2 horas."
        val atrasado = comPromessa(OrderStep.START, "11:50").apply { hora = "14:30" }.diz("oi")
        assertEquals("🕐 Estamos fechados agora.\nMarmitas: amanhã a partir das 11h", atrasado.fala)
        val dois = comPromessa(OrderStep.START, "14:40").apply { hora = "14:30"; abertos = abertos + comPromessa(OrderStep.START, "11:50").abertos.map { it.copy(id = "outro", orderNumber = 15) } }.diz("oi")
        assertFalse(dois.fala, continua in dois.fala!!)
        for (casa in listOf(CasaAgora(pausa = Pausa.AteEuVoltar), CasaAgora(fechada = Acabou(null)))) {
            val p = naEntrega().apply { abertos = comPromessa(OrderStep.START, "14:30").abertos; diz("0"); this.casa = casa; s = s.copy(step = OrderStep.START) }.diz("cadê meu pedido?")
            assertTrue(p.fala, continua in p.fala!! && p.fala!!.endsWith("\n$guardado")); assertEquals(1, p.s.pedido.montagem.carrinho.size)
        }
    }

    /** Ovo, macarrão, linguiça, mistura, purê e farofa também são comida: com defeito, a casa precisa saber. */
    @Test fun comidaDoPratoComDefeitoEhQueixa() {
        for (passo in passosComPedidoFeito) for (fala in listOf("ovo cru", "macarrão frio", "linguiça queimada", "a mistura azeda", "purê azedo", "farofa sem gosto", "macarrão horrível")) {
            assertTrue(fala, queixaDoQueChegou(normalizeCommand(fala)))
            for ((casa, p) in recemEntregueEmQualquerCasa(passo)) { p.diz(fala); assertEquals("$casa $passo $fala", TextosDaCasa.PESSOA, p.fala); chamouACasa("$casa $passo $fala", p) }
        }
        for (fala in listOf("cabelo no macarrão", "linguiça estragada", "a farofa de ontem me fez mal")) for (p in listOf(Papo("12:00"), Papo("12:00").diz("oi"))) chamouACasa(fala, p.diz(fala))
        // Ovo duro é ovo cozido.
        for (fala in listOf("marmita com ovo duro", "quero salada com ovos duros", "tem macarrão?", "me vê uma marmita com purê")) assertFalse(fala, queixaDoQueChegou(normalizeCommand(fala)))
    }

    /** "Pedi 2, chegaram 2, obrigado" recebia "Avisei a casa". Só falta alguma coisa se os números forem diferentes. */
    @Test fun chegouAMesmaQuantidadeQueElePediuNaoEhQueixa() {
        for (fala in listOf("pedi 2, chegaram 2, obrigado", "pedi duas marmitas e chegaram 2, valeu", "pedi 2, vieram 2, obrigada!", "chegaram 3, pedi 3, obrigado", "recebi 2 e pedi 2, tudo certo, obrigado")) {
            assertFalse(fala, queixaDoQueChegou(normalizeCommand(fala)))
            for (passo in passosComPedidoFeito) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) { p.diz(fala); assertNull("$casa $passo $fala", p.fala); assertTrue(p.d.effects.isEmpty()) }
        }
        for (fala in listOf(
            "pedi 3, chegaram 2, obrigado", "pedi duas, chegou 1", "chegaram 2, pedi 3", "recebi 1 e pedi 2", "pedi 2 marmitas, mandaram uma", "pedi 2, chegaram 3",
            "pedi 2, vieram 2, mas frias", "pedi 2, chegaram 2, uma azeda", "pedi 2, chegaram 2, faltou a coca",
            // O número bate, e a comida não: calar aqui escondia a troca de quem pagou por outra coisa.
            "pedi uma coca, veio um guaraná", "pedi uma coca e veio um suco", "pedi um frango, veio uma carne", "pedi 2 marmitas, chegaram 2 cocas", "pedi uma pizza, chegou um lanche",
            "pedi 2 marmitas, chegaram 2 frias", "pedi 2 marmitas de frango, chegaram 2 de carne", "pedi uma marmita, chegou uma aberta",
        )) for (passo in passosComPedidoFeito) for ((casa, p) in recemEntregueEmQualquerCasa(passo)) chamouACasa("$casa $passo $fala", p.diz(fala))
    }

    /** Depois da entrega, perguntar do prato para comprar de novo não pode calar o robô. */
    @Test fun perguntaSobreOPratoDepoisDaEntregaNaoCalaORobo() {
        for (passo in passosComPedidoFeito) for ((casa, fala) in listOf(
            "japonesa" to "temaki frio ou quente?", "japonesa" to "o temaki é quente ou frio?", "japonesa" to "tem algo sem peixe cru?", "pizza" to "a pizza chega fria?", "pizza" to "a pizza chega muito fria?",
        )) {
            val p = recemEntregue(passo).apply { cardapio = SampleRestaurante.cardapio(casa) }.diz(fala)
            assertTrue("$passo $fala: ${p.fala}", p.d.effects.isEmpty() && p.fala != null && p.s.step != OrderStep.HANDOFF)
        }
        for (passo in passosComPedidoFeito) for ((casa, fala) in listOf(
            "japonesa" to "temaki frio", "japonesa" to "o temaki chegou frio, ou esqueceram de mim?", "pizza" to "a pizza chegou fria", "pizza" to "por que a pizza sempre chega fria?", "pizza" to "a pizza de vocês sempre chega fria", "pizza" to "a pizza chega fria", "marmita" to "marmita azeda, a pizza chega fria?",
        )) chamouACasa("$passo $fala", recemEntregue(passo).apply { cardapio = SampleRestaurante.cardapio(casa) }.diz(fala))
    }

    /** Uma palavra só, com a hora prometida já passada, também é cobrança. */
    @Test fun umaPalavraDeCobrancaNoAtrasoChamaACasa() {
        for (passo in passosComPedidoFeito) for (fala in listOf("aguardo", "Aguardo!", "absurdo", "que absurdo", "???", "?", "alô", "Alô?", "oi, alô")) {
            for (status in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
                val p = comPromessa(passo, "11:50", status).diz(fala)
                assertTrue("$passo $status $fala: ${p.fala}", "Passou da hora prevista." in p.fala.orEmpty()); chamouACasa("$passo $status $fala", p)
            }
        }
        for (passo in passosComPedidoFeito) assertNull("no prazo é cortesia", comPromessa(passo, "12:30").diz("aguardo").fala)
        for (passo in listOf(OrderStep.START, OrderStep.MAIN_MENU)) for (fala in listOf("???", "alô")) {
            assertTrue("no prazo $passo $fala", comPromessa(passo, "12:30").diz(fala).d.effects.isEmpty())
            // Mais de 3 horas depois da hora, a casa esqueceu de marcar "Entregue": quem volta à noite para comprar segue com o robô.
            assertTrue("esquecido $passo $fala", comPromessa(passo, "08:59", de = "06:30").diz(fala).d.effects.isEmpty())
        }
        // "Ok, aguardo" aceita esperar.
        for (passo in passosComPedidoFeito) assertNull(comPromessa(passo, "11:50").diz("ok, aguardo").fala)
    }

    private val passaramMal = listOf(
        "tô com intoxicação", "minha filha comeu e vomitou", "quebrei o dente", "a marmita me fez mal", "a marmita de ontem me fez mal", "passei mal", "tô passando mal", "minha mãe passou muito mal",
        "tive intoxicação alimentar por causa de vocês", "quebrei meu dente numa pedra", "meu dente quebrou", "meu filho engasgou com um osso", "tô com diarreia desde ontem", "cortei a boca com um plástico",
        "fui parar no hospital", "minha filha comeu a marmita e vomitou, quero meu dinheiro de volta", "vomitei a noite toda",
    )

    /** Quem passou mal ou se machucou lê do SAMU, em qualquer passo e com a casa aberta, fechada ou em pausa. */
    @Test fun quemPassouMalChamaACasaELeDoSamu() {
        assertEquals("Já avisei a casa. Se alguém estiver passando mal agora, ligue 192 (SAMU).\n\nPara voltar ao atendimento automático, mande 0.", TextosDaCasa.PASSOU_MAL)
        for (fala in passaramMal) for ((onde, p) in listOf(
            "primeira" to Papo("12:00"), "menu" to Papo("12:00").diz("oi"), "sem nome" to Papo("12:00", cliente = AdegaTestFixture.newCustomer()).diz("oi"), "montagem" to Papo("12:00").diz("oi", "1"), "endereço" to naEntrega(),
            "fechada" to Papo("20:00"), "fechada, depois do oi" to Papo("20:00").diz("oi"), "pausa" to Papo("12:00").apply { casa = CasaAgora(pausa = Pausa.AteEuVoltar) }.diz("oi"),
            "aberto" to depoisDoPedido(), "cancelado" to canceladoPelaCasa(), "entregue há dias" to recemEntregue(haMinutos = 3_000),
        ) + recemEntregueEmQualquerCasa(OrderStep.MAIN_MENU).map { (casa, p) -> "entregue, $casa" to p }) {
            p.diz(fala); assertEquals("$onde $fala", TextosDaCasa.PASSOU_MAL, if (onde == "montagem" || onde == "endereço") p.fala!!.semOAviso() else p.fala); chamouACasa("$onde $fala", p)
        }
    }

    /** O grave conta mesmo no meio de uma compra: o texto é condicional, e quem decide é a casa. */
    @Test fun compraJuntoNaoEscondeQuemPassouMal() {
        for (fala in listOf("passei mal ontem, quero uma marmita leve", "a marmita de ontem me fez mal, quero 2 marmitas", "o remédio me fez mal, quero algo leve", "pimenta me fez mal, vem com pimenta?"))
            for ((onde, p) in listOf("primeira" to Papo("12:00"), "menu" to Papo("12:00").diz("oi"), "montagem" to Papo("12:00").diz("oi", "1"))) {
                // Montando, a compra ou o dinheiro da mesma frase não vai ao papel, e ele lê isso antes do 192.
                p.diz(fala); assertEquals("$onde $fala", TextosDaCasa.PASSOU_MAL, p.fala!!.semOAviso()); chamouACasa("$onde $fala", p)
            }
    }
    private fun String.semOAviso() = if (startsWith("Não anotei esse recado. ")) removePrefix("Não anotei esse recado. ").substringBefore("\n\nSe tem algo que você não pode comer") else this

    @Test fun jeitoDeFalarNaoEDoenca() {
        for (fala in listOf(
            "tô passando mal de fome", "tô passando mal de tanta fome", "morrendo de fome", "passei mal de rir", "nunca passei mal com a comida de vocês", "não passei mal", "me vê um pão com dente de alho",
            "tá tão bom que passei mal", "passei mal com essa marmita, que delícia", "não tô passando mal", "me senti mal com o atendimento", "passou mal o cartão", "tô enjoada, sem cebola por favor", "tô com dor de barriga, manda sem gordura",
        )) for ((onde, p) in listOf("primeira" to Papo("12:00"), "menu" to Papo("12:00").diz("oi"), "fechada" to Papo("20:00").diz("oi"), "montagem" to Papo("12:00").diz("oi", "1")))
            assertTrue("$onde $fala: ${p.diz(fala).fala}", p.d.effects.isEmpty())
        // Cabelo na comida e "sou alérgica" ficam com os textos deles.
        assertEquals(TextosDaCasa.PESSOA, Papo("12:00").diz("tinha um cabelo na marmita").fala); assertEquals(TextosDaCasa.ALERGIA, Papo("12:00").diz("sou alérgica a camarão").fala)
        for (p in listOf(depoisDoPedido(), recemEntregue())) assertTrue("${p.diz("tô passando mal de fome").fala}", p.fala != TextosDaCasa.PASSOU_MAL)
    }

    /** O caso mais grave dos dois: lê do SAMU, e a alergia fica guardada no pedido que ele montava. */
    @Test fun alergiaDeQuemJaPassaMal() {
        val p = noResumoDaEntrega().diz("sou alérgica a camarão e tô passando mal"); chamouACasa("alergia", p)
        assertTrue(p.fala, p.fala!!.endsWith(TextosDaCasa.PASSOU_MAL)); assertFalse(p.fala, TextosDaCasa.ALERGIA in p.fala!!); assertTrue(p.s.pedido.observacao, "alérgica a camarão" in p.s.pedido.observacao)
        assertEquals(TextosDaCasa.PASSOU_MAL, Papo("20:00").diz("sou alérgico e tô passando mal").fala)
    }

    /** Na observação virava só uma linha no papel da cozinha. A casa é chamada, e o resto do recado continua no pedido. */
    @Test fun naObservacaoTambemChama() {
        for (fala in listOf("a marmita de ontem me fez mal", "passei muito mal", "sem cebola, a marmita de ontem me fez mal")) {
            val p = noResumoDaEntrega().diz("2").diz(fala); assertEquals(fala, TextosDaCasa.PASSOU_MAL, p.fala); chamouACasa(fala, p)
            if ("cebola" in fala) assertTrue(p.s.pedido.observacao, "sem cebola" in p.s.pedido.observacao)
        }
    }

    /** A pergunta ainda na fila, ou o prazo do pedido vencido: a mensagem de saúde não pode ser trocada pela tela repetida nem pelo "já fechamos". */
    @Test fun naObservacaoPresaOuVencidaTambemChama() {
        val presa = noResumoDaEntrega().diz("2").apply { naoSaiu = true }.diz("a marmita de ontem me fez mal")
        assertEquals(TextosDaCasa.PASSOU_MAL, presa.fala); chamouACasa("presa", presa)
        val vencida = noResumoDaEntrega().diz("2").apply { hora = "14:20" }.diz("passei muito mal"); assertEquals(TextosDaCasa.PASSOU_MAL, vencida.fala); chamouACasa("vencida", vencida)
    }

    /** Com número, a frase virava a rua. "Tô na UPA 24h" é mesmo o lugar da entrega. */
    @Test fun noEnderecoComNumero() {
        fun rua() = naEntrega().diz("1", "1").also { assertEquals(Parte.ENDERECO, it.s.pedido.parte) }
        for (fala in listOf("a marmita de 2 dias atrás me fez mal", "passei mal às 3 da manhã")) { val p = rua().diz(fala); assertEquals(fala, TextosDaCasa.PASSOU_MAL, p.fala); chamouACasa(fala, p); assertNull(fala, p.s.pedido.endereco) }
        for (fala in listOf("tô na UPA 24h, recepção", "tô na UPA, recepção", "hospital santa casa, 120")) { val p = rua().diz(fala); assertTrue("$fala: ${p.fala}", p.d.effects.isEmpty()); assertTrue(fala, p.fala != TextosDaCasa.PASSOU_MAL) }
    }

    /** A legenda do documento e do vídeo sumia inteira. Dela só a saúde é lida, e nome de arquivo não é fala. */
    @Test fun legendaDeDocumentoEDeVideoValeSoPelaSaude() {
        val alergias = listOf(
            MediaKind.DOCUMENT to "📄 sou alérgica a camarão", MediaKind.DOCUMENT to "sou alérgica a camarão", MediaKind.DOCUMENT to "📄 laudo.pdf\nsou alérgica a camarão",
            MediaKind.OTHER to "🎥 sou alérgica a camarão", MediaKind.OTHER to "📹 sou alérgica a camarão", MediaKind.OTHER to "sou alérgica a camarão",
            MediaKind.DOCUMENT to "📄 sou alérgica a camarão, veja laudo.pdf", MediaKind.OTHER to "🎥 sou alérgica a camarão video.mp4",
        )
        for ((tipo, texto) in alergias) {
            val p = naEntrega().manda(tipo, texto); chamouACasa(texto, p); assertTrue("$texto: ${p.fala}", TextosDaCasa.ALERGIA in p.fala.orEmpty())
            assertTrue("$texto: ${p.s.pedido.observacao}", "camarão" in p.s.pedido.observacao)
        }
        for (tipo in listOf(MediaKind.DOCUMENT, MediaKind.OTHER)) {
            val p = Papo("12:00").manda(tipo, "minha filha comeu e vomitou"); assertEquals(TextosDaCasa.PASSOU_MAL, p.fala); chamouACasa("$tipo", p)
        }
        // Do nome do arquivo sai só a palavra colada na extensão: perder uma alergia é pior do que chamar a casa à toa.
        for (texto in listOf("tenho alergia, veja laudo.pdf", "tenho alergia,laudo.pdf", "minha filha tem alergia a leite exame.pdf", "laudo.pdf tenho alergia")) chamouACasa(texto, Papo("12:00").manda(MediaKind.DOCUMENT, "📄 $texto"))
        // Decisão, e não acaso: um nome de arquivo com espaços que fala de alergia chama a casa.
        chamouACasa("nome com espaços", Papo("12:00").manda(MediaKind.DOCUMENT, "📄 Laudo de alergia da Bia.pdf"))
        val videoDeQuemPassouMal = Papo("12:00").manda(MediaKind.OTHER, "🎥 minha filha passou mal, olha o video.mp4"); assertEquals(TextosDaCasa.PASSOU_MAL, videoDeQuemPassouMal.fala); chamouACasa("vídeo", videoDeQuemPassouMal)
        // A palavra só sai da leitura: no papel da cozinha vai a legenda inteira.
        for (texto in listOf("Laudo de alergia da Bia.pdf", "sou alérgica a camarão, veja laudo.pdf", "tenho alergia a leite.pdf")) assertEquals(texto, naEntrega().manda(MediaKind.DOCUMENT, "📄 $texto").s.pedido.observacao)
        // O resto fica como se a legenda não existisse.
        fun noPix() = depoisDoPedido().apply { abertos = abertos.map { it.copy(paymentMethod = PaymentMethod.PIX) } }
        val semSaude = listOf(
            MediaKind.DOCUMENT to listOf("📄 alergia.pdf", "alergia.pdf", "📄 cardapio sem gluten.pdf", "📄 LAUDO ALERGIA.PDF", "📄 comprovante.pdf", "📄 comprovante pix.pdf", "📄 laudo.pdf", "📄 laudo alergia.pdf", "IMG-2026.jpg", "application/pdf", "📄 tira a cebola", "📄 quero cancelar", "📄 a chave tá dando erro"),
            MediaKind.OTHER to listOf("🎥 Vídeo", "🎥", "video/mp4", "GIF", "🎥 alergia.mp4", "🎥 tira a cebola", "🎥 veio errado", "👤 Bia Alérgica", "📊 Quem tem alergia a camarão?"),
        )
        for ((tipo, textos) in semSaude) for (texto in textos) for ((onde, papo) in listOf<Pair<String, () -> Papo>>("começo" to { Papo("12:00") }, "montando" to { naEntrega() }, "com Pix" to { noPix() })) {
            val com = papo().manda(tipo, texto); val sem = papo().manda(tipo)
            assertEquals("$onde $texto", listOf(sem.fala, sem.s.step, sem.d.effects, sem.s.pedido.observacao), listOf(com.fala, com.s.step, com.d.effects, com.s.pedido.observacao))
        }
        for (pdf in listOf("📄 comprovante.pdf", "📄 comprovante pix.pdf", "")) assertEquals("o PDF continua sendo o comprovante: $pdf", listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)), noPix().manda(MediaKind.DOCUMENT, pdf).d.effects)
        assertEquals(listOf(AttentionReason.PIX_RECEIPT, AttentionReason.HUMAN).map { OrderEffect.MarkAttention(it) }, noPix().manda(MediaKind.DOCUMENT, "📄 segue o pix, sou alérgica a camarão").d.effects)
        chamouACasa("vídeo nunca é comprovante", noPix().manda(MediaKind.OTHER, "🎥 sou alérgica a camarão"))
    }

    @Test fun legendaDeQuemPassouMal() {
        val p = Papo("12:00").legenda("📷 minha filha comeu e vomitou"); assertEquals(TextosDaCasa.PASSOU_MAL, p.fala); chamouACasa("legenda", p)
        val pix = depoisDoPedido().legenda("📷 passei mal com a marmita"); assertEquals(TextosDaCasa.PASSOU_MAL, pix.fala); assertEquals(OrderStep.HANDOFF, pix.s.step)
    }

    @Test fun observacaoComAziaETrocoOuOutroDiaGuardaRestricaoEAvisa() {
        val comTroco = noResumoDaEntrega().diz("2", "tira a cebola que me da azia, troco pra 50")
        assertEquals(OrderStep.PEDIDO, comTroco.s.step)
        assertEquals(Parte.RESUMO, comTroco.s.pedido.parte)
        assertEquals("tira a cebola que me da azia, troco pra 50$MARCA", comTroco.s.pedido.observacao)
        assertTrue(comTroco.fala.orEmpty(), "não tem troco" in comTroco.fala.orEmpty())

        val outroDia = noResumoDaEntrega().diz("2", "tira a cebola que me da azia, entrega amanha")
        assertEquals(OrderStep.PEDIDO, outroDia.s.step)
        assertEquals(Parte.RESUMO, outroDia.s.pedido.parte)
        assertEquals("tira a cebola que me da azia, entrega amanha", outroDia.s.pedido.observacao)
        assertTrue(outroDia.fala.orEmpty(), TextosDaCasa.OUTRA_HORA in outroDia.fala.orEmpty())
    }

    @Test fun figurinhaNoResumoReconferidoMostraPrecoNovoNaHora() {
        val p = noResumoDaEntrega()
        assertEquals(Parte.RESUMO, p.s.pedido.parte)
        val antesTotal = p.s.pedido.visto!!.totalCents
        p.cardapio = p.cardapio.copy(opcoes = p.cardapio.opcoes.map { if (it.precoCents == 2_200L) it.copy(precoCents = 2_500L) else it })
        p.manda(MediaKind.STICKER)
        assertEquals(OrderStep.PEDIDO, p.s.step)
        assertEquals(Parte.RESUMO, p.s.pedido.parte)
        assertEquals(antesTotal + 300L, p.s.pedido.visto!!.totalCents)
        assertTrue(p.fala.orEmpty(), "mudou de R$ 22,00 para R$ 25,00" in p.fala.orEmpty())
        assertTrue(p.fala.orEmpty(), TextosDaCasa.FIGURINHA in p.fala.orEmpty())
    }
}
