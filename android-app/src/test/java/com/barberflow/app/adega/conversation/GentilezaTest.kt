package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Opa", "e aí", "tem alguém aí?": gentileza não é produto, nome, endereço, confirmação nem erro (pedido do dono, 30/12/2026). */
class GentilezaTest {
    private fun cardapio(vararg emFalta: String) = CardapioDaCasa(
        listOf(Cardapio("c", "Cardápio")),
        listOf(Categoria("pratos", "c", "Pratos"), Categoria("lan", "c", "Lanches", ordem = 1), Categoria("por", "c", "Porções", ordem = 2), Categoria("beb", "c", "Bebidas", variosDeUmaVez = true, ordem = 3), Categoria("sob", "c", "Sobremesas", ordem = 4)),
        listOf(
            Item("parm", "pratos", "Parmegiana de frango", descricao = "Com arroz e fritas", precoCents = 3200, ordem = 0),
            Item("bife", "pratos", "Bife acebolado", descricao = "Com arroz, feijão e salada", precoCents = 2800, ordem = 1),
            Item("strog", "pratos", "Strogonoff de frango", descricao = "Com arroz e batata palha", precoCents = 2900, ordem = 2),
            Item("lasanha", "pratos", "Lasanha de berinjela", descricao = "Prato vegetariano", precoCents = 3000, ordem = 3),
            Item("feij", "pratos", "Feijoada completa", descricao = "Com couve, farofa e laranja", precoCents = 3500, ordem = 4),
            Item("xsalada", "lan", "X-Salada", descricao = "Hambúrguer, queijo, alface e tomate", precoCents = 2000, ordem = 5),
            Item("xbacon", "lan", "X-Bacon", descricao = "Hambúrguer, queijo e bacon", precoCents = 2400, ordem = 6),
            Item("fritas", "por", "Batata frita", descricao = "Porção de 400 g", precoCents = 2200, ordem = 7),
            Item("coca", "beb", "Coca-Cola lata 350 ml", descricao = "", precoCents = 600, ordem = 8),
            Item("guarana", "beb", "Guaraná Antarctica 2 litros", descricao = "", precoCents = 1400, ordem = 9),
            Item("suco", "beb", "Suco de laranja 500 ml", descricao = "", precoCents = 900, ordem = 10),
            Item("agua", "beb", "Água sem gás", descricao = "", precoCents = 400, ordem = 11),
            Item("pudim", "sob", "Pudim de leite", descricao = "", precoCents = 1000, ordem = 12),
        ).map { if (it.id in emFalta) it.copy(acabou = Acabou(null)) else it },
    )

    private inner class Papo(val c: CardapioDaCasa = cardapio(), nome: String? = "Ana") {
        val conversa = ConversaDoRestaurante { "k" }
        var cliente = if (nome == null) AdegaTestFixture.newCustomer() else AdegaTestFixture.confirmedCustomer()
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String get() = (d.reply as OrderReply.Texto).corpo
        val m get() = s.pedido.montagem

        fun diz(vararg falas: String): Papo {
            for (f in falas) {
                val agora = Instant.parse("2026-12-25T12:00:00-03:00")
                val turnos = (1..7).map { Turno("t$it", "c", it, 660, 660, 840) }
                val loja = SampleRestaurante.loja(c, agora).copy(casa = casaNoTurno(c, turnos, CasaAgora(), agora, SampleRestaurante.FUSO))
                val ctx = AdegaTestFixture.context(customer = cliente, now = agora.toEpochMilli()).copy(loja = loja)
                                val r = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx)
                if (r !is OrderDecision.Reply) throw AssertionError("\"$f\" fechou o pedido: $r")
                d = r
                s = d.next
                d.effects.filterIsInstance<OrderEffect.ConfirmName>().forEach { cliente = cliente.copy(name = it.name, nameConfirmed = true) }
            }
            return this
        }
    }

    /** Uma conversa parada em cada passo do pedido. */
    private fun passos(casa: CardapioDaCasa = cardapio()): Map<String, Papo> {
        val fotos = LinkedHashMap<String, Papo>()
        fun foto(nome: String, p: Papo) { if (nome !in fotos) fotos[nome] = Papo(casa).also { it.s = p.s; it.cliente = p.cliente } }
        foto("NOME", Papo(casa, null).diz("oi"))
        foto("E_ESSE", Papo(casa).diz("oi", "feijoada"))
        val p = Papo(casa); p.diz("oi"); foto("MENU", p); p.diz("1"); foto("LISTA", p); p.diz("feijoada", "1")
        for (i in 1..16) {
            val g = p.s.pedido
            foto(if (g.parte == Parte.MONTANDO) "MONTANDO_" + g.montagem.tela else g.parte.name, p)
            if (g.parte == Parte.RESUMO) break
            fun num(vararg r: String) = r.firstNotNullOfOrNull { x -> p.fala.lines().firstOrNull { l -> x in l && l.startsWith("*") }?.substringAfter("*")?.substringBefore("*") }
            p.diz(if (g.parte == Parte.ENDERECO) "Rua das Flores, 120" else num("Fechar", "Entregar", "Centro", "Está certo", "Dinheiro, sem troco", "Dinheiro") ?: "1")
        }
        for (n in listOf("ENDERECO", "BAIRRO", "PAGAMENTO", "RESUMO")) assertTrue("faltou $n em ${fotos.keys}", n in fotos)
        return fotos
    }

    private fun Papo.copia(c: CardapioDaCasa = this.c) = Papo(c).also { it.s = s; it.cliente = cliente }

    /** Aqui "alô?" é quem chama por alguém. */
    private val ALO = listOf("alô", "alooo")

    @Test fun aListaDaCasaIrmaSeparaGentilezaDoResto() {
        for (f in SmallTalkCases.GREETINGS - "blz" - ALO) assertEquals(f, ConversaCurta.CUMPRIMENTO, conversaCurta(f))
        for (f in SmallTalkCases.PRESENCE + ALO) assertEquals(f, ConversaCurta.PRESENCA, conversaCurta(f))
        for (f in SmallTalkCases.THANKS) assertEquals(f, ConversaCurta.OBRIGADO, conversaCurta(f))
        for (f in SmallTalkCases.GOODBYES) assertEquals(f, ConversaCurta.TCHAU, conversaCurta(f))
        for (f in SmallTalkCases.NOT_SMALL_TALK + SmallTalkCases.ADDRESSES + SmallTalkCases.PEOPLE + SmallTalkCases.WITH_ORDER.map { it.first }) assertEquals(f, null, conversaCurta(f))
        // Aqui "blz" responde "está certo?" e "confira seu pedido".
        assertEquals(null, conversaCurta("blz")); assertEquals(ConversaCurta.CUMPRIMENTO, conversaCurta("blz?"))
    }

    /** Estas pedem uma pessoa, e continuam chamando a casa. */
    private val PEDEM_GENTE = setOf("opa alguem pra atender?", "Oi, pode me atender?")
    private val CEGAS = with(SmallTalkCases) { BLIND_GREETINGS + BLIND_GREETINGS_2 + BLIND_GREETINGS_3 + BLIND_THANKS + BLIND_THANKS_2 + BLIND_THANKS_3 }.distinct() - PEDEM_GENTE

    @Test fun asListasEscritasPorOutraPessoaTambemSaoReconhecidas() {
        assertEquals(emptyList<String>(), CEGAS.filter { conversaCurta(it) == null })
        assertEquals(emptyList<String>(), with(SmallTalkCases) { BLIND_OTHERS + BLIND_OTHERS_2 + BLIND_OTHERS_3 }.filter { conversaCurta(it) != null })
    }

    /** "Ok, obrigado" e "beleza" não são o nome dele nem o lugar da entrega. */
    @Test fun concordarNaoViraNomeNemEndereco() {
        for (f in listOf("beleza", "ok, obrigado", "ok obrigada", "blz valeu", "tudo certo", "show", "firmeza")) {
            val nome = passos().getValue("NOME").copia().diz(f); assertEquals("$f => ${nome.fala}", OrderStep.ASK_NAME, nome.s.step)
            val rua = passos().getValue("ENDERECO").copia().diz(f); assertEquals("$f => ${rua.fala}", "", rua.s.pedido.endereco.orEmpty())
        }
        for (f in listOf("Helô", "Heloísa")) assertEquals(f, passos().getValue("NOME").copia().diz(f).cliente.name)
        val brigida = passos().getValue("NOME").copia().diz("Brígida"); assertEquals("Brígida", brigida.cliente.name)
    }

    /** Outro robô repetindo frases que o nosso entende: a casa é chamada, em vez de os dois conversarem até o teto da hora. */
    @Test fun duasFrasesRepetidasSemFimChamamACasa() {
        val frases = listOf("tem parmegiana?", "tem strogonoff?", "opa", "só isso", "fechar pedido", "sushi", "tem alguém aí?", "manda uma feijoada")
        val erros = ArrayList<String>()
        val passos = passos()
        for (onde in listOf("LISTA", "MONTANDO_CARRINHO", "PAGAMENTO")) { val foto = passos.getValue(onde); for (a in frases) for (b in frases) {
            val p = foto.copia(); var vezes = 0
            // "Fechar" no resumo ou com o carrinho pronto anda de verdade: aí não é conversa sem fim.
            while (vezes < 40 && p.s.step == OrderStep.PEDIDO) { p.diz(if (vezes % 2 == 0) a else b); vezes++ }
            if (vezes >= 40) erros += "$onde: $a / $b"
        } }
        assertEquals("", erros.joinToString("\n"))
    }

    @Test fun quemProcuraEscolheEProcuraDeNovoNaoCaiNaTrava() {
        val p = passos().getValue("LISTA").copia().diz("tem parmegiana?", "tem strogonoff?", "tem lasanha?", "tem pudim?")
        assertEquals(p.fala, OrderStep.PEDIDO, p.s.step); assertTrue("${p.s.paradas}", p.s.paradas > 0)
        p.diz("1"); assertEquals("escolheu: a conta zera", 0, p.s.paradas); assertEquals(p.fala, OrderStep.PEDIDO, p.s.step)
    }

    /** Mensagem maior que isto nem chega: OperationalNotificationParser a descarta. */
    private val MAIOR_MENSAGEM = 4096

    /**
     * Mede demora, não pilha: o Regex do Java gasta uma chamada por repetição, e regras de versões antigas (COMECA_SAUDANDO, EDUCACAO) estouram a pilha
     * pequena do teste. O motor do Android é outro; lá, a mensagem enorme é conferida no ensaio (passos17, parte D9).
     */
    @Test fun mensagemEnormeNaoSeguraORobo() {
        var falha: Throwable? = null
        val pilhaFolgada = Thread(null, {
            for ((onde, foto) in passos()) for (f in listOf("oi ", "obrigado ", "kkk ", "tem alguem ai ", "bom dia ", "oi,")) {
                val antes = System.nanoTime(); foto.copia().diz(f.repeat(MAIOR_MENSAGEM / f.length))
                val ms = (System.nanoTime() - antes) / 1_000_000; assertTrue("$onde: \"$f\" sem fim levou $ms ms", ms < 3000)
            }
        }, "mensagem enorme", 256L shl 20)
        pilhaFolgada.setUncaughtExceptionHandler { _, e -> falha = e }
        pilhaFolgada.start(); pilhaFolgada.join(120_000)
        assertFalse("ainda rodando depois de 2 minutos", pilhaFolgada.isAlive)
        falha?.let { throw AssertionError("mensagem enorme: $it", it) }
    }

    @Test fun emNenhumPassoViraBuscaNomeEnderecoNemErro() {
        for ((onde, foto) in passos()) for (f in SmallTalkCases.GREETINGS - "blz" + SmallTalkCases.PRESENCE + SmallTalkCases.THANKS + SmallTalkCases.GOODBYES + CEGAS) {
            val p = foto.copia().diz(f); val caso = "$onde: \"$f\" => ${p.fala}"
            for (ruim in listOf("Não entendi", "Não achei", "quis dizer", "não sei responder", "Preciso do endereço")) assertFalse(caso, ruim in p.fala)
            assertEquals(caso, foto.s.step, p.s.step); assertEquals(caso, foto.s.pedido, p.s.pedido); assertEquals(caso, foto.s.invalidCount, p.s.invalidCount)
            assertTrue(caso, p.d.effects.none { it is OrderEffect.ConfirmName })
        }
    }

    @Test fun cumprimentaEMostraAPerguntaDeNovo() {
        val passos = passos()
        for (onde in passos.keys) assertTrue(onde, (if (onde == "MENU") "👋 Olá" else "Oi! 👋") in passos.getValue(onde).copia().diz("e aí").fala)
        assertTrue("Qual é o seu nome" in passos.getValue("NOME").copia().diz("opa").fala)
        assertTrue("Rua, número" in passos.getValue("ENDERECO").copia().diz("bom dia").fala)
        assertTrue("falar com a casa" in passos.getValue("LISTA").copia().diz("tem alguém aí?").fala)
        assertTrue("Falta confirmar" in passos.getValue("RESUMO").copia().diz("tchau").fala)
    }

    @Test fun quemChamaDeNovoFalaComAlguem() {
        for ((onde, foto) in passos()) for (f in listOf("tem alguém aí?", "tá aí?", "alô?", "tá me ouvindo?")) {
            val um = foto.copia().diz("opa", f); assertEquals("$onde: opa, $f => ${um.fala}", foto.s.step, um.s.step); assertTrue("$onde: $f => ${um.fala}", "Estou aqui" in um.fala)
            val dois = um.diz(f); assertEquals("$onde: $f duas vezes => ${dois.fala}", OrderStep.HANDOFF, dois.s.step); assertEquals("$onde: $f", foto.s.pedido.observacao, dois.s.pedido.observacao)
        }
    }

    @Test fun perguntaSobreOPratoMostraEMandaFalarComACasa() {
        for (f in listOf("o strogonoff leva leite?", "tem amendoim no pudim?", "a feijoada serve quantas pessoas?", "o pudim leva um pouco de amendoim?", "a parmegiana leva uma salada junto?")) {
            val p = passos().getValue("LISTA").copia().diz(f); assertTrue("$f => ${p.fala}", "falar com a casa" in p.fala)
        }
        assertFalse("falar com a casa" in passos().getValue("LISTA").copia().diz("tem strogonoff aí?").fala)
    }

    @Test fun tresOpaSeguidosNaoChamamAtendente() {
        for ((onde, foto) in passos()) assertEquals(onde, foto.s.step, foto.copia().diz("opa", "opa", "e aí").s.step)
    }

    @Test fun cumprimentoComPedidoSegueParaOPrato() {
        for (onde in listOf("MENU", "LISTA")) for ((com, sem) in listOf(
            "opa, tem feijoada?" to "tem feijoada?", "opa feijoada" to "feijoada", "bom dia, quero um pudim" to "quero um pudim", "feijoada, valeu" to "feijoada", "e aí beleza, tem x-bacon?" to "tem x-bacon?",
        )) {
            val foto = passos().getValue(onde); val a = foto.copia().diz(com); val b = foto.copia().diz(sem)
            val prato = listOf("Feijoada", "Pudim", "X-Bacon").single { it.lowercase() in sem }
            assertTrue("$onde: $com => ${a.fala}", prato in a.fala); assertTrue("$onde: $sem => ${b.fala}", prato in b.fala); assertTrue(a.m.carrinho.isEmpty())
        }
    }

    /** O robô não conhece toda doença: a frase que conta de alguém vai para a casa ler, e nunca vira só uma busca. */
    @Test fun oQueContaDeAlguemNaoViraBusca() {
        for (onde in listOf("MENU", "LISTA")) for (f in listOf("me vê uma feijoada pra quem fez bariátrica", "to com labirintite, quero uma feijoada", "manda uma parmegiana pra quem operou ontem")) {
            val p = passos().getValue(onde).copia().diz(f)
            assertEquals("$onde: $f => ${p.fala}", emptyList<String>(), p.m.achados); assertTrue("$onde: $f => ${p.fala}", f in p.s.pedido.observacao || p.s.step == OrderStep.HANDOFF)
        }
        for (f in listOf("to com fome, manda uma feijoada", "to com muita vontade de uma parmegiana")) assertTrue(f, passos().getValue("MENU").copia().diz(f).m.achados.isNotEmpty())
    }

    private val CONTAM = listOf(
        "me vê uma feijoada pra uma gestante", "quero uma feijoada pra uma lactante", "manda uma feijoada pra um acamado",
        "quero uma feijoada light", "me vê uma feijoada pra uma pessoa com lúpus", "quero uma feijoada pra minha vó que sofre de lúpus",
        "quero uma feijoada pro meu pai que sofre do rim", "me vê uma parmegiana, meu marido é renal crônico", "to com pressa, manda uma feijoada, minha mãe é renal",
        "quero uma feijoada pra minha mãe que faz hemodiálise", "quero uma feijoada pra minha esposa que faz quimio", "quero uma feijoada pro meu marido, ele fez transplante",
        "me vê uma parmegiana, meu marido é cardíaco", "quero uma feijoada, meu pai infartou mês passado", "quero uma feijoada, estou amamentando",
        "quero uma feijoada, estou enjoada", "quero uma parmegiana, estou em pós-operatório", "quero uma parmegiana, tirei o siso ontem",
        "quero uma parmegiana, uso dentadura", "quero uma parmegiana, estou de aparelho", "me vê uma feijoada, minha labirintite atacou",
        "me vê uma feijoada pra quem mora sozinha e tem úlcera", "quero uma feijoada pra minha mãe com alzheimer", "manda uma feijoada, ela é autista",
        "quero uma feijoada, é pra uma senhora de 90 anos", "quero uma feijoada, a nutricionista cortou gordura", "quero uma feijoada, a nutri liberou só 200g",
        "quero uma feijoada de baixo sódio", "manda uma feijoada fraca de sal", "quero uma parmegiana, sigo halal",
        "quero uma parmegiana, porco me ataca", "quero uma feijoada, carne de porco me dá gastura", "quero uma feijoada livre de porco",
        "quero uma parmegiana zero queijo", "me vê uma feijoada, manda talher", "quero uma feijoada, laranja à parte",
        "quero uma feijoada, capricha na couve", "quero uma feijoada e deixa na portaria",
    )

    /** O prato pode aparecer, mas o que ele contou além dele chega à cozinha, e ele lê isso. */
    @Test fun oQueContaAlemDoPratoVaiParaACasa() {
        val erros = ArrayList<String>()
        for (onde in listOf("MENU", "LISTA")) for (f in CONTAM) {
            val p = passos().getValue(onde).copia().diz(f)
            if (p.s.step != OrderStep.HANDOFF && (f !in p.s.pedido.observacao || f !in p.fala)) erros += "$onde: $f => [${p.s.pedido.observacao}] ${p.fala.take(160)}"
            assertTrue(f, p.m.carrinho.isEmpty())
        }
        assertEquals("", erros.joinToString("\n"))
    }

    /** 150 frases de saúde de quem não viu o código: ou vão como recado, ou chamam a casa, ou ele lê que nada foi anotado e como avisar. */
    @Test fun saudeNuncaFicaEmSilencio() {
        val frases = requireNotNull(javaClass.getResourceAsStream("/saude-de-fora.txt")).bufferedReader().readLines().filter { it.isNotBlank() }
        assertEquals(150, frases.size)
        val curtas = listOf("me vê uma parmegiana, meu marido é renal crônico", "quero uma parmegiana, uso dentadura", "quero uma parmegiana, sigo halal", "uma pizza, sou renal crônico")
        val fotos = passos() + mapOf("INICIO" to Papo(), "INICIO_NOVO" to Papo(nome = null)); val erros = ArrayList<String>(); val conta = sortedMapOf<String, Int>()
        for (onde in listOf("INICIO", "INICIO_NOVO", "MENU", "LISTA", "NOME")) for (f in frases + curtas) {
            val p = fotos.getValue(onde).copia().diz(f)
            if (onde == "NOME" && p.s.step == OrderStep.ASK_NAME) p.diz("Ana Paula")
            val fez = when {
                p.s.step == OrderStep.HANDOFF -> "chamou"
                p.s.pedido.observacao.isNotEmpty() && "Vai como recado" in p.fala -> "recado"
                p.fala.contains("mande *falar com a casa*", ignoreCase = true) -> "avisou"
                else -> "silêncio"
            }
            conta.merge("$onde $fez", 1, Int::plus)
            if (fez == "silêncio" || p.m.carrinho.isNotEmpty()) erros += "$onde: $f => ${p.fala.take(160)}"
        }
        println("@@R saude $conta")
        assertEquals("${erros.size}", "", erros.take(20).joinToString("\n"))
    }

    /** O que ele pede no lugar do nome só adianta as telas: dito o nome, a resposta é a do menu, uma vez só, e nunca vira recado. */
    @Test fun oQueEscreveAntesDoNomeValeComoNoMenu() {
        val saude = requireNotNull(javaClass.getResourceAsStream("/saude-de-fora.txt")).bufferedReader().readLines().filter { it.isNotBlank() }
        val comuns = listOf("quero uma parmegiana", "quero duas parmegianas", "Água sem gás", "feijoada pra viagem", "feijoada sem couve", "feijoada, bem gelada", "uma batata frita por favor", "Boa noite, se puder mandar um Bife acebolado eu agradeço",
            "quero uma pizza de calabresa", "quero uma parmegiana zero queijo", "me vê uma parmegiana, meu marido é renal crônico", "feijoada suco", "strogonoff de carne", "opa, desce uma coca", "bora de parmegiana", "nossa q pudim gostoso", "melhor parmegiana da cidade",
            "Ta aberto? Manda um Strogonoff de frango e uma Água sem gás", "Por favor, anota uma Feijoada completa pra entrega")
        val fotos = passos(); val erros = ArrayList<String>(); var guardou = 0; var anotou = 0
        for (f in saude + comuns) {
            val p = fotos.getValue("NOME").copia().diz(f); val menu = fotos.getValue("MENU").copia().diz(f)
            val esperou = p.s.step == OrderStep.ASK_NAME && p.s.frasesAntesDoNome.isNotEmpty()
            if (esperou) { guardou++; if (p.s.pedido.observacao.isNotEmpty() || "Vai como recado" in p.fala || "não anotei" in p.fala) erros += "falou antes da hora: $f => ${p.fala.take(160)}" }
            if (p.s.step == OrderStep.ASK_NAME) p.diz("Ana Paula")
            // O que já ia antes de guardar a frase (alergia que ele conta) continua igual ao menu; a guardada nunca é recado.
            val anotaria = esperou && menu.s.pedido.observacao.isNotEmpty(); if (anotaria) anotou++
            fun Papo.fim() = listOf(s.step == OrderStep.HANDOFF, if (anotaria) "" else s.pedido.observacao, m.carrinho.size, m.achados)
            if (esperou && p.s.pedido.observacao.isNotEmpty()) erros += "virou recado: $f"
            if (anotaria && (TextosDaCasa.NAO_ANOTEI !in p.fala || TextosDaCasa.SE_FOR_ALERGIA !in p.fala || "Vai como recado" in p.fala || TextosDaCasa.FALTA_PEDIR in p.fala || p.fala.split("não anotei").size != 2)) erros += "aviso: $f => ${p.fala.take(400)}"
            if (p.fim() != menu.fim()) erros += "$f => ${p.fim()} X ${menu.fim()} | ${p.fala.take(160)}"
            else if (esperou && !anotaria && p.fala != "${TextosDaCasa.prazer("Ana Paula")}\n\n${menu.fala}") erros += "$f => ${p.fala.take(200)} X ${menu.fala.take(200)}"
            if (p.s.frasesAntesDoNome.isNotEmpty()) erros += "ficou guardada: $f"
        }
        assertTrue("o menu precisa anotar várias destas: $anotou", anotou > 50)
        println("@@R antes do nome: guardou $guardou de ${saude.size + comuns.size}, o menu anotaria $anotou, diferentes ${erros.size}")
        assertTrue("$guardou", guardou > 100); assertEquals("${erros.size}", "", erros.take(20).joinToString("\n"))
    }

    /** "Oi, quero uma parmegiana" na PRIMEIRA mensagem: dito o nome, vem a resposta do menu, sem nada no carrinho e sem virar recado. */
    @Test fun oPedidoDaPrimeiraMensagemVoltaDepoisDoNome() {
        val saude = requireNotNull(javaClass.getResourceAsStream("/saude-de-fora.txt")).bufferedReader().readLines().filter { it.isNotBlank() }
        val pedidos = listOf("Oi, quero uma parmegiana", "quero duas parmegianas", "boa noite, me vê uma feijoada", "Oi! Quero uma pizza de calabresa", "opa, desce uma coca", "oi\nquero um strogonoff",
            "me vê uma parmegiana, meu marido é renal crônico", "quero uma feijoada sem couve")
        val erros = ArrayList<String>(); var guardou = 0
        for (f in pedidos + saude) {
            val chegou = Papo(nome = null).diz(f); val antes = chegou.fala
            if (chegou.s.step != OrderStep.ASK_NAME) continue
            if (chegou.s.frasesAntesDoNome.isEmpty()) { if (f in pedidos) erros += "não guardou: $f => ${antes.takeLast(120)}"; continue }
            guardou++
            if (!antes.trimEnd().endsWith(TextosDaCasa.QUAL_NOME)) erros += "não pediu o nome: $f => ${antes.takeLast(120)}"
            if (chegou.s.pedido.observacao.isNotEmpty() || chegou.m.carrinho.isNotEmpty()) erros += "anotou antes da hora: $f"
            chegou.diz("Ana Paula"); val menu = Papo().diz("oi", f)
            if (chegou.s.step != menu.s.step || chegou.m.achados != menu.m.achados) erros += "$f => ${chegou.fala.take(200)} X ${menu.fala.take(200)}"
            if (chegou.m.carrinho.isNotEmpty() || chegou.s.pedido.observacao.isNotEmpty() || "Vai como recado" in chegou.fala) erros += "virou pedido ou recado: $f => ${chegou.fala.take(200)}"
            if (menu.s.pedido.observacao.isNotEmpty() && (TextosDaCasa.SE_FOR_ALERGIA !in chegou.fala || TextosDaCasa.NAO_ANOTEI !in chegou.fala)) erros += "calou o recado: $f => ${chegou.fala.take(300)}"
            if (chegou.s.frasesAntesDoNome.isNotEmpty() || chegou.cliente.name != "Ana Paula") erros += "ficou guardada: $f"
        }
        assertTrue("$guardou", guardou >= pedidos.size)
        println("@@R primeira mensagem: guardou $guardou de ${pedidos.size + saude.size}")
        assertEquals("${erros.size}", "", erros.take(20).joinToString("\n"))
        val p = Papo(nome = null).diz("Oi, quero uma parmegiana", "Ana Paula")
        assertTrue(p.fala, p.fala.startsWith(TextosDaCasa.prazer("Ana Paula")) && "É esse?" in p.fala && "Parmegiana" in p.fala)
        p.diz("0"); assertFalse(p.fala, "Prazer" in p.fala || "É esse?" in p.fala)
    }

    /** Repetir o pedido ao ouvir "qual é o seu nome?" não vira cadastro com nome de prato, e o pedido não some. */
    @Test fun repetirOPedidoDaChegadaNaoViraNome() {
        for (f in listOf("parmejiana", "parmegiana", "bora de parmegiana", "desce uma feijoada completa", "Oi, quero uma parmegiana", "quero uma parmegiana")) {
            val p = Papo(nome = null).diz(f, f)
            assertEquals("$f => ${p.fala}", OrderStep.ASK_NAME, p.s.step); assertFalse("$f virou ${p.cliente.name}", p.cliente.nameConfirmed)
            assertEquals(f, p.s, OrderStateCodec.decode(OrderStateCodec.encode(p.s)) { "outra" })
            p.diz("Ana Paula"); assertEquals(f, "Ana Paula", p.cliente.name)
            assertEquals("$f => ${p.fala}", Papo().diz("oi", f).m.achados, p.m.achados); assertTrue("$f => ${p.fala}", p.m.achados.isNotEmpty() && p.m.carrinho.isEmpty())
        }
        val outra = Papo(nome = null).diz("Oi, quero uma parmegiana", "uma parmegiana", "Ana Paula"); assertTrue(outra.fala, "Parmegiana" in outra.fala && outra.m.achados.isNotEmpty())
        val enorme = Papo(nome = null).diz("quero uma parmegiana " + "bem quente ".repeat(500)); assertEquals(emptyList<String>(), enorme.s.frasesAntesDoNome)
    }

    /** O que não é pedido na chegada continua como era: a lista de sempre depois do nome, ou a casa chamada. */
    @Test fun chegadaSemPedidoSegueComoAntes() {
        val nada = Papo(nome = null).diz("oi", "Ana Paula").fala
        for (f in listOf("oi", "boa noite", "tudo bem?", "Oi, tem parmegiana?", "quanto custa a parmegiana?", "Oi, aqui é a Marta", "quero fazer um pedido", "adorei a parmegiana de ontem")) {
            val p = Papo(nome = null).diz(f)
            assertEquals("$f => ${p.fala}", emptyList<String>(), p.s.frasesAntesDoNome); assertEquals(f, OrderStep.ASK_NAME, p.s.step)
            assertEquals(f, nada, p.diz("Ana Paula").fala)
        }
        for (f in listOf("quero falar com um atendente", "quero uma parmegiana, tenho alergia a camarão")) {
            val p = Papo(nome = null).diz(f); assertEquals("$f => ${p.fala}", emptyList<String>(), p.s.frasesAntesDoNome); assertEquals(f, OrderStep.HANDOFF, p.s.step)
        }
        // Gente se apresentando na casa que vende a "Dona Maria" não é pedido; pedir continua sendo.
        val donaMaria = cardapio().let { c -> c.copy(itens = c.itens.map { if (it.nome.startsWith("Parmegiana")) it.copy(nome = "Dona Maria") else it }) }
        for (f in listOf("Oi, aqui é a Maria", "meu nome é Maria", "sou a Maria")) { val p = Papo(donaMaria, null).diz(f); assertEquals("$f => ${p.fala}", emptyList<String>(), p.s.frasesAntesDoNome); assertTrue(f, p.diz("Maria").m.achados.isEmpty()) }
        Papo(donaMaria, null).diz("Oi, sou o Davi, quero uma Dona Maria").let { p -> assertEquals(p.fala, 1, p.s.frasesAntesDoNome.size); assertTrue(p.diz("Davi Lima").m.achados.isNotEmpty()) }
        // O nome certo na segunda tentativa não perde o pedido, e "cancelar" tira.
        val errou = Papo(nome = null).diz("Oi, quero uma parmegiana", "123", "Ana Paula"); assertTrue(errou.fala, "É esse?" in errou.fala)
        val desistiu = Papo(nome = null).diz("Oi, quero uma parmegiana", "cancelar", "Ana Paula"); assertEquals(nada, desistiu.fala)
    }

    /** Repetir ou errar o nome não perde nem dobra a frase; o nome que parece prato continua nome; e a conversa gravada no meio volta igual. */
    @Test fun aFraseDeAntesDoNomeNaoSeRepeteNemSePerde() {
        val f = "me vê uma parmegiana, meu marido é renal crônico"; val nome = passos().getValue("NOME")
        val uma = nome.copia().diz(f, "Ana Paula")
        for (falas in listOf(listOf(f, f), listOf(f, "123"), listOf(f, f.uppercase()))) {
            val p = nome.copia().diz(*falas.toTypedArray()); assertEquals("$falas", listOf(f), p.s.frasesAntesDoNome)
            assertEquals(p.s, OrderStateCodec.decode(OrderStateCodec.encode(p.s)) { "outra" })
            assertEquals("$falas", uma.fala, p.diz("Ana Paula").fala)
        }
        assertEquals(uma.fala, 1, uma.fala.split("não anotei").size - 1); assertFalse(uma.fala, "Vai como recado" in uma.fala); assertTrue(uma.fala, TextosDaCasa.SE_FOR_ALERGIA in uma.fala)
        uma.diz("0"); assertFalse(uma.fala, "Prazer" in uma.fala); assertEquals("", uma.s.pedido.observacao)
        // Texto sem fim não é guardado, e ele lê isso.
        val enorme = "quero uma parmegiana " + "bem quente ".repeat(500)
        nome.copia().diz(enorme).let { assertEquals(emptyList<String>(), it.s.frasesAntesDoNome); assertTrue(it.fala.take(200), TextosDaCasa.NAO_ANOTEI_CURTO in it.fala) }
        // "Parmejiana" repetida é o nome dela: grava o nome e abre a lista, sem procurar o prato.
        nome.copia().diz("parmejiana", "Parmejiana").let { assertTrue(it.cliente.nameConfirmed); assertTrue(it.fala, it.m.achados.isEmpty()) }
        nome.copia().diz("Bia Pudim", "Bia Pudim").let { assertEquals("Bia Pudim", it.cliente.name); assertTrue(it.fala, it.m.achados.isEmpty()) }
        nome.copia().diz("Ana Paula").let { assertEquals("Ana Paula", it.cliente.name); assertTrue(it.m.achados.isEmpty()) }
    }

    /** O recado que o menu anota segue no pedido, aparece no resumo mesmo com outro prato, sai quando ele quer, e quem cancela não o leva ao próximo. */
    @Test fun recadoDoMenuApareceNoResumoSaiESomeAoCancelar() {
        fun Papo.num(vararg r: String) = r.firstNotNullOfOrNull { x -> fala.lines().firstOrNull { l -> x in l && l.startsWith("*") }?.substringAfter("*")?.substringBefore("*") }
        val f = "me vê uma parmegiana, meu marido é renal crônico"; val outro = "Bife acebolado"
        val p = passos().getValue("MENU").copia().diz(f)
        assertEquals(p.fala, f, p.s.pedido.observacao); assertTrue(p.fala, p.m.carrinho.isEmpty())
        p.copia().diz("cancelar").let { assertEquals("cancelou logo: ${it.fala}", "", it.s.pedido.observacao) }
        p.diz("0", "1", "1"); p.diz(requireNotNull(p.num(outro)) { p.fala })
        for (i in 1..16) { if (p.s.pedido.parte == Parte.RESUMO) break; p.diz(if (p.s.pedido.parte == Parte.ENDERECO) "Rua das Flores, 120" else p.num("Fechar", "Entregar", "Centro", "Está certo", "Dinheiro, sem troco", "Dinheiro") ?: "1") }
        assertEquals(p.fala, Parte.RESUMO, p.s.pedido.parte); assertTrue(p.fala, outro in p.fala); assertEquals(1, p.m.carrinho.size)
        assertTrue("o recado do outro prato está à vista: ${p.fala}", "Observação: $f" in p.fala)
        p.copia().diz("cancelar").let { assertEquals("cancelou no resumo: ${it.fala}", "", it.s.pedido.observacao); assertTrue(it.m.carrinho.isEmpty()) }
        p.diz(requireNotNull(p.num("Escrever uma observação"))); assertTrue(p.fala, f in p.fala && "Para apagar, mande 1" in p.fala)
        p.diz("1"); assertEquals("", p.s.pedido.observacao); assertEquals(Parte.RESUMO, p.s.pedido.parte); assertFalse(p.fala, "Observação:" in p.fala)
    }

    /** As oito que a 1.0.3 só anotava com a lista aberta: no menu e na lista chegam à casa uma vez só; antes do nome ele lê como avisar. O pedido segue igual. */
    @Test fun saudeEscritaNoMenuENaListaChegaACasaEAntesDoNomeAvisa() {
        val fotos = passos(); val erros = ArrayList<String>()
        for (onde in listOf("MENU", "LISTA", "NOME")) for (f in listOf(
            "me vê uma parmegiana, meu marido é renal crônico", "me vê uma parmegiana, meu marido é cardíaco", "quero uma parmegiana, estou em pós-operatório", "quero uma parmegiana, tirei o siso ontem",
            "quero uma parmegiana, uso dentadura", "quero uma parmegiana, estou de aparelho", "quero uma parmegiana, sigo halal", "quero uma parmegiana zero queijo",
        )) {
            val p = fotos.getValue(onde).copia().diz(f)
            if (onde == "NOME") { assertEquals(p.fala, "", p.s.pedido.observacao); p.diz("Ana Paula") }
            val vai = if (onde == "NOME") "" else f
            if (onde == "NOME") { if (vai != p.s.pedido.observacao || TextosDaCasa.SE_FOR_ALERGIA !in p.fala || "Vai como recado" in p.fala || p.m.carrinho.isNotEmpty()) { erros += "$onde: $f => [${p.s.pedido.observacao}] ${p.fala.take(200)}"; continue } }
            else if (p.s.pedido.observacao != f || p.fala.split("Vai como recado").size != 2 || f !in p.fala || p.m.carrinho.isNotEmpty()) { erros += "$onde: $f => [${p.s.pedido.observacao}] ${p.fala.take(200)}"; continue }
            for (i in 1..4) if (p.m.carrinho.isEmpty()) p.diz("1")
            if (p.m.carrinho.size != 1 || p.s.pedido.observacao != vai) erros += "$onde, até o carrinho: $f => ${p.m.carrinho.size} item, [${p.s.pedido.observacao}] ${p.fala.take(200)}"
        }
        assertEquals("", erros.joinToString("\n"))
    }

    /** "Sem couve" junto da doença não pode calar a doença: o recado de saúde tem de chegar à cozinha. */
    @Test fun semCouveNaoCalaORecadoDeSaude() {
        val erros = ArrayList<String>()
        for (onde in listOf("MENU", "LISTA", "E_ESSE")) for (original in CONTAM.filter { "capricha" !in it }) for (sem in listOf("sem couve", "sem tomate")) {
            val f = original.replaceFirst("feijoada", "feijoada $sem").replaceFirst("parmegiana", "parmegiana $sem")
            val p = passos().getValue(onde).copia().diz(f)
            if (p.s.step != OrderStep.HANDOFF && (f !in p.s.pedido.observacao || f !in p.fala)) erros += "$onde: $f => [${p.s.pedido.observacao}] ${p.fala.take(160)}"
            assertTrue(f, p.m.carrinho.isEmpty())
        }
        assertEquals("", erros.joinToString("\n"))
    }

    /** Fora os quatro que a 1.0.3 já anotava (executada em 30/12/2026), pedido comum não vira recado. */
    @Test fun pedidoComumNaoViraRecado() {
        val da103 = mapOf("uma feijoadinha por favor" to listOf("MENU", "LISTA"), "cheguei varado de fome, bota pra descer uma parmegiana" to listOf("LISTA"), "me vê uma fejoada" to listOf("LISTA"), "manda um xis bacon no capricho" to listOf("LISTA"))
        val erros = ArrayList<String>()
        for (onde in listOf("MENU", "LISTA")) for (f in listOf("quero uma feijoada", "cheguei varado de fome, bota pra descer uma parmegiana", "me vê uma fejoada", "manda um xis bacon no capricho", "tem parmegiana aí?", "uma feijoadinha por favor", "vou querer um strogonoff hoje")) {
            val p = passos().getValue(onde).copia().diz(f)
            if (p.s.pedido.observacao != (if (onde in da103[f].orEmpty()) f else "") || (p.m.achados.isEmpty() && "R$ 32,00" !in p.fala.substringBefore("\n\n"))) erros += "$onde: $f => [${p.s.pedido.observacao}] ${p.fala.take(160)}"
        }
        assertEquals("", erros.joinToString("\n"))
    }

    @Test fun perguntaSemInterrogacaoTambemMandaFalarComACasa() {
        for (f in listOf("tem amendoim no pudim", "o strogonoff leva leite")) {
            val p = passos().getValue("LISTA").copia().diz(f); assertTrue("$f => ${p.fala}", "falar com a casa" in p.fala)
        }
    }

    @Test fun chamarDepoisDeMuitasCortesiasAindaChamaACasa() {
        for ((onde, foto) in passos()) { val p = foto.copia(); p.s = p.s.copy(softErrorCount = 5); assertEquals(onde, OrderStep.HANDOFF, p.diz("tá aí?").s.step) }
    }

    @Test fun pratoComNomeDeCumprimentoGanha() {
        val casa = cardapio().let { it.copy(itens = it.itens + Item("opa", "lan", "Opa Burguer", precoCents = 2500, ordem = 20) + Item("salve", "lan", "Salve", precoCents = 2500, ordem = 21)) }
        assertEquals(listOf("item:opa"), Papo(casa).diz("oi", "opa").m.achados)
        assertEquals(listOf("item:salve"), Papo(casa).diz("oi", "salve").m.achados)
    }

    /** "Prato do Dia" e "Bom Bocado" não fazem de "bom dia" um prato, nem um endereço. */
    @Test fun palavrasDeDoisPratosNaoFazemDoCumprimentoUmPrato() {
        val casa = cardapio().let { it.copy(itens = it.itens + Item("pdia", "pratos", "Prato do Dia", precoCents = 2500, ordem = 20) + Item("bocado", "sob", "Bom Bocado", precoCents = 800, ordem = 21)) }
        for ((onde, foto) in passos(casa)) { val p = foto.copia().diz("bom dia"); assertEquals("$onde => ${p.fala}", foto.s.pedido, p.s.pedido); assertEquals(onde, foto.s.step, p.s.step) }
    }

    @Test fun cumprimentarTodoMundoTambemECumprimento() {
        for (f in listOf("boa noite para todos", "bom dia a todos", "opa pra todos", "olá pra todas")) assertEquals(f, ConversaCurta.CUMPRIMENTO, conversaCurta(f))
        assertEquals(null, conversaCurta("pra todos"))
    }

    @Test fun foraDasListasOpaECumprimentoAteNaCasaDoOpa() {
        val casa = cardapio().let { it.copy(itens = it.itens + Item("opa", "lan", "Opa Burguer", precoCents = 2500, ordem = 20)) }
        for (onde in listOf("PAGAMENTO", "RESUMO", "ENDERECO")) { val p = passos(casa).getValue(onde).copia().diz("opa"); assertTrue("$onde => ${p.fala}", "Oi! 👋" in p.fala) }
    }

    @Test fun quemPedeParaLevarContaParaACasa() {
        for (f in listOf("moça, leva uma feijoada pra minha mãe que faz hemodiálise", "a feijoada leva pra minha vó que faz quimio")) {
            val p = passos().getValue("LISTA").copia().diz(f)
            assertTrue("$f => ${p.fala}", p.s.step == OrderStep.HANDOFF || f.substringAfter("minha ") in p.s.pedido.observacao)
        }
    }

    @Test fun enderecoComPalavraDeCumprimentoFicaInteiro() {
        for (f in SmallTalkCases.ADDRESSES) { val p = passos().getValue("ENDERECO").copia().diz(f); assertTrue("$f => ${p.fala}", p.s.pedido.endereco.orEmpty().isNotEmpty()) }
    }
}
