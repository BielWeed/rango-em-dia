package com.barberflow.app.cardapio

enum class GrupoDeTipo(val rotulo: String) { PRONTO("JÁ VEM PRONTO"), MONTE("MONTE O SEU"), ESPECIAL("OUTROS JEITOS DE VENDER") }

/**
 * "O que vai cadastrar?": cada tipo já nasce com as perguntas dele (pedido do dono, 22/12/2026). O tipo não fica gravado: o robô decide
 * como conversar pelo que o produto tem, e a casa pode mudar qualquer pergunta depois. [categoria]: usada só quando o cardápio não tem
 * nenhuma em que o produto caiba.
 */
enum class TipoDeProduto(val grupo: GrupoDeTipo, val nome: String, val explica: String, internal val categoria: String) {
    SIMPLES(GrupoDeTipo.PRONTO, "Só nome e preço", "Porção, pudim, prato do dia", "Itens"),
    COM_MUDANCAS(GrupoDeTipo.PRONTO, "Com adicional e retirada", "Hambúrguer, cachorro-quente, tapioca", "Lanches"),
    MARMITA(GrupoDeTipo.MONTE, "Marmita", "Tamanho, mistura e acompanhamentos", "Marmitas"),
    MACARRAO(GrupoDeTipo.MONTE, "Macarrão", "Tamanho, massa, molho e adicionais", "Macarrão"),
    ACAI(GrupoDeTipo.MONTE, "Açaí", "Tamanho, acompanhamentos e adicionais", "Açaí"),
    MONTE(GrupoDeTipo.MONTE, "Outro produto", "Salada, sorvete, o que o cliente montar", "Monte o seu"),
    PIZZA(GrupoDeTipo.ESPECIAL, "Pizza", "Tamanhos, metade de cada sabor e borda", "Pizzas"),
    COMBO(GrupoDeTipo.ESPECIAL, "Combo", "Lanche, acompanhamento e bebida num preço só", "Combos"),
    POR_TAMANHO(GrupoDeTipo.ESPECIAL, "Por tamanho ou peso", "Um preço para 300 g, outro para 500 g", "Por tamanho"),
    CAIXA(GrupoDeTipo.ESPECIAL, "Caixa ou cento", "Salgados e doces, com os sabores à escolha", "Caixas"),
}

/** O cardápio com o produto novo e o id dele. `""` = o cardápio não existe mais. Nada é gravado: é o rascunho que a tela abre. */
fun novoProduto(c: CardapioDaCasa, cardapioId: String, tipo: TipoDeProduto, novoId: () -> String): Pair<CardapioDaCasa, String> {
    if (c.cardapios.none { it.id == cardapioId }) return c to ""
    val montado = Montador(novoId).also { it.produto(tipo, "") }.pronto()
    val temPerguntas = montado.etapas.isNotEmpty()
    val existente = c.categorias.filter { it.cardapioId == cardapioId }.filter { !it.variosDeUmaVez || !temPerguntas }
        .sortedWith(compareByDescending<Categoria> { it.ativa }.thenBy { it.ordem }.thenBy { it.id }).firstOrNull()
    // Lista em que se escolhe vários de uma vez não aceita produto com perguntas: ele ganha uma categoria dele.
    // "Lanches" dentro de Bebidas confunde o cliente: ali, o suco com gelo entra em "Mais opções".
    val nome = if (tipo == TipoDeProduto.COM_MUDANCAS && c.categorias.any { it.cardapioId == cardapioId }) "Mais opções" else tipo.categoria
    val categoria = existente ?: Categoria(novoId(), cardapioId, nome, ordem = (c.categorias.maxOfOrNull { it.ordem } ?: -1) + 1)
    val item = montado.itens.single()
    val ordem = (c.itens.filter { it.categoriaId == categoria.id }.maxOfOrNull { it.ordem } ?: -1) + 1
    val junto = c.juntar(montado.copy(itens = listOf(item.copy(categoriaId = categoria.id, ordem = ordem))))
    return (if (existente == null) junto.copy(categorias = junto.categorias + categoria) else junto) to item.id
}

/** Opção usada como tamanho em algum produto. Ela é só dele: acabar a marmita G não acaba o macarrão G. */
fun CardapioDaCasa.tamanhos(): Set<String> = opcoesDe(TipoEtapa.TAMANHO)

fun CardapioDaCasa.opcoesDe(tipo: TipoEtapa): Set<String> {
    val doTipo = etapas.filter { it.tipo == tipo }.map { it.id }.toSet()
    return opcoes.filter { it.etapaId in doTipo }.map { it.opcaoDaCasaId }.toSet()
}

/** As categorias do mesmo cardápio em que o item cabe. Lista de "vários de uma vez" não aceita item com perguntas. */
fun categoriasPara(c: CardapioDaCasa, itemId: String): List<Categoria> {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return emptyList()
    val atual = c.categorias.firstOrNull { it.id == item.categoriaId } ?: return emptyList()
    val temPerguntas = c.etapas.any { it.itemId == itemId }
    return c.categorias.filter { it.cardapioId == atual.cardapioId }.filter { it.id == atual.id || (it.ativa && (!it.variosDeUmaVez || !temPerguntas)) }
        .sortedWith(compareBy<Categoria> { it.ordem }.thenBy { it.id })
}

/** Passa o item para o fim de outra categoria. Categoria em que ele não cabe não muda nada. */
fun CardapioDaCasa.comCategoria(itemId: String, categoriaId: String): CardapioDaCasa {
    val item = itens.firstOrNull { it.id == itemId } ?: return this
    if (item.categoriaId == categoriaId || categoriasPara(this, itemId).none { it.id == categoriaId }) return this
    val ordem = (itens.filter { it.categoriaId == categoriaId }.maxOfOrNull { it.ordem } ?: -1) + 1
    return copy(itens = itens.map { if (it.id == itemId) it.copy(categoriaId = categoriaId, ordem = ordem) else it })
}

/** Cria a categoria no mesmo cardápio e já passa o item. Se uma com este nome aceita o item, é ela que vale. */
fun CardapioDaCasa.comNovaCategoria(itemId: String, nome: String, novoId: () -> String): CardapioDaCasa {
    val limpo = nome.trim()
    val item = itens.firstOrNull { it.id == itemId } ?: return this
    val atual = categorias.firstOrNull { it.id == item.categoriaId } ?: return this
    if (limpo.isEmpty()) return this
    categoriasPara(this, itemId).firstOrNull { it.nome.trim().equals(limpo, ignoreCase = true) }?.let { return comCategoria(itemId, it.id) }
    val nova = Categoria(novoId(), atual.cardapioId, limpo, ordem = (categorias.maxOfOrNull { it.ordem } ?: -1) + 1)
    return copy(categorias = categorias + nova).comCategoria(itemId, nova.id)
}

fun CardapioDaCasa.comNomeDaCategoria(categoriaId: String, nome: String): CardapioDaCasa =
    if (nome.isBlank()) this else copy(categorias = categorias.map { if (it.id == categoriaId) it.copy(nome = nome.trim()) else it })
