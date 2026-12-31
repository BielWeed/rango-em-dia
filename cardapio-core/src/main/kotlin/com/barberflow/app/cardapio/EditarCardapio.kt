package com.barberflow.app.cardapio

fun CardapioDaCasa.semCardapio(id: String): CardapioDaCasa {
    if (cardapios.none { it.id == id }) return this
    val cats = categorias.filter { it.cardapioId == id }.map { it.id }.toSet()
    return copy(cardapios = cardapios.filterNot { it.id == id }).semCategorias(cats)
}

fun CardapioDaCasa.semCategoria(id: String): CardapioDaCasa =
    if (categorias.none { it.id == id }) this else semCategorias(setOf(id))

fun CardapioDaCasa.semItem(id: String): CardapioDaCasa =
    if (itens.none { it.id == id }) this else semItens(setOf(id))

fun CardapioDaCasa.semEtapa(id: String): CardapioDaCasa =
    if (etapas.none { it.id == id }) this else semEtapas(setOf(id))

fun CardapioDaCasa.semOpcao(id: String): CardapioDaCasa =
    if (opcoes.none { it.id == id }) this else semOpcoes(setOf(id))

fun CardapioDaCasa.semOpcaoDaCasa(id: String): CardapioDaCasa {
    if (lista.none { it.id == id }) return this
    val removidas = opcoes.filter { it.opcaoDaCasaId == id }.map { it.id }.toSet()
    return copy(lista = lista.filterNot { it.id == id }).semOpcoes(removidas)
}

private fun CardapioDaCasa.semCategorias(ids: Set<String>): CardapioDaCasa {
    if (ids.isEmpty()) return this
    val itensFora = itens.filter { it.categoriaId in ids }.map { it.id }.toSet()
    return copy(categorias = categorias.filterNot { it.id in ids }).semItens(itensFora)
}

private fun CardapioDaCasa.semItens(ids: Set<String>): CardapioDaCasa {
    if (ids.isEmpty()) return this
    val etapasFora = etapas.filter { it.itemId in ids }.map { it.id }.toSet()
    return copy(itens = itens.filterNot { it.id in ids }).semEtapas(etapasFora)
}

private fun CardapioDaCasa.semEtapas(ids: Set<String>): CardapioDaCasa {
    if (ids.isEmpty()) return this
    val opcoesFora = opcoes.filter { it.etapaId in ids }.map { it.id }.toSet()
    // Limpa referências de tamanho antes de apagar a etapa, para saber quais opções eram de TAMANHO.
    return semOpcoes(opcoesFora).let { c -> c.copy(etapas = c.etapas.filterNot { it.id in ids }) }
}

private fun CardapioDaCasa.semOpcoes(ids: Set<String>): CardapioDaCasa {
    if (ids.isEmpty()) return this
    val etapaPorId = etapas.associateBy { it.id }
    val tamanhosPorItem = opcoes.asSequence()
        .filter { it.id in ids }
        .mapNotNull { op -> etapaPorId[op.etapaId]?.takeIf { it.tipo == TipoEtapa.TAMANHO }?.let { it.itemId to op.id } }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.toSet() }
    val restantes = opcoes.filterNot { it.id in ids }
    if (tamanhosPorItem.isEmpty()) return copy(opcoes = restantes)
    return copy(
        etapas = etapas.map { etapa ->
            val tirar = tamanhosPorItem[etapa.itemId]
            if (tirar == null || etapa.limitePorTamanho.isEmpty()) etapa
            else etapa.copy(limitePorTamanho = etapa.limitePorTamanho - tirar)
        },
        opcoes = restantes.map { op ->
            val tirar = etapaPorId[op.etapaId]?.let { tamanhosPorItem[it.itemId] }
            if (tirar == null || op.precoPorTamanho.isEmpty()) op
            else op.copy(precoPorTamanho = op.precoPorTamanho - tirar)
        },
    )
}

private fun CardapioDaCasa.tamanhosDoItemDa(etapaId: String): List<String> {
    val itemId = etapas.firstOrNull { it.id == etapaId }?.itemId ?: return emptyList()
    val doTamanho = etapas.filter { it.itemId == itemId && it.tipo == TipoEtapa.TAMANHO }.map { it.id }.toSet()
    return opcoes.filter { it.etapaId in doTamanho && it.ativa }.sortedBy { it.ordem }.map { it.id }
}

/** "Muda com o tamanho" desligado: se todos os tamanhos estavam iguais, vale o que a casa via, e não um limite antigo escondido. */
fun CardapioDaCasa.comLimiteUnico(etapaId: String): CardapioDaCasa {
    val tamanhos = tamanhosDoItemDa(etapaId)
    return copy(etapas = etapas.map { e ->
        if (e.id != etapaId) e
        else e.copy(limite = tamanhos.map { e.limitePorTamanho[it] ?: e.limite }.distinct().singleOrNull() ?: e.limite, limitePorTamanho = emptyMap())
    })
}

private fun OpcaoDaEtapa.acrescimosEm(tamanhos: List<String>): List<Long> = tamanhos.mapNotNull { acrescimoEm(it) }.distinct()

/** Voltar a um acréscimo só apagaria preços diferentes que a casa digitou? */
fun CardapioDaCasa.umAcrescimoSoApagaPrecos(etapaId: String): Boolean =
    tamanhosDoItemDa(etapaId).let { tamanhos -> opcoes.any { it.etapaId == etapaId && it.acrescimosEm(tamanhos).size > 1 } }

/** Liga ou desliga "Acréscimo muda com o tamanho" sem jogar fora o que já foi digitado: R$ 8,00 vira R$ 8,00 em cada tamanho, e volta. */
fun CardapioDaCasa.comAcrescimoPorTamanho(etapaId: String, ligar: Boolean): CardapioDaCasa {
    val tamanhos = tamanhosDoItemDa(etapaId)
    return copy(opcoes = opcoes.map { op ->
        when {
            op.etapaId != etapaId -> op
            ligar -> op.copy(precoCents = null, precoPorTamanho = tamanhos.mapNotNull { t -> op.acrescimoEm(t)?.let { t to it } }.toMap())
            else -> op.copy(precoCents = op.acrescimosEm(tamanhos).singleOrNull(), precoPorTamanho = emptyMap())
        }
    })
}

/** Troca o lugar do preço principal do item e limpa os outros dois lugares, sem tocar em etapas ESCOLHA. */
fun CardapioDaCasa.precoEm(itemId: String, onde: OndeFicaOPreco): CardapioDaCasa {
    if (itens.none { it.id == itemId }) return this
    val etapasDoItem = etapas.filter { it.itemId == itemId }.associateBy { it.id }
    val temTamanhoAtivo = etapasDoItem.values.any { it.ativa && it.tipo == TipoEtapa.TAMANHO }
    return copy(
        itens = itens.map { item ->
            if (item.id != itemId) item
            else item.copy(
                ondeFicaOPreco = onde,
                precoCents = if (onde == OndeFicaOPreco.ITEM) item.precoCents else null,
                saborMaisCaro = item.saborMaisCaro && onde == OndeFicaOPreco.SABORES,
            )
        },
        opcoes = opcoes.map { op ->
            when (etapasDoItem[op.etapaId]?.tipo) {
                TipoEtapa.TAMANHO -> when (onde) {
                    OndeFicaOPreco.TAMANHO -> op.copy(precoPorTamanho = emptyMap())
                    else -> op.copy(precoCents = null, precoPorTamanho = emptyMap())
                }
                TipoEtapa.SABORES -> when (onde) {
                    OndeFicaOPreco.SABORES -> if (temTamanhoAtivo) op.copy(precoCents = null) else op
                    else -> op.copy(precoCents = null, precoPorTamanho = emptyMap())
                }
                else -> op
            }
        },
    )
}

/** Com dois ou mais sabores, a casa cobra o mais caro ([maisCaro]) ou a média. Só muda produto com o preço nos sabores. */
fun CardapioDaCasa.comSaborMaisCaro(itemId: String, maisCaro: Boolean): CardapioDaCasa =
    copy(itens = itens.map { if (it.id == itemId && it.ondeFicaOPreco == OndeFicaOPreco.SABORES) it.copy(saborMaisCaro = maisCaro) else it })

/** Em categoria cheia de "vários de uma vez" não copia: a cópia desligada não apareceria em tela nenhuma. */
fun CardapioDaCasa.comCopiaDoItem(itemId: String, nome: String, novoId: () -> String): CardapioDaCasa {
    val original = itens.firstOrNull { it.id == itemId } ?: return this
    if (original.ativo && !cabeMaisUm(original.categoriaId)) return this
    val novoItemId = novoId()
    val proximaOrdem = itens.filter { it.categoriaId == original.categoriaId }.maxOf { it.ordem } + 1
    val etapasOriginais = etapas.filter { it.itemId == itemId }
    val mapaEtapas = etapasOriginais.associate { it.id to novoId() }
    val opcoesOriginais = opcoes.filter { it.etapaId in mapaEtapas }
    val mapaOpcoes = opcoesOriginais.associate { it.id to novoId() }
    val etapasTamanho = etapasOriginais.filter { it.tipo == TipoEtapa.TAMANHO }.map { it.id }.toSet()
    val mapaTamanhos = opcoesOriginais.filter { it.etapaId in etapasTamanho }.associate { it.id to mapaOpcoes.getValue(it.id) }
    // Tamanho é de um produto só: a cópia ganha os dela.
    val tamanhosDaCopia = opcoesOriginais.filter { it.etapaId in etapasTamanho }.map { it.opcaoDaCasaId }.distinct().associateWith { novoId() }
    return copy(
        itens = itens + original.copy(id = novoItemId, nome = nome, ordem = proximaOrdem),
        etapas = etapas + etapasOriginais.map { etapa ->
            etapa.copy(
                id = mapaEtapas.getValue(etapa.id),
                itemId = novoItemId,
                limitePorTamanho = etapa.limitePorTamanho.mapKeys { (k, _) -> mapaTamanhos[k] ?: k },
            )
        },
        opcoes = opcoes + opcoesOriginais.map { op ->
            op.copy(
                id = mapaOpcoes.getValue(op.id),
                etapaId = mapaEtapas.getValue(op.etapaId),
                opcaoDaCasaId = if (op.etapaId in etapasTamanho) tamanhosDaCopia.getValue(op.opcaoDaCasaId) else op.opcaoDaCasaId,
                precoPorTamanho = op.precoPorTamanho.mapKeys { (k, _) -> mapaTamanhos[k] ?: k },
            )
        },
        lista = lista + lista.mapNotNull { o -> tamanhosDaCopia[o.id]?.let { o.copy(id = it) } },
    )
}

/**
 * Soma um cardápio novo. Opção de mesmo nome é a mesma, com duas exceções: tamanho, que é de um produto só, e sabor. Sabor só se junta
 * com sabor do mesmo cardápio: acabar o morango do açaí não acaba o sorvete de morango, e a pizza de calabresa não perde a cebola que
 * o cliente pode tirar porque já existia calabresa no pastel. Se uma das duas tem álcool, a que fica tem, para a idade nunca deixar de ser perguntada.
 */
fun CardapioDaCasa.juntar(novo: CardapioDaCasa, cardapioId: String? = null): CardapioDaCasa {
    if (novo == CardapioDaCasa()) return this
    val existentes = mutableMapOf<String, String>()
    val tamanhosDaqui = tamanhos(); val tamanhosNovos = novo.tamanhos()
    val saboresDaqui = opcoesDe(TipoEtapa.SABORES) - opcoesDe(TipoEtapa.ESCOLHA); val saboresNovos = novo.opcoesDe(TipoEtapa.SABORES)
    // Produto novo dentro de [cardapioId]: a calabresa de outro cardápio não é a dele.
    val deOutro = if (cardapioId == null) emptySet() else saboresDaqui - saboresDoCardapio(cardapioId)
    val soEscolhas = mutableMapOf<String, String>()
    // Só o que algum produto ainda usa: a opção apagada não volta com o "acabou" e os dias antigos.
    val usadas = opcoes.map { it.opcaoDaCasaId }.toSet()
    for (o in lista) if (o.id in usadas && o.id !in tamanhosDaqui && o.id !in deOutro) (if (o.id in saboresDaqui) existentes else soEscolhas).getOrPut(chaveNome(o.nome)) { o.id }
    val mapaCasa = mutableMapOf<String, String>()
    val listaNova = mutableListOf<OpcaoDaCasa>()
    for (o in novo.lista) {
        val id = when (o.id) {
            in tamanhosNovos -> null
            in saboresNovos -> if (novo.cardapios.isEmpty()) existentes[chaveNome(o.nome)] else null
            else -> soEscolhas[chaveNome(o.nome)]
        }
        if (id != null) mapaCasa[o.id] = id else listaNova += o
    }
    val deslocCardapio = (cardapios.maxOfOrNull { it.ordem } ?: -1) + 1 - (novo.cardapios.minOfOrNull { it.ordem } ?: 0)
    val deslocCategoria = (categorias.maxOfOrNull { it.ordem } ?: -1) + 1 - (novo.categorias.minOfOrNull { it.ordem } ?: 0)
    return CardapioDaCasa(
        cardapios = cardapios + novo.cardapios.map { it.copy(ordem = it.ordem + deslocCardapio) },
        categorias = categorias + novo.categorias.map { it.copy(ordem = it.ordem + deslocCategoria) },
        itens = itens + novo.itens,
        etapas = etapas + novo.etapas,
        opcoes = opcoes + novo.opcoes.map { op -> mapaCasa[op.opcaoDaCasaId]?.let { op.copy(opcaoDaCasaId = it) } ?: op },
        lista = lista.map { o -> if (!o.alcool && novo.lista.any { it.alcool && mapaCasa[it.id] == o.id }) o.copy(alcool = true) else o } + listaNova,
    )
}

fun turnosCopiados(
    turnos: List<Turno>,
    cardapioId: String,
    deDia: Int,
    paraDias: Set<Int>,
    novoId: () -> String,
): List<Turno> {
    val destinos = paraDias - deDia
    if (destinos.isEmpty()) return turnos
    val origem = turnos.filter { it.cardapioId == cardapioId && it.diaIso == deDia }
    val mantidos = turnos.filterNot { it.cardapioId == cardapioId && it.diaIso in destinos }
    val copiados = destinos.sorted().flatMap { dia -> origem.map { it.copy(id = novoId(), diaIso = dia) } }
    return mantidos + copiados
}

fun diasIguais(turnos: List<Turno>, cardapioId: String): List<Pair<Set<Int>, List<Turno>>> {
    val porDia = turnos.filter { it.cardapioId == cardapioId }.groupBy { it.diaIso }
    val grupos = LinkedHashMap<List<Triple<Int, Int, Int>>, Pair<MutableSet<Int>, List<Turno>>>()
    for (dia in porDia.keys.sorted()) {
        val doDia = porDia.getValue(dia).sortedWith(compareBy<Turno> { it.aceitaDe }.thenBy { it.aceitaAte }.thenBy { it.entregaDe }.thenBy { it.id })
        val chave = doDia.map { Triple(it.aceitaDe, it.entregaDe, it.aceitaAte) }
        val grupo = grupos[chave]
        if (grupo == null) grupos[chave] = linkedSetOf(dia) to doDia else grupo.first += dia
    }
    return grupos.values.map { it.first.toSet() to it.second }
}

private val NOMES_DIAS = listOf("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo")

fun textoDosDias(dias: Set<Int>): String {
    val ordenados = dias.filter { it in 1..7 }.sorted()
    if (ordenados.isEmpty()) return ""
    if (ordenados.size == 7) return "Todos os dias"
    val partes = mutableListOf<String>()
    var inicio = ordenados[0]
    var fim = inicio
    fun fecha() {
        val tam = fim - inicio + 1
        when {
            tam >= 3 -> partes += "${NOMES_DIAS[inicio - 1]} a ${NOMES_DIAS[fim - 1]}"
            tam == 2 -> { partes += NOMES_DIAS[inicio - 1]; partes += NOMES_DIAS[fim - 1] }
            else -> partes += NOMES_DIAS[inicio - 1]
        }
    }
    for (i in 1 until ordenados.size) {
        val d = ordenados[i]
        if (d == fim + 1) fim = d else { fecha(); inicio = d; fim = d }
    }
    fecha()
    return maiuscula(emLista(partes))
}

private fun chaveNome(nome: String): String = nome.trim().lowercase()
