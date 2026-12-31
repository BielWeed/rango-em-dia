package com.barberflow.app.cardapio

import java.text.Collator
import java.time.LocalDate
import java.util.Locale

data class LinhaDaEtapa(
    val etapaId: String,
    val numero: Int,
    val nome: String,
    val opcoes: String,
    val regra: String,
    val alerta: String?,
)

data class ExemploDaConta(val escolha: String, val conta: String)

// ---- 1. Etapas do item

fun linhasDasEtapas(c: CardapioDaCasa, itemId: String): List<LinhaDaEtapa> {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return emptyList()
    val listaPorId = c.lista.associateBy { it.id }
    val opcoesPorEtapa = c.opcoes.filter { it.ativa }.groupBy { it.etapaId }
    val etapas = etapasAtivasDoItem(c, itemId)
    val tamanhos = etapas.firstOrNull { it.tipo == TipoEtapa.TAMANHO }
        ?.let { opcoesAtivasDaEtapa(opcoesPorEtapa, listaPorId, it.id) }.orEmpty()

    return etapas.mapIndexed { i, etapa ->
        val opcoes = opcoesAtivasDaEtapa(opcoesPorEtapa, listaPorId, etapa.id)
        LinhaDaEtapa(
            etapaId = etapa.id,
            numero = i + 1,
            nome = maiuscula(limpo(etapa.nome)),
            opcoes = resumoDasOpcoes(etapa, opcoes, tamanhos),
            regra = textoDaRegra(item, etapa, tamanhos),
            alerta = alertaDaEtapa(item, etapa, opcoes, tamanhos),
        )
    }
}

private fun resumoDasOpcoes(
    etapa: Etapa,
    opcoes: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
): String {
    if (opcoes.isEmpty()) return "Nenhuma opção ainda"
    val nomes = opcoes.map { limpo(it.second.nome) }
    val lista = if (nomes.size <= 4) emLista(nomes) else "${nomes.take(3).joinToString(", ")} e mais ${nomes.size - 3}"
    val acrescimo = if (etapa.tipo == TipoEtapa.ESCOLHA) acrescimoUnico(opcoes, tamanhos) else null
    return if (acrescimo != null) "$lista, + ${reais(acrescimo)}" else lista
}

private fun acrescimoUnico(
    opcoes: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
): Long? {
    val valores = if (tamanhos.isEmpty()) {
        opcoes.map { it.first.precoCents }
    } else {
        opcoes.flatMap { (op, _) -> tamanhos.map { (t, _) -> op.acrescimoEm(t.id) } }
    }
    if (valores.isEmpty() || valores.any { it == null || it <= 0L }) return null
    return valores.distinct().singleOrNull()
}

private fun textoDaRegra(
    item: Item,
    etapa: Etapa,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
): String {
    val porTamanho = tamanhos.map { (tam, casa) ->
        casa.nome to (etapa.limitePorTamanho[tam.id] ?: etapa.limite)
    }
    val todosProprios = tamanhos.isNotEmpty() && tamanhos.all { (tam, _) -> tam.id in etapa.limitePorTamanho }
    val base = when {
        todosProprios && porTamanho.map { it.second }.distinct().size > 1 ->
            maiuscula(porTamanho.joinToString(", ") { (nome, lim) -> regraNoTamanho(lim, nome) })
        todosProprios -> regraSimples(porTamanho.first().second)
        else -> {
            val diferentes = porTamanho.filter { it.second != etapa.limite }
            val geral = regraSimples(etapa.limite)
            if (diferentes.isEmpty()) geral
            else "$geral · ${diferentes.joinToString(", ") { (nome, lim) -> regraNoTamanho(lim, nome) }}"
        }
    }
    val maxEfetivo = if (tamanhos.isEmpty()) etapa.limite.max else porTamanho.maxOf { it.second.max }
    val nosSabores = etapa.tipo == TipoEtapa.SABORES && item.ondeFicaOPreco == OndeFicaOPreco.SABORES && maxEfetivo > 1
    return if (nosSabores) "$base · preço ${if (item.saborMaisCaro) "do mais caro" else "pela média"}" else base
}

private fun regraSimples(l: Limite): String = when {
    l.min == 0 && l.max == 1 -> "Opcional"
    l.min == 0 -> "Opcional, até ${l.max}"
    l.min == l.max -> "Escolhe ${l.min}"
    else -> "De ${l.min} a ${l.max}"
}

private fun regraNoTamanho(l: Limite, nomeTamanho: String): String {
    val lugar = emTamanho(nomeTamanho)
    return when {
        l.min == 0 && l.max == 1 -> "opcional $lugar"
        l.min == l.max -> "escolhe ${l.min} $lugar"
        l.min <= 1 -> "até ${l.max} $lugar"
        else -> "de ${l.min} a ${l.max} $lugar"
    }
}

private fun emTamanho(nome: String): String {
    val nomeLimpo = limpo(nome)
    val baixo = nomeLimpo.lowercase()
    // "até 2 em 300 ml", nunca "no 2 bolas".
    if (nomeLimpo.firstOrNull()?.isDigit() == true) return "em ${minuscula(nomeLimpo)}"
    val artigo = if (baixo.endsWith("a") || baixo == "grande" || baixo == "g") "na" else "no"
    return "$artigo ${minuscula(nomeLimpo)}"
}

private fun alertaDaEtapa(
    item: Item,
    etapa: Etapa,
    opcoes: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
): String? {
    val faltou = minimoNaoCumprido(etapa, opcoes, tamanhos)
    if (faltou != null) {
        return if (faltou == 1) "Coloque pelo menos 1 opção" else "Coloque pelo menos $faltou opções"
    }
    if (etapa.tipo == TipoEtapa.TAMANHO && item.ondeFicaOPreco == OndeFicaOPreco.TAMANHO) {
        return alertaFaltaPrecoPrincipal(opcoes.filter { (it.first.precoCents ?: 0L) == 0L })
    }
    if (etapa.tipo == TipoEtapa.SABORES && item.ondeFicaOPreco == OndeFicaOPreco.SABORES) {
        val semPreco = opcoes.filter { (op, _) ->
            if (tamanhos.isEmpty()) (op.principalEm(null) ?: 0L) == 0L
            else tamanhos.any { (t, _) -> (op.principalEm(t.id) ?: 0L) == 0L }
        }
        return alertaFaltaPrecoPrincipal(semPreco)
    }
    if (etapa.tipo == TipoEtapa.ESCOLHA) {
        val semPreco = opcoes.filter { (op, _) ->
            if (tamanhos.isEmpty()) op.precoCents == null
            else tamanhos.any { (t, _) -> op.acrescimoEm(t.id) == null }
        }
        return when (semPreco.size) {
            0 -> null
            1 -> "${limpo(semPreco.single().second.nome)} está sem preço e não aparece"
            else -> "${semPreco.size} opções estão sem preço e não aparecem"
        }
    }
    return null
}

private fun alertaFaltaPrecoPrincipal(semPreco: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>): String? = when (semPreco.size) {
    0 -> null
    1 -> "Falta o preço de ${limpo(semPreco.single().second.nome)}"
    else -> "Falta o preço de ${semPreco.size} opções"
}

private fun minimoNaoCumprido(
    etapa: Etapa,
    opcoes: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
): Int? {
    val limites = if (etapa.tipo == TipoEtapa.TAMANHO || tamanhos.isEmpty()) {
        listOf(etapa.limite)
    } else {
        tamanhos.map { (t, _) -> etapa.limitePorTamanho[t.id] ?: etapa.limite }
    }
    return limites.filter { l ->
        val servem = if (etapa.tipo == TipoEtapa.SABORES && l.min > 1) opcoes.count { !it.first.naoMistura } else opcoes.size
        servem < l.min
    }.maxOfOrNull { it.min }
}

// ---- 2. Onde fica o preço

fun ondeFicaOPreco(c: CardapioDaCasa, itemId: String): String {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return ""
    val temTamanho = c.etapas.any { it.itemId == itemId && it.ativa && it.tipo == TipoEtapa.TAMANHO }
    return when (item.ondeFicaOPreco) {
        OndeFicaOPreco.ITEM -> item.precoCents?.takeUnless { item.faltaOPreco(c.etapas.filter { it.itemId == itemId }) { id -> c.opcoes.filter { it.etapaId == id && it.ativa } } }
            ?.let { "No item, ${reais(it)}" } ?: "No item, falta colocar"
        OndeFicaOPreco.TAMANHO -> "No tamanho"
        OndeFicaOPreco.SABORES -> if (temTamanho) "Nos sabores, por tamanho" else "Nos sabores"
    }
}

fun lugaresDoPreco(c: CardapioDaCasa, itemId: String): List<OndeFicaOPreco> {
    if (c.itens.none { it.id == itemId }) return emptyList()
    val etapas = c.etapas.filter { it.itemId == itemId && it.ativa }
    return buildList {
        add(OndeFicaOPreco.ITEM)
        if (etapas.any { it.tipo == TipoEtapa.TAMANHO }) add(OndeFicaOPreco.TAMANHO)
        if (etapas.any { it.tipo == TipoEtapa.SABORES }) add(OndeFicaOPreco.SABORES)
    }
}

// ---- 3. O que pode tirar e o que contém

fun oQuePodeTirar(c: CardapioDaCasa, itemId: String): String {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return "Nada"
    val doItem = item.retiraveis.map { minuscula(limpo(it.nome)) }.filter { it.isNotEmpty() }
    if (doItem.isNotEmpty()) return maiuscula(doItem.joinToString(", "))

    val listaPorId = c.lista.associateBy { it.id }
    val opcoesPorEtapa = c.opcoes.filter { it.ativa }.groupBy { it.etapaId }
    val etapasComRetiraveis = etapasAtivasDoItem(c, itemId).filter { etapa ->
        opcoesPorEtapa[etapa.id].orEmpty().any { op -> listaPorId[op.opcaoDaCasaId]?.retiraveis?.isNotEmpty() == true }
    }
    if (etapasComRetiraveis.isEmpty()) return "Nada"
    return if (etapasComRetiraveis.all { it.tipo == TipoEtapa.SABORES }) "O que cada sabor permite" else "O que cada opção permite"
}

fun oQueContem(item: Item): String {
    if (item.contem.isEmpty()) return "Não informado"
    return maiuscula(item.contem.sorted().joinToString(", ", transform = ::nomeContem))
}

private fun nomeContem(contem: Contem): String = when (contem) {
    Contem.GLUTEN -> "glúten"
    Contem.LEITE -> "leite"
    Contem.OVO -> "ovo"
    Contem.AMENDOIM -> "amendoim"
    Contem.CASTANHAS -> "castanhas"
    Contem.SOJA -> "soja"
    Contem.PEIXE -> "peixe"
    Contem.CRUSTACEOS -> "crustáceos"
}

// ---- 4. Exemplo da conta

fun exemploDaConta(c: CardapioDaCasa, itemId: String, dia: LocalDate): ExemploDaConta? {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return null
    val aVenda = when (val s = situacao(c, itemId, dia)) {
        is Situacao.AVenda -> s.item
        is Situacao.Sumiu -> {
            if (s.motivo != MotivoSumiu.FORA_DO_DIA) return null
            val proximoDia = (1L..7L).map(dia::plusDays).firstOrNull { it in item.dias } ?: return null
            (situacao(c, itemId, proximoDia) as? Situacao.AVenda)?.item ?: return null
        }
    }
    val tamanho = escolherTamanhoDeExemplo(aVenda)
    val tentativa = montarExemplo(aVenda, tamanho, incluirOpcionalPago = true)
    return tentativa ?: montarExemplo(aVenda, tamanho, incluirOpcionalPago = false)
}

private fun escolherTamanhoDeExemplo(aVenda: ItemAVenda): OpcaoAVenda? {
    val etapaTam = aVenda.tamanho ?: return null
    val sabores = aVenda.etapas.firstOrNull { it.etapa.tipo == TipoEtapa.SABORES }
    if (aVenda.item.ondeFicaOPreco == OndeFicaOPreco.SABORES && sabores != null) {
        val comDois = etapaTam.opcoes.filter { t ->
            sabores.limitePara(t.id).max >= 2 && sabores.opcoesPara(t.id).count { !it.opcao.naoMistura } >= 2
        }
        if (comDois.isNotEmpty()) return comDois.last()
    }
    val comAcrescimo = etapaTam.opcoes.filter { t ->
        aVenda.etapas.any { e ->
            e.etapa.tipo == TipoEtapa.ESCOLHA &&
                e.limitePara(t.id).max >= 1 &&
                e.opcoesPara(t.id).any { (it.opcao.acrescimoEm(t.id) ?: 0L) > 0L }
        }
    }
    return comAcrescimo.lastOrNull() ?: etapaTam.opcoes.lastOrNull()
}

private fun montarExemplo(
    aVenda: ItemAVenda,
    tamanho: OpcaoAVenda?,
    incluirOpcionalPago: Boolean,
): ExemploDaConta? {
    val tamanhoId = tamanho?.id
    val porEtapa = LinkedHashMap<String, List<String>>()
    val saboresEscolhidos = mutableListOf<OpcaoAVenda>()
    val extrasEscolhidos = mutableListOf<OpcaoAVenda>()
    val acrescimosPositivos = mutableListOf<Long>()

    val etapaTam = aVenda.tamanho
    if (etapaTam != null && tamanhoId != null) {
        porEtapa[etapaTam.etapa.id] = listOf(tamanhoId)
    }

    val saboresEtapa = aVenda.etapas.firstOrNull { it.etapa.tipo == TipoEtapa.SABORES }
    val mediaDeSabores = saboresEtapa != null &&
        aVenda.item.ondeFicaOPreco == OndeFicaOPreco.SABORES &&
        saboresEtapa.limitePara(tamanhoId).max >= 2 &&
        saboresEtapa.opcoesPara(tamanhoId).count { !it.opcao.naoMistura } >= 2

    var jaIncluiuOpcionalPago = false
    for (etapa in aVenda.etapas) {
        if (etapa.etapa.tipo == TipoEtapa.TAMANHO) continue
        val possiveis = etapa.opcoesPara(tamanhoId)
        val limite = etapa.limitePara(tamanhoId)
        if (possiveis.isEmpty()) continue

        val escolhidas = when (etapa.etapa.tipo) {
            TipoEtapa.TAMANHO -> emptyList()
            TipoEtapa.SABORES -> escolherSaboresDeExemplo(possiveis, limite, tamanhoId, aVenda.item.ondeFicaOPreco)
            TipoEtapa.ESCOLHA -> {
                if (limite.min > 0) {
                    val pagas = possiveis.filter { (it.opcao.acrescimoEm(tamanhoId) ?: 0L) > 0L }
                    if (incluirOpcionalPago && pagas.isNotEmpty() && !mediaDeSabores) {
                        val primeiraPaga = pagas.first()
                        val resto = possiveis.filter { it.id != primeiraPaga.id }.take(limite.min - 1)
                        listOf(primeiraPaga) + resto
                    } else {
                        possiveis.take(limite.min)
                    }
                } else if (incluirOpcionalPago && !mediaDeSabores && !jaIncluiuOpcionalPago && limite.max >= 1) {
                    val paga = possiveis.firstOrNull { (it.opcao.acrescimoEm(tamanhoId) ?: 0L) > 0L }
                    if (paga != null) {
                        jaIncluiuOpcionalPago = true
                        listOf(paga)
                    } else {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            }
        }
        if (escolhidas.isNotEmpty()) {
            porEtapa[etapa.etapa.id] = escolhidas.map { it.id }
            if (etapa.etapa.tipo == TipoEtapa.SABORES && aVenda.item.ondeFicaOPreco == OndeFicaOPreco.SABORES) {
                saboresEscolhidos += escolhidas
            } else {
                extrasEscolhidos += escolhidas
            }
            if (etapa.etapa.tipo == TipoEtapa.ESCOLHA) {
                escolhidas.mapNotNull { it.opcao.acrescimoEm(tamanhoId)?.takeIf { v -> v > 0L } }
                    .forEach { acrescimosPositivos += it }
            }
        }
    }

    val resultado = calcular(aVenda, Escolhas(porEtapa))
    val preco = (resultado as? ResultadoDaConta.Ok)?.preco ?: return null

    val escolha = formatarEscolhaDeExemplo(aVenda, tamanho, saboresEscolhidos, extrasEscolhidos)
    val conta = formatarContaDeExemplo(preco, tamanhoId, saboresEscolhidos, acrescimosPositivos, aVenda.item.saborMaisCaro)
    return ExemploDaConta(escolha, conta)
}

private fun escolherSaboresDeExemplo(
    possiveis: List<OpcaoAVenda>,
    limite: Limite,
    tamanhoId: String?,
    ondeFica: OndeFicaOPreco,
): List<OpcaoAVenda> {
    if (ondeFica == OndeFicaOPreco.SABORES && limite.max >= 2) {
        val misturaveis = possiveis.filter { !it.opcao.naoMistura }
        if (misturaveis.size >= 2) {
            val primeiro = misturaveis.first()
            val precoPrimeiro = primeiro.opcao.principalEm(tamanhoId)
            val segundo = misturaveis.drop(1).firstOrNull { it.opcao.principalEm(tamanhoId) != precoPrimeiro } ?: misturaveis[1]
            val base = listOf(primeiro, segundo)
            return if (limite.min <= 2) base else base + misturaveis.filter { it.id != primeiro.id && it.id != segundo.id }.take(limite.min - 2)
        }
    }
    val quantos = maxOf(limite.min, 1)
    val pool = if (quantos > 1) possiveis.filter { !it.opcao.naoMistura } else possiveis
    return pool.take(quantos)
}

private fun formatarEscolhaDeExemplo(
    aVenda: ItemAVenda,
    tamanho: OpcaoAVenda?,
    saboresNoPreco: List<OpcaoAVenda>,
    extras: List<OpcaoAVenda>,
): String {
    val nomesExtras = extras.map { minuscula(limpo(it.nome)) }
    val base = if (saboresNoPreco.size >= 2) {
        val nomesSabores = saboresNoPreco.map { minuscula(limpo(it.nome)) }
        if (nomesSabores.size == 2) nomesSabores.joinToString(", ") { "metade $it" } else emLista(nomesSabores)
    } else {
        val itemComTam = comTamanho(minuscula(limpo(aVenda.item.nome)), tamanho?.nome?.let(::limpo))
        if (saboresNoPreco.size == 1) {
            val sabor = minuscula(limpo(saboresNoPreco.single().nome))
            return "Exemplo: $itemComTam com ${emLista(listOf(sabor) + nomesExtras)}"
        }
        itemComTam
    }
    return if (nomesExtras.isEmpty()) "Exemplo: $base" else "Exemplo: $base com ${emLista(nomesExtras)}"
}

private fun formatarContaDeExemplo(
    preco: PrecoDoItem,
    tamanhoId: String?,
    saboresNoPreco: List<OpcaoAVenda>,
    acrescimosPositivos: List<Long>,
    maisCaro: Boolean,
): String {
    val total = reais(preco.unidadeCents)
    if (saboresNoPreco.size >= 2) {
        val parcelas = saboresNoPreco.mapNotNull { it.opcao.principalEm(tamanhoId) }
        if (maisCaro && preco.acrescimosCents == 0L) return "${parcelas.joinToString(" ou ", transform = ::semSimbolo)}, o mais caro = $total"
        val base = if (maisCaro) semSimbolo(preco.principalCents) else "(${parcelas.joinToString(" + ", transform = ::semSimbolo)}) ÷ ${parcelas.size}"
        return if (preco.acrescimosCents == 0L) {
            "$base = $total"
        } else {
            val somaExtras = if (acrescimosPositivos.isNotEmpty()) {
                acrescimosPositivos.joinToString(" + ", transform = ::semSimbolo)
            } else {
                semSimbolo(preco.acrescimosCents)
            }
            "$base + $somaExtras = $total"
        }
    }
    if (preco.acrescimosCents == 0L) return total
    val somaExtras = if (acrescimosPositivos.isNotEmpty()) {
        acrescimosPositivos.joinToString(" + ", transform = ::semSimbolo)
    } else {
        semSimbolo(preco.acrescimosCents)
    }
    return "${semSimbolo(preco.principalCents)} + $somaExtras = $total"
}

private fun semSimbolo(cents: Long): String = reais(cents).removePrefix("R$ ")

// ---- 5. Montagem no rascunho

fun CardapioDaCasa.comEtapa(
    itemId: String,
    tipo: TipoEtapa,
    nome: String,
    limite: Limite,
    novoId: () -> String,
): CardapioDaCasa {
    if (itens.none { it.id == itemId }) return this
    if (tipo != TipoEtapa.ESCOLHA && etapas.any { it.itemId == itemId && it.tipo == tipo }) return this
    val proximaOrdem = (etapas.filter { it.itemId == itemId }.maxOfOrNull { it.ordem } ?: -1) + 1
    val limiteFinal = if (tipo == TipoEtapa.TAMANHO) Limite(1, 1) else limite
    // Com tamanho, o preço do sabor é um por tamanho: o preço único de antes sobraria escondido e travaria o "Salvar".
    val sabores = if (tipo == TipoEtapa.TAMANHO) etapas.filter { it.itemId == itemId && it.tipo == TipoEtapa.SABORES }.map { it.id }.toSet() else emptySet()
    return copy(
        etapas = etapas + Etapa(novoId(), itemId, tipo, nome, limiteFinal, ordem = proximaOrdem),
        opcoes = if (sabores.isEmpty()) opcoes else opcoes.map { if (it.etapaId in sabores) it.copy(precoCents = null) else it },
    )
}

/** Sem acento: quem digita no celular escreve "cachaca" e "uisque". */
private val BEBIDAS_ALCOOLICAS = setOf(
    "cerveja", "cervejas", "chope", "chopp", "vinho", "vinhos", "caipirinha", "caipiroska", "caipivodka", "vodka", "vodca", "gin", "whisky", "whiskey", "uisque", "rum",
    "cachaca", "pinga", "licor", "saque", "espumante", "tequila",
    // Marcas que quase todo cardápio escreve sem dizer "cerveja". Antarctica fica fora: também é guaraná.
    "brahma", "skol", "heineken", "itaipava", "budweiser", "amstel", "corona", "eisenbahn", "smirnoff", "campari",
)

private val SEM_ALCOOL_QUANDO_ZERO = setOf("cerveja", "cervejas", "chope", "chopp", "brahma", "heineken", "budweiser", "itaipava", "amstel", "corona")

/** "Cerveja lata" já nasce com +18 marcado, e a casa pode desmarcar. Esquecer de marcar venderia álcool a menor sem perguntar a idade. */
fun pareceAlcool(nome: String): Boolean = nomeSimples(nome).split(PARTES).any(::parteTemAlcool)

/** O nome novo do produto. Como nas opções: "Cerveja lata" já nasce com +18 ligado, a chave fica à vista e a casa pode desligar. */
fun Item.comNome(novo: String): Item = copy(nome = novo, alcool = alcool || (pareceAlcool(novo) && !pareceAlcool(nome)))

/** "Coca zero e cerveja lata" são duas coisas; "cerveja, sem álcool" é uma só. */
private val PARTES = Regex("\\+|/| e | ou |,(?! ?(sem|zero))")

private fun parteTemAlcool(nome: String): Boolean {
    val palavras = nome.split(' ', ',', '.', '/', '-', '(', ')', '+').filter { it.isNotEmpty() }
    if ("sem alcool" in nome) return false
    // "Filé ao vinho" é comida, e "zero" só tira o álcool de cerveja e chope: gin tônica zero é zero açúcar.
    val bebidas = palavras.filterIndexed { i, p -> p in BEBIDAS_ALCOOLICAS && palavras.getOrNull(i - 1) !in setOf("ao", "na", "no") && "molho" !in palavras.take(i) }
    return if ("zero" in palavras) bebidas.any { it !in SEM_ALCOOL_QUANDO_ZERO } else bebidas.isNotEmpty()
}

fun CardapioDaCasa.comOpcao(
    etapaId: String,
    nome: String,
    novoId: () -> String,
): CardapioDaCasa {
    val etapa = etapas.firstOrNull { it.id == etapaId } ?: return this
    val nomeLimpo = nome.trim()
    val chave = nomeLimpo.lowercase()
    if (chave.isEmpty()) return this

    val listaPorId = lista.associateBy { it.id }
    val naEtapa = opcoes.filter { it.etapaId == etapaId }
    if (naEtapa.any { op -> listaPorId[op.opcaoDaCasaId]?.nome?.trim()?.lowercase() == chave }) return this

    val existente = reaproveitaveisEm(etapaId).firstOrNull { it.nome.trim().lowercase() == chave }
    val novaLista = if (existente != null) lista else lista + OpcaoDaCasa(novoId(), nomeLimpo, alcool = etapa.tipo != TipoEtapa.TAMANHO && pareceAlcool(nomeLimpo))
    val daCasaId = existente?.id ?: novaLista.last().id
    val proximaOrdem = (naEtapa.maxOfOrNull { it.ordem } ?: -1) + 1
    // Acréscimo de ESCOLHA nasce `null` para obrigar a casa a informar o preço ou R$ 0,00.
    val novaOpcao = OpcaoDaEtapa(novoId(), etapaId, daCasaId, precoCents = null, grupo = naEtapa.maxByOrNull { it.ordem }?.grupo, ordem = proximaOrdem)
    // A GG nasce com o limite da G: com o limite geral, quem paga mais escolheria menos misturas.
    val anterior = naEtapa.filter { it.ativa }.maxByOrNull { it.ordem }?.id
    val novasEtapas = if (etapa.tipo != TipoEtapa.TAMANHO || anterior == null) etapas else etapas.map { e ->
        val limite = if (e.itemId == etapa.itemId) e.limitePorTamanho[anterior] else null
        if (limite == null) e else e.copy(limitePorTamanho = e.limitePorTamanho + (novaOpcao.id to limite))
    }
    return copy(etapas = novasEtapas, opcoes = opcoes + novaOpcao, lista = novaLista)
}

fun CardapioDaCasa.etapaParaCima(etapaId: String): CardapioDaCasa = moverEtapa(etapaId, -1)

fun CardapioDaCasa.etapaParaBaixo(etapaId: String): CardapioDaCasa = moverEtapa(etapaId, +1)

private fun CardapioDaCasa.moverEtapa(etapaId: String, delta: Int): CardapioDaCasa {
    val alvo = etapas.firstOrNull { it.id == etapaId } ?: return this
    if (!alvo.ativa || alvo.tipo == TipoEtapa.TAMANHO) return this
    val moveis = etapas.filter { it.itemId == alvo.itemId && it.ativa && it.tipo != TipoEtapa.TAMANHO }
        .sortedWith(compareBy<Etapa> { it.ordem }.thenBy { it.id })
        .toMutableList()
    val idx = moveis.indexOfFirst { it.id == etapaId }
    val destino = idx + delta
    if (idx < 0 || destino !in moveis.indices) return this

    val removida = moveis.removeAt(idx)
    moveis.add(destino, removida)

    val temTamanho = etapas.any { it.itemId == alvo.itemId && it.ativa && it.tipo == TipoEtapa.TAMANHO }
    val baseOrdem = if (temTamanho) 1 else 0
    val novasOrdens = HashMap<String, Int>(moveis.size + 1)
    if (temTamanho) {
        etapas.firstOrNull { it.itemId == alvo.itemId && it.ativa && it.tipo == TipoEtapa.TAMANHO }?.let { novasOrdens[it.id] = 0 }
    }
    moveis.forEachIndexed { i, etapa -> novasOrdens[etapa.id] = baseOrdem + i }
    return copy(etapas = etapas.map { e -> novasOrdens[e.id]?.let { e.copy(ordem = it) } ?: e })
}

fun CardapioDaCasa.comPreco(
    itemId: String,
    opcaoId: String?,
    tamanhoId: String?,
    cents: Long?,
): CardapioDaCasa {
    if (itens.none { it.id == itemId }) return this
    if (opcaoId == null) {
        if (tamanhoId != null) return this
        return copy(itens = itens.map { if (it.id == itemId) it.copy(precoCents = cents) else it })
    }
    val op = opcoes.firstOrNull { it.id == opcaoId } ?: return this
    val etapa = etapas.firstOrNull { it.id == op.etapaId && it.itemId == itemId } ?: return this
    if (tamanhoId == null) {
        return copy(opcoes = opcoes.map { if (it.id == opcaoId) it.copy(precoCents = cents) else it })
    }
    if (etapa.tipo == TipoEtapa.TAMANHO) return this
    val tamanhosDoItem = etapas.filter { it.itemId == itemId && it.tipo == TipoEtapa.TAMANHO }
        .flatMap { t -> opcoes.filter { it.etapaId == t.id } }
        .map { it.id }.toSet()
    if (tamanhoId !in tamanhosDoItem) return this
    val novoMapa = if (cents == null) op.precoPorTamanho - tamanhoId else op.precoPorTamanho + (tamanhoId to cents)
    return copy(opcoes = opcoes.map { if (it.id == opcaoId) it.copy(precoPorTamanho = novoMapa) else it })
}

fun novoItem(
    c: CardapioDaCasa,
    categoriaId: String,
    nome: String,
    novoId: () -> String,
): Pair<CardapioDaCasa, String> {
    if (c.categorias.none { it.id == categoriaId }) return c to ""
    val id = novoId()
    val proximaOrdem = (c.itens.filter { it.categoriaId == categoriaId }.maxOfOrNull { it.ordem } ?: -1) + 1
    val item = Item(id = id, categoriaId = categoriaId, nome = nome, ondeFicaOPreco = OndeFicaOPreco.ITEM, precoCents = null, ordem = proximaOrdem)
    return c.copy(itens = c.itens + item) to id
}

/**
 * Troca o nome de uma opção sem perder preço, ordem nem limite. Se outra pergunta usa a mesma opção, ela não muda: esta
 * pergunta passa a ter a dela. Se a casa já tem uma opção com o nome novo, é ela que entra.
 */
fun CardapioDaCasa.comNomeDaOpcao(opcaoId: String, nome: String, novoId: () -> String): CardapioDaCasa {
    val op = opcoes.firstOrNull { it.id == opcaoId } ?: return this
    val etapa = etapas.firstOrNull { it.id == op.etapaId } ?: return this
    val daCasa = lista.firstOrNull { it.id == op.opcaoDaCasaId } ?: return this
    val novo = nome.trim()
    val chave = novo.lowercase()
    if (novo.isEmpty() || novo == daCasa.nome) return this
    val irmas = opcoes.filter { it.etapaId == etapa.id && it.id != opcaoId }.map { it.opcaoDaCasaId }.toSet()
    if (lista.any { it.id in irmas && it.nome.trim().lowercase() == chave }) return this

    val mesma = reaproveitaveisEm(etapa.id).firstOrNull { it.id != daCasa.id && it.nome.trim().lowercase() == chave }
    fun apontar(id: String) = opcoes.map { if (it.id == opcaoId) it.copy(opcaoDaCasaId = id) else it }
    // Só marca pelo nome quando é o nome novo que traz a bebida: a casa pode ter desmarcado "Filé com vinho" de propósito.
    val alcool = daCasa.alcool || (etapa.tipo != TipoEtapa.TAMANHO && pareceAlcool(novo) && !pareceAlcool(daCasa.nome))
    // Opção que a casa já tem guarda a marca dela: trocar a cerveja por "Coca-Cola" não pode pedir idade em toda Coca-Cola.
    if (mesma != null) return copy(opcoes = apontar(mesma.id), lista = lista.map { if (it.id == mesma.id && pareceAlcool(novo)) it.copy(alcool = true) else it })

    val renomeada = daCasa.copy(nome = novo, alcool = alcool)
    if (opcoes.none { it.opcaoDaCasaId == daCasa.id && it.id != opcaoId }) return copy(lista = lista.map { if (it.id == daCasa.id) renomeada else it })
    val id = novoId()
    // "Acabou o bacon" não vale para o cheddar que nasce agora.
    return copy(lista = lista + renomeada.copy(id = id, acabou = null), opcoes = apontar(id))
}

/** As perguntas desligadas do item ("Ponto da carne" vem assim): o dono precisa vê-las para poder ligar. */
fun perguntasDesligadas(c: CardapioDaCasa, itemId: String): List<LinhaDaEtapa> {
    val ligadas = linhasDasEtapas(c, itemId).size
    val listaPorId = c.lista.associateBy { it.id }
    return c.etapas.filter { it.itemId == itemId && !it.ativa }.sortedWith(compareBy<Etapa> { it.ordem }.thenBy { it.id }).mapIndexed { i, etapa ->
        val opcoes = opcoesAtivasDaEtapa(c.opcoes.filter { it.ativa }.groupBy { it.etapaId }, listaPorId, etapa.id)
        LinhaDaEtapa(etapa.id, ligadas + i + 1, maiuscula(limpo(etapa.nome)), resumoDasOpcoes(etapa, opcoes, emptyList()), "Desligada: o cliente não vê", null)
    }
}

// ---- 6. Mensagens de validação

fun mensagemDoProblema(p: Problema): String {
    val onde = limpo(p.onde)
    return when (p.defeito) {
        Defeito.SEM_PRINCIPAL -> "Ligue pelo menos um cardápio principal com horário."
        Defeito.REFERENCIA_QUEBRADA ->
            if (onde.isEmpty()) "Algo no cardápio ficou fora do lugar. Refaça a última mudança."
            else "Algo ficou fora do lugar em $onde. Refaça a última mudança."
        Defeito.NOME_INVALIDO ->
            if (onde.isEmpty()) "Coloque um nome antes de salvar."
            else "Coloque um nome mais curto, em uma linha só, em $onde."
        Defeito.PRECO_INVALIDO ->
            if (onde.isEmpty()) "Confira o preço: ele não pode ser negativo nem passar do limite."
            else "Confira o preço em $onde: ele não pode ser negativo nem passar do limite."
        Defeito.PRECO_EM_DOIS_LUGARES ->
            if (onde.isEmpty()) "O preço está em dois lugares. Escolha um só."
            else "O preço está em dois lugares em $onde. Escolha um só."
        Defeito.SEM_ETAPA_DO_PRECO ->
            if (onde.isEmpty()) "Falta a pergunta onde o preço está marcado. Crie a pergunta ou mude onde fica o preço."
            else "Falta a pergunta onde o preço está marcado em $onde. Crie a pergunta ou mude onde fica o preço."
        Defeito.DOIS_TAMANHOS ->
            if (onde.isEmpty()) "Deixe só uma pergunta de tamanho ligada neste item."
            else "${maiuscula(onde)} tem duas perguntas de tamanho. Deixe só uma ligada."
        Defeito.DUAS_ETAPAS_DE_SABORES ->
            if (onde.isEmpty()) "Deixe só uma pergunta de sabores ligada neste item."
            else "${maiuscula(onde)} tem duas perguntas de sabores. Deixe só uma ligada."
        Defeito.LIMITE_INVALIDO ->
            if (onde.isEmpty()) "Confira o mínimo e o máximo de escolhas."
            else "Confira o mínimo e o máximo de escolhas em $onde."
        Defeito.ETAPAS_DEMAIS ->
            if (onde.isEmpty()) "Um item pode ter no máximo $MAX_ETAPAS perguntas ligadas. Desligue ou apague alguma."
            else "${maiuscula(onde)} tem perguntas demais. Deixe no máximo $MAX_ETAPAS ligadas."
        Defeito.OPCOES_DEMAIS ->
            if (onde.isEmpty()) "Esta pergunta tem opções demais. Deixe no máximo $MAX_OPCOES (ou $MAX_SABORES em sabores)."
            else "A pergunta $onde tem opções demais. Deixe no máximo $MAX_OPCOES (ou $MAX_SABORES em sabores)."
        Defeito.VARIOS_COM_ETAPAS ->
            if (onde.isEmpty()) "Categoria de vários de uma vez não aceita perguntas. Tire as perguntas ou desligue esse modo."
            else "${maiuscula(onde)} tem perguntas e está em uma categoria de vários de uma vez. Tire as perguntas ou desligue esse modo."
        Defeito.VARIOS_DEMAIS ->
            if (onde.isEmpty()) "Esta categoria tem itens demais para vários de uma vez. Deixe no máximo $MAX_VARIOS ligados."
            else "${maiuscula(onde)} tem itens demais para vários de uma vez. Deixe no máximo $MAX_VARIOS ligados."
        Defeito.NOME_REPETIDO ->
            if (onde.isEmpty()) "Há opções com o mesmo nome na mesma pergunta. Apague ou renomeie a repetida."
            else "Em $onde há opções com o mesmo nome. Apague ou renomeie a repetida."
    }
}

// ---- Apoio

private fun etapasAtivasDoItem(c: CardapioDaCasa, itemId: String): List<Etapa> =
    c.etapas.filter { it.itemId == itemId && it.ativa }
        .sortedWith(compareBy<Etapa> { it.tipo != TipoEtapa.TAMANHO }.thenBy { it.ordem }.thenBy { it.id })

private fun opcoesAtivasDaEtapa(
    opcoesPorEtapa: Map<String, List<OpcaoDaEtapa>>,
    listaPorId: Map<String, OpcaoDaCasa>,
    etapaId: String,
): List<Pair<OpcaoDaEtapa, OpcaoDaCasa>> = opcoesPorEtapa[etapaId].orEmpty()
    .mapNotNull { opcao -> listaPorId[opcao.opcaoDaCasaId]?.let { opcao to it } }
    .sortedWith(compareBy<Pair<OpcaoDaEtapa, OpcaoDaCasa>> { it.first.ordem }.thenBy(porNome) { it.second.nome }.thenBy { it.first.id })
    .groupBy { it.first.grupo }.values.flatten()

private val porNome: Comparator<String> = run {
    val collator = Collator.getInstance(Locale.forLanguageTag("pt-BR")).apply { strength = Collator.SECONDARY }
    Comparator { a, b -> synchronized(collator) { collator.compare(a, b) } }
}
