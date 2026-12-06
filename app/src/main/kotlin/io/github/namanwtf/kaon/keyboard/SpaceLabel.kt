package io.github.namanwtf.kaon.keyboard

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
        var n = base.length
        while (n > 1) {
            n--
            val cut = base.substring(0, n).trimEnd() + ELLIPSIS
            if (measure(cut) <= available) return cut
        }
        return ""
    }
}
