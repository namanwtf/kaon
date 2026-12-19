package io.github.namanwtf.kaon.e2e

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.InputViewEvents
import org.junit.internal.AssumptionViolatedException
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
            RobotReport.currentTest = "${description.testClass?.simpleName}.${description.methodName}"
            try {
                base.evaluate()
            } catch (skipped: AssumptionViolatedException) {
                throw skipped // a skipped test (an assumption not met, org.junit.AssumptionViolatedException included) is no failure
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
            "ANR|not responding|Dropping event|InputDispatcher|injectInputEvent|InputMethodManagerService|ImeTracker|InputMethodService|" +
                "AndroidRuntime|Kaon|lowmemorykiller|am_anr|am_crash|am_proc_died|ActivityTaskManager: (START|Displayed)|" +
                "Choreographer.*Skipped|Window\\{.*(isn.t responding|Application Not Responding)",
        )

        /** Lines that match but say nothing about the failure (the screenshots of the ink checks, the shell's own echo). */
        private val NOISE = Regex("captureDisplay|UiDevice: Executing shell command: logcat")

        private val FOCUS_LINE = Regex("mCurrentFocus|mFocusedApp|mFocusedWindow|mLastFocus")
        private val WINDOW_LINE = Regex("mCurrentFocus|mFocusedApp|mFocusedWindow|isn.t responding|^\\s*Window #\\d+")

        fun describe(): String {
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            fun shell(command: String): String = try {
                device.executeShellCommand(command)
            } catch (e: Exception) {
                "($command failed: $e)"
            }
            val windows = shell("dumpsys window windows").lineSequence().filter { WINDOW_LINE.containsMatchIn(it) }.take(60) +
                shell("dumpsys window").lineSequence().filter { FOCUS_LINE.containsMatchIn(it) }.distinct().take(8)
            val log = shell("logcat -d -v threadtime -t 3000").lines().filter { LOG_LINE.containsMatchIn(it) && !NOISE.containsMatchIn(it) }.takeLast(120)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val keyboardNow = try {
                device.findObject(By.desc(instrumentation.targetContext.getString(R.string.keyboard_description)))?.visibleBounds?.toString() ?: "not on screen"
            } catch (e: Exception) {
                "($e)"
            }
            val windowBounds = try {
                instrumentation.uiAutomation.windows.joinToString("\n") { w ->
                    val r = android.graphics.Rect().also { w.getBoundsInScreen(it) }
                    "  type ${w.type} layer ${w.layer} ${w.title ?: ""} at $r" + if (w.isFocused) " (focused)" else ""
                }
            } catch (e: Exception) {
                "  ($e)"
            }
            return buildString {
                append("--- the device at the failure (uptime ${SystemClock.uptimeMillis()} ms) ---\n")
                append("the keyboard now: $keyboardNow\n")
                append("windows as accessibility sees them:\n").append(windowBounds).append('\n')
                append("windows:\n")
                windows.forEach { append("  ").append(it.trim()).append('\n') }
                append("touches injected by the test, newest last:\n")
                TouchInjector.recent().lines().forEach { append("  ").append(it).append('\n') }
                append("touches the keyboard's views were given and what they made of them, newest last:\n")
                InputViewEvents.recentTouches().lines().forEach { append("  ").append(it).append('\n') }
                append("what the keyboard and the test field did (the bar, key events, window focus), newest last:\n")
                InputViewEvents.recentStates().lines().forEach { append("  ").append(it).append('\n') }
                append("recent log lines about input, windows, keyboards, ANRs and the app (oldest first):\n")
                log.forEach { append("  ").append(it).append('\n') }
            }
        }
    }
}
