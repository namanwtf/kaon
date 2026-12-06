package io.github.namanwtf.kaon.keyboard

import java.text.BreakIterator

/**
 * Chooses what the space bar shows so the text never spills over the keys beside it.
 *
 * A layout name can be long ("English (QWERTY)") while the space bar is narrow on layouts that squeeze comma, slash and
 * ".com" around it. The full name is used when it fits; otherwise the part before a bracket ("English"); otherwise as many
 * characters as fit, ending in an ellipsis; and nothing at all when not even that fits.
 */
internal object SpaceLabel {
    private const val ELLIPSIS = "…"

    fun fit(label: String, available: Float, measure: (String) -> Float): String {
        if (label.isEmpty() || available <= 0f) return ""
        if (measure(label) <= available) return label
        val short = label.substringBefore('(').trim()
        if (short.isNotEmpty() && measure(short) <= available) return short
        val base = short.ifEmpty { label }
        // Cut only between user-perceived characters, so a Hindi conjunct, a combining mark or an emoji is never split.
        val breaks = BreakIterator.getCharacterInstance().apply { setText(base) }
        breaks.last()
        while (true) {
            val n = breaks.previous()
            if (n <= 0 || n == BreakIterator.DONE) break
            val head = base.substring(0, n).trimEnd()
            if (head.isEmpty() || endsInJoiner(head.last())) continue
            val cut = head + ELLIPSIS
            if (measure(cut) <= available) return cut
        }
        return ""
    }

    /**
     * True for a virama (the mark that joins a consonant to the next one in Indic scripts) or a zero-width joiner. A cut right
     * after one leaves a half letter, and not every platform's [BreakIterator] knows that, so it is checked here as well.
     */
    private fun endsInJoiner(ch: Char): Boolean = when (ch) {
        '\u094D', '\u09CD', '\u0A4D', '\u0ACD', '\u0B4D', '\u0BCD', '\u0C4D', '\u0CCD', '\u0D4D', '\u0DCA',
        '\u0E3A', '\u1039', '\u200D' -> true
        else -> false
    }
}
