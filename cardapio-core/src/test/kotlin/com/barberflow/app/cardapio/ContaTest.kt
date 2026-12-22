package com.barberflow.app.cardapio

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContaTest {
    private fun e(vararg porEtapa: Pair<String, List<String>>, sem: Set<String> = emptySet()) =
        Escolhas(porEtapa.associate { (etapa, opcoes) -> etapa to opcoes.map { "$etapa.$it" } }, sem)

    private fun preco(item: ItemAVenda, escolhas: Escolhas): PrecoDoItem = when (val r = calcular(item, escolhas)) {
        is ResultadoDaConta.Ok -> r.preco
        is ResultadoDaConta.Erro -> error("erro ${r.erro} em ${r.etapaId}")
    }

    private fun falha(erro: ErroDeEscolha, etapa: String?, item: ItemAVenda, escolhas: Escolhas) =
        assertEquals(ResultadoDaConta.Erro(erro, etapa), calcular(item, escolhas))

    private val pizza = pizza().vende("pizza")
    private val marmita = marmita().vende("marmita")
    private val xis = hamburguer().vende("xis")
    private fun grande(vararg sabores: String, borda: List<String> = emptyList()) = e("tam" to listOf("grande"), "sab" to sabores.toList(), "bor" to borda)

    @Test fun pizzaMeioAMeioEhAMedia() {
        assertEquals(PrecoDoItem(5_100, 0), preco(pizza, grande("calabresa", "frangoc")))
        assertEquals(PrecoDoItem(4_800, 0), preco(pizza, grande("calabresa")))
    }

    @Test fun mediaQuebradaArredondaParaBaixo() {
        val c = pizza().opcao("sab.calabresa") { it.copy(precoPorTamanho = it.precoPorTamanho + ("tam.grande" to 4_801L)) }
        assertEquals(5_100, preco(c.vende("pizza"), grande("calabresa", "frangoc")).unidadeCents)
        val tres = pizza().etapa("sab") { it.copy(limitePorTamanho = mapOf("tam.grande" to Limite(1, 3))) }
            .opcao("sab.calabresa") { it.copy(precoPorTamanho = it.precoPorTamanho + ("tam.grande" to 1_000L)) }
            .opcao("sab.frangoc") { it.copy(precoPorTamanho = it.precoPorTamanho + ("tam.grande" to 1_000L)) }
            .opcao("sab.portuguesa") { it.copy(precoPorTamanho = it.precoPorTamanho + ("tam.grande" to 1_002L)) }
        assertEquals("3002 / 3 = 1000,67", 1_000, preco(tres.vende("pizza"), grande("calabresa", "frangoc", "portuguesa")).unidadeCents)
    }

    @Test fun bordaMudaComOTamanho() {
        assertEquals(PrecoDoItem(5_100, 800), preco(pizza, grande("calabresa", "frangoc", borda = listOf("cheddar"))))
        assertEquals(PrecoDoItem(2_800, 400), preco(pizza, e("tam" to listOf("broto"), "sab" to listOf("calabresa"), "bor" to listOf("cheddar"))))
    }

    @Test fun precoDoTamanhoVenceOGeralDaOpcao() {
        val c = pizza().opcao("bor.cheddar") { it.copy(precoCents = 100, precoPorTamanho = mapOf("tam.grande" to 800L)) }.vende("pizza")
        assertEquals(800, preco(c, grande("calabresa", borda = listOf("cheddar"))).acrescimosCents)
        assertEquals(100, preco(c, e("tam" to listOf("broto"), "sab" to listOf("calabresa"), "bor" to listOf("cheddar"))).acrescimosCents)
    }

    @Test fun marmitaEHamburguer() {
        assertEquals(2_200, preco(marmita, e("tam" to listOf("m"), "mis" to listOf("frango"), "aco" to listOf("arroz", "feijao", "salada"))).unidadeCents)
        assertEquals(PrecoDoItem(2_500, 800), preco(xis, e("adi" to listOf("bacon", "ovofrito"))))
        assertEquals(2_500, preco(xis, Escolhas()).unidadeCents)
    }

    @Test fun precoNoTamanhoComSaboresQueSoDividem() {
        // Cento de salgados: 50 unidades por R$ 45, até 2 sabores sem preço.
        val c = pizza().item("pizza") { it.copy(ondeFicaOPreco = OndeFicaOPreco.TAMANHO) }.opcao("tam.grande") { it.copy(precoCents = 4_500) }
            .opcao("tam.broto") { it.copy(precoCents = 2_500) }
            .let { c -> c.copy(opcoes = c.opcoes.map { if (it.etapaId == "sab") it.copy(precoPorTamanho = emptyMap()) else it }) }
        assertEquals(emptyList<Problema>(), conferir(c))
        assertEquals(4_500, preco(c.vende("pizza"), grande("calabresa", "portuguesa")).unidadeCents)
    }

    @Test fun limitesPorTamanho() {
        val duas = listOf("frango", "bife")
        assertEquals(2_700, preco(marmita, e("tam" to listOf("g"), "mis" to duas)).unidadeCents)
        falha(ErroDeEscolha.PASSOU, "mis", marmita, e("tam" to listOf("m"), "mis" to duas))
        falha(ErroDeEscolha.FALTOU, "mis", marmita, e("tam" to listOf("m")))
        falha(ErroDeEscolha.FALTOU, "tam", marmita, e("mis" to listOf("frango")))
        falha(ErroDeEscolha.PASSOU, "tam", marmita, e("tam" to listOf("p", "m"), "mis" to listOf("frango")))
    }

    @Test fun saborQueNaoMistura() {
        assertEquals(7_000, preco(pizza, grande("dacasa")).unidadeCents)
        falha(ErroDeEscolha.NAO_MISTURA, "sab", pizza, grande("dacasa", "calabresa"))
    }

    @Test fun escolhasImpossiveis() {
        falha(ErroDeEscolha.ETAPA_DESCONHECIDA, "tam", xis, e("tam" to listOf("grande")))
        falha(ErroDeEscolha.OPCAO_FORA, "adi", xis, e("adi" to listOf("ouro")))
        falha(ErroDeEscolha.REPETIDA, "adi", xis, e("adi" to listOf("bacon", "bacon")))
        falha(ErroDeEscolha.OPCAO_FORA, "adi", hamburguer().acabou("bacon").vende("xis"), e("adi" to listOf("bacon")))
        falha(ErroDeEscolha.ETAPA_DESCONHECIDA, "ponto", xis, e("ponto" to listOf("mal")))
    }

    @Test fun tirarCebolaSoDaMetadeCalabresa() {
        val meia = grande("calabresa", "frangoc")
        assertEquals(listOf(Retiravel("sab.calabresa/cebola", "Cebola", "Calabresa")), retiraveis(pizza, meia))
        assertEquals(5_100, preco(pizza, meia.copy(semIngredientes = setOf("sab.calabresa/cebola"))).unidadeCents)
        val duas = retiraveis(pizza, grande("calabresa", "portuguesa")).map { it.nome to it.de }
        assertEquals(listOf("Cebola" to "Calabresa", "Cebola" to "Portuguesa", "Ovo" to "Portuguesa"), duas)
        assertEquals(listOf("item/tomate", "item/cebola"), retiraveis(xis, Escolhas()).map { it.chave })
    }

    @Test fun naoSeTiraOQueNaoFoiEscolhido() {
        falha(ErroDeEscolha.INGREDIENTE_FORA, null, pizza, grande("frangoc").copy(semIngredientes = setOf("sab.calabresa/cebola")))
        falha(ErroDeEscolha.INGREDIENTE_FORA, null, xis, e(sem = setOf("item/bacon")))
    }

    @Test fun chopeNoComboMarcaAlcool() {
        assertTrue(temAlcool(xis, e("beb" to listOf("chope"))))
        assertFalse(temAlcool(xis, e("beb" to listOf("suco"))))
        assertTrue(temAlcool(esfirras().item("carne") { it.copy(alcool = true) }.vende("carne"), Escolhas()))
    }

    @Test fun valorAltoViraMotivoENaoErroDoPrograma() {
        val caro = hamburguer().item("xis") { it.copy(precoCents = Cents.MAX) }.vende("xis")
        assertEquals(Cents.MAX, preco(caro, Escolhas()).unidadeCents)
        falha(ErroDeEscolha.VALOR_ALTO, null, caro, e("adi" to listOf("bacon")))
        falha(ErroDeEscolha.VALOR_ALTO, null, hamburguer().item("xis") { it.copy(precoCents = Long.MAX_VALUE) }.vende("xis"), Escolhas())
    }

    @Test fun linhaDoCarrinho() {
        assertEquals(2_100L, linha(PrecoDoItem(700, 0), 3))
        assertEquals(1_500L, linha(PrecoDoItem(750, 0), 2))
        assertEquals(69_300L, linha(PrecoDoItem(700, 0), 99))
        assertNull(linha(PrecoDoItem(700, 0), 0)); assertNull(linha(PrecoDoItem(700, 0), 100))
        assertNull(linha(PrecoDoItem(Cents.MAX, 0), 2))
    }

    @Test fun ordemNaoMudaPrecoEMediaFicaEntreOsPrecos() {
        val sorte = Random(20_261_222)
        val sabores = listOf("calabresa", "frangoc", "portuguesa")
        val tabela = pizza().opcoes.filter { it.etapaId == "sab" }.associate { it.id.removePrefix("sab.") to it.precoPorTamanho.getValue("tam.grande") }
        repeat(2_000) {
            val meia = sabores.shuffled(sorte).take(1 + sorte.nextInt(2))
            val borda = listOf("cheddar").take(sorte.nextInt(2))
            val p = preco(pizza, grande(*meia.toTypedArray(), borda = borda))
            assertEquals(p, preco(pizza, grande(*meia.reversed().toTypedArray(), borda = borda)))
            val precos = meia.map(tabela::getValue)
            assertTrue(p.principalCents in precos.min()..precos.max())
            assertEquals(p.principalCents + p.acrescimosCents, p.unidadeCents)
            assertEquals(if (borda.isEmpty()) 0 else 800, p.acrescimosCents)
        }
    }
}
