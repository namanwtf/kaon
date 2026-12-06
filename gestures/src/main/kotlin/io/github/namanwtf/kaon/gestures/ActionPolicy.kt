package io.github.namanwtf.kaon.gestures

/** What the keyboard should do. Produced by [ActionPolicy]; executed by the app. */
sealed class KeyAction {
    /** Nothing to do (gesture switched off or not meaningful for this key). */
    object None : KeyAction() {
        override fun toString() = "None"
    }

    /** Commit the key like a normal press (the app resolves the character, shift state, autocorrect...). */
    data class CommitKey(val keyId: Int, val x: Float, val y: Float) : KeyAction()

    /** Open the long-press alternates popup of the key. */
    data class OpenPopup(val keyId: Int) : KeyAction()

    /** Long press on a key without popup (delete): start auto-repeat. */
    data class RepeatKey(val keyId: Int) : KeyAction()

    /** Insert the word the prediction engine ranks first for this key's letter (flick up). */
    data class InsertPredictedWord(val keyId: Int) : KeyAction()

    /** Insert the key's number / symbol alternate (flick down on a letter key). */
    data class InsertAlternate(val keyId: Int) : KeyAction()

    /** Switch keyboard layer (flick down on a layer key such as "?123"). */
    data class SwitchLayer(val keyId: Int) : KeyAction()

    /** Flick left: delete the previous word (see [DeleteWordLogic]). */
    object DeletePreviousWord : KeyAction() {
        override fun toString() = "DeletePreviousWord"
    }

    /** Flick right (optional): undo the last word. */
    object UndoWord : KeyAction() {
        override fun toString() = "UndoWord"
    }

    /** Flick right (optional alternative): redo the last undone word. */
    object RedoWord : KeyAction() {
        override fun toString() = "RedoWord"
    }

    /** A quick swipe along the space bar: the next ([forward]) or previous language. */
    data class ChangeLanguage(val forward: Boolean) : KeyAction()

    /** Trackpad began: the app should show the caret-control overlay and suppress key feedback. */
    object BeginCursorControl : KeyAction() {
        override fun toString() = "BeginCursorControl"
    }

    /** Move caret by [chars] (positive = right) and [lines] (positive = down); see [CursorMove.apply]. */
    data class MoveCursor(val chars: Int, val lines: Int) : KeyAction()

    object EndCursorControl : KeyAction() {
        override fun toString() = "EndCursorControl"
    }

    /** Hand the stroke to the swipe-typing engine. */
    data class BeginSwipeTyping(val keyId: Int) : KeyAction()

    /** The touch was cancelled: drop any pending key preview. */
    object CancelKey : KeyAction() {
        override fun toString() = "CancelKey"
    }
}

/** What flick-right does (it is optional and off by default). */
enum class FlickRightAction { NONE, UNDO_WORD, REDO_WORD }

/** App-level choices that sit on top of [GestureSettings] (which decides what is *recognised*). */
data class ActionSettings(
    val flickRightAction: FlickRightAction = FlickRightAction.UNDO_WORD,
    /** Flick down on a letter inserts its number/symbol; on a layer key it switches layer. Both can be turned off. */
    val flickDownInsertsAlternate: Boolean = true,
)

/**
 * Pure mapping from a [GestureEvent] to a [KeyAction], given the key it started on and the settings. Switches that
 * decide *whether a gesture is recognised* live in [GestureSettings] (the classifier then reports a tap instead);
 * [ActionPolicy] still re-checks them so a stale event or a settings change in the middle of a stroke is harmless.
 */
class ActionPolicy(
    private val gestures: GestureSettings = GestureSettings(),
    private val actions: ActionSettings = ActionSettings(),
) {
    /** The key pressed as if it had been tapped (centre of the key): used whenever a flick has no meaning. */
    private fun commit(key: KeyTouch) = KeyAction.CommitKey(
        key.keyId, (key.bounds.left + key.bounds.right) / 2f, (key.bounds.top + key.bounds.bottom) / 2f,
    )

    /**
     * Never swallows a keystroke: a flick that has no meaning for the key (not supported by the key, switched off,
     * or not applicable) falls back to [KeyAction.CommitKey].
     */
    fun actionFor(event: GestureEvent, key: KeyTouch): KeyAction = when (event) {
        is GestureEvent.Tap -> KeyAction.CommitKey(event.keyId, event.x, event.y)
        is GestureEvent.LongPress ->
            if (key.type == KeyType.DELETE) KeyAction.RepeatKey(event.keyId)
            else if (key.hasLongPressPopup) KeyAction.OpenPopup(event.keyId)
            else commit(key) // a long press means nothing here: never swallow the keystroke
        is GestureEvent.FlickUp ->
            if (gestures.flickUpEnabled && key.type == KeyType.LETTER && key.supports(FlickDir.UP))
                KeyAction.InsertPredictedWord(event.keyId)
            else commit(key)
        is GestureEvent.FlickDown ->
            when {
                !gestures.flickDownEnabled || !actions.flickDownInsertsAlternate || !key.supports(FlickDir.DOWN) ->
                    commit(key)
                key.isLayerSwitch -> KeyAction.SwitchLayer(event.keyId)
                key.type == KeyType.LETTER -> KeyAction.InsertAlternate(event.keyId)
                else -> commit(key)
            }
        is GestureEvent.FlickLeft ->
            // delete-word is for letters and the space bar by default; other keys only if the app declares LEFT
            if (gestures.flickLeftEnabled && key.type != KeyType.DELETE && key.supports(FlickDir.LEFT))
                KeyAction.DeletePreviousWord
            else commit(key)
        is GestureEvent.FlickRight ->
            if (!gestures.flickRightEnabled || !key.supports(FlickDir.RIGHT)) commit(key)
            else when (actions.flickRightAction) {
                FlickRightAction.NONE -> commit(key)
                FlickRightAction.UNDO_WORD -> KeyAction.UndoWord
                FlickRightAction.REDO_WORD -> KeyAction.RedoWord
            }
        is GestureEvent.SpaceSwipe ->
            if (gestures.spaceSwipeEnabled && key.type == KeyType.SPACE) KeyAction.ChangeLanguage(event.forward) else commit(key)
        is GestureEvent.TrackpadStart -> KeyAction.BeginCursorControl
        is GestureEvent.TrackpadMove -> KeyAction.MoveCursor(event.dxSteps, event.dySteps)
        GestureEvent.TrackpadEnd -> KeyAction.EndCursorControl
        is GestureEvent.SwipeTypingCandidate ->
            if (gestures.swipeTypingEnabled && key.type == KeyType.LETTER) KeyAction.BeginSwipeTyping(event.keyId)
            else KeyAction.None
        GestureEvent.Cancelled -> KeyAction.CancelKey
    }
}
