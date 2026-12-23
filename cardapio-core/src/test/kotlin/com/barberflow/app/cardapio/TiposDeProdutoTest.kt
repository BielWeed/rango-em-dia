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

    @Test fun tamanhoCriadoAMaoOuCopiadoTambemEhSoDele() {
        val base = marmita(); val g = base.lista.first { it.nome == "G" }.id
        val copia = base.comCopiaDoItem("marmita", "Marmita fit", ::id); assertEquals(emptyList<Problema>(), conferir(copia))
        val novas = copia.etapas.filter { it.itemId != "marmita" }.map { it.id }.toSet()
        assertTrue(copia.opcoes.filter { it.etapaId in novas }.none { it.opcaoDaCasaId == g }); assertEquals(2, copia.lista.count { it.nome == "G" })
        val (comItem, item) = novoItem(base, "cat", "Suco", ::id)
        val comTamanho = comItem.comEtapa(item, TipoEtapa.TAMANHO, "Tamanho", Limite(1, 1), ::id).let { it.comOpcao(it.etapas.last().id, "G", ::id) }
        assertEquals(2, comTamanho.lista.count { it.nome == "G" })
    }

    @Test fun cervejaJaNasceComMaisDezoito() {
        for (sim in listOf("Cerveja lata", "Chope 300 ml", "Taça de vinho", "Gin tônica", "CAIPIRINHA", "Caipirinha zero açúcar")) assertTrue(sim, pareceAlcool(sim))
        for (nao in listOf("Cerveja zero", "Heineken zero", "Guaraná Antarctica", "Cerveja sem álcool", "Molho de vinho", "Filé ao vinho", "Frango na cerveja", "Refrigerante", "Gengibre", "Rúcula", "Ginger ale")) assertTrue(nao, !pareceAlcool(nao))
        val c = hamburguer().comOpcao("adi", "Cerveja long neck", ::id); assertTrue(c.lista.last().alcool)
        val conversa = Conversa(c.comTodosOsPrecos()).comeca().escolhe("X-salada").escolhe("Colocar adicionais"); conversa.diz(conversa.numero("Cerveja"))
        assertEquals("pergunta a idade", Tela.IDADE, conversa.pronto().m.tela)
    }

    @Test fun trocarONomeDeUmaOpcaoGuardaPrecoENaoMexeEmOutroProduto() {
        val c = hamburguer(); val op = c.opcoes.first { o -> c.lista.first { it.id == o.opcaoDaCasaId }.nome == "Bacon" }
        val novo = c.comNomeDaOpcao(op.id, " Bacon crocante ", ::id)
        assertEquals("Bacon crocante", novo.lista.first { it.id == op.opcaoDaCasaId }.nome); assertEquals(c.opcoes, novo.opcoes)
        // Dois produtos com a mesma opção: só o que está aberto muda.
        val copia = c.comCopiaDoItem("xis", "X-tudo", ::id); val dela = copia.opcoes.first { it.opcaoDaCasaId == op.opcaoDaCasaId && it.id != op.id }
        val mudada = copia.comNomeDaOpcao(dela.id, "Bacon crocante", ::id)
        assertEquals("Bacon", mudada.lista.first { it.id == op.opcaoDaCasaId }.nome); assertEquals(op, mudada.opcoes.first { it.id == op.id })
        assertEquals("Bacon crocante", mudada.lista.first { l -> l.id == mudada.opcoes.first { it.id == dela.id }.opcaoDaCasaId }.nome)
        assertEquals(dela.precoCents, mudada.opcoes.first { it.id == dela.id }.precoCents); assertEquals(emptyList<Problema>(), conferir(mudada))
        // A cerveja que vira "Brahma" continua +18, mesmo que a casa já tivesse uma "Brahma" sem a marca.
        val comMarca = c.copy(lista = c.lista.map { if (it.id == op.opcaoDaCasaId) it.copy(alcool = true) else it } + OpcaoDaCasa("brahma", "Brahma")).comNomeDaOpcao(op.id, "Brahma", ::id)
        assertEquals("brahma", comMarca.opcoes.first { it.id == op.id }.opcaoDaCasaId); assertTrue(comMarca.lista.first { it.id == "brahma" }.alcool)
        // A Coca-Cola da casa não vira +18 porque uma cerveja foi trocada por ela.
        val coca = c.copy(lista = c.lista.map { if (it.id == op.opcaoDaCasaId) it.copy(alcool = true) else it } + OpcaoDaCasa("coca", "Coca-Cola")).comNomeDaOpcao(op.id, "Coca-Cola", ::id)
        assertEquals("coca", coca.opcoes.first { it.id == op.id }.opcaoDaCasaId); assertTrue(!coca.lista.first { it.id == "coca" }.alcool)
        assertEquals("nome de irmã não vale", c, c.comNomeDaOpcao(op.id, "ovo", ::id)); assertEquals(c, c.comNomeDaOpcao(op.id, "  ", ::id))
    }

    @Test fun perguntaDesligadaAparecePraPoderLigar() {
        val c = montar(setOf("hamburguer"), ::id); val item = c.itens.first { i -> c.etapas.any { it.itemId == i.id && !it.ativa } }
        val linha = perguntasDesligadas(c, item.id).single(); assertEquals("Desligada: o cliente não vê", linha.regra)
        assertTrue(linhasDasEtapas(c, item.id).none { it.etapaId == linha.etapaId }); assertEquals(linhasDasEtapas(c, item.id).size + 1, linha.numero)
        assertEquals(emptyList<LinhaDaEtapa>(), perguntasDesligadas(c.copy(etapas = c.etapas.map { it.copy(ativa = true) }), item.id))
    }

    @Test fun porTamanhoNaPizzaQueTinhaPrecoUnicoNosSaboresNaoTravaOSalvar() {
        val c = pizza().let { k -> k.semEtapa(k.etapas.first { it.tipo == TipoEtapa.TAMANHO }.id) }
        val sabores = c.etapas.first { it.tipo == TipoEtapa.SABORES }.id
        val comPreco = c.copy(opcoes = c.opcoes.map { if (it.etapaId == sabores) it.copy(precoCents = 4_000) else it })
        val depois = comPreco.comEtapa("pizza", TipoEtapa.TAMANHO, "Tamanho", Limite(1, 1), ::id)
        assertTrue(conferir(depois).none { it.defeito == Defeito.PRECO_EM_DOIS_LUGARES })
    }

    @Test fun nomesCurtosParaATela() = TipoDeProduto.entries.forEach { assertTrue(it.nome, it.nome.length <= 26); assertTrue(it.explica, it.explica.length <= 48) }
}
