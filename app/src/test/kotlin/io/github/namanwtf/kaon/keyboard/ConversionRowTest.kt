package io.github.namanwtf.kaon.keyboard

import android.app.Application
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.Candidate
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The strip's conversion row of the Japanese and Chinese layouts (docs/CJK.md): one row that scrolls, a tap picks a word. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ConversionRowTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun strip(): SuggestionStripView = SuggestionStripView(app).also {
        it.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        it.layout(0, 0, it.measuredWidth, it.measuredHeight)
    }

    private fun touch(view: View, action: Int, x: Float, at: Long) {
        val e = MotionEvent.obtain(0L, at, action, x, 20f, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun tap(view: View, x: Float) {
        touch(view, MotionEvent.ACTION_DOWN, x, 0L)
        touch(view, MotionEvent.ACTION_UP, x, 50L)
    }

    private val words = listOf("日本語", "にほんご", "ニホンゴ", "日本", "二本", "にほん") + (1..30).map { "語$it" }

    @Test
    fun aTapPicksTheWordUnderTheFinger() {
        val s = strip()
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        s.setCandidates(words.map { Candidate(it) })
        s.setConversion(words)
        tap(s, 30f)
        assertEquals(listOf(0), picked, "the first word starts the row")
        s.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1080, maxOf(1, s.height), android.graphics.Bitmap.Config.ARGB_8888)))
    }

    @Test
    fun aSlideScrollsTheRowAndPicksNothing() {
        val s = strip()
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        s.setConversion(words)
        touch(s, MotionEvent.ACTION_DOWN, 900f, 0L)
        touch(s, MotionEvent.ACTION_MOVE, 500f, 20L)
        touch(s, MotionEvent.ACTION_MOVE, 100f, 40L)
        touch(s, MotionEvent.ACTION_UP, 100f, 60L)
        assertEquals(emptyList(), picked)
        // scrolled: the word at the start of the row is no longer the first
        tap(s, 30f)
        assertEquals(1, picked.size)
        assert(picked[0] > 0) { "$picked" }
    }

    @Test
    fun noConversionsPutsTheRowBack() {
        val s = strip()
        s.setConversion(words)
        s.setConversion(emptyList())
        assertNull(s.conversion)
        s.setConversion(null)
        assertNull(s.conversion)
    }
}
