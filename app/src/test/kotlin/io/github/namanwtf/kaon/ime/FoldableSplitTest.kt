package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.text.Editable
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.ScreenShapes
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The real keyboard service on the screens of real foldables, folded and unfolded, upright and sideways, at the default
 * display size and with Display size raised: Automatic splits every unfolded inner screen and never a cover screen or a
 * phone, whatever one-handed mode and "Keyboard width on big screens" say. The sizes are those of docs/BIG_SCREENS.md.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w840dp-h700dp")
class FoldableSplitTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private val text: Editable = Editable.Factory.getInstance().newEditable("")

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        KaonPrefs.from(app).themeMode = ThemeMode.LIGHT
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        ScreenShapes.defaultDensityDpi = 0
    }

    private fun keyboard() = root.getChildAt(1) as KeyboardView

    private fun startField() {
        val ic = object : BaseInputConnection(root, true) {
            override fun getEditable(): Editable = text
        }
        var c: Class<*>? = service.javaClass
        var set = false
        while (c != null && !set) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                f.isAccessible = true; f.set(service, ic); set = true
            }
            c = c.superclass
        }
        check(set)
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 3; packageName = "some.app" }, false)
    }

    /**
     * A screen of [wPx] x [hPx] pixels at [dpi] (the display size the user chose), as the system gives it to the keyboard
     * after a fold, an unfold or a rotation: a new configuration and a new input view, measured at the full width.
     */
    private fun screen(wPx: Int, hPx: Int, dpi: Int, defaultDpi: Int = dpi): Boolean {
        ScreenShapes.defaultDensityDpi = defaultDpi
        val d = dpi / 160f
        val wDp = (wPx / d).toInt()
        val hDp = (hPx / d).toInt()
        RuntimeEnvironment.setQualifiers("w${wDp}dp-h${hDp}dp-${if (wDp > hDp) "land" else "port"}-${dpi}dpi")
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        startField()
        root.measure(View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        assertEquals(LayerKind.LETTERS, keyboard().currentLayout!!.kind)
        return keyboard().isSplit
    }

    /** Both orientations of a screen of [wPx] x [hPx] at [dpi]. */
    private fun bothWays(name: String, wPx: Int, hPx: Int, dpi: Int, split: Boolean, defaultDpi: Int = dpi) {
        assertEquals(split, screen(wPx, hPx, dpi, defaultDpi), "$name, ${wPx}x$hPx px at $dpi dpi")
        assertEquals(split, screen(hPx, wPx, dpi, defaultDpi), "$name turned, ${hPx}x$wPx px at $dpi dpi")
    }

    /** The owner's case: one-handed mode on for the cover screen, and the inner screen should still split. */
    @Test
    fun automaticSplitsTheUnfoldedScreenWhileOneHandedModeIsOn() {
        KaonPrefs.from(app).oneHanded = true
        bothWays("Galaxy Z Fold5 inner", 1812, 2176, 420, split = true)
        bothWays("Tecno Phantom V Fold2 inner", 2000, 2296, 480, split = true)
        bothWays("Galaxy Z Fold5 cover", 904, 2316, 420, split = false)
        bothWays("Tecno Phantom V Fold2 cover", 1080, 2550, 480, split = false)
    }

    @Test
    fun automaticSplitsTheUnfoldedScreenWhateverTheBigScreenWidth() {
        for (width in listOf("left", "right", "full")) {
            KaonPrefs.from(app).bigScreenWidth = width
            bothWays("Pixel Fold inner, width $width", 2208, 1840, 420, split = true)
        }
    }

    /** Display size raised: the inner screen's smallest side drops under 600 dp, and it is still the unfolded screen. */
    @Test
    fun automaticSplitsTheUnfoldedScreenWithALargerDisplaySize() {
        bothWays("Tecno Phantom V Fold2 inner, larger display size", 2000, 2296, 560, split = true) // 571 x 656 dp
        bothWays("Galaxy Z Fold5 inner, larger display size", 1812, 2176, 480, split = true) // 604 x 725 dp
        bothWays("Tecno Phantom V Fold2 cover, larger display size", 1080, 2550, 560, split = false)
        bothWays("a phone, larger display size", 1080, 2400, 480, split = false)
    }

    /** The largest display size, read against the phone's default density (which Display size does not change). */
    @Test
    fun theLargestDisplaySizeStillSplitsTheUnfoldedScreenAndNeverAPhone() {
        bothWays("Pixel Fold inner, largest display size", 2208, 1840, 630, split = true, defaultDpi = 420) // 561 x 467 dp
        bothWays("Tecno Phantom V Fold2 inner, largest display size", 2000, 2296, 720, split = true, defaultDpi = 480) // 444 x 510 dp
        bothWays("Pixel Fold cover, largest display size", 1080, 2092, 540, split = false, defaultDpi = 420)
        bothWays("Pixel 9 Pro XL, smallest display size", 1344, 2992, 408, split = false, defaultDpi = 480) // 527 x 1173 dp
        bothWays("a flip phone's cover, smallest display size", 1080, 1272, 357, split = false, defaultDpi = 420) // 484 x 570 dp
    }

    /**
     * Every book-style foldable of docs/BIG_SCREENS.md ("Screen sizes"): the inner screen splits and the cover screen stays
     * whole, upright and sideways, at the default display size and at the largest (1.5 times the default density).
     */
    @Test
    fun everyFoldableOfTheTable() {
        KaonPrefs.from(app).oneHanded = true
        // name, inner px, cover px, default dpi
        val foldables = listOf(
            Triple("Galaxy Z Fold5", intArrayOf(1812, 2176, 904, 2316), 420),
            Triple("Galaxy Z Fold6", intArrayOf(1856, 2160, 968, 2376), 420),
            Triple("Pixel Fold", intArrayOf(2208, 1840, 1080, 2092), 420),
            Triple("Pixel 9 Pro Fold", intArrayOf(2076, 2152, 1080, 2424), 420),
            Triple("OnePlus Open", intArrayOf(2268, 2440, 1116, 2484), 480),
            Triple("Honor Magic V2 / V3", intArrayOf(2156, 2344, 1060, 2376), 480),
            Triple("vivo X Fold3", intArrayOf(2200, 2480, 1172, 2748), 480),
            Triple("Tecno Phantom V Fold / Fold2", intArrayOf(2000, 2296, 1080, 2550), 480),
        )
        for ((name, px, dpi) in foldables) for (dpiNow in listOf(dpi, dpi * 3 / 2)) {
            bothWays("$name inner at $dpiNow dpi", px[0], px[1], dpiNow, split = true, defaultDpi = dpi)
            bothWays("$name cover at $dpiNow dpi", px[2], px[3], dpiNow, split = false, defaultDpi = dpi)
        }
    }

    /** On the unfolded screen the symbols pages split too, and a number pad is whole, in the middle. */
    @Test
    fun theSymbolsSplitAndTheNumberPadIsWholeInTheMiddle() {
        assertTrue(screen(2000, 2296, 480))
        keyboard().listener!!.onLayerSwitch(LayerKind.SYMBOLS1)
        root.measure(View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        assertEquals(LayerKind.SYMBOLS1, keyboard().currentLayout!!.kind)
        assertTrue(keyboard().isSplit, "the symbols page")
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER; fieldId = 4; packageName = "some.app" }, false)
        root.measure(View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        assertFalse(keyboard().isSplit, "a number pad")
        assertEquals(root.width - keyboard().right, keyboard().left, "in the middle")
    }

    @Test
    fun offStaysWholeEverywhere() {
        KaonPrefs.from(app).splitKeyboard = "off"
        bothWays("Galaxy Z Fold5 inner", 1812, 2176, 420, split = false)
        bothWays("Tecno Phantom V Fold2 inner, larger display size", 2000, 2296, 560, split = false)
    }

    @Test
    fun foldingAndUnfoldingFollowsTheScreen() {
        KaonPrefs.from(app).oneHanded = true
        assertFalse(screen(1080, 2550, 480), "the cover screen")
        assertTrue(screen(2000, 2296, 480), "unfolded")
        assertFalse(screen(1080, 2550, 480), "folded again")
        assertTrue(screen(2296, 2000, 480), "unfolded and turned")
    }
}
