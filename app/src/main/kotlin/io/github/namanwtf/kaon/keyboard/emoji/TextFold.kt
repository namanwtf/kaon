package io.github.namanwtf.kaon.keyboard.emoji

import java.text.Normalizer

/**
 * Folds a typed word to the form the emoji word lists are written in (tools/emoji/build_emoji.py folds the same way): lower
 * case, accents removed, a trailing possessive ('s) dropped, apostrophes removed. "Don't" and "DON'T" are "dont", "Café" is "cafe".
 */
object TextFold {
    /** Longest word that is looked at; a longer one cannot be in the lists. */
    const val MAX_WORD = 24

    /**
     * Folds [word] into [out] (at least [MAX_WORD] chars) and returns the folded length, or -1 when the word cannot be a list
     * word (empty, too long, or holding something other than letters and digits). The common case, plain ASCII, allocates nothing.
     */
    fun foldInto(word: CharSequence, out: CharArray): Int {
        var end = word.length
        if (end == 0 || end > MAX_WORD + 2) return -1
        // a trailing possessive: "love's" is "love"
        if (end >= 3 && (word[end - 1] == 's' || word[end - 1] == 'S') && isApostrophe(word[end - 2])) end -= 2
        var n = 0
        for (i in 0 until end) {
            val c = word[i]
            when {
                c in 'a'..'z' || c in '0'..'9' -> {
                    if (n >= MAX_WORD) return -1
                    out[n++] = c
                }
                c in 'A'..'Z' -> {
                    if (n >= MAX_WORD) return -1
                    out[n++] = c + 32
                }
                isApostrophe(c) -> {}
                c.code < 128 -> return -1
                else -> return foldSlow(word, end, out)
            }
        }
        return if (n == 0) -1 else n
    }

    /** Non-ASCII letters: decomposed and stripped of accents (allocates, but only for words that are not plain ASCII). */
    private fun foldSlow(word: CharSequence, end: Int, out: CharArray): Int {
        val d = Normalizer.normalize(word.subSequence(0, end).toString().lowercase(java.util.Locale.ROOT), Normalizer.Form.NFD)
        var n = 0
        for (c in d) {
            when {
                c in 'a'..'z' || c in '0'..'9' -> {
                    if (n >= MAX_WORD) return -1
                    out[n++] = c
                }
                isApostrophe(c) || Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> {}
                else -> return -1
            }
        }
        return if (n == 0) -1 else n
    }

    /** The folded form of [word] as a string, or null (a convenience for tests and tools; [foldInto] is for typing). */
    fun fold(word: CharSequence): String? {
        val buf = CharArray(MAX_WORD)
        val n = foldInto(word, buf)
        return if (n < 0) null else String(buf, 0, n)
    }

    private fun isApostrophe(c: Char) = c == '\'' || c == '’' || c == 'ʼ' || c == '`'
}
