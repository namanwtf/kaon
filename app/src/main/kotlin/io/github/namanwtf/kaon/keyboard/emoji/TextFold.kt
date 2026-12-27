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

    /**
     * Folds a word of any language for the lists that say "@fold wide" (every language but English; fold_wide in
     * tools/emoji/build_emoji.py folds the same way): lower case; accents removed from Latin letters only ("café" is "cafe",
     * while "дом" and "दिल" keep every letter and sign); ı and İ are i, ł is l, ß is ss, ё is е; the Devanagari nukta,
     * zero-width joiners and apostrophes are dropped and candrabindu is anusvara. No possessive is dropped. Returns the folded
     * length in [out] (at least [MAX_WORD] chars), or -1 when anything but letters, digits and the signs of a script is
     * left, or the word is empty or longer than [MAX_WORD]. Allocates nothing (after a first use that builds the table of
     * accented Latin letters).
     */
    fun foldWideInto(word: CharSequence, out: CharArray): Int {
        val end = word.length
        if (end == 0 || end > MAX_WORD * 2) return -1
        var n = 0
        for (i in 0 until end) {
            val c = word[i]
            if (c in 'a'..'z' || c in '0'..'9') {
                if (n >= MAX_WORD) return -1
                out[n++] = c
                continue
            }
            if (c in 'A'..'Z') {
                if (n >= MAX_WORD) return -1
                out[n++] = c + 32
                continue
            }
            val special = wideSpecial(c)
            if (special != null) {
                if (n + special.length > MAX_WORD) return -1
                for (x in special) out[n++] = x
                continue
            }
            if (isApostrophe(c) || c == '\u093C' || c == '\u200C' || c == '\u200D') continue
            if (Character.isSurrogate(c)) return -1
            val type = Character.getType(c)
            if (type == Character.NON_SPACING_MARK.toInt() && n > 0 && isLatinLetter(out[n - 1])) continue // an accent on its own
            if (isLatinLetter(c)) {
                val low = Character.toLowerCase(c)
                if (low.code < 0xC0) {
                    if (n >= MAX_WORD) return -1
                    out[n++] = low
                    continue
                }
                if (n >= MAX_WORD) return -1
                out[n++] = latinBase(low)
                continue
            }
            val low = Character.toLowerCase(c)
            if (!keptWide(Character.getType(low))) return -1
            if (n >= MAX_WORD) return -1
            out[n++] = low
        }
        // a letter left over from the decomposition of a Latin letter is checked like any other
        for (i in 0 until n) if (!keptWide(Character.getType(out[i]))) return -1
        return if (n == 0) -1 else n
    }

    /** The wide folded form of [word] as a string, or null (for tests and tools; [foldWideInto] is for typing). */
    fun foldWide(word: CharSequence): String? {
        val buf = CharArray(MAX_WORD)
        val n = foldWideInto(word, buf)
        return if (n < 0) null else String(buf, 0, n)
    }

    /**
     * The base letter of an accented Latin letter ("é" is "e"): the letter without the non-spacing marks of its NFD form. Worked
     * out once, on first use, for the two Latin blocks [isLatinLetter] covers (each letter there keeps exactly one base letter),
     * so typing allocates nothing.
     */
    private val latinBases: CharArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
        CharArray(LATIN_A_END - LATIN_START + LATIN_EXT_END - LATIN_EXT_START) { i ->
            val c = (if (i < LATIN_A_END - LATIN_START) LATIN_START + i else LATIN_EXT_START + i - (LATIN_A_END - LATIN_START)).toChar()
            val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            if (base.length == 1) base[0] else c
        }
    }

    private fun latinBase(c: Char): Char = when (c.code) {
        in LATIN_START until LATIN_A_END -> latinBases[c.code - LATIN_START]
        in LATIN_EXT_START until LATIN_EXT_END -> latinBases[LATIN_A_END - LATIN_START + c.code - LATIN_EXT_START]
        else -> c
    }

    private const val LATIN_START = 0xC0
    private const val LATIN_A_END = 0x250
    private const val LATIN_EXT_START = 0x1E00
    private const val LATIN_EXT_END = 0x1F00

    private fun wideSpecial(c: Char): String? = when (c) {
        'ı', 'İ' -> "i"
        'ł', 'Ł' -> "l"
        'ß', 'ẞ' -> "ss"
        'ё', 'Ё' -> "е"
        '\u0901' -> "\u0902"
        else -> null
    }

    private fun isLatinLetter(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c.code in 0xC0..0x24F || c.code in 0x1E00..0x1EFF

    /** Letters, digits and the marks of a script (as WIDE_KEEP in the generator). */
    private fun keptWide(type: Int): Boolean = when (type) {
        Character.UPPERCASE_LETTER.toInt(), Character.LOWERCASE_LETTER.toInt(), Character.TITLECASE_LETTER.toInt(),
        Character.MODIFIER_LETTER.toInt(), Character.OTHER_LETTER.toInt(), Character.DECIMAL_DIGIT_NUMBER.toInt(),
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt() -> true
        else -> false
    }

    private fun isApostrophe(c: Char) = c == '\'' || c == '’' || c == 'ʼ' || c == '`'
}
