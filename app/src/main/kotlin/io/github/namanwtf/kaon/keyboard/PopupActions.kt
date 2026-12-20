package io.github.namanwtf.kaon.keyboard

/**
 * Entries of a long-press popup that do something instead of typing a character: open Kaon's settings, open the emoji panel,
 * show the system's keyboard picker. Each is one character of Unicode's private use area, so it can never be a character a
 * layout means to type; the keyboard view draws its icon and reports it with [KeyboardListener.onPopupAction] (never as text).
 */
object PopupActions {
    const val SETTINGS = "\uE0A1"
    const val EMOJI = "\uE0A2"
    const val KEYBOARDS = "\uE0A3"

    /** The clipboard history's panel (only while "Keep a clipboard history" is on, where it may be shown). */
    const val CLIPBOARD = "\uE0A4"

    val ALL = listOf(SETTINGS, EMOJI, KEYBOARDS, CLIPBOARD)

    fun isAction(item: String): Boolean = item.length == 1 && item[0] in '\uE0A1'..'\uE0A4'
}
