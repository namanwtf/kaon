package io.github.namanwtf.kaon.gesture

import android.view.HapticFeedbackConstants
import io.github.namanwtf.kaon.keyboard.KeyType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeleteRunGestureTest {
    private fun rig(swipe: Boolean = false, config: GestureConfig = GestureRig.ALL_ON) =
        GestureRig(swipeTyping = swipe, config = config).also { it.view.feedback.haptics = true }

    // ---- swipe-delete runs ----

    private fun swipeLeft(r: GestureRig) = r.dragFrom(r.indexOfLetter("g"), -1.5f, 0f, durationMs = 110)

    @Test fun repeatedQuickSwipesDeleteMoreOnlyWhenTheUserAskedForIt() {
        val off = rig(config = GestureRig.ALL_ON)
        repeat(9) { swipeLeft(off) }
        assertEquals(List(9) { "deleteWord" }, off.events.log, "off: every swipe is one word")
    }

    @Test fun anIsolatedSwipeIsAlwaysOneWordAndABuzz() {
        val r = rig(config = GestureRig.ALL_ON.copy(deleteRun = true))
        swipeLeft(r)
        assertEquals(listOf("deleteWord"), r.events.log)
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, shadowOf(r.view).lastHapticFeedbackPerformed())
    }

    @Test fun aSwipeThatDeletedNothingGivesNoBuzz() {
        val r = rig(config = GestureRig.ALL_ON.copy(deleteRun = true))
        r.events.deleteResult = false
        swipeLeft(r)
        assertEquals(listOf("deleteWord"), r.events.log)
        assertTrue(shadowOf(r.view).lastHapticFeedbackPerformed() != HapticFeedbackConstants.CLOCK_TICK)
    }
}
