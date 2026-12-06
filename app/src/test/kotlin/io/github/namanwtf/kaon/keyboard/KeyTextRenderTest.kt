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
        Size("inner screen, full 840 dp", 840f, 420, 1.0f, BigScreen.rowBoost(840f)),
        Size("inner screen landscape, full 900 dp", 900f, 420, 1.0f, BigScreen.rowBoost(900f)),
    )

    private fun viewFor(s: Size, percent: Int = 100): Pair<KeyboardView, Context> {
        val cfg = Configuration(base.resources.configuration).apply { densityDpi = s.densityDpi; fontScale = s.fontScale }
        val ctx = base.createConfigurationContext(cfg)
        // a real phone screen: the row height is capped by the screen height, and the default test screen is tiny
        ctx.resources.displayMetrics.apply {
            widthPixels = (s.widthDp * density).toInt()
            heightPixels = ((if (s.widthDp > 700f) 560f else 820f) * density).toInt()
        }
        val v = KeyboardView(ctx)
        v.heightPercent = percent
        v.setRowBoost(s.boost)
        v.setLayout(layout)
        v.setFlickWords(layout.keys.filter { it.type == KeyType.LETTER }.mapIndexed { n, k -> FlickWord(k.text, words[n % words.size]) })
        val w = (s.widthDp * ctx.resources.displayMetrics.density).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        v.settleHintsForTest()
        return v to ctx
    }

    private fun intersects(a: RectF, b: RectF) = !a.isEmpty && !b.isEmpty && a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    @Test fun letterDigitAndHintNeverTouch() {
        val report = StringBuilder()
        for (s in sizes) for (percent in listOf(60, 100, 150)) {
            val (v, ctx) = viewFor(s, percent)
            val d = ctx.resources.displayMetrics.density
            val letter = RectF(); val digit = RectF(); val hint = RectF(); val key = android.graphics.Rect()
            var shown = 0; var keys = 0
            for (state in ShiftState.entries) for (i in layout.keys.indices) {
                if (layout.keys[i].type != KeyType.LETTER) continue
                assertTrue(v.keyTextBounds(i, state, letter, digit, hint))
                v.keyRect(i, key)
                keys++
                val where = "${s.name} @$percent% key '${layout.keys[i].text}' $state"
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
            report.append("%-52s @%3d%%: key %.1f x %.1f dp, %d of %d hints drawn\n".format(s.name, percent, v.keyWidthPx() / d, rowDp, shown / 3, keys / 3))
        }
        println("KEYTEXT\n$report")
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
