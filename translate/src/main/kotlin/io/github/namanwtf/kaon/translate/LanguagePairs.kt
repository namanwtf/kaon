package io.github.namanwtf.kaon.translate

/**
 * The languages the keyboard's translation bar offers, from the languages on the phone ([installed], in the catalog's order):
 * English and each of them. Every two different ones of these can be translated (through English when neither is English),
 * because a language is only counted as installed with both its directions.
 */
class LanguagePairs(val installed: List<String>) {
    /** English first, then the installed languages; empty when nothing is installed. */
    val languages: List<String> = if (installed.isEmpty()) emptyList() else listOf(ModelCatalog.ENGLISH) + installed.filter { it != ModelCatalog.ENGLISH }

    val available: Boolean get() = languages.size >= 2

    /**
     * The pair the bar starts with: from the language the keyboard types (its code, such as "hi" for Hindi and Hinglish) into
     * English when that language is installed, otherwise from English into the first installed language. Null when nothing is
     * installed.
     */
    fun start(keyboardLanguage: String?): Pair<String, String>? {
        if (!available) return null
        val k = keyboardLanguage?.takeIf { it != ModelCatalog.ENGLISH && it in languages }
        return if (k != null) k to ModelCatalog.ENGLISH else ModelCatalog.ENGLISH to languages[1]
    }

    /** [pair] if both of its languages are still offered (one may have been deleted meanwhile), else [start]. */
    fun keep(pair: Pair<String, String>?, keyboardLanguage: String?): Pair<String, String>? =
        pair?.takeIf { (a, b) -> a != b && a in languages && b in languages } ?: start(keyboardLanguage)

    /** The language after [current] in [languages], skipping [other] (the other side of the pair), round. */
    fun next(current: String, other: String): String {
        if (languages.isEmpty()) return current
        var i = languages.indexOf(current)
        repeat(languages.size) {
            i = (i + 1) % languages.size
            if (languages[i] != other) return languages[i]
        }
        return current
    }

    companion object {
        /**
         * "hi" for a keyboard layout id such as "hi", "hi-latn" (Hinglish) or "en-US"; null for none. Filipino, "fil" on the
         * keyboard, is "tl" in the models' codes.
         */
        fun languageOf(layoutLanguage: String?): String? {
            val code = layoutLanguage?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
            return KEYBOARD_CODES[code] ?: code.takeIf { it.length == 2 && it.all { c -> c in 'a'..'z' } }
        }

        /** The keyboard's language codes that the models name otherwise. */
        private val KEYBOARD_CODES = mapOf("fil" to "tl")
    }
}
