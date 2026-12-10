package io.github.namanwtf.kaon.shortcuts

import android.content.Context
import io.github.namanwtf.kaon.ime.SaveScheduler
import io.github.namanwtf.kaon.ime.ThreadSaveScheduler
import io.github.namanwtf.kaon.vault.LearnedDataDamaged
import io.github.namanwtf.kaon.vault.LearnedDataUnavailable
import io.github.namanwtf.kaon.vault.SealedFile
import io.github.namanwtf.kaon.vault.SealedFormat
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Where the user's own words and text shortcuts are kept: one small file, [FILE_NAME] in the app's private `files/learned`
 * folder next to the learned words, encrypted like them ([get] passes a [SealedFile]'s read and write; label [LABEL]). It
 * never leaves the phone except through the user's own export.
 *
 *  - The keyboard reads [now] on its main thread: memory only, never a file. The file is read once in the background
 *    ([prepare], when the keyboard starts), and [listeners] hear when it is in or changed.
 *  - The settings change it ([update], [clear]) off the main thread: the change is written at once (a temporary file, synced,
 *    and a rename), then published. Nothing is ever written by the keyboard: typing a shortcut learns nothing.
 *  - A file that cannot be opened now (the Keystore failed, or reading failed) is **held**: the keyboard has none of it, the
 *    settings say it cannot be read now ([LearnedDataUnavailable]) and change nothing, and it is never written over. It is
 *    tried again at the next [prepare] or [read], at most every [RETRY_MS]. A file that can never be opened again (damaged,
 *    its key is gone, or a newer Kaon's format) is **unreadable** ([OwnWordsUnreadable]): the keyboard has none of it, and
 *    it is kept and never written over until the user deletes it ([clear], "Delete all" in the settings).
 *  - A background read that started before a change ([update], [clear]) does not put back what it read: the change wins.
 *
 * Thread safe.
 */
class OwnWordsStore(
    private val dir: File,
    private val readBytes: (File) -> ByteArray = File::readBytes,
    private val writeBytes: (File, ByteArray) -> Unit = SealedFile::writeAtomically,
    /** The file was deleted on the user's request ([clear]): a sealed file that was held may be written again. */
    private val deleted: (File) -> Unit = {},
    private val scheduler: SaveScheduler = ThreadSaveScheduler(),
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val lock = Any()
    private val ioLock = Any()

    @Volatile
    private var current: OwnWords? = null
    @Volatile
    private var held = false

    /** The file is there but can never be read by this version ([OwnWordsUnreadable]): kept, never written over. */
    @Volatile
    private var unreadable = false

    /** Counts changes made by [update] and [clear]: a read that started before one does not put back what it read. */
    private var generation = 0L
    private var reading = false
    private var retryAt = Long.MIN_VALUE

    /** Told (on the thread that read or changed it) whenever [now] may have changed. */
    val listeners = CopyOnWriteArrayList<Runnable>()

    val file: File get() = File(dir, FILE_NAME)

    /** What the keyboard uses now: memory only (empty until the file is read, and while it is held). Starts the read. */
    fun now(): OwnWords {
        current?.let { if (!held) return it }
        prepare()
        return if (held) OwnWords.EMPTY else current ?: OwnWords.EMPTY
    }

    /** Reads the file in the background if it has not been read (or is held and its pause is over). */
    fun prepare() {
        synchronized(lock) {
            if (reading) return
            if (current != null && !(held && nowMs() >= retryAt)) return
            reading = true
        }
        scheduler.run { runCatching { readFile() } }
    }

    /** The file is there but can never be read by this version: the settings say so and offer only "Delete all". */
    val isUnreadable: Boolean get() = unreadable

    /**
     * Everything, read now on the calling thread if it was not read yet (the settings, off the main thread). Throws
     * [LearnedDataUnavailable] while the file cannot be opened (what is in memory then is not what the user has), and
     * [OwnWordsUnreadable] when it can never be read.
     */
    fun read(): OwnWords {
        val c = synchronized(lock) {
            val c = current
            if (c != null && unreadable) throw OwnWordsUnreadable()
            if (c != null && !held) return c
            reading = true
            c
        }
        val r = readFile()
        if (held) throw LearnedDataUnavailable("own words cannot be read now")
        if (unreadable) throw OwnWordsUnreadable()
        return r ?: c ?: OwnWords.EMPTY
    }

    private fun readFile(): OwnWords? {
        val f = file
        val started = synchronized(lock) { generation }
        var hold = false
        var bad = false
        val read: OwnWords? = try {
            if (!f.isFile) OwnWords.EMPTY
            else if (f.length() > OwnWords.MAX_FILE_BYTES + SealedFormat.OVERHEAD) null.also { bad = true }
            else OwnWords.parse(readBytes(f))
        } catch (_: LearnedDataDamaged) {
            bad = true // can never be opened again (damaged, or its key is gone): kept until the user deletes it
            null
        } catch (_: IllegalArgumentException) {
            bad = true // not this format (a newer Kaon's?): the same
            null
        } catch (_: Exception) {
            hold = f.exists() // there, but not readable now: never written over
            null
        }
        synchronized(lock) {
            reading = false
            // changed by the user while this was read: what they did is newer than what was read
            if (generation != started) return current
            if (hold) {
                held = true
                retryAt = nowMs() + RETRY_MS
                if (current == null) current = OwnWords.EMPTY
                return null
            }
            held = false
            unreadable = bad
            current = read ?: OwnWords.EMPTY
        }
        listeners.forEach { it.run() }
        return if (bad) null else current
    }

    /**
     * Changes what is kept with [change] (given what is kept now, it returns the new value), writes it at once and tells the
     * keyboard. Off the main thread. Throws [LearnedDataUnavailable] while the file cannot be opened and [OwnWordsUnreadable]
     * when it can never be (nothing changes, and the file is not written over), and [IOException] when it could not be
     * written (nothing changes either).
     */
    fun update(change: (OwnWords) -> OwnWords): OwnWords {
        synchronized(ioLock) {
            val before = read()
            val after = change(before)
            if (after == before) return before
            if (after.isEmpty) {
                file.delete()
                deleted(file)
            } else {
                writeBytes(file, after.serialize())
            }
            synchronized(lock) {
                current = after
                generation++
            }
            listeners.forEach { it.run() }
            return after
        }
    }

    /** Deletes every word and shortcut (and the file), also one that could not be opened: the user asked for it. */
    fun clear() {
        synchronized(ioLock) {
            synchronized(lock) {
                file.delete()
                File(dir, "$FILE_NAME.tmp").delete()
                deleted(file)
                held = false
                unreadable = false
                current = OwnWords.EMPTY
                generation++
            }
            listeners.forEach { it.run() }
        }
    }

    companion object {
        const val FILE_NAME = "own_words.sealed"

        /** What the sealed file is bound to (see [io.github.namanwtf.kaon.vault.Vault.labelOf]). */
        const val LABEL = "own"

        /** A held file is not read again sooner than this. */
        const val RETRY_MS = 30_000L

        @Volatile
        private var instance: OwnWordsStore? = null

        /** The one store of the process: the keyboard and the settings see the same words and shortcuts. */
        fun get(context: Context): OwnWordsStore = instance ?: synchronized(this) {
            // never kept when made before the first unlock (its folder would be one that cannot exist, see AppStorage)
            val keep = io.github.namanwtf.kaon.directboot.AppStorage.isUnlocked(context)
            instance ?: SealedFile.of(context, LABEL, OwnWords.HEADER).let { s ->
                OwnWordsStore(File(io.github.namanwtf.kaon.directboot.AppStorage.filesDir(context), "learned"), readBytes = s::read, writeBytes = s::write, deleted = s::deleted)
            }.also { if (keep) instance = it }
        }

        /** Puts [store] in place of the one of the process, or with null lets [get] build it again (tests only). */
        internal fun replaceForTests(store: OwnWordsStore?) {
            synchronized(this) { instance = store }
        }
    }
}

/**
 * The file of the user's own words and shortcuts is there but can never be read by this version: damaged, its key is gone, or
 * it was written by a newer Kaon. It is kept as it is; only the user's "Delete all" ([OwnWordsStore.clear]) replaces it.
 */
class OwnWordsUnreadable : IOException("your words and shortcuts file could not be read")
