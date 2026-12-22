package com.barberflow.app.mensagens

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * Converte formatação do WhatsApp (`*negrito*` e `_itálico_`, incluindo combinações como `*_texto_*`)
 * em [AnnotatedString]. Marcadores soltos, vazios ou no meio de palavras ficam como texto normal.
 */
fun parseWhatsAppMarkdown(text: String): AnnotatedString {
    if (text.isEmpty()) return AnnotatedString("")
    return buildAnnotatedString {
        val lines = text.split('\n')
        lines.forEachIndexed { lineIndex, line ->
            if (lineIndex > 0) append('\n')
            appendFormattedLine(line, bold = false, italic = false)
        }
    }
}

private fun AnnotatedString.Builder.appendFormattedLine(
    line: String,
    bold: Boolean,
    italic: Boolean,
) {
    var i = 0
    while (i < line.length) {
        val ch = line[i]
        if ((ch == '*' && !bold) || (ch == '_' && !italic)) {
            val closeIndex = findClosingDelimiter(line, i, ch)
            if (closeIndex != null) {
                val style = if (ch == '*') {
                    SpanStyle(fontWeight = FontWeight.Bold)
                } else {
                    SpanStyle(fontStyle = FontStyle.Italic)
                }
                val inner = line.substring(i + 1, closeIndex)
                withStyle(style) {
                    appendFormattedLine(
                        line = inner,
                        bold = bold || ch == '*',
                        italic = italic || ch == '_',
                    )
                }
                i = closeIndex + 1
                continue
            }
        }
        append(ch)
        i++
    }
}

private fun findClosingDelimiter(line: String, openIndex: Int, delim: Char): Int? {
    // O marcador de abertura não pode ficar colado no meio de uma palavra nem seguido de espaço ou do mesmo marcador.
    if (openIndex > 0 && line[openIndex - 1].isLetterOrDigit()) return null
    val nextIndex = openIndex + 1
    if (nextIndex >= line.length) return null
    val nextChar = line[nextIndex]
    if (nextChar.isWhitespace() || nextChar == delim) return null

    var candidate = nextIndex + 1
    while (candidate < line.length) {
        if (line[candidate] == delim) {
            val prevChar = line[candidate - 1]
            val afterOk = candidate + 1 == line.length || !line[candidate + 1].isLetterOrDigit()
            // "**" logo após um espaço não fecha: o fechamento precisa vir colado em texto de verdade.
            if (!prevChar.isWhitespace() && prevChar != delim && afterOk) {
                return candidate
            }
        }
        candidate++
    }
    return null
}
