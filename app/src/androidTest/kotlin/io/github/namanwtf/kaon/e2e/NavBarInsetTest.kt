package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Dark mode switched on and off while the keyboard is open: the system builds the keyboard's views again for the new
 * configuration, and the new views must keep clear of the navigation bar as the first ones did. From Android 15 the keyboard
 * window is edge to edge and the keyboard pads itself by the bar's inset; views put in the window after the system had handed
 * the insets out got none, so the bottom row lay under the bar's buttons (seen in the README pictures of 0.1.34). The keyboard
 * must stay where it was, and typing must go on.
 */
@RunWith(AndroidJUnit4::class)
class NavBarInsetTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule { dynamicColor = false }

    @Test
    fun theKeyboardKeepsClearOfTheNavigationBarWhenDarkModeChanges() {
        val device = UiDevice.getInstance(instrumentation)
        val before = NightModeRule.current(device)
        try {
            NightModeRule.set(device, false)
            val robot = openEditor()
            val light = robot.awaitKeyboard()
            NightModeRule.set(device, true)
            val dark = robot.awaitKeyboard()
            assertEquals("the keyboard's bottom after dark mode switched on (light: $light, dark: $dark)", light.bottom, dark.bottom)
            assertEquals("its height after dark mode switched on", light.height(), dark.height())
            robot.type("dark ")
            robot.assertText("dark ")
            NightModeRule.set(device, false)
            val back = robot.awaitKeyboard()
            assertEquals("the keyboard's bottom after dark mode switched off (light: $light, again: $back)", light.bottom, back.bottom)
            robot.type("light")
            robot.assertText("dark light")
        } finally {
            Screenshots.step("restore night mode") { device.executeShellCommand("cmd uimode night $before") }
        }
    }
}
