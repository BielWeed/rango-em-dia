package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Do cardápio ao carrinho. A ordem das opções nas fixtures é a de `Fixtures.kt`: por ordem e depois por nome. */
class MontagemTest {
    private fun marmitaPronta(c: CardapioDaCasa = marmita()) = Conversa(c).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1 2 4")

    private fun lista(quantos: Int, varios: Boolean = false) = CardapioDaCasa(
        listOf(Cardapio("c", "Pratos")), listOf(Categoria("cat", "c", "Pratos", variosDeUmaVez = varios)),
        (1..quantos).map { Item("i$it", "cat", "Prato $it", precoCents = 1_000L * it, ordem = it) },
    )

    // ---- O começo

    @Test fun umPrincipalJaListaOsItensEAsBebidasPorUltimo() {
        val c = Conversa(marmita().comBebidas()).comeca()
        assertEquals("O que vai ser hoje?", c.fala.titulo); assertEquals(listOf("Marmita", "Bebidas"), c.opcoes)
        assertEquals(Tela.VARIOS, c.diz("2").m.tela)
        assertEquals("sem carrinho, a saída da lista é voltar", "Voltar", c.opcoes.last())
        assertEquals(Tela.ITENS, c.diz("4").m.tela)
    }

    @Test fun doisPrincipaisPerguntaQual() {
        val c = Conversa(marmita().mais(esfirras(), "esf").comBebidas()).comeca()
        assertEquals(listOf("Marmitas", "Esfirras", "Bebidas"), c.opcoes)
        // Uma marmita só: a lista repetiria o nome, então já vem o tamanho. "Voltar" escrito volta à lista; na etapa seguinte, reabre o tamanho.
        assertEquals(4, c.diz("1").opcoes.size); assertEquals(Tela.ETAPA, c.m.tela); assertTrue("o segundo 1 de quem já decorou não vira tamanho", c.refeita)
        assertEquals(listOf("Marmitas", "Esfirras", "Bebidas"), c.diz("voltar").opcoes)
        c.dizTudo("1", "1"); assertEquals("com o tamanho escolhido, voltar reabre o tamanho", "tam", c.diz("voltar").m.etapaId)
    }

    @Test fun listaDeUmItemFicaQuandoDizAlgoNovo() {
        fun abre(muda: (Item) -> Item) = marmita().mais(esfirras(), "esf").let { base ->
            Conversa(base.copy(itens = base.itens.map { if (it.id == "marmita") muda(it) else it })).comeca().diz("1").m.tela
        }
        assertEquals(Tela.ETAPA, abre { it })
        assertEquals("a descrição só aparece ali", Tela.ITENS, abre { it.copy(descricao = "Serve uma pessoa") })
        assertEquals("a idade não vem antes da escolha", Tela.ITENS, abre { it.copy(alcool = true) })
        assertEquals("o preço precisa ser visto", Tela.ITENS, abre { it.copy(ondeFicaOPreco = OndeFicaOPreco.ITEM, precoCents = 2_000L) })
    }

    /** "Pedir mais" com uma categoria só mostra a lista: ele não escolheu entrar em nada. */
    @Test fun robozinhoSozinhoNaoPulaALista() = assertEquals(Tela.ITENS, Conversa(marmita()).comeca().m.tela)

    @Test fun variasCategoriasApareceSoQuandoTemMaisDeUma() {
        val c = Conversa(lista(2).copy(categorias = listOf(Categoria("cat", "c", "Pratos"), Categoria("vazia", "c", "Sobremesas", ordem = 1)))).comeca()
        assertEquals("a vazia não conta", listOf("Prato 1, R$ 10,00", "Prato 2, R$ 20,00"), c.opcoes)
        c.muda { it.copy(itens = it.itens + Item("pudim", "vazia", "Pudim", precoCents = 900)) }
        assertEquals(listOf("Pratos", "Sobremesas"), c.comeca().opcoes)
    }

    @Test fun soUmaCategoriaDeVariosVaiDireto() {
        val c = Conversa(esfirras()).comeca()
        assertEquals(Tela.VARIOS, c.m.tela); assertEquals("nada para onde voltar", 3, c.opcoes.size)
    }

    @Test fun oQueAbreMaisTarde() {
        val c = Conversa(marmita().mais(esfirras(), "esf"), turnos = listOf(Turno("a", "c", 5, 540, 660, 840), Turno("b", "esf", 5, 1110, 1140, 1380))).comeca()
        assertEquals(listOf("Marmita"), c.opcoes); assertEquals(listOf("Esfirras: hoje a partir das 18h30"), c.fala.extra)
    }

    @Test fun nadaAVenda() {
        assertTrue(Conversa(marmita(), quando = "2026-12-25T12:00:00", turnos = emptyList()).comeca().passo is Passo.NadaAVenda)
        assertTrue(Conversa(marmita().acabou("frango", "bife")).comeca().passo is Passo.NadaAVenda)
    }

    @Test fun paginasDeDez() {
        val c = Conversa(lista(23)).comeca()
        assertEquals(11, c.opcoes.size); assertEquals("Ver mais", c.opcoes[10])
        c.diz("11"); assertTrue("quem digitou antes de ver a página 2 não pode escolher nela", c.refeita)
        assertEquals("Prato 11, R$ 110,00", c.opcoes[0]); assertEquals(listOf("Ver mais", "Ver os anteriores"), c.opcoes.drop(10))
        c.escolhe("Ver mais"); assertEquals(4, c.opcoes.size)
        assertEquals("i22", c.diz("2").carrinho.single().itemId)
    }

    /** Dois da primeira página acabam enquanto ele lê: o 11 e o 12 sobem, e pular para a página 2 os esconderia. */
    @Test fun verMaisNaoPulaQuemSubiuDePagina() {
        val c = Conversa(lista(23)).comeca().muda { it.item("i1") { i -> i.copy(ativo = false) }.item("i2") { i -> i.copy(ativo = false) } }
        c.escolhe("Ver mais"); assertTrue(c.texto, c.opcoes.any { it.startsWith("Prato 11,") }); assertTrue(c.opcoes.any { it.startsWith("Prato 12,") })
        c.escolhe("Ver mais"); assertEquals("Prato 13, R$ 130,00", c.opcoes[0])
        c.escolhe("Ver mais"); assertEquals("Prato 23, R$ 230,00", c.opcoes[0]); assertFalse("Ver mais" in c.opcoes)
        // Se a última página inteira acabou, ele fica na que sobrou, com saída.
        val fim = Conversa(lista(12)).comeca().muda { it.item("i11") { i -> i.copy(ativo = false) }.item("i12") { i -> i.copy(ativo = false) } }
        fim.escolhe("Ver mais"); assertEquals("Prato 1, R$ 10,00", fim.opcoes[0]); assertEquals(10, fim.opcoes.size)
    }

    @Test fun voltarDoItemCaiNaPaginaDele() {
        val com = lista(35).let { l ->
            l.copy(etapas = listOf(Etapa("cor", "i24", TipoEtapa.ESCOLHA, "molho", Limite(1, 1)), Etapa("bor", "i24", TipoEtapa.ESCOLHA, "borda", Limite(1, 1), ordem = 1)),
                opcoes = (1..12).map { OpcaoDaEtapa("cor.$it", "cor", "o$it", 0, ordem = it) } + (1..2).map { OpcaoDaEtapa("bor.$it", "bor", "o$it", 0, ordem = it) },
                lista = (1..12).map { OpcaoDaCasa("o$it", "Molho $it") })
        }
        val c = Conversa(com).comeca().escolhe("Ver mais").escolhe("Ver mais").escolhe("Prato 24")
        c.escolhe("Ver mais").escolhe("Molho 12"); assertEquals("bor", c.m.etapaId)
        c.diz("voltar"); assertEquals("cor", c.m.etapaId); assertEquals("a página do que ele tinha escolhido", "Molho 11", c.opcoes[0])
        c.diz("voltar"); assertEquals(Tela.ITENS, c.m.tela); assertEquals("Prato 21, R$ 210,00", c.opcoes[0]); assertTrue(c.refeita)
    }

    /** O envio corta em 4.000 letras: em nome comprido a lista encurta o nome, e nunca some preço nem saída. */
    @Test fun trintaNomesCompridosCabemComPrecoESaida() {
        val nome = "Combinado especial da casa com salmão grelhado cream cheese e cebolinha fresca"
        val base = lista(MAX_VARIOS, varios = true).let { l -> l.copy(itens = l.itens.map { it.copy(nome = "$nome ${it.ordem}".takeLast(80), descricao = "d".repeat(50)) }) }
        for (umPorVez in listOf(true, false)) {
            val c = Conversa(base, umPorVez = umPorVez).comeca()
            assertEquals(Tela.VARIOS, c.m.tela); assertEquals(c.m.mostrados.size, c.opcoes.size)
            assertTrue("${c.texto.length}", c.texto.length <= MAX_MENSAGEM); assertTrue(c.texto, c.texto.endsWith("*0*  Menu principal"))
            (1..MAX_VARIOS).forEach { assertTrue("$it", Regex("(?m)^\\*$it\\*  .* · R\\$ ${it * 10},00$").containsMatchIn(c.texto)) }
        }
    }

    @Test fun paginaNaoPassaParaAEtapaDoItem() {
        val doze = lista(12).let { l ->
            l.copy(etapas = listOf(Etapa("cor", "i12", TipoEtapa.ESCOLHA, "molho", Limite(1, 1))),
                opcoes = (1..12).map { OpcaoDaEtapa("cor.$it", "cor", "o$it", 0, ordem = it) }, lista = (1..12).map { OpcaoDaCasa("o$it", "Molho $it") })
        }
        val c = Conversa(doze).comeca().escolhe("Ver mais").escolhe("Prato 12")
        assertEquals("Molho 1", c.opcoes[0])
        c.escolhe("Ver mais"); assertEquals("Molho 11", c.opcoes[0])
        c.diz("7"); assertEquals("errar não muda de página", "Molho 11", c.opcoes[0])
        assertEquals(listOf("cor.12"), c.diz("2").carrinho.single().escolhas.porEtapa["cor"])
    }

    // ---- O número vale sobre o que ele viu

    @Test fun oItemAcabouEntreAListaEONumero() {
        val c = Conversa(lista(3)).comeca().muda { it.item("i2") { i -> i.copy(acabou = Acabou(null)) } }.diz("2")
        assertTrue(c.refeita); assertEquals("Acabou agora: Prato 2.", c.avisos); assertEquals(2, c.opcoes.size)
        assertTrue(c.carrinho.isEmpty()); assertNull(c.m.rascunho)
    }

    @Test fun oDeCimaAcabouEOVizinhoNaoEntra() {
        val c = Conversa(lista(3)).comeca().muda { it.item("i1") { i -> i.copy(acabou = Acabou(null)) } }.diz("2")
        assertEquals("i2", c.carrinho.single().itemId)
        val p = Conversa(pizza()).comeca().dizTudo("1", "2").muda { it.acabou("calabresa") }.escolhe("Portuguesa")
        assertEquals(listOf("sab.portuguesa"), p.m.rascunho!!.escolhas.porEtapa["sab"])
    }

    @Test fun naoEntendiRepeteAMesmaPergunta() {
        val c = Conversa(lista(3)).comeca()
        for ((fala, motivo) in listOf("quero 2" to MotivoRuim.NAO_ENTENDI, "4" to MotivoRuim.FORA_DA_LISTA, "1 2" to MotivoRuim.PASSOU)) {
            assertEquals(motivo, c.diz(fala).motivo); assertEquals(3, c.opcoes.size); assertFalse(c.refeita)
        }
        c.muda { it.item("i1") { i -> i.copy(acabou = Acabou(null)) } }.diz("oi")
        assertTrue("a lista repetida já é outra", c.refeita); assertEquals(listOf("item:i2", "item:i3"), c.m.mostrados)
    }

    @Test fun reexibirMostraOQueValeAgora() {
        val c = Conversa(pizza()).comeca().dizTudo("1", "2")
        assertFalse(c.deNovo().refeita)
        c.muda { it.acabou("portuguesa") }.deNovo()
        assertTrue(c.refeita); assertEquals(4, c.opcoes.size); assertEquals("sab", c.m.etapaId)
    }

    // ---- Etapas

    @Test fun marmitaDoExemplo() {
        val c = marmitaPronta()
        assertEquals(Tela.CARRINHO, c.m.tela); assertEquals(2_200, c.total)
        assertEquals(listOf("aco.arroz", "aco.feijao", "aco.salada"), c.carrinho[0].escolhas.porEtapa["aco"])
        assertNull(c.m.rascunho)
    }

    @Test fun oLimiteMudaComOTamanho() {
        val g = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G")
        assertEquals("Marmita G: escolha 1 ou 2 misturas", g.fala.titulo); assertEquals("aco", g.diz("1 2").m.etapaId)
        val m = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").diz("1 2")
        assertEquals(MotivoRuim.PASSOU, m.motivo); assertEquals("Aqui é um número só.", m.avisos)
    }

    @Test fun acabouOBifeDepoisDaListaAMaisDeUmaMistura() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G").muda { it.acabou("bife") }.diz("1 2")
        assertEquals("o limite que vale é o que ele viu: não é culpa dele", "Acabou agora: Bife acebolado.", c.avisos)
        assertTrue(c.refeita); assertEquals(listOf("Frango grelhado", "Voltar"), c.opcoes)
    }

    @Test fun meioAMeioEBorda() {
        val c = Conversa(pizza()).comeca().dizTudo("1", "2").escolhe("Calabresa", "Frango")
        assertEquals(listOf("Cheddar, + R$ 8,00", "Sem borda", "Voltar"), c.opcoes)
        assertEquals(5_100, c.diz("2").total); assertEquals("Metade calabresa, metade frango com catupiry.", detalheDaLinha(c.carrinho[0]))
        assertEquals(5_900, Conversa(pizza()).comeca().dizTudo("1", "2").escolhe("Calabresa", "Frango").diz("1").total)
    }

    @Test fun saborQueNaoMistura() {
        val c = Conversa(pizza()).comeca().dizTudo("1", "2")
        assertEquals("Da casa, R$ 70,00 (só sozinho)", c.opcoes[1])
        c.diz("1 2"); assertEquals(MotivoRuim.NAO_MISTURA, c.motivo); assertEquals("Da casa só vai sozinho.", c.avisos); assertEquals("sab", c.m.etapaId)
        assertEquals(7_000, c.diz("2").diz("2").total)
    }

    @Test fun menuNoMeioEsqueceSoOItem() {
        val c = marmitaPronta().diz("2").dizTudo("1", "2")
        assertEquals(Tela.ETAPA, c.m.tela)
        c.diz("0"); assertTrue(c.passo is Passo.MenuPrincipal); assertNull(c.m.rascunho); assertEquals(1, c.carrinho.size)
        assertEquals("voltar com carrinho abre o carrinho", Tela.CARRINHO, c.comeca().m.tela)
    }

    @Test fun oTamanhoAcabouNoMeio() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").muda { it.acabou("m") }.diz("1")
        assertEquals("Acabou agora: M.", c.avisos); assertEquals("tam", c.m.etapaId); assertEquals(3, c.opcoes.size)
    }

    /** Voltar à mistura sem dizer por quê parece defeito: o frango que ele já tinha escolhido acabou enquanto ele olhava os acompanhamentos. */
    @Test fun oQueEleJaEscolheuAcabouNaPerguntaSeguinte() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango"); assertEquals("aco", c.m.etapaId)
        c.muda { it.acabou("frango") }.escolhe("Arroz")
        assertEquals("Acabou agora: Frango grelhado.", c.avisos); assertEquals("mis", c.m.etapaId); assertTrue(c.refeita); assertEquals(listOf("Bife acebolado", "Voltar"), c.opcoes)
    }

    @Test fun oItemSumiuNoMeio() {
        val c = Conversa(marmita().comBebidas()).comeca().escolhe("Marmita").escolhe("M").muda { it.item("marmita") { i -> i.copy(ativo = false) } }.diz("1")
        assertEquals("sobrou só bebida: não abre pedido sozinha", listOf("Acabou agora: Marmita."), (c.passo as Passo.NadaAVenda).avisos); assertNull(c.m.rascunho); assertTrue(c.carrinho.isEmpty())
    }

    @Test fun etapaOpcionalQueFicouVaziaEhPulada() {
        val c = Conversa(pizza().acabou("cheddar")).comeca().dizTudo("1", "2").escolhe("Calabresa")
        assertEquals(Tela.CARRINHO, c.m.tela); assertEquals(4_800, c.total)
    }

    @Test fun depoisDoFimDoTurnoNaoEntraItemNovo() {
        val c = Conversa(marmita(), turnos = listOf(Turno("a", "c", 5, 540, 660, 840))).comeca().escolhe("Marmita").escolhe("M").diz("1")
        c.quando = "2026-12-25T14:05:00"
        assertTrue(c.diz("5").passo is Passo.NadaAVenda); assertEquals(listOf("Marmitas: pedidos encerrados por agora."), (c.passo as Passo.NadaAVenda).avisos)
        val com = marmitaPronta().also { it.turnos = c.turnos; it.quando = c.quando }
        com.diz("2"); assertEquals(Tela.CARRINHO, com.m.tela); assertEquals(Avisos.NADA_NOVO, com.avisos)
        com.escolhe("Repetir"); assertEquals("Marmitas: pedidos encerrados por agora.", com.avisos); assertEquals(1, com.carrinho.size)
    }

    @Test fun pausaNaoTiraNinguemDoMeio() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M")
        c.casaAgora = CasaAgora(pausa = Pausa.AteEuVoltar)
        assertEquals(2_200, c.dizTudo("1", "5").total)
        c.confere(); assertTrue(c.passo is Passo.CasaParada); assertEquals(1, c.carrinho.size)
    }

    // ---- Vários de uma vez

    @Test fun esfirrasDoExemplo() {
        val c = Conversa(esfirras()).comeca()
        c.escolhe("Carne", "Queijo"); assertEquals(listOf("Carne, Queijo"), c.fala.corpo)
        assertEquals(3_600, c.diz("3 2").total); assertEquals(listOf(3, 2), c.carrinho.map { it.quantidade })
    }

    @Test fun quantidadesNaOrdemQueElePediu() {
        val c = Conversa(esfirras()).comeca().escolhe("Queijo", "Carne").diz("3 2")
        assertEquals(mapOf("queijo" to 3, "carne" to 2), c.carrinho.associate { it.itemId to it.quantidade })
        assertEquals(listOf(2, 2), Conversa(esfirras()).comeca().diz("1 2").diz("2 2").carrinho.map { it.quantidade })
    }

    @Test fun quantidadeAMaisOuAMenosNaoAproveitaNada() {
        val c = Conversa(esfirras()).comeca().diz("1 2")
        assertEquals(MotivoRuim.QUANTIDADES_DIFERENTES, c.diz("3").motivo); assertEquals(MotivoRuim.QUANTIDADE_INVALIDA, c.diz("3 100").motivo)
        assertTrue(c.carrinho.isEmpty()); assertEquals(2, c.diz("1 1").carrinho.size)
        val um = Conversa(esfirras()).comeca().diz("1")
        assertEquals("Carne: quantas unidades?", um.fala.titulo); assertEquals("Aqui é um número só.", um.diz("3 2").avisos)
    }

    @Test fun acabouEntreAEscolhaEAQuantidade() {
        val c = Conversa(esfirras()).comeca().escolhe("Carne", "Queijo", "Frango").muda { it.item("queijo") { i -> i.copy(acabou = Acabou(null)) } }.diz("1 2 3")
        assertEquals("Acabou agora: Queijo.", c.avisos); assertEquals(listOf("Carne, Frango"), c.fala.corpo); assertTrue(c.carrinho.isEmpty()); assertTrue(c.refeita)
        assertEquals(mapOf("carne" to 1, "frango" to 3), c.diz("1 3").carrinho.associate { it.itemId to it.quantidade })
    }

    @Test fun trintaLinhasNoMaximo() {
        val c = Conversa(marmita()).comeca().dizTudo("1", "1", "1", "5")
        while (c.carrinho.size < MAX_LINHAS) c.escolhe("Repetir").escolhe("Tamanho").escolhe("P")
        for (opcao in listOf("Pedir mais", "Repetir")) { c.escolhe(opcao); assertEquals(Avisos.CHEIO, c.avisos); assertEquals(MAX_LINHAS, c.carrinho.size) }
        val v = Conversa(lista(30, varios = true).comBebidas()).comeca()
        v.m = v.m.copy(carrinho = c.carrinho.take(29))
        v.comeca().escolhe("Pedir mais").diz("1").diz("1 2").diz("1 1")
        assertEquals("ou entram todos ou nenhum", 29, v.carrinho.size); assertEquals(Avisos.CHEIO, v.avisos)
    }

    // ---- Idade

    private fun bebidas(c: Conversa = Conversa(marmita().comBebidas())) = c.comeca().let { if (c.m.tela == Tela.CARRINHO) c.escolhe("Pedir mais") else c }.escolhe("Bebidas")

    @Test fun semAlcoolNuncaPergunta() {
        val c = bebidas().escolhe("Água", "Refrigerante"); assertEquals(Tela.QUANTAS, c.m.tela); assertNull(c.diz("1 1").m.maiorDeIdade)
    }

    @Test fun perguntaUmaVezPorPedido() {
        val c = bebidas().escolhe("Cerveja")
        assertEquals("Para incluir Cerveja 600 ml, confirme: você tem 18 anos ou mais?", c.fala.titulo); assertTrue(c.carrinho.isEmpty())
        assertEquals(1_600, c.dizTudo("1", "1").total); assertEquals(true, c.m.maiorDeIdade)
        assertEquals("não pergunta de novo", Tela.QUANTAS, bebidas(c).escolhe("Cerveja").m.tela)
    }

    @Test fun menorDeDezoitoTiraSoACerveja() {
        val c = bebidas().diz("1 2 3")
        assertEquals(Tela.IDADE, c.m.tela)
        c.diz("2"); assertEquals("Cerveja 600 ml não pode entrar no pedido: é só para maiores de 18.", c.avisos); assertEquals(listOf("Água, Refrigerante lata"), c.fala.corpo)
        assertEquals(mapOf("agua" to 3, "refri" to 4), c.diz("3 4").carrinho.associate { it.itemId to it.quantidade })
        c.let(::bebidas).escolhe("Cerveja"); assertEquals("só avisa", Tela.VARIOS, c.m.tela); assertTrue(c.avisos.contains("maiores de 18")); assertEquals(2, c.carrinho.size)
    }

    @Test fun menuNaPerguntaDeIdadeNaoDeixaACervejaEntrar() {
        val c = bebidas().escolhe("Cerveja").diz("0"); assertTrue(c.carrinho.isEmpty()); assertNull(c.m.maiorDeIdade)
    }

    @Test fun chopeDoCombo() {
        fun ate() = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Colocar bebida").escolhe("Chope")
        assertEquals(3_700, ate().diz("1").diz("1").total)
        val menor = ate().diz("2")
        assertEquals("volta à mesma etapa, sem o chope", listOf("Suco, + R$ 7,00", "Sem bebida do combo", "Voltar"), menor.opcoes); assertEquals(3_200, menor.diz("1").diz("1").total)
    }

    @Test fun menorNaoVeOChopeMarcado() {
        val c = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Colocar bebida").escolhe("Chope"); assertEquals(Tela.IDADE, c.m.tela)
        c.escolhe("Tenho menos"); assertFalse(c.texto, "✓ Chope" in c.texto)
    }

    @Test fun soTinhaChopeNaEtapaOpcional() {
        val c = Conversa(hamburguer().acabou("suco")).comeca().escolhe("X-salada").escolhe("Colocar bebida").escolhe("Chope").diz("2")
        assertTrue(c.avisos.contains("Chope não pode")); assertEquals("X-salada, R$ 25,00. Como você quer?", c.fala.titulo); assertEquals("segue sem bebida, com o sanduíche", 2_500, c.diz("1").total)
    }

    @Test fun comboQueSoFechaComChope() {
        val duas = hamburguer().etapa("beb") { it.copy(limite = Limite(2, 2)) }
        val c = Conversa(duas).comeca().escolhe("X-salada").diz("1 2").diz("2")
        assertEquals("não prende o cliente na etapa", Tela.ITENS, c.m.tela); assertTrue(c.carrinho.isEmpty()); assertTrue(c.avisos.contains("X-salada não pode"))
    }

    // ---- O carrinho

    @Test fun numerosDoCarrinho() {
        val quatro = listOf("Finalizar pedido", "Pedir mais", "Mudar quantidade", "Tirar um item")
        assertEquals(quatro + "Repetir com mudança", marmitaPronta().opcoes)
        assertEquals(quatro, Conversa(esfirras()).comeca().dizTudo("1", "1").opcoes)
        val bife = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Bife").escolhe("Nenhum")
        assertEquals(quatro + "Tirar ingrediente" + "Repetir com mudança", bife.opcoes)
        assertTrue(bife.diz("1").passo is Passo.Fechar)
    }

    @Test fun pedirMaisTemVoltaParaOCarrinho() {
        for (c in listOf(marmitaPronta(marmita().comBebidas()), marmitaPronta())) {
            c.escolhe("Pedir mais"); assertEquals("O que mais?", c.fala.titulo); assertEquals("Ver carrinho", c.opcoes.last())
            assertEquals(Tela.CARRINHO, c.escolhe("Ver carrinho").m.tela)
        }
        val v = marmitaPronta(marmita().comBebidas()).escolhe("Pedir mais").escolhe("Bebidas").escolhe("Ver carrinho")
        assertEquals(Tela.CARRINHO, v.m.tela); assertEquals(1, v.carrinho.size)
    }

    @Test fun mudarQuantidade() {
        val c = marmitaPronta().escolhe("Mudar")
        assertEquals("uma linha só não pergunta qual", Tela.QUANTIDADE, c.m.tela); assertEquals(6_600, c.diz("3").total)
        c.escolhe("Mudar"); assertEquals(MotivoRuim.QUANTIDADE_INVALIDA, c.diz("100").motivo); assertEquals(6_600, c.total)
    }

    @Test fun qualDasLinhas() {
        val c = Conversa(esfirras()).comeca().diz("1 3").diz("1 1").escolhe("Tirar um item")
        assertEquals("Qual item quer tirar?", c.fala.titulo)
        c.diz("1"); assertEquals("queijo", c.carrinho.single().itemId); assertEquals("Tirei do pedido: Carne.", c.avisos)
        c.escolhe("Tirar um item"); assertTrue(c.carrinho.isEmpty()); assertEquals("tirou o último: volta ao cardápio", Tela.VARIOS, c.m.tela); assertEquals("Tirei do pedido: Queijo.", c.avisos)
    }

    @Test fun tirarACebolaDeUmaMetadeSo() {
        val c = Conversa(pizza()).comeca().dizTudo("1", "2").escolhe("Calabresa", "Portuguesa").diz("2")
        val antes = c.total
        c.escolhe("Tirar ingrediente"); assertEquals(listOf("Cebola, na calabresa", "Cebola, na portuguesa", "Ovo, na portuguesa", "Não tirar nada", "Voltar"), c.opcoes)
        c.diz("1").pronto(); assertEquals(antes, c.total); assertEquals("Metade calabresa SEM cebola, metade portuguesa.", detalheDaLinha(c.carrinho[0]))
        c.escolhe("Tirar ingrediente"); assertEquals("o que já saiu volta marcado", "Cebola, na calabresa ✓", c.opcoes[0])
        c.diz("3").pronto(); assertEquals("tirar o ovo não devolve a cebola", "Metade calabresa SEM cebola, metade portuguesa SEM ovo.", detalheDaLinha(c.carrinho[0]))
        c.escolhe("Tirar ingrediente").diz(c.numero("Escolher de novo")).diz(c.numero("Não tirar")); assertTrue(c.carrinho[0].sem.isEmpty())
    }

    @Test fun tirarIngredientePulaAPerguntaSeSoUmaLinhaPermite() {
        val c = Conversa(marmita().comBebidas()).comeca().escolhe("Marmita").escolhe("M").escolhe("Bife").escolhe("Nenhum")
        bebidas(c).escolhe("Água").diz("1").escolhe("Tirar ingrediente"); assertEquals(Tela.INGREDIENTES, c.m.tela)
        assertEquals("SEM cebola", c.diz("1").let { detalheDaLinha(c.carrinho[0])!!.substringAfter("acebolado ").removeSuffix(".") })
    }

    @Test fun repetirMudandoOTamanhoSoPerguntaOQueNaoCabe() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G").diz("1 2").diz("1 2").pronto().escolhe("Mudar").diz("3")
        c.escolhe("Repetir"); assertEquals(listOf("Tamanho", "Mistura", "Acompanhamentos", "Ver carrinho"), c.opcoes)
        c.escolhe("Tamanho").escolhe("M"); assertEquals("Escolha 1 mistura", c.fala.titulo)
        c.escolhe("Frango"); assertEquals(listOf(3, 1), c.carrinho.map { it.quantidade }); assertEquals(listOf(2_700L, 2_200L), c.carrinho.map { it.unidadeCents })
        assertEquals(c.carrinho[0].escolhas.porEtapa["aco"], c.carrinho[1].escolhas.porEtapa["aco"])
    }

    @Test fun repetirSemOBifeEsqueceOSemCebola() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Bife").escolhe("Nenhum").escolhe("Tirar ingrediente").diz("1")
        assertEquals(1, c.carrinho[0].sem.size)
        c.escolhe("Repetir").escolhe("Mistura").escolhe("Frango")
        assertTrue(c.carrinho[1].escolhas.semIngredientes.isEmpty()); assertEquals("a original não muda", 1, c.carrinho[0].sem.size)
    }

    @Test fun repetirAPizzaNoBrotoSemABordaDaGrande() {
        val soGrande = pizza().opcao("bor.cheddar") { it.copy(precoPorTamanho = mapOf("tam.grande" to 800L)) }
        val c = Conversa(soGrande).comeca().dizTudo("1", "2").escolhe("Calabresa").diz("1").escolhe("Repetir").escolhe("Tamanho").escolhe("Broto")
        assertFalse("a borda só não existe no broto", "Acabou" in c.avisos)
        assertEquals(listOf(5_600L, 2_800L), c.carrinho.map { it.unidadeCents })
    }
}
