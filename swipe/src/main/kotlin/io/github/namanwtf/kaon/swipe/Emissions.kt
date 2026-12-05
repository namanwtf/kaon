/*
 * Derived from CleverKeys (https://github.com/tribixbite/CleverKeys), GPL-3.0-only; modified for Kaon.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

/**
 * Per-frame log-probability matrix that the beam decoder consumes.
 *
 * Shape `[frames][numClasses]`, row-major, with `numClasses == K + 1`: columns `[0, K)` are the
 * layout's letters in emission-column order and the last column is the CTC blank.
 */
class Emissions(
    val values: FloatArray,
    val frames: Int,
    val numClasses: Int,
) {
    init {
        require(frames >= 0) { "frames must be >= 0, was $frames" }
        require(numClasses >= 2) { "numClasses must be >= 2 (letters + blank), was $numClasses" }
        require(values.size >= frames * numClasses) {
            "values length ${values.size} < frames*numClasses (${frames * numClasses})"
        }
    }

    /** Blank is always the last column. */
    val blankIndex: Int get() = numClasses - 1

    /** Number of letter columns (excluding blank). */
    val alphabetSize: Int get() = numClasses - 1

    fun at(t: Int, c: Int): Float = values[t * numClasses + c]

    /** True if every value is finite (no NaN or infinity). */
    fun isFinite(): Boolean {
        for (i in 0 until frames * numClasses) if (!values[i].isFinite()) return false
        return true
    }

    /**
     * Re-orders the letter columns into another alphabet's order: column `i` of the result is
     * column `columnOf[i]` of this matrix, or [MISSING_LOG_PROB] when `columnOf[i] < 0` (a
     * letter the layout does not have). Blank stays last.
     */
    fun remap(columnOf: IntArray): Emissions {
        val outWidth = columnOf.size + 1
        val out = FloatArray(frames * outWidth)
        for (t in 0 until frames) {
            val src = t * numClasses
            val dst = t * outWidth
            for (i in columnOf.indices) {
                val c = columnOf[i]
                out[dst + i] = if (c >= 0) values[src + c] else MISSING_LOG_PROB
            }
            out[dst + columnOf.size] = values[src + blankIndex]
        }
        return Emissions(out, frames, outWidth)
    }

    companion object {
        /** Log-probability used for letters that the current layout cannot produce. */
        const val MISSING_LOG_PROB = -1.0e4f

        /**
         * Slices a raw encoder head `[frames][maxKeys + 1]` (blank at column `maxKeys`) down to
         * `[frames][numLetters + 1]` with blank moved to column `numLetters`.
         */
        fun sliceFromHead(fullHead: FloatArray, frames: Int, maxKeys: Int, numLetters: Int): Emissions {
            require(numLetters in 1..maxKeys) { "numLetters $numLetters out of range 1..$maxKeys" }
            val headWidth = maxKeys + 1
            require(fullHead.size >= frames * headWidth) { "head too short" }
            val outWidth = numLetters + 1
            val out = FloatArray(frames * outWidth)
            for (t in 0 until frames) {
                val srcBase = t * headWidth
                val dstBase = t * outWidth
                System.arraycopy(fullHead, srcBase, out, dstBase, numLetters)
                out[dstBase + numLetters] = fullHead[srcBase + maxKeys]
            }
            return Emissions(out, frames, outWidth)
        }
    }
}

/**
 * Source of per-frame log-emissions for a featurized swipe.
 *
 * Implementations receive the `[2, 64]` path tensor from [SwipeFeaturizer.featurize] plus the
 * layout tensors, and return emissions already sliced to the layout's K letters plus blank.
 */
interface EmissionModel {
    fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions
}
