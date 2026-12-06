package io.github.namanwtf.kaon.gestures

/**
 * "Delete previous word" (flick left): how many UTF-16 chars before the caret to delete.
 *
 * Rules, applied to the text before the caret, walking backwards by clusters (so emoji and surrogate pairs are
 * never split):
 *  1. Trailing spaces/tabs are deleted together with the unit that precedes them: `"hello world  |"` -> `"hello "`.
 *  2. If, after those spaces, the previous character is a line break, only the spaces plus that ONE line break go
 *     (`\r\n` counts as one): `"foo\n|"` -> `"foo|"`, so a flick never eats a word and a paragraph break at once.
 *  3. Then exactly one unit is deleted:
 *     - a **word**: letters, digits, `_` and combining marks (so Hindi/Hinglish syllables stay whole). An apostrophe
 *       between letters (`don't`, `it's`, curly too) and a `.`/`,` between digits (`3.14`, `1,000`) belong to the word.
 *       A leading `#` or `@` directly attached to the word goes with it (`#kaon`, `@name`). Hyphens and slashes are
 *       separators (`well-known` deletes `known`).
 *     - an **emoji cluster**: exactly one visible emoji (ZWJ family, flag, skin tone, keycap), not the whole run.
 *     - a **punctuation run**: consecutive punctuation/symbol characters (`...`, `?!`, `)`), not including emoji.
 *  4. Only whitespace before the caret: all of it is deleted (nothing else to delete).
 *
 * Pure function of the text; the app should pass `getTextBeforeCursor(MAX_LOOKBACK)`. At most [MAX_LOOKBACK] chars
 * are examined, so a longer word is deleted in pieces of that size (desired for pasted garbage) and the cost is
 * bounded whatever the caller passes.
 */
object DeleteWordLogic {

    private enum class Cls { SPACE, NEWLINE, WORD, EMOJI, PUNCT }

    private fun isNewline(cp: Int) = cp == '\n'.code || cp == '\r'.code || cp == 0x2028 || cp == 0x2029 || cp == 0x85

    private fun isApostrophe(cp: Int) = cp == '\''.code || cp == 0x2019 || cp == 0x02BC

    private fun isWordCp(cp: Int): Boolean {
        if (cp == '_'.code) return true
        if (Character.isLetterOrDigit(cp)) return true
        return when (Character.getType(cp).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> false
        }
    }

    /**
     * A cluster that starts with a digit, `#` or `*` but carries U+20E3 (combining enclosing keycap) or U+FE0F (emoji
     * presentation selector) is an emoji (`1️⃣`), not a word or punctuation.
     */
    private fun isKeycapOrEmojiPresentation(text: CharSequence, start: Int): Boolean {
        val first = Character.codePointAt(text, start)
        if (Graphemes.isEmojiBase(first)) return false // already an emoji
        val end = Graphemes.nextBoundary(text, start)
        var i = start + Character.charCount(first)
        while (i < end) {
            val cp = Character.codePointAt(text, i)
            if (cp == 0x20E3 || cp == 0xFE0F) return true
            i += Character.charCount(cp)
        }
        return false
    }

    /** Classifies the cluster [start, end). A cluster is classified by its first code point (marks follow a base). */
    private fun classify(text: CharSequence, start: Int): Cls {
        val cp = Character.codePointAt(text, start)
        if (isKeycapOrEmojiPresentation(text, start)) return Cls.EMOJI
        return when {
            isNewline(cp) -> Cls.NEWLINE
            Graphemes.isEmojiBase(cp) -> Cls.EMOJI
            Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> Cls.SPACE
            isWordCp(cp) -> Cls.WORD
            // a lone ZWJ/ZWNJ/format char: treat as part of a word so it does not become a punctuation unit
            Character.getType(cp).toByte() == Character.FORMAT -> Cls.WORD
            else -> Cls.PUNCT
        }
    }

    /** Only this many chars before the caret are examined (a longer run is deleted in pieces of about this size). */
    const val MAX_LOOKBACK = 256

    fun charsToDelete(textBeforeCursor: CharSequence): Int {
        val full = textBeforeCursor.length
        if (full == 0) return 0
        // Cap the lookback; never start inside a surrogate pair.
        var from = (full - MAX_LOOKBACK).coerceAtLeast(0)
        if (from > 0 && Character.isLowSurrogate(textBeforeCursor[from]) &&
            Character.isHighSurrogate(textBeforeCursor[from - 1])
        ) from--
        val t: CharSequence = if (from == 0) textBeforeCursor else textBeforeCursor.subSequence(from, full)
        val end = t.length
        var i = end

        // 1. trailing horizontal whitespace
        while (i > 0) {
            val p = Graphemes.prevBoundary(t, i)
            if (classify(t, p) == Cls.SPACE) i = p else break
        }
        if (i == 0) return end

        // 2. one line break (with the spaces after it)
        run {
            val p = Graphemes.prevBoundary(t, i)
            if (classify(t, p) == Cls.NEWLINE) return end - p
        }

        // 3. one unit
        val firstStart = Graphemes.prevBoundary(t, i)
        return when (classify(t, firstStart)) {
            Cls.EMOJI -> end - firstStart
            Cls.WORD -> end - wordStart(t, i)
            Cls.PUNCT -> end - punctStart(t, i)
            else -> end - firstStart // unreachable (SPACE/NEWLINE handled above); delete one cluster
        }
    }

    /**
     * Like [charsToDelete], for [words] units one after the other (a run of quick swipes, see [DeleteRun]): the characters
     * that removing [words] units from the end of [textBeforeCursor] takes. Stops early at the start of the text. Each unit
     * follows the rules above, so a run never splits an emoji or merges a line break with a word.
     */
    fun charsToDelete(textBeforeCursor: CharSequence, words: Int): Int {
        if (words <= 1) return charsToDelete(textBeforeCursor)
        var total = 0
        var remaining: CharSequence = textBeforeCursor
        repeat(words) {
            val n = charsToDelete(remaining)
            if (n <= 0) return total
            total += n
            remaining = remaining.subSequence(0, remaining.length - n)
        }
        return total
    }

    private fun cpAt(t: CharSequence, i: Int) = Character.codePointAt(t, i)

    private fun wordStart(t: CharSequence, endExclusive: Int): Int {
        var i = endExclusive
        while (i > 0) {
            val p = Graphemes.prevBoundary(t, i)
            val cls = classify(t, p)
            if (cls == Cls.WORD) {
                i = p
                continue
            }
            // inner punctuation: apostrophe between letters, '.' ',' between digits
            if (cls == Cls.PUNCT && p > 0 && i < endExclusive) {
                val cp = cpAt(t, p)
                val before = Graphemes.prevBoundary(t, p)
                val afterCp = cpAt(t, i)
                val beforeCp = cpAt(t, before)
                val ok = when {
                    isApostrophe(cp) -> Character.isLetter(beforeCp) && Character.isLetter(afterCp)
                    cp == '.'.code || cp == ','.code -> Character.isDigit(beforeCp) && Character.isDigit(afterCp)
                    else -> false
                }
                if (ok) {
                    i = p
                    continue
                }
            }
            // '#' / '@' attached to the front of the word
            if (cls == Cls.PUNCT && i < endExclusive) {
                val cp = cpAt(t, p)
                if (cp == '#'.code || cp == '@'.code) {
                    val before = if (p > 0) Graphemes.prevBoundary(t, p) else -1
                    if (before < 0 || classify(t, before).let { it == Cls.SPACE || it == Cls.NEWLINE }) i = p
                }
            }
            break
        }
        return i
    }

    private fun punctStart(t: CharSequence, endExclusive: Int): Int {
        var i = endExclusive
        while (i > 0) {
            val p = Graphemes.prevBoundary(t, i)
            if (classify(t, p) == Cls.PUNCT) i = p else break
        }
        return i
    }
}
