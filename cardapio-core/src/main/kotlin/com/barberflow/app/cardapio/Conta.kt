package com.barberflow.app.cardapio

/** O que o cliente escolheu num item: id da etapa → ids das opções, e as chaves de [Retiravel] que ele mandou tirar. */
data class Escolhas(val porEtapa: Map<String, List<String>> = emptyMap(), val semIngredientes: Set<String> = emptySet())

/** [de]: a opção de onde vem o ingrediente ("Calabresa"); `null` = do próprio item. */
data class Retiravel(val chave: String, val nome: String, val de: String?)

data class PrecoDoItem(val principalCents: Long, val acrescimosCents: Long) {
    val unidadeCents: Long get() = Cents.plus(principalCents, acrescimosCents)
}

enum class ErroDeEscolha { ETAPA_DESCONHECIDA, OPCAO_FORA, REPETIDA, FALTOU, PASSOU, NAO_MISTURA, INGREDIENTE_FORA, VALOR_ALTO }

sealed interface ResultadoDaConta {
    data class Ok(val preco: PrecoDoItem) : ResultadoDaConta
    data class Erro(val erro: ErroDeEscolha, val etapaId: String?) : ResultadoDaConta
}

/**
 * A ÚNICA conta de preço do aplicativo (§4.2): preço principal, de um lugar só, mais a soma dos acréscimos.
 * Dois ou mais sabores: o mais caro, se a casa escolheu ([Item.saborMaisCaro]); senão a média, com o centavo quebrado arredondado
 * para baixo, a favor do cliente.
 * Confere tudo de novo: nunca devolve preço para uma escolha que o cliente não poderia ter feito.
 */
fun calcular(item: ItemAVenda, escolhas: Escolhas): ResultadoDaConta {
    fun erro(erro: ErroDeEscolha, etapaId: String? = null) = ResultadoDaConta.Erro(erro, etapaId)
    val conhecidas = item.etapas.map { it.etapa.id }.toSet()
    escolhas.porEtapa.keys.firstOrNull { it !in conhecidas }?.let { return erro(ErroDeEscolha.ETAPA_DESCONHECIDA, it) }

    val tamanhoId = item.tamanho?.let { escolhas.porEtapa[it.etapa.id]?.singleOrNull() }
    val ondeFica = item.item.ondeFicaOPreco
    var principal: Long? = if (ondeFica == OndeFicaOPreco.ITEM) item.item.precoCents else null
    var acrescimos = 0L
    for (etapa in item.etapas) {
        val id = etapa.etapa.id
        val tipo = etapa.etapa.tipo
        val pedidas = escolhas.porEtapa[id].orEmpty()
        if (pedidas.distinct().size != pedidas.size) return erro(ErroDeEscolha.REPETIDA, id)
        val possiveis = etapa.opcoesPara(tamanhoId).associateBy { it.id }
        val escolhidas = pedidas.map { possiveis[it] ?: return erro(ErroDeEscolha.OPCAO_FORA, id) }
        val limite = etapa.limitePara(tamanhoId)
        if (escolhidas.size < limite.min) return erro(ErroDeEscolha.FALTOU, id)
        val misturou = tipo == TipoEtapa.SABORES && escolhidas.size > 1
        if (misturou && escolhidas.any { it.opcao.naoMistura }) return erro(ErroDeEscolha.NAO_MISTURA, id)
        if (escolhidas.size > limite.max) return erro(ErroDeEscolha.PASSOU, id)
        if (escolhidas.isEmpty()) continue

        val precos = escolhidas.map {
            when (tipo) {
                TipoEtapa.TAMANHO -> it.opcao.precoCents
                TipoEtapa.SABORES -> it.opcao.principalEm(tamanhoId)
                TipoEtapa.ESCOLHA -> it.opcao.acrescimoEm(tamanhoId)
            }
        }
        if (!precos.filterNotNull().all(Cents::isValid)) return erro(ErroDeEscolha.VALOR_ALTO, id)
        when {
            tipo == TipoEtapa.ESCOLHA -> acrescimos = Cents.plus(acrescimos, Cents.sum(precos.filterNotNull()))
            tipo == TipoEtapa.TAMANHO && ondeFica == OndeFicaOPreco.TAMANHO -> principal = precos.single()
            tipo == TipoEtapa.SABORES && ondeFica == OndeFicaOPreco.SABORES ->
                principal = if (precos.any { it == null }) null else precoDosSabores(precos.filterNotNull(), item.item.saborMaisCaro)
        }
    }

    val permitidos = retiraveis(item, escolhas).map { it.chave }.toSet()
    if (!permitidos.containsAll(escolhas.semIngredientes)) return erro(ErroDeEscolha.INGREDIENTE_FORA)
    // Sem preço principal não existe venda. Um [ItemAVenda] vindo de `situacao` nunca chega aqui sem ele.
    val base = principal ?: return erro(ErroDeEscolha.FALTOU)
    val preco = PrecoDoItem(base, acrescimos)
    return if (Cents.isValid(base) && Cents.isValid(preco.unidadeCents)) ResultadoDaConta.Ok(preco) else erro(ErroDeEscolha.VALOR_ALTO)
}

/** O preço principal de quem escolheu estes sabores. [precos] nunca vem vazio. */
internal fun precoDosSabores(precos: List<Long>, maisCaro: Boolean): Long = if (maisCaro) precos.max() else Cents.sum(precos) / precos.size

/** Só o que está no que o cliente escolheu. A cebola da metade calabresa e a da outra metade são duas linhas diferentes. */
fun retiraveis(item: ItemAVenda, escolhas: Escolhas): List<Retiravel> =
    item.item.retiraveis.map { Retiravel("item/${it.id}", it.nome, null) } +
        escolhidas(item, escolhas).flatMap { opcao -> opcao.casa.retiraveis.map { Retiravel("${opcao.id}/${it.id}", it.nome, opcao.nome) } }

/** O item, ou qualquer coisa escolhida nele (o chope do combo), tem álcool. */
fun temAlcool(item: ItemAVenda, escolhas: Escolhas): Boolean = item.item.alcool || escolhidas(item, escolhas).any { it.casa.alcool }

/** Preço da linha do carrinho; `null` = quantidade fora de 1 a 99 ou total acima do teto. */
fun linha(preco: PrecoDoItem, quantidade: Int): Long? =
    if (quantidade !in 1..QUANTIDADE_MAXIMA) null else Cents.times(preco.unidadeCents, quantidade).takeIf(Cents::isValid)

private fun escolhidas(item: ItemAVenda, escolhas: Escolhas): List<OpcaoAVenda> = item.etapas.flatMap { etapa ->
    escolhas.porEtapa[etapa.etapa.id].orEmpty().mapNotNull { id -> etapa.opcoes.firstOrNull { it.id == id } }
}
