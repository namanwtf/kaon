package io.github.namanwtf.kaon.keyboard.custom

/**
 * The ids of the user's own layouts (docs/MULTILANGUAGE.md, "Your own layouts"): `<base>_custom<N>`, the id of the built-in layout
 * it was copied from followed by `_custom` and a number from 1 to [MAX_NUMBER] ("en_qwerty_custom1", "hi_latn_qwerty_custom2").
 *
 * Everything in Kaon that reads a language from a layout id reads its first part (`KdicDictionaries.languageOf`,
 * `Transliteration.isLayout`, the emoji names, the casing locale), so a custom layout keeps its base layout's language for the
 * dictionary, suggestions, swipe words, spell checking and transliteration without any of those knowing about custom layouts.
 * The few rules that name whole layout ids (no automatic capital on InScript, the language packs, the system subtype) ask
 * [baseOf]. A built-in id is its own base: with no custom layout nothing changes. Pure.
 */
object CustomLayoutIds {
    const val MARK = "_custom"
    const val MAX_NUMBER = 99

    /** What a built-in language layout id looks like: a language code and one or more lower-case parts. */
    private val BASE = Regex("[a-z]{2,3}(_[a-z0-9]+)+")
    private val NUMBER = Regex("[1-9][0-9]?")

    /** True if [id] is the id of a custom layout (whether or not it exists). */
    fun isCustom(id: String?): Boolean {
        if (id == null) return false
        val at = id.lastIndexOf(MARK)
        if (at <= 0) return false
        val base = id.substring(0, at)
        val number = id.substring(at + MARK.length)
        return NUMBER.matches(number) && BASE.matches(base) && MARK !in base
    }

    /** The built-in layout a custom layout was made from; any other id is its own base. */
    fun baseOf(id: String): String = if (isCustom(id)) id.substring(0, id.lastIndexOf(MARK)) else id

    /** The id of custom layout number [n] made from [base]. */
    fun make(base: String, n: Int): String {
        require(n in 1..MAX_NUMBER) { "number out of range: $n" }
        val id = "$base$MARK$n"
        require(isCustom(id)) { "not a base layout id: $base" }
        return id
    }

    /** The first free id for a new layout made from [base], given the ids [taken]; null when all [MAX_NUMBER] are used. */
    fun next(base: String, taken: Collection<String>): String? =
        (1..MAX_NUMBER).asSequence().map { make(base, it) }.firstOrNull { it !in taken }

    /**
     * The layouts in use and the one open after the custom layout [deleted] is deleted: where it was in [enabled] its base takes
     * its place (or it simply goes, if the base is in use already), and if it was open ([current]) its base opens instead. The
     * list is never left empty.
     */
    fun afterDelete(enabled: List<String>, current: String, deleted: String): Pair<List<String>, String> {
        val base = baseOf(deleted)
        val next = ArrayList<String>()
        for (id in enabled) {
            val keep = if (id == deleted) base else id
            if (keep !in next) next += keep
        }
        if (next.isEmpty()) next += base
        return next to (if (current == deleted) base else current)
    }
}
