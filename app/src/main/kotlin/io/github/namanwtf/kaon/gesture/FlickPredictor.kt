package io.github.namanwtf.kaon.gesture

import android.content.Context
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.KaonPrediction
import io.github.namanwtf.kaon.ime.swipe.SwipeWordSource

/** A word that a flick up on the letter key [letter] (lower case, as the key's text) inserts. */
data class FlickWord(val letter: String, val word: String)

/**
 * Where the words behind the flick-up gesture come from. The typing logic asks after every edit (on the main thread, while
 * the user types) and the keyboard shows each answer as a small hint on its key; a flick up on that key inserts exactly the
 * word that is shown, so what you see is what you get.
 *
 * Contract:
 *  - at most one [FlickWord] per letter; when two have the same letter the first one wins, so rank them best first;
 *  - every word continues what is being typed: it starts with [SuggestionRequest.composing] and is longer (or, with nothing
 *    typed, it is the next word), so the flick completes the word on the key of its next letter;
 *  - answer within about a millisecond or two: no disk, no allocation worth mentioning;
 *  - never called for password, incognito or no-suggestion fields, so an implementation never has to check, and must not
 *    store anything about [request]: this is a question, not a learning event (words the user inserts are learned through
 *    the suggestion provider like a picked suggestion).
 *
 * [candidates] are what the suggestion provider returned for the same request: they are already context-aware, so the
 * fallback below ranks them first. An engine with its own per-letter ranking can ignore them.
 */
interface FlickPredictor {
    fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord>
}

/** Where the keyboard gets its [FlickPredictor]: the prediction engine's, unless a test or tool replaces [factory]. */
object FlickPredictors {
    @Volatile
    var factory: (Context) -> FlickPredictor = { KaonPrediction.flickPredictor(it) }
}

/** No words at all: flick up types the key like a tap. */
object NoFlickWords : FlickPredictor {
    override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> = emptyList()
}

/**
 * The fallback while the prediction engine cannot answer yet (there is no dictionary for the language; see `KdicFlickPredictor`): the provider's own candidates first (each on the key of the letter
 * that comes next in it), then the most frequent words of the bundled seed list that continue the typed prefix, so most
 * letter keys have a word. The seed list is the dictionary's own word list, the one swipe typing uses too; without one
 * only the provider's candidates count.
 */
class SeedFlickPredictor(private val source: SwipeWordSource) : FlickPredictor {
    private var loadedFor: String? = null
    private var seed: List<String> = emptyList() // most frequent first

    override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> {
        val typedRaw = request.composing
        val typed = typedRaw.lowercase()
        val out = ArrayList<FlickWord>(MAX_WORDS)
        val taken = HashSet<String>(MAX_WORDS * 2)
        for (c in candidates) {
            if (c.kind == CandidateKind.TYPED) continue
            add(out, taken, typed, c.text)
        }
        for (w in seedFor(request.languageId)) {
            if (out.size >= MAX_WORDS) break
            if (w.length > typed.length && w.startsWith(typed)) add(out, taken, typed, matchCase(typedRaw, w))
        }
        return out
    }

    private fun add(out: MutableList<FlickWord>, taken: MutableSet<String>, typedLower: String, word: String) {
        if (word.length <= typedLower.length || !word.lowercase().startsWith(typedLower)) return
        val cp = word.codePointAt(typedLower.length)
        val letter = String(Character.toChars(Character.toLowerCase(cp)))
        if (taken.add(letter)) out += FlickWord(letter, word)
    }

    /** The typed prefix keeps its capitals: "He" completes to "Hello", "HE" to "HELLO". */
    private fun matchCase(typed: String, word: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() } -> word.uppercase()
        typed.isNotEmpty() && typed[0].isUpperCase() -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    private fun seedFor(languageId: String): List<String> {
        if (languageId != loadedFor) {
            loadedFor = languageId
            seed = if (source.isAvailable(languageId)) {
                source.load(languageId).sortedByDescending { it.second }.map { it.first }
            } else emptyList()
        }
        return seed
    }

    private companion object {
        const val MAX_WORDS = 40
    }
}
