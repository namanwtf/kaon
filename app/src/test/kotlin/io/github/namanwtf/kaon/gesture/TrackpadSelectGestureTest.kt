package io.github.namanwtf.kaon.gesture

import android.view.MotionEvent
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.ShiftState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Selecting with the space-bar trackpad: a second finger during the drag, or shift held when the drag starts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackpadSelectGestureTest {

    private val selectOn = GestureRig.ALL_ON.copy(trackpadSelect = true)

    @Test
    fun aSecondFingerDuringATrackpadDragSelectsAndTypesNothing() {
        val r = GestureRig(config = selectOn)
        r.dragWithSecondFinger(r.indexOfType(KeyType.SPACE), -3f, 0f, durationMs = 600, second = r.indexOfLetter("a"), secondDownMs = 400)
        val log = r.events.log
        assertEquals("trackStart", log.first(), log.toString())
        assertEquals(1, log.count { it == "trackSelect" }, log.toString())
        assertTrue(log.indexOf("trackSelect") < log.indexOf("trackEnd"), log.toString())
        assertTrue(log.none { it.startsWith("text:") || it == "space" }, "nothing typed: $log")
        // the caret moves on after the second finger came down: those moves make the selection
        val afterSelect = log.drop(log.indexOf("trackSelect") + 1).count { it.startsWith("track:") }
        assertTrue(afterSelect > 0, log.toString())
    }

    @Test
    fun withTheSwitchOffTheSecondFingerTypesAsIn0113() {
        val r = GestureRig(config = GestureRig.ALL_ON)
        r.dragWithSecondFinger(r.indexOfType(KeyType.SPACE), -3f, 0f, durationMs = 600, second = r.indexOfLetter("a"), secondDownMs = 400)
        val log = r.events.log
        assertTrue("trackSelect" !in log, log.toString())
        assertTrue("trackStart" in log && "trackEnd" in log, log.toString())
        assertTrue(log.none { it == "space" }, log.toString())
        assertTrue("text:a" in log, "the second finger typed its letter: $log")
    }

    @Test
    fun aQuickSpaceDragDoesNotSelectAndTheSecondFingerTypes() {
        // with the shipped switches: a drag that has not lasted a moment nor moved the caret a few steps is fast typing
        val r = GestureRig(swipeTyping = false, config = GestureRig.SHIPPED)
        assertTrue(GestureRig.SHIPPED.trackpadSelect, "selecting is on for a new user")
        r.dragWithSecondFinger(r.indexOfType(KeyType.SPACE), 1.4f, 0f, durationMs = 110, second = r.indexOfLetter("a"), secondDownMs = 40)
        assertTrue("text:a" in r.events.log, r.events.log.toString())
        assertTrue("trackSelect" !in r.events.log, r.events.log.toString())
    }

    @Test
    fun aSloppySpaceRollTypesTheLetterWithSelectingOnAndOff() {
        for (config in listOf(selectOn, GestureRig.ALL_ON)) {
            val r = GestureRig(swipeTyping = false, config = config)
            r.dragWithSecondFinger(r.indexOfType(KeyType.SPACE), -1.2f, 0f, durationMs = 160, second = r.indexOfLetter("t"), secondDownMs = 90)
            assertTrue("text:t" in r.events.log, "${config.trackpadSelect}: ${r.events.log}")
        }
    }

    @Test
    fun inTheEmojiSearchASecondFingerTypes() {
        val r = GestureRig(config = selectOn)
        r.events.selectAllowed = false
        r.dragWithSecondFinger(r.indexOfType(KeyType.SPACE), -3f, 0f, durationMs = 600, second = r.indexOfLetter("a"), secondDownMs = 400)
        assertTrue("trackSelect" !in r.events.log, r.events.log.toString())
        assertTrue("text:a" in r.events.log, "not swallowed: ${r.events.log}")
    }

    @Test
    fun theSwitchOffAndOnGiveTheSameDragWithoutASecondFinger() {
        val on = GestureRig(config = selectOn)
        val off = GestureRig(config = GestureRig.ALL_ON)
        on.dragFrom(on.indexOfType(KeyType.SPACE), -3f, 0f, durationMs = 400)
        off.dragFrom(off.indexOfType(KeyType.SPACE), -3f, 0f, durationMs = 400)
        assertEquals(off.events.log, on.events.log)
    }

    @Test
    fun aSecondFingerOnALetterKeyWithoutATrackpadDragStillTypes() {
        val r = GestureRig(config = selectOn)
        r.rollingTap(r.indexOfLetter("a"), r.indexOfLetter("s"))
        assertEquals(listOf("text:a", "text:s"), r.events.log)
    }

    /** Finger 0 holds shift; finger 1 goes down on space and drags by [dxHeights]; finger 1 lifts, then shift. */
    private fun shiftAndSpace(r: GestureRig, dxHeights: Float, durationMs: Long) {
        val shift = r.centre(r.indexOfType(KeyType.SHIFT))
        val space = r.centre(r.indexOfType(KeyType.SPACE))
        val a = GestureRig.Finger(0, shift.first, shift.second)
        val b = GestureRig.Finger(1, space.first, space.second)
        val t0 = 50_000L
        r.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(a))
        r.send(t0, t0 + 60, MotionEvent.ACTION_POINTER_DOWN, listOf(a, b), actionIndex = 1)
        val steps = maxOf(1L, durationMs / 8).toInt()
        var t = t0 + 60
        for (s in 1..steps) {
            t = t0 + 60 + s * durationMs / steps
            b.x = space.first + dxHeights * r.keyHeight * s / steps
            r.send(t0, t, MotionEvent.ACTION_MOVE, listOf(a, b))
        }
        r.send(t0, t + 8, MotionEvent.ACTION_POINTER_UP, listOf(a, b), actionIndex = 1)
        r.send(t0, t + 60, MotionEvent.ACTION_UP, listOf(a))
    }

    @Test
    fun shiftHeldAndADragOnSpaceSelectsFromTheStart() {
        val r = GestureRig(config = selectOn)
        shiftAndSpace(r, dxHeights = 3f, durationMs = 400)
        val log = r.events.log
        assertTrue("trackStart" in log, log.toString())
        assertEquals(log.indexOf("trackStart") + 1, log.indexOf("trackSelect"), "selecting from the first move: $log")
        assertTrue(r.events.moves.sumOf { it.first } > 2, r.events.moves.toString())
        assertTrue(log.none { it.startsWith("text:") || it == "space" }, log.toString())
        assertEquals(ShiftState.OFF, r.view.shiftState, "a held shift is what it was before")
    }

    @Test
    fun shiftHeldAndATapOnSpaceStillTypesASpace() {
        val r = GestureRig(config = selectOn)
        shiftAndSpace(r, dxHeights = 0f, durationMs = 40)
        assertTrue("space" in r.events.log, r.events.log.toString())
        assertFalse(r.events.log.any { it.startsWith("track") }, r.events.log.toString())
    }

    @Test
    fun withTheSwitchOffShiftAndADragOnSpaceDoNotSelect() {
        val r = GestureRig(config = GestureRig.ALL_ON)
        shiftAndSpace(r, dxHeights = 3f, durationMs = 400)
        assertTrue("trackSelect" !in r.events.log, r.events.log.toString())
    }
}
