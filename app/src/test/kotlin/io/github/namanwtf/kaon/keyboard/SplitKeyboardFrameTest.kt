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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The split keyboard in the big-screen column: when it splits, where the halves and the strip go, and Off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "xhdpi") // density 2
class SplitKeyboardFrameTest {
    private val letters = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)
    private val density = 2f

    private class Rig(val frame: BigScreenFrame, val keyboard: KeyboardView, val strip: View)

    private fun rig(mode: SplitMode?, smallest: Int = 700, heightDp: Int = 700, layout: KeyboardLayout = letters): Rig {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val kv = KeyboardView(activity)
        val strip = View(activity)
        val frame = BigScreenFrame(activity).apply {
            orientation = LinearLayout.VERTICAL
            smallestWidthDp = smallest
            windowHeightDp = heightDp
            keyboard = kv
            if (mode != null) splitMode = mode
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

    private fun Rig.rect(text: String): Rect {
        val l = keyboard.currentLayout!!
        val i = l.keys.indexOfFirst { it.text == text && it.type == KeyType.LETTER }
        return Rect().also { assertTrue(keyboard.keyRect(i, it)) }
    }

    @Test fun automaticSplitsTheUnfoldedScreenAcrossTheWholeWidthWithTheStripOnTop() {
        val r = rig(SplitMode.AUTO, heightDp = 800)
        r.measure(690f)
        assertTrue(r.keyboard.isSplit)
        assertEquals(0, r.keyboard.left); assertEquals(r.frame.width, r.keyboard.right)
        assertEquals(r.keyboard.left, r.strip.left, "the suggestion bar stays across the top")
        assertEquals(r.keyboard.right, r.strip.right)
        val q = r.rect("q"); val p = r.rect("p")
        assertTrue(q.left < 10 * density && p.right > r.keyboard.width - 10 * density, "the halves at the edges")
        val gap = r.rect("y").left - r.rect("t").right
        assertTrue(gap >= SplitSizing.MIN_GAP_DP * density, "a calm empty middle: $gap px")
    }

    @Test fun eachHalfFitsAThumbAndTheKeysAreAsTallAsTheComfortableOnes() {
        val split = rig(SplitMode.AUTO)
        val whole = rig(SplitMode.OFF)
        split.measure(1280f); whole.measure(1280f)
        assertTrue(split.keyboard.isSplit)
        val q = split.rect("q"); val t = split.rect("t")
        assertTrue((t.right - q.left) / density <= SplitSizing.HALF_MAX_DP, "the left half's top row is at most a thumb's reach")
        assertEquals(whole.keyboard.measuredHeight, split.keyboard.measuredHeight, "the same key height as the centred keyboard (Off)")
    }

    @Test fun aTallTabletHeldUprightStaysWholeUnlessAlwaysIsChosen() {
        val auto = rig(SplitMode.AUTO, smallest = 800, heightDp = 1280); auto.measure(800f)
        assertFalse(auto.keyboard.isSplit)
        val always = rig(SplitMode.BIG_SCREENS, smallest = 800, heightDp = 1280); always.measure(800f)
        assertTrue(always.keyboard.isSplit)
    }

    @Test fun foldingAndUnfoldingTheSameViewSplitsAndJoinsIt() {
        val r = rig(SplitMode.AUTO)
        r.measure(840f)
        assertTrue(r.keyboard.isSplit)
        r.frame.smallestWidthDp = 411; r.frame.windowHeightDp = 891
        r.measure(411f)
        assertFalse(r.keyboard.isSplit, "the cover screen")
        assertEquals((411 * density).toInt(), r.keyboard.width)
        r.frame.smallestWidthDp = 700; r.frame.windowHeightDp = 700
        r.measure(840f)
        assertTrue(r.keyboard.isSplit, "unfolded again")
    }

    @Test fun changingTheSettingWhileShownTakesEffectAtTheNextMeasure() {
        val r = rig(SplitMode.OFF)
        r.measure(840f)
        assertFalse(r.keyboard.isSplit)
        r.frame.splitMode = SplitMode.BIG_SCREENS
        r.measure(840f) // the same width: the keys are laid out again all the same
        assertTrue(r.keyboard.isSplit)
        assertTrue(r.rect("p").right > 800 * density)
    }

    // Off against the keyboard as it was before the split keyboard: Off018BaselineTest (numbers recorded at a6e3e91). This
    // one checks that Off is the frame's default and gives the centred comfortable width.
    @Test fun offIsTheDefaultAndTheCentredComfortableKeyboard() {
        val untouched = rig(null) // a frame nobody set a split mode on
        val off = rig(SplitMode.OFF)
        untouched.measure(840f); off.measure(840f)
        assertEquals(120f, off.keyboard.left / density, 1f); assertEquals(720f, off.keyboard.right / density, 1f)
        for (i in letters.keys.indices) {
            val a = Rect(); val b = Rect()
            untouched.keyboard.keyRect(i, a); off.keyboard.keyRect(i, b)
            assertEquals(a, b)
        }
        assertEquals(untouched.keyboard.measuredHeight, off.keyboard.measuredHeight)
    }

    @Test fun aNumberPadIsPlannedAsBeforeEvenWhenSplitIsOn() {
        val numbers = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.NUMERIC, FieldVariant.TEXT, false)
        val r = rig(SplitMode.BIG_SCREENS, layout = numbers)
        r.measure(840f)
        assertFalse(r.keyboard.isSplit)
        assertEquals(120f, r.keyboard.left / density, 1f, "the centred comfortable width")
        // the letters again: split
        r.keyboard.setLayout(letters)
        r.measure(840f)
        assertTrue(r.keyboard.isSplit)
        assertEquals(0, r.keyboard.left)
    }

    @Test fun oneHandedModeIsSetAsideForTheNumberPadOnAScreenThatSplits() {
        val numbers = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.NUMERIC, FieldVariant.TEXT, false)
        fun keys(r: Rig) = numbers.keys.indices.map { i -> Rect().also { r.keyboard.keyRect(i, it) } }
        val plain = rig(SplitMode.AUTO, layout = numbers)
        val handed = rig(SplitMode.AUTO, layout = numbers).also {
            it.frame.oneHanded = OneHandedMode.RIGHT; it.keyboard.oneHanded = OneHandedMode.RIGHT
        }
        val off = rig(SplitMode.OFF, layout = numbers).also {
            it.frame.oneHanded = OneHandedMode.RIGHT; it.keyboard.oneHanded = OneHandedMode.RIGHT
        }
        plain.measure(840f); handed.measure(840f); off.measure(840f)
        assertFalse(handed.keyboard.isSplit)
        assertEquals(plain.keyboard.left, handed.keyboard.left, "the pad stays centred, not against the right edge")
        assertEquals(plain.keyboard.right, handed.keyboard.right)
        assertEquals(keys(plain), keys(handed), "no side button: the keys as with one-handed mode off")
        // where the keyboard is not split (Off), one-handed mode applies to the pad as before
        assertTrue(off.keyboard.right / density > 830f, "Off: against the right edge")
        assertTrue(keys(off) != keys(plain))
    }

    @Test fun aPhoneNeverSplits() {
        for (mode in SplitMode.entries) {
            val r = rig(mode, smallest = 411, heightDp = 891); r.measure(411f)
            assertFalse(r.keyboard.isSplit, "$mode")
            val sideways = rig(mode, smallest = 411, heightDp = 411); sideways.measure(891f)
            assertFalse(sideways.keyboard.isSplit, "$mode sideways")
        }
    }
}
