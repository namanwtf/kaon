package io.github.namanwtf.kaon.gestures

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** One synthetic recorded stroke with its ground-truth label. */
class Stroke(val label: GestureKind, val key: KeyTouch, val events: List<PointerEvent>, val note: String = "")

/**
 * Seeded generator of SYNTHETIC touch strokes (pixels, ms) from hand-tuned noise models; used for regression guards
 * only, it is not a model of real users. Noise model, all per stroke:
 *  - sensor jitter: Gaussian, sigma 0.4-1.1 px on every sample after touch-down
 *  - touch-down lands anywhere in the central 76 % of the key (uniform), not at its centre
 *  - sample interval 8 ms or 16 ms (+-1 ms timing jitter)
 *  - speed profile: smooth-step / minimum-jerk (slow start, slow end), not constant speed
 *  - `hard = true` widens every range: sensor sigma 0.8-2.5 px, 25 % sloppy taps drifting up to 0.55 H, flick angle
 *    error N(0, 14 deg) clipped +-40 deg, flick length 0.65-1.5 H / 1.05-1.8 H, movement time up to 260 ms, bow 10 %,
 *    swipe speed 5-25 key widths per second.
 *  - taps: log-normal duration (median 95 ms, 35-260 ms); drift |N(0, 0.07 H)|, and 8 % "sloppy" taps drifting up
 *    to 0.45 H (the finger rolls or slides during the press)
 *  - flicks: axis angle error N(0, 9 deg) clipped to +-30 deg, bow (lateral curvature) up to 6 % of the length,
 *    length 0.75-1.3 H (vertical) / 1.1-1.45 H (horizontal), movement time 70-200 ms
 *  - swipe typing: 3-6 waypoints, smooth Catmull-Rom curve, 3-9 key widths long, 8-18 key widths per second
 *  - trackpad: drag on space bar (0.8-8 H, 300-1500 ms) or hold 330-700 ms (half of them with no samples while
 *    still, like Android) then drag 0.8-4 H.
 */
class StrokeGenerator(seed: Long, private val hard: Boolean = false) {
    private val rnd = Random(seed)
    private var nextId = 1

    private fun gauss(): Float {
        // Box-Muller
        val u1 = max(1e-9, rnd.nextDouble())
        val u2 = rnd.nextDouble()
        return (kotlin.math.sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)).toFloat()
    }

    private fun uni(a: Float, b: Float) = a + (b - a) * rnd.nextFloat()

    private fun smooth(u: Float) = u * u * (3 - 2 * u)

    private fun minJerk(u: Float) = u * u * u * (10 - 15 * u + 6 * u * u)

    fun letterKey(popup: Boolean = false, type: KeyType = KeyType.LETTER): KeyTouch {
        val w = uni(75f, 115f)
        val h = uni(110f, 165f)
        val l = uni(0f, 900f)
        val t = uni(1400f, 2200f)
        return KeyTouch(nextId++, KeyRect(l, t, l + w, t + h), type, hasLongPressPopup = popup)
    }

    fun spaceKey(): KeyTouch {
        val w = uni(380f, 620f)
        val h = uni(110f, 165f)
        val l = uni(0f, 400f)
        val t = uni(1400f, 2200f)
        return KeyTouch(nextId++, KeyRect(l, t, l + w, t + h), KeyType.SPACE)
    }

    private fun startPoint(k: KeyTouch): Pair<Float, Float> {
        val cx = (k.bounds.left + k.bounds.right) / 2
        val cy = (k.bounds.top + k.bounds.bottom) / 2
        return Pair(cx + uni(-0.38f, 0.38f) * k.bounds.width, cy + uni(-0.38f, 0.38f) * k.bounds.height)
    }

    /** Samples fn(u), u in 0..1, over [durationMs], with sensor noise; returns the DOWN/MOVE.../UP list. */
    private fun render(
        t0: Long, durationMs: Float, sigma: Float, fn: (Float) -> Pair<Float, Float>,
    ): List<PointerEvent> {
        val dt = if (rnd.nextBoolean()) 8f else 16f
        val n = max(2, (durationMs / dt).toInt())
        val out = ArrayList<PointerEvent>(n + 1)
        for (i in 0..n) {
            val u = i.toFloat() / n
            val (px, py) = fn(u)
            val nx = if (i == 0) 0f else gauss() * sigma
            val ny = if (i == 0) 0f else gauss() * sigma
            val jitter = if (i == 0 || i == n) 0 else rnd.nextInt(-1, 2)
            val action = when (i) { 0 -> PointerAction.DOWN; n -> PointerAction.UP; else -> PointerAction.MOVE }
            out += PointerEvent(action, px + nx, py + ny, t0 + (durationMs * u).toLong() + jitter)
        }
        return out
    }

    private fun sigma() = if (hard) uni(0.8f, 2.5f) else uni(0.4f, 1.1f)
    private fun t0() = 1000L + rnd.nextInt(0, 100000)

    // ---------------------------------------------------------------------------------------------------------------

    fun tap(key: KeyTouch = letterKey()): Stroke {
        val (sx, sy) = startPoint(key)
        val h = key.bounds.height
        val dur = exp(ln(95.0) + 0.35 * gauss()).toFloat().coerceIn(35f, 260f)
        val sloppy = rnd.nextFloat() < (if (hard) 0.25f else 0.08f)
        val mag = if (sloppy) uni(0.1f, if (hard) 0.55f else 0.45f) * h else abs(gauss()) * (if (hard) 0.11f else 0.07f) * h
        val ang = uni(0f, (2 * PI).toFloat())
        val ex = cos(ang) * mag
        val ey = sin(ang) * mag
        val ev = render(t0(), dur, sigma()) { u -> Pair(sx + ex * smooth(u), sy + ey * smooth(u)) }
        return Stroke(GestureKind.TAP, key, ev, if (sloppy) "sloppy" else "")
    }

    fun flick(dir: GestureKind, key: KeyTouch = letterKey()): Stroke {
        val (sx, sy) = startPoint(key)
        val h = key.bounds.height
        val vertical = dir == GestureKind.FLICK_UP || dir == GestureKind.FLICK_DOWN
        val up = dir == GestureKind.FLICK_UP
        // flick up is the deliberate one (it inserts a word): 0.95..1.4 H, the others as before
        val length = if (hard) { if (up) uni(0.9f, 1.6f) * h else if (vertical) uni(0.65f, 1.5f) * h else uni(1.05f, 1.8f) * h }
        else if (up) uni(0.95f, 1.4f) * h else if (vertical) uni(0.75f, 1.3f) * h else uni(1.1f, 1.45f) * h
        val err = (gauss() * (if (hard) 14f else 9f)).coerceIn(if (hard) -40f else -30f, if (hard) 40f else 30f) * (PI / 180.0).toFloat()
        val base = when (dir) {
            GestureKind.FLICK_UP -> -PI / 2
            GestureKind.FLICK_DOWN -> PI / 2
            GestureKind.FLICK_LEFT -> PI
            else -> 0.0
        }
        val a = (base + err).toFloat()
        val ux = cos(a)
        val uy = sin(a)
        val bowMax = if (hard) 0.10f else 0.06f
        val bow = uni(-bowMax, bowMax) * length
        val moveMs = if (hard) uni(70f, 260f) else uni(70f, 200f)
        val linger = uni(0f, 60f)
        val total = moveMs + linger
        val ev = render(t0(), total, sigma()) { u ->
            val m = minJerk((u * total / moveMs).coerceIn(0f, 1f))
            val lateral = bow * sin(PI.toFloat() * m)
            Pair(sx + ux * length * m - uy * lateral, sy + uy * length * m + ux * lateral)
        }
        return Stroke(dir, key, ev)
    }

    /**
     * A finger that drifts upward without flicking: a slight slide while typing (0.1..0.6 H in 40..160 ms), a gentle
     * drag up (0.4..1.6 H over 450..1500 ms) or a slow drag out through the strip (up to 3 H over 0.6..2 s). None may insert a word.
     */
    fun upwardDrift(key: KeyTouch = letterKey()): Stroke {
        val (sx, sy) = startPoint(key)
        val h = key.bounds.height
        val kind = rnd.nextInt(3)
        val (length, dur) = when (kind) {
            0 -> uni(0.1f, 0.6f) * h to uni(40f, 160f)
            1 -> uni(0.4f, 1.6f) * h to uni(800f, 1500f) // slower than the 480 ms a clearly large flick may take
            else -> uni(1.0f, 3.0f) * h to uni(900f, 2000f)
        }
        val ang = (-PI / 2 + gauss() * 8 * PI / 180).toFloat()
        val ev = render(t0(), dur, sigma()) { u ->
            val m = smooth(u)
            Pair(sx + cos(ang) * length * m, sy + sin(ang) * length * m)
        }
        return Stroke(GestureKind.TAP, key, ev, "drift$kind")
    }

    fun swipeTyping(key: KeyTouch = letterKey()): Stroke {
        val (sx, sy) = startPoint(key)
        val w = key.bounds.width
        val pts = ArrayList<Pair<Float, Float>>()
        pts += Pair(sx, sy)
        val nWay = rnd.nextInt(3, 7)
        var ang = uni(0f, (2 * PI).toFloat())
        // mostly horizontal travel like real words
        if (rnd.nextFloat() < 0.7f) ang = if (rnd.nextBoolean()) 0f else PI.toFloat()
        var cx = sx
        var cy = sy
        repeat(nWay) {
            ang += uni(-1.2f, 1.2f)
            val seg = uni(0.9f, 2.4f) * w
            cx += cos(ang) * seg
            cy += sin(ang) * seg * 0.8f
            pts += Pair(cx, cy)
        }
        val poly = catmull(pts)
        val len = polyLen(poly)
        // enforce 3-9 key widths of path (regenerate scale if short)
        val scale = if (len < 3 * w) 3.1f * w / len else 1f
        val scaled = poly.map { Pair(sx + (it.first - sx) * scale, sy + (it.second - sy) * scale) }
        val total = polyLen(scaled)
        val speed = (if (hard) uni(5f, 25f) else uni(8f, 18f)) * w / 1000f // px per ms
        val dur = max(280f, total / speed)
        val ev = render(t0(), dur, sigma()) { u -> pointAt(scaled, smoothMid(u)) }
        return Stroke(GestureKind.SWIPE_TYPING, key, ev)
    }

    /** Easing that keeps mid-stroke speed roughly constant, slow only at the ends. */
    private fun smoothMid(u: Float) = 0.5f * u + 0.5f * smooth(u)

    fun spaceTrackpad(): Stroke {
        val key = spaceKey()
        val (sx, sy) = startPoint(key)
        val h = key.bounds.height
        val vertical = rnd.nextFloat() < 0.2f
        val len = uni(0.8f, if (vertical) 3f else 8f) * h
        val sign = if (rnd.nextBoolean()) 1f else -1f
        val wobble = uni(0f, 0.12f) * h
        val dur = uni(300f, 1500f)
        val ev = render(t0(), dur, sigma()) { u ->
            val m = smooth(u)
            if (vertical) Pair(sx + wobble * sin(3f * u), sy + sign * len * m)
            else Pair(sx + sign * len * m, sy + wobble * sin(4f * u))
        }
        return Stroke(GestureKind.TRACKPAD, key, ev, "space")
    }

    fun longPressTrackpad(): Stroke {
        val key = letterKey(popup = false, type = if (rnd.nextFloat() < 0.8f) KeyType.LETTER else KeyType.OTHER)
        val (sx, sy) = startPoint(key)
        val h = key.bounds.height
        val hold = uni(330f, 700f)
        val dragLen = uni(0.8f, 4f) * h
        val ang = uni(0f, (2 * PI).toFloat())
        val dragMs = uni(300f, 900f)
        val t0 = t0()
        val sparse = rnd.nextBoolean()
        val sig = sigma()
        val ev = ArrayList<PointerEvent>()
        // hold phase: small finger tremor within 0.12 H
        ev += PointerEvent(PointerAction.DOWN, sx, sy, t0)
        if (!sparse) {
            var t = 16L
            while (t < hold) {
                ev += PointerEvent(
                    PointerAction.MOVE,
                    sx + (gauss() * 0.04f * h).coerceIn(-0.12f * h, 0.12f * h),
                    sy + (gauss() * 0.04f * h).coerceIn(-0.12f * h, 0.12f * h),
                    t0 + t,
                )
                t += 16
            }
        }
        val drag = render(t0 + hold.toLong(), dragMs, sig) { u ->
            val m = smooth(u)
            Pair(sx + cos(ang) * dragLen * m, sy + sin(ang) * dragLen * m)
        }
        for ((i, e) in drag.withIndex()) {
            val a = if (i == 0) PointerAction.MOVE else e.action
            ev += PointerEvent(a, e.x, e.y, e.timeMs)
        }
        return Stroke(GestureKind.TRACKPAD, key, ev, if (sparse) "longpress-sparse" else "longpress")
    }

    /** Hold on a popup key, no drag. */
    fun longPress(): Stroke {
        val key = letterKey(popup = true)
        val (sx, sy) = startPoint(key)
        val h = key.bounds.height
        val hold = uni(340f, 900f)
        val t0 = t0()
        val ev = ArrayList<PointerEvent>()
        ev += PointerEvent(PointerAction.DOWN, sx, sy, t0)
        var t = 16L
        while (t < hold) {
            ev += PointerEvent(
                PointerAction.MOVE,
                sx + (gauss() * 0.04f * h).coerceIn(-0.12f * h, 0.12f * h),
                sy + (gauss() * 0.04f * h).coerceIn(-0.12f * h, 0.12f * h),
                t0 + t,
            )
            t += 16
        }
        ev += PointerEvent(PointerAction.UP, sx, sy, t0 + hold.toLong())
        return Stroke(GestureKind.LONG_PRESS, key, ev)
    }

    /** Slow slide inside the key (0.65-0.95 H over 500-1000 ms): must never become a flick. */
    fun slowSlide(): Stroke {
        val key = letterKey()
        val (sx, sy) = startPoint(key)
        val h = key.bounds.height
        val len = uni(0.65f, 0.95f) * h
        val ang = uni(0f, (2 * PI).toFloat())
        val dur = uni(500f, 1000f)
        val ev = render(t0(), dur, sigma()) { u -> Pair(sx + cos(ang) * len * smooth(u), sy + sin(ang) * len * smooth(u)) }
        return Stroke(GestureKind.TAP, key, ev, "slowslide")
    }

    // ---------------------------------------------------------------------------------------------------------------

    private fun catmull(p: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        val pts = listOf(p.first()) + p + listOf(p.last())
        for (i in 1 until pts.size - 2) {
            val p0 = pts[i - 1]; val p1 = pts[i]; val p2 = pts[i + 1]; val p3 = pts[i + 2]
            for (s in 0 until 12) {
                val t = s / 12f
                val t2 = t * t
                val t3 = t2 * t
                fun c(a: Float, b: Float, cc: Float, d: Float) =
                    0.5f * (2 * b + (-a + cc) * t + (2 * a - 5 * b + 4 * cc - d) * t2 + (-a + 3 * b - 3 * cc + d) * t3)
                out += Pair(c(p0.first, p1.first, p2.first, p3.first), c(p0.second, p1.second, p2.second, p3.second))
            }
        }
        out += p.last()
        return out
    }

    private fun polyLen(p: List<Pair<Float, Float>>): Float {
        var l = 0f
        for (i in 1 until p.size) l += hypot(p[i].first - p[i - 1].first, p[i].second - p[i - 1].second)
        return l
    }

    private fun pointAt(p: List<Pair<Float, Float>>, u: Float): Pair<Float, Float> {
        val total = polyLen(p)
        var target = u.coerceIn(0f, 1f) * total
        for (i in 1 until p.size) {
            val seg = hypot(p[i].first - p[i - 1].first, p[i].second - p[i - 1].second)
            if (target <= seg || i == p.size - 1) {
                val f = if (seg == 0f) 0f else min(1f, target / seg)
                return Pair(p[i - 1].first + (p[i].first - p[i - 1].first) * f, p[i - 1].second + (p[i].second - p[i - 1].second) * f)
            }
            target -= seg
        }
        return p.last()
    }
}
