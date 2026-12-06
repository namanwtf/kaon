package io.github.namanwtf.kaon.keyboard

/**
 * What the space bar says: the language's own name ("English", "Deutsch", "हिन्दी"), and, only when another enabled layout
 * is of the same language, the layout as a small second part ("English · Dvorak"). Pure.
 *
 * @property language the name shown big
 * @property variant the layout, shown small and lighter after the name; empty when it is not needed to tell layouts apart
 * @property layoutName the layout's name when it has one ("QWERTY"), for the spoken description; empty if none
 */
class SpaceBarText(val language: String, val variant: String, val layoutName: String) {
    /** The whole text on one line, as drawn when it fits. */
    val full: String get() = if (variant.isEmpty()) language else "$language$SEPARATOR$variant"

    companion object {
        const val SEPARATOR = " · "

        /** The older look: the whole layout name on the bar ("English (QWERTY)"), no second part. */
        fun full(layout: KeyboardLayout): SpaceBarText = SpaceBarText(layout.name, "", layoutOf(layout.name))

        /** "English (QWERTY)" -> "English"; a name without brackets is the language. */
        fun languageOf(layoutName: String): String = layoutName.substringBefore('(').trim().ifEmpty { layoutName.trim() }

        /** "English (QWERTY)" -> "QWERTY"; "हिन्दी (InScript, experimental)" -> "InScript, experimental"; none -> "". */
        fun layoutOf(layoutName: String): String {
            val open = layoutName.indexOf('(')
            val close = layoutName.lastIndexOf(')')
            return if (open in 0 until close) layoutName.substring(open + 1, close).trim() else ""
        }

        /** The short form shown on the bar: "InScript, experimental" -> "InScript". */
        fun shortVariant(variant: String): String = variant.substringBefore(',').trim()

        /**
         * @param current the layout now in use
         * @param enabled every layout the user cycles through (the current one included or not)
         */
        fun of(current: KeyboardLayout, enabled: List<KeyboardLayout>): SpaceBarText {
            val language = languageOf(current.name)
            val layout = layoutOf(current.name)
            val clash = enabled.any { it.id != current.id && languageOf(it.name) == language }
            return SpaceBarText(language, if (clash) shortVariant(layout) else "", layout)
        }
    }
}

/** The colours of the space bar's text and chevrons: calm, but always readable on the key whatever the theme. */
internal object SpaceBarColors {
    /** WCAG contrast the language name must reach against the key (body text is 4.5). */
    const val MAIN_CONTRAST = 4.5
    const val VARIANT_CONTRAST = 3.0

    /** A blend of the key's own text colour into its fill, as far as needed to reach [minContrast] and no further. */
    fun readable(fill: Int, text: Int, start: Float, minContrast: Double): Int {
        var f = start
        var c = io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme.lerpColor(fill, text, f)
        while (f < 1f && io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes.contrast(c, fill) < minContrast) {
            f = minOf(1f, f + 0.05f)
            c = io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme.lerpColor(fill, text, f)
        }
        return c
    }

    fun main(theme: io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme): Int = readable(theme.keyFill, theme.keyText, 0.55f, MAIN_CONTRAST)
    fun variant(theme: io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme): Int = readable(theme.keyFill, theme.keyText, 0.40f, VARIANT_CONTRAST)
}
