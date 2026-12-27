/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min

/**
 * "Sharper word choice" (swipe/docs/swipe-accuracy.md, "A learned word choice (after 0.1.37)"): the decoder's best words
 * ordered once more, by a weighted sum of what is already known of each of them.
 *
 * The decoder's score adds the encoder's reading of the stroke, a length bonus and the word's frequency with fixed weights;
 * the shape check and the sentence context add theirs. On people's strokes the word meant is among the 12 words these give
 * 94.6 % of the time and first 90 %: what is lost is the order between words of nearly the same keys. This adds to each
 * candidate's score `w · f`, where `f` are the parts of its score and a few things the score does not see (how far the
 * stroke starts and ends from the word's first and last keys, how its drawn length compares with the keys' path, how long
 * the finger took per key, how closely the best word of the list fits the stroke), and `w` a few dozen numbers chosen
 * on strokes drawn by people, human-like strokes of every language's tuning sentences and strokes right through the keys
 * ([WEIGHTS]; a doubled letter, an apostrophe and a capital are measured too, for the lab, and weigh 0). Nothing is learned
 * on the phone and nothing is stored: the same numbers for everyone, in the code.
 *
 * Two kinds of stroke keep the order of Kaon 0.1.37 ([keepsOrder]): a short one (shorter than
 * [ShapeRescoring.SHORT_STROKE] key units, as for "is", "id", "I'd" or "ha"), where the learned numbers mostly traded a
 * word of one or two letters for a commoner one ("id" for "is", "ha" for "has"); and one whose best word has an
 * apostrophe, which the strokes they were learned from never had ("I'd" for "is" or "if").
 *
 * It costs one pass over the stroke and the paths of 12 words, on the decoding thread (no allocation per point). One
 * instance is not thread-safe (scratch arrays); [SwipeEngine] serialises calls.
 */
internal class SwipeReranker(private val weights: DoubleArray = WEIGHTS) {

    init {
        require(weights.size == FEATURES) { "expected $FEATURES weights, got ${weights.size}" }
    }

    private var scaleLayout: SwipeLayout? = null
    private var invKeyW = 1.0
    private var invRowH = 1.0
    private var pathX = DoubleArray(16)
    private var pathY = DoubleArray(16)

    private fun updateScale(layout: SwipeLayout) {
        if (scaleLayout === layout) return
        val (w, h) = KeyScale.estimate(layout.padded.keys, layout.padded.numLetters)
        invKeyW = 1.0 / w
        invRowH = 1.0 / h
        scaleLayout = layout
    }

    /** What is known of the stroke, in key units (x in key widths, y in row pitches). */
    class Stroke(val startX: Double, val startY: Double, val endX: Double, val endY: Double, val length: Double, val ms: Double)

    /** The stroke of the first [m] normalised points [nx], [ny] (times [nt] in ms). */
    fun stroke(nx: DoubleArray, ny: DoubleArray, nt: DoubleArray, m: Int, layout: SwipeLayout): Stroke {
        updateScale(layout)
        var len = 0.0
        for (i in 1 until m) len += hypot((nx[i] - nx[i - 1]) * invKeyW, (ny[i] - ny[i - 1]) * invRowH)
        return Stroke(nx[0] * invKeyW, ny[0] * invRowH, nx[m - 1] * invKeyW, ny[m - 1] * invRowH, len, nt[m - 1] - nt[0])
    }

    /**
     * The features of one candidate into [out] (at [offset], the first [OWN_FEATURES] of [FEATURES]; the last ones, which
     * depend on the whole list, are [rerank]'s); false when the word cannot be drawn on
     * [layout] (it then keeps its score). [decoder] is its score from the beam, [shape] what the shape check took off
     * (`decoder - after shape`, >= 0), [prior] what the sentence added; [freq] its 0..255 frequency.
     */
    fun features(
        surface: String, freq: Int, decoder: Double, shape: Double, prior: Double,
        s: Stroke, layout: SwipeLayout, lexicon: SwipeLexicon, out: DoubleArray, offset: Int,
    ): Boolean {
        updateScale(layout)
        val path = WordFolding.fold(surface, lexicon::columnOf) ?: return false
        if (path.isEmpty()) return false
        if (pathX.size < path.length) {
            pathX = DoubleArray(path.length)
            pathY = DoubleArray(path.length)
        }
        var k = 0
        var last = -1
        var doubled = false
        for (ch in path) {
            val col = layout.indexOf(ch)
            if (col < 0) return false
            if (col == last) {
                doubled = true
                continue
            }
            last = col
            pathX[k] = layout.centersX[col] * invKeyW
            pathY[k] = layout.centersY[col] * invRowH
            k++
        }
        var ideal = 0.0
        for (i in 1 until k) ideal += hypot(pathX[i] - pathX[i - 1], pathY[i] - pathY[i - 1])
        val dStart = min(hypot(s.startX - pathX[0], s.startY - pathY[0]), DIST_CAP)
        val dEnd = min(hypot(s.endX - pathX[k - 1], s.endY - pathY[k - 1]), DIST_CAP)
        val lnf = SwipeLexicon.LOG_FREQ[freq.coerceIn(1, 255)]
        val ratio = min(abs(ln(maxOf(s.length, 0.3) / maxOf(ideal, 0.3))), 3.0)
        val msPerKey = ln(maxOf(s.ms, 1.0) / k)
        var apostrophe = false
        var capital = false
        for (ch in surface) {
            if (ch == '\'' || ch == '\u2019') apostrophe = true
            if (Character.isUpperCase(ch)) capital = true
        }
        var i = offset
        out[i++] = lnf
        out[i++] = shape
        out[i++] = prior
        out[i++] = decoder
        out[i++] = k.toDouble()
        out[i++] = dStart
        out[i++] = dEnd
        out[i++] = ratio
        out[i++] = if (doubled) 1.0 else 0.0
        out[i++] = if (apostrophe) 1.0 else 0.0
        out[i++] = if (capital) 1.0 else 0.0
        out[i++] = msPerKey * k / 10.0
        out[i++] = if (k <= 2) 1.0 else 0.0
        out[i] = if (k >= 7) decoder else 0.0
        return true
    }

    private var scratch = DoubleArray(FEATURES * 16)
    private var drawn = BooleanArray(16)

    /**
     * [candidates] (after the shape check and the sentence context, best first) ordered by `score + w · f`, at most [topK].
     * [decoderScores] and [shapedScores] hold each word's score from the beam and after the shape check (by surface; a word
     * missing from them is taken as unchanged by that stage). Where [keepsOrder], the first [topK] as they are.
     */
    fun rerank(
        candidates: List<SwipeCandidate>, decoderScores: Map<String, Double>, shapedScores: Map<String, Double>,
        s: Stroke, layout: SwipeLayout, lexicon: SwipeLexicon, topK: Int,
    ): List<SwipeCandidate> {
        if (candidates.size < 2 || keepsOrder(candidates[0].surface, s)) return candidates.take(topK)
        if (scratch.size < FEATURES * candidates.size) scratch = DoubleArray(FEATURES * candidates.size)
        if (drawn.size < candidates.size) drawn = BooleanArray(candidates.size)
        // the best fit of any word to the stroke: the closer a stroke comes to running right through some word's keys (as a
        // careful finger, or the emulator, draws), the more the shape counts again, so a perfect "thus" is not read as the
        // commoner "this"; by degrees, so that a stroke a little off the keys is not judged otherwise than one right on them
        var bestShape = Double.MAX_VALUE
        for ((n, c) in candidates.withIndex()) {
            val shaped = shapedScores[c.surface] ?: c.score
            val decoder = decoderScores[c.surface] ?: shaped
            drawn[n] = features(c.surface, c.freq, decoder, decoder - shaped, c.score - shaped, s, layout, lexicon, scratch, n * FEATURES)
            if (drawn[n]) bestShape = min(bestShape, scratch[n * FEATURES + 1])
        }
        val out = ArrayList<SwipeCandidate>(candidates.size)
        for ((n, c) in candidates.withIndex()) {
            if (!drawn[n]) {
                out += c
                continue
            }
            val off = n * FEATURES
            val shape = scratch[off + 1]
            scratch[off + OWN_FEATURES] = shape * closeness(bestShape, PRECISE)
            scratch[off + OWN_FEATURES + 1] = shape * closeness(bestShape, ROUGHLY)
            var add = 0.0
            for (j in 0 until FEATURES) add += weights[j] * scratch[off + j]
            out += if (add == 0.0 || !add.isFinite()) c else c.copy(score = c.score + add)
        }
        out.sortByDescending { it.score }
        return if (out.size > topK) out.subList(0, topK).toList() else out
    }

    /**
     * Whether a list whose best word is [first] keeps its order on stroke [s]: on a short stroke, and when [first] has an
     * apostrophe. Without this, on the pairs sentences (swipe/docs/swipe-accuracy.md) words of one or two letters came first
     * 16 % of the time against 24 % in Kaon 0.1.37, "I'd" read as "is" or "if" most of all.
     */
    fun keepsOrder(first: String, s: Stroke): Boolean {
        if (s.length < ShapeRescoring.SHORT_STROKE) return true
        for (ch in first) if (ch == '\'' || ch == '\u2019') return true
        return false
    }

    /** 1 for a best fit right on the keys, falling evenly to 0 at a shape penalty of [scale] and past it. */
    private fun closeness(bestShape: Double, scale: Double): Double = if (bestShape >= scale) 0.0 else 1.0 - bestShape / scale

    companion object {
        /** How many numbers each candidate is weighed by. */
        const val FEATURES = 16

        /** How many of them [features] gives (the rest depend on the whole list). */
        const val OWN_FEATURES = 14

        /**
         * The shape check's penalty of the best fit (its weight times the stroke's mean distance from the word's keys, in key
         * units: 0.2 for a stroke 0.05 key off them, 1 for the median of people's) at which a stroke stops counting as drawn
         * through the keys, closely and roughly: each word's shape penalty, times how close the best fit is (1 on the keys, 0 from
         * here on), is a feature of its own (15 and 16).
         */
        const val PRECISE = 0.5
        const val ROUGHLY = 1.0

        /** Distances past this many key units count as this many. */
        const val DIST_CAP = 2.0

        /**
         * The weights, in the order of [features] (all 0 would keep the order of Kaon 0.1.37). Fitted by a listwise softmax over
         * the 12 candidates (L2 1e-3) on the FUTO validation strokes (87 %), human-like strokes of every swipe language's tuning
         * sentences (5 %, at most 2000 a language) and strokes right through the keys of common English words and a little off
         * them (up to 0.1 key and row, 8 %), once with
         * the built-in pairs and once with the "Better suggestions" words before; reported on held-out data only
         * (swipe/docs/swipe-accuracy.md). Three weights are held at 0: the apostrophe's (the FUTO strokes were written without
         * apostrophes, so it learned a penalty that is not true of typing), the capital's (there capitals are mostly names,
         * so it learned to push back "I'd" and "I'm") and the doubled letter's (on a stroke that draws both, "soon" and "son"
         * are a coin toss that the frequency, not a learned habit, should settle). Five more were fitted for short strokes and
         * are left out, as short strokes keep their order ([keepsOrder]): on longer strokes those features were 0. The prior's
         * weight was fitted again alone with the models of "Better suggestions" release prediction-packs-2 (-0.40, from -0.25;
         * without the download it reads the same anywhere from -0.5 to 0).
         */
        @JvmField
        val WEIGHTS = doubleArrayOf(
            -0.2042, 0.7579, -0.4000, -0.4649, 0.0479, // log frequency, shape, prior, decoder, keys visited
            -0.4506, -0.2262, -0.1510, 0.0, 0.0, 0.0, // start, end, length ratio, doubled, apostrophe, capital
            0.1917, -0.2370, -0.0098, // time per key, two keys or fewer, long word's decoder
            -0.4676, -0.1802, // shape, as close as the best fit is to the keys, closely and roughly
        )
    }
}
