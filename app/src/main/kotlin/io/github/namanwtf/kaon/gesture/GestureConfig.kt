package io.github.namanwtf.kaon.gesture

import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.gestures.ActionSettings
import io.github.namanwtf.kaon.gestures.FlickRightAction
import io.github.namanwtf.kaon.gestures.GestureSensitivity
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
 *  - Swipe left (delete a word) is off unless the user turns it on: a glide from a letter is what people try first and it
 *    must not delete text. Swipe right (undo) is on by default but only acts together with swipe left, and only while a
 *    deleted word is waiting ([io.github.namanwtf.kaon.keyboard.GestureHost.canUndoWordDeletion]): with nothing to put
 *    back it would only swallow a slide to the neighbouring key.
 *  - The hold-a-key trackpad is off unless the user turns it on; it also needs the trackpad switch.
 *
 *  - A swipe along the space bar changes the language only if its switch is on AND there is another language to go to; with
 *    a single language it would only take the trackpad's place for nothing.
 *  - Several quick swipes left delete more than one word each only with their own switch (off by default) and only with swipe left.
 *  - "Older flick up" keeps the looser rules of earlier versions for flick up.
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
    val spaceSwipe: Boolean = false,
    val deleteRun: Boolean = false,
    val flickUpClassic: Boolean = false,
    val sensitivity: GestureSensitivity = GestureSensitivity.NORMAL,
) {
    /** True when the typing logic should ask the [FlickPredictor] for words. */
    val predictsWords: Boolean get() = flickUp

    /** The classifier's settings for this configuration. [swipeTyping] is whether the view collects swipe-typing strokes. */
    fun toGestureSettings(density: Float, longPressMs: Long, swipeTyping: Boolean, touchSlopPx: Float = 0f): GestureSettings = GestureSettings(
        sensitivity = sensitivity.factor,
        spaceSwipeEnabled = spaceSwipe,
        flickUpClassic = flickUpClassic,
        flickUpEnabled = flickUp,
        flickDownEnabled = flickDown,
        flickLeftEnabled = swipeLeftDelete,
        flickRightEnabled = swipeRightUndo,
        spaceTrackpadEnabled = spaceTrackpad,
        longPressTrackpadEnabled = longPressTrackpad,
        swipeTypingEnabled = swipeTyping,
        longPressMillis = longPressMs,
        density = density,
        touchSlopPx = touchSlopPx,
        // the floors follow the sensitivity too, or Light would still need the Normal distance on a short key
        minFlickVerticalDp = MIN_FLICK_VERTICAL_DP / sensitivity.factor,
        minFlickHorizontalDp = MIN_FLICK_HORIZONTAL_DP / sensitivity.factor,
    )

    fun toActionSettings(): ActionSettings = ActionSettings(flickRightAction = FlickRightAction.UNDO_WORD, flickDownInsertsAlternate = true)

    companion object {
        val OFF = GestureConfig()

        /** Shortest flick in dp, whatever the key height: about the height of a key at the default size for up and down. */
        const val MIN_FLICK_VERTICAL_DP = 24f
        const val MIN_FLICK_HORIZONTAL_DP = 36f

        fun from(prefs: KaonPrefs, profile: InputProfile, canSwitchLanguage: Boolean = false): GestureConfig {
            if (profile.layer != LayerKind.LETTERS) return OFF
            val incognito = profile.incognito || prefs.incognitoForce
            val predictions = prefs.gestureFlickUp && profile.composing && !incognito && prefs.suggestions
            return GestureConfig(
                flickUp = predictions,
                hints = predictions && prefs.gestureFlickUpHints,
                flickDown = prefs.gestureSwipeDownSymbols,
                swipeLeftDelete = prefs.gestureSwipeLeftDelete,
                swipeRightUndo = prefs.gestureSwipeRightUndo && prefs.gestureSwipeLeftDelete,
                spaceTrackpad = prefs.gestureTrackpad,
                // an extra way to start the trackpad: it follows the trackpad switch as well as its own
                longPressTrackpad = prefs.gestureTrackpad && prefs.gestureTrackpadLongPress,
                spaceSwipe = prefs.gestureSpaceSwipeLanguage && canSwitchLanguage,
                deleteRun = prefs.gestureDeleteRun && prefs.gestureSwipeLeftDelete,
                flickUpClassic = prefs.gestureFlickUpClassic,
                sensitivity = GestureSensitivity.fromId(prefs.gestureSensitivity),
            )
        }
    }
}
