/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import kotlin.math.hypot
import kotlin.math.min

/**
 * Settings of the shape rescoring stage ([SwipeShapeRescorer]).
 *
 * @property weight score units subtracted per key unit of mean distance between the stroke and a
 *   candidate's ideal path (the same units as [SwipeCandidate.score]).
 * @property pool how many of the decoder's best candidates are rescored (the decoder is asked
 *   for at least this many).
 * @property points number of arc-length samples both paths are reduced to.
 * @property maxDistance per-sample distance cap in key units, so one wild point (an overshoot,
 *   a stray start) cannot dominate the mean.
 * @property endWeight extra weight on where the stroke starts and ends: the mean of the (capped) distances between the
 *   stroke's first and last points and the word's first and last keys is added to the cost this many times. A finger
 *   starts on the word's first key and lifts on its last one far more precisely than it passes the keys between, so "had"
 *   and "has", "big" and "bug" are told apart by their ends. 0 is the rescoring of Kaon 0.1.22.
 * @property shortStroke a stroke shorter than this, in the units of the comparison (x in key widths, y in row pitches), is
 *   rescored with [shortWeight] instead of [weight]; 0 rescores every stroke with [weight] (the rescoring of Kaon 0.1.26).
 *   People's short strokes are sloppy for their length: a start a third of a key off is a tenth of a long word's path but a
 *   third of a two-key word's, so on a short stroke the mean distance says less and the encoder and the word's frequency
 *   should say more ("Better short words", [SHORT_STROKE], [SHORT_WEIGHT]; swipe/docs/swipe-accuracy.md).
 * @property shortWeight the weight for a stroke shorter than [shortStroke].
 */
data class ShapeRescoring(
    val weight: Double = DEFAULT_WEIGHT,
    val pool: Int = DEFAULT_POOL,
    val points: Int = DEFAULT_POINTS,
    val maxDistance: Double = DEFAULT_MAX_DISTANCE,
    val endWeight: Double = 0.0,
    val shortStroke: Double = 0.0,
    val shortWeight: Double = weight,
) {
    init {
        require(weight >= 0.0 && weight.isFinite()) { "weight must be finite and >= 0" }
        require(pool >= 1) { "pool must be >= 1" }
        require(points >= 4) { "points must be >= 4" }
        require(maxDistance > 0.0) { "maxDistance must be > 0" }
        require(endWeight >= 0.0 && endWeight.isFinite()) { "endWeight must be finite and >= 0" }
        require(shortStroke >= 0.0 && shortStroke.isFinite()) { "shortStroke must be finite and >= 0" }
        require(shortWeight >= 0.0 && shortWeight.isFinite()) { "shortWeight must be finite and >= 0" }
    }

    /** This rescoring with "Better short words": strokes shorter than [SHORT_STROKE] key units weigh the shape [SHORT_WEIGHT]. */
    fun withBetterShortWords(): ShapeRescoring = copy(shortStroke = SHORT_STROKE, shortWeight = SHORT_WEIGHT)

    /** The weight for a stroke [length] long (in key units). */
    fun weightFor(length: Double): Double = if (length < shortStroke) shortWeight else weight

    companion object {
        const val DEFAULT_WEIGHT = 3.0
        const val DEFAULT_POOL = 12
        const val DEFAULT_POINTS = 32
        const val DEFAULT_MAX_DISTANCE = 3.0

        /**
         * "Better short words": a stroke shorter than this many key units (most two-key words and the shorter three-key ones) is
         * rescored with [SHORT_WEIGHT]. Chosen on the FUTO swipe-1 validation split, where 4 to 6 units with a weight of 1.5 to
         * 2 all helped, 2.5 about half as much.
         */
        const val SHORT_STROKE = 5.0

        /**
         * "Better short words": the shape weight of a stroke shorter than [SHORT_STROKE]. 1.5 fixed four more of the validation
         * split's 16 437 swipes than 2.0, but read a clean "us" as "is" and "st" as "at" and cost synthetic strokes twice as
         * much; at 2.0 each of the 400 most frequent short English words still comes first on a clean stroke.
         */
        const val SHORT_WEIGHT = 2.0
    }
}

/**
 * Re-ranks the decoder's best candidates by how well each one's ideal path (the polyline through
 * the centres of its keys) fits the stroke.
 *
 * Why: the CTC encoder reads a few key visits per swipe and is sure about the letters it saw, not
 * about the ones it missed, and the decoder normalises the log-likelihood by word length, so a
 * word whose extra letters the encoder overlooked ("the" for "there", where the finger goes
 * t-h-e-r-e) loses only a fraction of the evidence it should. A stroke that wanders a key width
 * past the end of a short word or ends one key away from a candidate's last letter ("help" for
 * "hello": o and p are neighbours) is exactly what the shape comparison sees.
 *
 * Both paths are resampled to [ShapeRescoring.points] points at uniform arc length, in key units
 * (x by the key width, y by the row pitch, so one key is 1 in either direction), and compared
 * point by point (the shape channel of SHARK2-style gesture keyboards). The final score is
 * `score - weight * meanDistance`. Unlike the CTC, this sees the whole path, but it knows
 * nothing about timing: that stays with the encoder.
 *
 * One instance is not thread-safe (scratch arrays); [SwipeEngine] serialises calls.
 */
internal class SwipeShapeRescorer(val config: ShapeRescoring) {

    private val n = config.points
    private val strokeX = DoubleArray(n)
    private val strokeY = DoubleArray(n)
    private val wordX = DoubleArray(n)
    private val wordY = DoubleArray(n)

    private var scaleLayout: SwipeLayout? = null
    private var invKeyW = 1.0
    private var invRowH = 1.0

    // polyline scratch
    private var polyX = DoubleArray(16)
    private var polyY = DoubleArray(16)

    private fun updateScale(layout: SwipeLayout) {
        if (scaleLayout === layout) return
        val (w, h) = KeyScale.estimate(layout.padded.keys, layout.padded.numLetters)
        invKeyW = 1.0 / w
        invRowH = 1.0 / h
        scaleLayout = layout
    }

    /**
     * Returns [candidates] re-scored and re-sorted, at most [topK]; candidates whose letters are
     * not all on the layout keep their score. The stroke is given in the layout's normalised
     * frame (first [m] points).
     */
    fun rescore(
        candidates: List<SwipeCandidate>, nx: DoubleArray, ny: DoubleArray, m: Int,
        layout: SwipeLayout, lexicon: SwipeLexicon, topK: Int,
    ): List<SwipeCandidate> {
        if (candidates.size < 2 || m < 2 || config.weight == 0.0) return candidates.take(topK)
        updateScale(layout)
        val length = resampleStroke(nx, ny, m)
        if (length < 0.0) return candidates.take(topK)
        val weight = config.weightFor(length)
        val count = min(candidates.size, config.pool)
        val out = ArrayList<SwipeCandidate>(candidates.size)
        for (i in 0 until count) {
            val c = candidates[i]
            val cost = shapeCost(c.surface, layout, lexicon)
            out += if (cost < 0.0) c else c.copy(score = c.score - weight * cost)
        }
        // beyond the pool: keep the decoder's order and score, below every rescored candidate in practice
        for (i in count until candidates.size) out += candidates[i]
        out.sortByDescending { it.score }
        return if (out.size > topK) out.subList(0, topK).toList() else out
    }

    /** Resamples the stroke into [strokeX]/[strokeY]; its length in key units, or -1 if it has no length. */
    private fun resampleStroke(nx: DoubleArray, ny: DoubleArray, m: Int): Double {
        if (polyX.size < m) {
            polyX = DoubleArray(m)
            polyY = DoubleArray(m)
        }
        for (i in 0 until m) {
            polyX[i] = nx[i] * invKeyW
            polyY[i] = ny[i] * invRowH
        }
        return resample(polyX, polyY, m, strokeX, strokeY)
    }

    /**
     * Shape cost of [surface] against the resampled stroke (mean capped distance in key units),
     * or -1 if the word cannot be drawn on this layout.
     */
    private fun shapeCost(surface: String, layout: SwipeLayout, lexicon: SwipeLexicon): Double {
        val path = WordFolding.fold(surface, lexicon::columnOf) ?: return -1.0
        if (path.isEmpty()) return -1.0
        if (polyX.size < path.length) {
            polyX = DoubleArray(path.length)
            polyY = DoubleArray(path.length)
        }
        var k = 0
        var last = -1
        for (ch in path) {
            val col = layout.indexOf(ch)
            if (col < 0) return -1.0
            if (col == last) continue // a doubled letter is one key visit
            last = col
            polyX[k] = layout.centersX[col] * invKeyW
            polyY[k] = layout.centersY[col] * invRowH
            k++
        }
        if (k == 1) {
            wordX.fill(polyX[0])
            wordY.fill(polyY[0])
        } else if (resample(polyX, polyY, k, wordX, wordY) < 0.0) {
            return -1.0
        }
        val cap = config.maxDistance
        var sum = 0.0
        for (i in 0 until n) {
            val d = hypot(strokeX[i] - wordX[i], strokeY[i] - wordY[i])
            sum += if (d < cap) d else cap
        }
        val mean = sum / n
        if (config.endWeight == 0.0) return mean
        val dStart = min(hypot(strokeX[0] - wordX[0], strokeY[0] - wordY[0]), cap)
        val dEnd = min(hypot(strokeX[n - 1] - wordX[n - 1], strokeY[n - 1] - wordY[n - 1]), cap)
        return mean + config.endWeight * (dStart + dEnd) / 2
    }

    /** Uniform arc-length resampling of the polyline `(px, py)[0, m)` into [n] points; its length, or -1 if it has no length. */
    private fun resample(px: DoubleArray, py: DoubleArray, m: Int, outX: DoubleArray, outY: DoubleArray): Double {
        var total = 0.0
        for (i in 1 until m) total += hypot(px[i] - px[i - 1], py[i] - py[i - 1])
        if (!(total > 1e-9)) return -1.0
        var seg = 0
        var segStart = 0.0
        var segLen = hypot(px[1] - px[0], py[1] - py[0])
        for (j in 0 until n) {
            val target = total * j / (n - 1)
            while (seg < m - 2 && segStart + segLen < target) {
                segStart += segLen
                seg++
                segLen = hypot(px[seg + 1] - px[seg], py[seg + 1] - py[seg])
            }
            val f = if (segLen > 1e-12) ((target - segStart) / segLen).coerceIn(0.0, 1.0) else 0.0
            outX[j] = px[seg] + f * (px[seg + 1] - px[seg])
            outY[j] = py[seg] + f * (py[seg + 1] - py[seg])
        }
        return total
    }
}
