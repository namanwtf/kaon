package io.github.namanwtf.kaon.stats

import android.content.Context

/**
 * The typing stats: a few whole-number totals about how you type, kept on this phone. This class is the only thing that
 * counts, and it is built so that counting cannot cost battery or reveal anything:
 *
 *  - **Only totals.** One number per [Counter]. The words themselves, the app, the kind of field and the time of any key press
 *    are never seen here: the recorders below take a word only to measure its length and to check that it has a letter, and
 *    do not keep it.
 *  - **O(1), no allocation.** A recorder adds to an in-memory `LongArray` slot and sets a flag; the longest work is looking at
 *    the letters of one word. No timer, no job, no thread.
 *  - **Disk: rarely, in one write.** The totals are written with a single `apply()` when the keyboard hides or a field is left
 *    ([flush]), and otherwise at most once every [flushIntervalMs] (five minutes) of use, checked only when something was
 *    counted. Nothing is written when nothing changed.
 *  - **Private fields are not counted.** [InputLogic][io.github.namanwtf.kaon.ime.InputLogic] only calls the recorders where it
 *    also lets the keyboard learn (never in password, incognito or no-suggestion fields).
 *  - **A master switch.** [enabled] (on by default). While off, every recorder returns at its first line; the totals so far are
 *    kept until [reset].
 *
 * All methods are called on the main thread (the keyboard's input path and the settings screen); they are synchronized
 * anyway so a stray caller cannot corrupt a total.
 *
 * ## What each total means
 *  - Words typed = tapped + swiped + picked + flicked (a derived number, [StatsSnapshot.wordsTyped]). A word counts when it is
 *    finished: space, punctuation or Enter after letters (tapped), a swipe committed, a suggestion tapped, a flick inserted. It
 *    needs at least one letter. A word you reopen and finish again counts again. Dictated words are not counted.
 *  - Taps saved (an estimate, see [tapsSaved]): the key taps you would have needed for the word minus the touches you used.
 *  - Auto-corrections: words Kaon changed when you ended them. Undone: you pressed backspace right after, which brings the word
 *    you typed back; the word is then counted again when you finish it, so it is not counted twice.
 */
class TypingStats(
    private val store: StatsStore,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val flushIntervalMs: Long = FLUSH_INTERVAL_MS,
) {
    private val counts: LongArray = try { store.read().copyOf(Counter.entries.size) } catch (_: RuntimeException) { LongArray(Counter.entries.size) }
    private var dirty = false
    private var lastFlush = clock()

    /** Counting is on. Off: nothing is counted at all; the totals so far stay until [reset]. */
    @get:Synchronized
    var enabled: Boolean = try { store.readEnabled() } catch (_: RuntimeException) { PrefsStatsStore.DEFAULT_ENABLED }
        @Synchronized set(value) {
            if (field == value) return
            if (!value) flush() // what was counted before the switch is kept
            field = value
            try { store.writeEnabled(value) } catch (_: RuntimeException) { /* the switch still holds for this run */ }
        }

    // ---- recorders: the input path ----

    /** The hook for any other feature: one line, `stats.record(Counter.EMOJI_PICKED)`. */
    @Synchronized
    fun record(counter: Counter, n: Int = 1) {
        try {
            if (!enabled || n <= 0) return
            counts[counter.ordinal] += n.toLong()
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /**
     * A word was finished by typing its letters. [corrected]: the keyboard changed it when it ended (the word in [word] is
     * the final one). Nothing is counted for text without a letter ("123", symbols).
     */
    @Synchronized
    fun wordTapped(word: CharSequence, corrected: Boolean) {
        try {
            if (!enabled || !hasLetter(word)) return
            counts[Counter.WORDS_TAPPED.ordinal]++
            if (corrected) counts[Counter.AUTOCORRECTED.ordinal]++
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /** A swipe committed [word]: one word, and [swipeSaved] taps saved. */
    @Synchronized
    fun wordSwiped(word: CharSequence) {
        try {
            if (!enabled || !hasLetter(word)) return
            counts[Counter.WORDS_SWIPED.ordinal]++
            counts[Counter.TAPS_SAVED.ordinal] += swipeSaved(word).toLong()
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /** The user took back the swipe that committed [word] (backspace right after): it is as if it never happened. */
    @Synchronized
    fun swipeUndone(word: CharSequence) {
        try {
            if (!enabled || !hasLetter(word)) return
            take(Counter.WORDS_SWIPED, 1)
            take(Counter.TAPS_SAVED, swipeSaved(word).toLong())
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /** [swipeUndone] was taken back (a slide from the delete key put the swiped word back, 0.1.7): the word counts again. */
    @Synchronized
    fun swipeRestored(word: CharSequence) {
        try {
            if (!enabled || !hasLetter(word)) return
            counts[Counter.WORDS_SWIPED.ordinal]++
            counts[Counter.TAPS_SAVED.ordinal] += swipeSaved(word).toLong()
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /** A tap on the strip swapped the swiped word [old] for [new]: still one swiped word, the saving follows the new length. */
    @Synchronized
    fun swipeSwapped(old: CharSequence, new: CharSequence) {
        try {
            if (!enabled || !hasLetter(new)) return
            val delta = swipeSaved(new) - swipeSaved(old)
            if (delta > 0) counts[Counter.TAPS_SAVED.ordinal] += delta.toLong() else take(Counter.TAPS_SAVED, -delta.toLong())
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /**
     * [word] was inserted from the strip (a tap on a suggestion) or, with [byFlick], by flicking up on a key. [typed] is how
     * many characters of it had been typed before ([tapsSaved]).
     */
    @Synchronized
    fun wordChosen(word: CharSequence, typed: Int, byFlick: Boolean) {
        try {
            if (!enabled || !hasLetter(word)) return
            counts[(if (byFlick) Counter.WORDS_FLICKED else Counter.WORDS_PICKED).ordinal]++
            counts[Counter.TAPS_SAVED.ordinal] += tapsSaved(word, typed).toLong()
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /**
     * Backspace right after an auto-correction put the typed word back. The correction stays counted as applied, one more is
     * undone, and the word's tapped count is given back: it comes round again when the word is finished.
     */
    @Synchronized
    fun autocorrectUndone() {
        try {
            if (!enabled) return
            counts[Counter.AUTOCORRECT_UNDONE.ordinal]++
            take(Counter.WORDS_TAPPED, 1)
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /**
     * Backspace right after a space wrote a Latin word in Devanagari ("Hindi (Latin to Devanagari)"): that is the layout at work,
     * not a correction, so no correction is counted as undone; only the word's tapped count is given back, as for
     * [autocorrectUndone] (it comes round again when the word is finished).
     */
    @Synchronized
    fun conversionUndone() {
        try {
            if (!enabled) return
            take(Counter.WORDS_TAPPED, 1)
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /** [conversionUndone] was taken back (a slide from the delete key put the Devanagari word back). */
    @Synchronized
    fun conversionUndoTakenBack() {
        try {
            if (!enabled) return
            counts[Counter.WORDS_TAPPED.ordinal]++
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    /** [autocorrectUndone] was taken back (a slide from the delete key put the correction back, 0.1.7). */
    @Synchronized
    fun autocorrectUndoTakenBack() {
        try {
            if (!enabled) return
            take(Counter.AUTOCORRECT_UNDONE, 1)
            counts[Counter.WORDS_TAPPED.ordinal]++
            touched()
        } catch (_: RuntimeException) {
            // a stats failure must never reach typing
        }
    }

    // ---- reading and keeping ----

    /** The totals now, for the screen. A copy: later counting does not change it. */
    @Synchronized
    fun snapshot(): StatsSnapshot = StatsSnapshot(counts.copyOf())

    /**
     * Writes the totals if they changed since the last write: one `apply()`. Called when the keyboard hides and when a field
     * is left, so a few seconds of typing cost nothing until then.
     */
    @Synchronized
    fun flush() {
        if (!dirty) return
        lastFlush = safeClock() // a failing write is not retried at every word
        try {
            store.write(counts)
            dirty = false
        } catch (_: Throwable) {
            // the totals stay in memory and are written the next time; a stats failure must never reach typing
        }
    }

    /** Sets every total to zero, now (the switch [enabled] is left as it is). */
    @Synchronized
    fun reset() {
        counts.fill(0L)
        dirty = false
        try {
            lastFlush = clock()
            store.write(counts)
        } catch (_: Throwable) {
            dirty = true
        }
    }

    private fun safeClock(): Long = try { clock() } catch (_: RuntimeException) { lastFlush }

    private fun touched() {
        dirty = true
        if (clock() - lastFlush >= flushIntervalMs) flush()
    }

    private fun take(counter: Counter, n: Long) {
        val i = counter.ordinal
        counts[i] = (counts[i] - n).coerceAtLeast(0L)
    }

    companion object {
        /** The longest the totals wait in memory while the keyboard is in use (it is also written whenever it hides). */
        const val FLUSH_INTERVAL_MS = 5 * 60 * 1000L

        /**
         * Taps saved by a word of [word] that was inserted with one touch (a strip tap or a flick) after [typed] characters:
         * the taps the word would have needed, minus the characters typed, minus the one touch. Never below zero. Counted in
         * characters (code points), not in bytes; the space Kaon adds after the word is not counted, so this is on the low
         * side. An estimate: it does not know how many taps you would have made with mistakes and corrections.
         */
        fun tapsSaved(word: CharSequence, typed: Int): Int =
            (Character.codePointCount(word, 0, word.length) - typed.coerceAtLeast(0) - 1).coerceAtLeast(0)

        /**
         * Taps saved by a swiped word: all of its characters but one, the glide itself counting as one touch (the glide is
         * longer than a tap, but it is one gesture).
         */
        fun swipeSaved(word: CharSequence): Int = tapsSaved(word, 0)

        /** The word has at least one letter (digits and symbols alone are not words). Looks at the characters, keeps nothing. */
        fun hasLetter(word: CharSequence): Boolean {
            var i = 0
            while (i < word.length) {
                val cp = Character.codePointAt(word, i)
                if (Character.isLetter(cp)) return true
                i += Character.charCount(cp)
            }
            return false
        }

        @Volatile
        private var shared: TypingStats? = null

        /**
         * The process-wide instance: the keyboard service and the settings screen run in one process and must see the same
         * totals, so both get them from here.
         */
        fun get(context: Context): TypingStats =
            shared ?: synchronized(this) {
                shared ?: run {
                    // never kept when made before the first unlock (a release build then gets a file in memory, see AppStorage)
                    val keep = io.github.namanwtf.kaon.directboot.AppStorage.isUnlocked(context)
                    TypingStats(PrefsStatsStore(io.github.namanwtf.kaon.directboot.AppStorage.prefs(context, PrefsStatsStore.FILE_NAME))).also { if (keep) shared = it }
                }
            }

        /** With null lets [get] build the process's instance again (tests only). */
        internal fun replaceForTests(stats: TypingStats?) {
            synchronized(this) { shared = stats }
        }

        /** Counts nothing and keeps nothing between runs: for previews, and the default of screens that take a [TypingStats]. */
        val UNATTACHED: TypingStats by lazy { TypingStats(MemoryStatsStore()) }
    }
}

/** The totals at one moment, and the numbers worked out from them. */
class StatsSnapshot(private val values: LongArray) {
    operator fun get(counter: Counter): Long = values[counter.ordinal]

    /** Words typed: tapped, swiped, picked from the strip and flicked together. */
    val wordsTyped: Long
        get() = this[Counter.WORDS_TAPPED] + this[Counter.WORDS_SWIPED] + this[Counter.WORDS_PICKED] + this[Counter.WORDS_FLICKED]

    /** Swiped words as a part of all words, 0.0 to 1.0 (0 when there are no words yet). */
    val swipeShare: Double
        get() = wordsTyped.let { if (it <= 0L) 0.0 else (this[Counter.WORDS_SWIPED].toDouble() / it).coerceIn(0.0, 1.0) }

    /** Nothing has been counted yet (or the totals were reset). */
    val isEmpty: Boolean get() = values.all { it == 0L }

    override fun equals(other: Any?): Boolean = other is StatsSnapshot && values.contentEquals(other.values)
    override fun hashCode(): Int = values.contentHashCode()
}
