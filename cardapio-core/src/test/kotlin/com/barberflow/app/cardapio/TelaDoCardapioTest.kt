package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelaDoCardapioTest {
    private val marmitas = Cardapio("marmita", "Marmitas", ordem = 0)
    private val pizzas = Cardapio("pizza", "Pizzas", ordem = 1)
    private val bebidas = Cardapio("bebidas", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 2)
    private val casaTres = CardapioDaCasa(cardapios = listOf(marmitas, pizzas, bebidas))

    // ---- 0. O que falta para vender

    @Test fun oQueFaltaParaORoboVender() {
        val casa = marmita(); val principal = casa.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }.id
        val turnos = listOf(Turno("s", principal, 5, 600, 660, 840))
        assertEquals("Escolha o que a casa vende", oQueFaltaNoCardapio(CardapioDaCasa(), emptyList(), SEXTA))
        val semPreco = casa.copy(opcoes = casa.opcoes.map { it.copy(precoCents = null) }, itens = casa.itens.map { it.copy(precoCents = null) })
        assertEquals("Coloque o preço dos produtos", oQueFaltaNoCardapio(semPreco, turnos, SEXTA))
        assertEquals("Coloque os dias e as horas de atendimento", oQueFaltaNoCardapio(casa, emptyList(), SEXTA))
        assertNull(oQueFaltaNoCardapio(casa, turnos, SEXTA))
        // O que acabou hoje não desfaz o passo, e o horário de outro cardápio não serve.
        assertNull(oQueFaltaNoCardapio(casa.copy(itens = casa.itens.map { it.copy(acabou = Acabou(null)) }), turnos, SEXTA))
        assertEquals("Coloque os dias e as horas de atendimento", oQueFaltaNoCardapio(casa, turnos.map { it.copy(cardapioId = "outro") }, SEXTA))
        // Cardápio criado e ainda sem produto; produto só de sábado com horário só de sexta.
        assertEquals("Crie pelo menos um produto", oQueFaltaNoCardapio(casa.copy(itens = emptyList()), turnos, SEXTA))
        assertEquals("Os produtos e os horários estão em dias diferentes", oQueFaltaNoCardapio(casa.copy(itens = casa.itens.map { it.copy(dias = Dias(setOf(6))) }), turnos, SEXTA))
        // Falta opção numa pergunta obrigatória: o preço está lá, então não é ele que falta.
        val semMistura = casa.copy(opcoes = casa.opcoes.filter { it.etapaId != "mis" })
        assertEquals("Complete as opções dos produtos", oQueFaltaNoCardapio(semMistura, turnos, SEXTA))
        // Bebida com preço não esconde que a marmita ainda está sem preço, com ou sem horário.
        val comAgua = semPreco.copy(
            cardapios = semPreco.cardapios + bebidas, categorias = semPreco.categorias + Categoria("c-beb", "bebidas", "Bebidas"),
            itens = semPreco.itens + Item("agua", "c-beb", "Água", precoCents = 400),
        )
        for (t in listOf(emptyList(), turnos)) assertEquals("Coloque o preço dos produtos", oQueFaltaNoCardapio(comAgua, t, SEXTA))
    }

    // ---- 1. Topo do cardápio

    @Test fun topoContaCardapiosAtivosEItensQueAcabaramHoje() {
        assertEquals("0 cardápios", topoDoCardapio(CardapioDaCasa(), SEXTA))
        assertEquals("1 cardápio", topoDoCardapio(marmita().copy(cardapios = marmita().cardapios + Cardapio("off", "Antigo", ativo = false)), SEXTA))
        assertEquals("3 cardápios", topoDoCardapio(casaTres, SEXTA))

        // Um item ativo acabado hoje; item inativo e acabado de ontem não contam.
        val comUm = marmita().copy(
            cardapios = listOf(marmitas, pizzas, bebidas),
            itens = marmita().itens + listOf(
                Item("feijoada", "cat", "Feijoada", precoCents = 2_500, acabou = Acabou(SEXTA)),
                Item("desligado", "cat", "Desligado", precoCents = 1_000, acabou = Acabou(null), ativo = false),
                Item("ontem", "cat", "De ontem", precoCents = 1_000, acabou = Acabou(SEXTA.minusDays(1))),
            ),
        )
        assertEquals("3 cardápios · 1 item acabou", topoDoCardapio(comUm, SEXTA))

        // Soma item ativo acabado com opção da lista da casa acabada no dia.
        val comDois = comUm.daCasa("feijao") { it.copy(acabou = Acabou(null)) }
        assertEquals("3 cardápios · 2 itens acabaram", topoDoCardapio(comDois, SEXTA))
        assertEquals("1 cardápio · 1 item acabou", topoDoCardapio(marmita().daCasa("arroz") { it.copy(acabou = Acabou(SEXTA)) }, SEXTA))
    }

    // ---- 2. Estado do cardápio

    @Test fun estadoAceitandoAgoraAindaHojeEProximaAbertura() {
        val turnos = (1..7).map { Turno("m$it", "marmita", it, 600, 660, 840) } +
            listOf(Turno("p5", "pizza", 5, 1080, 1110, 1470))

        // Aceitando agora (10h às 14h).
        assertEquals(
            EstadoDoCardapio(true, "Valendo agora", "Hoje: pedidos das 10h às 14h"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(), "marmita", hora("2026-12-25T12:00:00"), SP),
        )
        // Ainda abre hoje (pizza às 18h).
        assertEquals(
            EstadoDoCardapio(false, "Fechado agora", "Hoje: pedidos a partir das 18h"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(), "pizza", hora("2026-12-25T12:00:00"), SP),
        )
        // Não abre mais hoje: amanhã às 10h.
        assertEquals(
            EstadoDoCardapio(false, "Fechado agora", "Abre amanhã às 10h"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(), "marmita", hora("2026-12-25T15:00:00"), SP),
        )
        // Não abre mais hoje: outro dia da semana (segunda olhando pizza só de sexta).
        assertEquals(
            EstadoDoCardapio(false, "Fechado agora", "Abre sexta às 18h"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(), "pizza", hora("2026-12-28T12:00:00"), SP),
        )
        // Quinta 24/12 olhando próxima abertura em quinta 31/12 (7 dias): ganha a data; quarta 30/12 (6 dias): sem data.
        assertEquals(
            EstadoDoCardapio(false, "Fechado agora", "Abre quinta, 31/12 às 10h"),
            estadoDoCardapio(casaTres, listOf(Turno("m4", "marmita", 4, 600, 660, 840)), CasaAgora(), "marmita", hora("2026-12-24T15:00:00"), SP),
        )
        assertEquals(
            EstadoDoCardapio(false, "Fechado agora", "Abre quarta às 10h"),
            estadoDoCardapio(casaTres, listOf(Turno("m3", "marmita", 3, 600, 660, 840)), CasaAgora(), "marmita", hora("2026-12-24T15:00:00"), SP),
        )
        // Dois turnos no mesmo dia: mostra o turno em curso.
        val doisTurnos = turnos + Turno("m5b", "marmita", 5, 1080, 1110, 1320)
        assertEquals(
            EstadoDoCardapio(true, "Valendo agora", "Hoje: pedidos das 18h às 22h"),
            estadoDoCardapio(casaTres, doisTurnos, CasaAgora(), "marmita", hora("2026-12-25T19:00:00"), SP),
        )
    }

    @Test fun estadoFechadoNaMaoPausadaSemHorarioEAcompanhante() {
        val turnos = (1..7).map { Turno("m$it", "marmita", it, 600, 660, 840) }
        val meioDia = hora("2026-12-25T12:00:00")
        val quinzeHoras = hora("2026-12-25T15:00:00")

        // Cardápio fechado na mão: só hoje e até abrir.
        val marmitaHoje = casaTres.copy(cardapios = listOf(marmitas.copy(fechado = Acabou(SEXTA)), pizzas, bebidas))
        assertEquals(
            EstadoDoCardapio(false, "Fechado por você", "Só hoje, volta às 6h"),
            estadoDoCardapio(marmitaHoje, turnos, CasaAgora(), "marmita", meioDia, SP),
        )
        // No dia seguinte, o "só hoje" venceu e volta a valer.
        assertEquals(
            EstadoDoCardapio(true, "Valendo agora", "Hoje: pedidos das 10h às 14h"),
            estadoDoCardapio(marmitaHoje, turnos, CasaAgora(), "marmita", hora("2026-12-26T12:00:00"), SP),
        )
        val marmitaSempre = casaTres.copy(cardapios = listOf(marmitas.copy(fechado = Acabou(null)), pizzas, bebidas))
        assertEquals(
            EstadoDoCardapio(false, "Fechado por você", "Até você abrir"),
            estadoDoCardapio(marmitaSempre, turnos, CasaAgora(), "marmita", meioDia, SP),
        )

        // Casa fechada na mão: só hoje, com volta marcada e até abrir.
        assertEquals(
            EstadoDoCardapio(false, "Fechado por você", "Só hoje, volta às 6h"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(fechada = Acabou(SEXTA)), "marmita", meioDia, SP),
        )
        assertEquals(
            EstadoDoCardapio(false, "Fechado por você", "A casa volta sábado, 26/12"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(fechada = Acabou(SEXTA)), "marmita", hora("2026-12-24T22:00:00"), SP),
        )
        assertEquals(
            EstadoDoCardapio(false, "Fechado por você", "Até você abrir"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(fechada = Acabou(null)), "marmita", meioDia, SP),
        )

        // Casa pausada: até hora e até voltar; pausa vencida não pausa.
        assertEquals(
            EstadoDoCardapio(false, "Pedidos em pausa", "Volta às 13h30"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(pausa = Pausa.Ate(hora("2026-12-25T13:30:00"))), "marmita", meioDia, SP),
        )
        assertEquals(
            "a pausa acaba depois da última hora de hoje",
            EstadoDoCardapio(false, "Pedidos em pausa", "Volta amanhã às 10h"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(pausa = Pausa.Ate(hora("2026-12-25T19:30:00"))), "marmita", meioDia, SP),
        )
        assertEquals(
            EstadoDoCardapio(false, "Pedidos em pausa", "Até você voltar"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(pausa = Pausa.AteEuVoltar), "marmita", meioDia, SP),
        )
        assertEquals(
            EstadoDoCardapio(true, "Valendo agora", "Hoje: pedidos das 10h às 14h"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(pausa = Pausa.Ate(meioDia)), "marmita", meioDia, SP),
        )

        // Principal sem nenhum turno.
        assertEquals(
            EstadoDoCardapio(false, "Sem horário", "Coloque os dias e as horas para o robô vender."),
            estadoDoCardapio(casaTres, turnos, CasaAgora(), "pizza", meioDia, SP),
        )

        // Acompanhante: valendo quando algum principal está aberto, fechado quando nenhum está.
        assertEquals(
            EstadoDoCardapio(true, "Valendo agora", "Sem horário: acompanha o que estiver aberto"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(), "bebidas", meioDia, SP),
        )
        assertEquals(
            EstadoDoCardapio(false, "Fechado agora", "Sem horário: acompanha o que estiver aberto"),
            estadoDoCardapio(casaTres, turnos, CasaAgora(), "bebidas", quinzeHoras, SP),
        )
    }

    // ---- 3. Linhas dos itens

    @Test fun linhasOrdenamPorCategoriaOrdemENomeESoMostramAtivos() {
        val c = CardapioDaCasa(
            cardapios = listOf(Cardapio("c", "Lanches")),
            categorias = listOf(
                Categoria("catB", "c", "Bebidas", ordem = 1),
                Categoria("catA", "c", "Salgados", ordem = 0),
                Categoria("catOff", "c", "Oculta", ordem = 0, ativa = false),
            ),
            itens = listOf(
                Item("refri", "catB", "Refrigerante", precoCents = 700, ordem = 0),
                Item("agua", "catB", "Água", precoCents = 400, ordem = 0),
                Item("suco", "catB", "Suco", precoCents = 900, ordem = -1),
                Item("esfirra", "catA", "Esfirra", precoCents = 750, ordem = 0),
                Item("desligado", "catA", "Desligado", precoCents = 500, ordem = 0, ativo = false),
                Item("naOculta", "catOff", "Na oculta", precoCents = 500, ordem = 0),
            ),
        )
        assertEquals(
            listOf("Esfirra", "Suco", "Água", "Refrigerante"),
            linhasDosItens(c, "c", SEXTA).map { it.nome },
        )
    }

    @Test fun precosNoItemNoTamanhoENosSaboresComCentavosEFaltando() {
        // No item: inteiro, centavos, milhar e vazio.
        val itensSimples = CardapioDaCasa(
            cardapios = listOf(Cardapio("c", "Pratos")),
            categorias = listOf(Categoria("cat", "c", "Pratos")),
            itens = listOf(
                Item("i1", "cat", "Prato", precoCents = 2_200, ordem = 0),
                Item("i2", "cat", "Lanche", precoCents = 1_850, ordem = 1),
                Item("i3", "cat", "Combo festa", precoCents = 125_000, ordem = 2),
                Item("i4", "cat", "Sem preço", precoCents = null, ordem = 3),
            ),
        )
        assertEquals(
            listOf("R$ 22", "R$ 18,50", "R$ 1.250", "Coloque o preço"),
            linhasDosItens(itensSimples, "c", SEXTA).map { it.preco },
        )

        // Por tamanho: cheio, um faltando e todos faltando.
        assertEquals("P R$ 18 · M R$ 22 · G R$ 27", linhasDosItens(marmita(), "c", SEXTA).single().preco)
        val semP = marmita().opcao("tam.p") { it.copy(precoCents = null) }.semOpcao("tam.g")
        assertEquals("P sem preço · M R$ 22", linhasDosItens(semP, "c", SEXTA).single().preco)
        val semNenhumTam = marmita()
            .opcao("tam.p") { it.copy(precoCents = null) }
            .opcao("tam.m") { it.copy(precoCents = null) }
            .opcao("tam.g") { it.copy(precoCents = null) }
        assertEquals("Coloque o preço", linhasDosItens(semNenhumTam, "c", SEXTA).single().preco)

        // Nos sabores por tamanho: faixa, todos iguais, tamanho sem preço e nenhum preço.
        assertEquals("Broto R$ 28 a R$ 39 · Grande R$ 48 a R$ 70", linhasDosItens(pizza(), "c", SEXTA).single().preco)
        val todosIguais = pizza().copy(
            opcoes = pizza().opcoes.map { op ->
                if (op.etapaId == "sab") op.copy(precoPorTamanho = mapOf("tam.broto" to 2_800L, "tam.grande" to 4_800L)) else op
            },
        )
        assertEquals("Broto R$ 28 · Grande R$ 48", linhasDosItens(todosIguais, "c", SEXTA).single().preco)
        val semGrande = pizza().copy(
            opcoes = pizza().opcoes.map { op ->
                if (op.etapaId == "sab") op.copy(precoPorTamanho = op.precoPorTamanho - "tam.grande") else op
            },
        )
        assertEquals("Broto R$ 28 a R$ 39 · Grande sem preço", linhasDosItens(semGrande, "c", SEXTA).single().preco)
        val pizzaSemPreco = pizza().copy(
            opcoes = pizza().opcoes.map { op -> if (op.etapaId == "sab") op.copy(precoPorTamanho = emptyMap()) else op },
        )
        assertEquals("Coloque o preço", linhasDosItens(pizzaSemPreco, "c", SEXTA).single().preco)
    }

    @Test fun detalheMostraEtapasAtivasOuDiasDoItem() {
        assertEquals("Tamanho, mistura, acompanhamentos", linhasDosItens(marmita(), "c", SEXTA).single().detalhe)
        // Etapa inativa ("ponto da carne") não entra no detalhe.
        assertEquals("Adicionais, bebida do combo", linhasDosItens(hamburguer(), "c", SEXTA).single().detalhe)
        assertEquals(listOf("", "", ""), linhasDosItens(esfirras(), "c", SEXTA).map { it.detalhe })

        // Dias restritos substituem os nomes das etapas.
        val feijoada = marmita().item("marmita") { it.copy(dias = Dias(setOf(3, 6))) }
        val naSexta = linhasDosItens(feijoada, "c", SEXTA).single()
        assertEquals("Só quarta e sábado. Hoje não aparece", naSexta.detalhe)
        assertNull("fora do dia não é alerta", naSexta.alerta)
        assertTrue(naSexta.ligado)

        val noSabado = linhasDosItens(feijoada, "c", SEXTA.plusDays(1)).single()
        assertEquals("Só quarta e sábado.", noSabado.detalhe)
        assertNull(noSabado.alerta)
    }

    @Test fun alertaELigadoSeguemSituacaoDoItem() {
        val normal = linhasDosItens(marmita(), "c", SEXTA).single()
        assertNull(normal.alerta)
        assertTrue(normal.ligado)

        val acabouHoje = linhasDosItens(marmita().item("marmita") { it.copy(acabou = Acabou(SEXTA)) }, "c", SEXTA).single()
        assertEquals("ACABOU · só hoje, volta às 6h", acabouHoje.alerta)
        assertFalse(acabouHoje.ligado)

        val acabouSempre = linhasDosItens(marmita().item("marmita") { it.copy(acabou = Acabou(null)) }, "c", SEXTA).single()
        assertEquals("ACABOU · até você religar", acabouSempre.alerta)
        assertFalse(acabouSempre.ligado)

        val semPreco = linhasDosItens(marmita().opcao("tam.p") { it.copy(precoCents = null) }, "c", SEXTA).single()
        assertEquals("Não aparece: falta o preço", semPreco.alerta)
        // Um sabor sem preço num tamanho tira a pizza inteira do ar: a dona precisa saber qual.
        val pizza = linhasDosItens(pizza().opcao("sab.portuguesa") { it.copy(precoPorTamanho = mapOf("tam.broto" to 3_200L, "tam.grande" to 0L)) }, "c", SEXTA).single()
        assertEquals("Não aparece: falta o preço de Portuguesa", pizza.alerta)
        assertTrue(semPreco.ligado)

        val semMistura = linhasDosItens(marmita().acabou("frango", "bife"), "c", SEXTA).single()
        assertEquals("Não aparece: faltam opções em mistura", semMistura.alerta)
        assertTrue(semMistura.ligado)
    }

    // ---- 4. O que tem hoje

    @Test fun oQueTemHojeListaOpcoesSemTamanhoSemRepetirEComAlertas() {
        // Marmita: tamanho (P, M, G) não entra; mistura e acompanhamentos entram na ordem.
        val soQuarta = oQueTemHoje(marmita().daCasa("feijao") { it.copy(dias = Dias(setOf(3))) }, "c", SEXTA).single { it.opcaoDaCasaId == "feijao" }
        assertEquals("Hoje não aparece: só quarta", soQuarta.alerta)
        val marmitaHoje = oQueTemHoje(marmita().daCasa("feijao") { it.copy(acabou = Acabou(SEXTA)) }.acabou("bife"), "c", SEXTA)
        assertEquals(
            listOf(
                LinhaDaOpcao("bife", "Bife acebolado", "Mistura", "ACABOU · até você religar", false),
                LinhaDaOpcao("frango", "Frango grelhado", "Mistura", null, true),
                LinhaDaOpcao("arroz", "Arroz", "Acompanhamentos", null, true),
                LinhaDaOpcao("feijao", "Feijão", "Acompanhamentos", "ACABOU · só hoje, volta às 6h", false),
                LinhaDaOpcao("macarrao", "Macarrão", "Acompanhamentos", null, true),
                LinhaDaOpcao("salada", "Salada", "Acompanhamentos", null, true),
            ),
            marmitaHoje,
        )

        // Pizza: sabores e borda entram, tamanhos Broto e Grande não entram.
        assertEquals(
            listOf(
                "Calabresa" to "Sabores",
                "Da casa" to "Sabores",
                "Frango com catupiry" to "Sabores",
                "Portuguesa" to "Sabores",
                "Cheddar" to "Borda",
            ),
            oQueTemHoje(pizza(), "c", SEXTA).map { it.nome to it.detalhe },
        )

        // Hambúrguer: etapa inativa ("ponto da carne") não entra.
        assertEquals(
            listOf("Bacon", "Bacon em dobro", "Ovo", "Chope", "Suco"),
            oQueTemHoje(hamburguer(), "c", SEXTA).map { it.nome },
        )

        // Mesma opção da casa em duas etapas diferentes: aparece uma vez só com as duas etapas no detalhe.
        val emDuasEtapas = marmita().copy(
            opcoes = marmita().opcoes + OpcaoDaEtapa("aco.frango", "aco", "frango", 0, ordem = 4),
        )
        val frango = oQueTemHoje(emDuasEtapas, "c", SEXTA).single { it.opcaoDaCasaId == "frango" }
        assertEquals("Mistura, acompanhamentos", frango.detalhe)

        // Mesma opção usada na mesma etapa em dois itens: não repete o nome da etapa.
        var n = 0
        val lanches = montar(setOf("hamburguer")) { "h${++n}" }
        val bacon = oQueTemHoje(lanches, lanches.cardapios.single().id, SEXTA).single { it.nome == "Bacon" }
        assertEquals("Adicionais", bacon.detalhe)
    }

    // ---- 5. Os 15 modelos sem preço

    @Test fun modelosSemPrecoNaoEstouramETodoItemDizQueFaltaPreco() {
        var n = 0
        val c = montar(MODELOS.map { it.id }.toSet()) { "m${++n}" }
        assertEquals("16 cardápios", topoDoCardapio(c, SEXTA))

        val meioDia = hora("2026-12-25T12:00:00")
        val todasAsLinhas = mutableListOf<LinhaDoItem>()
        val alertas = mutableSetOf<String?>()
        for (cardapio in c.cardapios) {
            val estado = estadoDoCardapio(c, emptyList(), CasaAgora(), cardapio.id, meioDia, SP)
            if (cardapio.tipo == TipoCardapio.ACOMPANHANTE) {
                assertEquals(cardapio.nome, "Fechado agora", estado.titulo)
            } else {
                assertEquals(cardapio.nome, "Sem horário", estado.titulo)
            }
            val linhas = linhasDosItens(c, cardapio.id, SEXTA)
            linhas.forEach { linha ->
                assertEquals(linha.nome, "Coloque o preço", linha.preco)
                assertEquals(linha.nome, "Não aparece: falta o preço", linha.alerta)
                assertTrue(linha.nome, linha.ligado)
            }
            todasAsLinhas += linhas
            oQueTemHoje(c, cardapio.id, SEXTA).forEach { op ->
                alertas += op.alerta
                assertTrue(op.nome, op.ligado)
                assertTrue(op.nome, op.detalhe.isNotEmpty())
            }
        }
        assertEquals(c.itens.size, todasAsLinhas.size)
        assertEquals("adicional pago sem preço diz que não aparece; arroz sem custo não diz nada", setOf(null, "Não aparece: falta o preço"), alertas)
    }

    @Test fun itemTamanhoESaborAZeroDizemQueFaltaPrecoNaListaENaContagem() {
        val esfirraZero = esfirras()
            .item("carne") { it.copy(precoCents = 0L) }
            .item("queijo") { it.copy(precoCents = 0L) }
            .item("frango") { it.copy(precoCents = 0L) }
        val turnos = listOf(Turno("s", "c", 5, 600, 660, 840))
        val linhaCarne = linhasDosItens(esfirraZero, "c", SEXTA).first { it.itemId == "carne" }
        assertEquals("Coloque o preço", linhaCarne.preco)
        assertEquals("Não aparece: falta o preço", linhaCarne.alerta)
        assertEquals("Coloque o preço dos produtos", oQueFaltaNoCardapio(esfirraZero, turnos, SEXTA))

        val tamPZero = marmita().opcao("tam.p") { it.copy(precoCents = 0L) }.semOpcao("tam.g")
        val linhaTam = linhasDosItens(tamPZero, "c", SEXTA).single()
        assertEquals("P sem preço · M R$ 22", linhaTam.preco)
        assertEquals("Não aparece: falta o preço", linhaTam.alerta)

        val todosTamZero = marmita()
            .opcao("tam.p") { it.copy(precoCents = 0L) }
            .opcao("tam.m") { it.copy(precoCents = 0L) }
            .opcao("tam.g") { it.copy(precoCents = 0L) }
        assertEquals("Coloque o preço", linhasDosItens(todosTamZero, "c", SEXTA).single().preco)

        val saboresGrandeZero = pizza().copy(
            opcoes = pizza().opcoes.map { op ->
                if (op.etapaId == "sab") op.copy(precoPorTamanho = op.precoPorTamanho + ("tam.grande" to 0L)) else op
            },
        )
        assertEquals("Broto R$ 28 a R$ 39 · Grande sem preço", linhasDosItens(saboresGrandeZero, "c", SEXTA).single().preco)
    }

    @Test fun adicionalBordaEComplementoAZeroNaoViramFaltaDePrecoNoCardapio() {
        val turnos = listOf(Turno("s", "c", 5, 600, 660, 840))
        val lancheGratis = hamburguer().opcao("adi.bacon") { it.copy(precoCents = 0L) }
        val linhaLanche = linhasDosItens(lancheGratis, "c", SEXTA).single()
        assertEquals("R$ 25", linhaLanche.preco)
        assertNull(linhaLanche.alerta)
        assertNull(oQueTemHoje(lancheGratis, "c", SEXTA).single { it.opcaoDaCasaId == "bacon" }.alerta)
        assertNull(oQueFaltaNoCardapio(lancheGratis, turnos, SEXTA))

        val pizzaBordaGratis = pizza().opcao("bor.cheddar") {
            it.copy(precoPorTamanho = mapOf("tam.broto" to 0L, "tam.grande" to 0L))
        }
        assertNull(linhasDosItens(pizzaBordaGratis, "c", SEXTA).single().alerta)
        assertNull(oQueTemHoje(pizzaBordaGratis, "c", SEXTA).single { it.opcaoDaCasaId == "cheddar" }.alerta)
        assertNull(oQueFaltaNoCardapio(pizzaBordaGratis, turnos, SEXTA))
    }
}
