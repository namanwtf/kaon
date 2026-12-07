package io.github.namanwtf.kaon.gestures

/** What the finger landed on. Decides which gestures are possible from that key. */
enum class KeyType {
    /** A letter key: flicks, swipe typing and long-press popups are possible. */
    LETTER,

    /** The space bar: horizontal/vertical drags move the caret (trackpad). */
    SPACE,

    /** The delete key: only taps and long-press (repeat). No flicks, no trackpad. */
    DELETE,

    /** Shift, enter, symbol/layer keys, comma, period, emoji key...: taps, flicks and long-press. */
    OTHER,
}

/** Axis-aligned key rectangle in pixels (screen coordinates, y grows downwards). */
data class KeyRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom

    /** True when (x, y) is farther than [margin] pixels outside the rectangle. */
    fun isOutside(x: Float, y: Float, margin: Float): Boolean =
        x < left - margin || x >= right + margin || y < top - margin || y >= bottom + margin
}

/** Direction of a flick. */
enum class FlickDir { UP, DOWN, LEFT, RIGHT }

/**
 * The key under the finger at touch-down, as supplied by the keyboard view.
 * [keyId] is opaque to this module (the app chooses it: an index, a code point...).
 * [hasLongPressPopup] is true when a long press on this key opens an alternates popup; such keys never start the
 * long-press trackpad (the popup wins) and a [GestureEvent.LongPress] is emitted instead.
 * [isLayerSwitch] marks keys such as "?123" so [ActionPolicy] can map flicks on them to layer switches.
 *
 * [flicks] declares which flick directions the key gives a meaning to. The classifier reports a plain
 * [GestureEvent.Tap] for any other direction, so a keystroke is never swallowed (a flick up on Shift or Enter
 * simply presses that key). `null` selects the defaults of [supportedFlicks]: letters support all four
 * directions, the space bar left/right (when its trackpad is off), a layer-switch key down, other keys none,
 * delete none. A direction is still subject to the on/off switches in [GestureSettings].
 */
data class KeyTouch(
    val keyId: Int,
    val bounds: KeyRect,
    val type: KeyType,
    val hasLongPressPopup: Boolean = false,
    val isLayerSwitch: Boolean = false,
    val flicks: Set<FlickDir>? = null,
) {
    /** The flick directions this key reacts to (see the class comment). */
    val supportedFlicks: Set<FlickDir>
        get() = flicks ?: when {
            type == KeyType.LETTER -> FlickDir.entries.toSet()
            type == KeyType.SPACE -> setOf(FlickDir.LEFT, FlickDir.RIGHT)
            type == KeyType.OTHER && isLayerSwitch -> setOf(FlickDir.DOWN)
            else -> emptySet()
        }

    fun supports(dir: FlickDir): Boolean = dir in supportedFlicks
}

enum class PointerAction { DOWN, MOVE, UP, CANCEL }

/** One raw pointer sample: pixels and milliseconds (any monotonic clock). */
data class PointerEvent(val action: PointerAction, val x: Float, val y: Float, val timeMs: Long)

/** Decisions of the classifier. Each stroke produces at most one "primary" event, plus trackpad moves/end. */
sealed class GestureEvent {
    /** A plain tap. (x, y) is where the finger was lifted so the app may resolve the key like a normal touch. */
    data class Tap(val keyId: Int, val x: Float, val y: Float) : GestureEvent()

    /** Finger held still for the long-press time on a key that is not used for the trackpad (popup / repeat). */
    data class LongPress(val keyId: Int) : GestureEvent()

    /**
     * Swipe up from a key: insert that key's predicted word. [long] is true when only the long flick up (a thumb stroke toward
     * the suggestion bar, see [GestureClassifier]) accepted it: with no word to insert, the app treats such a stroke as it
     * always did (swipe typing or the key under the finger) rather than as a key press. [endedAboveLetters] is true for a long
     * one whose lift was clearly above the letter rows (in the suggestion bar or beyond): only then was it surely meant for a
     * word; a long one that ended on the letters may be a straight swiped word ("by").
     */
    data class FlickUp(val keyId: Int, val long: Boolean = false, val endedAboveLetters: Boolean = false) : GestureEvent()

    /** Swipe down from a key: number / symbol of that key, or layer switch. */
    data class FlickDown(val keyId: Int) : GestureEvent()

    /** Swipe left: delete previous word. */
    data class FlickLeft(val keyId: Int) : GestureEvent()

    /** Swipe right: optional (undo / redo word). Off by default. */
    data class FlickRight(val keyId: Int) : GestureEvent()

    /** Caret control began (space-bar drag or long-press + drag). */
    data class TrackpadStart(val keyId: Int) : GestureEvent()

    /** Move the caret by [dxSteps] characters (positive = right) and [dySteps] lines (positive = down). */
    data class TrackpadMove(val dxSteps: Int, val dySteps: Int) : GestureEvent()

    /** Finger lifted (or cancelled) during trackpad mode. */
    object TrackpadEnd : GestureEvent() {
        override fun toString() = "TrackpadEnd"
    }

    /**
     * The stroke started on a letter and is clearly a swipe-typing path: hand every sample from touch-down
     * ([startX], [startY], [startTimeMs]) to the swipe engine from here on.
     *
     * The event reports only the START point: it is emitted while the finger is already moving, so the app must
     * buffer every raw sample of the stroke from touch-down and replay the buffered ones into the swipe engine
     * when this event arrives. Filtering to the primary pointer is also the app's job (the classifier follows
     * one finger).
     */
    data class SwipeTypingCandidate(val keyId: Int, val startX: Float, val startY: Float, val startTimeMs: Long) :
        GestureEvent()

    /** The system cancelled the touch; nothing should be inserted. */
    object Cancelled : GestureEvent() {
        override fun toString() = "Cancelled"
    }

    val kind: GestureKind
        get() = when (this) {
            is Tap -> GestureKind.TAP
            is LongPress -> GestureKind.LONG_PRESS
            is FlickUp -> GestureKind.FLICK_UP
            is FlickDown -> GestureKind.FLICK_DOWN
            is FlickLeft -> GestureKind.FLICK_LEFT
            is FlickRight -> GestureKind.FLICK_RIGHT
            is TrackpadStart, is TrackpadMove, TrackpadEnd -> GestureKind.TRACKPAD
            is SwipeTypingCandidate -> GestureKind.SWIPE_TYPING
            Cancelled -> GestureKind.CANCELLED
        }
}
