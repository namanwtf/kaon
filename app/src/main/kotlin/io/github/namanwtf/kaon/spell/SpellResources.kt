package io.github.namanwtf.kaon.spell

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.ime.KaonPrediction
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KeyCentre
import io.github.namanwtf.kaon.prediction.KeyNeighbours
import io.github.namanwtf.kaon.prediction.PredictionConfig
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.UserDictionary
import io.github.namanwtf.kaon.prediction.neighbours
import io.github.namanwtf.kaon.settings.KaonPrefs

/**
 * The spell checker's words, shared with the keyboard where that costs the keyboard nothing, and let go when idle.
 *
 *  - **Dictionaries.** A dictionary the keyboard holds (the language being typed, or one of the other switched-on languages it
 *    keeps next to it) is used as it is: nothing is read and nothing is held twice. Any other is read for the spell checker
 *    alone ([KdicDictionaries.readUnkept]), never into the keyboard's slots, so what the keyboard holds, and how fast it types,
 *    does not change; at most [MAX_OWN] such copies are held, and a copy goes as soon as the keyboard holds the same language.
 *  - **Learned words and own words** come from the keyboard's store ([KaonPrediction.learnedData]), read only: the spell checker
 *    never learns, never saves and never forgets a word. While the keyboard service runs it decides when they leave memory;
 *    when it does not (another keyboard is in use), the spell checker frees what it read when it is idle.
 *  - **Idle.** [IDLE_MS] after the last request, [CLOSED_MS] after the last session closes, or when Android asks for memory
 *    ([trimMemory]), everything the spell checker holds of its own is dropped ([release]). One delayed message on the main
 *    thread, replaced at each request; no polling, no alarm, nothing that wakes the phone.
 *
 * Nothing here runs before the first unlock: the spell checker service is not direct boot aware, and [lexicon] answers
 * nothing while the phone is locked (see [AppStorage]). Thread safe; dictionaries are read on the caller's thread (Android's
 * binder threads, never the main thread).
 */
class SpellResources internal constructor(
    /** The keyboard's dictionaries (for those it holds, and to read others without keeping them there). */
    private val keyboard: KdicDictionaries,
    /** The user's learned and own words of a language, read only; null when they cannot be read (locked phone, tests). */
    private val learned: (String) -> UserDictionary?,
    /** The user's switched-on layouts and "Learn from your corrections". */
    private val settings: () -> Settings,
    /** The layouts, for which keys neighbour which ([neighboursOf]); null: every substitution costs the same. */
    private val layouts: LayoutRepository?,
    /** Frees the learned words read for the spell checker, when the keyboard is not running (see the class comment). */
    private val releaseLearned: () -> Unit = {},
    /** Runs [Runnable] after a delay, replacing the one posted before; null: no idle release (tests call [release]). */
    private val idle: IdleTimer? = null,
) : SpellLexicons {

    /** The two settings the spell checker reads. */
    class Settings(val enabledLayouts: List<String>, val learnCorrections: Boolean)

    /** One delayed task at a time: [post] replaces the one posted before. */
    interface IdleTimer {
        fun post(delayMs: Long, task: Runnable)
        fun cancel(task: Runnable)
    }

    private val lock = Any()
    private val readLock = Any()
    private val keysLock = Any()

    /** Dictionaries read for the spell checker alone, by language, least recently used first. Guarded by [lock]. */
    private val own = LinkedHashMap<String, KdicDictionary>(4, 0.75f, true)

    /** Languages whose dictionary could not be read: not tried again until [release]. Guarded by [lock]. */
    private val unreadable = HashSet<String>()

    private class Built(
        val main: KdicDictionary, val others: List<KdicDictionary>, val user: UserDictionary?, val ownCorrections: Boolean,
        val lexicon: SpellLexicon,
    )

    /** The lexicons made, by plan; rebuilt when a dictionary or the learned words they use changed. Guarded by [lock]. */
    private val built = LinkedHashMap<SpellLanguages.Plan, Built>()

    private val keys = HashMap<String, KeyNeighbours>()

    @Volatile
    private var learnedRead = false

    private var sessions = 0

    private val releaseTask = Runnable { release() }

    override fun enabledLanguages(): List<String> =
        SpellLanguages.enabledLanguages(settings().enabledLayouts) { keyboard.isAvailable(it) }

    override fun lexicon(plan: SpellLanguages.Plan): SpellLexicon? {
        val main = dictionary(plan.main) ?: return null
        val others = plan.others.mapNotNull { dictionary(it) }
        val user = learned(plan.main)
        if (user != null) learnedRead = true
        val ownCorrections = settings().learnCorrections
        synchronized(lock) {
            built[plan]?.let { b ->
                if (b.main === main && b.user === user && b.ownCorrections == ownCorrections && sameDictionaries(b.others, others)) return b.lexicon
            }
        }
        val engine = PredictionEngine(listOf(main), user, neighboursFor(plan.main), PredictionConfig(), session = null, otherLanguages = others)
        val lexicon = SpellLexicon(plan.main, engine, ownCorrections)
        synchronized(lock) {
            built.remove(plan)
            built[plan] = Built(main, others, user, ownCorrections, lexicon)
            while (built.size > MAX_BUILT) built.remove(built.keys.first())
        }
        return lexicon
    }

    /** The dictionary of [language]: the keyboard's if it holds it, else the spell checker's own copy, read on first use. */
    internal fun dictionary(language: String): KdicDictionary? {
        shared(language)?.let { d ->
            synchronized(lock) { own.remove(language) }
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
                    while (own.size > MAX_OWN) own.remove(own.keys.first())
                }
            }
            return d
        }
    }

    private fun shared(language: String): KdicDictionary? = keyboard.peek(language) ?: keyboard.peekOther(language)

    /** How many dictionaries the spell checker holds of its own (not the keyboard's); for tests and the docs. */
    internal fun ownCount(): Int = synchronized(lock) { own.size }

    private fun sameDictionaries(a: List<KdicDictionary>, b: List<KdicDictionary>): Boolean =
        a.size == b.size && a.indices.all { a[it] === b[it] }

    private fun neighboursFor(language: String): KeyNeighbours {
        val repo = layouts ?: return KeyNeighbours.NONE
        synchronized(keysLock) {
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
     * Drops everything the spell checker holds of its own: its dictionary copies, the lexicons, and (when the keyboard is not
     * running) the learned words it read. The keyboard's dictionaries and, while it runs, its learned words are not touched.
     */
    fun release() {
        synchronized(lock) {
            own.clear()
            built.clear()
            unreadable.clear()
        }
        synchronized(keysLock) { keys.clear() }
        if (learnedRead && !SpellCheckGate.keyboardRunning) {
            learnedRead = false
            runCatching { releaseLearned() }
        }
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
            var ownWordsTried = false
            // made once, after the unlock (KaonPrefs.from also keeps the copy for before the unlock in step: not per word)
            var prefs: KaonPrefs? = null
            return SpellResources(
                keyboard = KaonPrediction.dictionaries(app),
                learned = { language ->
                    if (!AppStorage.isUnlocked(app)) {
                        null
                    } else {
                        // the user's own words first (read now, on this thread), so the learned words come with them
                        if (!ownWordsTried) {
                            ownWordsTried = true
                            runCatching { KaonPrediction.ownWords(app).read() }
                        }
                        runCatching { KaonPrediction.learnedData(app).dictionary(language) }.getOrNull()
                    }
                },
                settings = {
                    if (!AppStorage.isUnlocked(app)) {
                        Settings(emptyList(), false)
                    } else {
                        val p = prefs ?: KaonPrefs.from(app).also { prefs = it }
                        Settings(p.enabledLayouts, p.learnCorrections)
                    }
                },
                layouts = LayoutRepository(AssetLayoutSource(app.assets)),
                releaseLearned = { KaonPrediction.learnedData(app).release() },
                idle = timer,
            )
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
