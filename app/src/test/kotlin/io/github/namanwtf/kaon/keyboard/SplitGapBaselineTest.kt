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
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * "Space between the halves" against the split keyboard of 0.1.12. src/test/resources/split/split_wide_baseline_68f032a.txt
 * was written by this same measurement run on commit 68f032a (Kaon 0.1.12, the halves 36 % of the width): for five split
 * pages (letters with and without the number row, symbols, Arabic, Bulgarian) and six screens (the Tecno Phantom V Fold2's
 * inner screen upright and sideways, the owner's 724 x 784 dp inner screen, 600 dp, 840 dp and a 10 in tablet sideways),
 * where the keyboard is and every key's rectangle. Wide must give exactly those numbers. Medium (the default) gives bigger
 * halves where the 300 dp cap does not apply, and the same where it does (840 dp and the tablet). Narrow, whose cap is
 * 340 dp, differs from both on every screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "xhdpi")
class SplitGapBaselineTest {
    private val repo = SwipeTestSupport.repo
    private val pages = listOf(
        "en_qwerty.letters" to repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false),
        "en_qwerty.letters.numberRow" to repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, true),
        "en_qwerty.symbols1" to repo.resolve("en_qwerty", LayerKind.SYMBOLS1, FieldVariant.TEXT, false),
        "ar_standard.letters" to repo.resolve("ar_standard", LayerKind.LETTERS, FieldVariant.TEXT, false),
        "bg_bds.letters" to repo.resolve("bg_bds", LayerKind.LETTERS, FieldVariant.TEXT, false),
    )

    // width, smallest width, height (dp)
    private val screens = listOf(
        listOf(667, 667, 765) to "tecno-upright", listOf(765, 667, 667) to "tecno-sideways", listOf(724, 724, 784) to "owner-upright",
        listOf(600, 600, 700) to "600", listOf(840, 700, 700) to "unfolded", listOf(1280, 800, 800) to "tablet",
    )

    /** One line of the baseline format: [page] split on a screen of [s] (width, smallest width, height in dp) with [gap]. */
    private fun measure(name: String, page: KeyboardLayout, s: List<Int>, screen: String, gap: SplitGap?): String {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val kv = KeyboardView(activity)
        if (gap != null) kv.splitGap = gap
        val frame = BigScreenFrame(activity).apply {
            orientation = LinearLayout.VERTICAL
            smallestWidthDp = s[1]
            windowHeightDp = s[2]
            windowWidthDp = s[0]
            keyboard = kv
            splitMode = SplitMode.AUTO
            addView(View(activity), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 80))
            addView(kv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        activity.setContentView(frame, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        kv.setLayout(page)
        frame.measure(View.MeasureSpec.makeMeasureSpec(s[0] * 2, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        frame.layout(0, 0, frame.measuredWidth, frame.measuredHeight)
        assertTrue(kv.isSplit, "$name on $screen")
        val sb = StringBuilder("$name|$screen|${kv.left},${kv.right},${kv.measuredHeight}|")
        val r = Rect()
        for (i in kv.currentLayout!!.keys.indices) { kv.keyRect(i, r); sb.append("${r.left},${r.top},${r.right},${r.bottom};") }
        return sb.toString()
    }

    private fun baseline() = File("src/test/resources/split/split_wide_baseline_68f032a.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }

    @Test fun wideIsTheSplitKeyboardOf0112ToThePixel() {
        val baseline = baseline()
        assertEquals(pages.size * screens.size, baseline.size)
        var line = 0
        for ((name, page) in pages) for ((s, screen) in screens) assertEquals(baseline[line++], measure(name, page, s, screen, SplitGap.WIDE))
    }

    /**
     * Deliberately changed after 0.1.12: the default is Medium, bigger halves than 0.1.12 except where the 300 dp cap holds.
     * Narrow is different from Wide and from Medium everywhere, the owner's 724 dp screen and the tablet included.
     */
    @Test fun mediumIsTheDefaultAndNarrowAndMediumDifferFromWideBelowTheCap() {
        val baseline = baseline()
        var line = 0
        for ((name, page) in pages) for ((s, screen) in screens) {
            val wide = baseline[line++]
            val unset = measure(name, page, s, screen, null)
            assertEquals(measure(name, page, s, screen, SplitGap.MEDIUM), unset, "$name on $screen: the default is Medium")
            // 840 dp and the tablet: Medium and Wide both have 300 dp halves (a thumb's reach)
            val medium = measure(name, page, s, screen, SplitGap.MEDIUM)
            if (s[0] >= 830) assertEquals(wide, medium, "Medium, $name on $screen: the 300 dp cap")
            else assertNotEquals(wide, medium, "Medium, $name on $screen: bigger halves than 0.1.12")
            val narrow = measure(name, page, s, screen, SplitGap.NARROW)
            assertNotEquals(wide, narrow, "Narrow, $name on $screen: bigger halves than 0.1.12")
            assertNotEquals(medium, narrow, "Narrow, $name on $screen: bigger halves than Medium")
        }
    }
}
