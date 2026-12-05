package io.github.namanwtf.kaon.gestures

/**
 * Small, dependency-free text-cluster segmentation, just enough for caret movement and word deletion on Android
 * (no ICU `BreakIterator`, so it also runs in plain JVM tests with identical results).
 *
 * A "cluster" is what the user sees as one character:
 *  - a code point plus its combining marks (accents, Devanagari vowel signs, variation selectors, ZWJ/ZWNJ)
 *  - emoji with skin-tone modifiers, keycaps (`1` + FE0F + 20E3), tag sequences (subdivision flags)
 *  - emoji ZWJ sequences (family, couple, profession emoji)
 *  - a regional-indicator pair (flag)
 *  - a CR LF pair
 *
 * Simplification: Indic conjuncts (consonant + virama + consonant) are two clusters, not one.
 */
object Graphemes {
    private const val ZWJ = 0x200D
    private const val LOOKBACK = 96

    fun isRegionalIndicator(cp: Int) = cp in 0x1F1E6..0x1F1FF

    fun isSkinTone(cp: Int) = cp in 0x1F3FB..0x1F3FF

    /** Code points that start an emoji (pictographs, dingbats, symbols commonly rendered as emoji). */
    fun isEmojiBase(cp: Int): Boolean = when (cp) {
        in 0x1F300..0x1FAFF, in 0x1F000..0x1F2FF, in 0x2600..0x27BF, in 0x2B00..0x2BFF, in 0x2190..0x21FF,
        in 0x2300..0x23FF, in 0x25A0..0x25FF, in 0x1F900..0x1F9FF -> !isSkinTone(cp)
        0x00A9, 0x00AE, 0x203C, 0x2049, 0x2122, 0x2139, 0x24C2, 0x3030, 0x303D, 0x3297, 0x3299 -> true
        else -> isRegionalIndicator(cp)
    }

    /** True for code points that attach to the previous one (never start a cluster of their own). */
    fun isExtend(cp: Int): Boolean {
        if (cp in 0xFE00..0xFE0F || cp == 0x20E3 || isSkinTone(cp) || cp in 0xE0020..0xE007F) return true
        if (cp == ZWJ || cp == 0x200C) return true
        return when (Character.getType(cp).toByte()) {
            Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
            else -> false
        }
    }

    /** Index just after the cluster that starts at [index] (index < length). */
    fun nextBoundary(text: CharSequence, index: Int): Int {
        val len = text.length
        if (index >= len) return len
        val first = Character.codePointAt(text, index)
        var j = index + Character.charCount(first)
        if (first == '\r'.code && j < len && text[j] == '\n') return j + 1
        if (isRegionalIndicator(first) && j < len) {
            val second = Character.codePointAt(text, j)
            if (isRegionalIndicator(second)) return j + Character.charCount(second)
        }
        while (j < len) {
            val cp = Character.codePointAt(text, j)
            if (cp == ZWJ && j + 1 < len) {
                val next = Character.codePointAt(text, j + 1)
                if (isEmojiBase(next) && (isEmojiBase(first) || isEmojiBase(lastCodePoint(text, index, j)))) {
                    j += 1 + Character.charCount(next)
                    continue
                }
            }
            if (isExtend(cp)) j += Character.charCount(cp) else break
        }
        return j
    }

    private fun lastCodePoint(text: CharSequence, from: Int, endExclusive: Int): Int {
        var i = endExclusive
        while (i > from) {
            val cp = Character.codePointBefore(text, i)
            i -= Character.charCount(cp)
            if (!isExtend(cp)) return cp
        }
        return Character.codePointAt(text, from)
    }

    /** Start index of the cluster that ends at (or contains position just before) [end] (end > 0). */
    fun prevBoundary(text: CharSequence, end: Int): Int {
        if (end <= 0) return 0
        val e = end.coerceAtMost(text.length)
        var start = maxOf(0, e - LOOKBACK)
        if (start > 0 && Character.isLowSurrogate(text[start]) && Character.isHighSurrogate(text[start - 1])) start--
        // a newline is always a safe cluster start; prefer it as the scan origin
        var i = start
        var last = start
        while (i < e) {
            last = i
            i = nextBoundary(text, i)
        }
        // (i >= e) so `last` is the start of the cluster containing e - 1
        return last
    }

    /** Number of clusters in [text]. */
    fun count(text: CharSequence): Int {
        var n = 0
        var i = 0
        while (i < text.length) {
            i = nextBoundary(text, i)
            n++
        }
        return n
    }
}
