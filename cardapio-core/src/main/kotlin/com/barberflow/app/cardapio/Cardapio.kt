package com.barberflow.app.cardapio

/** PRINCIPAL tem horário e abre a casa. ACOMPANHANTE (Bebidas, Sobremesas) vale enquanto algum principal valer. */
enum class TipoCardapio { PRINCIPAL, ACOMPANHANTE }

data class Cardapio(
    val id: String,
    val nome: String,
    val tipo: TipoCardapio = TipoCardapio.PRINCIPAL,
    val ordem: Int = 0,
    val ativo: Boolean = true,
    val fechado: Acabou? = null,
)

/** [variosDeUmaVez]: o cliente escolhe vários itens e depois quantos de cada (§4.4). Só para itens sem etapas. */
data class Categoria(
    val id: String,
    val cardapioId: String,
    val nome: String,
    val variosDeUmaVez: Boolean = false,
    val ordem: Int = 0,
    val ativa: Boolean = true,
)

/** Ingrediente que o cliente pode mandar tirar. Tirar não muda o preço. */
data class Ingrediente(val id: String, val nome: String)

/** Uma linha da lista da casa: "Feijão" existe uma vez só e aparece em todas as marmitas; "acabou" vale em todas. */
data class OpcaoDaCasa(
    val id: String,
    val nome: String,
    val dias: Dias = Dias.TODOS,
    val acabou: Acabou? = null,
    val alcool: Boolean = false,
    val retiraveis: List<Ingrediente> = emptyList(),
)

/** De onde sai o preço principal do item: de um lugar só, para nunca cobrar duas vezes (§4.2). */
enum class OndeFicaOPreco { ITEM, TAMANHO, SABORES }

enum class Contem { GLUTEN, LEITE, OVO, AMENDOIM, CASTANHAS, SOJA, PEIXE, CRUSTACEOS }

/** [saborMaisCaro]: com dois ou mais sabores, cobra o mais caro em vez da média. Só vale com o preço em [OndeFicaOPreco.SABORES]. */
data class Item(
    val id: String,
    val categoriaId: String,
    val nome: String,
    val descricao: String = "",
    val ondeFicaOPreco: OndeFicaOPreco = OndeFicaOPreco.ITEM,
    val precoCents: Long? = null,
    val contem: Set<Contem> = emptySet(),
    val dias: Dias = Dias.TODOS,
    val acabou: Acabou? = null,
    val alcool: Boolean = false,
    val retiraveis: List<Ingrediente> = emptyList(),
    val ordem: Int = 0,
    val ativo: Boolean = true,
    val saborMaisCaro: Boolean = false,
)

/** SABORES são partes do mesmo item (preço pela média ou pelo mais caro, quando mora neles). ESCOLHA é todo o resto: mistura, borda, adicionais. */
enum class TipoEtapa { TAMANHO, SABORES, ESCOLHA }

/**
 * [nome] é o que se escolhe ("acompanhamentos"): a pergunta sai dele e do limite, para nunca dizerem coisas diferentes.
 * [vemTudo] só vale com [ativa] = false e [TipoEtapa.ESCOLHA]: não pergunta ao cliente, entra em "Vem com" e pode tirar.
 */
data class Etapa(
    val id: String,
    val itemId: String,
    val tipo: TipoEtapa,
    val nome: String,
    val limite: Limite,
    val limitePorTamanho: Map<String, Limite> = emptyMap(),
    val ordem: Int = 0,
    val ativa: Boolean = true,
    val vemTudo: Boolean = false,
)

/** Só vale com `ativa = false` e tipo ESCOLHA: se a etapa foi religada por fora, volta a ser pergunta normal. */
internal val Etapa.ehVemTudo: Boolean get() = vemTudo && !ativa && tipo == TipoEtapa.ESCOLHA

/**
 * Uma resposta possível de uma etapa. Nos mapas por tamanho, a chave é o id da [OpcaoDaEtapa] da etapa TAMANHO do mesmo item.
 * Preço `null` = ainda não preenchido: no preço principal esconde o item; no acréscimo esconde só a opção.
 */
data class OpcaoDaEtapa(
    val id: String,
    val etapaId: String,
    val opcaoDaCasaId: String,
    val precoCents: Long? = null,
    val precoPorTamanho: Map<String, Long> = emptyMap(),
    val naoMistura: Boolean = false,
    val grupo: String? = null,
    val ordem: Int = 0,
    val ativa: Boolean = true,
)

/** Retrato do cardápio inteiro, ligado e desligado. */
data class CardapioDaCasa(
    val cardapios: List<Cardapio> = emptyList(),
    val categorias: List<Categoria> = emptyList(),
    val itens: List<Item> = emptyList(),
    val etapas: List<Etapa> = emptyList(),
    val opcoes: List<OpcaoDaEtapa> = emptyList(),
    val lista: List<OpcaoDaCasa> = emptyList(),
)
