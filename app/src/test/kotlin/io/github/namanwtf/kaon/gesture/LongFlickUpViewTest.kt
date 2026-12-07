package io.github.namanwtf.kaon.gesture

import android.view.MotionEvent
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The long flick up (0.1.7) on the real view: a thumb flick from a letter toward the suggestion bar, longer and slower than the
 * old rules allowed, inserts the key's word also with swipe typing on, the swipe trail stays hidden while it does, and a
 * stroke that bends is still a swipe.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LongFlickUpViewTest {
    private fun rig(swipe: Boolean = true, config: GestureConfig = GestureRig.ALL_ON.copy(swipeLeftDelete = false)) =
        GestureRig(swipeTyping = swipe, config = config)

    private fun GestureRig.words(vararg w: Pair<String, String>) {
        view.setFlickWords(w.map { FlickWord(it.first, it.second) })
        view.settleHintsForTest()
    }

    /** Straight up from the centre of [letter] by [heights] key heights over [ms], easing out like a thumb; lifts there. */
    private fun GestureRig.thumbFlick(letter: String, heights: Float, ms: Long, driftWidths: Float = 0f, lift: Boolean = true): GestureRig.Finger {
        val (x, y) = centre(indexOfLetter(letter))
        val f = GestureRig.Finger(0, x, y)
        val t0 = 70_000L
        send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        val steps = (ms / 10).toInt()
        for (s in 1..steps) {
            val p = s.toFloat() / steps
            val eased = 1f - (1f - p) * (1f - p) // fast start, slowing at the end
            f.y = y - heights * keyHeight * eased
            f.x = x + driftWidths * keyHeight * eased
            send(t0, t0 + s * ms / steps, MotionEvent.ACTION_MOVE, listOf(f))
        }
        if (lift) send(t0, t0 + ms + 10, MotionEvent.ACTION_UP, listOf(f))
        return f
    }

    @Test
    fun aLongFlickFromTheBottomRowIntoTheBarInsertsTheWordWithSwipeTypingOnAndOff() {
        for (swipe in listOf(true, false)) {
            val r = rig(swipe)
            r.words("v" to "very")
            // from v (bottom letter row) up past the top of the keyboard: the finger ends above the view (negative y)
            val f = r.thumbFlick("v", heights = 4.6f, ms = 320)
            assertTrue(f.y < 0f, "the lift is outside the keyboard window: ${f.y}")
            assertEquals(listOf("word:very"), r.events.log, "swipe typing $swipe")
            assertEquals(0, r.events.strokeEnds, "no swipe word was decoded (swipe typing $swipe)")
        }
    }

    @Test
    fun aSlowFlickOf600MsFromTheMiddleRowInsertsTheWord() {
        val r = rig()
        r.words("g" to "good")
        r.thumbFlick("g", heights = 3.2f, ms = 600)
        assertEquals(listOf("word:good"), r.events.log)
        assertEquals(0, r.events.strokeEnds)
    }

    @Test
    fun aFlickThatDriftsSidewaysThirtyDegreesStillInsertsTheWord() {
        val r = rig()
        r.words("g" to "good")
        // tan(30 deg) = 0.58: 1.6 key heights sideways for 2.8 up
        r.thumbFlick("g", heights = 2.8f, ms = 300, driftWidths = 1.6f)
        assertEquals(listOf("word:good"), r.events.log)
    }

    @Test
    fun whileTheLongFlickIsUnderWayTheCueShowsTheWordAndTheSwipeTrailIsHidden() {
        val r = rig()
        r.words("v" to "very")
        r.thumbFlick("v", heights = 3.5f, ms = 250, lift = false)
        assertEquals("very", r.view.flickCueWord, "the cue says what a lift inserts")
        assertTrue(!r.view.trailVisible, "no swipe trail under the cue")
    }

    @Test
    fun aLongFlickOnAKeyWithoutAWordTypesNothingAndIsNoSwipeWord() {
        // many keys have no word since the words follow the context: a long flick from such a key toward the bar (into the bar,
        // or 2.5 key heights up) is a flick that found nothing, never a swiped word such as "kit" or "jot"
        for ((letter, heights) in listOf("k" to 4.6f, "v" to 4.6f, "k" to 2.7f)) {
            val r = rig()
            r.events.swipeWordFound = true
            r.words("e" to "every")
            r.thumbFlick(letter, heights = heights, ms = 320)
            assertEquals(emptyList(), r.events.log, "$letter up $heights key heights")
            assertEquals(0, r.events.strokeEnds, "no swipe word was decoded ($letter up $heights)")
        }
    }

    /** A straight swipe from [from] (offset by [fromDy] key heights) to [to] (offset by [toDy]), in [steps] samples. */
    private fun GestureRig.straightSwipe(from: String, to: String, fromDy: Float, toDy: Float, steps: Int = 16, stepMs: Long = 12) {
        val (ax, ay0) = centre(indexOfLetter(from))
        val (bx, by0) = centre(indexOfLetter(to))
        val ay = ay0 + fromDy * keyHeight
        val by = by0 + toDy * keyHeight
        path((0..steps).map { (ax + (bx - ax) * it / steps.toFloat()) to (ay + (by - ay) * it / steps.toFloat()) }, stepMs = stepMs)
    }

    @Test
    fun aSwipedWordThatGoesMoreThan2point5KeyHeightsUpInsideTheLettersIsStillAWord() {
        // regression: a straight swipe that starts low on its first key and ends high on its last one passes the long flick's
        // 2.5 key heights without leaving the letters; with no word on its key it must still reach the swipe decoder
        for ((a, b) in listOf("b" to "y", "m" to "i", "n" to "u", "v" to "t")) {
            val r = rig()
            r.events.swipeWordFound = true
            r.words("e" to "every") // no word on the first key
            r.straightSwipe(a, b, fromDy = 0.35f, toDy = -0.35f) // lower third of the first key to the upper third of the last
            assertEquals(listOf("swipeWord"), r.events.log, "$a to $b")
            assertEquals(1, r.events.strokeEnds, "$a to $b was decoded")
        }
    }

    @Test
    fun aStraight2point6KeyHeightStrokeThatStaysInTheLettersIsStillAWord() {
        val r = rig()
        r.events.swipeWordFound = true
        r.words("e" to "every")
        // from the bottom edge of b straight up 2.6 key heights: it ends on the top row, inside the letters
        val (bx, by) = r.centre(r.indexOfLetter("b"))
        val y0 = by + 0.45f * r.keyHeight
        val y1 = y0 - 2.6f * r.keyHeight
        val (_, topY) = r.centre(r.indexOfLetter("t"))
        assertTrue(y1 > topY - 0.5f * r.keyHeight, "the lift is still on the top row")
        r.path((0..16).map { bx to (y0 + (y1 - y0) * it / 16f) }, stepMs = 12)
        assertEquals(listOf("swipeWord"), r.events.log)
        assertEquals(1, r.events.strokeEnds)
    }

    @Test
    fun aShortQuickFlickOnAKeyWithoutAWordStillTypesTheKey() {
        val r = rig()
        r.words("e" to "every")
        r.dragFrom(r.indexOfLetter("q"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("text:q"), r.events.log)
    }

    @Test
    fun aStrokeThatBendsIsASwipeWord() {
        val r = rig()
        r.events.swipeWordFound = true
        r.words("b" to "because")
        // b, then up to y, then left and down to e: a swipe of "bye"
        val (bx, by) = r.centre(r.indexOfLetter("b"))
        val (yx, yy) = r.centre(r.indexOfLetter("y"))
        val (ex, ey) = r.centre(r.indexOfLetter("e"))
        val pts = ArrayList<Pair<Float, Float>>()
        for (i in 0..12) pts += (bx + (yx - bx) * i / 12f) to (by + (yy - by) * i / 12f)
        for (i in 1..12) pts += (yx + (ex - yx) * i / 12f) to (yy + (ey - yy) * i / 12f)
        r.path(pts, stepMs = 14)
        assertEquals(listOf("swipeWord"), r.events.log)
        assertEquals(1, r.events.strokeEnds)
    }

    @Test
    fun aPressHeldForALongFlickThatComesTooLateTypesTheKeyUnderTheFingerAsBefore() {
        val r = rig(swipe = false)
        r.words("v" to "very")
        // up two rows over 600 ms (the old rules let go of the press after 480 ms), rest, lift at 900 ms: no flick
        val f = r.thumbFlick("v", heights = 2f, ms = 600, driftWidths = 0.4f, lift = false) // ends on a key, not in a gap
        r.send(70_000L, 70_900L, MotionEvent.ACTION_UP, listOf(f))
        val under = r.view.currentLayout!!.keys.indices.firstOrNull { r.rect(it).contains(f.x.toInt(), f.y.toInt()) }
        val expected = under?.let { r.view.currentLayout!!.keys[it].text }
        assertTrue(expected != null && expected != "v", "the finger ended on another letter: $expected")
        assertEquals(listOf("text:$expected"), r.events.log, "the key under the finger, as 0.1.6 typed it")
    }

    private fun idle(ms: Long) = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))

    /** Straight up from [letter] by [heights] key heights in [ms], in real (looper) time, the finger staying down. */
    private fun GestureRig.liveFlick(letter: String, heights: Float, ms: Long): Long {
        val (x, y) = centre(indexOfLetter(letter))
        val f = GestureRig.Finger(0, x, y)
        val t0 = android.os.SystemClock.uptimeMillis()
        send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        val steps = (ms / 10).toInt()
        for (s in 1..steps) {
            idle(10)
            val p = s.toFloat() / steps
            f.y = y - heights * keyHeight * (1f - (1f - p) * (1f - p))
            send(t0, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, listOf(f))
        }
        return t0
    }

    /** Runs the looper until [ms] after [t0]. */
    private fun idleUntil(t0: Long, ms: Long) = idle((t0 + ms - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L))

    @Test
    fun theCueOfALongFlickLastsItsWhole800Ms() {
        val r = GestureRig(swipeTyping = false, attach = true, config = GestureRig.ALL_ON.copy(swipeLeftDelete = false))
        r.words("v" to "very")
        val t0 = r.liveFlick("v", heights = 3.5f, ms = 250)
        assertEquals("very", r.view.flickCueWord)
        idleUntil(t0, 760)
        assertEquals("very", r.view.flickCueWord, "760 ms after touch-down a long flick is still on offer")
        idleUntil(t0, 820)
        assertNull(r.view.flickCueWord, "past 800 ms the long flick's time is over")
    }

    @Test
    fun theCueOfAQuickFlickEndsAt700Ms() {
        val r = GestureRig(swipeTyping = false, attach = true, config = GestureRig.ALL_ON.copy(swipeLeftDelete = false))
        r.words("v" to "very")
        val t0 = r.liveFlick("v", heights = 1.1f, ms = 100) // a quick, short flick: never a long one
        assertEquals("very", r.view.flickCueWord)
        idleUntil(t0, 660)
        assertEquals("very", r.view.flickCueWord, "660 ms")
        idleUntil(t0, 720)
        assertNull(r.view.flickCueWord, "past 700 ms, as in 0.1.6")
    }

    @Test
    fun aShortStraightSwipedWordIsAWordEvenWithAWordOnItsKey() {
        val r = rig()
        r.events.swipeWordFound = true
        r.words("n" to "nothing", "b" to "because")
        for ((a, b) in listOf("n" to "o", "b" to "y")) {
            val (ax, ay) = r.centre(r.indexOfLetter(a))
            val (bx, by) = r.centre(r.indexOfLetter(b))
            r.path((0..14).map { (ax + (bx - ax) * it / 14f) to (ay + (by - ay) * it / 14f) }, stepMs = 12)
        }
        assertEquals(listOf("swipeWord", "swipeWord"), r.events.log, "\"no\" and \"by\" swiped with swipe typing on")
    }

    @Test
    fun aLiftAfterTheGenerousTimeIsNoFlick() {
        val r = rig(swipe = false)
        r.words("g" to "good")
        r.thumbFlick("g", heights = 3.2f, ms = 1000)
        assertTrue(r.events.log.none { it.startsWith("word:") }, "${r.events.log}")
        assertNull(r.view.flickCueWord)
    }
}
