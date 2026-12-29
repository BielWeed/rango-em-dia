package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.contatos.isIgnoredNameProbeCodePoint
import com.barberflow.app.conversation.parseClientName
import java.text.Normalizer
import java.util.Locale
import com.barberflow.app.cardapio.ehMenuPrincipal
import com.barberflow.app.cardapio.ehPedidoNoLugarDoNome
import com.barberflow.app.cardapio.numeroSozinho
import com.barberflow.app.cardapio.semMarcaNasPontas

/** Resultado do parser de resposta no passo de troco em dinheiro (`CHANGE`). */
sealed interface CashAnswer {
    data object NoChange : CashAnswer
    data class Amount(val cents: Long) : CashAnswer
    data object Invalid : CashAnswer
}

private val DIACRITICS_REGEX = Regex("\\p{M}+")
private val WHITESPACE_REGEX = Regex("\\s+")

private const val KEYCAP_TEN = "\uD83D\uDD1F"
private val ASCII_DIGITS_REGEX = Regex("^[0-9]+$")
private val KEYCAP_DIGITS_REGEX = Regex("^(?:[0-9][\\uFE0E\\uFE0F]?\\u20E3)+$")

private val CASH_WRAPPER_REGEX = Regex(
    "^(?:(?:troco\\s+)?(?:para|pra|pro)\\s+|(?:uma\\s+)?nota\\s+de\\s+)?(?:r\\$\\s*)?([0-9][0-9.,]*)(?:\\s*reais?)?$",
)
private val WHOLE_OR_COMMA_REGEX = Regex("^(\\d+)(?:,(\\d{1,2}))?$")
private val THOUSANDS_COMMA_REGEX = Regex("^(\\d{1,3}(?:\\.\\d{3})+)(?:,(\\d{1,2}))?$")
private val DOT_DECIMAL_REGEX = Regex("^(\\d+)\\.(\\d{1,2})$")

private val APAGAR_COMMANDS = setOf(
    "apagar",
    "apagar dados",
    "apagar meus dados",
    "excluir meus dados",
)

private val STATUS_COMMANDS = setOf(
    "status",
    "meu pedido",
    "acompanhar pedido",
    "cade meu pedido",
)

/** O robô manda escrever "*meu pedido*": quem cumprimenta, copia o "mande" ou agradece junto pediu a mesma coisa. Só a frase inteira vale. */
private val STATUS_REQUEST = Regex(
    "(?:(?:oi|ola|opa|bom dia|boa tarde|boa noite)[ ,.!]+)?(?:mande |(?:quero |queria )?ver |como (?:esta|ta) )?(?:o )?meu pedido(?:[ ,]+(?:por favor|pfv?))?",
)

private val HUMAN_COMMANDS = setOf(
    "loja",
    "atendente",
    "falar com a loja",
    "falar com atendente",
    "falar com o atendente",
    "falar com a atendente",
    "falar com um atendente",
)

private val MENU_COMMANDS = setOf(
    "0",
    "menu",
    "reiniciar",
)

private val NO_CHANGE_ANSWERS = setOf(
    "1",
    "nao",
    "nao preciso",
    "nao precisa",
    "sem troco",
    "exato",
    "dinheiro exato",
    "valor exato",
    "trocado",
)

private val ADEGA_REJECTED_NAME_PREFIXES = listOf(
    "pedido",
    "pedidos",
    "pedir",
    "cardapio",
    "cerveja",
    "cervejas",
    "bebida",
    "bebidas",
    "status",
    "apagar",
    "loja",
    "atendente",
    "entrega",
    "pix",
    // Comandos e palavras do próprio robô: nunca viram o nome do cliente (porte da caça G do Barber Flow).
    "falar",
    "reiniciar",
    "meu pedido",
    "acompanhar",
    "cade",
    "ver mais",
    "anteriores",
    "inicio",
    "fazer",
    "repetir",
    "confirmar",
    // O que quem quer comer escreve antes de ler a pergunta.
    "pronto",
    "marmita",
    "marmitas",
    "marmitex",
    "pizza",
    "pizzas",
    "hamburguer",
    "lanche",
    "lanches",
    "acai",
    "esfirra",
    "esfirras",
    "pastel",
    "almoco",
    "comida",
    "sushi", "temaki", "yakisoba", "japonesa",
    "salgado", "salgados", "coxinha", "coxinhas",
    "espetinho", "espetinhos", "espeto", "churrasco",
    "macarrao", "prato", "porcao", "combo", "burger", "hot dog", "cachorro quente", "refrigerante", "refri",
    "tem",
    "quanto",
    "qual",
    "voces",
    "vcs",
)

/**
 * Normaliza texto para comparação de comandos: aparado, minúsculo, sem acentos e espaços colapsados.
 * Mesmo padrão que a antiga coordenadora da agenda usava.
 */
private fun stripOrderInvisibleMarks(value: String): String = buildString(value.length) {
    var i = 0
    var prevCp = -1
    while (i < value.length) {
        val cp = value.codePointAt(i)
        val preserve = cp == 0x20E3 || (cp == 0xFE0F && prevCp in '0'.code..'9'.code)
        if (preserve || !isIgnoredNameProbeCodePoint(cp)) {
            appendCodePoint(cp)
            prevCp = cp
        }
        i += Character.charCount(cp)
    }
}

internal fun normalizeCommand(text: String): String =
    parseMenuNumber(text)?.toString() ?: Normalizer.normalize(
        stripOrderInvisibleMarks(text).trim().lowercase(Locale.ROOT),
        Normalizer.Form.NFD,
    )
        .replace(DIACRITICS_REGEX, "")
        .replace(WHITESPACE_REGEX, " ")

private fun stripCommandPunctuation(normalized: String): String =
    normalized.trimEnd { it in "?!.,;:" }.trim()

internal fun isApagarCommand(normalized: String): Boolean =
    stripCommandPunctuation(normalized) in APAGAR_COMMANDS

internal fun isStatusCommand(normalized: String): Boolean =
    stripCommandPunctuation(normalized) in STATUS_COMMANDS ||
        // Riscado (~) não pede nada, como no resto da conversa.
        STATUS_REQUEST.matches(normalized.filterNot { it == '*' || it == '_' }.trim { !it.isLetterOrDigit() && it != '~' })

/**
 * "Atendente!", "*loja*", "atendente 🙏" e "¡Atendente!" são o mesmo pedido de uma pessoa: tira tudo o que não é letra nem
 * dígito das duas pontas (como no "meu pedido"; os outros comandos seguem com a pontuação final de [stripCommandPunctuation]).
 */
internal fun isHumanCommand(normalized: String): Boolean =
    normalized.trim { !it.isLetterOrDigit() } in HUMAN_COMMANDS

internal fun isMenuCommand(normalized: String, rawText: String = normalized): Boolean =
    stripCommandPunctuation(normalized) in MENU_COMMANDS || parseMenuNumber(rawText) == 0

internal fun isBackCommand(normalized: String): Boolean =
    stripCommandPunctuation(normalized) == "voltar"

private fun parseDigitToken(token: String): String? = when {
    token == KEYCAP_TEN -> "10"
    ASCII_DIGITS_REGEX.matches(token) -> token
    KEYCAP_DIGITS_REGEX.matches(token) -> token.filter { it in '0'..'9' }
    else -> null
}

/**
 * O número de opção de menu, escrito como for ("1", "1.", "1️⃣", "opção 1"): a mesma leitura do pedido ([numeroSozinho]) e, além
 * dela, o que só o enfeite atrapalha ("*1*", "1-", "opção *1*").
 */
internal fun parseMenuNumber(text: String): Int? = numeroSozinho(text) ?: numeroEnfeitado(text) ?: if (ehMenuPrincipal(text)) 0 else null

/**
 * Interpreta a mensagem inteira como número de opção de menu: dígitos (`0`, `1`, `10`…), pontuação simples no fim
 * (`1.`, `1)`, `1-`), negrito balanceado (`*1*`, `*1.*`), prefixo `opção`/`opcao` (`opção 1`, `*opção 1*`) e
 * emojis de tecla (`1️⃣`, `1️⃣0️⃣`, `🔟`). Recusa números dentro de frases, decimais e intervalos.
 */
private fun numeroEnfeitado(text: String): Int? {
    val trimmed = stripOrderInvisibleMarks(text).trim()
    if (trimmed.isEmpty()) return null
    val hasOuterStars = trimmed.length >= 2 && trimmed.startsWith('*') && trimmed.endsWith('*')
    var body = if (hasOuterStars) trimmed.substring(1, trimmed.length - 1).trim() else trimmed
    if (body.isEmpty()) return null

    val firstSpace = body.indexOfFirst { it == ' ' || it == '\t' || it == '\u00A0' }
    if (firstSpace > 0) {
        if (body.substring(0, firstSpace).lowercase(Locale.ROOT) !in setOf("opção", "opcao", "opçao", "opcão")) return null
        body = body.substring(firstSpace).trimStart { it == ' ' || it == '\t' || it == '\u00A0' }
        if (body.isEmpty()) return null
        if (!hasOuterStars && body.length >= 2 && body.startsWith('*') && body.endsWith('*')) {
            body = body.substring(1, body.length - 1).trim()
            if (body.isEmpty()) return null
        }
    }

    val numberPart = if (body.length >= 2 && body.last() in ".)-") body.dropLast(1) else body
    val digits = parseDigitToken(numberPart) ?: return null
    // "00" não é o "0" que volta ao menu; "01" continua valendo 1.
    if (digits.length > 1 && digits.all { it == '0' }) return null
    return digits.toIntOrNull()
}

/** Só dígitos ASCII puros (`0`, `1`, `2`…), sem pontuação nem enfeite: usado na rajada de endereço. */
internal fun parsePlainMenuNumber(text: String): Int? {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || !trimmed.all { it in '0'..'9' }) return null
    return trimmed.toIntOrNull()
}

/** Interpreta a quantidade digitada em `QUANTITY`: inteiro `>= 1` em dígitos puros, `*N*`, `_N_` ou emoji de tecla/`🔟`. */
internal fun parseQuantity(text: String): Int? {
    val digits = parseDigitToken(semMarcaNasPontas(stripOrderInvisibleMarks(text)).trim()) ?: return null
    return digits.toIntOrNull()?.takeIf { it >= 1 }
}

/**
 * Interpreta a resposta do passo de troco (`CHANGE`), sem usar ponto flutuante.
 * Aceita respostas de "sem troco" (`1`, `1)`, `*1*`, `opção 1`, `1️⃣`, `nao`, `sem troco`, `exato`) ou valores
 * positivos válidos dentro do teto [Cents.MAX] (`100`, `100,00`, `R$ 100`, `nota de 50`, `troco pra 100`).
 */
internal fun parseCashChange(text: String): CashAnswer {
    if (parseMenuNumber(text) == 1) return CashAnswer.NoChange
    val stripped = stripCommandPunctuation(normalizeCommand(text))
    if (stripped.isEmpty()) return CashAnswer.Invalid
    if (stripped in NO_CHANGE_ANSWERS) return CashAnswer.NoChange

    val match = CASH_WRAPPER_REGEX.matchEntire(stripped) ?: return CashAnswer.Invalid
    val numeric = match.groupValues[1]
    val cents = parseMoneyTokenToCents(numeric) ?: return CashAnswer.Invalid
    if (cents <= 0L || !Cents.isValid(cents)) return CashAnswer.Invalid
    return CashAnswer.Amount(cents)
}

private fun parseMoneyTokenToCents(token: String): Long? {
    val wholeAndDec: Pair<String, String> =
        WHOLE_OR_COMMA_REGEX.matchEntire(token)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: THOUSANDS_COMMA_REGEX.matchEntire(token)?.let {
                it.groupValues[1].replace(".", "") to it.groupValues[2]
            }
            ?: DOT_DECIMAL_REGEX.matchEntire(token)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: return null

    val (reaisStr, decStr) = wholeAndDec
    val reais = reaisStr.toLongOrNull() ?: return null
    val centavos = when (decStr.length) {
        0 -> 0L
        1 -> (decStr.toLongOrNull() ?: return null) * 10L
        2 -> decStr.toLongOrNull() ?: return null
        else -> return null
    }
    return try {
        Cents.plus(Math.multiplyExact(reais, 100L), centavos)
    } catch (_: ArithmeticException) {
        null
    }
}

/** Pergunta ou pedido de ver o cardápio na hora do nome. "Sem Hung" é gente: "sem" só recusa com ingrediente ou restrição depois. */
private val PERGUNTA_NO_LUGAR_DO_NOME = Regex(
    "\\b(cardapio|sabores|promocao|promocoes|desconto|cupom)\\b|^(me manda|manda|ver|quais|quantos|quantas|o que|serve|vem)\\b" +
        // "Tem coxinha", "Quanto custa", "Vocês entregam": palavras conferidas na Adega com os nomes do Censo (IBGE).
        "|^(tem|quanto|qual|traz|trazer|comprar|pegar|buscar|retirar|posso|mandar|estao|entregam|entregar|faz|fazem|vendem?|passam?|ficam?|ainda|ate|deixa|espera|voces?|vcs?|" +
        "valores|localizacao|atendimento|cartao|debito|credito|dinheiro|troco|frete|taxa|avenida|bairro|abrem?|funciona|desculpa|esqueci|eae|alguem|alo)\\b" +
        "|^sem (lactose|gluten|acucar|sal|leite|carne|cebola|tomate|alface|pimenta|maionese|queijo|alho|molho|salada|feijao|arroz|talher|talheres|troco|gelo|milho|ovo|bacon|azeitona|picles|fermento)\\b",
)

/**
 * Valida nome de cliente no primeiro contato da adega: reutiliza [parseClientName] e recusa
 * termos típicos de pedido/cardápio para evitar gravar frase de compra como nome do cliente.
 */
internal fun parseOrderClientName(text: String): String? {
    val parsed = parseClientName(text) ?: return null
    val normalized = normalizeCommand(parsed).trimStart { !it.isLetter() }
    if (ehPedidoNoLugarDoNome(parsed) || PERGUNTA_NO_LUGAR_DO_NOME.containsMatchIn(normalized) || ADEGA_REJECTED_NAME_PREFIXES.any { prefix ->
            normalized == prefix ||
                (normalized.startsWith(prefix) && !normalized[prefix.length].isLetter())
        }
    ) {
        return null
    }
    return parsed
}
