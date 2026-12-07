package io.github.namanwtf.kaon.keyboard.theme

/**
 * The readability rules every theme of the gallery is held to, as data: [check] lists each pair of colours that is drawn one on
 * the other, worked out over every colour the background can take ([Backdrop.samples]) with translucent fills composited
 * the way the canvas does. `ThemeContrastTest` runs it over every theme and variant; docs/THEMES.md has the resulting table.
 */
object ThemeContrast {
    /** WCAG AA for body text: key labels, suggestions, popups. */
    const val TEXT = 4.5

    /** Secondary marks: the small hints on keys, text on a key while it is held down. */
    const val SECONDARY = 3.0

    /** One pair of colours and the weakest contrast it reaches anywhere on the backdrop. */
    data class Pair(val what: String, val ratio: Double, val required: Double) {
        val ok: Boolean get() = ratio + 1e-9 >= required
    }

    /** [fg] painted over the opaque [bg] (source-over, per channel, as Android blends). */
    fun over(fg: Int, bg: Int): Int {
        val a = (fg ushr 24) and 0xFF
        if (a == 255) return fg
        fun ch(shift: Int): Int {
            val f = (fg shr shift) and 0xFF
            val b = (bg shr shift) and 0xFF
            return (f * a + b * (255 - a) + 127) / 255
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** The opaque colours a view can show under its fills: the background, or every sample of the backdrop. */
    fun grounds(t: KeyboardTheme): IntArray = t.backdrop?.samples ?: intArrayOf(t.background or (0xFF shl 24))

    /** Every rule, each at its weakest point. */
    fun check(t: KeyboardTheme): List<Pair> {
        val g = grounds(t)
        fun worst(what: String, required: Double, text: Int, fill: Int, alsoOver: Int? = null): Pair {
            var min = Double.MAX_VALUE
            for (ground in g) {
                val base = if (alsoOver != null) over(alsoOver, ground) else ground
                val surface = over(fill, base)
                min = minOf(min, KeyboardThemes.contrast(over(text, surface), surface))
            }
            return Pair(what, min, required)
        }
        return listOf(
            worst("key label", TEXT, t.keyText, t.keyFill),
            worst("modifier key label", TEXT, t.specialKeyText, t.specialKeyFill),
            worst("enter key label", TEXT, t.accentKeyText, t.accentKeyFill),
            worst("suggestion", TEXT, t.stripText, t.stripBackground),
            worst("corrected suggestion", TEXT, t.stripAccentText, t.stripBackground),
            worst("popup", TEXT, t.popupText, t.popupFill),
            worst("popup selection", TEXT, t.popupHighlightText, t.popupHighlightFill),
            worst("key preview", TEXT, t.previewText, t.previewFill),
            worst("emoji panel tab and buttons", TEXT, t.specialKeyText, t.specialKeyFill, alsoOver = t.stripBackground),
            worst("hint on a key", SECONDARY, t.hintText, t.keyFill),
            worst("key label while pressed", SECONDARY, t.keyText, t.keyFillPressed),
            worst("modifier label while pressed", SECONDARY, t.specialKeyText, t.specialKeyFillPressed),
            worst("enter label while pressed", SECONDARY, t.accentKeyText, t.accentKeyFillPressed),
        )
    }

    /** The weakest contrast of a key's label on its key, over the whole backdrop (the number the gallery promises). */
    fun keyLabel(t: KeyboardTheme): Double = check(t).first().ratio
}
