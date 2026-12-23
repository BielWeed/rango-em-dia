package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cada tipo de cadastro nasce certo e o robô sabe vender: do rascunho novo até o carrinho. */
class TiposDeProdutoTest {
    private var n = 0
    private fun id() = "n${n++}"

    @Test fun todoTipoNasceValidoSemPrecoEEhVendidoDoJeitoDele() {
        for (tipo in TipoDeProduto.entries) {
            val (c, itemId) = novoProduto(marmita(), "c", tipo, ::id)
            assertEquals(tipo.nome, emptyList<Problema>(), conferir(c)); assertEquals(tipo.nome, 2, c.itens.size)
            assertEquals("sem preço não aparece", MotivoSumiu.SEM_PRECO, (situacao(c, itemId, SEXTA) as Situacao.Sumiu).motivo)
            val casa = c.comTodosOsPrecos().let { it.copy(itens = it.itens.filter { i -> i.id == itemId }) }
            val conversa = Conversa(casa).comeca().diz("1"); var voltas = 0; val telas = mutableSetOf(conversa.m.tela)
            while (conversa.m.tela != Tela.CARRINHO) { conversa.diz("1").pronto(); telas += conversa.m.tela; check(++voltas < 15) { "${tipo.nome}: ${conversa.texto}" } }
            assertEquals(tipo.nome, 1, conversa.carrinho.size)
            val pergunta = Tela.COMO_QUER in telas
            assertEquals("${tipo.nome}: só o que já vem pronto pergunta como quer", tipo == TipoDeProduto.COM_MUDANCAS || tipo == TipoDeProduto.COMBO, pergunta)
        }
    }

    @Test fun produtoComPerguntasNaoCaiNaListaDeVarios() {
        val base = esfirras()
        val (simples, a) = novoProduto(base, "c", TipoDeProduto.SIMPLES, ::id); assertEquals("cat", simples.itens.first { it.id == a }.categoriaId)
        val (monte, b) = novoProduto(base, "c", TipoDeProduto.MACARRAO, ::id)
        val categoria = monte.categorias.first { it.id == monte.itens.first { i -> i.id == b }.categoriaId }
        assertEquals("Macarrão", categoria.nome); assertEquals("c", categoria.cardapioId); assertEquals(emptyList<Problema>(), conferir(monte))
    }

    @Test fun oTamanhoEhDeCadaProdutoEOIngredienteEhDaCasa() {
        val (c, novo) = novoProduto(montar(setOf("marmita"), ::id), "id-que-nao-existe", TipoDeProduto.MARMITA, ::id); assertEquals("", novo); assertEquals(1, c.itens.size)
        val casa = montar(setOf("marmita"), ::id)
        val (duas, segunda) = novoProduto(casa, casa.cardapios.single().id, TipoDeProduto.MARMITA, ::id)
        fun daCasa(itemId: String, nome: String) = duas.etapas.filter { it.itemId == itemId }.flatMap { e -> duas.opcoes.filter { it.etapaId == e.id } }
            .map { o -> duas.lista.first { it.id == o.opcaoDaCasaId } }.first { it.nome == nome }.id
        val primeira = casa.itens.single().id
        assertNotEquals("a G de uma não é a da outra", daCasa(primeira, "G"), daCasa(segunda, "G")); assertEquals("o arroz é um só", daCasa(primeira, "Arroz"), daCasa(segunda, "Arroz"))
    }

    @Test fun nomesCurtosParaATela() = TipoDeProduto.entries.forEach { assertTrue(it.nome, it.nome.length <= 26); assertTrue(it.explica, it.explica.length <= 48) }
}
