package io.github.namanwtf.kaon.ime.cjk

import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.ReadyNotifier
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.UserDictionaryStore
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
 * when the keyboard is hidden or another layout is used. [inner] is never asked about these layouts. Traditional Chinese
 * ([Cjk.CHINESE_TRADITIONAL]) maps OpenCC's table (`zh-hant.kconv`, [Variant]) next to the Chinese dictionary.
 *
 * **What the user picks** ([onConversionTaken]) is kept in [learned], the keyboard's learned words (encrypted, Settings, Learned
 * words, [Cjk.learnedLanguage]), as one word per reading ("かんじ·漢字", [Cjk.learnedKey]): the last word picked for a reading
 * comes first for it from then on, and costs less in a longer reading. A tap on a word other than the first learns it; a space
 * (or a tap on the first) only keeps a learned one fresh. Never in incognito, password or no-learning fields
 * ([UserDictionaryStore.learningEnabled]); with "Learn the words you convert" off the keyboard reports no pick and asks without
 * them ([SuggestionRequest.conversionsLearned]).
 */
class CjkSuggestionProvider(
    private val inner: SuggestionProvider,
    private val conversions: (name: String) -> File? = { null },
    private val learned: UserDictionaryStore? = null,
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

    /** The conversion dictionary held: its layout's [key] ("ja", "zh", "zh-hant") and the converter over it (one at a time). */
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
                    // Traditional Chinese: the Chinese dictionary, and the table that writes its words in Traditional characters
                    val traditional = language == TRADITIONAL
                    val dict = conversions(if (traditional) "zh" else language)?.let { ConversionDictionary.open(it) }
                    val table = if (traditional && dict != null) conversions(TRADITIONAL)?.let { ConversionDictionary.open(it) } else null
                    val ok = dict != null && (!traditional || table != null)
                    synchronized(lock) {
                        if (loading != language) return@execute // let go while it was read
                        loading = null
                        held = Held(language, if (ok) Converter(dict!!, language == "ja", table) else null)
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
        learnedHeld = null
    }

    private fun convert(request: SuggestionRequest, language: String): List<Candidate> {
        val typed = request.composing
        if (typed.isEmpty()) return emptyList()
        val japanese = language == "ja"
        // Japanese: the kana typed so far (a letter still waiting for its syllable is not converted); Chinese: the letters
        val reading = if (japanese) typed.takeWhile { !(it in 'a'..'z' || it == '\'') } else typed
        val conv = converter(heldKey(request.languageId))
        if (reading.isEmpty() || (!japanese && !Cjk.isPinyinReading(reading))) return emptyList()
        val learnedNow = if (request.conversionsLearned) learnedFor(request.languageId) else emptyMap()
        val found = conv?.candidates(reading, request.maxResults, learnedNow, japanese || request.conversionShortcuts).orEmpty()
        val out = ArrayList<Candidate>(found.size + 2)
        for (r in found) out += Candidate(r.text, CandidateKind.COMPLETION, covers = r.covers)
        if (japanese && out.isEmpty()) {
            out += Candidate(reading, CandidateKind.TYPED, covers = reading.length)
            out += Candidate(Romaji.katakana(reading), CandidateKind.COMPLETION, covers = reading.length)
        }
        return out
    }

    /** The conversion dictionary a converting layout holds: "ja", "zh", or [TRADITIONAL] (the Chinese one and its table). */
    private fun heldKey(languageId: String): String =
        if (Cjk.traditional(languageId)) TRADITIONAL else Cjk.conversionLanguage(languageId) ?: ""

    /** The learned conversions held in memory, by reading, for one learned-word language at one state of it. */
    private class Learned(val language: String, val version: Long, val dictionary: Any, val byReading: Map<String, String>)

    @Volatile
    private var learnedHeld: Learned? = null

    /**
     * The conversions the user picked on [languageId]'s layout, reading to word: built again only when the learned words of
     * that language changed ([io.github.namanwtf.kaon.prediction.UserDictionary.wordsVersion]); empty without any.
     */
    private fun learnedFor(languageId: String): Map<String, String> {
        val store = learned ?: return emptyMap()
        val language = Cjk.learnedLanguage(languageId) ?: return emptyMap()
        val d = store.dictionaryNow(language) // never reads a file on this thread: one not read yet is merged in when it is
        val version = d.wordsVersion
        learnedHeld?.let { if (it.language == language && it.version == version && it.dictionary === d) return it.byReading }
        val map = HashMap<String, String>()
        for (w in d.learnedWordFrequencies()) { // strongest first: the first word of a reading is its own
            val (reading, text) = Cjk.learnedParts(w.word) ?: continue
            if (reading !in map) map[reading] = text
        }
        learnedHeld = Learned(language, version, d, map)
        return map
    }

    override fun onConversionTaken(reading: String, text: String, first: Boolean, languageId: String) {
        val store = learned ?: return
        val language = Cjk.learnedLanguage(languageId) ?: return
        if (!store.learningEnabled) return
        val key = Cjk.learnedKey(reading, text) ?: return
        val d = store.dictionaryNow(language)
        // what a space takes (the first) is only kept fresh when it is a learned one: nothing new is learned without a choice
        if (first && !d.isLearnedWord(key)) return
        d.learnPick(key, inDictionary = false)
        if (!d.isLearnedWord(key)) return
        store.changed(language)
        // one word per reading: the last one picked
        for (other in d.completions(reading + Cjk.JOIN, MAX_PER_READING)) {
            if (other.word != key && Cjk.learnedParts(other.word)?.first == reading) store.forgetLearnedWord(language, other.word, now = true)
        }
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
        if (Cjk.converts(languageId)) load(heldKey(languageId)) else if (held != null || loading != null) letGo()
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

    private companion object {
        /** The held dictionary of Traditional Chinese, and the name of its table in the pack (`zh-hant.kconv`). */
        const val TRADITIONAL = "zh-hant"
        const val MAX_PER_READING = 8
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
