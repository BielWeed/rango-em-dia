package com.barberflow.app.adega.domain

/**
 * Dinheiro do Rango em Dia: sempre `Long` em centavos, nunca negativo, somado e multiplicado com
 * `Math.addExact`/`Math.multiplyExact` (D5 do desenho). Estouro lança [ArithmeticException]; quem
 * monta pedido converte isso em [OrderRejection.AmountOverflow], nunca em valor truncado.
 */
object Cents {
    /** Teto de qualquer preço, taxa ou total: R$ 1.000.000,00. Acima disso o pedido é recusado. */
    const val MAX: Long = 100_000_000L

    fun plus(a: Long, b: Long): Long = Math.addExact(a, b)

    fun times(unitCents: Long, quantity: Int): Long = Math.multiplyExact(unitCents, quantity.toLong())

    fun sum(values: Iterable<Long>): Long = values.fold(0L) { acc, v -> Math.addExact(acc, v) }

    fun isValid(value: Long): Boolean = value in 0L..MAX
}
