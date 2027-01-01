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

    /** The microphone key was tapped (it only exists when dictation is switched on and the add-on is installed). */
    fun onMic() {}

    /** The emoji key was tapped (it sits where the microphone key was when the microphone is on the strip). */
    fun onEmojiKey() {}

    /** An action entry of a long-press popup was chosen (one of [PopupActions]); nothing is typed. */
    fun onPopupAction(action: String) {}
}

/**
 * What the gesture interpreter asks of whoever owns the keyboard (the input method service). Every method is one finished
 * decision: the interpreter has already checked the preference, the field and the key. All callbacks come on the main
 * thread. The shift state has already been lowered (one-shot shift is used up) for the two that type text.
 */
interface GestureHost {
    /** Flick up on a letter key: type [word], already cased for the shift state, as a picked suggestion (word and a space). */
    fun onFlickWord(word: String) {}

    /** Flick down on a letter key: type its number or symbol [text] as if its key had been pressed. */
    fun onFlickSymbol(text: String) {}

    /** Flick down on the ?123 / =\< key: show [target] (this is the same as tapping that key). */
    fun onFlickLayer(target: LayerKind) {}

    /**
     * Swipe left on the letter keys: delete the [words] words before the cursor (one undo step, see [onUndoWordDeletion]).
     * Returns whether anything was deleted: a swipe that did nothing gives no feedback.
     */
    fun onDeleteWord(words: Int = 1): Boolean = false

    /** Swipe right (optional): put back the word the last swipe left deleted, if the text before the cursor is unchanged. */
    fun onUndoWordDeletion() {}

    /**
     * Whether [onUndoWordDeletion] has a word to put back right now. Asked when a finger goes down: with nothing to undo,
     * swipe right is not a gesture and a slide to the right is just typing (the key under the finger).
     */
    fun canUndoWordDeletion(): Boolean = true

    /**
     * Slide left from the delete key (0.1.7). Called when a finger goes down on delete, before that touch deletes anything: may a
     * slide select words in this field now? If so the owner notes (from memory, asking the field nothing) what it needs to take
     * the touch-down's delete back when a slide starts. False (the default) keeps the delete key as it always was; so does a selection.
     */
    fun onDeleteSlideArm(): Boolean = false

    /** The touch on delete ended (or its hold repeat fired) without a slide: what [onDeleteSlideArm] noted can go. */
    fun onDeleteSlideDisarm() {}

    /** The finger slid left from delete past the slop (the hold repeat stops). False: not possible here, nothing happens. */
    fun onDeleteSlideStart(): Boolean = false

    /**
     * Select the [units] words (characters in a password field) before the caret; returns how many chars are selected now. The
     * first time [units] is more than 0, the touch-down's delete is taken back first.
     */
    fun onDeleteSlideSelect(units: Int): Int = 0

    /**
     * The slide is over: [delete] the selection in one step (the finger lifted with words selected), else put everything back
     * as it was at touch-down. Returns whether anything was deleted.
     */
    fun onDeleteSlideEnd(delete: Boolean): Boolean = false

    /** Cursor control: a slide on the space bar (or a held key) turned into a trackpad. */
    fun onTrackpadStart() {}

    /** Move the cursor by [columns] characters (negative = left) and [rows] lines (negative = up). */
    fun onTrackpadMove(columns: Int, rows: Int) {}
    fun onTrackpadEnd() {}

    /**
     * The trackpad drag selects from here on (a second finger went down, or it started with shift held): the following
     * [onTrackpadMove] steps move one end of a selection that starts at the caret, until [onTrackpadEnd].
     */
    fun onTrackpadSelect() {}

    /** Whether a trackpad drag may select now (not in the emoji search, which has no text to select): else a second finger types. */
    fun trackpadSelectAllowed(): Boolean = true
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

    /** How many fingers are on the keyboard right now, this one included. */
    var activePointers = 1
    var downKey: KeyDef? = null
    var key: KeyDef? = null

    /** How often the delete key's hold repeat has fired for this pointer (0 for any other key, and before the first repeat). */
    var repeats = 0
}

/** Whether an interpreter takes a pointer over. */
enum class TouchClaim {
    /** Normal tap behaviour continues (key press, preview, long press...). */
    NONE,

    /** The interpreter owns this pointer from now on: the view cancels the key press and sends it nothing but this. */
    CLAIMED,
}

/** What the view does when a pointer that nobody claimed goes up (see [TouchInterpreter.onUp]). */
enum class UpResult {
    /** Nothing was recognised: the view finishes the touch as usual (type the key, or hand the stroke to swipe typing). */
    UNHANDLED,

    /** A gesture finished with this lift: the view types nothing and drops a swipe-typing stroke that was being collected. */
    CONSUMED,

    /**
     * The movement was a flick that has no meaning here (for example nothing to insert): the view drops the swipe-typing
     * stroke, which it surely is not, and presses the key the finger went down on, like a tap would.
     */
    TYPE_DOWN_KEY,

    /**
     * Nothing was recognised, but the press was held on the key the finger went down on only because the stroke might still
     * have been a long flick up (0.1.7): the view lets the press follow the finger first, as it would have before, then types.
     */
    FOLLOW_FINGER,
}

/**
 * Plug-in point for gesture recognition. The view hands every pointer's events to the interpreter before acting on them.
 * Return [TouchClaim.CLAIMED] from [onMove] (or [onDown]) to take over the pointer: the view then cancels the key press
 * without typing anything and keeps calling [onMove]/[onUp] for that pointer only. Call methods on [host] to report
 * what was recognised.
 *
 * A gesture that can only be told apart from swipe typing when the finger lifts (a flick from a letter) cannot claim
 * early: it reports itself from [onUp] with [UpResult.CONSUMED].
 *
 * The default [TapOnlyInterpreter] never claims anything, so the keyboard behaves like a plain tap keyboard.
 */
interface TouchInterpreter {
    fun onDown(sample: TouchSample, host: GestureHost): TouchClaim = TouchClaim.NONE
    fun onMove(sample: TouchSample, host: GestureHost): TouchClaim = TouchClaim.NONE

    /** The pointer went up. [claimed] is true when this interpreter took the pointer over; the result is then ignored. */
    fun onUp(sample: TouchSample, host: GestureHost, claimed: Boolean): UpResult = UpResult.UNHANDLED
    fun onCancel(pointerId: Int, host: GestureHost) {}

    /**
     * The field's input is ending while pointer [pointerId] is down (the keyboard may keep the press for the same field
     * starting again at once). True when the pointer is a plain press that can wait; false when it was a gesture, which is
     * then ended here (while the field is still there) and the keyboard abandons the pointer.
     */
    fun onInputEnding(pointerId: Int, host: GestureHost): Boolean = true

    /**
     * True while the movement of this pointer so far still looks like a flick: the view then keeps the key the finger went
     * down on pressed instead of letting the press follow the finger onto a neighbouring key (and its preview).
     */
    fun holdsKeyPress(sample: TouchSample): Boolean = false

    /**
     * True while lifting the finger now would be a flick up that inserts the word of the key the finger went down on. The view
     * then shows that word rising above the key, so the user sees what a lift does and can slide back to take it back.
     */
    fun flickCue(sample: TouchSample): Boolean = false

    /** The event time after which [flickCue] can no longer be true for this pointer, whatever it does; [Long.MAX_VALUE] if never. */
    fun flickCueDeadline(sample: TouchSample): Long = Long.MAX_VALUE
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
    /**
     * What each key types with shift and on a long press (its shifted text, then its long-press characters), indexed like
     * [letters]: on the Indian-script layouts a swipe draws such a character through its key ("Swipe through every key",
     * `SwipeLayouts.fromGeometry`). Empty when not known.
     */
    val alternates: List<List<String>> = emptyList(),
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

    /** [onStrokeStart] with the shift state the stroke starts in ([capsLock]: caps lock is on), for the word shown while swiping. */
    fun onStrokeStart(x: Float, y: Float, timeMs: Long, shifted: Boolean, capsLock: Boolean) = onStrokeStart(x, y, timeMs)

    fun onStrokePoint(x: Float, y: Float, timeMs: Long)

    /**
     * The finger lifted after a stroke that left its first key. Return true if a word was produced (the view then types
     * nothing itself); return false to let the view fall back to a normal tap on the key under the finger.
     * [shifted] is true when shift was on, so the word can be capitalised.
     */
    fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean): Boolean

    /** [onStrokeEnd] knowing whether caps lock is on (the whole word is then typed in capitals). */
    fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean, capsLock: Boolean): Boolean = onStrokeEnd(x, y, timeMs, shifted)

    /** The stroke was abandoned (second finger, cancel). */
    fun onStrokeCancel()

    /**
     * The user typed, deleted or inserted something other than a swipe word (a key, a popup choice, a flick). A word whose
     * stroke ended earlier and that is still being decoded is stale now and must not be inserted after the new text.
     */
    fun onTyping() {}
}
