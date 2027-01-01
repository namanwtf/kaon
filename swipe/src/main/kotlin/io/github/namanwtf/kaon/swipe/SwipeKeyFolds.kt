/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

/**
 * "Swipe through every key" on the Indian-script (InScript) layouts: which keys a swipe passes and which characters fold onto
 * them. Without it (and on every other layout) a swipe passes the keys whose character is a letter only, so on InScript the
 * vowel signs (ा ि ी ...), the virama ् and the anusvara ं are no swipe keys and a word is drawn through its consonants alone;
 * a word with a letter on shift or a long press (the aspirates भ घ ध, the vowels अ आ इ, ष) cannot be swiped at all.
 *
 * With it, on a layout whose keys include a vowel sign of an Indian script ([isIndicLayout]), every letter and mark key of the
 * script is a swipe key and a word is drawn through the keys it is typed with: किताब is क ि त ा ब; a character on a key's shift
 * or long press is drawn through that key ([folds]: भारत is ब ा र त, आप is ा प). Every other layout is as before.
 */
object SwipeKeyFolds {
    /** A character of the Indian scripts' Unicode blocks (Devanagari to Malayalam; Sinhala's block is not included). */
    fun isIndic(c: Char): Boolean = c.code in 0x0900..0x0D7F

    /** A combining mark (a vowel sign, the virama, the anusvara). */
    fun isMark(c: Char): Boolean = when (Character.getType(c).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    /** True if a key of [keys] (each key's text) is a mark of an Indian script: an InScript layout. */
    fun isIndicLayout(keys: List<String>): Boolean = keys.any { it.length == 1 && isIndic(it[0]) && isMark(it[0]) }

    /** True if a key with [text] is one a swipe passes: a letter, or on an InScript layout ([indic]) a mark of its script. */
    fun isSwipeKey(text: String, indic: Boolean): Boolean =
        text.length == 1 && (text[0].isLetter() || indic && isIndic(text[0]) && isMark(text[0]))

    /**
     * The characters typed with a key's shift or long press that are not keys themselves, each with its key: for each key
     * ([keys], its text) the characters of [alternates] (its shifted text and its long-press characters, same index) that are
     * one letter or mark of an Indian script. The first key that has a character wins. Empty when [keys] is no InScript layout.
     */
    fun folds(keys: List<String>, alternates: List<List<String>>): Map<Char, Char> {
        if (!isIndicLayout(keys)) return emptyMap()
        val own = HashSet<Char>()
        for (k in keys) if (isSwipeKey(k, true)) own += k[0]
        val out = LinkedHashMap<Char, Char>()
        for ((i, k) in keys.withIndex()) {
            if (!isSwipeKey(k, true)) continue
            for (a in alternates.getOrNull(i).orEmpty()) {
                if (a.length != 1) continue
                val c = a[0]
                if (!isIndic(c) || !(c.isLetter() || isMark(c)) || c in own || c in out) continue
                out[c] = k[0]
            }
        }
        return out
    }
}
