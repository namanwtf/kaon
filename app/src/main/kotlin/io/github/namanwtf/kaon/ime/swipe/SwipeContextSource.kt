package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipePrior

/**
 * What the sentence says about the next swiped word ("Pick swiped words by the sentence"): the word pairs of the dictionary
 * (after the word before the swipe, or the sentence starters at the start of a sentence) and the user's own learned pairs,
 * the same next-word data the strip shows between words. Read on the main thread once per stroke: it never reads a file and
 * never waits ([KdicDictionaries.peek], [UserDictionaryStore.dictionaryNow]); with the dictionary not in memory yet there is
 * no context and the swipe decodes as in 0.1.13. Reads only; nothing is learned or kept here.
 */
class SwipeContextSource(
    private val dictionaries: KdicDictionaries,
    private val store: UserDictionaryStore?,
    private val params: SwipeContextPrior.Params = SwipeContextPrior.Params(),
) {
    /** The prior for a word swiped after [previous] (null: at the start of a sentence or field), or null if nothing is known. */
    fun priorFor(languageId: String, previous: String?): SwipePrior? {
        val dict = dictionaries.peek(languageId) ?: return null
        val prev = previous?.lowercase(dict.locale)?.replace('’', '\'')?.trim('\'').orEmpty()
        val followers = if (prev.isEmpty()) dict.sentenceStarters() else dict.followersOf(prev)
        val next = HashMap<String, Float>(followers.size * 2)
        for (f in followers) {
            val k = SwipeContextPrior.key(f.word)
            val p = next[k]
            if (p == null || f.probability > p) next[k] = f.probability
        }
        val user = HashMap<String, Float>()
        store?.dictionaryNow(KdicDictionaries.languageOf(languageId))?.followersOf(prev, USER_PAIRS)?.forEach { (w, weight) ->
            if (weight > 0f) user[SwipeContextPrior.key(w)] = weight
        }
        if (next.isEmpty() && user.isEmpty()) return null
        return SwipeContextPrior(next, user, params)
    }

    companion object {
        /** The user's own followers of a word that count, strongest first (as many as the strip's next-word list reads). */
        const val USER_PAIRS = 8
    }
}
