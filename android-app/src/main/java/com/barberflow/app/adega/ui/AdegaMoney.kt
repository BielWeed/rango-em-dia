package com.barberflow.app.adega.ui

import com.barberflow.app.adega.domain.Cents

/**
 * Formatação e leitura de dinheiro em reais (pt-BR) sempre em centavos (`Long`), sem `Double` nem
 * dependência do `Locale` da JVM.
 */
internal object AdegaMoney {
    private val REAIS_PREFIX = Regex("^[Rr]\\$[\\s\\u00A0]*")
    private val PRICE_WITH_COMMA = Regex("^([0-9]+|[1-9][0-9]{0,2}(\\.[0-9]{3})+),([0-9]{1,2})$")
    private val PRICE_WITH_DOT = Regex("^([0-9]+)\\.([0-9]{1,2})$")
    private val PRICE_INTEGER = Regex("^[0-9]+$")
    private val PRICE_THOUSANDS = Regex("^[1-9][0-9]{0,2}(\\.[0-9]{3})+$")

    /** Formata centavos não negativos sempre com duas casas ("R$ 1.284,90", "R$ 0,00"). Negativo lança. */
    fun format(cents: Long): String {
        require(cents >= 0L) { "valor monetário negativo: $cents" }
        val reais = formatThousands(cents / 100L)
        val frac = (cents % 100L).toString().padStart(2, '0')
        return "R$ $reais,$frac"
    }

    /**
     * Formata centavos não negativos omitindo ",00" quando o valor é inteiro ("R$ 1.284"),
     * mas preservando sempre centavos diferentes de zero ("R$ 1.284,90"). Negativo lança.
     */
    fun formatShort(cents: Long): String {
        require(cents >= 0L) { "valor monetário negativo: $cents" }
        val reais = formatThousands(cents / 100L)
        val frac = cents % 100L
        return if (frac == 0L) {
            "R$ $reais"
        } else {
            "R$ $reais,${frac.toString().padStart(2, '0')}"
        }
    }

    /**
     * Converte entrada em reais ("6,5", "6,50", "6.50", "R$ 1.000,00", "1.000", "1000") para centavos em
     * `0..Cents.MAX`. Devolve `null` para vazio, letras, negativo, mais de 2 casas ou acima de [Cents.MAX].
     */
    fun parseBrlCents(raw: String): Long? {
        val trimmed = raw.trim { it.isWhitespace() || it == '\u00A0' }
        val cleaned = REAIS_PREFIX.replace(trimmed, "").trim { it.isWhitespace() || it == '\u00A0' }
        if (cleaned.isEmpty()) return null

        val (intPart, fracPart) = PRICE_WITH_COMMA.matchEntire(cleaned)?.let { match ->
            match.groupValues[1].replace(".", "") to match.groupValues[3]
        } ?: PRICE_WITH_DOT.matchEntire(cleaned)?.let { match ->
            match.groupValues[1] to match.groupValues[2]
        } ?: PRICE_THOUSANDS.matchEntire(cleaned)?.let {
            // "1.000" e "10.000": ponto com exatamente 3 dígitos e sem vírgula é milhar, não decimal.
            cleaned.replace(".", "") to "00"
        } ?: PRICE_INTEGER.matchEntire(cleaned)?.let {
            cleaned to "00"
        } ?: return null

        val normalizedInt = intPart.trimStart('0').ifEmpty { "0" }
        val cents = fracPart.padEnd(2, '0').toLongOrNull() ?: return null
        val reais = normalizedInt.toLongOrNull() ?: return null
        val maxReais = Cents.MAX / 100L
        if (reais > maxReais) return null

        val total = Cents.plus(Cents.times(reais, 100), cents)
        return total.takeIf(Cents::isValid)
    }

    /** Formata centavos não negativos para edição em campo de texto ("6,50", "0,00"). Negativo lança. */
    fun inputText(cents: Long): String {
        require(cents >= 0L) { "valor monetário negativo: $cents" }
        val reais = cents / 100L
        val frac = (cents % 100L).toString().padStart(2, '0')
        return "$reais,$frac"
    }

    private fun formatThousands(value: Long): String {
        val digits = value.toString()
        if (digits.length <= 3) return digits
        return buildString(digits.length + digits.length / 3) {
            val firstGroup = digits.length % 3
            if (firstGroup > 0) {
                append(digits, 0, firstGroup)
                append('.')
            }
            var index = firstGroup
            while (index < digits.length) {
                if (index > firstGroup) append('.')
                append(digits, index, index + 3)
                index += 3
            }
        }
    }
}
