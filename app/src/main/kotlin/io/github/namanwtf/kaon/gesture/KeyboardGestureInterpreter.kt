package io.github.namanwtf.kaon.gesture

import android.graphics.Rect
import io.github.namanwtf.kaon.gestures.ActionPolicy
import io.github.namanwtf.kaon.ime.CaseText
import io.github.namanwtf.kaon.gestures.FlickDir
import io.github.namanwtf.kaon.gestures.DeleteRun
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
 *  - A flick that has no meaning (no word on the key, no symbol, switch off, key without that flick) is a key press of the
 *    key the finger went down on: a keystroke is never swallowed ([UpResult.TYPE_DOWN_KEY]).
 *  - Space bar: a quick straight swipe changes the language (when switched on), a slower drag is the trackpad; the stroke is
 *    still undecided for 200 ms so that its lift can tell them apart.
 *  - Trackpad: the space bar drags from half a key height; holding a key without a popup and dragging does the same when the
 *    user switched that on. It claims the pointer, so nothing is typed. The long-press popup of a key wins over the hold.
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

    /** What the stroke has led to so far. */
    private var outcome = Outcome.NOTHING

    private enum class Outcome { NOTHING, CONSUMED, TYPE_KEY }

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
        if (sample.activePointers > 1 || pointerId != NONE) {
            // a second finger: the first one's gesture is over (typing continues), the new one is never a gesture
            // (a flick up that is already clear when the second finger lands stays a flick, as when it was decided early)
            if (pointerId != NONE && outcome == Outcome.NOTHING && !trackpad) dispatch(classifier.commitPendingFlick(), host)
            if (pointerId != NONE && outcome == Outcome.NOTHING && !trackpad) abortGesture(host)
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
        outcome = Outcome.NOTHING
        eventMs = sample.timeMs
        dispatch(classifier.onDown(sample.x, sample.y, sample.timeMs, touch), host)
        return claim()
    }

    override fun onMove(sample: TouchSample, host: GestureHost): TouchClaim {
        if (sample.pointerId != pointerId) return TouchClaim.NONE
        eventMs = sample.timeMs
        dispatch(classifier.onMove(sample.x, sample.y, sample.timeMs), host)
        return claim()
    }

    override fun onUp(sample: TouchSample, host: GestureHost, claimed: Boolean): UpResult {
        if (sample.pointerId != pointerId) return UpResult.UNHANDLED
        eventMs = sample.timeMs
        dispatch(classifier.onUp(sample.x, sample.y, sample.timeMs), host)
        val result = when {
            outcome == Outcome.CONSUMED || trackpad -> UpResult.CONSUMED
            outcome == Outcome.TYPE_KEY -> UpResult.TYPE_DOWN_KEY
            else -> UpResult.UNHANDLED
        }
        clear()
        return result
    }

    override fun onCancel(pointerId: Int, host: GestureHost) {
        if (pointerId != this.pointerId) return
        abortGesture(host)
    }

    /** True while the stroke can still become a flick in a direction that is switched on for the key. */
    override fun holdsKeyPress(sample: TouchSample): Boolean {
        if (sample.pointerId != pointerId || classifier.phase != GestureClassifier.Phase.PENDING) return false
        val key = downKey ?: return false
        val s = classifier.settings
        val dx = sample.x - sample.downX
        val dy = sample.y - sample.downY
        val vertical = abs(dy) >= abs(dx)
        // flick up has its own, wider rules (a slower stroke, more sideways drift into the next key)
        val up = vertical && dy < 0 && !s.flickUpClassic
        if (sample.timeMs - sample.downTimeMs > (if (up) s.flickUpSlowMillis else s.flickMaxMillis)) return false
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
        sample.pointerId == pointerId && config.flickUp && classifier.pendingFlick() == FlickDir.UP

    // ---- decisions ----

    private fun claim() = if (outcome == Outcome.CONSUMED || trackpad) TouchClaim.CLAIMED else TouchClaim.NONE

    private fun dispatch(events: List<GestureEvent>, host: GestureHost) {
        for (e in events) {
            when (e) {
                is GestureEvent.TrackpadStart -> {
                    trackpad = true
                    host.onTrackpadStart()
                }
                is GestureEvent.TrackpadMove -> {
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
                is GestureEvent.SpaceSwipe -> spaceSwipe(e, host)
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
                val word = view.flickWordFor(index) ?: return
                val cased = FlickCase.apply(word, view.shiftState, CaseText.localeOf(layout.locale)) // before the one-shot shift is used up
                view.consumeShift()
                view.feedback.tick(view)
                outcome = Outcome.CONSUMED
                view.noteTyped()
                host.onFlickWord(cased)
            }
            is KeyAction.InsertAlternate -> {
                val text = SymbolAlternates.alternateFor(layout, index, symbolsPage()) ?: return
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

    /** A swipe along the space bar: the language changes the way the globe key does; a buzz only if it did. */
    private fun spaceSwipe(e: GestureEvent.SpaceSwipe, host: GestureHost) {
        val key = downKey ?: return
        outcome = Outcome.CONSUMED // a swipe is never a space
        val action = policy.actionFor(e, key)
        if (action !is KeyAction.ChangeLanguage) return
        // the new name slides in from the side the finger is heading to
        view.spaceSlideDirection = if (action.forward) -1 else 1
        if (host.onSpaceSwipe(action.forward)) view.feedback.tick(view)
    }

    /** The gesture finger is gone for another reason (a second finger, a cancel, the layout changed): nothing is typed by it. */
    private fun abortGesture(host: GestureHost) {
        val wasTrackpad = trackpad
        classifier.onCancel()
        clear()
        if (wasTrackpad) host.onTrackpadEnd()
    }

    private fun clear() {
        pointerId = NONE
        downKey = null
        downIndex = -1
        trackpad = false
        outcome = Outcome.NOTHING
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

        /** From this far (in key heights) a fast straight movement counts as a flick that holds the key press. */
        const val MIN_HOLD_HEIGHTS = 0.35f
    }
}
