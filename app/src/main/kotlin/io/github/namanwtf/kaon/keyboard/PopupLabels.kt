package io.github.namanwtf.kaon.keyboard

/**
 * What a long-press entry shows when the character it types cannot be seen: the zero-width non-joiner and joiner of the
 * Indic InScript layouts added after 0.1.30 are shown by their short names. Every other entry is shown as it is (the same
 * string, so a caller can tell). Pure.
 */
object PopupLabels {
    const val ZWNJ = "‌"
    const val ZWJ = "‍"

    fun shown(item: String): String = when (item) {
        ZWNJ -> "ZWNJ"
        ZWJ -> "ZWJ"
        else -> item
    }
}
