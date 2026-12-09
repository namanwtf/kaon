package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipePrior
import java.text.Normalizer

/**
 * What the sentence says about the next swiped word ("Pick swiped words by the sentence"): the word pairs of the dictionary
 * (after the word before the swipe, or the sentence starters at the start of a sentence) and the user's own learned pairs,
 * the same next-word data the strip shows between words. Read on the main thread once per stroke: it never reads a file and
 * never waits ([KdicDictionaries.peek], [UserDictionaryStore.dictionaryNow]); with the dictionary not in memory yet there is
 * no context and the swipe decodes as before. Reads only; nothing is learned or kept here. The keyboard does not ask at all in
 * incognito fields, fields that ask for no suggestions or no personalised learning (`SwipeTypingController.contextAllowed`).
 */
class SwipeContextSource(
    private val dictionaries: KdicDictionaries,
    private val store: UserDictionaryStore?,
    private val params: SwipeContextPrior.Params = SwipeContextPrior.Params(),
) {
    /** The prior for a word swiped after [previous] (null: at the start of a sentence or field), or null if nothing is known. */
    fun priorFor(languageId: String, previous: String?): SwipePrior? {
        val dict = dictionaries.peek(languageId) ?: return null
        val prev = previous?.let { normalisePrevious(nfc(it)) }?.takeIf { it.isNotEmpty() }?.lowercase(dict.locale)
        val followers = if (prev == null) dict.sentenceStarters() else dict.followersOf(prev)
        val user = store?.dictionaryNow(KdicDictionaries.languageOf(languageId))
        // every learned follower of the word: the share of each is over all of them
        val userPairs = user?.followersOf(prev.orEmpty(), Int.MAX_VALUE).orEmpty()
        return SwipeContextPrior.fromPairs(followers.map { it.word to it.probability }, userPairs, user?.locale ?: dict.locale, params)
    }

    private companion object {
        fun nfc(s: String): String = if (Normalizer.isNormalized(s, Normalizer.Form.NFC)) s else Normalizer.normalize(s, Normalizer.Form.NFC)

        /** As the strip's next words read the previous word (`PredictionEngine.nextWords`). */
        fun normalisePrevious(w: String): String = w.trim().replace('’', '\'').trimEnd('.', ',', '!', '?', ';', ':')
    }
}
