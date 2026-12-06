package io.github.namanwtf.kaon.keyboard.emoji

/**
 * When the Undo chip is shown. A new thing to undo makes the chip appear after [delayMs] (so fast typing, which keeps replacing
 * what could be undone, never flashes it) and stay for [ttlMs]; it goes when there is nothing to undo any more, and a chip that
 * timed out stays away until something new can be undone. Pure: the caller passes the time and sets a timer for [nextChangeAt].
 */
class UndoChipState(private val delayMs: Long = DEFAULT_DELAY_MS, private val ttlMs: Long = DEFAULT_TTL_MS) {
    private var token: Any? = null
    private var offeredAt = 0L
    private var expiredToken: Any? = null

    /** Tells the state what can be undone now (null: nothing). */
    fun update(offer: Any?, now: Long) {
        if (offer == null) {
            token = null
            expiredToken = null
            return
        }
        if (offer === expiredToken) return
        if (offer !== token) {
            token = offer
            offeredAt = now
        }
    }

    fun visible(now: Long): Boolean {
        val t = token ?: return false
        if (now >= offeredAt + delayMs + ttlMs) {
            expiredToken = t
            token = null
            return false
        }
        return now >= offeredAt + delayMs
    }

    /** The time of the next change of [visible] (appear or disappear), or -1 when nothing will change by itself. */
    fun nextChangeAt(now: Long): Long {
        if (token == null) return -1L
        return if (now < offeredAt + delayMs) offeredAt + delayMs else offeredAt + delayMs + ttlMs
    }

    companion object {
        const val DEFAULT_DELAY_MS = 300L
        const val DEFAULT_TTL_MS = 3000L
    }
}
