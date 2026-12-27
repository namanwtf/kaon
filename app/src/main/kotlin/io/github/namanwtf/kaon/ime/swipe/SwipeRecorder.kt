package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.ClipboardChip
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeRecord

/**
 * What becomes of each swiped word, as [io.github.namanwtf.kaon.ime.InputLogic] sees it. Every call that can lead to a record
 * says whether the field may be recorded at all (`recordable`: never in password, incognito, no-suggestion or no-learning
 * fields, never a field that declares itself as an email, phone, web address, postal address or person-name field) and, where
 * it matters, where in the field the word starts (`at`, -1: not known). Main thread.
 */
interface SwipeOutcomes {
    /** False: nothing is recorded now (the setting is off), so where a word starts need not be asked of the field. */
    val listening: Boolean get() = true

    /** The swipe's word [word] went into the text, starting at [at]. */
    fun swipeCommitted(word: String, recordable: Boolean, at: Int)

    /** A tap on the strip put [word] in place of the swiped word. */
    fun swipeSwapped(word: String)

    /** Backspace right after took the swiped word back; the word meant would start at [at]. */
    fun swipeUndone(at: Int)

    /** The swipe is over and its word stays for now (the next word started, the field was left). */
    fun swipeKept()

    /** The swiped word was changed in another way (deleted by a gesture, edited, the cursor moved): what was meant is not known. */
    fun swipeDropped()

    /** The swiped word [was] was put back as [now] by the word after it (or the contraction restored by backspace). */
    fun swipeRelabeled(was: String, now: String)

    /** A typed word, or one picked on the strip, was finished, starting at [at]. */
    fun wordFinished(word: String, recordable: Boolean, at: Int)

    /**
     * Something other than a word went in (a paste, an emoji, a shortcut, a personal detail, dictation, a new line): a swipe
     * taken back is not followed by the word meant, and is forgotten. Words kept stay as they are.
     */
    fun abandoned()

    /**
     * The text may be edited where nothing is followed: the cursor moved, or text before it was deleted (a word reopened).
     * Every swipe still waiting is forgotten, the words kept too (they may be the words edited).
     */
    fun edited()

    /** The field ended: a word kept is recorded, a swipe taken back and not followed by its word is forgotten. */
    fun fieldEnded()
}

/**
 * "Record my swipes to improve swipe typing" (`KaonPrefs.Keys.SWIPE_RECORD`, off by default): pairs each swipe's stroke with the
 * word the user finally kept and hands the pair to [sink] (the [SwipeRecordStore] in the keyboard).
 *
 * The stroke comes from [SwipeTypingController] ([onStroke]) just before its word reaches the text; the word kept is decided by
 * what follows ([SwipeOutcomes]):
 *  - the swiped word stays (the next word starts, the field is left): recorded with that word, or with the word picked on the
 *    strip in its place, or with the word the next word put back ([SwipeOutcomes.swipeRelabeled]). It is written only when
 *    the next word is finished (or the field ends), so a word put back, or restored by backspace, is recorded as it ends up;
 *  - backspace takes it back and the next word finished (typed, picked or swiped) where the swiped word started, within
 *    [UNDO_WINDOW_MS], is recorded as the word meant, for this stroke and up to [MAX_RETRIES] strokes taken back before it at
 *    the same place (the misses are what is worth recording);
 *  - anything else (the word deleted by a gesture or edited, the cursor moved, text before it deleted, a paste or a shortcut
 *    after a backspace, the field ends after a backspace, too late, a word that is not plain letters): nothing is recorded.
 *
 * Nothing at all happens while [enabled] is false: no stroke is held, nothing is handed on. A stroke is held only if
 * [recordableNow] says so when it comes (not over the lock screen), and written only if it still says so (and the swipes
 * were not deleted since: [generation]). Only what one or two swipes need is held in memory (the stroke is the copy the
 * controller made for its decode), never the text around it. Main thread.
 */
class SwipeRecorder(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val recordableNow: () -> Boolean = { true },
    private val generation: () -> Int = { 0 },
    /**
     * False: the field is never asked where a word starts ([listening] stays false, so the keyboard makes no extra call to the
     * field per word); only words kept are handed on, never a word typed again in the place of one taken back.
     */
    private val needsPlaces: Boolean = true,
    private val sink: (SwipeRecord) -> Unit,
) : SwipeOutcomes {

    /** The setting. Off: whatever is held is dropped and nothing more is held. */
    var enabled = false
        set(value) {
            field = value
            if (!value) forget()
        }

    override val listening: Boolean get() = enabled && needsPlaces

    private class Stroke(
        val xs: FloatArray, val ys: FloatArray, val ts: LongArray, val n: Int, val layout: SwipeLayout,
        val layoutId: String, val language: String, val offered: List<String>, val generation: Int,
    )

    /** The swipe in the text now; once [undone], where the word meant starts ([at]) and when ([since]). */
    private class Pending(val strokes: List<Stroke>, var word: String, var undone: Boolean = false, var at: Int = -1, var since: Long = 0)

    /** A word kept, written at the next word finished unless [hold] (put back by the word after: one more word to wait). */
    private class Kept(val strokes: List<Stroke>, var word: String, var hold: Boolean = false)

    private var incoming: Stroke? = null
    private var pending: Pending? = null
    private val kept = ArrayList<Kept>(2)

    /** Forgets everything held (the setting turned off, or every swipe deleted). */
    fun forget() {
        incoming = null
        pending = null
        kept.clear()
    }

    /** A stroke whose words are about to reach the text ([offered], best first, as the strip gets them). */
    fun onStroke(
        xs: FloatArray, ys: FloatArray, ts: LongArray, n: Int, layout: SwipeLayout, layoutId: String, language: String,
        offered: List<String>,
    ) {
        incoming = if (enabled && n > 0 && recordableNow()) {
            Stroke(xs, ys, ts, n, layout, layoutId, language, offered.take(MAX_OFFERED), generation())
        } else {
            null
        }
    }

    override fun swipeCommitted(word: String, recordable: Boolean, at: Int) {
        val stroke = incoming
        incoming = null
        // strokes taken back right before at this place wait for the word meant: this swipe's word, once it is kept
        val earlier = pending?.takeIf { it.undone && sameSpot(it, at) }?.strokes.orEmpty()
        pending = null
        flushKept()
        if (!enabled || !recordable || stroke == null) return
        pending = Pending(earlier.takeLast(MAX_RETRIES) + stroke, word)
    }

    override fun swipeSwapped(word: String) {
        pending?.takeIf { !it.undone }?.word = word
    }

    override fun swipeUndone(at: Int) {
        val p = pending ?: return
        p.undone = true
        p.at = at
        p.since = clock()
    }

    override fun swipeKept() {
        val p = pending ?: return
        if (p.undone) return
        pending = null
        kept += Kept(p.strokes, p.word)
    }

    override fun swipeDropped() {
        if (pending?.undone == false) pending = null
    }

    override fun swipeRelabeled(was: String, now: String) {
        pending?.takeIf { !it.undone && it.word == was }?.let {
            it.word = now
            return
        }
        kept.lastOrNull { it.word == was }?.let {
            it.word = now
            it.hold = true
        }
    }

    override fun wordFinished(word: String, recordable: Boolean, at: Int) {
        val p = pending
        if (p != null && p.undone) {
            pending = null
            if (enabled && recordable && sameSpot(p, at)) write(p.strokes, word)
        }
        flushKept()
    }

    override fun abandoned() {
        incoming = null
        if (pending?.undone == true) pending = null
    }

    override fun edited() {
        incoming = null
        pending = null
        kept.clear()
    }

    override fun fieldEnded() {
        incoming = null
        if (pending?.undone == true) pending = null
        for (k in kept) write(k.strokes, k.word)
        kept.clear()
    }

    /** The word finished at [at] is in the place of the swipe [p] took back, soon enough after. */
    private fun sameSpot(p: Pending, at: Int): Boolean = p.at >= 0 && at == p.at && clock() - p.since <= UNDO_WINDOW_MS

    /** Writes the words kept that wait for nothing more; one put back waits for one more word. */
    private fun flushKept() {
        if (kept.isEmpty()) return
        val it = kept.iterator()
        while (it.hasNext()) {
            val k = it.next()
            if (k.hold) {
                k.hold = false
            } else {
                it.remove()
                write(k.strokes, k.word)
            }
        }
    }

    private fun write(strokes: List<Stroke>, word: String) {
        if (!enabled || !keepable(word) || !recordableNow()) return
        val gen = generation()
        for (s in strokes) {
            if (s.generation != gen) continue // every swipe was deleted since this stroke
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

        /** How long after a swipe is taken back the word typed in its place still counts as the word meant. */
        const val UNDO_WINDOW_MS = 30_000L

        /** The longest word recorded. */
        const val MAX_WORD = 40

        /**
         * A word worth recording: letters (with their combining marks), apostrophes and hyphens, at most [MAX_WORD] characters, and nothing that
         * looks like a code or a key ([ClipboardChip.looksSecret]).
         */
        fun keepable(word: String): Boolean =
            word.length in 1..MAX_WORD && word.any { it.isLetter() } &&
                word.all { it.isLetter() || it.isMark() || it == '\'' || it == '\u2019' || it == '-' } && !ClipboardChip.looksSecret(word)

        private fun Char.isMark(): Boolean = Character.getType(this).let {
            it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt()
        }
    }
}
