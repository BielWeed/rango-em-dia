package com.barberflow.app.cardapio

const val MAX_ETAPAS: Int = 8
const val MAX_OPCOES: Int = 20
const val MAX_SABORES: Int = 40

/** Itens ligados numa categoria de "vários de uma vez": a lista vai inteira numa mensagem só, sem páginas. */
const val MAX_VARIOS: Int = MAX_LINHAS

enum class Defeito {
    SEM_PRINCIPAL, REFERENCIA_QUEBRADA, NOME_INVALIDO, PRECO_INVALIDO, PRECO_EM_DOIS_LUGARES, SEM_ETAPA_DO_PRECO, DOIS_TAMANHOS,
    DUAS_ETAPAS_DE_SABORES, LIMITE_INVALIDO, ETAPAS_DEMAIS, OPCOES_DEMAIS, VARIOS_COM_ETAPAS, VARIOS_DEMAIS,
    NOME_REPETIDO,
}

/** [onde] é o nome da peça com defeito, para a tela apontar. */
data class Problema(val defeito: Defeito, val onde: String)

/**
 * O que a tela não deixa salvar. Preço ainda vazio NÃO é defeito: o item só não aparece para o cliente (ver [situacao]).
 * Referências e nomes valem para tudo; o resto só para o que está ligado, para a casa poder guardar rascunho desligado.
 */
fun conferir(c: CardapioDaCasa): List<Problema> {
    val achados = LinkedHashSet<Problema>()
    fun acha(defeito: Defeito, onde: String) { achados += Problema(defeito, onde) }
    fun nome(valor: String, max: Int = 60) {
        if (valor.isBlank() || valor.length > max || valor.any { it == '\n' || it == '\r' }) acha(Defeito.NOME_INVALIDO, valor.take(max))
    }
    fun repetidos(ids: List<String>) =
        ids.groupingBy { it }.eachCount().filter { it.value > 1 }.keys.forEach { acha(Defeito.REFERENCIA_QUEBRADA, it) }

    repetidos(c.cardapios.map { it.id }); repetidos(c.categorias.map { it.id }); repetidos(c.itens.map { it.id })
    repetidos(c.etapas.map { it.id }); repetidos(c.opcoes.map { it.id }); repetidos(c.lista.map { it.id })

    val cardapios = c.cardapios.map { it.id }.toSet()
    val categorias = c.categorias.associateBy { it.id }
    val itens = c.itens.map { it.id }.toSet()
    val etapas = c.etapas.associateBy { it.id }
    val lista = c.lista.map { it.id }.toSet()
    val nomeDaCasa = c.lista.associateBy({ it.id }, { it.nome.trim().lowercase() })
    val opcoesPorEtapa = c.opcoes.groupBy { it.etapaId }
    val etapasPorItem = c.etapas.groupBy { it.itemId }
    fun tamanhosDoItem(itemId: String): Set<String> = etapasPorItem[itemId].orEmpty()
        .filter { it.tipo == TipoEtapa.TAMANHO }.flatMap { opcoesPorEtapa[it.id].orEmpty() }.map { it.id }.toSet()

    if (c.cardapios.none { it.ativo && it.tipo == TipoCardapio.PRINCIPAL }) acha(Defeito.SEM_PRINCIPAL, "")
    c.cardapios.forEach { nome(it.nome) }
    c.categorias.forEach {
        nome(it.nome)
        if (it.cardapioId !in cardapios) acha(Defeito.REFERENCIA_QUEBRADA, it.nome)
    }
    c.categorias.filter { it.variosDeUmaVez }.forEach { categoria ->
        if (c.itens.filter { it.categoriaId == categoria.id }.count { it.ativo } > MAX_VARIOS) acha(Defeito.VARIOS_DEMAIS, categoria.nome)
    }
    c.lista.forEach { opcao ->
        nome(opcao.nome)
        opcao.retiraveis.forEach { nome(it.nome) }
        repetidos(opcao.retiraveis.map { it.id })
    }
    c.etapas.forEach { etapa ->
        val limitesDeOutroItem = !tamanhosDoItem(etapa.itemId).containsAll(etapa.limitePorTamanho.keys)
        if (etapa.itemId !in itens || limitesDeOutroItem) acha(Defeito.REFERENCIA_QUEBRADA, etapa.nome)
        // A mesma linha da lista duas vezes na mesma pergunta apareceria com o mesmo nome e dois números.
        val daCasa = opcoesPorEtapa[etapa.id].orEmpty().map { it.opcaoDaCasaId }
        if (daCasa.distinct().size != daCasa.size) acha(Defeito.REFERENCIA_QUEBRADA, etapa.nome)
        // Duas linhas diferentes com o mesmo nome também: "1 Bacon, 2 Bacon". Só dentro da pergunta; "G" repete em vários itens.
        val nomes = opcoesPorEtapa[etapa.id].orEmpty().filter { it.ativa }.map { it.opcaoDaCasaId }.distinct().mapNotNull(nomeDaCasa::get)
        if (nomes.distinct().size != nomes.size) acha(Defeito.NOME_REPETIDO, etapa.nome)
    }
    c.opcoes.forEach { opcao ->
        val etapa = etapas[opcao.etapaId]
        val tamanhos = etapa?.let { tamanhosDoItem(it.itemId) }.orEmpty()
        if (etapa == null || opcao.opcaoDaCasaId !in lista || !tamanhos.containsAll(opcao.precoPorTamanho.keys)) {
            acha(Defeito.REFERENCIA_QUEBRADA, opcao.id)
        }
    }

    for (item in c.itens) {
        nome(item.nome, 80)
        if (item.descricao.length > 240) acha(Defeito.NOME_INVALIDO, item.nome)
        item.retiraveis.forEach { nome(it.nome) }
        repetidos(item.retiraveis.map { it.id })
        val categoria = categorias[item.categoriaId]
        if (categoria == null) acha(Defeito.REFERENCIA_QUEBRADA, item.nome)
        if (!item.ativo) continue

        val ligadas = etapasPorItem[item.id].orEmpty().filter { it.ativa }
        val tamanhos = ligadas.filter { it.tipo == TipoEtapa.TAMANHO }
        val sabores = ligadas.filter { it.tipo == TipoEtapa.SABORES }
        if (categoria?.variosDeUmaVez == true && ligadas.isNotEmpty()) acha(Defeito.VARIOS_COM_ETAPAS, item.nome)
        if (tamanhos.size > 1) acha(Defeito.DOIS_TAMANHOS, item.nome)
        if (sabores.size > 1) acha(Defeito.DUAS_ETAPAS_DE_SABORES, item.nome)
        if (ligadas.size > MAX_ETAPAS) acha(Defeito.ETAPAS_DEMAIS, item.nome)

        fun opcoesLigadas(etapa: Etapa) = opcoesPorEtapa[etapa.id].orEmpty().filter { it.ativa }
        // Etapa "vem tudo" fica desligada, mas nome, opções, limites e preços dela continuam conferidos.
        val conferidas = etapasPorItem[item.id].orEmpty().filter { it.ativa || it.ehVemTudo }
        for (etapa in conferidas) {
            nome(etapa.nome)
            val opcoes = opcoesLigadas(etapa)
            if (opcoes.size > (if (etapa.tipo == TipoEtapa.SABORES) MAX_SABORES else MAX_OPCOES)) acha(Defeito.OPCOES_DEMAIS, etapa.nome)
            if (!(listOf(etapa.limite) + etapa.limitePorTamanho.values).all { limiteServe(etapa.tipo, it) }) acha(Defeito.LIMITE_INVALIDO, etapa.nome)
            opcoes.forEach { opcao ->
                opcao.grupo?.let { nome(it) }
                if (!(listOfNotNull(opcao.precoCents) + opcao.precoPorTamanho.values).all(Cents::isValid)) acha(Defeito.PRECO_INVALIDO, etapa.nome)
            }
        }
        if (item.precoCents?.let(Cents::isValid) == false) acha(Defeito.PRECO_INVALIDO, item.nome)

        fun temPreco(quais: List<Etapa>) = quais.flatMap(::opcoesLigadas).any { it.precoCents != null || it.precoPorTamanho.isNotEmpty() }
        val foraDoLugar = when (item.ondeFicaOPreco) {
            OndeFicaOPreco.ITEM -> temPreco(tamanhos) || temPreco(sabores)
            OndeFicaOPreco.TAMANHO -> item.precoCents != null || temPreco(sabores) ||
                tamanhos.flatMap(::opcoesLigadas).any { it.precoPorTamanho.isNotEmpty() }
            OndeFicaOPreco.SABORES -> item.precoCents != null || temPreco(tamanhos) ||
                (tamanhos.isNotEmpty() && sabores.flatMap(::opcoesLigadas).any { it.precoCents != null })
        }
        if (foraDoLugar) acha(Defeito.PRECO_EM_DOIS_LUGARES, item.nome)
        val etapaDoPreco = when (item.ondeFicaOPreco) {
            OndeFicaOPreco.ITEM -> null
            OndeFicaOPreco.TAMANHO -> tamanhos
            OndeFicaOPreco.SABORES -> sabores
        }
        if (etapaDoPreco?.isEmpty() == true) acha(Defeito.SEM_ETAPA_DO_PRECO, item.nome)
    }
    return achados.toList()
}

private fun limiteServe(tipo: TipoEtapa, l: Limite): Boolean = when {
    l.min < 0 || l.max < 1 || l.min > l.max -> false
    tipo == TipoEtapa.TAMANHO -> l == Limite(1, 1)
    tipo == TipoEtapa.SABORES -> l.min >= 1
    else -> true
}
