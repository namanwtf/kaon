/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import kotlin.math.abs

/** Typical key size of a layout in the normalised frame, estimated from the key centres alone. */
internal object KeyScale {
    private const val SAME_ROW_EPS = 0.02

    /**
     * Key width = median horizontal gap to the nearest key in the same row; row pitch = median
     * gap between distinct row heights. [keys] holds interleaved `(cx, cy)` for [k] letters.
     * Returns `(keyWidth, rowPitch)`.
     */
    fun estimate(keys: FloatArray, k: Int): Pair<Double, Double> {
        val gaps = ArrayList<Double>()
        for (i in 0 until k) {
            var best = Double.MAX_VALUE
            for (j in 0 until k) {
                if (i == j || abs(keys[2 * i + 1] - keys[2 * j + 1]) > SAME_ROW_EPS) continue
                val d = abs((keys[2 * i] - keys[2 * j]).toDouble())
                if (d > 1e-6 && d < best) best = d
            }
            if (best < Double.MAX_VALUE) gaps.add(best)
        }
        val rows = (0 until k).map { keys[2 * it + 1].toDouble() }.sorted()
        val rowGaps = ArrayList<Double>()
        for (i in 1 until rows.size) {
            val d = rows[i] - rows[i - 1]
            if (d > SAME_ROW_EPS) rowGaps.add(d)
        }
        val keyW = if (gaps.isEmpty()) 0.1 else gaps.sorted()[gaps.size / 2]
        val rowH = if (rowGaps.isEmpty()) keyW else rowGaps.sorted()[rowGaps.size / 2]
        return keyW to rowH
    }
}
