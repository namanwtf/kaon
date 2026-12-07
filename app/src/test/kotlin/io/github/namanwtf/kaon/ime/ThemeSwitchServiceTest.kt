package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.theme.Backdrop
import io.github.namanwtf.kaon.keyboard.theme.BackdropDrawable
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.keyboard.theme.ThemeSources
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Switching themes with the keyboard open: the keys, the strip and the whole column follow at once (through the preference
 * listener, as when the gallery is tapped in the settings), a backdrop is drawn once for the whole area, and a fold or
 * unfold (a new input view) keeps it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ThemeSwitchServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var prefs: KaonPrefs
    private lateinit var root: ViewGroup

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        prefs = KaonPrefs.from(app)
        prefs.themeMode = ThemeMode.LIGHT
        prefs.dynamicColor = false
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        startField()
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun keyboardOf(group: ViewGroup) = group.getChildAt(1) as KeyboardView
    private fun stripOf(group: ViewGroup) = group.getChildAt(0) as SuggestionStripView

    /** Lets the posted settings change and the theme's fade run to the end. */
    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
    }

    private fun render(v: View, widthPx: Int = 1080): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val bmp = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp
    }

    private fun startField() {
        val ic = BaseInputConnection(root, false)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                f.isAccessible = true
                f.set(service, ic)
            }
            c = c.superclass
        }
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 3; packageName = "some.app" }, false)
    }

    @Test
    fun anUntouchedSettingsStoreLooksExactlyAs018() {
        val light = KeyboardThemes.kaonLight()
        assertEquals(light.background, (root.background as ColorDrawable).color)
        assertEquals(light.background, render(keyboardOf(root)).getPixel(0, 0))
    }

    @Test
    fun aSolidThemePickedWhileTheKeyboardIsOpenIsUsedAtOnce() {
        prefs.keyboardTheme = "sage"
        settle()
        val sage = ThemeGallery.byId("sage")!!.build(false, false, ThemeSources(null, null))
        assertEquals(sage.background, (root.background as ColorDrawable).color)
        assertEquals(sage.background, render(keyboardOf(root)).getPixel(0, 0))
        assertEquals(sage.stripBackground, render(stripOf(root)).getPixel(0, 0))
    }

    @Test
    fun aBackdropIsDrawnOnceBehindTheWholeAreaAndTheViewsLeaveItShowing() {
        prefs.keyboardTheme = "aurora"
        settle()
        val d = root.background as BackdropDrawable
        assertTrue(d.backdrop is Backdrop.Gradient)
        // the keyboard view paints nothing under its keys: a corner pixel is clear
        assertEquals(0, render(keyboardOf(root)).getPixel(0, 0) ushr 24, "the keys' view is clear between the keys")
        // the whole column, strip and keys, shows the gradient: its two ends differ
        val all = render(root)
        val left = all.getPixel(2, all.height - 2)
        val right = all.getPixel(all.width - 3, 2)
        assertTrue(left != right, "a gradient across the whole area")
        assertEquals(0xFF, left ushr 24)
        // drawing again prepares nothing again
        val before = d.prepared
        render(root)
        render(root)
        assertEquals(before, d.prepared)
    }

    @Test
    fun aFoldOrUnfoldKeepsTheBackdropAndGoingBackToKaonRestoresThePlainColour() {
        prefs.keyboardTheme = "dunes"
        settle()
        assertTrue(root.background is BackdropDrawable)
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        val second = service.onCreateInputView() as ViewGroup
        assertNotSame(root, second)
        assertTrue((second.background as BackdropDrawable).backdrop is Backdrop.Pattern, "the new view wears the texture")
        root = second
        startField()
        prefs.keyboardTheme = ThemeGallery.KAON
        settle()
        assertEquals(KeyboardThemes.kaonLight().background, (root.background as ColorDrawable).color)
        assertEquals(KeyboardThemes.kaonLight().background, render(keyboardOf(root)).getPixel(0, 0))
    }

    @Test
    fun keyOptionsReachTheOpenKeyboard() {
        val kv = keyboardOf(root)
        render(kv)
        val before = kv.keyWidthPx()
        prefs.keyGap = "wide"
        prefs.keyBorders = true
        settle()
        render(kv)
        assertTrue(kv.keyWidthPx() < before, "wider gaps, narrower keys: ${kv.keyWidthPx()} < $before")
        // an outline is drawn round the first key: its edge is darker than its middle on Kaon light
        val bmp = render(kv)
        val r = android.graphics.Rect()
        assertTrue(kv.keyRect(0, r))
        val edge = (r.top..r.top + 2).map { bmp.getPixel(r.centerX(), it) }.minBy { KeyboardThemes.luminance(it) }
        // without an outline the edge is the white key or the light background; the outline is darker than both
        assertTrue(KeyboardThemes.luminance(edge) < KeyboardThemes.luminance(KeyboardThemes.kaonLight().background), "an outline at the key's edge")
    }
}
