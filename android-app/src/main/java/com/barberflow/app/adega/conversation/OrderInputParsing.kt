package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.conversation.parseClientName
import java.text.Normalizer
import java.util.Locale

/** Resultado do parser de resposta no passo de troco em dinheiro (`CHANGE`). */
sealed interface CashAnswer {
    data object NoChange : CashAnswer
    data class Amount(val cents: Long) : CashAnswer
    data object Invalid : CashAnswer
}

private val DIACRITICS_REGEX = Regex("\\p{M}+")
private val WHITESPACE_REGEX = Regex("\\s+")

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
internal fun normalizeCommand(text: String): String =
    Normalizer.normalize(text.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(DIACRITICS_REGEX, "")
        .replace(WHITESPACE_REGEX, " ")

private fun stripCommandPunctuation(normalized: String): String =
    normalized.trimEnd { it in "?!.,;:" }.trim()

internal fun isApagarCommand(normalized: String): Boolean =
    stripCommandPunctuation(normalized) in APAGAR_COMMANDS

internal fun isStatusCommand(normalized: String): Boolean =
    stripCommandPunctuation(normalized) in STATUS_COMMANDS

/**
 * "Atendente!", "*loja*", "atendente 🙏" e "¡Atendente!" são o mesmo pedido de uma pessoa: tira tudo o que não é letra nem
 * dígito das duas pontas (só aqui; os outros comandos seguem com a pontuação final de [stripCommandPunctuation]).
 */
internal fun isHumanCommand(normalized: String): Boolean =
    normalized.trim { !it.isLetterOrDigit() } in HUMAN_COMMANDS

internal fun isMenuCommand(normalized: String): Boolean =
    stripCommandPunctuation(normalized) in MENU_COMMANDS

internal fun isBackCommand(normalized: String): Boolean =
    stripCommandPunctuation(normalized) == "voltar"

/** Interpreta número puro de opção de menu (`0`, `1`, `2`…), recusando texto misto ou sinais. */
internal fun parseMenuNumber(text: String): Int? {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || !trimmed.all { it in '0'..'9' }) return null
    return trimmed.toIntOrNull()
}

/** Interpreta a quantidade digitada em `QUANTITY`: apenas dígitos ASCII, inteiro `>= 1`. */
internal fun parseQuantity(text: String): Int? {
    val value = parseMenuNumber(text) ?: return null
    return value.takeIf { it >= 1 }
}

/**
 * Interpreta a resposta do passo de troco (`CHANGE`), sem usar ponto flutuante.
 * Aceita respostas de "sem troco" (`1`, `nao`, `sem troco`, `exato`) ou valores positivos
 * válidos dentro do teto [Cents.MAX] (`100`, `100,00`, `R$ 100`, `nota de 50`, `troco pra 100`).
 */
internal fun parseCashChange(text: String): CashAnswer {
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

/**
 * Valida nome de cliente no primeiro contato da adega: reutiliza [parseClientName] e recusa
 * termos típicos de pedido/cardápio para evitar gravar frase de compra como nome do cliente.
 */
internal fun parseOrderClientName(text: String): String? {
    val parsed = parseClientName(text) ?: return null
    val normalized = normalizeCommand(parsed).trimStart { !it.isLetter() }
    if (ADEGA_REJECTED_NAME_PREFIXES.any { prefix ->
            normalized == prefix ||
                (normalized.startsWith(prefix) && !normalized[prefix.length].isLetter())
        }
    ) {
        return null
    }
    return parsed
}
