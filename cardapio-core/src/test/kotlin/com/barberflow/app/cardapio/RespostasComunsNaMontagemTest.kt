package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Respostas comuns na montagem do prato (P83): dois nomes juntos, "sem cebola", item fora da lista, medidas/mussarela/tamanhos, dúvidas sem erro e "Repetir com mudança". */
class RespostasComunsNaMontagemTest {

    private fun Fechando.guarda(vararg baloes: String): Fechando {
        val antes = p; diz(*baloes); a = guardarAFrase(antes, falar, baloes.toList(), habitual, loja); p = a.pedido; return this
    }

    private fun acompanhamentos() = Fechando(marmita()).comeca().faz("Marmita", "M,", "Frango")
    private fun saboresGrande(c: CardapioDaCasa = pizza()) = Fechando(c).comeca().faz("Pizza", "Grande")
    private fun ingredientesDoXis() = Fechando(hamburguer()).comeca().faz("X-salada", "Tirar ingrediente")

    private fun acaiComTamanhos(vararg tamanhos: String): CardapioDaCasa = CardapioDaCasa(
        listOf(Cardapio("c", "Açaí")),
        listOf(Categoria("cat", "c", "Açaí")),
        listOf(Item("acai", "cat", "Açaí", ondeFicaOPreco = OndeFicaOPreco.TAMANHO)),
        listOf(
            Etapa("tam", "acai", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("aco", "acai", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 3), ordem = 1),
        ),
        tamanhos.mapIndexed { i, _ -> OpcaoDaEtapa("tam.t$i", "tam", "t$i", 1_500L + i * 300L, ordem = i) } +
            listOf(OpcaoDaEtapa("aco.granola", "aco", "granola", 0, ordem = 0), OpcaoDaEtapa("aco.banana", "aco", "banana", 0, ordem = 1)),
        tamanhos.mapIndexed { i, nome -> OpcaoDaCasa("t$i", nome) } +
            listOf(OpcaoDaCasa("granola", "Granola"), OpcaoDaCasa("banana", "Banana")),
    )

    private fun marmitaComGG(): CardapioDaCasa = marmita().let { c ->
        c.copy(
            lista = c.lista + OpcaoDaCasa("gg", "GG"),
            opcoes = c.opcoes + OpcaoDaEtapa("tam.gg", "tam", "gg", 3_200, ordem = 3),
        )
    }

    private fun pizzaComMussarela(nomeNoCardapio: String): CardapioDaCasa = pizza().let { c ->
        c.copy(
            lista = c.lista + OpcaoDaCasa("mussarela", nomeNoCardapio),
            opcoes = c.opcoes + OpcaoDaEtapa("sab.mussarela", "sab", "mussarela", precoPorTamanho = mapOf("tam.broto" to 2_800L, "tam.grande" to 4_800L)),
        )
    }

    // ---- 1. Dois nomes na mesma mensagem

    @Test fun acompanhamentosComVirgulaMaisEE() {
        for (fala in listOf("arroz e feijao", "arroz + feijão", "arroz, feijão")) {
            val c = acompanhamentos().diz(fala)
            assertTrue(fala, c.falar.entendeu)
            assertEquals(fala, listOf("aco.arroz", "aco.feijao"), c.p.montagem.marcados)
        }
        val tres = acompanhamentos().diz("arroz, feijão e salada")
        assertTrue(tres.falar.entendeu)
        assertEquals(Tela.CARRINHO, tres.p.montagem.tela)
        assertEquals(listOf("aco.arroz", "aco.feijao", "aco.salada"), tres.p.montagem.carrinho.single().escolhas.porEtapa["aco"])
        assertTrue(entende(acompanhamentos().p, "arroz e feijao", acompanhamentos().loja))
    }

    @Test fun saboresDePizzaEEsfirrasNaMesmaMensagem() {
        for (fala in listOf("calabresa e portuguesa", "calabresa, portuguesa", "calabresa + portuguesa")) {
            val c = saboresGrande().diz(fala)
            assertTrue(fala, c.falar.entendeu)
            assertEquals(fala, "bor", c.p.montagem.etapaId)
            assertEquals(fala, listOf("sab.calabresa", "sab.portuguesa"), c.p.montagem.rascunho!!.escolhas.porEtapa["sab"])
        }
        val esfirra = Fechando(esfirras()).comeca().diz("carne e queijo")
        assertTrue(esfirra.falar.entendeu)
        assertEquals(Tela.QUANTAS, esfirra.p.montagem.tela)
        assertEquals(listOf("carne", "queijo"), esfirra.p.montagem.escolhidos)
    }

    @Test fun nomeInteiroGanhaDeDividir() {
        val comArrozEFeijao = marmita().let { c ->
            c.copy(
                lista = c.lista + OpcaoDaCasa("af", "Arroz e feijão"),
                opcoes = c.opcoes + OpcaoDaEtapa("aco.af", "aco", "af", 0, ordem = 4),
            )
        }
        val c = Fechando(comArrozEFeijao).comeca().faz("Marmita", "M,", "Frango").diz("arroz e feijão")
        assertTrue(c.falar.entendeu)
        assertEquals(listOf("aco.af"), c.p.montagem.marcados)

        val sobremesa = acaiComTamanhos("300 ml", "500 ml").let { a ->
            a.copy(
                lista = a.lista + listOf(OpcaoDaCasa("canela", "Canela"), OpcaoDaCasa("bc", "Banana com canela")),
                opcoes = a.opcoes + listOf(OpcaoDaEtapa("aco.canela", "aco", "canela", 0, ordem = 2), OpcaoDaEtapa("aco.bc", "aco", "bc", 0, ordem = 3)),
            )
        }
        val d = Fechando(sobremesa).comeca().faz("Açaí", "500 ml").diz("banana com canela")
        assertTrue(d.falar.entendeu)
        assertEquals(listOf("aco.bc"), d.p.montagem.marcados)
    }

    @Test fun acimaDoLimiteSegueMesmoAvisoDeNumerosDemais() {
        val quatro = acompanhamentos().diz("arroz, feijão, macarrão e salada")
        assertFalse(quatro.falar.entendeu)
        assertEquals("Aqui dá para escolher até 3.", quatro.avisos)
        assertTrue(quatro.p.montagem.marcados.isEmpty())

        val tresSabores = saboresGrande().diz("calabresa, portuguesa e frango com catupiry")
        assertFalse(tresSabores.falar.entendeu)
        assertEquals("Aqui dá para escolher até 2.", tresSabores.avisos)
        assertEquals("sab", tresSabores.p.montagem.etapaId)
    }

    @Test fun naoTraduzOndeSoCabeUmOuComPedacoInvalidoOuAmbiguo() {
        val misturaM = Fechando(marmita()).comeca().faz("Marmita", "M,").diz("bife e frango")
        assertFalse("limite 1 não divide", misturaM.falar.entendeu)
        assertEquals("mis", misturaM.p.montagem.etapaId)

        val broto = Fechando(pizza()).comeca().faz("Pizza", "Broto").diz("calabresa e portuguesa")
        assertFalse("broto só cabe 1 sabor", broto.falar.entendeu)
        assertEquals("sab", broto.p.montagem.etapaId)

        val fora = acompanhamentos().diz("arroz e mandioca")
        assertFalse(fora.falar.entendeu)
        assertTrue(fora.p.montagem.marcados.isEmpty())

        val ambiguo = marmita().let { c ->
            c.copy(
                lista = c.lista + listOf(OpcaoDaCasa("m1", "Molho verde"), OpcaoDaCasa("m2", "Molho da casa")),
                opcoes = c.opcoes + listOf(OpcaoDaEtapa("aco.m1", "aco", "m1", 0, ordem = 5), OpcaoDaEtapa("aco.m2", "aco", "m2", 0, ordem = 6)),
            )
        }
        val a = Fechando(ambiguo).comeca().faz("Marmita", "M,", "Frango").diz("arroz e molho")
        assertFalse(a.falar.entendeu)
        assertTrue(a.p.montagem.marcados.isEmpty())
    }

    @Test fun naoTraduzRepetidoNemSaidaMisturada() {
        for (fala in listOf("arroz e arroz", "arroz e voltar", "arroz e nenhum")) {
            val c = acompanhamentos().diz(fala)
            assertFalse(fala, c.falar.entendeu)
            assertTrue(fala, c.p.montagem.marcados.isEmpty())
        }
        val comPronto = acompanhamentos().diz("feijao").diz("arroz e pronto")
        assertFalse("pronto na lista não mistura com nome", comPronto.falar.entendeu)
        assertEquals(listOf("aco.feijao"), comPronto.p.montagem.marcados)
    }

    @Test fun naoTraduzPedacoComSemOuNao() {
        for (fala in listOf("arroz e sem feijão", "sem arroz e feijão", "arroz e não salada", "arroz, não quero macarrão")) {
            val c = acompanhamentos().diz(fala)
            assertFalse(fala, c.falar.entendeu)
            assertTrue(fala, c.p.montagem.marcados.isEmpty())
        }
    }

    // ---- 2. "sem cebola" na tela "O que quer tirar?"

    @Test fun semETirarMarcamIngredienteNaTelaDeIngredientes() {
        for (fala in listOf("sem cebola", "tira cebola", "tira a cebola", "tirar cebola", "retira a cebola", "pode tirar a cebola")) {
            val c = ingredientesDoXis().diz(fala)
            assertTrue(fala, c.falar.entendeu)
            assertEquals(fala, listOf("item/cebola"), c.p.montagem.marcados)
        }
        val doCarrinho = Fechando(hamburguer()).comeca().faz("X-salada", "Quero assim mesmo", "Tirar ingrediente").diz("pode tirar o tomate")
        assertTrue(doCarrinho.falar.entendeu)
        assertEquals(listOf("item/tomate"), doCarrinho.p.montagem.marcados)
    }

    @Test fun semMaisDeUmIngredienteMarcaOsDois() {
        for (fala in listOf("sem cebola e tomate", "sem cebola e sem tomate", "tira a cebola e o tomate", "pode tirar tomate, cebola")) {
            val c = ingredientesDoXis().diz(fala)
            assertTrue(fala, c.falar.entendeu)
            assertEquals(fala, Tela.COMO_QUER, c.p.montagem.tela)
            assertEquals(fala, setOf("item/cebola", "item/tomate"), c.p.montagem.rascunho!!.escolhas.semIngredientes)
        }
    }

    @Test fun queroCebolaContinuaNaoMarcando() {
        for (fala in listOf("quero cebola", "quero tomate", "quero cebola e tomate")) {
            val c = ingredientesDoXis().diz(fala)
            assertFalse(fala, c.falar.entendeu)
            assertEquals(fala, Tela.INGREDIENTES, c.p.montagem.tela)
            assertTrue(fala, c.p.montagem.marcados.isEmpty())
        }
    }

    @Test fun semCebolaComAlergiaVaiInteiraParaOPapel() {
        for (fala in listOf("sem cebola, sou alérgico", "sem cebola sou alérgico", "sem cebola porque tenho alergia a cebola")) {
            val c = ingredientesDoXis().guarda(fala)
            assertFalse(fala, c.falar.entendeu)
            assertEquals(fala, Tela.INGREDIENTES, c.p.montagem.tela)
            assertTrue(fala, c.p.montagem.marcados.isEmpty())
            assertEquals(fala, fala, c.p.observacao)
        }
    }

    // ---- 3. Bebida e sabor fora da lista não viram recado

    @Test fun bebidaESaborForaDaListaNaoViramRecado() {
        val naMistura = { Fechando(marmita()).comeca().faz("Marmita", "M,") }
        val opcoesEsperadas = naMistura().opcoes
        for (fala in listOf(
            "coca zero", "guarana lata", "guaraná lata", "mussarela e calabresa", "muçarela e calabresa",
            "fanta laranja 600ml", "heineken long neck", "suco de laranja 500ml", "quero coca zero",
        )) {
            val c = naMistura().guarda(fala)
            assertEquals(fala, "", c.p.observacao)
            assertFalse(fala, c.falar.entendeu)
            assertTrue("$fala: ${c.avisos}", "não está nesta lista" in c.avisos)
            assertEquals("$fala repete a lista", opcoesEsperadas, c.opcoes)
        }
        for (fala in listOf("coca zero", "guarana lata", "mussarela e calabresa")) {
            val noCarrinho = marmitaPronta().guarda(fala)
            assertEquals("carrinho $fala", "", noCarrinho.p.observacao)
            assertTrue("carrinho $fala: ${noCarrinho.avisos}", "não está nesta lista" in noCarrinho.avisos)
        }
    }

    @Test fun preparoEEntregaContinuamIndoParaOPapel() {
        for (fala in listOf(
            "manda a coca bem gelada", "capricha no arroz", "bife bem passado", "coloca o arroz separado",
            "deixa na portaria com o porteiro", "manda 2 garfos", "tira a cebola", "manda um limão",
        )) {
            val c = Fechando(marmita()).comeca().faz("Marmita", "M,").guarda(fala)
            assertEquals(fala, fala, c.p.observacao)
        }
    }

    @Test fun restricoesESaudeContinuamIndoParaOPapel() {
        val restricoes = listOf(
            "não como ovo",
            "zero lactose",
            "coca zero, sou diabético",
            "sem lactose por favor",
            "sem glúten na comida",
            "zero açúcar por causa da diabetes",
            "zero sal, sou hipertenso",
            "sou alérgico a amendoim",
            "sou celíaca, nada com trigo",
            "tenho intolerância a lactose",
            "meu filho tem aplv, sem leite",
            "estou grávida, carne bem passada",
            "faço diálise, sem tempero pronto",
            "sou vegana, nada de carne nem queijo",
            "não posso comer camarão nem peixe",
            "tenho crohn, nada de verdura crua",
        )
        assertTrue("mínimo de 12 frases de restrição", restricoes.size >= 12)
        for (fala in restricoes) {
            val c = Fechando(marmita()).comeca().faz("Marmita", "M,").guarda(fala)
            assertEquals("restrição perdida: $fala", fala, c.p.observacao)
        }
    }

    @Test fun naTelaDeObservacaoTextoLivreContinuaAceito() {
        for (fala in listOf("coca zero", "guarana lata")) {
            val c = noResumo().faz("Escrever").diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
        }
    }

    // ---- 4. "500ml", "mussarela" e tamanhos P/M/G/GG

    @Test fun medidaEscritaJuntoCasaComEspaco() {
        val casa = acaiComTamanhos("300 ml", "500 ml", "300 g", "1 kg", "2 L")
        for ((dito, esperado) in listOf(
            "500ml" to "tam.t1", "quero 500ml" to "tam.t1", "300g" to "tam.t2",
            "1kg" to "tam.t3", "2l" to "tam.t4", "2L" to "tam.t4",
        )) {
            val c = Fechando(casa).comeca().faz("Açaí").diz(dito)
            assertTrue(dito, c.falar.entendeu)
            assertEquals(dito, listOf(esperado), c.p.montagem.rascunho!!.escolhas.porEtapa["tam"])
        }
        val semEspaco = acaiComTamanhos("300ml", "500ml")
        val c = Fechando(semEspaco).comeca().faz("Açaí").diz("500 ml")
        assertTrue(c.falar.entendeu)
        assertEquals(listOf("tam.t1"), c.p.montagem.rascunho!!.escolhas.porEtapa["tam"])
    }

    /** A casa pode não ter cadastrado o meio a meio e fazer mesmo assim: ele lê como perguntar. */
    @Test fun meioAMeioForaDaListaEnsinaAFalarComACasa() {
        for (fala in listOf("meia calabresa e meia portuguesa", "metade calabresa metade portuguesa")) {
            val c = Fechando(marmita()).comeca().diz(fala)
            assertTrue("$fala: ${c.avisos}", "*falar com a casa*" in c.avisos)
        }
    }

    @Test fun doisLNaoCasaComDoisLanchesENumeroSozinhoNaoMuda() {
        val lanches = CardapioDaCasa(
            listOf(Cardapio("c", "Lanches")), listOf(Categoria("cat", "c", "Lanches")),
            listOf(Item("i1", "cat", "2 lanches", precoCents = 2_000, ordem = 0), Item("i2", "cat", "3 lanches", precoCents = 2_800, ordem = 1)),
        )
        val doisL = Fechando(lanches).comeca().diz("2l")
        assertFalse(doisL.falar.entendeu)
        assertTrue(doisL.p.montagem.carrinho.isEmpty())

        val duplicado = acaiComTamanhos("2 L", "2-L")
        val amb = Fechando(duplicado).comeca().faz("Açaí").diz("2l")
        assertFalse(amb.falar.entendeu)
        assertEquals("tam", amb.p.montagem.etapaId)

        val quinhentos = Fechando(acaiComTamanhos("300 ml", "500 ml")).comeca().faz("Açaí").diz("500")
        assertFalse("número sozinho não vira 500 ml", quinhentos.falar.entendeu)
        assertEquals("Não achei esse número na lista.", quinhentos.avisos)
    }

    @Test fun grafiasDeMussarelaValemOMesmoDosDoisLados() {
        for (dito in listOf("mussarela", "muzzarela", "muçarela", "mucarela", "mossarela")) {
            val c = Fechando(pizzaComMussarela("Mussarela")).comeca().faz("Pizza", "Broto").diz(dito)
            assertTrue(dito, c.falar.entendeu)
            assertEquals(dito, listOf("sab.mussarela"), c.p.montagem.rascunho!!.escolhas.porEtapa["sab"])
        }
        for (noCardapio in listOf("Muçarela", "Muzzarela", "Mossarela")) {
            val c = Fechando(pizzaComMussarela(noCardapio)).comeca().faz("Pizza", "Broto").diz("mussarela")
            assertTrue(noCardapio, c.falar.entendeu)
            assertEquals(noCardapio, listOf("sab.mussarela"), c.p.montagem.rascunho!!.escolhas.porEtapa["sab"])
        }
        val doisSabores = saboresGrande(pizzaComMussarela("Muçarela")).diz("mossarela e calabresa")
        assertTrue(doisSabores.falar.entendeu)
        assertEquals(listOf("sab.mussarela", "sab.calabresa"), doisSabores.p.montagem.rascunho!!.escolhas.porEtapa["sab"])
    }

    @Test fun tamanhoPorExtensoCasaQuandoOpcaoEALetra() {
        for ((dito, esperado) in listOf(
            "pequena" to "tam.p", "pequeno" to "tam.p",
            "média" to "tam.m", "media" to "tam.m", "médio" to "tam.m", "medio" to "tam.m",
            "grande" to "tam.g", "quero a grande" to "tam.g",
        )) {
            val c = Fechando(marmitaComGG()).comeca().faz("Marmita").diz(dito)
            assertTrue(dito, c.falar.entendeu)
            assertEquals(dito, listOf(esperado), c.p.montagem.rascunho!!.escolhas.porEtapa["tam"])
        }
    }

    @Test fun giganteNaoCasaComGG() {
        val c = Fechando(marmitaComGG()).comeca().faz("Marmita").diz("gigante")
        assertFalse(c.falar.entendeu)
        assertEquals("tam", c.p.montagem.etapaId)
    }

    @Test fun nomeInteiroGrandeGanhaDaLetraG() {
        val c = Fechando(pizza()).comeca().faz("Pizza").diz("grande")
        assertTrue(c.falar.entendeu)
        assertEquals(listOf("tam.grande"), c.p.montagem.rascunho!!.escolhas.porEtapa["tam"])

        val ambos = acaiComTamanhos("G", "Grande")
        val d = Fechando(ambos).comeca().faz("Açaí").diz("grande")
        assertTrue(d.falar.entendeu)
        assertEquals(listOf("tam.t1"), d.p.montagem.rascunho!!.escolhas.porEtapa["tam"])
    }

    // ---- 5. Pergunta que o robô não sabe não derruba o pedido

    @Test fun aloNaoEPergunta() {
        for (fala in listOf("alô?", "Alô", "oi?", "ei!", "e aí?")) {
            val c = Fechando(marmita()).comeca().diz(fala)
            assertFalse(fala, c.falar.duvida)
            assertFalse("$fala: ${c.avisos}", TextosDaCasa.NAO_SEI in c.avisos)
        }
    }

    @Test fun perguntaSemRespostaMarcaDuvidaEMantemTexto() {
        for (dito in listOf("tem borda de catupiry?", "quanto ta o x bacon?", "serve quantas pessoas?")) {
            val c = saboresGrande().guarda(dito)
            assertEquals(dito, TextosDaCasa.NAO_SEI, c.avisos)
            assertTrue("$dito marca duvida para respeitar MAX_DUVIDAS", c.falar.duvida)
            assertFalse(dito, c.falar.entendeu)
            assertEquals(dito, "", c.p.observacao)
        }
    }

    @Test fun fraseComumEAfirmacaoComPerguntaNaoMarcamDuvida() {
        for (dito in listOf("quero aquele", "abacaxi", "2?")) {
            val c = Fechando(marmita()).comeca().faz("Marmita").diz(dito)
            assertFalse(dito, c.falar.duvida)
        }
        for (dito in listOf("minha tia não pode cafeína, qual refri não tem?", "fiz redução de estômago, dá pra vir menos?")) {
            val c = marmitaPronta().guarda(dito)
            assertFalse(dito, c.falar.duvida)
            assertEquals(dito, dito, c.p.observacao)
        }
    }

    // ---- 6. "Repetir com mudança" parece edição

    @Test fun perguntaDeRepetirComMudancaDeixaClaroQueEMaisUm() {
        val c = Conversa(acaiComTamanhos("300 ml", "500 ml")).comeca().escolhe("Açaí").escolhe("500 ml").escolhe("Granola")
        assertEquals(listOf("Finalizar pedido", "Pedir mais", "Mudar quantidade", "Tirar um item", "Repetir com mudança"), c.opcoes)

        c.escolhe("Repetir com mudança")
        assertEquals(Tela.QUAL_ETAPA, c.m.tela)
        val titulo = c.fala.titulo!!
        assertFalse("uma linha só: $titulo", '\n' in titulo)
        assertTrue(titulo, "Açaí 500 ml" in titulo)
        assertTrue(titulo, "Mais um" in titulo)
        assertTrue(titulo, "primeiro continua" in titulo)
        assertEquals(listOf("Tamanho", "Acompanhamentos", "Ver carrinho"), c.opcoes)
    }

    @Test fun carrinhoAteTresItensListaOsOutrosPeloNomeEQuantidade() {
        val acai = Conversa(acaiComTamanhos("300 ml", "500 ml")).comeca().escolhe("Açaí").escolhe("500 ml").escolhe("Granola")
            .escolhe("Repetir com mudança").escolhe("Acompanhamentos").escolhe("Banana")
        assertEquals(2, acai.carrinho.size)
        assertTrue(acai.texto, "Já no pedido: 1x Açaí 500 ml." in acai.texto)
        assertFalse(acai.texto, "E mais 1 item" in acai.texto)

        val tres = Conversa(marmita().comBebidas()).comeca()
            .escolhe("Marmita").escolhe("M,").escolhe("Frango").escolhe("Arroz")
            .escolhe("Mudar quantidade").diz("2")
            .escolhe("Pedir mais").escolhe("Bebidas").escolhe("Água").diz("1")
            .escolhe("Pedir mais").escolhe("Bebidas").escolhe("Refrigerante").diz("1")
        assertEquals(3, tres.carrinho.size)
        assertTrue(tres.texto, "Já no pedido: 2x Marmita M e 1x Água." in tres.texto)
        assertFalse(tres.texto, "E mais 2 itens" in tres.texto)
    }

    @Test fun carrinhoComQuatroItensMantemResumoNumerico() {
        val quatro = Conversa(marmita().comBebidas()).comeca()
            .escolhe("Marmita").escolhe("M,").escolhe("Frango").escolhe("Arroz")
            .escolhe("Pedir mais").escolhe("Bebidas").escolhe("Água").diz("1")
            .escolhe("Pedir mais").escolhe("Bebidas").escolhe("Refrigerante").diz("1")
            .escolhe("Pedir mais").escolhe("Marmita").escolhe("G,").escolhe("Bife").escolhe("Salada")
        assertEquals(4, quatro.carrinho.size)
        assertTrue(quatro.texto, "E mais 3 itens que já estavam no pedido." in quatro.texto)
        assertFalse(quatro.texto, "Já no pedido:" in quatro.texto)
    }
}
