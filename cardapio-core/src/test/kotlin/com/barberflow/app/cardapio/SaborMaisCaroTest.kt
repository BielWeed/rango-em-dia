package com.barberflow.app.cardapio

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A casa que cobra o sabor mais caro na pizza de dois ou mais sabores (Gabriel, 31/12/2026). Quem não escolheu continua na média. */
class SaborMaisCaroTest {
    private fun cara(c: CardapioDaCasa = pizza()) = c.comSaborMaisCaro("pizza", true)

    private fun conta(c: CardapioDaCasa, tamanho: String, sabores: List<String>, borda: List<String> = emptyList()) =
        (calcular(
            c.vende("pizza"),
            Escolhas(mapOf("tam" to listOf("tam.$tamanho"), "sab" to sabores.map { "sab.$it" }, "bor" to borda.map { "bor.$it" })),
        ) as ResultadoDaConta.Ok).preco

    private fun tresSabores() = pizza().etapa("sab") { it.copy(limitePorTamanho = mapOf("tam.broto" to Limite(1, 2), "tam.grande" to Limite(1, 3))) }

    @Test fun cobraOMaisCaroNoTamanhoEscolhidoEABordaSomaPorFora() {
        assertEquals(PrecoDoItem(5_400, 0), conta(cara(), "grande", listOf("calabresa", "frangoc")))
        assertEquals("a ordem não muda", PrecoDoItem(5_400, 0), conta(cara(), "grande", listOf("frangoc", "calabresa")))
        assertEquals(PrecoDoItem(5_400, 800), conta(cara(), "grande", listOf("calabresa", "frangoc"), listOf("cheddar")))
        assertEquals("um sabor só não muda", PrecoDoItem(4_800, 0), conta(cara(), "grande", listOf("calabresa")))
        assertEquals("três sabores", PrecoDoItem(5_600, 0), conta(cara(tresSabores()), "grande", listOf("calabresa", "portuguesa", "frangoc")))
        assertEquals("o preço é o do tamanho", PrecoDoItem(3_000, 0), conta(cara(tresSabores()), "broto", listOf("calabresa", "frangoc")))
    }

    @Test fun quemNaoEscolheuContinuaNaMedia() {
        assertFalse(pizza().itens.single().saborMaisCaro)
        assertEquals(PrecoDoItem(5_100, 0), conta(pizza(), "grande", listOf("calabresa", "frangoc")))
        assertEquals(pizza(), cara().comSaborMaisCaro("pizza", false))
    }

    @Test fun oMaisCaroNuncaSaiMenorQueAMedia() {
        val r = Random(107)
        repeat(500) {
            val c = tresSabores().copy(opcoes = pizza().opcoes.map { o -> if (o.etapaId == "sab") o.copy(precoPorTamanho = o.precoPorTamanho.mapValues { r.nextLong(1, 9_000) }) else o })
            val sabores = listOf("calabresa", "frangoc", "portuguesa").shuffled(r).take(r.nextInt(1, 4))
            val precos = c.opcoes.filter { o -> o.id in sabores.map { "sab.$it" } }.map { it.precoPorTamanho.getValue("tam.grande") }
            val caro = conta(cara(c), "grande", sabores).principalCents
            assertEquals(precos.max(), caro)
            assertTrue(caro >= conta(c, "grande", sabores).principalCents)
        }
    }

    @Test fun oClienteLeARegraEOMesmoValorNoCarrinho() {
        val c = Conversa(cara()).comeca().escolhe("Pizza")
        assertTrue(c.diz("2").texto.contains("Dois sabores: o preço é o do mais caro."))
        assertFalse(c.texto, c.texto.contains("média"))
        c.diz("1 3").escolhe("Cheddar")
        assertEquals(6_200L, c.total)
        assertTrue(c.texto, c.texto.contains("R$ 62,00"))
        assertTrue(Conversa(cara(tresSabores())).comeca().escolhe("Pizza").diz("2").texto.contains("Mais de um sabor: o preço é o do mais caro."))
    }

    @Test fun trocarARegraNoMeioDoPedidoAvisaOPrecoNovo() {
        val c = Conversa(pizza()).comeca().escolhe("Pizza").diz("2").diz("1 3").escolhe("Sem borda")
        assertEquals(5_100L, c.total)
        c.muda { it.comSaborMaisCaro("pizza", true) }.confere()
        assertEquals(listOf(5_100L to 5_400L), c.conferido.mudancas.filterIsInstance<Mudanca.Preco>().map { it.antesCents to it.agoraCents })
        assertEquals(5_400L, c.total)
    }

    @Test fun trocarARegraComAListaAbertaMostraAListaDeNovo() {
        for (liga in listOf(true, false)) {
            val c = Conversa(if (liga) pizza() else cara()).comeca().escolhe("Pizza").diz("2")
            c.muda { it.comSaborMaisCaro("pizza", liga) }.diz("1 3")
            assertTrue(c.avisos, c.avisos.contains("A casa mudou agora a conta de mais de um sabor."))
            assertTrue(c.texto, c.texto.contains(if (liga) "o preço é o do mais caro" else "o preço é a média dos dois"))
            assertTrue(c.carrinho.isEmpty())
            c.diz("1 3").escolhe("Sem borda")
            assertEquals(if (liga) 5_400L else 5_100L, c.total)
        }
    }

    @Test fun ondeSoCabeUmSaborTrocarARegraNaoRepeteALista() {
        val c = Conversa(pizza()).comeca().escolhe("Pizza").diz("1")
        c.muda { it.comSaborMaisCaro("pizza", true) }.diz("1")
        assertFalse(c.avisos, c.avisos.contains("A casa mudou"))
    }

    @Test fun saborQueAcabaNaoViraContaQueMudou() {
        val c = Conversa(cara().acabou("portuguesa").acabou("dacasa")).comeca().escolhe("Pizza").diz("2")
        c.muda { it.acabou("frangoc") }.diz("1 2")
        assertTrue(c.avisos, c.avisos.contains("Acabou agora: Frango com catupiry"))
        assertFalse(c.avisos, c.avisos.contains("a conta de mais de um sabor"))
    }

    @Test fun trocarARegraComUmSaborJaMarcadoGuardaOSabor() {
        val c = Conversa(pizza()).comeca().escolhe("Pizza").diz("2").diz("1")
        assertEquals(listOf("sab.calabresa"), c.m.marcados)
        c.muda { it.comSaborMaisCaro("pizza", true) }.diz("2")
        assertTrue(c.avisos, c.avisos.contains("a conta de mais de um sabor"))
        assertEquals(listOf("sab.calabresa"), c.m.marcados)
        c.diz("2").escolhe("Sem borda")
        assertEquals(5_400L, c.total)
    }

    @Test fun precoDoSaborERegraMudandoJuntosDizemOPrecoNovo() {
        val c = Conversa(pizza()).comeca().escolhe("Pizza").diz("2")
        c.muda { k -> k.comSaborMaisCaro("pizza", true).let { n -> n.copy(opcoes = n.opcoes.map { if (it.id == "sab.calabresa") it.copy(precoPorTamanho = it.precoPorTamanho.mapValues { 4_900L }) else it }) } }.diz("1 3")
        assertTrue(c.avisos, c.avisos.contains("A casa mudou agora: ") && c.avisos.contains("49,00"))
    }

    @Test fun aCasaLeARegraEAContaDoExemplo() {
        assertTrue(linhasDasEtapas(cara(), "pizza")[1].regra.endsWith("preço do mais caro"))
        assertEquals("48,00 ou 54,00, o mais caro = R$ 54,00", exemploDaConta(cara(), "pizza", SEXTA)!!.conta)
    }

    @Test fun aPartirDeSegueARegraQuandoOTamanhoPedeDoisSabores() {
        fun soDois(c: CardapioDaCasa) = c.etapa("sab") { it.copy(limite = Limite(2, 2), limitePorTamanho = emptyMap()) }
        fun preco(c: CardapioDaCasa) = Listas(Conversa(c).casa).precoDe(Montagem(), c.vende("pizza"))
        assertEquals("a partir de R$ 29,00", preco(soDois(pizza())))
        assertEquals("a partir de R$ 30,00", preco(soDois(cara())))
    }

    @Test fun aCopiaDoProdutoLevaAEscolhaETirarOPrecoDosSaboresDesliga() {
        var n = 0
        val copia = cara().comCopiaDoItem("pizza", "Pizza doce") { "novo-${++n}" }
        assertTrue(copia.itens.single { it.nome == "Pizza doce" }.saborMaisCaro)
        assertFalse(cara().precoEm("pizza", OndeFicaOPreco.TAMANHO).itens.single().saborMaisCaro)
        assertEquals("sem preço nos sabores não há o que escolher", hamburguer(), hamburguer().comSaborMaisCaro("xis", true))
    }
}
