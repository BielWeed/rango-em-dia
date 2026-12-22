package com.barberflow.app.mensagens

import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppMarkdownTest {

    @Test
    fun `parseWhatsAppMarkdown renders bold italic and nested formatting`() {
        val bold = parseWhatsAppMarkdown("*Olá!* Que bom ter você por aqui. ✂️")
        assertEquals("Olá! Que bom ter você por aqui. ✂️", bold.text)
        assertEquals(1, bold.spanStyles.size)
        assertEquals(0, bold.spanStyles[0].start)
        assertEquals(4, bold.spanStyles[0].end)
        assertEquals(FontWeight.Bold, bold.spanStyles[0].item.fontWeight)

        val italic = parseWhatsAppMarkdown("Responda _agora_ se puder.")
        assertEquals("Responda agora se puder.", italic.text)
        assertEquals(1, italic.spanStyles.size)
        assertEquals(9, italic.spanStyles[0].start)
        assertEquals(14, italic.spanStyles[0].end)
        assertEquals(FontStyle.Italic, italic.spanStyles[0].item.fontStyle)

        val nested = parseWhatsAppMarkdown("*_Muito importante_*")
        assertEquals("Muito importante", nested.text)
        assertTrue(nested.spanStyles.any { it.start == 0 && it.end == 16 && it.item.fontWeight == FontWeight.Bold })
        assertTrue(nested.spanStyles.any { it.start == 0 && it.end == 16 && it.item.fontStyle == FontStyle.Italic })
    }

    @Test
    fun `parseWhatsAppMarkdown handles punctuation multiline menus and ignores stray markers`() {
        val menu = parseWhatsAppMarkdown("1️⃣ *Agendar horário*\n📅 *Dia:* 17/09/2026\nDigite (*DD/MM*).")
        assertEquals("1️⃣ Agendar horário\n📅 Dia: 17/09/2026\nDigite (DD/MM).", menu.text)
        val boldTexts = menu.spanStyles
            .filter { it.item.fontWeight == FontWeight.Bold }
            .map { menu.text.substring(it.start, it.end) }
        assertEquals(listOf("Agendar horário", "Dia:", "DD/MM"), boldTexts)

        val stray = parseWhatsAppMarkdown("2 * 3 = 6 e *sem fechar e a_b_c e ** e __")
        assertEquals("2 * 3 = 6 e *sem fechar e a_b_c e ** e __", stray.text)
        assertTrue("Marcadores soltos ou no meio de palavras não criam estilo", stray.spanStyles.isEmpty())

        assertEquals("", parseWhatsAppMarkdown("").text)
    }
}
