package io.github.namanwtf.kaon.gesture

import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.gestures.ActionSettings
import io.github.namanwtf.kaon.gestures.FlickRightAction
import io.github.namanwtf.kaon.gestures.GestureSettings

/**
 * Which gestures are live right now: the user's switches combined with what the field allows. Pure, so the rules are tested
 * without a device.
 *
 *  - Flick up needs its switch, a field that shows suggestions ([InputProfile.composing]: not password, email, URL or
 *    "no suggestions"), no incognito (the field's, or the user's "never learn" switch) and the suggestion strip switched on.
 *    Otherwise no word is predicted, shown or inserted and the movement is a plain key press.
 *  - Swipe left, swipe down and the trackpad follow their own switches in every text field (moving the caret or deleting a
 *    word reveals nothing). The number and phone pads have no letters and no space bar, so nothing applies there.
 *  - Swipe right (undo) and the hold-a-key trackpad are off unless the user turns them on; the hold-a-key trackpad also
 *    needs the trackpad switch.
 *
 * @property hints draw the predicted words on the keys
 */
data class GestureConfig(
    val flickUp: Boolean = false,
    val hints: Boolean = false,
    val flickDown: Boolean = false,
    val swipeLeftDelete: Boolean = false,
    val swipeRightUndo: Boolean = false,
    val spaceTrackpad: Boolean = false,
    val longPressTrackpad: Boolean = false,
) {
    /** True when the typing logic should ask the [FlickPredictor] for words. */
    val predictsWords: Boolean get() = flickUp

    /** The classifier's settings for this configuration. [swipeTyping] is whether the view collects swipe-typing strokes. */
    fun toGestureSettings(density: Float, longPressMs: Long, swipeTyping: Boolean): GestureSettings = GestureSettings(
        flickUpEnabled = flickUp,
        flickDownEnabled = flickDown,
        flickLeftEnabled = swipeLeftDelete,
        flickRightEnabled = swipeRightUndo,
        spaceTrackpadEnabled = spaceTrackpad,
        longPressTrackpadEnabled = longPressTrackpad,
        swipeTypingEnabled = swipeTyping,
        longPressMillis = longPressMs,
        density = density,
    )

    fun toActionSettings(): ActionSettings = ActionSettings(flickRightAction = FlickRightAction.UNDO_WORD, flickDownInsertsAlternate = true)

    companion object {
        val OFF = GestureConfig()

        fun from(prefs: KaonPrefs, profile: InputProfile): GestureConfig {
            if (profile.layer != LayerKind.LETTERS) return OFF
            val incognito = profile.incognito || prefs.incognitoForce
            val predictions = prefs.gestureFlickUp && profile.composing && !incognito && prefs.suggestions
            return GestureConfig(
                flickUp = predictions,
                hints = predictions && prefs.gestureFlickUpHints,
                flickDown = prefs.gestureSwipeDownSymbols,
                swipeLeftDelete = prefs.gestureSwipeLeftDelete,
                // the settings row is greyed out while "swipe left to delete" is off, so the gesture must be off too
                swipeRightUndo = prefs.gestureSwipeLeftDelete && prefs.gestureSwipeRightUndo,
                spaceTrackpad = prefs.gestureTrackpad,
                // an extra way to start the trackpad: it follows the trackpad switch as well as its own
                longPressTrackpad = prefs.gestureTrackpad && prefs.gestureTrackpadLongPress,
            )
        }
    }
}
