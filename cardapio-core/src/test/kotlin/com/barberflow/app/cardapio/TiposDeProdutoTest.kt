package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cada tipo de cadastro nasce certo e o robô sabe vender: do rascunho novo até o carrinho. */
class TiposDeProdutoTest {
    private var n = 0
    private fun id() = "n${n++}"

    @Test fun todoTipoNasceValidoSemPrecoEEhVendidoDoJeitoDele() {
        for (tipo in TipoDeProduto.entries) {
            val (c, itemId) = novoProduto(marmita(), "c", tipo, ::id)
            assertEquals(tipo.nome, emptyList<Problema>(), conferir(c)); assertEquals(tipo.nome, 2, c.itens.size)
            assertEquals("sem preço não aparece", MotivoSumiu.SEM_PRECO, (situacao(c, itemId, SEXTA) as Situacao.Sumiu).motivo)
            val casa = c.comTodosOsPrecos().let { it.copy(itens = it.itens.filter { i -> i.id == itemId }) }
            val conversa = Conversa(casa).comeca().diz("1"); var voltas = 0; val telas = mutableSetOf(conversa.m.tela)
            while (conversa.m.tela != Tela.CARRINHO) { conversa.diz("1").pronto(); telas += conversa.m.tela; check(++voltas < 15) { "${tipo.nome}: ${conversa.texto}" } }
            assertEquals(tipo.nome, 1, conversa.carrinho.size)
            val pergunta = Tela.COMO_QUER in telas
            assertEquals("${tipo.nome}: só o que já vem pronto pergunta como quer", tipo == TipoDeProduto.COM_MUDANCAS || tipo == TipoDeProduto.COMBO, pergunta)
        }
    }

    @Test fun produtoComPerguntasNaoCaiNaListaDeVarios() {
        val base = esfirras()
        val (simples, a) = novoProduto(base, "c", TipoDeProduto.SIMPLES, ::id); assertEquals("cat", simples.itens.first { it.id == a }.categoriaId)
        val (monte, b) = novoProduto(base, "c", TipoDeProduto.MACARRAO, ::id)
        val categoria = monte.categorias.first { it.id == monte.itens.first { i -> i.id == b }.categoriaId }
        assertEquals("Macarrão", categoria.nome); assertEquals("c", categoria.cardapioId); assertEquals(emptyList<Problema>(), conferir(monte))
    }

    @Test fun oTamanhoEhDeCadaProdutoEOIngredienteEhDaCasa() {
        val (c, novo) = novoProduto(montar(setOf("marmita"), ::id), "id-que-nao-existe", TipoDeProduto.MARMITA, ::id); assertEquals("", novo); assertEquals(1, c.itens.size)
        val casa = montar(setOf("marmita"), ::id)
        val (duas, segunda) = novoProduto(casa, casa.cardapios.single().id, TipoDeProduto.MARMITA, ::id)
        fun daCasa(itemId: String, nome: String) = duas.etapas.filter { it.itemId == itemId }.flatMap { e -> duas.opcoes.filter { it.etapaId == e.id } }
            .map { o -> duas.lista.first { it.id == o.opcaoDaCasaId } }.first { it.nome == nome }.id
        val primeira = casa.itens.single().id
        assertNotEquals("a G de uma não é a da outra", daCasa(primeira, "G"), daCasa(segunda, "G")); assertEquals("o arroz é um só", daCasa(primeira, "Arroz"), daCasa(segunda, "Arroz"))
    }

    @Test fun tamanhoCriadoAMaoOuCopiadoTambemEhSoDele() {
        val base = marmita(); val g = base.lista.first { it.nome == "G" }.id
        val copia = base.comCopiaDoItem("marmita", "Marmita fit", ::id); assertEquals(emptyList<Problema>(), conferir(copia))
        val novas = copia.etapas.filter { it.itemId != "marmita" }.map { it.id }.toSet()
        assertTrue(copia.opcoes.filter { it.etapaId in novas }.none { it.opcaoDaCasaId == g }); assertEquals(2, copia.lista.count { it.nome == "G" })
        val (comItem, item) = novoItem(base, "cat", "Suco", ::id)
        val comTamanho = comItem.comEtapa(item, TipoEtapa.TAMANHO, "Tamanho", Limite(1, 1), ::id).let { it.comOpcao(it.etapas.last().id, "G", ::id) }
        assertEquals(2, comTamanho.lista.count { it.nome == "G" })
    }

    /** O produto criado como "Só nome e preço" nasce "Novo item"; virar "Cerveja lata" sem +18 venderia a menor sem perguntar. */
    @Test fun produtoComNomeDeBebidaJaNasceComMaisDezoito() {
        val novo = marmita().itens.first().copy(nome = "Novo item", alcool = false)
        assertTrue(novo.comNome("Cerveja lata").alcool); assertTrue(!novo.comNome("Refrigerante lata").alcool)
        val desligada = novo.comNome("Filé com vinho").copy(alcool = false); assertTrue("a casa desligou de propósito", !desligada.comNome("Filé com vinho da casa").alcool)
        assertTrue("corrigir o nome não desliga", novo.comNome("Cerveja lata").comNome("Lata gelada").alcool)
    }

    @Test fun cervejaJaNasceComMaisDezoito() {
        for (sim in listOf("Cerveja lata", "Chope 300 ml", "Taça de vinho", "Gin tônica", "CAIPIRINHA", "Caipirinha zero açúcar", "Dose de cachaca", "Dose de cachaça", "Uisque", "Uísque", "Saque", "Whiskey", "Chopp + batata com molho", "Batata com molho + chopp", "Refrigerante zero + cerveja", "Coca zero e cerveja lata", "Cerveja lata, coca zero")) assertTrue(sim, pareceAlcool(sim))
        for (nao in listOf("Cerveja zero", "Heineken zero", "Guaraná Antarctica", "Cerveja sem álcool", "Cerveja, sem álcool", "Cerveja lata, zero", "Filé e molho de vinho", "Molho de vinho", "Filé com molho de vinho", "Filé ao vinho", "Frango na cerveja", "Refrigerante", "Gengibre", "Rúcula", "Ginger ale")) assertTrue(nao, !pareceAlcool(nao))
        val c = hamburguer().comOpcao("adi", "Cerveja long neck", ::id); assertTrue(c.lista.last().alcool)
        val conversa = Conversa(c.comTodosOsPrecos()).comeca().escolhe("X-salada").escolhe("Colocar adicionais"); conversa.diz(conversa.numero("Cerveja"))
        assertEquals("pergunta a idade", Tela.IDADE, conversa.pronto().m.tela)
    }

    @Test fun trocarONomeDeUmaOpcaoGuardaPrecoENaoMexeEmOutroProduto() {
        val c = hamburguer(); val op = c.opcoes.first { o -> c.lista.first { it.id == o.opcaoDaCasaId }.nome == "Bacon" }
        val novo = c.comNomeDaOpcao(op.id, " Bacon crocante ", ::id)
        assertEquals("Bacon crocante", novo.lista.first { it.id == op.opcaoDaCasaId }.nome); assertEquals(c.opcoes, novo.opcoes)
        // Dois produtos com a mesma opção: só o que está aberto muda.
        val copia = c.comCopiaDoItem("xis", "X-tudo", ::id); val dela = copia.opcoes.first { it.opcaoDaCasaId == op.opcaoDaCasaId && it.id != op.id }
        val mudada = copia.comNomeDaOpcao(dela.id, "Bacon crocante", ::id)
        assertEquals("Bacon", mudada.lista.first { it.id == op.opcaoDaCasaId }.nome); assertEquals(op, mudada.opcoes.first { it.id == op.id })
        assertEquals("Bacon crocante", mudada.lista.first { l -> l.id == mudada.opcoes.first { it.id == dela.id }.opcaoDaCasaId }.nome)
        assertEquals(dela.precoCents, mudada.opcoes.first { it.id == dela.id }.precoCents); assertEquals(emptyList<Problema>(), conferir(mudada))
        // A cerveja que vira "Brahma" continua +18, mesmo que a casa já tivesse uma "Brahma" sem a marca.
        // As duas já são usadas em outra pergunta: opção que ninguém usa não volta.
        fun CardapioDaCasa.usando(id: String) = comEtapa("xis", TipoEtapa.ESCOLHA, "Extras", Limite(0, 3), ::id).let { it.copy(opcoes = it.opcoes + OpcaoDaEtapa("usa-$id", it.etapas.last().id, id, precoCents = 0)) }
        val comMarca = c.usando("brahma").copy(lista = c.lista.map { if (it.id == op.opcaoDaCasaId) it.copy(alcool = true) else it } + OpcaoDaCasa("brahma", "Brahma")).comNomeDaOpcao(op.id, "Brahma", ::id)
        assertEquals("brahma", comMarca.opcoes.first { it.id == op.id }.opcaoDaCasaId); assertTrue(comMarca.lista.first { it.id == "brahma" }.alcool)
        // A Coca-Cola da casa não vira +18 porque uma cerveja foi trocada por ela.
        val coca = c.usando("coca").copy(lista = c.lista.map { if (it.id == op.opcaoDaCasaId) it.copy(alcool = true) else it } + OpcaoDaCasa("coca", "Coca-Cola")).comNomeDaOpcao(op.id, "Coca-Cola", ::id)
        assertEquals("coca", coca.opcoes.first { it.id == op.id }.opcaoDaCasaId); assertTrue(!coca.lista.first { it.id == "coca" }.alcool)
        assertEquals("nome de irmã não vale", c, c.comNomeDaOpcao(op.id, "ovo", ::id)); assertEquals(c, c.comNomeDaOpcao(op.id, "  ", ::id))
    }

    @Test fun nomeNovoNaoHerdaOAcabouNemMudaOutraPergunta() {
        val c = hamburguer(); val op = c.opcoes.first { o -> c.lista.first { it.id == o.opcaoDaCasaId }.nome == "Bacon" }
        val copia = c.comCopiaDoItem("xis", "X-tudo", ::id).acabou(op.opcaoDaCasaId); val dela = copia.opcoes.first { it.opcaoDaCasaId == op.opcaoDaCasaId && it.id != op.id }
        val mudada = copia.comNomeDaOpcao(dela.id, "Cheddar cremoso", ::id)
        assertEquals("o cheddar nasce à venda", null, mudada.lista.first { it.nome == "Cheddar cremoso" }.acabou); assertTrue(mudada.lista.first { it.nome == "Bacon" }.acabou != null)
        // A mesma granola em duas perguntas do açaí: trocar o nome da paga não muda a grátis.
        val outra = c.comEtapa("xis", TipoEtapa.ESCOLHA, "Extras", Limite(0, 3), ::id).let { it.comOpcao(it.etapas.last().id, "Bacon", ::id) }
        val extra = outra.opcoes.last(); assertEquals(op.opcaoDaCasaId, extra.opcaoDaCasaId)
        val doisNomes = outra.comNomeDaOpcao(extra.id, "Bacon em dobro", ::id)
        assertEquals("Bacon", doisNomes.lista.first { l -> l.id == doisNomes.opcoes.first { it.id == op.id }.opcaoDaCasaId }.nome)
    }

    /** Açaí e sorvete na mesma casa: a banana de um não é a do outro. "Acabou" e o que pode tirar são de cada produto. */
    @Test fun saborNaoSeMisturaComAdicionalDoOutroProduto() {
        val casa = montar(setOf("acai", "sorvete"), ::id)
        fun etapa(tipo: TipoEtapa, nome: String) = casa.etapas.first { e -> e.tipo == tipo && nome in casa.itens.first { it.id == e.itemId }.nome }.id
        fun CardapioDaCasa.daCasa(etapaId: String, nome: String) = opcoes.filter { it.etapaId == etapaId }.map { o -> lista.first { it.id == o.opcaoDaCasaId } }.first { it.nome == nome }.id
        val doAcai = etapa(TipoEtapa.ESCOLHA, "Açaí"); val doSorvete = etapa(TipoEtapa.SABORES, "Sorvete"); val banana = casa.daCasa(doAcai, "Banana")
        val sabor = casa.comOpcao(doSorvete, "Banana", ::id); assertNotEquals(banana, sabor.daCasa(doSorvete, "Banana")); assertEquals(emptyList<Problema>(), conferir(sabor))
        assertTrue("nem é sugerida", casa.reaproveitaveisEm(doSorvete).none { it.id == banana })
        val creme = casa.opcoes.first { it.etapaId == doSorvete }
        assertNotEquals("trocar o nome também não junta", banana, casa.comNomeDaOpcao(creme.id, "Banana", ::id).daCasa(doSorvete, "Banana"))
        val adicional = casa.comOpcao(doAcai, "Flocos", ::id); assertNotEquals(casa.daCasa(doSorvete, "Flocos"), adicional.daCasa(doAcai, "Flocos"))
    }

    @Test fun categoriaCheiaNaoTravaOProdutoNovo() {
        var casa = esfirras().let { c -> c.copy(itens = c.itens.take(1)) }; val primeiro = casa.itens.single()
        casa = casa.copy(itens = (1..MAX_VARIOS).map { primeiro.copy(id = "e$it", nome = "Esfirra $it", ordem = it) }); assertEquals(emptyList<Problema>(), conferir(casa))
        val (nova, novo) = novoProduto(casa, "c", TipoDeProduto.SIMPLES, ::id)
        assertNotEquals("cat", nova.itens.first { it.id == novo }.categoriaId); assertEquals(emptyList<Problema>(), conferir(nova))
        assertTrue("e ele não se muda para a cheia", categoriasPara(nova, novo).none { it.id == "cat" })
        assertEquals("cópia desligada sumiria da tela", casa, casa.comCopiaDoItem("e1", "Esfirra nova", ::id))
    }

    @Test fun variosDeUmaVezSoParaCategoriaSemPerguntas() {
        val c = esfirras(); val desligada = c.comVariosDeUmaVez("cat", false)
        assertEquals(false, desligada.categorias.single().variosDeUmaVez); assertEquals(c, desligada.comVariosDeUmaVez("cat", true))
        val m = marmita(); val id = m.itens.single().categoriaId; assertEquals("marmita pergunta", m, m.comVariosDeUmaVez(id, true))
        assertEquals(false, m.podeVariosDeUmaVez(id)); assertTrue(c.podeVariosDeUmaVez("cat"))
    }

    @Test fun perguntaDesligadaNaoPrendeOItemForaDosVarios() {
        val m = marmita().let { c -> c.copy(etapas = c.etapas.map { it.copy(ativa = false) }, categorias = c.categorias + Categoria("varios", "c", "Vários", variosDeUmaVez = true, ordem = 5)) }
        assertTrue(m.podeVariosDeUmaVez(m.itens.single().categoriaId))
        val cardapio = m.categorias.first { it.id == m.itens.single().categoriaId }.cardapioId
        val mesma = m.copy(categorias = m.categorias.map { it.copy(cardapioId = cardapio) })
        assertTrue("as duas telas dizem a mesma coisa", categoriasPara(mesma, "marmita").any { it.id == "varios" })
    }

    /** Pizza de calabresa num cardápio novo: acabar lá não pode acabar aqui. */
    @Test fun produtoNovoNaoPegaSaborDeOutroCardapio() {
        val a = montar(setOf("pizza"), ::id); val deA = a.saboresDoCardapio(a.cardapios.single().id)
        val casa = a.copy(cardapios = a.cardapios + Cardapio("b", "Almoço", TipoCardapio.PRINCIPAL, ordem = 9))
        val (la, _) = novoProduto(casa, "b", TipoDeProduto.PIZZA, ::id); val deB = la.saboresDoCardapio("b")
        assertTrue(deB.isNotEmpty()); assertTrue("nenhum sabor em comum", (deA intersect deB).isEmpty()); assertEquals(emptyList<Problema>(), conferir(la))
        val (aqui, _) = novoProduto(casa, a.cardapios.single().id, TipoDeProduto.PIZZA, ::id)
        assertEquals("no mesmo cardápio é o mesmo sabor", a.lista.count { it.nome == "Calabresa" }, aqui.lista.count { it.nome == "Calabresa" })
    }

    @Test fun grupoComOMesmoNomeNaoViraOutro() {
        val c = pizza(); val sab = c.etapas.first { it.tipo == TipoEtapa.SABORES }.id; val (a, b) = c.opcoes.filter { it.etapaId == sab }
        val doces = c.comGrupoDaOpcao(a.id, " Doces ").comGrupoDaOpcao(b.id, "doces")
        assertEquals(listOf("Doces", "Doces"), listOf(a, b).map { o -> doces.opcoes.first { it.id == o.id }.grupo }); assertEquals(emptyList<Problema>(), conferir(doces))
        assertEquals(null, doces.comGrupoDaOpcao(a.id, " ").opcoes.first { it.id == a.id }.grupo)
    }

    @Test fun aCasaNuncaFicaSemCardapioComHorario() {
        val c = marmita(); val unico = c.cardapios.single().id; val horarios = oDiaTodo(c)
        assertEquals(c, c.comTipo(unico, TipoCardapio.ACOMPANHANTE, horarios))
        val dois = c.copy(cardapios = c.cardapios + Cardapio("doces", "Doces", ordem = 1)); val junto = dois.comTipo("doces", TipoCardapio.ACOMPANHANTE, horarios)
        assertEquals(TipoCardapio.ACOMPANHANTE, junto.cardapios.last().tipo); assertEquals(junto, junto.comTipo(unico, TipoCardapio.ACOMPANHANTE, horarios)); assertEquals(dois, junto.comTipo("doces", TipoCardapio.PRINCIPAL, horarios))
        assertEquals("o outro ainda não tem horário", dois, dois.comTipo(unico, TipoCardapio.ACOMPANHANTE, horarios))
    }

    /** Hot roll, esfirra especial, suco: a casa escreve o que vai dentro, e o cliente precisa ler antes de escolher. */
    @Test fun descricaoApareceNaListaDeVarios() {
        val c = esfirras().let { it.copy(itens = it.itens.mapIndexed { i, item -> if (i == 0) item.copy(descricao = "Com limão e pimenta") else item }) }
        assertTrue(Conversa(c).comeca().texto.contains("\n_Com limão e pimenta_\n"))
        val muitas = c.copy(itens = (1..MAX_VARIOS).map { c.itens.first().copy(id = "e$it", nome = "Esfirra $it", descricao = "x".repeat(240), ordem = it) })
        assertTrue("trinta descrições compridas não cabem no WhatsApp", Conversa(muitas).comeca().texto.length < MAX_MENSAGEM)
    }

    @Test fun oItemMudaDeCategoria() {
        val casa = montar(setOf("doces"), ::id); val cardapio = casa.cardapios.single().id
        val (c, bolo) = novoProduto(casa, cardapio, TipoDeProduto.SIMPLES, ::id)
        val bolos = c.categorias.first { it.nome == "Bolos" }
        assertTrue(bolos in categoriasPara(c, bolo)); val la = c.comCategoria(bolo, bolos.id); assertEquals(bolos.id, la.itens.first { it.id == bolo }.categoriaId)
        assertEquals("vai para o fim", la.itens.filter { it.categoriaId == bolos.id }.maxOf { it.ordem }, la.itens.first { it.id == bolo }.ordem)
        val nova = c.comNovaCategoria(bolo, " Tortas ", ::id); assertEquals("Tortas", nova.categorias.first { k -> k.id == nova.itens.first { it.id == bolo }.categoriaId }.nome)
        assertEquals("nome que já existe não vira segunda categoria", la, c.comNovaCategoria(bolo, "bolos", ::id))
        assertEquals("Bolos caseiros", c.comNomeDaCategoria(bolos.id, "Bolos caseiros").categorias.first { it.id == bolos.id }.nome)
        // Item com perguntas não cabe na lista de vários de uma vez.
        val (e, monte) = novoProduto(esfirras(), "c", TipoDeProduto.MACARRAO, ::id); assertTrue(categoriasPara(e, monte).none { it.variosDeUmaVez }); assertEquals(e, e.comCategoria(monte, "cat"))
    }

    @Test fun bebidaComGeloNaoCriaLanchesEmBebidas() {
        val casa = montar(setOf("marmita", "bebidas"), ::id); val bebidas = casa.cardapios.first { it.nome == "Bebidas" }.id
        val (c, suco) = novoProduto(casa, bebidas, TipoDeProduto.COM_MUDANCAS, ::id)
        assertEquals("Mais opções", c.categorias.first { k -> k.id == c.itens.first { it.id == suco }.categoriaId }.nome)
    }

    @Test fun perguntaDesligadaAparecePraPoderLigar() {
        val c = montar(setOf("hamburguer"), ::id); val item = c.itens.first { i -> c.etapas.any { it.itemId == i.id && !it.ativa } }
        val linha = perguntasDesligadas(c, item.id).single(); assertEquals("Desligada: o cliente não vê", linha.regra)
        assertTrue(linhasDasEtapas(c, item.id).none { it.etapaId == linha.etapaId }); assertEquals(linhasDasEtapas(c, item.id).size + 1, linha.numero)
        assertEquals(emptyList<LinhaDaEtapa>(), perguntasDesligadas(c.copy(etapas = c.etapas.map { it.copy(ativa = true) }), item.id))
    }

    @Test fun porTamanhoNaPizzaQueTinhaPrecoUnicoNosSaboresNaoTravaOSalvar() {
        val c = pizza().let { k -> k.semEtapa(k.etapas.first { it.tipo == TipoEtapa.TAMANHO }.id) }
        val sabores = c.etapas.first { it.tipo == TipoEtapa.SABORES }.id
        val comPreco = c.copy(opcoes = c.opcoes.map { if (it.etapaId == sabores) it.copy(precoCents = 4_000) else it })
        val depois = comPreco.comEtapa("pizza", TipoEtapa.TAMANHO, "Tamanho", Limite(1, 1), ::id)
        assertTrue(conferir(depois).none { it.defeito == Defeito.PRECO_EM_DOIS_LUGARES })
    }

    @Test fun nomesCurtosParaATela() = TipoDeProduto.entries.forEach { assertTrue(it.nome, it.nome.length <= 26); assertTrue(it.explica, it.explica.length <= 48) }

    /** O tamanho da mensagem é quem decide: vinte descrições de 80 letras cabem, e sumiam todas. */
    @Test fun vinteDescricoesCurtasAparecem() {
        val c = esfirras()
        val vinte = c.copy(itens = (1..20).map { c.itens.first().copy(id = "e$it", nome = "Esfirra $it", descricao = "y".repeat(80), ordem = it) })
        val texto = Conversa(vinte).comeca().texto
        assertEquals(20, texto.split("y".repeat(80)).size - 1)
        assertTrue("${texto.length}", texto.length <= MAX_MENSAGEM)
    }
}
