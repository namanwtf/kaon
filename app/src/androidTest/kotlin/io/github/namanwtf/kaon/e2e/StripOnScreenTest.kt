package io.github.namanwtf.kaon.e2e

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.R
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The band above the keys, on a real screen with hardware drawing: it must show what the strip draws. 0.1.6 painted the keys'
 * background over it (see the unit test of the same name), so a phone showed an empty black bar where the toolbar and the
 * suggestions belong; the emoji panel did the same while it was open.
 */
@RunWith(AndroidJUnit4::class)
class StripOnScreenTest : KeyboardTestBase() {

    // the toolbar fills the empty strip, so there is something to see before anything is typed
    @get:Rule
    val ime = ImeRule { toolbarButton = true }

    private val device get() = UiDevice.getInstance(instrumentation)

    @Test
    fun theStripBandShowsTheToolbarOnScreen() {
        val robot = openEditor()
        val keys = robot.awaitKeyboard()
        val band = StripBand.find(device, context)
        assertTrue("the strip is above the keys: strip $band, keys $keys", band.bottom <= keys.top + 2 && band.height() > 0)
        StripBand.assertInk(instrumentation, band, "at field start")
    }

    @Test
    fun theStripBandShowsWithTheEmojiPanelOpen() {
        openEditor()
        val emoji = device.wait(Until.findObject(By.desc(context.getString(R.string.toolbar_emoji))), Waits.DEFAULT_TIMEOUT_MS)
        assertNotNull("no Emoji button on the toolbar", emoji)
        emoji!!.click()
        assertNotNull("the panel did not open", device.wait(Until.findObject(By.desc(context.getString(R.string.emoji_back_to_letters))), Waits.SLOW_TIMEOUT_MS))
        StripBand.assertInk(instrumentation, StripBand.find(device, context), "with the emoji panel open")
    }
}

/** The strip's band on screen, found by its description, and whether anything is drawn in it. */
object StripBand {
    fun find(device: UiDevice, context: android.content.Context): Rect {
        val desc = context.getString(R.string.suggestions_description)
        val strip = device.wait(Until.findObject(By.desc(desc)), Waits.DEFAULT_TIMEOUT_MS)
        assertNotNull("no strip (content description '$desc') on screen", strip)
        return strip!!.visibleBounds
    }

    /**
     * The strip's background is the colour most of the band has; whatever it shows is drawn in other colours. Looked at
     * again for a few seconds (the first words come once the dictionary has loaded), then asserted.
     */
    fun assertInk(instrumentation: android.app.Instrumentation, band: Rect, what: String) {
        val deadline = android.os.SystemClock.uptimeMillis() + Waits.DEFAULT_TIMEOUT_MS
        var ink: Int
        do {
            Waits.frames(3)
            ink = ink(instrumentation, band)
        } while (ink <= band.width() * 2 && android.os.SystemClock.uptimeMillis() < deadline)
        assertTrue("the strip band ($band) is blank on screen $what: $ink pixels differ from its background", ink > band.width() * 2)
    }

    private fun ink(instrumentation: android.app.Instrumentation, band: Rect): Int {
        val shot = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull("no screenshot", shot)
        val counts = HashMap<Int, Int>()
        for (y in band.top until band.bottom) for (x in band.left until band.right) {
            val c = shot!!.getPixel(x.coerceIn(0, shot.width - 1), y.coerceIn(0, shot.height - 1))
            counts[c] = (counts[c] ?: 0) + 1
        }
        val background = counts.maxByOrNull { it.value }!!.key
        return counts.filterKeys { it != background }.values.sum()
    }
}
