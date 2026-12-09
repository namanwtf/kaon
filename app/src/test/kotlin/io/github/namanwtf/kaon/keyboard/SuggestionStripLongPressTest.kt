package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewConfiguration
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Holding a suggestion offers to forget it; a normal tap still picks it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SuggestionStripLongPressTest {

    private fun strip(): SuggestionStripView {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val s = SuggestionStripView(activity)
        activity.setContentView(s)
        s.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        s.layout(0, 0, WIDTH, s.measuredHeight)
        s.setCandidates(listOf(Candidate("hello", CandidateKind.TYPED), Candidate("zorblax", CandidateKind.COMPLETION)))
        return s
    }

    private fun touch(view: View, action: Int, x: Float, downAt: Long, at: Long) {
        val e = MotionEvent.obtain(downAt, at, action, x, 20f, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun hold(s: SuggestionStripView, x: Float, ms: Long) {
        val t = SystemClock.uptimeMillis()
        touch(s, MotionEvent.ACTION_DOWN, x, t, t)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        touch(s, MotionEvent.ACTION_UP, x, t, t + ms)
    }

    // the activity lays its content out at this width once the looper runs
    private val WIDTH = 320

    private val longPressMs = ViewConfiguration.getLongPressTimeout() + 100L

    @Test
    fun holdingASuggestionAsksToForgetItAndDoesNotPickIt() {
        val s = strip()
        val picked = ArrayList<Int>()
        val held = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        s.onCandidateLongClick = { held += it; true }
        hold(s, WIDTH / 2f, longPressMs) // the middle slot
        assertEquals(listOf(1), held)
        assertTrue(picked.isEmpty())
    }

    @Test
    fun aHoldThatDoesNothingStillPicksTheSuggestionOnRelease() {
        val s = strip()
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        s.onCandidateLongClick = { false }
        hold(s, WIDTH / 2f, longPressMs)
        assertEquals(listOf(1), picked)
    }

    @Test
    fun aQuickTapPicksAndNeverAsksToForget() {
        val s = strip()
        val picked = ArrayList<Int>()
        var held = 0
        s.onCandidateClick = { picked += it }
        s.onCandidateLongClick = { held++; true }
        hold(s, WIDTH / 6f, 60)
        assertEquals(listOf(0), picked)
        assertEquals(0, held)
    }

    @Test
    fun holdingBuzzesOnlyWithLongPressHaptics() {
        for (haptics in listOf(true, false)) {
            val s = strip()
            s.longPressHaptics = haptics
            s.onCandidateLongClick = { true }
            hold(s, WIDTH / 2f, longPressMs)
            assertEquals(if (haptics) HapticFeedbackConstants.LONG_PRESS else -1, shadowOf(s).lastHapticFeedbackPerformed(), "haptics $haptics")
        }
        assertTrue(strip().longPressHaptics, "on by default, as in 0.1.13")
    }
}
