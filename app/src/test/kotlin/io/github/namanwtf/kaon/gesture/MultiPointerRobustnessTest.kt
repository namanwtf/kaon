package io.github.namanwtf.kaon.gesture

import android.view.MotionEvent
import io.github.namanwtf.kaon.keyboard.KeyType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Overlapping fingers type as taps, never start a phantom gesture; nothing animates when nothing is happening. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
open class MultiPointerRobustnessTest {
    /** The gesture switches the suite runs with (see [MultiPointerShippedDefaultsTest] for the ones a new user has). */
    protected open val config: GestureConfig = GestureRig.ALL_ON

    private fun rig() = GestureRig(swipeTyping = false, config = config)

    @Test fun overlappingFingersOnDifferentKeysTypeBothKeys() {
        val r = rig()
        r.rollingTap(r.indexOfLetter("a"), r.indexOfLetter("s"))
        assertEquals(listOf("text:a", "text:s"), r.events.log)
        assertNull(r.view.flickCueWord)
    }

    @Test fun aSpacePressRollingIntoTheNextLetterTypesIt() {
        // fast two-thumb typing: the space press slides about a key while the next letter lands
        val r = rig()
        val space = r.indexOfType(KeyType.SPACE)
        r.dragWithSecondFinger(space, -1.2f, 0f, durationMs = 160, second = r.indexOfLetter("t"), secondDownMs = 90)
        assertTrue("text:t" in r.events.log, "the second finger typed its key: ${r.events.log}")
        assertTrue("trackSelect" !in r.events.log, r.events.log.toString())
    }

    @Test fun aSecondFingerDuringAQuickSpaceBarDragStartsNoPhantomGesture() {
        val r = rig()
        val space = r.indexOfType(KeyType.SPACE)
        // finger one begins a quick drag along the space bar; finger two lands on a letter 40 ms in
        r.dragWithSecondFinger(space, 1.4f, 0f, durationMs = 110, second = r.indexOfLetter("a"), secondDownMs = 40)
        assertTrue(r.events.log.none { it.startsWith("space") && it != "space" }, r.events.log.toString())
        assertTrue("text:a" in r.events.log, "the second finger typed its key: ${r.events.log}")
    }

    @Test fun aSecondFingerDuringAFlickDoesNotInsertAWordOrShowACue() {
        val r = rig()
        r.view.setFlickWords(listOf(FlickWord("e", "Please")))
        r.view.settleHintsForTest()
        r.dragWithSecondFinger(r.indexOfLetter("e"), 0f, -1.2f, durationMs = 110, second = r.indexOfLetter("a"), secondDownMs = 30)
        assertTrue(r.events.log.none { it.startsWith("word:") }, r.events.log.toString())
        assertNull(r.view.flickCueWord)
    }

    @Test fun aSecondFingerDuringAFlickDownIsAbortedAsBefore() {
        // only a flick up that is already clear is kept when a second finger lands; a down stroke still waiting is aborted
        val r = GestureRig(swipeTyping = true, config = config)
        r.dragWithSecondFinger(r.indexOfLetter("g"), 0f, 1.2f, durationMs = 110, second = r.indexOfLetter("a"), secondDownMs = 30)
        assertTrue(r.events.log.none { it.startsWith("symbol:") || it.startsWith("word:") }, r.events.log.toString())
        assertTrue("text:a" in r.events.log, "the second finger typed its key: ${r.events.log}")
    }

    @Test fun aSecondFingerDuringADeleteSwipeDeletesNothing() {
        val r = GestureRig(swipeTyping = false, config = config)
        r.dragWithSecondFinger(r.indexOfLetter("g"), -1.5f, 0f, durationMs = 110, second = r.indexOfLetter("a"), secondDownMs = 30)
        assertTrue(r.events.log.none { it.startsWith("deleteWord") }, r.events.log.toString())
    }

    @Test fun aCancelLeavesNoCueNoPressAndNoRunningAnimation() {
        val r = GestureRig(swipeTyping = false, config = config, attach = true)
        r.view.setFlickWords(listOf(FlickWord("e", "Please")))
        r.view.settleHintsForTest()
        val (x, y) = r.centre(r.indexOfLetter("e"))
        val f = GestureRig.Finger(0, x, y)
        r.send(1000, 1000, MotionEvent.ACTION_DOWN, listOf(f))
        f.y -= 1.2f * r.keyHeight
        r.send(1000, 1100, MotionEvent.ACTION_MOVE, listOf(f))
        assertEquals("Please", r.view.flickCueWord)
        r.send(1000, 1120, MotionEvent.ACTION_CANCEL, listOf(f))
        assertNull(r.view.flickCueWord)
        assertTrue(r.events.log.isEmpty(), "a cancelled touch types nothing: ${r.events.log}")
    }

    @Test fun nothingAnimatesAtRest() {
        val r = GestureRig(swipeTyping = false, config = config, attach = true)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        r.view.setFlickWords(listOf(FlickWord("e", "Please")))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        assertFalse(r.view.isAnimating, "hints faded in and the frame loop stopped")
        r.view.setSpaceBar("English", "", "")
        r.view.setSpaceBar("Deutsch", "", "")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        assertFalse(r.view.isAnimating, "a label change never starts an animation")
    }
}
