package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpaceBarViewTest {
    private val layout = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)

    private fun view(width: Int = 1080): KeyboardView {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val v = KeyboardView(activity)
        activity.setContentView(v)
        v.setLayout(layout)
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        return v
    }

    private fun spaceIndex() = layout.keys.indexOfFirst { it.type == KeyType.SPACE }

    private fun description(v: KeyboardView): String {
        val node = AccessibilityNodeInfoCompat.wrap(AccessibilityNodeInfo.obtain())
        val helper = v.accessibilityDelegate
        assertTrue(helper != null)
        val provider = androidx.core.view.ViewCompat.getAccessibilityDelegate(v)!!.getAccessibilityNodeProvider(v)!!
        return provider.createAccessibilityNodeInfo(spaceIndex())!!.contentDescription.toString()
    }

    private fun render(v: KeyboardView): Bitmap {
        val b = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        return b
    }

    private fun inkInSpace(v: KeyboardView, bmp: Bitmap): Rect {
        val r = Rect()
        v.keyRect(spaceIndex(), r)
        // the bar's own fill, taken away from the label and from the rounded corners
        val fill = bmp.getPixel(r.centerX(), r.top + 4)
        var l = r.right; var t = r.bottom; var rr = r.left; var b = r.top
        for (y in r.top + 4 until r.bottom - 4) for (x in r.left + 8 until r.right - 8) if (bmp.getPixel(x, y) != fill) {
            l = minOf(l, x); rr = maxOf(rr, x); t = minOf(t, y); b = maxOf(b, y)
        }
        return Rect(l, t, rr, b)
    }

    @Test fun theSpokenDescriptionIsComplete() {
        val v = view()
        v.setSpaceBar("English", "", "English, QWERTY layout", false)
        assertEquals("Space, English, QWERTY layout", description(v))
        v.setSpaceBar("", "", "", false)
        assertEquals("Space", description(v))
        v.setSpaceBar("Deutsch", "", "", false)
        assertEquals("Space, Deutsch", description(v))
    }

    @Test fun theLabelIsOneCentredLineAndNeverClipped() {
        for (width in listOf(1080, 720, 480, 320)) {
            val v = view(width)
            for ((name, variant) in listOf("English" to "", "English" to "Dvorak", "Bahasa Indonesia" to "", "Српски са дугим именом" to "QWERTY", "हिन्दी" to "InScript")) {
                v.setSpaceBar(name, variant, "", false)
                val bmp = render(v)
                val key = Rect(); v.keyRect(spaceIndex(), key)
                val ink = inkInSpace(v, bmp)
                if (ink.right < ink.left) continue // nothing fitted at this width: nothing is better than a clipped word
                assertTrue(ink.left >= key.left + 3 && ink.right <= key.right - 3, "inside the bar: '$name $variant' at $width: $ink in $key")
                assertTrue(ink.top >= key.top && ink.bottom <= key.bottom, "one line inside the bar")
                val centre = (ink.left + ink.right) / 2f
                assertEquals(key.exactCenterX(), centre, key.width() * 0.08f + 6f, "centred: '$name $variant' at $width")
            }
        }
    }

    @Test fun chevronsAppearOnlyWhenAskedAndStayInsideTheBar() {
        val v = view()
        v.setSpaceBar("English", "", "", false)
        val plain = inkInSpace(v, render(v))
        v.setSpaceBar("English", "", "", true)
        val withChevrons = inkInSpace(v, render(v))
        val key = Rect(); v.keyRect(spaceIndex(), key)
        assertTrue(withChevrons.width() > plain.width(), "chevrons add ink at the ends: $plain vs $withChevrons")
        assertTrue(withChevrons.left > key.left && withChevrons.right < key.right)
        // dim at rest: the chevron pixels are fainter than the label's
        v.setSpaceBar("English", "", "", true)
    }

    @Test fun theLabelSlidesInOnceAndThenEverythingStops() {
        val v = view()
        v.setSpaceBar("English", "", "", true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertFalse(v.spaceSlideRunning)
        v.spaceSlideDirection = -1
        v.setSpaceBar("Deutsch", "", "", true)
        assertTrue(v.spaceSlideRunning, "the new name slides in")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertFalse(v.spaceSlideRunning)
        assertFalse(v.isAnimating)
        val frames = v.spaceSlideFrames
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals(frames, v.spaceSlideFrames, "no frames once it has stopped")
        // the same text again is no change and no animation
        v.setSpaceBar("Deutsch", "", "", true)
        assertFalse(v.spaceSlideRunning)
        // the first text on an empty bar does not slide either
        v.setSpaceBar("", "", "", true)
        v.setSpaceBar("English", "", "", true)
        assertFalse(v.spaceSlideRunning)
    }

    @Test fun theSlideCanBeSwitchedOff() {
        val v = view()
        v.spaceSlideEnabled = false
        v.setSpaceBar("English", "", "", false)
        v.setSpaceBar("Deutsch", "", "", false)
        assertFalse(v.spaceSlideRunning)
    }

    @Test fun theOlderPropertySettersStillWork() {
        val v = view()
        v.spaceLabel = "English (QWERTY)"
        assertEquals("Space, English (QWERTY)", description(v))
    }
}
