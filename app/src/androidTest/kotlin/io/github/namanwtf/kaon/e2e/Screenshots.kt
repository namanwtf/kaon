package io.github.namanwtf.kaon.e2e

import android.app.Instrumentation
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assume.assumeTrue
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * Support for the screenshot tours ([ScreenshotTour], [SettingsScreenshotTour]). The tours are not assertions: a picture that
 * cannot be taken is logged (tag [TAG]) and skipped, never a failure.
 *
 * Where the pictures go: [DIR], a directory the shell owns (`/data/local/tmp`). The test APK's own storage is removed when
 * Gradle uninstalls the APKs at the end of `connectedDebugAndroidTest`, and the CI step pulls the pictures from here with
 * `adb pull` after Gradle has finished.
 */
object Screenshots {
    const val ARG = "kaonScreenshots"
    const val DIR = "/data/local/tmp/kaon-shots"
    const val TAG = "KaonShots"

    /**
     * The README's pictures ([ReadmeScreenshotTour]) have a switch of their own, so that the E2E workflow, which passes
     * [ARG], does not take them: only the manual screenshots workflow passes `-e kaonReadmeShots true`.
     */
    const val README_ARG = "kaonReadmeShots"

    /** Outermost rule of a tour: skipped (as an assumption, before any device setup) unless `-e kaonScreenshots true` is given. */
    val gate = gateOn(ARG)

    /** The same for the README tour: skipped unless `-e kaonReadmeShots true` is given. */
    val readmeGate = gateOn(README_ARG)

    private fun gateOn(arg: String) = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val flag = InstrumentationRegistry.getArguments().getString(arg)
                assumeTrue("screenshots are off (instrumentation argument $arg is '$flag')", flag == "true")
                base.evaluate()
            }
        }
    }

    /** Runs [block]; a failure is logged and gives null, so one broken step does not stop the rest of the tour. */
    inline fun <T> step(name: String, block: () -> T): T? = try {
        block()
    } catch (t: Throwable) {
        Log.w(TAG, "step '$name' failed: $t")
        null
    }

    /** Lets the last change reach the screen: two drawn frames and a short pause for animations the app runs itself. */
    fun settle(ms: Long = 350) {
        runCatching { Waits.frames(2) }
        SystemClock.sleep(ms)
    }

    /**
     * Takes numbered pictures: `NN-name.png` with NN counting up from [first], so the files sort in the order they were
     * taken. The number advances even when a picture fails, so names stay the same from run to run.
     */
    class Shots(first: Int) {
        private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
        private val device = UiDevice.getInstance(instrumentation)
        private var next = first
        private var pipeBroken = false

        private var directoryMade = false

        fun take(name: String) = take(name, null)

        /**
         * Saves [taken], a picture of the screen taken a moment ago (for a state that lasts too short to take it again, such
         * as a finger held down), or a new picture when it is null.
         */
        fun take(name: String, taken: Bitmap?) {
            if (!directoryMade) {
                directoryMade = true
                step("create $DIR") { device.executeShellCommand("mkdir -p $DIR") }
            }
            val file = "%02d-%s.png".format(next++, name.replace(Regex("[^A-Za-z0-9_-]"), "-"))
            val path = "$DIR/$file"
            val saved = step("screenshot $file") { save(path, taken) } ?: false
            if (saved) Log.i(TAG, "saved $path") else Log.w(TAG, "no picture for $file")
        }

        private fun save(path: String, taken: Bitmap?): Boolean {
            if (taken != null) return writeThroughShell(taken, path) && size(path) > MIN_PNG_BYTES
            if (!pipeBroken) {
                val bitmap = instrumentation.uiAutomation.takeScreenshot()
                if (bitmap != null) {
                    if (writeThroughShell(bitmap, path) && size(path) > MIN_PNG_BYTES) return true
                } else {
                    Log.w(TAG, "UiAutomation.takeScreenshot returned null")
                }
            }
            // the shell's own screen capture, when the bitmap route did not work
            device.executeShellCommand("screencap -p $path")
            return size(path) > MIN_PNG_BYTES
        }

        /**
         * The app cannot write into the shell's directory, but the shell can: the PNG is streamed into `dd of=<path>` run
         * through [android.app.UiAutomation.executeShellCommandRw] (the command is run directly, not through `sh -c`, so
         * there is no `>` redirection to use). Guarded by a timeout, so a stuck pipe costs one picture and not the test.
         */
        private fun writeThroughShell(bitmap: Bitmap, path: String): Boolean {
            val task = FutureTask<Boolean> {
                val fds = instrumentation.uiAutomation.executeShellCommandRw("dd of=$path")
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(fds[1]).use { out ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG compression failed" }
                    }
                    ParcelFileDescriptor.AutoCloseInputStream(fds[0]).use { it.readBytes() }
                    true
                } finally {
                    runCatching { fds[0].close() }
                    runCatching { fds[1].close() }
                }
            }
            Thread(task, "kaon-shot-writer").apply { isDaemon = true }.start()
            return try {
                task.get(WRITE_TIMEOUT_S, TimeUnit.SECONDS)
            } catch (t: Throwable) {
                Log.w(TAG, "writing through the shell failed, using screencap from now on: $t")
                task.cancel(true)
                pipeBroken = true
                false
            }
        }

        private fun size(path: String): Long =
            device.executeShellCommand("wc -c $path").trim().substringBefore(' ').toLongOrNull() ?: -1L
    }

    private const val MIN_PNG_BYTES = 1_000L
    private const val WRITE_TIMEOUT_S = 20L
}

/**
 * Puts the device in light or dark mode (`cmd uimode night yes|no`) for the duration of a test and restores the previous
 * setting afterwards. [dark] decides from the test's description; the mode is set before the rules inside this one run, so
 * activities start in it.
 */
class NightModeRule(private val dark: (Description) -> Boolean) : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val device = UiDevice.getInstance(instrumentation)
            val before = current(device)
            try {
                set(device, dark(description))
                base.evaluate()
            } finally {
                Screenshots.step("restore night mode") { device.executeShellCommand("cmd uimode night $before") }
            }
        }
    }

    companion object {
        /** `yes`, `no` or `auto`: what `cmd uimode night` reports ("Night mode: auto"); `auto` when it cannot be read. */
        fun current(device: UiDevice): String {
            val word = Screenshots.step("read night mode") { device.executeShellCommand("cmd uimode night").trim().substringAfterLast(' ') }
            return if (word == "yes" || word == "no" || word == "auto") word else "auto"
        }

        /** Switches the system to dark ([dark]) or light and waits (a few seconds at most) until this process has the new configuration. */
        fun set(device: UiDevice, dark: Boolean) {
            Screenshots.step("set night mode") {
                device.executeShellCommand("cmd uimode night ${if (dark) "yes" else "no"}")
                val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
                val wanted = if (dark) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO
                val deadline = SystemClock.uptimeMillis() + 4_000
                while ((resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) != wanted &&
                    SystemClock.uptimeMillis() < deadline
                ) SystemClock.sleep(50)
            }
            SystemClock.sleep(400)
        }
    }
}
