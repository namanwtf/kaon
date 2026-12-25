package io.github.namanwtf.kaon.e2e

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.UiDevice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Dark mode switched on and off: the system builds the keyboard's views again for the new configuration, and the new views
 * must keep clear of the navigation bar as the first ones did. From Android 15 the keyboard window is edge to edge and the
 * keyboard pads itself by the bar's inset; views put in the window after the system had handed the insets out got none, so
 * the bottom row lay under the bar's buttons (seen in the README pictures of 0.1.34, taken in dark mode). The keyboard must
 * sit exactly where it sits in light mode, and typing must go on.
 *
 * The test's field is a new activity after each switch (the system restarts it for the new configuration), so each step
 * checks only what was typed since.
 */
@RunWith(AndroidJUnit4::class)
class NavBarInsetTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule { dynamicColor = false }

    private val device get() = UiDevice.getInstance(instrumentation)
    private var before = "auto"

    @Before
    fun light() {
        before = NightModeRule.current(device)
        NightModeRule.set(device, false)
    }

    @After
    fun restore() {
        Screenshots.step("restore night mode") { device.executeShellCommand("cmd uimode night $before") }
    }

    private fun assertSamePlace(light: Rect, now: Rect, what: String) {
        assertEquals("the keyboard's bottom $what (light: $light, now: $now)", light.bottom, now.bottom)
        assertEquals("the keyboard's height $what (light: $light, now: $now)", light.height(), now.height())
    }

    /** As the README pictures were taken: the keyboard closed, dark mode switched on, then a new field opened. */
    @Test
    fun aKeyboardOpenedAfterDarkModeSwitchedOnKeepsClearOfTheNavigationBar() {
        val light = openEditor().awaitKeyboard()
        closeEditors()
        settle(1500)
        NightModeRule.set(device, true)
        settle(1500)
        val robot = openEditor()
        assertSamePlace(light, robot.awaitKeyboard(), "in a field opened after dark mode switched on")
        robot.type("dark")
        robot.assertText("dark")
        closeEditors()
        settle(1500)
        NightModeRule.set(device, false)
        settle(1500)
        val again = openEditor()
        assertSamePlace(light, again.awaitKeyboard(), "in a field opened after dark mode switched off")
        again.type("light")
        again.assertText("light")
    }

    /** Dark mode switched on and off while the keyboard is open. */
    @Test
    fun theOpenKeyboardKeepsClearOfTheNavigationBarWhenDarkModeChanges() {
        val robot = openEditor()
        val light = robot.awaitKeyboard()
        NightModeRule.set(device, true)
        assertSamePlace(light, robot.awaitKeyboard(), "after dark mode switched on")
        robot.type("dark")
        robot.assertText("dark")
        NightModeRule.set(device, false)
        assertSamePlace(light, robot.awaitKeyboard(), "after dark mode switched off")
        robot.type("light")
        robot.assertText("light")
    }

    private fun settle(ms: Long) = android.os.SystemClock.sleep(ms)
}
