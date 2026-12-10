package io.github.namanwtf.kaon.gesture

import android.content.Context
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CaseText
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
 *    store anything about [request]: this is a question, not a learning event (a word the user inserts is learned afterwards
 *    by the typing logic, as a typed word is: it is not counted as a picked suggestion).
 *
 * [candidates] are what the suggestion provider returned for the same request: they are already context-aware, so the
 * fallback below ranks them first. An engine with its own per-letter ranking can ignore them.
 */
interface FlickPredictor {
    fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord>

    /**
     * The keyboard is shown (or its layout changed) for [languageId]: get ready for the questions to come. May start a
     * background thread, must not block; the default does nothing.
     */
    fun prepare(languageId: String) {}

    /** The keyboard is hidden: free what [prepare] and [predict] built. The default does nothing. */
    fun release() {}

    /**
     * The "Fill every key with a word" setting: true asks for a word on as many keys as possible (the rule of 0.1.6), false
     * (the default) for words only where the sentence so far speaks for them. The default implementation ignores it.
     */
    fun setFillEveryKey(on: Boolean) {}

    /**
     * The "Next-word suggestions from the new language data" setting: true (the default) lets the next-word tables of the
     * languages that got one after 0.1.15 choose the words with nothing typed, the keys they leave empty topped up with the
     * most frequent words; false is the fill of 0.1.15 for every language. The default implementation ignores it.
     */
    fun setNextWordData(on: Boolean) {}

    /**
     * Where the language of the sentence comes from when several languages are typed at once ("Type in several languages at
     * once"): [hint] gives a dictionary code ("hi-latn") or null for the layout's. The flick-up words then come from that
     * language, as the strip's do. The default ignores it.
     */
    fun setLanguageHint(hint: (() -> String?)?) {}
}

/** Where the keyboard gets its [FlickPredictor]: the prediction engine's, unless a test or tool replaces [factory]. */
object FlickPredictors {
    @Volatile
    var factory: (Context) -> FlickPredictor = { KaonPrediction.flickPredictor(it) }

    /** The keyboard's before the first unlock after a restart: the dictionaries in the APK only (tests may replace it). */
    @Volatile
    var beforeUnlock: (Context) -> FlickPredictor = { KaonPrediction.flickPredictorBeforeUnlock(it) }
}

/** No words at all: flick up types the key like a tap. */
object NoFlickWords : FlickPredictor {
    override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> = emptyList()
}

/**
 * The simple fallback of `KdicFlickPredictor`, used when it has no engine to ask (no dictionary for the language, or a
 * damaged file): the provider's own candidates first (each on the key of the letter that comes next in it), then the most
 * frequent words of the [SwipeWordSource] list that continue the typed prefix, so most letter keys have a word. The default
 * word source reads the same dictionary files as the engine, so for a language without a (readable) dictionary this has no
 * words either and only the candidates the provider passes in count; with none of those the flick just types the key.
 */
class SeedFlickPredictor(private val source: SwipeWordSource) : FlickPredictor {
    private var loadedFor: String? = null
    private var seed: List<String> = emptyList() // most frequent first

    override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> {
        val locale = CaseText.localeOf(request.locale.ifEmpty { request.languageId })
        val typedRaw = request.composing
        val typed = CaseText.lower(typedRaw, locale)
        val out = ArrayList<FlickWord>(MAX_WORDS)
        val taken = HashSet<String>(MAX_WORDS * 2)
        for (c in candidates) {
            if (c.kind == CandidateKind.TYPED) continue
            add(out, taken, typed, c.text, locale)
        }
        for (w in seedFor(request.languageId)) {
            if (out.size >= MAX_WORDS) break
            if (w.length > typed.length && w.startsWith(typed)) add(out, taken, typed, matchCase(typedRaw, w, locale), locale)
        }
        return out
    }

    private fun add(out: MutableList<FlickWord>, taken: MutableSet<String>, typedLower: String, word: String, locale: java.util.Locale) {
        if (word.length <= typedLower.length || !CaseText.lower(word, locale).startsWith(typedLower)) return
        val cp = word.codePointAt(typedLower.length)
        val letter = CaseText.lower(String(Character.toChars(cp)), locale)
        if (taken.add(letter)) out += FlickWord(letter, word)
    }

    /** The typed prefix keeps its capitals: "He" completes to "Hello", "HE" to "HELLO" (Turkish "İy" to "İyi", "IL" to "ILIK"). */
    private fun matchCase(typed: String, word: String, locale: java.util.Locale): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() } -> CaseText.upper(word, locale)
        typed.isNotEmpty() && typed[0].isUpperCase() -> CaseText.capitalizeFirst(word, locale)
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
