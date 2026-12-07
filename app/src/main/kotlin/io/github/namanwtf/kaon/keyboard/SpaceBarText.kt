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

        /** Layout words: a bracket that names one of these (or is all capitals, like QWERTY, ЙЦУКЕН, БДС) is a layout, not a region. */
        private val LAYOUT_WORDS = setOf("dvorak", "colemak", "workman", "bepo", "bépo", "neo", "inscript", "standard", "phonetic", "abnt2", "jcuken")

        private fun isLayoutWord(bracket: String): Boolean {
            val first = bracket.substringBefore(',').trim()
            if (first.isEmpty()) return false
            if (first.lowercase() in LAYOUT_WORDS) return true
            return first.any { it.isLetter() } && first.all { !it.isLetter() || it.isUpperCase() }
        }

        /** The bracket of a name and where it starts, or null if the name has none ("Português (Brasil)" has one, "English" none). */
        private fun bracketOf(name: String): Pair<Int, String>? {
            val open = name.lastIndexOf('(')
            val close = name.lastIndexOf(')')
            return if (open >= 0 && close > open) open to name.substring(open + 1, close).trim() else null
        }

        /**
         * "English (QWERTY)" -> "English"; a name without brackets is the language; a bracket that is no layout word is a
         * region and stays in the name ("Português (Brasil)" is the language Português of Brazil).
         */
        fun languageOf(layoutName: String): String {
            val b = bracketOf(layoutName) ?: return layoutName.trim()
            return if (isLayoutWord(b.second)) layoutName.substring(0, b.first).trim().ifEmpty { layoutName.trim() } else layoutName.trim()
        }

        /** "English (QWERTY)" -> "QWERTY"; "हिन्दी (InScript, experimental)" -> "InScript, experimental"; none or a region -> "". */
        fun layoutOf(layoutName: String): String {
            val b = bracketOf(layoutName) ?: return ""
            return if (isLayoutWord(b.second)) b.second else ""
        }

        /** The short form shown on the bar: "InScript, experimental" -> "InScript". */
        fun shortVariant(variant: String): String = variant.substringBefore(',').trim()

        /** "el_greek" -> "Greek": the part of the id after the language, for layouts that have no name of their own to show. */
        private fun idTail(id: String): String = id.substringAfter('_', "").replace('_', ' ').replaceFirstChar { it.titlecase() }

        /**
         * @param current the layout now in use
         * @param enabled every layout the user cycles through (the current one included or not)
         *
         * With two enabled layouts of one language the current one also shows its layout, so that the two bars differ: the
         * bracket if it has one and the other does not say the same, otherwise the tail of the layout's id.
         */
        fun of(current: KeyboardLayout, enabled: List<KeyboardLayout>): SpaceBarText =
            ofNames(current.id, current.name, enabled.map { it.id to it.name })

        /** [of] on ids and names alone: [enabled] holds (id, name) pairs. */
        internal fun ofNames(currentId: String, currentName: String, enabled: List<Pair<String, String>>): SpaceBarText {
            val language = languageOf(currentName)
            val layout = layoutOf(currentName)
            val others = enabled.filter { it.first != currentId && languageOf(it.second) == language }
            if (others.isEmpty()) return SpaceBarText(language, "", layout)
            var variant = shortVariant(layout)
            // the same layout text on the other (or none on both): the id tells them apart
            val taken = others.map { shortVariant(layoutOf(it.second)) }
            if (variant in taken) variant = idTail(currentId)
            return SpaceBarText(language, variant, layout)
        }
    }
}

/** The colours of the space bar's text: calm, but always readable on the key whatever the theme. */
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

    fun main(theme: io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme): Int = readable(fill(theme), theme.keyText, 0.55f, MAIN_CONTRAST)
    fun variant(theme: io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme): Int = readable(fill(theme), theme.keyText, 0.40f, VARIANT_CONTRAST)

    /** The space bar as it looks: a see-through key of a gallery theme over the theme's background (opaque keys are unchanged). */
    private fun fill(theme: io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme): Int =
        io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.over(theme.keyFill, theme.background or (0xFF shl 24))
}
