package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Voltar" numerado (última opção) e escrito ("voltar"/"volta") na montagem e no fechamento. */
class VoltarTest {
    private fun Conversa.clicaVoltar(): Conversa = diz(numero("Voltar"))

    // ---- Presença e posição do Voltar em cada tela numerada da montagem

    @Test fun todaTelaNumeradaDaMontagemTemVoltarComoUltimoNumero() {
        // ETAPA escolha única obrigatória (tamanho)
        val tam = Conversa(marmita()).comeca().escolhe("Marmita")
        assertEquals("Voltar", tam.opcoes.last()); assertEquals(VOLTAR, tam.m.mostrados.last())

        // ETAPA escolha múltipla obrigatória (sabores)
        val sab = Conversa(pizza()).comeca().escolhe("Pizza").escolhe("Grande")
        assertEquals("Voltar", sab.opcoes.last()); assertEquals(VOLTAR, sab.m.mostrados.last())

        // ETAPA opcional de escolha única (borda): Sem borda e depois Voltar
        val bor = Conversa(pizza()).comeca().escolhe("Pizza").escolhe("Grande").escolhe("Calabresa")
        assertEquals(listOf("Sem borda", "Voltar"), bor.opcoes.takeLast(2))

        // ETAPA opcional múltipla (acompanhamentos): Nenhum -> Voltar; com marca: Pronto -> Escolher de novo -> Voltar
        val aco = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango")
        assertEquals(listOf("Nenhum", "Voltar"), aco.opcoes.takeLast(2))
        aco.diz("1")
        assertEquals(listOf("Pronto, pode seguir", "Escolher de novo", "Voltar"), aco.opcoes.takeLast(3))

        // ETAPA antes do mínimo: Escolher de novo -> Voltar
        val min2 = Conversa(marmita().etapa("aco") { it.copy(limite = Limite(2, 3)) }).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1")
        assertEquals(listOf("Escolher de novo", "Voltar"), min2.opcoes.takeLast(2))

        // ETAPA paginada (> 10 opções, escolha única): Voltar por último em todas as páginas
        val doze = CardapioDaCasa(
            listOf(Cardapio("c", "Pratos")), listOf(Categoria("cat", "c", "Pratos")),
            listOf(Item("p1", "cat", "Prato", precoCents = 1_500)),
            listOf(Etapa("mol", "p1", TipoEtapa.ESCOLHA, "molho", Limite(0, 1))),
            (1..12).map { OpcaoDaEtapa("mol.$it", "mol", "m$it", 0, ordem = it) },
            (1..12).map { OpcaoDaCasa("m$it", "Molho $it") },
        )
        val pag = Conversa(doze).comeca().escolhe("Prato")
        assertEquals(listOf("Ver mais", "Sem molho", "Voltar"), pag.opcoes.takeLast(3))
        pag.escolhe("Ver mais")
        assertEquals(listOf("Ver os anteriores", "Sem molho", "Voltar"), pag.opcoes.takeLast(3))
        pag.clicaVoltar(); assertEquals("volta da página 2 à lista de itens", Tela.ITENS, pag.m.tela)

        // COMO_QUER e INGREDIENTES (do rascunho)
        val xis = Conversa(hamburguer()).comeca().escolhe("X-salada")
        assertEquals("Voltar", xis.opcoes.last())
        xis.escolhe("Tirar ingrediente")
        assertEquals(listOf("Não tirar nada", "Voltar"), xis.opcoes.takeLast(2))
        xis.diz("1")
        assertEquals(listOf("Pronto, pode seguir", "Escolher de novo", "Voltar"), xis.opcoes.takeLast(3))

        // IDADE (de VARIOS e de ETAPA)
        val idadeBeb = Conversa(marmita().comBebidas()).comeca().escolhe("Bebidas").escolhe("Cerveja")
        assertEquals(listOf("Tenho 18 anos ou mais", "Tenho menos de 18", "Voltar"), idadeBeb.opcoes)
        val idadeChope = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Colocar bebida").escolhe("Chope")
        assertEquals(listOf("Tenho 18 anos ou mais", "Tenho menos de 18", "Voltar"), idadeChope.opcoes)
    }

    // ---- Ida e volta pelas etapas

    @Test fun voltarDesfazUmaEtapaPorVezSemMexerNasDeAntes() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango")
        assertEquals("aco", c.m.etapaId)
        c.clicaVoltar()
        assertEquals("mis", c.m.etapaId); assertTrue(c.refeita)
        assertEquals("tamanho fica intacto", listOf("tam.m"), c.m.rascunho!!.escolhas.porEtapa["tam"])
        assertNull("mistura descartada", c.m.rascunho!!.escolhas.porEtapa["mis"])

        c.clicaVoltar()
        assertEquals("tam", c.m.etapaId); assertTrue(c.refeita)
        assertTrue(c.m.rascunho!!.escolhas.porEtapa.isEmpty())

        c.clicaVoltar()
        assertEquals("primeira pergunta volta à lista de itens", Tela.ITENS, c.m.tela); assertTrue(c.refeita); assertNull(c.m.rascunho)

        // Refaz com outro tamanho e outras escolhas
        c.escolhe("Marmita").escolhe("G").escolhe("Bife", "Frango").escolhe("Salada")
        assertEquals(Tela.CARRINHO, c.m.tela); assertEquals(2_700L, c.total)
    }

    @Test fun etapaPuladaNaoContaAoVoltar() {
        val comPulada = marmita().let { base ->
            base.copy(
                etapas = base.etapas.map { if (it.ordem >= 1) it.copy(ordem = it.ordem + 1) else it } +
                    Etapa("mol", "marmita", TipoEtapa.ESCOLHA, "molho", Limite(0, 1), ordem = 1),
                opcoes = base.opcoes + OpcaoDaEtapa("mol.pimenta", "mol", "pimenta", 0),
                lista = base.lista + OpcaoDaCasa("pimenta", "Pimenta", acabou = Acabou(null)),
            )
        }
        val c = Conversa(comPulada).comeca().escolhe("Marmita").escolhe("M")
        assertEquals("molho opcional vazio foi pulado", "mis", c.m.etapaId)
        c.clicaVoltar()
        assertEquals("volta para o tamanho, pulando o molho que não foi perguntado", "tam", c.m.etapaId)
    }

    @Test fun voltarNoMeioDoUmPorVezVoltaAEtapaAnterior() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G").diz("1")
        assertEquals("mis", c.m.etapaId); assertEquals(listOf("mis.bife"), c.m.marcados)
        c.clicaVoltar()
        assertEquals("com marcas na etapa, Voltar vai à etapa anterior", "tam", c.m.etapaId)
        assertTrue(c.m.marcados.isEmpty()); assertTrue(c.m.rascunho!!.escolhas.porEtapa.isEmpty())

        // Na 3ª etapa com marca: volta à 2ª mantendo a 1ª
        c.escolhe("G").escolhe("Bife", "Frango").diz("1")
        assertEquals("aco", c.m.etapaId); assertEquals(listOf("aco.arroz"), c.m.marcados)
        c.clicaVoltar()
        assertEquals("mis", c.m.etapaId); assertTrue(c.m.marcados.isEmpty())
        assertEquals(listOf("tam.g"), c.m.rascunho!!.escolhas.porEtapa["tam"])
    }

    @Test fun voltarNoProdutoProntoAdicionaisEIngredientes() {
        val c = Conversa(hamburguer()).comeca().escolhe("X-salada")
        assertEquals(Tela.COMO_QUER, c.m.tela)
        c.clicaVoltar(); assertEquals(Tela.ITENS, c.m.tela); assertNull(c.m.rascunho)

        // Subtela de adicional com marca volta a COMO_QUER descartando a marca
        c.escolhe("X-salada").escolhe("Colocar adicionais").diz("1")
        assertEquals("adi", c.m.etapaId); assertEquals(listOf("adi.bacon"), c.m.marcados)
        c.clicaVoltar()
        assertEquals(Tela.COMO_QUER, c.m.tela); assertTrue(c.m.marcados.isEmpty()); assertTrue(c.m.rascunho!!.escolhas.porEtapa.isEmpty())

        // Adicional já confirmado fica se ele entrar em Tirar ingrediente e clicar Voltar
        c.escolhe("Colocar adicionais").diz("1").pronto()
        assertEquals(Tela.COMO_QUER, c.m.tela)
        c.escolhe("Tirar ingrediente").diz("1").clicaVoltar()
        assertEquals(Tela.COMO_QUER, c.m.tela)
        assertEquals("adicional anterior continua lá", listOf("adi.bacon"), c.m.rascunho!!.escolhas.porEtapa["adi"])
        assertTrue("marca de ingrediente descartada", c.m.rascunho!!.escolhas.semIngredientes.isEmpty())
        // Voltar em COMO_QUER (sem etapa obrigatória antes) volta à lista de itens
        c.clicaVoltar(); assertEquals(Tela.ITENS, c.m.tela)

        // Com etapa obrigatória antes de COMO_QUER: COMO_QUER -> Voltar -> reabre a etapa obrigatória
        val comPonto = Conversa(hamburguer().etapa("ponto") { it.copy(ativa = true) }).comeca().escolhe("X-salada")
        assertEquals("ponto", comPonto.m.etapaId)
        comPonto.diz("1"); assertEquals(Tela.COMO_QUER, comPonto.m.tela)
        comPonto.clicaVoltar(); assertEquals("ponto", comPonto.m.etapaId)
        comPonto.clicaVoltar(); assertEquals(Tela.ITENS, comPonto.m.tela)
    }

    @Test fun desistirDeMudarOAdicionalMantemOQueJaEstavaConfirmado() {
        val c = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Colocar adicionais").diz("1").pronto()
        assertTrue(c.texto, "30,00" in c.texto)
        c.escolhe("Mudar adicionais").diz(c.numero("Ovo")).clicaVoltar()
        assertEquals(Tela.COMO_QUER, c.m.tela)
        assertEquals("fica só o bacon", listOf("adi.bacon"), c.m.rascunho!!.escolhas.porEtapa["adi"])
        assertTrue(c.texto, "30,00" in c.texto)
        c.diz("1"); assertEquals("entra com o bacon e o preço dele", 3_000L, c.total)

        // Escolha única, passando pela tela de idade: o suco de antes volta, e o chope não entra
        val b = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Colocar bebida").escolhe("Suco")
        b.escolhe("Mudar bebida").clicaVoltar()
        assertEquals(listOf("beb.suco"), b.m.rascunho!!.escolhas.porEtapa["beb"])
        b.escolhe("Mudar bebida").escolhe("Chope"); assertEquals(Tela.IDADE, b.m.tela)
        b.clicaVoltar(); assertEquals("beb", b.m.etapaId)
        b.clicaVoltar(); assertEquals(Tela.COMO_QUER, b.m.tela)
        assertEquals(listOf("beb.suco"), b.m.rascunho!!.escolhas.porEtapa["beb"]); assertNull(b.m.maiorDeIdade)

        // Quem mudou de verdade não vê o antigo voltar
        b.escolhe("Mudar bebida").escolhe("Sem").escolhe("Colocar bebida").clicaVoltar()
        assertTrue(b.m.rascunho!!.escolhas.porEtapa["beb"].isNullOrEmpty())
    }

    @Test fun menorDeIdadeConsegueVoltarDaBebida() {
        val c = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Colocar bebida").escolhe("Chope")
        assertEquals(Tela.IDADE, c.m.tela)
        c.escolhe("Tenho menos"); assertEquals("beb", c.m.etapaId)
        c.clicaVoltar()
        assertEquals(Tela.COMO_QUER, c.m.tela); assertEquals(false, c.m.maiorDeIdade)
        c.diz("1"); assertEquals("sem bebida", 2_500L, c.total)
    }

    @Test fun voltarDaPerguntaRefeitaNaoApagaAEtapaSeguinte() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango")
        c.muda { it.acabou("frango") }.diz("1 2 3")
        assertEquals("a mistura que acabou é perguntada de novo", "mis", c.m.etapaId)
        c.clicaVoltar(); assertEquals("tam", c.m.etapaId)
        c.escolhe("M"); assertEquals("mis", c.m.etapaId)
        c.escolhe("Bife")
        assertEquals("os acompanhamentos continuam", 3, c.carrinho.single().escolhas.porEtapa["aco"]!!.size)
    }

    // ---- Tela de idade

    @Test fun voltarNaTelaDeIdadeNuncaGravaDezoitoMais() {
        // 1) Vindo de VARIOS (Bebidas)
        val v = Conversa(marmita().comBebidas()).comeca().escolhe("Bebidas").escolhe("Cerveja")
        assertEquals(Tela.IDADE, v.m.tela)
        v.clicaVoltar()
        assertEquals(Tela.VARIOS, v.m.tela); assertNull(v.m.maiorDeIdade); assertTrue(v.m.escolhidos.isEmpty()); assertTrue(v.carrinho.isEmpty())

        // 2) Vindo de etapa com opção alcoólica (Chope no combo)
        val combo = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Colocar bebida").escolhe("Chope")
        assertEquals(Tela.IDADE, combo.m.tela)
        combo.clicaVoltar()
        assertEquals("reabre a etapa da bebida", Tela.ETAPA, combo.m.tela); assertEquals("beb", combo.m.etapaId); assertNull(combo.m.maiorDeIdade)
        combo.escolhe("Suco").escolhe("Pronto")
        assertEquals("escolheu suco: entrou sem perguntar idade", 3_200L, combo.total); assertNull(combo.m.maiorDeIdade)

        // 3) Item alcoólico em categoria comum (ITENS)
        val catNormal = marmita().item("marmita") { it.copy(alcool = true) }
        val item = Conversa(catNormal).comeca().escolhe("Marmita")
        assertEquals(Tela.IDADE, item.m.tela)
        item.clicaVoltar()
        assertEquals(Tela.ITENS, item.m.tela); assertNull(item.m.maiorDeIdade); assertNull(item.m.rascunho)
    }

    // ---- "voltar" e "volta" escritos (inclusive em telas sem número e em estado legado)

    @Test fun voltarEscritoFuncionaEmTodasAsTelas() {
        for (palavra in listOf("voltar", "volta", "Voltar!")) {
            val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango")
            assertEquals(palavra, "mis", c.diz(palavra).m.etapaId)
            assertEquals(palavra, "tam", c.diz(palavra).m.etapaId)
            assertEquals(palavra, Tela.ITENS, c.diz(palavra).m.tela)
        }
        // COMO_QUER, INGREDIENTES e IDADE
        val xis = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Tirar ingrediente")
        assertEquals(Tela.COMO_QUER, xis.diz("volta").m.tela)
        assertEquals(Tela.ITENS, xis.diz("voltar").m.tela)
        val idade = Conversa(marmita().comBebidas()).comeca().escolhe("Bebidas").escolhe("Cerveja")
        assertEquals(Tela.VARIOS, idade.diz("volta").m.tela); assertNull(idade.m.maiorDeIdade)

        // QUANTAS (sem opção numerada) volta para VARIOS
        val q = Conversa(esfirras()).comeca().escolhe("Carne", "Queijo")
        assertEquals(Tela.QUANTAS, q.m.tela)
        q.diz("voltar"); assertEquals(Tela.VARIOS, q.m.tela); assertTrue(q.m.escolhidos.isEmpty())

        // QUANTIDADE, QUAL_LINHA, QUAL_ETAPA (pelo carrinho) voltam ao carrinho intacto
        val car = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1").pronto()
        car.escolhe("Mudar quantidade"); assertEquals(Tela.QUANTIDADE, car.m.tela)
        car.diz("volta"); assertEquals(Tela.CARRINHO, car.m.tela); assertEquals(1, car.carrinho.single().quantidade)
        car.escolhe("Repetir com mudança"); assertEquals(Tela.QUAL_ETAPA, car.m.tela)
        car.diz("voltar"); assertEquals(Tela.CARRINHO, car.m.tela); assertEquals(1, car.carrinho.size)

        // Estado legado (sem `perguntadas` e sem VOLTAR em `mostrados`): "voltar" escrito ainda volta à etapa anterior
        val legado = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango")
        legado.m = legado.m.copy(
            mostrados = legado.m.mostrados.filterNot { it == VOLTAR },
            rascunho = legado.m.rascunho!!.copy(perguntadas = emptyList()),
        )
        assertEquals("mis", legado.diz("voltar").m.etapaId)
    }

    // ---- Ida e volta pelos 15 modelos de casa

    @Test fun idaEVoltaEmTodosOsQuinzeModelos() {
        var itensTestados = 0; var voltas = 0
        for (modelo in MODELOS) {
            var n = 0
            val c = montar(setOf(modelo.id)) { "id${n++}" }.comTodosOsPrecos()
            if (c.itens.isEmpty()) continue
            for (item in c.itens) {
                val conversa = Conversa(c).comeca()
                val categoria = c.categorias.first { it.id == item.categoriaId }
                if (conversa.m.tela == Tela.INICIO) conversa.diz(conversa.numero(categoria.nome))
                if (conversa.m.tela == Tela.ITENS || conversa.m.tela == Tela.VARIOS) conversa.diz(conversa.numero(item.nome))
                if (conversa.m.tela == Tela.IDADE) conversa.diz("1")
                if (conversa.m.tela != Tela.ETAPA && conversa.m.tela != Tela.COMO_QUER) continue
                itensTestados++
                // Avança até a última pergunta antes de fechar o item, guardando o caminho perguntado.
                val caminho = mutableListOf<Pair<Tela, String?>>()
                while (conversa.m.tela == Tela.ETAPA || conversa.m.tela == Tela.COMO_QUER) {
                    assertTrue("${modelo.nome}/${item.nome}: ${conversa.texto.length}", conversa.texto.length <= MAX_MENSAGEM)
                    assertEquals("${modelo.nome}/${item.nome}", "Voltar", conversa.opcoes.last())
                    caminho += conversa.m.tela to conversa.m.etapaId
                    // No COMO_QUER não fecha ainda: testa voltar a partir dele.
                    if (conversa.m.tela == Tela.COMO_QUER) break
                    // Se só falta responder esta etapa para cair no carrinho, para aqui e volta tudo!
                    val tentativa = Conversa(c).apply { m = conversa.m; passo = conversa.passo }
                    val prox = if (tentativa.m.limite.min == 0) "${tentativa.m.mostrados.indexOf(NENHUM) + 1}" else (1..tentativa.m.limite.min).joinToString(" ")
                    tentativa.diz(prox).pronto()
                    if (tentativa.m.tela == Tela.CARRINHO) break
                    conversa.diz(prox).pronto()
                }
                // Volta uma a uma pelo número de Voltar, conferindo que reabre exatamente as etapas perguntadas.
                for (i in caminho.lastIndex - 1 downTo 0) {
                    conversa.clicaVoltar(); voltas++
                    assertTrue("${modelo.nome}/${item.nome}: ${conversa.texto.length}", conversa.texto.length <= MAX_MENSAGEM)
                    assertEquals("${modelo.nome}/${item.nome} passo $i", caminho[i], conversa.m.tela to conversa.m.etapaId)
                }
                // Mais um Voltar sai do item sem pôr nada no carrinho.
                conversa.clicaVoltar(); voltas++
                assertTrue("${modelo.nome}/${item.nome} não entra no carrinho", conversa.carrinho.isEmpty())
                assertNull("${modelo.nome}/${item.nome} limpa rascunho", conversa.m.rascunho)
                assertTrue("${modelo.nome}/${item.nome} volta à lista", conversa.m.tela in setOf(Tela.INICIO, Tela.CATEGORIAS, Tela.ITENS))
            }
        }
        assertTrue("precisa testar muitos itens e voltas: itens=$itensTestados voltas=$voltas", itensTestados >= 20 && voltas >= 35)
    }

    // ---- Modo "tudo junto" e balões picados (`cabeNaResposta`, `respostaAberta`, `entende`)

    @Test fun modoTudoJuntoEBaloesPicados() {
        val c = Conversa(marmita(), umPorVez = false).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango")
        val numNenhum = c.numero("Nenhum"); val numVoltar = c.numero("Voltar")
        // Voltar junto de outro número não desmancha nem escolhe
        c.diz("1 $numVoltar"); assertEquals(MotivoRuim.FORA_DA_LISTA, c.motivo); assertEquals("aco", c.m.etapaId)
        // Nenhum junto de outro número continua recusado (sem depender de Nenhum ser o último)
        c.diz("1 $numNenhum"); assertEquals(MotivoRuim.NENHUM_COM_OUTROS, c.motivo); assertEquals("aco", c.m.etapaId)
        // cabeNaResposta e respostaAberta nunca colam Voltar nem Nenhum a balões anteriores
        val pedido = Pedido(montagem = c.m)
        assertTrue(respostaAberta(pedido, listOf("1"), umPorVez = false, entendeu = true))
        assertFalse(respostaAberta(pedido, listOf(numVoltar), umPorVez = false, entendeu = true))
        assertFalse(respostaAberta(pedido, listOf("voltar"), umPorVez = false, entendeu = true))
        assertTrue(cabeNaResposta(pedido, listOf("1"), "2"))
        assertFalse(cabeNaResposta(pedido, listOf("1"), numVoltar))
        assertFalse(cabeNaResposta(pedido, listOf("1"), numNenhum))
        assertFalse(cabeNaResposta(pedido, listOf("1"), "voltar"))
        // entende aceita número de Voltar, "voltar" e "volta"
        assertTrue(entende(pedido, numVoltar))
        assertTrue(entende(pedido, "voltar"))
        assertTrue(entende(pedido, "volta"))
        // Voltar sozinho funciona no modo tudo junto
        c.diz(numVoltar); assertEquals("mis", c.m.etapaId)

        // Em "um por vez" com Escolher de novo no penúltimo lugar: entende continua reconhecendo os dois
        val um = Conversa(marmita(), umPorVez = true).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1")
        val pUm = Pedido(montagem = um.m)
        assertTrue("Escolher de novo (penúltimo)", entende(pUm, um.numero("Escolher de novo")))
        assertTrue("Voltar (último)", entende(pUm, um.numero("Voltar")))
        assertFalse("fora da lista", entende(pUm, "${um.opcoes.size + 1}"))

        // Tela de idade continua recusando tudo antes de ser lida
        val idade = Conversa(marmita().comBebidas()).comeca().escolhe("Bebidas").escolhe("Cerveja")
        assertFalse(entende(Pedido(montagem = idade.m), idade.numero("Voltar")))
        assertFalse(entende(Pedido(montagem = idade.m), "voltar"))

        // QUANTAS não cola "voltar"
        val quantas = Conversa(esfirras()).comeca().escolhe("Carne", "Queijo")
        assertFalse(cabeNaResposta(Pedido(montagem = quantas.m), listOf("2"), "voltar"))
    }

    // ---- Número velho e mudança na lista

    @Test fun numeroVelhoNaoViraOutraCoisaQuandoAListaMuda() {
        // Frango acabou depois de a lista sair: o número "3" que o cliente leu como Voltar continua sendo Voltar
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M")
        val numVoltar = c.numero("Voltar"); assertEquals("3", numVoltar)
        c.muda { it.acabou("frango") }.diz(numVoltar)
        assertEquals("tam", c.m.etapaId); assertTrue(c.refeita)

        // Nome da opção trocou: clicar Voltar volta direto, sem travar em "A casa mudou agora"
        val d = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M")
        val numFrango = d.numero("Frango"); val numVoltarD = d.numero("Voltar")
        d.muda { it.daCasa("frango") { o -> o.copy(nome = "Carne assada") } }.diz(numVoltarD)
        assertEquals("tam", d.m.etapaId); assertEquals("", d.avisos)

        // Já clicar na opção que mudou de nome continua sendo barrado por `lidos`
        val e = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M")
        e.muda { it.daCasa("frango") { o -> o.copy(nome = "Carne assada") } }.diz(numFrango)
        assertEquals("mis", e.m.etapaId); assertTrue(e.avisos, e.avisos.startsWith("A casa mudou agora:"))
    }

    // ---- Carrinho intacto em mudança, ingredientes, reconferir e repetir pedido

    @Test fun carrinhoIntactoEmRepetirComMudancaEIngredientes() {
        // 1) Repetir com mudança (3 etapas): voltar da 1ª vai a QUAL_ETAPA; da 2ª reabre a 1ª
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G").escolhe("Bife", "Frango").diz("1 2").pronto()
        val original = c.carrinho
        c.escolhe("Repetir com mudança").escolhe("Tamanho")
        c.clicaVoltar()
        assertEquals(Tela.QUAL_ETAPA, c.m.tela); assertEquals(original, c.carrinho)
        c.escolhe("Tamanho").escolhe("M"); assertEquals("mis", c.m.etapaId)
        c.clicaVoltar()
        assertEquals("reabre Tamanho", "tam", c.m.etapaId); assertEquals(original, c.carrinho)
        c.escolhe("G"); assertEquals("as 2 misturas originais voltam a caber", 2, c.carrinho.size); assertEquals(original.single(), c.carrinho[0])

        // 2) Repetir com mudança em item com 1 etapa só (pula QUAL_ETAPA): volta direto ao CARRINHO
        val umaEtapa = marmita().let { it.copy(etapas = it.etapas.take(1)) }
        val u = Conversa(umaEtapa).comeca().escolhe("Marmita").escolhe("M")
        val linhaU = u.carrinho
        u.escolhe("Repetir com mudança"); assertEquals("tam", u.m.etapaId)
        u.clicaVoltar(); assertEquals(Tela.CARRINHO, u.m.tela); assertEquals(linhaU, u.carrinho)

        // 3) Tirar ingrediente pelo carrinho (1 linha e 2 linhas): voltar nunca muda nem perde linha
        // Dois retiráveis no bife: com um só, tirar já fecha a pergunta e não há de onde voltar.
        val bifeComOvo = marmita().let { c -> c.copy(lista = c.lista.map { if (it.id == "bife") it.copy(retiraveis = listOf(CEBOLA, Ingrediente("ovo", "Ovo"))) else it }) }
        val ing = Conversa(bifeComOvo).comeca().escolhe("Marmita").escolhe("M").escolhe("Bife").escolhe("Nenhum")
        val antesIng = ing.carrinho
        ing.escolhe("Tirar ingrediente").diz("1").clicaVoltar()
        assertEquals(Tela.CARRINHO, ing.m.tela); assertEquals(antesIng, ing.carrinho)
        // 2 linhas com retirável: passa por QUAL_LINHA e volta a QUAL_LINHA
        ing.escolhe("Repetir com mudança").escolhe("Tamanho").escolhe("G")
        assertEquals(2, ing.carrinho.size); val duasLinhas = ing.carrinho
        ing.escolhe("Tirar ingrediente"); assertEquals(Tela.QUAL_LINHA, ing.m.tela)
        ing.diz("1"); assertEquals(Tela.INGREDIENTES, ing.m.tela)
        ing.diz("1").clicaVoltar(); assertEquals(Tela.QUAL_LINHA, ing.m.tela); assertEquals(duasLinhas, ing.carrinho)
        ing.diz("voltar"); assertEquals(Tela.CARRINHO, ing.m.tela); assertEquals(duasLinhas, ing.carrinho)
    }

    @Test fun carrinhoIntactoNaConferenciaEDeRepetirPedido() {
        // Reconferir: opção acabou -> Voltar devolve o carrinho original inteiro
        val c = Conversa(marmita().comBebidas()).comeca().escolhe("Marmita").escolhe("M").escolhe("Bife").diz("1").pronto()
            .escolhe("Pedir mais").escolhe("Bebidas").escolhe("Água").diz("1")
        val originais = c.carrinho; assertEquals(2, originais.size)
        c.muda { it.acabou("bife") }.confere()
        assertEquals("mis", c.m.etapaId)
        c.clicaVoltar()
        assertEquals(Tela.CARRINHO, c.m.tela); assertNull(c.m.conferencia); assertEquals(originais, c.carrinho)

        // Reconferir: item virou álcool -> tela de idade -> Voltar devolve o carrinho original e não grava idade
        val d = Conversa(marmita().comBebidas()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1").pronto()
            .escolhe("Pedir mais").escolhe("Bebidas").escolhe("Refrigerante").diz("1")
        val origD = d.carrinho
        d.muda { it.item("refri") { i -> i.copy(alcool = true) } }.confere()
        assertEquals(Tela.IDADE, d.m.tela)
        d.clicaVoltar()
        assertEquals(Tela.CARRINHO, d.m.tela); assertNull(d.m.conferencia); assertNull(d.m.maiorDeIdade); assertEquals(origD, d.carrinho)

        // Repetir último pedido com cerveja: Voltar na tela de idade volta ao MenuPrincipal mantendo o carrinho e a idade de antes
        val comCerveja = Conversa(marmita().comBebidas()).comeca().escolhe("Bebidas").escolhe("Cerveja").diz("1").diz("1").carrinho
        val atual = Conversa(marmita().comBebidas()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1").pronto()
        atual.m = atual.m.copy(maiorDeIdade = true)
        val carrinhoAntes = atual.carrinho
        atual.repete(comCerveja); assertEquals(Tela.IDADE, atual.m.tela)
        atual.clicaVoltar()
        assertTrue(atual.passo is Passo.MenuPrincipal); assertNull(atual.m.conferencia)
        assertEquals(carrinhoAntes, atual.carrinho); assertEquals(true, atual.m.maiorDeIdade)
    }

    // ---- Limite de tamanho da mensagem (4.096 letras) com Voltar

    @Test fun piorCasoComProntoEscolherDeNovoEVoltarCabeNaMensagem() {
        fun nome(i: Int, n: Int) = "Nome bem comprido numero $i ".padEnd(n, 'x')
        val sabores = pizza().let { p ->
            p.copy(
                opcoes = p.opcoes.filter { it.etapaId != "sab" } + (1..MAX_SABORES).map {
                    OpcaoDaEtapa("s$it", "sab", "s$it", precoPorTamanho = mapOf("tam.broto" to 99_999L, "tam.grande" to 99_999L), naoMistura = it % 2 == 0, grupo = if (it < 20) nome(1, 60) else nome(2, 60))
                },
                lista = p.lista + (1..MAX_SABORES).map { OpcaoDaCasa("s$it", nome(it, 60)) },
            )
        }
        assertEquals(emptyList<Problema>(), conferir(sabores))
        val s = Conversa(sabores).comeca().dizTudo("1", "2")
        assertEquals("Voltar", s.opcoes.last()); assertTrue("${s.texto.length}", s.texto.length <= MAX_MENSAGEM)
        // Marca 1 sabor que mistura: ganha Montando + Pronto + Escolher de novo + Voltar
        s.diz("${s.opcoes.indexOfFirst { "sozinho" !in it } + 1}")
        assertEquals(listOf("Pronto, pode seguir", "Escolher de novo", "Voltar"), s.opcoes.takeLast(3))
        assertTrue("${s.texto.length}", s.texto.length <= MAX_MENSAGEM)

        val varios = CardapioDaCasa(
            listOf(Cardapio("c", nome(0, 60))),
            listOf(Categoria("cat", "c", nome(0, 60), variosDeUmaVez = true)),
            (1..MAX_VARIOS).map { Item("i$it", "cat", nome(it, 80), precoCents = 99_999, contem = Contem.entries.toSet(), alcool = true) },
        )
        val v = Conversa(varios).comeca().diz((1..MAX_VARIOS).joinToString(" "))
        assertEquals(Tela.IDADE, v.m.tela); assertEquals("Voltar", v.opcoes.last()); assertTrue("${v.texto.length}", v.texto.length <= MAX_MENSAGEM)
    }

    // ---- Fechamento

    @Test fun voltarNasTelasDoFechamento() {
        // IGUAL -> Voltar -> CARRINHO (e ao fechar de novo, IGUAL volta)
        val ig = marmitaPronta(); ig.habitual = Habitual(Recebimento.RETIRADA, Pagamento.PIX)
        ig.faz("Finalizar"); assertEquals(Parte.IGUAL, ig.parte); assertEquals("Voltar", ig.opcoes.last())
        assertTrue(entende(ig.p, "volta")); assertTrue(entende(ig.p, "${ig.opcoes.size}"))
        ig.diz("volta"); assertEquals(Tela.CARRINHO, ig.p.montagem.tela); assertEquals(1, ig.p.montagem.carrinho.size)
        assertEquals(Parte.IGUAL, ig.faz("Finalizar").parte)

        // RECEBER -> Voltar -> CARRINHO
        val rec = marmitaPronta().faz("Finalizar"); assertEquals(Parte.RECEBER, rec.parte)
        rec.faz("Voltar"); assertEquals(Tela.CARRINHO, rec.p.montagem.tela); assertEquals(1, rec.p.montagem.carrinho.size)

        // BAIRRO (com 2 jeitos) -> Voltar -> RECEBER; só entrega -> Voltar -> CARRINHO
        val bai = marmitaPronta().faz("Finalizar", "Entregar"); assertEquals(Parte.BAIRRO, bai.parte)
        bai.faz("Voltar"); assertEquals(Parte.RECEBER, bai.parte)
        val soEnt = marmitaPronta().casa { it.copy(retirada = null) }.faz("Finalizar"); assertEquals(Parte.BAIRRO, soEnt.parte)
        soEnt.faz("Voltar"); assertEquals(Tela.CARRINHO, soEnt.p.montagem.tela)

        // PAGAMENTO (entrega) -> Voltar -> CONFERE_ENDERECO; (retirada) -> RECEBER; (só retirada) -> CARRINHO
        val pagEnt = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo")
        assertEquals(Parte.PAGAMENTO, pagEnt.parte)
        pagEnt.faz("Voltar"); assertEquals(Parte.CONFERE_ENDERECO, pagEnt.parte)
        val pagRet = marmitaPronta().faz("Finalizar", "Retirar"); assertEquals(Parte.PAGAMENTO, pagRet.parte)
        pagRet.faz("Voltar"); assertEquals(Parte.RECEBER, pagRet.parte)
        val soRet = marmitaPronta().casa { it.copy(entrega = null) }.faz("Finalizar"); assertEquals(Parte.PAGAMENTO, soRet.parte)
        soRet.faz("Voltar"); assertEquals(Tela.CARRINHO, soRet.p.montagem.tela)

        // TROCO -> "voltar" escrito -> PAGAMENTO
        val troco = marmitaPronta().faz("Finalizar", "Retirar", "Dinheiro, com")
        assertEquals(Parte.TROCO, troco.parte)
        troco.diz("voltar"); assertEquals(Parte.PAGAMENTO, troco.parte)

        // MUDAR (vindo do RESUMO) -> Voltar -> RESUMO intacto
        val mud = noResumo().faz("Mudar entrega ou pagamento"); assertEquals(Parte.MUDAR, mud.parte)
        mud.faz("Voltar"); assertEquals(Parte.RESUMO, mud.parte); assertEquals(2_700L, mud.diz("1").fechado.totalCents)
    }
}
