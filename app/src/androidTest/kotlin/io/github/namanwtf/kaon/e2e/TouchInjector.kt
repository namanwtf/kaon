package io.github.namanwtf.kaon.e2e

import android.app.UiAutomation
import android.graphics.PointF
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/**
 * Injects single-finger touches through [UiAutomation], in screen coordinates. The pauses between events are the gesture's
 * own pacing (a tap lasts [TAP_MS], a stroke moves at a fixed speed); they are part of what is being simulated, not a wait
 * for the app, so they are the one place where the tests pace themselves. The timestamps on the events are the intended
 * ones (down time plus the planned offset), not the moment each was sent: a slow or busy emulator can make a sleep
 * overrun, and a gesture meant to last 120 ms must not turn into a 300 ms drag that the keyboard rightly reads as slow.
 * Events are never stamped in the future, because a sleep never ends early.
 */
class TouchInjector(private val automation: UiAutomation) {

    fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        inject(down, down, MotionEvent.ACTION_DOWN, x, y)
        SystemClock.sleep(TAP_MS)
        inject(down, down + TAP_MS, MotionEvent.ACTION_UP, x, y)
    }

    /** Presses at ([x], [y]), keeps the finger still for [durationMs] and lifts it there: a long press. */
    fun hold(x: Float, y: Float, durationMs: Long) {
        val down = SystemClock.uptimeMillis()
        inject(down, down, MotionEvent.ACTION_DOWN, x, y)
        var lifted = false
        try {
            SystemClock.sleep(durationMs)
            lifted = true
            inject(down, down + durationMs, MotionEvent.ACTION_UP, x, y)
        } finally {
            if (!lifted) runCatching { inject(down, down + durationMs, MotionEvent.ACTION_CANCEL, x, y) }
        }
    }

    /**
     * Presses at the first point, moves along the polyline in steps of at most [stepPx] pixels, [stepMs] apart, and lifts at
     * the last point.
     */
    fun stroke(points: List<PointF>, stepPx: Float, stepMs: Long = STEP_MS) {
        require(points.isNotEmpty())
        val first = points.first()
        val down = SystemClock.uptimeMillis()
        inject(down, down, MotionEvent.ACTION_DOWN, first.x, first.y)
        var last = first
        var planned = down
        var lifted = false
        try {
            for (i in 1 until points.size) {
                val from = points[i - 1]
                val to = points[i]
                val steps = max(1, ceil(hypot(to.x - from.x, to.y - from.y) / stepPx).toInt())
                for (s in 1..steps) {
                    val f = s.toFloat() / steps
                    SystemClock.sleep(stepMs)
                    planned += stepMs
                    inject(down, planned, MotionEvent.ACTION_MOVE, from.x + (to.x - from.x) * f, from.y + (to.y - from.y) * f)
                }
                last = to
            }
            SystemClock.sleep(stepMs)
            planned += stepMs
            lifted = true
            inject(down, planned, MotionEvent.ACTION_UP, last.x, last.y)
        } finally {
            // never leave a finger down on the device if an injection failed half way
            if (!lifted) runCatching { inject(down, maxOf(planned, down), MotionEvent.ACTION_CANCEL, last.x, last.y) }
        }
    }

    /** A straight drag from [from] to [to] lasting about [durationMs]. */
    fun drag(from: PointF, to: PointF, durationMs: Long) {
        val steps = max(1L, durationMs / STEP_MS).toFloat()
        val length = hypot(to.x - from.x, to.y - from.y)
        stroke(listOf(from, to), stepPx = max(1f, length / steps))
    }

    private fun inject(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        val start = SystemClock.uptimeMillis()
        var ok = false
        try {
            ok = automation.injectInputEvent(event, true)
            check(ok) { "the system refused the injected touch event (action $action at $x,$y)" }
        } finally {
            note("${MotionEvent.actionToString(action)} at $eventTime (${x.toInt()},${y.toInt()}): ${if (ok) "taken" else "refused"} after ${SystemClock.uptimeMillis() - start} ms")
            event.recycle()
        }
    }

    companion object {
        const val TAP_MS = 30L
        const val STEP_MS = 8L

        private const val KEPT = 48
        private val injected = ArrayDeque<String>()

        /** Adds [line] to [recent] (the robot notes where it measured the keyboard). */
        @Synchronized
        fun note(line: String) {
            injected.addLast("${SystemClock.uptimeMillis()} $line")
            while (injected.size > KEPT) injected.removeFirst()
        }

        /** The last touch events injected, newest last, with how long the system took to take each: for failure messages. */
        @Synchronized
        fun recent(): String = injected.joinToString("\n")
    }
}
