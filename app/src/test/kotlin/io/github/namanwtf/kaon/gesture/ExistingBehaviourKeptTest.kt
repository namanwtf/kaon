package io.github.namanwtf.kaon.gesture

import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.SpaceBarText
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Evidence that what was there before is still there: every new switch is off by default, the older behaviours are one
 * setting away, and the established gestures work with the default settings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExistingBehaviourKeptTest {
    private fun rig(config: GestureConfig = GestureRig.ALL_ON.copy(swipeLeftDelete = false)) = GestureRig(swipeTyping = false, config = config)

    @Test fun newSwitchesAreOffAndTheOldDefaultsAreUnchanged() {
        assertFalse(KaonPrefs.Defaults.GESTURE_SPACE_SWIPE_LANGUAGE)
        assertFalse(KaonPrefs.Defaults.GESTURE_DELETE_RUN)
        assertFalse(KaonPrefs.Defaults.GESTURE_FLICK_UP_CLASSIC)
        assertFalse(KaonPrefs.Defaults.SPACE_BAR_FULL_NAME)
        assertEquals("normal", KaonPrefs.Defaults.GESTURE_SENSITIVITY)
        assertEquals("comfortable", KaonPrefs.Defaults.BIG_SCREEN_WIDTH)
    }

    @Test fun theOlderFlickUpIsOneSettingAway() {
        // 0.7 of a key height in 120 ms: a flick under the earlier rules, a plain key press under the careful ones
        val careful = rig().also { it.view.setFlickWords(listOf(FlickWord("g", "good"))); it.view.settleHintsForTest() }
        careful.dragFrom(careful.indexOfLetter("g"), 0f, -0.7f, durationMs = 120)
        assertEquals(listOf("text:g"), careful.events.log)
        val older = rig(GestureRig.ALL_ON.copy(swipeLeftDelete = false, flickUpClassic = true))
        older.view.setFlickWords(listOf(FlickWord("g", "good"))); older.view.settleHintsForTest()
        older.dragFrom(older.indexOfLetter("g"), 0f, -0.7f, durationMs = 120)
        assertEquals(listOf("word:good"), older.events.log)
    }

    @Test fun aClearFlickUpStillInsertsTheWordWithTheDefaults() {
        val r = rig().also { it.view.setFlickWords(listOf(FlickWord("g", "good"))); it.view.settleHintsForTest() }
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("word:good"), r.events.log)
    }

    @Test fun theSpaceBarStillMovesTheCursorAndTheLanguageSwipeIsOffUnlessAsked() {
        val r = rig()
        r.dragFrom(r.indexOfType(KeyType.SPACE), 3f, 0f, durationMs = 400)
        assertTrue(r.events.log.first() == "trackStart", r.events.log.toString())
        val q = rig()
        q.dragFrom(q.indexOfType(KeyType.SPACE), 1.4f, 0f, durationMs = 110)
        assertTrue(q.events.log.none { it == "spaceNext" || it == "spacePrevious" }, q.events.log.toString())
    }

    @Test fun aTapStillTypesTheKeyAndTheSpaceBarStillTypesASpace() {
        val r = rig()
        r.dragFrom(r.indexOfLetter("g"), 0f, 0f, durationMs = 60)
        r.dragFrom(r.indexOfType(KeyType.SPACE), 0f, 0f, durationMs = 60)
        assertEquals(listOf("text:g", "space"), r.events.log)
    }

    @Test fun theWholeLayoutNameStaysOnTheSpaceBarWithItsSetting() {
        val layout = GestureRig().layout
        val full = SpaceBarText.full(layout)
        assertEquals(layout.name, full.language)
        assertEquals("", full.variant)
    }
}
