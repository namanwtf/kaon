package io.github.namanwtf.kaon.keyboard

/**
 * How a held delete key repeats. A short wait first (so a long tap never deletes twice), then steady deleting that speeds up
 * gently: [SLOW_MS] between deletes at first, easing to [FAST_MS] over the next [EASE_STEPS] deletes, and never faster than
 * that. Pure, so the timing is tested without a clock.
 */
object BackspaceRepeat {
    /** Wait before the first repeat. */
    const val START_MS = 350L
    const val SLOW_MS = 85L
    const val FAST_MS = 35L

    /** Deletes at the slow pace before the easing starts, and how many deletes the easing takes. */
    const val HOLD_STEPS = 6
    const val EASE_STEPS = 20

    /** Milliseconds to wait after repeat number [repeatCount] (1 is the first repeat) before the next one. */
    fun delayAfter(repeatCount: Int): Long {
        if (repeatCount <= HOLD_STEPS) return SLOW_MS
        val u = ((repeatCount - HOLD_STEPS).toFloat() / EASE_STEPS).coerceIn(0f, 1f)
        return (SLOW_MS + (FAST_MS - SLOW_MS) * u).toLong().coerceAtLeast(FAST_MS)
    }
}
