package io.github.namanwtf.kaon.gesture

import android.graphics.Rect
import io.github.namanwtf.kaon.gestures.ActionPolicy
import io.github.namanwtf.kaon.ime.CaseText
import io.github.namanwtf.kaon.gestures.FlickDir
import io.github.namanwtf.kaon.gestures.DeleteRun
import io.github.namanwtf.kaon.gestures.DeleteSlide
import io.github.namanwtf.kaon.gestures.GestureClassifier
import io.github.namanwtf.kaon.gestures.GestureEvent
import io.github.namanwtf.kaon.gestures.KeyAction
import io.github.namanwtf.kaon.gestures.KeyRect
import io.github.namanwtf.kaon.gestures.KeyTouch
import io.github.namanwtf.kaon.gestures.KeyType as TouchKeyType
import io.github.namanwtf.kaon.keyboard.GestureHost
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.TouchClaim
import io.github.namanwtf.kaon.keyboard.TouchInterpreter
import io.github.namanwtf.kaon.keyboard.TouchSample
import io.github.namanwtf.kaon.keyboard.UpResult
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Runs the `:gestures` classifier on the keyboard's touches and turns what it decides into [GestureHost] calls.
 *
 * ## Policy (who wins when two readings of a stroke are possible)
 *  - One finger at a time: the first finger that goes down is the gesture finger. A second finger going down ends the
 *    first finger's gesture while it is still undecided (rolling typing stays plain typing); a trackpad drag already under
 *    way, or a flick already decided, is not interrupted. The second finger is never a gesture itself.
 *  - **Swipe typing beats swipe left** whenever swipe typing is live in the field. The classifier calls a stroke from a
 *    letter a flick only when it is short (path at most two key heights), fast (the distance reached in a quarter of a
 *    second), straight and ended on its farthest point; anything longer, slower or curved is swipe typing and the flick is
 *    never reported. For letters the decision waits for the lift ([UpResult.CONSUMED]) because the start of a swipe word
 *    and the start of a flick look alike. With swipe typing off (the switch, a field that is not plain text, or a language
 *    without words) the flick is decided as soon as the distance is reached.
 *  - **Flick up beats swipe typing while the stroke goes straight up** (0.1.7): a thumb flick toward the suggestion bar is
 *    long and may be slow, so the classifier keeps swipe typing from claiming a stroke from a letter that goes mainly up and
 *    stays straight (a natural thumb arc allowed), and at the lift calls it a flick up however far it went (the long flick
 *    up, at most 800 ms at Normal; with swipe typing on it must end above the letter rows or go 2.5 key heights up, so short
 *    straight swiped words stay words). The moment the path bends, reverses or turns sideways it is swipe typing; the view
 *    has fed every sample to the swipe engine from touch-down, and nothing is decoded before the lift. A press held on its
 *    key only for a long flick that did not come follows the finger at the lift, as before ([UpResult.FOLLOW_FINGER]).
 *  - A flick that has no meaning (no word on the key, no symbol, switch off, key without that flick) is a key press of the
 *    key the finger went down on: a keystroke is never swallowed ([UpResult.TYPE_DOWN_KEY]). A long flick up with no word
 *    on its key that ended in the bar types nothing with swipe typing on (it is never decoded as a swiped word); any other
 *    long one is left to the view as before ([UpResult.UNHANDLED]: swipe typing, or the key under the finger).
 *  - **Slide left from backspace** (0.1.7, its own switch): the delete key keeps its tap (one character, at touch-down) and
 *    its hold (the repeat). Once the hold repeat has fired the touch stays the held delete key of 0.1.6 and no slide starts
 *    (nothing the repeat erased can come back). Once the finger has slid left past the slop before that, the pointer is
 *    claimed (the repeat never starts); 0.65 of a step further the touch-down's delete is taken back and the first word before
 *    the caret is selected, then one more per step: one key crossed (centre to centre), at least 30 dp and at most 64 dp,
 *    scaled by the gesture sensitivity (in a password field a character per half key, the first a whole step past the slop;
 *    see [DeleteSlide.stepPx]). Only the finger's position counts, never its speed. Sliding back gives words back, back at
 *    the start nothing is selected and nothing deleted; the lift deletes what the moves selected, in one step. Up and down
 *    movement is ignored, and a second finger types nothing while the slide is under way. A field that already has a selection when the finger goes down keeps the old behaviour.
 *  - Trackpad: the space bar drags from half a key height; holding a key without a popup and dragging does the same when the
 *    user switched that on. It claims the pointer, so nothing is typed. The long-press popup of a key wins over the hold.
 *  - **Selecting with the trackpad** (its own switch, on by default): a second finger put down anywhere on the keys while a
 *    trackpad drag is under way makes the drag select from the caret (it stays selecting until the lift); that finger types
 *    nothing. A drag on the space bar started while a finger holds shift selects from its start. Shift held and a tap on
 *    the space bar still types a space. With the switch off a second finger types its key, as in 0.1.13.
 *
 * The touch path reuses its table and the view's sample; the classifier builds a small list of events when it decides.
 * (Allocations were not measured.)
 *
 * @param swipeTypingLive whether the view collects swipe-typing strokes right now (the same answer the view uses)
 * @param symbolsPage the first symbols page, for the symbol a swipe down types on keys that have no digit hint
 */
class KeyboardGestureInterpreter(
    private val view: KeyboardView,
    private val swipeTypingLive: () -> Boolean = { false },
    private val symbolsPage: () -> KeyboardLayout? = { null },
) : TouchInterpreter {

    var config: GestureConfig = GestureConfig.OFF
        set(value) {
            field = value
            applySettings(force = true)
        }

    private val touchSlop = android.view.ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
    private val classifier = GestureClassifier()
    private var policy = ActionPolicy()
    private val deleteRun = DeleteRun()
    private var eventMs = 0L
    private var appliedSwipeTyping = false

    /** Whether a deleted word is waiting to be put back (asked of the host at each touch); swipe right needs it. */
    private var undoAvailable = true
    private var appliedUndo = true

    private var table: Array<KeyTouch?> = emptyArray()
    private var tableLayout: KeyboardLayout? = null
    private var tableVersion = -1
    private val rect = Rect()

    // the gesture finger
    private var pointerId = NONE
    private var downKey: KeyTouch? = null
    private var downIndex = -1
    private var trackpad = false

    /** The trackpad drag selects (a second finger went down during it), or will once it starts (it began with shift held). */
    private var selecting = false
    private var selectFromStart = false

    /** What the stroke has led to so far. */
    private var outcome = Outcome.NOTHING

    // slide left from backspace: possible for this touch, under way, units selected, and its distances in pixels
    private var slideArmed = false
    private var sliding = false
    private var slideUnits = 0
    private var slideChars = 0
    private var slideSlop = 0f
    private var slideFirst = 1f
    private var slideStep = 1f

    /** The letter keys' pitch, from the last letters page this view showed at [letterPitchWidth] (for the symbols pages). */
    private var letterPitch = 0f
    private var letterPitchWidth = -1

    /** The last move's press was held on the down key only because a long flick up was still possible (see [holdsKeyPress]). */
    private var heldOnlyForLongFlick = false

    private enum class Outcome { NOTHING, CONSUMED, TYPE_KEY }

    /** When the gesture finger went down, and how many caret steps its trackpad drag has made (see [onDown]). */
    private var gestureDownMs = 0L
    private var trackpadSteps = 0

    private fun applySettings(force: Boolean) {
        val swipe = swipeTypingLive()
        if (!force && swipe == appliedSwipeTyping && undoAvailable == appliedUndo) return
        appliedSwipeTyping = swipe
        appliedUndo = undoAvailable
        val density = view.resources.displayMetrics.density
        // with nothing to undo swipe right is not a gesture at all: the movement stays a slide to the next key
        classifier.settings = config.toGestureSettings(density, view.longPressDelayMs, swipe, touchSlop)
            .let { if (undoAvailable) it else it.copy(flickRightEnabled = false) }
        policy = ActionPolicy(classifier.settings, config.toActionSettings())
    }

    // ---- TouchInterpreter ----

    override fun onDown(sample: TouchSample, host: GestureHost): TouchClaim {
        var selectFromStart = false
        if (sample.activePointers > 1 || pointerId != NONE) {
            // while the first finger slides from delete with words selected, a second finger types nothing: a key typed into
            // the selection would replace it (swallowed; the slide goes on)
            if (sliding) return TouchClaim.CLAIMED
            if (config.trackpadSelect && pointerId != NONE) {
                // a second finger during a trackpad drag: the drag selects from here on, and the finger types nothing. Only a
                // drag that is clearly one (held a moment, or moved the caret a few steps): a space press rolling into the next
                // letter in fast two-thumb typing must still type that letter, as in 0.1.13 (and the emoji search has no text
                // to select)
                if (selecting) return TouchClaim.CLAIMED
                if (trackpad && host.trackpadSelectAllowed() &&
                    (sample.timeMs - gestureDownMs >= SELECT_AFTER_MS || trackpadSteps >= SELECT_AFTER_STEPS)
                ) {
                    selecting = true
                    host.onTrackpadSelect()
                    view.feedback.tick(view)
                    return TouchClaim.CLAIMED
                }
                // shift held and a finger on the space bar: that finger is the gesture finger now, and its drag selects
                // (shift itself goes on as the view's held key: released, it is what it was before)
                if (!trackpad && host.trackpadSelectAllowed() && shiftHeldForSpace(sample)) {
                    classifier.onCancel()
                    clear()
                    selectFromStart = true
                }
            }
        }
        if (!selectFromStart && (sample.activePointers > 1 || pointerId != NONE)) {
            // a second finger: the first one's gesture is over (typing continues), the new one is never a gesture
            // (a flick up that is already clear when the second finger lands stays a flick, as when it was decided early)
            if (pointerId != NONE && outcome == Outcome.NOTHING && !trackpad && !sliding) dispatch(classifier.commitPendingFlick(), host)
            if (pointerId != NONE && outcome == Outcome.NOTHING && !trackpad && !sliding) abortGesture(host)
            return TouchClaim.NONE
        }
        undoAvailable = config.swipeRightUndo && host.canUndoWordDeletion()
        applySettings(force = false)
        // the long-press delay may have been changed in the settings since
        if (classifier.settings.longPressMillis != view.longPressDelayMs) applySettings(force = true)
        ensureTable()
        val index = sample.downKeyIndex
        val touch = table.getOrNull(index) ?: return TouchClaim.NONE
        pointerId = sample.pointerId
        downKey = touch
        downIndex = index
        trackpad = false
        selecting = false
        gestureDownMs = sample.timeMs
        trackpadSteps = 0
        this.selectFromStart = selectFromStart
        outcome = Outcome.NOTHING
        eventMs = sample.timeMs
        dispatch(classifier.onDown(sample.x, sample.y, sample.timeMs, touch), host)
        // asked before the view's press deletes anything: with text selected the delete key stays what it always was
        slideArmed = touch.type == TouchKeyType.DELETE && config.deleteSlide && host.onDeleteSlideArm()
        if (slideArmed) {
            val density = view.resources.displayMetrics.density
            slideSlop = maxOf(SLIDE_SLOP_HEIGHTS * touch.bounds.height, SLIDE_SLOP_DP * density, touchSlop)
            slideStep = DeleteSlide.stepPx(keyPitch(touch), density, config.sensitivity, config.deleteSlideByCharacter)
            slideFirst = DeleteSlide.firstPx(slideStep, config.deleteSlideByCharacter)
        }
        return claim()
    }

    override fun onMove(sample: TouchSample, host: GestureHost): TouchClaim {
        if (sample.pointerId != pointerId) return TouchClaim.NONE
        eventMs = sample.timeMs
        if (slideArmed) return slideMove(sample, host)
        dispatch(classifier.onMove(sample.x, sample.y, sample.timeMs), host)
        return claim()
    }

    override fun onUp(sample: TouchSample, host: GestureHost, claimed: Boolean): UpResult {
        if (sample.pointerId != pointerId) return UpResult.UNHANDLED
        eventMs = sample.timeMs
        if (sliding) {
            // the lift deletes what the moves selected (nothing when the finger came back to the start); the lift's own position
            // decides nothing, so a finger that jumps as it leaves the glass cannot add a word
            if (host.onDeleteSlideEnd(delete = slideUnits > 0 && slideChars > 0)) view.noteTyped()
            classifier.onCancel()
            clear()
            return UpResult.CONSUMED
        }
        if (slideArmed) host.onDeleteSlideDisarm() // a tap or a hold of delete: nothing noted for a slide is kept
        dispatch(classifier.onUp(sample.x, sample.y, sample.timeMs), host)
        val result = when {
            outcome == Outcome.CONSUMED || trackpad -> UpResult.CONSUMED
            outcome == Outcome.TYPE_KEY -> UpResult.TYPE_DOWN_KEY
            // held for a long flick up that did not come (the lift was too late): the press goes where 0.1.6 would have put it
            heldOnlyForLongFlick -> UpResult.FOLLOW_FINGER
            else -> UpResult.UNHANDLED
        }
        clear()
        return result
    }

    override fun onCancel(pointerId: Int, host: GestureHost) {
        if (pointerId != this.pointerId) return
        abortGesture(host)
    }

    override fun onInputEnding(pointerId: Int, host: GestureHost): Boolean {
        if (pointerId != this.pointerId) return true
        // a slide, the trackpad or a gesture already decided: ended now, the selection of a slide put back
        if (sliding || trackpad || outcome != Outcome.NOTHING) {
            abortGesture(host)
            return false
        }
        // a backspace held with its slide possible: it stays a held backspace (its repeat goes on), the slide is given up
        if (slideArmed) {
            host.onDeleteSlideDisarm()
            slideArmed = false
        }
        return true
    }

    /** True while the stroke can still become a flick in a direction that is switched on for the key. */
    override fun holdsKeyPress(sample: TouchSample): Boolean {
        if (sample.pointerId != pointerId || classifier.phase != GestureClassifier.Phase.PENDING) {
            heldOnlyForLongFlick = false
            return false
        }
        val held = holdsByShortRules(sample)
        // a lift now would be a flick up (also a long one, toward the bar): the press stays on the key whose word it inserts
        val long = !held && classifier.pendingFlick(sample.timeMs) == FlickDir.UP
        heldOnlyForLongFlick = long
        return held || long
    }

    /** The rules of 0.1.6: a quick straight movement that may still be a flick holds the press. */
    private fun holdsByShortRules(sample: TouchSample): Boolean {
        val key = downKey ?: return false
        val s = classifier.settings
        val dx = sample.x - sample.downX
        val dy = sample.y - sample.downY
        val vertical = abs(dy) >= abs(dx)
        // flick up has its own, wider rules (a slower stroke, more sideways drift into the next key)
        val up = vertical && dy < 0
        if (sample.timeMs - sample.downTimeMs > (if (up) maxOf(s.flickUpSlowMillis, s.flickUpMaxMillis) else s.flickMaxMillis)) return false
        val height = key.bounds.height
        if (hypot(dx, dy) < MIN_HOLD_HEIGHTS * height) return false
        val major = if (vertical) abs(dy) else abs(dx)
        val minor = if (vertical) abs(dx) else abs(dy)
        if (minor > (if (up) s.flickUpAxisTolerance else s.flickAxisTolerance) * major) return false
        val dir = if (vertical) (if (dy < 0) FlickDir.UP else FlickDir.DOWN) else (if (dx < 0) FlickDir.LEFT else FlickDir.RIGHT)
        if (!key.supports(dir)) return false
        return when (dir) {
            FlickDir.UP -> s.flickUpEnabled
            FlickDir.DOWN -> s.flickDownEnabled
            FlickDir.LEFT -> s.flickLeftEnabled
            FlickDir.RIGHT -> s.flickRightEnabled
        }
    }

    /** True while a lift now would be a flick up that inserts the word of the key the touch started on (the view shows it). */
    override fun flickCue(sample: TouchSample): Boolean =
        sample.pointerId == pointerId && config.flickUp && classifier.pendingFlick(sample.timeMs) == FlickDir.UP

    override fun flickCueDeadline(sample: TouchSample): Long =
        if (sample.pointerId == pointerId) classifier.flickUpDeadlineMs() ?: Long.MAX_VALUE else Long.MAX_VALUE

    // ---- decisions ----

    private fun claim() = if (outcome == Outcome.CONSUMED || trackpad || sliding) TouchClaim.CLAIMED else TouchClaim.NONE

    /**
     * The distance a finger travels per key it crosses: the letter keys' centre-to-centre pitch. A symbols page uses the
     * pitch of the last letters page at this width (the same keys a user just typed on), else its own top row's.
     */
    private fun keyPitch(touch: KeyTouch): Float {
        val width = view.width
        val pitch = view.keyPitchPx()
        val keys = view.currentLayout?.keys
        var letters = false
        if (keys != null) for (i in keys.indices) if (keys[i].type == KeyType.LETTER) { letters = true; break }
        if (letters && pitch > 0f) {
            letterPitch = pitch
            letterPitchWidth = width
            return pitch
        }
        if (letterPitch > 0f && letterPitchWidth == width) return letterPitch
        return if (pitch > 0f) pitch else touch.bounds.height
    }

    /** A move of a finger that went down on delete with the slide possible: starts the slide past the slop, then follows it. */
    private fun slideMove(sample: TouchSample, host: GestureHost): TouchClaim {
        // only leftward travel counts; up and down are ignored (the delete key has no trackpad)
        val travel = sample.downX - sample.x
        if (!sliding && sample.repeats > 0) {
            // the hold repeat has fired: this touch is the held delete key of 0.1.6 to the end, and a slide can never start
            // (taking the touch-down's delete back after the repeat erased more would be wrong either way)
            slideArmed = false
            host.onDeleteSlideDisarm()
            dispatch(classifier.onMove(sample.x, sample.y, sample.timeMs), host)
            return claim()
        }
        if (!sliding) {
            if (travel < slideSlop) {
                dispatch(classifier.onMove(sample.x, sample.y, sample.timeMs), host)
                return claim()
            }
            if (!host.onDeleteSlideStart()) {
                slideArmed = false
                dispatch(classifier.onMove(sample.x, sample.y, sample.timeMs), host)
                return claim()
            }
            sliding = true
            slideUnits = 0
            slideChars = 0
        }
        val units = DeleteSlide.unitsFor(travel, slideSlop, slideFirst, slideStep, slideUnits)
        if (units != slideUnits) {
            slideUnits = units
            val chars = host.onDeleteSlideSelect(units)
            // one light tick per word that joins or leaves the selection (none at the start of the text, where nothing changes)
            if (chars != slideChars) view.feedback.tick(view)
            slideChars = chars
        }
        return TouchClaim.CLAIMED
    }

    private fun dispatch(events: List<GestureEvent>, host: GestureHost) {
        for (e in events) {
            when (e) {
                is GestureEvent.TrackpadStart -> {
                    trackpad = true
                    host.onTrackpadStart()
                    if (selectFromStart && !selecting) {
                        selecting = true
                        host.onTrackpadSelect()
                    }
                }
                is GestureEvent.TrackpadMove -> {
                    trackpadSteps += kotlin.math.abs(e.dxSteps) + kotlin.math.abs(e.dySteps)
                    host.onTrackpadMove(e.dxSteps, e.dySteps)
                    view.feedback.tick(view)
                }
                GestureEvent.TrackpadEnd -> if (trackpad) {
                    trackpad = false
                    host.onTrackpadEnd()
                    outcome = Outcome.CONSUMED
                }
                is GestureEvent.FlickUp, is GestureEvent.FlickDown, is GestureEvent.FlickLeft, is GestureEvent.FlickRight ->
                    flick(e, host)
                // taps, long presses (the view's own timer opens popups and repeats delete) and swipe typing (the view
                // collects the stroke itself) need nothing from here
                else -> {}
            }
        }
    }

    private fun flick(event: GestureEvent, host: GestureHost) {
        val key = downKey ?: return
        val index = downIndex
        val layout = view.currentLayout ?: return
        val def = layout.keys.getOrNull(index) ?: return
        outcome = Outcome.TYPE_KEY
        when (val action = policy.actionFor(event, key)) {
            is KeyAction.InsertPredictedWord -> {
                // no word on the key: a quick flick presses the key (as always). A long flick that ended in the bar (clearly above
                // the letters) with swipe typing on types nothing: it was meant for a word and is never decoded as a swiped
                // word. Any other long stroke (one that went 2.5 key heights up but stayed on the letters may be a straight
                // swiped word such as "by", and with swipe typing off the key under the finger) is left to the view as before
                // the long flick up existed.
                val word = view.flickWordFor(index) ?: run {
                    val up = event as? GestureEvent.FlickUp
                    if (up?.long == true) {
                        outcome = if (classifier.settings.swipeTypingEnabled && up.endedAboveLetters) Outcome.CONSUMED else Outcome.NOTHING
                    }
                    return
                }
                val cased = FlickCase.apply(word, view.shiftState, CaseText.localeOf(layout.locale)) // before the one-shot shift is used up
                view.consumeShift()
                view.feedback.tick(view)
                outcome = Outcome.CONSUMED
                view.noteTyped()
                host.onFlickWord(cased)
            }
            is KeyAction.InsertAlternate -> {
                // the symbol under the key on the whole keyboard (a split page has other row widths, and two copies of G)
                val text = SymbolAlternates.alternateFor(view.wholeLayout ?: layout, view.stableKeyId(index), symbolsPage()) ?: return
                view.consumeShift()
                view.feedback.tick(view)
                outcome = Outcome.CONSUMED
                view.noteTyped()
                host.onFlickSymbol(text)
            }
            is KeyAction.SwitchLayer -> {
                val target = def.target ?: return
                view.feedback.tick(view)
                outcome = Outcome.CONSUMED
                host.onFlickLayer(target)
            }
            KeyAction.DeletePreviousWord -> {
                outcome = Outcome.CONSUMED
                view.noteTyped()
                // several quick swipes in a row take more than one word each, if the user asked for it
                val words = if (config.deleteRun) deleteRun.next(eventMs) else 1
                // a swipe that deleted nothing (start of the text, a selection) gives no buzz and ends the run
                if (host.onDeleteWord(words)) view.feedback.tick(view) else deleteRun.reset()
            }
            KeyAction.UndoWord -> {
                view.feedback.tick(view)
                outcome = Outcome.CONSUMED
                host.onUndoWordDeletion()
            }
            else -> if (action !is KeyAction.CommitKey) outcome = Outcome.NOTHING
        }
    }

    /** The gesture finger is gone for another reason (a second finger, a cancel, the layout changed): nothing is typed by it. */
    private fun abortGesture(host: GestureHost) {
        if (sliding) host.onDeleteSlideEnd(delete = false) else if (slideArmed) host.onDeleteSlideDisarm()
        val wasTrackpad = trackpad
        classifier.onCancel()
        clear()
        if (wasTrackpad) host.onTrackpadEnd()
    }

    private fun clear() {
        heldOnlyForLongFlick = false
        slideArmed = false
        sliding = false
        slideUnits = 0
        slideChars = 0
        pointerId = NONE
        downKey = null
        downIndex = -1
        trackpad = false
        selecting = false
        selectFromStart = false
        outcome = Outcome.NOTHING
    }

    /**
     * True when the gesture finger is holding shift (and has done nothing else) and [sample], a second finger, went down on
     * the space bar with the trackpad switched on.
     */
    private fun shiftHeldForSpace(sample: TouchSample): Boolean {
        if (!config.spaceTrackpad || outcome != Outcome.NOTHING || slideArmed || trackpad) return false
        val keys = view.currentLayout?.keys ?: return false
        if (keys.getOrNull(downIndex)?.type != KeyType.SHIFT) return false
        ensureTable()
        return table.getOrNull(sample.downKeyIndex)?.type == TouchKeyType.SPACE
    }

    // ---- the keys, as the classifier sees them ----

    private fun ensureTable() {
        val layout = view.currentLayout
        if (layout === tableLayout && view.layoutVersion == tableVersion) return
        tableLayout = layout
        tableVersion = view.layoutVersion
        if (layout == null) {
            table = emptyArray()
            return
        }
        table = Array(layout.keys.size) { i ->
            if (!view.keyRect(i, rect)) null
            else touchFor(i, layout.keys[i], rect)
        }
        // where the letter rows start: with swipe typing on, a long flick up must end above them (see GestureClassifier 4b)
        var top = Float.NaN
        for (k in table) if (k != null && k.type == TouchKeyType.LETTER && (top.isNaN() || k.bounds.top < top)) top = k.bounds.top
        classifier.letterAreaTop = top
    }

    private fun touchFor(index: Int, key: KeyDef, r: Rect): KeyTouch {
        val type = key.type
        val hasPopup = key.popups.isNotEmpty()
        val bounds = KeyRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
        return when (type) {
            KeyType.LETTER -> KeyTouch(index, bounds, TouchKeyType.LETTER, hasLongPressPopup = hasPopup)
            KeyType.SPACE -> KeyTouch(index, bounds, TouchKeyType.SPACE)
            KeyType.DELETE -> KeyTouch(index, bounds, TouchKeyType.DELETE)
            // the keys of the symbols page and the punctuation next to the space bar take part in "swipe left deletes a word"
            KeyType.TEXT, KeyType.COMMA, KeyType.PERIOD ->
                KeyTouch(index, bounds, TouchKeyType.OTHER, hasLongPressPopup = hasPopup, flicks = setOf(FlickDir.LEFT))
            // the layer key is never a hold-to-move key either (flagged like a key with a long press of its own)
            KeyType.LAYER_SWITCH ->
                KeyTouch(index, bounds, TouchKeyType.OTHER, hasLongPressPopup = true, isLayerSwitch = true, flicks = setOf(FlickDir.DOWN))
            // shift, enter, language: pressing them is their only gesture (the globe's long press is the view's). Flagged as
            // having a long press of their own so that holding them never turns into the hold-to-move trackpad.
            else -> KeyTouch(index, bounds, TouchKeyType.OTHER, hasLongPressPopup = true, flicks = emptySet())
        }
    }

    private companion object {
        const val NONE = -1

        /** A second finger makes a trackpad drag select only once the drag has lasted this long, or made [SELECT_AFTER_STEPS]. */
        const val SELECT_AFTER_MS = 250L
        const val SELECT_AFTER_STEPS = 6

        /** From this far (in key heights) a fast straight movement counts as a flick that holds the key press. */
        const val MIN_HOLD_HEIGHTS = 0.35f

        /** The slide from the delete key starts after this much leftward travel: the tap slop of the classifier (0.3 key heights, 3 dp, system slop). */
        const val SLIDE_SLOP_HEIGHTS = 0.30f
        const val SLIDE_SLOP_DP = 3f
    }
}
