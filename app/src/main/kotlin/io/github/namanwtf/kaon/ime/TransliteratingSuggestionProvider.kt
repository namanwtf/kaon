package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.prediction.translit.Transliterator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * The suggestions of "Hindi (Latin to Devanagari)" and the other layouts that type Latin letters and write an Indian script
 * ([Transliteration]) in front of the keyboard's own provider [inner]. Every other layout goes straight to [inner], untouched.
 * What follows says Devanagari and Hindi; on `bn_translit_qwerty` it is Bengali and its script, and so on (the layout's
 * language, [Transliteration.language]).
 *
 * On a transliterating layout:
 *  - a word being typed in Latin letters gets its Devanagari words ([Transliterator]: the table, so the common spelling wins,
 *    and the rules for a word the table lacks), the Latin word as typed first on the strip, so English words and names can still
 *    be written; the best Devanagari word is the one a space writes (when the request allows it: the user's "Space writes the
 *    Devanagari word" and the field, see [InputLogic]);
 *  - between words, and for a word in Devanagari being edited, [inner] answers in Devanagari Hindi (`hi`, the layout's
 *    dictionary language): its next words and completions;
 *  - learning follows the rules of [inner]: only Devanagari words are passed on to be learned (a word left in Latin letters
 *    is not a Hindi word and is never stored with the Hindi words), nothing in incognito, password or no-suggestion fields
 *    ([UserDictionaryStore.learningEnabled]), unknown words only once seen twice or picked, and a word removed with a long press
 *    goes through [inner] as on any layout. A space's Devanagari word the user undid with backspace is remembered as an undone
 *    correction (with "Careful auto-correct" or "Learn from your corrections" on, as on the other layouts), so that Latin word
 *    keeps its Latin letters next time;
 *  - what the user picked before comes first: a picked word's boost and a learned word's weight are added to the table's.
 *
 * The table is read on a background thread when a field starts on the layout ([TranslitTables]); until it is in, the rules
 * alone offer words but a space writes none of them (it would write a rules spelling where the table has the usual one: "kuch"
 * कुच, "nahi" नही); the keyboard is told when it is in, through the [ReadyNotifier] listener. Without a table at all (missing
 * or damaged) the rules' word is written. With [loadOnCaller] (tests, tools) it is read on the calling thread. The table is
 * freed when another layout is used ([TranslitTables.use]).
 */
class TransliteratingSuggestionProvider(
    private val inner: SuggestionProvider,
    private val store: UserDictionaryStore,
    private val tables: TranslitTables,
    private val loadOnCaller: Boolean = true,
    private val executorFactory: () -> ExecutorService = {
        Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-translit").apply { isDaemon = true } }
    },
) : SuggestionProvider, ReadyNotifier {

    @Volatile
    private var readyListener: Runnable? = null
    private var executor: ExecutorService? = null

    @Volatile
    private var loading = false

    /** The request's "Careful auto-correct" and "Learn from your corrections", as the last request on the layout said. */
    @Volatile
    private var careful = false

    @Volatile
    private var learnFixes = false

    /** The Latin word last offered with a Devanagari word a space would write, and that word: a tap on the Latin word keeps it. */
    @Volatile
    private var lastOffer: Pair<String, String>? = null

    override fun setReadyListener(listener: Runnable?) {
        readyListener = listener
        (inner as? ReadyNotifier)?.setReadyListener(listener)
    }

    private fun translit(languageId: String) = Transliteration.language(languageId) != null

    /** True if [word] is in the script of the transliterating layout [languageId]. */
    private fun native(word: String, languageId: String) = Transliteration.isNative(word, Transliteration.language(languageId) ?: Transliteration.HINDI)

    // ---- suggestions ----

    override fun suggest(request: SuggestionRequest): List<Candidate> {
        val lang = Transliteration.language(request.languageId)
        if (lang == null) {
            tables.use(null) // another layout: the table is not kept (cheap when it is not held)
            lastOffer = null
            return inner.suggest(request)
        }
        tables.use(lang)
        lastOffer = null
        careful = request.careful
        learnFixes = request.learnCorrections
        val typed = request.composing
        // between words, and a Devanagari word being edited: Hindi as the dictionary has it (the taps are on Latin keys, and a
        // Devanagari word is not corrected by Latin key positions)
        if (typed.isEmpty()) return inner.suggest(request.copy(taps = null, spatial = false))
        if (!Transliteration.isLatinWord(typed)) {
            return inner.suggest(request.copy(taps = null, spatial = false, allowAutoCorrect = false, mixLanguages = false))
        }
        // [inner] keeps its per-request state (the learning switch of the field, words waiting for a load) in step
        inner.suggest(request.copy(composing = "", maxResults = 0, taps = null, spatial = false))
        val max = request.maxResults
        if (max < 1) return emptyList()
        val table = if (loadOnCaller) tables.get(lang) else tables.peek(lang).also { if (it == null) preload(lang) }
        val r = Transliterator(table, tables.rules(lang)).choices(typed, if (max >= 2) max - 1 else max) { userScore(it, lang) }
        val out = ArrayList<Candidate>(max)
        if (max >= 2) out += Candidate(typed, CandidateKind.TYPED)
        val lower = typed.lowercase(java.util.Locale.ROOT)
        // a space writes the best word only when it can be trusted: not the rules' guess while the table is still loading, nor
        // for one letter ("k" for ok), and not a word the user took back for this Latin word before
        val tableLoading = table == null && tables.isAvailable(lang)
        val auto = r.best?.takeIf {
            request.allowAutoCorrect && !tableLoading && (r.bestFromTable || typed.length >= MIN_RULES_SPACE) &&
                !(remembersUndone(request) && learned(lang).isReverted(lower, it))
        }
        if (auto != null) lastOffer = typed to auto
        for (w in r.ranked) {
            if (out.size >= max) break
            out += Candidate(w, CandidateKind.CORRECTION, autoCorrect = w == auto)
        }
        return out
    }

    private fun remembersUndone(request: SuggestionRequest) = request.careful || request.learnCorrections

    /**
     * The learned words of [lang], the language of the request or callback at hand (never a field another layout may have
     * changed meanwhile, so a layout switch cannot learn into the wrong store). The main thread: never reads a file.
     */
    private fun learned(lang: String) = store.dictionaryNow(lang)

    /** What the user's learning adds to [word] (Zipf): a picked word's boost, or a learned word's own weight. */
    private fun userScore(word: String, lang: String): Float {
        val u = learned(lang)
        val boost = u.boostFor(word)
        if (boost > 0f) return boost
        if (!u.isLearnedWord(word)) return 0f
        return u.completions(word, 4).firstOrNull { it.word == word }?.zipf ?: 0f
    }

    /** [words] of a swipe (Latin spellings) as the layout writes them: the best Devanagari word first, then the Latin swiped, then the others. */
    override fun swipeWords(words: List<String>, languageId: String): List<String> {
        val lang = Transliteration.language(languageId)
        if (lang == null || words.isEmpty()) return inner.swipeWords(words, languageId)
        val table = tables.peek(lang) ?: return words
        val t = Transliterator(table, tables.rules(lang))
        val out = LinkedHashSet<String>()
        val first = t.choices(words[0], 2) { userScore(it, lang) }
        first.best?.let { out += it }
        out += words[0]
        for (w in words.drop(1)) t.choices(w, 1) { userScore(it, lang) }.best?.let { out += it }
        out.addAll(first.ranked)
        return out.toList()
    }

    /** The apostrophe rules are for English and Hinglish: this layout's swiped words are left as they are. */
    override fun swipeApostrophes(words: List<String>, request: SuggestionRequest): List<String> =
        if (translit(request.languageId)) words else inner.swipeApostrophes(words, request)

    /** "its" or "it's" is for English: this layout's swiped words are left as they are. */
    override fun swipeTwins(words: List<String>, previous: String?, languageId: String): List<String> =
        if (translit(languageId)) words else inner.swipeTwins(words, previous, languageId)

    override fun swipePairs(
        words: List<String>, previous: String?, languageId: String, sentence: List<String>, mix: Boolean, more: Boolean, glued: Boolean,
    ): List<String> = if (translit(languageId)) words else inner.swipePairs(words, previous, languageId, sentence, mix, more, glued)

    private fun preload(lang: String) {
        if (tables.peek(lang) != null || loading) return
        loading = true
        val ex = executor ?: executorFactory().also { executor = it }
        try {
            ex.execute {
                try {
                    if (tables.get(lang) != null) readyListener?.run()
                } finally {
                    loading = false
                }
            }
        } catch (_: RejectedExecutionException) {
            loading = false
        }
    }

    // ---- learning: only Devanagari words reach the Hindi words ----

    override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
        if (translit(languageId) && !native(word, languageId)) return
        inner.onWordCommitted(word, previousWord, languageId)
    }

    override fun onSuggestionPicked(word: String, previousWord: String?, languageId: String) {
        if (translit(languageId) && !native(word, languageId)) {
            // the Latin word tapped where a space would have written a Devanagari one: kept, as a backspace after the space
            // keeps it ([onAutoCorrectRejected])
            val offer = lastOffer
            lastOffer = null
            if (offer != null && offer.first == word) keepLatin(word, offer.second, languageId)
            return
        }
        inner.onSuggestionPicked(word, previousWord, languageId)
    }

    override fun onAutoCorrectRejected(typed: String, corrected: String, languageId: String) {
        if (!translit(languageId)) return inner.onAutoCorrectRejected(typed, corrected, languageId)
        // the Latin word is what the user wants here: that space's Devanagari word is not written for it again (and the Latin
        // word is not a Hindi word to learn)
        if (!Transliteration.isLatinWord(typed) || !native(corrected, languageId)) return
        if (!store.learningEnabled) return
        // the Devanagari word was counted when the space wrote it: that was no use of it (a rules word such as कओन is never
        // learned from a space the user took back), whatever the switches say
        val lang = Transliteration.language(languageId) ?: return
        if (learned(lang).retractSighting(corrected, name = false)) store.changed(lang)
        keepLatin(typed, corrected, languageId)
    }

    /** [latin] is to stay Latin where [devanagari] was offered: remembered as an undone correction, with the switches that say so. */
    private fun keepLatin(latin: String, devanagari: String, languageId: String) {
        if (!store.learningEnabled || !(careful || learnFixes)) return
        val lang = Transliteration.language(languageId) ?: return
        learned(lang).rememberReverted(latin.lowercase(java.util.Locale.ROOT), devanagari)
        store.changed(lang)
    }

    override fun onWordFixed(typed: String, meant: String, previousWord: String?, viaBar: Boolean, languageId: String, committed: Boolean) {
        // picking a Devanagari word for a Latin one is the layout at work, not a typo fixed: only a fix within Devanagari counts
        if (translit(languageId) && !(native(typed, languageId) && native(meant, languageId))) return
        inner.onWordFixed(typed, meant, previousWord, viaBar, languageId, committed)
    }

    override fun onWordSwiped(word: String, languageId: String) {
        if (translit(languageId) && !native(word, languageId)) return
        inner.onWordSwiped(word, languageId)
    }

    override fun onSwipeWordCommitted(word: String, previousWord: String?, languageId: String) {
        if (translit(languageId) && !native(word, languageId)) return
        inner.onSwipeWordCommitted(word, previousWord, languageId)
    }

    override fun onSwipeWordReplaced(swiped: String, previousWord: String?, languageId: String) =
        inner.onSwipeWordReplaced(swiped, previousWord, languageId)

    override fun forgetWord(word: String, languageId: String): Boolean = inner.forgetWord(word, languageId)

    override fun knowsWord(word: String, languageId: String): Boolean {
        val lang = Transliteration.language(languageId)
        if (lang != null && Transliteration.isLatinWord(word)) return tables.peek(lang)?.contains(word) == true
        return inner.knowsWord(word, languageId)
    }

    override fun telexKeepsKeys(keys: String, word: String, languageId: String, previous: String?): Boolean =
        inner.telexKeepsKeys(keys, word, languageId, previous)

    // ---- everything else is [inner]'s ----

    override fun onInputStarted(languageId: String, incognito: Boolean) {
        inner.onInputStarted(languageId, incognito)
        lastOffer = null
        val lang = Transliteration.language(languageId)
        if (lang != null) {
            tables.use(lang)
            if (loadOnCaller) tables.get(lang) else preload(lang)
        } else {
            tables.use(null) // another layout: the table is freed (read again when the layout comes back)
        }
    }

    override fun onEnabledLanguages(languageIds: List<String>) = inner.onEnabledLanguages(languageIds)
    override fun onCarefulCorrection(on: Boolean) = inner.onCarefulCorrection(on)
    override fun onWordsWanted(wanted: Boolean) = inner.onWordsWanted(wanted)
    override fun onLearnNames(on: Boolean) = inner.onLearnNames(on)
    override fun onLearnTouch(on: Boolean) = inner.onLearnTouch(on)
    override fun onNextWordData(on: Boolean) = inner.onNextWordData(on)
    override fun currentLanguage(): String? = inner.currentLanguage()

    override fun isOtherLanguageWord(word: String, previousWords: List<String>, languageId: String, finished: Boolean): Boolean =
        inner.isOtherLanguageWord(word, previousWords, languageId, finished)

    override fun mixPartners(languageId: String): List<String> = inner.mixPartners(languageId)
    override fun onMixLanguages(on: Boolean) = inner.onMixLanguages(on)
    override fun onLetterKeys(geometry: LetterKeyGeometry) = inner.onLetterKeys(geometry)
    override fun onLoadDone() = inner.onLoadDone()
    override fun onHidden() = inner.onHidden()

    override fun release() {
        inner.release()
        lastOffer = null
        tables.release() // never waits for a read in progress: that read keeps nothing
        executor?.shutdownNow()
        executor = null
        loading = false
    }

    private companion object {
        /** A word of fewer letters that only the rules wrote is offered but not written by a space ("k" is chat for ok). */
        const val MIN_RULES_SPACE = 2
    }
}
