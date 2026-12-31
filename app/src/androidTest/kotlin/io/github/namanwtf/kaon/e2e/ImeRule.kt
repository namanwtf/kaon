package io.github.namanwtf.kaon.e2e

import android.content.ComponentName
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import io.github.namanwtf.kaon.ime.KaonInputMethodService
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Makes Kaon the keyboard of the device for the duration of a test, with settings that make typing deterministic, and
 * puts the device back afterwards.
 *
 * Before: wake and unlock, let the soft keyboard show although the emulator has a hardware keyboard, enable Kaon with
 * `ime enable`, select it with `ime set`, then wait until the system settings really say so. Settings: no haptics, no key
 * preview, no suggestions or auto-correction, no swipe typing, no gestures. A test switches on what it needs in [configure].
 *
 * After: the previous keyboard is selected again (and Kaon switched off again if it was off before) and Kaon's settings
 * are cleared. Run on an emulator or a spare device.
 */
class ImeRule(private val configure: KaonPrefs.() -> Unit = {}) : TestRule {

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            val device = UiDevice.getInstance(instrumentation)
            val id = imeId(context)
            val before = Previous(
                defaultIme = defaultIme(context),
                wasEnabled = isEnabled(context, id),
                showWithHardKeyboard = secureSetting(SHOW_IME_WITH_HARD_KEYBOARD)?.toIntOrNull() ?: 0,
            )
            try {
                prepareDevice(device)
                selectKaon(context, device, id)
                val prefs = KaonPrefs.from(context)
                applyBaseline(prefs)
                prefs.configure()
                base.evaluate()
            } finally {
                restore(context, device, id, before)
            }
        }
    }

    private class Previous(val defaultIme: String?, val wasEnabled: Boolean, val showWithHardKeyboard: Int)

    private fun prepareDevice(device: UiDevice) {
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        // an emulator has a hardware keyboard, and with one attached Android keeps the on-screen keyboard hidden by default
        device.executeShellCommand("settings put secure $SHOW_IME_WITH_HARD_KEYBOARD 1")
    }

    private fun selectKaon(context: Context, device: UiDevice, id: String) {
        // `ime` only knows a keyboard once the package manager has scanned it, so the commands are repeated until the settings agree
        Waits.until("Kaon ($id) to be enabled as a keyboard") {
            if (!isEnabled(context, id)) device.executeShellCommand("ime enable $id")
            isEnabled(context, id)
        }
        Waits.until("Kaon ($id) to be the selected keyboard") {
            if (defaultIme(context) != id) device.executeShellCommand("ime set $id")
            defaultIme(context) == id
        }
    }

    private fun restore(context: Context, device: UiDevice, id: String, before: Previous) {
        KaonPrefs.from(context).resetAll()
        val previous = before.defaultIme
        if (!previous.isNullOrEmpty() && previous != id) device.executeShellCommand("ime set $previous")
        if (!before.wasEnabled) device.executeShellCommand("ime disable $id")
        device.executeShellCommand("settings put secure $SHOW_IME_WITH_HARD_KEYBOARD ${before.showWithHardKeyboard}")
    }

    companion object {
        private const val SHOW_IME_WITH_HARD_KEYBOARD = "show_ime_with_hard_keyboard"

        /** `package/class` of Kaon's input method service, as `ime` and the system settings spell it. */
        fun imeId(context: Context): String = ComponentName(context, KaonInputMethodService::class.java).flattenToShortString()

        /**
         * Secure settings are read through the shell: apps targeting Android 14+ may not read `enabled_input_methods` and
         * `default_input_method` with `Settings.Secure` (a SecurityException), and the shell may.
         */
        fun secureSetting(name: String): String? {
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            val value = device.executeShellCommand("settings get secure $name").trim()
            return if (value.isEmpty() || value == "null") null else value
        }

        fun defaultIme(@Suppress("UNUSED_PARAMETER") context: Context): String? = secureSetting("default_input_method")

        fun enabledList(): String = secureSetting("enabled_input_methods").orEmpty()

        fun isEnabled(@Suppress("UNUSED_PARAMETER") context: Context, id: String): Boolean =
            enabledList().split(':').any { it.substringBefore(';') == id }

        /** The settings every test starts from: nothing that could change what a key press types. */
        fun applyBaseline(prefs: KaonPrefs) {
            prefs.resetAll()
            // as a new install whose keyboard has started once: the one-time upgrade of older settings is done
            prefs.migrate()
            prefs.haptics = false
            prefs.sound = false
            prefs.keyPreview = false
            prefs.suggestions = false
            prefs.autoCorrect = false
            prefs.doubleSpacePeriod = false
            prefs.swipeTyping = false
            prefs.gestureFlickUp = false
            prefs.gestureSwipeLeftDelete = false
            prefs.gestureSwipeDownSymbols = false
            prefs.gestureTrackpad = false
            // no microphone key: with the Voice add-on installed it would shift the space bar and every tap the robot computes
            prefs.voiceKey = false
            // the bottom row and the strip as the robot computes them (KeyboardRobot.layout resolves the plain page): the globe
            // with one language, no emoji key, no comma actions, the toolbar as it was by default up to 0.1.6, no copied-text chip
            // (NewDefaultsTest runs with the defaults instead)
            prefs.oneLanguageGlobe = true
            prefs.stripMic = false
            prefs.emojiKey = false
            prefs.commaSettings = false
            prefs.toolbarButton = true
            // no Writing help button before its download (the toolbar the robot's tests were written for; WritingHelpPanelTest
            // turns it on)
            prefs.writingButtonBeforeDownload = false
            prefs.clipboardSuggest = false
            // the whole keyboard the robot computes, also on a big screen (SplitKeyboardTest chooses for itself)
            prefs.splitKeyboard = "off"
        }
    }
}
