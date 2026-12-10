/*
 * Derived from CleverKeys (https://github.com/tribixbite/CleverKeys), GPL-3.0-only; modified for Kaon.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import kotlin.math.pow

/** A decoded word. [freq] is the dictionary frequency (0..255) of [surface]. */
data class SwipeCandidate(val surface: String, val score: Double, val freq: Int)

/**
 * Scoring and beam parameters.
 *
 * Final score of a complete word: `ctc / max(len,1)^gamma + beta*len + lambda*logFreq`;
 * hypotheses are pruned per frame by `score / max(depth,1)^gammaPrune + betaPrune*depth`.
 *
 * [doubleLetterPenalty] controls repeated letters ("ll" in "hello"). A finger passes a key once
 * and the encoder emits that letter once, so a lexicon path with a doubled letter needs a second
 * letter frame that the encoder never produces: such words lose to a one-letter-different
 * neighbour ("help"). When this is non-null the doubled letter needs no frame: entering the
 * first letter also offers the doubled node, at this (non-negative) log-score cost per extra
 * letter. Null keeps the original behaviour (the second letter needs its own frame).
 *
 * [doubledLetterLength] says what "len" and "depth" count in the two formulas when doubled letters are free: every letter
 * ([DoubledLength.LETTERS], up to Kaon 0.1.22), or the keys the finger visits ([DoubledLength.KEY_VISITS], a doubled letter
 * counts once). Counting letters gives a word with a doubled letter a length bonus for a letter that has no frame ("soon" over
 * "son", "kaam" over "kam"), in the final score and in the beam's pruning. [DoubledLength.KEY_VISITS] needs free doubled
 * letters (a non-null [doubleLetterPenalty]): without them the doubled letter has a frame of its own, and it is refused.
 */
data class SwipeScoringParams(
    val gamma: Double,
    val lambda: Double,
    val beta: Double,
    val gammaPrune: Double,
    val betaPrune: Double,
    val beamWidth: Int,
    val doubleLetterPenalty: Double? = null,
    val doubledLetterLength: DoubledLength = DoubledLength.LETTERS,
) {
    init {
        require(beamWidth >= 1) { "beamWidth must be >= 1" }
        require(doubleLetterPenalty == null || (doubleLetterPenalty >= 0.0 && doubleLetterPenalty.isFinite())) {
            "doubleLetterPenalty must be null or a finite value >= 0"
        }
        require(doubledLetterLength == DoubledLength.LETTERS || doubleLetterPenalty != null) {
            "doubledLetterLength KEY_VISITS needs free doubled letters (a non-null doubleLetterPenalty)"
        }
    }

    companion object {
        /**
         * The preset validated against the bundled encoder's reference outputs (beam 100), with the
         * original double-letter handling. The engine uses [tunedV4] ([tunedV3] with "Sharper swipe matching" off).
         */
        @JvmStatic
        fun tunedV2(beamWidth: Int = 100) = SwipeScoringParams(
            gamma = 0.9, lambda = 4.0, beta = 0.25, gammaPrune = 0.25, betaPrune = 0.9882, beamWidth = beamWidth,
        )

        /** [tunedV2] with free double letters ([doubleLetterPenalty]); the neural preset of 0.1.22 ("Sharper swipe matching" off). */
        @JvmStatic
        fun tunedV3(beamWidth: Int = 100) = tunedV2(beamWidth).copy(doubleLetterPenalty = DEFAULT_DOUBLE_LETTER_PENALTY)

        /** Preset for [GeometricEmissionModel] emissions, tuned on the synthetic benchmark. */
        @JvmStatic
        fun geometric(beamWidth: Int = 100) = tunedV2(beamWidth).copy(lambda = 3.0)

        /** [geometric] with free double letters; the fallback's preset of 0.1.22 ("Sharper swipe matching" off). */
        @JvmStatic
        fun geometricV3(beamWidth: Int = 100) = geometric(beamWidth).copy(doubleLetterPenalty = DEFAULT_DOUBLE_LETTER_PENALTY)

        /** [tunedV3] with doubled letters counted once in the length ([DoubledLength.KEY_VISITS]); the engine's neural default. */
        @JvmStatic
        fun tunedV4(beamWidth: Int = 100) = tunedV3(beamWidth).copy(doubledLetterLength = DoubledLength.KEY_VISITS)

        /** [geometricV3] with doubled letters counted once in the length ([DoubledLength.KEY_VISITS]); the fallback's default. */
        @JvmStatic
        fun geometricV4(beamWidth: Int = 100) = geometricV3(beamWidth).copy(doubledLetterLength = DoubledLength.KEY_VISITS)

        /** Log-score cost of a doubled letter that has no frame of its own (0 = free, the best value on the synthetic sets). */
        const val DEFAULT_DOUBLE_LETTER_PENALTY = 0.0
    }
}

/** What the length terms of [SwipeScoringParams] count (see [SwipeScoringParams.doubledLetterLength]). */
enum class DoubledLength {
    /** Every letter of the word ("hello" is 5). */
    LETTERS,

    /** Every key visit: a doubled letter counts once ("hello" is 4). Only with free doubled letters. */
    KEY_VISITS,
}

/**
 * Trie-constrained CTC Viterbi beam search.
 *
 * Each hypothesis is `(score, trie node, blankEnded)`. Per frame each hypothesis expands into
 * three moves: blank (stay, blankEnded=true), advance to each trie child on its letter, and
 * repeat the node's own letter (only if the previous move was not a blank and the node is not
 * the root; unlike textbook CTC, distinct letters need no blank between them). Duplicates are
 * MAX-merged on `(node, blankEnded)`, and the beam is pruned to `beamWidth` by the length-aware
 * prune key. At the end every surviving word node is scored with the final formula, once per
 * surface form, deduplicated by surface.
 *
 * Allocation-light: the beam, the candidate list and the dedup table are primitive arrays reused
 * across calls. One instance is NOT thread-safe; use one per decoding thread.
 */
class SwipeBeamDecoder(val params: SwipeScoringParams = SwipeScoringParams.tunedV2()) {

    private val width = params.beamWidth
    private val lpOnly = params.gammaPrune == 0.0 && params.betaPrune == 0.0
    private val doublePenalty = params.doubleLetterPenalty ?: -1.0
    private val visits = params.doubleLetterPenalty != null && params.doubledLetterLength == DoubledLength.KEY_VISITS

    /** The length the formulas use for [node]: its depth, or its key visits. */
    private fun lengthOf(lexicon: SwipeLexicon, node: Int): Int = if (visits) lexicon.visits(node) else lexicon.depth(node)

    // current beam
    private var beamNode = IntArray(width)
    private var beamBlank = BooleanArray(width)
    private var beamScore = DoubleArray(width)
    private var beamSize = 0

    // next-frame candidates (grown on demand)
    private var candNode = IntArray(256)
    private var candBlank = BooleanArray(256)
    private var candScore = DoubleArray(256)
    private var candKey = DoubleArray(256)
    private var candCount = 0

    // open-addressing dedup table: key -> candidate index, with generation stamps
    private var tableKeys = IntArray(1024)
    private var tableVals = IntArray(1024)
    private var tableStamp = IntArray(1024)
    private var stamp = 0

    private var selectScratch = DoubleArray(256)
    private var order = IntArray(256)

    // pow tables for the prune key and the final score
    private val prunePow = DoubleArray(MAX_DEPTH + 1) { (if (it > 0) it else 1).toDouble().pow(params.gammaPrune) }
    private val finalPow = DoubleArray(MAX_DEPTH + 1) { (if (it > 0) it else 1).toDouble().pow(params.gamma) }

    /**
     * Decodes [emissions] against [lexicon]. The emission letter columns must be in the
     * lexicon's alphabet order (see [Emissions.remap]).
     *
     * [longWords], when given, weighs the encoder's part of every final score (`ctc / max(len,1)^gamma`) by
     * [LongWords.ctcWeightFor] the length of the word the plain final score puts first; the beam and its pruning do not
     * change. Null, or a weight of 1, is the plain final score to the last digit.
     */
    fun decode(emissions: Emissions, lexicon: SwipeLexicon, topK: Int = 6, longWords: LongWords? = null): List<SwipeCandidate> {
        require(emissions.alphabetSize == lexicon.alphabet.size) {
            "emissions have ${emissions.alphabetSize} letters, lexicon ${lexicon.alphabet.size}"
        }
        val frames = emissions.frames
        val nc = emissions.numClasses
        val values = sanitized(emissions)
        val blank = emissions.blankIndex

        beamSize = 1
        beamNode[0] = 0
        beamBlank[0] = false
        beamScore[0] = 0.0

        for (t in 0 until frames) {
            val row = t * nc
            val blankLp = values[row + blank].toDouble()
            nextStamp()
            candCount = 0
            for (h in 0 until beamSize) {
                val node = beamNode[h]
                val score = beamScore[h]
                // A: blank
                offer(node, true, score + blankLp)
                // B: advance to each child
                val first = lexicon.firstChild[node]
                val count = lexicon.children(node)
                for (c in 0 until count) {
                    val child = first + c
                    val childScore = score + values[row + lexicon.column(child)]
                    offer(child, false, childScore)
                    if (doublePenalty >= 0.0) {
                        // a doubled letter needs no frame of its own, only the penalty
                        var dup = lexicon.doubleChild(child)
                        var s = childScore
                        while (dup >= 0) {
                            s -= doublePenalty
                            offer(dup, false, s)
                            dup = lexicon.doubleChild(dup)
                        }
                    }
                }
                // C: repeat own letter
                if (!beamBlank[h] && node != 0) {
                    offer(node, false, score + values[row + lexicon.column(node)])
                }
            }
            if (candCount == 0) {
                beamSize = 0
                break
            }
            prune(lexicon)
        }
        return finalScores(lexicon, topK, if (longWords == null) 1.0 else longWords.ctcWeightFor(bestLength(lexicon)))
    }

    private var cleanValues = FloatArray(0)

    /** The emission values with NaN and infinities replaced by [Emissions.MISSING_LOG_PROB]. */
    private fun sanitized(emissions: Emissions): FloatArray {
        val size = emissions.frames * emissions.numClasses
        val values = emissions.values
        var clean = true
        for (i in 0 until size) if (!values[i].isFinite()) { clean = false; break }
        if (clean) return values
        if (cleanValues.size < size) cleanValues = FloatArray(size)
        for (i in 0 until size) {
            val v = values[i]
            cleanValues[i] = if (v.isFinite()) v else Emissions.MISSING_LOG_PROB
        }
        return cleanValues
    }

    private fun nextStamp() {
        stamp++
        if (stamp == Int.MAX_VALUE) {
            tableStamp.fill(0)
            stamp = 1
        }
    }

    private fun offer(node: Int, blankEnded: Boolean, score: Double) {
        val key = (node shl 1) or (if (blankEnded) 1 else 0)
        val mask = tableKeys.size - 1
        var slot = mix(key) and mask
        while (tableStamp[slot] == stamp) {
            if (tableKeys[slot] == key) {
                val idx = tableVals[slot]
                if (candScore[idx] < score) candScore[idx] = score
                return
            }
            slot = (slot + 1) and mask
        }
        if (candCount == candNode.size) growCandidates()
        val idx = candCount++
        candNode[idx] = node
        candBlank[idx] = blankEnded
        candScore[idx] = score
        tableStamp[slot] = stamp
        tableKeys[slot] = key
        tableVals[slot] = idx
        if (candCount * 2 > tableKeys.size) growTable()
    }

    private fun mix(key: Int): Int {
        var h = key * -0x61c88647
        h = h xor (h ushr 16)
        return h
    }

    private fun growCandidates() {
        val n = candNode.size * 2
        candNode = candNode.copyOf(n)
        candBlank = candBlank.copyOf(n)
        candScore = candScore.copyOf(n)
        candKey = DoubleArray(n)
        selectScratch = DoubleArray(n)
        order = IntArray(n)
    }

    private fun growTable() {
        val n = tableKeys.size * 2
        tableKeys = IntArray(n)
        tableVals = IntArray(n)
        tableStamp = IntArray(n)
        val s = stamp
        val mask = n - 1
        for (idx in 0 until candCount) {
            val key = (candNode[idx] shl 1) or (if (candBlank[idx]) 1 else 0)
            var slot = mix(key) and mask
            while (tableStamp[slot] == s) slot = (slot + 1) and mask
            tableStamp[slot] = s
            tableKeys[slot] = key
            tableVals[slot] = idx
        }
    }

    /**
     * Keeps the best [width] candidates by prune key (stable: ties keep insertion order) and
     * makes them the beam. When no pruning is needed the insertion order is kept.
     */
    private fun prune(lexicon: SwipeLexicon) {
        val n = candCount
        if (n <= width) {
            for (i in 0 until n) {
                beamNode[i] = candNode[i]; beamBlank[i] = candBlank[i]; beamScore[i] = candScore[i]
            }
            beamSize = n
            return
        }
        for (i in 0 until n) {
            val d = lengthOf(lexicon, candNode[i])
            candKey[i] = if (lpOnly) candScore[i] else candScore[i] / prunePow[d] + params.betaPrune * d
        }
        // threshold = width-th largest key
        System.arraycopy(candKey, 0, selectScratch, 0, n)
        val thr = kthLargest(selectScratch, n, width)
        var above = 0
        for (i in 0 until n) if (candKey[i] > thr) above++
        var tiesLeft = width - above
        var m = 0
        for (i in 0 until n) {
            val k = candKey[i]
            if (m < width && (k > thr || (k == thr && tiesLeft-- > 0))) order[m++] = i
        }
        // stable insertion sort of the survivors by key, descending
        for (i in 1 until m) {
            val v = order[i]
            val kv = candKey[v]
            var j = i - 1
            while (j >= 0 && candKey[order[j]] < kv) {
                order[j + 1] = order[j]
                j--
            }
            order[j + 1] = v
        }
        for (i in 0 until m) {
            val c = order[i]
            beamNode[i] = candNode[c]; beamBlank[i] = candBlank[c]; beamScore[i] = candScore[c]
        }
        beamSize = m
    }

    /** Length ([lengthOf]) of the word the plain final score puts first, or 0 if the beam holds no word. */
    private fun bestLength(lexicon: SwipeLexicon): Int {
        var bestScore = Double.NEGATIVE_INFINITY
        var bestLen = 0
        for (h in 0 until beamSize) {
            val node = beamNode[h]
            if (node == 0 || !lexicon.isWord(node)) continue
            val len = lengthOf(lexicon, node)
            val base = beamScore[h] / finalPow[minOf(len, MAX_DEPTH)] + params.beta * len
            for (e in lexicon.entryStart[node] until lexicon.entryStart[node + 1]) {
                val score = base + params.lambda * lexicon.logFreq(e)
                if (score > bestScore) {
                    bestScore = score
                    bestLen = len
                }
            }
        }
        return bestLen
    }

    private fun finalScores(lexicon: SwipeLexicon, topK: Int, ctcWeight: Double): List<SwipeCandidate> {
        val best = LinkedHashMap<String, SwipeCandidate>()
        for (h in 0 until beamSize) {
            val node = beamNode[h]
            if (node == 0 || !lexicon.isWord(node)) continue
            val len = lengthOf(lexicon, node)
            val ctc = beamScore[h] / finalPow[minOf(len, MAX_DEPTH)]
            val base = (if (ctcWeight == 1.0) ctc else ctcWeight * ctc) + params.beta * len
            for (e in lexicon.entryStart[node] until lexicon.entryStart[node + 1]) {
                val score = base + params.lambda * lexicon.logFreq(e)
                val surface = lexicon.surface(e, node)
                val prev = best[surface]
                if (prev == null || prev.score < score) best[surface] = SwipeCandidate(surface, score, lexicon.freq(e))
            }
        }
        return best.values.sortedByDescending { it.score }.take(topK)
    }

    companion object {
        private const val MAX_DEPTH = 127

        /** The [k]-th largest of `a[0, n)` (1-based); reorders `a`. Quickselect. */
        private fun kthLargest(a: DoubleArray, n: Int, k: Int): Double {
            var lo = 0
            var hi = n - 1
            val target = k - 1
            while (lo < hi) {
                val pivot = a[(lo + hi) ushr 1]
                var i = lo
                var j = hi
                while (i <= j) {
                    while (a[i] > pivot) i++
                    while (a[j] < pivot) j--
                    if (i <= j) {
                        val tmp = a[i]; a[i] = a[j]; a[j] = tmp
                        i++; j--
                    }
                }
                if (target <= j) hi = j else if (target >= i) lo = i else return a[target]
            }
            return a[target]
        }
    }
}
