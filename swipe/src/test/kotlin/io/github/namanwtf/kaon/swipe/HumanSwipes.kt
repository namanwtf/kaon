/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Seeded generator of synthetic swipes that behave more like people's than [SyntheticSwipes] (which stays as it is, so the
 * numbers measured on it stay comparable). Calibrated on the FUTO swipe-1 validation split (people's strokes, never on its
 * test split; `SwipeFailureLab` mode `calib` prints the same measurements for people and for this model):
 *
 *  - **A hand offset**: each stroke is shifted as a whole, a little down on average (thumbs touch below the key's centre),
 *    the same for all its keys ([Style.handSd], [Style.handDown]).
 *  - **Sloppy ends**: the start lands about a third of a key off the first key, the lift spreads more (half a key) and
 *    usually goes on past the last key in the direction of travel ([Style.startSd], [Style.endSd], [Style.overshoot]).
 *  - **Corners cut by speed**: the path is the polyline through the keys smoothed along its length, more for a fast stroke,
 *    so a fast finger passes beside a key in the middle of a word rather than over it ([Style.smooth]).
 *  - **Speed**: per stroke, log-normal around [Style.speed] key widths per second; [Style.fastShare] of the strokes are
 *    about twice as fast. The finger slows near each key (a blend of constant speed and minimum jerk per segment).
 *  - **Doubled letters**: sometimes a small loop or a pause on the key ([Style.loopDoubled]).
 *  - **The sensor**: 60 to 120 Hz with jitter, a lost sample now and then ([Style.dropout]), 1 px of tremor.
 *
 * Still a model, not people: it knows nothing of how one person's habits carry from word to word, of a word started on the
 * wrong key, or of strokes broken off. [Trace.kind] says which of its behaviours a stroke got, for the per-category tables.
 */
class HumanSwipes(private val layout: SwipeLayout, seed: Long, private val style: Style = Style()) {

    data class Style(
        val handSd: Double = 0.12,
        val handDown: Double = 0.08,
        val startSd: Double = 0.27,
        val endSd: Double = 0.28,
        val overshoot: Double = 0.18,
        val overshootSd: Double = 0.12,
        val viaSd: Double = 0.20,
        val smooth: Double = 0.25,
        val speed: Double = 15.0,
        val fastShare: Double = 0.25,
        val loopDoubled: Double = 0.25,
        val dropout: Double = 0.02,
    )

    /** One stroke; [fast] and [loop] say whether it was drawn fast and with a loop on a doubled letter. */
    class Trace(val xs: FloatArray, val ys: FloatArray, val ts: LongArray, val fast: Boolean, val loop: Boolean) {
        val size: Int get() = xs.size
    }

    private val rnd = Random(seed)

    private fun gauss(): Double {
        var u = 0.0
        while (u <= 1e-12) u = rnd.nextDouble()
        return sqrt(-2.0 * ln(u)) * cos(2 * PI * rnd.nextDouble())
    }

    private fun cx(c: Int) = layout.originX + layout.centersX[c] * layout.width.toDouble()
    private fun cy(c: Int) = layout.originY + layout.centersY[c] * layout.height.toDouble()

    /** A stroke for a key path of layout letters, or null if it touches fewer than two keys. */
    fun generate(keyPath: String): Trace? {
        val cols = ArrayList<Int>()
        val doubled = ArrayList<Boolean>()
        for (ch in keyPath) {
            val c = layout.indexOf(ch)
            require(c >= 0) { "letter $ch not on the layout" }
            if (cols.isNotEmpty() && cols.last() == c) {
                doubled[doubled.size - 1] = true
            } else {
                cols.add(c)
                doubled.add(false)
            }
        }
        if (cols.size < 2) return null
        val kw = layout.keyWidth.toDouble()
        val rowH = rowPitch()
        val n = cols.size
        val handX = gauss() * style.handSd * kw
        val handY = style.handDown * rowH + gauss() * style.handSd * kw
        val wx = DoubleArray(n)
        val wy = DoubleArray(n)
        for (i in 0 until n) {
            val sd = when (i) { 0 -> style.startSd; n - 1 -> style.endSd; else -> style.viaSd }
            wx[i] = cx(cols[i]) + handX + gauss() * sd * kw
            wy[i] = cy(cols[i]) + handY + gauss() * sd * kw
        }
        // the lift goes on past the last key, in the direction of the last segment
        val dx = wx[n - 1] - wx[n - 2]
        val dy = wy[n - 1] - wy[n - 2]
        val d = hypot(dx, dy).coerceAtLeast(1e-6)
        val over = max(0.0, style.overshoot + gauss() * style.overshootSd) * kw
        val ex = wx[n - 1] + dx / d * over
        val ey = wy[n - 1] + dy / d * over

        val fast = rnd.nextDouble() < style.fastShare
        val speedKeys = style.speed * exp(gauss() * 0.3) * (if (fast) 1.8 else 1.0)
        val loop = doubled.any { it } && rnd.nextDouble() < style.loopDoubled

        // the dense polyline through the waypoints (and the overshoot), a loop on a doubled letter
        val step = 0.05 * kw
        val px = ArrayList<Double>()
        val py = ArrayList<Double>()
        val anchor = IntArray(n) // index of each key's waypoint in the dense line
        fun addLine(x0: Double, y0: Double, x1: Double, y1: Double) {
            val len = hypot(x1 - x0, y1 - y0)
            val k = max(1, (len / step).toInt())
            for (j in 1..k) {
                val f = j.toDouble() / k
                px += x0 + f * (x1 - x0)
                py += y0 + f * (y1 - y0)
            }
        }
        px += wx[0]; py += wy[0]
        anchor[0] = 0
        for (i in 1 until n) {
            addLine(wx[i - 1], wy[i - 1], wx[i], wy[i])
            anchor[i] = px.size - 1
            if (loop && doubled[i]) {
                val r = 0.18 * kw
                val a0 = rnd.nextDouble() * 2 * PI
                for (j in 1..12) {
                    val a = a0 + 2 * PI * j / 12
                    px += wx[i] + r * (cos(a) - cos(a0))
                    py += wy[i] + r * (sin(a) - sin(a0))
                }
            }
        }
        if (loop && doubled[0]) {
            // a doubled first letter: a little circle before leaving the key
            val r = 0.18 * kw
            val head = ArrayList<Pair<Double, Double>>()
            for (j in 0..12) head += (wx[0] + r * (cos(2 * PI * j / 12) - 1)) to (wy[0] + r * sin(2 * PI * j / 12))
            px.addAll(0, head.map { it.first }); py.addAll(0, head.map { it.second })
            for (i in anchor.indices) anchor[i] += head.size
        }
        if (over > 1e-6) addLine(wx[n - 1], wy[n - 1], ex, ey)

        // corners cut by speed: Gaussian smoothing along the line (in samples of [step]), the ends held
        val sigma = style.smooth * (if (fast) 1.7 else 1.0) * kw / step
        val sx = smooth(px, sigma)
        val sy = smooth(py, sigma)

        // timing: per segment between key anchors, 30 ms plus its length at the stroke's speed, minimum jerk blended in
        val pxPerMs = speedKeys * kw / 1000.0
        val cum = DoubleArray(sx.size)
        for (i in 1 until sx.size) cum[i] = cum[i - 1] + hypot(sx[i] - sx[i - 1], sy[i] - sy[i - 1])
        val bounds = ArrayList<Int>()
        bounds += 0
        for (i in 1 until n) bounds += anchor[i]
        if (bounds.last() != sx.size - 1) bounds += sx.size - 1
        val segDur = DoubleArray(bounds.size - 1) { s ->
            val len = cum[bounds[s + 1]] - cum[bounds[s]]
            (if (fast) 8.0 else 15.0) + len / pxPerMs * rnd.nextDouble(0.8, 1.25)
        }
        val jerk = rnd.nextDouble(0.2, 0.9)
        val dwellStart = rnd.nextDouble(0.0, if (fast) 15.0 else 35.0)
        val dwellEnd = rnd.nextDouble(0.0, if (fast) 10.0 else 25.0)
        val total = dwellStart + segDur.sum() + dwellEnd
        val hz = rnd.nextDouble(60.0, 120.0)
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        val ts = ArrayList<Long>()
        var t = 0.0
        while (true) {
            val tt = minOf(t, total)
            val last = tt >= total
            if (xs.isEmpty() || last || rnd.nextDouble() >= style.dropout) {
                val (x, y) = at(tt, dwellStart, segDur, bounds, cum, sx, sy, jerk)
                xs += (x + gauss()).toFloat()
                ys += (y + gauss()).toFloat()
                ts += Math.round(tt)
            }
            if (last) break
            t += 1000.0 / hz * rnd.nextDouble(0.85, 1.15)
        }
        return Trace(xs.toFloatArray(), ys.toFloatArray(), ts.toLongArray(), fast, loop)
    }

    private fun rowPitch(): Double {
        val ys = layout.centersY.map { it.toDouble() }.distinct().sorted()
        val gaps = ys.zipWithNext { a, b -> b - a }.filter { it > 0.05 }
        return (gaps.minOrNull() ?: (1.0 / 3)) * layout.height
    }

    private fun smooth(v: List<Double>, sigma: Double): DoubleArray {
        val n = v.size
        if (sigma < 0.5 || n < 3) return v.toDoubleArray()
        val r = (3 * sigma).toInt().coerceAtLeast(1)
        val w = DoubleArray(r + 1) { exp(-0.5 * (it / sigma) * (it / sigma)) }
        val out = DoubleArray(n)
        for (i in 0 until n) {
            // the window shrinks near the ends so that the first and last points stay where the finger was
            val rr = minOf(r, i, n - 1 - i)
            var s = 0.0
            var ws = 0.0
            for (k in -rr..rr) {
                val wk = w[kotlin.math.abs(k)]
                s += wk * v[i + k]
                ws += wk
            }
            out[i] = s / ws
        }
        return out
    }

    private fun at(
        t: Double, dwellStart: Double, segDur: DoubleArray, bounds: List<Int>, cum: DoubleArray,
        sx: DoubleArray, sy: DoubleArray, jerk: Double,
    ): Pair<Double, Double> {
        var rest = t - dwellStart
        if (rest <= 0) return sx[0] to sy[0]
        for (s in segDur.indices) {
            if (rest <= segDur[s]) {
                val tau = rest / segDur[s]
                val mj = tau * tau * tau * (10 - 15 * tau + 6 * tau * tau)
                val f = (1 - jerk) * tau + jerk * mj
                val target = cum[bounds[s]] + f * (cum[bounds[s + 1]] - cum[bounds[s]])
                // the dense point at that arc length
                var i = bounds[s]
                while (i < bounds[s + 1] && cum[i + 1] < target) i++
                if (i >= sx.size - 1) return sx.last() to sy.last()
                val segLen = cum[i + 1] - cum[i]
                val g = if (segLen > 1e-9) ((target - cum[i]) / segLen).coerceIn(0.0, 1.0) else 0.0
                return (sx[i] + g * (sx[i + 1] - sx[i])) to (sy[i] + g * (sy[i + 1] - sy[i]))
            }
            rest -= segDur[s]
        }
        return sx.last() to sy.last()
    }
}
