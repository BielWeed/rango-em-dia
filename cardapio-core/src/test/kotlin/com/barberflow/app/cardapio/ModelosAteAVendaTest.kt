package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Caça 29: o caminho do modelo pronto até a primeira venda. */
class ModelosAteAVendaTest {
    private fun sushi() = esfirras().item("carne") { it.copy(nome = "Sushi de salmão, 4 unidades", precoCents = 1_800) }
        .item("queijo") { it.copy(nome = "Hot roll, 8 unidades") }.item("frango") { it.copy(nome = "Refrigerante 350 ml") }

    @Test fun nomeQueJaContaPecasDizOQueOUmLeva() {
        val um = Conversa(sushi()).comeca().escolhe("Sushi")
        assertEquals("Sushi de salmão, 4 unidades: quantas vezes?", um.fala.titulo)
        assertEquals("O número 1 já leva Sushi de salmão, 4 unidades, R$ 18,00.", um.fala.extra.first())
        // "350 ml" não conta peças: a pergunta continua a de sempre.
        assertEquals("Refrigerante 350 ml: quantas unidades?", Conversa(sushi()).comeca().escolhe("Refrigerante").fala.titulo)
    }

    /** "8 unidades" ali é o prato: virar 8 porções cobraria 64 peças de quem lê mal. */
    @Test fun oitoUnidadesNaoViramOitoPorcoes() {
        val hot = Conversa(sushi()).comeca().escolhe("Hot roll"); assertEquals(Tela.QUANTAS, hot.m.tela)
        hot.diz("8 unidades"); assertEquals(Tela.QUANTAS, hot.m.tela); assertTrue(hot.carrinho.isEmpty())
        hot.diz("2x"); assertEquals(listOf(2), hot.carrinho.map { it.quantidade })
        hot.escolhe("Mudar quantidade"); assertEquals(Tela.QUANTIDADE, hot.m.tela)
        hot.diz("8 unidades"); assertEquals(listOf(2), hot.carrinho.map { it.quantidade })
        assertEquals("um dos dois conta peças", Tela.QUANTAS, Conversa(sushi()).comeca().escolhe("Hot roll", "Refrigerante").diz("8 unidades 2 unidades").m.tela)
        assertEquals(listOf(2), Conversa(sushi()).comeca().escolhe("Refrigerante").diz("2 unidades").carrinho.map { it.quantidade })
    }

    @Test fun centoEDuziaJaContamPecas() {
        for (nome in listOf("Cento de coxinha", "Meio cento de kibe", "Dúzia de brigadeiro", "Uma duzia de pastel")) {
            val c = Conversa(esfirras().item("carne") { it.copy(nome = nome) }).comeca().escolhe(nome); assertEquals("$nome: quantas vezes?", c.fala.titulo)
            c.diz("50 unidades"); assertTrue(nome, c.carrinho.isEmpty()); c.diz("1"); assertEquals(nome, listOf(1), c.carrinho.map { it.quantidade })
        }
        for (nome in listOf("Centopeia de queijo", "Suco 100 por cento natural"))
            assertEquals("$nome: quantas unidades?", Conversa(esfirras().item("carne") { it.copy(nome = nome) }).comeca().escolhe(nome).fala.titulo)
    }

    @Test fun variosComVirgulaNoNomeVaoUmPorLinha() {
        val dois = Conversa(sushi()).comeca().escolhe("Sushi", "Hot roll")
        assertEquals(listOf("Sushi de salmão, 4 unidades", "Hot roll, 8 unidades"), dois.fala.corpo)
    }

    @Test fun tamanhoOuSaborAZeroNaoSaiDeGraca() {
        val m = situacao(marmita().opcao("tam.p") { it.copy(precoCents = 0) }, "marmita", SEXTA) as Situacao.Sumiu
        assertEquals(MotivoSumiu.SEM_PRECO, m.motivo); assertEquals("P", m.onde)
        val p = situacao(pizza().opcao("sab.calabresa") { it.copy(precoPorTamanho = it.precoPorTamanho + ("tam.grande" to 0L)) }, "pizza", SEXTA) as Situacao.Sumiu
        assertEquals(MotivoSumiu.SEM_PRECO, p.motivo); assertEquals("Calabresa", p.onde)
        // Acréscimo a zero continua valendo: é o arroz que já vem.
        assertTrue(situacao(marmita(), "marmita", SEXTA) is Situacao.AVenda)
    }

    @Test fun ovoPagoNaoTransformaOArrozEmPorcaoExtra() {
        val c = marmita().opcao("aco.salada") { it.copy(precoCents = 200) }
        fun preparo(vararg aco: String) = preparoDaLinha(
            montarLinha(c.vende("marmita"), "c", Escolhas(mapOf("tam" to listOf("tam.m"), "mis" to listOf("mis.frango"), "aco" to aco.map { "aco.$it" })))!!,
        ).map { it.texto }
        assertEquals("Arroz, feijão, salada", preparo("arroz", "feijao", "salada").last())
        assertEquals("Arroz, feijão", preparo("arroz", "feijao").last())
        assertEquals("A mais: salada", preparo("salada").last())
    }

    @Test fun tamanhoNovoNasceComOLimiteDoUltimo() {
        var i = 0
        val c = marmita().comOpcao("tam", "GG") { "n${++i}" }
        val gg = c.opcoes.last()
        assertEquals(Limite(1, 2), c.etapas.first { it.id == "mis" }.limitePorTamanho[gg.id])
        assertFalse(gg.id in c.etapas.first { it.id == "aco" }.limitePorTamanho)
        assertEquals(emptyList<Problema>(), conferir(c).filter { it.defeito == Defeito.REFERENCIA_QUEBRADA })
    }

    @Test fun regraDoTamanhoComNumeroNoNome() {
        val c = pizza().daCasa("grande") { it.copy(nome = "2 bolas") }
        assertEquals("Escolhe 1 · até 2 em 2 bolas · preço pela média", linhasDasEtapas(c, "pizza")[1].regra)
    }

    /** Nome colado de outro lugar traz espaço que não é espaço: continua contando peças. */
    @Test fun espacoEspecialNaoEscondeAContagem() {
        val c = Conversa(esfirras().item("carne") { it.copy(nome = "10\u00A0mini coxinhas") }).comeca().escolhe("10")
        assertEquals("10\u00A0mini coxinhas: quantas vezes?", c.fala.titulo); c.diz("10 unidades"); assertTrue(c.carrinho.isEmpty())
    }

    @Test fun nomeQueComecaComAQuantidadeOuTrazPcsContaPecas() {
        fun casa(nome: String) = Conversa(esfirras().item("carne") { it.copy(nome = nome) }).comeca().escolhe(nome)
        // O negrito que a dona pôs no número não aparece na tela, e também não pode esconder a contagem.
        Conversa(esfirras().item("carne") { it.copy(nome = "*10* mini coxinhas") }).comeca().escolhe("10 mini coxinhas").let { c ->
            assertEquals("10 mini coxinhas: quantas vezes?", c.fala.titulo); c.diz("10 unidades"); assertTrue(c.carrinho.isEmpty())
        }
        for (nome in listOf("10 mini coxinhas", "2 pastéis + coca", "Combinado 30 pçs", "Combinado 30pcs", "Porção 12 pç", "Kit 6 pc", "20 brigadeiros", "8 hot rolls", "12 esfihas")) {
            val c = casa(nome); assertEquals("$nome: quantas vezes?", c.fala.titulo)
            // Sem pergunta na tela, "sim, 10" não é quantidade; "10 unidades" não entra sem confirmar (P31).
            for (dito in listOf("sim, 10", "10 unidades")) { c.diz(dito); assertTrue("$nome $dito", c.carrinho.isEmpty()) }
            c.diz("2"); assertEquals(nome, listOf(2), c.carrinho.map { it.quantidade })
        }
        for (nome in listOf(
            "500 ml de açaí", "2 litros de suco", "2 litro de suco", "5 l de caldo", "300 g de picanha", "2 kg de frango", "20 cm de lanche", "12 oz de shake",
            "4 queijos", "3 Queijos", "4 estações", "2 carnes", "3 chocolates", "2 sabores", "12 - Calabresa", "12. Calabresa", "3 em 1", "1 pastel",
            "Pizza 4 queijos", "01 X-Tudo", "7up", "2 quilos de frango", "500 mls de açaí", "12 polegadas calabresa",
        )) {
            val c = casa(nome); assertEquals("$nome: quantas unidades?", c.fala.titulo)
            c.diz("2 unidades"); assertEquals(nome, listOf(2), c.carrinho.map { it.quantidade })
        }
    }
}
