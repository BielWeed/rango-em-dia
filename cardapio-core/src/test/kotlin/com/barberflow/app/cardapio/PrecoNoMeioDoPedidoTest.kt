package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Perguntas de preço ("quanto é?") e disponibilidade ("tem?") no meio da montagem do pedido (P84). */
class PrecoNoMeioDoPedidoTest {

    private fun Fechando.guarda(vararg baloes: String): Fechando {
        val antes = p
        diz(*baloes)
        a = guardarAFrase(antes, falar, baloes.toList(), habitual, loja)
        p = a.pedido
        return this
    }

    private fun hamburgueria(comDuplo: Boolean = false): CardapioDaCasa = hamburguer().let { c ->
        val extras = buildList {
            add(Item("xbacon", "cat", "X-Bacon", precoCents = 3_000, ordem = 1))
            if (comDuplo) add(Item("xbacon2", "cat", "X-Bacon duplo", precoCents = 3_800, ordem = 2))
        }
        c.copy(itens = c.itens + extras)
    }

    private fun noCarrinhoDaHamburgueria(c: CardapioDaCasa = hamburgueria()) =
        Fechando(c).comeca().faz("X-salada", "Quero assim mesmo")

    private fun pizzaComBorda(nomeBorda: String = "Catupiry", soNaGrande: Boolean = false): CardapioDaCasa = pizza().let { c ->
        val precos = if (soNaGrande) mapOf("tam.grande" to 800L) else mapOf("tam.broto" to 400L, "tam.grande" to 800L)
        c.copy(
            lista = c.lista + OpcaoDaCasa("catupiry", nomeBorda),
            opcoes = c.opcoes + OpcaoDaEtapa("bor.catupiry", "bor", "catupiry", precoPorTamanho = precos, ordem = 1),
        )
    }

    private fun acaiComCocaEmOutraCategoria(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("c", "Açaí")),
        categorias = listOf(Categoria("cat", "c", "Açaí", ordem = 0), Categoria("beb", "c", "Bebidas", ordem = 1)),
        itens = listOf(
            Item("acai", "cat", "Açaí", ondeFicaOPreco = OndeFicaOPreco.TAMANHO, ordem = 0),
            Item("coca", "beb", "Coca", precoCents = 600, ordem = 0),
        ),
        etapas = listOf(
            Etapa("tam", "acai", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("aco", "acai", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 3), ordem = 1),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("tam.300", "tam", "t300", 1_500, ordem = 0),
            OpcaoDaEtapa("tam.500", "tam", "t500", 1_900, ordem = 1),
            OpcaoDaEtapa("aco.granola", "aco", "granola", 0, ordem = 0),
            OpcaoDaEtapa("aco.banana", "aco", "banana", 0, ordem = 1),
        ),
        lista = listOf(
            OpcaoDaCasa("t300", "300 ml"), OpcaoDaCasa("t500", "500 ml"),
            OpcaoDaCasa("granola", "Granola"), OpcaoDaCasa("banana", "Banana"),
        ),
    )

    private fun acaiComCardapioDeBebidas(vararg nomesCoca: String): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("c", "Açaí"), Cardapio("beb", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 9)),
        categorias = listOf(Categoria("cat", "c", "Açaí"), Categoria("bebidas", "beb", "Bebidas", variosDeUmaVez = true)),
        itens = listOf(Item("acai", "cat", "Açaí", ondeFicaOPreco = OndeFicaOPreco.TAMANHO)) +
            nomesCoca.mapIndexed { i, nome -> Item("coca$i", "bebidas", nome, precoCents = 650L + i * 500L, ordem = i) },
        etapas = listOf(
            Etapa("tam", "acai", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("aco", "acai", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 3), ordem = 1),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("tam.500", "tam", "t500", 1_900, ordem = 0),
            OpcaoDaEtapa("aco.granola", "aco", "granola", 0, ordem = 0),
            OpcaoDaEtapa("aco.banana", "aco", "banana", 0, ordem = 1),
        ),
        lista = listOf(OpcaoDaCasa("t500", "500 ml"), OpcaoDaCasa("granola", "Granola"), OpcaoDaCasa("banana", "Banana")),
    )

    private fun monteSeuAcaiComEtapaObrigatoriaPaga(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("c", "Açaí")),
        categorias = listOf(Categoria("cat", "c", "Açaí")),
        itens = listOf(Item("monte", "cat", "Monte seu açaí", ondeFicaOPreco = OndeFicaOPreco.ITEM, precoCents = 0)),
        etapas = listOf(Etapa("copo", "monte", TipoEtapa.ESCOLHA, "copo", Limite(1, 1), ordem = 0)),
        opcoes = listOf(OpcaoDaEtapa("copo.p", "copo", "p", 1_200, ordem = 0), OpcaoDaEtapa("copo.g", "copo", "g", 1_600, ordem = 1)),
        lista = listOf(OpcaoDaCasa("p", "300 ml"), OpcaoDaCasa("g", "500 ml")),
    )

    // ---- 1. Os três casos do defeito

    @Test fun quantoTaOXBaconNoCarrinhoDaHamburgueria() {
        val c = noCarrinhoDaHamburgueria()
        val opcoesAntes = c.opcoes
        val tituloAntes = c.falar.fala.titulo
        val carrinhoAntes = c.p.montagem.carrinho

        c.guarda("quanto ta o x bacon?")

        assertEquals("X-Bacon: R$ 30,00.", c.avisos)
        assertTrue(c.falar.entendeu)
        assertTrue(c.falar.duvida)
        assertEquals(Tela.CARRINHO, c.p.montagem.tela)
        assertEquals(tituloAntes, c.falar.fala.titulo)
        assertEquals(opcoesAntes, c.opcoes)
        assertEquals(carrinhoAntes, c.p.montagem.carrinho)
        assertEquals("", c.p.observacao)
    }

    @Test fun temBordaDeCatupiryNosSaboresDaPizza() {
        for (nomeNaCasa in listOf("Catupiry", "Borda de catupiry")) {
            for (frase in listOf("tem borda de catupiry?", "vocês têm borda de catupiry?", "tem borda com catupiry?")) {
                val c = Fechando(pizzaComBorda(nomeNaCasa)).comeca().faz("Pizza", "Grande")
                val opcoesAntes = c.opcoes
                val rascunhoAntes = c.p.montagem.rascunho

                c.guarda(frase)

                assertEquals("$nomeNaCasa / $frase", "Tem sim. Essa pergunta vem mais à frente.", c.avisos)
                assertTrue("$nomeNaCasa / $frase", c.falar.entendeu)
                assertTrue("$nomeNaCasa / $frase", c.falar.duvida)
                assertEquals("sab", c.p.montagem.etapaId)
                assertEquals(opcoesAntes, c.opcoes)
                assertEquals(rascunhoAntes, c.p.montagem.rascunho)
                assertTrue(c.p.montagem.carrinho.isEmpty())
                assertEquals("", c.p.observacao)
            }
        }
    }

    @Test fun temCocaNoAcompanhamentoDoAcaiEmOutraCategoria() {
        for (frase in listOf("tem coca?", "vocês têm coca?", "vcs tem coca aí?")) {
            val mesmaCasa = Fechando(acaiComCocaEmOutraCategoria()).comeca().faz("Açaí", "500 ml")
            val opcoesAntes = mesmaCasa.opcoes
            val rascunhoAntes = mesmaCasa.p.montagem.rascunho

            mesmaCasa.guarda(frase)

            assertEquals(frase, "Coca: R$ 6,00.", mesmaCasa.avisos)
            assertTrue(frase, mesmaCasa.falar.entendeu)
            assertTrue(frase, mesmaCasa.falar.duvida)
            assertEquals("aco", mesmaCasa.p.montagem.etapaId)
            assertEquals(opcoesAntes, mesmaCasa.opcoes)
            assertEquals(rascunhoAntes, mesmaCasa.p.montagem.rascunho)
            assertTrue(mesmaCasa.p.montagem.carrinho.isEmpty())
            assertEquals("", mesmaCasa.p.observacao)

            val acompanhante = Fechando(acaiComCardapioDeBebidas("Coca-Cola")).comeca().faz("Açaí", "500 ml").guarda(frase)
            assertEquals("acompanhante $frase", "Coca-Cola: R$ 6,50.", acompanhante.avisos)
            assertTrue("acompanhante $frase", acompanhante.falar.entendeu)
            assertTrue("acompanhante $frase", acompanhante.falar.duvida)
            assertEquals("aco", acompanhante.p.montagem.etapaId)
        }
    }

    // ---- 2. Formas de perguntar preço e grafias do nome

    @Test fun variacoesDePerguntaDePrecoEHifen() {
        val frases = listOf(
            "quanto é o x-bacon?",
            "quanto custa o x bacon?",
            "quanto sai o x-bacon?",
            "quanto tá o x-bacon?",
            "quanto fica o x bacon?",
            "qual o valor do x bacon?",
            "qual é o preço do x-bacon?",
            "qual o preço do xbacon?",
            "o x bacon tá quanto?",
            "oi, quanto custa o x bacon por favor?",
            "tem x-bacon?",
            "vocês têm x bacon?",
            "quanto ta o x bacon",
        )
        for (frase in frases) {
            val c = noCarrinhoDaHamburgueria().diz(frase)
            assertEquals(frase, "X-Bacon: R$ 30,00.", c.avisos)
            assertTrue(frase, c.falar.entendeu)
            assertTrue(frase, c.falar.duvida)
            assertEquals(1, c.p.montagem.carrinho.size)
        }
    }

    // ---- 3. Preço que depende do tamanho, dos sabores ou de etapa obrigatória

    @Test fun precoQueDependeDoTamanhoEDosSabores() {
        val marmitaVariando = marmitaPronta().diz("quanto custa a marmita?")
        assertEquals("Marmita: a partir de R$ 18,00.", marmitaVariando.avisos)
        assertTrue(marmitaVariando.falar.entendeu)
        assertTrue(marmitaVariando.falar.duvida)

        val soTamanhoM = marmitaPronta(marmita().acabou("p", "g")).diz("qual o preço da marmita?")
        assertEquals("Marmita: R$ 22,00.", soTamanhoM.avisos)
        assertTrue(soTamanhoM.falar.entendeu)

        val naPizza = Fechando(pizza()).comeca().faz("Pizza", "Grande").diz("quanto sai a pizza?")
        assertEquals("Pizza: a partir de R$ 28,00.", naPizza.avisos)
        assertTrue(naPizza.falar.entendeu)

        val obrigatoria = Fechando(monteSeuAcaiComEtapaObrigatoriaPaga()).comeca().faz("Monte seu açaí").diz("quanto custa o monte seu açaí?")
        assertEquals("Monte seu açaí: a partir de R$ 12,00.", obrigatoria.avisos)
        assertTrue(obrigatoria.falar.entendeu)
    }

    // ---- 4. Critério "à venda agora" (acabou, dia, inativo, sem preço, horário, álcool)

    @Test fun itemQueAcabouForaDoDiaInativoOuSemPrecoContinuaNaoSei() {
        val cenarios = listOf(
            "acabou" to hamburgueria().item("xbacon") { it.copy(acabou = Acabou(null)) },
            "acabou hoje" to hamburgueria().item("xbacon") { it.copy(acabou = Acabou(SEXTA)) },
            "desligado" to hamburgueria().item("xbacon") { it.copy(ativo = false) },
            "fora do dia" to hamburgueria().item("xbacon") { it.copy(dias = Dias(setOf(1))) },
            "sem preço" to hamburgueria().item("xbacon") { it.copy(precoCents = null) },
        )
        for ((rotulo, cardapio) in cenarios) {
            for (frase in listOf("quanto ta o x bacon?", "tem x bacon?")) {
                val c = noCarrinhoDaHamburgueria(cardapio).diz(frase)
                assertEquals("$rotulo / $frase", TextosDaCasa.NAO_SEI, c.avisos)
                assertFalse("$rotulo / $frase", c.falar.entendeu)
                assertTrue("$rotulo / $frase", c.falar.duvida)
                assertFalse("nunca diz não temos", "não temos" in c.avisos.lowercase())
            }
        }
    }

    @Test fun categoriaInativaContinuaNaoSei() {
        val cardapio = acaiComCocaEmOutraCategoria().let { c ->
            c.copy(categorias = c.categorias.map { if (it.id == "beb") it.copy(ativa = false) else it })
        }
        val c = Fechando(cardapio).comeca().faz("Açaí", "500 ml").diz("tem coca?")
        assertEquals(TextosDaCasa.NAO_SEI, c.avisos)
        assertFalse(c.falar.entendeu)
        assertFalse("não temos" in c.avisos.lowercase())
    }

    @Test fun itemDeCardapioFechadoNestaHoraContinuaNaoSei() {
        val cardapio = marmita().copy(
            cardapios = marmita().cardapios + Cardapio("lan", "Lanches", ordem = 1),
            categorias = marmita().categorias + Categoria("cat-lan", "lan", "Lanches"),
            itens = marmita().itens + Item("xbacon", "cat-lan", "X-Bacon", precoCents = 3_000),
        )
        val turnos = listOf(
            Turno("m5", "c", 5, 360, 360, 1_800),
            Turno("l5", "lan", 5, 1_080, 1_080, 1_380),
        )
        val aoMeioDia = Fechando(cardapio, quando = "2026-12-25T12:00:00", turnos = turnos)
            .comeca().faz("Marmita", "M,", "Frango", "1 2 4")
        for (frase in listOf("quanto ta o x bacon?", "tem x bacon?")) {
            aoMeioDia.diz(frase)
            assertEquals("fechado $frase", TextosDaCasa.NAO_SEI, aoMeioDia.avisos)
            assertFalse("fechado $frase", aoMeioDia.falar.entendeu)
        }

        aoMeioDia.quando = "2026-12-25T19:00:00"
        aoMeioDia.diz("quanto ta o x bacon?")
        assertEquals("X-Bacon: R$ 30,00.", aoMeioDia.avisos)
        assertTrue(aoMeioDia.falar.entendeu)
        assertTrue(aoMeioDia.falar.duvida)
    }

    @Test fun itemComAlcoolForaDoHorarioPermitidoNaoResponde() {
        val c = Fechando(marmita().comBebidas()).apply { vendeAlcool = false }
            .comeca().faz("Marmita", "M,", "Frango", "1 2 4")
        for (frase in listOf("quanto custa a cerveja 600 ml?", "tem cerveja?")) {
            c.diz(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, c.avisos)
            assertFalse(frase, c.falar.entendeu)
        }

        c.vendeAlcool = true
        c.diz("tem cerveja?")
        assertEquals("Cerveja 600 ml: R$ 16,00.", c.avisos)
        assertTrue(c.falar.entendeu)
    }

    // ---- 5. Dois itens citados, ambiguidade e nome curto vs comprido

    @Test fun doisItensCitadosOuAmbiguidadeContinuaNaoSei() {
        val comBebida = hamburgueria().comBebidas()
        for (frase in listOf("quanto ta o x bacon e o refrigerante lata?", "tem x bacon e x salada?", "quanto ta o x bacon e suco?")) {
            val c = noCarrinhoDaHamburgueria(comBebida).diz(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, c.avisos)
            assertFalse(frase, c.falar.entendeu)
        }

        val duasCocas = Fechando(acaiComCardapioDeBebidas("Coca-Cola lata", "Coca-Cola 2 litros"))
            .comeca().faz("Açaí", "500 ml").diz("tem coca?")
        assertEquals(TextosDaCasa.NAO_SEI, duasCocas.avisos)
        assertFalse(duasCocas.falar.entendeu)

        val duasCarnes = esfirras().copy(
            categorias = esfirras().categorias + Categoria("cat2", "c", "Pastéis", ordem = 1),
            itens = esfirras().itens + Item("carne2", "cat2", "Carne", precoCents = 900),
        )
        val ambigua = Fechando(duasCarnes).comeca().diz("quanto custa a carne?")
        assertEquals(TextosDaCasa.NAO_SEI, ambigua.avisos)
        assertFalse(ambigua.falar.entendeu)
    }

    @Test fun nomeCurtoECompridoEscolheMaisCompridoOuExato() {
        val duplo = noCarrinhoDaHamburgueria(hamburgueria(comDuplo = true)).diz("quanto ta o x bacon duplo?")
        assertEquals("X-Bacon duplo: R$ 38,00.", duplo.avisos)
        assertTrue(duplo.falar.entendeu)

        val curto = noCarrinhoDaHamburgueria(hamburgueria(comDuplo = true)).diz("quanto ta o x bacon?")
        assertEquals("X-Bacon: R$ 30,00.", curto.avisos)
        assertTrue(curto.falar.entendeu)

        val curtoAcabou = noCarrinhoDaHamburgueria(
            hamburgueria(comDuplo = true).item("xbacon") { it.copy(acabou = Acabou(null)) },
        ).diz("quanto ta o x bacon?")
        assertEquals(TextosDaCasa.NAO_SEI, curtoAcabou.avisos)
        assertFalse(curtoAcabou.falar.entendeu)

        val triploInexistente = noCarrinhoDaHamburgueria(hamburgueria(comDuplo = true)).diz("quanto ta o x bacon triplo?")
        assertEquals(TextosDaCasa.NAO_SEI, triploInexistente.avisos)
        assertFalse(triploInexistente.falar.entendeu)
    }

    // ---- 6. Opção de pergunta futura: limites e certeza

    @Test fun opcaoDePerguntaQueJaPassouAcabouOuPerguntaDePrecoContinuaNaoSei() {
        val jaPassou = Fechando(marmita()).comeca().faz("Marmita", "M,", "Frango").diz("tem frango grelhado?")
        assertEquals(TextosDaCasa.NAO_SEI, jaPassou.avisos)
        assertFalse(jaPassou.falar.entendeu)

        val noCarrinho = Fechando(pizzaComBorda()).comeca().faz("Pizza", "Grande", "Calabresa", "Nenhum").diz("tem borda de catupiry?")
        assertEquals(TextosDaCasa.NAO_SEI, noCarrinho.avisos)
        assertFalse(noCarrinho.falar.entendeu)

        val acabou = Fechando(pizzaComBorda().acabou("catupiry")).comeca().faz("Pizza", "Grande").diz("tem borda de catupiry?")
        assertEquals(TextosDaCasa.NAO_SEI, acabou.avisos)
        assertFalse(acabou.falar.entendeu)

        val precoDeOpcao = Fechando(pizzaComBorda()).comeca().faz("Pizza", "Grande").diz("quanto custa a borda de catupiry?")
        assertEquals(TextosDaCasa.NAO_SEI, precoDeOpcao.avisos)
        assertFalse(precoDeOpcao.falar.entendeu)
    }

    @Test fun opcaoFuturaSoRespondeQuandoHaCertezaNoTamanho() {
        val incertoNoTamanho = Fechando(pizzaComBorda(soNaGrande = true)).comeca().faz("Pizza").diz("tem borda de catupiry?")
        assertEquals(TextosDaCasa.NAO_SEI, incertoNoTamanho.avisos)
        assertFalse(incertoNoTamanho.falar.entendeu)

        val noBrotoSemBorda = Fechando(pizzaComBorda(soNaGrande = true)).comeca().faz("Pizza", "Broto").diz("tem borda de catupiry?")
        assertEquals(TextosDaCasa.NAO_SEI, noBrotoSemBorda.avisos)
        assertFalse(noBrotoSemBorda.falar.entendeu)

        val certoEmTodos = Fechando(pizzaComBorda(soNaGrande = false)).comeca().faz("Pizza").diz("tem borda de catupiry?")
        assertEquals("Tem sim. Essa pergunta vem mais à frente.", certoEmTodos.avisos)
        assertTrue(certoEmTodos.falar.entendeu)
        assertTrue(certoEmTodos.falar.duvida)
        assertEquals("tam", certoEmTodos.p.montagem.etapaId)
    }

    // ---- 7. Guardas: restrição/saúde, total, pede+pergunta, ingrediente, prioridades e fora da montagem

    @Test fun restricaoESaudeNaFraseNaoRespondemPreco() {
        val frases = listOf(
            "quanto custa e pode vir sem lactose?",
            "quanto custa o x bacon e pode vir sem lactose?",
            "tem camarão no x bacon? sou alérgica",
            "tem x bacon sem glúten?",
            "quanto ta o x bacon? tenho alergia a ovo",
            "minha filha tem alergia, quanto custa o x bacon?",
        )
        for (frase in frases) {
            val c = noCarrinhoDaHamburgueria().diz(frase)
            assertFalse(frase, c.falar.entendeu)
            assertFalse("$frase não pode responder preço: ${c.avisos}", "R$" in c.avisos)
            assertFalse("$frase não pode confirmar opção: ${c.avisos}", "Tem sim" in c.avisos)
        }
    }

    @Test fun perguntasDoTotalFicamComoEstao() {
        for (frase in listOf("quanto deu?", "quanto ficou?", "qual o total?", "qual o valor total?", "quanto tá dando?")) {
            val c = noCarrinhoDaHamburgueria().diz(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, c.avisos)
            assertFalse(frase, c.falar.entendeu)
        }
    }

    @Test fun pedeEPerguntaOuQuantidadeMultiplaFicamComoHoje() {
        for (frase in listOf(
            "me vê um x bacon, quanto fica?",
            "quero um x bacon, quanto custa?",
            "manda um x bacon, quanto sai?",
            "quanto custa 2 x bacon?",
        )) {
            val c = noCarrinhoDaHamburgueria()
            val carrinhoAntes = c.p.montagem.carrinho
            c.diz(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, c.avisos)
            assertFalse(frase, c.falar.entendeu)
            assertEquals(frase, carrinhoAntes, c.p.montagem.carrinho)
        }
    }

    @Test fun perguntaSobreIngredienteDeItemNaoRespondePreco() {
        for (frase in listOf("tem camarão no x bacon?", "o x bacon tem cebola?", "tem bacon no x salada?")) {
            val c = noCarrinhoDaHamburgueria().diz(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, c.avisos)
            assertFalse(frase, c.falar.entendeu)
        }
    }

    @Test fun oQueJaRespondeHojeEForaDaMontagemNaoMudam() {
        val naTelaAtual = Fechando(marmita()).comeca().faz("Marmita", "M,").diz("tem frango grelhado?")
        assertEquals("Frango grelhado é o número 2. Para escolher, mande o número.", naTelaAtual.avisos)
        assertTrue(naTelaAtual.falar.entendeu)
        assertTrue(naTelaAtual.falar.duvida)

        val naBordaAtual = Fechando(pizzaComBorda()).comeca().faz("Pizza", "Grande", "Calabresa").diz("tem borda de cheddar?")
        assertEquals("Cheddar é o número 1. Para escolher, mande o número.", naBordaAtual.avisos)

        for (frase in listOf("tem pix?", "qual o valor da entrega?", "tem promoção?", "amanhã tem x bacon?")) {
            val c = noCarrinhoDaHamburgueria().diz(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, c.avisos)
            assertFalse(frase, c.falar.entendeu)
        }

        val noResumo = noCarrinhoDaHamburgueria()
            .faz("Fechar", "Entregar", "Centro", "Rua das Flores, 120, portão azul", "Está certo", "Pix")
            .diz("quanto ta o x bacon?")
        assertEquals(Parte.RESUMO, noResumo.parte)
        assertEquals(TextosDaCasa.NAO_SEI, noResumo.avisos)
        assertFalse(noResumo.falar.entendeu)

        val noPagamento = noCarrinhoDaHamburgueria().faz("Fechar", "Retirar").diz("quanto ta o x bacon?")
        assertEquals(Parte.PAGAMENTO, noPagamento.parte)
        assertEquals(TextosDaCasa.NAO_SEI, noPagamento.avisos)
        assertFalse(noPagamento.falar.entendeu)
    }

    // ---- 8. Lista vazia não quebra

    @Test fun mesmasFrasesComListaVaziaNaoQuebram() {
        val frases = listOf("quanto ta o x bacon?", "tem borda de catupiry?", "tem coca?", "vocês têm coca?", "qual o valor do x bacon?")
        for (frase in frases) {
            val vazio = Fechando(CardapioDaCasa())
            val resultado = responder(Pedido(), listOf(frase), null, vazio.loja)
            assertTrue("$frase em pedido vazio: $resultado", resultado is Andamento.NadaAVenda || resultado is Andamento.Falar)

            val esvaziadoNoCarrinho = noCarrinhoDaHamburgueria().muda { CardapioDaCasa() }.diz(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, esvaziadoNoCarrinho.avisos)
            assertFalse(frase, esvaziadoNoCarrinho.falar.entendeu)
            assertFalse("não temos" in esvaziadoNoCarrinho.avisos.lowercase())
        }
    }

    // ---- 9. Preço certo na montagem, categoria quando só um está à venda e combo com obrigatória paga (P84b)

    private fun pizzaComEsfirras(): CardapioDaCasa = pizza().let { c ->
        c.copy(
            categorias = c.categorias + Categoria("esf", "c", "Esfirras", variosDeUmaVez = true, ordem = 1),
            itens = c.itens + listOf(
                Item("esf.calabresa", "esf", "Calabresa", precoCents = 600, ordem = 0),
                Item("esf.frango", "esf", "Frango", precoCents = 700, ordem = 1),
            ),
        )
    }

    private fun hamburguerComPorcaoDeBacon(): CardapioDaCasa = hamburguer().let { c ->
        c.copy(
            categorias = c.categorias + Categoria("por", "c", "Porções", ordem = 1),
            itens = c.itens + Item("por.bacon", "por", "Bacon", precoCents = 2_500, ordem = 0),
        )
    }

    private fun comboComBebidaObrigatoria(bebida1: Long = 500, bebida2: Long = 1_200, limite: Limite = Limite(1, 1)) = CardapioDaCasa(
        cardapios = listOf(Cardapio("c", "Combos")),
        categorias = listOf(Categoria("cat", "c", "Combos")),
        itens = listOf(
            Item("combo", "cat", "Combo lanche", precoCents = 3_000, ordem = 0),
            Item("agua", "cat", "Água", precoCents = 400, ordem = 1),
        ),
        etapas = listOf(Etapa("beb", "combo", TipoEtapa.ESCOLHA, "bebida", limite, ordem = 0)),
        opcoes = listOf(
            OpcaoDaEtapa("beb.refri", "beb", "refri", bebida1, ordem = 0),
            OpcaoDaEtapa("beb.suco", "beb", "suco", bebida2, ordem = 1),
        ),
        lista = listOf(OpcaoDaCasa("refri", "Refrigerante"), OpcaoDaCasa("suco", "Suco")),
    )

    @Test fun saboresETamanhoDaPizzaNaoRespondemPrecoDeEsfihaComMesmoNome() {
        for (frase in listOf("quanto é a calabresa?", "qual o valor da calabresa?", "quanto é a esfiha de calabresa?")) {
            val noSabor = Fechando(pizzaComEsfirras()).comeca().faz("Pizzas", "Grande")
            assertEquals("sab", noSabor.p.montagem.etapaId)
            noSabor.guarda(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, noSabor.avisos)
            assertFalse(frase, noSabor.falar.entendeu)
            assertFalse("$frase não pode dizer preço errado: ${noSabor.avisos}", "R$" in noSabor.avisos)
            assertTrue(noSabor.p.montagem.carrinho.isEmpty())
            assertEquals("", noSabor.p.observacao)
        }

        for (frase in listOf("quanto é a calabresa?", "quanto é a esfiha de calabresa?")) {
            val noTamanho = Fechando(pizzaComEsfirras()).comeca().faz("Pizzas")
            assertEquals("tam", noTamanho.p.montagem.etapaId)
            noTamanho.guarda(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, noTamanho.avisos)
            assertFalse(frase, noTamanho.falar.entendeu)
            assertFalse("$frase não pode dizer preço errado: ${noTamanho.avisos}", "R$" in noTamanho.avisos)
        }

        val temNoTamanho = Fechando(pizzaComEsfirras()).comeca().faz("Pizzas")
        val rascunhoAntes = temNoTamanho.p.montagem.rascunho
        assertEquals("tam", temNoTamanho.p.montagem.etapaId)
        temNoTamanho.guarda("tem calabresa?")
        assertEquals("Tem sim. Essa pergunta vem mais à frente.", temNoTamanho.avisos)
        assertTrue(temNoTamanho.falar.entendeu)
        assertTrue(temNoTamanho.falar.duvida)
        assertEquals("tam", temNoTamanho.p.montagem.etapaId)
        assertEquals(rascunhoAntes, temNoTamanho.p.montagem.rascunho)
        assertTrue(temNoTamanho.p.montagem.carrinho.isEmpty())
    }

    @Test fun adicionaisEComoQuerDoXSaladaNaoRespondemPrecoDaPorcaoDeBacon() {
        for (frase in listOf("quanto é o bacon?", "quanto é o adicional de bacon?")) {
            val nosAdicionais = Fechando(hamburguerComPorcaoDeBacon()).comeca().faz("Lanches", "X-salada", "Colocar adicionais")
            assertEquals("adi", nosAdicionais.p.montagem.etapaId)
            nosAdicionais.guarda(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, nosAdicionais.avisos)
            assertFalse(frase, nosAdicionais.falar.entendeu)
            assertFalse("$frase não pode dizer preço da porção: ${nosAdicionais.avisos}", "R$" in nosAdicionais.avisos)
        }

        for (frase in listOf("quanto é o bacon?", "tem bacon?")) {
            val noComoQuer = Fechando(hamburguerComPorcaoDeBacon()).comeca().faz("Lanches", "X-salada")
            assertEquals(Tela.COMO_QUER, noComoQuer.p.montagem.tela)
            noComoQuer.guarda(frase)
            assertEquals(frase, TextosDaCasa.NAO_SEI, noComoQuer.avisos)
            assertFalse(frase, noComoQuer.falar.entendeu)
            assertFalse("$frase não pode dizer preço da porção: ${noComoQuer.avisos}", "R$" in noComoQuer.avisos)
        }

        val nosIngredientes = Fechando(hamburguerComPorcaoDeBacon()).comeca().faz("Lanches", "X-salada", "Tirar ingrediente")
        assertEquals(Tela.INGREDIENTES, nosIngredientes.p.montagem.tela)
        nosIngredientes.guarda("quanto é o bacon?")
        assertEquals(TextosDaCasa.NAO_SEI, nosIngredientes.avisos)
        assertFalse(nosIngredientes.falar.entendeu)

        val noCarrinho = Fechando(hamburguerComPorcaoDeBacon()).comeca().faz("Lanches", "X-salada", "Quero assim mesmo").diz("quanto é o bacon?")
        assertEquals("Bacon: R$ 25,00.", noCarrinho.avisos)
        assertTrue(noCarrinho.falar.entendeu)
        assertTrue(noCarrinho.falar.duvida)
    }

    @Test fun etapaPassadaComecoDoNomePrefixoDeEtapaEOpcaoAcabadaCalamOPreco() {
        for (frase in listOf("quanto é a calabresa?", "tem calabresa?")) {
            val naBorda = Fechando(pizzaComEsfirras()).comeca().faz("Pizzas", "Grande", "Calabresa")
            assertEquals("bor", naBorda.p.montagem.etapaId)
            naBorda.diz(frase)
            assertEquals("etapa passada $frase", TextosDaCasa.NAO_SEI, naBorda.avisos)
            assertFalse(naBorda.falar.entendeu)

            val acabouNoTamanho = Fechando(pizzaComEsfirras().acabou("calabresa")).comeca().faz("Pizzas")
            assertEquals("tam", acabouNoTamanho.p.montagem.etapaId)
            acabouNoTamanho.diz(frase)
            assertEquals("acabou no tamanho $frase", TextosDaCasa.NAO_SEI, acabouNoTamanho.avisos)
            assertFalse(acabouNoTamanho.falar.entendeu)

            val acabouNoSabor = Fechando(pizzaComEsfirras().acabou("calabresa")).comeca().faz("Pizzas", "Grande")
            assertEquals("sab", acabouNoSabor.p.montagem.etapaId)
            acabouNoSabor.diz(frase)
            assertEquals("acabou no sabor $frase", TextosDaCasa.NAO_SEI, acabouNoSabor.avisos)
            assertFalse(acabouNoSabor.falar.entendeu)
        }

        val comecoDoNome = Fechando(pizzaComEsfirras()).comeca().faz("Pizzas", "Grande").diz("quanto é o frango?")
        assertEquals(TextosDaCasa.NAO_SEI, comecoDoNome.avisos)
        assertFalse(comecoDoNome.falar.entendeu)

        for (nomeBorda in listOf("Catupiry", "Borda de catupiry")) {
            val comPorcaoCatupiry = pizzaComBorda(nomeBorda).let { c ->
                c.copy(
                    categorias = c.categorias + Categoria("por", "c", "Porções", ordem = 1),
                    itens = c.itens + Item("por.catupiry", "por", "Catupiry", precoCents = 1_000),
                )
            }
            for (frase in listOf("quanto é a borda de catupiry?", "quanto é o catupiry?")) {
                val noSabor = Fechando(comPorcaoCatupiry).comeca().faz("Pizzas", "Grande").diz(frase)
                assertEquals("$nomeBorda / $frase", TextosDaCasa.NAO_SEI, noSabor.avisos)
                assertFalse(noSabor.falar.entendeu)
            }
            val temBorda = Fechando(comPorcaoCatupiry).comeca().faz("Pizzas", "Grande").diz("tem borda de catupiry?")
            assertEquals(nomeBorda, "Tem sim. Essa pergunta vem mais à frente.", temBorda.avisos)
            assertTrue(temBorda.falar.entendeu)
        }

        val baconAcabou = Fechando(hamburguerComPorcaoDeBacon().acabou("bacon")).comeca().faz("Lanches", "X-salada").diz("quanto é o bacon?")
        assertEquals(TextosDaCasa.NAO_SEI, baconAcabou.avisos)
        assertFalse(baconAcabou.falar.entendeu)

        val baconDesligado = hamburguerComPorcaoDeBacon()
            .opcao("adi.bacon") { it.copy(ativa = false) }
            .opcao("adi.bacon2") { it.copy(ativa = false) }
        val podeResponderDesligado = Fechando(baconDesligado).comeca().faz("Lanches", "X-salada").diz("quanto é o bacon?")
        assertEquals("Bacon: R$ 25,00.", podeResponderDesligado.avisos)
        assertTrue(podeResponderDesligado.falar.entendeu)
    }

    @Test fun temEQuantoECocaNoMeioDoAcaiContinuamRespondendo() {
        for (frase in listOf("tem coca?", "quanto é a coca?")) {
            val noTamanho = Fechando(acaiComCocaEmOutraCategoria()).comeca().faz("Açaí")
            assertEquals("tam", noTamanho.p.montagem.etapaId)
            noTamanho.guarda(frase)
            assertEquals("tamanho $frase", "Coca: R$ 6,00.", noTamanho.avisos)
            assertTrue(noTamanho.falar.entendeu)
            assertTrue(noTamanho.falar.duvida)

            val noAcompanhamento = Fechando(acaiComCocaEmOutraCategoria()).comeca().faz("Açaí", "500 ml")
            assertEquals("aco", noAcompanhamento.p.montagem.etapaId)
            noAcompanhamento.guarda(frase)
            assertEquals("acompanhamento $frase", "Coca: R$ 6,00.", noAcompanhamento.avisos)
            assertTrue(noAcompanhamento.falar.entendeu)
            assertTrue(noAcompanhamento.falar.duvida)

            val acompanhante = Fechando(acaiComCardapioDeBebidas("Coca-Cola")).comeca().faz("Açaí", "500 ml").guarda(frase)
            assertEquals("acompanhante $frase", "Coca-Cola: R$ 6,50.", acompanhante.avisos)
            assertTrue(acompanhante.falar.entendeu)
            assertTrue(acompanhante.falar.duvida)
        }
    }

    @Test fun mesmoNomeEmDuasCategoriasSemMontagemMostraCategoriaQuandoSoUmEstaAVenda() {
        val base = CardapioDaCasa(
            listOf(Cardapio("c", "Salgados")),
            listOf(Categoria("pas", "c", "Pastéis", ordem = 0), Categoria("esf", "c", "Esfirras", ordem = 1)),
            listOf(
                Item("pc", "pas", "Carne", precoCents = 900, ordem = 0),
                Item("pq", "pas", "Queijo", precoCents = 1_000, ordem = 1),
                Item("ec", "esf", "Carne", precoCents = 700, ordem = 0),
            ),
        )
        val doisNaLista = Fechando(base).comeca().diz("quanto custa a carne?")
        assertEquals(TextosDaCasa.NAO_SEI, doisNaLista.avisos)
        assertFalse(doisNaLista.falar.entendeu)

        val doisNoCarrinho = Fechando(base).comeca().faz("Pastéis", "Queijo").diz("quanto custa a carne?")
        assertEquals(TextosDaCasa.NAO_SEI, doisNoCarrinho.avisos)
        assertFalse(doisNoCarrinho.falar.entendeu)

        val esfirraAcabou = base.item("ec") { it.copy(acabou = Acabou(null)) }
        val umNaLista = Fechando(esfirraAcabou).comeca().diz("quanto custa a carne?")
        assertEquals("Carne (Pastéis): R$ 9,00.", umNaLista.avisos)
        assertTrue(umNaLista.falar.entendeu)
        assertTrue(umNaLista.falar.duvida)

        for (frase in listOf("quanto custa a carne?", "tem carne?")) {
            val umNoCarrinho = Fechando(esfirraAcabou).comeca().faz("Queijo").diz(frase)
            assertEquals(frase, "Carne (Pastéis): R$ 9,00.", umNoCarrinho.avisos)
            assertTrue(umNoCarrinho.falar.entendeu)
        }

        val esfirraForaDoDia = base.item("ec") { it.copy(dias = Dias(setOf(1))) }
        assertEquals("Carne (Pastéis): R$ 9,00.", Fechando(esfirraForaDoDia).comeca().faz("Queijo").diz("quanto custa a carne?").avisos)

        val esfirraNoite = base.copy(
            cardapios = base.cardapios + Cardapio("n", "Noite", ordem = 1),
            categorias = base.categorias.map { if (it.id == "esf") it.copy(cardapioId = "n") else it },
        )
        val turnos = listOf(Turno("c5", "c", 5, 360, 360, 1_800), Turno("n5", "n", 5, 1_080, 1_080, 1_380))
        val aoMeioDia = Fechando(esfirraNoite, quando = "2026-12-25T12:00:00", turnos = turnos).comeca().faz("Queijo").diz("quanto custa a carne?")
        assertEquals("Carne (Pastéis): R$ 9,00.", aoMeioDia.avisos)
        assertTrue(aoMeioDia.falar.entendeu)

        val esfirraDesligada = base.item("ec") { it.copy(ativo = false) }
        assertEquals("Carne: R$ 9,00.", Fechando(esfirraDesligada).comeca().faz("Queijo").diz("quanto custa a carne?").avisos)
    }

    @Test fun comboComPrecoBaseEEtapaObrigatoriaPagaSomaOMinimoEBateComOCarrinho() {
        val variado = comboComBebidaObrigatoria(500, 1_200)
        val perguntado = Fechando(variado).comeca().faz("Água").diz("quanto é o combo lanche?")
        val montado = Fechando(variado).comeca().faz("Combo lanche", "Refrigerante")
        assertEquals(Tela.CARRINHO, montado.p.montagem.tela)
        val linhaMaisBarata = montado.p.montagem.carrinho.single()
        assertEquals(3_500L, linhaMaisBarata.unidadeCents)
        assertEquals("Combo lanche: a partir de ${reais(linhaMaisBarata.unidadeCents)}.", perguntado.avisos)
        assertTrue(perguntado.falar.entendeu)
        assertTrue(perguntado.falar.duvida)

        val fixo = comboComBebidaObrigatoria(500, 500)
        val perguntadoFixo = Fechando(fixo).comeca().faz("Água").diz("quanto é o combo lanche?")
        val linhaFixa = Fechando(fixo).comeca().faz("Combo lanche", "Refrigerante").p.montagem.carrinho.single()
        assertEquals(3_500L, linhaFixa.unidadeCents)
        assertEquals("Combo lanche: ${reais(linhaFixa.unidadeCents)}.", perguntadoFixo.avisos)
        assertTrue(perguntadoFixo.falar.entendeu)

        val ateDuas = comboComBebidaObrigatoria(500, 500, Limite(1, 2))
        val perguntadoDuas = Fechando(ateDuas).comeca().faz("Água").diz("quanto é o combo lanche?")
        assertEquals("Combo lanche: a partir de R$ 35,00.", perguntadoDuas.avisos)
        assertTrue(perguntadoDuas.falar.entendeu)
    }

    @Test fun cadaItemAVendaSemPerguntaDizOMesmoPrecoDaLinhaDoCarrinho() {
        val c = CardapioDaCasa(
            cardapios = listOf(Cardapio("c", "Cardápio"), Cardapio("beb", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 1)),
            categorias = listOf(
                Categoria("pra", "c", "Pratos", ordem = 0),
                Categoria("esf", "c", "Esfirras", variosDeUmaVez = true, ordem = 1),
                Categoria("bebs", "beb", "Bebidas", variosDeUmaVez = true, ordem = 0),
            ),
            itens = listOf(
                Item("parmegiana", "pra", "Parmegiana", precoCents = 3_250, ordem = 0),
                Item("bife", "pra", "Bife acebolado", precoCents = 2_800, ordem = 1),
                Item("acabou", "pra", "Feijoada", precoCents = 3_500, acabou = Acabou(null), ordem = 2),
                Item("esf.carne", "esf", "Esfirra de carne", precoCents = 700, ordem = 0),
                Item("esf.queijo", "esf", "Esfirra de queijo", precoCents = 750, ordem = 1),
                Item("esf.frango", "esf", "Esfirra de frango", precoCents = 690, ordem = 2),
                Item("agua", "bebs", "Água", precoCents = 400, ordem = 0),
                Item("coca", "bebs", "Coca-Cola", precoCents = 650, ordem = 1),
                Item("suco", "bebs", "Suco natural", precoCents = 990, ordem = 2),
            ),
        )
        val base = Fechando(c).comeca().faz("Pratos", "Parmegiana")
        val listas = Listas(base.loja.casa)
        val semPergunta = listas.itensAVenda(base.p.montagem).filter { it.etapas.isEmpty() }
        assertEquals(8, semPergunta.size)

        for (item in semPergunta) {
            val cat = c.categorias.first { it.id == item.item.categoriaId }
            val noCarrinho = if (cat.variosDeUmaVez) Fechando(c).comeca().faz(cat.nome, item.item.nome, "1")
            else Fechando(c).comeca().faz(cat.nome, item.item.nome)
            assertEquals(item.item.nome, Tela.CARRINHO, noCarrinho.p.montagem.tela)
            val linha = noCarrinho.p.montagem.carrinho.single()

            val resposta = Fechando(c).comeca().faz("Pratos", "Parmegiana").diz("quanto é ${item.item.nome}?")
            assertTrue(item.item.nome, resposta.falar.entendeu)
            assertEquals(item.item.nome, "${limpo(item.item.nome)}: ${reais(linha.totalCents)}.", resposta.avisos)
            assertEquals(item.item.nome, reais(linha.totalCents), listas.precoDe(base.p.montagem, item))
        }
    }
}
