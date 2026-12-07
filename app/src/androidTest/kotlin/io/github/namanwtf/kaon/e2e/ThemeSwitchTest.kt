package io.github.namanwtf.kaon.e2e

import android.graphics.Color
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.namanwtf.kaon.keyboard.theme.SystemPalette
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * Picking a theme while the keyboard is open, as the gallery in Settings does: the keyboard on screen takes the new colours
 * at once (a plain colour, then a gradient drawn behind the whole keyboard), the key options change the keys, and typing
 * keeps working through all of it. Back to Kaon's own look at the end, as a 0.1.8 user has it.
 */
@RunWith(AndroidJUnit4::class)
class ThemeSwitchTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule {
        themeMode = ThemeMode.LIGHT
        dynamicColor = false
    }

    private fun screenPixel(x: Int, y: Int): Int {
        val shot = instrumentation.uiAutomation.takeScreenshot()
        assertTrue("no screenshot", shot != null)
        return shot!!.getPixel(x.coerceIn(0, shot.width - 1), y.coerceIn(0, shot.height - 1)).also { shot.recycle() }
    }

    private fun near(a: Int, b: Int, tolerance: Int = 6) =
        abs(Color.red(a) - Color.red(b)) <= tolerance && abs(Color.green(a) - Color.green(b)) <= tolerance && abs(Color.blue(a) - Color.blue(b)) <= tolerance

    /** A point of the keyboard's own background: in the padding above the first row, by its left edge. */
    private fun backgroundPoint(b: Rect) = Pair(b.left + 2, b.top + 2)

    private fun waitForBackground(b: Rect, expected: Int, what: String) {
        val (x, y) = backgroundPoint(b)
        Waits.until("the keyboard on screen to show $what (#${Integer.toHexString(expected)})") { near(screenPixel(x, y), expected) }
    }

    @Test
    fun aThemePickedWithTheKeyboardOpenIsUsedAtOnceAndTypingGoesOn() {
        val robot = openEditor()
        var bounds = robot.awaitKeyboard()
        waitForBackground(bounds, SystemPalette.resolve(context, prefs).background, "Kaon's light look")

        // a plain colour
        prefs.keyboardTheme = "sage"
        waitForBackground(bounds, SystemPalette.resolve(context, prefs).background, "Sage")
        robot.type("sage ")
        robot.assertText("sage ")

        // a gradient behind the whole keyboard: its two ends differ
        prefs.keyboardTheme = "aurora"
        Waits.until("a gradient across the keyboard") {
            val a = screenPixel(bounds.left + 2, bounds.bottom - 3)
            val z = screenPixel(bounds.right - 3, bounds.top + 2)
            !near(a, z, 2) && Color.luminance(a) < 0.25f
        }
        robot.type("aurora ")
        robot.assertText("sage aurora ")

        // the key options: wider gaps make narrower keys; the robot lays its keys out with the new gap
        val pitchBefore = robot.keyPitchPx()
        prefs.keyGap = "wide"
        prefs.keyCorners = "round"
        prefs.keyBorders = true
        bounds = robot.awaitKeyboard()
        assertTrue("the same pitch: a key and its gap still fill the row", abs(robot.keyPitchPx() - pitchBefore) < 1.5f)
        robot.type("wide")
        robot.assertText("sage aurora wide")

        // back to Kaon's own look
        prefs.keyboardTheme = "kaon"
        prefs.keyGap = "default"
        prefs.keyCorners = "default"
        prefs.keyBorders = false
        bounds = robot.awaitKeyboard()
        val kaon = SystemPalette.resolve(context, prefs).background
        waitForBackground(bounds, kaon, "Kaon again")
        assertNotEquals("Kaon is not Sage", kaon, io.github.namanwtf.kaon.keyboard.theme.ThemeGallery.byId("sage")!!
            .build(false, false, io.github.namanwtf.kaon.keyboard.theme.ThemeSources(null, null)).background)
        robot.type(" done")
        robot.assertText("sage aurora wide done")
    }

    @Test
    fun theModeStillPicksTheVariantOfAThemeThatHasTwo() {
        prefs.keyboardTheme = "ocean"
        val robot = openEditor()
        val bounds = robot.awaitKeyboard()
        val light = SystemPalette.resolve(context, prefs).background
        waitForBackground(bounds, light, "Ocean, light")
        prefs.themeMode = ThemeMode.DARK
        val dark = SystemPalette.resolve(context, prefs).background
        assertNotEquals(light, dark)
        waitForBackground(bounds, dark, "Ocean, dark")
        robot.type("tide")
        robot.assertText("tide")
    }
}
