/*
 * Derived from CleverKeys (https://github.com/tribixbite/CleverKeys), GPL-3.0-only; modified for Kaon.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

/**
 * Turns a touch path into the swipe encoder's fixed `[2, 64]` input tensor.
 *
 * Two-stage resample: first to a uniform ~60 Hz time grid, then index-uniform to
 * [RESAMPLE_LENGTH] frames, clipped to [0,1]. All interpolation is done in [Double] and cast to
 * [Float] only at the end, so the output is bit-identical to the reference featurizer the
 * encoder was trained with (checked against the golden fixture in the unit tests).
 *
 * Input points must already be in the layout's normalised frame ([SwipeLayout.normalizeX]).
 */
object SwipeFeaturizer {

    /** Fixed encoder input length T. */
    const val RESAMPLE_LENGTH = 64

    /** Encoder key capacity; layout tensors are padded to this. */
    const val MAX_KEYS = 64

    /** 60 Hz sample interval in ms. */
    const val HZ_INTERVAL_MS = 1000.0 / 60.0

    /**
     * Upper bound on the stage-1 sample count (about 34 s at 60 Hz). Longer spans (for example
     * nanosecond timestamps passed as milliseconds) are resampled to this many points instead,
     * which keeps the work and memory bounded; such a path is not a real swipe anyway.
     */
    const val MAX_60HZ_SAMPLES = 2048

    private const val EPS = 1e-12

    /** Leftmost index `i` with `t[i] >= target`. */
    private fun lowerBound(t: DoubleArray, n: Int, target: Double): Int {
        var lo = 0
        var hi = n
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (t[mid] < target) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun lerp(a: Double, b: Double, t: Double): Double = a + t * (b - a)

    /**
     * Stage 1: resample to ~60 Hz. Output count is `max(2, rint(duration / 16.667) + 1)` at
     * times `linspace(t0, tEnd, count)`, values by lower-bound segment interpolation.
     */
    fun resampleTo60Hz(x: DoubleArray, y: DoubleArray, t: DoubleArray, n: Int = x.size): Pair<DoubleArray, DoubleArray> {
        if (n == 0) return Pair(DoubleArray(0), DoubleArray(0))
        if (n == 1) return Pair(doubleArrayOf(x[0], x[0]), doubleArrayOf(y[0], y[0]))

        val t0 = t[0]
        val duration = t[n - 1] - t0
        if (!(duration > EPS)) { // also catches NaN
            return Pair(doubleArrayOf(x[0], x[n - 1]), doubleArrayOf(y[0], y[n - 1]))
        }

        val steps = Math.rint(duration / HZ_INTERVAL_MS)
        val numOutput = if (steps >= MAX_60HZ_SAMPLES - 1) MAX_60HZ_SAMPLES else maxOf(2, steps.toInt() + 1)
        val step = duration / (numOutput - 1)
        val outX = DoubleArray(numOutput)
        val outY = DoubleArray(numOutput)
        for (i in 0 until numOutput) {
            var targetT = t0 + i * step
            if (targetT > t[n - 1]) targetT = t[n - 1]
            val idx1 = lowerBound(t, n, targetT)
            when {
                idx1 == 0 -> { outX[i] = x[0]; outY[i] = y[0] }
                idx1 >= n -> { outX[i] = x[n - 1]; outY[i] = y[n - 1] }
                else -> {
                    val idx0 = idx1 - 1
                    val seg = t[idx1] - t[idx0]
                    val frac = if (seg > EPS) (targetT - t[idx0]) / seg else 0.0
                    outX[i] = lerp(x[idx0], x[idx1], frac)
                    outY[i] = lerp(y[idx0], y[idx1], frac)
                }
            }
        }
        return Pair(outX, outY)
    }

    /** Stage 2: fixed length by index-uniform interpolation, clipped to [0,1]. */
    fun resampleFixed(x: DoubleArray, y: DoubleArray, length: Int = RESAMPLE_LENGTH): Pair<DoubleArray, DoubleArray> {
        val outX = DoubleArray(length)
        val outY = DoubleArray(length)
        val n = x.size
        if (n == 0) return Pair(outX, outY)
        if (n == 1) {
            outX.fill(x[0].coerceIn(0.0, 1.0))
            outY.fill(y[0].coerceIn(0.0, 1.0))
            return Pair(outX, outY)
        }
        for (i in 0 until length) {
            val fracPos = i.toDouble() / (length - 1)
            val idx = fracPos * (n - 1)
            val idx0 = idx.toInt()
            val idx1 = minOf(idx0 + 1, n - 1)
            val frac = idx - idx0
            outX[i] = lerp(x[idx0], x[idx1], frac).coerceIn(0.0, 1.0)
            outY[i] = lerp(y[idx0], y[idx1], frac).coerceIn(0.0, 1.0)
        }
        return Pair(outX, outY)
    }

    /**
     * Featurizes a normalised path into the encoder tensor, flattened as `[x0..x63, y0..y63]`.
     *
     * @param px normalised x per sample.
     * @param py normalised y per sample.
     * @param pt timestamp in ms per sample (non-decreasing).
     * @param n number of samples to use (defaults to all).
     */
    fun featurize(px: DoubleArray, py: DoubleArray, pt: DoubleArray, n: Int = px.size): FloatArray {
        require(n <= px.size && n <= py.size && n <= pt.size) { "n exceeds the point arrays" }
        val (hx, hy) = resampleTo60Hz(px, py, pt, n)
        val (rx, ry) = resampleFixed(hx, hy, RESAMPLE_LENGTH)
        val out = FloatArray(2 * RESAMPLE_LENGTH)
        for (i in 0 until RESAMPLE_LENGTH) {
            out[i] = rx[i].toFloat()
            out[RESAMPLE_LENGTH + i] = ry[i].toFloat()
        }
        return out
    }

    /**
     * Builds the encoder's layout tensors: key centres in slots `[0, K)` as interleaved
     * `(cx, cy)` (the rest `(0, 0)`), and a mask that is true for the K real keys.
     */
    fun buildPaddedLayout(layout: SwipeLayout): PaddedLayout {
        val k = layout.size
        require(k <= MAX_KEYS) { "layout has $k keys, exceeds $MAX_KEYS" }
        val keys = FloatArray(MAX_KEYS * 2)
        val mask = BooleanArray(MAX_KEYS)
        for (i in 0 until k) {
            keys[i * 2] = layout.centersX[i]
            keys[i * 2 + 1] = layout.centersY[i]
            mask[i] = true
        }
        return PaddedLayout(keys, mask, k)
    }

    /**
     * Padded encoder layout tensors.
     *
     * @property keys `[MAX_KEYS, 2]` row-major key centres.
     * @property mask `[MAX_KEYS]`, true for real keys.
     * @property numLetters number of real keys K (emission columns kept after slicing).
     */
    class PaddedLayout(val keys: FloatArray, val mask: BooleanArray, val numLetters: Int) {
        init {
            require(keys.size == MAX_KEYS * 2 && mask.size == MAX_KEYS) { "padded tensors must be sized for $MAX_KEYS keys" }
            require(numLetters in 1..MAX_KEYS) { "numLetters out of range: $numLetters" }
        }
    }
}
