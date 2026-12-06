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
class SpaceSwipeAndDeleteRunTest {
    private fun rig(swipe: Boolean = false, config: GestureConfig = GestureRig.ALL_ON.copy(spaceSwipe = true)) =
        GestureRig(swipeTyping = swipe, config = config).also { it.view.feedback.haptics = true }

    // ---- space bar swipe ----

    @Test fun aQuickSwipeAlongTheSpaceBarChangesTheLanguageAndTypesNoSpace() {
        for (forward in listOf(true, false)) {
            val r = rig()
            r.dragFrom(r.indexOfType(KeyType.SPACE), if (forward) 1.4f else -1.4f, 0f, durationMs = 110)
            assertEquals(listOf(if (forward) "spaceNext" else "spacePrevious"), r.events.log)
        }
    }

    @Test fun aSlowerDragStillMovesTheCursor() {
        val r = rig()
        r.dragFrom(r.indexOfType(KeyType.SPACE), 3f, 0f, durationMs = 600)
        assertTrue(r.events.log.first() == "trackStart" && r.events.log.none { it.startsWith("space") }, r.events.log.toString())
    }

    @Test fun withTheSwitchOffTheTrackpadIsExactlyAsBefore() {
        val r = rig(config = GestureRig.ALL_ON)
        r.dragFrom(r.indexOfType(KeyType.SPACE), 1.4f, 0f, durationMs = 110)
        assertTrue(r.events.log.none { it.startsWith("space") && it != "space" }, r.events.log.toString())
        assertTrue(r.events.log.first() == "trackStart", r.events.log.toString())
    }

    @Test fun aTapAndAShortWobbleStillTypeASpace() {
        val r = rig()
        val s = r.indexOfType(KeyType.SPACE)
        r.tap(s)
        r.dragFrom(s, 0.15f, 0.05f, durationMs = 60)
        assertEquals(listOf("space", "space"), r.events.log)
    }

    @Test fun aSwipeThatChangedNothingTypesNoSpaceAndGivesNoBuzz() {
        val r = rig()
        r.events.spaceSwipeResult = false
        r.dragFrom(r.indexOfType(KeyType.SPACE), 1.4f, 0f, durationMs = 110)
        assertEquals(listOf("spaceNext"), r.events.log)
        assertTrue(shadowOf(r.view).lastHapticFeedbackPerformed() != HapticFeedbackConstants.CLOCK_TICK)
        val ok = rig()
        ok.dragFrom(ok.indexOfType(KeyType.SPACE), 1.4f, 0f, durationMs = 110)
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, shadowOf(ok.view).lastHapticFeedbackPerformed())
    }

    @Test fun theSpaceBarSwipeIsReallyOffWithOneLanguage() {
        val c = GestureConfig(spaceSwipe = false, spaceTrackpad = true)
        val r = rig(config = c)
        r.dragFrom(r.indexOfType(KeyType.SPACE), 1.4f, 0f, durationMs = 110)
        assertTrue(r.events.log.none { it.startsWith("spaceN") || it.startsWith("spaceP") })
    }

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
