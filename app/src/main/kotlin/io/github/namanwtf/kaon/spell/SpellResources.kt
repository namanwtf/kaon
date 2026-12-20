package io.github.namanwtf.kaon.spell

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.ime.KaonPrediction
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KeyCentre
import io.github.namanwtf.kaon.prediction.KeyNeighbours
import io.github.namanwtf.kaon.prediction.neighbours
import io.github.namanwtf.kaon.settings.KaonPrefs

/**
 * The spell checker's words, shared with the keyboard where that costs the keyboard nothing, and let go when idle.
 *
 *  - **Dictionaries.** A dictionary the keyboard holds (the language being typed, or one of the other switched-on languages it
 *    keeps next to it) is used as it is: nothing is read and nothing is held twice. Any other is read for the spell checker
 *    alone ([KdicDictionaries.readUnkept]), never into the keyboard's slots, so what the keyboard holds, and how fast it types,
 *    does not change. At most [MAX_OWN] such copies are held in all (the lexicons made only use those, or the keyboard's), and
 *    a copy goes as soon as the keyboard holds the same language.
 *  - **Learned words and own words** are never read for suggestions. Only with "Spell checker: accept my learned words" on
 *    ([Settings.acceptLearned], off by default) does [learnedWord] say whether a word is one the user taught Kaon, and the app's
 *    answers that from memory alone: the keyboard's learned words only if the keyboard has them in memory already (nothing is
 *    read or kept for the spell checker, so the keyboard still frees them when it is hidden), the user's own words from their
 *    small store. With the setting off nothing of either is touched.
 *  - **Idle.** [IDLE_MS] after the last request, [CLOSED_MS] after the last session closes, or when Android asks for memory
 *    ([trimMemory]), everything the spell checker holds of its own is dropped ([release]). One delayed message on the main
 *    thread, replaced at each request; no polling, no alarm, nothing that wakes the phone.
 *
 * Nothing here runs before the first unlock: the spell checker service is not direct boot aware, and the session answers
 * nothing while the phone is locked (see [AppStorage]). Thread safe; dictionaries are read on the caller's thread (Android's
 * binder threads, never the main thread).
 */
class SpellResources internal constructor(
    /** The keyboard's dictionaries (for those it holds, and to read others without keeping them there). */
    private val keyboard: KdicDictionaries,
    /**
     * Asked only with [Settings.acceptLearned] on: whether the user taught Kaon this word of this language (a learned or own
     * word), from memory only. Never a source of suggestions.
     */
    private val learnedWord: (language: String, word: String) -> Boolean,
    /** The user's switched-on layouts and "Spell checker: accept my learned words". */
    private val settings: () -> Settings,
    /** The layouts, for which keys neighbour which ([neighboursOf]); null: every substitution costs the same. */
    private val layouts: LayoutRepository?,
    /** Runs [Runnable] after a delay, replacing the one posted before; null: no idle release (tests call [release]). */
    private val idle: IdleTimer? = null,
) : SpellLexicons {

    /**
     * The settings the spell checker reads: the switched-on layouts, "Spell checker: accept my learned words", and the sentence
     * checks of "Fix it's/its-like pairs by the sentence" ([pairs]) and "Light grammar fixes" ([grammar]).
     */
    class Settings(
        val enabledLayouts: List<String>, val acceptLearned: Boolean = false, val pairs: Boolean = false, val grammar: Boolean = false,
        val deFr: Boolean = false,
    )

    /** One delayed task at a time: [post] replaces the one posted before. */
    interface IdleTimer {
        fun post(delayMs: Long, task: Runnable)
        fun cancel(task: Runnable)
    }

    private val lock = Any()
    private val readLock = Any()
    private val keysLock = Any()

    /**
     * Dictionaries read for the spell checker alone, by language, least recently used first: every copy of its own it holds
     * (a lexicon in [built] only ever uses these or the keyboard's). Guarded by [lock].
     */
    private val own = LinkedHashMap<String, KdicDictionary>(4, 0.75f, true)

    /** Languages whose dictionary could not be read: not tried again until [release]. Guarded by [lock]. */
    private val unreadable = HashSet<String>()

    /** A lexicon made, with the dictionaries it uses, by language. */
    private class Built(val dictionaries: List<Pair<String, KdicDictionary>>, val lexicon: SpellLexicon) {
        fun uses(d: KdicDictionary) = dictionaries.any { it.second === d }
    }

    /** The lexicons made, by plan, least recently used first. Guarded by [lock]. */
    private val built = LinkedHashMap<SpellLanguages.Plan, Built>(4, 0.75f, true)

    private val keys = HashMap<String, KeyNeighbours>()

    /** The [io.github.namanwtf.kaon.keyboard.custom.CustomLayoutStore.version] [keys] were made at: a saved edit makes them again. */
    private var keysVersion = io.github.namanwtf.kaon.keyboard.custom.CustomLayoutStore.version

    private var sessions = 0

    private val releaseTask = Runnable { release() }

    override fun sentenceChecks(): SentenceChecks = settings().let { SentenceChecks(it.pairs, it.grammar, it.pairs && it.deFr) }

    override fun enabledLanguages(): List<String> =
        SpellLanguages.enabledLanguages(settings().enabledLayouts) { keyboard.isAvailable(it) }

    override fun lexicon(plan: SpellLanguages.Plan): SpellLexicon? {
        val accept = settings().acceptLearned
        // the lexicon made before, while its dictionaries are still the ones to use: nothing is looked up or read again
        synchronized(lock) {
            val b = built[plan]
            if (b != null) {
                if (b.lexicon.acceptsLearned == accept && isCurrent(b)) return b.lexicon
                built.remove(plan)
            }
        }
        val main = dictionary(plan.main) ?: return null
        val dictionaries = ArrayList<Pair<String, KdicDictionary>>(1 + plan.others.size)
        dictionaries += plan.main to main
        for (o in plan.others) dictionary(o)?.let { dictionaries += o to it }
        val language = plan.main
        val learned: ((String) -> Boolean)? = if (accept) ({ w: String -> learnedWord(language, w) }) else null
        val lexicon = SpellLexicon(language, main, dictionaries.drop(1).map { it.second }, neighboursFor(language), learned)
        synchronized(lock) {
            val b = Built(dictionaries, lexicon)
            // kept only while every copy it uses is still held (another call may have let one go meanwhile)
            if (isCurrent(b)) {
                built[plan] = b
                while (built.size > MAX_BUILT) built.remove(built.keys.first())
            }
            // the keyboard's dictionaries a lexicon holds are not counted as the spell checker's: drop those it no longer holds
            built.values.removeAll { !isCurrent(it) }
        }
        return lexicon
    }

    /** True if each dictionary [b] uses is still the one to use: the keyboard's, or the spell checker's own copy. Under [lock]. */
    private fun isCurrent(b: Built): Boolean = b.dictionaries.all { (lang, d) ->
        val shared = shared(lang)
        if (shared != null) shared === d else own[lang] === d
    }

    /** The dictionary of [language]: the keyboard's if it holds it, else the spell checker's own copy, read on first use. */
    internal fun dictionary(language: String): KdicDictionary? {
        shared(language)?.let { d ->
            synchronized(lock) { dropOwn(language) }
            return d
        }
        synchronized(lock) {
            own[language]?.let { return it }
            if (language in unreadable) return null
        }
        // one read at a time: two apps asking at once read the file once
        synchronized(readLock) {
            shared(language)?.let { return it }
            synchronized(lock) { own[language]?.let { return it } }
            val d = keyboard.readUnkept(language)
            synchronized(lock) {
                if (d == null) {
                    unreadable += language
                } else {
                    own[language] = d
                    while (own.size > MAX_OWN) dropOwn(own.keys.first())
                }
            }
            return d
        }
    }

    /** Lets go of the own copy of [language] and of every lexicon using it. Under [lock]. */
    private fun dropOwn(language: String) {
        val d = own.remove(language) ?: return
        built.values.removeAll { it.uses(d) }
    }

    private fun shared(language: String): KdicDictionary? = keyboard.peek(language) ?: keyboard.peekOther(language)

    /** How many dictionaries the spell checker holds of its own (not the keyboard's); for tests and the docs. */
    internal fun ownCount(): Int = synchronized(lock) { own.size }

    /**
     * Every dictionary the spell checker keeps from being freed, its own copies and those its lexicons use that the keyboard
     * no longer holds (for tests: at most [MAX_OWN] after any call).
     */
    internal fun heldCount(): Int = synchronized(lock) {
        val held = java.util.IdentityHashMap<KdicDictionary, Unit>()
        for (d in own.values) held[d] = Unit
        for (b in built.values) for ((lang, d) in b.dictionaries) if (shared(lang) !== d) held[d] = Unit
        held.size
    }

    private fun neighboursFor(language: String): KeyNeighbours {
        val repo = layouts ?: return KeyNeighbours.NONE
        synchronized(keysLock) {
            val version = io.github.namanwtf.kaon.keyboard.custom.CustomLayoutStore.version
            if (version != keysVersion) {
                // a layout of the user's own was saved or deleted: its keys are read again
                keysVersion = version
                keys.clear()
                repo.invalidate()
            }
            keys[language]?.let { return it }
            val enabled = settings().enabledLayouts
            val id = enabled.firstOrNull { KdicDictionaries.languageOf(it) == language && repo.getOrNull(it)?.isLetterPage == true }
                ?: runCatching { repo.languageIds }.getOrDefault(emptyList()).firstOrNull { KdicDictionaries.languageOf(it) == language }
            val nb = id?.let { repo.getOrNull(it) }?.let { neighboursOf(it) } ?: KeyNeighbours.NONE
            keys[language] = nb
            return nb
        }
    }

    // ---- lifetime ----

    /** A request came in or was answered: the idle release waits [IDLE_MS] from now. */
    fun touch() {
        idle?.post(IDLE_MS, releaseTask)
    }

    fun sessionOpened() {
        synchronized(lock) { sessions++ }
        touch()
    }

    fun sessionClosed() {
        val none = synchronized(lock) {
            sessions = maxOf(0, sessions - 1)
            sessions == 0
        }
        if (none) idle?.post(CLOSED_MS, releaseTask)
    }

    /** Android asks for memory: let go now. */
    fun trimMemory() {
        idle?.cancel(releaseTask)
        release()
    }

    /**
     * Drops everything the spell checker holds of its own: its dictionary copies and the lexicons. The keyboard's dictionaries
     * and learned words are not touched (the spell checker never holds the learned words).
     */
    fun release() {
        synchronized(lock) {
            own.clear()
            built.clear()
            unreadable.clear()
        }
        synchronized(keysLock) { keys.clear() }
    }

    companion object {
        /** How long after the last request the spell checker lets go of its words. */
        const val IDLE_MS = 60_000L

        /** How long after the last session closed (no app is checking any more). */
        const val CLOSED_MS = 10_000L

        /** Dictionaries read for the spell checker alone (about 0.2 to 0.7 MB each). */
        const val MAX_OWN = 3

        private const val MAX_BUILT = 4

        @Volatile
        private var instance: SpellResources? = null

        /** The process's spell checker words (one for all sessions). */
        fun get(context: Context): SpellResources = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext ?: context).also { instance = it }
        }

        private fun create(app: Context): SpellResources {
            val main = Handler(Looper.getMainLooper())
            val timer = object : IdleTimer {
                override fun post(delayMs: Long, task: Runnable) {
                    main.removeCallbacks(task)
                    main.postDelayed(task, delayMs)
                }

                override fun cancel(task: Runnable) = main.removeCallbacks(task)
            }
            // made once, after the unlock (KaonPrefs.from also keeps the copy for before the unlock in step: not per word)
            var prefs: KaonPrefs? = null
            return SpellResources(
                keyboard = KaonPrediction.dictionaries(app),
                learnedWord = { language, word -> AppStorage.isUnlocked(app) && learnedInMemory(app, language, word) },
                settings = {
                    if (!AppStorage.isUnlocked(app)) {
                        Settings(emptyList(), false)
                    } else {
                        val p = prefs ?: KaonPrefs.from(app).also { prefs = it }
                        Settings(p.enabledLayouts, p.spellAcceptLearned, p.pairsBySentence, p.lightGrammar, p.pairsDeFr)
                    }
                },
                // the keys next to each other of the layout in use, a layout of the user's own too (its base before the unlock)
                layouts = io.github.namanwtf.kaon.keyboard.custom.UserLayouts.repository(app),
                idle = timer,
            )
        }

        /**
         * Whether the user taught Kaon [word] in [language], from memory only (asked only with the setting on):
         *  - learned words: only if the keyboard has that language's learned words in memory now
         *    ([io.github.namanwtf.kaon.ime.UserDictionaryStore.peek]); nothing is read, made or counted as a use, so the keyboard
         *    still frees them when it is hidden. Not in memory (another keyboard in use, or not typed in that language lately):
         *    no learned word counts.
         *  - own words: from their store's memory ([io.github.namanwtf.kaon.shortcuts.OwnWordsStore.now]), which reads its
         *    small file in the background the first time, and while it cannot be opened tries again at most every
         *    [io.github.namanwtf.kaon.shortcuts.OwnWordsStore.RETRY_MS] (never on every word).
         */
        private fun learnedInMemory(app: Context, language: String, word: String): Boolean {
            val learned = runCatching { KaonPrediction.learnedDataIfMade()?.peek(language)?.isLearnedWord(word) == true }.getOrDefault(false)
            if (learned) return true
            return runCatching { KaonPrediction.ownWords(app).now().wordsFor(language).any { it.equals(word, ignoreCase = true) } }.getOrDefault(false)
        }

        /**
         * Which letters neighbour which on [layout] (its letter keys, rows stretched to the same width as on screen): a slip to a
         * neighbouring key costs less, as when typing. Too few letters (a pad): none.
         */
        internal fun neighboursOf(layout: KeyboardLayout): KeyNeighbours {
            val letters = ArrayList<Char>()
            val centres = ArrayList<KeyCentre>()
            for ((r, row) in layout.rows.withIndex()) {
                val total = row.totalWeight
                if (total <= 0f) continue
                var x = 0f
                for (k in row.keys) {
                    val t = k.text
                    if (k.type == KeyType.LETTER && t.length == 1 && t[0].isLetter()) {
                        letters += t[0].lowercaseChar()
                        centres += KeyCentre((x + k.weight / 2f) / total * 10f, r.toFloat())
                    }
                    x += k.weight
                }
            }
            return if (letters.size < MIN_LETTERS) KeyNeighbours.NONE else neighbours(letters, centres)
        }

        private const val MIN_LETTERS = 10
    }
}
