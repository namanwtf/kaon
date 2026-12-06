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

    @Test fun everyPreferenceThatExistedBeforeKeepsItsDefault() {
        // the snapshot of origin/main (KaonPrefs.Defaults there), read through the getters of a fresh store
        val p = KaonPrefs(io.github.namanwtf.kaon.settings.FakeSharedPreferences())
        assertEquals(true, p.haptics); assertEquals(0, p.vibrationStrength); assertEquals(false, p.sound); assertEquals(50, p.soundVolume)
        assertEquals(true, p.keyPreview); assertEquals(false, p.numberRow); assertEquals(true, p.dynamicColor); assertEquals(false, p.amoledBlack)
        assertEquals(100, p.keyHeightPercent); assertEquals(false, p.oneHanded); assertEquals(true, p.oneHandedRight)
        assertEquals(true, p.autoCapitalise); assertEquals(true, p.autoCorrect); assertEquals(true, p.suggestions)
        assertEquals(true, p.doubleSpacePeriod); assertEquals(true, p.smartPunctuation)
        assertEquals(true, p.gestureFlickUp); assertEquals(true, p.gestureFlickUpHints); assertEquals(false, p.gestureSwipeLeftDelete)
        assertEquals(true, p.gestureSwipeDownSymbols); assertEquals(true, p.gestureTrackpad); assertEquals(false, p.gestureTrackpadLongPress)
        assertEquals(true, p.gestureSwipeRightUndo); assertEquals(false, p.incognitoForce); assertEquals(true, p.voiceKey)
        assertEquals(true, p.voiceLiveText); assertEquals(false, p.voiceAutoLanguage); assertEquals(350, p.longPressDelayMs)
        assertEquals(listOf("en_qwerty"), p.enabledLayouts); assertEquals("en_qwerty", p.currentLayout)
    }

    @Test fun newSwitchesAreOffAndNormalSensitivityIsTheStandard() {
        assertFalse(KaonPrefs.Defaults.GESTURE_DELETE_RUN)
        assertFalse(KaonPrefs.Defaults.SPACE_BAR_FULL_NAME)
        assertFalse(KaonPrefs.Defaults.FASTER_BACKSPACE)
        assertEquals("normal", KaonPrefs.Defaults.GESTURE_SENSITIVITY)
        assertEquals("comfortable", KaonPrefs.Defaults.BIG_SCREEN_WIDTH)
    }

    @Test fun flickUpAtNormalAcceptsWhatItAlwaysAccepted() {
        // 0.7 of a key height in 120 ms: a flick since the first version; Firm asks for more
        val normal = rig().also { it.view.setFlickWords(listOf(FlickWord("g", "good"))); it.view.settleHintsForTest() }
        normal.dragFrom(normal.indexOfLetter("g"), 0f, -0.7f, durationMs = 120)
        assertEquals(listOf("word:good"), normal.events.log)
        val firm = rig(GestureRig.ALL_ON.copy(swipeLeftDelete = false, sensitivity = io.github.namanwtf.kaon.gestures.GestureSensitivity.FIRM))
        firm.view.setFlickWords(listOf(FlickWord("g", "good"))); firm.view.settleHintsForTest()
        firm.dragFrom(firm.indexOfLetter("g"), 0f, -0.7f, durationMs = 120)
        assertEquals(listOf("text:g"), firm.events.log)
    }

    @Test fun aClearFlickUpStillInsertsTheWordWithTheDefaults() {
        val r = rig().also { it.view.setFlickWords(listOf(FlickWord("g", "good"))); it.view.settleHintsForTest() }
        r.dragFrom(r.indexOfLetter("g"), 0f, -1.2f, durationMs = 100)
        assertEquals(listOf("word:good"), r.events.log)
    }

    @Test fun theSpaceBarKeepsItsOldTouchBehaviour() {
        // a slow drag is the trackpad; a quick drag is the trackpad too (there is no language swipe any more)
        for (ms in listOf(110L, 400L)) {
            val r = rig()
            r.dragFrom(r.indexOfType(KeyType.SPACE), 3f, 0f, durationMs = ms)
            assertTrue(r.events.log.first() == "trackStart", "drag in $ms ms: ${r.events.log}")
            assertTrue(r.events.log.none { it.startsWith("space") && it != "space" }, r.events.log.toString())
        }
        val tap = rig()
        tap.tap(tap.indexOfType(KeyType.SPACE))
        assertEquals(listOf("space"), tap.events.log)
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
