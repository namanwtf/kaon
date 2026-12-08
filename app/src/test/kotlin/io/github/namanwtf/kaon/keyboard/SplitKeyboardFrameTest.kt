package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The split keyboard in the big-screen column: when it splits, where the halves and the strip go, and Off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "xhdpi") // density 2
class SplitKeyboardFrameTest {
    private val letters = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)
    private val density = 2f

    private class Rig(val frame: BigScreenFrame, val keyboard: KeyboardView, val strip: View)

    @After fun tearDown() {
        ScreenShapes.defaultDensityDpi = 0
        ScreenShapes.physicalDpi = 0f
        KeyboardSplitStatus.last = null
    }

    /**
     * A frame outside any window, like a fresh input view, measured only by the test: it reads the screen from the system,
     * or, with [heightDp], takes the sizes the test gives.
     */
    private fun systemRig(mode: SplitMode, layout: KeyboardLayout = letters, smallest: Int = 700, heightDp: Int = -1): Rig {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val kv = KeyboardView(context)
        val strip = View(context)
        val frame = BigScreenFrame(context).apply {
            orientation = LinearLayout.VERTICAL
            smallestWidthDp = smallest
            windowHeightDp = heightDp
            keyboard = kv
            splitMode = mode
            addView(strip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (40 * density).toInt()))
            addView(kv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        kv.setLayout(layout)
        return Rig(frame, kv, strip)
    }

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

    /**
     * Deliberately changed: Automatic used to stay whole while one-handed mode or a Left, Right or Full width was chosen. Now
     * it splits the unfolded screen whatever they are (one-handed mode is one switch for both screens, and someone who uses it
     * on the cover screen still wants the halves on the inner one), and they apply where the keyboard is whole: Off keeps
     * them exactly as in 0.1.8 (Off018BaselineTest).
     */
    @Test fun automaticSplitsTheUnfoldedScreenWhateverOneHandedModeAndTheWidthAre() {
        val choices = listOf(
            OneHandedMode.LEFT to BigScreenWidth.COMFORTABLE, OneHandedMode.RIGHT to BigScreenWidth.LEFT,
            OneHandedMode.OFF to BigScreenWidth.LEFT, OneHandedMode.OFF to BigScreenWidth.RIGHT, OneHandedMode.OFF to BigScreenWidth.FULL,
        )
        val plain = rig(SplitMode.AUTO, heightDp = 800)
        for ((handed, width) in choices) for (widthDp in listOf(690f, 840f)) {
            fun set(r: Rig) = r.also { it.frame.oneHanded = handed; it.keyboard.oneHanded = handed; it.frame.widthMode = width }
            val auto = set(rig(SplitMode.AUTO, heightDp = 800))
            val off = set(rig(SplitMode.OFF, heightDp = 800))
            auto.measure(widthDp); off.measure(widthDp)
            assertTrue(auto.keyboard.isSplit, "$handed $width at $widthDp dp: split")
            assertEquals(0, auto.keyboard.left, "$handed $width at $widthDp dp: across the whole width")
            assertEquals(auto.frame.width, auto.keyboard.right)
            assertFalse(off.keyboard.isSplit, "$handed $width at $widthDp dp: Off is whole")
            if (widthDp == 840f) for (i in plain.also { it.measure(840f) }.keyboard.currentLayout!!.keys.indices) {
                val a = Rect(); val b = Rect()
                auto.keyboard.keyRect(i, a); plain.keyboard.keyRect(i, b)
                assertEquals(b, a, "$handed $width: the halves as with nothing chosen (key $i)")
            }
        }
        // the cover screen: one-handed mode applies there, as in 0.1.8
        val cover = rig(SplitMode.AUTO, smallest = 411, heightDp = 891).also { it.frame.oneHanded = OneHandedMode.RIGHT; it.keyboard.oneHanded = OneHandedMode.RIGHT }
        val coverOff = rig(SplitMode.OFF, smallest = 411, heightDp = 891).also { it.frame.oneHanded = OneHandedMode.RIGHT; it.keyboard.oneHanded = OneHandedMode.RIGHT }
        cover.measure(411f); coverOff.measure(411f)
        assertFalse(cover.keyboard.isSplit)
        for (i in letters.keys.indices) {
            val a = Rect(); val b = Rect()
            cover.keyboard.keyRect(i, a); coverOff.keyboard.keyRect(i, b)
            assertEquals(b, a, "the cover screen with one-handed mode: key $i as in 0.1.8")
        }
    }

    /** With a raised display size the unfolded screen is under 600 dp: it splits all the same, and its halves fit. */
    @Test fun aRaisedDisplaySizeStillSplitsTheUnfoldedScreen() {
        val r = rig(SplitMode.AUTO, smallest = 571, heightDp = 656)
        r.frame.sizeScale = 560f / 480f // the Tecno's inner screen, 2000 x 2296 px at 560 dpi, default 480
        r.measure(571f)
        assertTrue(r.keyboard.isSplit)
        assertEquals(SplitVerdict.SPLIT, r.frame.verdict)
        val gap = r.rect("y").left - r.rect("t").right
        assertTrue(gap >= SplitSizing.MIN_GAP_DP * density, "a gap: $gap px")
        assertTrue((r.rect("t").right - r.rect("q").left) / density >= 180f, "a half as wide as a phone's five keys")
    }

    /** On a screen that splits, a number pad is centred whatever the width, so it does not jump to an edge between pages. */
    @Test fun aNumberPadIsCentredWhateverTheWidthOnAScreenThatSplits() {
        val numbers = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.NUMERIC, FieldVariant.TEXT, false)
        for (width in BigScreenWidth.entries) {
            val r = rig(SplitMode.BIG_SCREENS, layout = numbers).also { it.frame.widthMode = width }
            r.measure(840f)
            assertFalse(r.keyboard.isSplit)
            assertEquals(120f, r.keyboard.left / density, 1f, "$width: centred")
            assertEquals(720f, r.keyboard.right / density, 1f, "$width: centred")
            r.keyboard.setLayout(letters)
            r.measure(840f)
            assertTrue(r.keyboard.isSplit, "$width: the letters split")
        }
    }

    @Test fun aPhoneNeverSplits() {
        for (mode in SplitMode.entries) {
            val r = rig(mode, smallest = 411, heightDp = 891); r.measure(411f)
            assertFalse(r.keyboard.isSplit, "$mode")
            val sideways = rig(mode, smallest = 411, heightDp = 411); sideways.measure(891f)
            assertFalse(sideways.keyboard.isSplit, "$mode sideways")
        }
    }

    /**
     * A raised display size puts the unfolded screen's smallest width under 600 dp (the Tecno's inner screen sideways at 560
     * dpi: 656 x 571 dp). The letters split, and a number pad is centred like on every screen that splits, not edge to edge.
     */
    @Test fun aNumberPadIsCentredOnAScreenThatSplitsAtARaisedDisplaySize() {
        val numbers = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.NUMERIC, FieldVariant.TEXT, false)
        val r = rig(SplitMode.AUTO, smallest = 571, heightDp = 571, layout = numbers)
        r.frame.sizeScale = 560f / 480f
        r.measure(656f)
        assertEquals(SplitVerdict.SPLIT, r.frame.verdict)
        assertFalse(r.keyboard.isSplit, "a number pad has no split form")
        assertTrue(r.keyboard.left > 10 * density, "not edge to edge: ${r.keyboard.left / density} dp from the left")
        assertEquals(r.frame.width - r.keyboard.right, r.keyboard.left, "in the middle")
        r.keyboard.setLayout(letters)
        r.measure(656f)
        assertTrue(r.keyboard.isSplit, "the letters split")
    }

    /** Off is the keyboard of 0.1.8: the screen is not even read. */
    @Test fun offDoesNotReadTheScreen() {
        val r = systemRig(SplitMode.OFF)
        val before = ScreenShapes.reads
        r.measure(840f); r.measure(840f)
        assertEquals(before, ScreenShapes.reads)
        assertEquals(SplitVerdict.OFF, r.frame.verdict)
        assertFalse(r.keyboard.isSplit)
    }

    /**
     * The screen is read once per configuration: the measures that follow (every key press that changes the strip, every
     * page) do not ask the system again. A fold, an unfold or a rotation brings a new configuration, and the next measure
     * reads the new screen at once.
     */
    @Test fun theScreenIsReadOncePerConfigurationAndAFoldIsFollowedAtOnce() {
        ScreenShapes.defaultDensityDpi = 320
        ScreenShapes.physicalDpi = 380f
        RuntimeEnvironment.setQualifiers("w690dp-h829dp-port-xhdpi") // unfolded
        val r = systemRig(SplitMode.AUTO)
        val before = ScreenShapes.reads
        r.measure(690f)
        assertTrue(r.keyboard.isSplit, "unfolded")
        r.measure(690f); r.measure(690f); r.measure(690f)
        assertEquals(before + 1, ScreenShapes.reads, "read once for three more measures")
        RuntimeEnvironment.setQualifiers("w411dp-h891dp-port-xhdpi") // folded: the cover screen
        r.frame.dispatchConfigurationChanged(r.frame.context.resources.configuration)
        r.measure(411f)
        assertEquals(SplitVerdict.PHONE_SIZED, r.frame.verdict, "folded")
        assertFalse(r.keyboard.isSplit)
        assertEquals(before + 2, ScreenShapes.reads)
        // a new configuration is seen even without the call (the configuration itself is compared)
        RuntimeEnvironment.setQualifiers("w829dp-h690dp-land-xhdpi") // unfolded and turned
        r.measure(829f)
        assertTrue(r.keyboard.isSplit, "unfolded and turned")
        assertEquals(before + 3, ScreenShapes.reads)
    }

    /** What the keyboard decided is left for Settings ("The keyboard last decided: ..."), with the screen it decided for. */
    @Test fun theDecisionIsLeftForSettings() {
        KeyboardSplitStatus.last = null
        val r = systemRig(SplitMode.AUTO, heightDp = 829)
        r.measure(690f)
        val split = assertNotNull(KeyboardSplitStatus.last)
        assertEquals(SplitMode.AUTO, split.mode)
        assertEquals(SplitVerdict.SPLIT, split.verdict)
        assertEquals(690f, split.screen!!.widthDp)
        assertEquals(829f, split.screen!!.heightDp)
        r.measure(690f)
        assertTrue(split === KeyboardSplitStatus.last, "the same decision again: nothing new is made")
        val cover = systemRig(SplitMode.AUTO, smallest = 411, heightDp = 891)
        cover.measure(411f)
        assertEquals(SplitVerdict.PHONE_SIZED, KeyboardSplitStatus.last!!.verdict)
        val off = systemRig(SplitMode.OFF)
        off.measure(840f)
        assertEquals(SplitVerdict.OFF, KeyboardSplitStatus.last!!.verdict)
        assertNull(KeyboardSplitStatus.last!!.screen, "Off does not read the screen")
        var told = 0
        val listener: () -> Unit = { told++ }
        KeyboardSplitStatus.listen(listener)
        r.frame.forceLayout() // measured at this width before: measure it again
        r.measure(690f)
        assertEquals(1, told, "Settings is told of a new decision")
        KeyboardSplitStatus.stopListening(listener)
    }

}
