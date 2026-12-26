package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A casa volta a mexer num item que já vende: nada antigo ressuscita, e o que a tela mostra é o que o cliente vê. */
class MudarOQueJaExisteTest {
    private var n = 0
    private fun id() = "novo${n++}"

    @Test fun opcaoApagadaNaoVoltaComOAcabouAntigo() {
        val c = marmita().daCasa("salada") { it.copy(acabou = Acabou(null), alcool = true, dias = Dias(setOf(3))) }.semOpcao("aco.salada")
        assertTrue("nem é sugerida", c.reaproveitaveisEm("aco").none { it.id == "salada" })
        val nova = c.comOpcao("mis", "Salada", ::id).let { x -> x.lista.first { l -> l.id == x.opcoes.last().opcaoDaCasaId } }
        assertNull(nova.acabou); assertFalse(nova.alcool); assertTrue(SEXTA in nova.dias)
        assertEquals("a que segue em uso é a mesma", "arroz", marmita().comOpcao("mis", "Arroz", ::id).opcoes.last().opcaoDaCasaId)
    }

    @Test fun produtoNovoNaoPegaAOpcaoApagadaDeTodos() {
        val acai = montar(setOf("acai"), ::id); val leite = acai.lista.first { it.nome == "Leite em pó" }
        val semLeite = acai.daCasa(leite.id) { it.copy(acabou = Acabou(null)) }.let { c -> c.opcoes.filter { it.opcaoDaCasaId == leite.id }.fold(c) { x, o -> x.semOpcao(o.id) } }
        val junto = semLeite.juntar(montar(setOf("acai"), ::id)); val usado = junto.opcoes.map { it.opcaoDaCasaId }.toSet()
        assertTrue(junto.lista.filter { it.nome == "Leite em pó" && it.id in usado }.let { l -> l.isNotEmpty() && l.all { it.acabou == null } })
        assertTrue("em uso, segue acabado nos dois", acai.daCasa(leite.id) { it.copy(acabou = Acabou(null)) }.juntar(montar(setOf("acai"), ::id)).let { c -> c.lista.count { it.nome == "Leite em pó" } == 1 })
    }

    @Test fun desligarOLimitePorTamanhoFicaComOQueACasaVia() {
        val soBroto = pizza().semOpcao("tam.grande").etapa("sab") { it.copy(limite = Limite(1, 2), limitePorTamanho = mapOf("tam.broto" to Limite(1, 1))) }
        val e = soBroto.comLimiteUnico("sab").etapas.first { it.id == "sab" }
        assertEquals(Limite(1, 1), e.limite); assertTrue(e.limitePorTamanho.isEmpty())
        val diferentes = marmita().comLimiteUnico("mis").etapas.first { it.id == "mis" }
        assertEquals("tamanhos diferentes: fica o geral, que a tela passa a mostrar", Limite(1, 1), diferentes.limite)
    }

    @Test fun acrescimoPorTamanhoNaoJogaForaOPreco() {
        val c = marmita().opcao("mis.bife") { it.copy(precoCents = 800) }
        val ligado = c.comAcrescimoPorTamanho("mis", ligar = true); val op = ligado.opcoes.first { it.id == "mis.bife" }
        assertNull(op.precoCents); assertEquals(mapOf("tam.p" to 800L, "tam.m" to 800L, "tam.g" to 800L), op.precoPorTamanho)
        assertFalse(ligado.umAcrescimoSoApagaPrecos("mis")); assertEquals(800L, ligado.comAcrescimoPorTamanho("mis", ligar = false).opcoes.first { it.id == "mis.bife" }.precoCents)
        val outro = ligado.opcao("mis.bife") { it.copy(precoPorTamanho = it.precoPorTamanho + ("tam.g" to 1_200L)) }
        assertTrue(outro.umAcrescimoSoApagaPrecos("mis")); assertNull("nunca escolhe um preço por ela", outro.comAcrescimoPorTamanho("mis", ligar = false).opcoes.first { it.id == "mis.bife" }.precoCents)
        assertEquals("a outra pergunta não muda", c.opcoes.filter { it.etapaId == "aco" }, outro.opcoes.filter { it.etapaId == "aco" })
    }

    @Test fun tamanhoNovoSemAcrescimoEhAvisadoNoCardapio() {
        val base = marmita().comAcrescimoPorTamanho("mis", ligar = true); assertNull(linhasDosItens(base, "c", SEXTA).single().alerta)
        val gg = base.comOpcao("tam", "GG", ::id).let { c -> c.opcao(c.opcoes.last().id) { it.copy(precoCents = 3_500) } }
        val linha = linhasDosItens(gg, "c", SEXTA).single()
        assertEquals("GG não aparece: falta o acréscimo em mistura", linha.alerta); assertTrue(linha.ligado)
        assertEquals(3, gg.vende("marmita").tamanho!!.opcoes.size)
    }

    private fun pizzaDeTres() = pizza().etapa("sab") { it.copy(limite = Limite(1, 3), limitePorTamanho = emptyMap()) }
    private fun marcou(c: CardapioDaCasa) = Conversa(c).comeca().escolhe("Pizza").escolhe("Grande").let { it.diz("1") }.also { assertEquals("sab", it.m.etapaId); assertEquals(1, it.m.marcados.size) }

    @Test fun precoNovoDoSaborJaMarcadoEhDitoAntesDeFechar() {
        for (resposta in listOf("Pronto", "outro")) {
            val c = marcou(pizzaDeTres()); val marcado = c.m.marcados.single()
            val numero = if (resposta == "Pronto") c.numero("Pronto") else (c.m.mostrados.indexOfFirst { it.startsWith("opcao:") && !it.endsWith(marcado) } + 1).toString()
            c.muda { it.opcao(marcado) { o -> o.copy(precoCents = o.precoCents?.plus(2_000), precoPorTamanho = o.precoPorTamanho.mapValues { (_, p) -> p + 2_000 }) } }.diz(numero)
            assertTrue("$resposta: ${c.avisos}", c.avisos.startsWith("A casa mudou agora: ")); assertFalse(c.avisos, "✓" in c.avisos)
            assertTrue(c.refeita); assertEquals("sab", c.m.etapaId); assertEquals(listOf(marcado), c.m.marcados)
            c.diz(c.numero("Pronto")); assertEquals("visto, segue", "", c.avisos); assertTrue(c.m.etapaId != "sab")
        }
    }

    @Test fun saborMarcadoQueDeixouDeMisturarNaoPrendeOCliente() {
        val c = marcou(pizzaDeTres()); val marcado = c.m.marcados.single(); val outro = (c.m.mostrados.indexOfFirst { it.startsWith("opcao:") && !it.endsWith(marcado) } + 1).toString()
        c.muda { it.opcao(marcado) { o -> o.copy(naoMistura = true) } }.diz(outro)
        assertTrue(c.m.marcados.isEmpty()); c.diz(outro); assertTrue("só sobrou um que mistura: o item segue", c.m.etapaId != "sab")
    }

    @Test fun opcaoQuePerdeuOPrecoEhDitaAntesDeVoltar() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G").escolhe("Bife").also { assertEquals("aco", it.m.etapaId) }
        c.muda { it.opcao("mis.bife") { o -> o.copy(precoCents = null) } }.diz("1")
        assertEquals("mis", c.m.etapaId); assertEquals("Acabou agora: Bife acebolado.", c.avisos)
    }

    @Test fun boasVindasComONomeDeQualquerCasa() {
        for ((nome, certo) in listOf("Restaurante do João" to "do *Restaurante do João*", "Cantina da Vila" to "da *Cantina da Vila*", "Espetinho do Zé" to "do *Espetinho do Zé*", "Açaí do Parque" to "do *Açaí do Parque*",
            "Lanchonete Central" to "da *Lanchonete Central*", "Delícias da Ana" to "de *Delícias da Ana*", "O Rei do Pastel" to "de *O Rei do Pastel*", "" to "da casa"))
            assertTrue(nome, "atendimento automático $certo." in TextosDaCasa.boasVindas(nome))
    }

    @Test fun boasVindasDeCasaQueNaoEntregaDizQueSeRetira() {
        val loja = Fechando(marmita()).loja
        assertTrue(loja.temEntrega)
        assertFalse(loja.copy(entrega = null).temEntrega); assertFalse(loja.copy(bairros = emptyList()).temEntrega)
        assertEquals(
            "👋 *Olá! Que bom ter você aqui.*\nEste é o atendimento automático da casa.\n\n🔒 _Por enquanto, os pedidos são só para retirar na casa. Usamos seu nome e telefone só para o seu pedido, e o endereço só se ele for para entrega, feita pela casa ou pelo entregador dela. Para apagar, use o número 5 do menu._\n\n*Qual é o seu nome?*",
            TextosDaCasa.boasVindas("", temEntrega = false),
        )
        TextosDaCasa.boasVindas("", temEntrega = false, temRetirada = false).let { assertFalse(it, "retirar" in it); assertTrue(it, "endereço só se ele for para entrega" in it) }
        assertEquals(
            "👋 *Olá! Que bom ter você aqui.*\nEste é o atendimento automático da casa.\n\n🔒 _Usamos seu nome, endereço e telefone só para a entrega, feita pela casa ou pelo entregador dela. Para apagar, use o número 5 do menu._\n\n*Qual é o seu nome?*",
            TextosDaCasa.boasVindas(""),
        )
    }
}
