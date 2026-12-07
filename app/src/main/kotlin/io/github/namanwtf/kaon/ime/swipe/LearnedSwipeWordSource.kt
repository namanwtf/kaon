package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.prediction.UserWord

/**
 * The swipe words of [base] plus the user's learned words ("Naman", "Koramangala"), so a word the keyboard has learned can
 * also be swiped. A learned word gets the frequency its learned weight gives it in the suggestions (the same Zipf scale,
 * 32 steps per unit, as the dictionaries), and a word [base] already has keeps its own entry. With [enabled] false the
 * words are exactly [base]'s (0.1.8). [epoch] changes when learned words are forgotten or cleared; with the setting it makes
 * [version], so the swipe lexicon is built again at once and a word the user removed can no longer be swiped (nor learned
 * again by swiping it).
 *
 * Read on the swipe worker thread when the lexicon is built; nothing is kept here.
 */
class LearnedSwipeWordSource(
    private val base: SwipeWordSource,
    private val enabled: () -> Boolean,
    private val epoch: () -> Long = { 0L },
    private val learned: (languageId: String) -> List<UserWord>,
) : SwipeWordSource {
    override fun isAvailable(languageId: String): Boolean = base.isAvailable(languageId)

    override fun version(languageId: String): Long = if (enabled()) 2 * epoch() + 1 else 2 * base.version(languageId)

    override fun load(languageId: String): List<Pair<String, Int>> {
        val words = base.load(languageId)
        if (!enabled()) return words
        val extra = learned(languageId)
        if (extra.isEmpty() || words.isEmpty()) return words
        return merge(words, extra)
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
