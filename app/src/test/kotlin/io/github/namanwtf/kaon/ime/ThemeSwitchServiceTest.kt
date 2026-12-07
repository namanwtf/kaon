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

    // ---- the whole column in every theme (written out for review when KAON_SCREENSHOTS is set) ----

    /** A picture for the photo theme: a bright sky over a meadow, or a night street with a few lights. */
    private fun photoBytes(bright: Boolean): ByteArray {
        val w = 1600
        val h = 900
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        if (bright) {
            p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h * 0.6f, 0xFF9CCBF2.toInt(), 0xFFE6F2FB.toInt(), android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h * 0.6f, p)
            p.shader = null
            p.color = 0xFF7DB25A.toInt()
            c.drawRect(0f, h * 0.6f, w.toFloat(), h.toFloat(), p)
            p.color = 0xFFFFFFFF.toInt()
            for (i in 0 until 6) c.drawCircle(200f + i * 240f, 160f + (i % 2) * 80f, 70f, p)
        } else {
            p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF0B1026.toInt(), 0xFF2A1B3D.toInt(), android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            p.shader = null
            for (i in 0 until 14) {
                p.color = if (i % 3 == 0) 0xFFFFC46B.toInt() else 0xFFF5F5F5.toInt()
                c.drawCircle(80f + i * 110f, 520f + (i * 37 % 200), 18f + (i % 4) * 6f, p)
            }
        }
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        return out.toByteArray()
    }

    private fun usePhoto(bright: Boolean, dim: Int = 40) {
        prefs.photoDim = dim
        val bytes = photoBytes(bright)
        val r = io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore.import({ java.io.ByteArrayInputStream(bytes) }, io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore.file(app))
        assertTrue(r is io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore.Result.Saved, "$r")
        // a new photo with the same id: step through "" as the settings do
        prefs.keyboardTheme = ""
        prefs.keyboardTheme = ThemeGallery.PHOTO
    }

    @Test
    fun everyThemeDrawsTheWholeColumnReadably() {
        val store = io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore
        store.executor = java.util.concurrent.Executor { it.run() }
        store.deliver = { it.run() }
        // two languages, so the space bar shows its name (the text the reviewer could not read on a backdrop)
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz")
        prefs.currentLayout = "en_qwerty"
        val dir = System.getenv("KAON_SCREENSHOTS")?.let { java.io.File(it, "ime").apply { mkdirs() } }
        val families = LinkedHashMap<io.github.namanwtf.kaon.keyboard.theme.ThemeFamily, MutableList<Pair<String, Bitmap>>>()
        try {
            for (g in ThemeGallery.all) {
                val runs: List<Pair<String, () -> Unit>> = when {
                    g.id == ThemeGallery.PHOTO -> listOf(
                        "bright photo, dim 20" to { usePhoto(true, 20) },
                        "bright photo, dim 40" to { usePhoto(true) },
                        "dark photo, dim 40" to { usePhoto(false) },
                        "dark photo, dim 80" to { usePhoto(false, 80) },
                    )
                    g.look == io.github.namanwtf.kaon.keyboard.theme.ThemeLook.FOLLOWS_MODE ->
                        listOf("light" to { prefs.themeMode = ThemeMode.LIGHT; prefs.keyboardTheme = g.id }, "dark" to { prefs.themeMode = ThemeMode.DARK; prefs.keyboardTheme = g.id })
                    else -> listOf("" to { prefs.keyboardTheme = g.id })
                }
                for ((variant, apply) in runs) {
                    apply()
                    settle()
                    startField()
                    settle()
                    val bmp = render(root)
                    assertEquals(0xFF, bmp.getPixel(bmp.width / 2, 1) ushr 24, "${g.id} $variant: the column is painted")
                    val name = if (variant.isEmpty()) g.id else "${g.id} ($variant)"
                    families.getOrPut(g.family) { ArrayList() } += name to bmp
                }
            }
        } finally {
            store.executor = java.util.concurrent.ThreadPoolExecutor(0, 1, 5, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue())
            store.deliver = { android.os.Handler(Looper.getMainLooper()).post(it) }
            store.remove(app)
        }
        assertEquals(io.github.namanwtf.kaon.keyboard.theme.ThemeFamily.entries.size, families.size)
        if (dir == null) return
        // one sheet per family: each keyboard under its name, two across
        val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = 0xFF202124.toInt() }
        for ((family, shots) in families) {
            val w = shots.first().second.width
            val h = shots.maxOf { it.second.height }
            val cols = 2
            val rows = (shots.size + cols - 1) / cols
            val sheet = Bitmap.createBitmap(cols * w + (cols + 1) * 24, rows * (h + 64) + 24, Bitmap.Config.ARGB_8888)
            val c = Canvas(sheet)
            c.drawColor(0xFFF1F3F4.toInt())
            for ((i, shot) in shots.withIndex()) {
                val x = 24f + (i % cols) * (w + 24)
                val y = 24f + (i / cols) * (h + 64)
                c.drawText(shot.first, x, y + 40f, label)
                c.drawBitmap(shot.second, x, y + 56f, null)
            }
            java.io.FileOutputStream(java.io.File(dir, "ime_${family.name.lowercase()}.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
