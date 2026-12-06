package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.Assert.assertNotNull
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
}
