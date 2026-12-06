package io.github.namanwtf.kaon.e2e

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The band above the keys, on a real screen with hardware drawing: it must show what the strip draws. 0.1.6 painted the keys'
 * background over it (see the unit test of the same name), so a phone showed an empty black bar where the toolbar and the
 * suggestions belong.
 */
@RunWith(AndroidJUnit4::class)
class StripOnScreenTest : KeyboardTestBase() {

    // the toolbar fills the empty strip, so there is something to see before anything is typed
    @get:Rule
    val ime = ImeRule { toolbarButton = true }

    @Test
    fun theStripBandShowsTheToolbarOnScreen() {
        val robot = openEditor()
        val keys = robot.awaitKeyboard()
        val device = UiDevice.getInstance(instrumentation)
        val desc = context.getString(io.github.namanwtf.kaon.R.string.suggestions_description)
        val strip = device.wait(Until.findObject(By.desc(desc)), 5000)
        assertNotNull("no strip (content description '$desc') on screen", strip)
        val band: Rect = strip!!.visibleBounds
        assertTrue("the strip is above the keys: strip $band, keys $keys", band.bottom <= keys.top + 2 && band.height() > 0)
        Waits.frames(3)
        val shot = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull("no screenshot", shot)
        // the strip's background is the colour most of the band has; the toolbar's buttons are drawn in other colours
        val counts = HashMap<Int, Int>()
        for (y in band.top until band.bottom) for (x in band.left until band.right) {
            val c = shot!!.getPixel(x.coerceIn(0, shot.width - 1), y.coerceIn(0, shot.height - 1))
            counts[c] = (counts[c] ?: 0) + 1
        }
        val background = counts.maxByOrNull { it.value }!!.key
        val ink = counts.filterKeys { it != background }.values.sum()
        assertTrue("the strip band ($band) is blank on screen: $ink pixels differ from its background", ink > band.width() * 2)
    }
}
