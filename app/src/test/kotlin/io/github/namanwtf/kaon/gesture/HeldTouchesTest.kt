package io.github.namanwtf.kaon.gesture

import android.os.Looper
import android.view.MotionEvent
import io.github.namanwtf.kaon.keyboard.KeyType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The keyboard view's side of a field that ends with a finger down ([io.github.namanwtf.kaon.keyboard.KeyboardView.holdTouches]):
 * a swiped word is ended at once and never decoded from its second half, and nothing a timer does (the language key's
 * picker) happens while there is no field; a kept press gets its timer back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HeldTouchesTest {
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun aSwipeUnderWayWhenTheFieldEndsIsEndedAndTypesNothing() {
        val r = GestureRig(swipeTyping = true)
        r.events.swipeWordFound = true
        val (x0, y) = r.centre(r.indexOfLetter("q"))
        val (x1, _) = r.centre(r.indexOfLetter("p"))
        val f = GestureRig.Finger(0, x0, y)
        val t0 = 50_000L
        r.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        for (s in 1..20) {
            f.x = x0 + (x1 - x0) * s / 40
            r.send(t0, t0 + s * 12L, MotionEvent.ACTION_MOVE, listOf(f))
        }
        assertTrue(r.events.strokePoints > 0, "the stroke was being collected")
        r.view.holdTouches()
        r.view.keepHeldTouches() // even for the same field: the stroke's first half went with the old one
        for (s in 21..40) {
            f.x = x0 + (x1 - x0) * s / 40
            r.send(t0, t0 + s * 12L, MotionEvent.ACTION_MOVE, listOf(f))
        }
        r.send(t0, t0 + 500, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(0, r.events.strokeEnds, "the stroke is never decoded")
        assertTrue(r.events.strokeCancels > 0, "the stroke was abandoned")
        assertEquals(emptyList(), r.events.texts, "and no key is typed for it")
    }

    @Test
    fun theLanguageKeysPickerWaitsWhileTheFieldIsAwayAndComesWhenItIsKept() {
        val r = GestureRig(swipeTyping = false, attach = true)
        val globe = r.indexOfType(KeyType.LANGUAGE_SWITCH)
        assertTrue(globe >= 0, "a language key on the page")
        val (x, y) = r.centre(globe)
        val f = GestureRig.Finger(0, x, y)
        val t0 = 50_000L
        r.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        r.view.holdTouches()
        idleFor(r.view.longPressDelayMs + 200)
        assertEquals(false, "picker" in r.events.log, "no picker while there is no field: ${r.events.log}")
        r.view.keepHeldTouches()
        idleFor(50)
        assertTrue("picker" in r.events.log, "the long press comes once the field is back: ${r.events.log}")
    }

    @Test
    fun aLongPressTheFingerAlreadyCancelledByMovingDoesNotComeBackWhenTheFieldIsKept() {
        val r = GestureRig(swipeTyping = false, attach = true)
        val a = r.indexOfLetter("a")
        assertTrue(a >= 0 && r.layout.keys[a].popups.isNotEmpty(), "an 'a' with a popup on the page")
        val (x, y) = r.centre(a)
        val f = GestureRig.Finger(0, x, y)
        val t0 = 50_000L
        r.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        // slowly down past the long press's slop and back: the popup is not coming any more
        for (s in 1..8) {
            f.y = y + r.keyHeight * 0.1f * s
            r.send(t0, t0 + s * 100L, MotionEvent.ACTION_MOVE, listOf(f))
        }
        for (s in 7 downTo 0) {
            f.y = y + r.keyHeight * 0.1f * s
            r.send(t0, t0 + (16 - s) * 100L, MotionEvent.ACTION_MOVE, listOf(f))
        }
        r.view.holdTouches()
        r.view.keepHeldTouches()
        idleFor(r.view.longPressDelayMs + 200)
        r.send(t0, t0 + 3_000L, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(listOf("a"), r.events.texts, "the plain key, never a popup's character: ${r.events.log}")
    }
}
