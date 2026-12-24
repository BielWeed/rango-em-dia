package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "10 mini coxinhas: 10 vezes mesmo?": em nome que já conta peças, o número que pode ser de peças é confirmado antes de cobrar. */
class QuantasVezesTest {
    /** Lista de vários de uma vez, que é a que pergunta a quantidade. */
    private fun casa(vararg itens: Pair<String, Long>) = CardapioDaCasa(
        listOf(Cardapio("c", "Lanches")), listOf(Categoria("cat", "c", "Lanches", variosDeUmaVez = true)),
        itens.mapIndexed { i, (nome, preco) -> Item("i$i", "cat", nome, precoCents = preco, ordem = i) },
    )
    private val coxinhas = "10 mini coxinhas" to 1_200L
    private val lata = "Refrigerante lata" to 600L

    /** Na pergunta "quantas" do primeiro item. */
    private fun quantas(nome: String) = Conversa(casa(nome to 1_200L, lata)).comeca().diz("1").also { assertEquals(Tela.QUANTAS, it.m.tela) }
    private fun Conversa.levou() = carrinho.map { it.quantidade }
    private fun Conversa.perguntou() = carrinho.isEmpty() && m.aConfirmar.isNotEmpty()

    @Test fun dezEmDezMiniCoxinhasPerguntaAntesDeLevar() {
        val c = quantas("10 mini coxinhas").diz("10")
        assertEquals(Tela.QUANTAS, c.m.tela); assertTrue(c.carrinho.isEmpty()); assertEquals(listOf(10), c.m.aConfirmar)
        assertTrue("a pergunta não é \"não entendi\"", c.passo is Passo.Mostrar); assertTrue("o 10 de antes não confirma", c.refeita)
        assertEquals(emptyList<String>(), c.m.mostrados)
        assertEquals(
            "*10 mini coxinhas: 10 vezes mesmo?*\n\n10 vezes fica R$ 120,00.\nO número 1 já leva 10 mini coxinhas, R$ 12,00.\n" +
                "Se é isso, mande *10* de novo. Se não, mande quantas vezes você quer, ou *voltar*.\n0 Menu principal",
            c.texto,
        )
        for (dito in listOf("10", "sim", "Sim!", "sim, 10", "10 vezes", "sim 10x")) {
            val d = quantas("10 mini coxinhas").diz("10").diz(dito); assertEquals(dito, listOf(10), d.levou()); assertEquals(Tela.CARRINHO, d.m.tela)
            assertEquals(dito, emptyList<Int>(), d.m.aConfirmar)
        }
        // "1" é uma vez, e não "Fechar pedido"; outro número alto entra direto.
        for ((dito, n) in listOf("1" to 1, "opção 1" to 1, "2" to 2, "20" to 20, "sim, 20" to 20)) {
            val d = quantas("10 mini coxinhas").diz("10").diz(dito); assertEquals(dito, listOf(n), d.levou()); assertEquals(Tela.CARRINHO, d.m.tela); assertTrue(d.passo is Passo.Mostrar)
        }
    }

    @Test fun quandoPergunta() {
        for ((nome, numeros) in listOf(
            "Hot roll, 8 unidades" to listOf(8, 16), "Combinado 30 pçs" to listOf(10, 30), "10 mini coxinhas" to listOf(10, 99),
            "5 fatias de bolo" to listOf(5, 9), "Cento de coxinha" to listOf(10), "Dúzia de brigadeiro" to listOf(12), "20 brigadeiros" to listOf(10, 20),
            "2 pastéis + coca" to listOf(10), "Kit 4 pessoas, 30 pçs" to listOf(30),
        )) for (n in numeros) {
            val c = quantas(nome).diz("$n"); assertTrue("$nome, $n", c.perguntou()); assertEquals("$nome: $n vezes mesmo?", c.fala.titulo)
        }
        for ((nome, numeros) in listOf(
            "Hot roll, 8 unidades" to listOf(1, 2, 3, 7), "5 fatias de bolo" to listOf(4), "2 pastéis + coca" to listOf(2, 4, 9),
            "Cento de coxinha" to listOf(1, 9), "20 brigadeiros" to listOf(2, 9), "4 queijos" to listOf(4, 10, 50), "Refrigerante 350 ml" to listOf(30),
            "3 carnes" to listOf(3, 12),
        )) for (n in numeros) {
            val c = quantas(nome).diz("$n"); assertEquals("$nome, $n", listOf(n), c.levou())
        }
    }

    @Test fun escreveuUnidadesPerguntaNoLugarDoNaoEntendi() {
        for ((nome, dito, n) in listOf(Triple("10 mini coxinhas", "10 unidades", 10), Triple("2 pastéis + coca", "2 unidades", 2), Triple("Cento de coxinha", "50un", 50))) {
            val c = quantas(nome).diz(dito); assertTrue(dito, c.perguntou()); assertEquals(listOf(n), c.m.aConfirmar); assertTrue(c.passo is Passo.Mostrar); assertTrue(c.refeita)
        }
        assertEquals("10 mini coxinhas: 1 vez mesmo?", quantas("10 mini coxinhas").diz("1 unidade").fala.titulo)
        assertTrue(quantas("10 mini coxinhas").diz("1 unidade").texto.contains("\n1 vez fica R$ 12,00.\n"))
        val c = quantas("10 mini coxinhas").diz("10 unidades").diz("10 unidades")
        assertTrue(c.perguntou()); assertTrue(c.passo is Passo.NaoEntendi); assertEquals("Mande só o número de vezes.", c.avisos); assertEquals("10 mini coxinhas: 10 vezes mesmo?", c.fala.titulo)
        assertEquals(listOf(1), c.diz("1").levou())
        // Onde o nome não conta peças, "2 unidades" continua sendo 2.
        assertEquals(listOf(2), quantas("4 queijos").diz("2 unidades").levou())
    }

    @Test fun respostaQueNaoServeContinuaNaMesmaPergunta() {
        for (dito in listOf("não", "o 10", "dez", "3 5", "150", "sim não")) {
            val c = quantas("10 mini coxinhas").diz("10").diz(dito)
            assertTrue(dito, c.passo is Passo.NaoEntendi); assertEquals(listOf(10), c.m.aConfirmar); assertEquals("10 mini coxinhas: 10 vezes mesmo?", c.fala.titulo)
            assertTrue(c.carrinho.isEmpty())
        }
        // Sem a pergunta na tela, "sim" não quer dizer quantidade.
        assertTrue(quantas("10 mini coxinhas").diz("sim, 10").passo is Passo.NaoEntendi)
        assertTrue(quantas("10 mini coxinhas").diz("sim").passo is Passo.NaoEntendi)
    }

    @Test fun voltarEZeroLargamAPergunta() {
        for (dito in listOf("voltar", "0")) {
            val c = quantas("10 mini coxinhas").diz("10").diz(dito)
            assertEquals(dito, emptyList<Int>(), c.m.aConfirmar); assertTrue(c.carrinho.isEmpty())
        }
        val c = quantas("10 mini coxinhas").diz("10").diz("voltar"); assertEquals(Tela.VARIOS, c.m.tela)
        c.diz("1"); assertEquals("10 mini coxinhas: quantas vezes?", c.fala.titulo); assertEquals("10 mini coxinhas: 10 vezes mesmo?", c.diz("10").fala.titulo)
    }

    @Test fun duvidaNoMeioVoltaParaAPergunta() {
        val c = quantas("10 mini coxinhas").diz("10"); val antes = c.m; val texto = c.texto
        c.deNovo(); assertEquals(antes, c.m); assertEquals(texto, c.texto); assertTrue("foto, áudio ou envio que falhou: não vale o que veio antes", c.refeita)
        assertEquals(listOf(10), c.diz("10").levou())
    }

    @Test fun variosItensMostramCadaUm() {
        fun dois() = Conversa(casa(coxinhas, lata)).comeca().diz("1 2").also { assertEquals(Tela.QUANTAS, it.m.tela) }
        val c = dois().diz("10 3")
        assertTrue(c.perguntou()); assertEquals(listOf(10, 3), c.m.aConfirmar); assertTrue(c.refeita)
        assertEquals(
            "*São essas quantidades mesmo?*\n\n10x 10 mini coxinhas, R$ 120,00\n3x Refrigerante lata, R$ 18,00\nO número 1 já leva a porção inteira.\n" +
                "Se é isso, mande *10 3* de novo. Se não, mande as quantidades certas, na mesma ordem, ou *voltar*.\n0 Menu principal",
            c.texto,
        )
        for (dito in listOf("10 3", "sim", "sim, 10 3")) assertEquals(dito, listOf(10, 3), dois().diz("10 3").diz(dito).levou())
        assertEquals(listOf(1, 3), dois().diz("10 3").diz("1 3").levou())
        dois().diz("10 3").diz("10").let { assertEquals(MotivoRuim.QUANTIDADES_DIFERENTES, it.motivo); assertEquals(listOf(10, 3), it.m.aConfirmar) }
        // Só o item sem contagem passou de 10: ninguém pergunta nada.
        assertEquals(listOf(2, 30), dois().diz("2 30").levou())
        assertEquals(listOf(9, 3), dois().diz("9 3").levou())
        // Unidades em um dos dois também vira pergunta.
        assertEquals(listOf(2, 3), dois().diz("2 unidades 3").m.aConfirmar)
    }

    @Test fun itemQueAcabouNoMeioNaoRecebeAQuantidadeDoOutro() {
        val c = Conversa(casa(coxinhas, lata)).comeca().diz("1 2").diz("10 3")
        c.muda { it.item("i0") { i -> i.copy(acabou = Acabou(null)) } }.diz("sim")
        assertTrue(c.carrinho.isEmpty()); assertEquals(emptyList<Int>(), c.m.aConfirmar); assertEquals(Tela.QUANTAS, c.m.tela)
        assertEquals("Refrigerante lata: quantas unidades?", c.fala.titulo)
        assertEquals(listOf(2), c.diz("2").levou())
    }

    @Test fun mudarQuantidadeSoPerguntaParaAumentar() {
        fun naQuantidade(vezes: String) = quantas("10 mini coxinhas").diz(vezes).also { c -> c.diz(c.numero("Mudar quantidade")); assertEquals(Tela.QUANTIDADE, c.m.tela) }
        val c = naQuantidade("2").diz("10")
        assertEquals(listOf(2), c.levou()); assertEquals(listOf(10), c.m.aConfirmar); assertTrue(c.refeita)
        assertEquals(
            "*10 mini coxinhas: 10 vezes mesmo?*\n\n10 vezes fica R$ 120,00.\nO número 1 já leva 10 mini coxinhas, R$ 12,00.\n" +
                "Se é isso, mande *10* de novo. Se não, mande quantas vezes você quer, ou *voltar*.\n0 Menu principal",
            c.texto,
        )
        assertEquals(listOf(10), c.diz("10").levou()); assertEquals(Tela.CARRINHO, c.m.tela)
        assertEquals(listOf(1), naQuantidade("2").diz("10").diz("1").levou())
        naQuantidade("2").diz("10").diz("voltar").let { assertEquals(listOf(2), it.levou()); assertEquals(Tela.CARRINHO, it.m.tela); assertEquals(emptyList<Int>(), it.m.aConfirmar) }
        assertEquals(listOf(3), naQuantidade("2").diz("3").levou())
        // Para baixo entra direto, mesmo alto.
        val alto = quantas("10 mini coxinhas").diz("15").diz("15"); alto.diz(alto.numero("Mudar quantidade"))
        assertEquals(listOf(11), alto.diz("11").levou())
        // "8 unidades" sem aumentar continua não entendido, como era.
        naQuantidade("9").diz("8 unidades").let { assertTrue(it.passo is Passo.NaoEntendi); assertEquals(listOf(9), it.levou()); assertEquals(emptyList<Int>(), it.m.aConfirmar) }
        naQuantidade("2").diz("8 unidades").let { assertEquals(listOf(8), it.m.aConfirmar); assertEquals(listOf(2), it.levou()) }
    }

    @Test fun oPrecoDaPerguntaEODoCarrinho() {
        val c = Conversa(hamburguer().item("xis") { it.copy(nome = "10 mini burgers") }).comeca().escolhe("10 mini")
        c.diz(c.numero("Colocar adicionais")).escolhe("Bacon,"); c.diz(c.numero("Pronto, pode seguir"))
        assertEquals(3_000L, c.carrinho.single().unidadeCents)
        c.diz(c.numero("Mudar quantidade")).diz("10")
        assertTrue(c.texto, c.texto.contains("\n10 vezes fica R$ 300,00.\nO número 1 já leva 10 mini burgers, R$ 30,00.\n"))
        assertEquals(30_000L, c.diz("10").total)
    }

    @Test fun vezesEPorcoesEscritas() {
        for ((dito, n) in listOf("2 vezes" to 2, "1 vez" to 1, "2 porções" to 2, "2 porcoes" to 2, "1 porção" to 1, "duas vezes" to 2, "uma vez" to 1, "três vezes" to 3, "2vezes" to 2)) {
            assertEquals(dito, listOf(n), quantas("Coxinha").diz(dito).levou())
            val c = quantas("Coxinha").diz("5"); c.diz(c.numero("Mudar quantidade")); assertEquals(dito, listOf(n), c.diz(dito).levou())
        }
        // Escrito por extenso também é quantidade para a regra de perguntar.
        assertEquals(listOf(10), quantas("10 mini coxinhas").diz("dez vezes").m.aConfirmar)
        assertEquals(listOf(12), quantas("10 mini coxinhas").diz("12 porções").m.aConfirmar)
        for (dito in listOf("duas", "vezes", "2 vezes mais", "umas vezes")) assertTrue(dito, quantas("Coxinha").diz(dito).passo is Passo.NaoEntendi)
    }
}
