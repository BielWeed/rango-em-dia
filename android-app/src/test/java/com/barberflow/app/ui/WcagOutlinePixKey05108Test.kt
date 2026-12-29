package com.barberflow.app.ui

import androidx.compose.ui.graphics.Color
import com.barberflow.app.mensagens.describePixKey
import com.barberflow.app.mensagens.isForeignPhoneKey
import com.barberflow.app.mensagens.normalizePixKey
import com.barberflow.app.ui.theme.BarberColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class WcagOutlinePixKey05108Test {

    private fun linearize(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = luminance(foreground)
        val l2 = luminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun `PixKey email iniciado com mais nao e tratado como telefone estrangeiro`() {
        val plusEmails = listOf(
            "+pix@casa.com" to "+pix@casa.com",
            "+55@casa.com" to "+55@casa.com",
            "+Pix.Casa@Exemplo.COM" to "+pix.casa@exemplo.com",
            " \u200E\u00A0+pix@casa.com\u202F " to "+pix@casa.com",
            "\u200E\u00A0+55@Casa.COM\u00A0" to "+55@casa.com",
        )
        for ((raw, expected) in plusEmails) {
            assertFalse("e-mail '$raw' não é telefone estrangeiro", isForeignPhoneKey(raw))
            assertEquals("normalizePixKey('$raw')", expected, normalizePixKey(raw))
            assertEquals("describePixKey('$raw')", "E-mail", describePixKey(raw))
            assertFalse("e-mail normalizado '$expected' não é telefone estrangeiro", isForeignPhoneKey(expected))
            assertEquals("describePixKey('$expected')", "E-mail", describePixKey(expected))
        }

        assertNull(normalizePixKey("\u0085+pix@casa.com\u0085"))
        assertFalse(isForeignPhoneKey("\u0085+pix@casa.com\u0085"))
        assertEquals("E-mail", describePixKey("\u0085+pix@casa.com\u0085"))
        assertNull(normalizePixKey("+pix@semponto"))
        assertFalse(isForeignPhoneKey("+pix@semponto"))
        assertFalse(isForeignPhoneKey("+@"))
        assertFalse(isForeignPhoneKey(""))
        assertFalse(isForeignPhoneKey("   "))

        val foreignPhones = listOf(
            "+351912345678" to "+351912345678",
            " \u200E+351 912 345 678\u00A0 " to "+351912345678",
            "+15551234567" to "+15551234567",
        )
        for ((raw, expected) in foreignPhones) {
            assertTrue("telefone estrangeiro '$raw' deve ser detectado", isForeignPhoneKey(raw))
            assertEquals(expected, normalizePixKey(raw))
            assertEquals("telefone de outro país", describePixKey(raw))
        }

        val brazilPhones = listOf(
            "+5534999991234" to "+5534999991234",
            "\u200E+55 (34) 99999-1234\u00A0" to "+5534999991234",
        )
        for ((raw, expected) in brazilPhones) {
            assertFalse("celular brasileiro '$raw' não é telefone estrangeiro", isForeignPhoneKey(raw))
            assertEquals(expected, normalizePixKey(raw))
            assertEquals("Celular", describePixKey(raw))
        }
    }

    @Test
    fun `BarberColorScheme outline e primary cumprem WCAG 1_4_11 enquanto outlineVariant fica abaixo`() {
        val outlineOnSurface = contrastRatio(BarberColorScheme.outline, BarberColorScheme.surface)
        val outlineOnBackground = contrastRatio(BarberColorScheme.outline, BarberColorScheme.background)
        val primaryOnSurface = contrastRatio(BarberColorScheme.primary, BarberColorScheme.surface)
        val variantOnSurface = contrastRatio(BarberColorScheme.outlineVariant, BarberColorScheme.surface)

        assertTrue("outline sobre surface deve ser >= 3:1; veio $outlineOnSurface", outlineOnSurface >= 3.0)
        assertTrue("outline sobre background deve ser >= 3:1; veio $outlineOnBackground", outlineOnBackground >= 3.0)
        assertTrue("primary sobre surface deve ser >= 3:1; veio $primaryOnSurface", primaryOnSurface >= 3.0)
        assertTrue("outlineVariant sobre surface é < 3:1 (reservado a desabilitado/decorativo); veio $variantOnSurface", variantOnSurface < 3.0)
    }
}
