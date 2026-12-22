package com.barberflow.app.adega.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrderInputParsingTest {

    @Test
    fun `quantity accepts plain positive digits and rejects non-digits or non-positive`() {
        assertEquals(3, parseQuantity("3"))
        assertEquals(12, parseQuantity(" 12 "))
        assertEquals(1, parseQuantity("1"))
        assertEquals(50, parseQuantity("50"))

        assertNull(parseQuantity("3 unidades"))
        assertNull(parseQuantity("tres"))
        assertNull(parseQuantity("-1"))
        assertNull(parseQuantity("0"))
        assertNull(parseQuantity(""))
        assertNull(parseQuantity("   "))
        assertNull(parseQuantity("1,5"))
        assertNull(parseQuantity("999999999999"))
    }

    @Test
    fun `cash change parses amounts, no change answers and invalid text`() {
        assertEquals(CashAnswer.Amount(10_000L), parseCashChange("100"))
        assertEquals(CashAnswer.Amount(10_000L), parseCashChange("100,00"))
        assertEquals(CashAnswer.Amount(10_000L), parseCashChange("R$ 100"))
        assertEquals(CashAnswer.Amount(10_050L), parseCashChange("R$ 100,50"))
        assertEquals(CashAnswer.Amount(5_000L), parseCashChange("nota de 50"))
        assertEquals(CashAnswer.Amount(10_000L), parseCashChange("troco pra 100"))
        assertEquals(CashAnswer.Amount(20_000L), parseCashChange("troco para R$ 200,00"))
        assertEquals(CashAnswer.Amount(100_000L), parseCashChange("1.000,00"))
        assertEquals(CashAnswer.Amount(5_000L), parseCashChange("50 reais"))

        assertEquals(CashAnswer.NoChange, parseCashChange("1"))
        assertEquals(CashAnswer.NoChange, parseCashChange("nao"))
        assertEquals(CashAnswer.NoChange, parseCashChange("Não"))
        assertEquals(CashAnswer.NoChange, parseCashChange("sem troco"))
        assertEquals(CashAnswer.NoChange, parseCashChange("exato"))

        assertEquals(CashAnswer.Invalid, parseCashChange("cem"))
        assertEquals(CashAnswer.Invalid, parseCashChange("-50"))
        assertEquals(CashAnswer.Invalid, parseCashChange("0"))
        assertEquals(CashAnswer.Invalid, parseCashChange("0,00"))
        assertEquals(CashAnswer.Invalid, parseCashChange("duas notas de 50"))
        assertEquals(CashAnswer.Invalid, parseCashChange("9999999999"))
    }

    @Test
    fun `order client name accepts valid names and rejects order phrases`() {
        assertEquals("Lucas", parseOrderClientName("Lucas"))
        assertEquals("Mariana Silva", parseOrderClientName("Mariana Silva"))
        assertEquals("Rafael", parseOrderClientName("me chamo Rafael"))
        assertEquals("Pedro", parseOrderClientName("Pedro"))

        assertNull(parseOrderClientName("quero uma cerveja"))
        assertNull(parseOrderClientName("pix"))
        assertNull(parseOrderClientName("loja"))
        assertNull(parseOrderClientName("pedido"))
        assertNull(parseOrderClientName("pedir"))
        assertNull(parseOrderClientName("cardápio"))
        assertNull(parseOrderClientName("cerveja gelada"))
        assertNull(parseOrderClientName("bebida"))
        assertNull(parseOrderClientName("status"))
        assertNull(parseOrderClientName("apagar"))
        assertNull(parseOrderClientName("entrega"))
        assertNull(parseOrderClientName("sou o pix"))
    }

    @Test
    fun `normalizeCommand strips accents, case and extra spaces`() {
        assertEquals("cade meu pedido", normalizeCommand("  Cadê   MEU  Pedido "))
        assertEquals("apagar dados", normalizeCommand("APAGAR Dados"))
        assertEquals("falar com a loja", normalizeCommand("Falar  com  a  LOJA"))
    }
}
