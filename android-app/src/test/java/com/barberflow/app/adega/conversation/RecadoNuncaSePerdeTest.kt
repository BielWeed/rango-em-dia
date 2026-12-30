package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A procura do prato só acrescenta: em toda tela, o que a casa receberia sem ela, a casa recebe com ela, e o cliente lê (30/12/2026).
 * As palavras saem de Busca.kt na hora do teste, então palavra nova entra sozinha. Não existe lista de exceções, e não é para existir.
 */
class RecadoNuncaSePerdeTest {
    private val c = CardapioDaCasa(
        listOf(Cardapio("c", "Cardápio")),
        listOf(Categoria("pratos", "c", "Pratos"), Categoria("beb", "c", "Bebidas", variosDeUmaVez = true, ordem = 1)),
        listOf(
            Item("strog", "pratos", "Strogonoff de frango", descricao = "Com arroz e batata palha", precoCents = 2900, ordem = 0),
            Item("feij", "pratos", "Feijoada completa", descricao = "Com couve, farofa e laranja", precoCents = 3500, ordem = 1),
            Item("coca", "beb", "Coca-Cola lata 350 ml", descricao = "", precoCents = 600, ordem = 2),
            Item("suco", "beb", "Suco de laranja 500 ml", descricao = "", precoCents = 900, ordem = 3),
        ),
    )
    private val conversa = ConversaDoRestaurante { "k" }
    private val agora = Instant.parse("2026-12-25T12:00:00-03:00")
    private val loja = SampleRestaurante.loja(c, agora).copy(casa = casaNoTurno(c, (1..7).map { Turno("t$it", "c", it, 660, 660, 840) }, CasaAgora(), agora, SampleRestaurante.FUSO))
    private val conhecido = AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer(), now = agora.toEpochMilli()).copy(loja = loja)
    private val novo = AdegaTestFixture.context(customer = AdegaTestFixture.newCustomer(), now = agora.toEpochMilli()).copy(loja = loja)

    private fun responde(s: OrderConversationState, i: OrderInput, ctx: OrderTurnContext) = conversa.responder(s, i, ctx) as OrderDecision.Reply
    private fun depoisDe(vararg falas: String, ctx: OrderTurnContext = conhecido) = falas.fold(OrderConversationState(orderKey = "k0")) { s, f -> responde(s, OrderInput(f), ctx).next }
    private fun OrderDecision.Reply.fala() = (reply as? OrderReply.Texto)?.corpo.orEmpty()
    private fun OrderDecision.Reply.chama() = next.step == OrderStep.HANDOFF || effects.any { it is OrderEffect.MarkAttention }

    private fun comCarrinho(): OrderConversationState {
        var s = depoisDe("oi", "coca")
        repeat(6) { if (s.pedido.montagem.carrinho.isEmpty()) s = responde(s, OrderInput("1"), conhecido).next }
        assertEquals("o carrinho precisa ter a coca", 1, s.pedido.montagem.carrinho.size)
        return s
    }

    private fun palavras(): List<String> {
        val caminho = "cardapio-core/src/main/kotlin/com/barberflow/app/cardapio/Busca.kt"
        val fonte = listOf(File("../$caminho"), File(caminho)).first { it.exists() }.readText()
        val todas = Regex("\"([a-z]+(?: [a-z]+){0,2})\"").findAll(fonte).map { it.groupValues[1] }.distinct().toList()
        assertTrue("só ${todas.size} palavras: a leitura de Busca.kt quebrou", todas.size > 300)
        return todas + listOf("zurbina", "passada", "ao ponto", "pouco sal", "sem couve", "pra minha mãe que faz hemodiálise")
    }

    private fun frases() = palavras().flatMap { p -> listOf("quero uma feijoada $p", "feijoada, $p", "coca bem $p") } + listOf(
        "strogonoff de carne", "me vê 2 strogonoff de carne", "strogonoff bem passado", "quero uma coca, manda 2 copos", "quero uma feijoada, separa em 2 potes",
        "feijoada quente", "coca trincando", "suco detox", "feijoada vegana", "uma feijoadinha por favor", "amei a feijoada, parabéns", "bora de feijoada", "feijoada pra viagem",
        "manda duas cocas geladas", "cheguei varado de fome, manda feijoada", "sim, bem passado", "a feijoada de ontem tava boa demais parabens",
    )

    @Test fun aProcuraNuncaCalaOQueIriaParaACasa() {
        val menu = depoisDe("oi")
        val telas = mapOf(
            "primeira mensagem" to OrderConversationState(orderKey = "k0"), "menu" to menu, "lista" to depoisDe("oi", "1"), "é esse" to depoisDe("oi", "feijoada"),
            "carrinho" to comCarrinho(), "dois erros" to depoisDe("oi", "1").copy(invalidCount = 2), "dois balões" to menu,
        )
        val erros = sortedMapOf<String, MutableList<String>>()
        var recados = 0; var chamados = 0
        val frases = frases()
        for ((tela, s) in telas) for (f in frases) {
            val i = if (tela == "dois balões") OrderInput("boa tarde\n$f", MediaKind.TEXT, listOf("boa tarde", f)) else OrderInput(f)
            val sem = responde(s, i, conhecido.copy(semBusca = true)); val com = responde(s, i, conhecido)
            fun erro(o: String) { erros.getOrPut("$o, $tela") { ArrayList() } += "$f => [${com.next.pedido.observacao}] ${com.fala().take(120)}" }
            if (sem.chama()) { chamados++; if (!com.chama()) erro("chamado perdido") }
            val recado = sem.next.pedido.observacao
            // No menu vale também o que a regra de sempre anotaria com a lista aberta: é lá que ela lê a saúde.
            if (recado == s.pedido.observacao && com.next.pedido.observacao != recado && (sem.next.step != OrderStep.PEDIDO || responde(sem.next, i, conhecido.copy(semBusca = true)).next.pedido.observacao != com.next.pedido.observacao)) erro("recado à toa")
            if (recado != s.pedido.observacao) {
                recados++
                if (recado != com.next.pedido.observacao) erro("recado perdido") else if ("Vai como recado" in sem.fala() && "Vai como recado" !in com.fala()) erro("recado sem aviso")
            }
            if (com.next.pedido.montagem.carrinho != sem.next.pedido.montagem.carrinho) erro("carrinho diferente")
        }
        println("@@R frases ${frases.size} telas ${telas.size} recados $recados chamados $chamados")
        assertTrue("o caminho antigo precisa anotar e chamar: $recados e $chamados", recados > 1000 && chamados > 50)
        assertEquals("", erros.entries.joinToString("\n") { (o, l) -> "$o: ${l.size}\n" + l.take(6).joinToString("\n") { "   $it" } })
    }

    /** Antes do nome a frase só espera: dito o nome, ela recebe a resposta que o menu dá, uma vez só, e nunca vira recado: o que o menu anotaria vira aviso. */
    @Test fun antesDoNomeODetalheNaoSomeCalado() {
        val menu = depoisDe("oi"); val noNome = depoisDe("oi", ctx = novo)
        assertEquals("cliente novo precisa estar no nome", OrderStep.ASK_NAME, noNome.step)
        val erros = ArrayList<String>(); var achou = 0
        for (f in frases()) {
            val nome = responde(noNome, OrderInput(f), novo)
            assertTrue("$f: ${nome.fala()}", "Entendi" !in nome.fala()); assertTrue(f, nome.next.pedido.montagem.carrinho.isEmpty())
            if (nome.next.step != OrderStep.ASK_NAME || nome.next.frasesAntesDoNome.isEmpty()) continue
            achou++
            assertEquals(f, "", nome.next.pedido.observacao)
            val depois = responde(nome.next, OrderInput("Ana Paula"), novo); val noMenu = responde(menu, OrderInput(f), conhecido)
            val anotaria = noMenu.next.pedido.observacao.isNotEmpty()
            val fala = if (anotaria) TextosDaCasa.SE_FOR_ALERGIA in depois.fala() && TextosDaCasa.NAO_ANOTEI in depois.fala() && "Vai como recado" !in depois.fala()
                else depois.fala() == "${TextosDaCasa.prazer("Ana Paula")}\n\n${noMenu.fala()}"
            val igual = fala && depois.next.pedido.observacao.isEmpty() && depois.next.pedido.montagem.achados == noMenu.next.pedido.montagem.achados &&
                depois.next.step == noMenu.next.step && depois.chama() == noMenu.chama()
            if (!igual || depois.next.frasesAntesDoNome.isNotEmpty()) erros += "$f => ${depois.fala().take(140)} X ${noMenu.fala().take(140)}"
        }
        println("@@R nome: achou $achou, calou ${erros.size}")
        assertTrue("$achou", achou > 100)
        assertEquals("${erros.size} de $achou", "", erros.take(20).joinToString("\n"))
    }
}
