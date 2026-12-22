package com.barberflow.app.conversation

import com.barberflow.app.data.ConversationPreferencesEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationStylesTest {

    @Test
    fun `only padrao and enxuto presets exist`() {
        assertEquals(listOf(ConversationStyles.PADRAO, ConversationStyles.ENXUTO), ConversationStyles.presetIds)
    }

    @Test
    fun `padrao enables emojis and enxuto suppresses decorative emojis`() {
        assertTrue(ConversationStyles.usesDecorativeEmojis(ConversationStyles.PADRAO))
        assertFalse(ConversationStyles.usesDecorativeEmojis(ConversationStyles.ENXUTO))
        assertEquals("Com emojis", ConversationStyles.label(ConversationStyles.PADRAO))
        assertEquals("Sem emojis", ConversationStyles.label(ConversationStyles.ENXUTO))
    }

    @Test
    fun `unknown and legacy preset ids fall back to padrao without failing`() {
        for (legacyOrUnknown in listOf("FORMAL", "DESCONTRAIDO", "PERSONALIZADO", "QUEBRA", "")) {
            assertEquals(
                "preset=$legacyOrUnknown deve cair em PADRAO",
                ConversationStyles.PADRAO,
                ConversationStyles.normalize(legacyOrUnknown),
            )
            assertTrue(
                "preset=$legacyOrUnknown deve usar emojis como PADRAO",
                ConversationStyles.usesDecorativeEmojis(legacyOrUnknown),
            )
            assertEquals(
                "preset=$legacyOrUnknown deve usar rótulo do PADRAO",
                "Com emojis",
                ConversationStyles.label(legacyOrUnknown),
            )
        }
        assertEquals(ConversationStyles.PADRAO, ConversationStyles.normalize(null))
    }

    @Test
    fun `entity validation accepts every adega preset id`() {
        ConversationStyles.presetIds.forEach { preset ->
            ConversationPreferencesEntity(stylePresetId = preset)
        }
    }
}
