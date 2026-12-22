package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A casa mexe no cardápio enquanto o cliente responde. Nada entra, sai ou muda de preço sem ele saber. */
class CasaMudaNoMeioTest {
    private fun CardapioDaCasa.cervejaSemAviso() = item("cerveja") { it.copy(alcool = false) }
    private fun Conversa.cervejaViraAlcool() = muda { it.item("cerveja") { i -> i.copy(alcool = true) } }

    @Test fun bebidaQueViraAlcoolicaNaPerguntaDaQuantidade() {
        val c = Conversa(marmita().comBebidas().cervejaSemAviso()).comeca().escolhe("Bebidas").escolhe("Cerveja")
        assertEquals(Tela.QUANTAS, c.m.tela)
        c.cervejaViraAlcool().diz("2"); assertEquals(Tela.IDADE, c.m.tela); assertTrue(c.refeita); assertTrue(c.carrinho.isEmpty())
        c.diz("1").diz("2"); assertEquals(2, c.carrinho.single().quantidade); assertEquals(true, c.m.maiorDeIdade)
    }

    @Test fun menorNaoLevaBebidaQueViraAlcoolica() {
        val c = Conversa(marmita().comBebidas().cervejaSemAviso()).comeca().escolhe("Bebidas").escolhe("Cerveja")
        c.m = c.m.copy(maiorDeIdade = false)
        c.cervejaViraAlcool().diz("2"); assertTrue(c.carrinho.isEmpty()); assertEquals("Cerveja 600 ml não pode entrar no pedido: é só para maiores de 18.", c.avisos)
    }

    @Test fun etapaOpcionalQueEsvaziouEhDita() {
        fun naBorda() = Conversa(pizza()).comeca().escolhe("Pizza").escolhe("Grande").escolhe("Calabresa").muda { c -> c.copy(opcoes = c.opcoes.map { if (it.etapaId == "bor") it.copy(ativa = false) else it }) }
        for (c in listOf(naBorda().diz("tem catupiry?"), naBorda().diz("9"), naBorda().deNovo())) {
            assertTrue(c.avisos, c.avisos.startsWith("Acabou agora: ")); assertFalse(c.avisos, c.avisos.contains("Não ent")); assertTrue(c.refeita); assertEquals(Tela.CARRINHO, c.m.tela)
        }
    }

    @Test fun tamanhoQueAcabouPodeSerTrocado() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").muda { it.copy(opcoes = it.opcoes.map { o -> if (o.id == "tam.m") o.copy(ativa = false) else o }) }.diz("1")
        assertEquals("Acabou agora: M.", c.avisos); assertEquals("tam", c.m.etapaId)
        assertEquals("a escolha nova vale", "mis", c.escolhe("G").m.etapaId); assertEquals("", c.avisos)
    }

    @Test fun precoQueSobeJuntoComOutraMudancaEhDito() {
        val c = Conversa(pizza()).comeca().escolhe("Pizza").escolhe("Grande").escolhe("Calabresa").diz("1"); val antes = c.total
        c.muda { it.copy(opcoes = it.opcoes.map { o -> when { o.etapaId == "bor" -> o.copy(ativa = false); o.precoPorTamanho.isNotEmpty() -> o.copy(precoPorTamanho = o.precoPorTamanho.mapValues { p -> p.value + 5_000 }); else -> o } }) }.confere()
        assertEquals(2, c.conferido.mudancas.size); assertEquals(Mudanca.Preco("Pizza grande", antes, c.total), c.conferido.mudancas.last())
    }

    @Test fun precoDeUmaLinhaNaoEscondeODaOutra() {
        val base = hamburguer().comBebidas().etapa("ponto") { it.copy(ativa = false) }
        val c = Conversa(base).comeca().escolhe("Bebidas").escolhe("Água").diz("1").escolhe("Pedir mais").escolhe("X-salada")
        while (c.m.tela == Tela.ETAPA) c.diz("${c.opcoes.size}")
        assertEquals(2, c.carrinho.size); val antes = c.carrinho[1].unidadeCents
        c.muda { it.etapa("ponto") { e -> e.copy(ativa = true) }.item("agua") { i -> i.copy(precoCents = 500) }.item(c.carrinho[1].itemId) { i -> i.copy(precoCents = i.precoCents!! + 1_000) } }.confere()
        while (c.passo is Passo.Mostrar) c.diz("1")
        assertTrue("${c.conferido.mudancas}", c.conferido.mudancas.containsAll(listOf(Mudanca.Preco("Água", 400, 500), Mudanca.Preco("X-salada", antes, antes + 1_000))))
    }

    @Test fun adicionaisSemPrecoNaoContamComoEtapa() {
        val c = Conversa(modeloPastelSemAdicionais()).comeca(); val nome = c.opcoes.first().substringBefore(',')
        c.diz("1"); assertEquals("Contém glúten. Tem alergia? Fale com a casa antes de pedir.", c.avisos); assertFalse("${c.opcoes}", "Repetir com mudança" in c.opcoes)
        c.escolhe("Pedir mais").escolhe(nome); assertEquals("dois iguais numa linha só", 2, c.carrinho.single().quantidade)
    }
    private fun modeloPastelSemAdicionais(): CardapioDaCasa {
        var n = 0
        return montar(setOf("pastel")) { "x${n++}" }.let { c -> c.copy(itens = c.itens.map { it.copy(precoCents = 1_200, contem = setOf(Contem.GLUTEN)) }) }
    }

    @Test fun repetirMudandoEtapaQueAcabouNaoCriaItem() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1 2").escolhe("Repetir"); assertEquals(Tela.QUAL_ETAPA, c.m.tela)
        c.muda { it.etapa("aco") { e -> e.copy(ativa = false) } }.escolhe("Acompanhamentos")
        assertEquals(1, c.carrinho.size); assertTrue(c.avisos, c.avisos.startsWith("Acabou agora: ")); assertTrue(c.refeita)
    }

    @Test fun limiteQueMudouEhExplicado() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G"); assertEquals(2, c.m.limite.max)
        c.muda { it.etapa("mis") { e -> e.copy(limitePorTamanho = emptyMap(), limite = Limite(1, 1)) } }.diz("1 2")
        assertEquals("Aqui é um número só.", c.avisos); assertTrue(c.refeita); assertEquals("mis", c.m.etapaId)
        val d = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G").diz("1 2").diz("1")
        d.muda { it.etapa("mis") { e -> e.copy(limitePorTamanho = emptyMap(), limite = Limite(1, 1)) } }.confere()
        assertEquals("Marmita G: a casa mudou as opções deste item.", d.avisos); assertEquals(1, d.diz("1").conferido.mudancas.size)
    }

    @Test fun menorQueEscolheuChopeRecebeListaNova() {
        val c = Conversa(hamburguer()).comeca().escolhe("X-salada"); while (c.m.etapaId != "beb") c.diz("${c.opcoes.size}")
        c.escolhe("Chope"); assertEquals(Tela.IDADE, c.m.tela)
        c.diz("2"); assertEquals("beb", c.m.etapaId); assertTrue("os números mudaram", c.refeita); assertFalse(c.opcoes.any { it.startsWith("Chope") })
    }

    @Test fun repetirSemNadaAVendaNaoPerdeOCarrinho() {
        val velho = Conversa(marmita().comBebidas()).comeca().escolhe("Bebidas").escolhe("Água").diz("1").carrinho
        val c = Conversa(marmita().comBebidas()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1 2"); val antes = c.carrinho
        c.muda { it.item("agua") { i -> i.copy(ativo = false) } }.repete(velho)
        assertEquals(antes, c.carrinho); assertTrue(c.avisos, c.avisos.contains("Água")); assertTrue(c.refeita)
    }

    @Test fun opcaoAlcoolicaDeMenorNaoViraAcabou() {
        val c = Conversa(hamburguer()).comeca(); val alcool = c.cardapio.lista.filter { it.alcool }.map { it.nome }
        assertTrue("o exemplo precisa ter bebida alcoólica no combo", alcool.isNotEmpty()); assertNull(c.m.maiorDeIdade)
        val opcao = c.cardapio.opcoes.first { o -> c.cardapio.lista.first { it.id == o.opcaoDaCasaId }.alcool }
        val item = c.cardapio.vende(c.cardapio.etapas.first { it.id == opcao.etapaId }.itemId)
        val escolhas = Escolhas(item.etapas.associate { e -> e.etapa.id to if (e.etapa.id == opcao.etapaId) listOf(opcao.id) else e.opcoes.take(e.etapa.limite.min).map { it.id } })
        c.m = Montagem(maiorDeIdade = false, carrinho = listOf(montarLinha(item, c.cardapio.cardapios.first().id, escolhas)!!)); c.confere()
        while (c.passo is Passo.Mostrar) c.diz("${c.opcoes.size}")
        assertTrue("${c.conferido.mudancas}", Mudanca.SoMaior(alcool.single()) in c.conferido.mudancas); assertTrue("${c.conferido.mudancas}", c.conferido.mudancas.none { it is Mudanca.Acabou })
    }
}
