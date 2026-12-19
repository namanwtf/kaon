package io.github.namanwtf.kaon.ime

import android.content.Context
import io.github.namanwtf.kaon.vault.SealedDataLost
import io.github.namanwtf.kaon.vault.SealedFile
import io.github.namanwtf.kaon.vault.SealedFormat
import io.github.namanwtf.kaon.vault.Sealer
import io.github.namanwtf.kaon.vault.Vault
import io.github.namanwtf.kaon.vault.VaultUnavailable
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * One clip of the clipboard history ("Keep a clipboard history", off by default; see docs/PRIVACY.md, "Clipboard history").
 * [copiedAt]: when it was copied (wall-clock ms, the clip's own time stamp), from which an unpinned clip expires. [stamp]: the
 * clip's time stamp as the system gave it, to know the same clip again without reading its text.
 */
data class HistoryClip(val text: String, val copiedAt: Long, val stamp: Long, val pinned: Boolean = false)

/** What is kept, and for how long: pure functions over the list (newest first), used by [ClipboardHistoryStore]. */
object ClipHistoryRules {
    /** Unpinned clips kept at most (the oldest goes first). */
    const val MAX_UNPINNED = 20

    /** Pinned clips at most: one more is refused. */
    const val MAX_PINNED = 10

    /** A longer text is not kept (it is not read either when the system says it is longer; see ClipboardChip.readIf). */
    const val MAX_CHARS = 4_000

    /** Stamps of clips the user deleted (or that were on the clipboard in a private field) remembered, so they do not come back. */
    const val MAX_GONE = 20

    /** A clip dated more than this in the future (the clock was set back) has expired: unsure is gone. */
    const val FUTURE_SLACK_MS = 60_000L

    /** The choices of "Forget unpinned clips after", by their stored ids. */
    const val KEEP_15M = "15m"
    const val KEEP_1H = "1h"
    const val KEEP_1D = "1d"
    val KEEP_CHOICES = listOf(KEEP_15M, KEEP_1H, KEEP_1D)

    fun keepMs(id: String): Long = when (id) {
        KEEP_15M -> 15 * 60_000L
        KEEP_1D -> 24 * 3_600_000L
        else -> 3_600_000L
    }

    /** Whether [text] may be kept at all: not blank, not too long, and not something that looks private (ClipboardChip.looksSecret). */
    fun storable(text: String): Boolean = text.isNotBlank() && text.length <= MAX_CHARS && !ClipboardChip.looksSecret(text)

    /** An unpinned clip copied [keepMs] or more ago, or dated in the future. Pinned clips never expire. */
    fun expired(clip: HistoryClip, now: Long, keepMs: Long): Boolean =
        !clip.pinned && (now - clip.copiedAt >= keepMs || clip.copiedAt - now > FUTURE_SLACK_MS)

    /** [list] without expired clips, and with at most [MAX_UNPINNED] unpinned ones (the newest). */
    fun prune(list: List<HistoryClip>, now: Long, keepMs: Long): List<HistoryClip> {
        var unpinned = 0
        return list.filter { c ->
            if (c.pinned) true else !expired(c, now, keepMs) && ++unpinned <= MAX_UNPINNED
        }
    }

    /** [clip] put first; the same text kept before goes (pinned, the new one is pinned); then [prune]. */
    fun add(list: List<HistoryClip>, clip: HistoryClip, now: Long, keepMs: Long): List<HistoryClip> {
        val same = list.firstOrNull { it.text == clip.text }
        val put = if (same?.pinned == true) clip.copy(pinned = true) else clip
        return prune(listOf(put) + list.filter { it.text != clip.text }, now, keepMs)
    }

    /** As the panel shows them: the pinned ones first, then the others, each newest first. */
    fun ordered(list: List<HistoryClip>): List<HistoryClip> = list.filter { it.pinned } + list.filter { !it.pinned }
}

/**
 * The file's format, before it is sealed: a header line, then one line per clip and per remembered stamp.
 *
 *     KAON-CLIPS 1
 *     C <TAB> P or U <TAB> copiedAt <TAB> stamp <TAB> text (\\, \n, \r and \t escaped)
 *     G <TAB> stamp
 */
object ClipHistoryFormat {
    const val HEADER = "KAON-CLIPS 1"

    class Contents(val clips: List<HistoryClip>, val gone: List<Long>)

    fun encode(clips: List<HistoryClip>, gone: List<Long>): ByteArray {
        val sb = StringBuilder(HEADER).append('\n')
        for (c in clips) {
            sb.append("C\t").append(if (c.pinned) 'P' else 'U').append('\t').append(c.copiedAt).append('\t').append(c.stamp).append('\t')
            for (ch in c.text) when (ch) {
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
            sb.append('\n')
        }
        for (g in gone) sb.append("G\t").append(g).append('\n')
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    /** @throws IllegalArgumentException for anything that is not this format. A broken line is skipped. */
    fun decode(bytes: ByteArray): Contents {
        val lines = String(bytes, Charsets.UTF_8).split('\n')
        require(lines.firstOrNull() == HEADER) { "not a clipboard history" }
        val clips = ArrayList<HistoryClip>()
        val gone = ArrayList<Long>()
        for (line in lines.drop(1)) {
            val f = line.split('\t', limit = 5)
            when {
                f.size == 5 && f[0] == "C" -> {
                    val at = f[2].toLongOrNull() ?: continue
                    val stamp = f[3].toLongOrNull() ?: continue
                    clips += HistoryClip(unescape(f[4]), at, stamp, pinned = f[1] == "P")
                }
                f.size == 2 && f[0] == "G" -> f[1].toLongOrNull()?.let { gone += it }
            }
        }
        return Contents(clips, gone)
    }

    private fun unescape(s: String): String {
        if ('\\' !in s) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i++]
            if (c != '\\' || i >= s.length) {
                sb.append(c)
                continue
            }
            when (val n = s[i++]) {
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                else -> sb.append(n)
            }
        }
        return sb.toString()
    }
}

/**
 * The clipboard history, kept in one file, [FILE] in the app's `no_backup` folder (never in a backup or a device-to-device
 * transfer), sealed with the same on-device key as the learned words ([Vault], label [LABEL]): never on the disk in plain text.
 *
 *  - The keyboard calls it on its main thread; all the work (the file, the key) is done on one background thread that ends
 *    when idle ([worker]), and what changed comes back through [deliver] into [clips] and [listener]. Nothing runs on a timer:
 *    expired clips go when the panel opens or a clip comes ([refresh], [add]).
 *  - The file is read when first needed (a clip comes, the panel opens) and the clips leave memory when the keyboard is hidden
 *    ([release]).
 *  - With the setting off ([enabled] false) nothing is read or kept, and the file is deleted wherever the store looks at it.
 *  - A file that can never be opened (damaged, its key gone) is deleted: the history starts empty. A file that cannot be opened
 *    now (the Keystore failed) is never written over in this visit.
 */
class ClipboardHistoryStore(
    private val file: () -> File,
    private val sealer: () -> Sealer,
    private val enabled: () -> Boolean,
    private val deliver: (Runnable) -> Unit,
    private val worker: Executor = newWorker(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** The clips as last delivered (newest first; [ClipHistoryRules.ordered] for the panel). Main thread. */
    var clips: List<HistoryClip> = emptyList()
        private set

    /** True once the file was read (or found missing) since the last [release]. Main thread. */
    var ready = false
        private set

    /** Told on the main thread after every change of [clips]. */
    var listener: (() -> Unit)? = null

    // the worker's own state
    private var loaded = false
    private var held = false
    private var list: List<HistoryClip> = emptyList()
    private var gone: List<Long> = emptyList()

    /** A clip came ([ClipCapture]): kept first, unless the user deleted it before. */
    fun add(text: String, copiedAt: Long, stamp: Long, keepMs: Long) = work {
        if (stamp != 0L && stamp in gone) prune(keepMs) else change(ClipHistoryRules.add(list, HistoryClip(text, copiedAt, stamp), now(), keepMs))
    }

    /** The panel opens: expired clips go. */
    fun refresh(keepMs: Long) = work { prune(keepMs) }

    fun remove(clip: HistoryClip) = work { change(list.filter { it != clip }, clip.stamp) }

    /** Pins or unpins [clip]; an unpinned clip's time starts again now. False (on the worker) when [ClipHistoryRules.MAX_PINNED] are pinned already. */
    fun setPinned(clip: HistoryClip, pinned: Boolean, keepMs: Long, refused: () -> Unit = {}) = work {
        if (pinned && list.count { it.pinned } >= ClipHistoryRules.MAX_PINNED) {
            deliver(Runnable { refused() })
            return@work
        }
        val t = now()
        change(ClipHistoryRules.prune(list.map { if (it == clip) it.copy(pinned = pinned, copiedAt = if (pinned) it.copiedAt else t) else it }, t, keepMs))
    }

    /** "Clear all": every clip that is not pinned. */
    fun clearUnpinned() = work {
        val stamps = list.filter { !it.pinned }.map { it.stamp }
        change(list.filter { it.pinned }, *stamps.toLongArray())
    }

    /** The clip with [stamp] was on the clipboard in a private field: it goes (unless pinned) and never comes back. */
    fun forgetStamp(stamp: Long) = work { change(list.filter { it.pinned || it.stamp != stamp }, stamp) }

    /** The setting went off: everything goes, the file first, read or not. */
    fun deleteAll() = worker.execute {
        list = emptyList()
        gone = emptyList()
        held = false
        loaded = false
        runCatching { delete() }
        publish(ready = false)
    }

    /** The keyboard is hidden: the clips leave memory (the file is read again when next needed). */
    fun release() = worker.execute {
        list = emptyList()
        gone = emptyList()
        held = false
        loaded = false
        publish(ready = false)
    }

    private fun work(block: () -> Unit) = worker.execute {
        try {
            load()
            block()
        } catch (_: Exception) {
            // nothing kept is worth breaking the keyboard for
        }
        publish(ready = true)
    }

    private fun publish(ready: Boolean) {
        val snapshot = list
        deliver(Runnable {
            clips = snapshot
            this.ready = ready
            listener?.invoke()
        })
    }

    private fun prune(keepMs: Long) {
        val t = now()
        val g = gone.filter { t - it < keepMs } // a clip that old is never taken in again anyway
        change(ClipHistoryRules.prune(list, t, keepMs), keepGone = g)
    }

    private fun change(new: List<HistoryClip>, vararg goneStamps: Long, keepGone: List<Long> = gone) {
        val g = (goneStamps.filter { it != 0L } + keepGone).distinct().take(ClipHistoryRules.MAX_GONE)
        if (new == list && g == gone) return
        list = new
        gone = g
        save()
    }

    private fun load() {
        if (loaded) return
        loaded = true
        held = false
        list = emptyList()
        gone = emptyList()
        if (!enabled()) {
            delete()
            return
        }
        val f = file()
        if (!f.isFile) return
        try {
            if (f.length() > MAX_FILE_BYTES) throw IllegalArgumentException("too big")
            val bytes = f.readBytes()
            if (!SealedFormat.isSealed(bytes)) throw IllegalArgumentException("not sealed") // never a plain file
            val c = ClipHistoryFormat.decode(sealer().open(bytes, LABEL))
            list = c.clips
            gone = c.gone
        } catch (_: VaultUnavailable) {
            held = true
        } catch (_: java.io.IOException) {
            held = true
        } catch (_: SealedDataLost) {
            delete()
        } catch (_: IllegalArgumentException) {
            delete()
        }
    }

    private fun save() {
        if (!enabled()) {
            list = emptyList()
            gone = emptyList()
            delete()
            return
        }
        if (held) return
        if (list.isEmpty() && gone.isEmpty()) {
            delete()
            return
        }
        try {
            SealedFile.writeAtomically(file(), sealer().seal(ClipHistoryFormat.encode(list, gone), LABEL))
        } catch (_: VaultUnavailable) {
            // kept in memory for this visit only
        } catch (_: java.io.IOException) {
        }
    }

    private fun delete() {
        val f = file()
        f.delete()
        File(f.parentFile, f.name + ".tmp").delete()
    }

    companion object {
        const val FOLDER = "clipboard"
        const val FILE = "history.sealed"
        const val LABEL = "clipboard"

        /** A file far bigger than [ClipHistoryRules] allows is not this history. */
        const val MAX_FILE_BYTES = 2L * 1024 * 1024

        /** The history's file in the app's no-backup folder (credential-encrypted storage: only after the first unlock). */
        fun fileOf(context: Context): File =
            File(File(io.github.namanwtf.kaon.directboot.AppStorage.noBackupFilesDir(context), FOLDER), FILE)

        /** Tests: the worker of the stores made by [forApp] from now on (a test runs the work at once). */
        @Volatile
        var testWorker: Executor? = null

        /** The store of the app: the keyboard's. */
        fun forApp(context: Context, enabled: () -> Boolean, deliver: (Runnable) -> Unit): ClipboardHistoryStore {
            val app = context.applicationContext ?: context
            return ClipboardHistoryStore({ fileOf(app) }, { Vault.sealer(app) }, enabled, deliver, testWorker ?: newWorker())
        }

        /** Deletes the file (the settings, when the switch goes off; off the main thread). */
        fun deleteHistory(context: Context) {
            val f = fileOf(context)
            f.delete()
            File(f.parentFile, f.name + ".tmp").delete()
        }

        /**
         * Deletes the history when "Keep a clipboard history" is off. Called after everything in the settings that can turn it
         * off (the switch, a restored settings file, "Reset all settings"), so the history never outlives the switch, also when
         * the keyboard is not running then (off the main thread).
         */
        fun forgetIfOff(context: Context, prefs: io.github.namanwtf.kaon.settings.KaonPrefs) {
            if (!prefs.clipboardHistory) deleteHistory(context)
        }

        /** One background thread, started when there is work and ended after a few idle seconds. */
        fun newWorker(): Executor = ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
            Thread(r, "kaon-clips").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }.apply { allowCoreThreadTimeOut(true) }
    }
}

/**
 * Decides, at one look at the clipboard ([ClipboardChip.readIf]), whether the clip goes into the history. The text is read
 * only when it may be kept; a clip seen once is not read again. Never kept:
 *  - anything while the keyboard is in a private field ([look]'s `fieldAllowed` false: a password, incognito (the app's flag or
 *    Kaon's switch) or no-suggestions field): the clip on the clipboard then is remembered as never to be kept, and is taken
 *    out of the history if it was there (the user is probably about to paste it into that field);
 *  - a clip the copying app marked sensitive (`ClipDescription.EXTRA_IS_SENSITIVE`), or that is not text;
 *  - a clip copied longer ago than the history keeps clips;
 *  - text that is blank, longer than [ClipHistoryRules.MAX_CHARS], or looks like a password, a code, a card or account number
 *    or a key ([ClipboardChip.looksSecret]).
 * What it remembers is time stamps only (numbers), in memory.
 */
class ClipCapture(private val now: () -> Long = System::currentTimeMillis) {
    enum class Outcome { NOTHING, KEPT, SEEN, PRIVATE_FIELD, REFUSED, SENSITIVE, NOT_TEXT, TOO_OLD, NOT_STORABLE }

    private val seen = ArrayDeque<Long>()
    private val refused = ArrayDeque<Long>()

    /**
     * One look. [read] is [ClipboardChip.readIf] (or a test's): it hands over the clip's facts and returns the text when told
     * yes. [keep] is called with what to keep; [forget] with the stamp of a clip seen in a private field.
     */
    fun look(
        read: ((ClipFacts) -> Boolean) -> String?,
        fieldAllowed: Boolean,
        keepMs: Long,
        keep: (text: String, copiedAt: Long, stamp: Long) -> Unit,
        forget: (Long) -> Unit,
    ): Outcome {
        var outcome = Outcome.NOTHING
        var stamp = 0L
        val text = read { f ->
            stamp = f.stamp
            val t = now()
            outcome = when {
                !fieldAllowed -> Outcome.PRIVATE_FIELD
                f.stamp in refused -> Outcome.REFUSED
                f.stamp != 0L && f.stamp in seen -> Outcome.SEEN
                f.sensitive -> Outcome.SENSITIVE
                !f.text -> Outcome.NOT_TEXT
                f.stamp > 0L && t - f.stamp >= keepMs -> Outcome.TOO_OLD
                else -> Outcome.KEPT
            }
            when (outcome) {
                Outcome.PRIVATE_FIELD, Outcome.SENSITIVE -> remember(refused, f.stamp)
                else -> remember(seen, f.stamp)
            }
            outcome == Outcome.KEPT
        }
        if (outcome == Outcome.PRIVATE_FIELD) forget(stamp)
        if (outcome != Outcome.KEPT) return outcome
        if (text == null || !ClipHistoryRules.storable(text)) return Outcome.NOT_STORABLE
        val t = now()
        val at = if (stamp <= 0L || stamp > t) t else stamp
        keep(text, at, stamp)
        return Outcome.KEPT
    }

    private fun remember(q: ArrayDeque<Long>, stamp: Long) {
        if (stamp == 0L || stamp in q) return
        if (q.size >= REMEMBERED) q.removeFirst()
        q.addLast(stamp)
    }

    private companion object {
        const val REMEMBERED = 16
    }
}
