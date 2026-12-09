package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.RectF
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Letter size": 100% is exactly the letters of 0.1.13; at every size the letter, digit and word stay inside their key. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LabelSizeTest {
    private val base: Context = ApplicationProvider.getApplicationContext()

    @Test fun theDefaultIsTheLetterSizeOf0113() {
        assertEquals(100, LabelSize.DEFAULT)
        for (row in listOf(40f, 136.5f, 182f, 211.2f)) assertEquals(row * 0.40f, LabelSize.letterSize(row, 100), 0f)
        assertEquals(1f, LabelSize.iconScale(100))
        assertEquals(0.62f, LabelSize.emojiShare(0.62f, 100))
    }

    @Test fun theSizeScalesAndIsClamped() {
        assertEquals(100f * 0.40f * 1.4f, LabelSize.letterSize(100f, 140), 0.001f)
        assertEquals(100f * 0.40f * 0.8f, LabelSize.letterSize(100f, 80), 0.001f)
        assertEquals(LabelSize.letterSize(100f, 140), LabelSize.letterSize(100f, 500), 0f)
        assertEquals(LabelSize.letterSize(100f, 80), LabelSize.letterSize(100f, 0), 0f)
        // the icons follow at half the rate, the emoji never fill their cell
        assertEquals(1.2f, LabelSize.iconScale(140), 0.001f)
        assertTrue(LabelSize.emojiShare(0.62f, 140) <= 0.8f)
        assertTrue(LabelSize.emojiShare(0.62f, 80) < 0.62f)
    }

    @Test fun theTextPlanNeverOverlapsAtAnyLabelSize() {
        val ink = KeyTextPlan.LATIN
        for (density in listOf(2f, 2.625f, 3.5f)) for (scale in 60..150 step 10) for (label in LabelSize.MIN..LabelSize.MAX step 10) {
            val rowH = 52f * density * scale / 100f
            val keyH = rowH - 5f * density
            for (hasDigit in listOf(false, true)) {
                val p = KeyTextPlan().also { it.compute(keyH, density, LabelSize.letterSize(rowH, label), true, hasDigit, ink) }
                val letterTop = p.letterBaseline - ink.letterAbove * p.letterSize
                val letterBottom = p.letterBaseline + ink.letterBelow * p.letterSize
                assertTrue(letterTop >= 0f && letterBottom <= keyH, "letter inside the key d=$density h=$scale label=$label")
                if (p.hintFits) {
                    val hintTop = p.hintBaseline - ink.hintAbove * p.hintSize
                    assertTrue(hintTop >= letterBottom && p.hintBaseline + ink.hintBelow * p.hintSize <= keyH, "hint below the letter, inside")
                }
                if (hasDigit) assertTrue(p.digitBaseline <= letterTop + 0.01f, "digit above the letter d=$density h=$scale label=$label")
            }
        }
    }

    private fun view(
        widthDp: Float, densityDpi: Int, label: Int, id: String = "en_qwerty", numberRow: Boolean = false, configure: (KeyboardView) -> Unit = {},
    ): KeyboardView {
        val cfg = Configuration(base.resources.configuration).apply { this.densityDpi = densityDpi }
        val ctx = base.createConfigurationContext(cfg)
        ctx.resources.displayMetrics.apply {
            widthPixels = (widthDp * density).toInt()
            heightPixels = ((if (widthDp > 700f) 560f else 820f) * density).toInt()
        }
        val layout = SwipeTestSupport.repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, numberRow)
        val v = KeyboardView(ctx)
        v.labelSizePercent = label
        v.digitHintsVisible = true // the digits in the corners drawn (as in 0.1.24), so that the letters are checked against them
        configure(v)
        v.setLayout(layout)
        v.setFlickWords(layout.keys.filter { it.type == KeyType.LETTER }.map { FlickWord(it.text, "Wonderful") })
        val w = (widthDp * ctx.resources.displayMetrics.density).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        v.settleHintsForTest()
        return v
    }

    @Test fun lettersStayInTheirKeysOnEveryScreenAndLayout() {
        val cases = listOf<Triple<String, Float, (KeyboardView) -> Unit>>(
            Triple("cover screen", 411f, {}),
            Triple("cover screen, one-handed", 411f, { it.oneHanded = OneHandedMode.RIGHT }),
            Triple("narrow phone", 320f, {}),
            Triple("narrow phone, top row digits hidden", 320f, { it.digitHintsVisible = false }),
            Triple("inner screen, split", 840f, { it.setSplit(true) }),
            Triple("inner screen, split, narrow gap", 840f, { it.setSplit(true); it.splitGap = SplitGap.NARROW }),
        )
        // the default display size and the largest one ("display size: large" on a 420 dpi screen is about 560)
        for ((name, width, configure) in cases) for (dpi in listOf(420, 560)) for (label in listOf(80, 100, 140)) {
            assertLettersInside(view(if (dpi == 560) width * 420 / 560 else width, dpi, label, configure = configure), "$name dpi=$dpi @$label%")
        }
    }

    @Test fun lettersStayInTheirKeysInEveryScript() {
        // InScript's vowel signs and virama ("ू", "्") are drawn around a small advance: the size is fitted by their ink
        val cases = listOf<Triple<String, Float, (KeyboardView) -> Unit>>(
            Triple("narrow phone", 320f, {}),
            Triple("one-handed", 411f, { it.oneHanded = OneHandedMode.RIGHT }),
            Triple("split, narrow gap", 840f, { it.setSplit(true); it.splitGap = SplitGap.NARROW }),
        )
        val layouts = listOf("hi_inscript", "ar_standard", "he_standard", "ru_jcuken", "uk_jcuken", "bg_bds", "el_greek", "hi_latn_qwerty", "fr_azerty")
        for (id in layouts) for (numberRow in listOf(false, true)) for ((name, width, configure) in cases) for (dpi in listOf(420, 560))
            for (label in listOf(100, 120, 140)) {
                val v = view(if (dpi == 560) width * 420 / 560 else width, dpi, label, id, numberRow, configure)
                assertLettersInside(v, "$id number row=$numberRow $name dpi=$dpi @$label%")
            }
    }

    private fun assertLettersInside(v: KeyboardView, where: String) {
        val lay = v.currentLayout!!
        val letter = RectF(); val digit = RectF(); val hint = RectF(); val key = android.graphics.Rect()
        for (state in ShiftState.entries) for (i in lay.keys.indices) {
            if (lay.keys[i].type != KeyType.LETTER) continue
            assertTrue(v.keyTextBounds(i, state, letter, digit, hint))
            v.keyRect(i, key)
            val at = "$where '${lay.keys[i].text}' $state"
            assertTrue(letter.left >= key.left && letter.right <= key.right && letter.top >= key.top && letter.bottom <= key.bottom, "letter leaves its key: $at $letter $key")
            assertTrue(!RectF.intersects(letter, hint) || hint.isEmpty, "letter and word touch: $at")
            assertTrue(!RectF.intersects(letter, digit) || digit.isEmpty, "letter and digit touch: $at")
        }
    }

    @Test fun atTheDefaultSizeEveryLabelIsSizedAsIn0113() {
        // the ink is only fitted above 100 %: at 100 % every key of every layout, InScript's vowel signs included, has the
        // size of 0.1.13 (the advance alone), on every screen
        val layouts = SwipeTestSupport.repo.languages().map { it.first }
        assertTrue("hi_inscript" in layouts && layouts.size >= 30)
        val screens = listOf<Triple<Float, Int, (KeyboardView) -> Unit>>(
            Triple(320f, 420, {}), Triple(411f, 420, {}), Triple(411f * 420 / 560, 560, {}), Triple(308f, 560, {}),
            Triple(411f, 420, { it.oneHanded = OneHandedMode.RIGHT }), Triple(840f, 420, { it.setSplit(true); it.splitGap = SplitGap.NARROW }),
        )
        for (id in layouts) for (numberRow in listOf(false, true)) for ((width, dpi, configure) in screens) {
            val v = view(width, dpi, 100, id, numberRow, configure)
            val lay = v.currentLayout!!
            for (i in lay.keys.indices) for (upper in listOf(false, true)) {
                val (size, advance) = v.labelSizeForTest(i, upper)
                assertEquals(advance, size, 0f, "$id $width dp $dpi dpi '${if (upper) lay.keys[i].shiftedLabel else lay.keys[i].label}'")
            }
        }
    }

    @Test fun biggerLabelsDrawBiggerLettersAndTheDefaultChangesNothing() {
        fun letterHeight(label: Int): Float {
            val v = view(411f, 420, label)
            val i = v.currentLayout!!.keys.indexOfFirst { it.type == KeyType.LETTER && it.text == "w" }
            val letter = RectF(); val digit = RectF(); val hint = RectF()
            v.keyTextBounds(i, ShiftState.ONCE, letter, digit, hint)
            return letter.height()
        }
        val untouched = view(411f, 420, 100) { }
        val explicit = view(411f, 420, 100) { it.labelSizePercent = 100 }
        assertEquals(untouched.keyHeightPx(), explicit.keyHeightPx())
        val small = letterHeight(80); val normal = letterHeight(100); val big = letterHeight(140)
        assertTrue(small < normal && normal < big, "$small < $normal < $big")
        // the key itself does not change size
        assertEquals(view(411f, 420, 80).keyHeightPx(), view(411f, 420, 140).keyHeightPx())
    }
}
