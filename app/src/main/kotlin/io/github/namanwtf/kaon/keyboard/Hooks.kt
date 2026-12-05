package io.github.namanwtf.kaon.keyboard

/**
 * What the keyboard view tells whoever owns it (the input method service). Text is already cased according to the shift
 * state, so the receiver just types it.
 */
interface KeyboardListener {
    /** A character key (or a popup choice) was pressed. [fromPopup] is true for long-press selections. */
    fun onText(text: String, key: KeyDef, fromPopup: Boolean)

    /** Backspace. [repeatCount] is 0 for the first press and counts up while the key is held (auto repeat). */
    fun onDelete(repeatCount: Int)
    fun onSpace()
    fun onEnter()

    /** The ?123 / ABC / =\< key. */
    fun onLayerSwitch(target: LayerKind)

    /** Globe key tapped: next language. */
    fun onLanguageSwitch()

    /** Globe key long pressed: system keyboard picker. */
    fun onLanguagePicker()

    /** The shift state changed (by the user); the receiver may want to remember that auto-capitalisation is overridden. */
    fun onShiftChanged(state: ShiftState)

    /** The button next to the keys in one-handed mode was tapped. */
    fun onOneHandedExit()
}

/** Gesture directions for [GestureHost.onFlick]. */
enum class FlickDirection { UP, DOWN, LEFT, RIGHT }

/**
 * Receives the gestures a [TouchInterpreter] recognises. The input method service implements it; the gestures PR
 * decides what each one does. All callbacks come on the main thread.
 */
interface GestureHost {
    /** A quick flick that started on key [key] (null when it started outside any key). */
    fun onFlick(direction: FlickDirection, key: KeyDef?)

    /** Cursor control: a slide on the space bar / keyboard turned into a trackpad. */
    fun onTrackpadStart() {}

    /** Move the cursor by [columns] characters (negative = left) and [rows] lines (negative = up). */
    fun onTrackpadMove(columns: Int, rows: Int) {}
    fun onTrackpadEnd() {}

    /** Swipe left on the delete key: delete a word (or [words] words). */
    fun onDeleteWords(words: Int) {}

    /** Swipe down on a key: show the symbols page. */
    fun onSwipeDownSymbols() {}
}

/** One touch sample, reused for every call so the touch path never allocates. Valid only during the call. */
class TouchSample {
    var pointerId = 0
    var x = 0f
    var y = 0f
    var timeMs = 0L

    /** Where this pointer went down. */
    var downX = 0f
    var downY = 0f
    var downTimeMs = 0L

    /** Key index the pointer went down on (-1 if none) and the key currently under it. */
    var downKeyIndex = -1
    var keyIndex = -1
    var downKey: KeyDef? = null
    var key: KeyDef? = null
}

/** Whether an interpreter takes a pointer over. */
enum class TouchClaim {
    /** Normal tap behaviour continues (key press, preview, long press...). */
    NONE,

    /** The interpreter owns this pointer from now on: the view cancels the key press and sends it nothing but this. */
    CLAIMED,
}

/**
 * Plug-in point for gesture recognition. The view hands every pointer's events to the interpreter before acting on them.
 * Return [TouchClaim.CLAIMED] from [onMove] (or [onDown]) to take over the pointer: the view then cancels the key press
 * without typing anything and keeps calling [onMove]/[onUp] for that pointer only. Call methods on [host] to report
 * what was recognised.
 *
 * The default [TapOnlyInterpreter] never claims anything, so the keyboard behaves like a plain tap keyboard.
 */
interface TouchInterpreter {
    fun onDown(sample: TouchSample, host: GestureHost): TouchClaim = TouchClaim.NONE
    fun onMove(sample: TouchSample, host: GestureHost): TouchClaim = TouchClaim.NONE

    /** The pointer went up. For a claimed pointer this is where a gesture ends. */
    fun onUp(sample: TouchSample, host: GestureHost, claimed: Boolean) {}
    fun onCancel(pointerId: Int, host: GestureHost) {}
}

object TapOnlyInterpreter : TouchInterpreter

/** What the swipe-typing integration needs to know about the letter keys, in the keyboard view's coordinates. */
class LetterKeyGeometry(
    /** Lowercase letter of each key, one string per key. */
    val letters: List<String>,
    /** Key rectangles, indexed like [letters]. */
    val left: FloatArray,
    val top: FloatArray,
    val right: FloatArray,
    val bottom: FloatArray,
    val viewWidth: Float,
    val viewHeight: Float,
    val layoutId: String,
)

/**
 * Plug-in point for swipe typing. When enabled, every single-finger touch that goes down on a letter key is also reported
 * here as a stroke: raw points with timestamps. The view stops treating the touch as a tap once it has left the starting
 * key by more than the slop distance ("this is a swipe"); on release [onStrokeEnd] says whether the host consumed it.
 */
interface SwipeTypingHost {
    /** Swipe typing is switched on (the view checks before each stroke). */
    fun isEnabled(): Boolean

    /** The letter keys changed (new layout, size or shift). Called on layout; keep the object, do not mutate it. */
    fun onLetterKeys(geometry: LetterKeyGeometry)

    fun onStrokeStart(x: Float, y: Float, timeMs: Long)
    fun onStrokePoint(x: Float, y: Float, timeMs: Long)

    /**
     * The finger lifted after a stroke that left its first key. Return true if a word was produced (the view then types
     * nothing itself); return false to let the view fall back to a normal tap on the key under the finger.
     * [shifted] is true when shift was on, so the word can be capitalised.
     */
    fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean): Boolean

    /** The stroke was abandoned (second finger, cancel). */
    fun onStrokeCancel()
}
