package io.github.namanwtf.kaon.keyboard.touch

import android.content.Context
import io.github.namanwtf.kaon.ime.SaveScheduler
import io.github.namanwtf.kaon.ime.ThreadSaveScheduler
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Where "Learn how you type" keeps its [TouchModel]: one small file, [FILE_NAME] in the app's private `files/learned` folder
 * (with the learned words; not backed up, `allowBackup` is off, and not part of the learned-words export). The same pattern as
 * [UserDictionaryStore]: read once in the background, written [saveDelayMs] after the first change (never on every tap), on a
 * thread that exists only while there is something to write, through a temporary file and an atomic rename.
 *
 * The bytes go in and out through [readBytes] and [writeBytes] only, so the file can be encrypted by passing other functions; the
 * format inside is [TouchModel.serialize]'s and needs nothing else.
 *
 * Thread safety: all methods may be called from any thread.
 */
class TouchModelStore(
    private val dir: File,
    private val scheduler: SaveScheduler = ThreadSaveScheduler(),
    private val saveDelayMs: Long = UserDictionaryStore.SAVE_DELAY_MS,
    private val readBytes: (File) -> ByteArray = File::readBytes,
    private val writeBytes: (File, ByteArray) -> Unit = ::writeAtomically,
    /** Turns the copied numbers into the file's bytes, on the saving thread and outside every lock the keyboard takes. */
    private val format: (TouchModel.Snapshot) -> ByteArray = TouchModel::format,
) {
    val model = TouchModel()

    private val lock = Any()
    private val ioLock = Any()
    private var dirty = false
    private var pendingSave: Runnable? = null
    private var loadStarted = false
    private var resets = 0L

    /** True once the file was read (or found missing); nothing is learned before, so a late read cannot overwrite it. */
    @Volatile
    var loaded = false
        private set

    val file: File get() = File(dir, FILE_NAME)

    /** Reads the file in the background, once. */
    fun load() {
        synchronized(lock) {
            if (loadStarted) return
            loadStarted = true
        }
        scheduler.run { loadNow() }
    }

    /** Reads the file now, on the calling thread (if it was not read yet). */
    fun loadNow() {
        synchronized(lock) {
            if (loaded) return
            loadStarted = true
        }
        val epoch = synchronized(lock) { resets }
        val bytes = try {
            val f = file
            if (f.isFile && f.length() <= TouchModel.MAX_FILE_BYTES) readBytes(f) else null
        } catch (_: Exception) {
            null
        }
        synchronized(lock) {
            if (loaded) return
            if (bytes != null && epoch == resets) {
                try {
                    model.load(bytes)
                } catch (_: Exception) {
                    model.clear() // an unreadable file starts again empty; the next save replaces it
                }
            }
            loaded = true
        }
    }

    /** Something was learned: write it soon. */
    fun changed() {
        synchronized(lock) {
            dirty = true
            if (pendingSave == null) pendingSave = scheduler.schedule(saveDelayMs, Runnable { saveNow() })
        }
    }

    /**
     * Writes what changed, now, on the calling thread. Only the copy of the numbers is made under the lock that a tap's
     * [changed] takes; formatting and writing happen outside it, so a tap never waits for a save.
     */
    fun saveNow() {
        synchronized(ioLock) {
            val snapshot = synchronized(lock) {
                pendingSave?.run()
                pendingSave = null
                if (!dirty || !loaded) return
                dirty = false
                model.snapshot()
            }
            val bytes = format(snapshot)
            try {
                writeBytes(file, bytes)
            } catch (_: java.io.IOException) {
                synchronized(lock) { dirty = true } // try again with the next change
            }
        }
    }

    /** The keyboard is hidden: write what changed in the background. */
    fun saveInBackground() {
        val has = synchronized(lock) {
            pendingSave?.run()
            pendingSave = null
            dirty
        }
        if (has) scheduler.run { saveNow() }
    }

    /** Forgets how the user types, in memory and on disk ("Reset" in the settings, and "clear everything learned"). */
    fun reset() {
        synchronized(ioLock) {
            synchronized(lock) {
                resets++
                pendingSave?.run()
                pendingSave = null
                dirty = false
                model.clear()
                file.delete()
                File(dir, FILE_NAME + TMP_SUFFIX).delete()
            }
        }
    }

    /** What the settings show: how many keyboard sizes and about how many taps were learned. Reads the file if needed. */
    fun summary(): Summary {
        loadNow()
        // one keyboard per layout and width: its key arrangements (split or whole, a field's keys) are not counted apart
        return Summary(model.profileNames.mapTo(HashSet()) { TouchKeys.keyboardOf(it) }.size, model.totalTaps)
    }

    data class Summary(val keyboards: Int, val taps: Long)

    companion object {
        const val FILE_NAME = "touch_model.txt"
        private const val TMP_SUFFIX = ".tmp"

        @Volatile
        private var instance: TouchModelStore? = null

        /** The one store of the process (the keyboard and the settings run in one process and must see the same model). */
        fun get(context: Context): TouchModelStore = instance ?: synchronized(this) {
            instance ?: TouchModelStore(File(context.applicationContext.filesDir, "learned")).also { instance = it }
        }

        /** Writes [bytes] to [target] through a temporary file and a rename, so a crash never leaves half a file. */
        fun writeAtomically(target: File, bytes: ByteArray) {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + TMP_SUFFIX)
            tmp.writeBytes(bytes)
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}
