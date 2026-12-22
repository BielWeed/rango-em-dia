package com.barberflow.app.cardapio

/**
 * Dinheiro: sempre `Long` em centavos, nunca negativo. Estouro lança [ArithmeticException] aqui e vira recusa com motivo em quem
 * monta a conta, nunca valor truncado. Cópia de `adega/domain/Money.kt`, que sai na fase 5.
 */
object Cents {
    /** Teto de qualquer preço, taxa ou total: R$ 1.000.000,00. */
    const val MAX: Long = 100_000_000L

    fun plus(a: Long, b: Long): Long = Math.addExact(a, b)

    fun times(unitCents: Long, quantity: Int): Long = Math.multiplyExact(unitCents, quantity.toLong())

    fun sum(values: Iterable<Long>): Long = values.fold(0L) { acc, v -> Math.addExact(acc, v) }

    fun isValid(value: Long): Boolean = value in 0L..MAX
}
