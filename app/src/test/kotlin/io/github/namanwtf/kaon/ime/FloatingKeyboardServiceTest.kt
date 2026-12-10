package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.BigScreenFrame
import io.github.namanwtf.kaon.keyboard.FloatPlace
import io.github.namanwtf.kaon.keyboard.FloatPlaces
import io.github.namanwtf.kaon.keyboard.FloatingKeyboard
import io.github.namanwtf.kaon.keyboard.FloatingKeyboardFrame
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardGeometry
import io.github.namanwtf.kaon.keyboard.KeyboardMetrics
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.OneHandedMode
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.theme.SystemPalette
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.settings.ToolbarChoice
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The floating keyboard in the real keyboard service (docs/BIG_SCREENS.md, "Floating keyboard"): off, the docked keyboard
 * of 0.1.25 exactly (the column is the input view, the system's insets, the window wrapping the keys); on, a panel over the
 * app that takes only its own touches and leaves the app the whole screen; dragged and resized within the usable area;
 * remembered for each orientation and kept on screen when the window changes; docked again exactly as before; typing,
 * the toolbar's Float button and TalkBack's actions work; one-handed mode and the split keyboard wait until it docks.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // a real Region: the touchable area is checked
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xxhdpi")
class FloatingKeyboardServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var prefs: KaonPrefs
    private lateinit var root: View
    private lateinit var col: BigScreenFrame
    private val text: Editable = Editable.Factory.getInstance().newEditable("")

    private val density get() = app.resources.displayMetrics.density
    private val screenW get() = app.resources.displayMetrics.widthPixels
    private val screenH get() = app.resources.displayMetrics.heightPixels

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        prefs = KaonPrefs.from(app)
        prefs.themeMode = ThemeMode.LIGHT
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun create() {
        root = service.onCreateInputView()
        col = (root as? BigScreenFrame) ?: (root as FloatingKeyboardFrame).panel.getChildAt(1) as BigScreenFrame
        startField()
        idle()
    }

    private fun startField() {
        val ic = object : BaseInputConnection(col, true) {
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

    /** The view the system shows now (what [InputMethodService.setInputView] was last given). */
    private fun inputView(): View? {
        val f = InputMethodService::class.java.getDeclaredField("mInputView")
        f.isAccessible = true
        return f.get(service) as View?
    }

    private fun frame(): FloatingKeyboardFrame = assertNotNull(col.parent?.parent as? FloatingKeyboardFrame, "the keyboard floats")
    private fun keyboard() = col.getChildAt(1) as KeyboardView
    private fun strip() = col.getChildAt(0) as SuggestionStripView

    /** Lays the floating keyboard out in a window of [w] x [h] with the status bar ([TOP]) and navigation bar ([BOTTOM]). */
    private fun layoutFloating(w: Int = screenW, h: Int = screenH) {
        val f = frame()
        f.setSafeInsets(0, TOP, 0, BOTTOM)
        // twice, as a real window does when the keys' height changed in the first pass (a resize)
        repeat(2) {
            f.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            f.layout(0, 0, w, h)
        }
    }

    private fun layoutDocked(w: Int = screenW) {
        col.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        col.layout(0, 0, col.measuredWidth, col.measuredHeight)
    }

    private fun panel(): Rect = Rect().also { frame().panelBounds(it) }

    private fun insets(): InputMethodService.Insets = InputMethodService.Insets().also { service.onComputeInsets(it) }

    private fun windowHeight(): Int = service.window.window!!.attributes.height
    private fun inputAreaHeight(): Int = service.window.window!!.findViewById<View>(android.R.id.inputArea).layoutParams.height

    /** One finger on [v] from its middle, moved by [dx], [dy] screen pixels in two steps, then lifted. */
    private fun drag(v: View, dx: Float, dy: Float) {
        val x = 10f
        val y = 10f
        var t = 1000L
        for ((action, f) in listOf(MotionEvent.ACTION_DOWN to 0f, MotionEvent.ACTION_MOVE to 0.5f, MotionEvent.ACTION_MOVE to 1f, MotionEvent.ACTION_UP to 1f)) {
            val e = MotionEvent.obtain(1000L, t, action, x + dx * f, y + dy * f, 0)
            v.dispatchTouchEvent(e)
            e.recycle()
            t += 16
        }
        idle()
    }

    /** Every key's rectangle in the keyboard view. */
    private fun keyRects(): List<Rect> {
        val kv = keyboard()
        return kv.currentLayout!!.keys.indices.map { i -> Rect().also { assertTrue(kv.keyRect(i, it)) } }
    }

    private fun rotate(qualifiers: String) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        create()
    }

    // ---- off: 0.1.25 ----

    @Test
    fun offIsTheDockedKeyboardOf0125() {
        assertFalse(prefs.floatingKeyboard, "floating is opt-in")
        assertEquals("", prefs.floatingPlace)
        create()
        assertTrue(root is BigScreenFrame, "the column itself is the input view, as before")
        assertFalse(col.floating)
        assertTrue(col.parent == null, "nothing wraps it")
        layoutDocked()
        val kv = keyboard()
        assertEquals(prefs.keyHeightPercent, kv.heightPercent)
        assertEquals(OneHandedMode.OFF, kv.oneHanded)
        // every key where the formula of 0.1.25 puts it: the full width, the default row
        val layout = kv.currentLayout!!
        val gap = SystemPalette.resolve(app, prefs).keyGapDp * density
        val rows = layout.rows.size
        val rowH = KeyboardMetrics.rowHeightPx(density, 100, rows, screenH)
        val g = KeyboardGeometry()
        g.layout(layout, screenW.toFloat(), 0f, screenW.toFloat(), rowH, gap, gap, gap * 0.5f, 4f * density)
        assertEquals(screenW, kv.width)
        assertEquals(KeyboardGeometry.totalHeight(rows, rowH, 4f * density, 6f * density).toInt(), kv.height)
        for ((i, r) in keyRects().withIndex()) {
            assertEquals(Rect(g.left[i].toInt(), g.top[i].toInt(), g.right[i].toInt(), g.bottom[i].toInt()), r, "key $i")
        }
        // the system's own insets: the window's top is the keyboard's, touches anywhere on it
        val i = insets()
        assertEquals(InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE, i.touchableInsets)
        assertTrue(i.touchableRegion.isEmpty)
        // and a window that wraps the keys, never touched
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, windowHeight())
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, inputAreaHeight())
    }

    // ---- on: the panel, its insets and touches ----

    @Test
    fun floatingTheAppKeepsTheScreenAndOnlyThePanelTakesTouches() {
        prefs.floatingKeyboard = true
        create()
        assertTrue(root is FloatingKeyboardFrame)
        layoutFloating()
        val p = panel()
        val i = insets()
        assertEquals(screenH, i.contentTopInsets, "the app below is not resized: the content inset is at the bottom")
        assertEquals(screenH, i.visibleTopInsets)
        assertEquals(InputMethodService.Insets.TOUCHABLE_INSETS_REGION, i.touchableInsets)
        assertTrue(i.touchableRegion.isRect)
        assertEquals(p, i.touchableRegion.bounds, "touches only on the panel")
        assertTrue(i.touchableRegion.contains(p.centerX(), p.centerY()))
        assertFalse(i.touchableRegion.contains(screenW / 2, TOP + 20), "a tap above the panel reaches the app")
        assertFalse(i.touchableRegion.contains(p.centerX(), p.top - 1), "nor just above it")
        // a smaller panel, at the bottom in the middle of the usable area at first, above the navigation bar
        assertTrue(p.width() < screenW && p.height() < screenH / 2, "$p")
        assertEquals(screenH - BOTTOM, p.bottom)
        assertTrue(abs(p.left - (screenW - p.right)) <= 1, "centred: $p")
        assertEquals((FloatingKeyboard.defaultPlace(false, screenW / density).widthDp * density).roundToInt(), p.width())
        // the strip and the keys are in the panel, under the bar, as wide as it
        val kv = keyboard()
        assertEquals(p.width(), kv.width)
        assertEquals(p.width(), strip().width)
        assertEquals(FloatingKeyboard.DEFAULT_HEIGHT_PERCENT, kv.heightPercent)
        assertTrue(col.floating)
        // the window covers the screen so that the panel can be anywhere
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, windowHeight())
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, inputAreaHeight())
    }

    // ---- moving and resizing ----

    @Test
    fun aDragMovesThePanelAndStopsAtTheEdgesOfTheUsableArea() {
        prefs.floatingKeyboard = true
        create()
        layoutFloating()
        val start = panel()
        drag(frame().bar.grip, -40f, -300f)
        layoutFloating()
        assertEquals(Rect(start).apply { offset(-40, -300) }, panel(), "moved as far as the finger")
        // far past the top left corner: it stops there, under the status bar
        drag(frame().bar.grip, -50_000f, -50_000f)
        layoutFloating()
        assertEquals(0, panel().left)
        assertEquals(TOP, panel().top)
        assertEquals(0f to 0f, prefs.floatingPlaces.portrait!!.let { it.x to it.y }, "kept when the finger lifts")
        // and past the bottom right corner: above the navigation bar
        drag(frame().bar.grip, 50_000f, 50_000f)
        layoutFloating()
        assertEquals(screenW, panel().right)
        assertEquals(screenH - BOTTOM, panel().bottom)
        assertEquals(1f, prefs.floatingPlaces.portrait!!.x)
        assertEquals(1f, prefs.floatingPlaces.portrait!!.y)
        assertEquals(start.size(), panel().size(), "a move does not change the size")
    }

    @Test
    fun theResizeHandleChangesTheWidthAndTheKeysHeightWithinTheirLimits() {
        prefs.floatingKeyboard = true
        create()
        layoutFloating()
        drag(frame().bar.grip, -40f, -400f) // away from the edges first
        layoutFloating()
        val start = panel()
        val kv = keyboard()
        val startKeys = kv.height
        // narrower by 60 dp: the lower left corner stays
        drag(frame().bar.resize, -60f * density, 0f)
        layoutFloating()
        assertEquals(start.width() - (60f * density).roundToInt(), panel().width(), "${panel()}")
        assertEquals(start.left, panel().left)
        assertEquals(start.bottom, panel().bottom)
        assertEquals(kv.width, panel().width(), "the keys follow the panel")
        // taller: dragged up, the keys grow and the panel grows upwards
        drag(frame().bar.resize, 0f, -40f * density)
        layoutFloating()
        assertTrue(kv.heightPercent > FloatingKeyboard.DEFAULT_HEIGHT_PERCENT, "${kv.heightPercent}")
        assertTrue(kv.height > startKeys)
        assertEquals(start.bottom, panel().bottom, "the bottom stays")
        assertEquals(kv.heightPercent, prefs.floatingPlaces.portrait!!.heightPercent, "kept")
        // the limits: never narrower than the minimum or wider than the usable width, never outside the key heights
        drag(frame().bar.resize, -50_000f, 50_000f)
        layoutFloating()
        assertEquals((FloatingKeyboard.MIN_WIDTH_DP * density).roundToInt(), panel().width())
        assertEquals(FloatingKeyboard.MIN_HEIGHT_PERCENT, kv.heightPercent)
        drag(frame().bar.resize, 50_000f, -50_000f)
        layoutFloating()
        assertEquals(screenW, panel().width())
        assertEquals(FloatingKeyboard.MAX_HEIGHT_PERCENT, kv.heightPercent)
        val u = Rect().also { frame().usableArea(it) }
        assertTrue(u.contains(panel()), "on screen: ${panel()} in $u")
        // the docked keyboard's own key height is untouched
        assertEquals(KaonPrefs.Defaults.KEY_HEIGHT_PERCENT, prefs.keyHeightPercent)
    }

    // ---- remembered per orientation, never off screen ----

    @Test
    fun eachOrientationKeepsItsOwnPlace() {
        prefs.floatingKeyboard = true
        create()
        layoutFloating()
        drag(frame().bar.grip, -50_000f, -50_000f) // upright: the top left corner
        layoutFloating()
        val upright = panel()
        rotate("w891dp-h411dp-land-xxhdpi")
        layoutFloating()
        assertNull(prefs.floatingPlaces.landscape, "never moved sideways")
        assertEquals(screenH - BOTTOM, panel().bottom, "sideways starts at the default place")
        assertTrue(abs(panel().left - (screenW - panel().right)) <= 1)
        drag(frame().bar.grip, 50_000f, 0f) // sideways: to the right
        layoutFloating()
        assertEquals(screenW, panel().right)
        assertEquals(1f, prefs.floatingPlaces.landscape!!.x)
        rotate("w411dp-h891dp-port-xxhdpi")
        layoutFloating()
        assertEquals(upright, panel(), "upright again: where it was left upright")
        rotate("w891dp-h411dp-land-xxhdpi")
        layoutFloating()
        assertEquals(screenW, panel().right, "and sideways where it was left sideways")
    }

    @Test
    fun aSmallerOrLargerWindowKeepsThePanelOnScreen() {
        prefs.floatingPlaces = FloatPlaces(portrait = FloatPlace(1f, 1f, 1000f, 150))
        prefs.floatingKeyboard = true
        create()
        for ((wDp, hDp) in listOf(411 to 891, 300 to 500, 840 to 900, 260 to 400)) {
            val w = (wDp * density).roundToInt()
            val h = (hDp * density).roundToInt()
            layoutFloating(w, h)
            val u = Rect().also { frame().usableArea(it) }
            val p = panel()
            assertTrue(p.left >= u.left && p.right <= u.right, "$wDp x $hDp dp: $p in $u")
            assertTrue(p.top >= u.top, "$wDp x $hDp dp: $p in $u")
            assertTrue(p.bottom <= u.bottom || p.top == u.top, "$wDp x $hDp dp: $p in $u (taller than the area: its top stays)")
            assertEquals(minOf(u.width(), (1000 * density).roundToInt()), p.width(), "as wide as the window allows")
            assertEquals(u.right, p.right, "still against the right edge")
            assertEquals(insets().touchableRegion.bounds, p)
        }
        // a damaged value is clamped, never used as it is
        prefs.floatingPlace = "portrait=7,-3,10,999"
        idle()
        layoutFloating()
        val u = Rect().also { frame().usableArea(it) }
        assertTrue(u.contains(panel()), "${panel()} in $u")
    }

    @Test
    fun resetInTheSettingsPutsThePanelBack() {
        prefs.floatingKeyboard = true
        create()
        layoutFloating()
        val first = panel()
        drag(frame().bar.grip, -50_000f, -50_000f)
        layoutFloating()
        assertTrue(prefs.floatingPlace.isNotEmpty())
        prefs.floatingPlace = "" // "Reset position and size"
        idle()
        layoutFloating()
        assertEquals(first, panel())
        assertFalse(app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).contains(KaonPrefs.Keys.FLOATING_PLACE), "nothing left stored")
    }

    // ---- docking ----

    @Test
    fun dockingGivesBackTheDockedKeyboardExactly() {
        prefs.oneHanded = true
        create()
        layoutDocked()
        val keys = keyRects()
        val size = keyboard().width to keyboard().height
        val padding = listOf(col.paddingLeft, col.paddingTop, col.paddingRight, col.paddingBottom)
        val percent = keyboard().heightPercent
        assertEquals(OneHandedMode.RIGHT, keyboard().oneHanded)

        prefs.floatingKeyboard = true // the toolbar's button or the setting
        idle()
        assertSame(frame(), inputView(), "the floating keyboard is the input view now")
        assertEquals(OneHandedMode.OFF, keyboard().oneHanded, "one-handed mode waits while it floats")
        layoutFloating()
        assertEquals(InputMethodService.Insets.TOUCHABLE_INSETS_REGION, insets().touchableInsets)
        drag(frame().bar.grip, -30f, -200f)
        val bar = frame().bar

        bar.dock.performClick() // the dock button
        idle()
        assertFalse(prefs.floatingKeyboard)
        assertSame(col, inputView(), "the column is the input view again")
        assertTrue(col.parent !== bar.parent, "out of the panel")
        assertFalse(col.floating)
        layoutDocked()
        assertEquals(keys, keyRects(), "every key where it was")
        assertEquals(size, keyboard().width to keyboard().height)
        assertEquals(padding, listOf(col.paddingLeft, col.paddingTop, col.paddingRight, col.paddingBottom))
        assertEquals(percent, keyboard().heightPercent)
        assertEquals(OneHandedMode.RIGHT, keyboard().oneHanded, "one-handed mode is back")
        assertTrue(prefs.oneHanded, "and its setting was never changed")
        val i = insets()
        assertEquals(InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE, i.touchableInsets)
        assertTrue(i.touchableRegion.isEmpty)
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, windowHeight())
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, inputAreaHeight())
        // and floating again finds the panel where it was left
        prefs.floatingKeyboard = true
        idle()
        layoutFloating()
        assertNotNull(prefs.floatingPlaces.portrait)
    }

    // ---- everything else still works while it floats ----

    @Test
    fun typingWorksWhileFloating() {
        prefs.floatingKeyboard = true
        create()
        layoutFloating()
        drag(frame().bar.grip, -50_000f, -50_000f)
        layoutFloating()
        tapWord("hi")
        tapKeyOf(KeyType.SPACE)
        tapWord("you")
        assertEquals("hi you", text.toString())
    }

    @Test
    fun theToolbarsFloatButtonFloatsAndDocksTheKeyboard() {
        prefs.toolbarButton = true
        prefs.toolbarItems = listOf(ToolbarChoice.EDIT, ToolbarChoice.FLOAT)
        create()
        assertTrue(root is BigScreenFrame)
        strip().onToolbarItem!!.invoke(EditingTools.idOf(ToolbarChoice.FLOAT))
        idle()
        assertTrue(prefs.floatingKeyboard)
        assertSame(frame(), inputView())
        strip().onToolbarItem!!.invoke(EditingTools.idOf(ToolbarChoice.FLOAT))
        idle()
        assertFalse(prefs.floatingKeyboard)
        assertSame(col, inputView())
        // the default toolbar has no Float button: 0.1.25's toolbar is unchanged
        assertFalse(ToolbarChoice.FLOAT in ToolbarChoice.DEFAULT)
        assertFalse(ToolbarChoice.FLOAT in ToolbarChoice.CLASSIC)
    }

    @Test
    fun theHandleAndTheResizeControlsAreDescribedAndTalkBackCanDock() {
        prefs.floatingKeyboard = true
        create()
        layoutFloating()
        val bar = frame().bar
        assertEquals(app.getString(R.string.float_dock), bar.dock.contentDescription)
        assertEquals(app.getString(R.string.float_move), bar.grip.contentDescription)
        assertEquals(app.getString(R.string.float_resize), bar.resize.contentDescription)
        val grip = actions(bar.grip)
        for (label in listOf(R.string.float_move_up, R.string.float_move_down, R.string.float_move_left, R.string.float_move_right, R.string.float_dock)) {
            assertTrue(app.getString(label) in grip.keys, "${app.getString(label)} on the handle: ${grip.keys}")
        }
        val resize = actions(bar.resize)
        for (label in listOf(R.string.float_wider, R.string.float_narrower, R.string.float_taller, R.string.float_shorter, R.string.float_dock)) {
            assertTrue(app.getString(label) in resize.keys, "${app.getString(label)} on the resize handle: ${resize.keys}")
        }
        // a move up and a step taller, as TalkBack would do them, are kept
        val before = panel()
        assertTrue(bar.grip.performAccessibilityAction(grip.getValue(app.getString(R.string.float_move_up)), null))
        layoutFloating()
        assertTrue(panel().top < before.top)
        assertTrue(bar.resize.performAccessibilityAction(resize.getValue(app.getString(R.string.float_taller)), null))
        idle()
        layoutFloating()
        assertEquals(FloatingKeyboard.DEFAULT_HEIGHT_PERCENT + FloatingKeyboard.HEIGHT_STEP_PERCENT, keyboard().heightPercent)
        assertEquals(keyboard().heightPercent, prefs.floatingPlaces.portrait!!.heightPercent)
        // and TalkBack docks it
        assertTrue(bar.grip.performAccessibilityAction(grip.getValue(app.getString(R.string.float_dock)), null))
        idle()
        assertFalse(prefs.floatingKeyboard)
        assertSame(col, inputView())
    }

    /** The custom accessibility actions of [v], by label. */
    private fun actions(v: View): Map<String, Int> {
        val info = AccessibilityNodeInfo()
        v.onInitializeAccessibilityNodeInfo(info)
        return info.actionList.filter { it.label != null }.associate { it.label.toString() to it.id }
    }

    private fun tapWord(word: String) {
        for (c in word) {
            val l = keyboard().currentLayout!!
            tapIndex(l.keys.indices.first { l.keys[it].type == KeyType.LETTER && l.keys[it].text.equals(c.toString(), ignoreCase = true) })
        }
    }

    private fun tapKeyOf(type: KeyType) {
        val l = keyboard().currentLayout!!
        tapIndex(l.keys.indices.first { l.keys[it].type == type })
    }

    private var t = 50_000L

    private fun tapIndex(i: Int) {
        val kv = keyboard()
        val r = Rect().also { assertTrue(kv.keyRect(i, it)) }
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(t, if (action == MotionEvent.ACTION_UP) t + 40 else t, action, r.exactCenterX(), r.exactCenterY(), 0)
            kv.dispatchTouchEvent(e)
            e.recycle()
        }
        t += 400
        idle()
    }

    private fun Rect.size() = width() to height()

    companion object {
        const val TOP = 72
        const val BOTTOM = 144
    }
}

/** The split keyboard waits while the keyboard floats, and comes back when it docks (a big screen). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w840dp-h700dp")
class FloatingKeyboardSplitTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        KaonPrefs.from(app).themeMode = ThemeMode.LIGHT
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    @Test
    fun theSplitKeyboardIsSetAsideWhileFloatingAndBackWhenDocked() {
        val prefs = KaonPrefs.from(app)
        prefs.splitKeyboard = "big_screens"
        val service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        val col = service.onCreateInputView() as BigScreenFrame
        val ic = BaseInputConnection(col, true)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) { f.isAccessible = true; f.set(service, ic) }
            c = c.superclass
        }
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 3; packageName = "some.app" }, false)
        val w = app.resources.displayMetrics.widthPixels
        val h = app.resources.displayMetrics.heightPixels
        fun docked() {
            col.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            col.layout(0, 0, col.measuredWidth, col.measuredHeight)
        }
        val kv = col.getChildAt(1) as KeyboardView
        docked()
        assertTrue(kv.isSplit, "a big screen with Always on big screens: split")

        prefs.floatingKeyboard = true
        shadowOf(Looper.getMainLooper()).idle()
        val frame = col.parent!!.parent as FloatingKeyboardFrame
        frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, w, h)
        assertFalse(kv.isSplit, "a floating panel is whole")
        assertEquals(frame.panel.width, kv.width, "the keys fill the panel: no width of big screens beside them")
        assertEquals("big_screens", prefs.splitKeyboard, "the setting is kept")

        prefs.floatingKeyboard = false
        shadowOf(Looper.getMainLooper()).idle()
        docked()
        assertTrue(kv.isSplit, "split again once docked")
        assertEquals(w, col.width)
    }
}
