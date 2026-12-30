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
    val montado = Montador(novoId).also { it.produto(tipo, "") }.pronto().let { m ->
        if (tipo != TipoDeProduto.MARMITA) m
        else m.etapas.firstOrNull { it.nome == "acompanhamentos" }?.let { m.comVemTudo(it.id, true) } ?: m
    }
    val temPerguntas = montado.etapas.isNotEmpty()
    val existente = c.categorias.filter { it.cardapioId == cardapioId }.filter { !it.variosDeUmaVez || !temPerguntas }.filter { !c.cheia(it) }
        .sortedWith(compareByDescending<Categoria> { it.ativa }.thenBy { it.ordem }.thenBy { it.id }).firstOrNull()
    // Lista em que se escolhe vários de uma vez não aceita produto com perguntas: ele ganha uma categoria dele.
    // "Lanches" dentro de Bebidas confunde o cliente: ali, o suco com gelo entra em "Mais opções".
    val nome = if (tipo == TipoDeProduto.COM_MUDANCAS && c.categorias.any { it.cardapioId == cardapioId }) "Mais opções" else tipo.categoria
    val categoria = existente ?: Categoria(novoId(), cardapioId, nome, ordem = (c.categorias.maxOfOrNull { it.ordem } ?: -1) + 1)
    val item = montado.itens.single()
    val ordem = (c.itens.filter { it.categoriaId == categoria.id }.maxOfOrNull { it.ordem } ?: -1) + 1
    val junto = c.juntar(montado.copy(itens = listOf(item.copy(categoriaId = categoria.id, ordem = ordem))), cardapioId)
    return (if (existente == null) junto.copy(categorias = junto.categorias + categoria) else junto) to item.id
}

/** Opção usada como tamanho em algum produto. Ela é só dele: acabar a marmita G não acaba o macarrão G. */
fun CardapioDaCasa.tamanhos(): Set<String> = opcoesDe(TipoEtapa.TAMANHO)

fun CardapioDaCasa.opcoesDe(tipo: TipoEtapa): Set<String> {
    val doTipo = etapas.filter { it.tipo == tipo }.map { it.id }.toSet()
    return opcoes.filter { it.etapaId in doTipo }.map { it.opcaoDaCasaId }.toSet()
}

/** Opções usadas como sabor em algum produto deste cardápio. */
fun CardapioDaCasa.saboresDoCardapio(cardapioId: String?): Set<String> {
    val categoriasDele = categorias.filter { it.cardapioId == cardapioId }.map { it.id }.toSet()
    val itensDele = itens.filter { it.categoriaId in categoriasDele }.map { it.id }.toSet()
    val etapasDele = etapas.filter { it.tipo == TipoEtapa.SABORES && it.itemId in itensDele }.map { it.id }.toSet()
    return opcoes.filter { it.etapaId in etapasDele }.map { it.opcaoDaCasaId }.toSet()
}

/**
 * As opções da casa que esta pergunta pode usar pelo nome, com a mesma regra de [juntar]: tamanho é de um produto só, e sabor só se junta
 * com sabor do mesmo cardápio. Sem isso, acabar a banana do açaí acabava o sorvete de banana. Opção apagada de todos os produtos não
 * volta: o "Morango" novo nasceria com o "acabou", os dias e o +18 do que a casa apagou.
 */
fun CardapioDaCasa.reaproveitaveisEm(etapaId: String): List<OpcaoDaCasa> {
    val etapa = etapas.firstOrNull { it.id == etapaId } ?: return emptyList()
    return when (etapa.tipo) {
        TipoEtapa.TAMANHO -> emptyList()
        TipoEtapa.ESCOLHA -> (opcoesDe(TipoEtapa.ESCOLHA) - opcoesDe(TipoEtapa.SABORES) - tamanhos()).let { usadas -> lista.filter { it.id in usadas } }
        TipoEtapa.SABORES -> {
            val categoriaId = itens.firstOrNull { it.id == etapa.itemId }?.categoriaId
            val daqui = saboresDoCardapio(categorias.firstOrNull { it.id == categoriaId }?.cardapioId) - opcoesDe(TipoEtapa.ESCOLHA)
            lista.filter { it.id in daqui }
        }
    }
}

/** Categoria de "vários de uma vez" que já tem o máximo de itens ligados: mais um travaria o Salvar. */
private fun CardapioDaCasa.cheia(categoria: Categoria): Boolean = categoria.variosDeUmaVez && itens.count { it.categoriaId == categoria.id && it.ativo } >= MAX_VARIOS

/** Cabe mais um item ligado nesta categoria? */
fun CardapioDaCasa.cabeMaisUm(categoriaId: String): Boolean = categorias.firstOrNull { it.id == categoriaId }?.let { !cheia(it) } ?: true

/** A lista de "vários de uma vez" não faz perguntas: só serve para categoria em que nenhum item pergunta, e até [MAX_VARIOS] itens ligados. */
fun CardapioDaCasa.podeVariosDeUmaVez(categoriaId: String): Boolean {
    val dela = itens.filter { it.categoriaId == categoriaId }
    val ids = dela.map { it.id }.toSet()
    return dela.count { it.ativo } <= MAX_VARIOS && etapas.none { it.ativa && it.itemId in ids }
}

fun CardapioDaCasa.comVariosDeUmaVez(categoriaId: String, liga: Boolean): CardapioDaCasa =
    if (liga && !podeVariosDeUmaVez(categoriaId)) this else copy(categorias = categorias.map { if (it.id == categoriaId) it.copy(variosDeUmaVez = liga) else it })

/** Troca o grupo do sabor ("Doces", "Especiais"). Em branco tira do grupo; o nome de um grupo que a pergunta já tem não vira outro. */
fun CardapioDaCasa.comGrupoDaOpcao(opcaoId: String, grupo: String): CardapioDaCasa {
    val alvo = opcoes.firstOrNull { it.id == opcaoId } ?: return this
    val limpo = grupo.trim()
    val nome = opcoes.filter { it.etapaId == alvo.etapaId }.mapNotNull { it.grupo }.firstOrNull { it.trim().equals(limpo, ignoreCase = true) } ?: limpo.ifEmpty { null }
    return copy(opcoes = opcoes.map { if (it.id == opcaoId) it.copy(grupo = nome) else it })
}

/** Bebidas junto com o cardápio aberto, ou com o horário dela. A casa nunca fica sem um cardápio com horário. */
fun CardapioDaCasa.comTipo(cardapioId: String, tipo: TipoCardapio, turnos: List<Turno>): CardapioDaCasa =
    if (tipo == TipoCardapio.ACOMPANHANTE && !podeAcompanhar(cardapioId, turnos)) this
    else copy(cardapios = cardapios.map { if (it.id == cardapioId) it.copy(tipo = tipo) else it })

/** Só acompanha quem tem outro cardápio com horário já marcado: juntar apaga o horário próprio, e sem nenhum a casa não abriria mais. */
fun CardapioDaCasa.podeAcompanhar(cardapioId: String, turnos: List<Turno>): Boolean =
    cardapios.any { outro -> outro.id != cardapioId && outro.ativo && outro.tipo == TipoCardapio.PRINCIPAL && turnos.any { it.cardapioId == outro.id } }

/** As categorias do mesmo cardápio em que o item cabe. Lista de "vários de uma vez" não aceita item com perguntas. */
fun categoriasPara(c: CardapioDaCasa, itemId: String): List<Categoria> {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return emptyList()
    val atual = c.categorias.firstOrNull { it.id == item.categoriaId } ?: return emptyList()
    // A mesma regra de [podeVariosDeUmaVez]: pergunta desligada não é feita a ninguém.
    val temPerguntas = c.etapas.any { it.ativa && it.itemId == itemId }
    return c.categorias.filter { it.cardapioId == atual.cardapioId }.filter { it.id == atual.id || (it.ativa && (!it.variosDeUmaVez || !temPerguntas) && !c.cheia(it)) }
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

/** Alterna a etapa entre "vem tudo" (não pergunta, vai na descrição e pode tirar) e pergunta normal. Só vale em [TipoEtapa.ESCOLHA]. */
fun CardapioDaCasa.comVemTudo(etapaId: String, liga: Boolean): CardapioDaCasa {
    val alvo = etapas.firstOrNull { it.id == etapaId } ?: return this
    if (alvo.tipo != TipoEtapa.ESCOLHA) return this
    return copy(etapas = etapas.map { if (it.id == etapaId) it.copy(ativa = !liga, vemTudo = liga) else it })
}
