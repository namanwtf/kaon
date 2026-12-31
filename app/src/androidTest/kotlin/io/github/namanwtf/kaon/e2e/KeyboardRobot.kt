package io.github.namanwtf.kaon.e2e

import android.app.Instrumentation
import android.graphics.PointF
import android.graphics.Rect
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.dictation.voiceOffered
import io.github.namanwtf.kaon.ime.InputViewEvents
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardGeometry
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.KeyboardMetrics
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.theme.SystemPalette
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.testing.EditorTestActivity
import java.util.concurrent.atomic.AtomicReference

/**
 * Drives the real Kaon keyboard on a device the way a finger would, and reads what arrived in the text field.
 *
 * The keyboard is one canvas view whose keys are virtual accessibility nodes (found one by one with a full tree dump each,
 * which is slow), so the robot takes only the view's bounds, found by its content description, and computes where every key sits with the keyboard's own
 * [KeyboardGeometry], fed with the same layout file, gap and paddings the view uses. Taps and strokes are then injected as
 * touch events at those coordinates. The robot follows which page is showing (letters, symbols) because it is the one
 * pressing the page-switch keys; it supports plain text fields only (the layout for number or email fields differs).
 *
 * Nothing here sleeps for a fixed time: the waits poll a condition (see [Waits]).
 */
class KeyboardRobot(
    private val instrumentation: Instrumentation,
    private val scenario: ActivityScenario<EditorTestActivity>,
    private val language: String = LayoutRepository.DEFAULT_LANGUAGE,
) {
    private val context = instrumentation.targetContext
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val prefs = KaonPrefs.from(context)
    private val repo = LayoutRepository(AssetLayoutSource(context.assets))
    private val density = context.resources.displayMetrics.density
    private val touch = TouchInjector(instrumentation.uiAutomation)
    private val keyboardDescription = context.getString(R.string.keyboard_description)

    /** The page the robot believes is showing; changes only through [switchLayer]. */
    var layer: LayerKind = LayerKind.LETTERS
        private set

    private var bounds: Rect? = null
    private var geometry: KeyboardGeometry? = null
    private var geometryLayout: KeyboardLayout? = null

    // ---- the keyboard on screen ----

    /** Waits until the keyboard is on screen and has stopped moving; returns its bounds in screen pixels. */
    fun awaitKeyboard(): Rect {
        val found = Waits.poll("the Kaon keyboard (content description '$keyboardDescription') to appear", Waits.SLOW_TIMEOUT_MS) {
            visibleBounds()?.takeIf { it.width() > 0 && it.height() > 0 }
        }
        // stable = the same bounds in every sample for STABLE_MS (each sample is a full accessibility tree query), and still
        // the same once the field has settled: a new connection given to the field just after the keyboard appears can lay the
        // keyboard out again (for a moment without the navigation bar's inset, 48 dp lower), and taps computed from the bounds
        // read before it landed on the navigation bar (home: the app left, the next touch refused) or on the wrong row
        var previous = found
        var stable: Rect
        val deadline = SystemClock.uptimeMillis() + Waits.SLOW_TIMEOUT_MS
        val moves = ArrayList<String>()
        while (true) {
            var since = SystemClock.uptimeMillis()
            stable = Waits.poll("the keyboard to stop moving", Waits.DEFAULT_TIMEOUT_MS) {
                val now = visibleBounds()
                val t = SystemClock.uptimeMillis()
                if (now == null || now != previous) {
                    if (now != null) previous = now
                    since = t
                    null
                } else if (t - since >= STABLE_MS) now else null
            }
            // the field settled: its input view started and the system has not finished or started it again for a while (an
            // app or the system may give the field a new connection just after the keyboard appears; keys touched across that
            // used to be lost)
            try {
                Waits.until("the field's input to settle") {
                    InputViewEvents.started && SystemClock.uptimeMillis() - InputViewEvents.lastAtMs >= SETTLE_MS
                }
            } catch (e: AssertionError) {
                throw AssertionError(e.message + "\n" + Waits.inputViewHistory(), e)
            }
            val after = visibleBounds()
            if (after == stable) break
            moves += "from $stable to $after"
            TouchInjector.note("robot: the keyboard moved from $stable to $after after the field had settled")
            // once (a relayout as the field gets its new connection) is waited out and reported; a keyboard that keeps
            // jumping once the field is settled is a bug of its own, and fails here rather than in whatever is typed next
            if (moves.size > MAX_MOVES_AFTER_SETTLE || SystemClock.uptimeMillis() > deadline) {
                throw AssertionError(
                    "the keyboard moved ${moves.size} times after the field had settled (at most $MAX_MOVES_AFTER_SETTLE " +
                        "are waited out): ${moves.joinToString("; ")}\n" + Waits.inputViewHistory(),
                )
            }
            if (after != null) previous = after
        }
        if (moves.isNotEmpty()) RobotReport.keyboardMoved(moves)
        // the first frames after the window appears are where auto-capitalisation and the layout settle
        Waits.frames(2)
        TouchInjector.note("robot: the keyboard is at $stable, taps are computed from there")
        bounds = stable
        geometry = null
        return stable
    }

    /**
     * Where the accessibility tree puts the key whose description is [description] (a letter key's description is its
     * label, e.g. "q"), or null. The keyboard exposes every key as a virtual view for TalkBack; the tests use this to check
     * that the positions they compute are the real ones, and it is the fallback to reach for when debugging.
     */
    fun accessibilityBounds(description: String): Rect? =
        device.findObject(By.desc(description))?.visibleBounds

    private fun visibleBounds(): Rect? =
        device.findObject(By.desc(keyboardDescription))?.visibleBounds

    /**
     * The layout the keyboard shows right now, as far as the robot knows: with the microphone key exactly when the keyboard
     * adds it to a plain text field ([voiceOffered]: the "Microphone key" setting on, and a phone that can run voice typing).
     * [ImeRule] switches that setting off, so most tests type on the layout without it; a test that turns it on gets the key.
     */
    fun layout(): KeyboardLayout =
        repo.resolve(language, layer, FieldVariant.TEXT, prefs.numberRow, voiceKey = voiceOffered(prefs.voiceKey, fieldAllowsDictation = true))

    /** Height the keyboard view has for [rows] rows, by the same formula the view uses. */
    fun expectedHeightPx(rows: Int): Float {
        val rowH = KeyboardMetrics.rowHeightPx(density, prefs.keyHeightPercent, rows, context.resources.displayMetrics.heightPixels)
        return KeyboardGeometry.totalHeight(rows, rowH, PAD_TOP_DP * density, PAD_BOTTOM_DP * density)
    }

    /** Turns the number row on or off in the settings and waits until the keyboard has become taller or shorter. */
    fun setNumberRow(on: Boolean) {
        prefs.numberRow = on
        val rows = layout().rows.size
        Waits.until("the keyboard to show $rows rows (number row ${if (on) "on" else "off"})") {
            val b = visibleBounds()
            if (b != null && kotlin.math.abs(b.height() - expectedHeightPx(rows)) <= 2f) {
                bounds = b
                geometry = null
                true
            } else false
        }
        Waits.frames(2)
    }

    private fun geometryNow(): KeyboardGeometry {
        val layout = layout()
        val cached = geometry
        if (cached != null && geometryLayout === layout) return cached
        val b = bounds ?: awaitKeyboard()
        val gap = SystemPalette.resolve(context, prefs).keyGapDp * density
        val padTop = PAD_TOP_DP * density
        val rowHeight = (b.height() - padTop - PAD_BOTTOM_DP * density) / layout.rows.size
        val g = KeyboardGeometry()
        g.layout(layout, b.width().toFloat(), 0f, b.width().toFloat(), rowHeight, gap, gap, gap * 0.5f, padTop)
        geometry = g
        geometryLayout = layout
        return g
    }

    /** Key height in pixels (row height without the gap): the unit gestures are measured in. */
    fun keyHeightPx(): Float = geometryNow().let { it.keyHeight(0) }

    /** From the centre of one letter key to the centre of the next: what a finger crosses per key (the slide from backspace counts so). */
    fun keyPitchPx(): Float = center(indexOfText("g")).x - center(indexOfText("f")).x

    // ---- finding keys ----

    /** Index of the key that types [text] on the current page; fails if there is none. */
    fun indexOfText(text: String): Int {
        val i = layout().keys.indexOfFirst { it.isTypingKey && it.text == text }
        check(i >= 0) { "no key types '$text' on page $layer of $language" }
        return i
    }

    fun indexOfType(type: KeyType, target: LayerKind? = null): Int {
        val i = layout().keys.indexOfFirst { it.type == type && (target == null || it.target == target) }
        check(i >= 0) { "no $type key${target?.let { " to $it" } ?: ""} on page $layer" }
        return i
    }

    /** Where key [index] is on the screen (its centre). */
    fun center(index: Int): PointF {
        val g = geometryNow()
        val b = bounds ?: awaitKeyboard()
        return PointF(b.left + g.centerX(index), b.top + g.centerY(index))
    }

    // ---- tapping ----

    fun tapIndex(index: Int) {
        val p = center(index)
        touch.tap(p.x, p.y)
    }

    fun tapText(text: String) = tapIndex(indexOfText(text))
    fun space() = tapIndex(indexOfType(KeyType.SPACE))
    fun backspace() = tapIndex(indexOfType(KeyType.DELETE))
    fun shift() = tapIndex(indexOfType(KeyType.SHIFT))

    /** Taps the page-switch key that leads to [target] and waits for the keyboard to have redrawn that page. */
    fun switchLayer(target: LayerKind) {
        tapIndex(indexOfType(KeyType.LAYER_SWITCH, target))
        layer = target
        Waits.frames(2)
    }

    /**
     * Types [text] one key at a time: lower-case letters, digits and punctuation that exist as keys on the current page,
     * spaces, and capital letters (shift first). Page switches are up to the caller.
     */
    fun type(text: String) {
        for (c in text) {
            when {
                c == ' ' -> space()
                c.isUpperCase() -> { shift(); tapText(c.lowercaseChar().toString()) }
                else -> tapText(c.toString())
            }
        }
    }

    // ---- strokes ----

    /** Slides one finger through the letter keys of [word] (consecutive repeats count once), like swipe typing. */
    fun swipe(word: String) {
        val points = ArrayList<PointF>()
        for (ch in word) {
            val p = center(indexOfText(ch.toString()))
            val last = points.lastOrNull()
            if (last == null || last.x != p.x || last.y != p.y) points.add(p)
        }
        touch.stroke(points, stepPx = SWIPE_STEP_DP * density)
    }

    /** Drags from the centre of key [index] by ([dxKeyHeights], [dyKeyHeights]) key heights, taking about [durationMs]. */
    fun dragFrom(index: Int, dxKeyHeights: Float, dyKeyHeights: Float, durationMs: Long) {
        val from = center(index)
        val unit = keyHeightPx()
        touch.drag(from, PointF(from.x + dxKeyHeights * unit, from.y + dyKeyHeights * unit), durationMs)
    }

    // ---- the text field ----

    private fun <T> onEditor(read: (android.widget.EditText) -> T): T {
        val out = AtomicReference<T>()
        scenario.onActivity { out.set(read(it.editor)) }
        return out.get()
    }

    fun text(): String = onEditor { it.text.toString() }
    fun cursor(): Int = onEditor { it.selectionStart }

    fun clearText() {
        scenario.onActivity { it.editor.setText("") }
    }

    /** Waits until the field holds exactly [expected] (text reaches the field through the keyboard's asynchronous commits). */
    fun assertText(expected: String, timeoutMs: Long = Waits.DEFAULT_TIMEOUT_MS) {
        Waits.untilEquals("text in the field", expected, timeoutMs) { text() }
    }

    /**
     * What the field holds once every touch injected so far has been handled. Touches and the commits they cause are
     * handled in order, so a sentinel letter that has arrived means everything before it has too; this is how a test
     * checks that something did NOT happen without waiting a guessed time. The sentinel is removed from the result.
     */
    fun textAfterEverythingSoFar(): String {
        tapText(SENTINEL)
        Waits.until("the sentinel '$SENTINEL' to arrive in the field") { text().endsWith(SENTINEL) }
        return text().dropLast(1)
    }

    /** Tells the robot which page the keyboard is on after something other than [switchLayer] changed it (a gesture). */
    fun expectLayer(target: LayerKind) {
        layer = target
        Waits.frames(2)
    }

    /** Opens Android's own keyboard picker over the field (InputMethodManager.showInputMethodPicker, from the focused app). */
    fun showInputMethodPicker() {
        scenario.onActivity { it.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showInputMethodPicker() }
    }

    /** Asks the activity to show the keyboard again. */
    fun showKeyboard() {
        scenario.onActivity { it.showKeyboard() }
    }

    companion object {
        // KeyboardView.updateMetrics()
        private const val SENTINEL = "z"
        private const val STABLE_MS = 300L

        /** How long the field's input view must have stayed started before a test touches the keys. */
        private const val SETTLE_MS = 300L

        /** Moves of the keyboard after the field has settled that [awaitKeyboard] waits out (each one reported). */
        private const val MAX_MOVES_AFTER_SETTLE = 2
        const val PAD_TOP_DP = 4f
        const val PAD_BOTTOM_DP = 6f

        /** Distance between injected move events of a swipe, in dp, at one event every [TouchInjector.STEP_MS]. */
        const val SWIPE_STEP_DP = 6f
    }
}
