package io.github.namanwtf.kaon.keyboard

import android.app.Application
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A shortcut's text on the bar, and the room the strip gives the autofill chips. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ShortcutOnTheStripTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun strip(): SuggestionStripView = SuggestionStripView(app).also {
        it.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        it.layout(0, 0, it.measuredWidth, it.measuredHeight)
    }

    private fun shown(s: SuggestionStripView): List<String?> {
        val f = SuggestionStripView::class.java.getDeclaredField("shown").apply { isAccessible = true }
        return (f.get(s) as Array<*>).map { it as String? }
    }

    @Test
    fun aShortcutsTextIsOneLineOnTheBar() {
        val s = strip()
        s.setCandidates(listOf(Candidate("sig", CandidateKind.TYPED), Candidate("Best,\nAsha", CandidateKind.SHORTCUT)))
        val texts = shown(s)
        assertEquals("sig", texts[0])
        assertFalse(texts[1]!!.contains('\n'), "${texts[1]}")
        assertTrue(texts[1]!!.startsWith("Best,"))
    }

    @Test
    fun theStripSaysWhereTheAutofillChipsMayGo() {
        val s = strip()
        var last = Triple(false, 0, 0)
        s.onAutofillArea = { room, l, r -> last = Triple(room, l, r) }
        s.setEmojiSuggestions(listOf("😀"))
        s.autofillShown = true
        assertTrue(last.first)
        assertTrue(last.second >= 0 && last.third <= s.width && last.third - last.second > s.width / 2, "$last")
        val wide = last
        s.setClip("copied")
        assertTrue(last.second > wide.second, "after the paste chip: $last")
        s.setClip(null)
        s.showUndo("Undo")
        assertTrue(last.third < wide.third, "before the Undo chip: $last")
        s.showUndo(null)
        s.micShown = true
        assertTrue(last.third < wide.third, "before the microphone: $last")
        s.autofillShown = false
        assertFalse(last.first)
    }
}
