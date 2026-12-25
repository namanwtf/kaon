package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Renders the English layout with the flick words on every key at several key sizes, display sizes and font scales, and
 * measures the real ink (Paint bounds) of the letter, the digit in the corner and the flick word: no two may intersect, and
 * every word stays inside its key. The sizes checked are printed (see the test output) and listed in docs/GESTURES.md.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyTextRenderTest {
    private val base: Context = ApplicationProvider.getApplicationContext()
    private val layout = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)

    /** Wide words and short ones, so that every key gets something that has to be fitted. */
    private val words = listOf(
        "Please", "Quite", "Right", "Unfortunately", "Wherever", "Extraordinarily", "Yes", "Thanks", "Opportunity", "Information",
        "Regards", "Together", "Wonderful", "Immediately", "Gym", "Jumping", "Pyjamas", "Queue", "Probably", "Whatever",
        "Mmmmmmmmmm", "Wwwwwwwwww", "Understanding", "Absolutely", "Beautiful", "Cheers",
    )

    /** Words in the script of each tested layout: marks above and below the line, stacked signs, tall and deep letters. */
    private val scriptWords = mapOf(
        "hi_inscript" to listOf("नमस्ते", "धन्यवाद", "कृपया", "अभिनन्दन", "प्रश्न", "हिंदी", "ऑफिस", "शुभकामनाएं", "द्वारा", "ट्रेन", "ऐसा", "उन्हें"),
        "ar_standard" to listOf("مرحبا", "شكراً", "أهلاً", "إنشاء", "مسؤول", "الجامعة", "المؤسسة", "ٱلْحَمْد", "رَمَضان", "بِسْمِ", "آمين"),
        "ru_jcuken" to listOf("Здравствуйте", "спасибо", "пожалуйста", "Щербаков", "дружба", "ёлка", "Йошкар", "Предложение", "руководитель", "функция"),
    )

    private class Size(val name: String, val widthDp: Float, val densityDpi: Int, val fontScale: Float, val boost: Float)

    private val sizes = listOf(
        Size("outer screen 411 dp", 411f, 420, 1.0f, 1.0f),
        Size("outer screen, font 1.3", 411f, 420, 1.3f, 1.0f),
        Size("outer screen, display size large (density 3.5)", 411f * 420 / 560, 560, 1.0f, 1.0f),
        Size("outer screen, large display and font 1.3", 411f * 420 / 560, 560, 1.3f, 1.0f),
        Size("narrow phone 320 dp", 320f, 320, 1.0f, 1.0f),
        Size("narrow phone 320 dp, font 1.3", 320f, 320, 1.3f, 1.0f),
        Size("phone sideways 900 dp", 900f, 420, 1.0f, 1.0f),
        Size("inner screen, comfortable 600 dp", 600f, 420, 1.0f, BigScreen.rowBoost(600f)),
        Size("inner screen, comfortable, font 1.3", 600f, 420, 1.3f, BigScreen.rowBoost(600f)),
        Size("inner screen, left/right 520 dp", 520f, 420, 1.0f, BigScreen.rowBoost(520f)),
        Size("inner screen, comfortable 840 dp window", 600f, 420, 1.0f, BigScreen.rowBoost(600f)),
        Size("inner screen, full 840 dp (no boost)", 840f, 420, 1.0f, 1.0f),
        Size("inner screen landscape, full 900 dp (no boost)", 900f, 420, 1.0f, 1.0f),
    )

    private fun viewFor(s: Size, percent: Int = 100, layoutId: String? = null, onlyEvery: Int = 1, digits: Boolean = true, corners: Float? = null): Pair<KeyboardView, Context> {
        val layout = if (layoutId == null) this.layout else SwipeTestSupport.repo.resolve(layoutId, LayerKind.LETTERS, FieldVariant.TEXT, false)
        val words = scriptWords[layoutId] ?: this.words
        val cfg = Configuration(base.resources.configuration).apply { densityDpi = s.densityDpi; fontScale = s.fontScale }
        val ctx = base.createConfigurationContext(cfg)
        // a real phone screen: the row height is capped by the screen height, and the default test screen is tiny
        ctx.resources.displayMetrics.apply {
            widthPixels = (s.widthDp * density).toInt()
            heightPixels = ((if (s.widthDp > 700f) 560f else 820f) * density).toInt()
        }
        val v = KeyboardView(ctx)
        if (corners != null) v.setTheme(io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes.kaonLight().copy(cornerRadiusFraction = corners), false)
        // the digits in the corners of the top row drawn (as in 0.1.24): the letters and the words are checked against them
        v.digitHintsVisible = digits
        v.heightPercent = percent
        v.setRowBoost(s.boost)
        v.setLayout(layout)
        v.setFlickWords(layout.keys.filter { it.type == KeyType.LETTER }.mapIndexed { n, k -> FlickWord(k.text, words[n % words.size]) }.filterIndexed { n, _ -> n % onlyEvery == 0 })
        val w = (s.widthDp * ctx.resources.displayMetrics.density).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        v.settleHintsForTest()
        return v to ctx
    }

    private fun intersects(a: RectF, b: RectF) = !a.isEmpty && !b.isEmpty && a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    @Test fun letterDigitAndHintNeverTouch() {
        val report = StringBuilder()
        // the Latin page and the pages of other scripts: Devanagari (marks above and below), Arabic, Cyrillic
        for (id in listOf(null, "hi_inscript", "ar_standard", "ru_jcuken")) for (s in sizes) for (percent in listOf(60, 100, 150)) {
            if (id != null && percent == 60 && s !== sizes[0]) continue
            val (v, ctx) = viewFor(s, percent, id)
            val lay = v.currentLayout!!
            val d = ctx.resources.displayMetrics.density
            val letter = RectF(); val digit = RectF(); val hint = RectF(); val key = android.graphics.Rect()
            var shown = 0; var keys = 0
            for (state in ShiftState.entries) for (i in lay.keys.indices) {
                if (lay.keys[i].type != KeyType.LETTER) continue
                assertTrue(v.keyTextBounds(i, state, letter, digit, hint))
                v.keyRect(i, key)
                keys++
                val where = "${id ?: "en_qwerty"} ${s.name} @$percent% key '${lay.keys[i].text}' $state"
                assertTrue(!intersects(letter, hint), "letter and hint touch: $where $letter $hint")
                assertTrue(!intersects(digit, hint), "digit and hint touch: $where")
                assertTrue(!intersects(letter, digit), "letter and digit touch: $where $letter $digit")
                if (!hint.isEmpty) {
                    shown++
                    assertTrue(hint.left >= key.left && hint.right <= key.right, "the hint leaves its key: $where $hint in $key")
                    assertTrue(hint.top >= key.top && hint.bottom <= key.bottom, "the hint leaves its key: $where")
                }
                assertTrue(letter.left >= key.left && letter.right <= key.right, "the letter leaves its key: $where $letter in $key")
                assertTrue(letter.top >= key.top && letter.bottom <= key.bottom, "the letter leaves its key: $where $letter in $key")
            }
            val rowDp = v.keyHeightPx() / d
            report.append("%-12s %-52s @%3d%%: key %.1f x %.1f dp, %d of %d hints drawn\n".format(id ?: "en_qwerty", s.name, percent, v.keyWidthPx() / d, rowDp, shown / 3, keys / 3))
        }
        println("KEYTEXT\n$report")
    }

    /**
     * The digit in the corner stays on its key whatever the corners: its ink never reaches past the rounded edge of the key,
     * not even while the key is pressed (the fill shrinks a little), on keys with a word (the digit sits close to the top
     * edge) and without. Square, small, default and round corners; the digit still never touches the letter or the word.
     */
    @Test fun theCornerDigitStaysInsideItsRoundedKey() {
        val report = StringBuilder()
        for (corners in listOf(0.08f, 0.16f, 0.28f, 0.45f)) for (s in listOf(sizes[0], sizes[1], sizes[3], sizes[4], sizes[5], sizes[7], sizes[11])) for (percent in listOf(60, 100, 150)) for (every in listOf(1, 3)) {
            val (v, _) = viewFor(s, percent, onlyEvery = every, corners = corners)
            val lay = v.currentLayout!!
            val e = v.pressInsetPx()
            val letter = RectF(); val digit = RectF(); val hint = RectF(); val key = android.graphics.Rect()
            var digits = 0
            for (state in ShiftState.entries) for (i in lay.keys.indices) {
                if (lay.keys[i].type != KeyType.LETTER) continue
                assertTrue(v.keyTextBounds(i, state, letter, digit, hint))
                if (digit.isEmpty) continue
                digits++
                v.keyRect(i, key)
                val where = "corners $corners ${s.name} @$percent% every $every key '${lay.keys[i].text}' $state: $digit in $key"
                // the pressed key's fill: the key inset by e on every side, its corners as drawn (capped at half the width)
                val l = key.left + e; val t = key.top + e; val r = key.right - e; val b = key.bottom - e
                val radius = minOf(v.cornerRadiusPx(), (r - l) / 2f, (b - t) / 2f)
                assertTrue(digit.right <= r && digit.top >= t && digit.left >= l, "the digit leaves its key: $where")
                val cx = r - radius; val cy = t + radius
                if (digit.right > cx && digit.top < cy) {
                    val dx = digit.right - cx; val dy = cy - digit.top
                    assertTrue(dx * dx + dy * dy <= radius * radius + 0.5f, "the digit pokes out of the rounded corner: $where")
                }
                assertTrue(!intersects(letter, digit), "letter and digit touch: $where $letter")
                assertTrue(!intersects(digit, hint), "digit and word touch: $where $hint")
            }
            assertTrue(digits > 0)
            if (every == 1 && percent == 100) report.append("corners %.2f %-40s: %d digits inside\n".format(corners, s.name, digits / 3))
        }
        println("DIGITCORNER\n$report")
    }

    @Test fun withTheTopRowDigitsHiddenNothingTouchesEitherAndTheWordsDoNotMove() {
        // "Show numbers on the top row" off (the default): the digit is not drawn, and the words are where they were with it
        for (s in listOf(sizes[0], sizes[4], sizes[5], sizes[7])) for (percent in listOf(60, 100, 150)) {
            val (shown, _) = viewFor(s, percent)
            val (hidden, _) = viewFor(s, percent, digits = false)
            val lay = hidden.currentLayout!!
            val letter = RectF(); val digit = RectF(); val hint = RectF(); val shownHint = RectF(); val key = android.graphics.Rect()
            for (state in ShiftState.entries) for (i in lay.keys.indices) {
                if (lay.keys[i].type != KeyType.LETTER) continue
                val where = "${s.name} @$percent% key '${lay.keys[i].text}' $state"
                assertTrue(hidden.keyTextBounds(i, state, letter, digit, hint))
                shown.keyTextBounds(i, state, RectF(), RectF(), shownHint)
                hidden.keyRect(i, key)
                assertTrue(digit.isEmpty, "no digit drawn: $where")
                assertTrue(!intersects(letter, hint), "letter and hint touch: $where")
                assertTrue(letter.top >= key.top && letter.bottom <= key.bottom, "the letter leaves its key: $where")
                assertEquals(shownHint, hint, "the word is drawn where it was with the digit: $where")
            }
        }
    }

    @Test fun lettersOnKeysWithoutAWordStayExactlyWhereTheyWereWithoutHints() {
        for (s in listOf(sizes[0], sizes[3], sizes[4], sizes[7])) for (percent in listOf(100, 150)) {
            val (withWords, _) = viewFor(s, percent, onlyEvery = 3)
            val (noHints, _) = viewFor(s, percent)
            noHints.flickHintsVisible = false
            noHints.settleHintsForTest()
            val lay = withWords.currentLayout!!
            val a = RectF(); val b = RectF(); val da = RectF(); val db = RectF(); val h = RectF(); val key = android.graphics.Rect()
            var plain = 0; var moved = 0
            for (i in lay.keys.indices) {
                if (lay.keys[i].type != KeyType.LETTER) continue
                withWords.keyTextBounds(i, ShiftState.OFF, a, da, h)
                noHints.keyTextBounds(i, ShiftState.OFF, b, db, RectF())
                if (h.isEmpty) {
                    plain++
                    assertEquals(b.top, a.top, 0.001f, "no word on '${lay.keys[i].text}': the letter did not move (${s.name} @$percent%)")
                    assertEquals(b.bottom, a.bottom, 0.001f)
                    assertEquals(b.left, a.left, 0.001f)
                    assertEquals(db.top, da.top, 0.001f, "nor did its digit")
                    // and that place is the middle of the key, as it has always been
                    withWords.keyRect(i, key)
                    assertEquals(key.exactCenterY(), (a.top + a.bottom) / 2f, key.height() * 0.14f, "the letter sits in the middle of its key")
                } else moved++
            }
            assertTrue(plain > moved, "most keys had no word in this setup: $plain plain, $moved with a word")
            assertTrue(moved > 0)
        }
    }

    @Test fun aKeyWithAWordMovesItsLetterUpAndNothingElse() {
        val (v, _) = viewFor(sizes[0])
        val (off, _) = viewFor(sizes[0]).also { it.first.flickHintsVisible = false; it.first.settleHintsForTest() }
        val i = v.currentLayout!!.keys.indexOfFirst { it.type == KeyType.LETTER && it.text == "g" }
        val a = RectF(); val b = RectF(); val h = RectF(); val x = RectF()
        v.keyTextBounds(i, ShiftState.OFF, a, x, h)
        off.keyTextBounds(i, ShiftState.OFF, b, x, RectF())
        assertTrue(!h.isEmpty)
        assertTrue(a.bottom <= b.bottom + 0.001f, "never lower than before: ${a.bottom} vs ${b.bottom}")
        assertEquals(b.left, a.left, 1f, "the letter keeps its column")
    }

    @Test fun renderingToABitmapDrawsTheHintAndKeepsTheGapBetweenLetterAndHintClean() {
        val (v, ctx) = viewFor(sizes[0])
        val bmp = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val g = layout.keys.indexOfFirst { it.text == "g" && it.type == KeyType.LETTER }
        val letter = RectF(); val digit = RectF(); val hint = RectF(); val key = android.graphics.Rect()
        assertTrue(v.keyTextBounds(g, ShiftState.OFF, letter, digit, hint))
        v.keyRect(g, key)
        assertTrue(!hint.isEmpty, "the hint of g is drawn")
        val fill = bmp.getPixel(key.left + 3, key.centerY())
        var hintInk = 0
        for (y in hint.top.toInt()..hint.bottom.toInt()) for (x in hint.left.toInt()..hint.right.toInt()) if (bmp.getPixel(x, y) != fill) hintInk++
        assertTrue(hintInk > 5, "ink in the hint's box: $hintInk")
        val gapTop = letter.bottom.toInt() + 2
        val gapBottom = hint.top.toInt() - 2
        if (gapBottom > gapTop) {
            for (y in gapTop..gapBottom) for (x in key.left + 6..key.right - 6) {
                assertEquals(fill, bmp.getPixel(x, y), "nothing is drawn between the letter and the hint (x=$x y=$y)")
            }
        }
        assertTrue(ctx.resources.displayMetrics.density > 0)
    }

    @Test fun fontScaleDoesNotChangeTheKeyText() {
        val a = viewFor(sizes[0]).first
        val b = viewFor(sizes[1]).first
        val i = layout.keys.indexOfFirst { it.text == "p" }
        val l1 = RectF(); val l2 = RectF(); val x = RectF()
        a.keyTextBounds(i, ShiftState.OFF, l1, x, x); b.keyTextBounds(i, ShiftState.OFF, l2, RectF(), RectF())
        assertEquals(l1.top, l2.top, 0.5f)
    }
}
