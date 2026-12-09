package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLayout

/** An immutable copy of a finished stroke, safe to hand to another thread. Only the first [size] entries are valid. */
class Stroke(val xs: FloatArray, val ys: FloatArray, val ts: LongArray, val size: Int)

/**
 * Collects the raw points of one swipe without allocating: three fixed arrays, filled on the main thread from the touch
 * handler. When the arrays fill up (a very long or slow stroke) every second point is dropped in place and the sampling
 * step doubles, so the whole stroke is always kept at a coarser resolution instead of its tail being lost.
 *
 * Only [snapshot] allocates, once per finished swipe.
 */
class StrokeBuffer(val capacity: Int = DEFAULT_CAPACITY) {
    init {
        require(capacity >= 4) { "capacity must be at least 4" }
    }

    private val xs = FloatArray(capacity)
    private val ys = FloatArray(capacity)
    private val ts = LongArray(capacity)
    private var step = 1
    private var offered = 0

    var size = 0
        private set

    /** The length of the path the finger drew so far, over every point offered (kept or not), in pixels. */
    var pathLength = 0.0
        private set
    private var lastX = 0f
    private var lastY = 0f

    /** Sampling step: 1 keeps every point, 2 every second one and so on. */
    val sampleStep: Int get() = step

    fun clear() {
        size = 0
        pathLength = 0.0
        step = 1
        offered = 0
    }

    /** Offers a point. Non-finite coordinates are ignored. */
    fun add(x: Float, y: Float, timeMs: Long) {
        if (!x.isFinite() || !y.isFinite()) return
        travel(x, y)
        val take = offered % step == 0
        offered++
        if (!take) return
        store(x, y, timeMs)
    }

    /** Adds the last point of the stroke; it is always kept, and skipped only if it repeats the previous point exactly. */
    fun addFinal(x: Float, y: Float, timeMs: Long) {
        if (!x.isFinite() || !y.isFinite()) return
        if (size > 0 && xs[size - 1] == x && ys[size - 1] == y && ts[size - 1] == timeMs) return
        travel(x, y)
        store(x, y, timeMs)
    }

    private fun travel(x: Float, y: Float) {
        if (size > 0 || offered > 0) {
            val dx = (x - lastX).toDouble()
            val dy = (y - lastY).toDouble()
            pathLength += Math.sqrt(dx * dx + dy * dy)
        }
        lastX = x
        lastY = y
    }

    private fun store(x: Float, y: Float, timeMs: Long) {
        if (size == capacity) compact()
        xs[size] = x
        ys[size] = y
        ts[size] = timeMs
        size++
    }

    /** Keeps every second point (the first stays) and doubles the step. */
    private fun compact() {
        var j = 0
        var i = 0
        while (i < size) {
            xs[j] = xs[i]
            ys[j] = ys[i]
            ts[j] = ts[i]
            j++
            i += 2
        }
        size = j
        step *= 2
        offered = 0
    }

    /**
     * Whether the stroke so far may be long enough for the decoder: [SwipeEngine.MIN_POINTS] points and a path of
     * [SwipeEngine.MIN_LENGTH_KEY_WIDTHS] key widths ([pathLength], kept as the points come: O(1), no allocation). The decoder's
     * own check ([SwipeEngine.isTap]) on the kept points decides at the lift.
     */
    fun mayBeSwipe(layout: SwipeLayout): Boolean =
        size >= SwipeEngine.MIN_POINTS && pathLength >= SwipeEngine.MIN_LENGTH_KEY_WIDTHS * layout.keyWidth

    /** Copies the stroke so far. */
    fun snapshot(): Stroke = Stroke(xs.copyOf(size), ys.copyOf(size), ts.copyOf(size), size)

    companion object {
        const val DEFAULT_CAPACITY = 1024
    }
}
