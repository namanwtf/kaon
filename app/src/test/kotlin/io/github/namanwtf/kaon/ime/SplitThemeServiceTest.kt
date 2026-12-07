package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.theme.Backdrop
import io.github.namanwtf.kaon.keyboard.theme.BackdropDrawable
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.keyboard.theme.ThemeSources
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
 * The split keyboard wears the theme: on an unfolded screen the two halves have the theme's key colours, the gap between them
 * is the theme's background, and with a backdrop (gradient, texture, photo) the gap is clear so the picture behind the whole
 * keyboard area shows through it, as everywhere between the keys.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w840dp-h700dp")
class SplitThemeServiceTest {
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

    private fun keyboard() = root.getChildAt(1) as KeyboardView

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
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

    private fun measure() {
        val w = (840 * app.resources.displayMetrics.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    private fun render(v: View): Bitmap {
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp
    }

    /** A point in the gap between the halves, in the keyboard view (the middle of the widest space in the row of A). */
    private fun gapPoint(): Pair<Int, Int> {
        val kv = keyboard()
        val l = kv.currentLayout!!
        val a = l.keys.indices.first { l.keys[it].type == KeyType.LETTER && l.keys[it].text == "a" }
        val ra = Rect().also { assertTrue(kv.keyRect(a, it)) }
        val inRow = l.keys.indices.map { i -> Rect().also { kv.keyRect(i, it) } }
            .filter { it.top == ra.top && !it.isEmpty }.sortedBy { it.left }
        var best = 0
        var x = 0
        for (i in 0 until inRow.size - 1) {
            val g = inRow[i + 1].left - inRow[i].right
            if (g > best) { best = g; x = (inRow[i].right + inRow[i + 1].left) / 2 }
        }
        assertTrue(best > 20 * app.resources.displayMetrics.density, "a real gap between the halves ($best px)")
        return x to ra.centerY()
    }

    /** The middle of the key labelled [text] (the first copy), in the keyboard view. */
    private fun keyMiddle(text: String): Pair<Int, Int> {
        val kv = keyboard()
        val l = kv.currentLayout!!
        val i = l.keys.indices.first { l.keys[it].type == KeyType.LETTER && l.keys[it].text == text }
        val r = Rect().also { kv.keyRect(i, it) }
        // beside the letter, inside the key: the fill, not the glyph
        return (r.left + r.width() / 8) to (r.top + r.height() / 8)
    }

    @Test
    fun aSolidThemeColoursTheHalvesAndTheGap() {
        prefs.keyboardTheme = "sage"
        settle()
        measure()
        assertTrue(keyboard().isSplit)
        val sage = ThemeGallery.byId("sage")!!.build(false, false, ThemeSources(null, null))
        assertEquals(sage.background, (root.background as ColorDrawable).color)
        val bmp = render(keyboard())
        val (gx, gy) = gapPoint()
        assertEquals(sage.background, bmp.getPixel(gx, gy), "the gap is the theme's background")
        for (letter in listOf("q", "p")) {
            val (x, y) = keyMiddle(letter)
            assertEquals(sage.keyFill, bmp.getPixel(x, y), "$letter: the theme's key colour on both halves")
        }
    }

    @Test
    fun aBackdropShowsThroughTheGap() {
        prefs.keyboardTheme = "aurora"
        settle()
        measure()
        assertTrue(keyboard().isSplit)
        val d = root.background as BackdropDrawable
        assertTrue(d.backdrop is Backdrop.Gradient)
        val (gx, gy) = gapPoint()
        assertEquals(0, render(keyboard()).getPixel(gx, gy) ushr 24, "the keys' view paints nothing in the gap")
        // the whole column there is the backdrop's own picture
        val kv = keyboard()
        val all = render(root)
        val behind = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, root.width, root.height)
        d.draw(Canvas(behind))
        val x = kv.left + gx
        val y = kv.top + gy
        assertEquals(0xFF, all.getPixel(x, y) ushr 24)
        assertEquals(behind.getPixel(x, y), all.getPixel(x, y), "the gap shows the backdrop")
    }
}
