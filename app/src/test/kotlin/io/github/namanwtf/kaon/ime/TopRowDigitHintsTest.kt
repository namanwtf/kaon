package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.gesture.GestureRig
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.time.Duration
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Show numbers on the top row" (top_row_number_hints, off): the small digits in the corners of the top row (q to p on QWERTY)
 * are not drawn unless the user asks for them. Only the drawing: the digits are still on the keys, so a swipe down and a long
 * press type them, and the number row, the number pages and the phone pad are unchanged.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TopRowDigitHintsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val repo = SwipeTestSupport.repo
    private val digits = ('0'..'9').map { it.toString() }.toSet()

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    /** A canvas that only remembers the text drawn on it, and where. */
    private class TextRecorder(bitmap: Bitmap) : Canvas(bitmap) {
        class Drawn(val text: String, val x: Float, val y: Float)

        val drawn = ArrayList<Drawn>()

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            drawn += Drawn(text, x, y)
        }
    }

    private fun drawnTexts(v: KeyboardView): List<TextRecorder.Drawn> {
        val rec = TextRecorder(Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888))
        v.draw(rec)
        return rec.drawn
    }

    /** A real phone screen (411 dp wide at 420 dpi): the row height is capped by the screen height, and the default test screen is tiny. */
    private val phone: Context by lazy {
        val cfg = android.content.res.Configuration(app.resources.configuration).apply { densityDpi = 420 }
        app.createConfigurationContext(cfg).also { ctx ->
            ctx.resources.displayMetrics.apply {
                widthPixels = (411 * density).toInt()
                heightPixels = (820 * density).toInt()
            }
        }
    }

    private fun viewWith(layout: KeyboardLayout, configure: (KeyboardView) -> Unit = {}): KeyboardView {
        val v = KeyboardView(phone)
        configure(v)
        v.setLayout(layout)
        val w = (411 * phone.resources.displayMetrics.density).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        return v
    }

    /** The digit of every key that carries one, drawn inside that key's rectangle, right of its middle and above its middle. */
    private fun digitsDrawnInCorners(v: KeyboardView, layout: KeyboardLayout): Map<Int, String> {
        val drawn = drawnTexts(v)
        val out = HashMap<Int, String>()
        val r = Rect()
        for (i in layout.keys.indices) {
            val hint = layout.keys[i].hint ?: continue
            v.keyRect(i, r)
            if (drawn.any { it.text == hint && it.x > r.exactCenterX() && it.x <= r.right && it.y > r.top && it.y < r.exactCenterY() }) out[i] = hint
        }
        return out
    }

    private val letterLayouts: List<String> get() = repo.languages().map { it.first }
    /** The layouts whose top row offers the script's own digits (not ASCII ones) on a long press. */
    private val withoutHints = setOf("ar_standard", "hi_inscript", "ur_standard", "bn_inscript", "mr_inscript", "gu_inscript", "pa_inscript")

    @Test
    fun everyLetterLayoutHasItsTopRowDigitsOnTheKeysButDrawsNoneByDefault() {
        // the layouts that carry digit hints: QWERTY, AZERTY, QWERTZ, the other Latin layouts, Hinglish, Hindi (Latin → देवनागरी),
        // Dvorak (on its ' , . keys too), Cyrillic, Greek, Hebrew. Arabic, Urdu and the InScript layouts of the scripts with their own digits have none: their top row
        // offers the script's own digits on a long press, and a swipe down there types the symbol at the same place of the
        // symbols page
        val ids = letterLayouts
        assertTrue(ids.size >= 35, "the layouts were not read: $ids")
        for (id in ids) {
            val layout = repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, false)
            val withHint = layout.keys.indices.filter { layout.keys[it].hint != null }
            // a flick pad (the Japanese 12 keys) has no digits: a move down on a key types the kana below
            if (id in withoutHints || layout.flick) assertEquals(emptyList(), withHint, id)
            else assertTrue(withHint.size >= 9, "$id: the digits are still on the keys (a swipe down types them): ${withHint.size}")
            val v = viewWith(layout)
            assertFalse(v.digitHintsVisible, "off unless asked for")
            val stray = drawnTexts(v).filter { it.text in digits }.map { it.text }
            assertEquals(emptyList(), stray, "$id: no digit is drawn on the letters page")
            // the test hook agrees: no digit box, and the letters still are where they are drawn
            val letter = RectF(); val digit = RectF(); val word = RectF()
            for (i in withHint) {
                assertTrue(v.keyTextBounds(i, ShiftState.OFF, letter, digit, word))
                assertTrue(digit.isEmpty, "$id key '${layout.keys[i].text}': no digit drawn")
                if (layout.keys[i].type == KeyType.LETTER) assertFalse(letter.isEmpty, "$id key '${layout.keys[i].text}': its letter is drawn")
            }
        }
    }

    @Test
    fun switchedOnEveryTopRowDigitIsDrawnInItsCornerAsIn0124() {
        for (must in listOf("en_qwerty", "fr_azerty", "de_qwertz", "hi_latn_qwerty", "hi_translit_qwerty", "en_dvorak", "he_standard", "ru_jcuken", "el_greek")) {
            assertTrue(must in letterLayouts, "$must is not a layout")
        }
        for (id in letterLayouts) {
            val layout = repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, false)
            val v = viewWith(layout) { it.digitHintsVisible = true }
            val expected = layout.keys.indices.filter { layout.keys[it].hint != null }.associateWith { layout.keys[it].hint!! }
            if (id !in withoutHints && !layout.flick) assertTrue(expected.size >= 9, id)
            assertEquals(expected, digitsDrawnInCorners(v, layout), "$id: every digit in the top right corner of its key")
        }
    }

    @Test
    fun theSettingOnlyHidesTheDigitAndMovesNothingElseOnAKeyOfNormalHeight() {
        val layout = repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)
        val on = viewWith(layout) { it.digitHintsVisible = true }
        val off = viewWith(layout)
        val a = RectF(); val b = RectF(); val da = RectF(); val db = RectF(); val x = RectF()
        for (i in layout.keys.indices) {
            if (layout.keys[i].type != KeyType.LETTER) continue
            for (state in ShiftState.entries) {
                on.keyTextBounds(i, state, a, da, x)
                off.keyTextBounds(i, state, b, db, x)
                assertEquals(a, b, "'${layout.keys[i].text}' $state: the letter is where it was")
                if (layout.keys[i].hint != null) assertFalse(da.isEmpty, "on: the digit of '${layout.keys[i].text}' is drawn")
                assertTrue(db.isEmpty)
            }
        }
    }

    @Test
    fun theNumberPagesThePhonePadAndTheNumberRowStillShowTheirDigits() {
        val pages = listOf(
            repo.resolve("en_qwerty", LayerKind.NUMERIC, FieldVariant.TEXT, false),
            repo.resolve("en_qwerty", LayerKind.PHONE, FieldVariant.TEXT, false),
            repo.resolve("en_qwerty", LayerKind.SYMBOLS1, FieldVariant.TEXT, false),
            repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, true),
            repo.resolve("hi_translit_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, true),
            repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.PASSWORD, false),
        )
        for (page in pages) {
            val shownDigits = page.keys.filter { it.label in digits }.map { it.label }.toSet()
            assertEquals(digits, shownDigits, "${page.id} ${page.kind}: the digits are keys of their own")
            for (visible in listOf(false, true)) {
                val drawn = drawnTexts(viewWith(page) { it.digitHintsVisible = visible }).map { it.text }.filter { it in digits }
                assertEquals(digits, drawn.toSet(), "${page.id} ${page.kind} setting=$visible: every digit key is drawn")
                assertEquals(10, drawn.size, "${page.id} ${page.kind} setting=$visible: each digit once, no corner digits")
            }
        }
    }

    @Test
    fun aSwipeDownStillTypesTheDigitWithTheDigitsHidden() {
        for (id in listOf("en_qwerty", "fr_azerty", "de_qwertz", "hi_latn_qwerty", "hi_translit_qwerty")) {
            val r = GestureRig(languageId = id)
            assertFalse(r.view.digitHintsVisible)
            val e = r.indexOfLetter("e")
            r.dragFrom(e, 0f, 1.2f, durationMs = 100)
            assertEquals(listOf("symbol:3"), r.events.log, id)
            r.events.log.clear()
            r.dragFrom(r.indexOfLetter("p"), 0f, 1.2f, durationMs = 100)
            assertEquals(listOf("symbol:0"), r.events.log, id)
        }
    }

    @Test
    fun aLongPressStillTypesTheDigitWithTheDigitsHidden() {
        val r = GestureRig(attach = true)
        assertFalse(r.view.digitHintsVisible)
        r.view.longPressDelayMs = 300
        val w = r.indexOfLetter("w")
        val (x, y) = r.centre(w)
        r.view.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertTrue(r.view.openPopupBounds(RectF()), "the long-press popup opened")
        r.view.dispatchTouchEvent(MotionEvent.obtain(0, 500, MotionEvent.ACTION_UP, x, y, 0))
        assertEquals(listOf("text:2"), r.events.log, "holding w and letting go types its digit")
        // and the accented keys keep the digit at the end of their popup, as before
        val e = r.layout.keys[r.indexOfLetter("e")]
        assertEquals("3", e.hint)
        assertEquals("3", e.popups.last())
    }

    @Test
    fun turningItOnOrOffRedrawsTheKeyboard() {
        val r = GestureRig(attach = true)
        shadowOf(Looper.getMainLooper()).idle()
        val shadow = shadowOf(r.view)
        shadow.clearWasInvalidated()
        r.view.digitHintsVisible = true
        assertTrue(shadow.wasInvalidated(), "on: drawn again")
        assertEquals(10, digitsDrawnInCorners(r.view, r.layout).size)
        shadow.clearWasInvalidated()
        r.view.digitHintsVisible = true
        assertFalse(shadow.wasInvalidated(), "the same value: nothing to draw")
        r.view.digitHintsVisible = false
        assertTrue(shadow.wasInvalidated(), "off: drawn again")
        assertEquals(0, digitsDrawnInCorners(r.view, r.layout).size)
    }

    // ---- the real keyboard service and the stored setting ----

    private fun boot(): Pair<KaonInputMethodService, KeyboardView> {
        SuggestionProviders.factory = { StubSuggestionProvider() }
        val service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        val root = service.onCreateInputView() as ViewGroup
        val ic = BaseInputConnection(root, true)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                f.isAccessible = true
                f.set(service, ic)
            }
            c = c.superclass
        }
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; packageName = "some.app" }, false)
        shadowOf(Looper.getMainLooper()).idle()
        return service to (root.getChildAt(1) as KeyboardView)
    }

    @Test
    fun theKeyboardFollowsTheStoredSettingOffByDefault() {
        val file = app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().commit()
        val prefs = KaonPrefs.from(app)
        val (_, kv) = boot()
        kv.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        kv.layout(0, 0, kv.measuredWidth, kv.measuredHeight)
        val layout = kv.currentLayout!!
        assertEquals(10, layout.keys.count { it.hint != null }, "the letters page of English with its top row digits")
        assertFalse(kv.digitHintsVisible, "a new user sees no digits on the top row")
        assertEquals(0, digitsDrawnInCorners(kv, layout).size)
        prefs.topRowNumberHints = true
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(kv.digitHintsVisible, "the open keyboard follows the switch")
        assertEquals(10, digitsDrawnInCorners(kv, layout).size)
        prefs.topRowNumberHints = false
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(kv.digitHintsVisible)
        assertEquals(0, digitsDrawnInCorners(kv, layout).size)
        file.edit().clear().commit()
    }

    @Test
    fun aUserWhoSwitchedThemOnGetsThemAtTheNextStart() {
        val file = app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        file.edit().clear().putBoolean(KaonPrefs.Keys.TOP_ROW_NUMBER_HINTS, true).commit()
        val (_, kv) = boot()
        assertTrue(kv.digitHintsVisible)
        file.edit().clear().commit()
    }
}
