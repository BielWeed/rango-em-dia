package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Busca por nome no cardápio: da frase escrita até entrar no fluxo normal do item. */
class BuscaTest {
    private fun comPratos(): CardapioDaCasa = marmita().let { base ->
        base.copy(
            categorias = base.categorias + Categoria("pratos", "c", "Pratos", ordem = 1),
            itens = base.itens + listOf(
                Item("parm", "pratos", "Parmegiana de frango", descricao = "Com arroz e fritas", precoCents = 3_200, ordem = 0),
                Item("acai", "pratos", "Açaí na tigela", precoCents = 1_800, ordem = 1),
            ),
        )
    }

    // ---- Acerto exato, sem acento, erro de escrita e fluxo normal

    @Test fun certoSemAcentoComFraseEErroDeEscrita() {
        val c = Conversa(comPratos()).comeca()

        c.busca("Açaí")
        assertEquals(Tela.BUSCA, c.m.tela)
        assertEquals("É esse?", c.fala.titulo)
        assertEquals(Estilo.CARDAPIO, c.fala.emoji)
        assertEquals(listOf("Açaí na tigela, R$ 18,00", "Ver o cardápio"), c.opcoes)

        c.busca("acai")
        assertEquals("É esse?", c.fala.titulo)
        assertEquals(listOf("item:acai"), c.m.achados)

        c.busca("quero uma parmegiana")
        assertEquals("É esse?", c.fala.titulo)
        assertEquals("Parmegiana de frango, R$ 32,00\nCom arroz e fritas", c.opcoes.first())
        assertTrue(c.carrinho.isEmpty())

        c.busca("parmejiana")
        assertEquals("Você quis dizer?", c.fala.titulo)
        assertEquals(listOf("item:parm"), c.m.achados)
    }

    @Test fun escolherItemDaBuscaSegueCaminhoNormalESoEntraNoCarrinhoNoFim() {
        val c = Conversa(comPratos()).comeca().busca("quero uma marmita")
        assertEquals(Tela.BUSCA, c.m.tela)
        assertEquals("É esse?", c.fala.titulo)
        assertEquals(listOf("Marmita, a partir de R$ 18,00", "Ver o cardápio"), c.opcoes)
        assertTrue(c.carrinho.isEmpty())

        c.diz("1")
        assertEquals(Tela.ETAPA, c.m.tela)
        assertEquals("tam", c.m.etapaId)
        assertEquals("c", c.m.cardapioId)
        assertEquals("cat", c.m.categoriaId)
        assertEquals(emptyList<String>(), c.m.achados)
        assertEquals("", c.m.procurado)
        assertNull(c.m.tipoDeAchado)
        assertTrue("nada entra no carrinho antes de completar as etapas", c.carrinho.isEmpty())

        c.escolhe("M").escolhe("Frango").diz("1 2 4")
        assertEquals(Tela.CARRINHO, c.m.tela)
        assertEquals(1, c.carrinho.size)
        assertEquals("marmita", c.carrinho.single().itemId)
    }

    @Test fun voltarDaBuscaAbreOCardapioELimpaEstado() {
        val c = Conversa(comPratos()).comeca().busca("parmegiana")
        assertEquals(Tela.BUSCA, c.m.tela)
        c.escolhe("Ver o cardápio")
        assertEquals(Tela.INICIO, c.m.tela)
        assertEquals(emptyList<String>(), c.m.achados)
        assertEquals("", c.m.procurado)
        assertNull(c.m.tipoDeAchado)
    }

    // ---- Sabores e deduplicação item + sabor

    @Test fun saborDePizzaMostraEAvisaNaEscolha() {
        val c = Conversa(pizza()).comeca().busca("calabresa")
        assertEquals(Tela.BUSCA, c.m.tela)
        assertEquals("É esse?", c.fala.titulo)
        assertEquals(listOf("Pizza, sabor Calabresa", "Ver o cardápio"), c.opcoes)
        assertEquals(listOf("sabor:pizza:sab.calabresa"), c.m.achados)
        assertTrue(c.carrinho.isEmpty())

        c.diz("1")
        assertEquals(Tela.ETAPA, c.m.tela)
        assertEquals("tam", c.m.etapaId)
        assertTrue(c.avisos, "Na pergunta do sabor, escolha *Calabresa*." in c.fala.avisos)
        assertEquals(emptyList<String>(), c.m.achados)
        assertTrue(c.carrinho.isEmpty())

        val erro = Conversa(pizza()).comeca().busca("portugesa")
        assertEquals("Você quis dizer?", erro.fala.titulo)
        assertEquals("Pizza, sabor Portuguesa", erro.opcoes.first())
    }

    @Test fun mesmoItemESaborDeduplicaQuandoNomeDoItemCasou() {
        val soPizza = Conversa(pizza()).comeca().busca("pizza")
        assertEquals(listOf("item:pizza"), soPizza.m.achados)
        assertEquals("É esse?", soPizza.fala.titulo)
        assertEquals(listOf("Pizza, a partir de R$ 28,00", "Ver o cardápio"), soPizza.opcoes)

        // Quando o nome do item não casou ("Pizza"), mas descrição e sabor casaram, mostra os dois.
        val comVeg = pizza().let { p ->
            p.item("pizza") { it.copy(descricao = "Tem opções vegetarianas") }.copy(
                opcoes = p.opcoes + OpcaoDaEtapa("sab.veg", "sab", "veg", precoPorTamanho = mapOf("tam.broto" to 3_000L, "tam.grande" to 5_000L)),
                lista = p.lista + OpcaoDaCasa("veg", "Especial vegetariana"),
            )
        }
        val ambos = Conversa(comVeg).comeca().busca("vegetariano")
        assertEquals(listOf("sabor:pizza:sab.veg", "item:pizza"), ambos.m.achados)

        // Quando o nome do item também casa, o sabor duplicado do mesmo item sai.
        val itemVeg = comVeg.item("pizza") { it.copy(nome = "Pizza vegetariana") }
        val soItem = Conversa(itemVeg).comeca().busca("vegetariano")
        assertEquals(listOf("item:pizza"), soItem.m.achados)
    }

    // ---- Tipo, equivalentes, ingrediente retirável, descrição e ordem

    @Test fun tipoEquivalenteRetiravelDescricaoEOrdemPorNome() {
        val c = Conversa(hamburguer().comBebidas()).comeca()

        c.busca("bebida")
        assertEquals("Achei no cardápio", c.fala.titulo)
        assertEquals(listOf("Água, R$ 4,00", "Cerveja 600 ml, R$ 16,00", "Refrigerante lata, R$ 6,00", "Ver o cardápio"), c.opcoes)
        // Categoria variosDeUmaVez: escolher 1 vai para a pergunta da quantidade daquele item.
        c.diz("1")
        assertEquals(Tela.QUANTAS, c.m.tela)
        assertEquals(listOf("agua"), c.m.escolhidos)
        c.diz("2")
        assertEquals(Tela.CARRINHO, c.m.tela)
        assertEquals(2, c.carrinho.single().quantidade)

        val refri = Conversa(hamburguer().comBebidas()).comeca().busca("refri")
        assertEquals("É esse?", refri.fala.titulo)
        assertEquals(listOf("item:refri"), refri.m.achados)

        // Ingrediente retirável ("Tomate" em X-salada).
        val tomate = Conversa(hamburguer()).comeca().busca("tomate")
        assertEquals("Achei no cardápio", tomate.fala.titulo)
        assertEquals(listOf("item:xis"), tomate.m.achados)

        // Opção de etapa ESCOLHA ("Feijão" na marmita).
        val feijao = Conversa(marmita()).comeca().busca("feijao")
        assertEquals(listOf("item:marmita"), feijao.m.achados)

        // Descrição pura e quem tem no nome vem primeiro (mesmo com ordem maior no cardápio).
        val lanches = hamburguer().let { h ->
            h.item("xis") { it.copy(descricao = "Pão artesanal com bacon crocante", ordem = 0) }
                .let { it.copy(itens = it.itens + Item("xbacon", "cat", "X-bacon", precoCents = 2_900, ordem = 1)) }
        }
        val artesanal = Conversa(lanches).comeca().busca("artesanal")
        assertEquals(listOf("item:xis"), artesanal.m.achados)

        val bacon = Conversa(lanches).comeca().busca("bacon")
        assertEquals("Achei no cardápio", bacon.fala.titulo)
        assertEquals(listOf("item:xbacon", "item:xis"), bacon.m.achados)
    }

    @Test fun categoriaADizerApareceQuandoMesmoNomeExisteEmDuasCategorias() {
        val base = esfirras()
        val duas = base.copy(
            categorias = base.categorias + Categoria("pasteis", "c", "Pastéis", ordem = 1),
            itens = base.itens + Item("pcarne", "pasteis", "Carne", precoCents = 900),
        )
        val c = Conversa(duas).comeca().busca("carne")
        assertEquals(listOf("Carne (Esfirras), R$ 7,00", "Carne (Pastéis), R$ 9,00", "Ver o cardápio"), c.opcoes)
    }

    // ---- Alimentação ("vegetariano", "sem glúten") e alergênicos

    @Test fun vegetarianoESemGlutenRespeitamOQueEstaEscrito() {
        val base = pizza()
        val cardapio = base.copy(
            categorias = base.categorias + Categoria("pratos", "c", "Pratos", ordem = 1),
            itens = base.itens + listOf(
                Item("lancheveg", "pratos", "Lanche vegetariano", precoCents = 2_400, ordem = 0),
                Item("lasanha", "pratos", "Lasanha de berinjela", descricao = "Prato vegetariano da casa", precoCents = 3_000, ordem = 1),
                Item("salada", "pratos", "Salada verde", descricao = "Alface, tomate e pepino", precoCents = 1_500, ordem = 2),
                Item("bowlveg", "pratos", "Bowl vegano", descricao = "100% vegano", precoCents = 2_800, ordem = 3),
                Item("feijoada", "pratos", "Feijoada", descricao = "Prato tradicional, não é vegetariano", precoCents = 3_500, ordem = 4),
                Item("batata", "pratos", "Batata frita", descricao = "Frito em óleo vegetal", precoCents = 1_600, ordem = 5),
                Item("pastel", "pratos", "Pastel", descricao = "Massa com gordura vegetal", precoCents = 1_200, ordem = 6),
                Item("bolosem", "pratos", "Bolo de milho", descricao = "Feito sem glúten", precoCents = 1_400, ordem = 7),
                Item("bolocom", "pratos", "Bolo de trigo", descricao = "Contém glúten", contem = setOf(Contem.GLUTEN), precoCents = 1_400, ordem = 8),
                Item("pao", "pratos", "Pão caseiro", contem = setOf(Contem.GLUTEN), precoCents = 1_000, ordem = 9),
            ),
            opcoes = base.opcoes + listOf(
                OpcaoDaEtapa("sab.veg", "sab", "veg", precoPorTamanho = mapOf("tam.broto" to 3_000L, "tam.grande" to 5_200L)),
                OpcaoDaEtapa("sab.marg", "sab", "marg", precoPorTamanho = mapOf("tam.broto" to 3_000L, "tam.grande" to 5_200L)),
            ),
            lista = base.lista + listOf(OpcaoDaCasa("veg", "Vegetariana"), OpcaoDaCasa("marg", "Margherita")),
        )

        val veg = Conversa(cardapio).comeca().busca("vegetariano")
        assertEquals(listOf("sabor:pizza:sab.veg", "item:lancheveg", "item:lasanha"), veg.m.achados)
        assertTrue(veg.fala.extra.contains(AVISO_ALIMENTAR))

        val semGluten = Conversa(cardapio).comeca().busca("sem glúten")
        assertEquals(listOf("item:bolosem"), semGluten.m.achados)
        assertEquals("É esse?", semGluten.fala.titulo)
        assertTrue(semGluten.fala.extra.contains(AVISO_ALIMENTAR))

        // O campo `contem` não entra na busca.
        val soContem = Conversa(marmita().item("marmita") { it.copy(contem = setOf(Contem.GLUTEN, Contem.AMENDOIM)) }).comeca()
        assertNull(buscar(soContem.m, "amendoim", soContem.casa))
        assertNull(buscar(soContem.m, "gluten", soContem.casa))
    }

    /** "Vegetais" e "carvão vegetal" não são "vegetariano", e o adicional que ele pode não pôr não muda o prato. */
    @Test fun vegetaisNaoSaoVegetariano() {
        val base = marmita()
        val cardapio = base.copy(
            categorias = base.categorias + Categoria("pratos", "c", "Pratos", ordem = 1),
            itens = base.itens + listOf(
                Item("yaki", "pratos", "Yakisoba de carne", descricao = "Carne, frango, macarrão e vegetais", precoCents = 3_000, ordem = 0),
                Item("picanha", "pratos", "Picanha na brasa", descricao = "Assada no carvão vegetal", precoCents = 6_000, ordem = 1),
                Item("risoto", "pratos", "Risoto de vegetais", precoCents = 3_200, ordem = 2),
                Item("lasanha", "pratos", "Lasanha de berinjela", descricao = "Prato vegetariano", precoCents = 3_000, ordem = 3),
                Item("burger", "pratos", "Hambúrguer artesanal", precoCents = 2_800, ordem = 4),
            ),
            etapas = base.etapas + Etapa("adic", "burger", TipoEtapa.ESCOLHA, "adicionais", Limite(0, 2)),
            opcoes = base.opcoes + OpcaoDaEtapa("adic.maio", "adic", "maio", precoCents = 300),
            lista = base.lista + OpcaoDaCasa("maio", "Maionese vegana"),
        )
        val c = Conversa(cardapio).comeca()
        for (frase in listOf("vegetariano", "tem opção vegetariana?")) assertEquals(frase, listOf("item:lasanha"), c.busca(frase).m.achados)
        for (frase in listOf("vegano", "hambúrguer vegano")) assertNull(frase, buscar(c.m, frase, c.casa))
        assertEquals(listOf("item:burger"), c.busca("maionese").m.achados)
    }

    /** O número na frente é quantos ele quer: não esconde esfirra nenhuma nem escolhe a coca de 2 litros. */
    @Test fun quantidadeNaFrenteNaoMudaAProcura() {
        val base = marmita()
        val esfirras = (1..8).map { Item("esf$it", "esf", "Esfirra ${listOf("de carne", "de queijo", "de frango", "de calabresa", "de milho", "de ricota", "de atum", "de palmito")[it - 1]}", precoCents = 700, ordem = it) }
        val cardapio = base.copy(
            categorias = base.categorias + listOf(Categoria("esf", "c", "Esfirras", ordem = 1), Categoria("beb", "c", "Bebidas", ordem = 2), Categoria("piz", "c", "Pizzas", ordem = 3)),
            itens = base.itens + esfirras + listOf(
                Item("lata", "beb", "Coca-Cola lata 350 ml", precoCents = 600, ordem = 0), Item("dois", "beb", "Coca-Cola 2 L", precoCents = 1_400, ordem = 1),
                Item("quatro", "piz", "Pizza 4 queijos", precoCents = 5_000, ordem = 0),
            ),
        )
        val c = Conversa(cardapio).comeca()
        val todas = c.busca("esfirras").m.achados
        assertEquals(8, todas.size)
        for (frase in listOf("quero 3 esfirras", "3 esfirras", "3x esfirras", "duas esfirras", "quero três esfirras")) assertEquals(frase, todas, c.busca(frase).m.achados)
        for (frase in listOf("2 cocas", "quero 2 cocas", "duas cocas")) assertEquals(frase, setOf("item:lata", "item:dois"), c.busca(frase).m.achados.toSet())
        assertEquals(listOf("item:dois"), c.busca("coca 2 l").m.achados)
        for (frase in listOf("4 queijos", "quatro queijos")) assertEquals(frase, listOf("item:quatro"), c.busca(frase).m.achados)
    }

    /** Alergia: "e", "ou", vírgula e barra continuam negando. Na dúvida, o robô não oferece. */
    @Test fun semUmaCoisaEOutraNaoOfereceOQueTemUmaDelas() {
        val base = marmita()
        val cardapio = base.copy(
            categorias = base.categorias + Categoria("doces", "c", "Doces", ordem = 1),
            itens = base.itens + listOf(
                Item("bolo", "doces", "Bolo", descricao = "Sem glúten, contém lactose", precoCents = 1_400, ordem = 0),
                Item("cerveja", "doces", "Cerveja zero", descricao = "Sem álcool, contém açúcar", precoCents = 900, ordem = 1),
            ),
        )
        val c = Conversa(cardapio).comeca()
        assertEquals(listOf("item:bolo"), c.busca("bolo sem glúten").m.achados)
        assertEquals(listOf("item:cerveja"), c.busca("cerveja sem álcool").m.achados)
        for (frase in listOf("sem glúten e lactose", "bolo sem glúten, lactose", "sem glúten/lactose", "sem glúten ou lactose", "cerveja sem álcool/açúcar", "cerveja sem álcool e açúcar")) {
            assertNull("não podia oferecer nada para: $frase", buscar(c.m, frase, c.casa))
        }
    }

    @Test fun quantidadeSemNomeNaoProcuraEMedidaProcura() {
        val base = marmita()
        val cardapio = base.copy(
            categorias = base.categorias + Categoria("beb", "c", "Bebidas", ordem = 1),
            itens = base.itens + Item("coca", "beb", "Coca-Cola lata 2 l", precoCents = 900, ordem = 0),
        )
        val c = Conversa(cardapio).comeca()
        for (frase in listOf("quero 2", "quero 2 latas", "2 grandes", "1 garrafa", "quero duas", "duas grandes")) {
            assertNull("quantidade sem nome não é busca: $frase", buscar(c.m, frase, c.casa))
        }
        assertEquals(listOf("item:coca"), c.busca("2 coca").m.achados)
        assertEquals(listOf("item:coca"), c.busca("coca 2 l").m.achados)
    }

    // ---- Em falta, fora do dia, fechado e desligado

    @Test fun emFaltaComParecidosESemParecido() {
        val muitas = esfirras().item("carne") { it.copy(acabou = Acabou(null)) }.let { e ->
            e.copy(
                itens = e.itens + listOf(
                    Item("palmito", "cat", "Palmito", precoCents = 700, ordem = 3),
                    Item("calabresa", "cat", "Calabresa", precoCents = 700, ordem = 4),
                    Item("brocolis", "cat", "Brócolis", precoCents = 700, ordem = 5),
                    Item("ricota", "cat", "Ricota", precoCents = 700, ordem = 6),
                ),
            )
        }
        val comParecidos = Conversa(muitas).comeca().busca("carne")
        assertEquals(Tela.BUSCA, comParecidos.m.tela)
        assertEquals(listOf("*Carne* acabou por hoje."), comParecidos.fala.avisos)
        assertEquals("Temos também", comParecidos.fala.titulo)
        assertEquals(5, comParecidos.m.achados.size)
        assertFalse("item:carne" in comParecidos.m.achados)

        // Sem parecido na mesma categoria: abre o cardápio com o aviso.
        val semParecido = Conversa(hamburguer().item("xis") { it.copy(acabou = Acabou(null)) }.mais(marmita(), "mar")).comeca()
        semParecido.busca("x-salada")
        assertEquals(Tela.ITENS, semParecido.m.tela)
        assertEquals(listOf("*X-salada* acabou por hoje."), semParecido.fala.avisos)
        assertEquals(emptyList<String>(), semParecido.m.achados)
    }

    @Test fun foraDoDiaCardapioFechadoEDesligado() {
        // 2026-12-25 é sexta (5); sábado (6) está fora do dia.
        val foraDoDia = Conversa(esfirras().item("carne") { it.copy(dias = Dias(setOf(6))) }).comeca().busca("carne")
        assertEquals(Tela.BUSCA, foraDoDia.m.tela)
        assertEquals(listOf("*Carne* não está disponível agora."), foraDoDia.fala.avisos)
        assertEquals(listOf("item:frango", "item:queijo"), foraDoDia.m.achados)

        // Cardápio fechado no horário de agora (só abre às 18h30).
        val turnos = listOf(Turno("a", "c", 5, 540, 660, 840), Turno("b", "esf", 5, 1110, 1140, 1380))
        val fechado = Conversa(marmita().mais(esfirras(), "esf"), turnos = turnos).comeca().busca("queijo")
        assertEquals(Tela.ITENS, fechado.m.tela)
        assertEquals(listOf("*Queijo* não está disponível agora."), fechado.fala.avisos)

        // Item desligado ou sem preço nunca é citado.
        val desligado = Conversa(
            esfirras().item("carne") { it.copy(ativo = false) }.item("queijo") { it.copy(precoCents = null) },
        ).comeca()
        assertNull(buscar(desligado.m, "carne", desligado.casa))
        assertNull(buscar(desligado.m, "queijo", desligado.casa))
    }

    // ---- O que devolve null e Maybe

    @Test fun naoEBuscaDevolveNullEMaybeCurtoMostra() {
        val base = hamburguer().mais(pizza(), "piz").comBebidas().let { c ->
            c.copy(itens = c.itens + Item("p1", "cat", "Prato 1", precoCents = 1_500))
        }
        val c = Conversa(base).comeca()
        val recusados = listOf(
            "sem cebola",
            "não gosto de cebola",
            "tira a cebola",
            "tenho alergia a amendoim",
            "quero fazer um pedido",
            "bom dia",
            "obrigada",
            "1",
        )
        for (frase in recusados) {
            assertNull("devia devolver null para: $frase", buscar(c.m, frase, c.casa))
        }

        // Desde 30/12/2026 o nome é achado no meio da frase, por comprida que seja: continua só mostrando.
        for (frase in listOf("quero uma pizza grande de calabresa bem quentinha e crocante hoje", "calabresa xxx yyy zzz")) {
            val m = requireNotNull(buscar(c.m, frase, c.casa)) { frase }.montagem
            assertEquals(frase, listOf("sabor:pizza:sab.calabresa"), m.achados); assertTrue(m.carrinho.isEmpty())
        }

        // Um só achado, com uma palavra que ele não conhece: mostra e pergunta.
        val talvez = Conversa(base).comeca().busca("calabresa xxx")
        assertEquals(Tela.BUSCA, talvez.m.tela)
        assertEquals("Você quis dizer?", talvez.fala.titulo)
        assertEquals(listOf("sabor:pizza:sab.calabresa"), talvez.m.achados)

        // Com conferência em andamento, devolve null.
        val emConf = c.m.copy(conferencia = EmConferencia(emptyList(), emptyList(), repetindo = false, idadeAntes = null))
        assertNull(buscar(emConf, "calabresa", c.casa))
    }

    // ---- Idade, carrinho preservado, paginação e mudanças no meio

    @Test fun menorDe18NaoVeItemNemSaborComAlcool() {
        val cardapio = pizza().comBebidas().let { p ->
            p.copy(
                opcoes = p.opcoes + OpcaoDaEtapa("sab.rum", "sab", "rum", precoPorTamanho = mapOf("tam.broto" to 3_000L, "tam.grande" to 5_000L)),
                lista = p.lista + OpcaoDaCasa("rum", "Banana ao rum", alcool = true),
            )
        }
        val c = Conversa(cardapio).comeca()
        c.m = c.m.copy(maiorDeIdade = false)

        assertNull(buscar(c.m, "cerveja", c.casa))
        assertNull(buscar(c.m, "banana ao rum", c.casa))

        c.busca("bebida")
        assertEquals(listOf("item:agua", "item:refri"), c.m.achados)
        assertFalse(c.texto, "Cerveja" in c.texto)
    }

    @Test fun preservaCarrinhoEIdade() {
        val c = Conversa(marmita().comBebidas()).comeca()
            .escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1 2 4")
        c.m = c.m.copy(maiorDeIdade = true)
        assertEquals(1, c.carrinho.size)

        c.busca("refri")
        assertEquals(Tela.BUSCA, c.m.tela)
        assertEquals(1, c.carrinho.size)
        assertEquals(true, c.m.maiorDeIdade)
        assertTrue("Ver carrinho" in c.opcoes)

        c.diz("1").diz("2")
        assertEquals(Tela.CARRINHO, c.m.tela)
        assertEquals(2, c.carrinho.size)
    }

    @Test fun maisDeDezAchadosPagina() {
        val pasteis = CardapioDaCasa(
            listOf(Cardapio("c", "Pastéis")),
            listOf(Categoria("cat", "c", "Pastéis")),
            (1..12).map { Item("p$it", "cat", "Pastel $it", precoCents = 1_000L, ordem = it) },
        )
        val c = Conversa(pasteis).comeca().busca("pastel")
        assertEquals(Tela.BUSCA, c.m.tela)
        assertEquals(12, c.opcoes.size)
        assertEquals("Ver mais", c.opcoes[10])
        assertEquals("Ver o cardápio", c.opcoes[11])

        c.escolhe("Ver mais")
        assertEquals(Tela.BUSCA, c.m.tela)
        assertEquals(listOf("Pastel 11, R$ 10,00", "Pastel 12, R$ 10,00", "Ver os anteriores", "Ver o cardápio"), c.opcoes)

        c.escolhe("Ver os anteriores")
        assertEquals("Pastel 1, R$ 10,00", c.opcoes.first())
    }

    @Test fun itemOuSaborAcabaEntreAListaEONumero() {
        // Vários achados: um acaba e a lista continua só com o que sobrou.
        val varios = Conversa(hamburguer().comBebidas()).comeca().busca("bebida")
        varios.muda { it.item("agua") { i -> i.copy(acabou = Acabou(null)) } }.diz("1")
        assertEquals(Tela.BUSCA, varios.m.tela)
        assertTrue(varios.refeita)
        assertEquals(listOf("Acabou agora: Água."), varios.fala.avisos)
        assertFalse(varios.texto, "Água, R$" in varios.texto)

        // Único achado acaba: nada sobra e o motor volta ao cardápio com o aviso.
        val unico = Conversa(hamburguer().mais(marmita(), "mar")).comeca().busca("x-salada")
        unico.muda { it.item("xis") { i -> i.copy(acabou = Acabou(null)) } }.diz("1")
        assertEquals(Tela.ITENS, unico.m.tela)
        assertTrue(unico.refeita)
        assertEquals(listOf("Acabou agora: X-salada."), unico.fala.avisos)
        assertEquals(emptyList<String>(), unico.m.achados)

        // Sabor acaba entre a lista e o número.
        val sabor = Conversa(pizza()).comeca().busca("calabresa")
        sabor.muda { it.acabou("calabresa") }.diz("1")
        assertEquals(Tela.ITENS, sabor.m.tela)
        assertTrue(sabor.refeita)
        assertEquals(listOf("Acabou agora: Calabresa."), sabor.fala.avisos)
    }

    @Test fun precoMudouEntreAListaEONumero() {
        val c = Conversa(hamburguer()).comeca().busca("x-salada")
        assertEquals("X-salada, R$ 25,00", c.opcoes.first())

        c.muda { it.item("xis") { i -> i.copy(precoCents = 2_900) } }.diz("1")
        assertEquals(Tela.BUSCA, c.m.tela)
        assertTrue(c.refeita)
        assertTrue(c.avisos, "A casa mudou agora:" in c.avisos)
        assertTrue(c.avisos, "R$ 29,00" in c.avisos)
        assertEquals("X-salada, R$ 29,00", c.opcoes.first())
        assertTrue(c.carrinho.isEmpty())

        c.diz("1")
        assertEquals(Tela.COMO_QUER, c.m.tela)
    }

    // ---- A frase do dia a dia, com conversa em volta do prato

    private fun casaCheia(): CardapioDaCasa = comPratos().let { base ->
        base.copy(
            categorias = base.categorias + Categoria("beb", "c", "Bebidas", ordem = 2),
            itens = base.itens + listOf(
                Item("feij", "pratos", "Feijoada completa", descricao = "Com couve, farofa e laranja", precoCents = 3_500, ordem = 2),
                Item("xbacon", "pratos", "X-Bacon", descricao = "Hambúrguer, queijo e bacon", precoCents = 2_400, ordem = 3),
                Item("fritas", "pratos", "Batata frita", precoCents = 1_800, ordem = 4),
                Item("coca", "beb", "Coca-Cola lata", precoCents = 600, ordem = 0),
                Item("guar", "beb", "Guaraná Antarctica", precoCents = 600, ordem = 1),
                Item("suco", "beb", "Suco de laranja", precoCents = 900, ordem = 2),
            ),
        )
    }

    /** O que a busca mostra; vazio quando a frase não vira busca. */
    private fun acha(frase: String): List<String> {
        val c = Conversa(casaCheia()).comeca()
        val m = buscar(c.m, frase, c.casa)?.montagem ?: return emptyList()
        assertTrue("\"$frase\" não pode ir sozinha ao carrinho", m.carrinho.isEmpty())
        return m.achados
    }

    @Test fun conversaEmVoltaDoPratoNaoAtrapalha() {
        for ((frase, id) in listOf(
            "manda um x bacon no capricho chefe" to "xbacon",
            "Boa noite, gostaria de pedir duas parmegianas, por gentileza, para a minha família" to "parm",
            "qro 2 porcoes de batata frita pfvr mano" to "fritas",
            "ainda ta saindo feijoada ai? manda 1" to "feij",
            "me ve uma feijoadinha bem servida" to "feij",
            "hj tem feijuca?" to "feij",
            "separa uma coquinha gelada ai" to "coca",
            "oi, pode mandar dois xis beicon" to "xbacon",
            "qro uma parmegiana c salada e pure" to "parm",
        )) assertEquals(frase, listOf("item:$id"), acha(frase))
        assertEquals(setOf("item:coca", "item:guar"), acha("tem refri de 2 litros ai? manda um").toSet())
    }

    @Test fun achaONomeNoMeioDaFraseComprida() {
        for ((frase, id) in listOf(
            "Cheguei agora do serviço varado de fome. Bota pra descer logo uma parmegiana" to "parm",
            "a turma aqui decidiu faz tempo, hoje vai ser o xis bacon mesmo" to "xbacon",
            "tamo vendo o jogo e bateu a fominha, solta umas batatas fritas pra turma" to "fritas",
            "Aqui no escritório resolveram almoçar junto, pra mim pode ser a feijo" to "feij",
            "o calor ta demais hoje, vou precisar de um suquinho" to "suco",
            "E ai galera, separa uma fejoada grande pra mim" to "feij",
            "queria aquele prato de parmegiana que vcs fazem ai" to "parm",
        )) assertEquals(frase, listOf("item:$id"), acha(frase))
    }

    @Test fun pratoQueAcabouNaFraseCompridaEAvisado() {
        val c = casaCheia().let { it.copy(itens = it.itens.map { i -> if (i.id == "parm") i.copy(acabou = Acabou(null)) else i }) }
        val conversa = Conversa(c).comeca().busca("Cheguei agora do serviço varado de fome. Bota pra descer logo uma parmegiana")
        assertTrue(conversa.fala.avisos.any { "acabou por hoje" in it })
        assertFalse("item:parm" in conversa.m.achados)
    }

    @Test fun palavraParecidaComComidaNaoViraPrato() {
        for (frase in listOf("me manda a opcao mais barata", "manda um recado pra cozinha por favor", "queria falar da entrega de ontem")) assertEquals(frase, emptyList<String>(), acha(frase))
    }

    @Test fun fraseCompridaComRestricaoNaoViraBusca() {
        for (frase in listOf(
            "Cheguei agora do serviço varado de fome, quero a parmegiana mas sem queijo por favor",
            "Queria muito a feijoada de vocês só que eu tenho alergia a porco, como faz nesse caso?",
            "não quero mais a parmegiana que eu falei antes, deixa pra outro dia então ta bom",
        )) assertEquals(frase, emptyList<String>(), acha(frase))
    }

    @Test fun oQueACasaNaoTemNaoViraOutroPrato() {
        for (frase in listOf("opa, hoje eu queria mesmo era uma fanta laranja geladinha pra acompanhar", "queria uma pizza de frango pra hoje a noite, vcs fazem?", "manda uma esfirra de carne com batata", "manda uma fanta uva", "vcs vendem cachorro quente?", "quero um sushi bem caprichado", "separa uma lasanha chefe"))
            assertEquals(frase, emptyList<String>(), acha(frase))
    }

    @Test fun recusaESemContinuamForaDaBuscaMesmoComConversa() {
        for (frase in listOf(
            "manda um x bacon sem queijo chefe", "nao quero feijoada, me ve outra coisa", "quero suco sem acucar por gentileza",
            "quero uma feijoada sem gluten, lactose por gentileza", "quero um x bacon vegano chefe",
        )) assertEquals(frase, emptyList<String>(), acha(frase))
    }

    @Test fun palavraDeConversaQueACasaUsaNoNomeContaComoNome() {
        val c = casaCheia().let { it.copy(itens = it.itens + Item("capri", "pratos", "X-Caprichado", precoCents = 3_000, ordem = 9)) }
        assertEquals(listOf("item:capri"), Conversa(c).comeca().busca("manda um x caprichado").m.achados)
    }

    @Test fun quentinhaContinuaSendoMarmita() {
        assertEquals(listOf("item:marmita"), acha("me ve uma quentinha"))
    }
}
