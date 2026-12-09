package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.UserDictionary
import java.text.Normalizer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * The words of the flick-up gesture from the prediction engine ([PredictionEngine.flickWords]): on a letter key the word that
 * continues what is being typed with that letter, or, with nothing typed, the next word that starts with it (after the previous
 * word: "thank" puts "you" on the y key; at the start of a sentence the common first words: I, The, We, Hi...). By default a key
 * shows a word only where the sentence so far gives real evidence for it (the dictionary's word pairs and sentence starters,
 * the user's own pairs, the typed letters), so keys without a likely word stay empty; [setFillEveryKey] (the "Fill every key
 * with a word" setting) brings back the 0.1.6 rule, which fills every key, from plain frequency where nothing else speaks.
 * The strip's best word, when it continues what was typed, is always the word of its key (with either rule), so the two never
 * disagree. At the start of a sentence the words are capitalised only where the field and the settings capitalise sentences
 * ([SuggestionRequest.capitaliseSentenceStart]).
 * Words the user picked or typed often rank higher, so the hints follow the person: the engine reads the learned words, picks
 * and word pairs from memory, so a word the user keeps choosing can take a key even when a more frequent word of the same
 * letter exists.
 *
 * It is a question, not a learning event: this class reads learned data and writes nothing, and a request from an incognito
 * field gets no words at all (the typing logic never asks for those, this is the second lock). What a flick inserts is
 * learned afterwards by the typing logic, the way a typed word is.
 *
 * Words continue what was typed ignoring case and accents ("ec" continues "\u00e9cole" in French, "ub" continues "\u00fcber" in
 * German); the key a word sits on is the letter that comes next in it.
 *
 * The dictionary is the one the suggestion provider uses ([KdicDictionaries] holds it once), so it is normally in memory
 * already. The engine is built by [prepare] on a background thread when the keyboard is shown or the layout changes, with the
 * one-off table for the empty word (the best words per first letter, a few milliseconds) only where it is read: the
 * "Fill every key" rule, and languages without word pairs; turning the setting on builds it then, in the background. If a
 * question arrives before that is done, it builds what it needs itself (the same few milliseconds, once). Every later call
 * is one walk over the typed prefix's subtree: well under a millisecond. [release] (keyboard hidden) drops the engine, and with it the reference
 * to the dictionary, so [KdicDictionaries.release] really frees it.
 *
 * When there is no dictionary for the language, or its file is damaged, [fallback] answers: the provider's own candidates
 * and the most frequent words of the swipe word list. That list is read from the same dictionaries, so with no dictionary
 * it has no words either and only the provider's candidates (also from that dictionary, so none) are left: the flick then
 * simply types the key.
 *
 * [predict] is called on the main thread only, as the typing logic does; [prepare] and [release] may come from any thread.
 */
class KdicFlickPredictor(
    private val dictionaries: KdicDictionaries,
    private val store: UserDictionaryStore,
    private val fallback: FlickPredictor,
    /**
     * True (tests, tools): [predict] reads the dictionary and builds the engine itself when [prepare] is not done. False (the
     * keyboard): [predict] never reads a file or builds anything; it answers with no words until [prepare] has finished and
     * then calls the [ReadyNotifier] listener, so the hints appear a moment after the keyboard, never a stall of it.
     */
    private val loadOnCaller: Boolean = true,
    private val executorFactory: () -> ExecutorService = {
        Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-flick").apply { isDaemon = true } }
    },
) : FlickPredictor, ReadyNotifier {

    @Volatile
    private var readyListener: Runnable? = null

    /** The "Fill every key with a word" setting: the 0.1.6 rule. Off (the default): only words the context speaks for. */
    @Volatile
    private var fillEveryKey = false

    override fun setFillEveryKey(on: Boolean) {
        val was = fillEveryKey
        fillEveryKey = on
        // the 0.1.6 rule reads a table of the best words per first letter (a few milliseconds to build): built ahead, in the
        // background, when the setting is turned on with an engine already there; otherwise [prepare] builds it
        if (on && !was) built?.let { b -> runInBackground { b.engine.warmUp(fillEveryKey = true) } }
    }

    /**
     * The "Next-word suggestions from the new language data" setting (on by default). The languages that had word pairs in
     * 0.1.15 ([KdicDictionaries.PAIRS_IN_0_1_15]: English, Hinglish) keep their rule either way. The others got a next-word
     * table after 0.1.15: on, the table picks the words with nothing typed and the keys it leaves empty get the language's most
     * frequent words (as 0.1.15 filled them), so a key is never left empty after a word the table does not know; off, the table
     * is not read for flick-up words and the keys are filled exactly as in 0.1.15. Hinglish, whose pairs the new data changed
     * ([KdicDictionaries.OLDER_PAIRS]), reads its pairs of 0.1.16 with the setting off ([KdicDictionaries.olderPairs]): its
     * engine is built again, in the background, when the setting changes.
     */
    @Volatile
    private var nextWordData = true

    override fun setNextWordData(on: Boolean) {
        val was = nextWordData
        nextWordData = on
        if (on == was) return
        // the language last prepared, whose engine may still be being built with the old value (the keyboard prepares a
        // field's language before it reads the settings; the engine built may be another language's, of the field before),
        // else the one built: another build is queued after any running one
        val lang = preparedLanguage ?: built?.language ?: return
        if (lang in KdicDictionaries.OLDER_PAIRS) prepare(lang)
    }

    /** The language of the last [prepare] (dictionary code), so a setting changed while its engine is built can build it again. */
    @Volatile
    private var preparedLanguage: String? = null

    override fun setReadyListener(listener: Runnable?) {
        readyListener = listener
    }

    /** The language of the sentence when several are typed at once (null: the layout's); see [setLanguageHint]. */
    @Volatile
    private var languageHint: (() -> String?)? = null

    override fun setLanguageHint(hint: (() -> String?)?) {
        languageHint = hint
    }

    /**
     * Engines of the other languages typed at once, by language, built on first need (in the background on the keyboard) from
     * the dictionaries the suggestion provider holds for them; at most [KdicDictionaries.MAX_MIX], freed by [release].
     */
    private val partners = java.util.concurrent.ConcurrentHashMap<String, Built>()

    /** Languages whose engine is being built in the background: one build each, not one queued per key. */
    private val partnersBuilding = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()


    /** [dictionary] as [KdicDictionaries] holds it; [newPairs]: the engine reads its pairs ([KdicDictionaries.usesNewPairs]). */
    private class Built(
        val language: String,
        val dictionary: KdicDictionary,
        val newPairs: Boolean,
        val user: UserDictionary,
        val engine: PredictionEngine,
    )

    @Volatile
    private var built: Built? = null
    private var executor: ExecutorService? = null

    /** Counts [release] calls; changed under [stateLock]. An engine built by work that began before a release is not kept. */
    @Volatile
    private var generation = 0

    /** Guards [built], [executor] and [generation] changes; held for a few instructions, never while building or reading. */
    private val stateLock = Any()

    /** True while an engine is held in memory (for tests and diagnostics). */
    internal val isBuilt: Boolean get() = built != null

    override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> {
        if (request.incognito) return emptyList()
        // the engine answers in composed (NFC) form, so the position of the next letter is counted in that form
        val typed = Normalizer.normalize(request.composing, Normalizer.Form.NFC)
        if (typed.any { it.isDigit() }) return emptyList()
        val dictionary = (if (loadOnCaller) dictionaries.get(request.languageId) else dictionaries.peek(request.languageId))
            ?: return if (loadOnCaller || !dictionaries.isAvailable(request.languageId) || dictionaries.isLoaded(request.languageId)) {
                fallback.predict(request, candidates)
            } else {
                emptyList() // still being read in the background: no words yet, [prepare] tells when there are
            }
        val own = if (loadOnCaller) engineFor(request.languageId, dictionary) else builtFor(request.languageId, dictionary) ?: return emptyList()
        // several languages typed at once: the words of the language the sentence is in, once its engine is there
        val b = languageHint?.invoke()?.takeIf { it != own.language }?.let { partnerEngine(it) } ?: own

        val lang = b.language
        val parts = Elision.split(typed, lang)
        val head = parts?.head.orEmpty()
        val word = parts?.tail ?: typed
        if (parts != null && word.isEmpty()) return emptyList() // "l'" : nothing to complete yet
        val previous = request.previousWords.lastOrNull()?.let { Elision.content(it, lang) }?.takeIf { it.isNotEmpty() }

        val older = lang in KdicDictionaries.PAIRS_IN_0_1_15
        val found = b.engine.flickWords(
            word, previous, atSentenceStart = request.previousWords.isEmpty(), fillEveryKey = fillEveryKey,
            capitalise = request.capitaliseSentenceStart,
            dictionaryPairs = older || nextWordData, topUp = !older && nextWordData,
        )
        val out = ArrayList<FlickWord>(found.size + 1)
        for (s in found) {
            val full = head + s.text
            // the gesture inserts the word in place of what was typed, so it must continue it, letter for letter (accents
            // and case aside: "ec" -> "\u00e9cole"), and sits on the key of the letter that follows
            if (!b.engine.continues(typed, full)) continue
            out += FlickWord(CaseText.lower(full[typed.length].toString(), dictionary.locale), full)
        }
        putStripTopFirst(out, typed, candidates, b.engine, b.dictionary)
        return out
    }

    /**
     * The engine of [lang], another language typed at once, if the provider holds its dictionary: built here in tests, else in
     * the background (null until it is there, and the layout's words are shown meanwhile).
     */
    private fun partnerEngine(lang: String): Built? {
        // a language no longer held (switched off, or a dictionary read again) lets its engine go
        for ((l, b) in partners) if (dictionaries.peekOther(l) !== b.dictionary) partners.remove(l, b)
        val d = dictionaries.peekOther(lang) ?: return null
        partners[lang]?.let { if (it.dictionary === d && it.newPairs == newPairs(lang)) return it }
        if (loadOnCaller) return buildPartner(lang, d, generation)
        if (!partnersBuilding.add(lang)) return null // already on its way
        runInBackground { gen ->
            try {
                if (gen == generation && buildPartner(lang, d, gen) != null) readyListener?.run()
            } finally {
                partnersBuilding.remove(lang)
            }
        }
        return null
    }

    private fun buildPartner(lang: String, d: KdicDictionary, gen: Int): Built? = synchronized(buildLock) {
        val newPairs = newPairs(lang)
        partners[lang]?.let { if (it.dictionary === d && it.newPairs == newPairs) return it }
        val user = store.dictionary(lang)
        // the same rules of the "Next-word suggestions from the new language data" setting as the layout's engine ([engineFor])
        val pairs = if (newPairs || lang !in KdicDictionaries.OLDER_PAIRS) d else dictionaries.forNextWordData(d, false)
        val engine = PredictionEngine(listOf(pairs), user)
        engine.warmUp(fillEveryKey = fillEveryKey, frequentFill = lang !in KdicDictionaries.PAIRS_IN_0_1_15)
        val b = Built(lang, d, newPairs, user, engine)
        synchronized(stateLock) {
            if (gen != generation) return null
            if (partners.size >= KdicDictionaries.MAX_MIX) partners.clear()
            partners[lang] = b
        }
        b
    }

    /**
     * The strip's best word (its first candidate after the typed word) is the word of its key, with either rule: what the
     * middle of the strip offers, a flick on that key inserts. It replaces the key's word if the two differ and comes first.
     * Nothing changes when that word does not continue what was typed (a correction) or is already there.
     */
    private fun putStripTopFirst(out: ArrayList<FlickWord>, typed: String, candidates: List<Candidate>, engine: PredictionEngine, dictionary: KdicDictionary) {
        val top = candidates.firstOrNull { it.kind != CandidateKind.TYPED }?.text ?: return
        if (!engine.continues(typed, top)) return
        val cp = top.codePointAt(typed.length)
        if (!Character.isLetter(cp) && Character.getType(cp) != Character.NON_SPACING_MARK.toInt() && Character.getType(cp) != Character.COMBINING_SPACING_MARK.toInt()) return
        val letter = CaseText.lower(String(Character.toChars(cp)), dictionary.locale)
        val at = out.indexOfFirst { it.letter == letter }
        if (at == 0 && out[0].word == top) return
        if (at >= 0) out.removeAt(at)
        out.add(0, FlickWord(letter, top))
    }

    override fun prepare(languageId: String) {
        if (!dictionaries.isAvailable(languageId)) return
        preparedLanguage = KdicDictionaries.languageOf(languageId)
        runInBackground { gen ->
            if (gen != generation) return@runInBackground // released since: do not build for nobody
            val d = dictionaries.get(languageId) ?: return@runInBackground
            if (gen != generation) return@runInBackground // released while the dictionary was being read
            val had = built
            engineFor(languageId, d, gen)
            if (built !== had && gen == generation) readyListener?.run()
        }
    }

    /** Runs [work] on the background thread (started if need be) with the current [generation]; a failure is dropped. */
    private fun runInBackground(work: (gen: Int) -> Unit) {
        val gen: Int
        val ex = synchronized(stateLock) {
            gen = generation
            executor ?: executorFactory().also { executor = it }
        }
        try {
            ex.execute {
                try {
                    work(gen)
                } catch (_: Throwable) {
                    // the first question will try again
                }
            }
        } catch (_: RejectedExecutionException) {
            // shut down by release(): the next input starts a fresh one
            synchronized(stateLock) { if (gen == generation) executor = null }
        }
    }

    override fun release() {
        val ex: ExecutorService?
        synchronized(stateLock) {
            built = null
            preparedLanguage = null
            partners.clear()
            partnersBuilding.clear()
            generation++
            ex = executor
            executor = null
        }
        ex?.shutdownNow()
    }

    /** The engine built by [prepare] if it is for this dictionary; no waiting, no building. */
    private fun builtFor(languageId: String, dictionary: KdicDictionary): Built? {
        val b = built ?: return null
        val lang = KdicDictionaries.languageOf(languageId)
        return if (b.language == lang && b.dictionary === dictionary && b.newPairs == newPairs(lang)) b else null
    }

    /** The engine for this dictionary, built if need be; kept only if [release] was not called since [gen]. */
    private fun engineFor(languageId: String, dictionary: KdicDictionary, gen: Int = generation): Built = synchronized(buildLock) {
        val lang = KdicDictionaries.languageOf(languageId)
        val user = store.dictionary(lang)
        val newPairs = newPairs(lang)
        built?.let { if (it.language == lang && it.dictionary === dictionary && it.newPairs == newPairs && it.user === user) return it }
        // Hinglish with the setting off: its pairs of 0.1.16; the other languages read or skip the pairs by the flags of [predict]
        val pairs = if (newPairs || lang !in KdicDictionaries.OLDER_PAIRS) dictionary else dictionaries.forNextWordData(dictionary, false)
        val engine = PredictionEngine(listOf(pairs), user)
        engine.warmUp(fillEveryKey = fillEveryKey, frequentFill = lang !in KdicDictionaries.PAIRS_IN_0_1_15)
        val b = Built(lang, dictionary, newPairs, user, engine)
        synchronized(stateLock) { if (gen == generation) built = b }
        b
    }

    /** Whether the engine for [lang] reads the pairs of the dictionary as shipped (only Hinglish's engine depends on it). */
    private fun newPairs(lang: String): Boolean = lang !in KdicDictionaries.OLDER_PAIRS || nextWordData

    /** One engine is built at a time; [release] never takes it. */
    private val buildLock = Any()
}
