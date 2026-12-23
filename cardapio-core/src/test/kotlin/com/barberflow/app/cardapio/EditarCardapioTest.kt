package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditarCardapioTest {
    private fun ids(prefixo: String = "n"): () -> String {
        var i = 0
        return { "$prefixo${++i}" }
    }

    private fun semReferenciaQuebrada(c: CardapioDaCasa, onde: String) {
        val quebradas = conferir(c).filter { it.defeito == Defeito.REFERENCIA_QUEBRADA }
        assertEquals(onde, emptyList<Problema>(), quebradas)
    }

    @Test fun idDesconhecidoDevolveOMesmoCardapio() {
        val c = pizza()
        assertEquals(c, c.semCardapio("nao-existe"))
        assertEquals(c, c.semCategoria("nao-existe"))
        assertEquals(c, c.semItem("nao-existe"))
        assertEquals(c, c.semEtapa("nao-existe"))
        assertEquals(c, c.semOpcao("nao-existe"))
        assertEquals(c, c.semOpcaoDaCasa("nao-existe"))
        assertEquals(c, c.precoEm("nao-existe", OndeFicaOPreco.ITEM))
        var chamou = false
        assertEquals(c, c.comCopiaDoItem("nao-existe", "Cópia") { chamou = true; "x" })
        assertFalse(chamou)
    }

    @Test fun apagarEmCascataLimpaDependentesEMantemLista() {
        val dois = marmita().juntar(montar(setOf("pizza"), ids("p")))
        val semMarmita = dois.semCardapio("c")
        assertEquals(listOf("Pizzas"), semMarmita.cardapios.map { it.nome })
        assertEquals(listOf("Pizzas"), semMarmita.categorias.map { it.nome })
        assertEquals(listOf("Pizza"), semMarmita.itens.map { it.nome })
        assertTrue(semMarmita.lista.any { it.id == "arroz" })
        assertEquals(emptyList<Problema>(), conferir(semMarmita))

        val semCat = pizza().semCategoria("cat")
        assertEquals(1, semCat.cardapios.size)
        assertTrue(semCat.categorias.isEmpty() && semCat.itens.isEmpty() && semCat.etapas.isEmpty() && semCat.opcoes.isEmpty())
        assertEquals(emptyList<Problema>(), conferir(semCat))

        val semItem = esfirras().semItem("queijo")
        assertEquals(listOf("carne", "frango"), semItem.itens.map { it.id })
        assertEquals(emptyList<Problema>(), conferir(semItem))
    }

    @Test fun apagarTamanhoLimpaMapasPorTamanhoPorQualquerCaminho() {
        val semOpcao = pizza().semOpcao("tam.grande")
        assertEquals(emptyMap<String, Limite>(), semOpcao.etapas.first { it.id == "sab" }.limitePorTamanho)
        assertEquals(mapOf("tam.broto" to 2_800L), semOpcao.opcoes.first { it.id == "sab.calabresa" }.precoPorTamanho)
        assertEquals(mapOf("tam.broto" to 400L), semOpcao.opcoes.first { it.id == "bor.cheddar" }.precoPorTamanho)
        assertEquals(emptyList<Problema>(), conferir(semOpcao))

        val semDaCasa = pizza().semOpcaoDaCasa("grande")
        assertTrue(semDaCasa.lista.none { it.id == "grande" })
        assertTrue(semDaCasa.opcoes.none { it.id == "tam.grande" })
        assertEquals(emptyMap<String, Limite>(), semDaCasa.etapas.first { it.id == "sab" }.limitePorTamanho)
        assertEquals(mapOf("tam.broto" to 400L), semDaCasa.opcoes.first { it.id == "bor.cheddar" }.precoPorTamanho)
        assertEquals(emptyList<Problema>(), conferir(semDaCasa))

        val semEtapaTam = pizza().semEtapa("tam")
        assertTrue(semEtapaTam.etapas.none { it.id == "tam" })
        assertTrue(semEtapaTam.opcoes.none { it.etapaId == "tam" })
        assertEquals(emptyMap<String, Limite>(), semEtapaTam.etapas.first { it.id == "sab" }.limitePorTamanho)
        assertTrue(semEtapaTam.opcoes.all { it.precoPorTamanho.isEmpty() })
        semReferenciaQuebrada(semEtapaTam, "pizza sem etapa tamanho")
    }

    @Test fun etapaQueFicouSemOpcaoPermanece() {
        val semBorda = pizza().semOpcao("bor.cheddar")
        assertTrue(semBorda.etapas.any { it.id == "bor" })
        assertTrue(semBorda.opcoes.none { it.etapaId == "bor" })
        assertEquals(emptyList<Problema>(), conferir(semBorda))

        val semBordaPelaCasa = pizza().semOpcaoDaCasa("cheddar")
        assertTrue(semBordaPelaCasa.etapas.any { it.id == "bor" })
        assertTrue(semBordaPelaCasa.opcoes.none { it.etapaId == "bor" })
        assertEquals(emptyList<Problema>(), conferir(semBordaPelaCasa))
    }

    @Test fun semOpcaoDaCasaApagaTodasAsReferenciasCompartilhadas() {
        val junto = montar(setOf("hamburguer", "pastel"), ids("hp"))
        val bacon = junto.lista.single { it.nome == "Bacon" }
        assertEquals(7, junto.opcoes.count { it.opcaoDaCasaId == bacon.id })
        val semBacon = junto.semOpcaoDaCasa(bacon.id)
        assertTrue(semBacon.lista.none { it.id == bacon.id })
        assertTrue(semBacon.opcoes.none { it.opcaoDaCasaId == bacon.id })
        assertEquals(emptyList<Problema>(), conferir(semBacon))
    }

    @Test fun apagarCadaPecaDosQuinzeModelosNuncaQuebraReferencias() {
        val cru = montar(MODELOS.map { it.id }.toSet(), ids("m"))
        // Também testa com preços por tamanho preenchidos em sabores e escolhas, para exercitar precoPorTamanho.
        val comPrecosPorTamanho = cru.copy(
            opcoes = cru.opcoes.map { op ->
                val etapa = cru.etapas.first { it.id == op.etapaId }
                val tamanhos = cru.etapas.filter { it.itemId == etapa.itemId && it.tipo == TipoEtapa.TAMANHO }
                    .flatMap { t -> cru.opcoes.filter { it.etapaId == t.id } }.map { it.id }
                if (etapa.tipo != TipoEtapa.TAMANHO && tamanhos.isNotEmpty()) op.copy(precoPorTamanho = tamanhos.associateWith { 500L })
                else op
            },
        )
        for (base in listOf(cru, comPrecosPorTamanho)) {
            base.cardapios.forEach { semReferenciaQuebrada(base.semCardapio(it.id), "cardapio ${it.nome}") }
            base.categorias.forEach { semReferenciaQuebrada(base.semCategoria(it.id), "categoria ${it.nome}") }
            base.itens.forEach { semReferenciaQuebrada(base.semItem(it.id), "item ${it.nome}") }
            base.etapas.forEach { semReferenciaQuebrada(base.semEtapa(it.id), "etapa ${it.nome}") }
            base.opcoes.forEach { semReferenciaQuebrada(base.semOpcao(it.id), "opcao ${it.id}") }
            base.lista.forEach { semReferenciaQuebrada(base.semOpcaoDaCasa(it.id), "daCasa ${it.nome}") }
        }
    }

    @Test fun precoEmTrocaLugarLimpaOsOutrosEPreservaEscolhas() {
        for (onde in OndeFicaOPreco.entries) {
            val p = pizza().precoEm("pizza", onde)
            assertTrue("pizza -> $onde", conferir(p).none { it.defeito == Defeito.PRECO_EM_DOIS_LUGARES })
            assertEquals(mapOf("tam.broto" to 400L, "tam.grande" to 800L), p.opcoes.first { it.id == "bor.cheddar" }.precoPorTamanho)

            val m = marmita().precoEm("marmita", onde)
            assertTrue("marmita -> $onde", conferir(m).none { it.defeito == Defeito.PRECO_EM_DOIS_LUGARES })
            assertEquals(0L, m.opcoes.first { it.id == "mis.frango" }.precoCents)
            assertEquals(0L, m.opcoes.first { it.id == "aco.arroz" }.precoCents)
        }

        val pizzaNoItem = pizza().precoEm("pizza", OndeFicaOPreco.ITEM)
        assertEquals(OndeFicaOPreco.ITEM, pizzaNoItem.itens.single().ondeFicaOPreco)
        assertTrue(pizzaNoItem.opcoes.filter { it.etapaId == "sab" }.all { it.precoCents == null && it.precoPorTamanho.isEmpty() })

        val marmitaNoItem = marmita().precoEm("marmita", OndeFicaOPreco.ITEM)
        assertTrue(marmitaNoItem.opcoes.filter { it.etapaId == "tam" }.all { it.precoCents == null && it.precoPorTamanho.isEmpty() })
    }

    @Test fun precoEmMantemPrecoQueJaExistiaNoLugarNovoELimpaFormaErradaNoMesmoLugar() {
        // Estado sujo com preço em todos os lugares, inclusive precoPorTamanho em TAMANHO e precoCents em SABORES com tamanho.
        val suja = pizza()
            .item("pizza") { it.copy(precoCents = 4_500) }
            .opcao("tam.broto") { it.copy(precoCents = 2_500, precoPorTamanho = mapOf("tam.grande" to 100L)) }
            .opcao("sab.calabresa") { it.copy(precoCents = 3_500) }

        val noItem = suja.precoEm("pizza", OndeFicaOPreco.ITEM)
        assertEquals(4_500L, noItem.itens.single().precoCents)
        assertTrue(conferir(noItem).none { it.defeito == Defeito.PRECO_EM_DOIS_LUGARES })

        val noTamanho = suja.precoEm("pizza", OndeFicaOPreco.TAMANHO)
        assertNull(noTamanho.itens.single().precoCents)
        assertEquals(2_500L, noTamanho.opcoes.first { it.id == "tam.broto" }.precoCents)
        assertEquals(emptyMap<String, Long>(), noTamanho.opcoes.first { it.id == "tam.broto" }.precoPorTamanho)
        assertTrue(conferir(noTamanho).none { it.defeito == Defeito.PRECO_EM_DOIS_LUGARES })

        val nosSabores = suja.precoEm("pizza", OndeFicaOPreco.SABORES)
        assertNull(nosSabores.itens.single().precoCents)
        assertNull(nosSabores.opcoes.first { it.id == "tam.broto" }.precoCents)
        assertNull(nosSabores.opcoes.first { it.id == "sab.calabresa" }.precoCents)
        assertEquals(mapOf("tam.broto" to 2_800L, "tam.grande" to 4_800L), nosSabores.opcoes.first { it.id == "sab.calabresa" }.precoPorTamanho)
        assertEquals(emptyList<Problema>(), conferir(nosSabores))

        // Sem etapa de tamanho, o preço do sabor fica em precoCents e é preservado.
        val semTamanho = pizza().semEtapa("tam").opcao("sab.calabresa") { it.copy(precoCents = 3_500) }.item("pizza") { it.copy(precoCents = 4_000) }
        val saboresSemTam = semTamanho.precoEm("pizza", OndeFicaOPreco.SABORES)
        assertNull(saboresSemTam.itens.single().precoCents)
        assertEquals(3_500L, saboresSemTam.opcoes.first { it.id == "sab.calabresa" }.precoCents)
        assertEquals(emptyList<Problema>(), conferir(saboresSemTam))
    }

    private fun CardapioDaCasa.nomeDe(op: OpcaoDaEtapa) = lista.first { it.id == op.opcaoDaCasaId }.nome

    @Test fun comCopiaDoItemRemapeiaTamanhosMantemListaEOrdem() {
        val original = pizza()
        val copiado = original.comCopiaDoItem("pizza", "Pizza doce", ids("cp"))
        assertEquals(emptyList<Problema>(), conferir(copiado))
        assertEquals(original.lista, copiado.lista.take(original.lista.size))
        assertEquals("a cópia ganha os tamanhos dela", setOf("Broto", "Grande"), copiado.lista.drop(original.lista.size).map { it.nome }.toSet())
        assertEquals(2, copiado.itens.size)
        val novo = copiado.itens.single { it.nome == "Pizza doce" }
        assertNotEquals("pizza", novo.id)
        assertEquals(1, novo.ordem)

        val novasEtapas = copiado.etapas.filter { it.itemId == novo.id }
        assertEquals(3, novasEtapas.size)
        assertTrue(novasEtapas.none { e -> original.etapas.any { it.id == e.id } })
        val novoTam = novasEtapas.single { it.tipo == TipoEtapa.TAMANHO }
        val novoSab = novasEtapas.single { it.tipo == TipoEtapa.SABORES }
        val novoBor = novasEtapas.single { it.tipo == TipoEtapa.ESCOLHA }
        val tamGrandeNovo = copiado.opcoes.single { it.etapaId == novoTam.id && copiado.nomeDe(it) == "Grande" }.id
        val tamBrotoNovo = copiado.opcoes.single { it.etapaId == novoTam.id && copiado.nomeDe(it) == "Broto" }.id
        assertNotEquals("tam.grande", tamGrandeNovo)
        assertEquals(mapOf(tamGrandeNovo to Limite(1, 2)), novoSab.limitePorTamanho)

        val calabresaNova = copiado.opcoes.single { it.etapaId == novoSab.id && it.opcaoDaCasaId == "calabresa" }
        assertEquals(mapOf(tamBrotoNovo to 2_800L, tamGrandeNovo to 4_800L), calabresaNova.precoPorTamanho)
        val bordaNova = copiado.opcoes.single { it.etapaId == novoBor.id && it.opcaoDaCasaId == "cheddar" }
        assertEquals(mapOf(tamBrotoNovo to 400L, tamGrandeNovo to 800L), bordaNova.precoPorTamanho)

        // Original fica intacto e a cópia calcula o mesmo preço.
        assertEquals(mapOf("tam.grande" to Limite(1, 2)), copiado.etapas.first { it.id == "sab" }.limitePorTamanho)
        val conta = calcular(
            copiado.vende(novo.id),
            Escolhas(mapOf(novoTam.id to listOf(tamGrandeNovo), novoSab.id to listOf(calabresaNova.id), novoBor.id to listOf(bordaNova.id))),
        )
        assertEquals(ResultadoDaConta.Ok(PrecoDoItem(4_800, 800)), conta)
    }

    @Test fun comCopiaDoItemOrdemSegueMaiorDaCategoriaEMantemRetiraveis() {
        val base = hamburguer().copy(
            categorias = hamburguer().categorias + Categoria("outra", "c", "Outra", ordem = 1),
            itens = listOf(
                hamburguer().itens.single().copy(ordem = 4),
                Item("outro-cat", "outra", "Outro", precoCents = 1_000, ordem = 99),
            ),
        )
        val copiado = base.comCopiaDoItem("xis", "X-bacon", ids("x"))
        val novo = copiado.itens.single { it.nome == "X-bacon" }
        assertEquals(5, novo.ordem)
        assertEquals(base.itens.first { it.id == "xis" }.retiraveis, novo.retiraveis)
        assertEquals(emptyList<Problema>(), conferir(copiado))
    }

    @Test fun juntarReaproveitaOpcaoDaCasaESegueOrdem() {
        val lanches = montar(setOf("hamburguer"), ids("h"))
        val pasteis = montar(setOf("pastel"), ids("p")).let { p ->
            // Simula nome com maiúsculas e espaços nas pontas para conferir a normalização.
            p.copy(lista = p.lista.map { if (it.nome == "Bacon") it.copy(nome = "  BACON  ") else it })
        }
        val junto = lanches.juntar(pasteis)
        assertEquals(emptyList<Problema>(), conferir(junto))
        assertEquals(listOf(0, 1), junto.cardapios.map { it.ordem })
        assertEquals(listOf(0, 1), junto.categorias.map { it.ordem })

        val baconOriginal = lanches.lista.single { it.nome == "Bacon" }
        assertEquals(1, junto.lista.count { it.nome.trim().equals("bacon", ignoreCase = true) })
        assertEquals(baconOriginal.id, junto.lista.single { it.nome == "Bacon" }.id)
        assertEquals(7, junto.opcoes.count { it.opcaoDaCasaId == baconOriginal.id })
        assertEquals(1, junto.lista.count { it.nome == "Queijo" })

        // Ordem continua depois da última mesmo com buracos na numeração existente.
        val comBuraco = lanches.copy(
            cardapios = lanches.cardapios.map { it.copy(ordem = 3) },
            categorias = lanches.categorias.map { it.copy(ordem = 5) },
        ).juntar(montar(setOf("esfirra"), ids("e")))
        assertEquals(listOf(3, 4), comBuraco.cardapios.map { it.ordem })
        assertEquals(listOf(5, 6, 7, 8), comBuraco.categorias.map { it.ordem })
        assertEquals(emptyList<Problema>(), conferir(comBuraco))

        // Juntar vazio devolve o mesmo; juntar churrasco num vazio preserva tamanhos independentes.
        assertEquals(lanches, lanches.juntar(CardapioDaCasa()))
        val churrasco = montar(setOf("churrasco"), ids("ch"))
        assertEquals(churrasco, CardapioDaCasa().juntar(churrasco))
    }

    @Test fun turnosCopiadosTrocaDestinosMantemOrigemEOutrosCardapios() {
        val m1a = Turno("m1a", "marmita", 1, 540, 660, 840)
        val m1b = Turno("m1b", "marmita", 1, 1080, 1110, 1320)
        val m2Antigo = Turno("m2", "marmita", 2, 600, 660, 780)
        val m5 = Turno("m5", "marmita", 5, 600, 660, 840)
        val p2 = Turno("p2", "pizza", 2, 1080, 1110, 1470)
        val base = listOf(m1a, m1b, m2Antigo, m5, p2)

        val copiados = turnosCopiados(base, "marmita", deDia = 1, paraDias = setOf(1, 2, 3), novoId = ids("t"))
        assertEquals(emptyList<String>(), conferirTurnos(copiados))
        // Origem continua com os mesmos ids, outro cardápio e dia fora do destino não mudam.
        assertEquals(listOf(m1a, m1b), copiados.filter { it.cardapioId == "marmita" && it.diaIso == 1 })
        assertEquals(listOf(p2), copiados.filter { it.cardapioId == "pizza" })
        assertEquals(listOf(m5), copiados.filter { it.cardapioId == "marmita" && it.diaIso == 5 })
        // Dias 2 e 3 receberam os dois turnos de segunda, substituindo m2Antigo.
        assertTrue(copiados.none { it.id == "m2" })
        for (dia in listOf(2, 3)) {
            val doDia = copiados.filter { it.cardapioId == "marmita" && it.diaIso == dia }
            assertEquals(listOf(540 to 840, 1080 to 1320), doDia.map { it.aceitaDe to it.aceitaAte })
            assertTrue(doDia.all { it.id.startsWith("t") })
        }

        // Copiar um dia fechado (sem turnos) limpa os destinos daquele cardápio.
        val fechado = turnosCopiados(base, "marmita", deDia = 7, paraDias = setOf(2, 5), novoId = ids("f"))
        assertTrue(fechado.none { it.cardapioId == "marmita" && it.diaIso in setOf(2, 5) })
        assertEquals(listOf(p2), fechado.filter { it.cardapioId == "pizza" })
        assertEquals(listOf(m1a, m1b), fechado.filter { it.cardapioId == "marmita" && it.diaIso == 1 })

        // Destino só com a própria origem não muda nada.
        assertEquals(base, turnosCopiados(base, "marmita", deDia = 1, paraDias = setOf(1), novoId = ids("z")))
    }

    @Test fun diasIguaisAgrupaPorHorarioNaOrdemDaSemana() {
        val turnos = listOf(
            Turno("m5-tarde", "marmita", 5, 1080, 1110, 1320),
            Turno("m5-manha", "marmita", 5, 540, 660, 840),
            Turno("m2-manha", "marmita", 2, 540, 660, 840),
            Turno("m2-tarde", "marmita", 2, 1080, 1110, 1320),
            // Entrega diferente não agrupa com terça/sexta.
            Turno("m3-manha", "marmita", 3, 540, 600, 840),
            Turno("m3-tarde", "marmita", 3, 1080, 1110, 1320),
            Turno("m7", "marmita", 7, 600, 660, 900),
            Turno("m1", "marmita", 1, 600, 660, 900),
            Turno("p1", "pizza", 1, 1080, 1110, 1470),
        )
        val grupos = diasIguais(turnos, "marmita")
        assertEquals(3, grupos.size)
        assertEquals(setOf(1, 7), grupos[0].first)
        assertEquals(listOf("m1"), grupos[0].second.map { it.id })
        assertEquals(setOf(2, 5), grupos[1].first)
        assertEquals(listOf("m2-manha", "m2-tarde"), grupos[1].second.map { it.id })
        assertEquals(setOf(3), grupos[2].first)
        assertEquals(listOf("m3-manha", "m3-tarde"), grupos[2].second.map { it.id })
        assertEquals(emptyList<Pair<Set<Int>, List<Turno>>>(), diasIguais(turnos, "outro"))
    }

    @Test fun textoDosDiasFormataFaixasELista() {
        assertEquals("", textoDosDias(emptySet()))
        assertEquals("Todos os dias", textoDosDias((1..7).toSet()))
        assertEquals("Segunda a sábado", textoDosDias((1..6).toSet()))
        assertEquals("Terça a quinta e domingo", textoDosDias(setOf(2, 3, 4, 7)))
        assertEquals("Sexta e sábado", textoDosDias(setOf(5, 6)))
        assertEquals("Quarta", textoDosDias(setOf(3)))
        assertEquals("Segunda, quarta e sexta", textoDosDias(setOf(1, 3, 5)))
        assertEquals("Sábado e domingo", textoDosDias(setOf(6, 7)))
        assertEquals("Segunda e domingo", textoDosDias(setOf(1, 7)))
        assertEquals("Segunda, terça e domingo", textoDosDias(setOf(1, 2, 7)))
        assertEquals("Segunda, sábado e domingo", textoDosDias(setOf(1, 6, 7)))
        assertEquals("Segunda a quarta e sexta a domingo", textoDosDias(setOf(1, 2, 3, 5, 6, 7)))
        assertEquals("Segunda, terça e quinta a sábado", textoDosDias(setOf(1, 2, 4, 5, 6)))
        assertEquals("Segunda a quarta, sexta e sábado", textoDosDias(setOf(1, 2, 3, 5, 6)))
    }

    @Test fun bebidasAdicionadasDepoisContinuamAcompanhando() {
        val casa = montar(setOf("marmita"), ids("m")).comModelos(setOf("bebidas"), ids("b"))
        assertEquals(TipoCardapio.ACOMPANHANTE, casa.cardapios.first { it.nome == "Bebidas" }.tipo); assertEquals(emptyList<Problema>(), conferir(casa))
        assertEquals("casa só de bebidas precisa abrir", TipoCardapio.PRINCIPAL, CardapioDaCasa().comModelos(setOf("bebidas"), ids("b")).cardapios.single().tipo)
    }

    @Test fun saborNaoSeJuntaComAdicionalDeMesmoNome() {
        val casa = montar(setOf("acai"), ids("a")).comModelos(setOf("sorvete"), ids("s"))
        assertEquals("o morango do açaí e o sorvete de morango", 2, casa.lista.count { it.nome == "Morango" })
        val comCalabresa = CardapioDaCasa(lista = listOf(OpcaoDaCasa("cal", "Calabresa"))).juntar(montar(setOf("pizza"), ids("p")))
        assertTrue("a calabresa da pizza ainda tira a cebola", comCalabresa.lista.any { it.nome == "Calabresa" && it.retiraveis.isNotEmpty() })
    }

    @Test fun juntarNuncaPerdeAMarcaDeAlcool() {
        val casa = CardapioDaCasa(lista = listOf(OpcaoDaCasa("a", "Chope"), OpcaoDaCasa("b", "Limão")), opcoes = listOf(OpcaoDaEtapa("oa", "e", "a"), OpcaoDaEtapa("ob", "e", "b")))
        val junto = casa.juntar(CardapioDaCasa(lista = listOf(OpcaoDaCasa("x", " chope ", alcool = true), OpcaoDaCasa("y", "Gelo"))))
        assertEquals(listOf("a" to true, "b" to false, "y" to false), junto.lista.map { it.id to it.alcool })
    }
}
