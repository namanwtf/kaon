package io.github.namanwtf.kaon.gestures

/**
 * How many words a swipe-left deletes when the user swipes several times in a row.
 *
 * A swipe that follows the previous one within [windowMillis] belongs to the same run. The first [firstStep] - 1 swipes of a
 * run remove one word each, from swipe [firstStep] on two words, from swipe [secondStep] on [MAX_WORDS] (three). The
 * run ends when the user pauses for longer than the window (700 ms), and a swipe that deleted nothing ends it too ([reset]).
 * Nothing else ends it: a key typed between two swipes within the window does not.
 *
 * Gentle on purpose: three words at the very most, and only after several quick swipes that each did something (a person
 * clearing a sentence). One careful swipe, or swipes with a pause between them, always remove exactly one word.
 *
 * Pure: the caller passes the time, so the rule is tested without a clock.
 */
class DeleteRun(
    private val windowMillis: Long = DEFAULT_WINDOW_MS,
    private val firstStep: Int = DEFAULT_TWO_WORDS_FROM,
    private val secondStep: Int = DEFAULT_THREE_WORDS_FROM,
) {
    private var count = 0
    private var lastMillis = NEVER

    /** A swipe happened at [nowMillis]: the number of words it removes (1..[MAX_WORDS]). */
    fun next(nowMillis: Long): Int {
        if (nowMillis - lastMillis > windowMillis || nowMillis < lastMillis) count = 0
        count++
        lastMillis = nowMillis
        return when {
            count >= secondStep -> MAX_WORDS
            count >= firstStep -> 2
            else -> 1
        }
    }

    /** The run is over because a swipe found nothing to delete. Typing between swipes does not end it: only the pause does. */
    fun reset() {
        count = 0
        lastMillis = NEVER
    }

    /** Swipes counted in the current run (for tests). */
    val swipes: Int get() = count

    companion object {
        const val DEFAULT_WINDOW_MS = 700L
        const val DEFAULT_TWO_WORDS_FROM = 4
        const val DEFAULT_THREE_WORDS_FROM = 8
        const val MAX_WORDS = 3
        private const val NEVER = Long.MIN_VALUE / 2
    }
}
