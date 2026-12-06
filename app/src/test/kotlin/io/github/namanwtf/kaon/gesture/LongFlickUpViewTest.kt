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
    fun aLongFlickOnAKeyWithoutAWordDoesWhatTheStrokeDidBefore() {
        // the long rule is new: with no word to insert, the stroke goes on exactly as with flick up off (swipe or key, as before)
        fun run(flickUp: Boolean): Pair<List<String>, Int> {
            val r = rig(config = GestureRig.ALL_ON.copy(swipeLeftDelete = false, flickUp = flickUp))
            r.words("e" to "every")
            r.thumbFlick("v", heights = 4.6f, ms = 320)
            return r.events.log.toList() to r.events.strokeEnds
        }
        assertEquals(run(false), run(true))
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
    fun aLiftAfterTheGenerousTimeIsNoFlick() {
        val r = rig(swipe = false)
        r.words("g" to "good")
        r.thumbFlick("g", heights = 3.2f, ms = 1000)
        assertTrue(r.events.log.none { it.startsWith("word:") }, "${r.events.log}")
        assertNull(r.view.flickCueWord)
    }
}
