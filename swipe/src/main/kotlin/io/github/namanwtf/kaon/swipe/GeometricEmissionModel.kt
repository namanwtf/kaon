/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Model-free [EmissionModel]: builds pseudo log-emissions from the geometry of the path, so the
 * same beam decoder works as a language-independent fallback on any layout and script.
 *
 * One frame per resampled point (optionally strided). Each letter gets the logit
 * `-d² / (2σ²)`, with `d` the distance from the point to the key centre in key units (dx divided
 * by the typical key width, dy by the row pitch, both estimated from the key centres). Blank gets
 * a logit that depends on how likely the point is to be a letter at all: high ([blankLogit]) while
 * the finger travels, low ([cornerBlankLogit]) where the path turns or slows down, and lowest
 * ([endpointBlankLogit]) at the first and last point, because a swipe starts on its first letter
 * and ends on its last. Without this, a word could skip a corner of the path for free. Each row is
 * log-softmax normalised.
 *
 * @property sigma Gaussian width in key units.
 * @property blankLogit blank logit while the finger travels straight at normal speed.
 * @property cornerBlankLogit blank logit at sharp turns and pauses.
 * @property endpointBlankLogit blank logit at the first and last frame.
 * @property stride use every `stride`-th resampled point as a frame (1 = all 64).
 */
class GeometricEmissionModel(
    val sigma: Double = DEFAULT_SIGMA,
    val blankLogit: Double = DEFAULT_BLANK_LOGIT,
    val cornerBlankLogit: Double = DEFAULT_CORNER_BLANK_LOGIT,
    val endpointBlankLogit: Double = DEFAULT_ENDPOINT_BLANK_LOGIT,
    val stride: Int = DEFAULT_STRIDE,
) : EmissionModel {

    init {
        require(sigma > 0.0 && sigma.isFinite()) { "sigma must be positive, was $sigma" }
        require(stride >= 1) { "stride must be >= 1, was $stride" }
    }

    private var cachedLayout: SwipeFeaturizer.PaddedLayout? = null
    private var keyW = 1.0
    private var rowH = 1.0
    private val salience = DoubleArray(SwipeFeaturizer.RESAMPLE_LENGTH)
    private val speed = DoubleArray(SwipeFeaturizer.RESAMPLE_LENGTH)

    @Synchronized
    override fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions {
        val n = SwipeFeaturizer.RESAMPLE_LENGTH
        require(features.size == 2 * n) { "features length ${features.size}" }
        if (cachedLayout !== paddedLayout) {
            estimateKeySize(paddedLayout)
            cachedLayout = paddedLayout
        }
        computeSalience(features)
        val k = paddedLayout.numLetters
        val keys = paddedLayout.keys
        val width = k + 1
        // frame indices 0, stride, 2*stride, ..., always ending on the last point
        val frames = (n - 1 + stride - 1) / stride + 1
        val out = FloatArray(frames * width)
        val inv2s2 = 1.0 / (2.0 * sigma * sigma)
        val invW = 1.0 / keyW
        val invH = 1.0 / rowH
        for (f in 0 until frames) {
            val i = if (f == frames - 1) n - 1 else f * stride
            val x = features[i].toDouble()
            val y = features[n + i].toDouble()
            val base = f * width
            var max = if (f == 0 || f == frames - 1) endpointBlankLogit
                else blankLogit + (cornerBlankLogit - blankLogit) * salience[i]
            out[base + k] = max.toFloat()
            for (c in 0 until k) {
                val dx = (x - keys[2 * c]) * invW
                val dy = (y - keys[2 * c + 1]) * invH
                val logit = -(dx * dx + dy * dy) * inv2s2
                out[base + c] = logit.toFloat()
                if (logit > max) max = logit
            }
            var sum = 0.0
            for (c in 0..k) sum += exp(out[base + c] - max)
            val norm = max + ln(sum)
            for (c in 0..k) out[base + c] = (out[base + c] - norm).toFloat()
        }
        return Emissions(out, frames, width)
    }

    /**
     * Per point, how much it looks like an intended key (0..1): the larger of a turn score (angle
     * between the incoming and outgoing direction over a few points) and a pause score (speed
     * well below the swipe's median speed). Distances are in key units.
     */
    private fun computeSalience(features: FloatArray) {
        val n = SwipeFeaturizer.RESAMPLE_LENGTH
        fun px(i: Int) = features[i.coerceIn(0, n - 1)] / keyW
        fun py(i: Int) = features[n + i.coerceIn(0, n - 1)] / rowH
        for (i in 0 until n) {
            speed[i] = hypot(px(i + 1) - px(i - 1), py(i + 1) - py(i - 1)) / 2
        }
        val sorted = speed.copyOf().also { it.sort() }
        val median = maxOf(sorted[n / 2], 1e-6)
        for (i in 0 until n) {
            val ax = px(i) - px(i - TURN_SPAN)
            val ay = py(i) - py(i - TURN_SPAN)
            val bx = px(i + TURN_SPAN) - px(i)
            val by = py(i + TURN_SPAN) - py(i)
            val la = hypot(ax, ay)
            val lb = hypot(bx, by)
            val turn = if (la < 1e-6 || lb < 1e-6) 0.0 else {
                val cos = ((ax * bx + ay * by) / (la * lb)).coerceIn(-1.0, 1.0)
                ((acos(cos) - TURN_MIN) / (TURN_FULL - TURN_MIN)).coerceIn(0.0, 1.0)
            }
            val pause = (1.0 - speed[i] / (PAUSE_RATIO * median)).coerceIn(0.0, 1.0)
            salience[i] = maxOf(turn, pause)
        }
    }

    /** Key width = median horizontal gap to the nearest key in the same row; row pitch likewise. */
    private fun estimateKeySize(layout: SwipeFeaturizer.PaddedLayout) {
        val k = layout.numLetters
        val keys = layout.keys
        val sameRowEps = 0.02
        val gaps = ArrayList<Double>()
        for (i in 0 until k) {
            var best = Double.MAX_VALUE
            for (j in 0 until k) {
                if (i == j || kotlin.math.abs(keys[2 * i + 1] - keys[2 * j + 1]) > sameRowEps) continue
                val d = kotlin.math.abs((keys[2 * i] - keys[2 * j]).toDouble())
                if (d > 1e-6 && d < best) best = d
            }
            if (best < Double.MAX_VALUE) gaps.add(best)
        }
        val rows = (0 until k).map { keys[2 * it + 1].toDouble() }.sorted()
        val rowGaps = ArrayList<Double>()
        for (i in 1 until rows.size) {
            val d = rows[i] - rows[i - 1]
            if (d > sameRowEps) rowGaps.add(d)
        }
        keyW = if (gaps.isEmpty()) 0.1 else gaps.sorted()[gaps.size / 2]
        rowH = if (rowGaps.isEmpty()) keyW else rowGaps.sorted()[rowGaps.size / 2]
    }

    companion object {
        // Tuned on the synthetic benchmark (SwipeAccuracyBenchmarkTest).
        const val DEFAULT_SIGMA = 0.3
        const val DEFAULT_BLANK_LOGIT = 3.0
        const val DEFAULT_CORNER_BLANK_LOGIT = -3.0
        const val DEFAULT_ENDPOINT_BLANK_LOGIT = -8.0
        const val DEFAULT_STRIDE = 1

        /** Points on each side used to measure the turn angle. */
        private const val TURN_SPAN = 2

        /** Turns below this angle (radians) score 0, at or above [TURN_FULL] score 1. */
        private const val TURN_MIN = 0.35
        private const val TURN_FULL = 1.4

        /** Speed below this fraction of the median counts as a pause. */
        private const val PAUSE_RATIO = 0.5
    }
}
