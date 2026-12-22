package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConferirCardapioTest {
    private fun defeitos(c: CardapioDaCasa) = conferir(c).map { it.defeito }.toSet()
    private fun so(defeito: Defeito, c: CardapioDaCasa) = assertEquals(setOf(defeito), defeitos(c))

    @Test fun exemplosSaoValidos() =
        listOf(marmita(), pizza(), hamburguer(), esfirras()).forEach { assertEquals(emptyList<Problema>(), conferir(it)) }

    @Test fun precoPrincipalMoraNumLugarSo() {
        so(Defeito.PRECO_EM_DOIS_LUGARES, pizza().item("pizza") { it.copy(precoCents = 5_000) })
        so(Defeito.PRECO_EM_DOIS_LUGARES, pizza().opcao("tam.grande") { it.copy(precoCents = 1_000) })
        so(Defeito.PRECO_EM_DOIS_LUGARES, marmita().item("marmita") { it.copy(precoCents = 0) })
        so(Defeito.PRECO_EM_DOIS_LUGARES, pizza().item("pizza") { it.copy(ondeFicaOPreco = OndeFicaOPreco.ITEM, precoCents = 5_000) })
        so(Defeito.PRECO_EM_DOIS_LUGARES, pizza().item("pizza") { it.copy(ondeFicaOPreco = OndeFicaOPreco.TAMANHO) })
    }

    @Test fun comTamanhoOSaborNaoTemPrecoGeral() {
        so(Defeito.PRECO_EM_DOIS_LUGARES, pizza().opcao("sab.calabresa") { it.copy(precoCents = 4_800) })
        so(Defeito.PRECO_EM_DOIS_LUGARES, marmita().opcao("tam.m") { it.copy(precoPorTamanho = mapOf("tam.g" to 100L)) })
    }

    @Test fun doisNomesIguaisNaMesmaPergunta() {
        fun comNome(nome: String) = pizza().let { p -> p.copy(lista = p.lista.map { if (it.id == "portuguesa") it.copy(nome = nome) else it }) }
        so(Defeito.NOME_REPETIDO, comNome(" calabresa "))
        assertEquals(emptyList<Problema>(), conferir(comNome("Calabresa").opcao("sab.portuguesa") { it.copy(ativa = false) }))
    }

    @Test fun precoDependeDeUmaEtapaQueNaoExiste() {
        so(Defeito.SEM_ETAPA_DO_PRECO, hamburguer().item("xis") { it.copy(precoCents = null, ondeFicaOPreco = OndeFicaOPreco.SABORES) })
        so(Defeito.SEM_ETAPA_DO_PRECO, marmita().etapa("tam") { it.copy(ativa = false) })
    }

    @Test fun precoAindaVazioNaoEhDefeito() {
        assertTrue(conferir(marmita().opcao("tam.m") { it.copy(precoCents = null) }).isEmpty())
        assertTrue(conferir(hamburguer().item("xis") { it.copy(precoCents = null) }).isEmpty())
        so(Defeito.PRECO_INVALIDO, hamburguer().item("xis") { it.copy(precoCents = -1) })
        so(Defeito.PRECO_INVALIDO, hamburguer().opcao("adi.bacon") { it.copy(precoCents = Cents.MAX + 1) })
    }

    @Test fun etapasELimites() {
        val outra = Etapa("tam2", "marmita", TipoEtapa.TAMANHO, "outro tamanho", Limite(1, 1))
        so(Defeito.DOIS_TAMANHOS, marmita().let { it.copy(etapas = it.etapas + outra) })
        val sab2 = Etapa("sab2", "pizza", TipoEtapa.SABORES, "mais sabores", Limite(1, 1))
        so(Defeito.DUAS_ETAPAS_DE_SABORES, pizza().let { it.copy(etapas = it.etapas + sab2) })
        for (ruim in listOf(Limite(2, 1), Limite(-1, 1), Limite(0, 0))) so(Defeito.LIMITE_INVALIDO, marmita().etapa("aco") { it.copy(limite = ruim) })
        so(Defeito.LIMITE_INVALIDO, pizza().etapa("sab") { it.copy(limite = Limite(0, 1)) })
        so(Defeito.LIMITE_INVALIDO, marmita().etapa("tam") { it.copy(limite = Limite(0, 1)) })
        so(Defeito.LIMITE_INVALIDO, marmita().etapa("mis") { it.copy(limitePorTamanho = mapOf("tam.g" to Limite(3, 2))) })
    }

    @Test fun quantidadeDeEtapasSoContaAsLigadas() {
        fun com(n: Int, ultimaLigada: Boolean) = hamburguer().let { c ->
            c.copy(etapas = (1..n).map { Etapa("e$it", "xis", TipoEtapa.ESCOLHA, "etapa $it", Limite(0, 1), ativa = it < n || ultimaLigada) }, opcoes = emptyList())
        }
        assertTrue(conferir(com(8, true)).isEmpty())
        assertTrue(conferir(com(9, false)).isEmpty())
        so(Defeito.ETAPAS_DEMAIS, com(9, true))
    }

    @Test fun vinteOpcoesEQuarentaSabores() {
        fun cheia(c: CardapioDaCasa, etapa: String, n: Int) = c.copy(
            opcoes = c.opcoes.filter { it.etapaId != etapa } + (1..n).map { OpcaoDaEtapa("$etapa.x$it", etapa, "x$it") },
            lista = c.lista + (1..n).map { OpcaoDaCasa("x$it", "Opção $it") },
        )
        assertTrue(conferir(cheia(hamburguer(), "adi", 20)).isEmpty()); so(Defeito.OPCOES_DEMAIS, cheia(hamburguer(), "adi", 21))
        assertTrue(conferir(cheia(pizza(), "sab", 40)).isEmpty()); so(Defeito.OPCOES_DEMAIS, cheia(pizza(), "sab", 41))
    }

    @Test fun variosDeUmaVezNaoAceitaItemComEtapa() =
        so(Defeito.VARIOS_COM_ETAPAS, hamburguer().let { c -> c.copy(categorias = c.categorias.map { it.copy(variosDeUmaVez = true) }) })

    @Test fun precisaDeUmCardapioPrincipal() {
        so(Defeito.SEM_PRINCIPAL, esfirras().let { c -> c.copy(cardapios = c.cardapios.map { it.copy(tipo = TipoCardapio.ACOMPANHANTE) }) })
        so(Defeito.SEM_PRINCIPAL, esfirras().let { c -> c.copy(cardapios = c.cardapios.map { it.copy(ativo = false) }) })
    }

    @Test fun nomes() {
        for (ruim in listOf("", "  ", "a\nb", "x".repeat(61))) so(Defeito.NOME_INVALIDO, marmita().daCasa("arroz") { it.copy(nome = ruim) })
        so(Defeito.NOME_INVALIDO, esfirras().item("carne") { it.copy(descricao = "x".repeat(241)) })
        assertTrue(conferir(esfirras().item("carne") { it.copy(nome = "x".repeat(80)) }).isEmpty())
    }

    @Test fun referencias() {
        so(Defeito.REFERENCIA_QUEBRADA, marmita().let { it.copy(lista = it.lista.filter { o -> o.id != "arroz" }) })
        so(Defeito.REFERENCIA_QUEBRADA, marmita().etapa("mis") { it.copy(limitePorTamanho = mapOf("tam.xg" to Limite(1, 2))) })
        so(Defeito.REFERENCIA_QUEBRADA, pizza().opcao("bor.cheddar") { it.copy(precoPorTamanho = mapOf("tam.media" to 600L)) })
        so(Defeito.REFERENCIA_QUEBRADA, marmita().let { it.copy(opcoes = it.opcoes + OpcaoDaEtapa("aco.arroz2", "aco", "arroz", 0)) })
        so(Defeito.REFERENCIA_QUEBRADA, esfirras().let { it.copy(itens = it.itens + it.itens[0]) })
        so(Defeito.REFERENCIA_QUEBRADA, esfirras().item("carne") { it.copy(categoriaId = "outra") })
    }

    @Test fun rascunhoDesligadoPodeEstarIncompleto() =
        assertTrue(conferir(pizza().item("pizza") { it.copy(precoCents = 5_000, ativo = false) }).isEmpty())
}
