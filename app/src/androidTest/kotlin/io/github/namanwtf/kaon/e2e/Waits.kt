package io.github.namanwtf.kaon.e2e

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import io.github.namanwtf.kaon.ime.InputViewEvents
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Every wait in the emulator tests goes through here: a condition is polled until it holds or a timeout expires, and the
 * failure message says what was being waited for. There are no fixed sleeps to "give the keyboard time".
 */
object Waits {
    const val DEFAULT_TIMEOUT_MS = 10_000L
    const val SLOW_TIMEOUT_MS = 30_000L
    private const val POLL_MS = 25L

    /** Polls [probe] until it returns something other than null; throws with [what] on timeout. */
    fun <T : Any> poll(what: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS, probe: () -> T?): T {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            val value = probe()
            if (value != null) return value
            if (SystemClock.uptimeMillis() >= deadline) throw AssertionError("Timed out after $timeoutMs ms waiting for $what")
            SystemClock.sleep(POLL_MS)
        }
    }

    fun until(what: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS, condition: () -> Boolean) {
        poll(what, timeoutMs) { if (condition()) true else null }
    }

    /**
     * Polls [read] until it equals [expected]; the failure message shows the last value seen, which is what makes a
     * failing typing test readable ("expected 'hello' but the field says 'hell'").
     */
    fun <T> untilEquals(what: String, expected: T, timeoutMs: Long = DEFAULT_TIMEOUT_MS, read: () -> T) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            val last = read()
            if (last == expected) return
            if (SystemClock.uptimeMillis() >= deadline) {
                throw AssertionError("$what: expected <$expected> but was <$last> after $timeoutMs ms\n${inputViewHistory()}")
            }
            SystemClock.sleep(POLL_MS)
        }
    }

    /** What the keyboard's input view did lately (its starts and ends, with their times), for a failure message. */
    fun inputViewHistory(): String =
        "--- the keyboard's input view, newest last (uptime now ${SystemClock.uptimeMillis()}) ---\n" + InputViewEvents.recent()

    /**
     * Returns after the app's main thread has drawn [count] more frames. The keyboard re-lays itself out in the frame
     * after a layout change (a page switch, the number row), so a tap that follows must wait for that, and a frame is
     * the exact event to wait for.
     */
    fun frames(count: Int = 2) {
        val done = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            var left = count
            val callback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (--left <= 0) done.countDown() else Choreographer.getInstance().postFrameCallback(this)
                }
            }
            Choreographer.getInstance().postFrameCallback(callback)
        }
        check(done.await(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) { "the main thread drew no frame in $DEFAULT_TIMEOUT_MS ms" }
    }
}
