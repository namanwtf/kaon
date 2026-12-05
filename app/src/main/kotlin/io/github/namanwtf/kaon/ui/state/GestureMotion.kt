package io.github.namanwtf.kaon.ui.state

/** The gestures that get a looping illustration. */
enum class GestureKind { FLICK_UP, SWIPE_LEFT_DELETE, SWIPE_DOWN_SYMBOLS, TRACKPAD, SWIPE_TYPING }

/**
 * One frame of an illustration, all in a unit square that the drawing code maps onto its canvas.
 *
 * @property fingerX x of the fingertip, 0 (left) .. 1 (right)
 * @property fingerY y of the fingertip, 0 (top) .. 1 (bottom)
 * @property touch 0 when the finger hovers or is gone, 1 when it presses the glass (drives its size and opacity)
 * @property effect 0..1 progress of what the gesture does (chip shown, share of the word deleted, page switched,
 *   cursor position, trail length); its meaning depends on the [GestureKind]
 */
data class GestureFrame(val fingerX: Float, val fingerY: Float, val touch: Float, val effect: Float)

/** Pure keyframe maths for the illustrations, so the timing can be unit tested. [t] runs 0..1 over one loop. */
object GestureMotion {
    /** Milliseconds one loop takes. */
    const val LOOP_MS = 3400

    /** The frame shown when system animations are off: the finger is down and the effect is under way. */
    const val STILL_T = 0.5f

    /**
     * Key rows of the drawn mini keyboard (centre of each row in the unit square): the illustrations and the finger
     * paths share them, so the finger always lands on a key.
     */
    const val ROW1_Y = 0.40f
    const val ROW2_Y = 0.56f
    const val ROW3_Y = 0.72f
    const val SPACE_Y = 0.88f

    /** Letter positions the swipe-typing trail passes through (unit square): h, e, l, o on a QWERTY keyboard. */
    val SWIPE_PATH: List<Pair<Float, Float>> = listOf(
        0.60f to ROW2_Y, 0.25f to ROW1_Y, 0.90f to ROW2_Y, 0.85f to ROW1_Y,
    )

    fun frame(kind: GestureKind, t: Float): GestureFrame {
        val u = (t - Math.floor(t.toDouble()).toFloat()).coerceIn(0f, 1f)
        return when (kind) {
            GestureKind.FLICK_UP -> flickUp(u)
            GestureKind.SWIPE_LEFT_DELETE -> swipeLeft(u)
            GestureKind.SWIPE_DOWN_SYMBOLS -> swipeDown(u)
            GestureKind.TRACKPAD -> trackpad(u)
            GestureKind.SWIPE_TYPING -> swipeTyping(u)
        }
    }

    // Each gesture: rest (finger off) -> touch down -> move -> effect -> hold -> release/fade.

    private fun flickUp(u: Float): GestureFrame {
        val down = ramp(u, 0.08f, 0.18f)
        val move = ease(ramp(u, 0.20f, 0.42f))
        val up = ramp(u, 0.88f, 0.98f)
        val effect = ramp(u, 0.40f, 0.52f) * (1f - up)
        return GestureFrame(0.30f, lerp(ROW2_Y, 0.20f, move), down * (1f - ramp(u, 0.45f, 0.55f) * 0.4f) * (1f - up), effect)
    }

    private fun swipeLeft(u: Float): GestureFrame {
        val down = ramp(u, 0.08f, 0.18f)
        val move = ease(ramp(u, 0.22f, 0.62f))
        val up = ramp(u, 0.80f, 0.92f)
        val reset = ramp(u, 0.92f, 1.0f)
        // the share of the last word that has been deleted follows the finger, then the text comes back
        val effect = move * (1f - reset)
        return GestureFrame(lerp(0.92f, 0.55f, move), ROW3_Y, down * (1f - up), effect)
    }

    private fun swipeDown(u: Float): GestureFrame {
        val down = ramp(u, 0.08f, 0.18f)
        val move = ease(ramp(u, 0.22f, 0.50f))
        val up = ramp(u, 0.78f, 0.88f)
        val back = ramp(u, 0.90f, 1.0f)
        return GestureFrame(0.48f, lerp(ROW1_Y, ROW3_Y, move), down * (1f - up), move * (1f - back))
    }

    private fun trackpad(u: Float): GestureFrame {
        val down = ramp(u, 0.06f, 0.16f)
        val right = ease(ramp(u, 0.20f, 0.52f))
        val left = ease(ramp(u, 0.58f, 0.80f))
        val up = ramp(u, 0.86f, 0.96f)
        val x = lerp(lerp(0.30f, 0.74f, right), 0.46f, left)
        // the cursor in the text follows the finger along the space bar
        val effect = (x - 0.30f) / (0.74f - 0.30f)
        return GestureFrame(x, SPACE_Y, down * (1f - up), effect.coerceIn(0f, 1f))
    }

    private fun swipeTyping(u: Float): GestureFrame {
        val down = ramp(u, 0.05f, 0.14f)
        val travel = ramp(u, 0.16f, 0.66f)
        val up = ramp(u, 0.70f, 0.80f)
        val (x, y) = along(SWIPE_PATH, ease(travel))
        return GestureFrame(x, y, down * (1f - up), travel)
    }

    /** Position at fraction [p] of the total length of the polyline [pts]. */
    fun along(pts: List<Pair<Float, Float>>, p: Float): Pair<Float, Float> {
        if (pts.size < 2) return pts.firstOrNull() ?: (0f to 0f)
        val lens = FloatArray(pts.size - 1) { i -> dist(pts[i], pts[i + 1]) }
        val total = lens.sum()
        var d = p.coerceIn(0f, 1f) * total
        for (i in lens.indices) {
            if (d <= lens[i] || i == lens.lastIndex) {
                val f = if (lens[i] == 0f) 0f else (d / lens[i]).coerceIn(0f, 1f)
                return lerp(pts[i].first, pts[i + 1].first, f) to lerp(pts[i].second, pts[i + 1].second, f)
            }
            d -= lens[i]
        }
        return pts.last()
    }

    private fun dist(a: Pair<Float, Float>, b: Pair<Float, Float>): Float {
        val dx = a.first - b.first
        val dy = a.second - b.second
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /** 0 before [from], 1 after [to], linear in between. */
    fun ramp(x: Float, from: Float, to: Float): Float = ((x - from) / (to - from)).coerceIn(0f, 1f)

    /** Smoothstep. */
    fun ease(x: Float): Float = x * x * (3f - 2f * x)

    fun lerp(a: Float, b: Float, f: Float): Float = a + (b - a) * f
}
