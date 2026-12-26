package io.github.namanwtf.kaon.ime.cjk

import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.ReadyNotifier
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry

/**
 * The suggestions of the CJK layouts ([Cjk]) in front of the keyboard's own provider [inner]. Every other layout goes straight
 * to [inner], untouched (one comparison of the layout id per call).
 *
 * **Korean** ([Cjk.KOREAN]): the Korean dictionary (`ko.kdic`, in the Korean language pack) and the Korean learned words hold
 * each word as the keys it is typed with ([Hangul.keys]: 가방 as ㄱㅏㅂㅏㅇ), so a syllable half typed still finds its words
 * (갑 is ㄱㅏㅂ, the start of 가방 and of 갑자기). Here every word going to [inner] is turned into its keys and every word coming
 * back into syllables ([Hangul.compose]); a word with a letter that is not Hangul (Latin letters typed from the symbols) is
 * neither learned nor looked up as Korean. Nothing is corrected (a space keeps the word as typed: the strip only offers), the
 * taps are not used (a key changes the syllable before it, so a tap is no letter of its own), and nothing is mixed with
 * another language.
 */
class CjkSuggestionProvider(private val inner: SuggestionProvider) : SuggestionProvider, ReadyNotifier {

    override fun setReadyListener(listener: Runnable?) {
        (inner as? ReadyNotifier)?.setReadyListener(listener)
    }

    override fun suggest(request: SuggestionRequest): List<Candidate> {
        if (!Cjk.isKorean(request.languageId)) return inner.suggest(request)
        val keys = Hangul.keys(request.composing)
        val r = inner.suggest(
            request.copy(
                composing = keys,
                previousWords = request.previousWords.map { Hangul.keys(it) },
                allowAutoCorrect = false, taps = null, spatial = false, strongCorrection = false, mixLanguages = false,
                fixApostrophes = false, twinsBySentence = false, pairsBySentence = false, lightGrammar = false, pairsDeFr = false,
                adjacentWord = null, shorthand = false,
            ),
        )
        if (r.isEmpty()) return r
        val out = ArrayList<Candidate>(r.size)
        val seen = HashSet<String>()
        for (c in r) {
            val text = Hangul.compose(c.text)
            if (seen.add(text)) out += c.copy(text = text, autoCorrect = false)
        }
        return out
    }

    /** [word] as [inner] stores it on [languageId]: its keys on the Korean layout (null: a word not to learn there). */
    private fun stored(word: String, languageId: String): String? =
        if (!Cjk.isKorean(languageId)) word else if (Hangul.isHangulWord(word)) Hangul.keys(word) else null

    private fun storedPrevious(word: String?, languageId: String): String? =
        if (word == null || !Cjk.isKorean(languageId)) word else if (Hangul.isHangulWord(word)) Hangul.keys(word) else null

    override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
        val w = stored(word, languageId) ?: return
        inner.onWordCommitted(w, storedPrevious(previousWord, languageId), languageId)
    }

    override fun onAutoCorrectRejected(typed: String, corrected: String, languageId: String) {
        if (Cjk.isKorean(languageId)) return // nothing is corrected on the Korean layout
        inner.onAutoCorrectRejected(typed, corrected, languageId)
    }

    override fun onWordFixed(typed: String, meant: String, previousWord: String?, viaBar: Boolean, languageId: String, committed: Boolean) {
        val t = stored(typed, languageId) ?: return
        val m = stored(meant, languageId) ?: return
        inner.onWordFixed(t, m, storedPrevious(previousWord, languageId), viaBar, languageId, committed)
    }

    override fun onSuggestionPicked(word: String, previousWord: String?, languageId: String) {
        val w = stored(word, languageId) ?: return
        inner.onSuggestionPicked(w, storedPrevious(previousWord, languageId), languageId)
    }

    override fun onWordSwiped(word: String, languageId: String) {
        val w = stored(word, languageId) ?: return
        inner.onWordSwiped(w, languageId)
    }

    override fun onSwipeWordCommitted(word: String, previousWord: String?, languageId: String) {
        val w = stored(word, languageId) ?: return
        inner.onSwipeWordCommitted(w, storedPrevious(previousWord, languageId), languageId)
    }

    override fun onSwipeWordReplaced(swiped: String, previousWord: String?, languageId: String) {
        val w = stored(swiped, languageId) ?: return
        inner.onSwipeWordReplaced(w, storedPrevious(previousWord, languageId), languageId)
    }

    override fun swipeWords(words: List<String>, languageId: String): List<String> =
        if (Cjk.isLayout(languageId)) words else inner.swipeWords(words, languageId)

    override fun swipeApostrophes(words: List<String>, request: SuggestionRequest): List<String> =
        if (Cjk.isLayout(request.languageId)) words else inner.swipeApostrophes(words, request)

    override fun swipeTwins(words: List<String>, previous: String?, languageId: String): List<String> =
        if (Cjk.isLayout(languageId)) words else inner.swipeTwins(words, previous, languageId)

    override fun swipePairs(
        words: List<String>, previous: String?, languageId: String, sentence: List<String>, mix: Boolean, more: Boolean, glued: Boolean,
    ): List<String> = if (Cjk.isLayout(languageId)) words else inner.swipePairs(words, previous, languageId, sentence, mix, more, glued)

    override fun forgetWord(word: String, languageId: String): Boolean {
        val w = stored(word, languageId) ?: return false
        return inner.forgetWord(w, languageId)
    }

    override fun knowsWord(word: String, languageId: String): Boolean {
        val w = stored(word, languageId) ?: return false
        return inner.knowsWord(w, languageId)
    }

    override fun telexKeepsKeys(keys: String, word: String, languageId: String, previous: String?): Boolean =
        inner.telexKeepsKeys(keys, word, languageId, previous)

    override fun isOtherLanguageWord(word: String, previousWords: List<String>, languageId: String, finished: Boolean): Boolean =
        if (Cjk.isLayout(languageId)) false else inner.isOtherLanguageWord(word, previousWords, languageId, finished)

    override fun mixPartners(languageId: String): List<String> = if (Cjk.isLayout(languageId)) emptyList() else inner.mixPartners(languageId)

    override fun onInputStarted(languageId: String, incognito: Boolean) = inner.onInputStarted(languageId, incognito)
    override fun onEnabledLanguages(languageIds: List<String>) = inner.onEnabledLanguages(languageIds)
    override fun onCarefulCorrection(on: Boolean) = inner.onCarefulCorrection(on)
    override fun onWordsWanted(wanted: Boolean) = inner.onWordsWanted(wanted)
    override fun onLearnNames(on: Boolean) = inner.onLearnNames(on)
    override fun onLearnTouch(on: Boolean) = inner.onLearnTouch(on)
    override fun onNextWordData(on: Boolean) = inner.onNextWordData(on)
    override fun currentLanguage(): String? = inner.currentLanguage()
    override fun onMixLanguages(on: Boolean) = inner.onMixLanguages(on)
    override fun onLetterKeys(geometry: LetterKeyGeometry) = inner.onLetterKeys(geometry)
    override fun onLoadDone() = inner.onLoadDone()
    override fun onHidden() = inner.onHidden()
    override fun release() = inner.release()
}
