package com.barberflow.app.conversation

/**
 * Estilos de texto da conversa da adega: apenas "Com emojis" ([PADRAO]) e "Sem emojis" ([ENXUTO]).
 * Qualquer valor desconhecido ou legado salvo em `conversation_preferences.stylePresetId`
 * cai em [PADRAO] sem falhar.
 */
object ConversationStyles {
    const val PADRAO = "PADRAO"
    const val ENXUTO = "ENXUTO"

    val presetIds: List<String> = listOf(PADRAO, ENXUTO)

    fun normalize(presetId: String?): String = when (presetId) {
        ENXUTO -> ENXUTO
        else -> PADRAO
    }

    fun label(id: String): String = when (normalize(id)) {
        ENXUTO -> "Sem emojis"
        else -> "Com emojis"
    }

    /**
     * Emojis decorativos ficam ligados em [PADRAO] (e em qualquer valor desconhecido/legado)
     * e desligados em [ENXUTO]. As teclas numeradas (`0️⃣`..`🔟`) sempre permanecem.
     */
    fun usesDecorativeEmojis(presetId: String): Boolean = normalize(presetId) != ENXUTO
}
