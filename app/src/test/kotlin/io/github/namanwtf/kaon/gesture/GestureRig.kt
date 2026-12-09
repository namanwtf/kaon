package io.github.namanwtf.kaon.gesture

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.GestureHost
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.KeyboardListener
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.keyboard.SwipeTypingHost
import org.robolectric.Robolectric
import kotlin.math.max

/** What the keyboard reported to its owner, in order. */
class Events : KeyboardListener, GestureHost, SwipeTypingHost {
    val log = ArrayList<String>()
    val texts = ArrayList<String>()

    // keyboard listener
    override fun onText(text: String, key: KeyDef, fromPopup: Boolean) { texts += text; log += "text:$text" }
    override fun onDelete(repeatCount: Int) { log += "delete" }
    override fun onSpace() { log += "space" }
    override fun onEnter() { log += "enter" }
    override fun onLayerSwitch(target: LayerKind) { log += "layer:$target" }
    override fun onLanguageSwitch() { log += "language" }
    override fun onLanguagePicker() { log += "picker" }
    override fun onShiftChanged(state: ShiftState) {}
    override fun onOneHandedExit() {}

    // gesture host
    override fun onFlickWord(word: String) { log += "word:$word" }
    override fun onFlickSymbol(text: String) { log += "symbol:$text" }
    var onFlickLayerHook: ((LayerKind) -> Unit)? = null
    override fun onFlickLayer(target: LayerKind) { log += "flickLayer:$target"; onFlickLayerHook?.invoke(target) }
    var deleteResult = true
    override fun onDeleteWord(words: Int): Boolean { log += if (words == 1) "deleteWord" else "deleteWord x$words"; return deleteResult }
    override fun onUndoWordDeletion() { log += "undoWord" }
    var undoAvailable = true
    override fun canUndoWordDeletion() = undoAvailable
    override fun onTrackpadStart() { log += "trackStart" }
    override fun onTrackpadMove(columns: Int, rows: Int) { log += "track:$columns,$rows"; moves += columns to rows }
    override fun onTrackpadEnd() { log += "trackEnd" }
    override fun onTrackpadSelect() { log += "trackSelect" }
    var selectAllowed = true
    override fun trackpadSelectAllowed(): Boolean = selectAllowed
    val moves = ArrayList<Pair<Int, Int>>()

    // slide left from backspace: each unit stands for a 4-char word, the text holds [slideWords] of them
    var slideAvailable = true
    var slideStartResult = true
    var slideWords = 50
    val slideUnits = ArrayList<Int>()
    override fun onDeleteSlideArm() = slideAvailable
    var slideDisarms = 0
    override fun onDeleteSlideDisarm() { slideDisarms++ }
    override fun onDeleteSlideStart(): Boolean { log += "slideStart"; return slideStartResult }
    override fun onDeleteSlideSelect(units: Int): Int { slideUnits += units; return 4 * minOf(units, slideWords) }
    override fun onDeleteSlideEnd(delete: Boolean): Boolean {
        log += if (delete) "slideDelete:${slideUnits.lastOrNull() ?: 0}" else "slideCancel"
        return delete
    }

    // swipe typing host
    var swipeEnabled = true
    var swipeWordFound = false
    var strokeStarts = 0
    var strokePoints = 0
    var strokeEnds = 0
    var strokeCancels = 0
    override fun isEnabled() = swipeEnabled
    override fun onLetterKeys(geometry: LetterKeyGeometry) {}
    override fun onStrokeStart(x: Float, y: Float, timeMs: Long) { strokeStarts++ }
    override fun onStrokePoint(x: Float, y: Float, timeMs: Long) { strokePoints++; pointX = x; pointY = y; onPoint?.invoke() }

    /** Where the last stroke point was, in the view's coordinates. */
    var pointX = 0f
    var pointY = 0f

    /** Called on each stroke point (a host that shows the word above the finger does it from here). */
    var onPoint: (() -> Unit)? = null

    /** The shift and caps lock state the last stroke started and ended with. */
    var strokeShift: Pair<Boolean, Boolean>? = null
    var strokeEndShift: Pair<Boolean, Boolean>? = null
    override fun onStrokeStart(x: Float, y: Float, timeMs: Long, shifted: Boolean, capsLock: Boolean) {
        strokeShift = shifted to capsLock
        onStrokeStart(x, y, timeMs)
    }
    override fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean, capsLock: Boolean): Boolean {
        strokeEndShift = shifted to capsLock
        return onStrokeEnd(x, y, timeMs, shifted)
    }
    override fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean): Boolean {
        strokeEnds++
        if (swipeWordFound) log += "swipeWord"
        return swipeWordFound
    }
    override fun onStrokeCancel() { strokeCancels++ }
    var typings = 0
    override fun onTyping() { typings++ }

    /** Everything that reached the owner except the plain key taps' bookkeeping. */
    fun gestures() = log.filter { it.startsWith("word:") || it.startsWith("symbol:") || it.startsWith("deleteWord") || it.startsWith("track") || it.startsWith("flickLayer") || it.startsWith("undoWord") }
}

/**
 * A keyboard view with the gesture interpreter installed, driven with touches that carry their own timestamps (the
 * classifier only reads event times, so a "100 ms" flick is exactly that, whatever the test machine does).
 */
class GestureRig(
    languageId: String = "en_qwerty",
    layer: LayerKind = LayerKind.LETTERS,
    swipeTyping: Boolean = true,
    config: GestureConfig = ALL_ON,
    attach: Boolean = false,
    /** The width the view is measured at, in pixels (the keyboard's width on the screen being imitated). */
    private val widthPx: Int = 1080,
    /** The big-screen row height factor (1 on a phone; see BigScreen.rowBoost). */
    rowBoost: Float = 1f,
) {
    val context: Context = ApplicationProvider.getApplicationContext()
    val events = Events()
    val repo = SwipeTestSupport.repo
    var layout: KeyboardLayout = repo.resolve(languageId, layer, FieldVariant.TEXT, false)
        private set
    val view: KeyboardView
    val interpreter: KeyboardGestureInterpreter

    private var clock = 10_000L

    init {
        view = if (attach) {
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
            KeyboardView(activity).also { activity.setContentView(it) }
        } else KeyboardView(context)
        events.swipeEnabled = swipeTyping
        view.listener = events
        view.gestureHost = events
        view.swipeHost = events
        interpreter = KeyboardGestureInterpreter(
            view = view,
            swipeTypingLive = { events.swipeEnabled },
            symbolsPage = { repo.resolve("en_qwerty", LayerKind.SYMBOLS1, FieldVariant.TEXT, false) },
        )
        interpreter.config = config
        view.touchInterpreter = interpreter
        view.setRowBoost(rowBoost)
        view.setLayout(layout)
        layoutView()
    }

    fun layoutView() {
        view.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    /** Shows another page (as the owner does when a layer key is tapped), laid out at once. */
    fun showLayer(layer: LayerKind) {
        layout = repo.resolve("en_qwerty", layer, FieldVariant.TEXT, false)
        view.setLayout(layout)
        layoutView()
    }

    /** Shows [l] (a page built with other options, such as the comma's long-press actions), laid out at once. */
    fun showLayout(l: KeyboardLayout) {
        layout = l
        view.setLayout(l)
        layoutView()
    }

    fun setConfig(config: GestureConfig) { interpreter.config = config }

    // ---- where things are ----

    fun indexOfLetter(letter: String) = layout.keys.indexOfFirst { it.type == KeyType.LETTER && it.text == letter }
    fun indexOfType(type: KeyType, target: LayerKind? = null) =
        layout.keys.indexOfFirst { it.type == type && (target == null || it.target == target) }

    fun rect(index: Int): Rect = Rect().also { check(view.keyRect(index, it)) { "no key $index" } }
    fun centre(index: Int): Pair<Float, Float> = rect(index).let { it.exactCenterX() to it.exactCenterY() }

    /** Height of a key, the unit gestures are measured in. */
    val keyHeight: Float get() = rect(0).height().toFloat()

    // ---- touching ----

    class Finger(val id: Int, var x: Float, var y: Float)

    fun send(downTime: Long, time: Long, action: Int, fingers: List<Finger>, actionIndex: Int = 0) {
        val n = fingers.size
        val props = Array(n) { MotionEvent.PointerProperties().apply { id = fingers[it].id; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(n) { MotionEvent.PointerCoords().apply { x = fingers[it].x; y = fingers[it].y; pressure = 1f; size = 1f } }
        val a = if (n > 1 && (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP)) {
            action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        } else action
        val e = MotionEvent.obtain(downTime, time, a, n, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    /**
     * One finger: down at ([x], [y]), a straight move by ([dx], [dy]) pixels in steps of [stepMs], hold there for [holdMs],
     * lift. Returns the time of the lift.
     */
    fun drag(x: Float, y: Float, dx: Float, dy: Float, durationMs: Long, stepMs: Long = 8, holdMs: Long = 0, startDelayMs: Long = 0): Long {
        val t0 = clock
        val finger = Finger(0, x, y)
        send(t0, t0, MotionEvent.ACTION_DOWN, listOf(finger))
        var t = t0 + startDelayMs
        if (startDelayMs > 0) send(t0, t, MotionEvent.ACTION_MOVE, listOf(finger)) // still: lets the hold be noticed
        val steps = max(1L, durationMs / stepMs).toInt()
        for (s in 1..steps) {
            t = t0 + startDelayMs + s * durationMs / steps
            finger.x = x + dx * s / steps
            finger.y = y + dy * s / steps
            send(t0, t, MotionEvent.ACTION_MOVE, listOf(finger))
        }
        t += holdMs
        send(t0, t, MotionEvent.ACTION_UP, listOf(finger))
        clock = t + 500
        return t
    }

    /** Drag from the centre of key [index] by a number of key heights. */
    fun dragFrom(index: Int, dxHeights: Float, dyHeights: Float, durationMs: Long, holdMs: Long = 0, startDelayMs: Long = 0, stepMs: Long = 8): Long {
        val (x, y) = centre(index)
        val h = keyHeight
        return drag(x, y, dxHeights * h, dyHeights * h, durationMs, stepMs, holdMs, startDelayMs)
    }

    /** Along a polyline of points (a swipe-typing style path), [stepMs] per point. */
    fun path(points: List<Pair<Float, Float>>, stepMs: Long = 12): Long {
        val t0 = clock
        val f = Finger(0, points[0].first, points[0].second)
        send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        var t = t0
        for (i in 1 until points.size) {
            t += stepMs
            f.x = points[i].first; f.y = points[i].second
            send(t0, t, MotionEvent.ACTION_MOVE, listOf(f))
        }
        t += stepMs
        send(t0, t, MotionEvent.ACTION_UP, listOf(f))
        clock = t + 500
        return t
    }

    fun tap(index: Int) {
        val (x, y) = centre(index)
        val t0 = clock
        val f = Finger(0, x, y)
        send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        send(t0, t0 + 40, MotionEvent.ACTION_UP, listOf(f))
        clock = t0 + 500
    }

    /**
     * Finger one drags from the centre of [index] by ([dxHeights], [dyHeights]) key heights over [durationMs]. Finger two
     * goes down on key [second] at [secondDownMs], stays [secondHoldMs] and lifts, while finger one keeps moving; finger one
     * lifts last.
     */
    fun dragWithSecondFinger(index: Int, dxHeights: Float, dyHeights: Float, durationMs: Long, second: Int, secondDownMs: Long, secondHoldMs: Long = 20, stepMs: Long = 8) {
        val t0 = clock
        val (x, y) = centre(index)
        val h = keyHeight
        val a = Finger(0, x, y)
        val b = Finger(1, centre(second).first, centre(second).second)
        send(t0, t0, MotionEvent.ACTION_DOWN, listOf(a))
        val steps = max(1L, durationMs / stepMs).toInt()
        var secondDown = false
        var secondUp = false
        var t = t0
        for (s in 1..steps) {
            t = t0 + s * durationMs / steps
            a.x = x + dxHeights * h * s / steps
            a.y = y + dyHeights * h * s / steps
            val rel = t - t0
            if (!secondDown && rel >= secondDownMs) {
                send(t0, t, MotionEvent.ACTION_POINTER_DOWN, listOf(a, b), actionIndex = 1)
                secondDown = true
            } else if (secondDown && !secondUp && rel >= secondDownMs + secondHoldMs) {
                send(t0, t, MotionEvent.ACTION_POINTER_UP, listOf(a, b), actionIndex = 1)
                secondUp = true
            } else {
                send(t0, t, MotionEvent.ACTION_MOVE, if (secondDown && !secondUp) listOf(a, b) else listOf(a))
            }
        }
        if (secondDown && !secondUp) send(t0, t, MotionEvent.ACTION_POINTER_UP, listOf(a, b), actionIndex = 1)
        send(t0, t + 8, MotionEvent.ACTION_UP, listOf(a))
        clock = t + 500
    }

    /** Two fingers on two keys at nearly the same time: [first] goes down, [second] goes down 30 ms later, first lifts, second lifts. */
    fun rollingTap(first: Int, second: Int) {
        val t0 = clock
        val a = Finger(0, centre(first).first, centre(first).second)
        val b = Finger(1, centre(second).first, centre(second).second)
        send(t0, t0, MotionEvent.ACTION_DOWN, listOf(a))
        send(t0, t0 + 30, MotionEvent.ACTION_POINTER_DOWN, listOf(a, b), actionIndex = 1)
        send(t0, t0 + 60, MotionEvent.ACTION_POINTER_UP, listOf(a, b), actionIndex = 0)
        send(t0, t0 + 90, MotionEvent.ACTION_UP, listOf(b))
        clock = t0 + 500
    }

    companion object {
        /** The gesture switches of a new user in a plain text field (the settings' defaults). */
        val SHIPPED: GestureConfig
            get() = GestureConfig.from(
                io.github.namanwtf.kaon.settings.KaonPrefs(io.github.namanwtf.kaon.settings.FakeSharedPreferences()),
                io.github.namanwtf.kaon.ime.InputProfile.from(android.text.InputType.TYPE_CLASS_TEXT, 0, null, 0),
            )

        val ALL_ON = GestureConfig(
            flickUp = true, hints = true, flickDown = true, swipeLeftDelete = true,
            swipeRightUndo = false, spaceTrackpad = true, longPressTrackpad = false,
        )
    }
}

