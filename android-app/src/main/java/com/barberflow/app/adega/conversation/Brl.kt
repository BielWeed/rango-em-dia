package com.barberflow.app.adega.conversation

/**
 * Formata valores em centavos (`Long`) para reais no padrão brasileiro (`R$ 1.234,56`),
 * sem ponto flutuante e sem depender do locale da JVM.
 */
object Brl {
    /** Converte [cents] em texto de moeda brasileira com duas casas decimais. */
    fun format(cents: Long): String {
        val negative = cents < 0L
        val reais = if (negative) -(cents / 100L) else cents / 100L
        val centavos = if (negative) -(cents % 100L) else cents % 100L
        val prefix = if (negative) "-R$ " else "R$ "
        return "$prefix${formatThousands(reais)},${centavos.toString().padStart(2, '0')}"
    }

    private fun formatThousands(value: Long): String {
        val digits = value.toString()
        if (digits.length <= 3) return digits
        val out = StringBuilder(digits.length + digits.length / 3)
        val firstGroup = digits.length % 3
        for (i in digits.indices) {
            if (i > 0 && (i - firstGroup) % 3 == 0) out.append('.')
            out.append(digits[i])
        }
        return out.toString()
    }
}
