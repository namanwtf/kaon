package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The microphone at the end of the suggestion bar and the copied-text chip at its start: where they sit on narrow and wide
 * screens and with large text, that nothing else on the row collides with them, what they do and what a screen reader says;
 * and that with the mic off and no chip the row is exactly what it was.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SuggestionStripMicTest {
    private lateinit var activity: Activity

    private val words = listOf(
        Candidate("hello", CandidateKind.TYPED),
        Candidate("help", CandidateKind.COMPLETION),
        Candidate("helmet", CandidateKind.COMPLETION),
    )

    private val items = listOf(
        ToolbarItem(1, "Emoji", R.drawable.ic_tb_emoji),
        ToolbarItem(2, "Settings", R.drawable.ic_tb_settings),
    )

    @After
    fun tearDown() {
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun strip(width: Int = 360, theme: KeyboardTheme = KeyboardThemes.kaonDark()): SuggestionStripView {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val s = SuggestionStripView(activity)
        s.setTheme(theme)
        activity.setContentView(s, FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT))
        relayout(s, width)
        return s
    }

    private fun relayout(s: SuggestionStripView, width: Int = s.width) {
        s.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        s.layout(0, 0, width, s.measuredHeight)
    }

    private fun press(s: View, x: Float, y: Float, holdMs: Long = 30) {
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        s.dispatchTouchEvent(down)
        down.recycle()
        if (holdMs > 100) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(holdMs))
        val up = MotionEvent.obtain(t, t + holdMs, MotionEvent.ACTION_UP, x, y, 0)
        s.dispatchTouchEvent(up)
        up.recycle()
    }

    private fun tapCentre(s: View, r: Rect) = press(s, r.exactCenterX(), r.exactCenterY())

    private fun node(s: View, id: Int): AccessibilityNodeInfoCompat? {
        val provider = ViewCompat.getAccessibilityDelegate(s)!!.getAccessibilityNodeProvider(s)!!
        return provider.createAccessibilityNodeInfo(id)
    }

    private fun bounds(s: View, id: Int): Rect {
        val r = Rect()
        node(s, id)!!.getBoundsInParent(r)
        return r
    }

    /** The virtual views the strip offers a screen reader now (what is on the row), in its order. */
    private fun collectIds(s: View): List<Int> {
        val helper = ViewCompat.getAccessibilityDelegate(s)!!
        val m = helper.javaClass.getDeclaredMethod("getVisibleVirtualViews", MutableList::class.java)
        m.isAccessible = true
        val ids = ArrayList<Int>()
        m.invoke(helper, ids)
        return ids
    }

    /** Two targets share more than an edge (a word's text area may touch a chip's hit area, but not cross it). */
    private fun overlap(a: Rect, b: Rect): Boolean = minOf(a.right, b.right) - maxOf(a.left, b.left) > 1 && minOf(a.bottom, b.bottom) - maxOf(a.top, b.top) > 1

    private fun picture(s: SuggestionStripView): Bitmap {
        val bmp = Bitmap.createBitmap(s.width, s.height, Bitmap.Config.ARGB_8888)
        s.draw(Canvas(bmp))
        return bmp
    }

    private fun inkIn(s: SuggestionStripView, r: Rect, background: Int): Int {
        val bmp = picture(s)
        var n = 0
        for (y in maxOf(0, r.top) until minOf(bmp.height, r.bottom)) for (x in maxOf(0, r.left) until minOf(bmp.width, r.right)) if (bmp.getPixel(x, y) != background) n++
        return n
    }

    // ---- the mic ----

    @Test
    fun theMicSitsAtTheRightEndAndTheWordsStayClearOfIt() {
        for (width in listOf(300, 360, 411, 600, 900)) {
            val s = strip(width)
            s.setCandidates(words)
            s.micShown = true
            relayout(s)
            val mic = bounds(s, ID_MIC)
            assertEquals(width, mic.right, "at $width px the mic ends at the right edge")
            assertTrue(mic.width() >= 48, "a 48 dp target at $width px: $mic")
            for (i in collectIds(s).filter { it in 0..2 }) {
                val r = bounds(s, i)
                assertTrue(r.right <= mic.left, "word $i ($r) runs into the mic ($mic) at $width px")
            }
        }
    }

    @Test
    fun theMiddleWordIsStillTheBestOneWithTheMic() {
        val s = strip(411)
        s.setCandidates(words)
        s.micShown = true
        relayout(s)
        val a = bounds(s, 0)
        val b = bounds(s, 1)
        val c = bounds(s, 2)
        assertTrue(a.right <= b.left && b.right <= c.left, "three words in a row: $a $b $c")
        val mid = (b.left + b.right) / 2
        val free = bounds(s, ID_MIC).left
        assertTrue(kotlin.math.abs(mid - free / 2) < free / 6, "the middle word ($b) is near the middle of the space left of the mic ($free)")
    }

    @Test
    fun tappingTheMicCallsTheDictationEntryPointAndTheWordsStillWork() {
        val s = strip(360)
        s.setCandidates(words)
        s.micShown = true
        relayout(s)
        var mic = 0
        var picked = -1
        s.onMic = { mic++ }
        s.onCandidateClick = { picked = it }
        tapCentre(s, bounds(s, ID_MIC))
        assertEquals(1, mic)
        tapCentre(s, bounds(s, 1))
        assertEquals(1, picked)
        assertEquals(1, mic)
    }

    @Test
    fun aScreenReaderCallsItVoiceTypingAndStopWhileDictating() {
        val s = strip(360)
        s.micShown = true
        relayout(s)
        assertEquals("Voice typing", node(s, ID_MIC)!!.contentDescription)
        assertTrue(node(s, ID_MIC)!!.isClickable)
        s.micActive = true
        assertEquals(activity.getString(R.string.key_mic_stop), node(s, ID_MIC)!!.contentDescription)
    }

    @Test
    fun whileDictatingTheStatusShowsAndTheMicStaysToStopIt() {
        val s = strip(360)
        s.micShown = true
        s.setVoiceStatus(VoiceStripStatus("Listening…", transcript = false))
        s.micActive = true
        relayout(s)
        val mic = bounds(s, ID_MIC)
        assertEquals(360, mic.right)
        var taps = 0
        s.onMic = { taps++ }
        tapCentre(s, mic)
        assertEquals(1, taps, "a tap on the mic stops the dictation")
    }

    @Test
    fun theMicIsDrawnInEveryTheme() {
        for ((name, theme) in listOf("light" to KeyboardThemes.kaonLight(), "dark" to KeyboardThemes.kaonDark(), "amoled" to KeyboardThemes.kaonDark(amoled = true))) {
            val s = strip(360, theme)
            s.micShown = true
            relayout(s)
            assertTrue(inkIn(s, bounds(s, ID_MIC), theme.stripBackground) > 30, "$name: the mic is not visible")
        }
    }

    @Test
    fun largeTextKeepsTheMicAndTheWordsApart() {
        RuntimeEnvironment.setFontScale(2f)
        for (width in listOf(300, 360, 600)) {
            val s = strip(width)
            s.setCandidates(words)
            s.micShown = true
            relayout(s)
            val mic = bounds(s, ID_MIC)
            assertEquals(width, mic.right)
            for (i in collectIds(s).filter { it in 0..2 }) {
                val r = bounds(s, i)
                assertTrue(r.right <= mic.left, "2x text at $width px: word $i $r over the mic $mic")
            }
        }
    }

    @Test
    fun theUndoChipEmojiChipsAndToolbarDoNotCollideWithTheMic() {
        for (width in listOf(320, 360, 600, 900)) {
            val s = strip(width)
            s.toolbarItems = items
            s.setCandidates(words)
            s.showUndo("Undo")
            s.setEmojiSuggestions(listOf("😀", "👍"))
            s.micShown = true
            relayout(s)
            val ids = collectIds(s)
            val rects = ids.associateWith { bounds(s, it) }
            for ((a, ra) in rects) for ((b, rb) in rects) {
                if (a < b) assertFalse(overlap(ra, rb), "at $width px $a ($ra) and $b ($rb) overlap")
            }
            assertTrue(ID_MIC in ids && ID_CHIP in ids && ID_TOGGLE in ids, "at $width px: $ids")
        }
    }

    @Test
    fun rightToLeftPutsTheMicAtTheStartOfTheLineOnTheLeft() {
        val s = strip(360)
        s.rtl = true
        s.setCandidates(words)
        s.micShown = true
        relayout(s)
        val mic = bounds(s, ID_MIC)
        assertEquals(0, mic.left)
        for (i in collectIds(s).filter { it in 0..2 }) {
            val r = bounds(s, i)
            assertTrue(r.left >= mic.right, "word $i $r over the mic $mic")
        }
    }

    @Test
    fun withTheMicOffTheRowIsExactlyWhatItWas() {
        for (width in listOf(360, 600)) {
            val old = strip(width)
            old.toolbarItems = items
            old.setCandidates(words)
            old.showUndo("Undo")
            relayout(old)
            val before = picture(old)
            val beforeIds = collectIds(old).associateWith { bounds(old, it) }

            val s = strip(width)
            s.toolbarItems = items
            s.setCandidates(words)
            s.showUndo("Undo")
            s.micShown = true
            s.setClip("copied")
            relayout(s)
            s.micShown = false
            s.setClip(null)
            relayout(s)
            assertTrue(before.sameAs(picture(s)), "at $width px the row differs from the old one")
            assertEquals(beforeIds, collectIds(s).associateWith { bounds(s, it) })
            assertFalse(ID_MIC in collectIds(s))
        }
    }

    // ---- the copied-text chip ----

    @Test
    fun theCopiedTextChipSitsAtTheStartAndPastesOnATap() {
        val s = strip(360)
        s.micShown = true
        s.setClip("See you at 5", "Paste copied text: See you at 5")
        relayout(s)
        val clip = bounds(s, ID_CLIP)
        val mic = bounds(s, ID_MIC)
        assertTrue(clip.left < 60, "at the start: $clip")
        assertTrue(clip.right <= mic.left)
        assertEquals("Paste copied text: See you at 5", node(s, ID_CLIP)!!.contentDescription)
        var pasted = 0
        s.onClipChip = { pasted++ }
        tapCentre(s, clip)
        assertEquals(1, pasted)
        assertTrue(inkIn(s, clip, KeyboardThemes.kaonDark().stripBackground) > 100, "the chip is drawn")
    }

    @Test
    fun holdingTheChipDismissesItWithoutPasting() {
        val s = strip(360)
        s.setClip("hello")
        relayout(s)
        var pasted = 0
        var dismissed = 0
        s.onClipChip = { pasted++ }
        s.onClipDismiss = { dismissed++ }
        val r = bounds(s, ID_CLIP)
        press(s, r.exactCenterX(), r.exactCenterY(), holdMs = ViewConfiguration.getLongPressTimeout() + 100L)
        assertEquals(1, dismissed)
        assertEquals(0, pasted)
    }

    @Test
    fun aLongClipIsCutToFitAndTheWordsKeepTheirPlaceWithTheChip() {
        for (width in listOf(300, 360, 600)) {
            val s = strip(width)
            s.setCandidates(words)
            s.micShown = true
            s.setClip("a long piece of copied text that is far wider than the chip may ever be on any phone")
            relayout(s)
            val clip = bounds(s, ID_CLIP)
            assertTrue(clip.width() <= width * 0.5f, "at $width px the chip takes $clip")
            val ids = collectIds(s)
            val rects = ids.associateWith { bounds(s, it) }
            for ((a, ra) in rects) for ((b, rb) in rects) {
                if (a < b) assertFalse(overlap(ra, rb), "at $width px $a ($ra) and $b ($rb) overlap")
            }
            assertTrue(ids.count { it in 0..2 } >= 2, "at $width px at least two words show beside the chip: $ids")
        }
    }

    @Test
    fun aSensitiveClipIsReadAsHidden() {
        val s = strip(360)
        s.setClip("Paste", "Paste copied text, hidden because it looks private")
        relayout(s)
        assertEquals("Paste copied text, hidden because it looks private", node(s, ID_CLIP)!!.contentDescription)
    }

    private companion object {
        // the strip's virtual view ids (SuggestionStripView): the words are 0..2
        const val ID_TOGGLE = 20
        const val ID_CHIP = 21
        const val ID_MIC = 23
        const val ID_CLIP = 24
        const val ID_EMOJI = 30
        const val ID_PILLS = 100
    }
}
