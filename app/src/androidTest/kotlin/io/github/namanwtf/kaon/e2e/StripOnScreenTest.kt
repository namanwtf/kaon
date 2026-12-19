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
        StripBand.assertItemDrawn(device, instrumentation, context, "at field start")
    }

    @Test
    fun theStripBandShowsWithTheEmojiPanelOpen() {
        openEditor()
        val emoji = device.wait(Until.findObject(By.desc(context.getString(R.string.toolbar_emoji))), Waits.DEFAULT_TIMEOUT_MS)
        assertNotNull("no Emoji button on the toolbar", emoji)
        emoji!!.click()
        assertNotNull("the panel did not open", device.wait(Until.findObject(By.desc(context.getString(R.string.emoji_back_to_letters))), Waits.SLOW_TIMEOUT_MS))
        StripBand.assertInk(instrumentation, StripBand.find(device, context), "with the emoji panel open")
        StripBand.assertItemDrawn(device, instrumentation, context, "with the emoji panel open")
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
     * The band's background is the colour most of it has; whatever the strip shows is drawn in other colours. A row that is
     * nearly all ink is a hairline across the band, not content, and is not counted. Looked at again for a few seconds (the
     * first words come once the dictionary has loaded), then asserted: a blank band, as on the phone with 0.1.6, has none.
     */
    fun assertInk(instrumentation: android.app.Instrumentation, area: Rect, what: String, min: Int = MIN_INK) {
        val deadline = android.os.SystemClock.uptimeMillis() + Waits.DEFAULT_TIMEOUT_MS
        var ink: Int
        do {
            Waits.frames(3)
            ink = ink(instrumentation, area)
        } while (ink <= min && android.os.SystemClock.uptimeMillis() < deadline)
        if (ink <= min) {
            val offered = offered(instrumentation)
            throw AssertionError("nothing drawn in the strip ($area) on screen $what: $ink pixels of content; $offered; ${later(instrumentation, area, min)}")
        }
    }

    /** For a failure message only: whether content came later after all (a slow first load) or never (nothing asked to draw it). */
    private fun later(instrumentation: android.app.Instrumentation, area: Rect, min: Int): String {
        val start = android.os.SystemClock.uptimeMillis()
        do {
            Waits.frames(3)
            val ink = ink(instrumentation, area)
            if (ink > min) return "$ink pixels of content ${android.os.SystemClock.uptimeMillis() - start} ms later, ${offered(instrumentation)}"
        } while (android.os.SystemClock.uptimeMillis() - start < Waits.SLOW_TIMEOUT_MS)
        return "still nothing ${Waits.SLOW_TIMEOUT_MS} ms later"
    }

    /** What the strip offers as a screen reader finds it (its items' descriptions), for a failure message. */
    private fun offered(instrumentation: android.app.Instrumentation): String {
        val context = instrumentation.targetContext
        val strip = UiDevice.getInstance(instrumentation).findObject(By.desc(context.getString(R.string.suggestions_description)))
            ?: return "the strip is not in the accessibility tree"
        val items = strip.children.mapNotNull { c -> c.contentDescription?.takeIf { it.isNotEmpty() }?.let { "'$it' at ${c.visibleBounds}" } }
        return "the strip (${strip.visibleBounds}) offers ${if (items.isEmpty()) "nothing" else items.joinToString()}"
    }

    /** Pixels of content in [area] of the screen: not its background colour, and not in a row that is a line across it. */
    fun ink(instrumentation: android.app.Instrumentation, area: Rect): Int {
        val shot = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull("no screenshot", shot)
        fun at(x: Int, y: Int) = shot!!.getPixel(x.coerceIn(0, shot.width - 1), y.coerceIn(0, shot.height - 1))
        val counts = HashMap<Int, Int>()
        for (y in area.top until area.bottom) for (x in area.left until area.right) at(x, y).let { counts[it] = (counts[it] ?: 0) + 1 }
        val background = counts.maxByOrNull { it.value }!!.key
        var ink = 0
        for (y in area.top until area.bottom) {
            var row = 0
            for (x in area.left until area.right) if (at(x, y) != background) row++
            if (row < area.width() * 4 / 5) ink += row
        }
        return ink
    }

    /**
     * Something the strip offers (a word, a toolbar button, an emoji), as a screen reader finds it, is drawn where it says it
     * is: content in its own bounds, not only somewhere in the band.
     */
    fun assertItemDrawn(device: UiDevice, instrumentation: android.app.Instrumentation, context: android.content.Context, what: String) {
        val desc = context.getString(R.string.suggestions_description)
        val item = Waits.poll("something on the strip $what", Waits.SLOW_TIMEOUT_MS) {
            device.findObject(By.desc(desc))?.children?.firstOrNull { c ->
                !c.contentDescription.isNullOrEmpty() && c.visibleBounds.width() > 0 && c.visibleBounds.height() > 0
            }
        }
        assertInk(instrumentation, item.visibleBounds, "where '${item.contentDescription}' is, $what", min = 20)
    }

    /** About a short word's glyphs at the strip's text size; a blank band has none. */
    const val MIN_INK = 150
}
