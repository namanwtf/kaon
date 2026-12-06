package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry

/**
 * The parts of the keyboard that are optional (suggestions, flick-up words, swipe typing, dictation, haptics) must never be
 * able to take the keyboard down: the keyboard and Kaon's settings app share one process, so an uncaught Throwable on any
 * thread ends both. These wrappers sit at the boundary and turn any failure, an Error included, into "no suggestions" / "no
 * words": they print nothing (what was typed must not end up in a log) and carry on.
 */
class SafeSuggestionProvider(private val inner: SuggestionProvider) : SuggestionProvider {
    override fun suggest(request: SuggestionRequest): List<Candidate> = try {
        inner.suggest(request)
    } catch (_: Throwable) {
        if (request.composing.isEmpty() || request.maxResults < 1) emptyList()
        else listOf(Candidate(request.composing, CandidateKind.TYPED))
    }

    override fun onWordCommitted(word: String, previousWord: String?, languageId: String) =
        swallow { inner.onWordCommitted(word, previousWord, languageId) }

    override fun onAutoCorrectRejected(typed: String, corrected: String, languageId: String) =
        swallow { inner.onAutoCorrectRejected(typed, corrected, languageId) }

    override fun onSuggestionPicked(word: String, previousWord: String?, languageId: String) =
        swallow { inner.onSuggestionPicked(word, previousWord, languageId) }

    override fun onInputStarted(languageId: String, incognito: Boolean) = swallow { inner.onInputStarted(languageId, incognito) }

    override fun onLetterKeys(geometry: LetterKeyGeometry) = swallow { inner.onLetterKeys(geometry) }

    override fun release() = swallow { inner.release() }
}

class SafeFlickPredictor(private val inner: FlickPredictor) : FlickPredictor {
    override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> = try {
        inner.predict(request, candidates)
    } catch (_: Throwable) {
        emptyList()
    }

    override fun prepare(languageId: String) = swallow { inner.prepare(languageId) }

    override fun release() = swallow { inner.release() }
}

/** Runs [block]; whatever it throws, an Error included, is dropped. For optional features only. */
inline fun swallow(block: () -> Unit) {
    try {
        block()
    } catch (_: Throwable) {
        // optional feature: degrade silently
    }
}

/** [block]'s value, or [fallback] if it throws anything. For optional features only. */
inline fun <T> orElse(fallback: T, block: () -> T): T = try {
    block()
} catch (_: Throwable) {
    fallback
}
