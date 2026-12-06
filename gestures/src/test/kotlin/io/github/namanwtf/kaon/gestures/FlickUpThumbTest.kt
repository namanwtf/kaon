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

    private val screens = listOf(Screen("outer", 35.6f, 47f), Screen("inner-comfortable", 54.5f, 54.4f), Screen("inner-full", 78.5f, 60f))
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
    )

    private val table = listOf(
        Trace("fast short flick", 1.0f, 0f, 90, true),
        Trace("fast flick, comfortable length", 1.2f, 0f, 110, true),
        Trace("slow long flick", 1.45f, 0f, 430, true),
        Trace("flick with sideways drift of 25 degrees", 1.1f, 0.51f, 100, true),
        Trace("flick with sideways drift of 33 degrees", 1.1f, 0.71f, 100, true),
        Trace("flick, rests on the word, then lifts", 1.1f, 0f, 100, true, holdMs = 700),
        Trace("flick with a little wobble", 1.1f, 0.05f, 100, true, wobbleDp = 1.5f),
        Trace("tap with wobble", 0.2f, 0f, 80, false, wobbleDp = 2f),
        Trace("tap with a little slide up", 0.45f, 0f, 70, false),
        Trace("slow short drag", 0.9f, 0f, 400, false),
        Trace("slow drag through the strip row", 3.2f, 0f, 1800, false),
        Trace("slow long drag, 600 ms", 1.45f, 0f, 700, false),
        Trace("diagonal, 45 degrees", 1.2f, 1.2f, 100, false),
        Trace("diagonal, 40 degrees", 1.2f, 1.0f, 100, false),
        Trace("flick then slide back", 1.1f, 0f, 100, false, returnTo = 0.1f),
        Trace("fast flick far out of the keyboard", 2.6f, 0f, 120, false),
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
        list[list.size - 1] = f
        list += PointerEvent(PointerAction.UP, f.x, f.y, f.timeMs + 8)
        return key to list
    }

    private fun settings(swipeTyping: Boolean) = GestureSettings(
        flickUpEnabled = true, flickDownEnabled = true, flickLeftEnabled = false, spaceTrackpadEnabled = true,
        longPressTrackpadEnabled = false, swipeTypingEnabled = swipeTyping, density = density,
        touchSlopPx = 8f * density, minFlickVerticalDp = 24f, minFlickHorizontalDp = 36f,
    )

    @Test fun everyTraceOnEveryScreenDoesWhatTheTableSays() {
        val failures = ArrayList<String>()
        val rows = ArrayList<String>()
        for (sc in screens) for (swipe in listOf(false, true)) for (t in table) {
            // wobble is random: take the worst of several seeds
            var flicks = 0
            val runs = if (t.wobbleDp > 0f) 40 else 1
            repeat(runs) { r ->
                val (key, ev) = events(t, sc, java.util.Random(r.toLong()))
                val out = GestureClassifier(settings(swipe)).replay(key, ev)
                if (out.any { it is GestureEvent.FlickUp }) flicks++
            }
            val ok = if (t.expectFlick) flicks == runs else flicks == 0
            rows += "${sc.name} swipeTyping=$swipe | ${t.name} | expect ${if (t.expectFlick) "FLICK" else "none"} | got $flicks/$runs ${if (ok) "ok" else "FAIL"}"
            if (!ok) failures += rows.last()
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
