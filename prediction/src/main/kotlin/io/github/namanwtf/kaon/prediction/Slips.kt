package io.github.namanwtf.kaon.prediction

/** What kind of mistake turns a dictionary word into the typed one (one edit only; anything else is [OTHER]). */
enum class SlipKind(
    /** A slip fingers make without thinking: worth fixing automatically, even in a short word. */
    val likely: Boolean,
) {
    /** The two spellings are the same word apart from case or accents ("cafe" for "café"). */
    SAME_WORD(true),

    /** Only the apostrophe is missing ("dont" for "don't"). */
    APOSTROPHE(true),

    /** Two neighbouring letters swapped ("teh" for "the"). */
    TRANSPOSITION(true),

    /** One letter replaced by the letter of a neighbouring key ("tge" for "the"), not the first letter of the word. */
    ADJACENT_KEY(true),

    /** A letter typed twice that is single ("thhe"), or typed once where the word doubles it ("occured"). */
    DOUBLED(true),

    /** One letter left out, which is not a doubled one ("wich" for "which"). */
    MISSING_LETTER(false),

    /** One extra letter that is not a repeat ("wasm" for "was"). */
    EXTRA_LETTER(false),

    /** One letter replaced by one that is not on a neighbouring key, or the first letter of the word replaced. */
    SUBSTITUTION(false),

    /** More than one edit. */
    OTHER(false),
}

/**
 * Tells which single slip separates what was typed from a candidate correction. The layout comes from [KeyNeighbours]
 * (built from the keys the keyboard shows), so "next to" means next to on the layout the user types on.
 *
 * Both words are expected in lower case, in the same normal form. Pure: no state.
 */
object Slips {
    internal fun classify(typed: String, word: String, neighbours: KeyNeighbours): SlipKind {
        if (typed == word) return SlipKind.SAME_WORD
        // the dictionary spells "don't" where the user typed "dont": nothing else may differ
        if (typed.indexOf('\'') < 0 && word.indexOf('\'') >= 0 && word.replace("'", "") == typed) return SlipKind.APOSTROPHE
        val n = typed.length
        val m = word.length
        if (n == m) {
            var first = -1
            var last = -1
            var diffs = 0
            for (i in 0 until n) if (typed[i] != word[i]) {
                if (first < 0) first = i
                last = i
                diffs++
            }
            if (diffs == 0) return SlipKind.SAME_WORD
            if (diffs == 1) {
                val a = typed[first]
                val b = word[first]
                if (Folding.fold(a) == Folding.fold(b)) return SlipKind.SAME_WORD
                // people rarely get the first letter wrong, so a first-letter substitution is not a likely slip (the edit cost
                // model says the same: it costs 1.5 times as much)
                return if (first > 0 && neighbours.areNeighbours(a, b)) SlipKind.ADJACENT_KEY else SlipKind.SUBSTITUTION
            }
            if (diffs == 2 && last == first + 1 && typed[first] == word[last] && typed[last] == word[first]) return SlipKind.TRANSPOSITION
            if (foldedEqual(typed, word)) return SlipKind.SAME_WORD
            return SlipKind.OTHER
        }
        if (n == m + 1) {
            // typed has one extra letter: find which one
            val i = firstDifference(typed, word)
            if (!skipEquals(typed, i + 1, word, i)) return SlipKind.OTHER
            val repeat = (i > 0 && typed[i] == typed[i - 1]) || (i + 1 < n && typed[i] == typed[i + 1])
            return if (repeat) SlipKind.DOUBLED else SlipKind.EXTRA_LETTER
        }
        if (m == n + 1) {
            // the word has one letter the user did not type
            val i = firstDifference(typed, word)
            if (!skipEquals(typed, i, word, i + 1)) return SlipKind.OTHER
            val repeat = (i > 0 && word[i] == word[i - 1]) || (i + 1 < m && word[i] == word[i + 1])
            return if (repeat) SlipKind.DOUBLED else SlipKind.MISSING_LETTER
        }
        return SlipKind.OTHER
    }

    /** Index of the first position where the words differ (the shorter one's length if one is a prefix of the other). */
    private fun firstDifference(a: String, b: String): Int {
        val k = minOf(a.length, b.length)
        var i = 0
        while (i < k && a[i] == b[i]) i++
        return i
    }

    /** True if `a` from [ai] on equals `b` from [bi] on. */
    private fun skipEquals(a: String, ai: Int, b: String, bi: Int): Boolean =
        a.length - ai == b.length - bi && a.regionMatches(ai, b, bi, a.length - ai)

    private fun foldedEqual(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        for (i in a.indices) if (Folding.fold(a[i]) != Folding.fold(b[i])) return false
        return true
    }
}
