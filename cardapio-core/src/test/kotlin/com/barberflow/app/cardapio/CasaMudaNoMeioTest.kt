package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A casa mexe no cardápio enquanto o cliente responde. Nada entra, sai ou muda de preço sem ele saber. */
class CasaMudaNoMeioTest {
    private fun CardapioDaCasa.cervejaSemAviso() = item("cerveja") { it.copy(alcool = false) }
    private fun Conversa.cervejaViraAlcool() = muda { it.item("cerveja") { i -> i.copy(alcool = true) } }

    @Test fun bebidaQueViraAlcoolicaNaPerguntaDaQuantidade() {
        val c = Conversa(marmita().comBebidas().cervejaSemAviso()).comeca().escolhe("Bebidas").escolhe("Cerveja")
        assertEquals(Tela.QUANTAS, c.m.tela)
        c.cervejaViraAlcool().diz("2"); assertEquals(Tela.IDADE, c.m.tela); assertTrue(c.refeita); assertTrue(c.carrinho.isEmpty())
        c.diz("1").diz("2"); assertEquals(2, c.carrinho.single().quantidade); assertEquals(true, c.m.maiorDeIdade)
    }

    @Test fun menorNaoLevaBebidaQueViraAlcoolica() {
        val c = Conversa(marmita().comBebidas().cervejaSemAviso()).comeca().escolhe("Bebidas").escolhe("Cerveja")
        c.m = c.m.copy(maiorDeIdade = false)
        c.cervejaViraAlcool().diz("2"); assertTrue(c.carrinho.isEmpty()); assertEquals("Cerveja 600 ml não pode entrar no pedido: é só para maiores de 18.", c.avisos)
    }

    private fun CardapioDaCasa.opcaoDaCasa(id: String, f: (OpcaoDaCasa) -> OpcaoDaCasa) = copy(lista = lista.map { if (it.id == id) f(it) else it })
    private fun CardapioDaCasa.idNaLista(nome: String) = lista.first { it.nome.startsWith(nome) }.id

    /** O número era do que ele leu: "1 Frango grelhado" não pode virar carne de panela, nem R$ 20,00 virar R$ 25,00, sem ele ver. */
    @Test fun nomeOuPrecoTrocadoDepoisDaListaMostraDeNovo() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M"); val n = c.numero("Frango")
        c.muda { it.opcaoDaCasa(it.idNaLista("Frango")) { o -> o.copy(nome = "Carne de panela") } }.diz(n)
        assertEquals("mis", c.m.etapaId); assertTrue(c.refeita); assertTrue(c.avisos, c.avisos.startsWith("A casa mudou agora: Carne de panela")); assertTrue(c.m.marcados.isEmpty())
        c.diz(n); assertEquals("visto, o mesmo número vale", "", c.avisos); assertEquals("aco", c.m.etapaId)
        val p = Conversa(hamburguer()).comeca(); val x = p.numero("X-salada"); val id = p.m.mostrados[x.toInt() - 1].substringAfter(':')
        p.muda { it.item(id) { i -> i.copy(precoCents = i.precoCents!! + 500) } }.diz(x); assertEquals(Tela.ITENS, p.m.tela); assertTrue(p.refeita)
        // Mudar outro item, ou só a descrição deste, não atrapalha quem já escolheu.
        val q = Conversa(hamburguer()).comeca(); q.muda { c0 -> c0.copy(itens = c0.itens.map { if (it.id == id) it.copy(descricao = "Novo") else it.copy(precoCents = it.precoCents?.plus(100)) }) }.diz(x)
        assertEquals(Tela.COMO_QUER, q.m.tela)
    }

    @Test fun tamanhoQueAcabaNaPerguntaDoSaborNaoInventaPreco() {
        val c = Conversa(pizza()).comeca().escolhe("Pizza").escolhe("Grande"); assertEquals("sab", c.m.etapaId)
        c.muda { it.acabou("grande") }.diz("1"); assertEquals("Acabou agora: Grande.", c.avisos); assertEquals("tam", c.m.etapaId); assertTrue(c.refeita)
    }

    /** Dez itens por página: com um novo na frente, o décimo vai para a segunda, e o preço novo dele não pode passar calado. */
    @Test fun itemQueMudouDePaginaComPrecoNovoEhDito() {
        val base = hamburguer().let { b -> val x = b.itens.first(); b.copy(itens = (1..10).map { Item("i$it", x.categoriaId, "Lanche $it", precoCents = 1_000, ordem = it) }) }
        fun mexe(preco: Long) = Conversa(base).comeca().muda { b -> b.item("i10") { it.copy(precoCents = preco) }.let { n -> n.copy(itens = n.itens + Item("i0", n.itens.first().categoriaId, "Novo", precoCents = 900, ordem = 0)) } }.diz("10")
        val c = mexe(2_000); assertTrue(c.avisos, c.avisos.startsWith("A casa mudou agora: Lanche 10, R$ 20,00")); assertTrue(c.carrinho.isEmpty())
        assertEquals("só mudou de lugar", "i10", mexe(1_000).carrinho.single().itemId)
    }

    @Test fun conversaDeAntesDestaVersaoSegueNormal() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M"); c.m = c.m.copy(lidos = emptyList()); val n = c.numero("Frango")
        c.muda { it.opcaoDaCasa(it.idNaLista("Frango")) { o -> o.copy(nome = "Carne de panela") } }.diz(n); assertEquals("aco", c.m.etapaId)
    }

    /** A casa segue aberta pela pizza: responder mistura e salada para só então ouvir "encerrado" é tempo perdido. */
    @Test fun cardapioQueFechaNoMeioEhDitoNaHora() {
        val base = marmita().comBebidas(); val principal = base.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }
        val outro = Cardapio("jantar", "Jantar", TipoCardapio.PRINCIPAL); val cat = Categoria("cat-j", "jantar", "Pratos")
        val dois = base.copy(cardapios = base.cardapios + outro, categorias = base.categorias + cat, itens = base.itens + Item("prato-j", "cat-j", "Prato da noite", precoCents = 2_000))
        val c = Conversa(dois).comeca().escolhe(principal.nome).escolhe("M"); assertEquals("mis", c.m.etapaId)
        c.turnos = c.turnos.filterNot { it.cardapioId == principal.id }; c.diz("1")
        assertEquals("${principal.nome}: pedidos encerrados por agora.", c.avisos); assertTrue(c.refeita); assertTrue(c.carrinho.isEmpty()); assertNull(c.m.rascunho)
    }

    @Test fun semComidaABebidaNaoAbrePedidoSozinha() {
        val semMistura = marmita().comBebidas().acabou("frango", "bife")
        assertTrue(Conversa(semMistura).comeca().passo is Passo.NadaAVenda)
        val c = Conversa(marmita().comBebidas()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1 2 4"); c.cardapio = semMistura
        assertTrue("quem já tem marmita ainda junta a bebida", c.escolhe("Pedir mais").let { v -> v.opcoes.any { "Água" in it || "Bebidas" in it } })
    }

    @Test fun depoisDoTurnoSoDiminuiAQuantidade() {
        val c = Conversa(marmita(), quando = "2026-12-25T13:58:00", turnos = listOf(Turno("a", "c", 5, 540, 660, 840))).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1 2 4")
        c.escolhe("Mudar quantidade").diz("3"); assertEquals(3, c.carrinho.single().quantidade)
        c.quando = "2026-12-25T14:05:00"
        c.escolhe("Mudar quantidade").diz("10"); assertEquals(3, c.carrinho.single().quantidade); assertTrue(c.avisos, "encerrados" in c.avisos)
        c.escolhe("Mudar quantidade").diz("2"); assertEquals(2, c.carrinho.single().quantidade)
    }

    @Test fun oQueAindaAbreHojeSoSeTiverAlgoEComODiaCerto() {
        val base = marmita(); val principal = base.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }.id
        fun com(itemNoite: Boolean) = base.copy(cardapios = base.cardapios + Cardapio("mad", "Madrugada", TipoCardapio.PRINCIPAL), categorias = base.categorias + Categoria("cat-m", "mad", "Lanches"),
            itens = if (itemNoite) base.itens + Item("lanche", "cat-m", "Lanche", precoCents = 2_000) else base.itens)
        val turnos = listOf(Turno("m", principal, 5, 600, 660, 1_410), Turno("n", "mad", 5, 1_470, 1_470, 1_740))
        val c = Conversa(com(true), quando = "2026-12-25T20:00:00", turnos = turnos).comeca(); assertTrue(c.texto, "Madrugada: amanhã a partir das 0h30" in c.texto)
        assertFalse(Conversa(com(false), quando = "2026-12-25T20:00:00", turnos = turnos).comeca().texto.contains("Madrugada"))
        assertEquals("Amanhã: pedidos a partir das 0h30", estadoDoCardapio(com(true), turnos, CasaAgora(), "mad", hora("2026-12-25T20:00:00"), SP).detalhe)
    }

    @Test fun semCebolaNuncaSomeCalado() {
        fun tirou() = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Tirar").let { it.diz(it.numero("Cebola")) }.let { if (it.m.tela == Tela.INGREDIENTES) it.pronto() else it }
        val c = tirou(); assertTrue(c.texto, "SEM cebola" in c.texto); val id = c.m.rascunho!!.itemId
        c.muda { it.item(id) { i -> i.copy(retiraveis = emptyList()) } }.escolhe("Pronto")
        assertTrue(c.carrinho.isEmpty()); assertEquals("X-salada: a casa mudou o que dá para tirar. Confira se ficou como você quer.", c.avisos); assertTrue(c.refeita)
        c.escolhe("Quero assim"); assertEquals(1, c.carrinho.size)
        val igual = tirou().escolhe("Pronto"); assertEquals("", igual.avisos); assertEquals(1, igual.carrinho.size)
    }

    @Test fun oQueFoiApagadoNaoDeixaAvisoPelaMetade() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M"); val n = c.numero("Frango")
        c.muda { b -> val id = b.idNaLista("Frango"); b.copy(lista = b.lista.filterNot { it.id == id }, opcoes = b.opcoes.filterNot { it.opcaoDaCasaId == id }) }.diz(n)
        assertEquals("O que você escolheu não está mais à venda.", c.avisos); assertEquals("mis", c.m.etapaId)
        assertEquals("Acabou agora: Suco.", Avisos.acabou(listOf("", "Suco"))); assertEquals("", Avisos.acabou(emptyList()))
    }

    /** O refrigerante de Bebidas e o do combo são o mesmo na geladeira. A tela pergunta; o motor só acha. */
    @Test fun mesmoProdutoEmOutroLugarEhAchado() {
        var n = 0; val dia = java.time.LocalDate.parse("2026-12-25")
        val c = montar(setOf("hamburguer", "bebidas")) { "x${n++}" }.let { novoProduto(it, it.cardapios.first().id, TipoDeProduto.COMBO) { "y${n++}" }.first }; val item = c.itens.first { it.nome == "Refrigerante lata" }
        val opcao = c.lista.first { it.nome == "Refrigerante lata" }
        val apagado = c.item(item.id) { it.copy(acabou = Acabou(dia)) }
        val achado = mesmoNomeEmOutroLugar(apagado, " refrigerante LATA", ligado = false, dia = dia, foraItem = item.id)!!
        assertEquals(setOf(opcao.id), achado.opcoes); assertTrue(achado.itens.isEmpty()); assertEquals(listOf("Combo"), achado.onde)
        assertNull("já está como ela quer", mesmoNomeEmOutroLugar(apagado.opcaoDaCasa(opcao.id) { it.copy(acabou = Acabou(null)) }, "Refrigerante lata", false, dia, foraItem = item.id))
        val volta = mesmoNomeEmOutroLugar(apagado, "Refrigerante lata", ligado = true, dia = dia, foraOpcao = opcao.id)!!
        assertEquals(setOf(item.id), volta.itens); assertEquals(listOf("Bebidas"), volta.onde)
        assertNull(mesmoNomeEmOutroLugar(c, "Não existe", false, dia)); assertNull(mesmoNomeEmOutroLugar(c, " ", false, dia))
    }

    @Test fun etapaOpcionalQueEsvaziouEhDita() {
        fun naBorda() = Conversa(pizza()).comeca().escolhe("Pizza").escolhe("Grande").escolhe("Calabresa").muda { c -> c.copy(opcoes = c.opcoes.map { if (it.etapaId == "bor") it.copy(ativa = false) else it }) }
        for (c in listOf(naBorda().diz("tem catupiry?"), naBorda().diz("9"), naBorda().deNovo())) {
            assertTrue(c.avisos, c.avisos.startsWith("Acabou agora: ")); assertFalse(c.avisos, c.avisos.contains("Não ent")); assertTrue(c.refeita); assertEquals(Tela.CARRINHO, c.m.tela)
        }
    }

    @Test fun tamanhoQueAcabouPodeSerTrocado() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").muda { it.copy(opcoes = it.opcoes.map { o -> if (o.id == "tam.m") o.copy(ativa = false) else o }) }.diz("1")
        assertEquals("Acabou agora: M.", c.avisos); assertEquals("tam", c.m.etapaId)
        assertEquals("a escolha nova vale", "mis", c.escolhe("G").m.etapaId); assertEquals("", c.avisos)
    }

    @Test fun precoQueSobeJuntoComOutraMudancaEhDito() {
        val c = Conversa(pizza()).comeca().escolhe("Pizza").escolhe("Grande").escolhe("Calabresa").diz("1"); val antes = c.total
        c.muda { it.copy(opcoes = it.opcoes.map { o -> when { o.etapaId == "bor" -> o.copy(ativa = false); o.precoPorTamanho.isNotEmpty() -> o.copy(precoPorTamanho = o.precoPorTamanho.mapValues { p -> p.value + 5_000 }); else -> o } }) }.confere()
        assertEquals(2, c.conferido.mudancas.size); assertEquals(Mudanca.Preco("Pizza grande", antes, c.total), c.conferido.mudancas.last())
    }

    @Test fun precoDeUmaLinhaNaoEscondeODaOutra() {
        val base = hamburguer().comBebidas().etapa("ponto") { it.copy(ativa = false) }
        val c = Conversa(base).comeca().escolhe("Bebidas").escolhe("Água").diz("1").escolhe("Pedir mais").escolhe("X-salada")
        c.escolhe("Quero assim"); assertEquals(2, c.carrinho.size); val antes = c.carrinho[1].unidadeCents
        c.muda { it.etapa("ponto") { e -> e.copy(ativa = true) }.item("agua") { i -> i.copy(precoCents = 500) }.item(c.carrinho[1].itemId) { i -> i.copy(precoCents = i.precoCents!! + 1_000) } }.confere()
        while (c.passo is Passo.Mostrar) c.diz("1")
        assertTrue("${c.conferido.mudancas}", c.conferido.mudancas.containsAll(listOf(Mudanca.Preco("Água", 400, 500), Mudanca.Preco("X-salada", antes, antes + 1_000))))
    }

    @Test fun adicionaisSemPrecoNaoContamComoEtapa() {
        val c = Conversa(modeloPastelSemAdicionais()).comeca(); val nome = c.opcoes.first().substringBefore(',')
        c.diz("1"); assertEquals("Contém glúten. Tem alergia? Fale com a casa antes de pedir.", c.avisos); assertFalse("${c.opcoes}", "Repetir com mudança" in c.opcoes)
        c.escolhe("Pedir mais").escolhe(nome); assertEquals("dois iguais numa linha só", 2, c.carrinho.single().quantidade)
    }
    private fun modeloPastelSemAdicionais(): CardapioDaCasa {
        var n = 0
        return montar(setOf("pastel")) { "x${n++}" }.let { c -> c.copy(itens = c.itens.map { it.copy(precoCents = 1_200, contem = setOf(Contem.GLUTEN)) }) }
    }

    @Test fun repetirMudandoEtapaQueAcabouNaoCriaItem() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1 2").pronto().escolhe("Repetir"); assertEquals(Tela.QUAL_ETAPA, c.m.tela)
        c.muda { it.etapa("aco") { e -> e.copy(ativa = false) } }.escolhe("Acompanhamentos")
        assertEquals(1, c.carrinho.size); assertTrue(c.avisos, c.avisos.startsWith("Acabou agora: ")); assertTrue(c.refeita)
    }

    @Test fun limiteQueMudouEhExplicado() {
        val c = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G"); assertEquals(2, c.m.limite.max)
        c.muda { it.etapa("mis") { e -> e.copy(limitePorTamanho = emptyMap(), limite = Limite(1, 1)) } }.diz("1 2")
        assertEquals("Aqui é um número só.", c.avisos); assertTrue(c.refeita); assertEquals("mis", c.m.etapaId)
        val d = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("G").diz("1 2").diz("1").pronto()
        d.muda { it.etapa("mis") { e -> e.copy(limitePorTamanho = emptyMap(), limite = Limite(1, 1)) } }.confere()
        assertEquals("Marmita G: a casa mudou as opções deste item.", d.avisos); assertEquals(1, d.diz("1").conferido.mudancas.size)
    }

    @Test fun menorQueEscolheuChopeRecebeListaNova() {
        val c = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Colocar bebida"); assertEquals("beb", c.m.etapaId)
        c.escolhe("Chope"); assertEquals(Tela.IDADE, c.m.tela)
        c.diz("2"); assertEquals("beb", c.m.etapaId); assertTrue("os números mudaram", c.refeita); assertFalse(c.opcoes.any { it.startsWith("Chope") })
    }

    @Test fun repetirSemNadaAVendaNaoPerdeOCarrinho() {
        val velho = Conversa(marmita().comBebidas()).comeca().escolhe("Bebidas").escolhe("Água").diz("1").carrinho
        val c = Conversa(marmita().comBebidas()).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1 2").pronto(); val antes = c.carrinho
        c.muda { it.item("agua") { i -> i.copy(ativo = false) } }.repete(velho)
        assertEquals(antes, c.carrinho); assertTrue(c.avisos, c.avisos.contains("Água")); assertTrue(c.refeita)
    }

    @Test fun opcaoAlcoolicaDeMenorNaoViraAcabou() {
        val c = Conversa(hamburguer()).comeca(); val alcool = c.cardapio.lista.filter { it.alcool }.map { it.nome }
        assertTrue("o exemplo precisa ter bebida alcoólica no combo", alcool.isNotEmpty()); assertNull(c.m.maiorDeIdade)
        val opcao = c.cardapio.opcoes.first { o -> c.cardapio.lista.first { it.id == o.opcaoDaCasaId }.alcool }
        val item = c.cardapio.vende(c.cardapio.etapas.first { it.id == opcao.etapaId }.itemId)
        val escolhas = Escolhas(item.etapas.associate { e -> e.etapa.id to if (e.etapa.id == opcao.etapaId) listOf(opcao.id) else e.opcoes.take(e.etapa.limite.min).map { it.id } })
        c.m = Montagem(maiorDeIdade = false, carrinho = listOf(montarLinha(item, c.cardapio.cardapios.first().id, escolhas)!!)); c.confere()
        while (c.passo is Passo.Mostrar) c.diz("${c.m.mostrados.indexOf(NENHUM) + 1}")
        assertTrue("${c.conferido.mudancas}", Mudanca.SoMaior(alcool.single()) in c.conferido.mudancas); assertTrue("${c.conferido.mudancas}", c.conferido.mudancas.none { it is Mudanca.Acabou })
    }
}
