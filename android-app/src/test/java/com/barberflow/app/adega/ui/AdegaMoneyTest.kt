package com.barberflow.app.adega.ui

import com.barberflow.app.adega.domain.Cents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AdegaMoneyTest {
    @Test
    fun `format groups thousands`() {
        assertEquals("R$ 1.284,90", AdegaMoney.format(128_490L))
        assertEquals("R$ 0,00", AdegaMoney.format(0L))
        assertEquals("R$ 0,05", AdegaMoney.format(5L))
        assertEquals("R$ 6,50", AdegaMoney.format(650L))
        assertEquals("R$ 1.000.000,00", AdegaMoney.format(Cents.MAX))
    }

    @Test
    fun `short drops only zero cents`() {
        assertEquals("R$ 1.284", AdegaMoney.formatShort(128_400L))
        assertEquals("R$ 1.284,90", AdegaMoney.formatShort(128_490L))
        assertEquals("R$ 0", AdegaMoney.formatShort(0L))
        assertEquals("R$ 100", AdegaMoney.formatShort(10_000L))
        assertEquals("R$ 100,10", AdegaMoney.formatShort(10_010L))
        assertEquals("R$ 0,05", AdegaMoney.formatShort(5L))
    }

    @Test
    fun `parse accepts brazilian forms`() {
        assertEquals(650L, AdegaMoney.parseBrlCents("6,5"))
        assertEquals(650L, AdegaMoney.parseBrlCents("6,50"))
        assertEquals(650L, AdegaMoney.parseBrlCents("6.50"))
        assertEquals(650L, AdegaMoney.parseBrlCents("6.5"))
        assertEquals(100_000L, AdegaMoney.parseBrlCents("R$ 1.000,00"))
        assertEquals(100_000L, AdegaMoney.parseBrlCents("1000"))
        assertEquals(0L, AdegaMoney.parseBrlCents("0"))
        assertEquals(0L, AdegaMoney.parseBrlCents("R$ 0,00"))
        assertEquals(Cents.MAX, AdegaMoney.parseBrlCents("1.000.000,00"))
    }

    @Test
    fun `dot with three digits and no comma is thousands`() {
        assertEquals(100_000L, AdegaMoney.parseBrlCents("1.000"))
        assertEquals(1_000_000L, AdegaMoney.parseBrlCents("10.000"))
        assertEquals(655_500L, AdegaMoney.parseBrlCents("6.555"))
        assertEquals(Cents.MAX, AdegaMoney.parseBrlCents("1.000.000"))
        assertNull(AdegaMoney.parseBrlCents("1.000.001"))
        assertNull(AdegaMoney.parseBrlCents("1.0000"))
        // Grupo de milhar começando com zero é engano de digitação, não R$ 500.
        assertNull(AdegaMoney.parseBrlCents("0.500"))
        assertNull(AdegaMoney.parseBrlCents("0.500,00"))
        assertEquals(50L, AdegaMoney.parseBrlCents("0.50"))
        assertEquals(50L, AdegaMoney.parseBrlCents("0,50"))
    }

    @Test
    fun `parse refuses garbage`() {
        assertNull(AdegaMoney.parseBrlCents(""))
        assertNull(AdegaMoney.parseBrlCents("   "))
        assertNull(AdegaMoney.parseBrlCents("abc"))
        assertNull(AdegaMoney.parseBrlCents("-3"))
        assertNull(AdegaMoney.parseBrlCents("6,555"))
        assertNull(AdegaMoney.parseBrlCents("99999999,99"))
        assertNull(AdegaMoney.parseBrlCents("1.000.000,01"))
        assertNull(AdegaMoney.parseBrlCents("1.23,50"))
        assertNull(AdegaMoney.parseBrlCents(",50"))
        assertNull(AdegaMoney.parseBrlCents("6,"))
        assertNull(AdegaMoney.parseBrlCents("R$"))
    }

    @Test
    fun `negative amounts throw and inputText formats editable decimals`() {
        assertThrows(IllegalArgumentException::class.java) { AdegaMoney.format(-500L) }
        assertThrows(IllegalArgumentException::class.java) { AdegaMoney.formatShort(-1L) }
        assertThrows(IllegalArgumentException::class.java) { AdegaMoney.inputText(-1L) }

        assertEquals("0,00", AdegaMoney.inputText(0L))
        assertEquals("6,50", AdegaMoney.inputText(650L))
        assertEquals("1000,00", AdegaMoney.inputText(100_000L))
        assertEquals(650L, AdegaMoney.parseBrlCents(AdegaMoney.inputText(650L)))
    }
}
