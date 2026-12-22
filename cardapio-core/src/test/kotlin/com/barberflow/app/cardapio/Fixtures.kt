package com.barberflow.app.cardapio

/** Cardápios de exemplo dos testes, com os valores das telas aprovadas. Ids legíveis: a opção é "etapa.opção". */

internal val CEBOLA = Ingrediente("cebola", "Cebola")

private fun casa(id: String, nome: String, vararg tirar: Ingrediente, alcool: Boolean = false) =
    OpcaoDaCasa(id, nome, retiraveis = tirar.toList(), alcool = alcool)

private fun opcao(etapa: String, daCasa: String, preco: Long? = null, porTamanho: Map<String, Long> = emptyMap(), naoMistura: Boolean = false, ordem: Int = 0) =
    OpcaoDaEtapa("$etapa.$daCasa", etapa, daCasa, preco, porTamanho, naoMistura, ordem = ordem)

private fun menu(nome: String, itens: List<Item>, etapas: List<Etapa>, opcoes: List<OpcaoDaEtapa>, lista: List<OpcaoDaCasa>, varios: Boolean = false) =
    CardapioDaCasa(listOf(Cardapio("c", nome)), listOf(Categoria("cat", "c", nome, variosDeUmaVez = varios)), itens, etapas, opcoes, lista)

/** P 18, M 22, G 27. Mistura: 1 em P e M, até 2 na G. Acompanhamentos: até 3, sem custo. */
internal fun marmita() = menu(
    "Marmitas",
    listOf(Item("marmita", "cat", "Marmita", ondeFicaOPreco = OndeFicaOPreco.TAMANHO)),
    listOf(
        Etapa("tam", "marmita", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
        Etapa("mis", "marmita", TipoEtapa.ESCOLHA, "mistura", Limite(1, 1), mapOf("tam.g" to Limite(1, 2)), ordem = 1),
        Etapa("aco", "marmita", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 3), ordem = 2),
    ),
    listOf(
        opcao("tam", "p", 1_800, ordem = 0), opcao("tam", "m", 2_200, ordem = 1), opcao("tam", "g", 2_700, ordem = 2),
        opcao("mis", "frango", 0), opcao("mis", "bife", 0),
        opcao("aco", "arroz", 0, ordem = 0), opcao("aco", "feijao", 0, ordem = 1), opcao("aco", "macarrao", 0, ordem = 2), opcao("aco", "salada", 0, ordem = 3),
    ),
    listOf(
        casa("p", "P"), casa("m", "M"), casa("g", "G"), casa("frango", "Frango grelhado"), casa("bife", "Bife acebolado", CEBOLA),
        casa("arroz", "Arroz"), casa("feijao", "Feijão"), casa("macarrao", "Macarrão"), casa("salada", "Salada"),
    ),
)

/** Preço nos sabores, por tamanho. Broto: 1 sabor. Grande: até 2. "Da casa" não mistura. Borda: 4 no broto, 8 na grande. */
internal fun pizza() = menu(
    "Pizzas",
    listOf(Item("pizza", "cat", "Pizza", ondeFicaOPreco = OndeFicaOPreco.SABORES)),
    listOf(
        Etapa("tam", "pizza", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
        Etapa("sab", "pizza", TipoEtapa.SABORES, "sabores", Limite(1, 1), mapOf("tam.grande" to Limite(1, 2)), ordem = 1),
        Etapa("bor", "pizza", TipoEtapa.ESCOLHA, "borda", Limite(0, 1), ordem = 2),
    ),
    listOf(
        opcao("tam", "broto", ordem = 0), opcao("tam", "grande", ordem = 1),
        opcao("sab", "calabresa", porTamanho = mapOf("tam.broto" to 2_800L, "tam.grande" to 4_800L)),
        opcao("sab", "frangoc", porTamanho = mapOf("tam.broto" to 3_000L, "tam.grande" to 5_400L)),
        opcao("sab", "portuguesa", porTamanho = mapOf("tam.broto" to 3_200L, "tam.grande" to 5_600L)),
        opcao("sab", "dacasa", porTamanho = mapOf("tam.broto" to 3_900L, "tam.grande" to 7_000L), naoMistura = true),
        opcao("bor", "cheddar", porTamanho = mapOf("tam.broto" to 400L, "tam.grande" to 800L)),
    ),
    listOf(
        casa("broto", "Broto"), casa("grande", "Grande"), casa("calabresa", "Calabresa", CEBOLA), casa("frangoc", "Frango com catupiry"),
        casa("portuguesa", "Portuguesa", CEBOLA, Ingrediente("ovo", "Ovo")), casa("dacasa", "Da casa"), casa("cheddar", "Cheddar"),
    ),
)

/** Item com preço próprio, adicionais opcionais e um combo com chope. */
internal fun hamburguer() = menu(
    "Lanches",
    listOf(Item("xis", "cat", "X-salada", precoCents = 2_500, retiraveis = listOf(Ingrediente("tomate", "Tomate"), CEBOLA))),
    listOf(
        Etapa("adi", "xis", TipoEtapa.ESCOLHA, "adicionais", Limite(0, 5), ordem = 0),
        Etapa("beb", "xis", TipoEtapa.ESCOLHA, "bebida do combo", Limite(0, 1), ordem = 1),
        Etapa("ponto", "xis", TipoEtapa.ESCOLHA, "ponto da carne", Limite(1, 1), ordem = 2, ativa = false),
    ),
    listOf(
        opcao("adi", "bacon", 500), opcao("adi", "ovofrito", 300), opcao("adi", "bacon2", 900),
        opcao("beb", "chope", 1_200), opcao("beb", "suco", 700), opcao("ponto", "mal", 0),
    ),
    listOf(
        casa("bacon", "Bacon"), casa("ovofrito", "Ovo"), casa("bacon2", "Bacon em dobro"), casa("chope", "Chope", alcool = true),
        casa("suco", "Suco"), casa("mal", "Mal passado"),
    ),
)

internal fun esfirras() = menu(
    "Esfirras",
    listOf(Item("carne", "cat", "Carne", precoCents = 700), Item("queijo", "cat", "Queijo", precoCents = 750), Item("frango", "cat", "Frango", precoCents = 700)),
    emptyList(), emptyList(), emptyList(), varios = true,
)

// Mudanças pontuais sobre uma fixture, para cada teste mexer num lugar só.
internal fun CardapioDaCasa.item(id: String, muda: (Item) -> Item) = copy(itens = itens.map { if (it.id == id) muda(it) else it })
internal fun CardapioDaCasa.etapa(id: String, muda: (Etapa) -> Etapa) = copy(etapas = etapas.map { if (it.id == id) muda(it) else it })
internal fun CardapioDaCasa.opcao(id: String, muda: (OpcaoDaEtapa) -> OpcaoDaEtapa) = copy(opcoes = opcoes.map { if (it.id == id) muda(it) else it })
internal fun CardapioDaCasa.daCasa(id: String, muda: (OpcaoDaCasa) -> OpcaoDaCasa) = copy(lista = lista.map { if (it.id == id) muda(it) else it })
internal fun CardapioDaCasa.acabou(vararg ids: String) = ids.fold(this) { c, id -> c.daCasa(id) { it.copy(acabou = Acabou(null)) } }

internal fun CardapioDaCasa.vende(itemId: String): ItemAVenda = when (val s = situacao(this, itemId, SEXTA)) {
    is Situacao.AVenda -> s.item
    is Situacao.Sumiu -> error("$itemId sumiu: ${s.motivo} em ${s.onde}")
}
