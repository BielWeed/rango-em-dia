package com.barberflow.app.cardapio.nomes

import java.text.Normalizer
import java.util.Locale

/*
 * Compara o que o cliente escreveu com os nomes do cardápio. Kotlin puro, sem nada do app: Adega, Rango, Barber e Salão
 * usam cópias deste arquivo (só a linha do pacote muda). Não sabe de estoque, preço, idade nem horário.
 * Cópia do original da Adega (commit 4f6de040). Regras e casos: NameSimilarityCases.kt.
 */

/** Um item: nome, tipo como a loja escreveu ("Cervejas", "Pastéis") e outros textos (descrição, opções). */
data class NameEntry(
    val id: String,
    val name: String,
    val group: String,
    val extraTexts: List<String> = emptyList(),
)

/** Resultado da busca. As listas vêm na ordem para mostrar. */
sealed interface NameMatch {
    /** Um item só. [exact] falso = houve erro de escrita: vale perguntar "você quis dizer?". */
    data class Clear(val id: String, val exact: Boolean = true) : NameMatch

    /** O nome serve para mais de um. */
    data class Several(val ids: List<String>) : NameMatch

    /** Só lembra: "é uma dessas opções?". No máximo [MAX_MAYBE]. */
    data class Maybe(val ids: List<String>) : NameMatch

    /** O cliente escreveu o tipo; [group] é a categoria que serve de título ou de saída. */
    data class Type(val ids: List<String>, val group: String) : NameMatch

    /** Achou também (ou só) nos outros textos; quem tem a palavra no nome vem primeiro. */
    data class Related(val ids: List<String>) : NameMatch

    data object None : NameMatch
}

const val MAX_QUERY_LETTERS = 60
const val MAX_MAYBE = 5

private const val WITHOUT = "sem"
private val CONNECTORS = setOf(
    "e", "de", "da", "do", "das", "dos", "com", "para", "pra", "pro", "em", "no", "na", "nos", "nas", "a", "o", "as", "os", "ao", "aos",
)
private val NEGATIONS = setOf("nao", "nem", "nunca", "exceto", "livre", WITHOUT)
private val COMBINING_MARKS = Regex("\\p{Mn}+")
private val NOT_WORD = Regex("[^a-z0-9]+")
private val CLAUSE_END = Regex("[.,;:()\\n]|\\bmas\\b")
private val LINK = Regex("://|\\bwww\\.|\\w\\.(com|net|org|br|app|io|me|ly)\\b")
private val AMOUNT = Regex("(\\d+)([a-z]+)")

private enum class Level { NO, DOUBT, CLOSE, STRONG }

/**
 * Procura [text] em [entries]. [ignoredWords] são palavras ou expressões de apoio ("quero", "por favor"); [detailWords] são
 * embalagem e tamanho, que ajudam a escolher mas não atrapalham quando não estão no nome; [equivalents] são grupos de palavras
 * ou expressões que o app declara iguais.
 */
fun findByName(
    text: String,
    entries: List<NameEntry>,
    ignoredWords: Set<String> = emptySet(),
    detailWords: Set<String> = emptySet(),
    equivalents: List<Set<String>> = emptyList(),
): NameMatch {
    val synonyms = Synonyms(equivalents)
    val query = synonyms.apply(recognizedTokens(text, ignoredWords))
    if (query.isEmpty()) return NameMatch.None
    val items = entries.map { Item(it, synonyms) }
    val words = ArrayList<String>()
    val without = ArrayList<String>()
    var i = 0
    while (i < query.size) {
        if (query[i] == WITHOUT) query.getOrNull(++i)?.let(without::add) else words += query[i]
        i++
    }
    // "Sem X" filtra antes de tudo: sem nenhum item escrito assim, nada mais serve (alergia, álcool).
    val allowed = items.filter { item -> without.all(item::saysWithout) }
    if (allowed.isEmpty() || (words.isEmpty() && without.isEmpty())) return NameMatch.None
    if (words.isEmpty()) return single(allowed) ?: NameMatch.Related(allowed.map { it.entry.id })
    val found = Search(allowed, joinSplitWords(words, items), detailWords).run()
    return if (found is NameMatch.Type && without.isNotEmpty() && found.ids.size == 1) NameMatch.Clear(found.ids[0]) else found
}

/** As palavras de [text] que a busca usa; procurar por elas dá o mesmo resultado que procurar pelo texto. Vazio = nada a procurar. */
fun recognizedQuery(text: String, ignoredWords: Set<String> = emptySet()): String =
    recognizedTokens(text, ignoredWords).joinToString(" ")

private fun recognizedTokens(text: String, ignoredWords: Set<String>): List<String> {
    if (text.length > MAX_QUERY_LETTERS || LINK.containsMatchIn(text.lowercase(Locale.ROOT))) return emptyList()
    val ignored = ignoredWords.map(::tokens).filter { it.isNotEmpty() && WITHOUT !in it }.sortedByDescending { it.size }
    var current = tokens(text).filterNot { it in CONNECTORS }
    while (true) {
        val next = ignored.fold(current) { list, phrase -> replacePhrase(list, phrase, null) }
        if (next.size == current.size) return current
        current = next
    }
}

private fun tokens(text: String): List<String> =
    COMBINING_MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
        .split(NOT_WORD).filter { it.isNotEmpty() }

private fun replacePhrase(list: List<String>, phrase: List<String>, replacement: String?): List<String> {
    if (list.size < phrase.size) return list
    val out = ArrayList<String>(list.size)
    var i = 0
    while (i < list.size) {
        if (i + phrase.size <= list.size && phrase.indices.all { same(list[i + it], phrase[it]) }) {
            replacement?.let(out::add)
            i += phrase.size
        } else {
            out += list[i++]
        }
    }
    return out
}

private class Synonyms(groups: List<Set<String>>) {
    private val rules = groups.flatMap { group ->
        // O grupo todo vira a primeira forma; assim o erro de escrita ainda se compara com uma palavra de verdade.
        val phrases = group.map { phrase -> tokens(phrase).filterNot { it in CONNECTORS } }.filter { it.isNotEmpty() }
        val name = phrases.firstOrNull()?.joinToString("").orEmpty()
        phrases.map { it to name }
    }.sortedByDescending { it.first.size }

    fun apply(list: List<String>): List<String> =
        rules.fold(list) { current, (phrase, name) -> replacePhrase(current, phrase, name) }
}

private class Item(val entry: NameEntry, synonyms: Synonyms) {
    private val nameTokens = tokens(entry.name)
    private val sideStart = nameTokens.indexOf("com").let { if (it <= 0) nameTokens.size else it }
    val whole = synonyms.apply(nameTokens.filterNot { it in CONNECTORS })
    val main = positive(synonyms.apply(content(nameTokens.take(sideStart))))
    val side = positive(synonyms.apply(content(nameTokens.drop(sideStart))))
    val topics = synonyms.apply(content(tokens(entry.group)))
    private val clauses = entry.extraTexts.flatMap { text ->
        text.lowercase(Locale.ROOT).split(CLAUSE_END).map { synonyms.apply(content(tokens(it))) }
    }
    private val extras = clauses.flatMap { clause -> clause.takeWhile { it !in NEGATIONS } }.map(::family).toSet()

    fun inExtras(word: String): Boolean = family(word) in extras

    fun saysWithout(word: String): Boolean = (clauses + listOf(whole)).any { clause ->
        clause.indices.any { i ->
            clause[i] == WITHOUT && clause.getOrNull(i + 1)?.let(::family) == family(word) && clause.take(i).none { it in NEGATIONS }
        }
    }

    private fun content(list: List<String>) = list.filterNot { it in CONNECTORS }

    /** No nome, "sem" nega só a palavra seguinte: "Suco sem açúcar" não é açúcar. */
    private fun positive(list: List<String>) = list.filterIndexed { i, word -> word != WITHOUT && list.getOrNull(i - 1) != WITHOUT }
}

/** "heine ken" vira "heineken" quando só o nome colado existe. */
private fun joinSplitWords(words: List<String>, items: List<Item>): List<String> {
    if (words.size < 2) return words
    val known = items.flatMap { it.main + it.side }.map(::family).toSet()
    val out = ArrayList<String>()
    var i = 0
    while (i < words.size) {
        val next = words.getOrNull(i + 1)
        if (next != null && family(words[i] + next) in known && (family(words[i]) !in known || family(next) !in known)) {
            out += words[i] + next
            i += 2
        } else {
            out += words[i++]
        }
    }
    return out
}

private class Search(private val items: List<Item>, words: List<String>, detailWords: Set<String>) {
    private val details = detailWords.flatMap(::tokens).toSet()
    private val optional: List<String>
    private val required: List<String>

    init {
        val (detail, rest) = words.withIndex().partition { (i, word) ->
            word in details || AMOUNT.matchEntire(word)?.let { it.groupValues[2] in details } == true ||
                (word.all(Char::isDigit) && words.getOrNull(i + 1) in details)
        }
        required = (rest.ifEmpty { detail }).map { it.value }
        optional = if (rest.isEmpty()) emptyList() else detail.map { it.value }
    }

    private inner class Hit(val item: Item) {
        val mainLevels = required.map { word -> item.main.best(word) }
        val sideLevels = required.map { word -> item.side.best(word) }
        val inGroup = required.map { word -> item.topics.any { same(word, it) } }
        val levels: List<Level>
        val fits: Boolean
        val details = optional.count { word -> item.main.best(word) == Level.STRONG || item.side.best(word) == Level.STRONG }

        init {
            val names = required.indices.map { maxOf(mainLevels[it], sideLevels[it]) }
            val anchored = names.any { it == Level.STRONG }
            levels = required.mapIndexed { i, word ->
                when {
                    inGroup[i] -> Level.STRONG
                    // Com uma palavra certa no mesmo nome, a outra pode estar mais errada: "Stella Arton".
                    anchored && names[i] < Level.CLOSE && item.main.any { nearEnd(word, it) } -> Level.CLOSE
                    anchored && names[i] == Level.DOUBT -> Level.CLOSE
                    else -> names[i]
                }
            }
            fits = levels.all { it >= Level.CLOSE } && mainLevels.any { it >= Level.DOUBT } &&
                (mainLevels.any { it >= Level.CLOSE })
        }

        val exact get() = levels.all { it == Level.STRONG }
        val related get() = required.indices.all { levels[it] == Level.STRONG || item.inExtras(required[it]) } &&
            required.any { item.inExtras(it) }
        val points get() = levels.sumOf { it.ordinal }
    }

    private val hits = items.map(::Hit)

    fun run(): NameMatch {
        byType(::same)?.let { return it }
        val named = best(hits.filter { it.fits })
        if (named.any { it.exact }) return byName(named)
        byType { word, topic -> level(word, topic) >= Level.CLOSE }?.let { return it }
        if (named.isNotEmpty()) return byName(named)
        val related = hits.filter { it.related }
        if (related.isNotEmpty()) return NameMatch.Related(related.map { it.item.entry.id })
        return maybe()
    }

    private fun byName(named: List<Hit>): NameMatch {
        val whole = named.singleOrNull()?.takeIf { it.item.whole.map(::family) == required.map(::family) }
        val others = if (whole != null) emptyList() else hits.filter { it.related && it !in named }
        val ids = (named + others).map { it.item.entry.id }
        return when {
            others.isNotEmpty() -> NameMatch.Related(ids)
            named.size == 1 -> NameMatch.Clear(ids[0], named[0].exact)
            else -> NameMatch.Several(ids)
        }
    }

    /** Os que têm mais palavras da embalagem no nome e, entre eles, os sem erro de escrita. */
    private fun best(fitting: List<Hit>): List<Hit> {
        val most = fitting.maxOfOrNull { it.details } ?: return emptyList()
        val top = fitting.filter { it.details == most }
        return top.filter { it.exact }.ifEmpty { top }
    }

    /**
     * Uma palavra só, que é assunto de alguma categoria. Categoria de um assunto vem inteira; de vários ("Refrigerantes e
     * Águas"), só os itens com a palavra no nome, ou inteira quando nenhum tem.
     */
    private fun byType(matches: (String, String) -> Boolean): NameMatch? {
        val word = required.singleOrNull() ?: return null
        val groups = items.filter { item -> item.topics.any { matches(word, it) } }.groupBy { it.entry.group }
        if (groups.isEmpty()) return null
        val named = items.filter { item -> item.main.any { same(word, it) } }.toSet()
        val single = groups.filterValues { it[0].topics.size == 1 }
        val chosen = items.filter { item ->
            item in named || item.entry.group in single || groups[item.entry.group]?.none { it in named } == true
        }
        if (single.isEmpty() && chosen.size == 1 && chosen[0] in named) return NameMatch.Clear(chosen[0].entry.id)
        return NameMatch.Type(chosen.map { it.entry.id }, (single.keys.firstOrNull() ?: groups.keys.first()))
    }

    private fun maybe(): NameMatch {
        val near = hits.filter { hit -> hit.levels.any { it >= Level.CLOSE } || hit.levels.all { it >= Level.DOUBT } }
            .sortedByDescending { it.points }.take(MAX_MAYBE)
        return if (near.isEmpty()) NameMatch.None else NameMatch.Maybe(near.map { it.item.entry.id })
    }
}

private fun single(items: List<Item>): NameMatch? = items.singleOrNull()?.let { NameMatch.Clear(it.entry.id) }

/** Melhor acerto de [word] num nome; palavras vizinhas coladas também contam ("cocacola"). */
private fun List<String>.best(word: String): Level {
    val alone = maxOfOrNull { level(word, it) } ?: Level.NO
    return maxOf(alone, zipWithNext { a, b -> level(word, a + b) }.maxOrNull() ?: Level.NO)
}

private fun same(a: String, b: String): Boolean = family(a) == family(b)

private fun level(word: String, target: String): Level {
    if (same(word, target)) return Level.STRONG
    val shorter = minOf(word.length, target.length)
    if (shorter < 4 || word.any(Char::isDigit) || target.any(Char::isDigit)) return Level.NO
    val a = sound(word)
    val b = sound(target)
    if (minOf(a.length, b.length) < 4) return Level.NO
    return when {
        shorter >= 5 && a == b -> Level.CLOSE
        shorter >= 8 && editDistance(family(word), family(target), 2) <= 2 -> Level.CLOSE
        editDistance(a, b, 1) <= 1 -> Level.DOUBT
        else -> Level.NO
    }
}

private fun nearEnd(word: String, target: String): Boolean =
    word.commonPrefixWith(target).length >= 4 && editDistance(word, target, 2) <= 2

/** Tira plural e, com 5+ letras antes dele, o gênero: vegetarianos = vegetariana; pães = pão; pastéis = pastel. */
private fun family(word: String): String {
    val one = singular(word)
    return if (one.length >= 6 && !one.endsWith("ao") && (one.endsWith("a") || one.endsWith("o"))) one.dropLast(1) else one
}

private fun singular(word: String): String {
    if (word.length < 3 || word.any(Char::isDigit)) return word
    return when {
        word.length > 3 && (word.endsWith("oes") || word.endsWith("aes") || word.endsWith("aos")) -> word.dropLast(3) + "ao"
        word.length > 4 && (word.endsWith("eis") || word.endsWith("ais") || word.endsWith("ois")) -> word.dropLast(2) + "l"
        word.length > 4 && word.endsWith("ns") -> word.dropLast(2) + "m"
        word.length > 4 && (word.endsWith("res") || word.endsWith("zes")) -> word.dropLast(2)
        word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
        else -> word
    }
}

/** Como a palavra soa: letras que a pessoa troca ao escrever viram a mesma (serveja, vodca, eineken, amendoin). */
private fun sound(word: String): String {
    val out = StringBuilder()
    val base = singular(word).replace("ph", "f").replace("ch", "x").replace("lh", "li").replace("nh", "ni").replace("h", "")
        .replace("qu", "k")
    base.forEachIndexed { i, c ->
        val next = base.getOrNull(i + 1)
        val letter = when (c) {
            'c' -> if (next == 'e' || next == 'i') 's' else 'k'
            'q' -> 'k'
            'z' -> 's'
            'y' -> 'i'
            'w' -> 'v'
            'm' -> if (next == null || next == 'p' || next == 'b') 'n' else 'm'
            else -> c
        }
        if (out.isEmpty() || out.last() != letter) out.append(letter)
    }
    return out.toString()
}

/** Letras trocadas, a mais, a menos ou invertidas entre [a] e [b]; acima de [limit] devolve `limit + 1`. */
internal fun editDistance(a: String, b: String, limit: Int): Int {
    if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
    var beforeLast = IntArray(0)
    var last = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1)
        row[0] = i
        for (j in 1..b.length) {
            val change = if (a[i - 1] == b[j - 1]) 0 else 1
            row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + change)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) row[j] = minOf(row[j], beforeLast[j - 2] + 1)
        }
        if (row.min() > limit) return limit + 1
        beforeLast = last
        last = row
    }
    return minOf(last[b.length], limit + 1)
}
