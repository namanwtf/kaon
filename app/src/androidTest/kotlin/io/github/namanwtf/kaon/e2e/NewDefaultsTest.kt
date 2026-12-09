package io.github.namanwtf.kaon.e2e

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The keyboard as a new install shows it: the other tests keep the bottom row and the strip of 0.1.6 (see
 * [ImeRule.applyBaseline]), this one puts the defaults back for them, with one layout. Found through the accessibility tree
 * and the screen, so it checks what a person sees: words on the bar, the emoji key and no globe, the bar still drawn with the
 * emoji panel open, and a comma from holding the comma key.
 */
@RunWith(AndroidJUnit4::class)
class NewDefaultsTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule {
        enabledLayouts = listOf("en_qwerty")
        suggestions = KaonPrefs.Defaults.SUGGESTIONS
        oneLanguageGlobe = KaonPrefs.Defaults.ONE_LANGUAGE_GLOBE
        stripMic = KaonPrefs.Defaults.STRIP_MIC
        emojiKey = KaonPrefs.Defaults.EMOJI_KEY
        commaSettings = KaonPrefs.Defaults.COMMA_SETTINGS
        toolbarButton = KaonPrefs.Defaults.TOOLBAR_BUTTON
        // the copied-text chip reads the clipboard: left off, so what an earlier test copied cannot change the bar
        clipboardSuggest = false
    }

    private val device get() = UiDevice.getInstance(instrumentation)

    private fun desc(id: Int) = context.getString(id)

    @Test
    fun theBarShowsWordsAtFieldStart() {
        openEditor()
        val band = StripBand.find(device, context)
        // a word the bar offers, as a screen reader finds it ("Suggestion: The"), and its letters drawn where it is
        val prefix = context.getString(R.string.suggestion_slot, "")
        val word = Waits.poll("a word on the bar at field start", Waits.SLOW_TIMEOUT_MS) {
            device.findObject(By.descStartsWith(prefix))?.takeIf { (it.contentDescription?.length ?: 0) > prefix.length }
        }
        val slot = word.visibleBounds
        StripBand.assertInk(instrumentation, slot, "where '${word.contentDescription}' is", min = 20)
        StripBand.assertInk(instrumentation, band, "at field start with the defaults")
    }

    @Test
    fun oneLayoutHasTheEmojiKeyAndNoGlobe() {
        openEditor()
        assertNotNull("no emoji key", device.wait(Until.findObject(By.desc(desc(R.string.key_emoji))), Waits.DEFAULT_TIMEOUT_MS))
        assertNull("a globe with one layout", device.findObject(By.desc(desc(R.string.key_language))))
    }

    @Test
    fun theEmojiKeyOpensThePanelAndTheBarStaysDrawn() {
        openEditor()
        val key = device.wait(Until.findObject(By.desc(desc(R.string.key_emoji))), Waits.DEFAULT_TIMEOUT_MS)
        assertNotNull("no emoji key", key)
        key!!.click()
        assertNotNull("the panel did not open", device.wait(Until.findObject(By.desc(desc(R.string.emoji_back_to_letters))), Waits.SLOW_TIMEOUT_MS))
        StripBand.assertInk(instrumentation, StripBand.find(device, context), "with the emoji panel open")
        StripBand.assertItemDrawn(device, instrumentation, context, "with the emoji panel open")
    }

    @Test
    fun holdingTheCommaAndLettingGoTypesAComma() {
        val robot = openEditor()
        val comma = device.wait(Until.findObject(By.desc(desc(R.string.key_comma))), Waits.DEFAULT_TIMEOUT_MS)
        assertNotNull("no comma key", comma)
        val r = comma!!.visibleBounds
        TouchInjector(instrumentation.uiAutomation).hold(r.exactCenterX(), r.exactCenterY(), prefs.longPressDelayMs + 350L)
        Waits.untilEquals("the field after holding the comma", ",") { robot.text() }
    }

    /**
     * "Show numbers on the top row" is off on a new install: the top right corner of the e key has no digit drawn in it.
     * Switched on, the 3 appears there, on the open keyboard. Measured as the content in that corner with the switch off and on
     * (the same letter, the same key, so only the digit makes the difference).
     */
    @Test
    fun theTopRowShowsNoDigitsUntilTheyAreSwitchedOn() {
        assertEquals(false, prefs.topRowNumberHints)
        openEditor()
        val key = Waits.poll("the e key in the accessibility tree") {
            (device.findObject(By.desc("e")) ?: device.findObject(By.desc("E")))?.visibleBounds?.takeIf { it.width() > 0 && it.height() > 0 }
        }
        // where the digit is drawn: the right part of the key's upper half
        val corner = Rect(
            key.right - key.width() * 2 / 5, key.top + key.height() / 25,
            key.right - key.width() / 25, key.top + key.height() * 2 / 5,
        )
        fun settledInk(): Int {
            var last = -1
            return Waits.poll("the corner of the e key to stop changing") {
                Waits.frames(3)
                val now = StripBand.ink(instrumentation, corner)
                if (now == last) now else { last = now; null }
            }
        }
        val off = settledInk()
        prefs.topRowNumberHints = true
        val on = Waits.poll("the digit to be drawn in the corner of the e key (off: $off pixels)") {
            settledInk().takeIf { it > off + MIN_DIGIT_INK }
        }
        assertTrue("the digit appeared: $off then $on pixels", on > off + MIN_DIGIT_INK)
        prefs.topRowNumberHints = false
        Waits.poll("the digit to go away again (off: $off, on: $on)") { settledInk().takeIf { it < on - MIN_DIGIT_INK } }
    }

    private companion object {
        /** Fewer pixels than the smallest digit draws on any emulator the tests run on. */
        const val MIN_DIGIT_INK = 15
    }
}
