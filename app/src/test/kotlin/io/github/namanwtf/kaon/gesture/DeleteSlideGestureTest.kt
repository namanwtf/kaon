package io.github.namanwtf.kaon.gesture

import android.os.Looper
import android.view.MotionEvent
import io.github.namanwtf.kaon.gestures.DeleteSlide
import io.github.namanwtf.kaon.keyboard.KeyType
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * "Slide left from backspace to delete words" on the real view and interpreter: the finger goes down on delete (which deletes
 * one character at once, as it always did), slides left, and the words before the caret are selected, one more per key
 * crossed (centre to centre); the lift deletes them. (The words per slide length on the owner's foldable, with the real typing logic, are in
 * DeleteSlideStepTest.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeleteSlideGestureTest {

    // attached, so that the view's timers (the hold repeat) run
    // a phone-sized keyboard (411 dp at density 1): the letter keys are 40.5 apart, under the 64 dp cap of a step
    private fun rig(slide: Boolean = true) = GestureRig(config = GestureRig.ALL_ON.copy(deleteSlide = slide), attach = true, widthPx = 411)

    private fun GestureRig.deleteKey() = indexOfType(KeyType.DELETE)
    /** What the finger crosses per key: from the centre of one letter key to the centre of the next (the steps are counted so). */
    private fun GestureRig.keyWidth() = centre(indexOfLetter("g")).first - centre(indexOfLetter("f")).first
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Down on delete, then through the x offsets (pixels from the down point) 16 ms apart, then lift; the looper runs between. */
    private fun GestureRig.slide(dxs: List<Float>, dy: Float = 0f, idleBetweenMs: Long = 0) {
        val (x, y) = centre(deleteKey())
        val f = GestureRig.Finger(0, x, y)
        val t0 = 50_000L
        send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        var t = t0
        for (dx in dxs) {
            t += 16
            f.x = x + dx
            f.y = y + dy * (dx / (dxs.minOrNull() ?: -1f))
            send(t0, t, MotionEvent.ACTION_MOVE, listOf(f))
            if (idleBetweenMs > 0) idle(idleBetweenMs)
        }
        send(t0, t + 16, MotionEvent.ACTION_UP, listOf(f))
    }

    private fun steps(from: Float, to: Float, n: Int = 24) = (1..n).map { from + (to - from) * it / n }

    /** Changed deliberately after 0.1.7 (it was "eachHalfKeyOfTravel...", 4 or 5 words for three keys): the step is a key crossed. */
    @Test
    fun eachKeyCrossedSelectsOneMoreWordAndTheLiftDeletesThem() {
        val r = rig()
        val w = r.keyWidth()
        r.slide(steps(0f, -3f * w))
        val log = r.events.log
        assertEquals("delete", log.first(), "the touch-down still deletes one character, as a tap does")
        assertEquals(1, log.count { it == "delete" })
        assertEquals("slideStart", log[1])
        val units = r.events.slideUnits
        assertEquals((1..units.last()).toList(), units, "one word at a time, never skipping one")
        // 2 words for three keys crossed (the first one 0.65 of a key past the slop, then one per key)
        assertEquals(listOf(1, 2), units)
        assertEquals("slideDelete:${units.last()}", log.last())
        assertTrue(r.events.texts.isEmpty(), "nothing typed")
    }

    /** Distances changed deliberately after 0.1.7 (it slid 2 keys, then back to 1): two keys are one word now. */
    @Test
    fun slidingBackGivesWordsBackAndBackAtTheStartNothingIsDeleted() {
        val r = rig()
        val w = r.keyWidth()
        r.slide(steps(0f, -3f * w) + steps(-3f * w, -1.5f * w, 12))
        val units = r.events.slideUnits
        val top = units.max()
        assertTrue(units.last() < top, "the selection shrank: $units")
        assertTrue(r.events.log.last().startsWith("slideDelete:"))

        val back = rig()
        back.slide(steps(0f, -2f * w) + steps(-2f * w, 0f))
        assertEquals(0, back.events.slideUnits.last(), "${back.events.slideUnits}")
        assertEquals(listOf("delete", "slideStart", "slideCancel"), back.events.log, "back at the start the slide cancels")
    }

    @Test
    fun aShortWobbleBelowTheSlopIsStillAPlainTap() {
        val r = rig()
        r.slide(listOf(-3f, -6f, -4f))
        assertEquals(listOf("delete"), r.events.log)
    }

    @Test
    fun theHoldRepeatNeverStartsOnceTheSlideHasBegun() {
        val r = rig()
        val w = r.keyWidth()
        // the finger is already past the slop after 32 ms and stays there for a second and a half: no repeat
        r.slide(listOf(-0.4f * w, -1.2f * w) + List(6) { -1.2f * w }, idleBetweenMs = 250)
        assertEquals(1, r.events.log.count { it == "delete" }, "${r.events.log}")
        assertEquals("slideDelete:1", r.events.log.last())
    }

    /**
     * Changed deliberately in the 0.1.7 bug hunt (it was "aHoldThatThenSlidesStopsTheRepeat", where the slide took over after the
     * repeat and its take-back put back everything the repeat had erased): once the hold repeat has fired, the touch is the held
     * delete key of 0.1.6 to the end and no slide starts, whatever the finger does.
     */
    @Test
    fun aHoldThatRepeatedThenSlidesStaysTheHeldDeleteKeyOf016() {
        fun run(slide: Boolean): Events {
            val r = rig(slide)
            val w = r.keyWidth()
            val (x, y) = r.centre(r.deleteKey())
            val f = GestureRig.Finger(0, x, y)
            r.send(0, 0, MotionEvent.ACTION_DOWN, listOf(f))
            idle(700) // the repeat runs: 400 ms, then every 70 ms
            assertTrue(r.events.log.count { it == "delete" } > 2, "the hold repeats as before: ${r.events.log}")
            for (i in 1..12) {
                f.x = x - i * 0.25f * w
                r.send(0, 700L + 16 * i, MotionEvent.ACTION_MOVE, listOf(f))
                idle(16)
            }
            idle(500)
            r.send(0, 1500, MotionEvent.ACTION_UP, listOf(f))
            idle(500)
            return r.events
        }
        val on = run(slide = true)
        val off = run(slide = false)
        assertEquals(off.log, on.log, "exactly what the held delete key did with the slide switched off (0.1.6)")
        assertTrue(on.log.none { it.startsWith("slide") }, "${on.log}")
        assertTrue(on.slideUnits.isEmpty())
        assertTrue(on.slideDisarms >= 1, "what the arming noted is dropped")
    }

    @Test
    fun aTapOnDeleteDropsWhatTheArmingNoted() {
        val r = rig()
        r.tap(r.deleteKey())
        assertEquals(listOf("delete"), r.events.log)
        assertEquals(1, r.events.slideDisarms)
    }

    @Test
    fun aPlainTapAndAPlainHoldAreExactlyAsBefore() {
        fun run(slide: Boolean, holdMs: Long, faster: Boolean): List<String> {
            val r = rig(slide)
            r.view.fasterBackspace = faster
            val (x, y) = r.centre(r.deleteKey())
            val f = GestureRig.Finger(0, x, y)
            r.send(0, 0, MotionEvent.ACTION_DOWN, listOf(f))
            idle(holdMs)
            r.send(0, holdMs, MotionEvent.ACTION_UP, listOf(f))
            idle(500)
            return r.events.log.toList()
        }
        for (faster in listOf(false, true)) for (hold in listOf(40L, 600L, 1500L)) {
            assertEquals(run(false, hold, faster), run(true, hold, faster), "hold $hold ms, faster backspace $faster")
        }
        assertEquals(listOf("delete"), run(true, 40, false))
        assertTrue(run(true, 1500, false).size > 10, "a long hold repeats")
    }

    @Test
    fun upAndDownOnDeleteAreIgnored() {
        val r = rig()
        val h = r.keyHeight
        r.dragFrom(r.deleteKey(), 0f, -2f, durationMs = 120)
        r.dragFrom(r.deleteKey(), 0f, 1f, durationMs = 120)
        r.dragFrom(r.deleteKey(), 0.5f, 0f, durationMs = 120)
        assertEquals(listOf("delete", "delete", "delete"), r.events.log, "no slide, no trackpad, no word (key height $h)")
        assertTrue(r.events.slideUnits.isEmpty())
    }

    /** Changed deliberately after 0.1.7 (two keys were 3 or 4 words): the step is a key crossed, so three keys are two words. */
    @Test
    fun aSlideThatWandersUpOrDownStillCountsOnlyItsLeftwardTravel() {
        val r = rig()
        val w = r.keyWidth()
        r.slide(steps(0f, -3f * w), dy = -1.5f * r.keyHeight)
        assertTrue(r.events.log.last().startsWith("slideDelete:"), "${r.events.log}")
        assertEquals(2, r.events.slideUnits.last(), "${r.events.slideUnits}")
    }

    @Test
    fun switchedOffSlidingFromDeleteDoesWhatItDidBefore() {
        val r = rig(slide = false)
        r.dragFrom(r.deleteKey(), -3f, 0f, durationMs = 200)
        assertEquals(listOf("delete"), r.events.log)
        assertTrue(r.events.slideUnits.isEmpty())
    }

    @Test
    fun withTextSelectedTheDeleteKeyKeepsItsOldBehaviour() {
        val r = rig()
        r.events.slideAvailable = false
        r.slide(steps(0f, -3f * r.keyWidth()))
        assertEquals(listOf("delete"), r.events.log)
    }

    @Test
    fun whenTheOwnerCannotStartTheSlideNothingHappens() {
        val r = rig()
        r.events.slideStartResult = false
        r.slide(steps(0f, -3f * r.keyWidth()))
        assertEquals(listOf("delete", "slideStart"), r.events.log)
        assertTrue(r.events.slideUnits.isEmpty())
    }

    @Test
    fun aCancelledTouchPutsTheCaretBack() {
        val r = rig()
        val w = r.keyWidth()
        val (x, y) = r.centre(r.deleteKey())
        val f = GestureRig.Finger(0, x, y)
        r.send(0, 0, MotionEvent.ACTION_DOWN, listOf(f))
        f.x = x - 2f * w
        r.send(0, 30, MotionEvent.ACTION_MOVE, listOf(f))
        r.send(0, 60, MotionEvent.ACTION_CANCEL, listOf(f))
        assertEquals(listOf("delete", "slideStart", "slideCancel"), r.events.log)
    }

    @Test
    fun aSecondFingerTypesNothingAndDoesNotEndTheSlide() {
        val r = rig()
        r.dragWithSecondFinger(r.deleteKey(), dxHeights = -6f, dyHeights = 0f, durationMs = 300, second = r.indexOfLetter("q"), secondDownMs = 200)
        val log = r.events.log
        assertTrue(log.any { it.startsWith("slideDelete:") }, "$log")
        assertTrue("slideCancel" !in log)
        assertTrue(r.events.texts.isEmpty(), "the key under the second finger is swallowed, not typed into the selection: $log")
    }

    @Test
    fun aTapThatDriftsLessThanAStepPastTheSlopSelectsNothing() {
        val r = rig()
        val w = r.keyWidth()
        r.slide(listOf(-0.2f * w, -0.35f * w, -0.4f * w))
        assertEquals(listOf("delete", "slideStart", "slideCancel"), r.events.log, "the touch-down's delete stands, nothing selected")
        assertTrue(r.events.slideUnits.isEmpty())
    }

    @Test
    fun theLiftSampleAloneDecidesNothing() {
        val r = rig()
        val w = r.keyWidth()
        val (x, y) = r.centre(r.deleteKey())
        val f = GestureRig.Finger(0, x, y)
        r.send(0, 0, MotionEvent.ACTION_DOWN, listOf(f))
        f.x = x - 0.4f * w
        r.send(0, 20, MotionEvent.ACTION_MOVE, listOf(f))
        f.x = x - 4f * w // the finger jumps as it leaves the glass
        r.send(0, 30, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(listOf("delete", "slideStart", "slideCancel"), r.events.log)
    }

    /** Changed deliberately after 0.1.7 (it was "theStepIsHalfAKeyWidth"): one key crossed per word, the first 0.65 of one past the slop. */
    @Test
    fun theStepIsOneKeyCrossed() {
        val r = rig()
        val w = r.keyWidth()
        assertEquals(1f, DeleteSlide.STEP_KEYS)
        assertEquals(0.65f, DeleteSlide.FIRST_STEPS)
        // the slop, 0.65 of a step for the first word, then 2.5 more steps: three words
        r.slide(steps(0f, -(r.keyHeight * 0.3f + 0.65f * w + 2.5f * w)))
        assertEquals(3, r.events.slideUnits.last(), "${r.events.slideUnits}")
        // and 1.5 more steps: two
        val two = rig()
        two.slide(steps(0f, -(two.keyHeight * 0.3f + 0.65f * w + 1.5f * w)))
        assertEquals(2, two.events.slideUnits.last(), "${two.events.slideUnits}")
    }
}
