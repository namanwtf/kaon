package io.github.namanwtf.kaon.prediction

/** How much each kind of typing mistake costs. One unit is "one clear mistake" (about 10x less likely). */
data class EditCosts(
    /** Pressing a key next to the intended one. */
    val adjacentSubstitution: Float = 0.5f,
    /** Pressing any other key. */
    val substitution: Float = 1.2f,
    /** Typed "e" for "é": same base letter. */
    val accent: Float = 0.1f,
    /** Two neighbouring letters swapped ("teh"). */
    val transposition: Float = 0.4f,
    /** A letter left out. */
    val missingLetter: Float = 0.85f,
    /** A letter typed twice that should be single. */
    val extraLetter: Float = 1.1f,
    /** A doubled letter typed once, or a single letter doubled ("occured", "untill"). */
    val doubledLetter: Float = 0.7f,
    /** The word has an apostrophe the user did not type ("dont" for "don't"). */
    val apostropheMissing: Float = 0.1f,
    /** The user typed an apostrophe the word does not have. */
    val apostropheExtra: Float = 0.3f,
    /** Multiplier for a substitution of the first letter (people rarely get it wrong). */
    val firstLetterFactor: Float = 1.5f,
)

/**
 * How a tap's position becomes the cost of reading its letter as another one (spatial auto-correct). [TouchEvidence.penalty]
 * gives how much less likely (natural log) the tap is under the other letter's key than under the key it typed; times [scale]
 * that is an edit cost, so with [scale] = 1 / (ln 10 x [PredictionConfig.costWeight]) a tap's likelihood ratio counts exactly
 * as much as the same ratio of word frequencies. The cost is kept between [minCost] (a tap right on the edge still costs a
 * little, so the typed letter keeps its place when nothing else speaks for the other) and [maxCost] (a far key costs no more
 * than any other wrong letter: people also slip in ways a Gaussian does not expect).
 */
data class SpatialCosts(
    val scale: Float,
    val minCost: Float,
    val maxCost: Float,
    /** Replaces [EditCosts.firstLetterFactor] for a first letter whose tap is known. */
    val firstLetterFactor: Float,
) {
    fun cost(penalty: Float): Float = (penalty * scale).coerceIn(minCost, maxCost)

    companion object {
        /** Not used (no taps): every letter costs what the letters alone say. */
        val OFF = SpatialCosts(0f, 0f, 0f, 1f)
    }
}

/** Receives the words found by [TrieSearch]. `buf[0 until len]` is the (lower-case) word. */
internal interface CandidateSink {
    fun accept(node: Int, buf: CharArray, len: Int, freq: Int, flags: Int, cost: Float, extra: Int)
}

/**
 * Prefix and typo-tolerant search over a [KdicDictionary] trie, without building any per-word objects.
 *
 *  * [completions]: words that start with what was typed (case and accents ignored, accent mismatches cost a little).
 *  * [fuzzy]: words within a weighted edit distance of the whole typed word, via a depth-first walk that carries one
 *    dynamic-programming row per trie depth and prunes subtrees whose best cost already exceeds the budget.
 */
internal object TrieSearch {
    const val MAX_DEPTH = 40

    fun completions(dict: KdicDictionary, typed: CharArray, costs: EditCosts, sink: CandidateSink) {
        if (typed.isEmpty() || typed.size > MAX_DEPTH) return
        val typedFold = CharArray(typed.size) { Folding.fold(typed[it]) }
        Completer(dict, typed, typedFold, costs, sink).run()
    }

    /** Every word of the dictionary, as a completion of the empty word (`extra` is the word's length). */
    fun allWords(dict: KdicDictionary, sink: CandidateSink) {
        if (dict.wordCount == 0) return
        val buf = CharArray(MAX_DEPTH + 2)
        val alpha = dict.alphabetChars
        fun walk(p: Int, depth: Int) {
            if (dict.isWordAt(p)) sink.accept(p, buf, depth, dict.freqAt(p), dict.flagsAt(p), 0f, depth)
            if (dict.hasChildAt(p) && depth < MAX_DEPTH) {
                var q = dict.childrenStart(p)
                while (true) {
                    buf[depth] = alpha[dict.symbolAt(q)]
                    walk(q, depth + 1)
                    q = dict.nextSibling(q)
                    if (q < 0) break
                }
            }
        }
        var p = dict.trieBegin
        while (true) {
            buf[0] = alpha[dict.symbolAt(p)]
            walk(p, 1)
            p = dict.nextSibling(p)
            if (p < 0) break
        }
    }

    /**
     * With [taps] (where each typed letter was tapped, from index [tapOffset] on; checked by the caller to belong to [typed]), a
     * letter typed by a known tap costs what its position says ([SpatialCosts]) when it is read as another letter; a letter
     * without a known tap, and every letter without [taps], costs what the letters alone say, as before.
     */
    fun fuzzy(
        dict: KdicDictionary, typed: CharArray, maxCost: Float, costs: EditCosts, neighbours: KeyNeighbours,
        sink: CandidateSink, taps: TouchEvidence? = null, tapOffset: Int = 0, spatial: SpatialCosts = SpatialCosts.OFF,
    ) {
        if (typed.isEmpty() || typed.size > MAX_DEPTH - 6 || maxCost <= 0f) return
        // costs are sums of float constants: a word exactly on the budget (1.2 + 0.4 = 1.6) must not depend on rounding
        Fuzzy(dict, typed, maxCost + 1e-4f, costs, neighbours, sink, taps, tapOffset, spatial).run()
    }

    private class Completer(
        val dict: KdicDictionary, val typed: CharArray, val typedFold: CharArray, val costs: EditCosts,
        val sink: CandidateSink,
    ) {
        val n = typed.size
        val alpha = dict.alphabetChars
        val folded = dict.alphabetFolded
        val buf = CharArray(MAX_DEPTH + 2)

        fun run() {
            if (dict.wordCount > 0) match(dict.trieBegin, 0, 0f)
        }

        private fun match(levelStart: Int, i: Int, cost: Float) {
            var p = levelStart
            val want = typedFold[i]
            while (true) {
                val sym = dict.symbolAt(p)
                if (folded[sym] == want) {
                    val c = alpha[sym]
                    buf[i] = c
                    val nc = if (c == typed[i]) cost else cost + costs.accent
                    if (i + 1 == n) {
                        walk(p, i + 1, nc)
                    } else if (dict.hasChildAt(p)) {
                        match(dict.childrenStart(p), i + 1, nc)
                    }
                }
                p = dict.nextSibling(p)
                if (p < 0) return
            }
        }

        private fun walk(p: Int, depth: Int, cost: Float) {
            if (dict.isWordAt(p)) sink.accept(p, buf, depth, dict.freqAt(p), dict.flagsAt(p), cost, depth - n)
            if (dict.hasChildAt(p) && depth < MAX_DEPTH) {
                var q = dict.childrenStart(p)
                while (true) {
                    buf[depth] = alpha[dict.symbolAt(q)]
                    walk(q, depth + 1, cost)
                    q = dict.nextSibling(q)
                    if (q < 0) break
                }
            }
        }
    }

    private class Fuzzy(
        val dict: KdicDictionary, val typed: CharArray, val maxCost: Float, val costs: EditCosts,
        neighbours: KeyNeighbours, val sink: CandidateSink, taps: TouchEvidence?, tapOffset: Int, spatial: SpatialCosts,
    ) {
        val n = typed.size
        val alpha = dict.alphabetChars
        val folded = dict.alphabetFolded
        val typedFold = CharArray(n) { Folding.fold(typed[it]) }
        val subCost = FloatArray(alpha.size * n)

        /** The first-letter factor of each symbol against the first typed letter: a tap's position needs none of its own. */
        val firstFactor = FloatArray(alpha.size)
        val typedExtra = FloatArray(n)
        val dictExtra = FloatArray(alpha.size)
        val rows = Array(MAX_DEPTH + 2) { FloatArray(n + 1) }
        val rowMin = FloatArray(MAX_DEPTH + 2)
        val buf = CharArray(MAX_DEPTH + 2)

        init {
            for (s in alpha.indices) {
                val c = alpha[s]
                dictExtra[s] = if (c == '\'') costs.apostropheMissing else costs.missingLetter
                firstFactor[s] = costs.firstLetterFactor
                for (j in 0 until n) {
                    val t = typed[j]
                    val where = if (taps != null && c != t && folded[s] != typedFold[j]) tapCost(taps, tapOffset + j, c, folded[s], costs, spatial) else Float.NaN
                    if (j == 0 && !where.isNaN()) firstFactor[s] = spatial.firstLetterFactor
                    subCost[s * n + j] = when {
                        c == t -> 0f
                        folded[s] == typedFold[j] -> costs.accent
                        !where.isNaN() -> where
                        neighbours.areNeighbours(c, t) -> costs.adjacentSubstitution
                        else -> costs.substitution
                    }
                }
            }
            for (j in 0 until n) {
                typedExtra[j] = when {
                    typed[j] == '\'' -> costs.apostropheExtra
                    j > 0 && typed[j] == typed[j - 1] -> costs.doubledLetter
                    else -> costs.extraLetter
                }
            }
            val r0 = rows[0]
            r0[0] = 0f
            for (j in 1..n) r0[j] = r0[j - 1] + typedExtra[j - 1]
        }

        fun run() {
            if (dict.wordCount > 0) visit(dict.trieBegin, 0, -1)
        }

        private fun visit(levelStart: Int, depth: Int, prevSym: Int) {
            val d = depth + 1
            if (d > MAX_DEPTH) return
            val prev = rows[depth]
            val cur = rows[d]
            val prev2 = if (depth >= 1) rows[depth - 1] else null
            var p = levelStart
            while (true) {
                val sym = dict.symbolAt(p)
                buf[d - 1] = alpha[sym]
                val extraD = if (sym == prevSym && alpha[sym] != '\'') costs.doubledLetter else dictExtra[sym]
                var best = prev[0] + extraD
                cur[0] = best
                val base = sym * n
                for (j in 1..n) {
                    var sc = subCost[base + j - 1]
                    if (d == 1 && j == 1) sc *= firstFactor[sym]
                    var v = prev[j - 1] + sc
                    val del = prev[j] + extraD
                    if (del < v) v = del
                    val ins = cur[j - 1] + typedExtra[j - 1]
                    if (ins < v) v = ins
                    if (prev2 != null && j >= 2 && prevSym >= 0 && prevSym != sym &&
                        folded[sym] == typedFold[j - 2] && folded[prevSym] == typedFold[j - 1]
                    ) {
                        val tr = prev2[j - 2] + costs.transposition
                        if (tr < v) v = tr
                    }
                    cur[j] = v
                    if (v < best) best = v
                }
                rowMin[d] = best
                if (dict.isWordAt(p) && cur[n] <= maxCost) {
                    sink.accept(p, buf, d, dict.freqAt(p), dict.flagsAt(p), cur[n], 0)
                }
                if (dict.hasChildAt(p) &&
                    (best <= maxCost || (d >= 2 && rowMin[d - 1] + costs.transposition <= maxCost))
                ) {
                    visit(dict.childrenStart(p), d, sym)
                }
                p = dict.nextSibling(p)
                if (p < 0) return
            }
        }
    }
}

/**
 * The cost of reading the typed letter at [index] of [taps] as [c] ([folded]: c without its accent), from where the finger
 * landed: the key of c, or (for an accented letter no key types) its base letter's key plus [EditCosts.accent]. NaN when the
 * tap is not known, and the letters decide.
 */
internal fun tapCost(taps: TouchEvidence, index: Int, c: Char, folded: Char, costs: EditCosts, spatial: SpatialCosts): Float {
    var p = taps.penalty(index, c)
    var extra = 0f
    if (p.isNaN() && folded != c) {
        p = taps.penalty(index, folded)
        extra = costs.accent
    }
    return if (p.isNaN()) Float.NaN else spatial.cost(p) + extra
}

/**
 * Weighted edit distance between two words with the same cost model as the trie search (used for the small
 * in-memory user dictionary). Returns a value above [bound] (not necessarily exact) when the distance exceeds it.
 * With [taps] (where each letter of [typed] was tapped, from [tapOffset] on), a substituted letter costs what its tap says,
 * as in the trie search.
 */
internal fun weightedDistance(
    typed: String, word: String, costs: EditCosts, neighbours: KeyNeighbours, bound: Float,
    taps: TouchEvidence? = null, tapOffset: Int = 0, spatial: SpatialCosts = SpatialCosts.OFF,
): Float {
    val n = typed.length
    val m = word.length
    if (kotlin.math.abs(n - m) * minOf(costs.missingLetter, costs.doubledLetter) > bound + 1e-4f) return bound + 1f
    var prev2 = FloatArray(n + 1)
    var prev = FloatArray(n + 1)
    var cur = FloatArray(n + 1)
    for (j in 1..n) {
        prev[j] = prev[j - 1] + if (typed[j - 1] == '\'') costs.apostropheExtra
        else if (j > 1 && typed[j - 1] == typed[j - 2]) costs.doubledLetter else costs.extraLetter
    }
    var prevBest = 0f
    for (d in 1..m) {
        val c = word[d - 1]
        val cf = Folding.fold(c)
        val extraD = when {
            c == '\'' -> costs.apostropheMissing
            d > 1 && word[d - 2] == c -> costs.doubledLetter
            else -> costs.missingLetter
        }
        cur[0] = prev[0] + extraD
        var best = cur[0]
        for (j in 1..n) {
            val t = typed[j - 1]
            val tf = Folding.fold(t)
            val where = if (taps != null && c != t && cf != tf) tapCost(taps, tapOffset + j - 1, c, cf, costs, spatial) else Float.NaN
            var sc = when {
                c == t -> 0f
                cf == tf -> costs.accent
                !where.isNaN() -> where
                neighbours.areNeighbours(c, t) -> costs.adjacentSubstitution
                else -> costs.substitution
            }
            if (d == 1 && j == 1) sc *= if (where.isNaN()) costs.firstLetterFactor else spatial.firstLetterFactor
            var v = prev[j - 1] + sc
            val del = prev[j] + extraD
            if (del < v) v = del
            val insC = cur[j - 1] + if (t == '\'') costs.apostropheExtra
            else if (j > 1 && t == typed[j - 2]) costs.doubledLetter else costs.extraLetter
            if (insC < v) v = insC
            if (d >= 2 && j >= 2 && word[d - 2] != c && cf == Folding.fold(typed[j - 2]) &&
                Folding.fold(word[d - 2]) == Folding.fold(t)
            ) {
                val tr = prev2[j - 2] + costs.transposition
                if (tr < v) v = tr
            }
            cur[j] = v
            if (v < best) best = v
        }
        // a path may skip this row through a transposition, so give up only when that cannot fit either
        if (best > bound + 1e-4f && prevBest + costs.transposition > bound + 1e-4f) return bound + 1f
        prevBest = best
        val t = prev2
        prev2 = prev
        prev = cur
        cur = t
    }
    return prev[n]
}
