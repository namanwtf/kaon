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

    /** The two parts of the space bar text once fitted: [main] and [variant] (empty when it is left out), and the width of the separator. */
    class Fitted(val main: String, val variant: String) {
        val isEmpty: Boolean get() = main.isEmpty()
    }

    /**
     * Fits "main · variant" into [available]: the variant keeps up to [VARIANT_SHARE] of the width (it is what tells two
     * layouts of one language apart), the name gets the rest and is cut with an ellipsis if it must be. When not even the
     * name fits next to the variant the variant is left out. [measureMain] and [measureVariant] measure in the two sizes.
     */
    fun fitBoth(main: String, variant: String, available: Float, measureMain: (String) -> Float, measureVariant: (String) -> Float): Fitted {
        if (variant.isEmpty()) return Fitted(fit(main, available, measureMain), "")
        val sep = measureVariant(SpaceBarText.SEPARATOR)
        if (measureMain(main) + sep + measureVariant(variant) <= available) return Fitted(main, variant)
        val v = fit(variant, available * VARIANT_SHARE, measureVariant)
        if (v.isNotEmpty()) {
            val m = fit(main, available - sep - measureVariant(v), measureMain)
            // a name cut to nothing but its ellipsis tells nobody anything: leave the variant out instead
            if (m.length > 1 || (m.isNotEmpty() && m != ELLIPSIS)) return Fitted(m, v)
        }
        return Fitted(fit(main, available, measureMain), "")
    }

    private const val VARIANT_SHARE = 0.5f
}
