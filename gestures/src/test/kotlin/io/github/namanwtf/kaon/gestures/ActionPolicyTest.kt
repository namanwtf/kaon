package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ActionPolicyTest {
    private val rect = KeyRect(0f, 0f, 100f, 140f)
    private val letter = KeyTouch(1, rect, KeyType.LETTER)
    private val popup = KeyTouch(2, rect, KeyType.LETTER, hasLongPressPopup = true)
    private val delete = KeyTouch(3, rect, KeyType.DELETE)
    private val layer = KeyTouch(4, rect, KeyType.OTHER, isLayerSwitch = true)
    private val shift = KeyTouch(5, rect, KeyType.OTHER)
    private val space = KeyTouch(6, rect, KeyType.SPACE)
    private val comma = KeyTouch(7, rect, KeyType.OTHER)

    private val policy = ActionPolicy()

    @Test fun tapCommitsKey() =
        assertEquals(KeyAction.CommitKey(1, 5f, 6f), policy.actionFor(GestureEvent.Tap(1, 5f, 6f), letter))

    private fun commitOf(id: Int) = KeyAction.CommitKey(id, 50f, 70f) // centre of [rect]

    @Test fun flickUpInsertsPredictedWordOnLetters() {
        assertEquals(KeyAction.InsertPredictedWord(1), policy.actionFor(GestureEvent.FlickUp(1), letter))
    }

    @Test fun flickUpOnNonLetterKeysStillCommitsTheKey() {
        // Shift, Enter, comma, period, layer keys, space, delete: a stale FlickUp must not swallow the keystroke
        for (k in listOf(shift, layer, space, delete, comma))
            assertEquals(commitOf(k.keyId), policy.actionFor(GestureEvent.FlickUp(k.keyId), k), "key ${k.keyId}")
    }

    @Test fun flickDownIsAlternateOnLettersAndLayerSwitchOnLayerKeys() {
        assertEquals(KeyAction.InsertAlternate(1), policy.actionFor(GestureEvent.FlickDown(1), letter))
        assertEquals(KeyAction.SwitchLayer(4), policy.actionFor(GestureEvent.FlickDown(4), layer))
    }

    @Test fun flickDownOnOtherKeysCommitsTheKey() {
        assertEquals(commitOf(5), policy.actionFor(GestureEvent.FlickDown(5), shift))
        assertEquals(commitOf(3), policy.actionFor(GestureEvent.FlickDown(3), delete))
        assertEquals(commitOf(6), policy.actionFor(GestureEvent.FlickDown(6), space))
    }

    @Test fun flickDownSwitchedOffInActionSettingsCommitsTheKey() {
        val p = ActionPolicy(actions = ActionSettings(flickDownInsertsAlternate = false))
        assertEquals(commitOf(1), p.actionFor(GestureEvent.FlickDown(1), letter))
        assertEquals(commitOf(4), p.actionFor(GestureEvent.FlickDown(4), layer))
    }

    @Test fun flickLeftDeletesWordOnLettersAndSpaceOnly() {
        assertEquals(KeyAction.DeletePreviousWord, policy.actionFor(GestureEvent.FlickLeft(1), letter))
        assertEquals(KeyAction.DeletePreviousWord, policy.actionFor(GestureEvent.FlickLeft(6), space))
        assertEquals(commitOf(5), policy.actionFor(GestureEvent.FlickLeft(5), shift))
        assertEquals(commitOf(4), policy.actionFor(GestureEvent.FlickLeft(4), layer))
        assertEquals(commitOf(7), policy.actionFor(GestureEvent.FlickLeft(7), comma))
        assertEquals(commitOf(3), policy.actionFor(GestureEvent.FlickLeft(3), delete))
    }

    @Test fun appCanDeclareWhichFlicksAKeySupports() {
        val enterWithLeft = KeyTouch(8, rect, KeyType.OTHER, flicks = setOf(FlickDir.LEFT))
        assertEquals(KeyAction.DeletePreviousWord, policy.actionFor(GestureEvent.FlickLeft(8), enterWithLeft))
        // a letter that declares no flicks at all never produces flick actions
        val plainLetter = KeyTouch(9, rect, KeyType.LETTER, flicks = emptySet())
        assertEquals(commitOf(9), policy.actionFor(GestureEvent.FlickUp(9), plainLetter))
        assertEquals(commitOf(9), policy.actionFor(GestureEvent.FlickDown(9), plainLetter))
        assertEquals(commitOf(9), policy.actionFor(GestureEvent.FlickLeft(9), plainLetter))
    }

    @Test fun flickRightIsOptional() {
        assertEquals(commitOf(1), policy.actionFor(GestureEvent.FlickRight(1), letter))
        val on = GestureSettings(flickRightEnabled = true)
        assertEquals(KeyAction.UndoWord, ActionPolicy(on).actionFor(GestureEvent.FlickRight(1), letter))
        assertEquals(
            KeyAction.RedoWord,
            ActionPolicy(on, ActionSettings(flickRightAction = FlickRightAction.REDO_WORD)).actionFor(GestureEvent.FlickRight(1), letter),
        )
        assertEquals(
            commitOf(1),
            ActionPolicy(on, ActionSettings(flickRightAction = FlickRightAction.NONE)).actionFor(GestureEvent.FlickRight(1), letter),
        )
        // enabled, but the key is not one that flicks right
        assertEquals(commitOf(5), ActionPolicy(on).actionFor(GestureEvent.FlickRight(5), shift))
    }

    @Test fun disabledGesturesNeverSwallowAKeystroke() {
        val off = ActionPolicy(GestureSettings(flickUpEnabled = false, flickLeftEnabled = false, flickDownEnabled = false))
        assertEquals(commitOf(1), off.actionFor(GestureEvent.FlickUp(1), letter))
        assertEquals(commitOf(1), off.actionFor(GestureEvent.FlickLeft(1), letter))
        assertEquals(commitOf(1), off.actionFor(GestureEvent.FlickDown(1), letter))
        val noSwipe = ActionPolicy(GestureSettings(swipeTypingEnabled = false))
        assertEquals(KeyAction.None, noSwipe.actionFor(GestureEvent.SwipeTypingCandidate(1, 0f, 0f, 0), letter))
    }

    @Test fun everyFlickOnEveryKeyKindEitherActsOrCommits() {
        val keys = listOf(letter, popup, delete, layer, shift, space, comma)
        val flicks = listOf<(Int) -> GestureEvent>(
            { GestureEvent.FlickUp(it) }, { GestureEvent.FlickDown(it) },
            { GestureEvent.FlickLeft(it) }, { GestureEvent.FlickRight(it) },
        )
        for (g in listOf(GestureSettings(), GestureSettings(flickRightEnabled = true), GestureSettings(flickUpEnabled = false)))
            for (a in listOf(ActionSettings(), ActionSettings(flickDownInsertsAlternate = false)))
                for (k in keys) for (f in flicks) {
                    val action = ActionPolicy(g, a).actionFor(f(k.keyId), k)
                    assertTrue(action != KeyAction.None, "flick on key ${k.keyId} swallowed with $g $a: $f")
                }
    }

    @Test fun trackpadEvents() {
        assertEquals(KeyAction.BeginCursorControl, policy.actionFor(GestureEvent.TrackpadStart(6), space))
        assertEquals(KeyAction.MoveCursor(-3, 1), policy.actionFor(GestureEvent.TrackpadMove(-3, 1), space))
        assertEquals(KeyAction.EndCursorControl, policy.actionFor(GestureEvent.TrackpadEnd, space))
    }

    @Test fun longPress() {
        assertEquals(KeyAction.OpenPopup(2), policy.actionFor(GestureEvent.LongPress(2), popup))
        assertEquals(KeyAction.RepeatKey(3), policy.actionFor(GestureEvent.LongPress(3), delete))
        assertEquals(commitOf(1), policy.actionFor(GestureEvent.LongPress(1), letter)) // never swallow the key
    }

    @Test fun swipeTypingAndCancel() {
        assertEquals(KeyAction.BeginSwipeTyping(1), policy.actionFor(GestureEvent.SwipeTypingCandidate(1, 0f, 0f, 0), letter))
        assertEquals(KeyAction.CancelKey, policy.actionFor(GestureEvent.Cancelled, letter))
    }

    @Test fun endToEndFlickThroughClassifierAndPolicy() {
        val c = GestureClassifier()
        c.onDown(50f, 120f, 0, KeyTouch(1, rect, KeyType.LETTER))
        c.onMove(50f, 80f, 30)
        val ev = c.onUp(50f, 20f, 70)
        assertEquals(listOf<KeyAction>(KeyAction.InsertPredictedWord(1)), ev.map { policy.actionFor(it, letter) })
    }
}
