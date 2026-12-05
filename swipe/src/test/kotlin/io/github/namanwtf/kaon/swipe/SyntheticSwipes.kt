/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import kotlin.math.hypot
import kotlin.random.Random

/**
 * Seeded generator of synthetic swipe traces on a pixel keyboard.
 *
 * A trace is a Catmull-Rom spline through the centres of the word's keys (consecutive repeated
 * letters collapse to one key), with
 *  - Gaussian landing noise per key ([landingSd] key widths),
 *  - corner cutting: interior waypoints pulled towards the midpoint of their neighbours (or, with
 *    [overshoot], pushed past the key),
 *  - per-swipe speed, a per-segment blend of constant and minimum-jerk velocity (slowing down
 *    near keys by a random amount), a short dwell at the start and the end,
 *  - 60-120 Hz sampling with interval jitter and 1 px tremor.
 *
 * This is a model of swiping, not recorded human data.
 */
class SyntheticSwipes(
    private val layout: SwipeLayout,
    seed: Long,
    private val landingSd: Double = 0.18,
    /**
     * Largest overshoot, as a fraction of a waypoint's offset to the midpoint of its neighbours: the
     * corner is pushed OUT instead of cut by a random amount up to this (0 = never overshoot,
     * the default of the accuracy benchmark; drawing it does not change the random sequence).
     */
    private val overshoot: Double = 0.0,
) {
    private val rnd = Random(seed)

    class Trace(val xs: FloatArray, val ys: FloatArray, val ts: LongArray) {
        val size: Int get() = xs.size
    }

    private fun gauss(): Double {
        // Box-Muller
        var u = 0.0
        while (u <= 1e-12) u = rnd.nextDouble()
        val v = rnd.nextDouble()
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * v)
    }

    /** Pixel centre of a layout column. */
    private fun cx(c: Int) = layout.originX + layout.centersX[c] * layout.width.toDouble()
    private fun cy(c: Int) = layout.originY + layout.centersY[c] * layout.height.toDouble()

    /** Trace for a key path of layout letters, or null if it touches fewer than two keys. */
    fun generate(keyPath: String): Trace? {
        val cols = ArrayList<Int>()
        for (ch in keyPath) {
            val c = layout.indexOf(ch)
            require(c >= 0) { "letter $ch not on the layout" }
            if (cols.isEmpty() || cols.last() != c) cols.add(c)
        }
        if (cols.size < 2) return null
        val kw = layout.keyWidth.toDouble()
        val n = cols.size
        val wx = DoubleArray(n) { cx(cols[it]) + gauss() * landingSd * kw }
        val wy = DoubleArray(n) { cy(cols[it]) + gauss() * landingSd * kw }
        // corner cutting
        val cut = rnd.nextDouble(0.0, 0.25).let { if (overshoot > 0.0) it - overshoot * rnd.nextDouble() else it }
        val px = wx.copyOf()
        val py = wy.copyOf()
        for (i in 1 until n - 1) {
            px[i] = wx[i] + cut * ((wx[i - 1] + wx[i + 1]) / 2 - wx[i])
            py[i] = wy[i] + cut * ((wy[i - 1] + wy[i + 1]) / 2 - wy[i])
        }
        // segment durations (ms): per-swipe speed in key widths per second
        val speed = rnd.nextDouble(6.0, 14.0) * kw / 1000.0 // px per ms
        val segDur = DoubleArray(n - 1) { i ->
            val d = hypot(px[i + 1] - px[i], py[i + 1] - py[i])
            40.0 + d / speed * rnd.nextDouble(0.8, 1.25)
        }
        val jerkBlend = rnd.nextDouble(0.2, 0.9)
        val dwellStart = rnd.nextDouble(0.0, 60.0)
        val dwellEnd = rnd.nextDouble(0.0, 60.0)
        val total = dwellStart + segDur.sum() + dwellEnd
        val hz = rnd.nextDouble(60.0, 120.0)
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        val ts = ArrayList<Long>()
        var t = 0.0
        while (true) {
            val tt = minOf(t, total)
            val (x, y) = positionAt(tt, dwellStart, segDur, px, py, jerkBlend)
            xs.add((x + gauss()).toFloat())
            ys.add((y + gauss()).toFloat())
            ts.add(Math.round(tt))
            if (tt >= total) break
            t += 1000.0 / hz * rnd.nextDouble(0.85, 1.15)
        }
        return Trace(xs.toFloatArray(), ys.toFloatArray(), ts.toLongArray())
    }

    private fun positionAt(
        t: Double, dwellStart: Double, segDur: DoubleArray,
        px: DoubleArray, py: DoubleArray, jerkBlend: Double,
    ): Pair<Double, Double> {
        var rest = t - dwellStart
        if (rest <= 0) return px[0] to py[0]
        for (i in segDur.indices) {
            if (rest <= segDur[i]) {
                val tau = rest / segDur[i]
                val mj = tau * tau * tau * (10 - 15 * tau + 6 * tau * tau)
                val s = (1 - jerkBlend) * tau + jerkBlend * mj
                return catmullRom(px, py, i, s)
            }
            rest -= segDur[i]
        }
        return px.last() to py.last()
    }

    /** Uniform Catmull-Rom between waypoints i and i+1, ends padded by repetition. */
    private fun catmullRom(px: DoubleArray, py: DoubleArray, i: Int, s: Double): Pair<Double, Double> {
        val n = px.size
        val i0 = maxOf(i - 1, 0)
        val i3 = minOf(i + 2, n - 1)
        fun cr(p0: Double, p1: Double, p2: Double, p3: Double): Double {
            val s2 = s * s
            val s3 = s2 * s
            return 0.5 * (2 * p1 + (-p0 + p2) * s + (2 * p0 - 5 * p1 + 4 * p2 - p3) * s2 + (-p0 + 3 * p1 - 3 * p2 + p3) * s3)
        }
        return cr(px[i0], px[i], px[i + 1], px[i3]) to cr(py[i0], py[i], py[i + 1], py[i3])
    }
}
