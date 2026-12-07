package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.prediction.UserWord

/**
 * The swipe words of [base] plus the user's learned words ("Naman", "Koramangala"), so a word the keyboard has learned can
 * also be swiped. A learned word gets the frequency its learned weight gives it in the suggestions (the same Zipf scale,
 * 32 steps per unit, as the dictionaries), and a word [base] already has keeps its own entry. With [enabled] false the
 * words are exactly [base]'s (0.1.8). [epoch] changes when a word of the language is learned, forgotten or cleared; with the
 * setting it is part of [version], with [base]'s own, so the swipe lexicon is built again at the next swipe: a name learned now
 * can be swiped at once, and a word the user removed can no longer be swiped (nor learned again by swiping it). The build runs
 * on the swipe thread, never on a touch, and at most once per change of the learned words (not per use of a word).
 *
 * A removal takes effect at once, before the lexicon is built again: [offers] is false for a learned word this source added to a
 * lexicon once ([load]) that is no longer learned ([isLearned]) or while the setting is off.
 *
 * Read on the swipe threads; all that is kept is the set of learned words handed out per language (at most the learned words).
 */
class LearnedSwipeWordSource(
    private val base: SwipeWordSource,
    private val enabled: () -> Boolean,
    private val epoch: (languageId: String) -> Long = { 0L },
    /** Whether [word] is still a learned word of the language (the user did not remove it). */
    private val isLearned: (languageId: String, word: String) -> Boolean = { _, _ -> true },
    private val learned: (languageId: String) -> List<UserWord>,
) : SwipeWordSource {
    /** Per language, the learned words [load] has added to a lexicon so far (spelled as in the lexicon). Only grows. */
    private val handedOut = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()

    override fun isAvailable(languageId: String): Boolean = base.isAvailable(languageId)

    override fun version(languageId: String): Long {
        val b = base.version(languageId)
        // odd with the learned words, even without: the two never share a lexicon
        return if (enabled()) 2 * (b * 1_000_003L + epoch(languageId)) + 1 else 2 * b
    }

    override fun load(languageId: String): List<Pair<String, Int>> {
        val words = base.load(languageId)
        if (!enabled()) return words
        val extra = learned(languageId)
        if (extra.isEmpty() || words.isEmpty()) return words
        val out = merge(words, extra)
        if (out.size > words.size) {
            val set = handedOut.getOrPut(languageId) { java.util.concurrent.ConcurrentHashMap.newKeySet() }
            val base = HashSet<String>(words.size * 2).also { b -> for ((w, _) in words) b += w }
            for ((w, _) in out) if (w !in base) set += w
        }
        return out
    }

    override fun offers(languageId: String, word: String): Boolean {
        val set = handedOut[languageId] ?: return true
        if (word !in set) return true
        return enabled() && isLearned(languageId, word)
    }

    companion object {
        /** [words] (most frequent first) with [learned] added where they are missing, still most frequent first. */
        fun merge(words: List<Pair<String, Int>>, learned: List<UserWord>): List<Pair<String, Int>> {
            val wanted = HashMap<String, UserWord>(learned.size * 2)
            for (u in learned) if (u.form.length >= 2) wanted[u.word] = u
            for ((w, _) in words) {
                if (wanted.isEmpty()) break
                wanted.remove(if (w.any { it.isUpperCase() }) w.lowercase() else w)
            }
            if (wanted.isEmpty()) return words
            val out = ArrayList<Pair<String, Int>>(words.size + wanted.size)
            out.addAll(words)
            for (u in wanted.values) out += u.form to frequencyOf(u.zipf)
            out.sortByDescending { it.second } // stable: the dictionary's order is kept among equal frequencies
            return out
        }

        /** The dictionaries' 0..255 frequency for a Zipf value. */
        fun frequencyOf(zipf: Float): Int = (zipf * 32f).toInt().coerceIn(1, 255)
    }
}
