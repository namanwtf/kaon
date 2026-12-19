package io.github.namanwtf.kaon.ime.swipe

import android.content.Context
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.swipe.SwipeRecord
import io.github.namanwtf.kaon.swipe.SwipeRecords
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Where "Record my swipes to improve swipe typing" keeps the swipes: two files of [SwipeRecords] lines in the app's private
 * no-backup folder (`no_backup/swipes/`, credential-encrypted: never before the first unlock, never in a backup or a device
 * transfer, gone when the app is uninstalled or its data cleared).
 *
 * Capped at about the last [MAX_SWIPES] swipes and [MAX_BYTES]: new swipes go to the newer file; when it holds half of either
 * limit the older file is deleted and the newer one becomes the older one. So between half and all of the limit is kept, the
 * newest always, and a write is one append (no file is rewritten).
 *
 * Writes run on [executor] (one low-priority thread that ends when idle), never on the keyboard's main thread. The settings
 * screen asks [summary], [exportTo] and [clear] from a background thread. One instance per process ([get]).
 */
class SwipeRecordStore(
    private val dir: () -> File,
    private val executor: Executor = writer(),
    private val maxSwipes: Int = MAX_SWIPES,
    private val maxBytes: Long = MAX_BYTES,
) {
    private val lock = Any()
    private var newerCount = -1
    private var olderCount = 0
    private val deletions = AtomicInteger()

    /**
     * Goes up with every [clear]: a swipe handed over before (still held by the recorder, or waiting for the writer) is not
     * written after the delete.
     */
    val generation: Int get() = deletions.get()

    /** How many swipes are kept and how many bytes they take. */
    data class Summary(val swipes: Int, val bytes: Long)

    private fun newer(d: File = dir()) = File(d, NEWER)
    private fun older(d: File = dir()) = File(d, OLDER)

    @Volatile
    private var allowedSeen = false

    /**
     * Whether recording was turned on in this install: the setting alone is not enough, because a device-to-device transfer, a
     * restore or an old settings file can bring `swipe_record = true` along. The mark is an empty file next to the swipes (in
     * `no_backup`, so it never travels), made by [allowRecording] when the user turns the switch on here, and kept by [clear].
     * Reads the folder once (then remembers a yes); not before the first unlock.
     */
    fun recordingAllowed(): Boolean {
        if (allowedSeen) return true
        val ok = try {
            File(dir(), ALLOWED).isFile
        } catch (_: SecurityException) {
            false
        }
        if (ok) allowedSeen = true
        return ok
    }

    /** Makes the mark [recordingAllowed] looks for: called when the user turns recording on. Returns whether it is there. */
    fun allowRecording(): Boolean = try {
        val d = dir()
        if (!d.isDirectory) d.mkdirs()
        val f = File(d, ALLOWED)
        (f.isFile || f.createNewFile()).also { if (it) allowedSeen = true }
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /**
     * Whether swipes are recorded: the setting is on ([wanted]) and was turned on in this install. A setting that is on
     * without the mark (it came with a transfer, a restore or cleared data) counts as off and is turned off ([turnOff]).
     */
    fun recordingOn(wanted: Boolean, turnOff: () -> Unit): Boolean {
        if (!wanted) return false
        if (recordingAllowed()) return true
        turnOff()
        return false
    }

    /** Keeps [record] (in the background), unless every swipe is deleted before it is written. */
    fun add(record: SwipeRecord) {
        val line = SwipeRecords.encode(record)
        val gen = deletions.get()
        try {
            executor.execute { addNow(line, gen) }
        } catch (_: RejectedExecutionException) {
            // shutting down: this one swipe is not kept
        }
    }

    private fun addNow(line: String, gen: Int) = synchronized(lock) {
        if (gen != deletions.get()) return@synchronized // deleted since
        try {
            val d = dir()
            if (!d.isDirectory && !d.mkdirs()) return@synchronized
            counted(d)
            val bytes = line.toByteArray(Charsets.UTF_8)
            val n = newer(d)
            if (newerCount >= maxSwipes / 2 || n.length() + bytes.size + 1 > maxBytes / 2) {
                val o = older(d)
                o.delete()
                if (n.exists() && !n.renameTo(o)) n.delete()
                olderCount = if (o.exists()) newerCount else 0
                newerCount = 0
            }
            // a line cut short (the phone turned off mid-write) is ended first: this swipe starts a line of its own
            val cut = n.length() > 0 && java.io.RandomAccessFile(n, "r").use { f -> f.seek(f.length() - 1); f.read() != '\n'.code }
            n.appendBytes((if (cut) byteArrayOf('\n'.code.toByte()) else ByteArray(0)) + bytes + '\n'.code.toByte())
            newerCount++
        } catch (_: IOException) {
            newerCount = -1 // counted again next time
        } catch (_: SecurityException) {
            newerCount = -1
        }
    }

    /** Reads how many lines each file has, once. */
    private fun counted(d: File) {
        if (newerCount >= 0) return
        newerCount = lines(newer(d))
        olderCount = lines(older(d))
    }

    private fun lines(f: File): Int {
        if (!f.isFile) return 0
        var n = 0
        f.inputStream().buffered().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                for (i in 0 until r) if (buf[i] == '\n'.code.toByte()) n++
            }
        }
        return n
    }

    /** How many swipes are kept now (reads the files the first time; not on the main thread). */
    fun summary(): Summary = synchronized(lock) {
        try {
            val d = dir()
            counted(d)
            Summary(newerCount + olderCount, newer(d).length() + older(d).length())
        } catch (_: IOException) {
            Summary(0, 0)
        }
    }

    /**
     * Writes every kept swipe, oldest first, to [out] as one file of the documented format (the header line, then one line per
     * swipe). Returns how many swipes it holds. Not on the main thread.
     */
    fun exportTo(out: File): Int = synchronized(lock) {
        val d = dir()
        out.parentFile?.mkdirs()
        out.outputStream().buffered().use { o ->
            o.write((SwipeRecords.HEADER + "\n").toByteArray(Charsets.UTF_8))
            for (f in listOf(older(d), newer(d))) {
                if (!f.isFile) continue
                f.inputStream().buffered().use { it.copyTo(o) }
            }
        }
        counted(d)
        newerCount + olderCount
    }

    /**
     * Deletes every kept swipe, and every file made for sharing (the access an app was granted to one is taken back first).
     * The mark of [allowRecording] stays: recording stays on if it was. Not on the main thread.
     */
    fun clear(context: Context? = null) {
        deletions.incrementAndGet() // first: nothing handed over before is written after
        synchronized(lock) {
            val d = dir()
            newer(d).delete()
            older(d).delete()
            newerCount = 0
            olderCount = 0
            context?.let { deleteExports(it, revoke = true) }
        }
    }

    companion object {
        /** About how many swipes are kept at most (the newest). */
        const val MAX_SWIPES = 2000

        /** About how many bytes they may take at most. */
        const val MAX_BYTES = 4L * 1024 * 1024

        const val FOLDER = "swipes"
        private const val NEWER = "swipes-new.jsonl"
        private const val OLDER = "swipes-old.jsonl"
        private const val ALLOWED = "recording-allowed"

        /** The folder of the file made for sharing, under the cache folder (the only folder the share provider serves). */
        const val EXPORT_FOLDER = "swipe-export"

        /** The name the shared file is offered under. */
        const val EXPORT_NAME = "kaon-swipes.jsonl"

        /**
         * How long a file made for sharing is kept at least: it is deleted the next time the screen is opened after that, on the
         * next share, or with the swipes ([deleteExports]), so an app that reads it later (a draft, an upload) still can.
         */
        const val EXPORT_KEEP_MS = 10L * 60 * 1000

        private fun exportDir(context: Context) = File(AppStorage.cacheDir(context), EXPORT_FOLDER)

        /**
         * A new file for [exportTo] to write for the share sheet, under a name no one can guess (so an access granted for an
         * earlier share never reaches it); every earlier one is deleted first.
         */
        fun newExportFile(context: Context): File {
            deleteExports(context, revoke = true)
            val rnd = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
            val name = "kaon-swipes-" + rnd.joinToString("") { "%02x".format(it.toInt() and 0xff) } + ".jsonl"
            return File(exportDir(context), name)
        }

        /**
         * Deletes the files made for sharing: all of them, or ([olderThanMs]) those made longer ago than that. With [revoke], an
         * access granted to another app for one is taken back first. Not on the main thread.
         */
        fun deleteExports(context: Context, revoke: Boolean = false, olderThanMs: Long = 0, now: Long = System.currentTimeMillis()) {
            val files = exportDir(context).listFiles().orEmpty()
            for (f in files) {
                if (olderThanMs > 0 && now - f.lastModified() < olderThanMs) continue
                if (revoke) {
                    try {
                        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + SwipeExportProvider.SUFFIX, f)
                        context.revokeUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: IllegalArgumentException) {
                        // not a file the provider serves: nothing was granted
                    } catch (_: SecurityException) {
                    }
                }
                f.delete()
            }
        }

        @Volatile
        private var shared: SwipeRecordStore? = null

        /** The store of this process. Opens nothing until it is used (and nothing before the first unlock: see [AppStorage]). */
        fun get(context: Context): SwipeRecordStore = shared ?: synchronized(this) {
            shared ?: run {
                val app = context.applicationContext ?: context
                SwipeRecordStore({ File(AppStorage.noBackupFilesDir(app), FOLDER) }).also { shared = it }
            }
        }

        /** One daemon thread at the lowest priority, started for a write and ended a few seconds after the last one. */
        fun writer(): Executor = ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
            Thread(r, "kaon-swipe-record").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }
    }
}
