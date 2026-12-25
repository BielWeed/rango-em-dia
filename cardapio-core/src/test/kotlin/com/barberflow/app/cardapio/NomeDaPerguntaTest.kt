package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Sim" sozinho não diz nada a quem cozinha: a resposta que não se explica leva o nome da pergunta. */
class NomeDaPerguntaTest {
    /** Marmita com mais perguntas: nome da pergunta, quantas cabem, e as opções com o preço. */
    private fun marmitaCom(vararg perguntas: Triple<String, Int, List<Pair<String, Long>>>): CardapioDaCasa = perguntas.foldIndexed(marmita()) { i, c, (nome, max, opcoes) ->
        c.copy(
            etapas = c.etapas + Etapa("p$i", "marmita", TipoEtapa.ESCOLHA, nome, Limite(1, max), ordem = 10 + i),
            opcoes = c.opcoes + opcoes.mapIndexed { n, (_, preco) -> OpcaoDaEtapa("p$i.$n", "p$i", "p$i-$n", preco, ordem = n) },
            lista = c.lista + opcoes.mapIndexed { n, (o, _) -> OpcaoDaCasa("p$i-$n", o) },
        )
    }
    private fun linha(c: CardapioDaCasa, vararg respostas: List<Int>) = montarLinha(
        c.vende("marmita"), "c",
        Escolhas(mapOf("tam" to listOf("tam.m"), "mis" to listOf("mis.frango"), "aco" to listOf("aco.arroz", "aco.feijao")) + respostas.mapIndexed { i, r -> "p$i" to r.map { "p$i.$it" } }),
    )!!
    private fun simOuNao(nome: String) = Triple(nome, 1, listOf("Sim" to 0L, "Não" to 0L))
    /** A única resposta de uma pergunta só, na cozinha e no resumo. */
    private fun sai(pergunta: String, resposta: String, preco: Long = 0L, max: Int = 1): Pair<String, String> {
        val l = linha(marmitaCom(Triple(pergunta, max, listOf(resposta to preco, "Outra coisa" to preco))), listOf(0))
        return preparoDaLinha(l).last().texto to linhasDoResumo(listOf(l)).single().substringAfter("feijão, ")
    }

    @Test fun simENaoSaemComONomeDaPergunta() {
        val l = linha(marmitaCom(simOuNao("Quer talher?"), simOuNao("Com farofa?")), listOf(0), listOf(1))
        assertEquals(listOf("Frango grelhado", "Arroz, feijão", "Quer talher: sim", "Com farofa: não"), preparoDaLinha(l).map { it.texto })
        assertEquals(listOf("1x Marmita M: frango grelhado, arroz, feijão, Quer talher: sim, Com farofa: não"), linhasDoResumo(listOf(l)))
        assertEquals("Frango grelhado. Arroz, feijão. Quer talher: sim. Com farofa: não.", detalheDaLinha(l))
    }

    @Test fun cadaRespostaDaListaLevaONome() {
        val daLista = listOf("Sim", "Não", "Com", "Sem", "Quero", "Não quero", "Nenhum", "Nenhuma", "Normal", "Pouco", "Médio", "Muito", "Ambos", "Os dois", "2", "10", "nao", "medio", "Sim!", " Pouco.")
        for (r in daLista) {
            val dito = minuscula(limpo(r))
            assertEquals("Gelo: $dito" to "Gelo: $dito", sai("Gelo", r))
        }
        assertEquals("Quer talher: SIM", sai("Quer talher ?: ", "SIM").first)
    }

    @Test fun respostaQueSeExplicaSaiComoAntes() {
        for (r in listOf("Sem gelo", "Frango grelhado", "Com gelo", "2 ovos", "Não muito passado", "Normal da casa", "500 ml", "Pouco sal"))
            assertEquals(maiuscula(r) to minuscula(r), sai("Como quer?", r))
    }

    @Test fun umaQueNaoSeExplicaBastaParaALinhaLevarONome() {
        val c = marmitaCom(Triple("Molho?", 2, listOf("Normal" to 0L, "Pimenta" to 0L)))
        assertEquals("Molho: normal, pimenta", preparoDaLinha(linha(c, listOf(0, 1))).last().texto)
        assertEquals("Pimenta", preparoDaLinha(linha(c, listOf(1))).last().texto)
    }

    /** Pergunta que cobra: "A mais: sim" e "Quer borda?: catupiry" saíam assim. */
    @Test fun perguntaPagaTambemDizDoQueEOSim() {
        assertEquals("Quer bacon: sim" to "Quer bacon: sim", sai("Quer bacon?", "Sim", 300, max = 2))
        assertEquals("Quer bacon: sim" to "Quer bacon: sim", sai("Quer bacon?", "Sim", 300))
        assertEquals("Quer borda: catupiry" to "Quer borda: catupiry", sai("Quer borda?", "Catupiry", 300))
        assertEquals("A mais: bacon" to "com bacon a mais", sai("adicionais", "Bacon", 300, max = 2))
    }

    /** O que sai continua junto da resposta, e o "SEM" em destaque. */
    @Test fun oQueSaiContinuaDepoisDaResposta() {
        val c = marmitaCom(simOuNao("Vinagrete?")).daCasa("p0-0") { it.copy(retiraveis = listOf(CEBOLA)) }
        val l = linha(c, listOf(0)).let { it.copy(escolhas = it.escolhas.copy(semIngredientes = setOf("p0.0/cebola"))) }
        assertEquals(listOf("Vinagrete: sim", "SEM cebola"), preparoDaLinha(l).takeLast(2).map { it.texto })
        assertTrue(detalheDaLinha(l)!!.endsWith("Vinagrete: sim SEM cebola."))
    }

    @Test fun perguntaSemNomeNaoDeixaDoisPontosSoltos() {
        assertEquals("Sim" to "sim", sai("?", "Sim"))
    }
}
