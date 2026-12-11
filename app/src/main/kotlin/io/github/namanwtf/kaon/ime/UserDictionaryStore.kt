package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.prediction.UserDictionary
import io.github.namanwtf.kaon.vault.LearnedDataUnavailable
import io.github.namanwtf.kaon.vault.SealedDataLost
import io.github.namanwtf.kaon.vault.SealedFormat
import io.github.namanwtf.kaon.vault.Sealer
import io.github.namanwtf.kaon.vault.VaultUnavailable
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
data class LearnedWord(val language: String, val word: String, val undoneTo: String? = null, val fixedTo: String? = null)

/**
 * The user's learned words and word pairs, one [UserDictionary] per language, kept in app-private files in [dir]. The data never
 * leaves the device: there is no network code in the keyboard (the only network code is the settings' user-tapped update check,
 * which sends nothing of this), and the only ways out are the explicit export and import below.
 *
 *  - With a [sealer] (the keyboard's, see `Vault`) a language's file is `userdict_<language>.sealed`, encrypted (AES-256-GCM,
 *    see docs/PRIVACY.md). A plain `userdict_<language>.txt` of 0.1.8 is read the first time the language is needed, merged
 *    in, and deleted once the sealed file is written (the next save, which this schedules); [migratePlainFiles] does that
 *    for every plain file once, in the background, when the keyboard's store is made, so that a language no longer enabled
 *    does not stay in plain text. A sealed file that can never be
 *    opened again (key gone, damaged) starts fresh, once; one that cannot be opened now (the Keystore failed) is **held**: left
 *    alone, never written over, and the language is learned in memory meanwhile. A held language is read again as soon as the
 *    sealer is ready ([retryHeld], which the keyboard calls when a field starts, and any background [dictionary] call): what
 *    the file holds is merged with what was learned meanwhile, what was removed meanwhile stays removed, and it is saved.
 *  - [dictionaryNow] is for the main thread: it never reads a file. A language not read yet gets an empty dictionary at once
 *    that learns in memory; the file is read in the background and merged into it, as for a held language.
 *  - Without a sealer (tests, previews) the file is the plain `userdict_<language>.txt`, as in 0.1.8.
 *  - [inMemory] (the keyboard before the first unlock after a restart): no file at all, nothing read or written; what the
 *    dictionaries hold is gone with the store.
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
    /** Encrypts the files; null keeps them in plain text (tests and previews only: the keyboard always passes one). */
    private val sealer: Sealer? = null,
    /** A clock in milliseconds, for the pause between reads of a held file that keeps failing. */
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    /** False: [dir] is never touched, no file is read or written ([inMemory]). */
    private val persistent: Boolean = true,
    /** Reads a learned-data file; replaced in tests to hold a read in progress (last, for a trailing lambda). */
    private val readBytes: (File) -> ByteArray = File::readBytes,
) {
    private val lock = Any()
    private val ioLock = Any()
    private val loaded = HashMap<String, UserDictionary>()
    private val dirty = HashSet<String>()

    /** Languages whose sealed file could not be opened now (the Keystore failed): never written, so nothing on disk is lost. */
    private val held = HashSet<String>()

    /** Languages given out by [dictionaryNow] before their file was read: learned in memory, never written until it is. */
    private val unread = HashSet<String>()

    /**
     * What the user removed from a held or unread language, or from one whose file was not read at all ([forgetTaughtWord]):
     * removed from the file's words too when they are merged in (or, for a file not read at all, at the next save).
     */
    private val removedMeanwhile = HashMap<String, MutableList<Pair<String, String?>>>()

    /**
     * A held file that failed again while the key was ready (the file itself could not be read) is not read again before
     * this time; the pause doubles from [RETRY_MIN_MS] up to [RETRY_MAX_MS] while it keeps failing, and starts again once
     * nothing is held.
     */
    private var heldRetryAt = 0L
    private var heldRetryDelay = RETRY_MIN_MS

    /**
     * The same pause for [purgeUnread], kept apart: a file that cannot be written back (a full disk) does not delay reading a
     * held language, nor the other way round. Starts again at [RETRY_MIN_MS] once a write back succeeds.
     */
    private var purgeRetryAt = 0L
    private var purgeRetryDelay = RETRY_MIN_MS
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

    /**
     * Checks the user's corrections in a backup being imported ([importFrom]) as the keyboard checks those it learns
     * (`CorrectionRules`): given the language, the check of its pairs, asked once per language and import (so what it needs,
     * such as dictionaries, is read once); that check, given the pair (lower case) and the dictionary the backup brings for
     * that language, returns false to drop the pair. Null keeps every pair (tests); the app sets it.
     */
    @Volatile
    var correctionCheck: ((language: String) -> (typed: String, meant: String, imported: UserDictionary) -> Boolean)? = null

    /** The language of the keyboard now; plain word lists are imported into it. */
    @Volatile
    var activeLanguage: String = "en"

    /**
     * The words the user added by hand for a language (theirs and those for every language; see `OwnWordsStore`), given to each
     * dictionary when it is made and again on [ownWordsChanged]. Must answer from memory at once (it is asked under this store's
     * lock). Null (tests): none. They are never written to this store's files ([UserDictionary.setOwnWords]).
     */
    @Volatile
    var ownWords: ((language: String) -> Collection<String>)? = null

    /** The user's own words changed (or were read): every dictionary in memory takes them again. */
    fun ownWordsChanged() {
        val all = synchronized(lock) { loaded.entries.map { it.key to it.value } }
        for ((lang, d) in all) giveOwnWords(lang, d)
    }

    private fun giveOwnWords(language: String, d: UserDictionary) {
        val source = ownWords ?: return
        d.setOwnWords(source(language))
    }

    /** Counts [clearAll] calls, so a file read that overlapped one is read again instead of bringing back what was cleared. */
    private var clears = 0L

    /**
     * Counts the files [purgeUnread] wrote back without what the user removed (its notes then gone), so a first read that
     * overlapped one is read again instead of bringing back the old file's words.
     */
    private var purges = 0L

    /** Counts what the user removed (a word forgotten, everything cleared): see [removalEpoch]. */
    private var removals = 0L

    /**
     * Changes whenever the user removes learned data, before it is removed: a learned word forgotten (asking to forget a word
     * that was not learned changes nothing), everything cleared. Something held to be learned later
     * (a word typed while its dictionary was loading) is not learned once this changed.
     */
    val removalEpoch: Long get() = synchronized(lock) { removals }

    /**
     * The learned data of [language] (a dictionary language code such as "en"), loaded on first use. Reads the file, so call it
     * off the main thread ([dictionaryNow] is for the main thread). The file is read outside the lock, so [changed] and
     * [learningEnabled] (called on the typing thread) never wait for it; two threads that ask at the same moment may both read,
     * and both get the instance that was published first. A language that was given out unread, or is held while the sealer is
     * now ready, is read now and merged into the instance already given out.
     */
    fun dictionary(language: String): UserDictionary {
        val lang = checkedLanguage(language)
        while (true) {
            val (epoch, purged, existing) = synchronized(lock) {
                uses++
                val d = loaded[lang]
                if (d != null && lang !in unread && !(lang in held && heldMayRetry())) return d
                Triple(clears, purges, d)
            }
            val result = readFile(lang)
            synchronized(lock) {
                if (clears != epoch) return@synchronized // cleared meanwhile: what was read may be gone, read again
                val current = loaded[lang]
                if (current == null) {
                    // a file written back by the save without what the user removed, after this read: its notes are gone, so
                    // what was read may still hold those words: read again
                    if (purges != purged) return@synchronized
                    val read = result.dictionary
                    // what the user removed before the file was ever read ([forgetTaughtWord]) stays removed, on disk too
                    val dropped = !result.hold && removedMeanwhile.remove(lang)?.let { applyRemoved(read, it) } == true
                    read.learningEnabled = learningEnabled
                    giveOwnWords(lang, read)
                    loaded[lang] = read
                    if (result.hold) hold(lang) else held -= lang
                    // a plain file to replace with a sealed one, or a sealed one that never opens again: written at the next save
                    if (result.rewrite || dropped) markDirty(lang)
                    return read
                }
                if (current !== existing || (lang !in unread && lang !in held)) {
                    if (lang !in unread && lang !in held) return current // another thread filled it in meanwhile
                    return@synchronized // replaced meanwhile: read again
                }
                unread -= lang
                if (result.hold) {
                    hold(lang) // still cannot be opened: keep learning in memory
                    return current
                }
                // what the file holds, without what was removed meanwhile, merged into what was learned meanwhile: a word
                // removed and then learned again before the file was read is kept (only the file's copy is removed)
                val fromFile = result.dictionary
                val dropped = removedMeanwhile.remove(lang)?.let { applyRemoved(fromFile, it) } == true
                current.load(fromFile.serialize(), merge = true)
                held -= lang
                if (held.isEmpty()) heldRetryDelay = RETRY_MIN_MS
                if (result.rewrite || dropped || lang in dirty) markDirty(lang)
                return current
            }
        }
    }

    /**
     * The learned data of [language] if it is in memory and read already ([isRead]), else null: never reads a file, never
     * makes a dictionary and does not count as a use, so it never keeps [release] from freeing the memory. For the spell
     * checker, which must not load learned words for itself (docs/SPELLCHECK.md).
     */
    fun peek(language: String): UserDictionary? {
        val lang = checkedLanguage(language)
        return synchronized(lock) { loaded[lang]?.takeIf { lang !in unread && lang !in held } }
    }

    /** True if [language]'s learned data has been read (and is not held: the Keystore ready), as [dictionary] gives it. */
    fun isRead(language: String): Boolean {
        val lang = checkedLanguage(language)
        return synchronized(lock) { lang in loaded && lang !in unread && lang !in held }
    }

    /**
     * True if [dictionary] would read [language]'s file now: never read, given out unread, or held while the sealer is ready
     * again. A language held while it is not (the Keystore before the first unlock) is false: reading it would hold it again.
     */
    fun readsNow(language: String): Boolean {
        val lang = checkedLanguage(language)
        return synchronized(lock) { lang !in loaded || lang in unread || (lang in held && heldMayRetry()) }
    }

    /**
     * The learned data of [language] for the main thread: never reads a file and never waits for the Keystore. A language not
     * read yet gets an empty dictionary at once, which learns in memory; its file is read in the background and merged in.
     */
    fun dictionaryNow(language: String): UserDictionary {
        val lang = checkedLanguage(language)
        val d = synchronized(lock) {
            uses++
            loaded[lang]?.let { return it }
            UserDictionary(locale = java.util.Locale.forLanguageTag(lang)).also {
                it.learningEnabled = learningEnabled
                giveOwnWords(lang, it)
                loaded[lang] = it
                unread += lang
            }
        }
        scheduler.run { runCatching { dictionary(lang) } }
        return d
    }

    /**
     * Reads the held languages again, in the background, when the sealer is ready (the keyboard calls this when a field
     * starts). Does nothing (and costs nothing) when no language is held.
     */
    fun retryHeld() {
        val langs = synchronized(lock) { if (held.isEmpty() || !heldMayRetry()) return else held.toList() }
        scheduler.run { for (l in langs) runCatching { dictionary(l) } }
    }

    /** A held language may be read again now: the key is ready and no pause after a failed read is running (under [lock]). */
    private fun heldMayRetry(): Boolean = sealer?.isReady == true && nowMs() >= heldRetryAt

    /**
     * [lang] could not be read now (under [lock]). When the key was ready, the file itself failed: wait before reading it
     * again, longer each time. A failure while the key was not ready waits only for the key ([Sealer.isReady]).
     */
    private fun hold(lang: String) {
        held += lang
        if (sealer?.isReady == true) {
            heldRetryAt = nowMs() + heldRetryDelay
            heldRetryDelay = (heldRetryDelay * 2).coerceAtMost(RETRY_MAX_MS)
        }
    }

    /** Removes from [d] (a file's words) what the user removed meanwhile ([noteRemoved]); true if anything went. */
    private fun applyRemoved(d: UserDictionary, removals: List<Pair<String, String?>>): Boolean {
        var any = false
        for ((word, undoneTo) in removals) {
            val gone = when {
                undoneTo == null -> d.forget(word)
                undoneTo == ALL_UNDONE -> d.forgetRevertedFor(word)
                // only a word the user taught that language: its dictionary's words (and the corrections into them) stay
                undoneTo == LEARNED -> d.isLearnedWord(word) && d.forget(word)
                // one of the user's corrections (an empty word: every one into that word)
                undoneTo.startsWith(FIXED) && word.isEmpty() -> d.forgetCorrectionsTo(undoneTo.substring(1))
                undoneTo.startsWith(FIXED) -> d.forgetCorrection(word, undoneTo.substring(1))
                undoneTo == SLIP -> d.unlearnSlip(word)
                else -> d.forgetRevertedPair(word, undoneTo)
            }
            if (gone) any = true
        }
        return any
    }

    /** Marks [lang] dirty and schedules the save (under [lock]). */
    private fun markDirty(lang: String) {
        dirty += lang
        if (pendingSave == null) pendingSave = scheduler.schedule(saveDelayMs, Runnable { saveNow() })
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
        if (!persistent) {
            synchronized(lock) {
                pendingSave?.run()
                pendingSave = null
                dirty.clear()
            }
            return
        }
        synchronized(ioLock) {
            val work = synchronized(lock) {
                pendingSave?.run() // saving now makes the scheduled save pointless (a no-op when it is the one running)
                pendingSave = null
                // a held or unread language must not overwrite the file it could not open (or has not read): it stays dirty
                val langs = dirty.filter { it !in held && it !in unread }
                dirty.removeAll(langs.toSet())
                langs.mapNotNull { l -> loaded[l]?.let { l to it.serialize() } }
            }
            for ((lang, bytes) in work) {
                try {
                    writeAtomically(fileFor(lang), if (sealer != null) sealer.seal(bytes, label(lang)) else bytes)
                    if (sealer != null) plainFileFor(lang).delete() // migrated: the plain copy of 0.1.8 goes
                } catch (e: java.io.IOException) {
                    synchronized(lock) { dirty += lang } // try again with the next change
                } catch (e: VaultUnavailable) {
                    synchronized(lock) { dirty += lang } // the key could not be used now: try again with the next change
                }
            }
            purgeUnread() // (after the regular writes, which nothing here can stop)
        }
    }

    /**
     * The files [purgeUnread] may read now: the key ready (no Keystore call that may take long or fail before the first unlock)
     * and no pause after a failed write back running ([purgeRetryAt]) (under [lock]).
     */
    private fun purgeMayRun(): Boolean = persistent && (sealer == null || sealer.isReady) && nowMs() >= purgeRetryAt

    /** True if [purgeUnread] has a file to write back now (under [lock]). */
    private fun purgeDue(): Boolean = removedMeanwhile.keys.any { it !in loaded } && purgeMayRun()

    /**
     * The words the user removed from a language whose file was not read at all ([forgetTaughtWord]): the file is read here
     * (in the save, never on the main thread), the words dropped and the file written back; it is not kept in memory. A file
     * that cannot be opened now keeps them noted until a later save (under [ioLock]).
     */
    private fun purgeUnread() {
        val work = synchronized(lock) {
            if (!purgeMayRun()) return
            removedMeanwhile.filterKeys { it !in loaded }.map { (l, list) -> l to list.toList() }
        }
        for ((lang, removals) in work) {
            val ok = try {
                val result = readFile(lang)
                if (!result.hold && (applyRemoved(result.dictionary, removals) || result.rewrite)) {
                    val bytes = result.dictionary.serialize()
                    writeAtomically(fileFor(lang), if (sealer != null) sealer.seal(bytes, label(lang)) else bytes)
                    if (sealer != null) plainFileFor(lang).delete()
                }
                !result.hold
            } catch (e: Exception) {
                false // (the file or the key failed: tried again later)
            }
            synchronized(lock) {
                if (!ok) {
                    // the notes stay; the next try waits, longer each time while it keeps failing (its own pause, as a held file has)
                    purgeRetryAt = nowMs() + purgeRetryDelay
                    purgeRetryDelay = (purgeRetryDelay * 2).coerceAtMost(RETRY_MAX_MS)
                    return
                }
                purgeRetryDelay = RETRY_MIN_MS
                // (read meanwhile: the read took them, applying them again changes nothing)
                val list = removedMeanwhile[lang] ?: return@synchronized
                if (lang in loaded) return@synchronized
                list.subList(0, minOf(removals.size, list.size)).clear()
                if (list.isEmpty()) removedMeanwhile.remove(lang)
                purges++
            }
        }
    }

    /** The keyboard is hidden: write what changed in the background, and keep everything in memory. */
    fun saveInBackground() {
        val has = synchronized(lock) {
            pendingSave?.run()
            pendingSave = null
            dirty.isNotEmpty() || purgeDue()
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
            synchronized(lock) {
                if (dirty.none { it !in held && it !in unread } && uses == seen) {
                    loaded.clear()
                    held.clear() // read (and tried) again next time; what was learned in memory meanwhile cannot be kept
                    heldRetryAt = 0L
                    heldRetryDelay = RETRY_MIN_MS
                    unread.clear()
                    dirty.clear()
                    // what the user removed stays noted (a file the save could not open or write keeps the words until it
                    // can): the next read, or a later save, drops them
                }
            }
            scheduler.shutdown()
        }
    }

    /**
     * Moves every plain `userdict_<language>.txt` of 0.1.8 in [dir] to its sealed file, once per store, on [background] (the
     * keyboard passes the learned-data key's own background thread): also the file of a language that is no longer enabled,
     * which nothing would read again. The same rules as a language read when it is needed: a plain file is deleted only after
     * its sealed copy is written; a language whose sealed file cannot be opened now (held) is not written, so its plain file
     * stays until a later start; a sealed copy that cannot be written now (the key is not usable) leaves the plain file too.
     * Does nothing without a [sealer] (the plain file is then the store's own format).
     */
    fun migratePlainFiles(background: (Runnable) -> Unit) {
        if (sealer == null || !persistent) return
        synchronized(lock) {
            if (migrationStarted) return
            migrationStarted = true
        }
        background(Runnable {
            val plain = dir.listFiles()?.mapNotNull { f ->
                val n = f.name
                if (f.isFile && n.startsWith(PREFIX) && n.endsWith(SUFFIX)) n.removePrefix(PREFIX).removeSuffix(SUFFIX).takeIf { LANGUAGE.matches(it) } else null
            }.orEmpty()
            if (plain.isEmpty()) return@Runnable
            for (lang in plain) runCatching { dictionary(lang) } // read, merged with any sealed file, and marked to be written
            saveNow() // written sealed, then each plain file deleted (a held language is not written: its plain file stays)
        })
    }

    private var migrationStarted = false

    // ---- actions for the settings screen (call off the main thread) ----

    /** Languages with learned data, in memory or on disk. */
    fun languages(): List<String> = synchronized(lock) {
        val onDisk = dir.listFiles()?.mapNotNull { f ->
            val n = f.name
            when {
                !n.startsWith(PREFIX) -> null
                n.endsWith(SUFFIX) -> n.removePrefix(PREFIX).removeSuffix(SUFFIX)
                n.endsWith(SEALED_SUFFIX) -> n.removePrefix(PREFIX).removeSuffix(SEALED_SUFFIX)
                else -> null
            }
        }.orEmpty()
        (onDisk + loaded.keys).filter { LANGUAGE.matches(it) }.distinct().sorted()
    }

    /**
     * Every language with learned data and its dictionary, read. Throws [LearnedDataUnavailable] when one of them could not be
     * opened now (the Keystore failed): it would look empty, and a count, list or backup must not pass it off as having nothing.
     */
    private fun readable(): List<Pair<String, UserDictionary>> {
        val all = languages().map { it to dictionary(it) }
        checkReadable(all.map { it.first })
        return all
    }

    /** Throws [LearnedDataUnavailable] when one of [languages] is held (see [readable]). */
    private fun checkReadable(languages: Collection<String>) {
        val heldNow = synchronized(lock) { languages.filter { it in held } }
        if (heldNow.isNotEmpty()) throw LearnedDataUnavailable("learned data of ${heldNow.sorted().joinToString()} cannot be read now")
    }

    /** Languages whose learned data could not be opened now (see [LearnedDataUnavailable]); empty normally. */
    fun heldLanguages(): Set<String> = synchronized(lock) { held.toSet() }

    /**
     * Number of learned words over all languages (words that are not in a shipped dictionary). Throws [LearnedDataUnavailable]
     * when a language cannot be read now.
     */
    fun learnedWordCount(): Int = readable().sumOf { it.second.learnedWords().size }

    /**
     * Everything learned in every language that the user can see and remove: the learned words (not in a shipped dictionary) and
     * the corrections they undid, sorted by word. Reads files: not on the main thread. Throws [LearnedDataUnavailable] when a
     * language cannot be read now (the list would be missing it).
     */
    fun learnedWordList(): List<LearnedWord> =
        readable().flatMap { (lang, d) ->
            d.learnedWords().map { LearnedWord(lang, it) } + d.revertedPairs().map { (typed, fixed) -> LearnedWord(lang, typed, fixed) } +
                d.correctionPairs().map { (typed, meant) -> LearnedWord(lang, typed, fixedTo = meant) }
        }.sortedWith(
            compareBy<LearnedWord, String>(String.CASE_INSENSITIVE_ORDER) { it.word }.thenBy { it.word }.thenBy { it.undoneTo.orEmpty() }
                .thenBy { it.fixedTo.orEmpty() }.thenBy { it.language },
        )

    /**
     * Forgets one learned word (and the word pairs it is part of) of [language], or, with [undoneTo], one undone correction
     * (and nothing else: the word itself stays); true if it was there. Saved soon. A held or unread file is merged in later
     * without it ([noteRemoved]), and the listeners (the swipe lexicon, the recent words) hear of a removed word either way.
     * [now]: on the main thread (a long press on the strip), with [dictionaryNow], so it never reads a file or waits for the
     * Keystore.
     */
    fun forgetLearnedWord(language: String, word: String, undoneTo: String? = null, now: Boolean = false, fixedTo: String? = null): Boolean {
        val d = if (now) dictionaryNow(language) else dictionary(language)
        // before the word goes, and only for a word that is there to go ([removalEpoch])
        if (undoneTo == null && fixedTo == null && d.isLearnedWord(word)) synchronized(lock) { removals++ }
        val removed = when {
            fixedTo != null -> d.forgetCorrection(word, fixedTo)
            undoneTo != null -> d.forgetRevertedPair(word, undoneTo)
            else -> d.forget(word)
        }
        noteRemoved(language, word, fixedTo?.let { FIXED + it } ?: undoneTo)
        if (removed) {
            changed(language)
            if (undoneTo == null && fixedTo == null) clearListeners.forEach { it.onForgotten(word) }
        }
        return removed
    }

    /**
     * Forgets [word] of [language] if the user taught it to that language (a learned word, not one of its dictionary's: those
     * and the corrections into them stay), on the main thread, without reading a file or waiting for the Keystore and without
     * keeping anything new in memory: the copy in memory, if any, forgets it now; a file not read yet, held, or not asked for
     * at all drops it when it is read, or at the next save (read then in the background, written back, not kept). True if it
     * was forgotten from memory.
     */
    fun forgetTaughtWord(language: String, word: String): Boolean {
        val lang = checkedLanguage(language)
        val d = synchronized(lock) {
            val d = loaded[lang]
            if (d == null || lang in unread || lang in held) {
                val list = removedMeanwhile.getOrPut(lang) { ArrayList() }
                if (list.size < MAX_REMOVED_MEANWHILE) list += word to LEARNED
                if (d == null && pendingSave == null && purgeMayRun()) pendingSave = scheduler.schedule(saveDelayMs, Runnable { saveNow() })
            }
            d
        }
        if (d == null || !d.isLearnedWord(word)) return false
        synchronized(lock) { removals++ } // before the word goes ([removalEpoch])
        if (!d.forget(word)) return false
        changed(lang)
        clearListeners.forEach { it.onForgotten(word) }
        return true
    }

    /**
     * [word] of [language] was a slip the user fixed by hand again and again: forgotten if it was learned only from such typing
     * ([UserDictionary.unlearnSlip]), on the main thread ([dictionaryNow]). A file not read yet is merged in by the same rule,
     * so the slip does not come back from it; the swipe lexicon and the recent words hear of it. True if it was forgotten.
     */
    fun unlearnSlip(language: String, word: String): Boolean {
        // learning off (incognito, a password, Never learn): nothing is unlearned, now or when the file is merged in later
        if (!learningEnabled) return false
        val removed = dictionaryNow(language).unlearnSlip(word)
        noteRemoved(language, word, SLIP)
        if (removed) {
            changed(language)
            clearListeners.forEach { it.onForgotten(word) }
        }
        return removed
    }

    /**
     * Forgets the fixes by hand seen only once so far (memory only) in every language read: with "Remove all corrections", so
     * none of them is learned at its next sighting. True if there was one.
     */
    fun forgetFixesSeenOnce(): Boolean {
        val all = synchronized(lock) { loaded.values.toList() }
        var any = false
        for (d in all) if (d.forgetFixesSeenOnce()) any = true
        return any
    }

    /**
     * Forgets every correction of [language] the user taught that turns a word into [meant] (holding the corrected word on the
     * bar), on the main thread ([dictionaryNow]); true if there was one. Saved soon; a file not read yet is merged in without it.
     */
    fun forgetCorrectionsTo(language: String, meant: String): Boolean {
        val removed = dictionaryNow(language).forgetCorrectionsTo(meant)
        noteRemoved(language, "", FIXED + meant)
        if (removed) changed(language)
        return removed
    }

    /**
     * The user removed [word] (or the undone correction to [undoneTo]; [ALL_UNDONE]: every undone correction of [word]) of
     * [language] while its file is held or not read yet:
     * noted, so that merging the file in does not bring it back. Call after removing it from the dictionary.
     */
    fun noteRemoved(language: String, word: String, undoneTo: String? = null) {
        synchronized(lock) {
            val lang = checkedLanguage(language)
            if (lang in held || lang in unread) {
                val list = removedMeanwhile.getOrPut(lang) { ArrayList() }
                if (list.size < MAX_REMOVED_MEANWHILE) list += word to undoneTo
            }
        }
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
                removals++ // before anything is cleared ([removalEpoch])
                val all = languages()
                for (l in all) loaded[l]?.clear()
                dirty.clear()
                held.clear() // everything is deleted: nothing left on disk to protect
                heldRetryAt = 0L
                heldRetryDelay = RETRY_MIN_MS
                unread.clear()
                removedMeanwhile.clear()
                purgeRetryAt = 0L
                purgeRetryDelay = RETRY_MIN_MS
                clears++
                pendingSave?.run()
                pendingSave = null
                for (l in all) {
                    fileFor(l).delete()
                    plainFileFor(l).delete()
                }
                dir.listFiles()?.filter { it.name.endsWith(TMP_SUFFIX) }?.forEach { it.delete() }
            }
        }
        // told once the words are gone, so what is built again on the news (the swipe lexicon) cannot hold the cleared words
        clearListeners.forEach { it.onClearedAll() }
    }

    /**
     * Writes a backup of everything learned (words, pairs and counters) to [out]. The stream is not closed. Throws
     * [LearnedDataUnavailable] before writing anything when a language cannot be read now: a backup without it would look whole.
     */
    fun exportTo(out: OutputStream) {
        saveNow()
        val loadedNow = readable() // reads outside the lock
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
     * Throws [IllegalArgumentException] for a damaged backup or one larger than [MAX_IMPORT_BYTES], and
     * [LearnedDataUnavailable] when a language cannot be read now (what is imported into it could never be saved); nothing is
     * changed then.
     */
    fun importFrom(input: InputStream): Int {
        val bytes = readLimited(input)
        val before = learnedWordCount() // fails when any language is held
        val touched = HashSet<String>()
        when {
            startsWith(bytes, MAGIC) -> {
                val parsed = parseContainer(bytes)
                // all or nothing: every part is parsed (into a scratch dictionary) before any of them is merged, so a damaged
                // part in the middle cannot leave the first parts imported
                val checked = parsed.map { (lang, data) ->
                    checkedLanguage(lang)
                    val scratch = UserDictionary.deserialize(data, learningEnabled = false, locale = java.util.Locale.forLanguageTag(lang))
                    lang to checkedCorrections(lang, scratch, data)
                }
                for ((lang, _) in checked) dictionary(lang)
                checkReadable(checked.map { it.first }) // a language new to this phone may be the one held
                for ((lang, data) in checked) {
                    dictionary(lang).load(data, merge = true)
                    touched += lang
                }
            }
            String(bytes, 0, minOf(bytes.size, 16), Charsets.UTF_8).startsWith("KAON-USERDICT") -> {
                val lang = activeLanguage
                val scratch = UserDictionary.deserialize(bytes, learningEnabled = false, locale = java.util.Locale.forLanguageTag(lang))
                val data = checkedCorrections(lang, scratch, bytes)
                dictionary(lang)
                checkReadable(listOf(lang))
                dictionary(lang).load(data, merge = true)
                touched += lang
            }
            else -> {
                dictionary(activeLanguage)
                checkReadable(listOf(activeLanguage))
                dictionary(activeLanguage).importWordList(String(bytes, Charsets.UTF_8))
                touched += activeLanguage
            }
        }
        for (l in touched) changed(l)
        return (learnedWordCount() - before).coerceAtLeast(0)
    }

    /** [data] (parsed as [scratch]) without the corrections [correctionCheck] drops; [data] itself when it drops none. */
    private fun checkedCorrections(language: String, scratch: UserDictionary, data: ByteArray): ByteArray {
        val checks = correctionCheck ?: return data
        if (scratch.correctionCount == 0) return data
        val check = checks(language)
        return if (scratch.retainCorrections { a, b -> check(a, b, scratch) }) scratch.serialize() else data
    }

    // ---- files ----

    /** The file a language is saved to: sealed with a [sealer], plain (as in 0.1.8) without. */
    private fun fileFor(language: String) = if (sealer != null) File(dir, "$PREFIX$language$SEALED_SUFFIX") else plainFileFor(language)

    /** The plain file of 0.1.8. */
    private fun plainFileFor(language: String) = File(dir, "$PREFIX$language$SUFFIX")

    /** What a sealed file is bound to: a file copied over another language's does not open. */
    private fun label(language: String) = sealedLabel(language)

    /**
     * What [readFile] found. [rewrite]: the language must be written soon (a plain file to replace, or a sealed file that can
     * never be opened again). [hold]: the sealed file could not be opened now; it must not be overwritten.
     */
    private class ReadResult(val dictionary: UserDictionary, val rewrite: Boolean = false, val hold: Boolean = false)

    private fun readFile(language: String): ReadResult {
        val locale = java.util.Locale.forLanguageTag(language) // the same case rules as the dictionary of that language
        if (!persistent) return ReadResult(UserDictionary(locale = locale).also { it.learningEnabled = learningEnabled })
        if (sealer == null) {
            val f = plainFileFor(language)
            val d = try {
                if (f.isFile && f.length() <= MAX_IMPORT_BYTES) UserDictionary.deserialize(readBytes(f), locale = locale) else UserDictionary(locale = locale)
            } catch (e: Exception) {
                UserDictionary(locale = locale) // an unreadable file starts again empty; the next save replaces it
            }
            d.learningEnabled = learningEnabled
            return ReadResult(d)
        }
        var d = UserDictionary(locale = locale)
        var rewrite = false
        val sealed = fileFor(language)
        if (sealed.isFile) {
            try {
                if (sealed.length() > MAX_IMPORT_BYTES + SealedFormat.OVERHEAD) throw SealedDataLost("too large")
                d = UserDictionary.deserialize(sealer.open(readBytes(sealed), label(language)), locale = locale)
            } catch (e: VaultUnavailable) {
                d.learningEnabled = learningEnabled
                return ReadResult(d, hold = true) // and the plain file, if any, stays too
            } catch (e: java.io.IOException) {
                d.learningEnabled = learningEnabled
                return ReadResult(d, hold = true) // could not be read now: not a reason to write over it
            } catch (e: Exception) {
                rewrite = true // never readable again (key gone, damaged): start fresh, the next save replaces it
            }
        }
        val plain = plainFileFor(language)
        if (plain.isFile) {
            try {
                if (plain.length() <= MAX_IMPORT_BYTES) d.load(readBytes(plain), merge = true)
            } catch (e: Exception) {
                // a damaged file of 0.1.8 has nothing to keep (0.1.8 would have started it again empty too)
            }
            rewrite = true
        }
        d.learningEnabled = learningEnabled
        return ReadResult(d, rewrite = rewrite)
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        dir.mkdirs()
        val tmp = File(dir, target.name + TMP_SUFFIX)
        java.io.FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync() // on the disk before the rename: a power cut never leaves an empty file in place of the words
        }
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
        /**
         * A store that keeps nothing: no folder, no file read or written, learning off (the keyboard before the first unlock
         * after a restart, when the learned words cannot be read and nothing typed may be kept; see docs/PRIVACY.md).
         */
        fun inMemory(): UserDictionaryStore =
            UserDictionaryStore(File("/dev/null/kaon-nothing-learned"), persistent = false).also { it.learningEnabled = false }

        /** Wait this long after the first unsaved change before writing the file. */
        const val SAVE_DELAY_MS = 30_000L
        /** The largest backup, word list or learned-data file accepted: the engine's own cap, so what is written can be read back. */
        const val MAX_IMPORT_BYTES = UserDictionary.MAX_FILE_BYTES
        private const val MAX_LANGUAGES = 64
        private const val MAX_LANGUAGE_LENGTH = 12
        private const val PREFIX = "userdict_"

        private fun sealedLabel(language: String) = "userdict:$language"

        /** The label of the sealed file named [fileName] (`userdict_<language>.sealed`), or null when it is not one. */
        fun sealedLabelOf(fileName: String): String? {
            if (!fileName.startsWith(PREFIX) || !fileName.endsWith(SEALED_SUFFIX)) return null
            val lang = fileName.substring(PREFIX.length, fileName.length - SEALED_SUFFIX.length)
            return if (LANGUAGE.matches(lang)) sealedLabel(lang) else null
        }
        private const val SUFFIX = ".txt"
        private const val SEALED_SUFFIX = ".sealed"
        private const val TMP_SUFFIX = ".tmp"
        private const val MAX_REMOVED_MEANWHILE = 1000

        /** The first pause before a held file that failed with the key ready is read again; it doubles up to [RETRY_MAX_MS]. */
        const val RETRY_MIN_MS = 30_000L
        const val RETRY_MAX_MS = 600_000L

        /** For [noteRemoved]: every undone correction of the word went, not the word. */
        const val ALL_UNDONE = "\u0000"

        /** Marks a removal noted by [noteRemoved] as one of the user's corrections (the character, then what it corrects into). */
        private const val FIXED = "\u0001"

        /** For [noteRemoved]: a slip fixed by hand ([unlearnSlip]), forgotten from the file by the same rule. */
        private const val SLIP = "\u0002"

        /** For [forgetTaughtWord]: the word only if the file holds it as one the user taught ([UserDictionary.isLearnedWord]). */
        private const val LEARNED = "\u0003"
        private val LANGUAGE = Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})?")
        private val MAGIC = "KAONLRN1".toByteArray(Charsets.US_ASCII)
    }
}
