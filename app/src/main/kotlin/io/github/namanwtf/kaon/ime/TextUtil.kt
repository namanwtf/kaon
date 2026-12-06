package io.github.namanwtf.kaon.ime

/** Small text helpers shared by the typing logic. Pure. */
object TextUtil {
    const val SENTENCE_END = ".!?…。।؟"

    /** Closing punctuation that eats the automatically inserted space before it. */
    const val SMART_CLOSERS = ".,!?;:)]}%…।؟،؛。"

    /** Punctuation after which the next word gets its space back (see [InputLogic]). */
    const val SPACE_AFTER = ".,!?;:।؟،؛"

    /** Characters that may follow a word and still allow ". " by double space. */
    const val PERIOD_AFTER = ")]}'\"%’”"

    /** Characters before which a pending space is inserted. */
    const val OPENERS = "([{\"“‘¿¡"

    fun isApostrophe(cp: Int) = cp == '\''.code || cp == 0x2019

    /** The Catalan middle dot of "l·l" (col·legi): a word character inside a word, like an apostrophe. */
    fun isMiddleDot(cp: Int) = cp == 0x00B7

    fun isLetterOrMark(cp: Int): Boolean {
        if (Character.isLetter(cp)) return true
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }
    }

    /**
     * Whether code point [cp] belongs to a word. Digits, apostrophes and the middle dot only count inside a word
     * ([inWord] = a word is being typed), so "123" and "'quoted'" do not start composing but "don't" and "abc1" stay whole.
     */
    fun isWordCodePoint(cp: Int, inWord: Boolean): Boolean {
        if (isLetterOrMark(cp)) return true
        if (!inWord) return false
        return Character.isDigit(cp) || isApostrophe(cp) || isMiddleDot(cp)
    }

    /** True if [text] is exactly one word character (see [isWordCodePoint]). Longer strings never are. */
    fun isWordText(text: String, inWord: Boolean): Boolean {
        if (text.isEmpty()) return false
        val cp = text.codePointAt(0)
        if (Character.charCount(cp) != text.length) return false
        return isWordCodePoint(cp, inWord)
    }

    /**
     * Characters that join a word to the token before it: the "gmail" of john@gmail.com, the "ms" of 5ms, the "tag" of #tag,
     * the "app" of kaon.app, a path, a snake_case name, a compound. A word typed right after one is a piece of a larger token,
     * not a free word, so it is not auto-corrected (which includes forcing the dictionary's capitals on it: "gmail" stays
     * "gmail"). The automatic shift for a sentence start is a separate matter and is not touched.
     */
    const val TOKEN_JOINERS = "@#/\\_.-:&+=~"

    /**
     * Whether the word of [wordLength] characters at the end of [before] is glued to the token before it: the character
     * right before it is a digit or one of [TOKEN_JOINERS]. False when the word starts the text.
     */
    fun gluedToToken(before: CharSequence, wordLength: Int): Boolean {
        val i = before.length - wordLength - 1
        if (i < 0) return false
        val c = before[i]
        return c.isDigit() || TOKEN_JOINERS.indexOf(c) >= 0
    }

    /**
     * Whether the word of [wordLength] characters at the end of [before] continues a word: the character right before it is
     * a letter or a mark ("ing" typed right after "work"). An apostrophe does not count: before a word it is an opening quote.
     */
    fun continuesWord(before: CharSequence, wordLength: Int): Boolean {
        val end = before.length - wordLength
        if (end <= 0) return false
        return endsInWord(before, end)
    }

    /**
     * Whether the text up to [end] ends in a letter, or in combining marks that belong to a letter (the vowel signs that end
     * most Hindi words are marks). Emoji presentation marks (variation selectors U+FE0E/U+FE0F, the keycap U+20E3) never
     * count, so "love you \u2764\uFE0F" does not end in a word, and a mark with no letter under it does not either.
     */
    fun endsInWord(before: CharSequence, end: Int): Boolean {
        var i = minOf(end, before.length)
        while (i > 0) {
            val cp = Character.codePointBefore(before, i)
            if (Character.isLetter(cp)) return true
            if (!isCombiningMark(cp) || cp == 0xFE0E || cp == 0xFE0F || cp == 0x20E3) return false
            i -= Character.charCount(cp)
        }
        return false
    }

    private fun isCombiningMark(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }

    private fun isWordish(cp: Int) = isLetterOrMark(cp) || Character.isDigit(cp) || isApostrophe(cp) || isMiddleDot(cp)

    /** The word at the end of [before] (letters, marks, and digits/apostrophes inside it), at most [max] characters. */
    fun trailingWord(before: CharSequence, max: Int = 48): String {
        var i = before.length
        while (i > 0 && before.length - i < max) {
            val cp = Character.codePointBefore(before, i)
            if (!isWordish(cp)) break
            i -= Character.charCount(cp)
        }
        // a word starts with a letter
        while (i < before.length && !isLetterOrMark(Character.codePointAt(before, i))) {
            i += Character.charCount(Character.codePointAt(before, i))
        }
        return before.subSequence(i, before.length).toString()
    }

    /**
     * The last [n] words before the cursor, oldest first, ignoring the last [skipTail] characters (the composing word).
     * Stops at a sentence end or a line break: words from an earlier sentence are not context.
     */
    fun previousWords(before: CharSequence, skipTail: Int, n: Int = 2): List<String> {
        var i = (before.length - skipTail).coerceAtLeast(0)
        val words = ArrayList<String>(n)
        while (words.size < n) {
            var broke = false
            while (i > 0) {
                val cp = Character.codePointBefore(before, i)
                if (isWordish(cp)) break
                if (cp < 0x10000 && (SENTENCE_END.indexOf(cp.toChar()) >= 0 || cp == '\n'.code)) broke = true
                i -= Character.charCount(cp)
            }
            if (i == 0 || broke) break
            val end = i
            while (i > 0) {
                val cp = Character.codePointBefore(before, i)
                if (!isWordish(cp)) break
                i -= Character.charCount(cp)
            }
            words.add(0, before.subSequence(i, end).toString())
        }
        return words
    }
}
