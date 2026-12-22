package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Letra por letra, contra as telas aprovadas em `docs/design/2026-12-restaurante`. */
class FalasTest {
    @Test fun conversaDaMarmita() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita")
        assertEquals("*Marmita: qual tamanho?*\n1 P, 1 mistura, R$ 18,00\n2 M, 1 mistura, R$ 22,00\n3 G, até 2 misturas, R$ 27,00\n0 Menu principal", c.texto)
        assertEquals("*Marmita M: escolha 1 mistura*\n1 Bife acebolado\n2 Frango grelhado\n0 Menu principal", c.diz("2").texto)
        assertEquals(
            "*Marmita M: escolha até 3 acompanhamentos*\n1 Arroz\n2 Feijão\n3 Macarrão\n4 Salada\n5 Nenhum\n\nResponda os números juntos. Exemplo: 1 2 4\n0 Menu principal",
            c.diz("2").texto,
        )
        assertEquals(
            "*Marmita M, R$ 22,00*\nFrango grelhado. Arroz, feijão, salada.\n\n*Subtotal: R$ 22,00*\n" +
                "1 Fechar pedido\n2 Pedir mais\n3 Mudar quantidade\n4 Tirar um item\n5 Repetir com mudança\n0 Menu principal",
            c.diz("1 2 4").texto,
        )
    }

    @Test fun conversaDaPizza() {
        val c = Conversa(pizza()).comeca().escolhe("Pizza")
        assertEquals("*Pizza: qual tamanho?*\n1 Broto, 1 sabor\n2 Grande, até 2 sabores\n0 Menu principal", c.texto)
        assertEquals(
            "*Pizza grande: escolha 1 ou 2 sabores*\n1 Calabresa, R$ 48,00\n2 Da casa, R$ 70,00 (só sozinho)\n3 Frango com catupiry, R$ 54,00\n4 Portuguesa, R$ 56,00\n\n" +
                "Dois sabores: o preço é a média dos dois. Exemplo: 1 4\n0 Menu principal",
            c.diz("2").texto,
        )
        assertEquals("*Pizza grande: quer borda?*\n1 Cheddar, + R$ 8,00\n2 Sem borda\n0 Menu principal", c.diz("1 3").texto)
    }

    @Test fun sanduiche() {
        val c = Conversa(hamburguer()).comeca().escolhe("X-salada")
        assertEquals(
            "*X-salada: quer adicionais? Até 3*\n1 Bacon, + R$ 5,00\n2 Bacon em dobro, + R$ 9,00\n3 Ovo, + R$ 3,00\n4 Nenhum\n\n" +
                "Responda os números juntos. Exemplo: 1 3\n0 Menu principal",
            c.texto,
        )
        c.diz("1 3").escolhe("Suco").escolhe("Tirar ingrediente")
        assertEquals("*O que quer tirar?*\n1 Tomate\n2 Cebola\n3 Não tirar nada\n\nPode mandar mais de um. Exemplo: 1 2\n0 Menu principal", c.texto)
        assertTrue(c.diz("1 2").texto.startsWith("*X-salada, R$ 40,00*\nCom bacon e ovo a mais. Bebida do combo: suco. SEM tomate, SEM cebola.\n\n*Subtotal: R$ 40,00*\n"))
    }

    @Test fun conversaDasEsfirras() {
        val c = Conversa(esfirras()).comeca()
        assertEquals("*Esfirras: escolha uma ou mais*\n1 Carne, R$ 7,00\n2 Frango, R$ 7,00\n3 Queijo, R$ 7,50\n\nResponda os números juntos. Exemplo: 1 3\n0 Menu principal", c.texto)
        assertEquals("*Quantas de cada, nesta ordem?*\nCarne, Queijo\n\nExemplo: 3 2\n0 Menu principal", c.diz("1 3").texto)
        assertTrue(c.diz("3 2").texto.startsWith("*3x Carne, R$ 21,00*\n*2x Queijo, R$ 15,00*\n\n*Subtotal: R$ 36,00*\n1 Fechar pedido"))
    }

    @Test fun contem() {
        val c = Conversa(marmita().item("marmita") { it.copy(contem = setOf(Contem.LEITE, Contem.GLUTEN)) }).comeca().escolhe("Marmita")
        assertEquals(listOf("Contém glúten e leite. Tem alergia? Fale com a casa antes de pedir."), c.fala.extra)
        assertEquals("só na primeira pergunta", emptyList<String>(), c.diz("2").fala.extra)
        val v = Conversa(esfirras().let { e -> e.copy(itens = e.itens.map { it.copy(contem = setOf(Contem.GLUTEN)) }) }).comeca().diz("1 2").diz("1 1")
        assertEquals("uma frase só", "Contém glúten. Tem alergia? Fale com a casa antes de pedir.", v.avisos)
    }

    @Test fun gruposComNumeroSeguido() {
        val c = Conversa(pizza().opcao("sab.calabresa") { it.copy(grupo = "Tradicionais", ordem = 0) }.opcao("sab.portuguesa") { it.copy(grupo = "Tradicionais", ordem = 1) }
            .opcao("sab.frangoc") { it.copy(grupo = "Especiais", ordem = 2) }.opcao("sab.dacasa") { it.copy(grupo = "Especiais", ordem = 3) }).comeca().dizTudo("1", "2")
        assertTrue(c.texto, c.texto.contains("_Tradicionais_\n1 Calabresa, R$ 48,00\n2 Portuguesa, R$ 56,00\n_Especiais_\n3 Frango com catupiry, R$ 54,00\n4 Da casa"))
    }

    @Test fun aPerguntaSaiDoLimite() {
        fun q(min: Int, max: Int) = quantos("sabores", Limite(min, max), exato = true)
        assertEquals(listOf("1 sabor", "1 ou 2 sabores", "até 3 sabores", "2 sabores", "de 2 a 4 sabores"), listOf(q(1, 1), q(1, 2), q(0, 3), q(2, 2), q(2, 4)))
    }

    @Test fun singularEPlural() {
        for ((um, dois) in listOf("mistura" to "misturas", "sabor" to "sabores", "acompanhamento" to "acompanhamentos", "adicional" to "adicionais", "ponto da carne" to "pontos da carne", "doce" to "doces", "porção" to "porções")) {
            assertEquals(um, noNumero(um, 1)); assertEquals(dois, noNumero(um, 2)); assertEquals(um, noNumero(dois.takeIf { ' ' !in it } ?: um, 1)); assertEquals(dois, noNumero(dois, 2))
        }
    }

    @Test fun dinheiroEHora() {
        assertEquals(listOf("R$ 0,05", "R$ 51,00", "R$ 1.234,56", "R$ 1.000.000,00"), listOf(5L, 5_100L, 123_456L, Cents.MAX).map(::reais))
        assertEquals("18h", hora(hora("2026-12-25T18:00:00"), SP)); assertEquals("18h05", hora(hora("2026-12-25T18:05:00"), SP))
    }

    @Test fun oExemploSempreSeriaAceito() {
        for (total in 2..12) for (min in 0..4) for (max in maxOf(min, 2)..5) {
            if (total < max) continue
            val frase = exemplo("x", (1..total).toList(), max, min).single()
            val lida = lerEscolhas(listOf(frase.substringAfter("Exemplo: ")), total, Limite(min, max))
            assertTrue("$total $min $max $frase", lida is Resposta.Numeros)
        }
    }

    @Test fun cadaMotivoTemFraseENenhumaCulpaOCliente() {
        val frases = MotivoRuim.entries.map { Avisos.motivo(it, Limite(2, 3), "Da casa") }
        assertEquals(frases.size, frases.distinct().size)
        frases.forEach { f -> assertTrue(f, listOf("errou", "errado", "inválid", "incorret").none { it in f.lowercase() }) }
    }

    @Test fun nomeDaCasaNaoQuebraONegrito() {
        val c = Conversa(marmita().item("marmita") { it.copy(nome = "*Marmita* _do_ ~dia~") }).comeca().escolhe("Marmita do dia")
        assertEquals("Marmita do dia: qual tamanho?", c.fala.titulo)
    }

    /** O pior caso que a tela deixa cadastrar precisa caber numa mensagem. */
    @Test fun tudoCabeNumaMensagem() {
        fun nome(i: Int, n: Int) = "Nome bem comprido numero $i ".padEnd(n, 'x')
        val sabores = pizza().let { p ->
            p.copy(
                opcoes = p.opcoes.filter { it.etapaId != "sab" } + (1..MAX_SABORES).map { OpcaoDaEtapa("s$it", "sab", "s$it", precoPorTamanho = mapOf("tam.broto" to 99_999L, "tam.grande" to 99_999L), naoMistura = it % 2 == 0, grupo = if (it < 20) nome(1, 60) else nome(2, 60)) },
                lista = p.lista + (1..MAX_SABORES).map { OpcaoDaCasa("s$it", nome(it, 60)) },
            )
        }
        assertEquals(emptyList<Problema>(), conferir(sabores))
        val varios = CardapioDaCasa(listOf(Cardapio("c", nome(0, 60))), listOf(Categoria("cat", "c", nome(0, 60), variosDeUmaVez = true)), (1..MAX_VARIOS).map { Item("i$it", "cat", nome(it, 80), precoCents = 99_999, contem = Contem.entries.toSet(), alcool = true) })
        assertEquals(emptyList<Problema>(), conferir(varios))
        assertEquals(setOf(Defeito.VARIOS_DEMAIS), conferir(varios.copy(itens = varios.itens + varios.itens[0].copy(id = "mais", nome = "Mais um"))).map { it.defeito }.toSet())
        val s = Conversa(sabores).comeca().dizTudo("1", "2")
        val v = Conversa(varios).comeca()
        val textos = mutableListOf(s.texto, s.diz("oi").texto, v.texto)
        val todos = (1..MAX_VARIOS).joinToString(" ")
        textos += v.diz(todos).texto; textos += v.diz("1").texto; textos += v.diz(todos).texto; textos += v.escolhe("Mudar").texto
        textos.forEach { assertTrue("${it.length} letras: ${it.take(80)}", it.length <= 4_096) }
    }
}
