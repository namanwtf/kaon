package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.Elision
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.prediction.KdlmModel
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeElisions
import io.github.namanwtf.kaon.swipe.SwipeModelPrior
import io.github.namanwtf.kaon.swipe.SwipePrior
import java.text.Normalizer

/**
 * What the sentence says about the next swiped word ("Pick swiped words by the sentence"): the word pairs of the dictionary
 * (after the word before the swipe, or the sentence starters at the start of a sentence) and the user's own learned pairs,
 * the same next-word data the strip shows between words. Read on the main thread once per stroke: it never reads a file and
 * never waits ([KdicDictionaries.peek], [UserDictionaryStore.dictionaryNow]); with the dictionary not in memory yet there is
 * no context and the swipe decodes as before. Reads only; nothing is learned or kept here. The keyboard does not ask at all in
 * incognito fields, fields that ask for no suggestions or no personalised learning (`SwipeTypingController.contextAllowed`).
 *
 * With "Next-word suggestions from the new language data" off ([nextWordData] false) the pairs are those of 0.1.16, as on the
 * strip ([KdicDictionaries.forNextWordData]): English its own, Hinglish its pairs of 0.1.16 (once the keyboard has read them,
 * [KdicDictionaries.olderPairsNow]; until then none), the other languages none. The user's own pairs count either way.
 *
 * "Read the words before with Better suggestions" ([modelContext], on): where the language's "Better suggestions" download is
 * open already (the bar's engine uses it: [models] never opens a file), the two words before the swipe are read by it
 * ([SwipeModelPrior] over [KdlmSwipeModel]), with the pairs above inside. Only with the new language data on, as on the bar.
 * Without the download, or off, the prior is exactly the one of 0.1.36.
 *
 * "Elided words in one swipe" ([elisions], on): on a layout of a language with elision (French, Italian, Catalan) the word
 * before is read without its elision head, as the strip reads it ("l'homme" is "homme"; a lone "l'" gives no pair), and a glued
 * candidate ("l'homme") is asked about by the word after its apostrophe ([SwipeElisions.prior]), as the pairs count it. Off,
 * or on another layout, the prior is exactly the one of 0.1.39.
 */
class SwipeContextSource(
    private val dictionaries: KdicDictionaries,
    private val store: UserDictionaryStore?,
    private val nextWordData: () -> Boolean = { true },
    /** The prior's parameters, asked once per stroke: "Sharper swipe matching" on or off ([SwipeContextPrior.Params.SHARPER]). */
    private val params: () -> SwipeContextPrior.Params = { SwipeContextPrior.Params() },
    /** "Read the words before with Better suggestions", asked once per stroke. */
    private val modelContext: () -> Boolean = { false },
    /** The "Better suggestions" model of a dictionary language if one is open now, without opening anything. */
    private val models: (String) -> KdlmModel? = { null },
    /** "Elided words in one swipe", asked once per stroke. */
    private val elisions: () -> Boolean = { false },
) {
    /**
     * The prior for a word swiped after [previous] (null: at the start of a sentence or field), or null if nothing is known.
     * [before] is the words before the swipe in its sentence, oldest first (the last is [previous]); null: only [previous] is
     * known, and no next-word model is read.
     */
    fun priorFor(languageId: String, previous: String?, before: List<String>? = null): SwipePrior? {
        val language = KdicDictionaries.languageOf(languageId)
        if (!elisions() || !SwipeElisions.applies(language)) return priorOf(languageId, previous, before)
        // the word before as the strip reads it; after a lone head ("l'") no pair is known
        val prev = previous?.let { Elision.content(normalisePrevious(it), language) }
        if (prev != null && prev.isEmpty()) return null
        return SwipeElisions.prior(priorOf(languageId, prev, before), language)
    }

    private fun priorOf(languageId: String, previous: String?, before: List<String>?): SwipePrior? {
        val pairs = pairsPrior(languageId, previous)
        if (before == null || !modelContext() || !nextWordData()) return pairs
        val dict = dictionaries.peek(languageId) ?: return pairs
        val model = models(dict.language)?.takeIf { it.language == dict.language } ?: return pairs
        return SwipeModelPrior(KdlmSwipeModel(model, modelWords(before, dict.language, dict.locale)), pairs, SwipeModelPrior.Params(), dict.locale)
    }

    private fun pairsPrior(languageId: String, previous: String?): SwipeContextPrior? {
        val dict = dictionaries.peek(languageId) ?: return null
        val prev = previous?.let { normalisePrevious(nfc(it)) }?.takeIf { it.isNotEmpty() }?.lowercase(dict.locale)
        val on = nextWordData()
        val pairs = when {
            KdicDictionaries.usesNewPairs(languageId, on) -> dict
            KdicDictionaries.languageOf(languageId) in KdicDictionaries.OLDER_PAIRS -> dictionaries.olderPairsNow(dict)
            else -> null
        }
        val followers = when {
            pairs == null -> emptyList()
            prev == null -> pairs.sentenceStarters()
            else -> pairs.followersOf(prev)
        }
        val user = store?.dictionaryNow(KdicDictionaries.languageOf(languageId))
        // every learned follower of the word: the share of each is over all of them
        val userPairs = user?.followerWeights(prev.orEmpty()).orEmpty()
        return SwipeContextPrior.fromPairs(followers.map { it.word to it.probability }, userPairs, user?.locale ?: dict.locale, params())
    }

    private companion object {
        /**
         * The words before as the model reads them: the last two, as the strip's next words read them, without an elision head
         * ("l'homme" is "homme"; a lone "l'" ends the context there), lower case.
         */
        fun modelWords(before: List<String>, language: String, locale: java.util.Locale): List<String> {
            val out = ArrayList<String>(2)
            for (w in before.takeLast(2)) {
                val c = Elision.content(normalisePrevious(nfc(w)), language)
                if (c.isEmpty()) out.clear() else out += c.lowercase(locale)
            }
            return out
        }

        fun nfc(s: String): String = if (Normalizer.isNormalized(s, Normalizer.Form.NFC)) s else Normalizer.normalize(s, Normalizer.Form.NFC)

        /** As the strip's next words read the previous word (`PredictionEngine.nextWords`). */
        fun normalisePrevious(w: String): String = w.trim().replace('’', '\'').trimEnd('.', ',', '!', '?', ';', ':')
    }
}
