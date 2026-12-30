package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Letra por letra, contra as telas aprovadas em `docs/design/2026-12-restaurante`. */
class FalasTest {
    private val MONTANDO_COM_FRANGO = "🍱 *Montando: Marmita M*\n✓ Frango grelhado\n\n"

    /** Lido nas conversas de cada tipo de casa: "1 300 ml", "1 1 bola" e "1 25 unidades" pareciam outro número. */
    @Test fun opcaoQueComecaComNumeroNaoSeMisturaComODaLista() {
        assertEquals("*Açaí: qual tamanho?*\n\n*1)*  300 ml\n*2)*  500 ml\n\n*0)*  Menu principal", texto(Fala(titulo = "Açaí: qual tamanho?", opcoes = listOf(OpcaoDaFala("300 ml"), OpcaoDaFala("500 ml")))))
        assertEquals("*1*  P\n*2*  M\n\n*0*  Menu principal", texto(Fala(opcoes = listOf(OpcaoDaFala("P"), OpcaoDaFala("M")))))
        assertEquals("responder do mesmo jeito vale", 1, numeroSozinho("1)"))
    }

    @Test fun conversaDaMarmita() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita")
        assertEquals("🍱 *Marmita: qual tamanho?*\n\n*1*  P, 1 mistura · R$ 18,00\n*2*  M, 1 mistura · R$ 22,00\n*3*  G, até 2 misturas · R$ 27,00\n\n*4*  Voltar\n*0*  Menu principal", c.texto)
        assertEquals("🍱 *Marmita M: escolha 1 mistura*\n\n*1*  Bife acebolado\n*2*  Frango grelhado\n\n*3*  Voltar\n*0*  Menu principal", c.diz("2").texto)
        assertEquals(
            "*Escolha até 3 acompanhamentos*\n\n*1*  Arroz\n*2*  Feijão\n*3*  Macarrão\n*4*  Salada\n*5*  Nenhum\n\nMande um número por vez.\n\n*6*  Voltar\n*0*  Menu principal",
            c.diz("2").texto.also { assertTrue(it, it.startsWith(MONTANDO_COM_FRANGO)) }.removePrefix(MONTANDO_COM_FRANGO),
        )
        assertEquals(
            "🛒 *Seu pedido até agora*\n\n*1x Marmita M* · R$ 22,00\n_Frango grelhado. Arroz, feijão, salada._\n\n*Subtotal: R$ 22,00*\n\n*1*  ✅ Finalizar pedido\n*2*  ➕ Pedir mais\n*3*  🔢 Mudar quantidade\n*4*  🗑️ Tirar um item\n*5*  🔁 Repetir com mudança\n\n*0*  Menu principal",
            c.diz("1 2 4").texto,
        )
    }

    @Test fun conversaDaPizza() {
        val c = Conversa(pizza()).comeca().escolhe("Pizza")
        assertEquals("🍕 *Pizza: qual tamanho?*\n\n*1*  Broto, 1 sabor\n*2*  Grande, até 2 sabores\n\n*3*  Voltar\n*0*  Menu principal", c.texto)
        assertEquals(
            "🍕 *Pizza grande: escolha 1 ou 2 sabores*\n\n*1*  Calabresa · R$ 48,00\n*2*  Da casa · R$ 70,00 (só sozinho)\n*3*  Frango com catupiry · R$ 54,00\n*4*  Portuguesa · R$ 56,00\n\nDois sabores: o preço é a média dos dois.\nMande um número por vez.\n\n*5*  Voltar\n*0*  Menu principal",
            c.diz("2").texto,
        )
        assertEquals("🍕 *Montando: Pizza grande*\n✓ Calabresa\n✓ Frango com catupiry\n\n*Quer borda?*\n\n*1*  Cheddar · + R$ 8,00\n*2*  Sem borda\n\n*3*  Voltar\n*0*  Menu principal", c.diz("1 3").texto)
    }

    /** O produto que já vem pronto: uma pergunta só, e quem quer do jeito que vem responde 1. */
    @Test fun sanduiche() {
        val c = Conversa(hamburguer()).comeca().escolhe("X-salada")
        assertEquals(
            "🍔 *X-salada · R$ 25,00. Como você quer?*\n\n*1*  Quero assim mesmo\n*2*  Colocar adicionais\n_Bacon, Bacon em dobro, Ovo_\n*3*  Colocar bebida do combo\n_Chope, Suco_\n*4*  Tirar ingrediente\n_Tomate, Cebola_\n\n*5*  Voltar\n*0*  Menu principal",
            c.texto,
        )
        assertEquals(
            "🍔 *X-salada: quer adicionais? Até 3*\n\n*1*  Bacon · + R$ 5,00\n*2*  Bacon em dobro · + R$ 9,00\n*3*  Ovo · + R$ 3,00\n*4*  Nenhum\n\nMande um número por vez.\n\n*5*  Voltar\n*0*  Menu principal",
            c.diz("2").texto,
        )
        assertEquals(
            "🍔 *Montando: X-salada*\n✓ Bacon\n\n*Pode escolher mais 2 adicionais*\n\n*1*  Bacon · + R$ 5,00 ✓\n*2*  Bacon em dobro · + R$ 9,00\n*3*  Ovo · + R$ 3,00\n*4*  Pronto, pode seguir\n*5*  Escolher de novo\n\nMande um número por vez.\n\n*6*  Voltar\n*0*  Menu principal",
            c.diz("1").texto,
        )
        c.diz("3").diz("4")
        assertTrue(c.texto, c.texto.startsWith("🍔 *Montando: X-salada*\n✓ Bacon\n✓ Ovo\n\n*Ficou R$ 33,00. Quer mudar mais alguma coisa?*\n\n*1*  Pronto, pode seguir\n*2*  Mudar adicionais\n"))
        c.diz("3").escolhe("Suco").diz("4")
        assertTrue(c.texto, c.texto.contains("*O que quer tirar?*\n\n*1*  Tomate\n*2*  Cebola\n*3*  Não tirar nada\n\nMande um número por vez.\n\n*4*  Voltar\n"))
        assertTrue(c.diz("1").texto, c.texto.startsWith("🍔 *X-salada*\nSEM tomate\n\n*Quer tirar mais algum?*\n\n*1*  Tomate ✓\n*2*  Cebola\n*3*  Pronto, pode seguir\n*4*  Escolher de novo\n\nMande um número por vez.\n\n*5*  Voltar\n"))
        assertTrue(c.diz("2").texto, c.texto.startsWith("🍔 *Montando: X-salada*\n✓ Bacon\n✓ Ovo\n✓ Suco\nSEM tomate\nSEM cebola\n\n*Ficou R$ 40,00."))
        assertTrue(c.diz("1").texto, c.texto.startsWith("🛒 *Seu pedido até agora*\n\n*1x X-salada* · R$ 40,00\n_Com bacon e ovo a mais. Bebida do combo: suco. SEM tomate, SEM cebola._\n\n*Subtotal: R$ 40,00*\n"))
    }

    @Test fun oQueACozinhaPrepara() {
        val p = Conversa(pizza()).comeca().dizTudo("1", "2", "1 3").diz("1")
        val l = p.carrinho.single().let { it.copy(escolhas = it.escolhas.copy(semIngredientes = it.retrato.retiraveis.filter { r -> r.nome == "Cebola" }.map { r -> r.chave }.toSet())) }
        assertEquals(listOf("1/2 Calabresa", "SEM cebola", "1/2 Frango com catupiry", "Borda: cheddar"), preparoDaLinha(l).map { it.texto })
        assertEquals("só a troca vai em destaque", listOf("SEM cebola"), preparoDaLinha(l).filter { it.troca }.map { it.texto })
        val inteira = Conversa(pizza().item("pizza") { it.copy(retiraveis = listOf(Ingrediente("oregano", "Orégano"))) }).comeca().dizTudo("1", "2", "1 3").diz("1").carrinho.single()
        val semOregano = inteira.copy(escolhas = inteira.escolhas.copy(semIngredientes = inteira.retrato.retiraveis.filter { r -> r.nome == "Orégano" }.map { r -> r.chave }.toSet()))
        assertEquals("troca da pizza inteira não parece ser da última metade", "SEM orégano em tudo", preparoDaLinha(semOregano).last().texto)
        val borda = pizza().copy(lista = pizza().lista.map { if (it.id == "cheddar") it.copy(nome = "Borda de cheddar") else it })
        assertEquals("Borda de cheddar", preparoDaLinha(Conversa(borda).comeca().dizTudo("1", "2", "1 3").diz("1").carrinho.single()).last().texto)
        val marmita = Conversa(marmita()).comeca().escolhe("Marmita").dizTudo("2", "2").diz("1 2 4").carrinho.single()
        assertEquals("o tamanho já está no nome", listOf("Frango grelhado", "Arroz, feijão, salada"), preparoDaLinha(marmita).map { it.texto })
    }

    /** A etiqueta do cartão sai sozinha: tem de dizer de onde sai o ingrediente, pelo dono dele, e não pelo nome da opção. */
    @Test fun aTrocaSozinhaDizDeOndeSai() {
        fun linha(sem: Set<String>, vararg detalhes: DetalheDaEtapa) = LinhaDoCarrinho(
            itemId = "i", cardapioId = "c", escolhas = Escolhas(semIngredientes = sem), quantidade = 2, unidadeCents = 2_000L,
            retrato = Retrato(
                nome = "Combo", detalhes = detalhes.toList(), alcool = false, temEtapas = true,
                retiraveis = listOf(Retiravel("item/ceb", "Cebola", null)) + detalhes.flatMap { d -> d.opcoes.map { Retiravel("${it.id}/ceb", "Cebola", it.nome) } },
            ),
        )
        fun etapa(id: String, jeito: Jeito, vararg opcoes: Pair<String, String>) = DetalheDaEtapa(id, id, jeito, opcoes.map { OpcaoEscolhida(it.first, it.second) })

        val fritas = etapa("acompanhamento", Jeito.LISTA, "fr" to "1/2 porção de fritas")
        assertEquals("a cebola é do lanche, não da batata", listOf("SEM cebola"), trocasDaLinha(linha(setOf("item/ceb"), fritas)))

        val um = etapa("lanche 1", Jeito.LISTA, "xb" to "X-burger")
        val dois = etapa("lanche 2", Jeito.LISTA, "xs" to "X-salada")
        assertEquals(listOf("SEM cebola em X-burger"), trocasDaLinha(linha(setOf("xb/ceb"), um, dois)))
        assertEquals(listOf("SEM cebola em X-salada"), trocasDaLinha(linha(setOf("xs/ceb"), um, dois)))
        assertEquals(listOf("SEM cebola em X-burger", "SEM cebola em X-salada"), trocasDaLinha(linha(setOf("xb/ceb", "xs/ceb"), um, dois)))
        assertEquals("uma opção só não precisa dizer qual", listOf("SEM cebola"), trocasDaLinha(linha(setOf("xb/ceb"), um)))

        val outroIgual = etapa("Lanche 2", Jeito.LISTA, "xb2" to "X-burger")
        assertEquals(listOf("SEM cebola em X-burger (lanche 1)"), trocasDaLinha(linha(setOf("xb/ceb"), um, outroIgual)))
        assertEquals(listOf("SEM cebola em X-burger (lanche 2)"), trocasDaLinha(linha(setOf("xb2/ceb"), um, outroIgual)))
        assertEquals(listOf("SEM cebola em X-burger (lanche 1)", "SEM cebola em X-burger (lanche 2)"), trocasDaLinha(linha(setOf("xb/ceb", "xb2/ceb"), um, outroIgual)))
        val mesmaPergunta = etapa("lanche 1", Jeito.LISTA, "xb2" to "X-burger")
        assertEquals("pergunta de nome igual: vale a ordem", listOf("SEM cebola em X-burger (lanche 1) (2º)"), trocasDaLinha(linha(setOf("xb2/ceb"), um, mesmaPergunta)))
        val vinagrete = etapa("Vinagrete?", Jeito.LISTA, "vs" to "Sim")
        val farofa = etapa("Farofa?", Jeito.LISTA, "fs" to "Sim")
        assertEquals(listOf("SEM cebola em vinagrete: sim"), trocasDaLinha(linha(setOf("vs/ceb"), um, vinagrete, farofa)))
        assertEquals(listOf("SEM cebola em farofa: sim"), trocasDaLinha(linha(setOf("fs/ceb"), um, vinagrete, farofa)))
        val misturas = etapa("misturas", Jeito.LISTA, "fg" to "Frango grelhado", "ov" to "Ovo frito", "li" to "Linguiça")
        assertEquals(listOf("SEM cebola em frango grelhado"), trocasDaLinha(linha(setOf("fg/ceb"), misturas)))

        val sabores = etapa("sabores", Jeito.METADES, "ca" to "Calabresa", "fc" to "Frango")
        val borda = etapa("borda", Jeito.COM_NOME, "ch" to "Cheddar")
        assertEquals(listOf("1/2 Frango SEM cebola"), trocasDaLinha(linha(setOf("fc/ceb"), sabores, borda)))
        assertEquals(listOf("SEM cebola em tudo"), trocasDaLinha(linha(setOf("item/ceb"), sabores, borda)))
        assertEquals(emptyList<String>(), trocasDaLinha(linha(emptySet(), sabores, borda)))

        val tamanho = etapa("tamanho", Jeito.TAMANHO, "g" to "Grande")
        assertEquals("nada que o cliente tirou some da etiqueta", listOf("SEM cebola"), trocasDaLinha(linha(setOf("g/ceb"), tamanho, um)))
    }

    @Test fun conversaDasEsfirras() {
        val c = Conversa(esfirras()).comeca()
        assertEquals("🥟 *Esfirras: qual vai ser?*\n\n*1*  Carne · R$ 7,00\n*2*  Frango · R$ 7,00\n*3*  Queijo · R$ 7,50\n\nMande um número por vez. Depois dá para pedir mais.\n\n*0*  Menu principal", c.texto)
        assertEquals("🥟 *Quantas de cada, nesta ordem?*\n\nCarne, Queijo\n\nExemplo: 3 2. Ou mande *voltar*.\n\n*0*  Menu principal", c.diz("1 3").texto)
        assertTrue(c.diz("3 2").texto.startsWith("🛒 *Seu pedido até agora*\n\n*3x Carne* · R$ 21,00\n*2x Queijo* · R$ 15,00\n\n*Subtotal: R$ 36,00*\n\n*1*  ✅ Finalizar pedido"))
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
        assertTrue(c.texto, c.texto.contains("_Tradicionais_\n*1*  Calabresa · R$ 48,00\n*2*  Portuguesa · R$ 56,00\n\n_Especiais_\n*3*  Frango com catupiry · R$ 54,00\n*4*  Da casa"))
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
        textos.forEach { assertTrue("${it.length} letras: ${it.take(80)}", it.length <= MAX_MENSAGEM) }
    }

    @Test fun avisoValeMaisQueDescricao() {
        val opcoes = (1..10).map { OpcaoDaFala("Prato $it, R$ 10,00\n" + "d".repeat(300), temDescricao = true) }
        val avisos = (1..4).map { "Aviso $it: " + "a".repeat(400) }
        val saida = texto(Fala(avisos = avisos, opcoes = opcoes))
        assertTrue("${saida.length}", saida.length <= MAX_MENSAGEM)
        for (aviso in avisos) assertTrue(aviso.take(8), aviso in saida)
        assertFalse(saida, "ddd" in saida)
    }
}
