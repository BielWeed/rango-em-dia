package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AVendaTest {
    private fun sumiu(motivo: MotivoSumiu, onde: String, c: CardapioDaCasa, item: String) =
        assertEquals(Situacao.Sumiu(motivo, onde), situacao(c, item, SEXTA))

    private fun ItemAVenda.nomes(etapa: String, tamanho: String? = null) = etapas.first { it.etapa.id == etapa }.opcoesPara(tamanho).map { it.nome }

    @Test fun acabouOFeijaoTiraDeTodasAsMarmitas() {
        val base = marmita()
        val duas = base.copy(
            itens = base.itens + Item("fit", "cat", "Marmita fit", precoCents = 2_000),
            etapas = base.etapas + Etapa("aco2", "fit", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 2)),
            opcoes = base.opcoes + listOf(OpcaoDaEtapa("aco2.feijao", "aco2", "feijao", 0), OpcaoDaEtapa("aco2.salada", "aco2", "salada", 0)),
        )
        assertEquals(listOf("Feijão", "Salada"), duas.vende("fit").nomes("aco2"))
        val sem = duas.acabou("feijao")
        assertEquals(listOf("Salada"), sem.vende("fit").nomes("aco2"))
        assertEquals(listOf("Arroz", "Macarrão", "Salada"), sem.vende("marmita").nomes("aco"))
    }

    @Test fun feijoadaSoQuartaESabado() {
        val c = marmita().daCasa("bife") { it.copy(nome = "Feijoada", dias = Dias(setOf(3, 6))) }
        assertEquals(listOf("Frango grelhado"), c.vende("marmita").nomes("mis"))
        val sabado = situacao(c, "marmita", SEXTA.plusDays(1)) as Situacao.AVenda
        assertEquals(listOf("Feijoada", "Frango grelhado"), sabado.item.nomes("mis"))
    }

    @Test fun acabouSoHojeVoltaAmanha() {
        val c = marmita().daCasa("arroz") { it.copy(acabou = Acabou(SEXTA)) }
        assertEquals(listOf("Feijão", "Macarrão", "Salada"), c.vende("marmita").nomes("aco"))
        val sabado = situacao(c, "marmita", SEXTA.plusDays(1)) as Situacao.AVenda
        assertEquals(4, sabado.item.nomes("aco").size)
    }

    @Test fun tamanhoAcabadoComPrecoVazioNaoEscondeOItem() {
        val c = marmita().opcao("tam.g") { it.copy(precoCents = null) }
        sumiu(MotivoSumiu.SEM_PRECO, "G", c, "marmita")
        assertEquals(listOf("P", "M"), c.acabou("g").vende("marmita").nomes("tam"))
    }

    @Test fun saborSemPrecoNumTamanhoAVendaEscondeOItem() {
        val c = pizza().opcao("sab.portuguesa") { it.copy(precoPorTamanho = mapOf("tam.broto" to 3_200L)) }
        sumiu(MotivoSumiu.SEM_PRECO, "Portuguesa", c, "pizza")
        assertEquals(listOf("Broto"), c.acabou("grande").vende("pizza").nomes("tam"))
        assertEquals(listOf("Calabresa", "Da casa", "Frango com catupiry"), c.acabou("portuguesa").vende("pizza").nomes("sab"))
    }

    @Test fun etapaObrigatoriaSemOpcaoEscondeOItem() {
        sumiu(MotivoSumiu.SEM_OPCAO, "mistura", marmita().acabou("frango", "bife"), "marmita")
        sumiu(MotivoSumiu.SEM_OPCAO, "tamanho", marmita().acabou("p", "m", "g"), "marmita")
    }

    @Test fun soSomeOTamanhoQueNaoDaParaMontar() {
        // A G passa a exigir 2 misturas: com uma só, P e M continuam.
        val c = marmita().etapa("mis") { it.copy(limitePorTamanho = mapOf("tam.g" to Limite(2, 2))) }.acabou("bife")
        assertEquals(listOf("P", "M"), c.vende("marmita").nomes("tam"))
    }

    @Test fun saborQueNaoMisturaNaoCumpreMinimoDeDois() {
        val exigeDois = pizza().acabou("broto").etapa("sab") { it.copy(limitePorTamanho = mapOf("tam.grande" to Limite(2, 2))) }
        val sabores = exigeDois.vende("pizza").etapas[1].opcoesPara("tam.grande").map { it.nome }
        assertEquals("quem não mistura nem aparece", 3, sabores.size); assertEquals(false, "Da casa" in sabores)
        sumiu(MotivoSumiu.SEM_OPCAO, "sabores", exigeDois.acabou("frangoc", "portuguesa"), "pizza")
        // Com mínimo 1, só o "da casa" já basta, e a pergunta passa a ser de um sabor só.
        val soDaCasa = pizza().acabou("calabresa", "frangoc", "portuguesa").vende("pizza")
        assertEquals(Limite(1, 1), soDaCasa.etapas[1].limitePara("tam.grande"))
    }

    @Test fun limiteNuncaPassaDoQueSobrou() {
        val item = marmita().acabou("arroz", "feijao", "macarrao").vende("marmita")
        assertEquals(Limite(0, 1), item.etapas[2].limitePara("tam.m"))
        assertEquals(Limite(1, 2), item.etapas[1].limitePara("tam.g"))
        assertEquals(Limite(1, 1), item.etapas[1].limitePara("tam.m"))
    }

    @Test fun etapaDesligadaOuVaziaNaoEhPerguntada() {
        assertEquals(listOf("adi", "beb"), hamburguer().vende("xis").etapasPara(null).map { it.etapa.id })
        assertEquals(listOf("adi"), hamburguer().acabou("chope", "suco").vende("xis").etapasPara(null).map { it.etapa.id })
    }

    @Test fun adicionalSemPrecoNuncaSaiDeGraca() {
        val c = hamburguer().opcao("adi.bacon") { it.copy(precoCents = null) }
        assertEquals(listOf("Bacon em dobro", "Ovo"), c.vende("xis").nomes("adi"))
        // Só o tamanho sem preço perde a borda.
        val borda = pizza().opcao("bor.cheddar") { it.copy(precoPorTamanho = mapOf("tam.grande" to 800L)) }.vende("pizza")
        assertEquals(emptyList<String>(), borda.nomes("bor", "tam.broto"))
        assertEquals(listOf("tam", "sab"), borda.etapasPara("tam.broto").map { it.etapa.id })
        assertEquals(listOf("Cheddar"), borda.nomes("bor", "tam.grande"))
    }

    @Test fun tamanhoNovoSemPrecoNumSaborEscondeAPizza() {
        // Mesmo que alguém grave um preço geral no sabor, ele nunca vira o preço de um tamanho esquecido.
        val c = pizza().let { p ->
            p.copy(opcoes = p.opcoes + OpcaoDaEtapa("tam.familia", "tam", "familia", ordem = 2), lista = p.lista + OpcaoDaCasa("familia", "Família"))
        }.opcao("sab.calabresa") { it.copy(precoCents = 4_800) }
        sumiu(MotivoSumiu.SEM_PRECO, "Calabresa", c, "pizza")
    }

    @Test fun gruposDeSaboresFicamJuntos() {
        val c = pizza().opcao("sab.calabresa") { it.copy(grupo = "Tradicionais", ordem = 0) }.opcao("sab.dacasa") { it.copy(grupo = "Especiais", ordem = 1) }
            .opcao("sab.portuguesa") { it.copy(grupo = "Tradicionais", ordem = 2) }.opcao("sab.frangoc") { it.copy(grupo = "Especiais", ordem = 3) }
        assertEquals(listOf("Calabresa", "Portuguesa", "Da casa", "Frango com catupiry"), c.vende("pizza").nomes("sab"))
    }

    @Test fun itemDePrecoFixoAZeroContaComoSemPreco() {
        sumiu(MotivoSumiu.SEM_PRECO, "Carne", esfirras().item("carne") { it.copy(precoCents = 0) }, "carne")
        sumiu(MotivoSumiu.SEM_PRECO, "Carne", esfirras().item("carne") { it.copy(precoCents = null) }, "carne")
    }

    /** "Monte seu açaí" a R$ 0,00, com o copo obrigatório de R$ 12 ou R$ 16, nunca sai de graça: continua à venda. */
    @Test fun itemAZeroComEscolhaObrigatoriaPagaContinuaAVenda() {
        val aZero = hamburguer().item("xis") { it.copy(precoCents = 0) }.etapa("ponto") { it.copy(ativa = true) }
        // "Ponto da carne" é obrigatório e grátis; os adicionais são pagos, mas ninguém é obrigado a pôr.
        sumiu(MotivoSumiu.SEM_PRECO, "X-salada", aZero, "xis")
        assertEquals("No item, falta colocar", ondeFicaOPreco(aZero, "xis"))
        val pago = aZero.opcao("ponto.mal") { it.copy(precoCents = 1_600) }
        assertEquals("X-salada", pago.vende("xis").item.nome)
        assertTrue(ondeFicaOPreco(pago, "xis"), "0,00" in ondeFicaOPreco(pago, "xis"))
        sumiu(MotivoSumiu.SEM_PRECO, "X-salada", pago.etapa("ponto") { it.copy(limite = Limite(0, 1)) }, "xis")
        sumiu(MotivoSumiu.SEM_PRECO, "X-salada", pago.item("xis") { it.copy(precoCents = null) }, "xis")
    }

    @Test fun adicionalBordaEComplementoAZeroContinuamValendo() {
        val lanche = hamburguer().opcao("adi.bacon") { it.copy(precoCents = 0L) }
        assertTrue("Bacon" in lanche.vende("xis").nomes("adi"))

        val pizzaComBordaGratis = pizza().opcao("bor.cheddar") {
            it.copy(precoPorTamanho = mapOf("tam.broto" to 0L, "tam.grande" to 0L))
        }
        assertEquals(listOf("Cheddar"), pizzaComBordaGratis.vende("pizza").nomes("bor", "tam.broto"))
        assertEquals(listOf("Cheddar"), pizzaComBordaGratis.vende("pizza").nomes("bor", "tam.grande"))

        // Acompanhamentos da marmita já nascem a R$ 0,00 e seguem aparecendo.
        assertEquals(listOf("Arroz", "Feijão", "Macarrão", "Salada"), marmita().vende("marmita").nomes("aco"))
    }

    @Test fun motivosDoProprioItem() {
        sumiu(MotivoSumiu.DESLIGADO, "Carne", esfirras().item("carne") { it.copy(ativo = false) }, "carne")
        sumiu(MotivoSumiu.FORA_DO_DIA, "Carne", esfirras().item("carne") { it.copy(dias = Dias(setOf(1))) }, "carne")
        sumiu(MotivoSumiu.ACABOU, "Carne", esfirras().item("carne") { it.copy(acabou = Acabou(null)) }, "carne")
        val c = esfirras()
        sumiu(MotivoSumiu.DESLIGADO, "Carne", c.copy(categorias = c.categorias.map { it.copy(ativa = false) }), "carne")
        sumiu(MotivoSumiu.DESLIGADO, "Carne", c.copy(cardapios = c.cardapios.map { it.copy(ativo = false) }), "carne")
        sumiu(MotivoSumiu.DESLIGADO, "nao-existe", c, "nao-existe")
    }

    @Test fun ordemDaCasaEDepoisAlfabeticaComAcento() {
        fun item(nome: String, ordem: Int = 0) = Item(nome, "cat", nome, precoCents = 500, ordem = ordem)
        val c = esfirras().copy(itens = listOf(item("Refrigerante"), item("Água"), item("suco"), item("Zero", -1), item("Oculto").copy(precoCents = null)))
        assertEquals(listOf("Zero", "Água", "Refrigerante", "suco"), itensDaCategoria(c, "cat", SEXTA).map { it.item.nome })
        assertTrue(itensDaCategoria(c, "outra", SEXTA).isEmpty())
    }
}
