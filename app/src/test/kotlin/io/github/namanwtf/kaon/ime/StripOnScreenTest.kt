package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyboardView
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
import kotlin.test.assertTrue

/**
 * The owner's phone showed 0.1.6 with an empty black band where the suggestions belong, even with the toolbar on. The whole
 * keyboard (strip and keys together, as the system draws the window) is rendered here and the band is looked at: the strip
 * must be visible on screen, not only when it is drawn alone.
 *
 * Root cause: the window's column lets the keys' previews rise into the strip (clipChildren = false), so a child is not clipped
 * to its own bounds, and the keys painted their background with drawColor, which fills everything it may draw on: the strip
 * above, drawn first, was painted over.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class StripOnScreenTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        val prefs = KaonPrefs.from(app)
        prefs.themeMode = ThemeMode.DARK
        prefs.dynamicColor = false
        prefs.amoledBlack = true
        prefs.toolbarButton = true
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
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

    private fun startField() {
        attachInputConnection()
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 1; packageName = "chat.app" }, false)
    }

    private fun strip() = root.getChildAt(0) as SuggestionStripView

    /** Pixels of the strip's band, in the picture of the whole window, that are not the strip's background. */
    private fun inkInStripBand(): Int {
        val w = 1080
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val s = strip()
        val bg = KeyboardThemes.kaonDark(amoled = true).stripBackground
        var n = 0
        for (y in s.top until s.bottom) for (x in 0 until bmp.width) if (bmp.getPixel(x, y) != bg) n++
        return n
    }

    @Test
    fun theToolbarIsVisibleInTheWholeWindowAtFieldStart() {
        startField()
        assertTrue(strip().visibility == View.VISIBLE)
        assertTrue(inkInStripBand() > 1000, "the strip band is blank: ${inkInStripBand()} pixels")
    }

    @Test
    fun theKeysDrawNothingOutsideTheirOwnBounds() {
        startField()
        val kv = root.getChildAt(1) as KeyboardView
        kv.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        kv.layout(0, 0, 1080, kv.measuredHeight)
        val margin = 100
        val bmp = Bitmap.createBitmap(1080, kv.measuredHeight + margin, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(0f, margin.toFloat())
        kv.draw(c)
        var n = 0
        for (y in 0 until margin) for (x in 0 until 1080) if (bmp.getPixel(x, y) != 0) n++
        assertTrue(n == 0, "the keys painted $n pixels above themselves, over the strip")
    }
}
