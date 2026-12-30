package com.barberflow.app.cardapio

import com.barberflow.app.cardapio.nomes.MAX_QUERY_LETTERS
import com.barberflow.app.cardapio.nomes.NameEntry
import com.barberflow.app.cardapio.nomes.NameMatch
import com.barberflow.app.cardapio.nomes.findByName
import com.barberflow.app.cardapio.nomes.recognizedQuery
import java.text.Normalizer
import java.util.Locale

/** O jeito como a busca casou, guardado no estado para redesenhar com o mesmo título. */
enum class TipoDeAchado { EXATO, QUIS_DIZER, TALVEZ, VARIOS, NO_LUGAR }

internal sealed interface ResultadoDaBusca {
    data class Lista(
        val tokens: List<String>,
        val tipo: TipoDeAchado,
        val procurado: String,
        val avisos: List<String> = emptyList(),
    ) : ResultadoDaBusca

    /** Achou só o que não está à venda agora, sem nenhum parecido disponível para mostrar. */
    data class EmFalta(val avisos: List<String>) : ResultadoDaBusca
}

internal const val AVISO_ALIMENTAR = "Isto é o que está escrito no cardápio. Alergia ou intolerância? Mande *falar com a casa*."

/** Palavras e frases que o cliente usa ao pedir; nunca inclui "sem". */
internal val PALAVRAS_DE_APOIO: Set<String> = setOf(
    "quero", "queria", "gostaria", "me ve", "me manda", "me traz", "me mostra", "manda", "mande", "mandem",
    "traz", "traga", "coloca", "bota", "tem", "teria", "vende", "vendem", "faz", "fazem", "serve", "servem",
    "vou querer", "vou pedir", "vou levar", "pode ser", "uma", "um", "uns", "umas", "por favor", "favor",
    "pf", "pfv", "pfvr", "hoje", "agora", "opcao", "opcoes", "prato", "pedir", "pedido", "fazer",
    "cardapio", "menu", "voces", "voce", "vcs", "vc", "eu", "algum", "alguma", "alguns", "algumas",
    "qual", "quais", "que", "ver", "mostra", "mostrar", "sabor", "sabores", "tipo", "tipos",
    "item", "itens", "algo", "coisa", "ai", "aqui", "oi", "ola", "opa", "bom dia", "boa tarde", "boa noite",
    "tudo bem", "obrigado", "obrigada", "obg", "valeu", "vlw",
)

/** Tamanho, porção e embalagem: ajudam a desempatar sem impedir o acerto quando faltam no nome. Lista fixa, nunca tirada do cardápio: é alergia. */
internal val PALAVRAS_DE_DETALHE: Set<String> = setOf(
    "pp", "p", "m", "g", "gg", "xg",
    "pequena", "pequeno", "pequenas", "pequenos", "media", "medio", "medias", "medios",
    "grande", "grandes", "gigante", "gigantes", "familia", "broto", "brotinho", "mini", "individual",
    "inteira", "inteiro", "meia", "meio", "metade",
    "lata", "latas", "latinha", "latinhas", "latao", "latoes", "garrafa", "garrafas", "garrafinha",
    "pet", "long", "neck", "longneck", "copo", "copos", "pote", "potes", "caixa", "caixas",
    "bandeja", "bandejas", "pack", "fardo",
    "ml", "mls", "l", "lt", "lts", "litro", "litros", "litrao", "litrinho",
    "gr", "grama", "gramas", "kg", "kilo", "kilos", "quilo", "quilos",
    "un", "und", "unid", "unidade", "unidades", "peca", "pecas", "fatia", "fatias", "pedaco", "pedacos",
    "porcao", "porcoes", "gelada", "gelado", "quente", "fria", "frio",
)

/** Sinônimos do restaurante. Não junta vegano com vegetariano, nem "vegetais" (yakisoba de carne tem), nem declara nada para "sem X". */
internal val EQUIVALENTES: List<Set<String>> = listOf(
    setOf("refrigerante", "refri"),
    setOf("esfirra", "esfiha"),
    setOf("hamburguer", "burguer", "hamburger", "burger"),
    setOf("marmita", "marmitex", "quentinha"),
)

private val MEDIDAS = setOf(
    "ml", "mls", "l", "lt", "lts", "litro", "litros", "gr", "grama", "gramas", "g", "kg", "kilo", "kilos", "quilo", "quilos",
)

private const val MAX_PALAVRAS_TALVEZ = 3
private const val MAX_PARECIDOS = 5

private val ACENTOS = Regex("\\p{Mn}+")
private val NAO_PALAVRA = Regex("[^a-z0-9]+")
private val NAO_ABREVIADO = Regex("(?<![\\p{L}\\d])ñ(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
private val GORDURA_VEGETAL = Regex("\\b(?:[oó]leos?|gorduras?)\\s+vegeta(?:l|is)\\b", RegexOption.IGNORE_CASE)

private val RECUSAS = setOf(
    "nao", "nem", "nunca", "nada", "menos", "exceto",
    "tira", "tirar", "tire", "tirando", "retira", "retirar", "retire", "retirando",
    "remove", "remover", "remova", "removendo", "dispenso", "dispensar",
    "evito", "evitar", "evita", "evitando", "odeio", "detesto",
)
/** Só estes "sem X" são característica de produto; qualquer outro ("sem cebola") é recusa. */
private val SEM_PERMITIDO = setOf("gluten", "lactose", "acucar", "acucares", "alcool", "gas")

private val ALIMENTAR_PALAVRA = Regex("\\b(?:vegetarian[oa]s?|vegeta(?:l|is)|vegan[oa]s?|integra(?:l|is))\\b")
private val ALIMENTAR_SEM = Regex("\\bsem\\s+(?:gluten|lactose|acucar(?:es)?)\\b")

private val FALA_DE_ALGUEM = Regex("\\b(?:sou|somos|virei|estou|to|tou|e|eh|minh\\w*|meus?|noss\\w*|ele|ela|tenho|temos|como|comer|posso|pode|filh\\w*|espos\\w*|marido|mulher|amig\\w*|gravidas?|gestantes?|bebes?|criancas?)\\b")

/** O que ele procura, sem "quero" e "tem". Vazio: não sobrou nada para procurar. */
fun oQueProcura(escrito: String): String = recognizedQuery(escrito, PALAVRAS_DE_APOIO)

/** "Quero duas marmitas" e "2 marmitas": ele disse quantas, e a busca não anota quantidade. */
fun dizQuantas(escrito: String): Boolean = escrito.any(Char::isDigit) || comecaComQuantas(escrito)

/** O número vem na frente: em "coca 2 l" ele é do produto. */
fun comecaComQuantas(escrito: String): Boolean = oQueProcura(escrito).substringBefore(' ').let { it in POR_EXTENSO || VEZES.matches(it) }

/** [oQueProcura] com as letras dele: "Arroz e feijão", e não "arroz feijao". */
fun comoEscreveu(escrito: String): String {
    val procurado = oQueProcura(escrito).split(' ').toSet()
    val ditas = escrito.trim().split(Regex("\\s+"))
    val dele = ditas.indices.filter { i -> normalizar(ditas[i]).split(NAO_PALAVRA).any { it.isNotEmpty() && it in procurado } }
    if (dele.isEmpty()) return oQueProcura(escrito)
    return ditas.subList(dele.first(), dele.last() + 1).joinToString(" ").trim { !it.isLetterOrDigit() }
}

/** Há algo para achar agora? Sem nada à venda, convidar a escrever seria promessa falsa. */
fun temOQueProcurar(loja: LojaNoTurno): Boolean = Listas(loja.casa).itensAVenda(Montagem()).isNotEmpty()

/** "Tem opção vegetariana?" procura; "sou vegetariana" conta da pessoa. "Sem glúten" fica no caminho sério. */
fun procuraCaracteristica(escrito: String): Boolean = oQueProcura(escrito).let {
    ALIMENTAR_PALAVRA.containsMatchIn(it) && it.split(' ').size <= MAX_PALAVRAS_TALVEZ && !FALA_DE_ALGUEM.containsMatchIn(normalizar(escrito)) && !temRecusa(escrito)
}

/** Alergia, saúde, recado, lista colada, outro dia e promoção já têm resposta própria: nada disso vira busca. */
fun podeProcurar(escrito: String, loja: LojaNoTurno): Boolean {
    val dito = nomeSimples(escrito)
    if (temRecusa(escrito) || riscado(escrito) || colouALista(escrito, loja)) return false
    if (procuraCaracteristica(escrito)) return true
    return !contaSaudeOuRestricao(dito) && !temParaOPapel(escrito, loja) && !falaDeOutraHora(dito, loja) && !falaDeOutroDia(escrito) && !falaDePromocao(dito, loja)
}

internal fun ehBuscaAlimentar(procurado: String): Boolean =
    ALIMENTAR_PALAVRA.containsMatchIn(procurado) || ALIMENTAR_SEM.containsMatchIn(procurado)

/** Quebra `sabor:<itemId>:<opcaoDaEtapaId>` em `(itemId, opcaoDaEtapaId)`. */
internal fun parseSabor(token: String): Pair<String, String>? {
    if (!token.startsWith("sabor:")) return null
    val resto = token.removePrefix("sabor:")
    val sep = resto.indexOf(':')
    if (sep <= 0 || sep >= resto.lastIndex) return null
    return resto.substring(0, sep) to resto.substring(sep + 1)
}

internal fun procurar(m: Montagem, escrito: String, casa: CasaNoTurno, listas: Listas): ResultadoDaBusca? {
    if (escrito.length > MAX_QUERY_LETTERS || temRecusa(escrito)) return null
    val procurado = recognizedQuery(escrito, PALAVRAS_DE_APOIO)
    if (procurado.isEmpty() || procurado.none { it.isLetter() }) return null
    if (soQuantidade(procurado)) return null
    val pedido = semAQuantidade(procurado, casa.cardapio)

    val aVenda = listas.itensAVenda(m).filter { m.maiorDeIdade != false || !it.item.alcool }
    val entradasAVenda = montarEntradasAVenda(m, casa.cardapio, listas, aVenda)
    val porIdAVenda = entradasAVenda.associateBy { it.id }
    val achado = findByName(pedido, entradasAVenda, PALAVRAS_DE_APOIO, PALAVRAS_DE_DETALHE, EQUIVALENTES, PALAVRAS_DE_DETALHE)

    if (achado !is NameMatch.None && achado !is NameMatch.Maybe) {
        val tokens = deduplicar(idsDe(achado), achado, pedido, porIdAVenda)
        if (tokens.isNotEmpty()) {
            return ResultadoDaBusca.Lista(tokens, tipoDe(achado, tokens, pedido, porIdAVenda), pedido)
        }
    }

    val emFalta = procurarEmFalta(m, pedido, pedido, casa, listas, aVenda, porIdAVenda.keys)
    if (emFalta != null) return emFalta

    // "Hambúrguer vegano" não vira "É um desses?" com o de carne: característica, só o que a casa escreveu.
    if (achado is NameMatch.Maybe && !ehBuscaAlimentar(pedido) && pedido.split(' ').size <= MAX_PALAVRAS_TALVEZ) {
        val tokens = deduplicar(achado.ids, achado, pedido, porIdAVenda)
        if (tokens.isNotEmpty()) return ResultadoDaBusca.Lista(tokens, TipoDeAchado.TALVEZ, pedido)
    }
    return null
}

/** "Quero 2 latas": quantidade e embalagem, sem dizer de quê. "2 litros" é medida e pode ser procurada. */
private fun soQuantidade(procurado: String): Boolean = procurado.split(' ').let { palavras ->
    (palavras.first().all(Char::isDigit) || palavras.first() in POR_EXTENSO) && palavras.drop(1).all { it in PALAVRAS_DE_DETALHE && it !in MEDIDAS }
}

private val VEZES = Regex("\\d{1,2}x?")
private val POR_EXTENSO = mapOf(
    "dois" to "2", "duas" to "2", "tres" to "3", "quatro" to "4", "cinco" to "5", "seis" to "6", "sete" to "7", "oito" to "8", "nove" to "9", "dez" to "10",
)

/** "3 esfirras" e "duas cocas" procuram esfirra e coca. "2 litros" é medida, e "4 queijos" fica, do jeito que a casa escreve no nome. */
private fun semAQuantidade(procurado: String, c: CardapioDaCasa): String {
    val palavras = procurado.split(' ')
    val depois = palavras.getOrNull(1) ?: return procurado
    val numero = POR_EXTENSO[palavras[0]] ?: palavras[0].takeIf(VEZES::matches) ?: return procurado
    if (depois in MEDIDAS || depois[0].isDigit()) return procurado
    val nomes = (c.itens.map { it.nome } + c.lista.map { it.nome }).map { " " + NAO_PALAVRA.replace(normalizar(it), " ").trim() }
    val formas = listOf(palavras[0], numero) + POR_EXTENSO.filterValues { it == numero }.keys
    val daCasa = formas.firstOrNull { f -> nomes.any { " $f ${depois.removeSuffix("s")}" in it } }
    return (listOfNotNull(daCasa) + palavras.drop(1)).joinToString(" ")
}

/** O adicional que ele pode não pôr não faz o prato ser vegano: "Maionese vegana" no hambúrguer de carne vale só como "maionese". */
private fun textoDaOpcao(nome: String, etapa: Etapa): String =
    if ((etapa.limitePorTamanho.values + etapa.limite).all { it.min > 0 }) nome else ALIMENTAR_PALAVRA.replace(normalizar(nome), " ")

private fun normalizar(texto: String): String =
    ACENTOS.replace(Normalizer.normalize(texto, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

private fun temRecusa(escrito: String): Boolean {
    if (NAO_ABREVIADO.containsMatchIn(escrito)) return true
    val norm = normalizar(escrito)
    if (ALERGIA_DITA.containsMatchIn(norm)) return true
    val palavras = norm.split(NAO_PALAVRA).filter { it.isNotEmpty() }
    if (palavras.any { it in RECUSAS }) return true
    for (i in palavras.indices) {
        if (palavras[i] == "sem" && palavras.getOrNull(i + 1) !in SEM_PERMITIDO) return true
    }
    return false
}

private fun semGorduraVegetal(descricao: String): String = GORDURA_VEGETAL.replace(descricao, " ")

private fun montarEntradasAVenda(
    m: Montagem,
    c: CardapioDaCasa,
    listas: Listas,
    aVenda: List<ItemAVenda>,
): List<NameEntry> {
    val categorias = c.categorias.associateBy { it.id }
    val saida = ArrayList<NameEntry>()
    for (itemAVenda in aVenda) {
        val item = itemAVenda.item
        val grupo = categorias[item.categoriaId]?.nome.orEmpty()
        val desc = semGorduraVegetal(item.descricao).trim()
        val extras = buildList {
            if (desc.isNotEmpty()) add(desc)
            item.retiraveis.forEach { add(it.nome) }
            listas.escolhasDisponiveis(m, itemAVenda)
                .forEach { op -> add(textoDaOpcao(op.nome, itemAVenda.etapas.first { it.etapa.id == op.opcao.etapaId }.etapa)) }
        }
        saida += NameEntry("item:${item.id}", item.nome, grupo, extras)
        for (sabor in listas.saboresDisponiveis(m, itemAVenda)) {
            saida += NameEntry("sabor:${item.id}:${sabor.id}", sabor.nome, item.nome, sabor.casa.retiraveis.map { it.nome })
        }
    }
    return saida
}

private fun idsDe(match: NameMatch): List<String> = when (match) {
    is NameMatch.Clear -> listOf(match.id)
    is NameMatch.Several -> match.ids
    is NameMatch.Maybe -> match.ids
    is NameMatch.Type -> match.ids
    is NameMatch.Related -> match.ids
    NameMatch.None -> emptyList()
}

private fun nomeCasou(escrito: String, entry: NameEntry): NameMatch =
    findByName(escrito, listOf(NameEntry(entry.id, entry.name, "", emptyList())), PALAVRAS_DE_APOIO, PALAVRAS_DE_DETALHE, EQUIVALENTES, PALAVRAS_DE_DETALHE)

/** Quando item e sabor do mesmo item aparecem juntos, esconde os sabores se o próprio nome do item casou. */
private fun deduplicar(ids: List<String>, match: NameMatch, escrito: String, porId: Map<String, NameEntry>): List<String> {
    val distintos = ids.distinct()
    val itensComNomeCasado = HashSet<String>()
    val itensPresentes = distintos.filter { it.startsWith("item:") }.map { it.removePrefix("item:") }.toSet()
    val saboresPorItem = distintos.mapNotNull(::parseSabor).map { it.first }.toSet()
    for (itemId in itensPresentes.intersect(saboresPorItem)) {
        val entry = porId["item:$itemId"] ?: continue
        val res = nomeCasou(escrito, entry)
        if (res is NameMatch.Clear || (match is NameMatch.Maybe && res is NameMatch.Maybe)) {
            itensComNomeCasado += itemId
        }
    }
    if (itensComNomeCasado.isEmpty()) return distintos
    return distintos.filterNot { token -> parseSabor(token)?.first in itensComNomeCasado }
}

private fun tipoDe(match: NameMatch, tokens: List<String>, escrito: String, porId: Map<String, NameEntry>): TipoDeAchado = when (match) {
    is NameMatch.Clear -> if (match.exact) TipoDeAchado.EXATO else TipoDeAchado.QUIS_DIZER
    is NameMatch.Maybe -> TipoDeAchado.TALVEZ
    is NameMatch.Type -> {
        // Quando a categoria tem o mesmo nome do único item ("Marmitas" / "Marmita"), trata como acerto no nome.
        val unico = tokens.singleOrNull()?.let { porId[it] }?.let { nomeCasou(escrito, it) }
        if (unico is NameMatch.Clear) {
            if (unico.exact) TipoDeAchado.EXATO else TipoDeAchado.QUIS_DIZER
        } else {
            TipoDeAchado.VARIOS
        }
    }
    is NameMatch.Several, is NameMatch.Related, NameMatch.None -> TipoDeAchado.VARIOS
}

// ---- Em falta

private data class Ligado(
    val entry: NameEntry,
    val item: Item,
    val acabou: Boolean,
    val nomeNoAviso: String,
    val ehSabor: Boolean = false,
)

private fun procurarEmFalta(
    m: Montagem,
    escrito: String,
    procurado: String,
    casa: CasaNoTurno,
    listas: Listas,
    aVenda: List<ItemAVenda>,
    idsAVenda: Set<String>,
): ResultadoDaBusca? {
    val ligados = montarLigados(m, casa, listas)
    if (ligados.isEmpty()) return null
    val porId = ligados.associateBy { it.entry.id }
    val porEntry = ligados.associate { it.entry.id to it.entry }
    val achado = findByName(escrito, ligados.map { it.entry }, PALAVRAS_DE_APOIO, PALAVRAS_DE_DETALHE, EQUIVALENTES, PALAVRAS_DE_DETALHE)

    val candidatos = when (achado) {
        is NameMatch.Clear -> listOf(achado.id)
        is NameMatch.Several -> deduplicar(achado.ids, achado, escrito, porEntry)
        is NameMatch.Type -> {
            val dedup = deduplicar(achado.ids, achado, escrito, porEntry)
            dedup.takeIf { it.isNotEmpty() && it.all { id -> porEntry[id]?.let { e -> nomeCasou(escrito, e) } is NameMatch.Clear } }
                ?: return null
        }
        else -> return null
    }

    val faltando = candidatos.filter { it !in idsAVenda }.mapNotNull { porId[it] }
    if (faltando.isEmpty()) return null

    val avisos = faltando.map { l ->
        val nome = limpo(l.nomeNoAviso)
        if (l.acabou) "*$nome* acabou por hoje." else "*$nome* não está disponível agora."
    }.distinct()

    val parecidos = parecidosAVenda(m, listas, aVenda, faltando)
    return if (parecidos.isEmpty()) {
        ResultadoDaBusca.EmFalta(avisos)
    } else {
        ResultadoDaBusca.Lista(parecidos, TipoDeAchado.NO_LUGAR, procurado, avisos)
    }
}

private fun montarLigados(m: Montagem, casa: CasaNoTurno, listas: Listas): List<Ligado> {
    val c = casa.cardapio
    val hoje = casa.momento.dia
    val cardapios = c.cardapios.filter { it.ativo }.sortedBy { it.ordem }
    val categoriasPorCardapio = c.categorias.filter { it.ativa }
        .sortedWith(compareBy<Categoria> { it.ordem }.thenBy { it.id })
        .groupBy { it.cardapioId }
    val itensPorCategoria = c.itens.filter { it.ativo }
        .sortedWith(compareBy<Item> { it.ordem }.thenBy { it.nome.lowercase(Locale.ROOT) }.thenBy { it.id })
        .groupBy { it.categoriaId }
    val etapasPorItem = c.etapas.filter { it.ativa }
        .sortedWith(compareBy<Etapa> { it.tipo != TipoEtapa.TAMANHO }.thenBy { it.ordem }.thenBy { it.id })
        .groupBy { it.itemId }
    val opcoesPorEtapa = c.opcoes.filter { it.ativa }
        .sortedWith(compareBy<OpcaoDaEtapa> { it.ordem }.thenBy { it.id })
        .groupBy { it.etapaId }
    val daCasaPorId = c.lista.associateBy { it.id }

    val saida = ArrayList<Ligado>()
    for (cardapio in cardapios) {
        for (categoria in categoriasPorCardapio[cardapio.id].orEmpty()) {
            for (item in itensPorCategoria[categoria.id].orEmpty()) {
                if (m.maiorDeIdade == false && item.alcool) continue
                val sit = situacao(c, item.id, hoje)
                if (sit is Situacao.Sumiu && (sit.motivo == MotivoSumiu.DESLIGADO || sit.motivo == MotivoSumiu.SEM_PRECO)) continue
                val etapas = etapasPorItem[item.id].orEmpty()
                if (semPrecoCadastrado(item, etapas, opcoesPorEtapa)) continue

                val acabouItem = sit is Situacao.Sumiu && sit.motivo == MotivoSumiu.ACABOU
                val cat = listas.categoriaADizer(item)
                val nomeItem = if (cat == null) limpo(item.nome) else "${limpo(item.nome)} ($cat)"
                val desc = semGorduraVegetal(item.descricao).trim()
                val escolhas = etapas.filter { it.tipo == TipoEtapa.ESCOLHA }.flatMap { etapa ->
                    opcoesPorEtapa[etapa.id].orEmpty().mapNotNull { daCasaPorId[it.opcaoDaCasaId] }
                        .filter { m.maiorDeIdade != false || !it.alcool }
                        .map { textoDaOpcao(it.nome, etapa) }
                }
                val extras = buildList {
                    if (desc.isNotEmpty()) add(desc)
                    item.retiraveis.forEach { add(it.nome) }
                    addAll(escolhas)
                }
                saida += Ligado(NameEntry("item:${item.id}", item.nome, categoria.nome, extras), item, acabouItem, nomeItem)

                for (etapa in etapas.filter { it.tipo == TipoEtapa.SABORES }) {
                    for (op in opcoesPorEtapa[etapa.id].orEmpty()) {
                        val daCasa = daCasaPorId[op.opcaoDaCasaId] ?: continue
                        if (m.maiorDeIdade == false && daCasa.alcool) continue
                        if (item.ondeFicaOPreco == OndeFicaOPreco.SABORES &&
                            (op.precoCents ?: 0L) <= 0L && op.precoPorTamanho.values.none { it > 0L }
                        ) {
                            continue
                        }
                        val acabouSabor = acabouItem || daCasa.acabou?.valeEm(hoje) == true
                        val nomeSabor = "$nomeItem, sabor ${limpo(daCasa.nome)}"
                        saida += Ligado(
                            NameEntry("sabor:${item.id}:${op.id}", daCasa.nome, item.nome, daCasa.retiraveis.map { it.nome }),
                            item,
                            acabouSabor,
                            nomeSabor,
                            ehSabor = true,
                        )
                    }
                }
            }
        }
    }
    return saida
}

/** Rascunho sem preço não entra como "em falta", mesmo quando também está fora do dia ou acabou. */
private fun semPrecoCadastrado(item: Item, etapas: List<Etapa>, opcoesPorEtapa: Map<String, List<OpcaoDaEtapa>>): Boolean = when (item.ondeFicaOPreco) {
    OndeFicaOPreco.ITEM -> item.faltaOPreco(etapas) { id -> opcoesPorEtapa[id].orEmpty() }
    OndeFicaOPreco.TAMANHO -> etapas.filter { it.tipo == TipoEtapa.TAMANHO }
        .flatMap { opcoesPorEtapa[it.id].orEmpty() }.none { (it.precoCents ?: 0L) > 0L }
    OndeFicaOPreco.SABORES -> etapas.filter { it.tipo == TipoEtapa.SABORES }
        .flatMap { opcoesPorEtapa[it.id].orEmpty() }.none { (it.precoCents ?: 0L) > 0L || it.precoPorTamanho.values.any { p -> p > 0L } }
}

private fun parecidosAVenda(m: Montagem, listas: Listas, aVenda: List<ItemAVenda>, faltando: List<Ligado>): List<String> {
    val parecidos = LinkedHashSet<String>()
    val aVendaPorId = aVenda.associateBy { it.item.id }
    for (falta in faltando) {
        if (falta.ehSabor) {
            val itemVivo = aVendaPorId[falta.item.id]
            if (itemVivo != null) {
                for (sabor in listas.saboresDisponiveis(m, itemVivo)) {
                    parecidos += "sabor:${itemVivo.item.id}:${sabor.id}"
                    if (parecidos.size >= MAX_PARECIDOS) return parecidos.toList()
                }
                continue
            }
        }
        for (outro in aVenda) {
            if (outro.item.categoriaId == falta.item.categoriaId) {
                parecidos += "item:${outro.item.id}"
                if (parecidos.size >= MAX_PARECIDOS) return parecidos.toList()
            }
        }
    }
    return parecidos.toList()
}
