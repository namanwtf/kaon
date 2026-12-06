package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KeyCentre
import io.github.namanwtf.kaon.prediction.KeyNeighbours
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.SuggestionKind
import io.github.namanwtf.kaon.prediction.UserDictionary
import io.github.namanwtf.kaon.prediction.neighbours
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * The keyboard's suggestions from the `:prediction` engine.
 *
 *  - The dictionary of the language being typed is read lazily from the APK ([KdicDictionaries] keeps only that one) and
 *    freed by [release] when the keyboard is hidden. [onInputStarted] and [onLetterKeys] start loading on a background
 *    thread, so the first keystroke rarely waits; if it does, [suggest] loads it itself (a few milliseconds).
 *  - Which keys sit next to each other comes from the layout geometry the keyboard view publishes ([onLetterKeys]), so a
 *    slip to an adjacent key is a cheap correction on any layout, not only QWERTY.
 *  - Auto-correct is flagged only when the request allows it (the user's setting and the field type), and the engine's own
 *    confident-only rule decides whether a correction exists at all.
 *  - What the user types is learned into a [UserDictionaryStore] (words, picked suggestions, word pairs), but never when
 *    [UserDictionaryStore.learningEnabled] is off: incognito fields, password fields, apps that ask for no personalised
 *    learning, and the "never learn" setting. [InputLogic] already withholds the learning calls there; the flag makes it
 *    hold even if a call slips through.
 *  - French, Italian and Catalan elision ("l'h" -> "l'homme") is handled by [Elision].
 *
 * The strip shows the typed word first (tap it to keep or learn it), then the suggestions, best first.
 */
class KdicSuggestionProvider(
    private val dictionaries: KdicDictionaries,
    private val store: UserDictionaryStore,
    /**
     * True (tests, tools): a question that finds nothing loaded reads the dictionary and the learned words itself, on the
     * calling thread. False (the keyboard): [suggest] never reads a file; until the background load is done it answers with
     * the typed word only and calls the [ReadyNotifier] listener when it can do better.
     */
    private val loadOnCaller: Boolean = true,
    private val executorFactory: () -> ExecutorService = {
        Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-dict").apply { isDaemon = true } }
    },
) : SuggestionProvider, ReadyNotifier {

    private class Active(
        val language: String,
        val dictionary: KdicDictionary,
        val keys: KeyNeighbours,
        val engine: PredictionEngine,
    )

    @Volatile
    private var active: Active? = null

    /** Counts [release] calls; guarded by [stateLock] when it changes. Work that started before a release does not publish. */
    @Volatile
    private var generation = 0

    /** Held for a few instructions (never across a read), so [release] on the main thread does not wait for a load. */
    private val stateLock = Any()

    @Volatile
    private var keys: KeyNeighbours = KeyNeighbours.NONE

    @Volatile
    private var readyListener: Runnable? = null

    /** The layout whose load is queued or running, so that a burst of questions queues it once. */
    @Volatile
    private var loading: String? = null

    override fun setReadyListener(listener: Runnable?) {
        readyListener = listener
    }

    @Volatile
    private var keysLanguage: String = ""
    private var keysLayoutId: String = ""
    private var keysLetters: String = ""
    private var executor: ExecutorService? = null

    // ---- suggestions ----

    override fun suggest(request: SuggestionRequest): List<Candidate> {
        store.learningEnabled = !request.incognito
        val a = if (loadOnCaller) ensure(request.languageId) else readyOrLoad(request.languageId)
        val typed = request.composing
        val max = request.maxResults
        if (a == null) return if (typed.isEmpty() || max < 1) emptyList() else listOf(Candidate(typed, CandidateKind.TYPED))

        val previous = request.previousWords.lastOrNull()
            ?.let { Elision.content(it, a.language) }?.takeIf { it.isNotEmpty() }
        if (typed.isEmpty()) {
            return a.engine.nextWords(previous, max).map { Candidate(it.text, CandidateKind.NEXT_WORD) }
        }
        if (typed.any { it.isDigit() }) return emptyList()

        val parts = Elision.split(typed, a.language)
        val head = parts?.head.orEmpty()
        val word = parts?.tail ?: typed
        if (word.isEmpty()) return emptyList() // "l'" : nothing to complete yet

        val prediction = a.engine.predict(word, previous, max, atSentenceStart = request.previousWords.isEmpty())
        val auto = prediction.autoCorrect?.takeIf { request.allowAutoCorrect }
        val out = ArrayList<Candidate>(max)
        if (max >= 2) out += Candidate(typed, CandidateKind.TYPED)
        for (s in prediction.suggestions) {
            if (out.size >= max) break
            val kind = if (s.kind == SuggestionKind.CORRECTION) CandidateKind.CORRECTION else CandidateKind.COMPLETION
            out += Candidate(head + s.text, kind, autoCorrect = auto != null && s.text == auto.text)
        }
        return out
    }

    // ---- learning ----

    override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
        if (!store.learningEnabled) return
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return
        val w = learnable(word, lang, dict)
        if (w.isEmpty()) return
        val user = store.dictionary(lang)
        user.learnTypedWord(w, known(dict, w))
        // pairs are kept only when both words are real words (dictionary or already learned) and were seen twice
        val prev = previousWord?.let { learnable(it, lang, dict) }.orEmpty()
        if (previousWord != null && previousWord.isNotEmpty() && prev.isEmpty() && Elision.content(previousWord, lang).isNotEmpty()) return // a cut word: no pair
        user.learnBigram(prev, w, previousKnown = prev.isNotEmpty() && known(dict, prev), nextKnown = known(dict, w))
        store.changed(lang)
    }

    override fun onSuggestionPicked(word: String, previousWord: String?, languageId: String) {
        if (!store.learningEnabled) return
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return
        val w = learnable(word, lang, dict)
        if (w.isEmpty()) return
        store.dictionary(lang).learnPick(w, known(dict, w))
        store.changed(lang)
    }

    override fun onAutoCorrectRejected(typed: String, corrected: String, languageId: String) {
        if (!store.learningEnabled) return
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return
        val w = learnable(typed, lang, dict)
        if (w.isEmpty()) return
        // the user undid the correction: that spelling is what they want, so it counts as chosen
        store.dictionary(lang).learnPick(w, known(dict, w))
        store.changed(lang)
    }

    /**
     * The part of [word] worth learning: without the elided head ("l'homme" -> "homme"), with the straight apostrophe (the
     * dictionaries spell "don't" that way, so "don\u2019t" is the same word), and without a closing apostrophe or middle dot,
     * which is a quote or a plural possessive ("teachers'", "'yes'"), not part of the word. When [dict] is given and the word
     * had such an ending, what is left is only worth learning if it is a word of the dictionary: the ending of an unknown word
     * may be a cut (Italian "po'" for "poco"), and a shortened form must not be stored as a word of its own. Empty means
     * nothing to learn.
     */
    private fun learnable(word: String, lang: String, dict: KdicDictionary? = null): String {
        val content = Elision.content(word, lang).replace('\u2019', '\'')
        val stripped = content.trimEnd('\'', '\u00b7')
        if (dict != null && stripped.length != content.length && !known(dict, stripped)) return ""
        return stripped
    }

    override fun forgetWord(word: String, languageId: String): Boolean {
        val lang = KdicDictionaries.languageOf(languageId)
        val w = learnable(word, lang)
        if (w.isEmpty()) return false
        val user = store.dictionary(lang)
        // only what the user taught the keyboard: a word of the dictionary (and its pairs) is not theirs to wipe by a slow tap
        if (!user.isLearnedWord(w)) return false
        val forgotten = user.forget(w)
        if (forgotten) store.changed(lang)
        return forgotten
    }

    private fun known(dict: KdicDictionary, word: String) = dict.contains(word.replace('\u2019', '\'').lowercase(dict.locale))

    // ---- lifecycle ----

    override fun onInputStarted(languageId: String, incognito: Boolean) {
        store.learningEnabled = !incognito
        store.activeLanguage = KdicDictionaries.languageOf(languageId)
        preload(languageId)
    }

    override fun onLetterKeys(geometry: LetterKeyGeometry) {
        val letters = StringBuilder()
        val centres = ArrayList<KeyCentre>()
        val chars = ArrayList<Char>()
        for (i in geometry.letters.indices) {
            val s = geometry.letters[i]
            if (s.length != 1 || !s[0].isLetter() || i >= geometry.left.size) continue
            chars += s[0].lowercaseChar()
            letters.append(s[0])
            centres += KeyCentre((geometry.left[i] + geometry.right[i]) * 0.5f, (geometry.top[i] + geometry.bottom[i]) * 0.5f)
        }
        if (chars.size < MIN_KEYS) return // a pad or a symbols page: keep the neighbours of the letters page
        val sig = letters.toString()
        if (geometry.layoutId != keysLayoutId || sig != keysLetters) {
            keysLayoutId = geometry.layoutId
            keysLetters = sig
            keys = neighbours(chars, centres)
            keysLanguage = KdicDictionaries.languageOf(geometry.layoutId)
        }
        preload(geometry.layoutId)
    }

    override fun onHidden() {
        // what was learned is written in the background; the dictionary and the learned words stay in memory for the next
        // time the keyboard is shown, which is then instant (the service calls release() when the system is short of memory)
        store.saveInBackground()
    }

    override fun release() {
        val ex: ExecutorService?
        synchronized(stateLock) {
            generation++
            active = null
            loading = null
            ex = executor
            executor = null
        }
        ex?.shutdown() // a queued load still runs, sees the new generation and does nothing
        dictionaries.release()
        store.release()
    }

    private fun preload(layoutId: String) {
        if (!dictionaries.isAvailable(layoutId)) return
        if (!loadOnCaller && ready(layoutId) != null) return // nothing to do: the next question is answered at once
        val queued = KdicDictionaries.languageOf(layoutId)
        val gen: Int
        val ex: ExecutorService
        synchronized(stateLock) {
            if (loading == queued) return
            loading = queued
            gen = generation
            ex = executor ?: executorFactory().also { executor = it }
        }
        try {
            ex.execute {
                try {
                    if (gen != generation) return@execute // released since it was queued: nothing to load for nobody
                    val had = ready(layoutId)
                    val a = ensure(layoutId)
                    if (a != null && a !== had && gen == generation) readyListener?.run()
                } catch (_: Throwable) {
                    // the first suggest() will try again
                } finally {
                    synchronized(stateLock) { if (gen == generation && loading == queued) loading = null }
                }
            }
        } catch (_: RejectedExecutionException) {
            // shut down by release(): the next input starts a fresh one
            synchronized(stateLock) {
                if (gen == generation) {
                    executor = null
                    loading = null
                }
            }
        }
    }

    /** The engine for [layoutId]'s language if it is built and current: a few volatile reads, no file, no waiting. */
    private fun ready(layoutId: String): Active? {
        val lang = KdicDictionaries.languageOf(layoutId)
        val nb = if (keysLanguage == lang) keys else KeyNeighbours.NONE
        val a = active
        return if (a != null && a.language == lang && a.keys === nb && dictionaries.peek(layoutId) === a.dictionary) a else null
    }

    /** [ready], and if it is not, the load is started in the background (unless it is known to be impossible). */
    private fun readyOrLoad(layoutId: String): Active? {
        ready(layoutId)?.let { return it }
        // a language without a dictionary, or with a damaged file, stays without: nothing to wait for
        if (!(dictionaries.isLoaded(layoutId) && dictionaries.peek(layoutId) == null)) preload(layoutId)
        return null
    }

    /** The engine for [layoutId]'s language, built (and the dictionary and user data loaded) on first use. */
    private fun ensure(layoutId: String): Active? {
        ready(layoutId)?.let { return it }
        val lang = KdicDictionaries.languageOf(layoutId)
        val nb = if (keysLanguage == lang) keys else KeyNeighbours.NONE
        synchronized(this) {
            val gen = generation
            val dict = dictionaries.get(layoutId) ?: return null
            val user: UserDictionary = store.dictionary(lang)
            val built = Active(lang, dict, nb, PredictionEngine(listOf(dict), user, nb))
            // released while this was loading: the answer is still right for the caller, but nothing may keep the dictionary
            synchronized(stateLock) { if (gen == generation) active = built }
            return built
        }
    }

    private companion object {
        /** Fewer letter keys than this is not a letters page. */
        const val MIN_KEYS = 10
    }
}
