package io.github.namanwtf.kaon.e2e

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * When a keyboard test fails, records what the device was doing at that moment and attaches it to the failure (as a suppressed
 * exception, so the test's own assertion and message stay exactly as they were): the windows on screen and which one has the
 * focus (a system dialog over the keyboard eats taps), and the recent system log lines about input, windows, input methods,
 * ANRs and the app. The job log prints it with the failure (tools/ci/print_test_failures.py), so a failure in CI can be read
 * without downloading anything.
 *
 * It runs inside [ImeRule] (a higher order), so it sees the device before the rule puts the previous keyboard back.
 */
class DeviceContextOnFailure : TestRule {

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            try {
                base.evaluate()
            } catch (failure: Throwable) {
                runCatching { failure.addSuppressed(DeviceContext(describe())) }
                throw failure
            }
        }
    }

    /** Carries the device's state at the failure; only its message matters. */
    class DeviceContext(message: String) : Throwable(message, null, false, false)

    companion object {
        private val LOG_LINE = Regex(
            "ANR|not responding|InputDispatcher|InputManager|injectInputEvent|WindowManager|ActivityTaskManager|" +
                "InputMethodManager|ImeTracker|InputMethodService|AndroidRuntime|Kaon|lowmemorykiller|am_anr|am_crash|" +
                "am_proc_died|Choreographer|Window\\{",
        )
        private val WINDOW_LINE = Regex("mCurrentFocus|mFocusedApp|mFocusedWindow|isn.t responding|^\\s*Window #\\d+")

        fun describe(): String {
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            fun shell(command: String): String = try {
                device.executeShellCommand(command)
            } catch (e: Exception) {
                "($command failed: $e)"
            }
            val windows = shell("dumpsys window windows").lineSequence().filter { WINDOW_LINE.containsMatchIn(it) }.take(60)
            val log = shell("logcat -d -v threadtime -t 3000").lines().filter { LOG_LINE.containsMatchIn(it) }.takeLast(150)
            return buildString {
                append("--- the device at the failure (uptime ${SystemClock.uptimeMillis()} ms) ---\n")
                append("windows:\n")
                windows.forEach { append("  ").append(it.trim()).append('\n') }
                append("recent log lines about input, windows, keyboards, ANRs and the app (oldest first):\n")
                log.forEach { append("  ").append(it).append('\n') }
            }
        }
    }
}
