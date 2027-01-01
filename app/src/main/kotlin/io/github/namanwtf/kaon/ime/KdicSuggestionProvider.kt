package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KdlmModel
import io.github.namanwtf.kaon.prediction.KeyCentre
import io.github.namanwtf.kaon.prediction.KeyNeighbours
import io.github.namanwtf.kaon.prediction.LanguageMix
import io.github.namanwtf.kaon.prediction.MissingApostrophes
import io.github.namanwtf.kaon.prediction.MixConfig
import io.github.namanwtf.kaon.prediction.Prediction
import io.github.namanwtf.kaon.prediction.PredictionConfig
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.SessionBoost
import io.github.namanwtf.kaon.prediction.Shorthand
import io.github.namanwtf.kaon.prediction.StrongCorrection
import io.github.namanwtf.kaon.prediction.Suggestion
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
 *  - With "Type in several languages at once" ([SuggestionRequest.mixLanguages]) up to two of them are typed with the layout's
 *    language as equals: each has its own engine and learned words, and [LanguageMix] merges their answers per word, judging the
 *    language from the sentence. Learned words go to the language they belong to.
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
    /** The tuning of the language mix (the bench's tuning runs try others). */
    private val mixConfig: MixConfig = MixConfig(),
    /**
     * The "Better suggestions" download of a dictionary language ([KdlmModel], docs/PREDICTION_PACKS.md), or null: asked on the
     * loading thread when an engine is built. None (the default, and for whoever never downloaded one) is exactly as before.
     */
    private val models: (String) -> KdlmModel? = { null },
    /** Changes when a "Better suggestions" download comes or goes: the engines are built again on the next question. */
    private val modelsVersion: () -> Int = { 0 },
    /** Kept last: callers pass it as a trailing lambda. */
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
        /** The languages typed at once, the layout's first ("Type in several languages at once"); null when off or alone. */
        val mixed: Mixed? = null,
        /** The "Next-word suggestions from the new language data" setting this was built with (every language of [mixed] follows it). */
        val nextWordData: Boolean = true,
        /** The next-word model the engines use ([models]; only with [nextWordData]), or null. */
        val model: KdlmModel? = null,
        /** [modelsVersion] when this was built. */
        val modelsVersion: Int = 0,
    ) {
        /**
         * The engine of 0.1.5: no guards, no memory of undone corrections, no recent-word boost, no other languages. Used while
         * the user's "Careful auto-correct" setting is off. Built on first use (it shares the dictionary and the learned words).
         * The other languages' dictionaries, held only while spatial auto-correct is on, only stop a correction its taps make
         * sure from changing a word of one of them.
         */
        val plain: PredictionEngine by lazy {
            PredictionEngine(listOf(dictionary), user, keys, config.copy(slipGuards = false, honourReverted = false), spatialGuards = others, model = model)
        }
    }

    /** One language of a mix: its dictionary, the user's words in it and its engines (as [Active.engine] and [Active.plain]). */
    private class Member(
        val language: String,
        val dictionary: KdicDictionary,
        val user: UserDictionary,
        val engine: PredictionEngine,
        @Volatile var plainSource: () -> PredictionEngine,
    ) {
        val plain: PredictionEngine by lazy { plainSource() }
    }

    private class Mixed(val members: List<Member>, val mix: LanguageMix) {
        fun member(lang: String): Member? = members.firstOrNull { it.language == lang }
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

    /** "Type in several languages at once" as the last request said (off, as until told, is 0.1.13). */
    @Volatile
    private var mixOn = false

    /**
     * What the last request of a mix judged: the words before the cursor, the languages' shares for the word at the cursor,
     * and the likeliest of them, the language of the sentence (what the flick-up words, French spacing and the emoji of an
     * unfinished word follow). Keyboard thread only.
     */
    private class MixState(val previous: List<String>, val shares: FloatArray, val language: String)

    @Volatile
    private var mixState: MixState? = null

    /**
     * The shares of the languages worked out last ([LanguageMix.context]), for the words before the cursor, which do not change
     * while a word is typed: the keyboard asks with the same list (equal, usually the same object) on every key of the word.
     */
    private class SharesCache(val mix: LanguageMix, val previous: List<String>, val shares: FloatArray)

    @Volatile
    private var sharesCache: SharesCache? = null

    @Volatile
    private var olderShares: SharesCache? = null

    /**
     * The language each of the last words committed was learned into (lower case -> language), so that a word fixed by hand
     * right after is taken back from the dictionary that counted it. Only filled while several languages are typed at once;
     * keyboard thread only.
     */
    private val recentLanguages = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > RECENT_LANGUAGES
    }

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
    private class SwipeReceipt(val lang: String, val layoutLang: String, val word: String, val receipt: UserDictionary.Receipt)
    @Volatile
    private var swipeReceipt: SwipeReceipt? = null

    /**
     * A word committed while its layout's dictionary was not held yet: at the keyboard's start, or right after a switch to
     * another layout, while its load is still queued. Kept in memory only, and learned by the same rules once the dictionary
     * is held ([flushPending]), with what was known when it was committed: whether the keyboard had capitalised it at a
     * sentence start ([atSentenceStart]) and what the store had removed by then ([removals]). [pairless]: the word before it
     * was forgotten meanwhile, so no pair starts from it.
     */
    private class PendingWord(
        val word: String,
        val previousWord: String?,
        val languageId: String,
        val atSentenceStart: Boolean,
        val removals: Long,
    ) {
        var pairless = false
    }

    /** The [PendingWord]s, in the order committed, at most [MAX_PENDING_WORDS]; guarded by itself (also while they are learned). */
    private val pendingWords = ArrayDeque<PendingWord>()

    /** How many words wait for a dictionary being loaded (tests). */
    internal val pendingWordCount: Int get() = synchronized(pendingWords) { pendingWords.size }

    init {
        // "Clear learned words" and removing a word also empty what is only kept in memory
        store.addClearListener(object : UserDictionaryStore.ClearListener {
            override fun onForgotten(word: String) {
                swipeReceipt = null
                session.forget(word.lowercase())
                dropPending(word)
                refreshTyped(read = false)
            }

            override fun onClearedAll() {
                swipeReceipt = null
                session.clear()
                dropPending()
                refreshTyped(read = false)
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
    private class OthersPlan(
        val lang: String, val enabled: List<String>, val careful: Boolean, val spatial: Boolean, val mix: Boolean, val codes: List<String>,
        /** The languages typed at once with [lang] (a part of [codes]); empty when not mixing. */
        val partners: List<String>,
        /** [typedLanguages] when the plan was made (the same set, not only an equal one, while nothing changed). */
        val typed: Set<String> = emptySet(),
    ) {
        /** The codes joined, to tell whether the engine in use was built for this plan. */
        val signature: String = codes.joinToString(",") + if (partners.isEmpty()) "" else "+" + partners.joinToString(",")
    }

    @Volatile
    private var plan = OthersPlan("", emptyList(), false, false, false, emptyList(), emptyList())

    /**
     * The languages that join the mix only once typed ([MixConfig.typedFirst]) that the user's typing shows they write: words
     * and word pairs learned in them, [MixConfig.typedEvidence] to join, at least [MixConfig.typedKeep] to stay (so forgetting a
     * word or two does not drop them and rebuild the engines). Replaced whole, never changed in place: a key only reads it.
     * Worked out where learned data changes ([refreshTyped]), never on a key.
     */
    @Volatile
    private var typedLanguages: Set<String> = emptySet()
    private val typedLock = Any()

    /**
     * The other languages to hold next to [lang]: none unless Careful auto-correct, spatial auto-correct or the language mix is
     * on; else enabled, same script, with a dictionary. The languages typed at once are the first [KdicDictionaries.MAX_MIX].
     */
    private fun othersPlan(lang: String): OthersPlan {
        val p = plan
        val on = careful
        val where = spatial
        val mixing = mixOn
        val list = enabled
        val typed = if (mixing) typedLanguages else emptySet()
        if (p.lang == lang && p.enabled === list && p.careful == on && p.spatial == where && p.mix == mixing && p.typed === typed) return p
        val script = KdicDictionaries.scriptOf(lang)
        // a language the mix does not take yet is not held for it either: with Careful and spatial auto-correct off, only the
        // mix asks for other languages, and then the engine (and what it learns) is the one of the setting off
        val codes = if (!on && !where && !mixing) emptyList() else list.filter {
            it != lang && KdicDictionaries.scriptOf(it) == script && dictionaries.isAvailable(it) && (on || where || mixesNow(it, typed))
        }.take(KdicDictionaries.MAX_OTHERS)
        val partners = if (mixing) KdicDictionaries.mixPartners(lang, codes) { mixesNow(it, typed) } else emptyList()
        return OthersPlan(lang, list, on, where, mixing, codes, partners, typed).also { plan = it }
    }

    /**
     * Works out [typedLanguages] again from the learned data of the enabled languages that join the mix only once typed ([only]
     * alone if given). [read]: read the files first (the loading thread), before the lock is taken: the main thread takes it
     * too and must never wait for a file or the Keystore; else only the data already read (the main thread, after a word is
     * learned or forgotten). A language whose data is not read yet, or is held (the Keystore not ready), keeps what was known
     * of it. Nothing with the mix off: no other language's learned data is even read then.
     */
    private fun refreshTyped(read: Boolean, only: String? = null) {
        val gated = mixConfig.typedFirst
        if (gated.isEmpty() || !mixOn) return
        val list = enabled
        if (read) for (code in list) if (code in gated && (only == null || code == only)) store.dictionary(code)
        synchronized(typedLock) { // (only the decision: nothing here reads a file)
            val current = typedLanguages
            var next = current
            for (code in list) {
                if (code !in gated || (only != null && code != only)) continue
                if (!store.isRead(code)) continue
                val u = store.dictionaryNow(code)
                val n = u.wordCount + u.bigramTotal
                val typed = if (code in current) n >= mixConfig.typedKeep else n >= mixConfig.typedEvidence
                if (typed != (code in next)) next = if (typed) next + code else next - code
            }
            if (next != current) typedLanguages = next
        }
    }

    /**
     * True if the mix is on and the learned data of a language that joins it only once typed is still to be read: not read yet,
     * or held while it can now be read again. One held while it cannot (the Keystore before the first unlock) does not count:
     * a field start then queues nothing; the first one once the Keystore is ready reads it.
     */
    private fun typedUnread(): Boolean {
        val gated = mixConfig.typedFirst
        return mixOn && gated.isNotEmpty() && enabled.any { it in gated && store.readsNow(it) }
    }

    /** After a word was learned into [lang]: it may now be a language the user types ([refreshTyped]). */
    private fun noteTyped(lang: String) {
        if (mixOn && lang in mixConfig.typedFirst) refreshTyped(read = false, only = lang)
    }

    /** Whether [code] is typed at once with the layout's language, [typed] being [typedLanguages]. */
    private fun mixesNow(code: String, typed: Set<String>): Boolean = code !in mixConfig.typedFirst || code in typed

    /** The languages typed at once with [languageId]'s, their dictionaries there or not. */
    private fun partnersOf(languageId: String): List<String> {
        val typed = typedLanguages
        return KdicDictionaries.mixPartners(languageId, enabled) { dictionaries.isAvailable(it) && mixesNow(it, typed) }
    }

    /**
     * "Catch slips when typing quickly" may put back a missed space in [language] only while it and every enabled
     * language are languages where that was measured and words are not joined into new ones ([StrongCorrection.SPACE_LANGUAGES]):
     * with Hinglish or German enabled, "hogaya" and "nachkommendes" stay as typed on any layout.
     */
    private fun strongSpace(request: SuggestionRequest, language: String): Boolean {
        if (!request.strongCorrection || language !in StrongCorrection.SPACE_LANGUAGES) return false
        for (l in enabled) if (l !in StrongCorrection.SPACE_LANGUAGES) return false
        return true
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
        if (request.incognito) {
            swipeReceipt = null
            dropPending() // nothing waits to be learned once a field that learns nothing is typed in
        }
        store.learningEnabled = !request.incognito
        session.recording = !request.incognito
        careful = request.careful
        spatial = request.spatial
        learnFixes = request.learnCorrections
        sentenceCaps = request.capitaliseSentenceStart
        mixOn = request.mixLanguages
        // what waited for a load, with this request's switches: learned once its layout's engine is built (the keyboard asks
        // again as soon as a load is done)
        flushPending()
        val a = if (loadOnCaller) ensure(request.languageId) else readyOrLoad(request.languageId)
        val typed = request.composing
        val max = request.maxResults
        mixState = null
        if (a == null) return if (typed.isEmpty() || max < 1) emptyList() else listOf(Candidate(typed, CandidateKind.TYPED))
        val m = a.mixed
        if (m != null && request.mixLanguages) return mixedSuggest(a, m, request)
        if (request.mixLanguages) {
            sharesCache = null
            olderShares = null
        }

        val previous = request.previousWords.lastOrNull()
            ?.let { Elision.content(it, a.language) }?.takeIf { it.isNotEmpty() }
        // the words before in the sentence, for a next-word model (only read with one)
        val context = if (a.model != null) modelContext(request.previousWords, a.language) else null
        if (typed.isEmpty()) return nextWords(if (request.careful) a.engine else a.plain, request, previous, max, context)
        if (typed.any { it.isDigit() }) return emptyList()

        val parts = Elision.split(typed, a.language)
        val head = parts?.head.orEmpty()
        val word = parts?.tail ?: typed
        if (word.isEmpty()) return emptyList() // "l'" : nothing to complete yet

        val engine = if (request.careful) a.engine else a.plain
        // where the letters were tapped, when the keyboard knows (the part after an elided article starts later)
        val atStart = request.previousWords.isEmpty()
        var prediction = engine.predict(word, previous, max, atStart, request.taps, typed.length - word.length, context, request.strongCorrection, strongSpace(request, a.language), request.hurriedCorrection)
        // "Fix missing apostrophes" (English and Hinglish only): before the habits, so the user's own corrections still win
        if (request.fixApostrophes && head.isEmpty()) prediction = engine.withMissingApostrophes(prediction, request.previousWords)
        // "Pick its or it's by the sentence" (English only): after "of", "it's" leaves the middle slot for a typed "its"; the word
        // right before only (none after a comma: "Come on, itz"), as for a swipe
        if (request.twinsBySentence && head.isEmpty()) prediction = engine.withTwinsBySentence(prediction, request.adjacentWord)
        // "Fix it's/its-like pairs by the sentence" and "Light grammar fixes" (English only), by the word right before, as above
        if (request.pairsBySentence && head.isEmpty()) prediction = engine.withSentencePairs(prediction, request.adjacentWord, request.pairsDeFr, request.adjacentGlued)
        if (request.lightGrammar && head.isEmpty()) prediction = engine.withLightGrammar(prediction, request.adjacentWord)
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
     * The words before the one typed in its sentence as a next-word model reads them: the last two of [previousWords], each
     * without an elision head ("l'homme" is "homme"); a word left empty by that (a lone "l'") ends the context there.
     */
    private fun modelContext(previousWords: List<String>, language: String): List<String> {
        val out = ArrayList<String>(2)
        for (w in previousWords.takeLast(2)) {
            val c = Elision.content(w, language)
            if (c.isEmpty()) out.clear() else out += c
        }
        return out
    }

    /** The engine of [member] that the request's "Careful auto-correct" asks for. */
    private fun engineOf(member: Member, careful: Boolean) = if (careful) member.engine else member.plain

    /** The languages' shares for the word after [previous] ([LanguageMix.context]), worked out once per list of words. */
    private fun sharesOf(m: Mixed, lang: String, previous: List<String>): FloatArray {
        fun SharesCache?.fits() = this != null && mix === m.mix && (this.previous === previous || this.previous == previous)
        val c = sharesCache
        if (c.fits()) return c!!.shares
        // two entries: the bar's sentence and the one the emoji question asks about a finished word take turns
        val o = olderShares
        if (o.fits()) {
            olderShares = c
            sharesCache = o
            return o!!.shares
        }
        val shares = m.mix.context(previous.map { Elision.content(it, lang).ifEmpty { it } })
        olderShares = c
        sharesCache = SharesCache(m.mix, previous, shares)
        return shares
    }

    /**
     * [habits] applied to [p] as one engine sees it, the word after the elided article [head] ("l'" in "l'qzrtx"): the words
     * that carry the article go in without it and come back with it, as do the words [habits] adds (the user's own correction,
     * full forms); the words of a language that read the whole typed text are left as they are.
     */
    private fun withHead(head: String, p: Prediction, word: String, habits: (Prediction) -> Prediction): Prediction {
        val whole = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Suggestion, Boolean>())
        fun strip(s: Suggestion): Suggestion =
            if (s.text.length > head.length && s.text.regionMatches(0, head, 0, head.length, ignoreCase = true)) {
                s.copy(text = s.text.substring(head.length))
            } else {
                s.also { whole += it }
            }
        val stripped = p.suggestions.map { strip(it) }
        val auto = p.autoCorrect?.let { a -> stripped.firstOrNull { it.text == a.text.removePrefix(head) } ?: strip(a) }
        val r = habits(Prediction(word, stripped, auto, p.typedIsValid))
        fun back(s: Suggestion) = if (s in whole) s else s.copy(text = head + s.text)
        return Prediction(p.typed, r.suggestions.map { back(it) }, r.autoCorrect?.let { back(it) }, r.typedIsValid)
    }

    /**
     * True if "Fix missing apostrophes" may act on the typed word in a mix: the likeliest language of the sentence ([top]) is
     * English or Hinglish, and no language the rules are not for has the word in its dictionary while it is likely (at the
     * start of a sentence, where nothing tells the languages apart, or with at least [APOSTROPHE_RIVAL_SHARE] of [top]'s share).
     * Otherwise the bar is left exactly as 0.1.24 made it: "ich bin im", "Im Sommer", "la femme dont" with English mixed in.
     */
    private fun apostrophesFixable(m: Mixed, words: List<String>, shares: FloatArray, top: Int, atStart: Boolean): Boolean {
        val members = m.members
        if (!MissingApostrophes.applies(members[top].language)) return false
        for (j in members.indices) {
            if (MissingApostrophes.applies(members[j].language)) continue
            if (!m.mix.inDictionary(j, words[j])) continue
            if (atStart || shares[j] >= APOSTROPHE_RIVAL_SHARE * shares[top]) return false
        }
        return true
    }

    /**
     * "Fix missing apostrophes" for a swiped word, by the same rules, engines and mix checks as a typed one ([suggest]): the
     * swiped word is a word finished as it stands, so the rule is asked about it alone (no other suggestion takes part). In a
     * mix, only where [apostrophesFixable] lets a typed word be fixed, and a word the user added is only offered its
     * contraction. Where the rule has something to say, the user's typing habits then apply as on the bar (their own
     * corrections, chat shorthand left as typed: [PredictionEngine.withHabits]), and in a mix a word another language keeps as
     * typed is not changed ([keptAsTyped]); a fix the user took back is not made again (with "Learn from your corrections" or
     * "Careful auto-correct", as on space). Where the rule says nothing, [words] are returned as they are: nothing else about a
     * swipe changes.
     */
    override fun swipeApostrophes(words: List<String>, request: SuggestionRequest): List<String> {
        val word = words.firstOrNull() ?: return words
        if (!request.fixApostrophes || word.isEmpty() || word.any { !Character.isLetter(it) }) return words
        val a = (if (loadOnCaller) ensure(request.languageId) else ready(request.languageId)) ?: return words
        val previous = request.previousWords
        val asked = Prediction(word, emptyList(), null, true)
        val visible = if (request.maxResults >= 2) request.maxResults - 1 else request.maxResults
        val m = a.mixed
        val p = if (m != null && request.mixLanguages) {
            val members = m.members
            val shares = sharesOf(m, a.language, previous)
            val top = m.mix.likeliest(shares)
            val ws = List(members.size) { word }
            if (!apostrophesFixable(m, ws, shares, top, previous.isEmpty())) return words
            val lead = engineOf(members[0], request.careful)
            var r = lead.withMissingApostrophes(
                asked, previous, force = !m.mix.learnedByAny(ws), hinglish = members.any { it.language == MissingApostrophes.HINGLISH },
            )
            if (r.suggestions.isEmpty()) return words
            // the habits as the mix applies them: the shorthand of the layout's language and of the sentence's
            var forms: List<String>? = null
            if (request.shorthand) {
                val table = shorthand()
                for (i in members.indices) {
                    if (i != 0 && i != top) continue
                    val f = table?.fullForms(members[i].language, word) ?: continue
                    forms = (forms.orEmpty() + f).distinct()
                }
            }
            if (forms != null || request.learnCorrections) r = lead.withHabits(r, forms, request.learnCorrections, visible)
            val proposed = r.autoCorrect
            if (proposed != null && !LanguageMix.isUsersOwnPair(proposed)) {
                val table = shorthand()
                if (table != null && (1 until members.size).any { keptAsTyped(table, members[it].language, word, members[0].language, word) }) {
                    r = r.copy(autoCorrect = null)
                }
            }
            r
        } else {
            val engine = engineOf(a, request.careful)
            var r = engine.withMissingApostrophes(asked, previous)
            if (r.suggestions.isEmpty()) return words
            val forms = if (request.shorthand) shorthand()?.fullForms(a.language, word) else null
            if (forms != null || request.learnCorrections) r = engine.withHabits(r, forms, request.learnCorrections, visible)
            r
        }
        val auto = p.autoCorrect?.text?.takeIf {
            it != word && request.allowAutoCorrect && !((request.learnCorrections || request.careful) && a.user.isReverted(word, it))
        }
        val offered = if (auto == null) p.suggestions.firstOrNull { it.text != word }?.text else null
        if (auto == null && offered == null) return words
        val out = ArrayList<String>(words.size + 1)
        if (auto != null) out += auto
        out += word
        if (offered != null) out += offered
        for (w in words) if (w !in out) out += w
        return out
    }

    /**
     * "Pick its or it's by the sentence" for a swiped word, by the layout's language (English only: its engine says so) and the
     * user's own word pairs; [words] unchanged while the dictionary is not loaded (the first swipe of a load) or for any other
     * language.
     */
    override fun swipeTwins(words: List<String>, previous: String?, languageId: String): List<String> {
        if (words.size < 2) return words
        val a = (if (loadOnCaller) ensure(languageId) else ready(languageId)) ?: return words
        return a.engine.swipeTwins(words, previous)
    }

    /**
     * "Fix it's/its-like pairs by the sentence" for a swiped word, by the layout's language (English only: its engine says so),
     * only while that language is the sentence's likeliest of a mix (as for a typed word); [words] unchanged while the
     * dictionary is not loaded, for any other language, and where the user undid this very change before (a swipe swapped
     * back on the strip: [onAutoCorrectRejected] of the decoder's word into the one put in). With [more], German and French
     * layouts too ([PredictionEngine.swipePairs]).
     */
    override fun swipePairs(
        words: List<String>, previous: String?, languageId: String, sentence: List<String>, mix: Boolean, more: Boolean, glued: Boolean,
    ): List<String> {
        if (words.size < 2 || previous == null) return words
        val a = (if (loadOnCaller) ensure(languageId) else ready(languageId)) ?: return words
        val m = a.mixed
        if (mix && m != null && m.mix.likeliest(sharesOf(m, a.language, sentence)) != 0) return words
        val out = a.engine.swipePairs(words, previous, more, glued)
        if (out === words || out.first() == words.first()) return out
        return if (a.user.isReverted(words.first(), out.first())) words else out
    }

    /** The engine of the layout's language that the request's "Careful auto-correct" asks for. */
    private fun engineOf(a: Active, careful: Boolean) = if (careful) a.engine else a.plain

    /**
     * [suggest] with several languages typed at once: every language's engine is asked (each with its own elided article, as
     * French "l'h" -> "h"), and [LanguageMix] puts the answers on one bar, weighing each language by how likely the sentence so
     * far makes it. The user's habits (their corrections, chat shorthand) then apply as with one language: the corrections they
     * taught are the layout language's, the shorthand of every language of the mix counts.
     */
    private fun mixedSuggest(a: Active, m: Mixed, request: SuggestionRequest): List<Candidate> {
        val typed = request.composing
        val max = request.maxResults
        val members = m.members
        val n = members.size
        val previous = request.previousWords
        val shares = sharesOf(m, a.language, previous)
        val top = m.mix.likeliest(shares)
        mixState = MixState(previous, shares, members[top].language)
        if (typed.isEmpty()) return mixedNextWords(m, request, shares, max)
        if (typed.any { it.isDigit() }) return emptyList()
        val atStart = previous.isEmpty()
        val results = ArrayList<Prediction?>(n)
        val words = ArrayList<String>(n)
        val heads = ArrayList<String>(n)
        val prevs = ArrayList<String?>(n)
        for (member in members) {
            val parts = Elision.split(typed, member.language)
            val head = parts?.head.orEmpty()
            val word = parts?.tail ?: typed
            words += word
            heads += head
            val prev = previous.lastOrNull()?.let { Elision.content(it, member.language) }?.takeIf { it.isNotEmpty() }
            prevs += prev
            if (word.isEmpty()) {
                results += null
                continue
            }
            var r = engineOf(member, request.careful).predict(word, prev, max + MIX_EXTRA, atStart, request.taps, typed.length - word.length, strong = request.strongCorrection, strongSpace = strongSpace(request, member.language), hurried = request.hurriedCorrection)
            // chat shorthand is left as typed: a word that is shorthand of a language of the mix is never turned into another
            // word by that language ("mjhe" is not made "mujhe"); its full forms are offered only while the sentence is in it.
            // (A partner's engine never answers with a pair the user taught: those are the layout's, added below; its
            // [Suggestion.fromUser] only says the user picked the word once, which is no reason to expand shorthand)
            if (request.shorthand && r.autoCorrect != null && member !== members[0] &&
                shorthand()?.fullForms(member.language, word) != null
            ) {
                r = r.copy(autoCorrect = null)
            }
            results += r
        }
        if (results.all { it == null }) return emptyList() // "l'" : nothing to complete yet
        // the keys on screen say which slips are likely
        var prediction = m.mix.merge(typed, results, words, heads, shares, max + MIX_EXTRA, a.keys, prevs)
        // the user's typing habits: the shorthand of the layout's language, and of another language of the mix only while the
        // sentence is in it (a Hinglish "rhe" must not stop "rhe" -> "the" in an English sentence); the corrections they taught
        // on this layout, for the word after an elided article as with one language
        var forms: List<String>? = null
        if (request.shorthand) {
            val table = shorthand()
            for (i in 0 until n) {
                if (i != 0 && i != top) continue
                val f = table?.fullForms(members[i].language, words[i]) ?: continue
                forms = (forms.orEmpty() + f).distinct()
            }
        }
        val lead = engineOf(members[0], request.careful)
        val head = heads[0]
        // "Fix missing apostrophes", by the layout's language (English or Hinglish), on the merged bar: "dont" is a Hinglish word
        // in the dictionary, which the mix would otherwise keep as typed on the Hinglish layout. Only where the sentence is in
        // English or Hinglish and no other language of the mix may mean the word as typed (German "im", French "dont"); a word
        // the user taught any language of the mix is only offered its contraction, as the mix makes no correction of it
        if (request.fixApostrophes && head.isEmpty() && apostrophesFixable(m, words, shares, top, atStart)) {
            prediction = lead.withMissingApostrophes(
                prediction, previous, force = !m.mix.learnedByAny(words),
                hinglish = members.any { it.language == MissingApostrophes.HINGLISH },
            )
        }
        // "Pick its or it's by the sentence", by the layout's language (English only)
        if (request.twinsBySentence && head.isEmpty()) prediction = lead.withTwinsBySentence(prediction, request.adjacentWord)
        // the pairs and the light grammar, by the layout's language (English only), while the sentence is most likely in it
        if (head.isEmpty() && top == 0) {
            if (request.pairsBySentence) prediction = lead.withSentencePairs(prediction, request.adjacentWord, request.pairsDeFr, request.adjacentGlued)
            if (request.lightGrammar) prediction = lead.withLightGrammar(prediction, request.adjacentWord)
        }
        if (forms != null || request.learnCorrections) {
            val visible = if (max >= 2) max - 1 else max
            prediction = if (head.isEmpty()) {
                lead.withHabits(prediction, forms, request.learnCorrections, visible)
            } else {
                withHead(head, prediction, words[0]) { lead.withHabits(it, forms, request.learnCorrections, visible) }
            }
        }
        // a word another language of the mix keeps as typed (the "-" entries of its shorthand table: Hinglish "toh", "yaar") is
        // that language's word and is never turned into another one ("toh" -> "tho" after English words), whether the
        // shorthand setting is on or off; only a correction the user taught changes it (not a word they once picked, which the
        // engines also mark as theirs). An entry the layout's language has too ("lol", which Hinglish takes from English) is
        // the layout's, and follows the shorthand setting as with one language
        val proposed = prediction.autoCorrect
        if (proposed != null && !LanguageMix.isUsersOwnPair(proposed)) {
            val table = shorthand()
            if (table != null && (1 until n).any { keptAsTyped(table, members[it].language, words[it], members[0].language, words[0]) }) {
                prediction = prediction.copy(autoCorrect = null)
            }
        }
        var auto = prediction.autoCorrect?.takeIf { request.allowAutoCorrect }
        // a correction the user undid is not made again (the layout's language keeps them, for the word after its article)
        val word0 = words[0]
        if (auto != null && (request.learnCorrections || request.careful) && a.user.isReverted(word0, auto.text.removePrefix(head))) auto = null
        ownAuto = auto?.takeIf { it.fromUser }?.let { word0.lowercase(a.dictionary.locale) to it.text.removePrefix(head).lowercase(a.dictionary.locale) }
        val out = ArrayList<Candidate>(max)
        if (max >= 2) out += Candidate(typed, CandidateKind.TYPED)
        for (s in prediction.suggestions) {
            if (out.size >= max) break
            if (out.any { it.text.equals(s.text, ignoreCase = true) && it.kind != CandidateKind.TYPED }) continue
            if (s.text == typed) continue
            val kind = if (s.kind == SuggestionKind.CORRECTION) CandidateKind.CORRECTION else CandidateKind.COMPLETION
            out += Candidate(s.text, kind, autoCorrect = auto != null && s.text == auto.text)
        }
        return out
    }

    /**
     * [nextWords] with several languages: every language's word pairs after the previous word (each language reads it as its
     * own: "l'homme" -> "homme" in French), weighed by the sentence's languages, so the strip follows the language the sentence
     * is in. A strip the pairs do not fill is topped up from the likeliest language.
     */
    private fun mixedNextWords(m: Mixed, request: SuggestionRequest, shares: FloatArray, max: Int): List<Candidate> {
        val caps = request.capitaliseSentenceStart
        val lists = m.members.map { member ->
            val prev = request.previousWords.lastOrNull()?.let { Elision.content(it, member.language) }?.takeIf { it.isNotEmpty() }
            engineOf(member, request.careful).nextWords(prev, max + MIX_EXTRA, capitalise = caps, names = learnNames)
        }
        val pairs = m.mix.mergeWords(lists, shares, max)
        if (pairs.size >= max || request.incognito) return pairs.map { Candidate(it.text, CandidateKind.NEXT_WORD) }
        val out = ArrayList<Candidate>(max)
        for (s in pairs) out += Candidate(s.text, CandidateKind.NEXT_WORD)
        val top = m.members[m.mix.likeliest(shares)]
        val prev = request.previousWords.lastOrNull()?.let { Elision.content(it, top.language) }?.takeIf { it.isNotEmpty() }
        for (s in engineOf(top, request.careful).fillerWords(prev, atSentenceStart = request.previousWords.isEmpty(), max = max + pairs.size, capitalise = caps)) {
            if (out.size >= max) break
            if (out.none { it.text.equals(s.text, ignoreCase = true) }) out += Candidate(s.text, CandidateKind.NEXT_WORD)
        }
        return out
    }

    override fun currentLanguage(): String? = mixState?.language

    override fun isOtherLanguageWord(word: String, previousWords: List<String>, languageId: String, finished: Boolean): Boolean {
        if (!mixOn) return false
        val lang = KdicDictionaries.languageOf(languageId)
        val m = active?.takeIf { it.language == lang }?.mixed ?: return false
        // a word still being typed is in the sentence's language, as the last request judged it; a finished word has its own
        if (!finished) return mixState?.let { it.language != lang } == true
        return m.members[m.mix.languageOf(word, previousWords.lastOrNull(), sharesOf(m, lang, previousWords))].language != lang
    }

    override fun mixPartners(languageId: String): List<String> {
        if (!mixOn) return emptyList()
        val lang = KdicDictionaries.languageOf(languageId)
        val a = active?.takeIf { it.language == lang }
        // the languages the bar mixes once their dictionaries are in; until then (a layout just switched to) the ones it will
        // mix, so that the space bar does not change when they arrive (unless one of them cannot be read)
        if (a == null) return partnersOf(languageId)
        return a.mixed?.members?.drop(1)?.map { it.language }.orEmpty()
    }

    override fun onMixLanguages(on: Boolean) {
        mixOn = on
    }

    /**
     * The language a finished [word] is learned into: the layout's ([languageId]) unless several languages are typed at once,
     * then the one [LanguageMix] judges it to belong to, with the sentence the last request saw when it ends in [previousWord].
     */
    private fun learningLanguage(word: String, previousWord: String?, languageId: String): String {
        val lang = KdicDictionaries.languageOf(languageId)
        if (!mixOn) return lang
        val m = active?.takeIf { it.language == lang }?.mixed ?: return lang
        val st = mixState
        val previous = if (st != null && st.previous.lastOrNull() == previousWord) st.previous else listOfNotNull(previousWord?.takeIf { it.isNotEmpty() })
        return m.members[m.mix.languageOf(word, previous.lastOrNull(), sharesOf(m, lang, previous))].language
    }

    /** The dictionary of [lang] if the keyboard holds it: the layout's, or one of a mix. Never reads a file. */
    private fun heldDictionary(languageId: String, lang: String): KdicDictionary? {
        if (KdicDictionaries.languageOf(languageId) == lang) return dictionaries.peek(languageId)
        return active?.mixed?.member(lang)?.dictionary
    }

    /**
     * The words for the strip between words: the word pairs of the dictionary and the user's own ([PredictionEngine.nextWords]),
     * best first. A word with fewer known followers than the strip has slots ("zebra") is topped up with the best words for
     * this place in the sentence ([PredictionEngine.fillerWords]: sentence starters, or the best word of each first letter
     * with the pairs as a bonus, never a word of the never-unprompted list), so the strip is not left half empty. Not in
     * incognito fields: those keep exactly what the word pairs give.
     */
    private fun nextWords(
        engine: PredictionEngine, request: SuggestionRequest, previous: String?, max: Int, context: List<String>? = null,
    ): List<Candidate> {
        // at the start of a sentence capitalised only where the keyboard would capitalise the sentence itself
        val caps = request.capitaliseSentenceStart
        val pairs = engine.nextWords(previous, max, capitalise = caps, names = learnNames, context = context)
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
        if (!store.learningEnabled) {
            dropPending()
            return
        }
        flushPending() // what waited for a load first: the words are learned in the order typed
        // while words of this layout still wait (its engine is not built yet), this one waits behind them, judged as they are;
        // so does one the language mix must judge before its engine is built
        if (waiting(languageId) || unjudged(languageId) || !learnCommitted(word, previousWord, languageId, replay = false)) {
            holdPending(word, previousWord, languageId)
        }
    }

    /** True if a [PendingWord] of [languageId] still waits to be learned. */
    private fun waiting(languageId: String): Boolean = synchronized(pendingWords) { pendingWords.any { it.languageId == languageId } }

    /**
     * True if [languageId]'s words are typed with other languages at once but the engine that judges which one a word belongs
     * to is not built yet (the dictionary may be held already): learned now, the word would go to the layout's language.
     */
    private fun unjudged(languageId: String): Boolean = mixOn && ready(languageId) == null && partnersOf(languageId).isNotEmpty()

    /**
     * Learns a committed [word] as [onWordCommitted] does; false (nothing learned) if the dictionary it needs is not held yet
     * (its load still queued). [replay]: a word held back for that ([PendingWord]), learned now that its layout's engine is
     * built ([ready]): the user's own correction of the word being typed ([ownAuto]) is not its. [atSentenceStart] as it was
     * when the word was committed; no pair unless [pair].
     */
    private fun learnCommitted(
        word: String,
        previousWord: String?,
        languageId: String,
        replay: Boolean,
        atSentenceStart: Boolean = capitalisedByKeyboard(previousWord),
        pair: Boolean = true,
    ): Boolean {
        // typing several languages at once: the word and its pair go to the language it belongs to. (A word learned later
        // from [pendingWords] is judged from itself and the word before it only: the sentence around it is not kept)
        val lang = learningLanguage(word, previousWord, languageId)
        val layoutLang = KdicDictionaries.languageOf(languageId)
        val dict = heldDictionary(languageId, lang) ?: return false
        val w = learnable(word, lang, dict)
        if (w.isEmpty()) return true
        val user = store.dictionaryNow(lang) // the main thread: never reads a file or waits for the Keystore
        if (careful && known(dict, w)) session.use(w.lowercase(dict.locale))
        user.learnTypedWord(w, known(dict, w), atSentenceStart = atSentenceStart)
        if (mixOn) recentLanguages[recentKey(word)] = lang
        // the user's own correction made by itself and kept: the pair is in use, so it does not decay away. The pair is the
        // layout's (where it was taught), whichever language the word is learned into
        if (!replay) ownAuto?.let { (typed, meant) ->
            if (!learnFixes) return@let
            if (lang == layoutLang) {
                if (w.lowercase(dict.locale) == meant) user.usedCorrection(typed, meant)
            } else {
                val layoutDict = dictionaries.peek(languageId)
                val lw = learnable(word, layoutLang)
                if (layoutDict != null && lw.lowercase(layoutDict.locale) == meant && store.dictionaryNow(layoutLang).usedCorrection(typed, meant)) {
                    store.changed(layoutLang)
                }
            }
        }
        if (!replay) ownAuto = null
        if (!pair) {
            store.changed(lang)
            noteTyped(lang)
            return true
        }
        // pairs are kept only when both words are real words (dictionary or already learned) and were seen twice
        val prev = pairPrevious(previousWord, lang, dict) ?: return true // a cut word: no pair
        user.learnBigram(prev, w, previousKnown = prev.isNotEmpty() && known(dict, prev), nextKnown = known(dict, w))
        if (learnNames && prev.isNotEmpty()) user.learnNameAfter(prev, w)
        store.changed(lang)
        noteTyped(lang)
        return true
    }

    /**
     * Keeps [word] until its dictionary is held: only in a field that learns (the caller checked), only for a layout whose
     * dictionary is coming (not one without a dictionary or with a damaged file), and no more than [MAX_PENDING_WORDS] (the
     * first ones: what is learned keeps the order typed).
     */
    private fun holdPending(word: String, previousWord: String?, languageId: String) {
        if (unloadable(languageId)) return
        val entry = PendingWord(word, previousWord, languageId, capitalisedByKeyboard(previousWord), store.removalEpoch)
        synchronized(pendingWords) { if (pendingWords.size < MAX_PENDING_WORDS) pendingWords.addLast(entry) }
    }

    /** True if [languageId]'s dictionary will never be held: there is none, or reading it failed (a damaged file, no memory). */
    private fun unloadable(languageId: String): Boolean =
        !dictionaries.isAvailable(languageId) || (dictionaries.isLoaded(languageId) && dictionaries.peek(languageId) == null)

    /**
     * Learns the [PendingWord]s whose layout's engine is built now ([ready]: the layout is the one typed in and its load is
     * done), in order, judged exactly as a word committed now (with several languages at once, the language it belongs to);
     * the others wait, still ahead of any word of their layout kept since. The whole pass holds the list's lock, so a clear or
     * a forget from another thread (Settings) waits for it, or comes first; a word waiting when the store removed anything
     * since (a forget, everything cleared) is not learned at all, so it cannot go into what was just cleared. One whose
     * dictionary will never come is dropped.
     *
     * Accepted: one word can still slip past a clear from Settings. A word learned here, or committed and learned on the main
     * thread, reads [UserDictionaryStore.removalEpoch] and then writes to the dictionary; a clear or a forget that runs on
     * another thread between the two does not stop it, and that one word stays learned (as if typed right after the clear).
     * Closing that gap would mean taking the store's lock around every word learned on the main thread.
     */
    private fun flushPending() {
        synchronized(pendingWords) {
            if (pendingWords.isEmpty()) return
            if (!store.learningEnabled) {
                pendingWords.clear() // (a field that learns nothing: none of them is learned)
                return
            }
            var i = 0
            var rebuildAsked = false
            while (i < pendingWords.size) {
                val p = pendingWords[i]
                if (p.removals != store.removalEpoch || unloadable(p.languageId)) {
                    pendingWords.removeAt(i)
                    continue
                }
                // its layout's engine not built yet (still loading, or another layout typed in now): it waits for it
                val lang = KdicDictionaries.languageOf(p.languageId)
                if (active?.language != lang) {
                    i++
                    continue
                }
                if (ready(p.languageId) == null) {
                    // the engine is this layout's but out of date (the letter keys changed while it was built, a language
                    // joined): the rebuild is asked for here, since the bar may never ask (suggestions and auto-correct off,
                    // personal details on the strip); [onLoadDone] learns the word once it is built. Only for the layout in use
                    // (its letter keys on screen): another layout's words wait until it is back or the keyboard hides, and its
                    // dictionary is not put back in place of the one typed in now
                    if (!rebuildAsked && keysLanguage == lang) {
                        readyOrLoad(p.languageId)
                        rebuildAsked = true
                    }
                    i++
                    continue
                }
                val done = learnCommitted(p.word, p.previousWord, p.languageId, replay = true, atSentenceStart = p.atSentenceStart, pair = !p.pairless)
                if (done) pendingWords.removeAt(i) else i++
            }
        }
    }

    /** True if [a] and [b] are the same word to [lang]: the form learned ([learnable]), in that language's case rules. */
    private fun sameWord(a: String, b: String, lang: String): Boolean {
        val locale = java.util.Locale.forLanguageTag(lang)
        val x = learnable(a, lang).lowercase(locale)
        return x.isNotEmpty() && x == learnable(b, lang).lowercase(locale)
    }

    /**
     * A word committed while its dictionary was loading, then forgotten ([word] as typed or as learned: "l'homme", "homme"):
     * not learned when the load is done, and no pair starts from it. True if a waiting word went.
     */
    private fun dropPending(word: String): Boolean {
        val langs = enabled
        var any = false
        synchronized(pendingWords) {
            var i = 0
            while (i < pendingWords.size) {
                val p = pendingWords[i]
                val forms = (listOf(KdicDictionaries.languageOf(p.languageId)) + langs).distinct()
                if (forms.any { sameWord(p.word, word, it) }) {
                    pendingWords.removeAt(i)
                    any = true
                    continue
                }
                if (p.previousWord != null && forms.any { sameWord(p.previousWord, word, it) }) p.pairless = true
                i++
            }
        }
        return any
    }

    /**
     * The last waiting word [word] of [languageId] no longer stands: fixed by hand before it was learned. Taken out, so that it
     * is not counted when the load is done. True if it waited.
     */
    private fun dropLastPending(word: String, languageId: String): Boolean {
        val lang = KdicDictionaries.languageOf(languageId)
        synchronized(pendingWords) {
            for (i in pendingWords.indices.reversed()) {
                val p = pendingWords[i]
                if (p.languageId != languageId || !sameWord(p.word, word, lang)) continue
                pendingWords.removeAt(i)
                return true
            }
        }
        return false
    }

    /** Forgets the [PendingWord]s: a field that learns nothing, everything learned cleared, the keyboard released. */
    private fun dropPending() {
        synchronized(pendingWords) { pendingWords.clear() }
    }

    override fun onSuggestionPicked(word: String, previousWord: String?, languageId: String) {
        if (!store.learningEnabled) return
        // the word picked waits to be learned ([onWordCommitted]): as while its dictionary loads, the pick is not counted. (Also
        // a tap on the typed word to keep it as typed: under-learning only, it is still learned from the commit)
        if (waiting(languageId)) return
        val lang = learningLanguage(word, previousWord, languageId)
        val dict = heldDictionary(languageId, lang) ?: return
        val w = learnable(word, lang, dict)
        if (w.isEmpty()) return
        if (careful && known(dict, w)) session.use(w.lowercase(dict.locale))
        val user = store.dictionaryNow(lang) // the main thread: never reads a file or waits for the Keystore
        // (the word that follows a name context was counted when the word was committed: a pick is not counted twice)
        user.learnPick(w, known(dict, w), atSentenceStart = capitalisedByKeyboard(previousWord))
        store.changed(lang)
        noteTyped(lang)
    }

    override fun onWordSwiped(word: String, languageId: String) = confirmSwiped(word, mixState?.previous?.lastOrNull(), languageId)

    /** [onWordSwiped] after [previousWord]: the language the word was learned into ([learningLanguage]). */
    private fun confirmSwiped(word: String, previousWord: String?, languageId: String) {
        // only what the two learning switches use (a word the user means): with both off nothing changes, as in 0.1.8
        if (!store.learningEnabled || !(learnTouch || learnNames)) return
        val lang = learningLanguage(word, previousWord, languageId)
        val dict = heldDictionary(languageId, lang) ?: return
        val w = learnable(word, lang, dict)
        if (w.isEmpty() || known(dict, w)) return
        store.dictionaryNow(lang).confirm(w)
        store.changed(lang)
    }

    override fun onSwipeWordCommitted(word: String, previousWord: String?, languageId: String) {
        swipeReceipt = null
        if (!store.learningEnabled) {
            dropPending()
            return
        }
        flushPending() // before the receipt: taking the swipe back must not take those words too
        // a swipe never waits: while typed words of this layout wait for its engine, or while its dictionary loads, the swiped
        // word is not learned at all (as before words waited), so nothing of it is learned that the bar could no longer take
        // back. A swipe is always a word the keyboard knows: little is lost. Nor one the language mix cannot judge yet
        if (waiting(languageId) || unjudged(languageId)) return
        val receipt = swipeReceiptFor(word, previousWord, languageId)
        learnCommitted(word, previousWord, languageId, replay = false)
        confirmSwiped(word, previousWord, languageId) // (the word before as the receipt's: the same language)
        if (receipt != null) store.dictionaryNow(receipt.lang).seal(receipt.receipt) // any change from here on voids it
        swipeReceipt = receipt
    }

    /** What learning the swiped [word] is about to change, recorded so that a replacement from the bar can take it back. */
    private fun swipeReceiptFor(word: String, previousWord: String?, languageId: String): SwipeReceipt? {
        if (!store.learningEnabled) return null
        // the language the word is learned into ([onWordCommitted]): another of the mix's when the sentence says so
        val lang = learningLanguage(word, previousWord, languageId)
        val dict = heldDictionary(languageId, lang) ?: return null
        val w = learnable(word, lang, dict)
        if (w.isEmpty()) return null
        return SwipeReceipt(lang, KdicDictionaries.languageOf(languageId), word, store.dictionaryNow(lang).receipt(w, pairPrevious(previousWord, lang, dict)))
    }

    override fun onSwipeWordReplaced(swiped: String, previousWord: String?, languageId: String) {
        val r = swipeReceipt ?: return
        swipeReceipt = null
        // exactly what the swipe taught goes back: its word pair, its use, whether it was confirmed (nothing it did not add);
        // refused by the dictionary when anything else changed it since (a file merged in, a word forgotten)
        if (!store.learningEnabled || r.word != swiped || r.layoutLang != KdicDictionaries.languageOf(languageId)) return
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
        // the user undid the correction: that spelling is what they want, so it counts as chosen (in the language it belongs to,
        // when several are typed at once), and this exact correction (typed word to corrected word) is not made again
        val user = store.dictionaryNow(lang)
        val pickLang = learningLanguage(typed, mixState?.previous?.lastOrNull(), languageId)
        val pickDict = heldDictionary(languageId, pickLang)
        if (pickLang != lang && pickDict != null) {
            val pw = learnable(typed, pickLang, pickDict)
            if (pw.isNotEmpty()) {
                store.dictionaryNow(pickLang).learnPick(pw, known(pickDict, pw))
                store.changed(pickLang)
            }
        } else user.learnPick(w, known(dict, w))
        val fixed = learnable(corrected, lang)
        when {
            // a correction the user taught: undone twice, it is forgotten (and then remembered as undone)
            learnFixes && fixed.isNotEmpty() && user.hasCorrection(w, fixed) -> user.rejectCorrection(w, fixed)
            (careful || learnFixes) && fixed.isNotEmpty() -> user.rememberReverted(w, fixed)
        }
        store.changed(lang)
    }

    override fun onWordFixed(typed: String, meant: String, previousWord: String?, viaBar: Boolean, languageId: String, committed: Boolean) {
        if (!store.learningEnabled) return
        // the typed word was committed while the dictionary was loading and waits to be learned: it was no use of it, so it
        // is not counted when the load is done (never a typo learned as a word, whatever "Learn from your corrections" says)
        val waited = committed && dropLastPending(typed, languageId)
        if (!learnFixes) return
        val lang = KdicDictionaries.languageOf(languageId)
        val dict = dictionaries.peek(languageId) ?: return
        val t = learnable(typed, lang, dict)
        val m = learnable(meant, lang, dict)
        if (t.isEmpty() || m.isEmpty() || t.equals(m, ignoreCase = true)) return
        val user = store.dictionaryNow(lang) // the main thread: never reads a file or waits for the Keystore
        // several languages at once: the typed word was counted by the language it was judged to be in when it was committed
        // (keyed by the word as typed: "l'homme" was learned as French "homme", and is "l'homme" to the English layout)
        val recent = if (committed) recentLanguages[recentKey(typed)] else null
        val otherDict = recent?.takeIf { it != lang }?.let { heldDictionary(languageId, it) }
        val seen: String = if (otherDict != null && recent != null) recent else lang
        val seenDict = otherDict ?: dict
        val seenUser = if (otherDict != null) store.dictionaryNow(seen) else user
        val ts = if (otherDict != null) learnable(typed, seen, seenDict).ifEmpty { t } else t // the form that language counted
        val name = CorrectionRules.isName(ts, !previousWord.isNullOrEmpty(), seenDict, seenUser)
        // the typed word was committed and counted, then fixed: that sighting was no use of it (a name keeps its uses' word)
        // (one that waited was never counted: nothing to take back)
        var seenChanged = committed && !waited && seenUser.retractSighting(ts, name)
        // the fix is counted with the layout's pairs, which it may become one of
        val times = user.noteFix(t, m)
        // the same slip fixed again, one key away from a word of the dictionary: if it was learned only from such typing, it
        // is no word of the user's (never a name: switching between Arun and Arjun forgets neither)
        if (times >= 2 && !name && CorrectionRules.isSlipFix(t, m)) {
            val nb = if (keysLanguage == lang) keys else KeyNeighbours.NONE
            val slip = UserDictionary.oneSlipFrom(ts.lowercase(seenDict.locale), nb) { seenDict.contains(it) || dict.contains(it) }
            if (slip && store.unlearnSlip(seen, ts)) seenChanged = true
        }
        var changed = false
        if (seenChanged) if (seen == lang) changed = true else store.changed(seen)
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

    /** True if [language]'s shorthand keeps [word] as typed ("toh" in Hinglish) and the layout's language has no entry for it. */
    private fun keptAsTyped(table: Shorthand, language: String, word: String, layoutLanguage: String, layoutWord: String): Boolean =
        word.isNotEmpty() && table.fullForms(language, word)?.isEmpty() == true && table.fullForms(layoutLanguage, layoutWord) == null

    /** How [recentLanguages] knows a committed word: as typed (any language's form of it), lower case. */
    private fun recentKey(word: String): String = word.replace('\u2019', '\'').lowercase(java.util.Locale.ROOT)

    override fun forgetWord(word: String, languageId: String): Boolean {
        val waited = dropPending(word) // (one still waiting for its dictionary: never learned)
        val main = KdicDictionaries.languageOf(languageId)
        var forgotten = forgetIn(word, languageId, main)
        // typing several languages at once: the word may have been learned into another of them, and goes from there too.
        // With the setting off, exactly as 0.1.13: only the layout's language (another language's words are its own, and its
        // learned words are not even read). Only a word the user taught another language goes from there: forgetting "the" on
        // English leaves Hinglish's own corrections into "the" alone
        // (every enabled language of the same letters, not only the ones mixed now: the mix changes as languages join or leave
        // it, and a word learned into German while it was mixed, or into Spanish beside a German not mixed yet, can still be
        // forgotten from the English layout)
        if (mixOn) {
            val script = KdicDictionaries.scriptOf(main)
            for (other in enabled) {
                if (other == main || KdicDictionaries.scriptOf(other) != script || !dictionaries.isAvailable(other)) continue
                val w = learnable(word, other)
                if (w.isEmpty()) continue
                if (!store.isRead(other)) {
                    // its learned data not read this session (or held): nothing is read, opened or kept for it on this press;
                    // the file drops the word when it is read (or at the next save, in the background)
                    // (the store's listener takes it from the recent words)
                    if (store.forgetTaughtWord(other, w)) forgotten = true
                } else if (store.dictionaryNow(other).isLearnedWord(w) && forgetIn(word, languageId, other)) {
                    forgotten = true
                }
            }
        }
        if (forgotten) refreshTyped(read = false)
        return forgotten || waited
    }

    private fun forgetIn(word: String, languageId: String, lang: String): Boolean {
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
        if (forgotten) session.forget(w.lowercase(heldDictionary(languageId, lang)?.locale ?: java.util.Locale.forLanguageTag(lang)))
        return forgotten
    }

    /** The chat shorthand: read by the loading thread; on the keyboard's thread only once it is there. */
    private fun shorthand(): Shorthand? = if (loadOnCaller) dictionaries.shorthand() else dictionaries.shorthandNow()

    private fun known(dict: KdicDictionary, word: String) = dict.contains(word.replace('\u2019', '\'').lowercase(dict.locale))

    override fun knowsWord(word: String, languageId: String): Boolean {
        if (knowsInLanguage(word, languageId, KdicDictionaries.languageOf(languageId))) return true
        // typing several languages at once: a word of any of them
        if (!mixOn) return false
        val m = active?.takeIf { it.language == KdicDictionaries.languageOf(languageId) }?.mixed ?: return false
        return m.members.drop(1).any { knowsInLanguage(word, languageId, it.language) }
    }

    /**
     * Telex on the Vietnamese layout: [keys] (what was typed) is a word of another language held next to the layout's (typed at
     * once, or kept for Careful or spatial auto-correct), more frequent there than [word] (what Telex made of the keys) is in the
     * layout's language (a word it lacks counts as 0) by [TELEX_MARGIN], about 1.5 Zipf. Right after a word of that other
     * language ([previous], the word before, also across a sentence end: plain ASCII letters, more frequent there than in the
     * layout's language) the bar is lower, [TELEX_AFTER_OTHER] below the Vietnamese word's frequency, so that "did" after "I"
     * stays English while "did" alone gives đi, and a word neither language knows (a name) stays as typed. Only dictionaries in
     * memory count: nothing is read here.
     */
    override fun telexKeepsKeys(keys: String, word: String, languageId: String, previous: String?): Boolean {
        val lang = KdicDictionaries.languageOf(languageId)
        val own = heldDictionary(languageId, lang) ?: return false
        val others = telexOthers(lang, own)
        if (others.isEmpty()) return false
        fun theirs(w: String) = others.maxOf { it.frequency(w.lowercase(it.locale)) }
        fun mine(w: String) = own.frequency(w.lowercase(own.locale)).coerceAtLeast(0)
        val other = theirs(keys)
        val afterOther = previous != null && previous.isNotEmpty() && previous.any { it.isLetter() } && previous.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' } &&
            theirs(previous) > mine(previous)
        return other > mine(word) + if (afterOther) -TELEX_AFTER_OTHER else TELEX_MARGIN
    }

    /** The dictionaries of the other languages in memory beside [own] (the layout's language [lang]), for [telexKeepsKeys]. */
    private fun telexOthers(lang: String, own: KdicDictionary): Set<KdicDictionary> {
        val others = LinkedHashSet<KdicDictionary>()
        active?.takeIf { it.language == lang }?.let { a ->
            a.mixed?.members?.drop(1)?.forEach { others += it.dictionary }
            others += a.others
        }
        for (code in enabled) {
            if (KdicDictionaries.languageOf(code) != lang) dictionaries.peekOther(code)?.let { others += it }
        }
        others.remove(own)
        return others
    }

    private fun knowsInLanguage(word: String, languageId: String, lang: String): Boolean {
        val dict = heldDictionary(languageId, lang) ?: return false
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
        mixState = null
        sharesCache = null
        olderShares = null
        recentLanguages.clear()
        swipeReceipt = null // another field: the swiped word is no longer the one before the cursor
        if (incognito) dropPending() // a field that learns nothing (incognito, a password, no suggestions): nothing waits either
        store.learningEnabled = !incognito
        flushPending()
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

    override fun onLoadDone() = flushPending()

    override fun onHidden() {
        swipeReceipt = null
        // what waited for a dictionary is learned now if it can be, and the rest goes: nothing typed stays in memory to be
        // learned much later
        flushPending()
        dropPending()
        // what was learned is written in the background; the dictionary and the learned words stay in memory for the next
        // time the keyboard is shown, which is then instant (the service calls release() when the system is short of memory)
        store.saveInBackground()
    }

    override fun release() {
        swipeReceipt = null
        dropPending()
        val ex: ExecutorService?
        synchronized(stateLock) {
            generation++
            active = null
            loading = null
            ex = executor
            executor = null
        }
        session.clear()
        mixState = null
        sharesCache = null
        olderShares = null
        recentLanguages.clear()
        ex?.shutdown() // a queued load still runs, sees the new generation and does nothing
        dictionaries.release()
        store.release()
    }

    /** The layout of the last field start or letters page ([preload]): a queued load for another one is stale and skipped. */
    @Volatile
    private var preloadFor: String? = null

    private fun preload(layoutId: String) {
        preloadFor = layoutId
        // what was read or learned since (a file read in the background once the phone was unlocked), before deciding whether
        // the engine ready is the right one: a field start or relayout then builds the one with it at once
        refreshTyped(read = false)
        // (tests, tools: every question loads on the calling thread; nothing runs in the background to race with it)
        if (loadOnCaller) return
        if (!dictionaries.isAvailable(layoutId)) return
        // (the learned data of a language that joins the mix only once typed is read first, in the background, even when an
        // engine is ready: whether that language is in decides which engine is the right one)
        if (!typedUnread() && ready(layoutId) != null) return // nothing to do: the next question is answered at once
        val queued = KdicDictionaries.languageOf(layoutId)
        val gen: Int
        val ex: ExecutorService
        synchronized(stateLock) {
            if (loading == queued) {
                InputViewEvents.state { "dictionary load asked for while it runs ($queued)" }
                return
            }
            loading = queued
            gen = generation
            ex = executor ?: executorFactory().also { executor = it }
        }
        InputViewEvents.state { "dictionary load queued ($queued)" }
        try {
            ex.execute {
                var over = false
                try {
                    if (gen != generation) {
                        InputViewEvents.state { "dictionary load dropped: released since" }
                        return@execute // released since it was queued: nothing to load for nobody
                    }
                    // another layout came since (a quick switch): loading this one now would replace the one in use
                    if (preloadFor?.let { KdicDictionaries.languageOf(it) } != queued) {
                        InputViewEvents.state { "dictionary load dropped: another layout since" }
                        return@execute
                    }
                    refreshTyped(read = true)
                    val had = ready(layoutId)
                    val a = ensure(layoutId)
                    InputViewEvents.state {
                        "dictionary load done: " + when {
                            a == null -> "no engine"
                            a === had -> "the engine was ready already"
                            gen != generation -> "released meanwhile"
                            else -> "the keyboard is told"
                        }
                    }
                    // marked over before the keyboard is told: told, it asks again at once (on the main thread), and if the
                    // engine is already out of date (the keys laid out again while it was built) that question has to start the
                    // next load. Marked over after, it could come first and be dropped as "loading already", and the bar stayed
                    // empty until the next key (the words at the start of a field never came while the emoji panel was open)
                    synchronized(stateLock) { if (gen == generation && loading == queued) loading = null }
                    over = true
                    if (a != null && a !== had && gen == generation) readyListener?.run()
                } catch (t: Throwable) {
                    InputViewEvents.state { "dictionary load failed: ${t.javaClass.simpleName}" }
                    // the first suggest() will try again
                } finally {
                    if (!over) synchronized(stateLock) { if (gen == generation && loading == queued) loading = null }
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
            a.pairs == KdicDictionaries.usesNewPairs(lang, nextWordData) && a.othersSig == othersPlan(lang).signature &&
            a.modelsVersion == modelsVersion() &&
            // the other languages of a mix read their pairs by the setting too, whatever the layout's language does (English)
            (a.mixed == null || a.nextWordData == nextWordData)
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
            // the languages that join the mix only once typed: their learned data read here, before the plan, so the engine is
            // built with them the first time (not without, then again on the next key)
            refreshTyped(read = true)
            val others = othersPlan(lang)
            val otherDictionaries = dictionaries.getOthers(lang, others.codes) // a few ms each, on the loading thread
            // the "Better suggestions" download, if it is on the phone (mapped, not read: a few ms), and only with the new pair data
            val version = modelsVersion()
            val model = if (on) runCatching { models(lang) }.getOrNull()?.takeIf { it.language == dict.language } else null
            val engine = PredictionEngine(listOf(dict), user, nb, config, session, otherDictionaries, model = model)
            val mixed = if (others.partners.isEmpty()) null else buildMix(lang, dict, user, nb, engine, others.partners, otherDictionaries, on)
            val built = Active(
                lang, source, pairs, dict, nb,
                engine,
                others.signature,
                user,
                config,
                otherDictionaries,
                mixed,
                on,
                model,
                version,
            )
            if (mixed != null) {
                // the layout's member shares the engines of the Active (the plain one is built on first use)
                mixed.members[0].plainSource = { built.plain }
            }
            // the table of the best words per first letter, which tops up the words between words, is built here, off the main thread
            if (wordsWanted) {
                if (careful) built.engine.warmUp() else built.plain.warmUp()
                mixed?.members?.drop(1)?.forEach { if (careful) it.engine.warmUp() else it.plain.warmUp() }
            }
            // released while this was loading: the answer is still right for the caller, but nothing may keep the dictionary
            synchronized(stateLock) { if (gen == generation) active = built }
            return built
        }
    }

    /**
     * The languages typed at once with [lang]: the layout's first (its engine as built), then each partner whose dictionary is
     * held, with its own learned words (read here, on the loading thread) and engines that know the other languages of the mix
     * as the layout's engines know them. Null when no partner's dictionary could be read.
     */
    private fun buildMix(
        lang: String, dict: KdicDictionary, user: UserDictionary, nb: KeyNeighbours, engine: PredictionEngine,
        partners: List<String>, held: List<KdicDictionary>, nextWordData: Boolean,
    ): Mixed? {
        val members = ArrayList<Member>()
        members += Member(lang, dict, user, engine) { error("set once built") }
        val all = listOf(dict) + held
        for (code in partners) {
            val held1 = held.firstOrNull { KdicDictionaries.languageOf(it.language) == code } ?: continue
            val u = store.dictionary(code)
            val rest = all.filter { it !== held1 }
            // its word pairs as the "Next-word suggestions from the new language data" setting has them, as the layout's
            val d = dictionaries.forNextWordData(held1, nextWordData)
            members += Member(
                code, d, u,
                PredictionEngine(listOf(d), u, nb, config, session, rest),
            ) { PredictionEngine(listOf(d), u, nb, config.copy(slipGuards = false, honourReverted = false), spatialGuards = rest) }
        }
        if (members.size < 2) return null
        return Mixed(members, LanguageMix(members.map { LanguageMix.Lang(it.language, it.dictionary, it.user) }, mixConfig))
    }

    private companion object {
        /**
         * Extra suggestions asked of each language of a mix beyond the bar's slots, so the merge has words to choose from when
         * the best of one language are also offered by another. Not tuned: 2 fills the bar in every case the bench meets, and
         * each more costs every language a little search time.
         */
        const val MIX_EXTRA = 2

        /**
         * How much more frequent (0..255, about 32 a Zipf step) the keys must be in another language than Telex's word in
         * Vietnamese for the keys to stay ([telexKeepsKeys]); and how far below it they may be right after a word of that
         * language. Measured on the held-out sentences (docs/MULTILANGUAGE.md, "Vietnamese Telex").
         */
        const val TELEX_MARGIN = 48
        const val TELEX_AFTER_OTHER = 32

        /**
         * A language the apostrophe rules are not for, whose word the typed one is, counts as likely ([apostrophesFixable]) from
         * this share of the likeliest language's. After a word only English has, the other language of a mix of two keeps
         * about a quarter of English's share (what [MixConfig.stay] leaves it), so English sentences still get their fixes.
         */
        const val APOSTROPHE_RIVAL_SHARE = 0.5f

        /** How many committed words keep the language they were learned into ([recentLanguages]). */
        const val RECENT_LANGUAGES = 16

        /** Fewer letter keys than this is not a letters page. */
        const val MIN_KEYS = 10

        /** At most this many words wait for a dictionary being loaded ([PendingWord]). */
        const val MAX_PENDING_WORDS = 64
    }
}
