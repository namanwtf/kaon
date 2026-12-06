package io.github.namanwtf.kaon.gesture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The line that follows the finger during swipe typing, and the popup timer that a moving finger cancels. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SwipeTrailTest {

    private fun bitmapOf(r: GestureRig): Bitmap {
        val bmp = Bitmap.createBitmap(r.view.width, r.view.height, Bitmap.Config.ARGB_8888)
        r.view.draw(Canvas(bmp))
        return bmp
    }

    private fun differingPixels(a: Bitmap, b: Bitmap): Int {
        var n = 0
        for (y in 0 until a.height) for (x in 0 until a.width) if (a.getPixel(x, y) != b.getPixel(x, y)) n++
        return n
    }

    /** Finger one on g, then moves left in steps; stays down. Returns the last position. */
    private fun startSwipe(r: GestureRig, steps: Int): Pair<Float, Float> {
        val (x0, y0) = r.centre(r.indexOfLetter("g"))
        val f = GestureRig.Finger(0, x0, y0)
        val t0 = SystemClock.uptimeMillis()
        r.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        for (i in 1..steps) {
            f.x = x0 - i * 12f
            r.send(t0, t0 + i * 8L, MotionEvent.ACTION_MOVE, listOf(f))
        }
        return f.x to f.y
    }

    @Test
    fun noTrailBeforeTheStrokeIsASwipe() {
        val r = GestureRig(swipeTyping = true)
        startSwipe(r, steps = 2) // 24 px: still a tap that moved a little
        assertEquals(0, r.view.trailPoints)
    }

    @Test
    fun theTrailGrowsWhileASwipeIsInProgressAndIsDrawn() {
        val r = GestureRig(swipeTyping = true)
        val before = bitmapOf(r)
        startSwipe(r, steps = 14) // 168 px: well past the swipe slop
        assertTrue(r.view.trailPoints >= 6, "points: ${r.view.trailPoints}")
        assertTrue(differingPixels(before, bitmapOf(r)) > 200, "the line is on the canvas")
    }

    @Test
    fun theTrailHasAFixedSizeNoMatterHowLongTheStroke() {
        val r = GestureRig(swipeTyping = true)
        val f = GestureRig.Finger(0, 1000f, r.centre(r.indexOfLetter("g")).second)
        val t0 = SystemClock.uptimeMillis()
        r.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        for (i in 1..400) {
            f.x = if (i % 2 == 0) 100f else 900f // far more points than the trail keeps
            r.send(t0, t0 + i * 4L, MotionEvent.ACTION_MOVE, listOf(f))
        }
        assertTrue(r.view.trailPoints in 2..64, "points: ${r.view.trailPoints}")
    }

    @Test
    fun theTrailFadesAwayAfterTheFingerLiftsAndStopsTheAnimationLoop() {
        val r = GestureRig(swipeTyping = true, attach = true)
        r.events.swipeWordFound = true
        val (x, y) = startSwipe(r, steps = 14)
        val t = SystemClock.uptimeMillis()
        r.send(t, t + 8, MotionEvent.ACTION_UP, listOf(GestureRig.Finger(0, x, y)))
        assertTrue(r.view.trailPoints > 0, "the tail is still there at the lift")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(0, r.view.trailPoints, "gone after a fraction of a second")
    }

    @Test
    fun theTrailComesBackWhenTheFingerMovesAgainAfterALongPause() {
        val r = GestureRig(swipeTyping = true, attach = true)
        val (x0, y0) = r.centre(r.indexOfLetter("g"))
        val f = GestureRig.Finger(0, x0, y0)
        val t0 = SystemClock.uptimeMillis()
        r.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        for (i in 1..14) {
            f.x = x0 - i * 12f
            r.send(t0, t0 + i * 8L, MotionEvent.ACTION_MOVE, listOf(f))
        }
        assertTrue(r.view.trailPoints > 1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)) // the finger rests mid-swipe
        assertEquals(0, r.view.trailPoints, "the old tail has faded")
        for (i in 15..20) {
            f.x = x0 - i * 12f
            r.send(t0, t0 + 400L + i * 8L, MotionEvent.ACTION_MOVE, listOf(f))
        }
        assertTrue(r.view.trailPoints >= 2, "the trail follows the finger again: ${r.view.trailPoints}")
    }

    @Test
    fun aCancelledStrokeTakesTheTrailAwayAtOnce() {
        val r = GestureRig(swipeTyping = true)
        startSwipe(r, steps = 14)
        assertTrue(r.view.trailPoints > 0)
        val t = SystemClock.uptimeMillis()
        r.send(t, t + 10, MotionEvent.ACTION_CANCEL, listOf(GestureRig.Finger(0, 0f, 0f)))
        assertEquals(0, r.view.trailPoints)
    }

    @Test
    fun noTrailWithSwipeTypingOff() {
        val r = GestureRig(swipeTyping = false)
        startSwipe(r, steps = 14)
        assertEquals(0, r.view.trailPoints)
        assertFalse(r.events.strokeStarts > 0)
    }

    // ---- the long-press popup and a moving finger ----

    @Test
    fun aFingerThatMovesAwayFromAKeyWithAPopupDoesNotOpenIt() {
        val r = GestureRig(swipeTyping = true, attach = true)
        val e = r.indexOfLetter("e")
        val (x0, y0) = r.centre(e)
        val f = GestureRig.Finger(0, x0, y0)
        val t0 = SystemClock.uptimeMillis()
        r.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        f.x = x0 + 40f // past the long-press slop (32 px here), short of the swipe slop (48 px) and still on the key
        r.send(t0, t0 + 20, MotionEvent.ACTION_MOVE, listOf(f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        r.send(t0, t0 + 720, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(listOf("text:e"), r.events.log, "the plain key, not an entry of the popup")
    }

    @Test
    fun aFingerThatStaysPutStillOpensThePopup() {
        val r = GestureRig(swipeTyping = true, attach = true)
        val e = r.indexOfLetter("e")
        val (x0, y0) = r.centre(e)
        val f = GestureRig.Finger(0, x0, y0)
        val t0 = SystemClock.uptimeMillis()
        r.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        f.x = x0 + 4f // jitter
        r.send(t0, t0 + 20, MotionEvent.ACTION_MOVE, listOf(f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        r.send(t0, t0 + 720, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(1, r.events.texts.size)
        assertTrue(r.events.texts[0] != "e", "a popup entry was chosen: ${r.events.log}")
        assertTrue(r.events.texts[0] != "3", "an accent, not the key's digit: ${r.events.log}")
    }
}
