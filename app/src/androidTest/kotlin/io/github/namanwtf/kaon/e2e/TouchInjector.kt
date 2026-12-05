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
 * Injects single-finger touches through [UiAutomation], in screen coordinates. Events carry real timestamps and the pauses
 * between them are the gesture's own timing (a tap lasts [TAP_MS], a stroke moves at a fixed speed); they are part of
 * what is being simulated, not a wait for the app, so they are the one place where the tests pace themselves.
 */
class TouchInjector(private val automation: UiAutomation) {

    fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        inject(down, down, MotionEvent.ACTION_DOWN, x, y)
        SystemClock.sleep(TAP_MS)
        inject(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y)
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
        var lifted = false
        try {
            for (i in 1 until points.size) {
                val from = points[i - 1]
                val to = points[i]
                val steps = max(1, ceil(hypot(to.x - from.x, to.y - from.y) / stepPx).toInt())
                for (s in 1..steps) {
                    val f = s.toFloat() / steps
                    SystemClock.sleep(stepMs)
                    inject(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, from.x + (to.x - from.x) * f, from.y + (to.y - from.y) * f)
                }
                last = to
            }
            SystemClock.sleep(stepMs)
            lifted = true
            inject(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, last.x, last.y)
        } finally {
            // never leave a finger down on the device if an injection failed half way
            if (!lifted) runCatching { inject(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, last.x, last.y) }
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
        try {
            check(automation.injectInputEvent(event, true)) { "the system refused the injected touch event (action $action at $x,$y)" }
        } finally {
            event.recycle()
        }
    }

    companion object {
        const val TAP_MS = 30L
        const val STEP_MS = 8L
    }
}
