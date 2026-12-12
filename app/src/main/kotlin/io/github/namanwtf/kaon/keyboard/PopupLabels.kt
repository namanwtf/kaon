package io.github.namanwtf.kaon.keyboard

/**
 * What a long-press entry shows when the character it types cannot be seen: the zero-width non-joiner and joiner of the
 * Indic InScript layouts added after 0.1.30 are shown by their short names, and the Urdu harakat on a dotted circle. Every
 * other entry is shown as it is (the same string). Pure.
 */
object PopupLabels {
    const val ZWNJ = "‌"
    const val ZWJ = "‍"

    fun shown(item: String): String = when {
        item == ZWNJ -> "ZWNJ"
        item == ZWJ -> "ZWJ"
        isHaraka(item) -> "\u25CC$item"
        else -> item
    }

    /** True if [item] is shown by a name ([shown] gives ZWNJ or ZWJ), drawn smaller than a character. */
    fun isName(item: String): Boolean = item == ZWNJ || item == ZWJ

    /** One Arabic haraka (zabar U+064E ... and khari zabar U+0670), as only the Urdu layout added after 0.1.30 offers: drawn on a dotted circle. */
    private fun isHaraka(item: String): Boolean = item.length == 1 && (item[0] in '\u064B'..'\u065F' || item[0] == '\u0670')
}
