package io.github.namanwtf.kaon.ime.swipe

/**
 * Two listeners told the same outcomes: "Record my swipes" ([SwipeRecorder] writing to the store) and "Learn where you swipe"
 * (a [SwipeRecorder] whose sink learns the stroke's offset). [listening] while either is. Main thread.
 */
class SwipeOutcomesPair private constructor(private val a: SwipeOutcomes, private val b: SwipeOutcomes) : SwipeOutcomes {
    override val listening: Boolean get() = a.listening || b.listening
    override fun swipeCommitted(word: String, recordable: Boolean, at: Int) { a.swipeCommitted(word, recordable, at); b.swipeCommitted(word, recordable, at) }
    override fun swipeSwapped(word: String) { a.swipeSwapped(word); b.swipeSwapped(word) }
    override fun swipeUndone(at: Int) { a.swipeUndone(at); b.swipeUndone(at) }
    override fun swipeKept() { a.swipeKept(); b.swipeKept() }
    override fun swipeDropped() { a.swipeDropped(); b.swipeDropped() }
    override fun swipeRelabeled(was: String, now: String) { a.swipeRelabeled(was, now); b.swipeRelabeled(was, now) }
    override fun wordFinished(word: String, recordable: Boolean, at: Int) { a.wordFinished(word, recordable, at); b.wordFinished(word, recordable, at) }
    override fun abandoned() { a.abandoned(); b.abandoned() }
    override fun edited() { a.edited(); b.edited() }
    override fun fieldEnded() { a.fieldEnded(); b.fieldEnded() }

    companion object {
        /** Both, either one alone, or null. */
        fun of(a: SwipeOutcomes?, b: SwipeOutcomes?): SwipeOutcomes? = when {
            a == null -> b
            b == null -> a
            else -> SwipeOutcomesPair(a, b)
        }
    }
}
