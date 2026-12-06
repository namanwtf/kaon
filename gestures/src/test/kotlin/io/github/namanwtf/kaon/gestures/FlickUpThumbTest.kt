package io.github.namanwtf.kaon.gestures

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Table of synthetic thumb traces on the key sizes of the foldable (dp, see BigScreen): the outer screen (key 35.6 x 47),
 * the unfolded screen in the default Comfortable width (54.5 x 54.4) and in Full width (78.5 x 60). Each row says what the
 * stroke is and whether it must insert the word of the key the touch started on. The strokes are in key heights so that the
 * same table speaks for every size; positions are in dp and converted with a real density (2.625).
 */
class FlickUpThumbTest {
    private class Screen(val name: String, val w: Float, val h: Float)

    private val screens = listOf(
        Screen("outer", 35.6f, 47f), Screen("inner-comfortable", 54.5f, 54.4f), Screen("inner-full", 78.5f, 60f),
        Screen("small-28dp", 28f, 28f), // a keyboard shrunk to 60 %: the 24 dp floor decides
    )
    private val density = 2.625f

    /** A stroke: up travel and sideways drift in key heights, duration, wobble in dp, and an optional hold or return. */
    private class Trace(
        val name: String,
        val upH: Float,
        val driftH: Float,
        val ms: Long,
        val expectFlick: Boolean,
        val wobbleDp: Float = 0f,
        val holdMs: Long = 0,
        val returnTo: Float = -1f,
        /** The finger gives back this fraction of its travel in the last 60 ms before the lift (a thumb rolling off). */
        val recoil: Float = 0f,
        /** False for rows that are only meaningful on keys tall enough (the dp floor makes a "short" flick longer on small keys). */
        val onSmallKeys: Boolean = true,
        /** Rows the earlier rule accepted that are refused on purpose: the finger slid back, or rested far too long. */
        val cancelledOnPurpose: Boolean = false,
        /** After the first movement the finger carries on: this much more sideways and upward (key heights) over [thenMs]. */
        val thenSideH: Float = 0f,
        val thenUpH: Float = 0f,
        val thenMs: Long = 0,
    )

    private val table = listOf(
        Trace("fast short flick", 1.0f, 0f, 90, true),
        Trace("0.9 key heights in 90 ms", 0.9f, 0f, 90, true),
        Trace("0.8 key heights in 100 ms", 0.8f, 0f, 100, true, onSmallKeys = false),
        Trace("0.7 key heights in 120 ms", 0.7f, 0f, 120, true, onSmallKeys = false),
        Trace("0.65 key heights in 110 ms", 0.65f, 0f, 110, true, onSmallKeys = false),
        Trace("0.6 key heights in 100 ms, 3% recoil", 0.62f, 0f, 100, true, recoil = 0.03f, onSmallKeys = false),
        Trace("1.0 key heights, 3% recoil at the lift", 1.0f, 0f, 90, true, recoil = 0.03f),
        Trace("1.0 key heights, 6% recoil at the lift", 1.0f, 0f, 90, true, recoil = 0.06f),
        Trace("1.0 key heights, 10% recoil at the lift", 1.0f, 0f, 90, true, recoil = 0.10f),
        Trace("0.8 key heights, 10% recoil at the lift", 0.8f, 0f, 100, true, recoil = 0.10f, onSmallKeys = false),
        Trace("fast flick, comfortable length", 1.2f, 0f, 110, true),
        Trace("slow long flick", 1.45f, 0f, 430, true),
        Trace("flick with sideways drift of 25 degrees", 1.1f, 0.51f, 100, true),
        Trace("flick with sideways drift of 33 degrees", 1.1f, 0.71f, 100, true),
        Trace("flick, rests 450 ms on the word, then lifts", 1.1f, 0f, 100, true, holdMs = 450),
        Trace("flick with a little wobble", 1.1f, 0.05f, 100, true, wobbleDp = 1.5f),
        Trace("tap with wobble", 0.2f, 0f, 80, false, wobbleDp = 2f),
        Trace("tap with a little slide up", 0.45f, 0f, 70, false),
        Trace("slow short drag", 0.9f, 0f, 600, false),
        Trace("slow drag through the strip row", 3.2f, 0f, 1800, false),
        Trace("slow long drag, 800 ms", 1.45f, 0f, 800, false),
        Trace("diagonal, 45 degrees", 1.2f, 1.2f, 100, false),
        Trace("diagonal, 40 degrees", 1.2f, 1.0f, 100, false),
        // a quick up stroke that qualifies and then goes on as a long drag is not a flick (the lift looks at where it went)
        Trace("quick up, then 1.5 key heights sideways over 300 ms", 1.2f, 0f, 100, false, cancelledOnPurpose = true, thenSideH = 1.5f, thenMs = 300),
        Trace("quick up, then 0.9 key heights sideways over 200 ms", 1.2f, 0f, 100, false, cancelledOnPurpose = true, thenSideH = 0.9f, thenMs = 200),
        // since 0.1.7 a long straight flick toward the suggestion bar is a flick up (the long flick up); it used to be refused for its length
        Trace("quick up, then on up to 3.6 key heights over 550 ms", 1.2f, 0f, 100, true, thenUpH = 2.4f, thenMs = 550),
        Trace("quick up, then diagonal drag over 400 ms", 1.0f, 0f, 90, false, cancelledOnPurpose = true, thenSideH = 1.8f, thenUpH = 1.0f, thenMs = 400),
        Trace("flick then slide back", 1.1f, 0f, 100, false, returnTo = 0.1f, cancelledOnPurpose = true),
        Trace("flick, rests 900 ms on the word", 1.1f, 0f, 100, false, holdMs = 900, cancelledOnPurpose = true),
    )

    private fun events(t: Trace, sc: Screen, rnd: java.util.Random): Pair<KeyTouch, List<PointerEvent>> {
        val wPx = sc.w * density
        val hPx = sc.h * density
        val key = KeyTouch(5, KeyRect(300f, 1200f, 300f + wPx, 1200f + hPx), KeyType.LETTER)
        val sx = 300f + wPx / 2
        val sy = 1200f + hPx * 0.55f // the thumb lands a little below the middle
        val steps = (t.ms / 10).toInt().coerceAtLeast(3)
        val list = ArrayList<PointerEvent>()
        for (i in 0..steps) {
            val u = i.toFloat() / steps
            val m = u * u * (3 - 2 * u)
            val wobble = if (t.wobbleDp > 0f && i != 0) (rnd.nextFloat() - 0.5f) * 2f * t.wobbleDp * density else 0f
            list += PointerEvent(
                if (i == 0) PointerAction.DOWN else PointerAction.MOVE,
                sx + t.driftH * hPx * m + wobble, sy - t.upH * hPx * m + wobble, (i * t.ms / steps),
            )
        }
        var last = t.ms
        if (t.thenMs > 0) {
            val from = list.last()
            val n = (t.thenMs / 20).toInt().coerceAtLeast(2)
            for (k in 1..n) {
                last = t.ms + k * t.thenMs / n
                list += PointerEvent(PointerAction.MOVE, from.x + t.thenSideH * hPx * k / n, from.y - t.thenUpH * hPx * k / n, last)
            }
        }
        if (t.recoil > 0f) {
            val from = list.last()
            for (k in 1..4) {
                last += 15
                list += PointerEvent(PointerAction.MOVE, from.x, from.y + t.upH * hPx * t.recoil * k / 4f, last)
            }
        }
        if (t.holdMs > 0) {
            for (k in 1..t.holdMs / 20) list += PointerEvent(PointerAction.MOVE, list.last().x, list.last().y, t.ms + k * 20).also { last = it.timeMs }
        }
        if (t.returnTo >= 0f) {
            val from = list.last()
            for (k in 1..8) {
                val u = k / 8f
                last += 15
                list += PointerEvent(PointerAction.MOVE, from.x + (sx - from.x) * u, from.y + (sy - t.returnTo * hPx - from.y) * u, last)
            }
        }
        val f = list.last()
        list += PointerEvent(PointerAction.UP, f.x, f.y, f.timeMs + 8)
        return key to list
    }

    private fun settings(swipeTyping: Boolean) = GestureSettings(
        flickUpEnabled = true, flickDownEnabled = true, flickLeftEnabled = false, spaceTrackpadEnabled = true,
        longPressTrackpadEnabled = false, swipeTypingEnabled = swipeTyping, density = density,
        touchSlopPx = 8f * density, minFlickVerticalDp = 24f, minFlickHorizontalDp = 36f,
    )

    /**
     * The rule that was in force before (decided as soon as the stroke qualified, nothing at the lift): at some sample the
     * upward travel is at least max(0.6 H, 1.5 slop, 24 dp) within 250 ms, within 33 degrees, straightness 0.75, path at most
     * max(2 H, 1.2 minimum). Written out here so that Normal can be held to "accepts at least what the rule accepted".
     */
    private fun earlierRuleAccepts(key: KeyTouch, ev: List<PointerEvent>): Boolean {
        val h = key.bounds.height
        val slop = maxOf(0.3f * h, 3f * density, 8f * density)
        val minV = maxOf(0.6f * h, slop * 1.5f, 24f * density)
        val maxPath = maxOf(2f * h, minV * 1.2f)
        val x0 = ev[0].x; val y0 = ev[0].y; val t0 = ev[0].timeMs
        var path = 0f; var ax = x0; var ay = y0; var cross = -1L
        for (e in ev.drop(1)) {
            val step = kotlin.math.hypot(e.x - ax, e.y - ay)
            if (step >= maxOf(0.05f * h, 1f)) { path += step; ax = e.x; ay = e.y }
            val dx = e.x - x0; val dy = e.y - y0
            if (cross < 0 && kotlin.math.abs(dy) >= minV) cross = e.timeMs
            if (-dy >= minV && kotlin.math.abs(dx) <= 0.65f * -dy && cross >= 0 && cross - t0 <= 250 && path <= maxPath &&
                path > 0f && kotlin.math.hypot(dx, dy) / path >= 0.75f
            ) return true
        }
        return false
    }

    @Test fun everyTraceOnEveryScreenDoesWhatTheTableSays() {
        val failures = ArrayList<String>()
        val rows = ArrayList<String>()
        rows += "screen | swipe typing | trace | expected | earlier rule | Normal | Light | Firm"
        for (sc in screens) for (swipe in listOf(false, true)) for (t in table) {
            if (!t.onSmallKeys && sc.h < 40f) continue
            // wobble is random: take the worst of several seeds
            val runs = if (t.wobbleDp > 0f) 40 else 1
            fun flicks(sens: GestureSensitivity): Int {
                var n = 0
                repeat(runs) { r ->
                    val (key, ev) = events(t, sc, java.util.Random(r.toLong()))
                    if (GestureClassifier(sens.applyTo(settings(swipe))).replay(key, ev).any { it is GestureEvent.FlickUp }) n++
                }
                return n
            }
            val normal = flicks(GestureSensitivity.NORMAL)
            val light = flicks(GestureSensitivity.LIGHT)
            val firm = flicks(GestureSensitivity.FIRM)
            val earlier = (0 until runs).count { r -> events(t, sc, java.util.Random(r.toLong())).let { (k, e) -> earlierRuleAccepts(k, e) } }
            val ok = if (t.expectFlick) normal == runs else normal == 0
            rows += "${sc.name} | swipeTyping=$swipe | ${t.name} | ${if (t.expectFlick) "FLICK" else "none"} | $earlier/$runs | $normal/$runs ${if (ok) "ok" else "FAIL"} | $light/$runs | $firm/$runs"
            if (!ok) failures += rows.last()
            if (earlier > normal && !t.cancelledOnPurpose) failures += "Normal refuses what the earlier rule accepted: ${rows.last()}"
            if (light < normal) failures += "Light is stricter than Normal: ${rows.last()}"
            if (firm > normal) failures += "Firm is looser than Normal: ${rows.last()}"
        }
        java.io.File("build/reports").apply { mkdirs() }.resolve("flick-up-thumb-table.txt").writeText(rows.joinToString("\n"))
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    @Test fun theWordOfTheKeyTheTouchStartedOnIsTheOneInserted() {
        // a flick with drift that ends over the neighbouring key reports the key it started on
        val sc = screens[0]
        val (key, ev) = events(table.first { it.name.startsWith("flick with sideways drift of 33") }, sc, java.util.Random(1))
        val end = ev.last()
        assertTrue(end.x > key.bounds.right, "the stroke ends over the next key")
        val out = GestureClassifier(settings(false)).replay(key, ev)
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp(5)), out)
    }
}
