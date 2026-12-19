package io.github.namanwtf.kaon.keyboard

import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds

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

        /** The start of the bracket of a layout that types a language in Latin letters and writes it in its own script. */
        private const val TRANSLIT_BRACKET = "Latin →"

        /** Layout words: a bracket that names one of these (or is all capitals, like QWERTY, ЙЦУКЕН, БДС) is a layout, not a region. */
        private val LAYOUT_WORDS = setOf("dvorak", "colemak", "workman", "bepo", "bépo", "neo", "inscript", "standard", "phonetic", "abnt2", "jcuken")

        private fun isLayoutWord(bracket: String): Boolean {
            val first = bracket.substringBefore(',').trim()
            if (first.isEmpty()) return false
            // "Hindi (Latin → देवनागरी)": typed in Latin letters, written in another script, a way of typing the language
            if (first.startsWith(TRANSLIT_BRACKET, ignoreCase = true)) return true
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

        /**
         * [base] with the languages typed at once with it ("Type in several languages at once"): their names ([partnerNames],
         * layout names such as "Hinglish" or "Español (QWERTY)") as the second, quieter part, after a variant [base] already
         * had: "English · Hinglish". The label names every language the keys type now; it does not change from word to word.
         */
        fun mixed(base: SpaceBarText, partnerNames: List<String>): SpaceBarText {
            val names = partnerNames.map { languageOf(it) }.filter { it.isNotEmpty() && it != base.language }.distinct()
            if (names.isEmpty()) return base
            val variant = (listOf(base.variant).filter { it.isNotEmpty() } + names).joinToString(SEPARATOR)
            return SpaceBarText(base.language, variant, base.layoutName)
        }

        /** "el_greek" -> "Greek": the part of the id after the language, for layouts that have no name of their own to show. */
        private fun idTail(id: String): String = id.substringAfter('_', "").replace('_', ' ').replaceFirstChar { it.titlecase() }

        /**
         * @param current the layout now in use
         * @param enabled every layout the user cycles through (the current one included or not)
         *
         * With two enabled layouts of one language the current one also shows its layout, so that the two bars differ: the
         * bracket if it has one and the other does not say the same, otherwise the tail of the layout's id.
         */
        fun of(current: KeyboardLayout, enabled: List<KeyboardLayout>, nameOf: (String) -> String? = NO_NAMES): SpaceBarText =
            ofNames(current.id, current.name, enabled.map { it.id to it.name }, nameOf)

        private val NO_NAMES: (String) -> String? = { null }

        /**
         * [of] on ids and names alone: [enabled] holds (id, name) pairs. A layout of the user's own shows its base layout's
         * language, as the built-in layouts do, and its own name as the layout part: [nameOf] gives the name of a built-in
         * layout by id (without it, a custom layout's own name is read as any layout name).
         */
        internal fun ofNames(currentId: String, currentName: String, enabled: List<Pair<String, String>>, nameOf: (String) -> String? = NO_NAMES): SpaceBarText {
            fun baseName(id: String) = if (CustomLayoutIds.isCustom(id)) nameOf(CustomLayoutIds.baseOf(id)) else null
            fun languageFor(id: String, name: String) = languageOf(baseName(id) ?: name)
            fun layoutFor(id: String, name: String) = if (baseName(id) != null) name.trim() else layoutOf(name)
            val language = languageFor(currentId, currentName)
            val layout = layoutFor(currentId, currentName)
            val others = enabled.filter { it.first != currentId && languageFor(it.first, it.second) == language }
            if (others.isEmpty()) return SpaceBarText(language, "", layout)
            var variant = shortVariant(layout)
            // the same layout text on the other (or none on both): the id tells them apart
            val taken = others.map { shortVariant(layoutFor(it.first, it.second)) }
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

    /** Worked out against the key over every colour the keyboard's background can show (see [ThemeContrast.spaceBarText]). */
    fun main(theme: io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme): Int = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.spaceBarName(theme)
    fun variant(theme: io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme): Int = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.spaceBarVariant(theme)
}
