package io.github.namanwtf.kaon.gesture

import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.keyboard.ShiftStateMachine
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The word above the finger while swiping ("Show the word as you swipe") and the shift state a swipe hands to its host. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SwipePreviewViewTest {

    @Test
    fun theWordIsShownOnlyWhileASwipeIsUnderWayAndGoesWhenTheFingerLifts() {
        val r = GestureRig(swipeTyping = true)
        r.events.swipeWordFound = true
        val seen = ArrayList<String?>()
        r.events.onPoint = {
            r.view.showSwipePreview("hello")
            seen += r.view.swipePreviewWord
        }
        r.dragFrom(r.indexOfLetter("g"), -3f, 0f, durationMs = 500)
        assertTrue("hello" in seen, "shown while swiping: $seen")
        assertNull(seen.first(), "not before the touch is a swipe")
        assertNull(r.view.swipePreviewWord, "gone when the finger lifts")
        assertEquals(listOf("swipeWord"), r.events.log)
    }

    @Test
    fun aWordThatArrivesWithNoSwipeUnderWayIsNotShown() {
        val r = GestureRig(swipeTyping = true)
        r.view.showSwipePreview("late")
        assertNull(r.view.swipePreviewWord)
    }

    @Test
    fun theWordCanBeChangedAndHiddenWhileSwiping() {
        val r = GestureRig(swipeTyping = true)
        val seen = ArrayList<String?>()
        var n = 0
        r.events.onPoint = {
            n++
            r.view.showSwipePreview(if (n % 2 == 0) "where" else null)
            seen += r.view.swipePreviewWord
        }
        r.dragFrom(r.indexOfLetter("g"), -3f, 0f, durationMs = 500)
        assertTrue("where" in seen)
        assertTrue(seen.indexOfLast { it == null } > seen.indexOf("where"), "null hides it: $seen")
    }

    @Test
    fun aSwipeTellsItsHostWhetherCapsLockIsOn() {
        val r = GestureRig(swipeTyping = true)
        r.dragFrom(r.indexOfLetter("g"), -3f, 0f, durationMs = 400)
        assertEquals(false to false, assertNotNull(r.events.strokeShift))
        lockCaps(r.view)
        assertEquals(ShiftState.LOCKED, r.view.shiftState)
        r.dragFrom(r.indexOfLetter("g"), -3f, 0f, durationMs = 400)
        assertEquals(true to true, r.events.strokeShift)
        assertEquals(true to true, r.events.strokeEndShift)
    }

    private fun lockCaps(view: KeyboardView) {
        val f = KeyboardView::class.java.getDeclaredField("shift").apply { isAccessible = true }
        val machine = f.get(view) as ShiftStateMachine
        machine.onShiftDown(); machine.onShiftUp(1_000)
        machine.onShiftDown(); machine.onShiftUp(1_100)
    }
}
