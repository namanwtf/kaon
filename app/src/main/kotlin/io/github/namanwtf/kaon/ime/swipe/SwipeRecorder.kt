package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeRecord

/**
 * What becomes of each swiped word, as [io.github.namanwtf.kaon.ime.InputLogic] sees it. Every call that can lead to a record
 * says whether the field may be recorded at all (`recordable`: never in password, incognito, no-suggestion or no-learning
 * fields, never an email, phone, web address, postal address or person-name field). Main thread.
 */
interface SwipeOutcomes {
    /** The swipe's word [word] went into the text. */
    fun swipeCommitted(word: String, recordable: Boolean)

    /** A tap on the strip put [word] in place of the swiped word. */
    fun swipeSwapped(word: String)

    /** Backspace right after took the swiped word back: the word typed or swiped next is the word meant. */
    fun swipeUndone()

    /** The swipe is over and its word stays (the next word started, the field was left). */
    fun swipeKept()

    /** The swiped word was changed in another way (deleted by a gesture, edited): what was meant is not known. */
    fun swipeDropped()

    /** A typed word, or one picked on the strip, was finished. */
    fun wordFinished(word: String, recordable: Boolean)

    /** The field ended: a swipe taken back and not followed by its word is forgotten. */
    fun fieldEnded()
}

/**
 * "Record my swipes to improve swipe typing" (`KaonPrefs.Keys.SWIPE_RECORD`, off by default): pairs each swipe's stroke with the
 * word the user finally kept and hands the pair to [sink] (the [SwipeRecordStore] in the keyboard).
 *
 * The stroke comes from [SwipeTypingController] ([onStroke]) just before its word reaches the text; the word kept is decided by
 * what follows ([SwipeOutcomes]):
 *  - the swiped word stays (the next word starts, the field is left): recorded with that word, or with the word picked on the
 *    strip in its place;
 *  - backspace takes it back and the next word finished (typed, picked or swiped) is recorded as the word meant, for this
 *    stroke and up to [MAX_RETRIES] strokes taken back before it at the same place (the misses are what is worth recording);
 *  - anything else (the word deleted by a gesture or edited, the field ends after a backspace): nothing is recorded.
 *
 * Nothing at all happens while [enabled] is false: no stroke is held, nothing is handed on. Only what one swipe needs is held in
 * memory (the stroke is the copy the controller made for its decode), never the text around it. Main thread.
 */
class SwipeRecorder(private val sink: (SwipeRecord) -> Unit) : SwipeOutcomes {

    /** The setting. Off: whatever is held is dropped and nothing more is held. */
    var enabled = false
        set(value) {
            field = value
            if (!value) {
                incoming = null
                pending = null
            }
        }

    private class Stroke(
        val xs: FloatArray, val ys: FloatArray, val ts: LongArray, val n: Int, val layout: SwipeLayout,
        val layoutId: String, val language: String, val offered: List<String>,
    )

    private class Pending(val strokes: List<Stroke>, var word: String, var undone: Boolean = false)

    private var incoming: Stroke? = null
    private var pending: Pending? = null

    /** A stroke whose words are about to reach the text ([offered], best first, as the strip gets them). */
    fun onStroke(
        xs: FloatArray, ys: FloatArray, ts: LongArray, n: Int, layout: SwipeLayout, layoutId: String, language: String,
        offered: List<String>,
    ) {
        incoming = if (enabled && n > 0) Stroke(xs, ys, ts, n, layout, layoutId, language, offered.take(MAX_OFFERED)) else null
    }

    override fun swipeCommitted(word: String, recordable: Boolean) {
        val stroke = incoming
        incoming = null
        // strokes taken back right before at this place wait for the word meant: this swipe's word, once it is kept
        val earlier = pending?.takeIf { it.undone }?.strokes.orEmpty()
        pending = null
        if (!enabled || !recordable || stroke == null) return
        pending = Pending(earlier.takeLast(MAX_RETRIES) + stroke, word)
    }

    override fun swipeSwapped(word: String) {
        pending?.takeIf { !it.undone }?.word = word
    }

    override fun swipeUndone() {
        pending?.undone = true
    }

    override fun swipeKept() {
        val p = pending ?: return
        if (p.undone) return
        pending = null
        write(p, p.word)
    }

    override fun swipeDropped() {
        if (pending?.undone == false) pending = null
    }

    override fun wordFinished(word: String, recordable: Boolean) {
        val p = pending ?: return
        if (!p.undone) return
        pending = null
        if (enabled && recordable && word.any { it.isLetter() }) write(p, word)
    }

    override fun fieldEnded() {
        incoming = null
        if (pending?.undone == true) pending = null
    }

    private fun write(p: Pending, word: String) {
        if (!enabled) return
        for (s in p.strokes) {
            val r = SwipeRecord.of(s.layoutId, s.language, word, s.offered, s.layout, s.xs, s.ys, s.ts, s.n) ?: continue
            try {
                sink(r)
            } catch (_: RuntimeException) {
                // recording is a help for later, never a reason to lose typing
            }
        }
    }

    companion object {
        /** Strokes taken back at one place that the word finally typed there is recorded for, besides the last. */
        const val MAX_RETRIES = 3

        /** Words of the strip kept with a stroke. */
        const val MAX_OFFERED = 3
    }
}
