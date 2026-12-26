package com.barberflow.app.adega.data

/**
 * Mudança nas configurações de Pix da loja usada para atualizar mensagens ainda na fila (`PENDING`/`UNCERTAIN`).
 * Todos os campos devem chegar já aparados (`trim`).
 */
internal data class PixSettingsChange(
    val oldKey: String,
    val newKey: String,
    val oldHolder: String,
    val newHolder: String,
    val oldStoreName: String,
    val newStoreName: String,
) {
    val oldRestaurantHolder: String = cleanPixHolder(oldHolder.ifBlank { oldStoreName })
    val newRestaurantHolder: String = cleanPixHolder(newHolder.ifBlank { newStoreName })

    fun requiresQueueUpdate(): Boolean =
        oldKey.isNotEmpty() &&
            newKey.isNotEmpty() &&
            (oldKey != newKey || oldHolder != newHolder || oldRestaurantHolder != newRestaurantHolder)
}

private val PIX_LINK_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
private val PIX_ORDER_VALUE_HEADER = Regex("^(?:💳 )?\\*Pix do pedido #\\d+\\*$")
private val LEGACY_PIX_PREFIXES = listOf("💸 *Chave Pix:* ", "*Chave Pix:* ")
private val RESTAURANT_CONFIRM_PIX_HEADERS = setOf("💳 *Chave Pix*", "*Chave Pix*")
private const val RESTAURANT_COPY_KEY_HINT = "Para copiar só a chave, mande *chave*."
private const val RESTAURANT_DIVIDED_PREFIX = "Pagamento dividido:"
private const val RESTAURANT_RECEIPT_LINE = "Mande o comprovante nesta conversa."
private const val RESTAURANT_ALREADY_PAID_LINE = "Se você já pagou, não precisa pagar de novo."

/** Espelha `limpo` de `cardapio-core`: remove sinais de formatação do WhatsApp sem quebrar `_` em links. */
private fun cleanPixHolder(name: String): String {
    val links = PIX_LINK_REGEX.findAll(name).map { it.range }.toList()
    return name.filterIndexed { i, c -> c !in "*_~`" || (c == '_' && links.any { i in it }) }.trim()
}

/**
 * Atualiza a chave Pix e o titular apenas nos blocos de Pix de [text], sem nunca mexer fora do bloco
 * (ex.: nome do cliente igual ao titular antigo) e sem tocar no texto se `oldKey` não estiver presente.
 */
internal fun rewritePixQueueText(text: String, change: PixSettingsChange): String {
    if (change.oldKey.isEmpty() || change.newKey.isEmpty() || change.oldKey !in text) return text

    val lines = text.split("\n")
    val out = ArrayList<String>(lines.size + 1)
    var i = 0
    while (i < lines.size) {
        val line = lines[i]

        // 1) Formato da adega legada (`OrderReplyFormatter.formatOrderConfirmed`):
        //    "💸 *Chave Pix:* <chave> (<titular>)" ou "*Chave Pix:* <chave>"
        val legacyPrefix = LEGACY_PIX_PREFIXES.firstOrNull { line.startsWith(it) }
        if (legacyPrefix != null && change.oldKey in line) {
            out += rewriteLegacyPixLine(line, legacyPrefix, change)
            i++
            continue
        }

        // 2) Formato do restaurante na confirmação (`TelasDoFechamento.textoRecebido`):
        //    [i-2] "💳 *Chave Pix*" | "*Chave Pix*"
        //    [i-1] ""
        //    [i]   "<oldKey>"
        //    [i+1] ""
        //    [i+2] "Para copiar só a chave, mande *chave*."
        //    [i+3] "<titular>, R$ ..." | "<titular>"
        if (line == change.oldKey &&
            i >= 2 &&
            lines[i - 1].isEmpty() &&
            lines[i - 2] in RESTAURANT_CONFIRM_PIX_HEADERS &&
            i + 3 < lines.size &&
            lines[i + 1].isEmpty() &&
            lines[i + 2] == RESTAURANT_COPY_KEY_HINT
        ) {
            out += change.newKey
            out += lines[i + 1]
            out += lines[i + 2]
            appendRewrittenRestaurantHolderLine(
                out = out,
                holderLine = lines[i + 3],
                oldHolder = change.oldRestaurantHolder,
                newHolder = change.newRestaurantHolder,
                nextLine = lines.getOrNull(i + 4),
            )
            i += 4
            continue
        }

        // 3) Formato do restaurante em "quanto deu?" (`TextosDaCasa.valorDoPix`):
        //    [i-2] "💳 *Pix do pedido #<n>*" | "*Pix do pedido #<n>*"
        //    [i-1] ""
        //    [i]   "<oldKey>"
        //    [i+1] ""
        //    [i+2] "<titular>, R$ ..." | "<titular>"
        if (line == change.oldKey &&
            i >= 2 &&
            lines[i - 1].isEmpty() &&
            PIX_ORDER_VALUE_HEADER.matches(lines[i - 2]) &&
            i + 2 < lines.size &&
            lines[i + 1].isEmpty()
        ) {
            out += change.newKey
            out += lines[i + 1]
            appendRewrittenRestaurantHolderLine(
                out = out,
                holderLine = lines[i + 2],
                oldHolder = change.oldRestaurantHolder,
                newHolder = change.newRestaurantHolder,
                nextLine = lines.getOrNull(i + 3),
            )
            i += 3
            continue
        }

        // 4) Qualquer outra linha com a chave Pix (chave sozinha, chaveDoPedido, aviso, etc.)
        out += if (change.oldKey != change.newKey && change.oldKey in line) {
            line.replace(change.oldKey, change.newKey)
        } else {
            line
        }
        i++
    }
    return out.joinToString("\n")
}

private fun rewriteLegacyPixLine(line: String, prefix: String, change: PixSettingsChange): String {
    val rest = line.removePrefix(prefix)
    val suffix = if (change.newHolder.isNotEmpty()) " (${change.newHolder})" else ""
    return when {
        change.oldHolder.isNotEmpty() && rest == "${change.oldKey} (${change.oldHolder})" ->
            "$prefix${change.newKey}$suffix"
        rest == change.oldKey ->
            "$prefix${change.newKey}$suffix"
        change.oldKey != change.newKey ->
            prefix + rest.replace(change.oldKey, change.newKey)
        else -> line
    }
}

private fun appendRewrittenRestaurantHolderLine(
    out: MutableList<String>,
    holderLine: String,
    oldHolder: String,
    newHolder: String,
    nextLine: String?,
) {
    if (oldHolder == newHolder) {
        out += holderLine
        return
    }
    if (oldHolder.isEmpty()) {
        when {
            holderLine.startsWith(", R$ ") -> out += "$newHolder$holderLine"
            holderLine.startsWith("R$ ") -> out += "$newHolder, $holderLine"
            holderLine.isEmpty() && (
                nextLine?.startsWith(RESTAURANT_DIVIDED_PREFIX) == true ||
                    nextLine == RESTAURANT_RECEIPT_LINE ||
                    nextLine == RESTAURANT_ALREADY_PAID_LINE
                ) -> out += newHolder
            holderLine.startsWith(RESTAURANT_DIVIDED_PREFIX) ||
                holderLine == RESTAURANT_RECEIPT_LINE ||
                holderLine == RESTAURANT_ALREADY_PAID_LINE -> {
                out += newHolder
                out += holderLine
            }
            else -> out += holderLine
        }
        return
    }
    when {
        holderLine == oldHolder -> {
            if (newHolder.isNotEmpty()) out += newHolder
        }
        holderLine.startsWith("$oldHolder, R$ ") -> {
            val rest = holderLine.removePrefix(oldHolder)
            out += if (newHolder.isNotEmpty()) "$newHolder$rest" else rest.removePrefix(", ")
        }
        else -> out += holderLine
    }
}
