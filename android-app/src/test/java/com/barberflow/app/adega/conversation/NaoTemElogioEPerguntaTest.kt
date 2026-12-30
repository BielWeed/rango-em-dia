package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Tela
import com.barberflow.app.cardapio.TipoDeAchado
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** As 15 frases que reprovaram a busca em 30/12/2026, e as vizinhas delas: o que a casa não tem, o elogio e a pergunta sobre o prato. */
class NaoTemElogioEPerguntaTest {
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
                d = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx) as OrderDecision.Reply
                s = d.next
                d.effects.filterIsInstance<OrderEffect.ConfirmName>().forEach { cliente = cliente.copy(name = it.name, nameConfirmed = true) }
            }
            return this
        }
    }

    private val onde = listOf(arrayOf("oi"), arrayOf("oi", "1"))

    private fun naoAchou(frase: String, nome: String, parecido: String?) = onde.forEach { antes ->
        val p = Papo().diz(*antes, frase)
        assertTrue("$frase: ${p.fala}", "Não achei *$nome* no cardápio." in p.fala)
        assertTrue("$frase: vem antes do parecido: ${p.fala}", p.fala.startsWith("Não achei"))
        for (f in listOf("Você quis dizer?", "É esse?", "Achei no cardápio", "É um desses?")) assertFalse("$frase: ${p.fala}", f in p.fala)
        if (parecido == null) assertFalse("$frase: ${p.fala}", p.m.tela == Tela.BUSCA)
        else { assertTrue("$frase: ${p.fala}", "Temos também" in p.fala && parecido in p.fala); assertEquals(TipoDeAchado.NO_LUGAR, p.m.tipoDeAchado) }
        assertTrue(p.m.carrinho.isEmpty()); assertTrue("não vira recado na comida errada: $frase", p.s.pedido.observacao.isEmpty())
        p.diz("sim"); assertTrue("sim não escolhe o parecido: $frase", p.m.carrinho.isEmpty() && p.m.rascunho == null)
    }

    @Test fun oQueACasaNaoTemEDitoAntesDoParecido() {
        naoAchou("tem suco de maracuja 500ml?", "suco de maracuja", "Suco de laranja")
        naoAchou("manda duas aguas com gas geladas", "aguas com gas", "Água sem gás")
        naoAchou("manda uma lasanha a bolonhesa", "lasanha a bolonhesa", "Lasanha de berinjela")
        naoAchou("quero um strogonoff de carne pf", "strogonoff de carne", "Strogonoff de frango")
        naoAchou("tem batata recheada com cheddar ai?", "batata recheada com cheddar", "Batata frita")
        naoAchou("tem parmegiana de carne hoje?", "parmegiana de carne", "Parmegiana de frango")
        naoAchou("vcs fazem bife a cavalo?", "bife a cavalo", "Bife acebolado")
        naoAchou("vcs tem pudim de chocolate?", "pudim de chocolate", "Pudim de leite")
    }

    @Test fun palavraIgualEmComidaDiferenteNaoEParecida() {
        naoAchou("tem salada de frutas pra sobremesa?", "salada de frutas", null)
        naoAchou("quero uma porção de frango a passarinho", "frango a passarinho", null)
    }

    @Test fun outroLancheEOutraComida() {
        naoAchou("x-egg", "x-egg", "X-Bacon"); naoAchou("tem x tudo ai", "x tudo", "X-Salada"); naoAchou("quero um x-frango", "x-frango", "X-Salada")
        naoAchou("suco detox", "suco detox", "Suco de laranja"); naoAchou("vcs tem batata palha", "batata palha", "Batata frita"); naoAchou("salada de batata", "salada de batata", null)
        naoAchou("hamburguer de frango", "hamburguer de frango", "X-Bacon"); naoAchou("suco de laranja 1 litro", "suco de laranja 1 litro", "Suco de laranja 500 ml")
        naoAchou("frango xadrez", "frango xadrez", null); naoAchou("tem salada caesar", "salada caesar", null)
        naoAchou("pure de batata", "pure de batata", null); naoAchou("lasanha 4 queijos", "lasanha 4 queijos", "Lasanha de berinjela")
        naoAchou("hamburguer artesanal de picanha", "hamburguer artesanal de picanha", "X-Bacon")
    }

    /** O que ele pediu e a casa tem não some por causa do que ela não tem. */
    @Test fun oOutroPratoDaFraseContinuaNaTela() {
        val p = Papo().diz("oi", "quero suco de uva e uma feijoada")
        assertTrue(p.fala, "Não achei *suco de uva*" in p.fala && "Feijoada completa" in p.fala)
        for (f in listOf("quero uma feijoada, laranja à parte", "quero 2 x feijoada")) assertTrue(f, Papo().diz("oi", f).fala.let { "Não achei" !in it && "Feijoada completa" in it })
    }

    @Test fun outroTamanhoEOutraVersaoDaBebida() {
        naoAchou("tem coca de 2 litros?", "coca de 2 litros", "Coca-Cola lata")
        naoAchou("quero uma coca 600ml", "coca 600ml", "Coca-Cola lata")
        naoAchou("tem guarana lata?", "guarana lata", "Guaraná Antarctica")
        naoAchou("coca zero", "coca zero", "Coca-Cola lata")
    }

    @Test fun oQueExisteContinuaSendoAchado() {
        for (antes in onde) for ((frase, item) in listOf(
            "quero uma parmejiana" to "Parmegiana de frango", "strogonof de frago" to "Strogonoff de frango", "lasanha de beringela" to "Lasanha de berinjela",
            "suco de laranja 500ml" to "Suco de laranja", "agua sem gas" to "Água sem gás", "coca lata" to "Coca-Cola lata", "guarana 2l" to "Guaraná Antarctica",
            "pudin de leite" to "Pudim de leite", "batata frita grande" to "Batata frita", "feijoada de hoje ainda tem?" to "Feijoada completa", "x salada" to "X-Salada",
            "quero o hamburguer de carne com bacon" to "X-Bacon", "me ve um guarana de 2 litros bem gelado" to "Guaraná Antarctica", "2 coca lata" to "Coca-Cola lata", "parmegiana urgente" to "Parmegiana de frango", "agua mineral" to "Água sem gás", "x-burguer" to "X-Bacon", "bife com arroz e feijao" to "Bife acebolado",
        )) {
            val p = Papo().diz(*antes, frase)
            assertEquals("$frase: ${p.fala}", Tela.BUSCA, p.m.tela)
            assertTrue("$frase: ${p.fala}", item in p.fala && "Não achei" !in p.fala); assertTrue(p.m.carrinho.isEmpty())
        }
    }

    @Test fun elogioNaoOferecePrato() {
        for (antes in onde) for (frase in listOf(
            "a feijoada de ontem tava boa demais parabens", "amei o strogonoff de frango de sexta", "esse pudim de leite e brabo demais slc",
            "melhor parmegiana da cidade", "a parmegiana de vcs é a melhor", "nossa q pudim gostoso", "que delicia de lasanha hein", "o strogonoff tava show", "minha mae adorou a lasanha", "a lasanha de vcs é nota dez", "vcs mandam bem demais nesse x-bacon", "o bife acebolado de ontem foi top",
        )) {
            val p = Papo().diz(*antes, frase)
            assertTrue("$frase: ${p.fala}", p.fala.startsWith(TextosDaCasa.QUE_BOM)); assertFalse("$frase: ${p.fala}", p.m.tela == Tela.BUSCA)
            assertTrue(p.m.carrinho.isEmpty() && p.s.pedido.observacao.isEmpty())
        }
    }

    @Test fun elogioComPedidoContinuaPedido() {
        for (frase in listOf("amei a parmegiana, quero outra", "adorei o pudim, me ve mais um pudim", "quero aquela feijoada maravilhosa", "uma feijoada e uma coca bom dia", "que saudade, me vê uma feijoada", "sensacional, quero mais uma feijoada",
            "muito boa noite, feijoada", "opa véio, feijoada", "tava ótimo ontem, feijoada", "amei a parmegiana, feijoada", "amei a parmegiana e coca", "feijoada maravilhosa", "x-bacon sensacional", "top, feijoada", "adorei o pudim uma feijoada")) {
            val p = Papo().diz("oi", frase); assertEquals("$frase: ${p.fala}", Tela.BUSCA, p.m.tela); assertFalse(TextosDaCasa.QUE_BOM in p.fala)
        }
        assertFalse(TextosDaCasa.QUE_BOM in Papo().diz("oi", "a feijoada tava boa mas passei mal").fala)
    }

    @Test fun perguntaSobreOPratoMostraEDizQueNaoSabe() {
        for (antes in onde) for ((frase, item) in listOf(
            "o bife acebolado e na chapa ou frito?" to "Bife acebolado", "o strogonoff de frango vem com champignon?" to "Strogonoff de frango",
            "a feijoada é muito gordurosa?" to "Feijoada completa", "essa batata frita é grande?" to "Batata frita", "a parmegiana dá pra dividir pra 2?" to "Parmegiana de frango",
            "qual o tamanho do x-bacon?" to "X-Bacon", "o strogonoff serve 2 pessoas?" to "Strogonoff de frango", "dá pra tirar o tomate do x-salada?" to "X-Salada", "o pudim é zero açúcar?" to "Pudim de leite",
        )) {
            val p = Papo().diz(*antes, frase)
            assertTrue("$frase: ${p.fala}", "Essa eu não sei responder" in p.fala && item in p.fala); assertTrue(p.m.carrinho.isEmpty())
        }
    }

    @Test fun precoEDisponibilidadeNaoSaoPerguntaSemResposta() {
        for (frase in listOf("quanto é a feijoada?", "tem feijoada?", "tem como mandar uma feijoada?")) assertFalse(frase, "Essa eu não sei responder" in Papo().diz("oi", frase).fala)
    }

    /** Na dúvida é pedido. O "véio" de quem chama e o "e mais nada" do fim sumiam com ele, e de dois pratos aparecia um. */
    @Test fun oPedidoNaoSePerde() {
        for (antes in onde) {
            for (f in listOf("opa véio, feijoada", "opa veio, feijoada", "feijoada e mais nada", "feijoada, só isso", "feijoada parceiro", "feijoada de responsa", "2 feijoada", "salve, feijoada meu consagrado")) {
                val p = Papo().diz(*antes, f); assertTrue("$f: ${p.fala}", "Feijoada completa" in p.fala && "Não achei" !in p.fala); assertTrue(p.m.carrinho.isEmpty())
            }
            for (f in listOf("x-bacon e batata frita", "2 x-bacon 3 batata frita", "quero x-bacon e uma batata frita", "batata frita, x-bacon", "uma batata frita uma x-bacon", "x-bacon batata frita")) {
                val p = Papo().diz(*antes, f); assertTrue("$f: ${p.fala}", "X-Bacon" in p.fala && "Batata frita" in p.fala); assertTrue(p.m.carrinho.isEmpty())
            }
            val s = Papo().diz(*antes, "strogonoff com batata palha"); assertTrue(s.fala, "Strogonoff de frango" in s.fala && "Batata frita" !in s.fala)
        }
        for (f in listOf("a feijoada veio fria", "não quero mais nada")) assertFalse(f, Papo().diz("oi", f).m.tela == Tela.BUSCA)
    }

    /** Pode envolver alergia: o prato só aparece sem ressalva se a casa escreveu aquilo dele. */
    @Test fun restricaoQueNaoEstaNoCadastroNuncaPareceAtendida() {
        val restricoes = listOf("sem glúten", "sem lactose", "sem carne", "vegano", "vegana", "zero açúcar", "sem açúcar", "0% lactose", "0 açucar", "zero lactose", "diet", "light", "low carb", "halal", "sem ovo", "sem leite", "sem amendoim", "integral", "sem álcool", "0% álcool")
        for (antes in onde) for (prato in listOf("parmegiana", "strogonoff", "feijoada", "x-bacon", "suco de laranja", "pudim", "coca", "lasanha")) for (como in restricoes) for (f in listOf("$prato $como", "quero $prato $como", "tem $prato $como?")) {
            val p = Papo().diz(*antes, f)
            val texto = p.fala.replace("\"$f\"", "")
            val ofereceu = p.m.tela == Tela.BUSCA && p.m.achados.isNotEmpty()
            val avisou = "Não achei" in texto || "não sei responder" in texto || "restrição alimentar" in texto || "Isto é o que está escrito" in texto
            assertTrue("$f: ${p.fala}", !ofereceu || avisou || p.s.step == OrderStep.HANDOFF); assertTrue(f, p.m.carrinho.isEmpty())
        }
    }

    @Test fun restricaoSemRegistroMostraOPratoSoComoParecido() {
        for (antes in onde) for (f in listOf("pudim diet", "feijoada light", "parmegiana halal")) {
            val p = Papo().diz(*antes, f)
            assertTrue("$f: ${p.fala}", p.fala.indexOf("Não achei") in 0 until p.fala.indexOf("Temos também")); assertEquals(TipoDeAchado.NO_LUGAR, p.m.tipoDeAchado)
        }
        // "Hoje eu tô fit" fala dele, e não do prato.
        val p = Papo().diz("oi", "bota uma lasanha de berinjela que hoje eu to fit"); assertTrue(p.fala, "Lasanha de berinjela" in p.fala && "Não achei" !in p.fala)
    }

    @Test fun modoDePreparoContinuaSendoPedido() {
        for (antes in onde) for ((f, prato) in listOf("x-salada sem tomate" to "X-Salada", "feijoada sem couve" to "Feijoada completa", "quero um x-bacon sem cebola e tomate" to "X-Bacon", "parmegiana sem molho" to "Parmegiana de frango")) {
            val p = Papo().diz(*antes, f)
            assertTrue("$f: ${p.fala}", prato in p.fala && "Não achei" !in p.fala); assertTrue("$f: ${p.fala}", f in p.s.pedido.observacao || TextosDaCasa.NAO_ANOTEI in p.fala)
        }
        assertFalse(Papo().diz("oi", "não quero feijoada").m.tela == Tela.BUSCA)
        // O pedido inteiro nunca vai para a casa como observação: ela leria 2 com 1 no carrinho.
        for (antes in onde) Papo().diz(*antes, "quero 2 x-salada sem tomate").let { assertEquals(it.fala, "", it.s.pedido.observacao); assertTrue(it.fala, "X-Salada" in it.fala && TextosDaCasa.NAO_ANOTEI in it.fala) }
    }
}
