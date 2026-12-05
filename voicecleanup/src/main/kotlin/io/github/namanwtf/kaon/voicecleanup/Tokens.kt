package io.github.namanwtf.kaon.voicecleanup

internal enum class TK { WORD, NUMBER, PUNCT, NEWLINE }

/**
 * One token of the transcript. [start]/[end] are offsets into the ORIGINAL raw text (tokens created by a rule
 * inherit the offsets of the text they replace) so every edit can be mapped back for undo.
 */
internal class Tok(
    var text: String,
    val kind: TK,
    /** Whether the original had whitespace before this token. */
    var space: Boolean,
    val start: Int,
    val end: Int,
) {
    val norm: String get() = text.lowercase().replace('’', '\'')

    val isWord: Boolean get() = kind == TK.WORD
    val isNumber: Boolean get() = kind == TK.NUMBER
    val isNewline: Boolean get() = kind == TK.NEWLINE
    val isComma: Boolean get() = kind == TK.PUNCT && text == ","

    /** ASCII/Unicode sentence terminators; the "." after an abbreviation is handled by [Tokens.isTerminator]. */
    val isTermPunct: Boolean get() = kind == TK.PUNCT && (text == "." || text == "?" || text == "!" || text == "…" || text == "।")

    val startsUpper: Boolean get() = isWord && text.isNotEmpty() && text[0].isUpperCase()

    override fun toString() = "$text/${kind.name.first()}"
}

internal object Tokens {
    private val ABBREVIATIONS = setOf("mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "mt")

    // ---- hand-written scanner ------------------------------------------------------------------------------------
    // A regex with nested quantifiers overflowed the stack on a few thousand chars of "a-a-a-..." or "1.1.1....".
    // This is a single left-to-right pass: linear time, no recursion, no backtracking.

    private fun cpAt(s: CharSequence, i: Int): Int = Character.codePointAt(s, i)

    private fun isNumeric(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false
    }

    private fun isMark(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    /** Letter, mark, number or underscore. */
    private fun isWordCp(cp: Int): Boolean = cp == '_'.code || Character.isLetter(cp) || isMark(cp) || isNumeric(cp)

    private fun isSpaceCp(cp: Int): Boolean = Character.isWhitespace(cp) || Character.isSpaceChar(cp)

    private fun isApostropheOrHyphen(c: Char) = c == '\'' || c == '’' || c == '-'

    /** End of a run of word code points starting at [i] (== [i] when there is none). */
    private fun wordRunEnd(s: String, i: Int): Int {
        var k = i
        while (k < s.length) {
            val cp = cpAt(s, k)
            if (!isWordCp(cp)) break
            k += Character.charCount(cp)
        }
        return k
    }

    /** End of a run of numeric code points starting at [i]. */
    private fun numberRunEnd(s: String, i: Int): Int {
        var k = i
        while (k < s.length) {
            val cp = cpAt(s, k)
            if (!isNumeric(cp)) break
            k += Character.charCount(cp)
        }
        return k
    }

    /** Letter-dot repeated at least twice ("e.g.", "U.S.") starting at [i]; returns its end or -1. */
    private fun abbreviationEnd(s: String, i: Int): Int {
        var k = i
        var pairs = 0
        while (k < s.length) {
            val cp = cpAt(s, k)
            if (!Character.isLetter(cp)) break
            val d = k + Character.charCount(cp)
            if (d >= s.length || s[d] != '.') break
            k = d + 1
            pairs++
        }
        return if (pairs >= 2) k else -1
    }

    /**
     * Digits with optional ".", "," or ":" groups ("5", "5:30", "1,000.50") that are not directly followed by a
     * letter, mark, digit or underscore; returns the end of the longest such prefix made of whole groups, or -1.
     */
    private fun numberEnd(s: String, i: Int): Int {
        var k = numberRunEnd(s, i)
        if (k == i) return -1
        var best = -1
        while (true) {
            val follows = if (k < s.length) cpAt(s, k) else -1
            if (follows < 0 || !isWordCp(follows)) best = k
            if (k < s.length && (s[k] == '.' || s[k] == ',' || s[k] == ':')) {
                val e = numberRunEnd(s, k + 1)
                if (e > k + 1) {
                    k = e
                    continue
                }
            }
            break
        }
        return best
    }

    /** A word-character run, optionally joined by apostrophes/hyphens to further runs ("don't", "well-known"). */
    private fun wordEnd(s: String, i: Int): Int {
        var k = wordRunEnd(s, i)
        if (k == i) return -1
        while (k + 1 < s.length && isApostropheOrHyphen(s[k])) {
            val e = wordRunEnd(s, k + 1)
            if (e == k + 1) break
            k = e
        }
        return k
    }

    /** Whether the gap [from, to) has a space-like character (a line break alone does not count). */
    private fun hasSpace(raw: String, from: Int, to: Int): Boolean {
        for (k in from until to) if (raw[k] != '\r' && raw[k] != '\n') return true
        return false
    }

    fun tokenize(raw: String): MutableList<Tok> {
        val out = ArrayList<Tok>()
        var i = 0
        var last = 0
        val n = raw.length
        while (i < n) {
            val c = raw[i]
            if (c == '\r' || c == '\n') {
                val e = if (c == '\r' && i + 1 < n && raw[i + 1] == '\n') i + 2 else i + 1
                out += Tok("\n", TK.NEWLINE, hasSpace(raw, last, i), i, e)
                i = e
                last = e
                continue
            }
            val cp = cpAt(raw, i)
            if (isSpaceCp(cp)) {
                i += Character.charCount(cp)
                continue
            }
            var kind = TK.PUNCT
            var e = abbreviationEnd(raw, i)
            if (e > 0) {
                kind = TK.WORD
            } else {
                e = numberEnd(raw, i)
                if (e > 0) {
                    kind = TK.NUMBER
                } else {
                    e = wordEnd(raw, i)
                    if (e > 0) kind = TK.WORD else e = i + Character.charCount(cp)
                }
            }
            out += Tok(raw.substring(i, e), kind, hasSpace(raw, last, i), i, e)
            i = e
            last = e
        }
        return out
    }

    /** True if [i] ends a sentence: ". ? ! ..." (not after an abbreviation like "Dr.") or a line break. */
    fun isTerminator(t: List<Tok>, i: Int): Boolean {
        val tok = t[i]
        if (tok.isNewline) return true
        if (!tok.isTermPunct) return false
        if (tok.text == "." && i > 0 && t[i - 1].isWord && !tok.space && t[i - 1].norm in ABBREVIATIONS) return false
        // "example.com", "file.txt": a dot glued to words on both sides is not a sentence end
        if (tok.text == "." && i > 0 && i + 1 < t.size && !tok.space && !t[i + 1].space &&
            (t[i - 1].isWord || t[i - 1].isNumber) && t[i + 1].isWord
        ) return false
        return true
    }

    /** Index of the first token of the sentence containing index [i] (i itself may be the terminator). */
    fun sentenceStart(t: List<Tok>, i: Int): Int {
        var j = i - 1
        while (j >= 0 && !isTerminator(t, j)) j--
        return j + 1
    }

    fun isSentenceStart(t: List<Tok>, i: Int): Boolean = i == 0 || isTerminator(t, i - 1)

    fun slice(raw: String, t: List<Tok>, from: Int, toExclusive: Int): String {
        if (from >= toExclusive || from < 0 || toExclusive > t.size) return ""
        val s = t.subList(from, toExclusive).minOf { it.start }
        val e = t.subList(from, toExclusive).maxOf { it.end }
        return raw.substring(s, e)
    }
}
