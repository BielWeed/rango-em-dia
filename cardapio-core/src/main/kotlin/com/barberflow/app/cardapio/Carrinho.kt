package com.barberflow.app.cardapio

const val MAX_LINHAS: Int = 30

/** Como a escolha aparece na linha do pedido. Sai do cardápio uma vez e fica congelado com os nomes. */
enum class Jeito { TAMANHO, METADES, LISTA, A_MAIS, COM_NOME }

data class OpcaoEscolhida(val id: String, val nome: String)

data class DetalheDaEtapa(val etapaId: String, val etapa: String, val jeito: Jeito, val opcoes: List<OpcaoEscolhida>)

/**
 * O que o cliente viu ao escolher. Mudar o cardápio depois não muda o pedido gravado; antes de confirmar, a linha é refeita e ele vê a diferença.
 * [detalhes]: só as etapas com alguma escolha, na ordem da casa. [retiraveis]: o que dá para tirar desta linha.
 * [categoria]: só quando a casa tem o mesmo nome noutra categoria ("Carne" em Pastéis e em Esfirras). Fica fora do [nome], de onde se leem o
 * tamanho e quantas peças vêm, e só entra ao escrever, em [nomeEscrito].
 */
data class Retrato(
    val nome: String,
    val detalhes: List<DetalheDaEtapa>,
    val retiraveis: List<Retiravel>,
    val alcool: Boolean,
    val temEtapas: Boolean,
    val categoria: String? = null,
) {
    /** "Carne G (Pastéis)": o nome para quem lê longe do título da categoria. */
    val nomeEscrito: String get() = if (categoria == null) nome else "$nome ($categoria)"
}

data class LinhaDoCarrinho(
    val itemId: String,
    val cardapioId: String,
    val escolhas: Escolhas,
    val quantidade: Int,
    val unidadeCents: Long,
    val retrato: Retrato,
) {
    init {
        require(quantidade in 1..QUANTIDADE_MAXIMA) { "quantidade fora da faixa: $quantidade" }
        require(Cents.isValid(unidadeCents)) { "preço fora da faixa: $unidadeCents" }
    }

    val totalCents: Long get() = Cents.times(unidadeCents, quantidade)
    val sem: List<Retiravel> get() = retrato.retiraveis.filter { it.chave in escolhas.semIngredientes }
}

/** `null` = a conta recusou a escolha ou a quantidade. [categoria]: ver [Retrato]. */
fun montarLinha(item: ItemAVenda, cardapioId: String, escolhas: Escolhas, quantidade: Int = 1, categoria: String? = null): LinhaDoCarrinho? {
    val preco = (calcular(item, escolhas) as? ResultadoDaConta.Ok)?.preco ?: return null
    if (linha(preco, quantidade) == null) return null
    val tamanhoId = item.tamanho?.let { escolhas.porEtapa[it.etapa.id]?.firstOrNull() }
    val detalhes = item.etapas.mapNotNull { etapa ->
        val pedidas = escolhas.porEtapa[etapa.etapa.id].orEmpty().toSet()
        val escolhidas = etapa.opcoes.filter { it.id in pedidas }
        val opcoes = escolhidas.map { OpcaoEscolhida(it.id, it.nome) }
        if (opcoes.isEmpty()) null else DetalheDaEtapa(etapa.etapa.id, etapa.etapa.nome, jeito(item, etapa, escolhidas, tamanhoId), opcoes)
    }
    val tamanho = detalhes.firstOrNull { it.jeito == Jeito.TAMANHO }?.opcoes?.first()
    return LinhaDoCarrinho(
        itemId = item.item.id,
        cardapioId = cardapioId,
        escolhas = escolhas,
        quantidade = quantidade,
        unidadeCents = preco.unidadeCents,
        retrato = Retrato(
            nome = comTamanho(item.item.nome, tamanho?.nome),
            detalhes = detalhes,
            retiraveis = retiraveis(item, escolhas),
            alcool = temAlcool(item, escolhas),
            temEtapas = item.etapasPara(tamanho?.id).isNotEmpty(),
            categoria = categoria,
        ),
    )
}

private fun jeito(item: ItemAVenda, etapa: EtapaAVenda, escolhidas: List<OpcaoAVenda>, tamanhoId: String?): Jeito = when (etapa.etapa.tipo) {
    TipoEtapa.TAMANHO -> Jeito.TAMANHO
    TipoEtapa.SABORES -> if (item.item.ondeFicaOPreco == OndeFicaOPreco.SABORES) Jeito.METADES else Jeito.LISTA
    TipoEtapa.ESCOLHA -> when {
        !etapa.paga -> Jeito.LISTA
        etapa.etapa.limite.max == 1 -> Jeito.COM_NOME
        // Arroz e feijão que já vêm não viram porção extra só porque o ovo é pago.
        escolhidas.any { (it.opcao.acrescimoEm(tamanhoId) ?: 0L) == 0L } -> Jeito.LISTA
        else -> Jeito.A_MAIS
    }
}

/** Alguma opção desta etapa cobra a mais. */
internal val EtapaAVenda.paga: Boolean
    get() = etapa.tipo == TipoEtapa.ESCOLHA && opcoes.any { o -> (o.opcao.precoCents ?: 0L) > 0L || o.opcao.precoPorTamanho.values.any { it > 0L } }

/** `null` = passou do maior valor que o aplicativo aceita num pedido. */
fun subtotal(carrinho: List<LinhaDoCarrinho>): Long? = Cents.sum(carrinho.map { it.totalCents }).takeIf(Cents::isValid)

data class Juntado(val carrinho: List<LinhaDoCarrinho>, val indice: Int)

/**
 * Põe a linha no pedido. Dois refrigerantes iguais viram uma linha com 2; o que tem etapas ou ingrediente tirado fica sempre em linha
 * própria, para cada marmita ter as suas trocas. `null` = o pedido chegou ao limite, de linhas ou de valor.
 */
fun juntar(carrinho: List<LinhaDoCarrinho>, nova: LinhaDoCarrinho): Juntado? {
    fun simples(l: LinhaDoCarrinho) = !l.retrato.temEtapas && l.sem.isEmpty()
    val igual = if (!simples(nova)) -1 else carrinho.indexOfFirst {
        simples(it) && it.itemId == nova.itemId && it.unidadeCents == nova.unidadeCents && it.quantidade + nova.quantidade <= QUANTIDADE_MAXIMA
    }
    val junto = if (igual >= 0) {
        Juntado(carrinho.mapIndexed { i, l -> if (i == igual) l.copy(quantidade = l.quantidade + nova.quantidade) else l }, igual)
    } else {
        Juntado(carrinho + nova, carrinho.size)
    }
    return junto.takeIf { it.carrinho.size <= MAX_LINHAS && subtotal(it.carrinho) != null }
}
