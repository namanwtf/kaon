package io.github.namanwtf.kaon.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.EnterAction
import io.github.namanwtf.kaon.ime.EnterKind
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The label an app gives the enter key is drawn inside the key, whatever its length. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class EnterLabelTest {
    private val layout = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)

    private class Drawn(val text: String, val width: Float)

    private fun enterKeyWidthAndDrawn(label: String): Pair<Float, List<Drawn>> {
        val view = KeyboardView(ApplicationProvider.getApplicationContext())
        view.setLayout(layout)
        view.setEnterAction(EnterAction(EnterKind.CUSTOM, 0, label))
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val rect = Rect()
        assertTrue(view.keyRect(layout.keys.indexOfFirst { it.type == KeyType.ENTER }, rect))
        val drawn = ArrayList<Drawn>()
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = object : Canvas(bmp) {
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                if (x in rect.left.toFloat()..rect.right.toFloat() && y >= rect.top && y <= rect.bottom) drawn += Drawn(text, paint.measureText(text))
                super.drawText(text, x, y, paint)
            }
        }
        view.draw(canvas)
        return rect.width().toFloat() to drawn
    }

    @Test
    fun aShortLabelIsDrawnWhole() {
        val (w, drawn) = enterKeyWidthAndDrawn("Go")
        assertEquals(listOf("Go"), drawn.map { it.text })
        assertTrue(drawn.single().width <= w)
    }

    @Test
    fun aLongLabelNeverSpillsOverTheKeysBesideTheEnterKey() {
        for (label in listOf("Continue", "Sign in", "Weiter zur Kasse", "Continue to checkout and pay", "Absenden und bestätigen")) {
            val (w, drawn) = enterKeyWidthAndDrawn(label)
            assertTrue(drawn.isNotEmpty(), "$label: something is drawn")
            for (d in drawn) assertTrue(d.width <= w, "$label drawn as '${d.text}' is ${d.width} px in a key of $w px")
        }
    }

    /** The enter key's pixels, drawn on a keyboard [width] px wide with this action. */
    private fun enterKeyPixels(width: Int, action: EnterAction): Pair<Rect, IntArray> {
        val view = KeyboardView(ApplicationProvider.getApplicationContext())
        view.setLayout(layout)
        view.setEnterAction(action)
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val rect = Rect()
        assertTrue(view.keyRect(layout.keys.indexOfFirst { it.type == KeyType.ENTER }, rect))
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        val px = IntArray(rect.width() * rect.height())
        bmp.getPixels(px, 0, rect.width(), rect.left, rect.top, rect.width(), rect.height())
        return rect to px
    }

    @Test
    fun aKeyTooNarrowForAnyLetterFallsBackToTheEnterIconNotABlankKey() {
        val width = 120 // ten keys in a row: the enter key is a few pixels wide
        val (rect, withLabel) = enterKeyPixels(width, EnterAction(EnterKind.CUSTOM, 0, "WWWWWWWWWWWW"))
        val (_, plain) = enterKeyPixels(width, EnterAction.NEWLINE)
        assertTrue(rect.width() > 0)
        assertTrue(withLabel.toSet().size > 1, "the key is not one flat colour: an icon is drawn on it")
        assertTrue(withLabel.contentEquals(plain), "the key looks like the plain enter key")
    }
}
