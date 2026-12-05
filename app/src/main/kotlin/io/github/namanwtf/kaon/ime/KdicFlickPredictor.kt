package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.UserDictionary
import java.text.Normalizer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * The words of the flick-up gesture from the prediction engine ([PredictionEngine.flickWords]): on each letter key the best
 * word that continues what is being typed with that letter, or, with nothing typed, the best next word that starts with it
 * (after the previous word: "thank" puts "you" on the y key). Words the user picked or typed often rank higher, so the
 * hints follow the person: the engine reads the learned words, picks and word pairs from memory, so a word the user keeps
 * choosing can take a key even when a more frequent word of the same letter exists.
 *
 * It is a question, not a learning event: this class reads learned data and writes nothing, and a request from an incognito
 * field gets no words at all (the typing logic never asks for those, this is the second lock). What a flick inserts is
 * learned afterwards by the typing logic, the way a typed word is.
 *
 * Words continue what was typed ignoring case and accents ("ec" continues "\u00e9cole" in French, "ub" continues "\u00fcber" in
 * German); the key a word sits on is the letter that comes next in it.
 *
 * The dictionary is the one the suggestion provider uses ([KdicDictionaries] holds it once), so it is normally in memory
 * already. The engine and its one-off table for the empty word (the best words per first letter, a few milliseconds) are
 * built by [prepare] on a background thread when the keyboard is shown or the layout changes; if a question arrives before
 * that is done, it builds them itself (the same few milliseconds, once). Every later call is one walk over the typed
 * prefix's subtree: well under a millisecond. [release] (keyboard hidden) drops the engine, and with it the reference
 * to the dictionary, so [KdicDictionaries.release] really frees it.
 *
 * When there is no dictionary for the language, or its file is damaged, [fallback] answers: the provider's own candidates
 * and the most frequent words of the swipe word list. That list is read from the same dictionaries, so with no dictionary
 * it has no words either and only the provider's candidates (also from that dictionary, so none) are left: the flick then
 * simply types the key.
 *
 * [predict] is called on the main thread only, as the typing logic does; [prepare] and [release] may come from any thread.
 */
class KdicFlickPredictor(
    private val dictionaries: KdicDictionaries,
    private val store: UserDictionaryStore,
    private val fallback: FlickPredictor,
    private val executorFactory: () -> ExecutorService = {
        Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-flick").apply { isDaemon = true } }
    },
) : FlickPredictor {

    private class Built(val language: String, val dictionary: KdicDictionary, val user: UserDictionary, val engine: PredictionEngine)

    @Volatile
    private var built: Built? = null
    private var executor: ExecutorService? = null
    private var generation = 0

    /** True while an engine is held in memory (for tests and diagnostics). */
    internal val isBuilt: Boolean get() = built != null

    override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> {
        if (request.incognito) return emptyList()
        // the engine answers in composed (NFC) form, so the position of the next letter is counted in that form
        val typed = Normalizer.normalize(request.composing, Normalizer.Form.NFC)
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
            // the gesture inserts the word in place of what was typed, so it must continue it, letter for letter (accents
            // and case aside: "ec" -> "\u00e9cole"), and sits on the key of the letter that follows
            if (!b.engine.continues(typed, full)) continue
            out += FlickWord(CaseText.lower(full[typed.length].toString(), dictionary.locale), full)
        }
        return out
    }

    override fun prepare(languageId: String) {
        if (!dictionaries.isAvailable(languageId)) return
        val gen: Int
        val ex = synchronized(this) {
            gen = generation
            executor ?: executorFactory().also { executor = it }
        }
        try {
            ex.execute {
                try {
                    if (synchronized(this) { gen != generation }) return@execute // released since: do not build for nobody
                    val d = dictionaries.get(languageId) ?: return@execute
                    synchronized(this) { if (gen == generation) engineFor(languageId, d) }
                } catch (_: RuntimeException) {
                    // the first question will try again
                }
            }
        } catch (_: RejectedExecutionException) {
            // shut down by release(): the next input starts a fresh one
            synchronized(this) { executor = null }
        }
    }

    override fun release() {
        val ex: ExecutorService?
        synchronized(this) {
            built = null
            generation++
            ex = executor
            executor = null
        }
        ex?.shutdownNow()
    }

    @Synchronized
    private fun engineFor(languageId: String, dictionary: KdicDictionary): Built {
        val lang = KdicDictionaries.languageOf(languageId)
        val user = store.dictionary(lang)
        built?.let { if (it.language == lang && it.dictionary === dictionary && it.user === user) return it }
        val engine = PredictionEngine(listOf(dictionary), user)
        engine.warmUp()
        return Built(lang, dictionary, user, engine).also { built = it }
    }
}
