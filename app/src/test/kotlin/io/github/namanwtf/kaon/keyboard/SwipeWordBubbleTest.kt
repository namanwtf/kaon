package io.github.namanwtf.kaon.keyboard

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Where the word above the finger goes near the top of the window: pushed down to the top and kept above the finger while it
 * does not cover the fingertip, below the finger only when it would, and no flicker at the edge.
 * Lift 50 and text 20 make the pill 38 high.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SwipeWordBubbleTest {

    private val bubble = SwipeWordBubble().also { it.set("hello") }

    private fun at(y: Float, top: Float) = bubble.place(200f, y, 20f, null, 1f, 50f, 0f, 400f, top)

    @Test
    fun withRoomItSitsOneLiftAboveTheFinger() {
        at(y = 200f, top = 0f)
        assertFalse(bubble.below)
        assertEquals(150f, bubble.bounds.bottom)
    }

    @Test
    fun nearTheTopItIsPushedDownAndStaysAboveTheFinger() {
        // the top row with the strip above it: 20 of room is left between the pill and the finger
        at(y = 40f, top = -20f)
        assertFalse(bubble.below)
        assertEquals(-20f, bubble.bounds.top, "pushed down to the top of the window")
        assertTrue(bubble.bounds.bottom < 40f, "not on the finger")
    }

    @Test
    fun itGoesBelowOnlyWhenItWouldCoverTheFingertip() {
        at(y = 30f, top = 0f) // pushed down to the top, its bottom would be under the finger
        assertTrue(bubble.below)
        assertTrue(bubble.bounds.top > 30f, "below the finger")
    }

    @Test
    fun itDoesNotFlickerAtTheEdge() {
        at(y = 51f, top = 0f) // 13 of room: just enough to stay above
        assertFalse(bubble.below)
        at(y = 30f, top = 0f)
        assertTrue(bubble.below)
        at(y = 51f, top = 0f) // the same place again: it stays below until there is clearly room
        assertTrue(bubble.below)
        at(y = 49f, top = 0f)
        assertTrue(bubble.below)
        at(y = 60f, top = 0f) // 22 of room
        assertFalse(bubble.below)
    }

    @Test
    fun hidingForgetsThatItWasBelow() {
        at(y = 30f, top = 0f)
        assertTrue(bubble.below)
        bubble.set(null)
        assertFalse(bubble.below)
    }
}
