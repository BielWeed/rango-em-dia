package com.barberflow.app.conversation

import com.barberflow.app.contatos.stripIgnoredNameProbeCodePoints
import java.text.Normalizer
import java.util.Locale


private val REJECTED_NAME_PREFIXES = listOf(
    "menu", "voltar", "sair", "cancelar", "agendar", "marcar", "remarcar", "horario",
    "quero", "queria", "gostaria", "preciso",
    "oi", "ola", "opa", "eai", "e ai",
    "bom dia", "boa tarde", "boa noite", "tudo bem",
    "obrigado", "obrigada", "valeu",
    "sim", "nao", "ok",
)

private val INTRO_NAME_PHRASES: List<List<String>> = listOf(
    listOf("pode", "me", "chamar", "de"),
    listOf("o", "meu", "nome", "e"),
    listOf("meu", "nome", "e"),
    listOf("eu", "me", "chamo"),
    listOf("eu", "sou", "o"),
    listOf("eu", "sou", "a"),
    listOf("aqui", "e", "o"),
    listOf("aqui", "e", "a"),
    listOf("me", "chamo"),
    listOf("eu", "sou"),
    listOf("sou", "o"),
    listOf("sou", "a"),
    listOf("aqui", "e"),
    listOf("e", "o"),
    listOf("e", "a"),
    listOf("sou"),
)

private fun isEdgeNoiseCodePoint(cp: Int): Boolean {
    if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) return true
    if (cp == '!'.code || cp == '.'.code || cp == ','.code || cp == ';'.code ||
        cp == ':'.code || cp == '~'.code || cp == '*'.code || cp == '_'.code ||
        cp == '-'.code || cp == '\''.code
    ) return true
    if (cp == 0x200D || cp == 0x20E3 || cp in 0xFE00..0xFE0F || cp in 0xE0020..0xE007F) return true
    return when (Character.getType(cp)) {
        Character.OTHER_SYMBOL.toInt(),
        Character.MODIFIER_SYMBOL.toInt(),
        Character.MATH_SYMBOL.toInt(),
        Character.CURRENCY_SYMBOL.toInt(),
        -> true
        else -> false
    }
}

private fun trimEdgeNoise(text: String): String {
    var start = 0
    var end = text.length
    while (start < end) {
        val cp = Character.codePointAt(text, start)
        if (!isEdgeNoiseCodePoint(cp)) break
        start += Character.charCount(cp)
    }
    while (end > start) {
        val cp = Character.codePointBefore(text, end)
        if (!isEdgeNoiseCodePoint(cp)) break
        end -= Character.charCount(cp)
    }
    return text.substring(start, end)
}

private fun stripAccentsLower(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")

private fun stripIntroPhrase(text: String): String {
    val tokens = text.split(" ")
    for (phrase in INTRO_NAME_PHRASES) {
        if (tokens.size < phrase.size) continue
        var matches = true
        for (i in phrase.indices) {
            val rawToken = if (i == phrase.lastIndex) {
                tokens[i].trimEnd { it in ":,-;." }
            } else {
                tokens[i]
            }
            if (stripAccentsLower(rawToken) != phrase[i]) {
                matches = false
                break
            }
        }
        if (matches) {
            return trimEdgeNoise(tokens.drop(phrase.size).joinToString(" "))
                .replace(Regex("\\s+"), " ")
        }
    }
    return text
}

/** O teclado do iPhone troca o apóstrofo reto pelo curvo, e outros mandam o acento solto: os dois são o de "D'Ávila". */
private val APOSTROFO_CURVO = Regex("[\u2018\u2019\u00B4`]")

/** Validates and formats a customer name replied on first WhatsApp contact (2..40 chars, <= 4 words, no digits, >= 1 letter). */
internal fun parseClientName(raw: String): String? {
    if (raw.any { it == '\n' || it == '\r' || it.code < 32 }) return null
    val nfc = Normalizer.normalize(stripIgnoredNameProbeCodePoints(raw), Normalizer.Form.NFC).replace(APOSTROFO_CURVO, "'")
    val trimmed = trimEdgeNoise(nfc)
    if ('?' in trimmed) return null
    val collapsed = trimmed.replace(Regex("\\s+"), " ")
    if (collapsed.isEmpty()) return null
    val cleaned = stripIntroPhrase(collapsed)
    if (cleaned.length !in 2..40) return null
    if (cleaned.none { it.isLetter() } || cleaned.any { it.isDigit() }) return null
    val rawWords = cleaned.split(" ")
    if (rawWords.size > 4) return null
    // Hífen e apóstrofo soltos nas pontas de cada palavra ("-Lucas-", "Ana- Maria") não fazem parte do nome.
    val words = rawWords.map { word -> word.trim { it == '-' || it == '\'' } }
    if (words.any { word -> word.none { it.isLetter() } || !word.all { it.isLetter() || it == '-' || it == '\'' } }) {
        return null
    }
    val joined = words.joinToString(" ")
    if (joined.length !in 2..40) return null
    val normalized = stripAccentsLower(joined).trimStart { !it.isLetter() }
    if (REJECTED_NAME_PREFIXES.any { prefix ->
            normalized == prefix ||
                (normalized.startsWith(prefix) && !normalized[prefix.length].isLetter())
        }
    ) return null
    val locale = Locale.forLanguageTag("pt-BR")
    return words.joinToString(" ") { word ->
        val lower = word.lowercase(locale)
        lower.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
        }
    }
}
