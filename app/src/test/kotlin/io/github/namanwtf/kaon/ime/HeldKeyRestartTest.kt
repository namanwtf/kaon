package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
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
 * with the keyboard on screen. The comma held for its popup must still type its comma when the finger lifts (it used to type
 * nothing, which the emulator test of the comma hold caught now and then); a key held while another field takes over, or
 * while the input ends for good, is still abandoned.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class HeldKeyRestartTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var prefs: KaonPrefs
    private lateinit var ic: BaseInputConnection

    private val keyboard get() = root.getChildAt(1) as KeyboardView

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        prefs = KaonPrefs.from(app)
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        startField()
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun attachInputConnection() {
        ic = BaseInputConnection(root, true)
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

    private fun field(fieldId: Int = 3) =
        EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; this.fieldId = fieldId; packageName = "some.app" }

    private fun startField(fieldId: Int = 3) {
        attachInputConnection()
        service.onStartInputView(field(fieldId), false)
        idle()
    }

    /** What the system does when the app gives the field a new connection: the input ends and starts again at once. */
    private fun newConnection(fieldId: Int = 3) {
        service.onFinishInputView(true)
        attachInputConnection()
        service.onStartInputView(field(fieldId), false)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun text(): String = ic.getTextBeforeCursor(200, 0).toString() + ic.getTextAfterCursor(200, 0)

    private var downAt = 0L
    private val comma = Rect()

    /** Puts a finger on the comma and keeps it there past the long press: its popup opens. */
    private fun holdComma() {
        val l = keyboard.currentLayout!!
        val i = l.keys.indexOfFirst { it.type == KeyType.COMMA }
        assertTrue(i >= 0 && keyboard.keyRect(i, comma), "a comma on the keyboard")
        downAt = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, downAt)
        idleFor(prefs.longPressDelayMs + 100L)
    }

    private fun lift() {
        touch(MotionEvent.ACTION_UP, SystemClock.uptimeMillis())
        idle()
    }

    private fun touch(action: Int, at: Long) {
        val e = MotionEvent.obtain(downAt, at, action, comma.exactCenterX(), comma.exactCenterY(), 0)
        keyboard.dispatchTouchEvent(e)
        e.recycle()
    }

    @Test
    fun aHeldCommaStillTypesWhenItsFieldGetsANewConnection() {
        holdComma()
        newConnection()
        lift()
        assertEquals(",", text(), "the comma lands in the field, through its new connection")
    }

    @Test
    fun aHeldCommaWithoutAnyRestartTypesAsBefore() {
        holdComma()
        lift()
        assertEquals(",", text())
    }

    @Test
    fun aKeyHeldWhileAnotherFieldTakesOverTypesNothing() {
        holdComma()
        newConnection(fieldId = 4)
        lift()
        assertEquals("", text(), "a key pressed for one field is never typed into another")
    }

    @Test
    fun aLiftBetweenTheEndOfTheInputAndItsRestartTypesNothing() {
        holdComma()
        service.onFinishInputView(true)
        lift() // before anything else runs: there is no field to type into
        startField()
        assertEquals("", text(), "the press was abandoned, and nothing reaches the field that starts after")
    }

    @Test
    fun aKeyHeldWhenTheInputEndsForGoodTypesNothing() {
        holdComma()
        service.onFinishInputView(true)
        idle()
        lift()
        assertEquals("", text(), "with no field to type into, the press is abandoned")
    }
}
