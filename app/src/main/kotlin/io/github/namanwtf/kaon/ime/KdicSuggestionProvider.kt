package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KeyCentre
import io.github.namanwtf.kaon.prediction.KeyNeighbours
import io.github.namanwtf.kaon.prediction.PredictionConfig
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.SessionBoost
import io.github.namanwtf.kaon.prediction.Shorthand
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
 *  - Words the user typed lately get a small ranking boost that is kept in memory only ([SessionBoost]), and an auto-correction
 *    the user undid and kept their spelling against is remembered with the learned words and not made again.
 *  - The dictionaries of the user's other enabled languages (same writing system) only say that a typed word is a real word
 *    there, so it is not "corrected" into the current language (see `docs/MULTILANGUAGE.md`).
 *  - With "Next-word suggestions from the new language data" off ([onNextWordData]) the engine of a language that got its
 *    word pairs after 0.1.15 is built on its dictionary without them ([KdicDictionary.withoutPairs]), and Hinglish's on its
 *    dictionary with the pairs of 0.1.16 ([KdicDictionaries.olderPairs]): the dictionaries of 0.1.16, so the words between
 *    words and the ranking are those of 0.1.16 ([KdicDictionaries.forNextWordData]).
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
    /** The engine's tuning; the default is what ships (the bench's tuning runs try others). */
    private val config: PredictionConfig = PredictionConfig(),
    private val executorFactory: () -> ExecutorService = {
        Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-dict").apply { isDaemon = true } }
    },
) : SuggestionProvider, ReadyNotifier {

    private class Active(
        val language: String,
        /** The dictionary as [KdicDictionaries] holds it, to tell whether it is still the one in use. */
        val source: KdicDictionary,
        /** Whether [dictionary] has the word pairs and sentence starters of [source] ([KdicDictionaries.usesNewPairs]). */
        val pairs: Boolean,
        /** The dictionary the engines read: [source], or [source] without its word pairs or with those of 0.1.16. */
        val dictionary: KdicDictionary,
        val keys: KeyNeighbours,
        val engine: PredictionEngine,
        /** The other languages this engine was built for (their codes joined), whether or not each could be loaded. */
        val othersSig: String,
        val user: UserDictionary,
        val config: PredictionConfig,
        /** The other enabled languages' dictionaries this engine was built with (see [OthersPlan]). */
        val others: List<KdicDictionary>,
    ) {
        /**
         * The engine of 0.1.5: no guards, no memory of undone corrections, no recent-word boost, no other languages. Used while
         * the user's "Careful auto-correct" setting is off. Built on first use (it shares the dictionary and the learned words).
         * The other languages' dictionaries, held only while spatial auto-correct is on, only stop a correction its taps make
         * sure from changing a word of one of them.
         */
        val plain: PredictionEngine by lazy {
            PredictionEngine(listOf(dictionary), user, keys, config.copy(slipGuards = false, honourReverted = false), spatialGuards = others)
        }
    }

    /**
     * The "Careful auto-correct" setting as last told ([onCarefulCorrection], and every request): off (the default) is the
     * behaviour of 0.1.5, with no other-language dictionary read and no recent-word counting.
     */
    @Volatile
    private var careful = false

    /** "Use where you tap to correct words" as the last request said: on, the other enabled languages are held too. */
    @Volatile
    private var spatial = false

    /** Words typed lately, in memory only. */
    private val session = SessionBoost()

    /** "Learn from your corrections" as the last request said (off, as until told, is 0.1.10). */
    @Volatile
    private var learnFixes = false

    /**
     * The user's own correction the bar last offered to make by itself: the typed word (lower case) and the word it becomes.
     * When that word is committed, the pair was used ([UserDictionary.usedCorrection]). Keyboard thread only.
     */
    private var ownAuto: Pair<String, String>? = null

    /**
     * What the last swiped word changed in what is learned, until another word is committed, the field changes, the keyboard
     * hides, learning is switched off or learned data is forgotten or cleared (it holds the word and the word before it).
     */
    private class SwipeReceipt(val lang: String, val word: String, val receipt: UserDictionary.Receipt)
    @Volatile
    private var swipeReceipt: SwipeReceipt? = null

    init {
        // "Clear learned words" and removing a word also empty what is only kept in memory
        store.addClearListener(object : UserDictionaryStore.ClearListener {
            override fun onForgotten(word: String) {
                swipeReceipt = null
                session.forget(word.lowercase())
            }

            override fun onClearedAll() {
                swipeReceipt = null
                session.clear()
            }
        })
    }

    /** The languages of the layouts the user switched on, as dictionary codes, in the user's order. */
    @Volatile
    private var enabled: List<String> = emptyList()

    /**
     * Which other languages the engine of [lang] holds: one immutable value, replaced whole, so a reader never sees half of
     * an update, and the question of every keystroke (a few reads, the same object) allocates nothing.
     */
    private class OthersPlan(val lang: String, val enabled: List<String>, val careful: Boolean, val spatial: Boolean, val codes: List<String>) {
        /** The codes joined, to tell whether the engine in use was built for this plan. */
        val signature: String = codes.joinToString(",")
    }

    @Volatile
    private var plan = OthersPlan("", emptyList(), false, false, emptyList())

    /**
     * The other languages to hold next to [lang]: none unless Careful auto-correct or spatial auto-correct is on; else enabled,
     * same script, with a dictionary.
     */
    private fun othersPlan(lang: String): OthersPlan {
        val p = plan
        val on = careful
        val where = spatial
        val list = enabled
        if (p.lang == lang && p.enabled === list && p.careful == on && p.spatial == where) return p
        val script = KdicDictionaries.scriptOf(lang)
        val codes = if (!on && !where) emptyList() else list.filter { it != lang && KdicDictionaries.scriptOf(it) == script && dictionaries.isAvailable(it) }
            .take(KdicDictionaries.MAX_OTHERS)
        return OthersPlan(lang, list, on, where, codes).also { plan = it }
    }

    override fun onEnabledLanguages(languageIds: List<String>) {
        val langs = languageIds.map { KdicDictionaries.languageOf(it) }.distinct()
        if (langs == enabled) return
        enabled = langs
    }

    override fun onCarefulCorrection(on: Boolean) {
        careful = on
    }

    /** "Next-word suggestions from the new language data" ([onNextWordData]); on, as until told, is what ships. */
    @Volatile
    private var nextWordData = true

    override fun onNextWordData(on: Boolean) {
        nextWordData = on
    }

    /** "Learn names and places" ([onLearnNames]); off (as until told) is 0.1.8. */
    @Volatile
    private var learnNames = false

    /** Whether the field capitalises the start of a sentence by itself, as the last request said. */
    @Volatile
    private var sentenceCaps = true

    override fun onLearnNames(on: Boolean) {
        learnNames = on
    }

    /** "Learn how you type" ([onLearnTouch]); off (as until told) is 0.1.8. */
    @Volatile
    private var learnTouch = false

    override fun onLearnTouch(on: Boolean) {
        learnTouch = on
    }

    /** A word with nothing before it in its sentence, in a field that capitalises sentences: its capital is not the user's. */
    private fun capitalisedByKeyboard(previousWord: String?) = learnNames && sentenceCaps && previousWord.isNullOrEmpty()

    /** The strip shows words ([onWordsWanted]); off, the table that tops up the words between words is not built ahead. */
    @Volatile
    private var wordsWanted = true

    override fun onWordsWanted(wanted: Boolean) {
        wordsWanted = wanted
    }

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
        ownAuto = null
        if (request.incognito) swipeReceipt = null
        store.learningEnabled = !request.incognito
        session.recording = !request.incognito
        careful = request.careful
        spatial = request.spatial
        learnFixes = request.learnCorrections
        sentenceCaps = request.capitaliseSentenceStart
        val a = if (loadOnCaller) ensure(request.languageId) else readyOrLoad(request.languageId)
        val typed = request.composing
        val max = request.maxResults
        if (a == null) return if (typed.isEmpty() || max < 1) emptyList() else listOf(Candidate(typed, CandidateKind.TYPED))

        val previous = request.previousWords.lastOrNull()
            ?.let { Elision.content(it, a.language) }?.takeIf { it.isNotEmpty() }
        if (typed.isEmpty()) return nextWords(if (request.careful) a.engine else a.plain, request, previous, max)
        if (typed.any { it.isDigit() }) return emptyList()

        val parts = Elision.split(typed, a.language)
        val head = parts?.head.orEmpty()
        val word = parts?.tail ?: typed
        if (word.isEmpty()) return emptyList() // "l'" : nothing to complete yet

        val engine = if (request.careful) a.engine else a.plain
        // where the letters were tapped, when the keyboard knows (the part after an elided article starts later)
        val atStart = request.previousWords.isEmpty()
        var prediction = engine.predict(word, previous, max, atStart, request.taps, typed.length - word.length)
        // the user's typing habits: their own corrections, and shorthand left as typed with its full forms offered
        val forms = if (request.shorthand) shorthand()?.fullForms(a.language, word) else null
        if (forms != null || request.learnCorrections) {
            prediction = engine.withHabits(prediction, forms, request.learnCorrections, visible = if (max >= 2) max - 1 else max)
        }
        var auto = prediction.autoCorrect?.takeIf { request.allowAutoCorrect }
        // a correction the user undid is not made again (the plain engine of "Careful auto-correct" off does not ask)
        if (auto != null && request.learnCorrections && !request.careful && a.user.isReverted(word, auto.text.removePrefix(head))) auto = null
        ownAuto = auto?.takeIf { it.fromUser }?.let { word.lowercase(a.dictionary.locale) to it.text.lowercase(a.dictionary.locale) }
        val out = ArrayList<Candidate>(max)
        if (max >= 2) out += Candidate(typed, CandidateKind.TYPED)
        for (s in prediction.suggestions) {
            if (out.size >= max) break
            val kind = if (s.kind == SuggestionKind.CORRECTION) CandidateKind.CORRECTION else CandidateKind.COMPLETION
            out += Candidate(head + s.text, kind, autoCorrect = auto != null && s.text == auto.text)
        }
        return out
    }

    /**
     * The words for the strip between words: the word pairs of the dictionary and the user's own ([PredictionEngine.nextWords]),
     * best first. A word with fewer known followers than the strip has slots ("zebra") is topped up with the best words for
     * this place in the sentence ([PredictionEngine.fillerWords]: sentence starters, or the best word of each first letter
     * with the pairs as a bonus, never a word of the never-unprompted list), so the strip is not left half empty. Not in
     * incognito fields: those keep exactly what the word pairs give.
     */
    private fun nextWords(engine: PredictionEngine, request: SuggestionRequest, previous: String?, max: Int): List<Candidate> {
        // at the start of a sentence capitalised only where the keyboard would capitalise the sentence itself
        val caps = request.capitaliseSentenceStart
        val pairs = engine.nextWords(previous, max, capitalise = caps, names = learnNames)
        if (pairs.size >= max || request.incognito) return pairs.map { Candidate(it.text, CandidateKind.NEXT_WORD) }
        val out = ArrayList<Candidate>(max)
        for (s in pairs) out += Candidate(s.text, CandidateKind.NEXT_WORD)
        for (s in engine.fillerWords(previous, atSentenceStart = request.previousWords.isEmpty(), max = max + pairs.size, capitalise = caps)) {
            if (out.size >= max) break
            if (out.none { it.text.equals(s.text, ignoreCase = true) }) out += Candidate(s.text, CandidateKind.NEXT_WORD)
        }
        return out
    }

    // ---- learning ----

    override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
        swipeReceipt = null // another word is in the text: the last swiped word can no longer be replaced
        if (!store.learningEnabled) return
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return
        val w = learnable(word, lang, dict)
        if (w.isEmpty()) return
        val user = store.dictionaryNow(lang) // the main thread: never reads a file or waits for the Keystore
        if (careful && known(dict, w)) session.use(w.lowercase(dict.locale))
        user.learnTypedWord(w, known(dict, w), atSentenceStart = capitalisedByKeyboard(previousWord))
        // the user's own correction made by itself and kept: the pair is in use, so it does not decay away
        ownAuto?.let { (typed, meant) -> if (learnFixes && w.lowercase(dict.locale) == meant) user.usedCorrection(typed, meant) }
        ownAuto = null
        // pairs are kept only when both words are real words (dictionary or already learned) and were seen twice
        val prev = pairPrevious(previousWord, lang, dict) ?: return // a cut word: no pair
        user.learnBigram(prev, w, previousKnown = prev.isNotEmpty() && known(dict, prev), nextKnown = known(dict, w))
        if (learnNames && prev.isNotEmpty()) user.learnNameAfter(prev, w)
        store.changed(lang)
    }

    override fun onSuggestionPicked(word: String, previousWord: String?, languageId: String) {
        if (!store.learningEnabled) return
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return
        val w = learnable(word, lang, dict)
        if (w.isEmpty()) return
        if (careful && known(dict, w)) session.use(w.lowercase(dict.locale))
        val user = store.dictionaryNow(lang) // the main thread: never reads a file or waits for the Keystore
        // (the word that follows a name context was counted when the word was committed: a pick is not counted twice)
        user.learnPick(w, known(dict, w), atSentenceStart = capitalisedByKeyboard(previousWord))
        store.changed(lang)
    }

    override fun onWordSwiped(word: String, languageId: String) {
        // only what the two learning switches use (a word the user means): with both off nothing changes, as in 0.1.8
        if (!store.learningEnabled || !(learnTouch || learnNames)) return
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return
        val w = learnable(word, lang, dict)
        if (w.isEmpty() || known(dict, w)) return
        store.dictionaryNow(lang).confirm(w)
        store.changed(lang)
    }

    override fun onSwipeWordCommitted(word: String, previousWord: String?, languageId: String) {
        val receipt = swipeReceiptFor(word, previousWord, languageId)
        onWordCommitted(word, previousWord, languageId)
        onWordSwiped(word, languageId)
        if (receipt != null) store.dictionaryNow(receipt.lang).seal(receipt.receipt) // any change from here on voids it
        swipeReceipt = receipt
    }

    /** What learning the swiped [word] is about to change, recorded so that a replacement from the bar can take it back. */
    private fun swipeReceiptFor(word: String, previousWord: String?, languageId: String): SwipeReceipt? {
        if (!store.learningEnabled) return null
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return null
        val w = learnable(word, lang, dict)
        if (w.isEmpty()) return null
        return SwipeReceipt(lang, word, store.dictionaryNow(lang).receipt(w, pairPrevious(previousWord, lang, dict)))
    }

    override fun onSwipeWordReplaced(swiped: String, previousWord: String?, languageId: String) {
        val r = swipeReceipt ?: return
        swipeReceipt = null
        // exactly what the swipe taught goes back: its word pair, its use, whether it was confirmed (nothing it did not add);
        // refused by the dictionary when anything else changed it since (a file merged in, a word forgotten)
        if (!store.learningEnabled || r.word != swiped || r.lang != KdicDictionaries.languageOf(languageId)) return
        if (store.dictionaryNow(r.lang).takeBack(r.receipt)) store.changed(r.lang)
    }

    /** The word a pair is learned after: "" at the start of a sentence, null for a cut word ("po'"), which starts no pair. */
    private fun pairPrevious(previousWord: String?, lang: String, dict: KdicDictionary): String? {
        val prev = previousWord?.let { learnable(it, lang, dict) }.orEmpty()
        if (previousWord != null && previousWord.isNotEmpty() && prev.isEmpty() && Elision.content(previousWord, lang).isNotEmpty()) return null
        return prev
    }

    override fun onAutoCorrectRejected(typed: String, corrected: String, languageId: String) {
        if (!store.learningEnabled) return
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return
        val w = learnable(typed, lang, dict)
        if (w.isEmpty()) return
        // the user undid the correction: that spelling is what they want, so it counts as chosen, and this exact correction
        // (typed word to corrected word) is not made again
        val user = store.dictionaryNow(lang)
        user.learnPick(w, known(dict, w))
        val fixed = learnable(corrected, lang)
        when {
            // a correction the user taught: undone twice, it is forgotten (and then remembered as undone)
            learnFixes && fixed.isNotEmpty() && user.hasCorrection(w, fixed) -> user.rejectCorrection(w, fixed)
            (careful || learnFixes) && fixed.isNotEmpty() -> user.rememberReverted(w, fixed)
        }
        store.changed(lang)
    }

    override fun onWordFixed(typed: String, meant: String, previousWord: String?, viaBar: Boolean, languageId: String, committed: Boolean) {
        if (!store.learningEnabled || !learnFixes) return
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return
        val t = learnable(typed, lang, dict)
        val m = learnable(meant, lang, dict)
        if (t.isEmpty() || m.isEmpty() || t.equals(m, ignoreCase = true)) return
        val user = store.dictionaryNow(lang) // the main thread: never reads a file or waits for the Keystore
        val name = CorrectionRules.isName(t, !previousWord.isNullOrEmpty(), dict, user)
        // the typed word was committed and counted, then fixed: that sighting was no use of it (a name keeps its uses' word)
        var changed = committed && user.retractSighting(t, name)
        val times = user.noteFix(t, m)
        // the same slip fixed again, one key away from a word of the dictionary: if it was learned only from such typing, it
        // is no word of the user's (never a name: switching between Arun and Arjun forgets neither)
        if (times >= 2 && !name && CorrectionRules.isSlipFix(t, m)) {
            val nb = if (keysLanguage == lang) keys else KeyNeighbours.NONE
            if (UserDictionary.oneSlipFrom(t.lowercase(dict.locale), nb) { dict.contains(it) } && store.unlearnSlip(lang, t)) changed = true
        }
        // the meant word may be one of another enabled language the keyboard holds next to this one
        val others = active?.takeIf { it.language == lang }?.others.orEmpty()
        if (CorrectionRules.worthLearning(t, m, previousWord, viaBar, dict, user, others)) changed = user.learnCorrection(t, m, noted = true) || changed
        if (changed) store.changed(lang)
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
        val user = store.dictionaryNow(lang)
        // only what the user taught the keyboard: a word of the dictionary (and its pairs) is not theirs to wipe by a slow tap.
        // The corrections they undid for such a word are theirs, so those can go
        // a learned word goes through the store, which tells everything else that holds it (the swipe lexicon, the recent words);
        // a file not read yet (or held) is merged in later: the removal is noted there so that it does not bring the word back
        // the user's own corrections into the word go too (the corrected word held on the strip)
        val fixes = store.forgetCorrectionsTo(lang, w)
        val word0 = if (user.isLearnedWord(w)) {
            store.forgetLearnedWord(lang, w, now = true)
        } else {
            user.forgetRevertedFor(w).also {
                store.noteRemoved(lang, w, UserDictionaryStore.ALL_UNDONE)
                if (it) store.changed(lang)
            }
        }
        val forgotten = word0 || fixes
        if (forgotten) session.forget(w.lowercase(dictionaries.peek(languageId)?.locale ?: java.util.Locale.forLanguageTag(lang)))
        return forgotten
    }

    /** The chat shorthand: read by the loading thread; on the keyboard's thread only once it is there. */
    private fun shorthand(): Shorthand? = if (loadOnCaller) dictionaries.shorthand() else dictionaries.shorthandNow()

    private fun known(dict: KdicDictionary, word: String) = dict.contains(word.replace('\u2019', '\'').lowercase(dict.locale))

    override fun knowsWord(word: String, languageId: String): Boolean {
        val dict = dictionaries.peek(languageId) ?: return false
        val lang = KdicDictionaries.languageOf(languageId)
        val w = learnable(word, lang, dict)
        if (w.isEmpty()) return false
        if (known(dict, w)) return true
        // a learned word counts only once the user clearly means it, and never when it is one slip away from a dictionary word
        val nb = if (keysLanguage == lang) keys else KeyNeighbours.NONE
        // the main thread (a word ends): never reads a file or waits for the Keystore
        return store.dictionaryNow(lang).isConfirmedWord(w.lowercase(dict.locale), nb) { dict.contains(it) }
    }

    // ---- lifecycle ----

    override fun onInputStarted(languageId: String, incognito: Boolean) {
        swipeReceipt = null // another field: the swiped word is no longer the one before the cursor
        store.learningEnabled = !incognito
        session.recording = !incognito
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
        swipeReceipt = null
        // what was learned is written in the background; the dictionary and the learned words stay in memory for the next
        // time the keyboard is shown, which is then instant (the service calls release() when the system is short of memory)
        store.saveInBackground()
    }

    override fun release() {
        swipeReceipt = null
        val ex: ExecutorService?
        synchronized(stateLock) {
            generation++
            active = null
            loading = null
            ex = executor
            executor = null
        }
        session.clear()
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
        return if (a != null && a.language == lang && a.keys === nb && dictionaries.peek(layoutId) === a.source &&
            a.pairs == KdicDictionaries.usesNewPairs(lang, nextWordData) && a.othersSig == othersPlan(lang).signature
        ) a else null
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
            val source = dictionaries.get(layoutId) ?: return null
            val on = nextWordData
            val pairs = KdicDictionaries.usesNewPairs(lang, on)
            val dict = dictionaries.forNextWordData(source, on)
            val user: UserDictionary = store.dictionary(lang)
            dictionaries.shorthand() // a few KB, read once, here off the main thread
            val others = othersPlan(lang)
            val otherDictionaries = dictionaries.getOthers(lang, others.codes) // a few ms each, on the loading thread
            val built = Active(
                lang, source, pairs, dict, nb,
                PredictionEngine(listOf(dict), user, nb, config, session, otherDictionaries),
                others.signature,
                user,
                config,
                otherDictionaries,
            )
            // the table of the best words per first letter, which tops up the words between words, is built here, off the main thread
            if (wordsWanted) { if (careful) built.engine.warmUp() else built.plain.warmUp() }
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
