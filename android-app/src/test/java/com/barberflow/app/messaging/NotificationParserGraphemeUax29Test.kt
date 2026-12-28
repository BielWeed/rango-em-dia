package com.barberflow.app.messaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cobertura UAX #29 de [graphemeCutIndex], [safeTake], [truncateWithEllipsis] e [truncateOutboundBody],
 * incluindo paridade com [OperationalMessageProcessor.matchesOutboundEcho].
 */
class NotificationParserGraphemeUax29Test {

    @Test
    fun `nao parte pares substitutos, acentos combinantes NFD, tons de pele, bandeiras nem sequencias ZWJ de pictogramas`() {
        val skinTone = "\uD83D\uDC4B\uD83C\uDFFD" // 👋🏽 (4 UTF-16)
        assertEquals("", safeTake(skinTone, 2))
        assertEquals("", safeTake(skinTone, 3))
        assertEquals(skinTone, safeTake(skinTone, 4))

        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67" // 👨‍👩‍👧 (8 UTF-16)
        assertEquals("", safeTake(family, 5))
        assertEquals(family, safeTake(family, 8))

        val flags = "\uD83C\uDDE7\uD83C\uDDF7\uD83C\uDDFA\uD83C\uDDF8" // 🇧🇷🇺🇸 (8 UTF-16)
        assertEquals("\uD83C\uDDE7\uD83C\uDDF7", safeTake(flags, 6))
        assertEquals(flags, safeTake(flags, 8))

        val nfd = "cafe\u0301!" // "café!" em NFD (6 UTF-16: 'e' + U+0301 = 2)
        assertEquals("caf", safeTake(nfd, 4))
        assertEquals("cafe\u0301", safeTake(nfd, 5))
    }

    @Test
    fun `respeita GB3 CRLF, ZWNJ e ZWJ nao-pictograma sem estender letras comuns`() {
        // GB3: CR+LF é um único cluster
        assertEquals("a", safeTake("a\r\nb", 2))
        assertEquals("a\r\n", safeTake("a\r\nb", 3))

        // ZWNJ estende o cluster anterior (GB9): 'a' + ZWNJ forma 1 cluster de 2 unidades UTF-16
        assertEquals("", safeTake("a\u200Cb", 1))
        assertEquals("a\u200C", safeTake("a\u200Cb", 2))

        // ZWJ entre letras ASCII (não-pictogramas): 'a' + ZWJ fica junto, mas 'b' inicia próximo cluster (GB11)
        assertEquals("a\u200D", safeTake("a\u200Db", 2))
        assertEquals("a\u200Db", safeTake("a\u200Db", 3))
    }

    @Test
    fun `remove high surrogate orfao na borda em ambos os caminhos menor e maior que maxChars`() {
        val trailingOrphan = "abc\uD83D"
        assertEquals("abc", safeTake(trailingOrphan, 10))
        assertEquals("abc", truncateWithEllipsis(trailingOrphan, 10))
        assertEquals("ab…", truncateWithEllipsis(trailingOrphan, 3))
    }

    @Test
    fun `truncateOutboundBody respeita MAX_OUTBOUND_BODY_LENGTH e mantem compatibilidade com matchesOutboundEcho`() {
        val pizzaLine = "🍕 Pizza Calabresa G com borda recheada — R$ 59,90\n"
        val sent = pizzaLine.repeat(120) // > 4000 chars
        assertTrue(sent.length > MAX_OUTBOUND_BODY_LENGTH)

        val truncated = truncateOutboundBody(sent)
        assertTrue(truncated.length <= MAX_OUTBOUND_BODY_LENGTH)
        assertTrue(truncated.endsWith("…"))
        assertFalse(truncated[truncated.length - 2].isHighSurrogate())

        val normalizedTruncated = OperationalMessageProcessor.normalizeBody(truncated)
        assertTrue(
            "matchesOutboundEcho deve reconhecer eco exatamente truncado por truncateOutboundBody",
            OperationalMessageProcessor.matchesOutboundEcho(sent, normalizedTruncated),
        )
    }
}
