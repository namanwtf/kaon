package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The column on a simulated foldable: the keys move with the width of the window, and edges and one-handed mode stay right. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "xhdpi") // density 2
class BigScreenFrameTest {
    private val layout = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)
    private val density = 2f

    private class Rig(val frame: BigScreenFrame, val keyboard: KeyboardView, val strip: View)

    private fun rig(mode: BigScreenWidth, smallest: Int = 700): Rig {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val kv = KeyboardView(activity)
        val strip = View(activity)
        val frame = BigScreenFrame(activity).apply {
            orientation = LinearLayout.VERTICAL
            smallestWidthDp = smallest
            keyboard = kv
            widthMode = mode
            addView(strip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (40 * density).toInt()))
            addView(kv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        activity.setContentView(frame, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        kv.setLayout(layout)
        return Rig(frame, kv, strip)
    }

    private fun Rig.measure(widthDp: Float) {
        val w = (widthDp * density).toInt()
        frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        frame.layout(0, 0, frame.measuredWidth, frame.measuredHeight)
    }

    private fun Rig.keysDp(): Pair<Float, Float> = (keyboard.left / density) to (keyboard.right / density)

    @Test fun comfortableKeepsTheStripAndTheKeysTogetherInTheMiddle() {
        val r = rig(BigScreenWidth.COMFORTABLE)
        r.measure(840f)
        val (l, rr) = r.keysDp()
        assertEquals(120f, l, 1f); assertEquals(720f, rr, 1f)
        assertEquals(r.keyboard.left, r.strip.left, "the strip lines up with the keys")
        assertEquals(r.keyboard.right, r.strip.right)
    }

    @Test fun sideModesHugTheirEdge() {
        val left = rig(BigScreenWidth.LEFT); left.measure(840f)
        assertEquals(0f, left.keysDp().first, 1f); assertEquals(520f, left.keysDp().second, 1f)
        val right = rig(BigScreenWidth.RIGHT); right.measure(840f)
        assertEquals(320f, right.keysDp().first, 1f); assertEquals(840f, right.keysDp().second, 1f)
    }

    @Test fun aPhoneKeepsTheFullWidthAndItsRowHeight() {
        val r = rig(BigScreenWidth.COMFORTABLE, smallest = 411)
        r.measure(411f)
        assertEquals(0f, r.keysDp().first, 0.5f); assertEquals(411f, r.keysDp().second, 1f)
        val tall = rig(BigScreenWidth.COMFORTABLE); tall.measure(840f)
        assertTrue(tall.keyboard.measuredHeight > r.keyboard.measuredHeight, "the rows grow a little on a big screen to keep the keys' shape")
    }

    @Test fun foldingAndUnfoldingTheSameViewFollowsTheWidth() {
        val r = rig(BigScreenWidth.COMFORTABLE)
        r.measure(840f)
        val unfolded = r.keyboard.width
        r.frame.smallestWidthDp = 411
        r.measure(411f)
        assertEquals((411 * density).toInt(), r.keyboard.width)
        r.frame.smallestWidthDp = 700
        r.measure(840f)
        assertEquals(unfolded, r.keyboard.width)
    }

    @Test fun theSystemBackGestureIsOnlyKeptOffEdgesThatAreTheWindowsEdge() {
        val full = rig(BigScreenWidth.FULL); full.measure(840f)
        assertEquals(2, full.keyboard.gestureExclusionStrips().size)
        val comfy = rig(BigScreenWidth.COMFORTABLE); comfy.measure(840f)
        assertEquals(0, comfy.keyboard.gestureExclusionStrips().size, "the keys are in the middle, no edge to protect")
        val left = rig(BigScreenWidth.LEFT); left.measure(840f)
        val strips = left.keyboard.gestureExclusionStrips()
        assertEquals(1, strips.size)
        assertEquals(0, strips[0].left, "the strip is on the left edge")
        val right = rig(BigScreenWidth.RIGHT); right.measure(840f)
        val rs = right.keyboard.gestureExclusionStrips()
        assertEquals(1, rs.size); assertEquals(right.keyboard.width, rs[0].right)
        val phone = rig(BigScreenWidth.COMFORTABLE, smallest = 411); phone.measure(411f)
        assertEquals(2, phone.keyboard.gestureExclusionStrips().size)
    }

    @Test fun oneHandedModeOnABigScreenStillHasItsExitButtonAndSide() {
        val r = rig(BigScreenWidth.COMFORTABLE)
        r.frame.oneHanded = OneHandedMode.RIGHT
        r.keyboard.oneHanded = OneHandedMode.RIGHT
        r.measure(840f)
        assertEquals(320f, r.keysDp().first, 1f, "the keyboard sits on the right")
        val i = layout.keys.indexOfFirst { it.type == KeyType.LETTER }
        val key = Rect(); assertTrue(r.keyboard.keyRect(i, key))
        assertTrue(key.left >= r.keyboard.width * (1f - KeyboardMetrics.ONE_HANDED_WIDTH) - 1, "the keys use the 80 % beside the exit button")
    }

    @Test fun theKeysKeepAGoodShapeOnABigScreen() {
        val r = rig(BigScreenWidth.COMFORTABLE); r.measure(840f)
        val i = layout.keys.indexOfFirst { it.type == KeyType.LETTER }
        val key = Rect(); r.keyboard.keyRect(i, key)
        val ratio = key.width().toFloat() / key.height()
        assertTrue(ratio in 0.8f..1.25f, "key aspect ratio $ratio")
    }

    @Test fun theAutofillChipsCoverTheStripEvenWithTheTranslationBarAboveIt() {
        val r = rig(BigScreenWidth.COMFORTABLE, smallest = 411)
        r.frame.strip = r.strip
        val chips = View(r.frame.context)
        r.frame.overStrip = chips
        r.measure(411f)
        assertEquals(r.strip.top, chips.top, "without the bar: over the strip")
        // the translation bar opens: it is put above the strip, which is then the second child
        val bar = View(r.frame.context)
        r.frame.addView(bar, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (48 * density).toInt()))
        r.measure(411f)
        assertTrue(r.strip.top > bar.top, "the strip is below the bar")
        assertEquals(r.strip.top, chips.top, "the chips still cover the strip, not the bar")
        assertEquals(r.strip.height, chips.height)
        assertEquals(r.strip.left, chips.left)
    }
}
