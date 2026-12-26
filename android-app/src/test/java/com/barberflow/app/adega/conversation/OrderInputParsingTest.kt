package com.barberflow.app.adega.conversation

import com.barberflow.app.conversation.HumanWaiting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `order client name rejects questions and menu requests but keeps similar names`() {
        for (frase in listOf(
            "me manda o cardápio", "manda o cardápio", "ver o cardápio", "quais os sabores", "o que tem hoje", "serve quantas pessoas",
            "vem com talher", "sem lactose", "quantos pedaços", "quantas vem", "quero ver os sabores",
        )) assertNull(frase, parseOrderClientName(frase))
        for (nome in listOf("Vera", "Verônica", "Semíramis", "Manuela", "Amanda", "Mandela", "Ana Vem", "Servílio", "Sem Hung")) {
            assertEquals(nome, parseOrderClientName(nome))
        }
    }

    @Test
    fun `normalizeCommand strips accents, case and extra spaces`() {
        assertEquals("cade meu pedido", normalizeCommand("  Cadê   MEU  Pedido "))
        assertEquals("apagar dados", normalizeCommand("APAGAR Dados"))
        assertEquals("falar com a loja", normalizeCommand("Falar  com  a  LOJA"))
    }

    @Test
    fun `parseMenuNumber accepts decorated options and keycap emojis`() {
        for (one in listOf("1", " 1 ", "1.", "1)", "1-", "*1*", "*1.*", "*1)*", "*1-*", "opção 1", "opcao 1", "Opção 1", "*opção 1*", "opção *1*", "1️⃣", "1\u20E3", "*1️⃣*")) {
            assertEquals("'$one'", 1, parseMenuNumber(one))
        }
        for (zero in listOf("0", "0.", "0)", "0-", "*0*", "*0.*", "opção 0", "opcao 0", "*opção 0*", "0️⃣", "0\u20E3")) {
            assertEquals("'$zero'", 0, parseMenuNumber(zero))
        }
        assertEquals(10, parseMenuNumber("10"))
        assertEquals(10, parseMenuNumber("🔟"))
        assertEquals(10, parseMenuNumber("*🔟*"))
        assertEquals(10, parseMenuNumber("opção 🔟"))
        assertEquals(10, parseMenuNumber("1️⃣0️⃣"))
        assertEquals(10, parseMenuNumber("1\u20E30\u20E3"))
        assertEquals(11, parseMenuNumber("*11.*"))
        assertEquals(12, parseMenuNumber("1️⃣2️⃣"))
        assertEquals("zero na frente já valia e continua valendo", 1, parseMenuNumber("01"))
        assertEquals(2, parseMenuNumber("02."))
        // A leitura do pedido vale para o menu também: zero repetido é zero, pontuação repetida e teclas misturadas são o número.
        assertEquals(0, parseMenuNumber("00"))
        assertEquals(0, parseMenuNumber("0️⃣0️⃣"))
        assertEquals(1, parseMenuNumber("1.."))
        // Marca nas pontas não muda a leitura, qualquer que seja ela.
        for (marcado in listOf("*1..*", "_1_", "*_1_*")) assertEquals(marcado, 1, parseMenuNumber(marcado))
        assertEquals(1, parseMenuNumber("1))"))
        assertEquals(12, parseMenuNumber("1️⃣2"))
    }

    @Test
    fun `parseMenuNumber rejects decimals, ranges, phrases and broken decorations`() {
        for (invalid in listOf(
            "1.5", "50.00", "1,5", "1-2", "-1", "12) ap 3", "quero 1", "*1", "1*",
            "1--", "**1**", "~1~", "2*3", "*2*3", "bloco 0", "0 12", "1\uFE0F", "opção", "", "   ",
        )) {
            assertNull("'$invalid' não pode ser número de menu", parseMenuNumber(invalid))
        }
    }

    @Test
    fun `parseQuantity accepts bold and keycap emojis`() {
        assertEquals(3, parseQuantity("*3*")); assertEquals(3, parseQuantity("_3_")); assertNull(parseQuantity("~3~"))
        assertEquals(12, parseQuantity("*12*"))
        assertEquals(1, parseQuantity("1️⃣"))
        assertEquals(3, parseQuantity("3\u20E3"))
        assertEquals(12, parseQuantity("1️⃣2️⃣"))
        assertEquals(10, parseQuantity("🔟"))
        assertEquals(10, parseQuantity("*🔟*"))
        assertEquals(3, parseQuantity("*3️⃣*"))
    }

    @Test
    fun `parseQuantity rejects punctuation, decimals and opcao`() {
        for (invalid in listOf("1.", "1)", "1-", "1.5", "1,5", "opção 1", "opcao 1", "*1.*", "*3", "3*", "0️⃣", "*0*")) {
            assertNull("'$invalid' não pode ser quantidade", parseQuantity(invalid))
        }
    }

    @Test
    fun `parseCashChange accepts decorated one as no change and keeps decimals as amounts`() {
        for (noChange in listOf("1.", "1)", "1-", "*1*", "*1.*", "opção 1", "opcao 1", "*opção 1*", "1️⃣", "1\u20E3")) {
            assertEquals("'$noChange'", CashAnswer.NoChange, parseCashChange(noChange))
        }
        assertEquals(CashAnswer.Amount(5_000L), parseCashChange("50.00"))
        assertEquals(CashAnswer.Amount(150L), parseCashChange("1.50"))
    }

    @Test
    fun `zero with any closing punctuation still opens the menu`() {
        for (zero in listOf("0", "00", "0.", "0!", "0?", "0,", "0..", "0)", "*0*")) {
            assertTrue("'$zero'", isMenuCommand(normalizeCommand(zero), zero))
        }
        for (other in listOf("bloco 0", "0 12", "10")) {
            assertFalse("'$other'", isMenuCommand(normalizeCommand(other), other))
        }
    }

    @Test
    fun `human waiting return command accepts decorated zero and rejects phrases`() {
        for (zero in listOf("0", " 0 ", "0.", "0)", "0-", "*0*", "*0.*", "opção 0", "opcao 0", "0️⃣", "0\u20E3", "00", "0️⃣0️⃣", "0..")) {
            assertTrue("'$zero' deve devolver ao robô", HumanWaiting.isReturnCommand(zero))
        }
        for (notZero in listOf("bloco 0", "0 12", "0 por favor", "*0", "0\uFE0F")) {
            assertFalse("'$notZero' não pode devolver ao robô", HumanWaiting.isReturnCommand(notZero))
        }
    }

    @Test fun perguntaDePromocaoNaoENome() {
        for (fala in listOf("promoção de hoje", "faz desconto", "tem cupom", "quais as promoções")) assertNull(fala, parseOrderClientName(fala))
        for (nome in listOf("Desirée", "Cupertino", "Promilda")) assertNotNull(nome, parseOrderClientName(nome))
    }

    @Test fun frasesDeSaudeNaoPassamNoParseOrderClientName() {
        for (fala in listOf(
            "minha sogra tem crohn",
            "sou alergica a camarao",
            "minha esposa ta com gota",
            "minha esposa tem gota",
            "to no hospital, quero marmita sem sal",
            "tenho gastrite",
            "sem fermento",
            "sou vegana",
        )) assertNull(fala, parseOrderClientName(fala))
        for (nome in listOf("Ana Paula", "Sem Hung", "Pedro Leite", "Mel")) assertEquals(nome, parseOrderClientName(nome))
    }
}
