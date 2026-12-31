package io.github.namanwtf.kaon.e2e

import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry

/**
 * What the robot waited out though the test passed: each time the keyboard moved after the field had settled
 * ([KeyboardRobot.awaitKeyboard]) or drew another layout than the one the test opened, with the test it happened in. Written to [FILE] (the shell's folder: the app cannot write
 * there, the shell can), which the emulator job prints as warnings, so a relayout glitch is seen even when nothing fails.
 */
object RobotReport {
    const val FILE = "/data/local/tmp/kaon-robot-report.txt"
    private const val TAG = "KaonRobot"
    private val lines = ArrayList<String>()

    /** The test running now, set by [DeviceContextOnFailure] (every keyboard test has it). */
    @Volatile
    var currentTest: String = "?"

    @Synchronized
    fun keyboardMoved(moves: List<String>) =
        add("$currentTest: the keyboard moved ${moves.size} time(s) after the field had settled, waited out: " + moves.joinToString("; "))

    /** The keyboard drew [other] for a field opened on [layout], and the test chose [layout] again ([KeyboardTestBase.openEditor]). */
    @Synchronized
    fun layoutChosenAgain(layout: String, other: String) =
        add("$currentTest: the keyboard drew '$other', not '$layout', as the field opened; $layout was chosen in the settings again")

    /** Something a test observed and wants in the job log whether it passes or fails (what the system said, say). */
    @Synchronized
    fun note(what: String) = add("$currentTest: $what")

    private fun add(line: String) {
        Log.w(TAG, line)
        lines += line
        // the whole report each time (dd of= replaces the file): no append without `sh -c`
        runCatching {
            val fds = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommandRw("dd of=$FILE")
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(fds[1]).use { it.write((lines.joinToString("\n") + "\n").toByteArray()) }
                ParcelFileDescriptor.AutoCloseInputStream(fds[0]).use { it.readBytes() }
            } finally {
                runCatching { fds[0].close() }
                runCatching { fds[1].close() }
            }
        }.onFailure { Log.w(TAG, "could not write $FILE: $it") }
    }
}
