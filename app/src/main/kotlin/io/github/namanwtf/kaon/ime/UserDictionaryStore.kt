package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.prediction.UserDictionary
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Runs the store's disk work off the typing thread. */
interface SaveScheduler {
    /** Runs [task] once on a background thread after [delayMs]. Returns a handle: running it cancels the task. */
    fun schedule(delayMs: Long, task: Runnable): Runnable

    /** Runs [task] on a background thread as soon as possible. */
    fun run(task: Runnable)

    /** Stops the thread. A later [schedule] or [run] starts a new one. */
    fun shutdown()
}

/** One daemon thread that exists only while there is something to do (it times out when idle). */
class ThreadSaveScheduler : SaveScheduler {
    private var executor: ScheduledThreadPoolExecutor? = null

    @Synchronized
    private fun ex(): ScheduledThreadPoolExecutor = executor ?: ScheduledThreadPoolExecutor(1) { r ->
        Thread(r, "kaon-learned").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }.also {
        it.setKeepAliveTime(5, TimeUnit.SECONDS)
        it.allowCoreThreadTimeOut(true)
        it.removeOnCancelPolicy = true
        executor = it
    }

    override fun schedule(delayMs: Long, task: Runnable): Runnable {
        val f = ex().schedule(task, delayMs, TimeUnit.MILLISECONDS)
        return Runnable { f.cancel(false) }
    }

    override fun run(task: Runnable) {
        ex().execute(task)
    }

    @Synchronized
    override fun shutdown() {
        executor?.shutdown() // queued tasks still run
        executor = null
    }
}

/**
 * One entry of what the keyboard has learned, and the language ("en") it was learned in: a word, or, when [undoneTo] is set, a
 * correction the user undid (they typed [word], the keyboard changed it to [undoneTo], they changed it back).
 */
data class LearnedWord(val language: String, val word: String, val undoneTo: String? = null)

/**
 * The user's learned words and word pairs, one [UserDictionary] per language, kept in app-private files
 * (`userdict_<language>.txt` in [dir]). The data never leaves the device: there is no network code in the keyboard (the only
 * network code is the settings' user-tapped update check, which sends nothing of this), and the only ways out are the explicit
 * export and import below.
 *
 *  - A language's file is read the first time it is needed.
 *  - [changed] marks a language dirty; the file is written once, [saveDelayMs] after the first change (not on every key),
 *    on the scheduler's thread, via a temporary file and an atomic rename.
 *  - [learningEnabled] switches learning off for every dictionary (incognito and password fields).
 *  - [release] saves and drops the dictionaries from memory when the keyboard is hidden.
 *
 * Thread safety: all methods may be called from any thread.
 */
class UserDictionaryStore(
    private val dir: File,
    private val scheduler: SaveScheduler = ThreadSaveScheduler(),
    private val saveDelayMs: Long = SAVE_DELAY_MS,
    /** Reads a learned-data file; replaced in tests to hold a read in progress. */
    private val readBytes: (File) -> ByteArray = File::readBytes,
) {
    private val lock = Any()
    private val ioLock = Any()
    private val loaded = HashMap<String, UserDictionary>()
    private val dirty = HashSet<String>()
    private var pendingSave: Runnable? = null

    /** Counts [dictionary] calls, so [release] can tell whether the keyboard came back before it freed the memory. */
    private var uses = 0L

    /** False while the current field must not be learned from. */
    @Volatile
    var learningEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            synchronized(lock) { for (d in loaded.values) d.learningEnabled = value }
        }

    /** The language of the keyboard now; plain word lists are imported into it. */
    @Volatile
    var activeLanguage: String = "en"

    /** Counts [clearAll] calls, so a file read that overlapped one is read again instead of bringing back what was cleared. */
    private var clears = 0L

    /**
     * The learned data of [language] (a dictionary language code such as "en"), loaded on first use. The file is read
     * outside the lock, so [changed] and [learningEnabled] (called on the typing thread) never wait for it; two threads that
     * ask at the same moment may both read, and both get the instance that was published first.
     */
    fun dictionary(language: String): UserDictionary {
        val lang = checkedLanguage(language)
        while (true) {
            val epoch = synchronized(lock) {
                uses++
                loaded[lang]?.let { return it }
                clears
            }
            val read = readFile(lang)
            synchronized(lock) {
                if (clears != epoch) return@synchronized // cleared meanwhile: what was read may be gone, read again
                loaded[lang]?.let { return it }
                read.learningEnabled = learningEnabled
                loaded[lang] = read
                return read
            }
        }
    }

    /** [language] learned something: write it soon. */
    fun changed(language: String) {
        synchronized(lock) {
            dirty += checkedLanguage(language)
            if (pendingSave == null) pendingSave = scheduler.schedule(saveDelayMs, Runnable { saveNow() })
        }
    }

    /** Writes everything that changed, now, on the calling thread. */
    fun saveNow() {
        synchronized(ioLock) {
            val work = synchronized(lock) {
                pendingSave?.run() // saving now makes the scheduled save pointless (a no-op when it is the one running)
                pendingSave = null
                val langs = dirty.toList()
                dirty.clear()
                langs.mapNotNull { l -> loaded[l]?.let { l to it.serialize() } }
            }
            for ((lang, bytes) in work) {
                try {
                    writeAtomically(fileFor(lang), bytes)
                } catch (e: java.io.IOException) {
                    synchronized(lock) { dirty += lang } // try again with the next change
                }
            }
        }
    }

    /** The keyboard is hidden: write what changed in the background, and keep everything in memory. */
    fun saveInBackground() {
        val has = synchronized(lock) {
            pendingSave?.run()
            pendingSave = null
            dirty.isNotEmpty()
        }
        if (has) scheduler.run { saveNow() }
    }

    /** The keyboard is hidden for good (or memory is short): save in the background, then free the memory. */
    fun release() {
        val seen = synchronized(lock) {
            pendingSave?.run()
            pendingSave = null
            uses
        }
        scheduler.run {
            saveNow()
            // if the keyboard came back meanwhile, an engine may hold these objects: keep them
            synchronized(lock) { if (dirty.isEmpty() && uses == seen) loaded.clear() }
            scheduler.shutdown()
        }
    }

    // ---- actions for the settings screen (call off the main thread) ----

    /** Languages with learned data, in memory or on disk. */
    fun languages(): List<String> = synchronized(lock) {
        val onDisk = dir.listFiles()?.mapNotNull { f ->
            f.name.takeIf { it.startsWith(PREFIX) && it.endsWith(SUFFIX) }?.removePrefix(PREFIX)?.removeSuffix(SUFFIX)
        }.orEmpty()
        (onDisk + loaded.keys).filter { LANGUAGE.matches(it) }.distinct().sorted()
    }

    /** Number of learned words over all languages (words that are not in a shipped dictionary). */
    fun learnedWordCount(): Int = languages().sumOf { dictionary(it).learnedWords().size }

    /**
     * Everything learned in every language that the user can see and remove: the learned words (not in a shipped dictionary) and
     * the corrections they undid, sorted by word. Reads files: not on the main thread.
     */
    fun learnedWordList(): List<LearnedWord> =
        languages().flatMap { lang ->
            val d = dictionary(lang)
            d.learnedWords().map { LearnedWord(lang, it) } + d.revertedPairs().map { (typed, fixed) -> LearnedWord(lang, typed, fixed) }
        }.sortedWith(compareBy<LearnedWord, String>(String.CASE_INSENSITIVE_ORDER) { it.word }.thenBy { it.word }.thenBy { it.undoneTo.orEmpty() }.thenBy { it.language })

    /**
     * Forgets one learned word (and the word pairs it is part of) of [language], or, with [undoneTo], one undone correction
     * (and nothing else: the word itself stays); true if it was there. Saved soon.
     */
    fun forgetLearnedWord(language: String, word: String, undoneTo: String? = null): Boolean {
        val d = dictionary(language)
        val removed = if (undoneTo != null) d.forgetRevertedPair(word, undoneTo) else d.forget(word)
        if (removed) {
            changed(language)
            if (undoneTo == null) clearListeners.forEach { it.onForgotten(word) }
        }
        return removed
    }

    /** What the keyboard's in-memory helpers (the recent-word boost) must also forget when the user removes learned data. */
    interface ClearListener {
        fun onForgotten(word: String)
        fun onClearedAll()
    }

    private val clearListeners = java.util.concurrent.CopyOnWriteArrayList<ClearListener>()

    fun addClearListener(l: ClearListener) {
        clearListeners.addIfAbsent(l)
    }

    /** Forgets everything learned, in every language, in memory and on disk. */
    fun clearAll() {
        synchronized(ioLock) {
            synchronized(lock) {
                val all = languages()
                for (l in all) loaded[l]?.clear()
                dirty.clear()
                clears++
                pendingSave?.run()
                pendingSave = null
                for (l in all) fileFor(l).delete()
                dir.listFiles()?.filter { it.name.endsWith(TMP_SUFFIX) }?.forEach { it.delete() }
            }
        }
        // told once the words are gone, so what is built again on the news (the swipe lexicon) cannot hold the cleared words
        clearListeners.forEach { it.onClearedAll() }
    }

    /** Writes a backup of everything learned (words, pairs and counters) to [out]. The stream is not closed. */
    fun exportTo(out: OutputStream) {
        saveNow()
        val loadedNow = languages().map { it to dictionary(it) } // reads outside the lock
        val parts = synchronized(lock) { loadedNow.map { (lang, d) -> lang to d.serialize() } }
        val head = ByteBuffer.allocate(MAGIC.size + 4).put(MAGIC).putInt(parts.size).array()
        out.write(head)
        for ((lang, bytes) in parts) {
            val name = lang.toByteArray(Charsets.US_ASCII)
            out.write(ByteBuffer.allocate(4 + name.size + 4).putInt(name.size).put(name).putInt(bytes.size).array())
            out.write(bytes)
        }
        out.flush()
    }

    /**
     * Reads a backup made by [exportTo], a single serialized dictionary, or a plain word list (one word per line, into
     * [activeLanguage]) and merges it into what is learned. Returns how many words were added.
     * Throws [IllegalArgumentException] for a damaged backup or one larger than [MAX_IMPORT_BYTES]; nothing is changed then.
     */
    fun importFrom(input: InputStream): Int {
        val bytes = readLimited(input)
        val before = learnedWordCount()
        val touched = HashSet<String>()
        when {
            startsWith(bytes, MAGIC) -> {
                val parsed = parseContainer(bytes)
                // all or nothing: every part is parsed (into a scratch dictionary) before any of them is merged, so a damaged
                // part in the middle cannot leave the first parts imported
                for ((lang, data) in parsed) {
                    checkedLanguage(lang)
                    UserDictionary.deserialize(data, learningEnabled = false, locale = java.util.Locale.forLanguageTag(lang))
                }
                for ((lang, data) in parsed) {
                    dictionary(lang).load(data, merge = true)
                    touched += lang
                }
            }
            String(bytes, 0, minOf(bytes.size, 16), Charsets.UTF_8).startsWith("KAON-USERDICT") -> {
                dictionary(activeLanguage).load(bytes, merge = true)
                touched += activeLanguage
            }
            else -> {
                dictionary(activeLanguage).importWordList(String(bytes, Charsets.UTF_8))
                touched += activeLanguage
            }
        }
        for (l in touched) changed(l)
        return (learnedWordCount() - before).coerceAtLeast(0)
    }

    // ---- files ----

    private fun fileFor(language: String) = File(dir, "$PREFIX$language$SUFFIX")

    private fun readFile(language: String): UserDictionary {
        val f = fileFor(language)
        val locale = java.util.Locale.forLanguageTag(language) // the same case rules as the dictionary of that language
        val d = try {
            if (f.isFile && f.length() <= MAX_IMPORT_BYTES) UserDictionary.deserialize(readBytes(f), locale = locale) else UserDictionary(locale = locale)
        } catch (e: Exception) {
            UserDictionary(locale = locale) // an unreadable file starts again empty; the next save replaces it
        }
        d.learningEnabled = learningEnabled
        return d
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        dir.mkdirs()
        val tmp = File(dir, target.name + TMP_SUFFIX)
        tmp.writeBytes(bytes)
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= MAX_IMPORT_BYTES) { "backup too large" }
        }
        return out.toByteArray()
    }

    private fun parseContainer(bytes: ByteArray): List<Pair<String, ByteArray>> {
        val b = ByteBuffer.wrap(bytes)
        b.position(MAGIC.size)
        require(b.remaining() >= 4) { "damaged backup" }
        val count = b.getInt()
        require(count in 0..MAX_LANGUAGES) { "damaged backup" }
        val out = ArrayList<Pair<String, ByteArray>>(count)
        repeat(count) {
            require(b.remaining() >= 4) { "damaged backup" }
            val nameLen = b.getInt()
            require(nameLen in 2..MAX_LANGUAGE_LENGTH && b.remaining() >= nameLen + 4) { "damaged backup" }
            val name = ByteArray(nameLen).also { b.get(it) }.toString(Charsets.US_ASCII)
            require(LANGUAGE.matches(name)) { "damaged backup" }
            val len = b.getInt()
            require(len in 0..b.remaining()) { "damaged backup" }
            out += name to ByteArray(len).also { b.get(it) }
        }
        return out
    }

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean =
        bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it] }

    private fun checkedLanguage(language: String): String {
        require(LANGUAGE.matches(language)) { "bad language code" }
        return language
    }

    companion object {
        /** Wait this long after the first unsaved change before writing the file. */
        const val SAVE_DELAY_MS = 30_000L
        /** The largest backup, word list or learned-data file accepted: the engine's own cap, so what is written can be read back. */
        const val MAX_IMPORT_BYTES = UserDictionary.MAX_FILE_BYTES
        private const val MAX_LANGUAGES = 64
        private const val MAX_LANGUAGE_LENGTH = 12
        private const val PREFIX = "userdict_"
        private const val SUFFIX = ".txt"
        private const val TMP_SUFFIX = ".tmp"
        private val LANGUAGE = Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})?")
        private val MAGIC = "KAONLRN1".toByteArray(Charsets.US_ASCII)
    }
}
