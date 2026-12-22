package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelosTest {
    private fun montar(vararg ids: String): CardapioDaCasa { var n = 0; return montar(ids.toSet()) { "id${n++}" } }
    private val todos = MODELOS.map { it.id }.toTypedArray()

    /** Preenche só o preço principal, onde ele mora. */
    private fun CardapioDaCasa.comPreco(cents: Long = 1_000): CardapioDaCasa {
        val itemDaEtapa = etapas.associateBy({ it.id }, { e -> itens.first { it.id == e.itemId } })
        val tipo = etapas.associateBy({ it.id }, { it.tipo })
        return copy(
            itens = itens.map { if (it.ondeFicaOPreco == OndeFicaOPreco.ITEM) it.copy(precoCents = cents) else it },
            opcoes = opcoes.map {
                val mora = when (itemDaEtapa.getValue(it.etapaId).ondeFicaOPreco) {
                    OndeFicaOPreco.ITEM -> false
                    OndeFicaOPreco.TAMANHO -> tipo[it.etapaId] == TipoEtapa.TAMANHO
                    OndeFicaOPreco.SABORES -> tipo[it.etapaId] == TipoEtapa.SABORES
                }
                val tamanhos = etapas.filter { e -> e.itemId == itemDaEtapa.getValue(it.etapaId).id }.filter { e -> e.tipo == TipoEtapa.TAMANHO }
                    .flatMap { e -> opcoes.filter { o -> o.etapaId == e.id } }.map { o -> o.id }
                when {
                    !mora -> it
                    tipo[it.etapaId] == TipoEtapa.SABORES -> it.copy(precoPorTamanho = tamanhos.associateWith { cents })
                    else -> it.copy(precoCents = cents)
                }
            },
        )
    }

    @Test fun quinzeModelosNosQuatroGrupos() {
        assertEquals(listOf(4, 6, 3, 2), GrupoModelo.entries.map { g -> MODELOS.count { it.grupo == g } })
        assertEquals(15, MODELOS.map { it.id }.distinct().size); assertEquals(15, MODELOS.map { it.nome }.distinct().size)
    }

    @Test fun cadaModeloSozinhoEhValidoETemCardapio() = MODELOS.forEach {
        val c = montar(it.id)
        assertEquals(it.nome, emptyList<Problema>(), conferir(c)); assertEquals(it.nome, 1, c.cardapios.size)
        if (it.id != "outro") assertTrue(it.nome, c.itens.isNotEmpty())
    }

    @Test fun todosJuntosSaoValidos() {
        val c = montar(*todos)
        assertEquals(emptyList<Problema>(), conferir(c)); assertEquals(15, c.cardapios.size)
        assertEquals(listOf("Bebidas"), c.cardapios.filter { it.tipo == TipoCardapio.ACOMPANHANTE }.map { it.nome })
        // O bacon do hambúrguer, do pastel e do cachorro-quente é um só.
        val bacon = c.lista.single { it.nome == "Bacon" }
        assertEquals(6 + 3, c.opcoes.count { it.opcaoDaCasaId == bacon.id })
    }

    @Test fun acabarUmTamanhoNaoMexeEmOutroItem() {
        val c = montar("churrasco").comPreco()
        val picanha = c.itens.first { it.nome == "Picanha assada" }; val costela = c.itens.first { it.nome == "Costela assada" }
        val meioQuilo = c.vende(picanha.id).tamanho!!.opcoes[1].casa.id
        val sem = c.acabou(meioQuilo)
        assertEquals(listOf("300 g", "1 kg"), sem.vende(picanha.id).tamanho!!.opcoes.map { it.nome })
        assertEquals(3, sem.vende(costela.id).tamanho!!.opcoes.size)
    }

    @Test fun nadaApareceAntesDoPreco() {
        val c = montar(*todos)
        c.itens.forEach { assertEquals(it.nome, MotivoSumiu.SEM_PRECO, (situacao(c, it.id, SEXTA) as Situacao.Sumiu).motivo) }
    }

    @Test fun comPrecoTudoAparecePeloMinimoEPeloMaximo() {
        val semAdicionais = montar(*todos).comPreco()
        val completo = semAdicionais.copy(opcoes = semAdicionais.opcoes.map { o ->
            if (semAdicionais.etapas.first { it.id == o.etapaId }.tipo == TipoEtapa.ESCOLHA) o.copy(precoCents = o.precoCents ?: 100L) else o
        })
        for ((c, cheio) in listOf(semAdicionais to false, completo to true)) {
            assertEquals(emptyList<Problema>(), conferir(c))
            for (item in c.itens.map { c.vende(it.id) }) for (tamanho in item.tamanho?.opcoes?.map { it.id } ?: listOf(null)) {
                val escolhas = Escolhas(item.etapasPara(tamanho).associate { etapa ->
                    val limite = etapa.limitePara(tamanho)
                    etapa.etapa.id to if (etapa.etapa.tipo == TipoEtapa.TAMANHO) listOf(tamanho!!) else etapa.opcoesPara(tamanho).take(if (cheio) limite.max else limite.min).map { it.id }
                })
                val preco = (calcular(item, escolhas) as ResultadoDaConta.Ok).preco
                assertEquals(item.item.nome, 1_000, preco.principalCents)
                if (!cheio) assertEquals(item.item.nome, 0, preco.acrescimosCents)
            }
        }
    }

    @Test fun soBebidasViraOCardapioQueAbreACasa() {
        val c = montar("bebidas")
        assertEquals(TipoCardapio.PRINCIPAL, c.cardapios.single().tipo)
        assertEquals(listOf("Cerveja lata"), c.itens.filter { it.alcool }.map { it.nome })
    }

    @Test fun variosDeUmaVezOndeOItemEhSimples() = assertEquals(
        listOf("Espetinhos", "Peças avulsas", "Esfirras abertas", "Esfirras fechadas", "Esfirras doces", "Salgados por unidade", "Doces", "Bebidas"),
        montar(*todos).categorias.filter { it.variosDeUmaVez }.map { it.nome },
    )

    @Test fun limitesDaTabelaDoDesenho() {
        val c = montar(*todos).comPreco()
        fun limites(item: String, etapa: String): List<Int> {
            val vende = c.vende(c.itens.first { it.nome == item }.id)
            return vende.tamanho!!.opcoes.map { t -> vende.etapas.first { it.etapa.nome == etapa }.limitePara(t.id).max }
        }
        assertEquals(listOf(1, 1, 2), limites("Marmita", "mistura")); assertEquals(listOf(3, 3, 3), limites("Marmita", "acompanhamentos"))
        assertEquals(listOf(1, 2), limites("Pizza", "sabores")); assertEquals(listOf(1, 2, 3), limites("Sorvete", "sabores"))
        assertEquals(listOf(2, 3, 3), limites("Açaí", "acompanhamentos"))
        assertTrue(c.etapas.filter { it.nome == "ponto da carne" }.let { e -> e.size == 3 && e.none { it.ativa } })
    }

    @Test fun nenhumaMarcaNosExemplos() {
        val c = montar(*todos)
        val nomes = (c.itens.map { it.nome } + c.lista.map { it.nome }).joinToString(" ").lowercase()
        for (marca in listOf("catupiry", "coca", "guaraná", "nutella", "ovomaltine", "heineken", "philadelphia")) assertTrue(marca, marca !in nomes)
    }

    @Test fun nadaMarcadoNaoMontaNada() = assertEquals(CardapioDaCasa(), montar())
}
