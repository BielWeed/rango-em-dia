package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FichaTest {
    private fun ids(prefixo: String = "n"): () -> String {
        var i = 0
        return { "$prefixo${++i}" }
    }

    private fun CardapioDaCasa.nomeDa(op: OpcaoDaEtapa): String =
        lista.first { it.id == op.opcaoDaCasaId }.nome

    /** Preenche só o preço principal (item, tamanho ou sabor), deixando acréscimos nulos como nasceram. */
    private fun CardapioDaCasa.comPrecosPrincipais(): CardapioDaCasa {
        val etapaDe = etapas.associateBy { it.id }
        val itemDe = itens.associateBy { it.id }
        return copy(
            itens = itens.mapIndexed { i, it ->
                if (it.ondeFicaOPreco == OndeFicaOPreco.ITEM) it.copy(precoCents = 1_500L + i * 100L) else it
            },
            opcoes = opcoes.mapIndexed { i, o ->
                val etapa = etapaDe.getValue(o.etapaId)
                val onde = itemDe.getValue(etapa.itemId).ondeFicaOPreco
                when (etapa.tipo) {
                    TipoEtapa.TAMANHO -> if (onde == OndeFicaOPreco.TAMANHO) o.copy(precoCents = 2_000L + i * 100L) else o
                    TipoEtapa.SABORES -> if (onde != OndeFicaOPreco.SABORES) o else {
                        val tamIds = etapas.filter { it.itemId == etapa.itemId && it.ativa && it.tipo == TipoEtapa.TAMANHO }.map { it.id }
                        if (tamIds.isEmpty()) o.copy(precoCents = 3_000L + i * 100L)
                        else o.copy(precoPorTamanho = opcoes.filter { it.etapaId in tamIds && it.ativa }.withIndex().associate { (n, t) -> t.id to 3_000L + i * 100L + n * 1_000L })
                    }
                    TipoEtapa.ESCOLHA -> o
                }
            },
        )
    }

    // ---- 1. Quadros e criação

    @Test fun quadrosTrazemTextosEmojisEFormasDoDesenho() {
        val esperados = listOf(
            Quadro.MARMITA to listOf("Marmita", "P, M e G", "🍱", FormaDoQuadro.PASSOS),
            Quadro.PIZZA to listOf("Pizza", "um ou mais sabores", "🍕", FormaDoQuadro.PASSOS),
            Quadro.PRATO to listOf("Prato", "parmegiana, feijoada", "🍛", FormaDoQuadro.SIMPLES),
            Quadro.LANCHE to listOf("Lanche", "hambúrguer, sanduíche", "🍔", FormaDoQuadro.SIMPLES),
            Quadro.BEBIDA to listOf("Bebida", "lata, garrafa, suco", "🥤", FormaDoQuadro.BEBIDA),
            Quadro.PORCAO to listOf("Porção", "batata, calabresa", "🍟", FormaDoQuadro.SIMPLES),
            Quadro.SOBREMESA to listOf("Sobremesa", "pudim, bolo", "🍮", FormaDoQuadro.SIMPLES),
            Quadro.ACAI to listOf("Açaí", "300 ml, 500 ml", "🍧", FormaDoQuadro.PASSOS),
            Quadro.SALGADOS to listOf("Salgados e doces", "coxinha, brigadeiro", "🥟", FormaDoQuadro.SALGADOS),
            Quadro.COMBO to listOf("Combo", "lanche + bebida", "🎁", FormaDoQuadro.COMBO),
            Quadro.MACARRAO to listOf("Macarrão", "massa e molho", "🍝", FormaDoQuadro.PASSOS),
            Quadro.POR_PESO to listOf("Comida por peso", "300 g, 500 g", "⚖️", FormaDoQuadro.PASSOS),
            Quadro.OUTRO to listOf("Não achei o que eu vendo", "", "", FormaDoQuadro.SIMPLES),
        )
        assertEquals(esperados.map { it.first }, Quadro.entries)
        for ((q, dados) in esperados) {
            assertEquals(q.name, dados, listOf(q.nome, q.explica, q.emoji, q.forma))
        }
    }

    @Test fun novoDoQuadroCriaCadaTipoComNomesDoDesenhoESemPrecoPrincipal() {
        val base = marmita()
        var chamou = false
        assertEquals(base to "", novoDoQuadro(base, "nao-existe", Quadro.MARMITA) { chamou = true; "x" })
        assertFalse(chamou)

        for (quadro in Quadro.entries) {
            val (c, itemId) = novoDoQuadro(base, "c", quadro, novoId = ids("q${quadro.ordinal}"))
            assertTrue(quadro.name, itemId.isNotEmpty())
            assertEquals(quadro.name, emptyList<Problema>(), conferir(c))
            assertEquals(quadro.name, MotivoSumiu.SEM_PRECO, (situacao(c, itemId, SEXTA) as Situacao.Sumiu).motivo)
        }

        // Marmita nasce com Frango, Carne moída e Bife; acompanhamentos em vemTudo; mistura mantém nome gravado.
        val (comMarmita, mId) = novoDoQuadro(base, "c", Quadro.MARMITA, novoId = ids("m"))
        val mis = comMarmita.etapas.single { it.itemId == mId && it.nome == "mistura" }
        val aco = comMarmita.etapas.single { it.itemId == mId && it.nome == "acompanhamentos" }
        val tamM = comMarmita.etapas.single { it.itemId == mId && it.tipo == TipoEtapa.TAMANHO }
        assertEquals(listOf("P", "M", "G"), comMarmita.opcoes.filter { it.etapaId == tamM.id }.sortedBy { it.ordem }.map { comMarmita.nomeDa(it) })
        assertTrue(comMarmita.opcoes.filter { it.etapaId == tamM.id }.all { it.precoCents == null })
        assertEquals(listOf("Frango", "Carne moída", "Bife"), comMarmita.opcoes.filter { it.etapaId == mis.id }.sortedBy { it.ordem }.map { comMarmita.nomeDa(it) })
        assertTrue(comMarmita.opcoes.filter { it.etapaId == mis.id }.all { it.precoCents == 0L })
        assertTrue(aco.vemTudo)
        assertFalse(aco.ativa)

        // Pizza nasce com Pequena e Grande; Calabresa e Muçarela sem preço; Borda desligada com Catupiry.
        val (comPizza, pId) = novoDoQuadro(base, "c", Quadro.PIZZA, novoId = ids("p"))
        val tamP = comPizza.etapas.single { it.itemId == pId && it.tipo == TipoEtapa.TAMANHO }
        val sabP = comPizza.etapas.single { it.itemId == pId && it.tipo == TipoEtapa.SABORES }
        val borP = comPizza.etapas.single { it.itemId == pId && it.tipo == TipoEtapa.ESCOLHA }
        val tamOps = comPizza.opcoes.filter { it.etapaId == tamP.id }.sortedBy { it.ordem }
        assertEquals(listOf("Pequena", "Grande"), tamOps.map { comPizza.nomeDa(it) })
        assertEquals(mapOf(tamOps[0].id to Limite(1, 1), tamOps[1].id to Limite(1, 2)), sabP.limitePorTamanho)
        assertEquals(listOf("Calabresa", "Muçarela"), comPizza.opcoes.filter { it.etapaId == sabP.id }.sortedBy { it.ordem }.map { comPizza.nomeDa(it) })
        assertTrue(comPizza.opcoes.filter { it.etapaId == sabP.id }.all { it.precoCents == null && it.precoPorTamanho.isEmpty() && it.grupo == null })
        assertFalse(borP.ativa)
        assertEquals(listOf("Catupiry"), comPizza.opcoes.filter { it.etapaId == borP.id }.map { comPizza.nomeDa(it) })
        assertNull(comPizza.opcoes.single { it.etapaId == borP.id }.precoCents)

        // Salgados: um por um é simples; caixa tem tamanhos e sabores.
        val (salgUn, uId) = novoDoQuadro(base, "c", Quadro.SALGADOS, caixa = false, novoId = ids("su"))
        assertTrue(salgUn.etapas.none { it.itemId == uId })
        val (salgCx, cxId) = novoDoQuadro(base, "c", Quadro.SALGADOS, caixa = true, novoId = ids("sc"))
        assertEquals(emptyList<Problema>(), conferir(salgCx))
        assertEquals(2, passosDoItem(salgCx, cxId).size)
        assertTrue(passosDoItem(salgCx, cxId)[0] is PassoDaFicha.Tamanhos)
        assertTrue(passosDoItem(salgCx, cxId)[1] is PassoDaFicha.Sabores)

        // Combo é SIMPLES por baixo.
        val (comCombo, cbId) = novoDoQuadro(base, "c", Quadro.COMBO, novoId = ids("cb"))
        assertTrue(comCombo.etapas.none { it.itemId == cbId })
        assertEquals(OndeFicaOPreco.ITEM, comCombo.itens.single { it.id == cbId }.ondeFicaOPreco)
    }

    @Test fun bebidaVaiAoAcompanhanteECriaBebidasQuandoNaoHaNenhum() {
        val semBebidas = marmita()
        assertEquals("Bebidas", cardapioDoQuadro(semBebidas, "c", Quadro.BEBIDA))
        assertEquals("Marmitas", cardapioDoQuadro(semBebidas, "c", Quadro.PRATO))

        val (comBebida, bId) = novoDoQuadro(semBebidas, "c", Quadro.BEBIDA, novoId = ids("b"))
        assertEquals(emptyList<Problema>(), conferir(comBebida))
        val cardapioBeb = comBebida.cardapios.single { it.tipo == TipoCardapio.ACOMPANHANTE }
        assertEquals("Bebidas", cardapioBeb.nome)
        val itemBeb = comBebida.itens.single { it.id == bId }
        val catBeb = comBebida.categorias.single { it.id == itemBeb.categoriaId }
        assertEquals(cardapioBeb.id, catBeb.cardapioId)
        assertEquals("Bebidas", catBeb.nome)

        // Já existindo acompanhante, reutiliza sem criar segundo cardápio.
        val comAcomp = semBebidas.comBebidas().copy(
            cardapios = semBebidas.comBebidas().cardapios.map { if (it.id == "beb") it.copy(nome = "Bebidas geladas") else it },
        )
        assertEquals("Bebidas geladas", cardapioDoQuadro(comAcomp, "c", Quadro.BEBIDA))
        val (segunda, b2Id) = novoDoQuadro(comAcomp, "c", Quadro.BEBIDA, novoId = ids("b2"))
        assertEquals(2, segunda.cardapios.size)
        val cat2 = segunda.categorias.single { it.id == segunda.itens.single { i -> i.id == b2Id }.categoriaId }
        assertEquals("beb", cat2.cardapioId)
        assertEquals(emptyList<Problema>(), conferir(segunda))
    }

    // ---- 2. Passos e textos

    @Test fun passosETextosDeMarmitaPizzaEOutrasPerguntasBatemComODesenho() {
        // Marmita nova: 4 passos exatos e "mistura" aparece como carnes sem mudar o nome gravado.
        val (cm, mId) = novoDoQuadro(marmita(), "c", Quadro.MARMITA, novoId = ids("m"))
        val passosM = passosDoItem(cm, mId)
        assertEquals(4, passosM.size)
        assertTrue(passosM[0] is PassoDaFicha.Tamanhos && (passosM[0] as PassoDaFicha.Tamanhos).comPreco && (passosM[0] as PassoDaFicha.Tamanhos).saboresId == null)
        assertTrue(passosM[1] is PassoDaFicha.Opcoes && !(passosM[1] as PassoDaFicha.Opcoes).pago)
        assertTrue(passosM[2] is PassoDaFicha.Quantas)
        assertTrue(passosM[3] is PassoDaFicha.Opcoes && (passosM[3] as PassoDaFicha.Opcoes).podeVirTudo)

        assertEquals(TextoDoPasso("Tamanhos e preços", "Escreva quanto você cobra.", "Tamanho", "+ Outro tamanho", "Tamanhos e preços"), textoDoPasso(cm, passosM[0]))
        assertEquals(TextoDoPasso("Quais carnes você tem?", "Só escreva o valor se cobrar a mais por ela.", "Carne", "+ Outra carne", "Carnes"), textoDoPasso(cm, passosM[1]))
        assertEquals(TextoDoPasso("Quantas carnes o cliente escolhe?", null, "", "", "Quantas carnes"), textoDoPasso(cm, passosM[2]))
        assertEquals(TextoDoPasso("O que mais vem na marmita?", "Tire ou coloque os seus.", "Opção", "+ Outro", "O que mais vem"), textoDoPasso(cm, passosM[3]))
        assertEquals("mistura", cm.etapas.single { it.id == passosM[1].etapaId }.nome)

        // Desligar vemTudo faz surgir o passo Quantas de acompanhamentos.
        val marmitaEscolhe = cm.comVemTudo(passosM[3].etapaId, false)
        assertEquals(5, passosDoItem(marmitaEscolhe, mId).size)
        assertTrue(passosDoItem(marmitaEscolhe, mId)[4] is PassoDaFicha.Quantas)
        assertTrue((passosDoItem(marmitaEscolhe, mId)[3] as PassoDaFicha.Opcoes).podeVirTudo)

        // Uma opção paga no meio: "vem tudo" a esconderia do cliente, então não é oferecido.
        val paga = marmitaEscolhe.opcoes.first { it.etapaId == passosM[3].etapaId && it.ativa }
        val comPaga = marmitaEscolhe.comPreco(mId, paga.id, null, 300)
        assertFalse((passosDoItem(comPaga, mId)[3] as PassoDaFicha.Opcoes).podeVirTudo)

        // Pizza nova: 3 passos exatos (borda nasce desligada com podeNaoTer).
        val (cp, pId) = novoDoQuadro(marmita(), "c", Quadro.PIZZA, novoId = ids("p"))
        val passosP = passosDoItem(cp, pId)
        assertEquals(3, passosP.size)
        val tamPasso = passosP[0] as PassoDaFicha.Tamanhos
        val sabPasso = passosP[1] as PassoDaFicha.Sabores
        val borPasso = passosP[2] as PassoDaFicha.Opcoes
        assertFalse(tamPasso.comPreco)
        assertEquals(sabPasso.etapaId, tamPasso.saboresId)
        assertTrue(sabPasso.comPreco)
        assertTrue(borPasso.pago && borPasso.podeNaoTer && !borPasso.podeVirTudo)

        assertEquals(TextoDoPasso("Tamanhos da pizza", "E quantos sabores o cliente pode misturar.", "Tamanho", "+ Outro tamanho", "Tamanhos"), textoDoPasso(cp, tamPasso))
        assertEquals(TextoDoPasso("Sabores e preços", "Escreva quanto você cobra.", "Sabor", "+ Outro sabor", "Sabores e preços"), textoDoPasso(cp, sabPasso))
        assertEquals(TextoDoPasso("Você tem borda recheada?", null, "Borda", "+ Outra borda", "Borda"), textoDoPasso(cp, borPasso))

        // Outras perguntas (massa, molho, e uma inventada pela casa).
        val mac = montar(setOf("macarrao"), ids("mc"))
        val macId = mac.itens.single().id
        val passosMac = passosDoItem(mac, macId)
        val passoMassa = passosMac.first { p -> p is PassoDaFicha.Opcoes && mac.etapas.first { it.id == p.etapaId }.nome == "massa" }
        val passoMolho = passosMac.first { p -> p is PassoDaFicha.Opcoes && mac.etapas.first { it.id == p.etapaId }.nome == "molho" }
        val passoIngQuantas = passosMac.first { it is PassoDaFicha.Quantas }
        assertEquals("Quais opções de massa você tem?", textoDoPasso(mac, passoMassa).pergunta)
        assertEquals("+ Outra opção", textoDoPasso(mac, passoMassa).mais)
        assertEquals("Massa", textoDoPasso(mac, passoMassa).linhaNoEditar)
        assertEquals("Quais opções de molho você tem?", textoDoPasso(mac, passoMolho).pergunta)
        assertEquals("Quantas o cliente escolhe?", textoDoPasso(mac, passoIngQuantas).pergunta)

        // Etapa no plural (termina em "s"): sem "opções de".
        val passoIng = passosMac.first { p -> p is PassoDaFicha.Opcoes && mac.etapas.first { it.id == p.etapaId }.nome == "ingredientes" }
        assertEquals("Quais ingredientes você tem?", textoDoPasso(mac, passoIng).pergunta)
        val acai = montar(setOf("acai"), ids("ac"))
        val acaiId = acai.itens.single().id
        val passoAcompAcai = passosDoItem(acai, acaiId).first { p -> p is PassoDaFicha.Opcoes && acai.etapas.first { it.id == p.etapaId }.nome == "acompanhamentos" }
        val passoAdicAcai = passosDoItem(acai, acaiId).first { p -> p is PassoDaFicha.Opcoes && acai.etapas.first { it.id == p.etapaId }.nome == "adicionais" }
        assertEquals("Quais acompanhamentos você tem?", textoDoPasso(acai, passoAcompAcai).pergunta)
        val quantosAcai = passosDoItem(acai, acaiId).first { p -> p is PassoDaFicha.Quantas && p.etapaId == passoAcompAcai.etapaId }
        assertEquals("Quantos o cliente escolhe?", textoDoPasso(acai, quantosAcai).pergunta)
        assertEquals("Quantos (acompanhamentos)", textoDoPasso(acai, quantosAcai).linhaNoEditar)
        assertEquals("Quais adicionais você tem?", textoDoPasso(acai, passoAdicAcai).pergunta)

        val inventada = hamburguer().comEtapa("xis", TipoEtapa.ESCOLHA, "Recheio especial", Limite(1, 2), ids("iv"))
        val etInv = inventada.etapas.last().id
        val passoInv = passosDoItem(inventada, "xis").first { it.etapaId == etInv && it is PassoDaFicha.Opcoes }
        val quantasInv = passosDoItem(inventada, "xis").first { it.etapaId == etInv && it is PassoDaFicha.Quantas }
        assertEquals("Quais opções de recheio especial você tem?", textoDoPasso(inventada, passoInv).pergunta)
        assertEquals("+ Outra opção", textoDoPasso(inventada, passoInv).mais)
        assertEquals("Recheio especial", textoDoPasso(inventada, passoInv).linhaNoEditar)
        assertEquals("Quantas o cliente escolhe?", textoDoPasso(inventada, quantasInv).pergunta)

        // Etapa desligada comum ("ponto da carne") não entra nos passos.
        assertTrue(passosDoItem(hamburguer(), "xis").none { it.etapaId == "ponto" })
    }

    // ---- 3. Ida e volta sem estragar nada (10 TipoDeProduto, 16 MODELOS e cardápio da 1.0.5)

    @Test fun abrirESalvarSemMudarDevolveOMesmoCardapioEmTodosOsTiposEModelos() {
        fun conferirIdaEVolta(c: CardapioDaCasa, rotulo: String) {
            for (item in c.itens) {
                for (passo in passosDoItem(c, item.id)) {
                    val linhas = linhasDaFicha(c, passo)
                    val res = aplicarLinhas(c, passo, linhas, ids("rt"))
                    assertEquals("$rotulo / ${item.nome} / $passo", ResultadoDaFicha.Pronto(c), res)
                }
                val grupos = precosDoItem(c, item.id)
                assertEquals("$rotulo / precos ${item.nome}", ResultadoDaFicha.Pronto(c), aplicarPrecos(c, item.id, grupos))
            }
        }

        // Todos os 10 TipoDeProduto (com todos os preços E só com preços principais, deixando adicionais em null).
        for (tipo in TipoDeProduto.entries) {
            val (cru, _) = novoProduto(marmita(), "c", tipo, ids("t${tipo.ordinal}"))
            conferirIdaEVolta(cru.comTodosOsPrecos(), "TipoDeProduto cheio ${tipo.name}")
            conferirIdaEVolta(cru.comPrecosPrincipais(), "TipoDeProduto principal ${tipo.name}")
        }

        // Todos os 16 MODELOS (um a um e todos juntos).
        for (modelo in MODELOS) {
            val cru = montar(setOf(modelo.id), ids("m${modelo.id}"))
            conferirIdaEVolta(cru.comTodosOsPrecos(), "Modelo cheio ${modelo.id}")
            conferirIdaEVolta(cru.comPrecosPrincipais(), "Modelo principal ${modelo.id}")
        }
        val todos = montar(MODELOS.map { it.id }.toSet(), ids("all"))
        conferirIdaEVolta(todos.comTodosOsPrecos(), "Todos os 16 modelos")

        // Fixtures da 1.0.5 (com ordens empatadas em 0, precoPorTamanho, naoMistura, retiraveis, etapa desligada) e item com perguntas próprias.
        conferirIdaEVolta(marmita(), "fixture marmita")
        conferirIdaEVolta(pizza(), "fixture pizza")
        conferirIdaEVolta(hamburguer(), "fixture hamburguer")
        conferirIdaEVolta(esfirras(), "fixture esfirras")

        val legado = pizza()
            .comEtapa("pizza", TipoEtapa.ESCOLHA, "Molho extra", Limite(0, 2), ids("lg"))
            .let { c ->
                val molho = c.etapas.last().id
                c.comOpcao(molho, "Alho", ids("lo"))
                    .comOpcao(molho, "Ervas", ids("lo2"))
                    .comOpcao(molho, "Pimenta", ids("lo3"))
                    .let { c2 ->
                        val ops = c2.opcoes.filter { it.etapaId == molho }
                        // Uma opção paga, uma opção desligada, uma opção antiga sem preço (null), e opções com grupo/dias/acabou/álcool/naoMistura.
                        c2.opcao(ops[0].id) { it.copy(precoCents = 250L) }
                            .opcao(ops[1].id) { it.copy(ativa = false) }
                            .daCasa("calabresa") { it.copy(dias = Dias(setOf(5, 6)), acabou = Acabou(SEXTA), alcool = true) }
                            .opcao("sab.calabresa") { it.copy(grupo = "Tradicionais") }
                    }
            }
        conferirIdaEVolta(legado, "legado 1.0.5")
    }

    // ---- 4. Regras de aplicarLinhas

    @Test fun aplicarLinhasAdicionaRemoveReordenaIgnoraEmBrancoEValidaErros() {
        val c = marmita()
        val passos = passosDoItem(c, "marmita")
        val passoTam = passos[0] as PassoDaFicha.Tamanhos
        val passoCarne = passos[1] as PassoDaFicha.Opcoes

        // Preço principal vazio ou zero dá a mensagem exata.
        val linhasTam = linhasDaFicha(c, passoTam)
        val semM = linhasTam.map { if (it.nome == "M") it.copy(precos = mapOf("" to null)) else it }
        assertEquals(
            ResultadoDaFicha.Falta(linhasTam[1].chave, null, false, "Falta o preço de M. Escreva ou toque em Tirar."),
            aplicarLinhas(c, passoTam, semM, ids("e1")),
        )
        val mZero = linhasTam.map { if (it.nome == "M") it.copy(precos = mapOf("" to 0L)) else it }
        assertEquals(
            ResultadoDaFicha.Falta(linhasTam[1].chave, null, false, "Falta o preço de M. Escreva ou toque em Tirar."),
            aplicarLinhas(c, passoTam, mZero, ids("e2")),
        )

        // Preço negativo ou acima do teto dá PRECO_INVALIDO.
        val mNeg = linhasTam.map { if (it.nome == "M") it.copy(precos = mapOf("" to -100L)) else it }
        val resNeg = aplicarLinhas(c, passoTam, mNeg, ids("e3")) as ResultadoDaFicha.Falta
        assertEquals(linhasTam[1].chave, resNeg.chave)
        assertFalse(resNeg.noNome)

        // Linha nova toda em branco é ignorada; linha com preço sem nome falha no nome.
        val comBranco = linhasTam + LinhaDaFicha("novo1", null, "   ", mapOf("" to null))
        assertEquals(ResultadoDaFicha.Pronto(c), aplicarLinhas(c, passoTam, comBranco, ids("b")))
        val semNome = linhasTam + LinhaDaFicha("novo2", null, " ", mapOf("" to 3_000L))
        val faltaNome = aplicarLinhas(c, passoTam, semNome, ids("b2")) as ResultadoDaFicha.Falta
        assertEquals("novo2", faltaNome.chave)
        assertTrue(faltaNome.noNome)

        // Repetida dá "Frango já está na lista."
        val repetida = listOf(
            LinhaDaFicha("k1", null, "Frango", mapOf("" to 0L)),
            LinhaDaFicha("k2", null, " frango ", mapOf("" to 0L)),
        )
        assertEquals(
            ResultadoDaFicha.Falta("k2", null, true, "Frango já está na lista."),
            aplicarLinhas(c, passoCarne, repetida, ids("dup")),
        )

        // Pelo menos uma linha em tamanhos, sabores e escolha obrigatória.
        assertTrue(aplicarLinhas(c, passoTam, emptyList(), ids("v1")) is ResultadoDaFicha.Falta)
        assertTrue(aplicarLinhas(c, passoCarne, emptyList(), ids("v2")) is ResultadoDaFicha.Falta)
        val passoSab = passosDoItem(pizza(), "pizza")[1]
        assertTrue(aplicarLinhas(pizza(), passoSab, emptyList(), ids("v3")) is ResultadoDaFicha.Falta)
        // Escolha opcional (borda) aceita lista vazia.
        val passoBorda = passosDoItem(pizza(), "pizza")[2]
        val semBorda = (aplicarLinhas(pizza(), passoBorda, emptyList(), ids("v4")) as ResultadoDaFicha.Pronto).cardapio
        assertTrue(semBorda.opcoes.none { it.etapaId == "bor" })

        // Valor a mais em branco: linha nova em !pago = 0; linha que já existia com null continua null.
        val carneComNull = c.opcao("mis.bife") { it.copy(precoCents = null) }
        val linhasComNova = linhasDaFicha(carneComNull, passoCarne) + LinhaDaFicha("ov", null, "Omelete", mapOf("" to null))
        val aplicadaCarne = (aplicarLinhas(carneComNull, passoCarne, linhasComNova, ids("nv")) as ResultadoDaFicha.Pronto).cardapio
        assertNull("opção antiga em null continua null", aplicadaCarne.opcoes.first { it.id == "mis.bife" }.precoCents)
        assertEquals("linha nova em branco vira 0", 0L, aplicadaCarne.opcoes.last().precoCents)
        assertEquals(emptyList<Problema>(), conferir(aplicadaCarne))

        // Em pago: linha nova em branco = Falta "Quanto você cobra a mais por Catupiry? Se não cobra, escreva 0."; 0 é aceito.
        val (cp, pId) = novoDoQuadro(marmita(), "c", Quadro.PIZZA, novoId = ids("pz"))
        val pBorda = passosDoItem(cp, pId)[2]
        val linhasBorda = linhasDaFicha(cp, pBorda)
        // Catupiry antigo (null) fica null; novo Catupiry (ou nova opção) em branco dá Falta.
        val novaPagaVazia = listOf(LinhaDaFicha("cat", null, "Catupiry", mapOf("" to null)))
        assertEquals(
            ResultadoDaFicha.Falta("cat", null, false, "Quanto você cobra a mais por Catupiry? Se não cobra, escreva 0."),
            aplicarLinhas(cp, pBorda, novaPagaVazia, ids("bp1")),
        )
        // No cadastro novo a borda do modelo não passa em branco: sem preço o cliente nunca a veria.
        val exigida = aplicarLinhas(cp, pBorda, linhasBorda, ids("bp0"), exigePrecoDoPago = true) as ResultadoDaFicha.Falta
        assertEquals(linhasBorda.single().chave, exigida.chave)
        val comPreco = linhasBorda.map { it.copy(precos = mapOf("" to 800L)) }
        val borda8 = (aplicarLinhas(cp, pBorda, comPreco, ids("bp3"), exigePrecoDoPago = true) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(800L, borda8.opcoes.first { it.id == linhasBorda.single().opcaoId }.precoCents)
        // O que não é pago continua podendo ficar em branco.
        assertTrue(aplicarLinhas(carneComNull, passoCarne, linhasDaFicha(carneComNull, passoCarne), ids("bp4"), exigePrecoDoPago = true) is ResultadoDaFicha.Pronto)
        val novaPagaZero = linhasBorda + LinhaDaFicha("ch", null, "Cheddar", mapOf("" to 0L))
        val comCheddarZero = (aplicarLinhas(cp, pBorda, novaPagaZero, ids("bp2")) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(0L, comCheddarZero.opcoes.last().precoCents)
        assertNull(comCheddarZero.opcoes.first { it.id == linhasBorda.single().opcaoId }.precoCents)

        // Ordem da lista vira a ordem, e remover um tamanho limpa limitePorTamanho.
        val reordenadas = listOf(linhasTam[2], linhasTam[0]) // G, P (M sumiu)
        val salvoTam = (aplicarLinhas(c, passoTam, reordenadas, ids("ord")) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(listOf("G", "P"), linhasDaFicha(salvoTam, passoTam).map { it.nome })
        assertTrue(salvoTam.opcoes.none { it.id == "tam.m" })
        assertEquals(emptyList<Problema>(), conferir(salvoTam))

        // Trocar os nomes de duas linhas entre si (P <-> M) funciona sem colisão.
        val trocadas = linhasTam.map {
            when (it.nome) {
                "P" -> it.copy(nome = "M")
                "M" -> it.copy(nome = "P")
                else -> it
            }
        }
        val salvoSwap = (aplicarLinhas(c, passoTam, trocadas, ids("sw")) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(listOf("M", "P", "G"), linhasDaFicha(salvoSwap, passoTam).map { it.nome })
        assertEquals(emptyList<Problema>(), conferir(salvoSwap))
    }

    @Test fun opcoesNaoPagasMostramZeroComoNullMasAplicarLinhasPreservaZeroGravado() {
        val base = marmita()
            .comPreco("marmita", "mis.bife", null, 400L)
            .comOpcao("mis", "Omelete", ids("om"))
        val passoCarne = passosDoItem(base, "marmita")[1] as PassoDaFicha.Opcoes
        assertFalse(passoCarne.pago)

        val linhas = linhasDaFicha(base, passoCarne)
        val porNome = linhas.associate { it.nome to it.precos[""] }
        assertNull("opção não paga com 0L aparece vazia", porNome["Frango grelhado"])
        assertEquals(400L, porNome["Bife acebolado"])
        assertNull("opção não paga com null continua vazia", porNome["Omelete"])

        // Abrir e salvar sem mudança devolve o cardápio igual, preservando 0L, 400L e null.
        assertEquals(ResultadoDaFicha.Pronto(base), aplicarLinhas(base, passoCarne, linhas, ids("rt")))

        // Por tamanho em opção não paga: 0L vira null na leitura e volta intacto ao salvar.
        val porTam = marmita()
            .comPreco("marmita", "mis.frango", "tam.p", 0L)
            .comPreco("marmita", "mis.frango", "tam.m", 0L)
            .comPreco("marmita", "mis.frango", "tam.g", 300L)
            .opcao("mis.frango") { it.copy(precoCents = null) }
        val linhasPorTam = linhasDaFicha(porTam, passoCarne)
        val frangoPorTam = linhasPorTam.first { it.opcaoId == "mis.frango" }
        assertNull(frangoPorTam.precos["tam.p"])
        assertNull(frangoPorTam.precos["tam.m"])
        assertEquals(300L, frangoPorTam.precos["tam.g"])
        assertEquals(ResultadoDaFicha.Pronto(porTam), aplicarLinhas(porTam, passoCarne, linhasPorTam, ids("rt2")))

        // Em opção paga, 0L continua 0L (não vira null).
        val (cp, pId) = novoDoQuadro(marmita(), "c", Quadro.PIZZA, novoId = ids("pz"))
        val pBorda = passosDoItem(cp, pId)[2] as PassoDaFicha.Opcoes
        assertTrue(pBorda.pago)
        val bordaId = cp.opcoes.single { it.etapaId == pBorda.etapaId }.id
        val bordaZero = cp.comPreco(pId, bordaId, null, 0L)
        assertEquals(0L, linhasDaFicha(bordaZero, pBorda).single().precos[""])
    }

    @Test fun opcaoDesligadaNaoApareceNemEhApagadaEAtributosFicamIntactos() {
        val base = pizza()
            .opcao("sab.portuguesa") { it.copy(ativa = false) }
            .opcao("sab.calabresa") { it.copy(grupo = "Tradicionais") }
            .daCasa("calabresa") { it.copy(dias = Dias(setOf(5, 6)), acabou = Acabou(SEXTA), alcool = true) }

        val passoSab = passosDoItem(base, "pizza")[1]
        val linhas = linhasDaFicha(base, passoSab)
        assertTrue("opção desligada não entra nas linhas", linhas.none { it.opcaoId == "sab.portuguesa" })

        val editadas = linhas.reversed().map {
            if (it.opcaoId == "sab.calabresa") it.copy(nome = "Calabresa especial", precos = mapOf("tam.broto" to 3_000L, "tam.grande" to 5_000L)) else it
        }
        val salvo = (aplicarLinhas(base, passoSab, editadas, ids("at")) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(emptyList<Problema>(), conferir(salvo))

        // Opção desligada continua lá, desligada.
        val portuguesa = salvo.opcoes.single { it.id == "sab.portuguesa" }
        assertFalse(portuguesa.ativa)

        // naoMistura, grupo, dias, acabou, alcool e retiraveis continuam intactos.
        assertTrue(salvo.opcoes.single { it.id == "sab.dacasa" }.naoMistura)
        val calOp = salvo.opcoes.single { it.id == "sab.calabresa" }
        val calCasa = salvo.lista.single { it.id == calOp.opcaoDaCasaId }
        assertEquals("Tradicionais", calOp.grupo)
        assertEquals("Calabresa especial", calCasa.nome)
        assertEquals(Dias(setOf(5, 6)), calCasa.dias)
        assertEquals(Acabou(SEXTA), calCasa.acabou)
        assertTrue(calCasa.alcool)
        assertEquals(listOf(CEBOLA), calCasa.retiraveis)
    }

    @Test fun trocarNomeDeOpcaoCompartilhadaNaoMudaOutroProduto() {
        val duas = marmita().comCopiaDoItem("marmita", "Marmita fit", ids("cp"))
        val fitId = duas.itens.single { it.nome == "Marmita fit" }.id
        val passoCarne1 = passosDoItem(duas, "marmita")[1]
        val passoCarne2 = passosDoItem(duas, fitId)[1]

        val editadas = linhasDaFicha(duas, passoCarne1).map {
            if (it.nome == "Frango grelhado") it.copy(nome = "Frango assado") else it
        }
        val salvo = (aplicarLinhas(duas, passoCarne1, editadas, ids("rn")) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(emptyList<Problema>(), conferir(salvo))
        assertTrue(linhasDaFicha(salvo, passoCarne1).any { it.nome == "Frango assado" })
        assertTrue("o outro produto continua com Frango grelhado", linhasDaFicha(salvo, passoCarne2).any { it.nome == "Frango grelhado" })
        assertTrue(linhasDaFicha(salvo, passoCarne2).none { it.nome == "Frango assado" })
    }

    @Test fun acrescimoPorTamanhoContinuaPorTamanho() {
        val p = pizza()
        val passoBorda = passosDoItem(p, "pizza")[2]
        val linhas = linhasDaFicha(p, passoBorda)
        assertEquals(listOf(mapOf("tam.broto" to 400L, "tam.grande" to 800L)), linhas.map { it.precos })

        // Nova borda sem preço na grande aponta tamanhoId = tam.grande.
        val faltandoGrande = linhas + LinhaDaFicha("cat", null, "Catupiry", mapOf("tam.broto" to 500L, "tam.grande" to null))
        val falta = aplicarLinhas(p, passoBorda, faltandoGrande, ids("pt1")) as ResultadoDaFicha.Falta
        assertEquals("cat", falta.chave)
        assertEquals("tam.grande", falta.tamanhoId)
        assertFalse(falta.noNome)

        // Com os dois tamanhos preenchidos, grava em precoPorTamanho sem tocar em precoCents.
        val completa = linhas + LinhaDaFicha("cat", null, "Catupiry", mapOf("tam.broto" to 500L, "tam.grande" to 900L))
        val salvo = (aplicarLinhas(p, passoBorda, completa, ids("pt2")) as ResultadoDaFicha.Pronto).cardapio
        val catOp = salvo.opcoes.last()
        assertNull(catOp.precoCents)
        assertEquals(mapOf("tam.broto" to 500L, "tam.grande" to 900L), catOp.precoPorTamanho)
        assertEquals(emptyList<Problema>(), conferir(salvo))
    }

    // ---- 5. Quantas

    @Test fun quantasRespeitaTetoMantemMinimoENuncaDeixaMinimoMaiorQueMaximo() {
        // Marmita com 2 carnes: teto = 2; com 3 carnes: teto = 3.
        val m2 = marmita()
        assertEquals(
            listOf(
                QuantasNoTamanho("tam.p", "P", 1, 2),
                QuantasNoTamanho("tam.m", "M", 1, 2),
                QuantasNoTamanho("tam.g", "G", 2, 2),
            ),
            quantasDoPasso(m2, "mis"),
        )
        // Aumentar acima do teto não passa de 2.
        val acima = m2.comQuantas("mis", "tam.g", 5)
        assertEquals(Limite(1, 2), acima.etapas.first { it.id == "mis" }.limitePorTamanho["tam.g"])

        // Com 3 carnes, sobe para 3 mantendo min = 1.
        val m3 = m2.comOpcao("mis", "Omelete", ids("om"))
        val gTres = m3.comQuantas("mis", "tam.g", 10)
        assertEquals(Limite(1, 3), gTres.etapas.first { it.id == "mis" }.limitePorTamanho["tam.g"])
        assertEquals(emptyList<Problema>(), conferir(gTres))

        // Minimo 2 se mantém ao subir e desce junto quando máximo cai para 1.
        val min2 = m3.etapa("mis") { it.copy(limite = Limite(2, 2), limitePorTamanho = emptyMap()) }
        val subiu = min2.comQuantas("mis", "tam.m", 3)
        assertEquals(Limite(2, 3), subiu.etapas.first { it.id == "mis" }.limitePorTamanho["tam.m"])
        val caiu = subiu.comQuantas("mis", "tam.m", 1)
        assertEquals(Limite(1, 1), caiu.etapas.first { it.id == "mis" }.limitePorTamanho["tam.m"])
        assertEquals(emptyList<Problema>(), conferir(caiu))

        // Sabores com naoMistura: 4 sabores e 1 não mistura -> teto = 3.
        assertEquals(
            listOf(QuantasNoTamanho("tam.broto", "Broto", 1, 3), QuantasNoTamanho("tam.grande", "Grande", 2, 3)),
            quantasDoPasso(pizza(), "sab"),
        )

        // Sem tamanhos: lista única com tamanhoId = null.
        val semTam = hamburguer().etapa("adi") { it.copy(limite = Limite(2, 3)) }
        assertEquals(listOf(QuantasNoTamanho(null, "Adicionais", 3, 3)), quantasDoPasso(semTam, "adi"))
        val caiuSemTam = semTam.comQuantas("adi", null, 1)
        assertEquals(Limite(1, 1), caiuSemTam.etapas.first { it.id == "adi" }.limite)
        assertEquals(emptyList<Problema>(), conferir(caiuSemTam))

        // Tamanho de outro item ou etapa desconhecida não muda nada.
        assertEquals(m2, m2.comQuantas("nao-existe", null, 2))
        assertEquals(m2, m2.comQuantas("mis", "tam.broto", 2))
    }

    // ---- 6. Mudar preço, preço curto e o que acaba

    @Test fun precosDoItemEAplicarPrecosCobremItemTamanhoSaboresEAcrescimos() {
        // Item simples: 1 grupo sem título.
        val gEsf = precosDoItem(esfirras(), "carne")
        assertEquals(1, gEsf.size)
        assertNull(gEsf.single().titulo)
        assertNull(gEsf.single().passo)
        val esfNovo = (aplicarPrecos(esfirras(), "carne", listOf(gEsf.single().copy(linhas = listOf(gEsf.single().linhas.single().copy(precos = mapOf("" to 850L)))))) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(850L, esfNovo.itens.first { it.id == "carne" }.precoCents)
        assertTrue(aplicarPrecos(esfirras(), "carne", listOf(gEsf.single().copy(linhas = listOf(gEsf.single().linhas.single().copy(precos = mapOf("" to 0L)))))) is ResultadoDaFicha.Falta)

        // Marmita sem carne paga: só tamanhos (sem título). Com carne paga: tamanhos + Carnes.
        assertEquals(1, precosDoItem(marmita(), "marmita").size)
        val comCarnePaga = marmita().comPreco("marmita", "mis.bife", null, 500L)
        assertEquals(listOf("Tamanhos", "Carnes"), precosDoItem(comCarnePaga, "marmita").map { it.titulo })

        // Pizza com borda ativa: Sabores + Borda. Pizza nova com borda desligada: só Sabores.
        assertEquals(listOf("Sabores", "Borda"), precosDoItem(pizza(), "pizza").map { it.titulo })
        val (pzNova, pId) = novoDoQuadro(marmita(), "c", Quadro.PIZZA, novoId = ids("pn"))
        assertEquals(listOf(null), precosDoItem(pzNova, pId).map { it.titulo })

        // Hambúrguer: Preço + Adicionais + Bebida do combo (sem "ponto da carne", que é desligada).
        assertEquals(listOf("Preço", "Adicionais", "Bebida do combo"), precosDoItem(hamburguer(), "xis").map { it.titulo })
    }

    @Test fun precoCurtoFormataTamanhoItemESaboresComoNoDesenho() {
        val m = marmita().comPreco("marmita", "tam.g", null, 2_600L)
        assertEquals("P 18 · M 22 · G 26", precoCurto(m, "marmita"))
        assertEquals("P 18,50 · M 22 · G 26", precoCurto(m.comPreco("marmita", "tam.p", null, 1_850L), "marmita"))
        assertEquals("P sem preço · M 22 · G 26", precoCurto(m.comPreco("marmita", "tam.p", null, null), "marmita"))
        // Tamanho com número no nome: o preço leva "R$", para não virar "300 ml 25".
        val acai = montar(setOf("acai"), ids("ac"))
        val acaiId = acai.itens.single().id
        val comPreco = passosDoItem(acai, acaiId).filterIsInstance<PassoDaFicha.Tamanhos>().single()
            .let { p -> linhasDaFicha(acai, p).fold(acai) { c, l -> c.comPreco(acaiId, l.opcaoId!!, null, 2_500L) } }
        assertTrue(precoCurto(comPreco, acaiId), precoCurto(comPreco, acaiId).startsWith("300 ml R$\u00A025 · "))

        val prato = esfirras().comPreco("carne", null, null, 3_200L)
        assertEquals("R$ 32,00", precoCurto(prato, "carne"))
        assertEquals("Coloque o preço", precoCurto(esfirras().comPreco("carne", null, null, null), "carne"))

        val p = pizza()
            .comPreco("pizza", "sab.calabresa", "tam.broto", 3_200L)
            .comPreco("pizza", "sab.frangoc", "tam.broto", 3_400L)
            .comPreco("pizza", "sab.portuguesa", "tam.broto", 3_600L)
            .comPreco("pizza", "sab.dacasa", "tam.broto", 3_800L)
            .comPreco("pizza", "sab.calabresa", "tam.grande", 4_800L)
            .comPreco("pizza", "sab.frangoc", "tam.grande", 5_000L)
            .comPreco("pizza", "sab.portuguesa", "tam.grande", 5_200L)
            .comPreco("pizza", "sab.dacasa", "tam.grande", 5_400L)
        assertEquals("de R$\u00A032 a R$\u00A054", precoCurto(p, "pizza"))

        val todosIguais = p.copy(opcoes = p.opcoes.map { if (it.etapaId == "sab") it.copy(precoPorTamanho = mapOf("tam.broto" to 4_000L, "tam.grande" to 4_000L)) else it })
        assertEquals("R$ 40,00", precoCurto(todosIguais, "pizza"))
        assertEquals("", precoCurto(p, "nao-existe"))
    }

    @Test fun oQueAcabaNoItemOmiteTamanhosIncluiVemTudoEMostraCarnes() {
        val (cm, mId) = novoDoQuadro(marmita(), "c", Quadro.MARMITA, novoId = ids("m"))
        val feijaoId = cm.lista.first { it.nome == "Feijão" }.id
        val bifeId = cm.lista.first { it.nome == "Bife" }.id
        val marcada = cm.daCasa(feijaoId) { it.copy(acabou = Acabou(SEXTA)) }.daCasa(bifeId) { it.copy(acabou = Acabou(null)) }
        val linhas = oQueAcabaNoItem(marcada, mId, SEXTA)

        // Tamanhos (P, M, G) não entram; mistura sai como "Carnes"; acompanhamentos em vemTudo entram.
        assertTrue(linhas.none { it.nome in setOf("P", "M", "G") })
        assertEquals(
            listOf(
                "Frango" to "Carnes",
                "Carne moída" to "Carnes",
                "Bife" to "Carnes",
                "Arroz" to "Acompanhamentos",
                "Feijão" to "Acompanhamentos",
                "Macarrão" to "Acompanhamentos",
                "Salada" to "Acompanhamentos",
                "Farofa" to "Acompanhamentos",
            ),
            linhas.map { it.nome to it.detalhe },
        )
        val feijao = linhas.single { it.nome == "Feijão" }
        assertFalse(feijao.ligado)
        assertEquals("ACABOU · só hoje, volta às 6h", feijao.alerta)
        val bife = linhas.single { it.nome == "Bife" }
        assertFalse(bife.ligado)
        assertEquals("ACABOU · até você religar", bife.alerta)
        assertNull(linhas.single { it.nome == "Arroz" }.alerta)

        // Pizza nova: borda desligada (e sem vemTudo) não entra; tamanhos também não entram.
        val (cp, pId) = novoDoQuadro(marmita(), "c", Quadro.PIZZA, novoId = ids("p"))
        assertEquals(listOf("Calabresa", "Muçarela"), oQueAcabaNoItem(cp, pId, SEXTA).map { it.nome })

        // Item simples ou desconhecido devolve lista vazia.
        assertEquals(emptyList<LinhaDaOpcao>(), oQueAcabaNoItem(esfirras(), "carne", SEXTA))
        assertEquals(emptyList<LinhaDaOpcao>(), oQueAcabaNoItem(esfirras(), "nao-existe", SEXTA))
    }

    @Test fun bebidaSegueOrdemDeDestinoComBebidasPrincipalEAberto() {
        val base = CardapioDaCasa(
            cardapios = listOf(
                Cardapio("alm", "Almoço", TipoCardapio.PRINCIPAL, ordem = 0),
                Cardapio("sob", "Sobremesas", TipoCardapio.ACOMPANHANTE, ordem = 1),
                Cardapio("beb-p", "Bebidas da noite", TipoCardapio.PRINCIPAL, ordem = 2),
                Cardapio("beb-a", "Bebidas geladas", TipoCardapio.ACOMPANHANTE, ordem = 3),
            ),
            categorias = listOf(
                Categoria("cat-alm", "alm", "Pratos", ordem = 0),
                Categoria("cat-sob", "sob", "Sobremesas", ordem = 1),
                Categoria("cat-beb-p", "beb-p", "Bebidas", ordem = 2),
                Categoria("cat-beb-a", "beb-a", "Bebidas", ordem = 3),
            ),
        )
        fun cardapioDoItem(c: CardapioDaCasa, itemId: String): String {
            val catId = c.itens.single { it.id == itemId }.categoriaId
            return c.categorias.single { it.id == catId }.cardapioId
        }

        // (1) Aberto é ACOMPANHANTE ativo (mesmo sem "bebida" no nome) -> vai nele.
        assertEquals("Sobremesas", cardapioDoQuadro(base, "sob", Quadro.BEBIDA))
        val (emSob, idSob) = novoDoQuadro(base, "sob", Quadro.BEBIDA, novoId = ids("s"))
        assertEquals("sob", cardapioDoItem(emSob, idSob))
        assertEquals(base.cardapios.size, emSob.cardapios.size)

        // (1) Aberto é PRINCIPAL ativo com "bebida" no nome -> vai nele, mesmo havendo acompanhante "Bebidas".
        assertEquals("Bebidas da noite", cardapioDoQuadro(base, "beb-p", Quadro.BEBIDA))
        val (emBebP, idBebP) = novoDoQuadro(base, "beb-p", Quadro.BEBIDA, novoId = ids("bp"))
        assertEquals("beb-p", cardapioDoItem(emBebP, idBebP))

        // (2) Aberto é PRINCIPAL sem "bebida" -> prefere ACOMPANHANTE ativo com "bebida" antes do PRINCIPAL com "bebida".
        assertEquals("Bebidas geladas", cardapioDoQuadro(base, "alm", Quadro.BEBIDA))
        val (emBebA, idBebA) = novoDoQuadro(base, "alm", Quadro.BEBIDA, novoId = ids("ba"))
        assertEquals("beb-a", cardapioDoItem(emBebA, idBebA))

        // (3) Sem ACOMPANHANTE com "bebida", prefere PRINCIPAL ativo com "bebida" antes de ACOMPANHANTE sem "bebida", sem criar outro.
        val soBebidasPrincipal = base.copy(
            cardapios = base.cardapios.filterNot { it.id == "beb-a" },
            categorias = base.categorias.filterNot { it.cardapioId == "beb-a" },
        )
        assertEquals("Bebidas da noite", cardapioDoQuadro(soBebidasPrincipal, "alm", Quadro.BEBIDA))
        val (emPrincipal, idPrincipal) = novoDoQuadro(soBebidasPrincipal, "alm", Quadro.BEBIDA, novoId = ids("pr"))
        assertEquals("beb-p", cardapioDoItem(emPrincipal, idPrincipal))
        assertEquals(soBebidasPrincipal.cardapios.size, emPrincipal.cardapios.size)
        assertEquals(emptyList<Problema>(), conferir(emPrincipal))

        // (4) Sem cardápio ativo com "bebida" (inativo é ignorado) -> vai ao primeiro ACOMPANHANTE ativo.
        val bebidasDesligadas = base.copy(
            cardapios = base.cardapios.map { if (it.id == "beb-p" || it.id == "beb-a") it.copy(ativo = false) else it },
        )
        assertEquals("Sobremesas", cardapioDoQuadro(bebidasDesligadas, "alm", Quadro.BEBIDA))
        val (noPrimeiroAcomp, idAcomp) = novoDoQuadro(bebidasDesligadas, "alm", Quadro.BEBIDA, novoId = ids("ac"))
        assertEquals("sob", cardapioDoItem(noPrimeiroAcomp, idAcomp))
        assertEquals(bebidasDesligadas.cardapios.size, noPrimeiroAcomp.cardapios.size)
    }

    @Test fun faltaPrecoNoItemAceitaZeroComEscolhaObrigatoriaPaga() {
        val base = CardapioDaCasa(
            cardapios = listOf(Cardapio("c", "Lanches")),
            categorias = listOf(Categoria("cat", "c", "Lanches")),
            itens = listOf(Item("it", "cat", "Monte seu açaí", ondeFicaOPreco = OndeFicaOPreco.ITEM, precoCents = 0L)),
            etapas = listOf(Etapa("et", "it", TipoEtapa.ESCOLHA, "copo", Limite(1, 1))),
            opcoes = listOf(
                OpcaoDaEtapa("o1", "et", "c1", precoCents = 1_200L, ordem = 0),
                OpcaoDaEtapa("o2", "et", "c2", precoCents = 1_600L, ordem = 1),
            ),
            lista = listOf(OpcaoDaCasa("c1", "300 ml"), OpcaoDaCasa("c2", "500 ml")),
        )

        // Item a 0 com escolha obrigatória toda paga: válido.
        assertFalse(faltaPrecoNoItem(base, "it"))
        // Item sem preço (null): falta preço mesmo com escolha paga.
        assertTrue(faltaPrecoNoItem(base.item("it") { it.copy(precoCents = null) }, "it"))
        // Item a 0 com etapa opcional: falta preço.
        assertTrue(faltaPrecoNoItem(base.etapa("et") { it.copy(limite = Limite(0, 1)) }, "it"))
        // Item a 0 com opção grátis na obrigatória: falta preço.
        assertTrue(faltaPrecoNoItem(base.opcao("o1") { it.copy(precoCents = 0L) }, "it"))
        // Item a 0 sem nenhuma etapa: falta preço.
        assertTrue(faltaPrecoNoItem(base.copy(etapas = emptyList(), opcoes = emptyList()), "it"))
        // Item a 0 com obrigatória paga por tamanho (todos > 0): válido.
        val porTamanho = base.copy(
            opcoes = base.opcoes.map { it.copy(precoCents = null, precoPorTamanho = mapOf("t1" to 1_200L)) },
        )
        assertFalse(faltaPrecoNoItem(porTamanho, "it"))
        // Item com preço positivo, item por tamanho e item inexistente: não falta preço no item.
        assertFalse(faltaPrecoNoItem(base.item("it") { it.copy(precoCents = 1_500L) }, "it"))
        assertFalse(faltaPrecoNoItem(marmita(), "marmita"))
        assertFalse(faltaPrecoNoItem(base, "nao-existe"))
    }

    @Test fun opcaoSemPrecoReconheceUnicoEPorTamanho() {
        val base = marmita().copy(
            opcoes = marmita().opcoes.map { op ->
                when (op.id) {
                    "mis.frango" -> op.copy(precoCents = null, precoPorTamanho = emptyMap())
                    "mis.bife" -> op.copy(precoCents = null, precoPorTamanho = mapOf("tam.p" to 500L))
                    "aco.arroz" -> op.copy(precoCents = 0L)
                    "aco.feijao" -> op.copy(precoCents = null, ativa = false)
                    else -> op
                }
            },
        )
        assertTrue(opcaoSemPreco(base, "mis.frango"))
        assertTrue(opcaoSemPreco(base, "mis.frango", "tam.p"))
        assertFalse(opcaoSemPreco(base, "aco.arroz"))
        assertFalse(opcaoSemPreco(base, "aco.arroz", "tam.p"))
        assertFalse(opcaoSemPreco(base, "mis.bife"))
        assertFalse(opcaoSemPreco(base, "mis.bife", "tam.p"))
        assertTrue(opcaoSemPreco(base, "mis.bife", "tam.g"))
        assertFalse(opcaoSemPreco(base, "aco.feijao"))
        assertFalse(opcaoSemPreco(base, "nao-existe"))
    }
}
