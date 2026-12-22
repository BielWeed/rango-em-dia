package com.barberflow.app.conversation

/**
 * Constantes e helpers de paginação e formatação para menus numerados (`0️⃣`..`🔟`)
 * usados pelo motor de conversa da adega.
 */
object MenuCopy {
    const val MAX_PAGE_OPTIONS = 10
    const val FIRST_PAGE_OPTIONS = 9
    const val MIDDLE_PAGE_OPTIONS = 8
    const val LAST_PAGE_MAX_OPTIONS = 9
    const val MORE_OPTIONS_LABEL = "Ver mais"
    const val PREVIOUS_OPTIONS_LABEL = "Anteriores"

    fun numberPrefix(index: Int): String = when (index) {
        0 -> "0️⃣"
        1 -> "1️⃣"
        2 -> "2️⃣"
        3 -> "3️⃣"
        4 -> "4️⃣"
        5 -> "5️⃣"
        6 -> "6️⃣"
        7 -> "7️⃣"
        8 -> "8️⃣"
        9 -> "9️⃣"
        10 -> "🔟"
        else -> "*$index.*"
    }
}

/** Joins the screen bands (question, options, instruction) with a newline, skipping blank bands. */
internal fun joinBands(vararg bands: String): String = bands.filter { it.isNotBlank() }.joinToString("\n")

/** Joins visual WhatsApp message blocks with a blank line between them, skipping blank blocks. */
internal fun joinBlocks(vararg blocks: String): String = blocks.filter { it.isNotBlank() }.joinToString("\n\n")

/**
 * Paginates any ordered list of menu items so each page keeps at most 10 numbered options (1️⃣…🔟):
 * - Page 1: all items if `size <= 10`; otherwise 9 items (+ 🔟 Ver mais).
 * - Next pages: all remaining if `<= 9` (+ Anteriores); otherwise 8 items (+ 9️⃣ Ver mais + 🔟 Anteriores).
 */
internal fun <T> paginateMenuItems(items: List<T>): List<List<T>> {
    if (items.isEmpty()) return emptyList()
    if (items.size <= MenuCopy.MAX_PAGE_OPTIONS) return listOf(items.toList())
    val pages = mutableListOf<List<T>>()
    pages += items.subList(0, MenuCopy.FIRST_PAGE_OPTIONS).toList()
    var cursor = MenuCopy.FIRST_PAGE_OPTIONS
    while (cursor < items.size) {
        val remaining = items.size - cursor
        val take = if (remaining <= MenuCopy.LAST_PAGE_MAX_OPTIONS) {
            remaining
        } else {
            MenuCopy.MIDDLE_PAGE_OPTIONS
        }
        pages += items.subList(cursor, cursor + take).toList()
        cursor += take
    }
    return pages
}
