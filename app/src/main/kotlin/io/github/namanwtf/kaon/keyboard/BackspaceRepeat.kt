package io.github.namanwtf.kaon.keyboard

/**
 * How a held delete key repeats. Pure, so the timing is tested without a clock.
 *
 * Standard (always the case unless "Faster held backspace" is switched on): the first repeat after [START_MS], then one every
 * [STEP_MS] for [STEP_REPEATS] deletes, then one every [FAST_MS].
 *
 * Faster (opt-in): a shorter wait first, a slower start, then a gentle easing to the same top pace over about two seconds.
 */
object BackspaceRepeat {
    const val START_MS = 400L
    const val STEP_MS = 70L
    const val STEP_REPEATS = 12
    const val FAST_MS = 35L

    const val EASED_START_MS = 350L
    const val EASED_SLOW_MS = 85L
    const val EASED_HOLD_STEPS = 6
    const val EASED_STEPS = 20

    /** Wait before the first repeat. */
    fun startMs(faster: Boolean): Long = if (faster) EASED_START_MS else START_MS

    /** Milliseconds to wait after repeat number [repeatCount] (1 is the first repeat) before the next one. */
    fun delayAfter(repeatCount: Int, faster: Boolean = false): Long {
        if (!faster) return if (repeatCount < STEP_REPEATS) STEP_MS else FAST_MS
        if (repeatCount <= EASED_HOLD_STEPS) return EASED_SLOW_MS
        val u = ((repeatCount - EASED_HOLD_STEPS).toFloat() / EASED_STEPS).coerceIn(0f, 1f)
        return (EASED_SLOW_MS + (FAST_MS - EASED_SLOW_MS) * u).toLong().coerceAtLeast(FAST_MS)
    }
}
