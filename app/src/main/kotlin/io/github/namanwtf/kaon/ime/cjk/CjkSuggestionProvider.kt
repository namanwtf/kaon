package io.github.namanwtf.kaon.ime.cjk

import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.ReadyNotifier
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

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
 *
 * **Japanese and Chinese** ([Cjk.converts]): the word being typed is a reading (kana, or Pinyin letters), and what comes back is
 * its conversions ([Converter], [Candidate.covers] saying how much of the reading each replaces), from the language's
 * conversion dictionary ([conversions]: `ja.kconv` or `zh.kconv` of its pack). The dictionary is mapped on a background thread
 * when a field starts on such a layout (until then, and without the pack, Japanese is offered its kana as typed), and let go
 * when the keyboard is hidden or another layout is used. [inner] is never asked about these layouts.
 */
class CjkSuggestionProvider(
    private val inner: SuggestionProvider,
    private val conversions: (language: String) -> File? = { null },
    private val executorFactory: () -> ExecutorService = {
        Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-cjk").apply { isDaemon = true } }
    },
) : SuggestionProvider, ReadyNotifier {

    @Volatile
    private var readyListener: Runnable? = null

    override fun setReadyListener(listener: Runnable?) {
        readyListener = listener
        (inner as? ReadyNotifier)?.setReadyListener(listener)
    }

    /** The conversion dictionary held: its language and the converter over it (one at a time). */
    private class Held(val language: String, val converter: Converter?)

    @Volatile
    private var held: Held? = null
    @Volatile
    private var loading: String? = null
    private var executor: ExecutorService? = null
    private val lock = Any()

    private fun converter(language: String): Converter? {
        val h = held
        if (h != null && h.language == language) return h.converter
        load(language)
        return null
    }

    private fun load(language: String) {
        synchronized(lock) {
            if (loading == language || held?.language == language) return
            loading = language
            val ex = executor ?: executorFactory().also { executor = it }
            try {
                ex.execute {
                    val dict = conversions(language)?.let { ConversionDictionary.open(it) }
                    synchronized(lock) {
                        if (loading != language) return@execute // let go while it was read
                        loading = null
                        held = Held(language, dict?.let { Converter(it, language == "ja") })
                    }
                    if (dict != null) readyListener?.run()
                }
            } catch (_: RejectedExecutionException) {
                loading = null
            }
        }
    }

    private fun letGo() {
        synchronized(lock) {
            held = null
            loading = null
        }
    }

    private fun convert(request: SuggestionRequest, language: String): List<Candidate> {
        val typed = request.composing
        if (typed.isEmpty()) return emptyList()
        val japanese = language == "ja"
        // Japanese: the kana typed so far (a letter still waiting for its syllable is not converted); Chinese: the letters
        val reading = if (japanese) typed.takeWhile { !(it in 'a'..'z' || it == '\'') } else typed
        val conv = converter(language)
        if (reading.isEmpty() || (!japanese && !reading.all { it in 'a'..'z' })) return emptyList()
        val found = conv?.candidates(reading, request.maxResults).orEmpty()
        val out = ArrayList<Candidate>(found.size + 2)
        for (r in found) out += Candidate(r.text, CandidateKind.COMPLETION, covers = r.covers)
        if (japanese && out.isEmpty()) {
            out += Candidate(reading, CandidateKind.TYPED, covers = reading.length)
            out += Candidate(Romaji.katakana(reading), CandidateKind.COMPLETION, covers = reading.length)
        }
        return out
    }

    override fun suggest(request: SuggestionRequest): List<Candidate> {
        Cjk.conversionLanguage(request.languageId)?.let { return convert(request, it) }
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
        if (Cjk.converts(languageId)) null else if (!Cjk.isKorean(languageId)) word else if (Hangul.isHangulWord(word)) Hangul.keys(word) else null

    private fun storedPrevious(word: String?, languageId: String): String? =
        if (word == null || Cjk.converts(languageId)) null else if (!Cjk.isKorean(languageId)) word else if (Hangul.isHangulWord(word)) Hangul.keys(word) else null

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

    override fun onInputStarted(languageId: String, incognito: Boolean) {
        val language = Cjk.conversionLanguage(languageId)
        if (language != null) load(language) else if (held != null || loading != null) letGo()
        inner.onInputStarted(languageId, incognito)
    }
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
    override fun onHidden() {
        letGo() // mapped again (in the background, a few milliseconds) when a field starts on the layout
        inner.onHidden()
    }

    override fun release() {
        letGo()
        synchronized(lock) {
            executor?.shutdownNow()
            executor = null
        }
        inner.release()
    }
}
