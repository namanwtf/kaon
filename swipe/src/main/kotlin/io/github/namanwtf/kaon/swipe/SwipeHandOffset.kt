/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import kotlin.math.abs
import kotlin.math.hypot

/**
 * "Learn where you swipe" (swipe/docs/swipe-accuracy.md, "Where your finger goes (after 0.1.37)"): how far a person's strokes
 * lie, as a whole, from the keys of the words they keep, and the stroke moved back by that much before it is decoded.
 *
 * A thumb that lands a third of a key low on every key draws every word a third of a key low; the encoder reads such a stroke
 * worse (on people's strokes moved 0.35 row down and 0.3 key right, top-1 falls from 89.9 to 84.0 %). [measure] gives the
 * mean offset between a stroke and the word kept for it, both resampled at [POINTS] points by arc length, in key widths and
 * row pitches; the keyboard keeps a running average of it (with the learned taps, encrypted, per layout and keyboard width)
 * and [shifted] takes it off the next strokes. A stroke whose offset is more than [MAX_SAMPLE] (another word than the one
 * drawn) teaches nothing.
 */
object SwipeHandOffset {
    /** Points both paths are resampled to. */
    const val POINTS = 32

    /** A stroke further than this from the kept word's keys, on average (key units), teaches nothing. */
    const val MAX_SAMPLE = 1.0f

    /**
     * The mean offset of the stroke (`xs`, `ys` in the layout's pixels, [n] points) from the key path of [word] on [layout],
     * as `[dx in key widths, dy in row pitches]`, or null when it cannot be measured (a word of one key or with a letter the
     * layout lacks, a stroke without length) or is further than [MAX_SAMPLE].
     */
    fun measure(xs: FloatArray, ys: FloatArray, n: Int, layout: SwipeLayout, word: String): FloatArray? {
        if (n < 2 || n > xs.size || n > ys.size) return null
        val path = WordFolding.fold(word, layout::indexOf, layout.folds) ?: return null
        val (kw, rh) = KeyScale.estimate(layout.padded.keys, layout.padded.numLetters)
        val keyW = kw * layout.width
        val rowH = rh * layout.height
        if (!(keyW > 0.0) || !(rowH > 0.0)) return null
        val px = DoubleArray(path.length)
        val py = DoubleArray(path.length)
        var k = 0
        var last = -1
        for (ch in path) {
            val col = layout.indexOf(ch)
            if (col < 0) return null
            if (col == last) continue
            last = col
            px[k] = (layout.originX + layout.centersX[col] * layout.width) / keyW
            py[k] = (layout.originY + layout.centersY[col] * layout.height) / rowH
            k++
        }
        if (k < 2) return null
        val sx = DoubleArray(n)
        val sy = DoubleArray(n)
        var m = 0
        for (i in 0 until n) {
            if (!xs[i].isFinite() || !ys[i].isFinite()) continue
            sx[m] = xs[i] / keyW
            sy[m] = ys[i] / rowH
            m++
        }
        if (m < 2) return null
        val ax = DoubleArray(POINTS)
        val ay = DoubleArray(POINTS)
        val bx = DoubleArray(POINTS)
        val by = DoubleArray(POINTS)
        if (!resample(sx, sy, m, ax, ay) || !resample(px, py, k, bx, by)) return null
        var dx = 0.0
        var dy = 0.0
        for (j in 0 until POINTS) {
            dx += ax[j] - bx[j]
            dy += ay[j] - by[j]
        }
        val ox = (dx / POINTS).toFloat()
        val oy = (dy / POINTS).toFloat()
        if (!ox.isFinite() || !oy.isFinite() || abs(ox) > MAX_SAMPLE || abs(oy) > MAX_SAMPLE) return null
        return floatArrayOf(ox, oy)
    }

    /**
     * The stroke moved back by [dx] key widths and [dy] row pitches of [layout] (a copy; the arrays given are not changed), or
     * the same arrays when both are 0.
     */
    fun shifted(xs: FloatArray, ys: FloatArray, n: Int, layout: SwipeLayout, dx: Float, dy: Float): Pair<FloatArray, FloatArray> {
        if (dx == 0f && dy == 0f) return xs to ys
        val (kw, rh) = KeyScale.estimate(layout.padded.keys, layout.padded.numLetters)
        val mx = (dx * kw * layout.width).toFloat()
        val my = (dy * rh * layout.height).toFloat()
        val ox = xs.copyOf()
        val oy = ys.copyOf()
        for (i in 0 until minOf(n, ox.size, oy.size)) {
            ox[i] -= mx
            oy[i] -= my
        }
        return ox to oy
    }

    /** Uniform arc-length resampling of `(px, py)[0, m)` into [POINTS] points; false when it has no length. */
    private fun resample(px: DoubleArray, py: DoubleArray, m: Int, outX: DoubleArray, outY: DoubleArray): Boolean {
        var total = 0.0
        for (i in 1 until m) total += hypot(px[i] - px[i - 1], py[i] - py[i - 1])
        if (!(total > 1e-9)) return false
        var seg = 0
        var segStart = 0.0
        var segLen = hypot(px[1] - px[0], py[1] - py[0])
        for (j in 0 until POINTS) {
            val target = total * j / (POINTS - 1)
            while (seg < m - 2 && segStart + segLen < target) {
                segStart += segLen
                seg++
                segLen = hypot(px[seg + 1] - px[seg], py[seg + 1] - py[seg])
            }
            val f = if (segLen > 1e-12) ((target - segStart) / segLen).coerceIn(0.0, 1.0) else 0.0
            outX[j] = px[seg] + f * (px[seg + 1] - px[seg])
            outY[j] = py[seg] + f * (py[seg + 1] - py[seg])
        }
        return true
    }
}
