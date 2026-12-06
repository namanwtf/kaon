package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.EnterAction
import io.github.namanwtf.kaon.ime.EnterKind
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The canvas keyboard on a simulated device: nothing may throw before the first layout, and touches do what they should. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeyboardViewTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val layout = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)

    private class Recorder : KeyboardListener {
        val texts = ArrayList<String>()
        var switches = 0
        var pickers = 0
        var deletes = 0
        override fun onText(text: String, key: KeyDef, fromPopup: Boolean) { texts += text }
        override fun onDelete(repeatCount: Int) { deletes++ }
        override fun onSpace() {}
        override fun onEnter() {}
        override fun onLayerSwitch(target: LayerKind) {}
        override fun onLanguageSwitch() { switches++ }
        override fun onLanguagePicker() { pickers++ }
        override fun onShiftChanged(state: ShiftState) {}
        override fun onOneHandedExit() {}
    }

    private fun laidOut(view: KeyboardView = KeyboardView(context)): KeyboardView {
        view.setLayout(layout)
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    /** In a window, so that delayed callbacks (long press, auto repeat) run. */
    private fun attached(): KeyboardView {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = KeyboardView(activity)
        activity.setContentView(view)
        return laidOut(view)
    }

    private fun centreOf(view: KeyboardView, type: KeyType): Pair<Float, Float> {
        val i = layout.keys.indexOfFirst { it.type == type }
        val r = Rect()
        assertTrue(view.keyRect(i, r))
        return r.exactCenterX() to r.exactCenterY()
    }

    private fun centreOfLetter(view: KeyboardView, letter: String): Pair<Float, Float> {
        val i = layout.keys.indexOfFirst { it.type == KeyType.LETTER && it.text == letter }
        val r = Rect()
        assertTrue(view.keyRect(i, r))
        return r.exactCenterX() to r.exactCenterY()
    }

    private fun touch(view: View, action: Int, x: Float, y: Float, t: Long = SystemClock.uptimeMillis()) {
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    // ---- before the first layout ----

    @Test
    fun theSpaceLabelCanBeSetBeforeTheViewIsMeasured() {
        val view = KeyboardView(context)
        view.setLayout(layout)
        view.spaceLabel = "English (US)" // used to index the empty geometry
        view.spaceLabel = ""
    }

    @Test
    fun theSpaceLabelCanBeSetBeforeAnyLayoutIsSet() {
        KeyboardView(context).spaceLabel = "English"
    }

    @Test
    fun everyPublicSettingCanBeChangedBeforeTheViewIsMeasured() {
        val view = KeyboardView(context)
        view.keyPreviewEnabled = false
        view.longPressDelayMs = 500
        view.heightPercent = 120
        view.oneHanded = OneHandedMode.LEFT
        view.oneHanded = OneHandedMode.OFF
        view.setTheme(KeyboardThemes.kaonLight(), animate = true)
        view.setTheme(KeyboardThemes.kaonDark(amoled = true), animate = false)
        view.setEnterAction(EnterAction(EnterKind.SEARCH, 3))
        view.applyAutoShift(AutoShift.ONCE)
        view.applyAutoShift(AutoShift.LOCK)
        view.applyAutoShift(AutoShift.NONE)
        view.resetShift()
        view.cancelTouches()
        view.swipeHost = null
        assertFalse(view.keyRect(0, Rect()))
        view.setLayout(layout)
        view.setEnterAction(EnterAction(EnterKind.SEND, 4)) // keys exist now, the geometry does not
        view.spaceLabel = "x"
        view.applyAutoShift(AutoShift.ONCE)
        view.resetShift()
        view.cancelTouches()
        assertFalse(view.keyRect(0, Rect()))
    }

    @Test
    fun aSwipeHostSetBeforeLayoutHearsTheLetterKeysAfterwards() {
        val view = KeyboardView(context)
        var heard: LetterKeyGeometry? = null
        view.swipeHost = object : SwipeTypingHost {
            override fun isEnabled() = true
            override fun onLetterKeys(geometry: LetterKeyGeometry) { heard = geometry }
            override fun onStrokeStart(x: Float, y: Float, timeMs: Long) {}
            override fun onStrokePoint(x: Float, y: Float, timeMs: Long) {}
            override fun onStrokeEnd(x: Float, y: Float, timeMs: Long, shifted: Boolean) = false
            override fun onStrokeCancel() {}
        }
        assertEquals(null, heard)
        laidOut(view)
        assertEquals(26, heard?.letters?.size)
    }

    @Test
    fun settingsCanChangeAfterLayoutToo() {
        val view = laidOut()
        view.spaceLabel = "Deutsch"
        view.setEnterAction(EnterAction(EnterKind.GO, 2))
        view.heightPercent = 80
        view.oneHanded = OneHandedMode.RIGHT
        view.setLayout(SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.SYMBOLS1, FieldVariant.TEXT, false))
        view.spaceLabel = "again"
        // changed on purpose (it used to answer with the old page's rectangles): until the new page is measured nothing may
        // index its keys with the old geometry
        assertFalse(view.keyRect(0, Rect()))
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        assertTrue(view.keyRect(0, Rect()))
    }

    // ---- touches ----

    @Test
    fun tappingALetterTypesIt() {
        val view = laidOut()
        val rec = Recorder().also { view.listener = it }
        val (x, y) = centreOfLetter(view, "q")
        touch(view, MotionEvent.ACTION_DOWN, x, y)
        touch(view, MotionEvent.ACTION_UP, x, y)
        assertEquals(listOf("q"), rec.texts)
    }

    @Test
    fun aOneShotShiftIsLoweredBeforeTheListenerRunsSoItCanRaiseItAgain() {
        val view = laidOut()
        val rec = object : KeyboardListener by Recorder() {
            override fun onText(text: String, key: KeyDef, fromPopup: Boolean) {
                // like a quote at the start of a sentence: the typing logic asks for a capital again
                view.applyAutoShift(AutoShift.ONCE)
            }
        }
        view.listener = rec
        view.applyAutoShift(AutoShift.ONCE)
        assertEquals(ShiftState.ONCE, view.shiftState)
        val (x, y) = centreOfLetter(view, "q")
        touch(view, MotionEvent.ACTION_DOWN, x, y)
        touch(view, MotionEvent.ACTION_UP, x, y)
        assertEquals(ShiftState.ONCE, view.shiftState)
    }

    @Test
    fun longPressingTheGlobeOpensThePickerAndDoesNotAlsoSwitchLanguageOnRelease() {
        val view = attached()
        view.longPressDelayMs = 300
        val rec = Recorder().also { view.listener = it }
        val (x, y) = centreOf(view, KeyType.LANGUAGE_SWITCH)
        touch(view, MotionEvent.ACTION_DOWN, x, y)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        assertEquals(1, rec.pickers)
        touch(view, MotionEvent.ACTION_UP, x, y)
        assertEquals(0, rec.switches)
    }

    @Test
    fun tappingTheGlobeSwitchesLanguage() {
        val view = laidOut()
        val rec = Recorder().also { view.listener = it }
        val (x, y) = centreOf(view, KeyType.LANGUAGE_SWITCH)
        touch(view, MotionEvent.ACTION_DOWN, x, y)
        touch(view, MotionEvent.ACTION_UP, x, y)
        assertEquals(1, rec.switches)
        assertEquals(0, rec.pickers)
    }

    @Test
    fun hidingTheKeyboardStopsAHeldDeleteKey() {
        val view = attached()
        val rec = Recorder().also { view.listener = it }
        val (x, y) = centreOf(view, KeyType.DELETE)
        touch(view, MotionEvent.ACTION_DOWN, x, y)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertTrue(rec.deletes > 1, "auto repeat is running: ${rec.deletes}")
        view.cancelTouches()
        val after = rec.deletes
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(after, rec.deletes)
    }
}
