package io.github.namanwtf.kaon.ui

import io.github.namanwtf.kaon.ui.state.GestureKind
import io.github.namanwtf.kaon.ui.state.GestureMotion
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GestureMotionTest {
    private val samples = (0..200).map { it / 200f }

    @Test
    fun everyFrameStaysInsideTheDrawingArea() {
        for (kind in GestureKind.entries) for (t in samples) {
            val f = GestureMotion.frame(kind, t)
            assertTrue(f.fingerX in 0f..1f, "$kind t=$t x=${f.fingerX}")
            assertTrue(f.fingerY in 0f..1f, "$kind t=$t y=${f.fingerY}")
            assertTrue(f.touch in 0f..1f, "$kind t=$t touch=${f.touch}")
            assertTrue(f.effect in 0f..1f, "$kind t=$t effect=${f.effect}")
        }
    }

    @Test
    fun theLoopStartsAndEndsAtRest() {
        for (kind in GestureKind.entries) {
            val start = GestureMotion.frame(kind, 0f)
            val end = GestureMotion.frame(kind, 1f)
            assertEquals(0f, start.touch, "$kind starts without touch")
            assertEquals(0f, start.effect, 1e-6f, "$kind starts without effect")
            assertEquals(start, end, "$kind: t=1 is t=0")
            val nearEnd = GestureMotion.frame(kind, 0.999f)
            assertEquals(0f, nearEnd.touch, 1e-6f, "$kind ends without touch")
        }
    }

    @Test
    fun theFingerMovesInTheDirectionOfTheGesture() {
        fun at(kind: GestureKind, t: Float) = GestureMotion.frame(kind, t)
        assertTrue(at(GestureKind.FLICK_UP, 0.45f).fingerY < at(GestureKind.FLICK_UP, 0.15f).fingerY, "flick goes up")
        assertTrue(at(GestureKind.SWIPE_LEFT_DELETE, 0.6f).fingerX < at(GestureKind.SWIPE_LEFT_DELETE, 0.2f).fingerX, "swipe goes left")
        assertTrue(at(GestureKind.SWIPE_DOWN_SYMBOLS, 0.5f).fingerY > at(GestureKind.SWIPE_DOWN_SYMBOLS, 0.2f).fingerY, "swipe goes down")
        assertTrue(at(GestureKind.TRACKPAD, 0.5f).fingerX > at(GestureKind.TRACKPAD, 0.2f).fingerX, "trackpad slides right")
    }

    @Test
    fun theEffectBuildsUpWhileTheFingerMoves() {
        assertTrue(GestureMotion.frame(GestureKind.SWIPE_LEFT_DELETE, 0.6f).effect > 0.9f)
        assertTrue(GestureMotion.frame(GestureKind.SWIPE_DOWN_SYMBOLS, 0.6f).effect > 0.9f)
        assertTrue(GestureMotion.frame(GestureKind.FLICK_UP, 0.6f).effect > 0.9f)
        assertEquals(1f, GestureMotion.frame(GestureKind.SWIPE_TYPING, 0.7f).effect, 1e-6f)
    }

    @Test
    fun timeWrapsAround() {
        for (kind in GestureKind.entries) {
            val a = GestureMotion.frame(kind, 0.3f)
            val b = GestureMotion.frame(kind, 1.3f)
            val c = GestureMotion.frame(kind, 4.3f)
            assertEquals(a.fingerX, b.fingerX, 1e-4f, "$kind")
            assertEquals(a.fingerY, c.fingerY, 1e-4f, "$kind")
            assertEquals(a.effect, c.effect, 1e-4f, "$kind")
        }
    }

    @Test
    fun theFingerIsContinuousFrameToFrame() {
        for (kind in GestureKind.entries) {
            var prev = GestureMotion.frame(kind, 0f)
            for (i in 1..400) {
                val f = GestureMotion.frame(kind, i / 400f)
                // while the finger is off the glass it is invisible, so it may jump back to its start
                if (f.touch > 0f || prev.touch > 0f) {
                    assertTrue(abs(f.fingerX - prev.fingerX) < 0.05f, "$kind jumps in x at $i")
                    assertTrue(abs(f.fingerY - prev.fingerY) < 0.05f, "$kind jumps in y at $i")
                }
                prev = f
            }
        }
    }

    @Test
    fun alongWalksThePolylineByLength() {
        val pts = listOf(0f to 0f, 1f to 0f, 1f to 1f)
        assertEquals(0f to 0f, GestureMotion.along(pts, 0f))
        assertEquals(1f to 0f, GestureMotion.along(pts, 0.5f))
        val (x, y) = GestureMotion.along(pts, 0.75f)
        assertEquals(1f, x, 1e-6f)
        assertEquals(0.5f, y, 1e-6f)
        assertEquals(1f to 1f, GestureMotion.along(pts, 1f))
        assertEquals(1f to 1f, GestureMotion.along(pts, 3f))
    }

    @Test
    fun theSwipePathTouchesLettersOnTheKeyboardRows() {
        val rows = setOf(GestureMotion.ROW1_Y, GestureMotion.ROW2_Y, GestureMotion.ROW3_Y)
        assertTrue(GestureMotion.SWIPE_PATH.all { it.second in rows })
    }
}
