package io.github.namanwtf.kaon.gestures

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.tan
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The long flick up (0.1.7): the owner's thumb flick toward the suggestion bar, often from the middle or bottom row, often
 * past the top of the keyboard, sometimes slowing at the end, with a slight thumb arc. Swipe typing used to claim it (rule 3
 * of [GestureClassifier]: a path longer than 2.7 key widths, or a slow slide off the key) and the flick rules refused it for
 * its length (more than two key heights) or its time (more than 700 ms).
 *
 * Synthetic traces on a QWERTY grid with the key sizes of the owner's foldable (outer screen 35.6 x 47 dp, inner screen in
 * the Comfortable 600 dp frame 54.5 x 54.4 dp), density 2.625, the app's floors (24 / 36 dp) and touch slop (8 dp), Normal
 * sensitivity, swipe typing on and off. Above the letter rows sits the suggestion bar (40 dp), and above that the app.
 */
class LongFlickUpTest {
    private val density = 2.625f

    private class Screen(val name: String, val wDp: Float, val hDp: Float)

    private val outer = Screen("outer", 35.6f, 47f)
    private val inner = Screen("inner-comfortable", 54.5f, 54.4f)
    private val screens = listOf(outer, inner)

    private val rows = arrayOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val rowOffset = floatArrayOf(0.5f, 1.0f, 2.0f)

    /** Key grid in px: the suggestion bar from y = 0 to [barH], the letter rows below it (the keyboard window starts at y = 0). */
    private inner class Grid(s: Screen) {
        val w = s.wDp * density
        val h = s.hDp * density
        val barH = 40f * density
        fun cx(ch: Char): Float = rows.withIndex().first { ch in it.value }.let { (r, row) -> (row.indexOf(ch) + rowOffset[r]) * w }
        fun cy(ch: Char): Float = barH + (rows.indexOfFirst { ch in it } + 0.5f) * h
        fun key(ch: Char) = KeyTouch(ch.code, KeyRect(cx(ch) - w / 2, cy(ch) - h / 2, cx(ch) + w / 2, cy(ch) + h / 2), KeyType.LETTER)
        val barY get() = barH / 2
    }

    private fun settings(swipe: Boolean, sens: GestureSensitivity = GestureSensitivity.NORMAL) = sens.applyTo(
        GestureSettings(
            flickUpEnabled = true, flickDownEnabled = true, flickLeftEnabled = false, swipeTypingEnabled = swipe,
            density = density, touchSlopPx = 8f * density, minFlickVerticalDp = 24f / sens.factor, minFlickHorizontalDp = 36f / sens.factor,
        ),
    )

    /**
     * A stroke from ([x0], [y0]) to ([x1], [y1]) over [ms] with a minimum-jerk speed profile (or [easeOut]: fast start, long slow
     * end), a bow of [bow] times its length to the right of the direction of travel (a thumb arc), 1 px of sensor noise,
     * sampled every 8 ms, then [restMs] still at the end before the lift.
     */
    private fun stroke(
        x0: Float, y0: Float, x1: Float, y1: Float, ms: Long, bow: Float = 0f, easeOut: Boolean = false, restMs: Long = 0, seed: Int = 1,
    ): List<PointerEvent> {
        val rnd = Random(seed)
        val len = hypot(x1 - x0, y1 - y0)
        val nx = -(y1 - y0) / len
        val ny = (x1 - x0) / len
        val n = (ms / 8).toInt().coerceAtLeast(3)
        val out = ArrayList<PointerEvent>()
        for (i in 0..n) {
            val u = i.toFloat() / n
            val m = if (easeOut) 1f - (1f - u) * (1f - u) * (1f - u) else u * u * u * (10 - 15 * u + 6 * u * u)
            val side = bow * len * 4f * m * (1f - m)
            val jx = if (i == 0) 0f else (rnd.nextFloat() - 0.5f) * 2f
            val jy = if (i == 0) 0f else (rnd.nextFloat() - 0.5f) * 2f
            out += PointerEvent(
                if (i == 0) PointerAction.DOWN else PointerAction.MOVE,
                x0 + (x1 - x0) * m + nx * side + jx, y0 + (y1 - y0) * m + ny * side + jy, i * ms / n,
            )
        }
        var t = ms
        val last = out.last()
        var k = 0
        while (k * 20L < restMs) { k++; t = ms + k * 20L; out += PointerEvent(PointerAction.MOVE, last.x, last.y, minOf(t, ms + restMs)) }
        out += PointerEvent(PointerAction.UP, last.x, last.y, ms + restMs + 8)
        return out
    }

    /** A swiped word: through the key centres of [word] at [keysPerSecond] key widths per second, corners rounded a little. */
    private fun swipe(g: Grid, word: String, keysPerSecond: Float = 9f, seed: Int = 1): List<PointerEvent> {
        val rnd = Random(seed)
        val pts = word.toList().fold(ArrayList<Char>()) { acc, c -> if (acc.lastOrNull() != c) acc += c; acc }.map { g.cx(it) to g.cy(it) }
        // Catmull-Rom through the centres
        val poly = ArrayList<Pair<Float, Float>>()
        val ext = listOf(pts.first()) + pts + listOf(pts.last())
        for (i in 1 until ext.size - 2) for (s in 0 until 16) {
            val t = s / 16f
            fun cr(a: Float, b: Float, c: Float, d: Float) = 0.5f * (2 * b + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (-a + 3 * b - 3 * c + d) * t * t * t)
            poly += cr(ext[i - 1].first, ext[i].first, ext[i + 1].first, ext[i + 2].first) to cr(ext[i - 1].second, ext[i].second, ext[i + 1].second, ext[i + 2].second)
        }
        poly += pts.last()
        val speed = keysPerSecond * g.w / 1000f
        val out = ArrayList<PointerEvent>()
        var t = 0L
        var acc = 0f
        out += PointerEvent(PointerAction.DOWN, poly[0].first, poly[0].second, 0)
        for (i in 1 until poly.size) {
            acc += hypot(poly[i].first - poly[i - 1].first, poly[i].second - poly[i - 1].second)
            if (acc / speed >= 8f || i == poly.size - 1) {
                t += maxOf(8L, (acc / speed).toLong())
                acc = 0f
                out += PointerEvent(PointerAction.MOVE, poly[i].first + rnd.nextFloat() - 0.5f, poly[i].second + rnd.nextFloat() - 0.5f, t)
            }
        }
        out += PointerEvent(PointerAction.UP, out.last().x, out.last().y, t + 30)
        return out
    }

    /** The letter rows start below the bar in every grid: the app tells the classifier where. */
    private fun classifier(s: GestureSettings) = GestureClassifier(s).also { it.letterAreaTop = 40f * density }

    private fun run(key: KeyTouch, ev: List<PointerEvent>, swipe: Boolean, sens: GestureSensitivity = GestureSensitivity.NORMAL) =
        classifier(settings(swipe, sens)).replay(key, ev)

    private fun assertFlickUp(key: KeyTouch, ev: List<PointerEvent>, what: String, long: Boolean? = null) {
        for (swipe in listOf(true, false)) {
            val out = run(key, ev, swipe)
            assertEquals(1, out.size, "$what (swipe typing $swipe): $out")
            val e = out.single()
            assertTrue(e is GestureEvent.FlickUp && e.keyId == key.keyId && (long == null || e.long == long), "$what (swipe typing $swipe): $out")
        }
    }

    private fun assertNoFlickUp(key: KeyTouch, ev: List<PointerEvent>, what: String) {
        for (swipe in listOf(true, false)) {
            val out = run(key, ev, swipe)
            assertTrue(out.none { it is GestureEvent.FlickUp }, "$what (swipe typing $swipe): $out")
        }
    }

    // ---- flicks ----

    @Test fun aFastShortFlickIsStillTheQuickFlick() {
        for (s in screens) {
            val g = Grid(s)
            val k = g.key('g')
            assertFlickUp(k, stroke(g.cx('g'), g.cy('g'), g.cx('g'), g.cy('g') - 1.1f * g.h, 90), "${s.name}: 1.1 key heights in 90 ms", long = false)
        }
    }

    @Test fun aLongFlickFromTheBottomRowIntoTheBarIsAFlickUp() {
        for (s in screens) {
            val g = Grid(s)
            for (ch in "zxcvbnm") {
                val k = g.key(ch)
                assertFlickUp(k, stroke(g.cx(ch), g.cy(ch), g.cx(ch) + 0.1f * g.w, g.barY, 300), "${s.name}: $ch into the bar in 300 ms", long = true)
            }
        }
    }

    @Test fun onlyALongFlickThatEndsInTheBarSaysItEndedAboveTheLetters() {
        for (s in screens) {
            val g = Grid(s)
            val k = g.key('b')
            val bar = run(k, stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.barY, 300), swipe = true).single()
            assertTrue(bar is GestureEvent.FlickUp && bar.long && bar.endedAboveLetters, "${s.name}: into the bar: $bar")
            // from the bottom edge of b 2.6 key heights straight up: long by its travel, but it ends on the top letter row
            val y0 = g.cy('b') + 0.45f * g.h
            val inside = run(k, stroke(g.cx('b'), y0, g.cx('b'), y0 - 2.6f * g.h, 300), swipe = true)
            assertTrue(inside.none { it is GestureEvent.FlickUp && it.endedAboveLetters }, "${s.name}: on the letters: $inside")
            // a quick short flick never says so
            val short = run(g.key('g'), stroke(g.cx('g'), g.cy('g'), g.cx('g'), g.cy('g') - 1.1f * g.h, 90), swipe = true).single()
            assertTrue(short is GestureEvent.FlickUp && !short.long && !short.endedAboveLetters, "${s.name}: $short")
        }
    }

    @Test fun aLongFlickFromTheMiddleRowPastTheTopOfTheKeyboardWindowIsAFlickUp() {
        for (s in screens) {
            val g = Grid(s)
            for (ch in "asdfghjkl") {
                // ends 30 dp above the keyboard window (negative y): the view keeps the pointer, the lift there still counts
                assertFlickUp(g.key(ch), stroke(g.cx(ch), g.cy(ch), g.cx(ch), -30f * density, 380), "${s.name}: $ch out of the window", long = true)
            }
        }
    }

    @Test fun aSlow600msFlickThatSlowsAtTheEndIsAFlickUp() {
        for (s in screens) {
            val g = Grid(s)
            val k = g.key('v')
            assertFlickUp(k, stroke(g.cx('v'), g.cy('v'), g.cx('v'), g.barY, 600, easeOut = true), "${s.name}: 600 ms, slowing at the end", long = true)
            // the same with a minimum-jerk profile (slow start too)
            assertFlickUp(k, stroke(g.cx('v'), g.cy('v'), g.cx('v'), g.barY, 600), "${s.name}: 600 ms, smooth", long = true)
            // and resting on the bar before the lift, 780 ms in all
            assertFlickUp(k, stroke(g.cx('v'), g.cy('v'), g.cx('v'), g.barY, 500, easeOut = true, restMs = 270), "${s.name}: rests on the bar", long = true)
        }
    }

    @Test fun aFlickWithAThumbArcIsAFlickUp() {
        for (s in screens) {
            val g = Grid(s)
            for (bow in listOf(-0.10f, -0.06f, 0.06f, 0.10f)) for (seed in 1..20) {
                val k = g.key('n')
                val ev = stroke(g.cx('n'), g.cy('n'), g.cx('n') + 0.4f * g.w, g.barY, 350, bow = bow, seed = seed)
                assertFlickUp(k, ev, "${s.name}: thumb arc bowing ${bow * 100}% (seed $seed)", long = true)
            }
        }
    }

    @Test fun aFlickThatDriftsThirtyDegreesSidewaysIsAFlickUp() {
        for (s in screens) {
            val g = Grid(s)
            for (sign in listOf(-1f, 1f)) {
                val k = g.key('h')
                val up = g.cy('h') - g.barY
                assertFlickUp(k, stroke(g.cx('h'), g.cy('h'), g.cx('h') + sign * tan(30 * PI / 180).toFloat() * up, g.barY, 320), "${s.name}: 30 degrees ${if (sign < 0) "left" else "right"}", long = true)
            }
        }
    }

    // ---- not flicks ----

    @Test fun slowDragsAndLateLiftsAreNoFlick() {
        for (s in screens) {
            val g = Grid(s)
            val k = g.key('b')
            assertNoFlickUp(k, stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.barY, 1000), "${s.name}: a slow drag into the bar (1 s)")
            assertNoFlickUp(k, stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.barY, 400, restMs = 500), "${s.name}: flicked, then held 500 ms (900 ms)")
            assertNoFlickUp(k, stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.cy('b') - 1.45f * g.h, 800), "${s.name}: 1.45 key heights over 800 ms")
        }
    }

    @Test fun aFlickThatComesBackOrBendsIsNoFlick() {
        for (s in screens) {
            val g = Grid(s)
            val k = g.key('b')
            val upThenBack = stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.barY, 300).dropLast(1).let { ev ->
                val l = ev.last()
                ev + PointerEvent(PointerAction.MOVE, l.x, l.y + g.h, l.timeMs + 60) + PointerEvent(PointerAction.MOVE, l.x, l.y + 2 * g.h, l.timeMs + 120) +
                    PointerEvent(PointerAction.UP, l.x, l.y + 2 * g.h, l.timeMs + 130)
            }
            assertNoFlickUp(k, upThenBack, "${s.name}: up and back down")
            val upThenLeft = stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.cy('y'), 250).dropLast(1).let { ev ->
                val l = ev.last()
                ev + PointerEvent(PointerAction.MOVE, l.x - g.w, l.y, l.timeMs + 80) + PointerEvent(PointerAction.UP, l.x - g.w, l.y, l.timeMs + 90)
            }
            assertNoFlickUp(k, upThenLeft, "${s.name}: up two rows then one key left")
            // a strong arc (a quarter of its length) is a curve, not a thumb flick
            assertNoFlickUp(k, stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.barY, 350, bow = 0.25f), "${s.name}: bowing 25 %")
        }
    }

    // ---- swiped words ----

    /** The words the brief names (most start sideways or down) and words whose first stroke really goes straight up. */
    private val words = listOf("quiet", "type", "were", "you", "ok", "hi", "bye", "hut", "jug", "nut", "buy", "my", "but", "much", "busy", "cry")

    @Test fun swipedWordsThatStartUpwardStaySwipeTyping() {
        for (s in screens) {
            val g = Grid(s)
            for (w in words) for (speed in listOf(6f, 9f, 14f)) for (seed in 1..3) {
                val ev = swipe(g, w, speed, seed)
                val key = g.key(w[0])
                val on = run(key, ev, swipe = true)
                assertTrue(on.none { it is GestureEvent.FlickUp }, "${s.name}: \"$w\" at $speed keys/s, swipe typing on: $on")
                // (two-letter words such as "ok" are short enough to be a flick down, as they always were)
                if (w.length > 2) assertTrue(on.any { it is GestureEvent.SwipeTypingCandidate }, "${s.name}: \"$w\" at $speed keys/s is swipe typing: $on")
                val off = run(key, ev, swipe = false)
                assertTrue(off.none { it is GestureEvent.FlickUp }, "${s.name}: \"$w\" at $speed keys/s, swipe typing off: $off")
            }
        }
    }

    /** Two-letter words that are a straight stroke up on QWERTY, from the bottom or middle row to the row above. */
    private val straightWords = listOf("no", "by", "mi", "mo", "ny")

    @Test fun shortStraightSwipedWordsStayWordsWithSwipeTypingOn() {
        for (s in screens) {
            val g = Grid(s)
            for (w in straightWords) for (speed in listOf(5f, 7f, 9f, 12f, 16f)) for (seed in 1..3) {
                val ev = swipe(g, w, speed, seed)
                val key = g.key(w[0])
                val on = run(key, ev, swipe = true)
                assertTrue(on.none { it is GestureEvent.FlickUp && it.long }, "${s.name}: \"$w\" at $speed keys/s, swipe typing on: $on")
                // whatever the quick flick of 0.1.6 made of it, it still does; nothing more
                val old = classifier(settings(swipe = true).copy(flickUpLongMaxTotalMillis = 0)).replay(key, ev)
                assertEquals(old.any { it is GestureEvent.FlickUp }, on.any { it is GestureEvent.FlickUp }, "${s.name}: \"$w\" at $speed keys/s: $on vs 0.1.6 $old")
            }
        }
    }

    @Test fun aLongFlickThatEndsInsideTheLettersNeedsTwoAndAHalfKeyHeightsWithSwipeTypingOn() {
        val g = Grid(outer)
        val k = g.key('b')
        // b (bottom row) up to the middle of the top row: 2 key heights, still inside the letters
        val toTopRow = stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.cy('t'), 420, easeOut = true)
        assertTrue(run(k, toTopRow, swipe = true).none { it is GestureEvent.FlickUp && it.long })
        assertTrue(run(k, toTopRow, swipe = false).any { it is GestureEvent.FlickUp }, "with swipe typing off nothing competes")
        // up to the bar: clearly above the letters
        assertFlickUp(k, stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.barY, 420, easeOut = true), "into the bar", long = true)
        // a long stroke that stays inside a tall keyboard (no letters above it known): 2.6 key heights is enough
        val tall = GestureClassifier(settings(swipe = true)).replay(k, stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.cy('b') - 2.6f * g.h, 420))
        assertTrue(tall.any { it is GestureEvent.FlickUp && it.long }, tall.toString())
    }

    @Test fun aThumbThatHooksHalfAKeyAsItLiftsStillFlicks() {
        for (s in screens) {
            val g = Grid(s)
            val k = g.key('b')
            for ((hx, hy) in listOf(0.5f to 0f, -0.5f to 0f, 0.35f to 0.35f, -0.35f to 0.35f)) {
                val ev = stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.cy('b') - 3f * g.h, 380).dropLast(1).let { e ->
                    val l = e.last()
                    val out = ArrayList(e)
                    for (i in 1..5) out += PointerEvent(PointerAction.MOVE, l.x + hx * g.h * i / 5, l.y + hy * g.h * i / 5, l.timeMs + 8L * i)
                    out + PointerEvent(PointerAction.UP, out.last().x, out.last().y, out.last().timeMs + 8)
                }
                assertFlickUp(k, ev, "${s.name}: 3 key heights up, then a hook of ($hx, $hy) key heights", long = true)
            }
        }
    }

    @Test fun swipeTypingTakesOverTheMomentAStraightUpStrokeBends() {
        val g = Grid(inner)
        val c = classifier(settings(swipe = true))
        val ev = swipe(g, "bye", 9f)
        val decided = ArrayList<Pair<Long, GestureEvent>>()
        c.onDown(ev[0].x, ev[0].y, ev[0].timeMs, g.key('b'))
        var yAtDecision = Float.NaN
        var xAtDecision = Float.NaN
        for (e in ev.drop(1).dropLast(1)) {
            val out = c.onMove(e.x, e.y, e.timeMs)
            if (out.isNotEmpty() && yAtDecision.isNaN()) { yAtDecision = e.y; xAtDecision = e.x }
            out.forEach { decided += e.timeMs to it }
        }
        val first = decided.first().second
        assertTrue(first is GestureEvent.SwipeTypingCandidate, decided.toString())
        // undecided while going straight up from b to y, decided within one key width of the turn towards e
        assertTrue(yAtDecision < g.cy('y') + 0.5f * g.h, "decided only near the top row: y=$yAtDecision")
        assertTrue(g.cx('y') - xAtDecision < 1.0f * g.w, "decided within a key width of the turn: x=$xAtDecision")
        // the event names the start of the stroke: the app replays every sample it kept since then
        assertEquals(GestureEvent.SwipeTypingCandidate('b'.code, ev[0].x, ev[0].y, ev[0].timeMs), first)
    }

    @Test fun whileTheStrokeGoesStraightUpNothingIsDecided() {
        val g = Grid(outer)
        val c = classifier(settings(swipe = true))
        val ev = stroke(g.cx('b'), g.cy('b'), g.cx('b'), -20f * density, 380)
        c.onDown(ev[0].x, ev[0].y, 0, g.key('b'))
        for (e in ev.drop(1).dropLast(1)) assertEquals(emptyList(), c.onMove(e.x, e.y, e.timeMs), "at $e")
        assertEquals(GestureClassifier.Phase.PENDING, c.phase)
        assertEquals(FlickDir.UP, c.pendingFlick(), "the word is on offer (the cue) all the way up")
        assertEquals(listOf<GestureEvent>(GestureEvent.FlickUp('b'.code, long = true, endedAboveLetters = true)), c.onUp(ev.last().x, ev.last().y, ev.last().timeMs))
    }

    // ---- sensitivity ----

    @Test fun lightNormalAndFirmStayOrdered() {
        val g = Grid(outer)
        val k = g.key('v')
        val cases = listOf(
            "1.2 key heights in 300 ms, then slowly on to the bar (850 ms)" to stroke(g.cx('v'), g.cy('v'), g.cx('v'), g.barY, 850, easeOut = true),
            "into the bar, 750 ms" to stroke(g.cx('v'), g.cy('v'), g.cx('v'), g.barY, 750),
            "into the bar bowing 13 %" to stroke(g.cx('v'), g.cy('v'), g.cx('v'), g.barY, 350, bow = 0.13f),
            "into the bar bowing 16 %" to stroke(g.cx('v'), g.cy('v'), g.cx('v'), g.barY, 350, bow = 0.16f),
        )
        for ((name, ev) in cases) {
            val light = run(k, ev, true, GestureSensitivity.LIGHT).any { it is GestureEvent.FlickUp }
            val normal = run(k, ev, true, GestureSensitivity.NORMAL).any { it is GestureEvent.FlickUp }
            val firm = run(k, ev, true, GestureSensitivity.FIRM).any { it is GestureEvent.FlickUp }
            assertTrue((!firm || normal) && (!normal || light), "$name: light=$light normal=$normal firm=$firm")
        }
        // and each level means something: Light takes the slow 850 ms flick, Normal does not; Normal takes 750 ms, Firm does not
        assertTrue(run(k, cases[0].second, true, GestureSensitivity.LIGHT).any { it is GestureEvent.FlickUp })
        assertTrue(run(k, cases[0].second, true, GestureSensitivity.NORMAL).none { it is GestureEvent.FlickUp })
        assertTrue(run(k, cases[1].second, true, GestureSensitivity.NORMAL).any { it is GestureEvent.FlickUp })
        assertTrue(run(k, cases[1].second, true, GestureSensitivity.FIRM).none { it is GestureEvent.FlickUp })
        assertTrue(run(k, cases[2].second, true, GestureSensitivity.NORMAL).any { it is GestureEvent.FlickUp })
        assertTrue(run(k, cases[2].second, true, GestureSensitivity.FIRM).none { it is GestureEvent.FlickUp })
        assertTrue(run(k, cases[3].second, true, GestureSensitivity.LIGHT).any { it is GestureEvent.FlickUp })
        assertTrue(run(k, cases[3].second, true, GestureSensitivity.NORMAL).none { it is GestureEvent.FlickUp })
    }

    @Test fun switchedOffTheLongFlickUpIsTheRuleOf016() {
        val g = Grid(outer)
        val k = g.key('b')
        val ev = stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.barY, 300)
        val off = classifier(settings(swipe = true).copy(flickUpLongMaxTotalMillis = 0)).replay(k, ev)
        assertTrue(off.none { it is GestureEvent.FlickUp } && off.any { it is GestureEvent.SwipeTypingCandidate }, off.toString())
        // and flick up switched off (no suggestions in this field): swipe typing claims the stroke as before
        val noFlick = classifier(settings(swipe = true).copy(flickUpEnabled = false)).replay(k, ev)
        assertTrue(noFlick.single() is GestureEvent.SwipeTypingCandidate, noFlick.toString())
    }

    @Test fun theBendTestCoversTheWholeOfAVeryLongStroke() {
        // ten key heights straight up, sampled every 2 ms: more points than the bend test keeps; it thins them and goes on
        val g = Grid(outer)
        val k = g.key('b')
        val straight = stroke(g.cx('b'), g.cy('b'), g.cx('b'), g.cy('b') - 10 * g.h, 700).let { ev ->
            // resample at 2 ms
            val out = ArrayList<PointerEvent>()
            for (i in 0 until ev.size - 1) {
                val a = ev[i]; val b = ev[i + 1]
                var t = a.timeMs
                while (t < b.timeMs) {
                    val u = (t - a.timeMs).toFloat() / maxOf(1L, b.timeMs - a.timeMs)
                    out += PointerEvent(if (out.isEmpty()) PointerAction.DOWN else PointerAction.MOVE, a.x + (b.x - a.x) * u, a.y + (b.y - a.y) * u, t)
                    t += 2
                }
            }
            out + ev.last()
        }
        assertFlickUp(k, straight, "ten key heights straight up, 2 ms samples", long = true)
        // the same with a corner at the very start (two and a half keys sideways in the first half key height, then up): the
        // early points are still in the thinned buffer, so the stroke never counts as straight
        val bent = straight.map { e ->
            val up = g.cy('b') - e.y
            if (e.action != PointerAction.DOWN) e.copy(x = e.x + minOf(up / (0.5f * g.h), 1f) * 2.5f * g.w) else e
        }
        assertNoFlickUp(k, bent, "ten key heights with a corner after the first")
    }
}
