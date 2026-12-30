package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pedido grande e navegação do carrinho sem perder detalhe, total nem volta. */
class PedidoGrandeTest {

    // ---- A: texto(fala) com muitos avisos nunca corta o total nem as opções, e o pior caso cadastrável cabe sem avisos

    @Test fun resumoComTrintaLinhasEDozeAvisosCabeSemPerderTotalNemOpcoes() {
        val cardapio = marmita().item("marmita") { it.copy(nome = "Marmita executiva especial completa da casa tamanho") }
        val c = marmitaPronta(cardapio)
        val base = c.p.montagem.carrinho.single()
        c.p = c.p.copy(montagem = c.p.montagem.copy(carrinho = List(MAX_LINHAS) { base.copy(quantidade = it + 1) }))
        c.faz("Finalizar", "Entregar", "Centro").diz("Rua 120 " + "a".repeat(192)).faz("Está certo", "Pix", "Escrever").diz("Obs " + "b".repeat(MAX_RECADO - 4))
        assertEquals(Parte.RESUMO, c.parte)

        val avisos = (1..12).map { i -> "Marmita executiva especial $i mudou de R$ 22,00 para R$ ${22 + i},00 agora." }
        val falaComAvisos = c.falar.fala.copy(avisos = avisos)
        val saida = texto(falaComAvisos)

        assertTrue("${saida.length} letras", saida.length <= MAX_MENSAGEM)
        assertTrue(saida, "*Total" in saida)
        assertTrue(saida, "*0*  Menu principal" in saida)
        val mostrados = avisos.count { it in saida }
        assertTrue("deve mostrar os primeiros e deixar alguns de fora: $mostrados", mostrados in 1..11)
        assertEquals(avisos.take(mostrados), avisos.filter { it in saida })
        val faltaram = avisos.size - mostrados
        val esperado = if (faltaram == 1) "E mais 1 aviso." else "E mais $faltaram avisos."
        assertTrue("deve dizer quantos avisos ficaram de fora ($esperado): $saida", esperado in saida)

        // Exatamente 1 mudança de fora usa singular.
        val umDeFora = texto(Fala(avisos = listOf("A".repeat(45), "B".repeat(45)), corpo = listOf("x".repeat(MAX_MENSAGEM - 96))))
        assertTrue("${umDeFora.length}", umDeFora.length <= MAX_MENSAGEM)
        assertTrue(umDeFora, "A".repeat(45) in umDeFora)
        assertFalse(umDeFora, "B".repeat(45) in umDeFora)
        assertTrue(umDeFora, "E mais 1 aviso." in umDeFora)
        assertTrue(umDeFora, "*0*  Menu principal" in umDeFora)
    }

    @Test fun piorCasoCadastravelDoResumoSemAvisosCabeNaMensagem() {
        val nomeItem = "Marmita executiva ".padEnd(80, 'x')
        val nomeTam = "Tamanho gigante ".padEnd(60, 'y')
        val cardapio = marmita()
            .item("marmita") { it.copy(nome = nomeItem) }
            .daCasa("m") { it.copy(nome = nomeTam) }
        assertEquals(emptyList<Problema>(), conferir(cardapio))

        val linha = montarLinha(
            cardapio.vende("marmita"),
            "c",
            Escolhas(mapOf("tam" to listOf("tam.m"), "mis" to listOf("mis.frango"), "aco" to listOf("aco.arroz", "aco.feijao", "aco.salada"))),
            quantidade = QUANTIDADE_MAXIMA,
        )!!
        val c = Fechando(cardapio).casa { l ->
            l.copy(bairros = listOf(Bairro("centro", "Bairro bem comprido ".padEnd(60, 'b'), 500L)))
        }
        c.p = c.p.copy(montagem = Montagem(tela = Tela.CARRINHO, carrinho = List(MAX_LINHAS) { linha }))
        c.comeca().faz("Finalizar", "Entregar", "Bairro").diz("Rua 120 " + "r".repeat(192)).faz("Está certo", "Dinheiro, com", "${(subtotal(c.p.montagem.carrinho)!! + 500L) / 100 + 150}", "Escrever").diz("Obs " + "o".repeat(MAX_RECADO - 4))

        assertEquals(Parte.RESUMO, c.parte)
        assertTrue("${c.texto.length} letras", c.texto.length <= MAX_MENSAGEM)
        assertTrue(c.texto, "*Total" in c.texto)
        assertTrue(c.texto, "*0*  Menu principal" in c.texto)
        assertEquals(MAX_LINHAS, c.texto.lines().count { it.startsWith("*${QUANTIDADE_MAXIMA}x ") })
    }

    // ---- B: linhasDoResumo com SEM primeiro ao cortar e busca sem degrau brusco; pedido pequeno idêntico a hoje

    @Test fun resumoComQuinzeItensLongosMantemSemCebolaEPedidoPequenoFicaIdentico() {
        val opcoesLongas = (1..5).map { i -> "Escolha muito comprida numero $i com bastante texto".padEnd(55, 'a') }
        val cardapio = CardapioDaCasa(
            listOf(Cardapio("c", "Pratos")),
            listOf(Categoria("cat", "c", "Pratos")),
            listOf(Item("prato", "cat", "Prato feito", precoCents = 3_000, retiraveis = listOf(CEBOLA))),
            listOf(Etapa("esc", "prato", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(5, 5))),
            (1..5).map { i -> OpcaoDaEtapa("esc.o$i", "esc", "o$i", 0L, ordem = i) },
            (1..5).map { i -> OpcaoDaCasa("o$i", opcoesLongas[i - 1]) },
        )
        assertEquals(emptyList<Problema>(), conferir(cardapio))

        val linha = montarLinha(
            cardapio.vende("prato"),
            "c",
            Escolhas(mapOf("esc" to (1..5).map { "esc.o$it" }), semIngredientes = setOf("item/cebola")),
        )!!
        val quinze = resumoSimples(List(15) { linha })

        assertEquals(15, quinze.size)
        assertTrue("${quinze.sumOf { it.length + 1 }}", quinze.sumOf { it.length + 1 } <= 3_000)
        assertEquals("SEM cebola deve aparecer nas 15 linhas", 15, quinze.count { "SEM cebola" in it })
        // Com 15 linhas, o maior detalhe que cabe em 3.000 letras passa de 160 (sem degrau brusco).
        assertTrue("detalhe deve aproveitar o espaço disponível: ${quinze.first().length}", quinze.first().substringAfter(": ").length > 160)

        // Também quando o SEM cebola vem de uma opção no fim das escolhas (como no bife acebolado).
        val comOpcaoCebola = cardapio.item("prato") { it.copy(retiraveis = emptyList()) }
            .daCasa("o5") { it.copy(retiraveis = listOf(CEBOLA)) }
        val linhaOpcao = montarLinha(
            comOpcaoCebola.vende("prato"),
            "c",
            Escolhas(mapOf("esc" to (1..5).map { "esc.o$it" }), semIngredientes = setOf("esc.o5/cebola")),
        )!!
        val quinzeOpcao = resumoSimples(List(15) { linhaOpcao })
        assertEquals("SEM cebola da opção também não some", 15, quinzeOpcao.count { "SEM cebola" in it })

        // Pedido pequeno, que não precisa cortar, sai idêntico a hoje (SEM na posição original).
        val xis = Conversa(hamburguer()).comeca().escolhe("X-salada")
            .escolhe("Colocar adicionais").diz("1").pronto()
            .escolhe("Tirar ingrediente").escolhe("Cebola")
            .diz("1").carrinho
        assertEquals(listOf("1x X-salada: com bacon a mais, SEM cebola"), resumoSimples(xis))

        val marmitaBife = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M,").escolhe("Bife").escolhe("Arroz")
            .escolhe("Tirar ingrediente").diz("1").carrinho
        assertEquals(listOf("1x Marmita M: bife acebolado SEM cebola, arroz"), resumoSimples(marmitaBife))
    }

    @Test fun detalheCurtoCortadoMostraOSemPrimeiro() {
        val nomes = (1..5).map { i -> "Adicional muito comprido numero $i".padEnd(50, 'a') }
        val cardapio = CardapioDaCasa(
            listOf(Cardapio("c", "Pratos")),
            listOf(Categoria("cat", "c", "Pratos")),
            listOf(Item("prato", "cat", "Prato feito", precoCents = 3_000, retiraveis = listOf(CEBOLA))),
            listOf(Etapa("esc", "prato", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(1, 5))),
            (1..5).map { i -> OpcaoDaEtapa("esc.o$i", "esc", "o$i", 0L, ordem = i) },
            (1..5).map { i -> OpcaoDaCasa("o$i", nomes[i - 1]) },
        )
        fun linha(quantas: Int) = montarLinha(
            cardapio.vende("prato"), "c", Escolhas(mapOf("esc" to (1..quantas).map { "esc.o$it" }), semIngredientes = setOf("item/cebola")),
        )!!
        val curto = detalheCurto(linha(5))!!
        assertTrue(curto, curto.startsWith("SEM cebola."))
        assertTrue("${curto.length}", curto.length <= 160)
        // Cabendo inteiro, fica como sempre foi: a escolha antes, o SEM depois.
        assertEquals(detalheDaLinha(linha(1)), detalheCurto(linha(1)))
        assertTrue(detalheCurto(linha(1))!!.endsWith("SEM cebola."))
    }

    // ---- C: carrinho com mais de 8 linhas sem destaque mostra detalhe curto por linha

    @Test fun carrinhoComDozeMarmitasMostraAMisturaDeCadaLinha() {
        val misturas = listOf(
            "alcatra" to "Alcatra", "bife" to "Bife acebolado", "panela" to "Carne de panela", "costela" to "Costela",
            "cupim" to "Cupim", "file" to "Filé de frango", "frango" to "Frango grelhado", "linguica" to "Linguiça",
            "lombo" to "Lombo assado", "peixe" to "Peixe empanado", "picanha" to "Picanha", "strogonoff" to "Strogonoff",
        )
        val base = marmita()
        val cardapio = base.copy(
            opcoes = base.opcoes.filter { it.etapaId != "mis" } + misturas.mapIndexed { i, (id, _) -> OpcaoDaEtapa("mis.$id", "mis", id, 0L, ordem = i) },
            lista = base.lista.filter { it.id !in setOf("frango", "bife") } + misturas.map { (id, nome) -> OpcaoDaCasa(id, nome, retiraveis = if (id == "bife") listOf(CEBOLA) else emptyList()) },
        )
        val item = cardapio.vende("marmita")
        val linhas = misturas.map { (id, _) ->
            val sem = if (id == "bife") setOf("mis.bife/cebola") else emptySet()
            montarLinha(item, "c", Escolhas(mapOf("tam" to listOf("tam.m"), "mis" to listOf("mis.$id"), "aco" to listOf("aco.arroz")), sem))!!
        }

        val c = Conversa(cardapio).apply { m = Montagem(carrinho = linhas) }.comeca()
        assertEquals(Tela.CARRINHO, c.m.tela)
        assertTrue(c.m.destaque.isEmpty())
        assertTrue("${c.texto.length}", c.texto.length <= MAX_MENSAGEM)

        val corpo = c.fala.corpo.take(12)
        assertEquals(12, corpo.size)
        misturas.forEachIndexed { i, (_, nome) ->
            assertTrue("linha $i deveria dizer $nome: ${corpo[i]}", minuscula(nome) in corpo[i])
        }
        assertTrue("SEM cebola deve vir antes da mistura: ${corpo[1]}", corpo[1].indexOf("SEM cebola") in 0 until corpo[1].indexOf("bife acebolado"))
    }

    // ---- D: "Repetir com mudança" copia a linha em destaque (se única com etapas) e QUAL_ETAPA diz o item

    @Test fun repetirComMudancaCopiaALinhaEmDestaqueESemDestaqueCopiaAUltima() {
        val c = Conversa(marmita()).comeca()
            .escolhe("Marmita").escolhe("M,").escolhe("Bife").escolhe("Arroz")
            .escolhe("Pedir mais").escolhe("Marmita").escolhe("G,").escolhe("Frango").escolhe("Salada")
        assertEquals(2, c.carrinho.size)

        // Tirar cebola da M destaca só a linha 0 (Marmita M).
        c.escolhe("Tirar ingrediente").diz("1")
        assertEquals(Tela.CARRINHO, c.m.tela)
        assertEquals(listOf(0), c.m.destaque)

        // Repetir com mudança deve abrir QUAL_ETAPA dizendo "Marmita M" e copiar a M.
        c.escolhe("Repetir com mudança")
        assertEquals(Tela.QUAL_ETAPA, c.m.tela)
        assertEquals("Mais um: Marmita M (o primeiro continua). O que quer mudar?", c.fala.titulo)

        // Voltar da 1ª etapa de volta para QUAL_ETAPA preserva o item que estava sendo repetido.
        c.escolhe("Mistura").diz("voltar")
        assertEquals(Tela.QUAL_ETAPA, c.m.tela)
        assertEquals("Mais um: Marmita M (o primeiro continua). O que quer mudar?", c.fala.titulo)

        c.escolhe("Mistura").escolhe("Frango")
        assertEquals(Tela.CARRINHO, c.m.tela)
        assertEquals(3, c.carrinho.size)
        val copiada = c.carrinho[2]
        assertEquals("Marmita M", copiada.retrato.nome)
        assertEquals(2_200L, copiada.unidadeCents)
        assertEquals(listOf("tam.m"), copiada.escolhas.porEtapa["tam"])
        assertEquals(listOf("mis.frango"), copiada.escolhas.porEtapa["mis"])
        assertEquals(listOf("aco.arroz"), copiada.escolhas.porEtapa["aco"])

        // Sem destaque, continua copiando a última linha (Marmita G).
        val semDestaque = Conversa(marmita()).comeca()
            .escolhe("Marmita").escolhe("M,").escolhe("Bife").escolhe("Arroz")
            .escolhe("Pedir mais").escolhe("Marmita").escolhe("G,").escolhe("Frango").escolhe("Salada")
            .escolhe("Pedir mais").escolhe("Ver carrinho")
        assertTrue(semDestaque.m.destaque.isEmpty())
        semDestaque.escolhe("Repetir com mudança")
        assertEquals("Mais um: Marmita G (o primeiro continua). O que quer mudar?", semDestaque.fala.titulo)
        semDestaque.escolhe("Acompanhamentos").escolhe("Arroz")
        assertEquals("Marmita G", semDestaque.carrinho[2].retrato.nome)
        assertEquals(2_700L, semDestaque.carrinho[2].unidadeCents)

        // Quando a última não tem etapas (Água), a opção só aparece se o destaque apontar para a marmita.
        val comBebida = Conversa(marmita().comBebidas()).comeca()
            .escolhe("Marmita").escolhe("M,").escolhe("Bife").escolhe("Arroz")
            .escolhe("Pedir mais").escolhe("Bebidas").escolhe("Água").diz("1")
        assertFalse("última é Água (sem etapas)", "Repetir com mudança" in comBebida.opcoes)
        comBebida.escolhe("Tirar ingrediente").diz("1")
        assertEquals(listOf(0), comBebida.m.destaque)
        assertTrue("destaque é a Marmita M (com etapas)", "Repetir com mudança" in comBebida.opcoes)
        comBebida.escolhe("Repetir com mudança")
        assertEquals("Mais um: Marmita M (o primeiro continua). O que quer mudar?", comBebida.fala.titulo)

        // Estado gravado antes desta versão em QUAL_ETAPA (com linha = null) continua abrindo e escolhendo a última.
        val legado = Conversa(marmita()).apply {
            m = semDestaque.m.copy(tela = Tela.QUAL_ETAPA, linha = null, destaque = emptyList(), carrinho = semDestaque.carrinho.take(2))
        }.deNovo()
        assertEquals("Mais um: Marmita G (o primeiro continua). O que quer mudar?", legado.fala.titulo)
    }

    // ---- E: Listas.quantas com 2+ itens avisa quando algum nome já conta peças (CONTAGEM)

    @Test fun quantasComVariosItensAvisaQuandoAlgumLevaPorcaoInteira() {
        val japones = CardapioDaCasa(
            listOf(Cardapio("c", "Japonês")),
            listOf(Categoria("cat", "c", "Porções", variosDeUmaVez = true)),
            listOf(
                Item("sushi", "cat", "Sushi, 4 unidades", precoCents = 1_800, ordem = 0),
                Item("temaki", "cat", "Temaki de salmão", precoCents = 2_400, ordem = 1),
                Item("refri", "cat", "Refrigerante 350 ml", precoCents = 600, ordem = 2),
            ),
        )
        val comPorcao = Conversa(japones).comeca().diz("1 2")
        assertEquals(Tela.QUANTAS, comPorcao.m.tela)
        assertTrue(comPorcao.texto, "Cada vez é a porção inteira." in comPorcao.fala.extra)
        assertTrue(comPorcao.texto, comPorcao.fala.extra.any { it.startsWith("Exemplo:") })

        val semPorcao = Conversa(japones).comeca().diz("2 3")
        assertEquals(Tela.QUANTAS, semPorcao.m.tela)
        assertFalse(semPorcao.texto, "Cada vez é a porção inteira." in semPorcao.fala.extra)
    }

    // ---- F: Listas.varios com carrinho mostra "Ver carrinho" e depois "Voltar" (só quando há para onde voltar)

    @Test fun variosComCarrinhoMostraVerCarrinhoEDepoisVoltarEEntendeVoltarEscrito() {
        fun nasBebidas() = Conversa(marmita().comBebidas()).comeca()
            .escolhe("Marmita").escolhe("M,").escolhe("Frango").escolhe("Arroz")
            .escolhe("Pedir mais").escolhe("Bebidas")

        val c = nasBebidas()
        assertEquals(Tela.VARIOS, c.m.tela)
        assertEquals(
            listOf("Água, R$ 4,00", "Cerveja 600 ml, R$ 16,00", "Refrigerante lata, R$ 6,00", "Ver carrinho", "Voltar"),
            c.opcoes,
        )

        // entende aceita "Ver carrinho", número de Voltar e "voltar" escrito, mas não fora da lista.
        val pedido = Pedido(montagem = c.m)
        assertTrue(entende(pedido, "4"))
        assertTrue(entende(pedido, "5"))
        assertTrue(entende(pedido, "voltar"))
        assertFalse(entende(pedido, "6"))

        // "Ver carrinho" e "Voltar" vão sozinhos; escolher vários itens continua funcionando.
        assertEquals(MotivoRuim.NENHUM_COM_OUTROS, nasBebidas().diz("1 4").motivo)
        assertEquals(MotivoRuim.FORA_DA_LISTA, nasBebidas().diz("1 5").motivo)
        assertEquals(Tela.QUANTAS, nasBebidas().diz("1 3").m.tela)

        // Número de Ver carrinho abre o carrinho; número de Voltar e "voltar" escrito voltam para a lista anterior.
        val foiCarrinho = nasBebidas().diz("4")
        assertEquals(Tela.CARRINHO, foiCarrinho.m.tela)
        assertEquals(1, foiCarrinho.carrinho.size)

        val voltouNumero = nasBebidas().diz("5")
        assertEquals(Tela.ITENS, voltouNumero.m.tela)
        assertEquals(1, voltouNumero.carrinho.size)

        val voltouEscrito = nasBebidas().diz("voltar")
        assertEquals(Tela.ITENS, voltouEscrito.m.tela)
        assertEquals(1, voltouEscrito.carrinho.size)

        // Quando não há para onde voltar (uma categoria só de vários), aparece só "Ver carrinho", sem "Voltar".
        val soEsfirras = Conversa(esfirras()).comeca().diz("1").diz("2").escolhe("Pedir mais")
        assertEquals(Tela.VARIOS, soEsfirras.m.tela)
        assertEquals(listOf("Carne, R$ 7,00", "Frango, R$ 7,00", "Queijo, R$ 7,50", "Ver carrinho"), soEsfirras.opcoes)
        // Escrito, leva ao carrinho, de onde ele veio.
        assertEquals(Tela.CARRINHO, soEsfirras.diz("voltar").m.tela); soEsfirras.escolhe("Pedir mais")
        assertEquals(Tela.CARRINHO, soEsfirras.diz("4").m.tela)
    }
}
