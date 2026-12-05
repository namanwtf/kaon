package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.UserDictionary

/**
 * The words of the flick-up gesture from the prediction engine ([PredictionEngine.flickWords]): on each letter key the best
 * word that continues what is being typed with that letter, or, with nothing typed, the best next word that starts with it
 * (after the previous word: "thank" puts "you" on the y key). Words the user picked or typed often rank higher, so the
 * hints follow the person.
 *
 * It is a question, not a learning event: nothing is stored here, and a request from an incognito field gets no words at
 * all (the typing logic never asks for those, this is the second lock).
 *
 * The dictionary is the one the suggestion provider uses ([KdicDictionaries] holds it once), so it is normally in memory
 * already, loaded by the provider's own first suggestion just before this is asked; if not, it is loaded here the same
 * way (a few milliseconds, once). The engine and its one-off table for the empty word (the best word per first letter, a
 * few milliseconds more) are built on the first question. Every later call is one walk over the typed prefix's subtree:
 * well under a millisecond. When there is no dictionary for the language (or its file is damaged) [fallback] answers: the
 * provider's own candidates and the most frequent words of the swipe word list.
 *
 * Called on the main thread only, as the typing logic does.
 */
class KdicFlickPredictor(
    private val dictionaries: KdicDictionaries,
    private val store: UserDictionaryStore,
    private val fallback: FlickPredictor,
) : FlickPredictor {

    private class Built(val language: String, val dictionary: KdicDictionary, val user: UserDictionary, val engine: PredictionEngine)

    private var built: Built? = null

    override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> {
        if (request.incognito) return emptyList()
        val typed = request.composing
        if (typed.any { it.isDigit() }) return emptyList()
        val dictionary = dictionaries.get(request.languageId) ?: return fallback.predict(request, candidates)
        val b = engineFor(request.languageId, dictionary)

        val lang = b.language
        val parts = Elision.split(typed, lang)
        val head = parts?.head.orEmpty()
        val word = parts?.tail ?: typed
        if (parts != null && word.isEmpty()) return emptyList() // "l'" : nothing to complete yet
        val previous = request.previousWords.lastOrNull()?.let { Elision.content(it, lang) }?.takeIf { it.isNotEmpty() }

        val found = b.engine.flickWords(word, previous, atSentenceStart = request.previousWords.isEmpty())
        val out = ArrayList<FlickWord>(found.size)
        for (s in found) {
            val full = head + s.text
            // the gesture inserts the word in place of what was typed, so it must continue it, letter for letter
            if (full.length <= typed.length || !full.startsWith(typed, ignoreCase = true)) continue
            out += FlickWord(Character.toLowerCase(full[typed.length]).toString(), full)
        }
        return out
    }

    private fun engineFor(languageId: String, dictionary: KdicDictionary): Built {
        val lang = KdicDictionaries.languageOf(languageId)
        val user = store.dictionary(lang)
        built?.let { if (it.language == lang && it.dictionary === dictionary && it.user === user) return it }
        val engine = PredictionEngine(listOf(dictionary), user)
        engine.warmUp()
        return Built(lang, dictionary, user, engine).also { built = it }
    }
}
