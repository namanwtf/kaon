package io.github.namanwtf.kaon.ime

/**
 * Elision in French, Italian and Catalan: "l'homme", "dell'arte", "qu'il". The typed word then has two parts, the
 * article, pronoun or preposition ending in an apostrophe and the word after it. Dictionaries hold the words, not the
 * glued forms, so prediction works on the part after the apostrophe and puts the head back in front of every suggestion.
 * Learning and next-word context use the part after the apostrophe as well.
 *
 * Only the known heads of [HEADS] are split ("aujourd'hui" and English words like "don't" stay whole), and English keeps
 * its apostrophes inside words: only the languages in [HEADS] are touched.
 */
object Elision {
    private val HEADS: Map<String, Set<String>> = mapOf(
        "fr" to setOf("l", "d", "j", "n", "s", "c", "m", "t", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu", "presqu", "quelqu"),
        "it" to setOf(
            "l", "un", "dell", "nell", "sull", "all", "dall", "quest", "quell", "c", "v", "m", "t", "s", "d", "anch", "com",
            "dov", "cos", "sant", "bell", "quant", "tutt", "nient", "gl",
        ),
        "ca" to setOf("l", "d", "m", "t", "s", "n"),
    )

    /** Dictionary languages with elision. */
    val LANGUAGES: Set<String> get() = HEADS.keys

    fun applies(language: String) = language in HEADS

    /** The elision heads of [language] ("l", "qu", ...), lower case; empty for a language without elision. */
    fun heads(language: String): Set<String> = HEADS[language].orEmpty()

    /** The text up to and including the apostrophe (as typed, ' or the typographic one) and the rest. */
    class Parts(val head: String, val tail: String)

    /**
     * Splits [word] after the apostrophe when what comes before it is an elision head of [language].
     * Returns null for words without an apostrophe, other heads, or languages without elision.
     */
    fun split(word: String, language: String): Parts? {
        val heads = HEADS[language] ?: return null
        val at = word.indexOfFirst { it == '\'' || it == '’' }
        if (at < 1 || word.substring(0, at).lowercase() !in heads) return null
        return Parts(word.substring(0, at + 1), word.substring(at + 1))
    }

    /** [word] without its elision head ("l'homme" -> "homme"), unchanged when there is none. */
    fun content(word: String, language: String): String = split(word, language)?.tail ?: word
}
