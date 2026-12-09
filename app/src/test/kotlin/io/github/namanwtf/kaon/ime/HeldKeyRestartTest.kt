package io.github.namanwtf.kaon.ime

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A key held while the app gives its field a new connection: the system finishes the input and starts it again in one go,
 * with the keyboard on screen. A plain press (the comma held for its popup, a held backspace) goes on in the same field;
 * a gesture (the slide from backspace) is ended while the field is still there; a key held while another field takes over,
 * or while there is no field, types nothing. The field's text lives in one [Editable] that every connection writes to, as a
 * real field's does.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class HeldKeyRestartTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var prefs: KaonPrefs
    private val text: Editable = Editable.Factory.getInstance().newEditable("")

    private val keyboard get() = root.getChildAt(1) as KeyboardView

    /** A connection to the one field: a new one is made for each start, as an app that reconnects its field does. */
    private inner class Connection : BaseInputConnection(root, true) {
        override fun getEditable(): Editable = text

        /** Backspace as a key, the way a text field takes it: the selection, or the character before the caret. */
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action != KeyEvent.ACTION_DOWN || event.keyCode != KeyEvent.KEYCODE_DEL) return super.sendKeyEvent(event)
            val s = selStart()
            val e = selEnd()
            if (s < e) text.delete(s, e) else if (s > 0) text.delete(s - 1, s)
            return true
        }
    }

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        prefs = KaonPrefs.from(app)
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        // on a window, as the keyboard is: the view's timers (the long press, the repeat of backspace) run only there
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(root)
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun attach(ic: InputConnection) {
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, ic)
                }
            }
            c = c.superclass
        }
    }

    private fun selStart() = Selection.getSelectionStart(text)
    private fun selEnd() = Selection.getSelectionEnd(text)

    /** The field as an app describes it when it starts, its selection where the text's is now. */
    private fun field(fieldId: Int = 3, selStart: Int = selStart(), selEnd: Int = selEnd()) = EditorInfo().apply {
        inputType = InputType.TYPE_CLASS_TEXT
        this.fieldId = fieldId
        packageName = "some.app"
        initialSelStart = selStart
        initialSelEnd = selEnd
    }

    /** Opens the field holding [initial], caret at its end, and lays the keyboard out. */
    private fun open(initial: String = "") {
        text.replace(0, text.length, initial)
        Selection.setSelection(text, text.length)
        attach(Connection())
        service.onStartInputView(field(), false)
        idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    /** The field tells the keyboard where its selection is, as it does after every change. */
    private fun reportSelection() {
        service.onUpdateSelection(-1, -1, selStart(), selEnd(), BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text))
    }

    /** What the system does when the app gives the field a new connection: the input ends and starts again at once. */
    private fun newConnection(info: () -> EditorInfo = { field() }) {
        reportSelection()
        service.onFinishInputView(true)
        startAgain(info())
    }

    private fun startAgain(info: EditorInfo = field()) {
        attach(Connection())
        service.onStartInputView(info, false)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    // ---- touching ----

    private var downAt = 0L
    private var x = 0f
    private var y = 0f

    private fun keyRect(type: KeyType): Rect {
        val l = keyboard.currentLayout!!
        val i = l.keys.indexOfFirst { it.type == type }
        val r = Rect()
        assertTrue(i >= 0 && keyboard.keyRect(i, r), "a $type key on the keyboard")
        return r
    }

    private fun down(type: KeyType) {
        val r = keyRect(type)
        x = r.exactCenterX()
        y = r.exactCenterY()
        downAt = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN)
    }

    private fun moveBy(dx: Float) {
        x += dx
        touch(MotionEvent.ACTION_MOVE)
    }

    private fun lift() {
        touch(MotionEvent.ACTION_UP)
        idle()
    }

    private fun touch(action: Int) {
        val e = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, x, y, 0)
        keyboard.dispatchTouchEvent(e)
        e.recycle()
    }

    /** Puts a finger on the comma and keeps it there past the long press: its popup opens. */
    private fun holdComma() {
        down(KeyType.COMMA)
        idleFor(prefs.longPressDelayMs + 100L)
    }

    /** The text and caret just after the touch-down on backspace, before the slide (what a slide taken back leaves). */
    private var beforeSlide = "" to -1

    /** Slides from backspace to the left, a few keys' worth: the words before the caret are selected, nothing deleted yet. */
    private fun slideFromBackspace() {
        down(KeyType.DELETE)
        idle()
        // the touch-down's delete (a key event here, which the slide does not take back: it stands, as for a tap)
        beforeSlide = text.toString() to selStart()
        val step = keyRect(KeyType.DELETE).height() / 4f
        repeat(40) {
            idleFor(8)
            moveBy(-step)
        }
        idle()
        assertTrue(selStart() < selEnd(), "the slide selected words: '$text' ${selStart()}..${selEnd()}")
    }

    // ---- a plain press goes on in the same field ----

    @Test
    fun aHeldCommaStillTypesWhenItsFieldGetsANewConnection() {
        open()
        holdComma()
        newConnection()
        lift()
        assertEquals(",", text.toString(), "the comma lands in the field, through its new connection")
    }

    @Test
    fun aHeldCommaWithoutAnyRestartTypesAsBefore() {
        open()
        holdComma()
        lift()
        assertEquals(",", text.toString())
    }

    @Test
    fun aHeldBackspaceGoesOnRepeatingAcrossTheNewConnectionAndStopsWhenTheFingerLifts() {
        open("hello world, this is long enough")
        down(KeyType.DELETE)
        idleFor(150)
        val before = text.length
        newConnection()
        idleFor(1_500)
        assertTrue(text.length < before, "the repeat went on in the field: '$text'")
        lift()
        val left = text.toString()
        idleFor(1_500)
        assertEquals(left, text.toString(), "the repeat stops when the finger lifts")
    }

    // ---- the shift ----

    @Test
    fun capsLockIsResetWhenTheFieldGetsANewConnectionWithNoFingerDown() {
        open("hello")
        keyboard.restoreShift(ShiftState.LOCKED)
        newConnection()
        assertTrue(keyboard.shiftState != ShiftState.LOCKED, "a plain reconnect starts the shift afresh, as any start does")
    }

    @Test
    fun capsLockStaysForAKeyHeldAcrossTheNewConnection() {
        open("hello")
        keyboard.restoreShift(ShiftState.LOCKED)
        holdComma()
        newConnection()
        assertEquals(ShiftState.LOCKED, keyboard.shiftState, "the held key keeps the shift it was pressed with")
        lift()
    }

    // ---- a gesture ends while the field is there ----

    @Test
    fun aSlideFromBackspaceAcrossTheNewConnectionPutsTheTextBack() {
        open("one two three")
        slideFromBackspace()
        newConnection()
        lift()
        assertEquals(beforeSlide.first, text.toString(), "nothing deleted by the slide")
        assertEquals(beforeSlide.second to beforeSlide.second, selStart() to selEnd(), "and nothing left selected for the next key to replace")
    }

    @Test
    fun aSlideFromBackspaceWhenTheKeyboardHidesPutsTheTextBack() {
        open("one two three")
        slideFromBackspace()
        reportSelection()
        service.onFinishInputView(false)
        service.onWindowHidden()
        idle()
        lift()
        assertEquals(beforeSlide.first, text.toString(), "nothing deleted by the slide")
        assertEquals(beforeSlide.second to beforeSlide.second, selStart() to selEnd(), "and nothing left selected")
    }

    // ---- no field, or another field: nothing typed ----

    @Test
    fun aKeyHeldWhileAnotherFieldTakesOverTypesNothing() {
        open()
        holdComma()
        newConnection { field(fieldId = 4) }
        lift()
        assertEquals("", text.toString(), "a key pressed for one field is never typed into another")
    }

    @Test
    fun aKeyHeldWhileAFieldOfTheSameKindWithAnotherSelectionTakesOverTypesNothing() {
        open("12")
        holdComma()
        // the next box of a code: the same kind, id and app, but its caret is not where the first box's was
        newConnection { field(selStart = 0, selEnd = 0) }
        lift()
        assertEquals("12", text.toString(), "the key is not typed into the other box")
    }

    @Test
    fun aKeyHeldWhenTheInputEndsAndStartsAgainOnlyLaterTypesNothing() {
        open()
        holdComma()
        reportSelection()
        service.onFinishInputView(true)
        idle() // the keyboard's own message queue runs: there was no field for the key, it is abandoned
        startAgain()
        lift()
        assertEquals("", text.toString())
    }

    @Test
    fun aKeyThatMovesBeforeTheFieldStartsAgainTypesNothing() {
        open()
        holdComma()
        reportSelection()
        service.onFinishInputView(true)
        moveBy(1f) // a touch event with no field: the held key is abandoned
        startAgain()
        lift()
        assertEquals("", text.toString())
    }
}
