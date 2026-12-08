package io.github.namanwtf.kaon.gesture

import android.view.MotionEvent
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.keyboard.ShiftState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What you see is what you get: a flick up inserts exactly the word shown on the key it started on, never one that is not
 * (yet) on screen, and the cue shows the same word while the finger is down.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlickWordAndCueTest {
    private fun rig(swipe: Boolean = false) = GestureRig(swipeTyping = swipe, config = GestureRig.ALL_ON.copy(swipeLeftDelete = false))

    private fun GestureRig.words(vararg w: Pair<String, String>) = view.setFlickWords(w.map { FlickWord(it.first, it.second) })
    private fun GestureRig.settle() = view.settleHintsForTest()
    private fun GestureRig.flickE() = dragFrom(indexOfLetter("e"), 0f, -1.2f, durationMs = 100)

    @Test fun aFlickInsertsExactlyTheWordShownOnTheKey() {
        for (swipe in listOf(false, true)) {
            val r = rig(swipe)
            r.words("e" to "Please", "r" to "Right")
            r.settle()
            assertEquals("Please", r.view.flickHintShown(r.indexOfLetter("e")))
            r.flickE()
            assertEquals(listOf("word:Please"), r.events.log, "swipe typing $swipe")
        }
    }

    @Test fun aWordThatIsNotDrawnYetIsInsertedAtOnceAsItAlwaysWas() {
        val r = rig()
        r.words("e" to "Please") // not settled: nothing is on screen yet, the cue shows the word while the finger is down
        assertEquals("Please", r.view.flickWordFor(r.indexOfLetter("e")))
        r.flickE()
        assertEquals(listOf("word:Please"), r.events.log)
    }

    @Test fun afterTypingALetterTheOldWordIsNotInsertedUnderTheNewOne() {
        val r = rig()
        r.words("e" to "Please")
        r.settle()
        r.words("e" to "Pleasant") // the text changed: the new word is wanted, the old one is still drawn in full
        assertNull(r.view.flickWordFor(r.indexOfLetter("e")), "the word on screen is not the one on offer")
        r.flickE()
        assertEquals(listOf("text:e"), r.events.log)
        r.settle()
        assertEquals("Pleasant", r.view.flickWordFor(r.indexOfLetter("e")))
        r.flickE()
        assertEquals("word:Pleasant", r.events.log.last())
    }

    @Test fun aLayerSwitchNeverLeavesAWordOnAnotherKey() {
        val r = rig()
        r.words("e" to "Please")
        r.settle()
        r.showLayer(io.github.namanwtf.kaon.keyboard.LayerKind.SYMBOLS1)
        val keys = r.view.currentLayout!!.keys.size
        for (i in 0 until keys) assertNull(r.view.flickWordFor(i), "no word on the symbols page, key $i")
        r.showLayer(io.github.namanwtf.kaon.keyboard.LayerKind.LETTERS)
        assertNull(r.view.flickHintShown(r.indexOfLetter("e")), "the letters page starts with nothing drawn")
        r.words("e" to "Please")
        r.settle()
        assertEquals("Please", r.view.flickWordFor(r.indexOfLetter("e")))
        assertEquals("Please", r.view.flickHintShown(r.indexOfLetter("e")))
    }

    @Test fun shiftChangesBothTheShownAndTheInsertedWordTheSameWay() {
        val r = rig()
        r.words("e" to "please")
        r.settle()
        val e = r.indexOfLetter("e")
        for ((advice, state) in listOf(AutoShift.NONE to ShiftState.OFF, AutoShift.ONCE to ShiftState.ONCE, AutoShift.LOCK to ShiftState.LOCKED)) {
            r.view.resetShift()
            r.view.applyAutoShift(advice)
            val shown = r.view.flickHintShownFor(e, state)
            r.events.log.clear()
            r.flickE()
            assertEquals(listOf("word:$shown"), r.events.log, "shift $state")
        }
        assertEquals("PLEASE", r.view.flickHintShownFor(e, ShiftState.LOCKED))
    }

    @Test fun withTheHintsSwitchedOffTheWordIsStillInsertedAndTheCueShowsIt() {
        val r = rig()
        r.view.flickHintsVisible = false
        r.words("e" to "Please")
        r.flickE()
        assertEquals(listOf("word:Please"), r.events.log)
    }

    @Test fun aKeyWithoutAWordJustTypes() {
        val r = rig()
        r.words("e" to "Please")
        r.settle()
        r.dragFrom(r.indexOfLetter("q"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("text:q"), r.events.log)
    }

    @Test fun theWordOfTheKeyTheTouchStartedOnIsInsertedEvenIfTheFingerEndsOnANeighbour() {
        val r = rig()
        r.words("e" to "Please", "r" to "Right")
        r.settle()
        // from e up and a little to the right, 30 degrees: ends above r
        r.dragFrom(r.indexOfLetter("e"), 0.6f * 1.2f, -1.2f, durationMs = 100)
        assertEquals(listOf("word:Please"), r.events.log)
    }

    // ---- the cue ----

    private fun GestureRig.hold(index: Int, dyHeights: Float, ms: Long = 100): GestureRig.Finger {
        val (x, y) = centre(index)
        val f = GestureRig.Finger(0, x, y)
        val t0 = 50_000L
        send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        val steps = (ms / 10).toInt()
        for (s in 1..steps) {
            f.y = y + dyHeights * keyHeight * s / steps
            send(t0, t0 + s * ms / steps, MotionEvent.ACTION_MOVE, listOf(f))
        }
        lastDown = t0
        lastTime = t0 + ms
        return f
    }

    private var lastDown = 0L
    private var lastTime = 0L

    @Test fun whileTheFingerIsDownTheWordRisesAndSlidingBackTakesItBack() {
        val r = rig()
        r.words("e" to "Please")
        r.settle()
        val e = r.indexOfLetter("e")
        val f = r.hold(e, -1.2f)
        assertEquals("Please", r.view.flickCueWord, "the cue shows what a lift would insert")
        assertEquals(e, r.view.flickCueKey)
        // slide back to where it started
        val y0 = f.y + 1.2f * r.keyHeight
        f.y = y0 - 0.1f * r.keyHeight
        r.send(lastDown, lastTime + 40, MotionEvent.ACTION_MOVE, listOf(f))
        assertNull(r.view.flickCueWord, "back near the key: no cue")
        r.send(lastDown, lastTime + 60, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(listOf("text:e"), r.events.log, "a lift after sliding back is a plain press of the key")
    }

    @Test fun aWordThatCannotBeDrawnOnTheKeyStillShowsInTheCueAndIsInserted() {
        val r = rig()
        r.view.heightPercent = 35
        r.view.setRowBoost(0.5f)
        r.layoutView()
        r.words("e" to "Please")
        r.settle()
        val e = r.indexOfLetter("e")
        val letter = android.graphics.RectF(); val digit = android.graphics.RectF(); val hint = android.graphics.RectF()
        assertTrue(r.view.keyTextBounds(e, ShiftState.OFF, letter, digit, hint))
        assertTrue(hint.isEmpty, "the keys are too short for a readable word: it is not drawn on the key")
        val f = r.hold(e, -1.2f)
        assertEquals("Please", r.view.flickCueWord, "the cue bubble above the finger shows the word instead")
        r.send(lastDown, lastTime + 100, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(listOf("word:Please"), r.events.log)
    }

    @Test fun theCueRisesExceptOnTheLighterKeyboard() {
        for (light in listOf(false, true)) {
            val r = rig()
            r.view.lightMode = light
            r.words("e" to "Please")
            r.settle()
            val f = r.hold(r.indexOfLetter("e"), -1.2f)
            assertEquals("Please", r.view.flickCueWord, "light $light")
            assertEquals(!light, r.view.flickCueRising, "the lighter keyboard shows the cue where it ends, at once")
            r.send(lastDown, lastTime + 40, MotionEvent.ACTION_UP, listOf(f))
            assertEquals(listOf("word:Please"), r.events.log, "and the flick works the same")
        }
    }

    @Test fun theCueGoesWhenTheStrokeTurnsSlow() {
        val r = rig()
        r.words("e" to "Please")
        r.settle()
        val f = r.hold(r.indexOfLetter("e"), -0.45f, ms = 60)
        assertNull(r.view.flickCueWord, "not far enough yet")
        // keep dragging up slowly: 700 ms in total is no flick
        val steps = 20
        for (s in 1..steps) {
            f.y -= 0.03f * r.keyHeight
            r.send(lastDown, lastTime + s * 35L, MotionEvent.ACTION_MOVE, listOf(f))
        }
        assertNull(r.view.flickCueWord)
        r.send(lastDown, lastTime + 800, MotionEvent.ACTION_UP, listOf(f))
        assertTrue(r.events.log.none { it.startsWith("word:") }, r.events.log.toString())
    }

    @Test fun aFingerThatRestsOnTheCueAndLiftsInsertsTheWord() {
        val r = rig()
        r.words("e" to "Please")
        r.settle()
        val f = r.hold(r.indexOfLetter("e"), -1.2f)
        assertEquals("Please", r.view.flickCueWord)
        r.send(lastDown, lastTime + 600, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(listOf("word:Please"), r.events.log)
        assertNull(r.view.flickCueWord, "the cue is gone after the lift")
    }

    @Test fun noCueWhenFlickUpIsOffOrTheKeyHasNoWord() {
        val r = GestureRig(swipeTyping = false, config = GestureRig.ALL_ON.copy(flickUp = false))
        r.words("e" to "Please")
        r.settle()
        r.hold(r.indexOfLetter("e"), -1.2f)
        assertNull(r.view.flickCueWord)
        val r2 = rig()
        r2.words("e" to "Please")
        r2.settle()
        r2.hold(r2.indexOfLetter("q"), -1.2f)
        assertNull(r2.view.flickCueWord)
    }

    // ---- the cue follows what a lift would do ----

    @Test fun theCueFollowsTheWordWhenThePredictionsChangeUnderTheFinger() {
        val r = rig()
        val e = r.indexOfLetter("e")
        r.words("e" to "Please")
        r.settle()
        r.hold(e, -1.2f)
        assertEquals("Please", r.view.flickCueWord)
        r.words("e" to "Pleasant")
        assertNull(r.view.flickCueWord, "the old word is still the one drawn: nothing is on offer for a moment")
        r.settle()
        assertEquals("Pleasant", r.view.flickCueWord, "the cue is back with the new word")
        r.words()
        r.settle()
        assertNull(r.view.flickCueWord, "no word any more: no cue")
    }

    @Test fun aLiftAfterTheWordWasWithdrawnTypesTheKey() {
        val r = rig()
        val e = r.indexOfLetter("e")
        r.words("e" to "Please")
        r.settle()
        val f = r.hold(e, -1.2f)
        r.words()
        r.settle()
        r.send(lastDown, lastTime + 50, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(listOf("text:e"), r.events.log)
    }

    @Test fun theCueEndsOnItsOwnWhenTheFingerRestsPastTheTimeLimit() {
        val r = GestureRig(swipeTyping = false, attach = true, config = GestureRig.ALL_ON.copy(swipeLeftDelete = false))
        r.words("e" to "Please")
        r.settle()
        val f = r.hold(r.indexOfLetter("e"), -1.2f)
        assertEquals("Please", r.view.flickCueWord)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        assertEquals("Please", r.view.flickCueWord, "still inside the 700 ms of a flick")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        assertNull(r.view.flickCueWord, "700 ms after touch-down a lift is no flick any more: the cue is gone without a move")
        r.send(lastDown, lastTime + 800, MotionEvent.ACTION_UP, listOf(f))
        assertEquals(listOf("text:e"), r.events.log, "and the lift types the key")
    }

    @Test fun aSecondFingerThatCommitsTheFlickTakesTheCueAway() {
        val r = rig()
        r.words("e" to "Please")
        r.settle()
        val f = r.hold(r.indexOfLetter("e"), -1.2f)
        assertEquals("Please", r.view.flickCueWord)
        val (ax, ay) = r.centre(r.indexOfLetter("a"))
        val g = GestureRig.Finger(1, ax, ay)
        r.send(lastDown, lastTime + 10, MotionEvent.ACTION_POINTER_DOWN, listOf(f, g), actionIndex = 1)
        assertNull(r.view.flickCueWord, "the second finger decided the first one's stroke")
        assertEquals(listOf("word:Please"), r.events.log, "a flick that was already clear stays a flick")
    }
}
