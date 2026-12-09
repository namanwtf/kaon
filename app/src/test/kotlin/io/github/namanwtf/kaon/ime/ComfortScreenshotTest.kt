package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
import androidx.core.view.ViewCompat
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiHooks
import io.github.namanwtf.kaon.keyboard.emoji.EmojiPanelView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
import io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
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
import java.io.File
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The comfort features drawn by the real service, light and dark: the letter sizes, an emoji search in Hindi and Hinglish, and
 * the kaomoji tab. With KAON_SCREENSHOTS set, the pictures are written to `<dir>/comfort/` to be looked at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ComfortScreenshotTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var prefs: KaonPrefs
    private val dir = System.getenv("KAON_SCREENSHOTS")?.let { File(it, "comfort").apply { mkdirs() } }

    private val strip get() = root.getChildAt(0) as SuggestionStripView
    private val keyboard get() = root.getChildAt(1) as KeyboardView
    private val panel get() = root.getChildAt(2) as EmojiPanelView

    private val oldExecutor = EmojiHooks.executorFactory
    private val oldProbe = EmojiHooks.probeFactory

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        EmojiHooks.executorFactory = { EmojiTestSupport.direct }
        EmojiHooks.probeFactory = { EmojiTestSupport.FakeProbe() }
        prefs = KaonPrefs.from(app)
        prefs.toolbarButton = true
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        EmojiHooks.executorFactory = oldExecutor
        EmojiHooks.probeFactory = oldProbe
    }

    private fun boot(mode: ThemeMode, layouts: List<String> = listOf("en_qwerty")) {
        prefs.themeMode = mode
        prefs.enabledLayouts = layouts
        prefs.currentLayout = layouts.first()
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        val ic = BaseInputConnection(root, true)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                f.isAccessible = true
                f.set(service, ic)
            }
            c = c.superclass
        }
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 3; packageName = "some.app" }, false)
        settle()
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
    }

    private fun layoutAll(width: Int = 1080) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    private fun render(width: Int = 1080): Bitmap {
        layoutAll(width)
        val bmp = Bitmap.createBitmap(root.measuredWidth, root.measuredHeight, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        return bmp
    }

    private fun bounds(v: View, id: Int): Rect {
        val provider = ViewCompat.getAccessibilityDelegate(v)!!.getAccessibilityNodeProvider(v)!!
        val r = Rect()
        provider.createAccessibilityNodeInfo(id)!!.getBoundsInParent(r)
        return r
    }

    private fun tap(v: View, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to t, MotionEvent.ACTION_UP to t + 30)) {
            val e = MotionEvent.obtain(t, at, action, x, y, 0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        settle()
    }

    private fun openPanel() {
        layoutAll()
        if (bounds(strip, 100).width() == 0) {
            bounds(strip, 20).let { tap(strip, it.exactCenterX(), it.exactCenterY()) }
            layoutAll()
        }
        bounds(strip, 100).let { tap(strip, it.exactCenterX(), it.exactCenterY()) }
        layoutAll()
    }

    private fun search(query: String) {
        openPanel()
        tap(panel, panel.width / 2f, panel.height - 20f) // the search pill
        layoutAll()
        for (ch in query) keyboard.listener!!.onText(ch.toString(), KeyDef.text(KeyType.TEXT, ch.toString()), false)
        settle()
    }

    private fun save(name: String, shots: List<Pair<String, Bitmap>>) {
        for ((_, b) in shots) assertTrue(inked(b) > 1000, "$name: something is drawn")
        val out = dir ?: return
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 36f; color = 0xFF202124.toInt() }
        val w = shots.maxOf { it.second.width }
        val h = shots.sumOf { it.second.height + 64 } + 24
        val sheet = Bitmap.createBitmap(w + 48, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        c.drawColor(0xFFF1F3F4.toInt())
        var y = 24f
        for ((title, b) in shots) {
            c.drawText(title, 24f, y + 36f, label)
            c.drawBitmap(b, 24f, y + 52f, null)
            y += b.height + 64
        }
        java.io.FileOutputStream(File(out, "$name.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun inked(b: Bitmap): Int {
        val bg = b.getPixel(2, b.height - 2)
        var n = 0
        for (y in 0 until b.height step 4) for (x in 0 until b.width step 4) if (b.getPixel(x, y) != bg) n++
        return n
    }

    @Test
    fun letterSizes() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val shots = ArrayList<Pair<String, Bitmap>>()
            for (size in listOf(80, 100, 140)) {
                prefs.keyLabelSize = size
                boot(mode)
                shots += "Letter size $size %" to render()
            }
            // the unfolded inner screen, split, at the biggest size
            prefs.keyLabelSize = 140
            boot(mode)
            shots += "Letter size 140 %, a wide screen" to render(1800)
            save("letter_size_${mode.id}", shots)
        }
    }

    @Test
    fun emojiSearchInHindiAndHinglish() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val shots = ArrayList<Pair<String, Bitmap>>()
            boot(mode, listOf("hi_inscript", "en_qwerty"))
            search("कुत्ता")
            shots += "Hindi: कुत्ता" to render()
            assertTrue(strip.search!!.results.contains("🐕"), strip.search!!.results.toString())
            boot(mode, listOf("hi_latn_qwerty", "en_qwerty"))
            search("khushi")
            shots += "Hinglish: khushi" to render()
            assertTrue(strip.search!!.results.contains("😂"), strip.search!!.results.toString())
            boot(mode, listOf("de_qwertz", "en_qwerty"))
            search("herz")
            shots += "German: herz" to render()
            save("emoji_search_${mode.id}", shots)
        }
    }

    @Test
    fun theKaomojiTab() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val shots = ArrayList<Pair<String, Bitmap>>()
            for (size in listOf(100, 140)) {
                prefs.keyLabelSize = size
                boot(mode)
                openPanel()
                val kaomojiTab = panel.tabCount - 1
                panel.scrollToTab(kaomojiTab, animate = false)
                settle()
                assertEquals(kaomojiTab, panel.currentTab())
                shots += "Kaomoji, letter size $size %" to render()
            }
            save("kaomoji_${mode.id}", shots)
        }
    }
}
