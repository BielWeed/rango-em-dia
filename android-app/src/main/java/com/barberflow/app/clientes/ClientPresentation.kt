package com.barberflow.app.clientes

import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_NAME
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.data.ClientEntity
import java.text.Collator
import java.text.Normalizer
import java.time.ZoneId
import java.util.Locale

private val CLIENT_LOCALE_PT_BR: Locale = Locale.forLanguageTag("pt-BR")
private val COMBINING_DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
internal val SEARCH_WHITESPACE = Regex("[\\s\\u0085\\u00A0\\u2007\\u202F]+")

private fun isInvisibleFormatMark(ch: Char, preserveZwj: Boolean): Boolean =
    ch == '\u00AD' ||
        ch == '\u061C' ||
        ch == '\u200B' ||
        ch == '\u200C' ||
        (!preserveZwj && ch == '\u200D') ||
        ch == '\u200E' ||
        ch == '\u200F' ||
        ch in '\u202A'..'\u202E' ||
        ch == '\u2060' ||
        ch == '\u2063' ||
        ch in '\u2066'..'\u2069' ||
        ch == '\uFEFF'

/**
 * Remove marcas invisíveis e controles bidi (`\u00AD`, `\u061C`, `\u200B-\u200F`, `\u202A-\u202E`,
 * `\u2060`, `\u2063`, `\u2066-\u2069`, `\uFEFF`). Por padrão remove também ZWJ (`\u200D`, adequado
 * para telefones); passe [preserveZwj] = true para preservar emojis compostos em nomes.
 */
internal fun stripInvisibleFormatMarks(raw: String, preserveZwj: Boolean = false): String {
    var firstBad = -1
    for (i in 0 until raw.length) {
        if (isInvisibleFormatMark(raw[i], preserveZwj)) {
            firstBad = i
            break
        }
    }
    if (firstBad < 0) return raw
    return buildString(raw.length - 1) {
        append(raw, 0, firstBad)
        for (i in firstBad + 1 until raw.length) {
            val ch = raw[i]
            if (!isInvisibleFormatMark(ch, preserveZwj)) append(ch)
        }
    }
}

private fun isDisallowedControlChar(ch: Char): Boolean =
    ch <= '\u0008' || ch in '\u000E'..'\u001F' || ch in '\u007F'..'\u0084' || ch in '\u0086'..'\u009F'

/**
 * Remove caracteres de controle C0/DEL/C1 (exceto `\t`, `\n`, `\u000B`, `\u000C`, `\r`, `\u0085`)
 * e marcas invisíveis/bidi, delegando as marcas para [stripInvisibleFormatMarks]. Com
 * [preserveZwj] = true (padrão), preserva emojis compostos por ZWJ em nomes.
 */
internal fun stripControlAndInvisibleMarks(raw: String, preserveZwj: Boolean = true): String {
    val withoutInvisible = stripInvisibleFormatMarks(raw, preserveZwj = preserveZwj)
    var firstBad = -1
    for (i in 0 until withoutInvisible.length) {
        if (isDisallowedControlChar(withoutInvisible[i])) {
            firstBad = i
            break
        }
    }
    if (firstBad < 0) return withoutInvisible
    return buildString(withoutInvisible.length - 1) {
        append(withoutInvisible, 0, firstBad)
        for (i in firstBad + 1 until withoutInvisible.length) {
            val ch = withoutInvisible[i]
            if (!isDisallowedControlChar(ch)) append(ch)
        }
    }
}

/** Remove controles, marcas invisíveis/bidi, acentos, espaços extras e diferenças de maiúsculas para busca em pt-BR. */
internal fun normalizeSearchText(value: String): String {
    val clean = stripControlAndInvisibleMarks(value, preserveZwj = true)
    val collapsed = SEARCH_WHITESPACE.replace(clean, " ").trim()
    val decomposed = Normalizer.normalize(collapsed, Normalizer.Form.NFD)
    val stripped = COMBINING_DIACRITICS.replace(decomposed, "")
    return SEARCH_WHITESPACE.replace(stripped, " ").trim().lowercase(CLIENT_LOCALE_PT_BR)
}

/** Mantém apenas dígitos ASCII (0-9). */
internal fun digitsOnly(value: String): String = buildString(value.length) {
    for (ch in value) {
        if (ch in '0'..'9') append(ch)
    }
}

internal const val MIN_PHONE_DIGITS = 8
internal const val MAX_PHONE_DIGITS = 15

/**
 * Valida o telefone do cliente: vazio continua permitido; se preenchido, não aceita letras
 * e exige de 8 a 15 dígitos (0-9). Quando começa explicitamente com `+55`, exige DDD
 * brasileiro (12–13 dígitos contando o `55`, ou 13–14 dígitos com `0` antes do DDD).
 */
internal fun isValidClientPhone(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return true
    if (trimmed.any { it.isLetter() }) return false
    val digits = digitsOnly(trimmed)
    if (startsWithExplicitBrazilDdi(trimmed, digits)) {
        return hasValidExplicitBrazilDdiDigits(digits)
    }
    return digits.length in MIN_PHONE_DIGITS..MAX_PHONE_DIGITS
}

/** Texto de erro do campo Telefone: com +55 sem DDD, diz o que falta em vez de falar em quantidade de dígitos. */
internal fun clientPhoneErrorText(raw: String): String {
    val trimmed = raw.trim()
    val digits = digitsOnly(trimmed)
    return if (trimmed.none { it.isLetter() } && startsWithExplicitBrazilDdi(trimmed, digits) && !hasValidExplicitBrazilDdiDigits(digits)) {
        "Com +55, coloque o DDD: por exemplo +55 34 99999-9999."
    } else {
        "Informe de 8 a 15 dígitos, sem letras, ou deixe em branco."
    }
}

/** Remove o DDI brasileiro `55` quando o número tem 12 ou 13 dígitos começando com `55` (mesma regra de [formatPhone]). */
internal fun stripBrazilDdi(digits: String): String = when {
    (digits.length == 12 || digits.length == 13) && digits.startsWith("55") -> digits.drop(2)
    else -> digits
}

/** Extrai apenas os dígitos ASCII do telefone, removendo o DDI brasileiro `55` quando aplicável. */
internal fun normalizedPhoneDigits(raw: String): String = stripBrazilDdi(digitsOnly(raw))

private fun isBrazilianDdd(digits: String, startIndex: Int = 0): Boolean =
    digits.length >= startIndex + 2 &&
        digits[startIndex] in '1'..'9' &&
        digits[startIndex + 1] in '1'..'9'

private fun isBrazilianMobileStart(ch: Char): Boolean = ch in '6'..'9'

private fun isForeignPhone(trimmed: String, digits: String): Boolean =
    trimmed.startsWith("+") && !digits.startsWith("55")

private fun startsWithExplicitBrazilDdi(trimmed: String, digits: String): Boolean =
    trimmed.startsWith("+") &&
        digits.startsWith("55") &&
        trimmed.drop(1).trimStart().startsWith("55")

/**
 * Com `+55` explícito o DDD é obrigatório (12–13 dígitos contando o `55`, ou 13–14 dígitos com
 * `0` de tronco antes do DDD), evitando ler o DDI `55` como DDD 55.
 */
private fun hasValidExplicitBrazilDdiDigits(digits: String): Boolean = when {
    !digits.startsWith("55") -> false
    digits.length in 12..13 && isBrazilianDdd(digits, startIndex = 2) -> true
    digits.length in 13..14 && digits.startsWith("550") && isBrazilianDdd(digits, startIndex = 3) -> true
    else -> false
}

private fun stripComparisonBrazilDdi(
    trimmed: String,
    digits: String,
    stripExplicitPlus55: Boolean,
): String = when {
    stripExplicitPlus55 && startsWithExplicitBrazilDdi(trimmed, digits) -> digits.drop(2)
    (digits.length == 12 || digits.length == 13) && digits.startsWith("55") -> digits.drop(2)
    digits.length == 14 && digits.startsWith("550") && isBrazilianDdd(digits, startIndex = 3) -> digits.drop(2)
    (digits.length == 14 || digits.length == 15) && digits.startsWith("0055") && isBrazilianDdd(digits, startIndex = 4) -> digits.drop(4)
    (digits.length == 15 || digits.length == 16) && digits.startsWith("00550") && isBrazilianDdd(digits, startIndex = 5) -> digits.drop(4)
    else -> digits
}

/**
 * Remove `0` + código de operadora de 2 dígitos (`[1-9][0-9]`) quando o que sobra é um número
 * brasileiro completo (DDD válido + 8 ou 9 dígitos). Nunca toca `00...` (DDI internacional),
 * `0800...` nem números curtos ou sem DDD.
 */
private fun stripComparisonCarrierCode(digits: String): String =
    if ((digits.length == 13 || digits.length == 14) &&
        digits.startsWith("0") &&
        digits[1] in '1'..'9' &&
        isBrazilianDdd(digits, startIndex = 3)
    ) {
        digits.drop(3)
    } else {
        digits
    }

private fun stripComparisonTrunkZero(digits: String, allowPartialPrefix: Boolean): String {
    if (!digits.startsWith("0")) return digits
    val validLength = if (allowPartialPrefix) {
        digits.length in 3..12
    } else {
        digits.length == 11 || digits.length == 12
    }
    return if (validLength && isBrazilianDdd(digits, startIndex = 1)) {
        digits.drop(1)
    } else {
        digits
    }
}

private fun normalizeBrazilianMobileNinthDigit(digits: String): String = when {
    digits.length == 10 && isBrazilianDdd(digits) && isBrazilianMobileStart(digits[2]) ->
        digits.substring(0, 2) + "9" + digits.substring(2)
    digits.length == 8 && isBrazilianMobileStart(digits[0]) ->
        "9" + digits
    else -> digits
}

private fun stripMobileNinthDigitForSearch(canonicalPhoneKey: String): String? =
    if (canonicalPhoneKey.length == 11 &&
        isBrazilianDdd(canonicalPhoneKey) &&
        canonicalPhoneKey[2] == '9' &&
        isBrazilianMobileStart(canonicalPhoneKey[3])
    ) {
        canonicalPhoneKey.substring(0, 2) + canonicalPhoneKey.substring(3)
    } else {
        null
    }

private fun hasBrazilianDddAndSubscriber(key: String): Boolean =
    (key.length == 10 || key.length == 11) && isBrazilianDdd(key)

private fun isBrazilianSubscriberOnly(key: String): Boolean =
    key.length == 8 || key.length == 9

private fun brazilianKeysMatchWithOptionalDdd(first: String, second: String): Boolean {
    if (first == second) return true
    return when {
        hasBrazilianDddAndSubscriber(first) && isBrazilianSubscriberOnly(second) ->
            first.substring(2) == second
        hasBrazilianDddAndSubscriber(second) && isBrazilianSubscriberOnly(first) ->
            second.substring(2) == first
        else -> false
    }
}

/** Remove pausa/ramal a partir da primeira vírgula ou ponto e vírgula, só para comparação/busca. */
private fun trimForComparison(raw: String): String {
    val cut = raw.indexOfFirst { it == ',' || it == ';' }
    return (if (cut >= 0) raw.substring(0, cut) else raw).trim()
}

/**
 * Chave de comparação de telefone usada apenas para aviso de duplicidade e busca na tela
 * (não altera o texto salvo no banco nem [normalizedPhoneDigits]).
 *
 * Corta pausa/ramal no primeiro `,` ou `;` antes de extrair dígitos. Para números brasileiros:
 * remove DDI `55` (12–13 dígitos, 14 dígitos com `550` + DDD, `0055` seguido de DDD válido +
 * 8 ou 9 dígitos — com ou sem zero de tronco — ou busca começando com `+55` quando
 * [stripExplicitPlus55] é verdadeiro), remove `0` + operadora de 2 dígitos quando sobra um
 * número brasileiro completo (DDD válido + 8 ou 9 dígitos), remove o zero de tronco antes do
 * DDD e trata celular de 8 dígitos começando em `6..9` como equivalente a `9` + 8 dígitos.
 */
internal fun phoneComparisonKey(raw: String, stripExplicitPlus55: Boolean = false): String {
    val trimmed = trimForComparison(raw)
    val digits = digitsOnly(trimmed)
    if (digits.isEmpty()) return ""
    if (isForeignPhone(trimmed, digits)) return digits
    if (!stripExplicitPlus55 && startsWithExplicitBrazilDdi(trimmed, digits) && !hasValidExplicitBrazilDdiDigits(digits)) {
        return ""
    }

    val withoutDdi = stripComparisonBrazilDdi(trimmed, digits, stripExplicitPlus55)
    val withoutCarrier = stripComparisonCarrierCode(withoutDdi)
    val withoutTrunkZero = stripComparisonTrunkZero(withoutCarrier, allowPartialPrefix = stripExplicitPlus55)
    return normalizeBrazilianMobileNinthDigit(withoutTrunkZero)
}

/**
 * Compara dois telefones completos para aviso de duplicidade na tela, ignorando máscara, pausa/ramal
 * após `,` ou `;`, DDI 55, zero de tronco e ausência do 9º dígito em celulares, além de comparar
 * número sem DDD (8–9 dígitos) com o final de um número brasileiro com DDD.
 */
internal fun phonesMatchForComparison(firstPhone: String, secondPhone: String): Boolean {
    val firstTrimmed = trimForComparison(firstPhone)
    val secondTrimmed = trimForComparison(secondPhone)
    val firstDigits = digitsOnly(firstTrimmed)
    val secondDigits = digitsOnly(secondTrimmed)
    if (firstDigits.isEmpty() || secondDigits.isEmpty()) return false
    val firstForeign = isForeignPhone(firstTrimmed, firstDigits)
    val secondForeign = isForeignPhone(secondTrimmed, secondDigits)
    if (firstForeign || secondForeign) {
        return firstForeign == secondForeign && firstDigits == secondDigits
    }
    val firstKey = phoneComparisonKey(firstTrimmed)
    val secondKey = phoneComparisonKey(secondTrimmed)
    if (firstKey.isEmpty() || secondKey.isEmpty()) return false
    return brazilianKeysMatchWithOptionalDdd(firstKey, secondKey)
}

/**
 * Compara dígitos do telefone com a busca de dígitos tratando pausa/ramal após `,` ou `;`, DDI
 * brasileiro `55` (inclusive busca parcial começando com `+55`), zero de tronco, celular com/sem
 * 9º dígito e número sem DDD.
 */
internal fun phoneMatchesDigitQuery(phone: String, queryDigits: String): Boolean {
    val trimmedQuery = trimForComparison(queryDigits)
    val rawQueryDigits = digitsOnly(trimmedQuery)
    if (rawQueryDigits.isEmpty()) return false

    val trimmedPhone = trimForComparison(phone)
    val rawPhoneDigits = digitsOnly(trimmedPhone)
    if (rawPhoneDigits.isEmpty()) return false

    val phoneForeign = isForeignPhone(trimmedPhone, rawPhoneDigits)
    val queryForeign = isForeignPhone(trimmedQuery, rawQueryDigits)
    if (phoneForeign || queryForeign) {
        if (phoneForeign && queryForeign) return rawPhoneDigits.contains(rawQueryDigits)
        if (phoneForeign && !trimmedQuery.startsWith("+")) return rawPhoneDigits.contains(rawQueryDigits)
        return false
    }

    val phoneKey = phoneComparisonKey(trimmedPhone)
    if (phoneKey.isEmpty()) {
        if (startsWithExplicitBrazilDdi(trimmedPhone, rawPhoneDigits)) {
            val phoneAfterDdi = rawPhoneDigits.drop(2)
            if (phoneAfterDdi.isEmpty()) return false
            if (startsWithExplicitBrazilDdi(trimmedQuery, rawQueryDigits)) {
                val queryAfterDdi = rawQueryDigits.drop(2)
                return queryAfterDdi.isEmpty() || phoneAfterDdi.startsWith(queryAfterDdi)
            }
            if (!trimmedQuery.startsWith("+")) {
                return phoneAfterDdi.contains(rawQueryDigits)
            }
        }
        return false
    }
    val phoneWithoutNinth = stripMobileNinthDigitForSearch(phoneKey)

    if (startsWithExplicitBrazilDdi(trimmedQuery, rawQueryDigits)) {
        val afterDdi = rawQueryDigits.drop(2)
        if (afterDdi.isEmpty()) {
            return startsWithExplicitBrazilDdi(trimmedPhone, rawPhoneDigits) ||
                stripComparisonBrazilDdi(trimmedPhone, rawPhoneDigits, stripExplicitPlus55 = false) != rawPhoneDigits
        }
        val localPrefix = stripComparisonTrunkZero(afterDdi, allowPartialPrefix = true)
        if (localPrefix.isEmpty()) return false
        val normalizedLocal = normalizeBrazilianMobileNinthDigit(localPrefix)
        if (phoneKey.startsWith(localPrefix) || phoneKey.startsWith(normalizedLocal)) return true
        if (phoneWithoutNinth != null && phoneWithoutNinth.startsWith(localPrefix)) return true
        return brazilianKeysMatchWithOptionalDdd(phoneKey, normalizedLocal)
    }

    if (rawPhoneDigits.contains(rawQueryDigits)) return true
    if (phoneKey.contains(rawQueryDigits)) return true

    val withoutDdi = stripComparisonBrazilDdi(trimmedQuery, rawQueryDigits, stripExplicitPlus55 = false)
    val hadImplicitDdi = withoutDdi != rawQueryDigits
    val withoutCarrier = stripComparisonCarrierCode(withoutDdi)
    val hadCarrierCode = withoutCarrier != withoutDdi
    val withoutTrunkZero = stripComparisonTrunkZero(withoutCarrier, allowPartialPrefix = true)
    val hadTrunkZero = withoutTrunkZero != withoutCarrier
    val queryKey = normalizeBrazilianMobileNinthDigit(withoutTrunkZero)

    if (hadImplicitDdi || hadCarrierCode || hadTrunkZero) {
        if (withoutTrunkZero.isEmpty()) return false
        if (phoneKey.startsWith(withoutTrunkZero) || phoneKey.startsWith(queryKey)) return true
        if (phoneWithoutNinth != null && phoneWithoutNinth.startsWith(withoutTrunkZero)) return true
        return brazilianKeysMatchWithOptionalDdd(phoneKey, queryKey)
    }

    if (phoneKey.contains(queryKey)) return true
    if (phoneWithoutNinth != null && phoneWithoutNinth.startsWith(rawQueryDigits)) return true
    return brazilianKeysMatchWithOptionalDdd(phoneKey, queryKey)
}

/**
 * Procura outro cliente cadastrado com telefone equivalente (ignorando máscara, DDI 55, zero de
 * tronco, ausência do 9º dígito em celulares e comparando número sem DDD com o final do outro).
 * Telefone vazio não compara. Ao editar um cliente, informe [excludeClientId] e [originalPhone]
 * para comparar apenas quando o telefone foi alterado.
 */
internal fun findDuplicateClientByPhone(
    phone: String,
    clients: List<ClientEntity>,
    excludeClientId: String? = null,
    originalPhone: String? = null,
): ClientEntity? {
    if (phoneComparisonKey(phone).isEmpty()) return null
    if (excludeClientId != null && originalPhone != null && phonesMatchForComparison(originalPhone, phone)) {
        return null
    }
    return clients.firstOrNull { candidate ->
        candidate.id != excludeClientId &&
            candidate.anonymizedAt == null &&
            phonesMatchForComparison(candidate.phone, phone)
    }
}

internal fun formatDuplicatePhoneWarning(clientName: String): String =
    "Já existe um cliente com esse telefone: ${clientName.trim()}."

/** Ordena clientes em ordem alfabética pt-BR sem jogar minúsculas nem acentos para o fim da lista. */
internal fun sortClientsForDisplay(clients: List<ClientEntity>): List<ClientEntity> {
    if (clients.size <= 1) return clients
    val collator = Collator.getInstance(CLIENT_LOCALE_PT_BR).apply {
        strength = Collator.SECONDARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }
    return clients.sortedWith { a, b ->
        val nameA = a.name.trim()
        val nameB = b.name.trim()
        val byLocale = collator.compare(nameA, nameB)
        if (byLocale != 0) return@sortedWith byLocale
        val byExactName = nameA.compareTo(nameB)
        if (byExactName != 0) return@sortedWith byExactName
        a.id.compareTo(b.id)
    }
}

/** Filtra clientes por nome ou telefone sem diferenciar acento, maiúscula, máscara, DDI 55, zero de tronco ou 9º dígito. */
internal fun filterClients(clients: List<ClientEntity>, query: String): List<ClientEntity> {
    val trimmed = SEARCH_WHITESPACE.replace(stripControlAndInvisibleMarks(query, preserveZwj = true), " ").trim()
    if (trimmed.isEmpty()) return clients
    val normalizedQuery = normalizeSearchText(trimmed)
    val queryDigits = digitsOnly(trimmed)
    val matchByPhoneDigits = queryDigits.isNotEmpty() && normalizedQuery.none { it.isLetter() }
    return clients.filter { client ->
        normalizeSearchText(client.name).contains(normalizedQuery) ||
            normalizeSearchText(client.phone).contains(normalizedQuery) ||
            (matchByPhoneDigits && phoneMatchesDigitQuery(client.phone, trimmed))
    }
}

/** Formata telefones brasileiros mantendo números estrangeiros ou parciais sem destruir o texto salvo. */
internal fun formatPhone(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.any { it.isLetter() }) return trimmed
    val digits = digitsOnly(trimmed)
    if (trimmed.startsWith("+")) {
        if (!startsWithExplicitBrazilDdi(trimmed, digits) || !hasValidExplicitBrazilDdiDigits(digits)) {
            return trimmed
        }
        val afterDdi = digits.drop(2)
        val local = if (afterDdi.startsWith("0")) afterDdi.drop(1) else afterDdi
        return when (local.length) {
            11 -> "(${local.substring(0, 2)}) ${local.substring(2, 7)}-${local.substring(7)}"
            10 -> "(${local.substring(0, 2)}) ${local.substring(2, 6)}-${local.substring(6)}"
            else -> trimmed
        }
    }
    val local = stripBrazilDdi(digits)
    return when (local.length) {
        11 -> "(${local.substring(0, 2)}) ${local.substring(2, 7)}-${local.substring(7)}"
        10 -> "(${local.substring(0, 2)}) ${local.substring(2, 6)}-${local.substring(6)}"
        9 -> "${local.substring(0, 5)}-${local.substring(5)}"
        8 -> "${local.substring(0, 4)}-${local.substring(4)}"
        else -> trimmed
    }
}

/** Extrai 1 ou 2 iniciais maiúsculas para o avatar circular, ignorando emojis e símbolos por code point. */
internal fun nameInitials(name: String, maxChars: Int = 2): String {
    fun firstLetterOrDigit(part: String): String? {
        var index = 0
        while (index < part.length) {
            val codePoint = Character.codePointAt(part, index)
            if (Character.isLetterOrDigit(codePoint)) {
                return String(Character.toChars(codePoint))
            }
            index += Character.charCount(codePoint)
        }
        return null
    }

    val initials = name.trim()
        .split(SEARCH_WHITESPACE)
        .mapNotNull { firstLetterOrDigit(it) }
    if (initials.isEmpty()) return "?"
    if (maxChars <= 1 || initials.size == 1) {
        return initials.first().uppercase(CLIENT_LOCALE_PT_BR)
    }
    return "${initials.first()}${initials.last()}".uppercase(CLIENT_LOCALE_PT_BR)
}

/** Remove clientes anonimizados (LGPD / comando APAGAR) da listagem. */
internal fun visibleClients(clients: List<ClientEntity>): List<ClientEntity> =
    clients.filter { it.anonymizedAt == null }

/** Formata a data do último pedido como "Último pedido: dd/MM" no fuso da adega, ou "Ainda sem pedido". */
internal fun formatLastOrderLabel(lastOrderAt: Long?, zone: ZoneId): String {
    if (lastOrderAt == null || lastOrderAt <= 0L) return "Ainda sem pedido"
    val date = CashierDay.businessDate(lastOrderAt, zone)
    val day = date.dayOfMonth.toString().padStart(2, '0')
    val month = date.monthValue.toString().padStart(2, '0')
    return "Último pedido: $day/$month"
}

/** Monta o endereço salvo do cliente (endereço + referência + bairro, quando preenchidos). */
internal fun formatClientSavedAddress(
    savedAddress: String?,
    savedReference: String? = null,
    neighborhoodName: String? = null,
): String? {
    val address = savedAddress?.trim().orEmpty()
    if (address.isEmpty()) return null
    val reference = savedReference?.trim().orEmpty()
    val hood = neighborhoodName?.trim().orEmpty()
    val streetAndRef = listOf(address, reference)
        .filter { it.isNotEmpty() }
        .joinToString(" — ")
    return listOf(streetAndRef, hood)
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
}

/**
 * Nome de cada bairro pelo id, para o rótulo do endereço salvo do cliente. O "Outro bairro" (taxa para o resto da
 * cidade) nunca está na tabela de bairros, então o id sintético dele entra aqui; um bairro cadastrado vence.
 */
internal fun neighborhoodLabelsById(neighborhoods: List<NeighborhoodEntity>): Map<String, String> =
    mapOf(CITY_NEIGHBORHOOD_ID to CITY_NEIGHBORHOOD_NAME) + neighborhoods.associate { it.id to it.name }
