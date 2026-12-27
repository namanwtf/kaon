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
/**
 * Something that loads its data in the background and, when it is ready, wants the keyboard to ask it again (the strip and
 * the flick words are blank until then). [listener] is called on the loading thread: post to the main thread from it.
 */
interface ReadyNotifier {
    fun setReadyListener(listener: Runnable?)
}

class SafeSuggestionProvider(private val inner: SuggestionProvider) : SuggestionProvider, ReadyNotifier {
    override fun setReadyListener(listener: Runnable?) = swallow { (inner as? ReadyNotifier)?.setReadyListener(listener) }

    override fun onHidden() = swallow { inner.onHidden() }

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

    override fun onConversionTaken(reading: String, text: String, first: Boolean, languageId: String) =
        swallow { inner.onConversionTaken(reading, text, first, languageId) }

    override fun onWordFixed(typed: String, meant: String, previousWord: String?, viaBar: Boolean, languageId: String, committed: Boolean) =
        swallow { inner.onWordFixed(typed, meant, previousWord, viaBar, languageId, committed) }

    override fun onInputStarted(languageId: String, incognito: Boolean) = swallow { inner.onInputStarted(languageId, incognito) }

    override fun swipeWords(words: List<String>, languageId: String): List<String> = try {
        inner.swipeWords(words, languageId).ifEmpty { words }
    } catch (_: Throwable) {
        words
    }

    override fun swipeApostrophes(words: List<String>, request: SuggestionRequest): List<String> = try {
        inner.swipeApostrophes(words, request).ifEmpty { words }
    } catch (_: Throwable) {
        words
    }

    override fun swipeTwins(words: List<String>, previous: String?, languageId: String): List<String> = try {
        inner.swipeTwins(words, previous, languageId).ifEmpty { words }
    } catch (_: Throwable) {
        words
    }

    override fun swipePairs(
        words: List<String>, previous: String?, languageId: String, sentence: List<String>, mix: Boolean, more: Boolean, glued: Boolean,
    ): List<String> = try {
        inner.swipePairs(words, previous, languageId, sentence, mix, more, glued).ifEmpty { words }
    } catch (_: Throwable) {
        words
    }

    override fun onLetterKeys(geometry: LetterKeyGeometry) = swallow { inner.onLetterKeys(geometry) }

    override fun onLoadDone() = swallow { inner.onLoadDone() }

    override fun onEnabledLanguages(languageIds: List<String>) = swallow { inner.onEnabledLanguages(languageIds) }

    override fun onCarefulCorrection(on: Boolean) = swallow { inner.onCarefulCorrection(on) }

    override fun onWordsWanted(wanted: Boolean) = swallow { inner.onWordsWanted(wanted) }

    override fun onLearnNames(on: Boolean) = swallow { inner.onLearnNames(on) }

    override fun onLearnTouch(on: Boolean) = swallow { inner.onLearnTouch(on) }

    override fun onNextWordData(on: Boolean) = swallow { inner.onNextWordData(on) }

    override fun knowsWord(word: String, languageId: String): Boolean = orElse(false) { inner.knowsWord(word, languageId) }

    override fun telexKeepsKeys(keys: String, word: String, languageId: String, previous: String?): Boolean =
        orElse(false) { inner.telexKeepsKeys(keys, word, languageId, previous) }

    override fun currentLanguage(): String? = orElse(null) { inner.currentLanguage() }

    override fun isOtherLanguageWord(word: String, previousWords: List<String>, languageId: String, finished: Boolean): Boolean =
        orElse(false) { inner.isOtherLanguageWord(word, previousWords, languageId, finished) }

    override fun mixPartners(languageId: String): List<String> = orElse(emptyList()) { inner.mixPartners(languageId) }

    override fun onMixLanguages(on: Boolean) = swallow { inner.onMixLanguages(on) }

    override fun onWordSwiped(word: String, languageId: String) = swallow { inner.onWordSwiped(word, languageId) }

    override fun onSwipeWordCommitted(word: String, previousWord: String?, languageId: String) =
        swallow { inner.onSwipeWordCommitted(word, previousWord, languageId) }

    override fun onSwipeWordReplaced(swiped: String, previousWord: String?, languageId: String) =
        swallow { inner.onSwipeWordReplaced(swiped, previousWord, languageId) }

    override fun forgetWord(word: String, languageId: String): Boolean = orElse(false) { inner.forgetWord(word, languageId) }

    override fun release() = swallow { inner.release() }
}

class SafeFlickPredictor(private val inner: FlickPredictor) : FlickPredictor, ReadyNotifier {
    override fun setReadyListener(listener: Runnable?) = swallow { (inner as? ReadyNotifier)?.setReadyListener(listener) }

    override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> = try {
        inner.predict(request, candidates)
    } catch (_: Throwable) {
        emptyList()
    }

    override fun prepare(languageId: String) = swallow { inner.prepare(languageId) }

    override fun release() = swallow { inner.release() }

    override fun setFillEveryKey(on: Boolean) = swallow { inner.setFillEveryKey(on) }

    override fun setNextWordData(on: Boolean) = swallow { inner.setNextWordData(on) }

    override fun setLanguageHint(hint: (() -> String?)?) = swallow { inner.setLanguageHint(hint) }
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
