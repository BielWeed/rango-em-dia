package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CentsTest {
    @Test fun estouroNuncaViraValorTruncado() {
        assertThrows(ArithmeticException::class.java) { Cents.plus(Long.MAX_VALUE, 1) }
        assertThrows(ArithmeticException::class.java) { Cents.times(Long.MAX_VALUE, 2) }
        assertThrows(ArithmeticException::class.java) { Cents.sum(listOf(Long.MAX_VALUE, 1)) }
    }

    @Test fun faixaValida() {
        assertTrue(Cents.isValid(0)); assertTrue(Cents.isValid(Cents.MAX))
        assertFalse(Cents.isValid(-1)); assertFalse(Cents.isValid(Cents.MAX + 1))
        assertEquals(3_600L, Cents.sum(listOf(Cents.times(700, 3), Cents.times(750, 2))))
    }
}
