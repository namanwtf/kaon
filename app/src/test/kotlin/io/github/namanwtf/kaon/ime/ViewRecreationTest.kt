package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/**
 * A rotation, fold or unfold makes the system build the input view again (and start it again without saying so): the new
 * view must wear the chosen theme, and the keyboard must stay on the page the user was on.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ViewRecreationTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        val prefs = KaonPrefs.from(app)
        prefs.themeMode = ThemeMode.LIGHT
        prefs.dynamicColor = false
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun keyboardOf(group: ViewGroup) = group.getChildAt(1) as KeyboardView
    private fun stripOf(group: ViewGroup) = group.getChildAt(0) as SuggestionStripView

    private fun pixelAtTopLeft(v: View, widthPx: Int = 1080): Int {
        v.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val bmp = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp.getPixel(0, 0)
    }

    private fun attachInputConnection() {
        val ic = BaseInputConnection(root, false)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, ic)
                    return
                }
            }
            c = c.superclass
        }
        error("no mInputConnection field to set")
    }

    private fun startField(inputType: Int = InputType.TYPE_CLASS_TEXT, fieldId: Int = 3, restarting: Boolean = false) {
        val info = EditorInfo().apply { this.inputType = inputType; this.fieldId = fieldId; packageName = "some.app" }
        attachInputConnection()
        service.onStartInputView(info, restarting)
    }

    @Test
    fun aRecreatedViewWearsTheChosenTheme() {
        val light = KeyboardThemes.kaonLight()
        assertTrue(KeyboardThemes.kaonDark().background != light.background, "the two themes differ")

        root = service.onCreateInputView() as ViewGroup
        assertEquals(light.background, (root.background as ColorDrawable).color)
        assertEquals(light.background, pixelAtTopLeft(keyboardOf(root)))
        assertEquals(light.stripBackground, pixelAtTopLeft(stripOf(root)))

        // the system rebuilds the view after a rotation, fold or unfold; the settings have not changed
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        val second = service.onCreateInputView() as ViewGroup
        assertNotSame(root, second)
        assertEquals(light.background, (second.background as ColorDrawable).color, "the new root has the background")
        assertEquals(light.background, pixelAtTopLeft(keyboardOf(second)), "the new keys wear the chosen theme")
        assertEquals(light.stripBackground, pixelAtTopLeft(stripOf(second)), "and so does the new suggestion strip")
    }

    @Test
    fun aConfigurationChangeInTheSameFieldKeepsTheSymbolsPage() {
        root = service.onCreateInputView() as ViewGroup
        startField()
        keyboardOf(root).listener!!.onLayerSwitch(LayerKind.SYMBOLS1)
        assertEquals(LayerKind.SYMBOLS1, keyboardOf(root).currentLayout!!.kind)

        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        startField(restarting = false) // the system says "new", it is the same field
        assertEquals(LayerKind.SYMBOLS1, keyboardOf(root).currentLayout!!.kind, "still on the symbols page")
    }

    @Test
    fun aNewFieldStillStartsOnTheLettersPage() {
        root = service.onCreateInputView() as ViewGroup
        startField(fieldId = 3)
        keyboardOf(root).listener!!.onLayerSwitch(LayerKind.SYMBOLS1)

        startField(fieldId = 4) // no configuration change: another field
        assertEquals(LayerKind.LETTERS, keyboardOf(root).currentLayout!!.kind)
    }

    @Test
    fun aConfigurationChangeThenAnotherFieldStartsOnTheLettersPage() {
        root = service.onCreateInputView() as ViewGroup
        startField(fieldId = 3)
        keyboardOf(root).listener!!.onLayerSwitch(LayerKind.SYMBOLS1)

        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        startField(fieldId = 9)
        assertEquals(LayerKind.LETTERS, keyboardOf(root).currentLayout!!.kind)
    }

    @Test
    fun aKeyboardThatIsNotOnScreenTreatsTheNextStartAsANewField() {
        root = service.onCreateInputView() as ViewGroup
        startField()
        keyboardOf(root).listener!!.onLayerSwitch(LayerKind.SYMBOLS1)
        service.onWindowHidden()

        service.onConfigurationChanged(Configuration(app.resources.configuration)) // while hidden
        root = service.onCreateInputView() as ViewGroup
        startField()
        assertEquals(LayerKind.LETTERS, keyboardOf(root).currentLayout!!.kind)
    }

    private fun lockCapsOn(view: KeyboardView) {
        // two quick taps on shift, as the touch handling does (the machine is private to the view)
        val f = KeyboardView::class.java.getDeclaredField("shift").apply { isAccessible = true }
        val machine = f.get(view) as io.github.namanwtf.kaon.keyboard.ShiftStateMachine
        machine.onShiftDown(); machine.onShiftUp(1_000)
        machine.onShiftDown(); machine.onShiftUp(1_100)
    }

    @Test
    fun aConfigurationChangeInTheSameFieldKeepsCapsLock() {
        root = service.onCreateInputView() as ViewGroup
        startField()
        lockCapsOn(keyboardOf(root))
        assertEquals(ShiftState.LOCKED, keyboardOf(root).shiftState)

        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        startField()
        assertEquals(ShiftState.LOCKED, keyboardOf(root).shiftState, "caps lock survives the fold or rotation")
    }

    @Test
    fun anotherFieldStartsWithShiftOffEvenAfterAConfigurationChange() {
        root = service.onCreateInputView() as ViewGroup
        startField(fieldId = 3)
        lockCapsOn(keyboardOf(root))

        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        startField(fieldId = 9)
        assertEquals(ShiftState.OFF, keyboardOf(root).shiftState)
    }
}
