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

/**
 * Split keyboard Off against a recorded baseline. src/test/resources/split/off_baseline_a6e3e91.txt was written by the same
 * measurement run on commit a6e3e91, the tree just before the split keyboard: for six pages (letters with and without the
 * number row, symbols, the number pad, Arabic, Bulgarian), three screens (a phone, an unfolded foldable, a tablet held
 * sideways) and one-handed mode off and right, where the keyboard is and every key's rectangle. Off, and a frame nobody set a
 * split mode on, must give exactly those numbers. phone_baseline_a6e3e91.txt holds the same for phones and cover screens
 * (360, 373 and 411 dp upright, a phone held sideways): there every mode, Automatic and Always on big screens included,
 * must give those numbers, since a phone is never split. This covers the frame's plan and the view's layout, not drawing or
 * touch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "xhdpi")
class Off018BaselineTest {
    private val repo = SwipeTestSupport.repo
    private val pages = listOf(
        "en_qwerty.letters" to repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false),
        "en_qwerty.letters.numberRow" to repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, true),
        "en_qwerty.symbols1" to repo.resolve("en_qwerty", LayerKind.SYMBOLS1, FieldVariant.TEXT, false),
        "en_qwerty.numeric" to repo.resolve("en_qwerty", LayerKind.NUMERIC, FieldVariant.TEXT, false),
        "ar_standard.letters" to repo.resolve("ar_standard", LayerKind.LETTERS, FieldVariant.TEXT, false),
        "bg_bds.letters" to repo.resolve("bg_bds", LayerKind.LETTERS, FieldVariant.TEXT, false),
    )
    private val screens = listOf(Triple(411, 411, "phone"), Triple(840, 700, "unfolded"), Triple(1280, 800, "tablet"))

    /** One line of the baseline format for [page] on a frame [widthDp] wide, measured as the recorder did. */
    private fun measure(
        name: String, page: KeyboardLayout, widthDp: Int, smallest: Int, screen: String, oh: OneHandedMode, mode: SplitMode?,
        heightDp: Int = -1,
    ): String {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val kv = KeyboardView(activity)
        val frame = BigScreenFrame(activity).apply {
            orientation = LinearLayout.VERTICAL
            smallestWidthDp = smallest
            windowHeightDp = heightDp
            keyboard = kv
            oneHanded = oh
            if (mode != null) splitMode = mode
            addView(View(activity), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 80))
            addView(kv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        kv.oneHanded = oh
        activity.setContentView(frame, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        kv.setLayout(page)
        frame.measure(View.MeasureSpec.makeMeasureSpec(widthDp * 2, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        frame.layout(0, 0, frame.measuredWidth, frame.measuredHeight)
        val sb = StringBuilder("$name|$screen|$oh|${kv.left},${kv.right},${kv.measuredHeight}|")
        val r = Rect()
        for (i in page.keys.indices) { kv.keyRect(i, r); sb.append("${r.left},${r.top},${r.right},${r.bottom};") }
        return sb.toString()
    }

    @Test fun offAndAnUnsetFrameMatchTheKeyboardRecordedBeforeTheSplitKeyboard() {
        val baseline = File("src/test/resources/split/off_baseline_a6e3e91.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(pages.size * screens.size * 2, baseline.size)
        for (mode in listOf(SplitMode.OFF, null)) {
            var line = 0
            for ((name, page) in pages) for ((w, smallest, screen) in screens) for (oh in listOf(OneHandedMode.OFF, OneHandedMode.RIGHT)) {
                assertEquals(baseline[line++], measure(name, page, w, smallest, screen, oh, mode), "split mode $mode")
            }
        }
    }

    private fun read(file: String) = File("src/test/resources/split/$file").readLines().filter { it.isNotBlank() && !it.startsWith("#") }

    @Test fun onPhonesAndCoverScreensEveryModeMatchesTheKeyboardRecordedBeforeTheSplitKeyboard() {
        // width, smallest width, window height (dp)
        val phones = listOf(
            listOf(360, 360, 780) to "small-phone", listOf(373, 373, 840) to "cover-narrow", listOf(411, 411, 891) to "cover",
            listOf(891, 411, 411) to "phone-sideways",
        )
        val baseline = read("phone_baseline_a6e3e91.txt")
        assertEquals(pages.size * phones.size * 2, baseline.size)
        // the 411 dp phone of the first recording too
        val phone = read("off_baseline_a6e3e91.txt").filter { it.split('|')[1] == "phone" }
        assertEquals(pages.size * 2, phone.size)
        for (mode in listOf(SplitMode.AUTO, SplitMode.BIG_SCREENS, SplitMode.OFF, null)) {
            var line = 0
            var phoneLine = 0
            for ((name, page) in pages) {
                for ((size, screen) in phones) for (oh in listOf(OneHandedMode.OFF, OneHandedMode.RIGHT)) {
                    assertEquals(baseline[line++], measure(name, page, size[0], size[1], screen, oh, mode, size[2]), "split mode $mode")
                }
                for (oh in listOf(OneHandedMode.OFF, OneHandedMode.RIGHT)) {
                    assertEquals(phone[phoneLine++], measure(name, page, 411, 411, "phone", oh, mode, 891), "split mode $mode")
                }
            }
        }
    }
}
