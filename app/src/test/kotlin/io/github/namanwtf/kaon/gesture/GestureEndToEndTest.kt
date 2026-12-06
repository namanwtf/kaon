package io.github.namanwtf.kaon.gesture

import android.os.Looper
import android.view.HapticFeedbackConstants
import io.github.namanwtf.kaon.keyboard.GestureHost
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.ShiftState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Every gesture from a finger on the real keyboard view to the call the owner receives, with the timings and distances
 * the end-to-end tests on a device use (see GestureTest in the instrumentation tests): a flick up of 1.2 key heights in
 * 100 ms, a swipe left of 1.5 in 120 ms, a swipe down of 1.2 in 100 ms, and the space bar dragged 3 and 1.5 key heights in 600 ms.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GestureEndToEndTest {

    private fun rig(
        swipeTyping: Boolean = true,
        config: GestureConfig = GestureRig.ALL_ON,
        attach: Boolean = false,
    ) = GestureRig(swipeTyping = swipeTyping, config = config, attach = attach).also {
        it.view.setFlickWords(listOf(FlickWord("g", "good"), FlickWord("t", "the"), FlickWord("e", "every")))
    }

    // ---- flick up ----

    @Test
    fun aFlickUpInsertsTheWordOnTheKeyAndTypesNothing() {
        val r = rig()
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("word:good"), r.events.log)
    }

    @Test
    fun aFlickUpEndsTheSwipeStrokeItStartedAsSwipeTyping() {
        val r = rig()
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertEquals(1, r.events.strokeStarts)
        assertEquals(0, r.events.strokeEnds, "the stroke is never decoded")
        assertEquals(1, r.events.strokeCancels)
    }

    @Test
    fun aFlickUpWithNoWordOnTheKeyPressesTheKeyItStartedOn() {
        val r = rig()
        r.dragFrom(r.indexOfLetter("h"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("text:h"), r.events.log, "not the key above, and not a swipe word")
        assertEquals(0, r.events.strokeEnds)
        assertEquals(1, r.events.strokeCancels)
    }

    @Test
    fun aFlickUpWithTheGestureOffIsNoGestureAndNoWord() {
        val r = rig(config = GestureRig.ALL_ON.copy(flickUp = false, hints = false))
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertTrue(r.events.gestures().isEmpty(), r.events.log.toString())
    }

    @Test
    fun aFlickUpWithoutSwipeTypingIsDecidedWhileTheFingerIsStillMoving() {
        val r = rig(swipeTyping = false)
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("word:good"), r.events.log)
        assertEquals(0, r.events.strokeStarts, "no stroke is collected when swipe typing is off")
    }

    @Test
    fun aFlickUpWithoutSwipeTypingAndWithoutAWordKeepsThePressOnItsKey() {
        val r = rig(swipeTyping = false)
        r.dragFrom(r.indexOfLetter("h"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("text:h"), r.events.log, "the press does not follow the finger onto the key above")
    }

    @Test
    fun withoutGesturesAFastVerticalSlideStillFollowsTheFingerLikeBefore() {
        val r = rig(swipeTyping = false, config = GestureConfig.OFF)
        r.dragFrom(r.indexOfLetter("h"), 0f, -1.2f, durationMs = 100)
        assertEquals(1, r.events.texts.size)
        assertTrue(r.events.texts.single() != "h", "types the key above, as the plain keyboard does: ${r.events.texts}")
    }

    @Test
    fun aFlickUpFollowsAOneShotShiftAndUsesItUp() {
        val r = rig()
        r.view.applyAutoShift(io.github.namanwtf.kaon.ime.AutoShift.ONCE)
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("word:Good"), r.events.log)
        assertEquals(ShiftState.OFF, r.view.shiftState)
    }

    @Test
    fun aFlickUpFollowsCapsLock() {
        val r = rig()
        r.view.applyAutoShift(io.github.namanwtf.kaon.ime.AutoShift.LOCK)
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("word:GOOD"), r.events.log)
        assertEquals(ShiftState.LOCKED, r.view.shiftState)
    }

    @Test
    fun aShortSlowOrSidewaysMovementIsNotAFlickUp() {
        val r = rig()
        val g = r.indexOfLetter("g")
        r.dragFrom(g, 0f, -0.2f, durationMs = 100) // a tap with a little jitter
        r.dragFrom(g, 0f, -1.2f, durationMs = 900) // a slow drift
        r.dragFrom(g, 1.0f, -0.9f, durationMs = 100) // diagonal
        assertTrue(r.events.gestures().none { it.startsWith("word:") }, r.events.log.toString())
    }

    // ---- swipe left ----

    @Test
    fun aSwipeLeftDeletesTheWord() {
        val r = rig()
        r.dragFrom(r.indexOfLetter("g"), -1.5f, 0f, durationMs = 120)
        assertEquals(listOf("deleteWord"), r.events.log)
        assertEquals(1, r.events.strokeCancels)
        assertEquals(0, r.events.strokeEnds)
    }

    @Test
    fun aSwipeLeftWithTheGestureOffTypesInsteadOfDeleting() {
        val r = rig(config = GestureRig.ALL_ON.copy(swipeLeftDelete = false))
        r.dragFrom(r.indexOfLetter("g"), -1.5f, 0f, durationMs = 120)
        assertTrue("deleteWord" !in r.events.log)
    }

    @Test
    fun aSwipeLeftFromAnyLetterAnywhereOnTheLetterArea() {
        val r = rig()
        for (letter in listOf("q", "p", "a", "l", "z", "m", "g")) r.dragFrom(r.indexOfLetter(letter), -1.5f, 0f, durationMs = 120)
        assertEquals(List(7) { "deleteWord" }, r.events.log, "from the edges too: the finger may leave the keyboard")
    }

    @Test
    fun aSwipeLeftWithoutSwipeTypingDeletesWhileTheFingerIsStillDown() {
        val r = rig(swipeTyping = false)
        r.dragFrom(r.indexOfLetter("g"), -1.5f, 0f, durationMs = 120)
        assertEquals(listOf("deleteWord"), r.events.log)
    }

    @Test
    fun aSwipeLeftFromThePunctuationAndSymbolKeysDeletesToo() {
        val r = rig()
        r.dragFrom(r.indexOfType(KeyType.COMMA), -1.5f, 0f, durationMs = 120)
        r.showLayer(LayerKind.SYMBOLS1)
        r.dragFrom(r.layout.keys.indexOfFirst { it.text == "5" }, -1.5f, 0f, durationMs = 120)
        assertEquals(listOf("deleteWord", "deleteWord"), r.events.log)
    }

    @Test
    fun aSwipeLeftFromTheKeysWithAMeaningOfTheirOwnIsJustAPress() {
        val r = rig(swipeTyping = false)
        r.dragFrom(r.indexOfType(KeyType.ENTER), -1.5f, 0f, durationMs = 120)
        r.dragFrom(r.indexOfType(KeyType.LANGUAGE_SWITCH), -1.5f, 0f, durationMs = 120)
        assertTrue("deleteWord" !in r.events.log)
        assertEquals(listOf("enter", "language"), r.events.log)
    }

    @Test
    fun aSwipeRightPutsTheWordBackOnlyWhenTheUserTurnedThatOn() {
        val off = rig(swipeTyping = false)
        off.dragFrom(off.indexOfLetter("g"), 1.5f, 0f, durationMs = 120)
        assertTrue("undoWord" !in off.events.log)
        val on = rig(swipeTyping = false, config = GestureRig.ALL_ON.copy(swipeRightUndo = true))
        on.dragFrom(on.indexOfLetter("g"), 1.5f, 0f, durationMs = 120)
        assertEquals(listOf("undoWord"), on.events.log)
    }

    @Test
    fun aSlideRightWithNothingToUndoIsAnOrdinarySlideToTheNextKey() {
        for (swipeTyping in listOf(false, true)) {
            val r = rig(swipeTyping = swipeTyping, config = GestureRig.ALL_ON.copy(swipeRightUndo = true))
            r.events.undoAvailable = false
            r.dragFrom(r.indexOfLetter("f"), 1.5f, 0f, durationMs = 120)
            assertEquals(listOf("text:g"), r.events.log, "swipe typing $swipeTyping: the key under the finger, nothing swallowed")
        }
    }

    @Test
    fun aSlideRightWithADeletedWordWaitingPutsItBack() {
        val r = rig(swipeTyping = false, config = GestureRig.ALL_ON.copy(swipeRightUndo = true))
        r.events.undoAvailable = true
        r.dragFrom(r.indexOfLetter("f"), 1.5f, 0f, durationMs = 120)
        assertEquals(listOf("undoWord"), r.events.log)
    }

    @Test
    fun theUndoStateIsReadAtEachTouch() {
        val r = rig(swipeTyping = false, config = GestureRig.ALL_ON.copy(swipeRightUndo = true))
        r.events.undoAvailable = false
        r.dragFrom(r.indexOfLetter("f"), 1.5f, 0f, durationMs = 120)
        r.events.undoAvailable = true
        r.dragFrom(r.indexOfLetter("f"), 1.5f, 0f, durationMs = 120)
        assertEquals(listOf("text:g", "undoWord"), r.events.log)
    }

    // ---- who wins: swipe typing or swipe left ----

    @Test
    fun aLongGlideAlongTheRowIsSwipeTypingNotADeleteWord() {
        val r = rig()
        val a = r.centre(r.indexOfLetter("l"))
        val b = r.centre(r.indexOfLetter("a"))
        val points = (0..24).map { (a.first + (b.first - a.first) * it / 24f) to a.second }
        r.path(points, stepMs = 12)
        assertTrue("deleteWord" !in r.events.log, r.events.log.toString())
        assertEquals(1, r.events.strokeEnds, "the stroke went to the swipe engine")
        assertEquals(0, r.events.strokeCancels)
    }

    @Test
    fun aSlowLeftwardDragIsSwipeTypingNotADeleteWord() {
        val r = rig()
        r.dragFrom(r.indexOfLetter("g"), -1.5f, 0f, durationMs = 700)
        assertTrue("deleteWord" !in r.events.log)
        assertEquals(1, r.events.strokeEnds)
    }

    @Test
    fun aFastGlideAcrossManyKeysIsSwipeTypingEvenThoughItIsFastAndStraight() {
        val r = rig()
        // from l to a and beyond: 9 keys of ~107 px, far more than the 2 key heights a flick may travel
        val from = r.centre(r.indexOfLetter("l"))
        r.drag(from.first, from.second, -(8 * 107f), 0f, durationMs = 160)
        assertTrue("deleteWord" !in r.events.log, r.events.log.toString())
        assertEquals(1, r.events.strokeEnds)
    }

    @Test
    fun aSwipeWordThatTheEngineFoundIsTypedAndNothingIsDeleted() {
        val r = rig()
        r.events.swipeWordFound = true
        val from = r.centre(r.indexOfLetter("l"))
        r.drag(from.first, from.second, -(8 * 107f), 0f, durationMs = 160)
        assertEquals(listOf("swipeWord"), r.events.log)
    }

    @Test
    fun aCurvedPathIsSwipeTypingEvenWhenShort() {
        val r = rig()
        val g = r.centre(r.indexOfLetter("g"))
        val h = r.keyHeight
        // an arc: left, then up, then right again: the finger ends away from its farthest point
        val points = listOf(
            g.first to g.second,
            g.first - 0.6f * h to g.second - 0.1f * h,
            g.first - 1.2f * h to g.second - 0.5f * h,
            g.first - 0.6f * h to g.second - 1.0f * h,
            g.first to g.second - 1.2f * h,
        )
        r.path(points, stepMs = 25)
        assertTrue(r.events.gestures().isEmpty(), r.events.log.toString())
    }

    @Test
    fun withSwipeTypingOffAFastHorizontalDragFromALetterIsASwipeLeftEvenWhenLong() {
        val r = rig(swipeTyping = false)
        val from = r.centre(r.indexOfLetter("l"))
        r.drag(from.first, from.second, -(8 * 107f), 0f, durationMs = 160)
        // nothing else can happen to this stroke, so it is decided as soon as it is fast and straight enough, once
        assertEquals(listOf("deleteWord"), r.events.log)
    }

    // ---- swipe down ----

    @Test
    fun aSwipeDownOnTheTopRowTypesItsDigit() {
        val r = rig()
        r.dragFrom(r.indexOfLetter("e"), 0f, 1.2f, durationMs = 100)
        assertEquals(listOf("symbol:3"), r.events.log)
        assertEquals(1, r.events.strokeCancels)
    }

    @Test
    fun aSwipeDownOnTheOtherRowsTypesTheSymbolAtTheSamePlaceOfTheSymbolsPage() {
        val r = rig()
        r.dragFrom(r.indexOfLetter("a"), 0f, 1.2f, durationMs = 100)
        r.dragFrom(r.indexOfLetter("s"), 0f, 1.2f, durationMs = 100)
        assertEquals(listOf("symbol:@", "symbol:#"), r.events.log)
    }

    @Test
    fun aSwipeDownOnThePageKeyShowsTheSymbolsPage() {
        val r = rig()
        r.events.onFlickLayerHook = { r.showLayer(it) } // the owner switches the page, from inside the callback
        r.dragFrom(r.indexOfType(KeyType.LAYER_SWITCH, LayerKind.SYMBOLS1), 0f, 1.2f, durationMs = 100)
        assertEquals(listOf("flickLayer:SYMBOLS1"), r.events.log)
        // the page is showing and works: a digit key types
        r.tap(r.layout.keys.indexOfFirst { it.text == "5" })
        assertEquals(listOf("flickLayer:SYMBOLS1", "text:5"), r.events.log)
    }

    @Test
    fun aSwipeDownWithTheGestureOffTypesAKeyAsBefore() {
        val r = rig(config = GestureRig.ALL_ON.copy(flickDown = false))
        r.dragFrom(r.indexOfLetter("e"), 0f, 1.2f, durationMs = 100)
        assertTrue(r.events.gestures().isEmpty())
        assertEquals(1, r.events.texts.size)
    }

    @Test
    fun aSwipeDownOnAPageKeyWithTheGestureOffStillSwitchesLikeATap() {
        val r = rig(config = GestureRig.ALL_ON.copy(flickDown = false))
        r.dragFrom(r.indexOfType(KeyType.LAYER_SWITCH, LayerKind.SYMBOLS1), 0f, 1.2f, durationMs = 100)
        assertEquals(listOf("layer:SYMBOLS1"), r.events.log)
    }

    // ---- the trackpad ----

    @Test
    fun draggingTheSpaceBarMovesTheCursorAndTypesNoSpace() {
        val r = rig()
        val space = r.indexOfType(KeyType.SPACE)
        r.dragFrom(space, -3f, 0f, durationMs = 600)
        val log = r.events.log
        assertEquals("trackStart", log.first())
        assertEquals("trackEnd", log.last())
        assertTrue(log.none { it == "space" })
        val total = r.events.moves.sumOf { it.first }
        assertTrue(total in -13..-7, "3 key heights at 0.35 per character is about 8 characters, a little more at speed: $total")
        assertTrue(r.events.moves.all { it.first <= 0 && it.second == 0 })
        r.events.moves.clear()
        r.dragFrom(space, 1.5f, 0f, durationMs = 600)
        assertTrue(r.events.moves.sumOf { it.first } in 1..5, r.events.moves.toString())
        assertEquals(0, r.events.log.count { it == "space" })
    }

    @Test
    fun draggingUpAndDownOnTheSpaceBarMovesLines() {
        val r = rig()
        r.dragFrom(r.indexOfType(KeyType.SPACE), 0f, -3.2f, durationMs = 500)
        assertTrue(r.events.moves.sumOf { it.second } <= -2, r.events.moves.toString())
        r.events.moves.clear()
        r.dragFrom(r.indexOfType(KeyType.SPACE), 0f, 3.2f, durationMs = 500)
        assertTrue(r.events.moves.sumOf { it.second } >= 2, r.events.moves.toString())
    }

    @Test
    fun aTapOnTheSpaceBarStillTypesASpaceEvenWithAWobble() {
        val r = rig()
        val space = r.indexOfType(KeyType.SPACE)
        r.tap(space)
        r.dragFrom(space, 0.15f, 0f, durationMs = 80)
        assertEquals(listOf("space", "space"), r.events.log)
    }

    @Test
    fun theTrackpadStartsOnlyOnceTheFingerHasTravelledFarEnough() {
        val r = rig()
        r.dragFrom(r.indexOfType(KeyType.SPACE), 0.4f, 0f, durationMs = 200)
        assertTrue(r.events.log.none { it.startsWith("track") })
    }

    @Test
    fun theTrackpadSwitchOffMakesTheSpaceBarJustAKeyAndSwipeLeftDeletes() {
        val r = rig(config = GestureRig.ALL_ON.copy(spaceTrackpad = false))
        val space = r.indexOfType(KeyType.SPACE)
        r.dragFrom(space, -3f, 0f, durationMs = 600)
        assertTrue(r.events.log.none { it.startsWith("track") }, r.events.log.toString())
        val fast = rig(swipeTyping = false, config = GestureRig.ALL_ON.copy(spaceTrackpad = false))
        fast.dragFrom(fast.indexOfType(KeyType.SPACE), -1.5f, 0f, durationMs = 120)
        assertEquals(listOf("deleteWord"), fast.events.log)
    }

    @Test
    fun theTrackpadTicksOnceForEveryMoveAndFollowsTheHapticsSwitch() {
        val on = rig()
        on.view.feedback.haptics = true
        on.dragFrom(on.indexOfType(KeyType.SPACE), -3f, 0f, durationMs = 600)
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, shadowOf(on.view).lastHapticFeedbackPerformed())

        val off = rig()
        off.view.feedback.haptics = false
        off.dragFrom(off.indexOfType(KeyType.SPACE), -3f, 0f, durationMs = 600)
        assertEquals(-1, shadowOf(off.view).lastHapticFeedbackPerformed(), "no haptic of any kind with haptics off")
        assertTrue(off.events.moves.isNotEmpty(), "the cursor still moves")
    }

    @Test
    fun aFingerHeldOnAKeyThenDraggedMovesTheCursorOnlyWhenTheUserTurnedThatOn() {
        val off = rig()
        off.dragFrom(off.indexOfLetter("g"), 1.5f, 0f, durationMs = 300, startDelayMs = 450)
        assertTrue(off.events.log.none { it.startsWith("track") })

        val on = rig(config = GestureRig.ALL_ON.copy(longPressTrackpad = true))
        on.dragFrom(on.indexOfLetter("g"), 1.5f, 0f, durationMs = 300, startDelayMs = 450)
        assertEquals("trackStart", on.events.log.first())
        assertEquals("trackEnd", on.events.log.last())
        assertTrue(on.events.texts.isEmpty(), "no letter was typed")
        assertEquals(1, on.events.strokeCancels, "and the swipe stroke was dropped")
        assertEquals(0, on.events.strokeEnds)
    }

    @Test
    fun aQuickDragFromALetterIsNeverTheLongPressTrackpad() {
        val on = rig(config = GestureRig.ALL_ON.copy(longPressTrackpad = true))
        on.dragFrom(on.indexOfLetter("g"), 1.5f, 0f, durationMs = 300)
        assertTrue(on.events.log.none { it.startsWith("track") })
    }

    // ---- nothing else is disturbed ----

    @Test
    fun plainTapsStillType() {
        val r = rig()
        for (l in listOf("t", "h", "e")) r.tap(r.indexOfLetter(l))
        assertEquals(listOf("text:t", "text:h", "text:e"), r.events.log)
    }

    @Test
    fun deleteStillTypesOnTheFirstTouchAndGestureDoesNotApplyToIt() {
        val r = rig()
        r.dragFrom(r.indexOfType(KeyType.DELETE), -1.5f, 0f, durationMs = 120)
        assertEquals(listOf("delete"), r.events.log)
    }

    @Test
    fun twoFingersTypingAtOnceStayPlainTyping() {
        val r = rig()
        r.rollingTap(r.indexOfLetter("t"), r.indexOfLetter("h"))
        assertEquals(listOf("text:t", "text:h"), r.events.log)
    }

    @Test
    fun aSecondFingerBeforeTheGestureIsDecidedEndsItAndBothKeysType() {
        val r = rig(swipeTyping = false)
        // a swipe left that would delete a word: the second finger goes down after 24 ms, before the distance is reached
        r.dragWithSecondFinger(r.indexOfLetter("g"), -1.5f, 0f, durationMs = 120, second = r.indexOfLetter("a"), secondDownMs = 24)
        assertTrue(r.events.log.none { it == "deleteWord" }, r.events.log.toString())
        // the first finger is plain typing again (it slides to the key it ends on, as without gestures)
        assertEquals(2, r.events.texts.size, "nothing is swallowed: ${r.events.log}")
        assertTrue("a" in r.events.texts, r.events.log.toString())
    }

    @Test
    fun aSecondFingerNeverStartsAGestureOfItsOwn() {
        val r = rig(swipeTyping = false)
        r.dragWithSecondFinger(r.indexOfLetter("g"), 0f, 0f, durationMs = 200, second = r.indexOfLetter("h"), secondDownMs = 40, secondHoldMs = 100)
        assertEquals(emptyList(), r.events.gestures())
    }

    @Test
    fun aTrackpadDragGoesOnWhenASecondFingerTouchesDown() {
        val r = rig()
        r.dragWithSecondFinger(r.indexOfType(KeyType.SPACE), -3f, 0f, durationMs = 600, second = r.indexOfLetter("a"), secondDownMs = 400)
        val log = r.events.log
        assertEquals("trackStart", log.first())
        assertTrue(r.events.moves.sumOf { it.first } < -5, "the caret kept moving: ${r.events.moves}")
        assertTrue("trackEnd" in log)
        assertTrue(log.none { it == "space" })
    }

    @Test
    fun aFlickThatWasDecidedBeforeASecondFingerStaysDecided() {
        val r = rig(swipeTyping = false)
        // swipe typing off: the flick up is decided as soon as it has gone far enough (about 40 ms); the second finger comes later
        r.dragWithSecondFinger(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100, second = r.indexOfLetter("a"), secondDownMs = 80, secondHoldMs = 8)
        assertEquals(1, r.events.log.count { it == "word:good" }, r.events.log.toString())
    }

    @Test
    fun holdingShiftAndDraggingNeverMovesTheCaretAndLeavesShiftAlone() {
        val r = rig(config = GestureRig.ALL_ON.copy(longPressTrackpad = true))
        val shift = r.indexOfType(KeyType.SHIFT)
        r.dragFrom(shift, 1.5f, 0f, durationMs = 300, startDelayMs = 600)
        assertTrue(r.events.log.none { it.startsWith("track") }, r.events.log.toString())
    }

    @Test
    fun enterAndTheLayerKeyAreNotHoldToMoveKeysEither() {
        val r = rig(config = GestureRig.ALL_ON.copy(longPressTrackpad = true))
        r.dragFrom(r.indexOfType(KeyType.ENTER), -1.5f, 0f, durationMs = 300, startDelayMs = 600)
        r.dragFrom(r.indexOfType(KeyType.LAYER_SWITCH, LayerKind.SYMBOLS1), 1.5f, 0f, durationMs = 300, startDelayMs = 600)
        assertTrue(r.events.log.none { it.startsWith("track") }, r.events.log.toString())
    }

    @Test
    fun aClaimedPressOfShiftReleasesTheHoldWithoutTogglingShift() {
        val r = rig()
        r.view.touchInterpreter = object : io.github.namanwtf.kaon.keyboard.TouchInterpreter {
            override fun onMove(sample: io.github.namanwtf.kaon.keyboard.TouchSample, host: GestureHost) =
                io.github.namanwtf.kaon.keyboard.TouchClaim.CLAIMED
        }
        r.dragFrom(r.indexOfType(KeyType.SHIFT), 1f, 0f, durationMs = 100)
        assertEquals(ShiftState.OFF, r.view.shiftState)
        r.view.touchInterpreter = io.github.namanwtf.kaon.keyboard.TapOnlyInterpreter
        r.tap(r.indexOfLetter("g"))
        assertEquals("g", r.events.texts.last(), "the next letter is lower case: shift is not stuck")
    }

    @Test
    fun theDeleteKeyOffersDeletePreviousWordToAssistiveTechnology() {
        val r = rig(attach = true)
        val del = r.indexOfType(KeyType.DELETE)
        val provider = r.view.accessibilityNodeProvider
        val node = assertNotNull(provider.createAccessibilityNodeInfo(del))
        assertTrue(node.actionList.any { it.id == io.github.namanwtf.kaon.keyboard.KeyboardView.ACTION_DELETE_WORD })
        assertTrue(provider.performAction(del, io.github.namanwtf.kaon.keyboard.KeyboardView.ACTION_DELETE_WORD, null))
        assertEquals(listOf("deleteWord"), r.events.log)
        val letter = assertNotNull(provider.createAccessibilityNodeInfo(r.indexOfLetter("g")))
        assertTrue(letter.actionList.none { it.id == io.github.namanwtf.kaon.keyboard.KeyboardView.ACTION_DELETE_WORD })
    }

    @Test
    fun theHintFadeGoesOnWhenTheViewIsAttachedAgain() {
        val r = rig(attach = true)
        val parent = r.view.parent as android.view.ViewGroup
        parent.removeView(r.view) // taken off the screen before the fade had run
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        val g = r.indexOfLetter("g")
        assertEquals(0f, r.view.flickHintLevel(g))
        parent.addView(r.view)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(1f, r.view.flickHintLevel(g))
    }

    @Test
    fun theLongPressPopupOfAKeyIsUnchangedByTheGestureInterpreter() {
        fun run(withGestures: Boolean): List<String> {
            val r = GestureRig(attach = true, config = if (withGestures) GestureRig.ALL_ON else GestureConfig.OFF)
            if (!withGestures) r.view.touchInterpreter = io.github.namanwtf.kaon.keyboard.TapOnlyInterpreter
            r.view.longPressDelayMs = 300
            val e = r.indexOfLetter("e")
            val (x, y) = r.centre(e)
            val down = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
            r.view.dispatchTouchEvent(down)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            val up = android.view.MotionEvent.obtain(0, 500, android.view.MotionEvent.ACTION_UP, x, y, 0)
            r.view.dispatchTouchEvent(up)
            return r.events.log.toList()
        }
        val with = run(true)
        assertTrue(with.isNotEmpty(), "the popup opened and a choice was typed")
        assertEquals(run(false), with)
    }

    @Test
    fun cancellingATouchMidGestureEndsTheTrackpadCleanly() {
        val r = rig()
        val (x, y) = r.centre(r.indexOfType(KeyType.SPACE))
        val h = r.keyHeight
        for ((i, dx) in listOf(0f, -0.3f * h, -0.8f * h, -1.2f * h).withIndex()) {
            val action = if (i == 0) android.view.MotionEvent.ACTION_DOWN else android.view.MotionEvent.ACTION_MOVE
            val e = android.view.MotionEvent.obtain(1000, 1000L + i * 20, action, x + dx, y, 0)
            r.view.dispatchTouchEvent(e)
        }
        r.view.dispatchTouchEvent(android.view.MotionEvent.obtain(1000, 1100, android.view.MotionEvent.ACTION_CANCEL, x, y, 0))
        assertEquals("trackStart", r.events.log.first())
        assertEquals("trackEnd", r.events.log.last())
        assertTrue(r.events.log.none { it == "space" })
    }

    @Test
    fun hidingTheKeyboardMidGestureEndsTheTrackpad() {
        val r = rig()
        val (x, y) = r.centre(r.indexOfType(KeyType.SPACE))
        val h = r.keyHeight
        for ((i, dx) in listOf(0f, -0.3f * h, -0.8f * h, -1.2f * h).withIndex()) {
            val action = if (i == 0) android.view.MotionEvent.ACTION_DOWN else android.view.MotionEvent.ACTION_MOVE
            r.view.dispatchTouchEvent(android.view.MotionEvent.obtain(1000, 1000L + i * 20, action, x + dx, y, 0))
        }
        r.view.cancelTouches()
        assertEquals("trackEnd", r.events.log.last())
    }

    @Test
    fun theKeysAreRebuiltWhenThePageChanges() {
        val r = rig()
        r.showLayer(LayerKind.SYMBOLS1)
        // on the symbols page a letter swipe-down gesture no longer exists, the digit keys are plain keys
        r.dragFrom(r.layout.keys.indexOfFirst { it.text == "5" }, 0f, 1.2f, durationMs = 100)
        assertTrue(r.events.gestures().isEmpty(), r.events.log.toString())
        r.showLayer(LayerKind.LETTERS)
        r.view.setFlickWords(listOf(FlickWord("g", "good")))
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertEquals("word:good", r.events.log.last())
    }

    @Test
    fun anAtypicalFirstSampleOrEmptyStrokeDoesNotThrow() {
        val r = rig()
        r.drag(r.centre(0).first, r.centre(0).second, 0f, 0f, durationMs = 8)
        r.view.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_MOVE, 1f, 1f, 0))
        r.view.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_UP, 1f, 1f, 0))
    }

    @Test
    fun theLongPressDelayOfTheViewIsPassedToTheClassifier() {
        val r = rig(config = GestureRig.ALL_ON.copy(longPressTrackpad = true))
        r.view.longPressDelayMs = 700
        // held for 450 ms: shorter than the user's long press delay, so it is not a hold yet
        r.dragFrom(r.indexOfLetter("g"), 1.5f, 0f, durationMs = 300, startDelayMs = 450)
        assertTrue(r.events.log.none { it.startsWith("track") }, r.events.log.toString())
        val ok = rig(config = GestureRig.ALL_ON.copy(longPressTrackpad = true))
        ok.view.longPressDelayMs = 400
        ok.dragFrom(ok.indexOfLetter("g"), 1.5f, 0f, durationMs = 300, startDelayMs = 450)
        assertEquals("trackStart", ok.events.log.firstOrNull())
    }

    // ---- the hints on the keys ----

    @Test
    fun theHintsAppearAgainWhenTheLettersComeBackAfterAnotherPage() {
        val r = rig(attach = true)
        val letters = r.layout
        val g = r.indexOfLetter("g")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(1f, r.view.flickHintLevel(g))
        r.showLayer(LayerKind.SYMBOLS1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        // like the real frame order: the animation step runs before the measure of the new page
        r.view.setLayout(letters)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        r.layoutView()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(1f, r.view.flickHintLevel(g), "the hint fades in on the page that came back")
        assertEquals("good", r.view.flickHintShown(g))
    }

    @Test
    fun theWordsAreHintsOnTheirKeysAndFadeIn() {
        val r = rig(attach = true)
        val g = r.indexOfLetter("g")
        assertEquals("good", r.view.flickWordFor(g))
        assertEquals(null, r.view.flickWordFor(r.indexOfLetter("h")))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals("good", r.view.flickHintShown(g))
        assertEquals(1f, r.view.flickHintLevel(g))
        assertEquals(0f, r.view.flickHintLevel(r.indexOfLetter("h")))
    }

    @Test
    fun aNewWordReplacesTheOldHintAndTheGestureUsesItAtOnce() {
        // the frames in between are tested exactly in FlickHintFaderTest; here the virtual clock finishes the fade in one go
        val r = rig(attach = true)
        val g = r.indexOfLetter("g")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        r.view.setFlickWords(listOf(FlickWord("g", "great")))
        // deliberate change: while the old word is still drawn in full the key is typed (the word on screen is not the one on
        // offer); as soon as it has faded to under half, 60 ms later, the new word is inserted at once, before it has faded in
        assertEquals(null, r.view.flickWordFor(g), "the old word is still on screen")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60))
        assertEquals("great", r.view.flickWordFor(g), "the gesture inserts the new word at once")
        r.dragFrom(g, 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("word:great"), r.events.log)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals("great", r.view.flickHintShown(g))
        assertEquals(1f, r.view.flickHintLevel(g))
    }

    @Test
    fun withdrawnWordsFadeAwayAndNoLongerWork() {
        val r = rig(attach = true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        r.view.setFlickWords(emptyList())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        val g = r.indexOfLetter("g")
        assertEquals(null, r.view.flickHintShown(g))
        assertEquals(0f, r.view.flickHintLevel(g))
        assertEquals(null, r.view.flickWordFor(g))
    }

    @Test
    fun hidingTheHintsKeepsTheGesture() {
        val r = rig(attach = true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        r.view.flickHintsVisible = false
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        val g = r.indexOfLetter("g")
        assertEquals(0f, r.view.flickHintLevel(g))
        assertEquals("good", r.view.flickWordFor(g))
        r.dragFrom(g, 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("word:good"), r.events.log)
        r.view.flickHintsVisible = true
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(1f, r.view.flickHintLevel(g))
    }

    @Test
    fun theHintsBelongToTheLettersPageOnly() {
        val r = rig(attach = true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        r.showLayer(LayerKind.SYMBOLS1)
        for (i in r.layout.keys.indices) {
            assertEquals(null, r.view.flickWordFor(i))
            assertEquals(0f, r.view.flickHintLevel(i))
        }
        r.showLayer(LayerKind.LETTERS)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals("good", r.view.flickHintShown(r.indexOfLetter("g")), "and they come back with the page")
    }

    @Test
    fun aLongWordIsCutToTheKeyWidthWithAnEllipsis() {
        val r = rig(attach = true)
        r.view.setFlickWords(listOf(FlickWord("g", "gastroenterology".repeat(3))))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        val shown = assertNotNull(r.view.flickHintShown(r.indexOfLetter("g")))
        assertTrue(shown.endsWith("…"), shown)
        assertTrue(shown.length < 48)
        assertEquals("gastroenterology".repeat(3), r.view.flickWordFor(r.indexOfLetter("g")), "the whole word is what is inserted")
    }

    /** A canvas that only remembers the text drawn on it and with what opacity. */
    private class TextRecorder(bitmap: android.graphics.Bitmap) : android.graphics.Canvas(bitmap) {
        class Drawn(val text: String, val x: Float, val y: Float, val alpha: Int)

        val drawn = ArrayList<Drawn>()

        override fun drawText(text: String, x: Float, y: Float, paint: android.graphics.Paint) {
            drawn += Drawn(text, x, y, android.graphics.Color.alpha(paint.color))
        }
    }

    @Test
    fun theKeyboardDrawsTheHintInsideItsKeyOnlyWhileTheyAreShown() {
        val r = rig(attach = true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        val g = r.indexOfLetter("g")
        val rect = r.rect(g)
        fun hint(): TextRecorder.Drawn? {
            val rec = TextRecorder(android.graphics.Bitmap.createBitmap(r.view.width, r.view.height, android.graphics.Bitmap.Config.ARGB_8888))
            r.view.draw(rec)
            return rec.drawn.firstOrNull { it.text == "good" }
        }
        val d = assertNotNull(hint(), "the word is drawn")
        assertTrue(d.x >= rect.left && d.x <= rect.right, "centred on its key")
        assertTrue(d.y > rect.centerY() && d.y <= rect.bottom, "in the lower half of the key")
        assertTrue(d.alpha in 1..255)
        r.view.flickHintsVisible = false
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(null, hint(), "nothing is drawn once hidden")
    }
}
