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
 * clip's time stamp as the system gave it, to know the same clip again without reading its text. [user]: the Android user or
 * profile (a work profile is one) of the app whose field the keyboard was in when it was taken: it is only offered there.
 */
class HistoryClip(val text: String, val copiedAt: Long, val stamp: Long, val user: Int, val pinned: Boolean = false) {
    fun withPin(on: Boolean, at: Long = copiedAt) = HistoryClip(text, at, stamp, user, on)

    /** The same clip: the same time stamp, text and user (a clip handed to the panel may be an older copy of it). */
    fun same(o: HistoryClip) = stamp == o.stamp && user == o.user && text == o.text
}

/** What is kept, and for how long: pure functions over the list (newest first), used by [ClipboardHistoryStore]. */
object ClipHistoryRules {
    /** Unpinned clips kept at most (the oldest goes first). */
    const val MAX_UNPINNED = 20

    /** Pinned clips at most: one more is refused. */
    const val MAX_PINNED = 10

    /** A longer text is not kept. */
    const val MAX_CHARS = 4_000

    /** Stamps of clips the user deleted (or that were on the clipboard in a private field) remembered, so they do not come back. */
    const val MAX_GONE = 20

    /** A clip dated more than this in the future (the clock was set back) has expired: unsure is gone. */
    const val FUTURE_SLACK_MS = 60_000L

    /** Android's user ids: an app's uid divided by this (`UserHandle.PER_USER_RANGE`) is its user or profile. */
    const val PER_USER_RANGE = 100_000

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

    /**
     * Whether [text] may be kept at all: not blank, not too long, nothing [looksPrivate], and nothing the copied-text chip hides
     * ([ClipboardChip.looksSecret]) unless it is one of the harmless shapes that rule takes for a key ([harmless]).
     */
    fun storable(text: String): Boolean =
        text.isNotBlank() && text.length <= MAX_CHARS && !looksPrivate(text) && (!ClipboardChip.looksSecret(text) || harmless(text))

    private val SPACES = Regex("\\s+")
    private val SEED_WORD = Regex("[a-z]+")
    private val LIST_NUMBER = Regex("[0-9]{1,2}[.)]?")
    private val PASS_PART = Regex("[A-Za-z]{2,}[0-9]*")
    private val CODE_GROUPS = Regex("[0-9]{3}[ -][0-9]{3}|[0-9]{4}[ -][0-9]{4}")
    private val LONG_DIGITS = Regex("[0-9]{9,}")
    private val CODE_LINE = Regex("(?:[0-9]{1,2}[.)]\\s*)?(?:[0-9]{4,10}|[0-9]{3,5}(?:[ -][0-9]{3,5})+|[A-Za-z0-9]{4,5}-[A-Za-z0-9]{4,5})")
    private val EMAIL = Regex("[^@\\s]+@[^@\\s]+\\.[A-Za-z]{2,}")
    private val LABEL = Regex("(?i)\\b(pin|password|passcode|passwort|code|otp|cvv|wi-?fi)\\b")
    private val LABEL_SPLIT = Regex("[\\s:=,;]+")
    private val SHORT_CODE = Regex("[0-9]{3,10}")
    private val CARD_LIKE = Regex("[0-9](?:[ -]?[0-9]){8,}")
    /** Shapes that never look like a password: the history's own rules for one word let them through. */
    private val PLAIN = listOf(
        Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}(?:T[0-9:.]+Z?)?"), // an ISO date
        Regex("[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+(?::[0-9]+)?/\\S*"), // a domain with a path
        Regex("#(?:[0-9A-Fa-f]{3}|[0-9A-Fa-f]{6})"), // a colour
        Regex("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?::[0-9]{1,5})?"), // an IPv4 address
    )
    private val HARMLESS = PLAIN + listOf(
        Regex("(?i)[^/\\\\]+\\.(?:txt|pdf|docx?|xlsx?|pptx?|odt|csv|jpe?g|png|gif|webp|heic|svg|mp3|m4a|wav|mp4|mov|zip|apk|json|xml|html?|md|kt|java|py|js|ts|c|cpp|h|log)"), // a file name
        Regex("v?[0-9]{1,4}(?:\\.[0-9]{1,3}){1,3}(?:[-+][0-9A-Za-z.]+)?"), // a version
        Regex("[@#][A-Za-z_][A-Za-z0-9_.]{1,30}"), // a handle or a hashtag
        Regex("(?=[^_]*_)(?=.*[0-9])[A-Za-z][A-Za-z0-9]*(?:_[A-Za-z0-9]+)+"), // an identifier with digits, such as x86_64
    )

    /**
     * One word of a harmless shape that the chip's rule can take for a key: an ISO date, a domain with a path, a file name with
     * a common extension, a version (v1.2.3), a colour (#FF5733), a handle or a hashtag, an IPv4 address, an identifier
     * (x86_64). Never with something like a card number in it, never digits alone. This overrides the chip's rule only: the
     * history's own rules ([looksPrivate]) still apply, and let through only the shapes that never look like a password ([plain]).
     */
    fun harmless(text: String): Boolean = oneWordOf(text, HARMLESS)

    /** One word that never looks like a password: an ISO date, a domain with a path, a colour (#RGB, #RRGGBB), an IPv4 address. */
    fun plain(text: String): Boolean = oneWordOf(text, PLAIN)

    private fun oneWordOf(text: String, shapes: List<Regex>): Boolean {
        val s = text.trim()
        if (s.isEmpty() || SPACES.containsMatchIn(s) || s.all { it.isDigit() } || CARD_LIKE.containsMatchIn(s)) return false
        return shapes.any { it.matches(s) }
    }

    /**
     * The history's own filter, stricter than the chip's (a kept clip lasts; a chip lasts a minute), against passwords from
     * managers that do not mark their clips sensitive. Never kept:
     *  - lines that are all codes (a list of backup codes: digit groups, 4 to 10 digits, xxxx-yyyy), list numbers allowed;
     *  - 12 to 24 words of letters only, in any case, list numbers left out (a wallet's recovery phrase);
     *  - up to 60 characters that name a pin, password, passcode, code, otp, cvv or wifi and hold something shaped like a code
     *    or a password ("PIN: 4821", "password: hunter22", "Your code is 482913");
     *  - a code in two groups of 3 or 4 digits (123 456, 123-456, 1234 5678);
     *  - one word with a run of 9 or more digits (an account number; a phone number written in one run, too);
     *  - one word (not an email address, a web address or a [plain] shape) that is: 3 or more words joined by `-`, `_` or `.`
     *    (a generated passphrase such as unworldly-drone-crisp; a dotted name whose last part has at most 3 letters is kept);
     *    8 to 64 characters of 3 or more kinds (upper case, lower case, digits, others: "BlueSky!Ocean"); or 6 to 12 characters
     *    with letters and digits ("hunter22").
     * A sentence, an address, a web or email address, a phone number written with spaces and a single word ("Sunshine", even
     * "Password") are kept, and so is a passphrase of words with spaces ("correct horse battery staple"): those are the limits.
     * Harmless words of other shapes are refused when one of these rules takes them ("v1.2.3", "x86_64", "Report_Final_v2.pdf").
     */
    fun looksPrivate(text: String): Boolean {
        val s = text.trim()
        if (s.isEmpty()) return false
        val lines = s.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size >= 2 && lines.all { l -> CODE_LINE.matches(l) && l.any { it.isDigit() } }) return true
        val words = s.split(SPACES).filter { !LIST_NUMBER.matches(it) }
        if (words.size in 12..24 && words.all { SEED_WORD.matches(it.lowercase()) }) return true
        if (s.length <= 60 && LABEL.containsMatchIn(s) && s.split(LABEL_SPLIT).any { t -> !LABEL.matches(t) && secretToken(t) }) return true
        if (SPACES.containsMatchIn(s)) return CODE_GROUPS.matches(s)
        if (EMAIL.matches(s) || "://" in s || s.startsWith("www.", ignoreCase = true)) return false
        if (CODE_GROUPS.matches(s) || LONG_DIGITS.containsMatchIn(s)) return true
        if (plain(s)) return false
        return passwordShaped(s)
    }

    /** One word shaped like a passphrase or a password (see [looksPrivate]). */
    private fun passwordShaped(s: String): Boolean {
        for (sep in charArrayOf('-', '_', '.')) {
            val parts = s.split(sep)
            if (parts.size < 3 || !parts.all { PASS_PART.matches(it) }) continue
            if (sep == '.' && parts.last().length <= 3) continue
            return true
        }
        var kinds = 0
        if (s.any { it.isUpperCase() }) kinds++
        if (s.any { it.isLowerCase() }) kinds++
        if (s.any { it.isDigit() }) kinds++
        if (s.any { !it.isLetterOrDigit() }) kinds++
        if (s.length in 8..64 && kinds >= 3) return true
        return s.length in 6..12 && s.any { it.isLetter() } && s.any { it.isDigit() } && ':' !in s
    }

    /** A word after a label such as "PIN:": digits (3 to 10), or shaped like a password or a key. */
    private fun secretToken(t: String): Boolean =
        t.isNotEmpty() && (SHORT_CODE.matches(t) || passwordShaped(t) || ClipboardChip.looksSecret(t))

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

    /** [clip] put first; the same text of the same user kept before goes (pinned, the new one is pinned); then [prune]. */
    fun add(list: List<HistoryClip>, clip: HistoryClip, now: Long, keepMs: Long): List<HistoryClip> {
        fun dup(c: HistoryClip) = c.text == clip.text && c.user == clip.user
        val put = if (list.any { dup(it) && it.pinned }) clip.withPin(true) else clip
        return prune(listOf(put) + list.filter { !dup(it) }, now, keepMs)
    }

    /**
     * What the panel shows for [user]: the pinned clips, then the clips of this visit ([visit], in memory only), then the other
     * kept ones, each newest first, each text once.
     */
    fun forPanel(kept: List<HistoryClip>, visit: List<HistoryClip>, user: Int): List<HistoryClip> {
        val out = ArrayList<HistoryClip>()
        val texts = HashSet<String>()
        fun put(c: HistoryClip) {
            if (c.user == user && texts.add(c.text)) out += c
        }
        kept.filter { it.pinned }.forEach(::put)
        visit.forEach(::put)
        kept.filter { !it.pinned }.forEach(::put)
        return out
    }
}

/**
 * The file's format, before it is sealed: a header line, then one line per clip and per remembered stamp.
 *
 *     KAON-CLIPS 1
 *     C <TAB> P or U <TAB> copiedAt <TAB> stamp <TAB> user <TAB> text (\\, \n, \r and \t escaped)
 *     G <TAB> stamp
 */
object ClipHistoryFormat {
    const val HEADER = "KAON-CLIPS 1"

    class Contents(val clips: List<HistoryClip>, val gone: List<Long>)

    fun encode(clips: List<HistoryClip>, gone: List<Long>): ByteArray {
        val sb = StringBuilder(HEADER).append('\n')
        for (c in clips) {
            sb.append("C\t").append(if (c.pinned) 'P' else 'U').append('\t').append(c.copiedAt).append('\t').append(c.stamp)
                .append('\t').append(c.user).append('\t')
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
            val f = line.split('\t', limit = 6)
            when {
                f.size == 6 && f[0] == "C" -> {
                    val at = f[2].toLongOrNull() ?: continue
                    val stamp = f[3].toLongOrNull() ?: continue
                    val user = f[4].toIntOrNull() ?: continue
                    clips += HistoryClip(unescape(f[5]), at, stamp, user, pinned = f[1] == "P")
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
 *  - The keyboard calls it on its main thread; all the work (the file, the key) is done on one background thread for the whole
 *    app that ends when idle ([sharedWorker]: a switch turned off, on and off again is done in that order), and what changed
 *    comes back through [deliver] into [clips] and [listener]. Nothing runs on a timer: expired clips go whenever the file is
 *    opened, and when the keyboard is hidden after it was ([release]).
 *  - The file is opened only when needed (the panel opens, clips are kept, a private field takes one out), never because the
 *    keyboard is shown, and the clips leave memory when the keyboard is hidden ([release]).
 *  - With the setting off ([enabled] false) nothing is read or kept, and the file is deleted wherever the store looks at it.
 *  - A file that can never be opened (damaged, its key gone) is deleted: the history starts empty. A file that cannot be opened
 *    now (the Keystore failed) is never written over in this visit.
 */
class ClipboardHistoryStore(
    private val file: () -> File,
    private val sealer: () -> Sealer,
    private val enabled: () -> Boolean,
    private val deliver: (Runnable) -> Unit,
    private val worker: Executor = sharedWorker(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** The clips as last delivered (newest first). Main thread. */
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

    /** The clips of a visit that ended well ([ClipCapture.endVisit], oldest first): kept, unless the user deleted one before. */
    fun keep(new: List<HistoryClip>, keepMs: Long) = work {
        var l = list
        for (c in new) if (c.stamp == 0L || c.stamp !in gone) l = ClipHistoryRules.add(l, c, now(), keepMs)
        change(l)
        prune(keepMs)
    }

    /** A field starts, the panel opens: expired clips go. */
    fun refresh(keepMs: Long) = work { prune(keepMs) }

    fun remove(clip: HistoryClip) = work { change(list.filter { !it.same(clip) }, clip.stamp) }

    /**
     * Pins or unpins [clip] (pinning one of the visit, not kept yet, keeps it now); an unpinned clip's time starts again now.
     * [refused] (on the main thread) when [ClipHistoryRules.MAX_PINNED] are pinned already.
     */
    fun setPinned(clip: HistoryClip, pinned: Boolean, keepMs: Long, refused: () -> Unit = {}) = work {
        if (pinned && list.count { it.pinned } >= ClipHistoryRules.MAX_PINNED) {
            deliver(Runnable { refused() })
            return@work
        }
        val t = now()
        val l = if (pinned && list.none { it.same(clip) }) ClipHistoryRules.add(list, clip.withPin(true), t, keepMs)
        else list.map { if (it.same(clip)) it.withPin(pinned, if (pinned) it.copiedAt else t) else it }
        change(ClipHistoryRules.prune(l, t, keepMs))
    }

    /** "Clear all": every clip that is not pinned. */
    fun clearUnpinned() = work {
        val stamps = list.filter { !it.pinned }.map { it.stamp }
        change(list.filter { it.pinned }, *stamps.toLongArray())
    }

    /** The clip with [stamp] was on the clipboard in a private field: it goes (unless pinned) and never comes back. */
    fun forgetStamp(stamp: Long) = work { change(list.filter { it.pinned || it.stamp != stamp }, stamp) }

    /** The setting went off: everything goes, the file first, read or not, and the mark of this install's choice ([MARK]). */
    fun deleteAll() = worker.execute {
        forgetInMemory()
        runCatching {
            val f = file()
            File(f.parentFile, MARK).delete()
            deleteFiles(f)
        }
        publish(ready = false)
    }

    /** The keyboard is hidden: expired clips go from the file, and the clips leave memory (read again when next needed). */
    fun release(keepMs: Long) = worker.execute {
        if (loaded && !held) runCatching { prune(keepMs) }
        forgetInMemory()
        publish(ready = false)
    }

    private fun forgetInMemory() {
        list = emptyList()
        gone = emptyList()
        held = false
        loaded = false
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
        val f = file()
        if (!enabled()) {
            deleteFiles(f)
            return
        }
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
            deleteFiles(f)
        } catch (_: IllegalArgumentException) {
            deleteFiles(f)
        }
    }

    private fun save() {
        if (!enabled()) {
            list = emptyList()
            gone = emptyList()
            deleteFiles(file())
            return
        }
        if (held) return
        if (list.isEmpty() && gone.isEmpty()) {
            deleteFiles(file())
            return
        }
        try {
            SealedFile.writeAtomically(file(), sealer().seal(ClipHistoryFormat.encode(list, gone), LABEL))
        } catch (_: VaultUnavailable) {
            // kept in memory for this visit only
        } catch (_: java.io.IOException) {
        }
    }

    companion object {
        const val FOLDER = "clipboard"
        const val FILE = "history.sealed"
        const val LABEL = "clipboard"

        /**
         * An empty file next to the history, made when the user turns the history on in this install ([markOn]). The switch
         * alone is not enough: the settings can come from another phone (Android 12's device-to-device transfer carries them;
         * `no_backup`, where this file lives, stays behind), and a history the user never turned on on this phone is off
         * ([confirmOn]).
         */
        const val MARK = "on"

        /** A file far bigger than [ClipHistoryRules] allows is not this history. */
        const val MAX_FILE_BYTES = 2L * 1024 * 1024

        /** The history's file in the app's no-backup folder (credential-encrypted storage: only after the first unlock). */
        fun fileOf(context: Context): File =
            File(File(io.github.namanwtf.kaon.directboot.AppStorage.noBackupFilesDir(context), FOLDER), FILE)

        /** Tests: the worker of every store and delete from now on (a test runs the work at once). */
        @Volatile
        var testWorker: Executor? = null

        private val worker: Executor by lazy {
            ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
                Thread(r, "kaon-clips").apply {
                    isDaemon = true
                    priority = Thread.MIN_PRIORITY
                }
            }.apply { allowCoreThreadTimeOut(true) }
        }

        /** The app's one background thread for the history, started when there is work and ended after a few idle seconds. */
        fun sharedWorker(): Executor = testWorker ?: worker

        /** The store of the app: the keyboard's. */
        fun forApp(context: Context, enabled: () -> Boolean, deliver: (Runnable) -> Unit): ClipboardHistoryStore {
            val app = context.applicationContext ?: context
            return ClipboardHistoryStore({ fileOf(app) }, { Vault.sealer(app) }, enabled, deliver)
        }

        /** The file, the file being written and their folder go. */
        private fun deleteFiles(f: File) {
            f.delete()
            File(f.parentFile, f.name + ".tmp").delete()
            f.parentFile?.delete() // only when empty
        }

        /** Deletes the history and its [MARK] (the switch went off), on the history's thread: after any work queued before. */
        fun deleteHistory(context: Context) {
            val app = context.applicationContext ?: context
            sharedWorker().execute {
                runCatching {
                    val f = fileOf(app)
                    File(f.parentFile, MARK).delete()
                    deleteFiles(f)
                }
            }
        }

        /** Whether the [MARK] is there (one look at the disk; never before the first unlock: the caller checks). */
        fun marked(context: Context): Boolean = runCatching { File(fileOf(context).parentFile, MARK).isFile }.getOrDefault(false)

        /** The user turns the history on, here: its [MARK] is made, on the history's thread (before the switch is stored). */
        fun markOn(context: Context) {
            val app = context.applicationContext ?: context
            sharedWorker().execute {
                runCatching {
                    val dir = fileOf(app).parentFile!!
                    dir.mkdirs()
                    File(dir, MARK).createNewFile()
                }
            }
        }

        /**
         * Whether the switch's "on" stands, on the history's thread (after a [markOn] queued before): on without its [MARK]
         * (settings carried from another phone, or the app's storage cleared) is off, and the switch is put back off.
         * [done] is told the answer on the history's thread. Never before the first unlock (the mark is in credential-encrypted
         * storage): the caller checks.
         */
        fun confirmOn(context: Context, prefs: io.github.namanwtf.kaon.settings.KaonPrefs, done: (Boolean) -> Unit = {}) {
            val app = context.applicationContext ?: context
            sharedWorker().execute {
                val marked = marked(app)
                if (!marked && prefs.clipboardHistory) prefs.clipboardHistory = false
                done(marked && prefs.clipboardHistory)
            }
        }

        /**
         * Deletes the history when "Keep a clipboard history" is off. Called after everything in the settings that can turn it
         * off (the switch, a restored settings file, "Reset all settings"), so the history never outlives the switch, also when
         * the keyboard is not running then.
         */
        fun forgetIfOff(context: Context, prefs: io.github.namanwtf.kaon.settings.KaonPrefs) {
            if (!prefs.clipboardHistory) deleteHistory(context)
        }
    }
}

/**
 * Decides, at one look at the clipboard ([ClipboardChip.look]), whether the clip goes into the history, and holds the clips of
 * this visit (the keyboard shown until it is hidden) in memory only. When the visit ends ([endVisit]) without a private field
 * coming in it, the clips a newer copy replaced are sealed into the file; the newest, if it is still on the clipboard (a
 * password manager that clears it after a while is a sign that it was a password), waits in memory until the next field starts,
 * shown or not, and is sealed then only if that field is not private ([openStart], [privateStart]). The text is read only when it may be kept; a clip seen once is not read
 * again. Never kept:
 *  - anything seen in a private field (a password, incognito (the app's flag or Kaon's switch) or no-suggestions field): that
 *    clip is remembered as never to be kept, and the clips of the visit are dropped ([privateField]);
 *  - a clip the copying app marked sensitive (`ClipDescription.EXTRA_IS_SENSITIVE`), or that is not text;
 *  - a clip copied longer ago than the history keeps clips;
 *  - text that is not [ClipHistoryRules.storable].
 * What it remembers besides the visit's clips is time stamps only (numbers), in memory.
 */
class ClipCapture(private val now: () -> Long = System::currentTimeMillis) {
    private val seen = ArrayDeque<Long>()
    private val refused = ArrayDeque<Long>()
    private val pending = ArrayList<HistoryClip>()
    private var probation: HistoryClip? = null
    private var sealedOnClipboard = 0L
    private var wanted: ClipFacts? = null
    private var wantedUser = 0

    /**
     * The clips held in memory, newest first: those taken in this visit, then the newest of the last visit, waiting for the
     * next field to start ([openStart], [privateStart]).
     */
    val visit: List<HistoryClip> get() = probation?.let { pending + it } ?: pending

    /**
     * A look in a field that is not private found the clip [f] (user [user]): whether its text is wanted, to be [take]n.
     * Not when it was seen or refused before, is marked sensitive, is not text or is too old.
     */
    fun consider(f: ClipFacts, keepMs: Long, user: Int): Boolean {
        wanted = null
        if (f.stamp != sealedOnClipboard) sealedOnClipboard = 0L // something else was copied since
        if (f.stamp != 0L && (f.stamp in refused || f.stamp in seen)) return false
        if (f.sensitive) {
            remember(refused, f.stamp)
            return false
        }
        remember(seen, f.stamp)
        if (!f.text || (f.stamp > 0L && now() - f.stamp >= keepMs)) return false
        wanted = f
        wantedUser = user
        return true
    }

    /** The text of the clip [consider] wanted: held for this visit when [ClipHistoryRules.storable]. */
    fun take(text: String?) {
        val f = wanted ?: return
        wanted = null
        if (text == null || !ClipHistoryRules.storable(text)) return
        val t = now()
        val clip = HistoryClip(text, if (f.stamp <= 0L || f.stamp > t) t else f.stamp, f.stamp, wantedUser)
        pending.removeAll { it.text == text && it.user == wantedUser }
        pending.add(0, clip)
        while (pending.size > ClipHistoryRules.MAX_UNPINNED) pending.removeAt(pending.size - 1)
    }

    /**
     * A private field came: the clip on the clipboard ([stamp], 0 for none or unknown) is never kept, nor is anything held in
     * memory (this visit's clips, the last visit's newest).
     */
    fun privateField(stamp: Long) {
        wanted = null
        remember(refused, stamp)
        probation?.let { remember(refused, it.stamp) }
        probation = null
        pending.clear()
    }

    /**
     * The visit is over (the keyboard is hidden): the clips to keep now, oldest first. [current] is the time stamp of the clip on
     * the clipboard now (null: none). The newest clip of the visit, if it is still there, waits in memory for the next field to
     * start ([openStart], [privateStart]): a password copied for a box the keyboard is not shown in (a hardware keyboard, a
     * password manager's own) is dropped then. The others were replaced by it: they are kept now.
     */
    fun endVisit(current: Long?): List<HistoryClip> {
        val out = ArrayList<HistoryClip>()
        probation?.let { out += it } // waited through a whole visit with no private field
        probation = null
        pending.drop(1).reversed().forEach { out += it }
        pending.firstOrNull()?.takeIf { it.stamp == current }?.let { probation = it }
        pending.clear()
        if (out.isNotEmpty() && probation == null) sealedOnClipboard = 0L
        return out
    }

    /**
     * A field that is not private starts (with the keyboard shown or not): the last visit's newest clip, if it waits, is to be
     * kept now. Its stamp is remembered (in memory) while it is on the clipboard, for [privateStart].
     */
    fun openStart(): HistoryClip? {
        val c = probation ?: return null
        probation = null
        sealedOnClipboard = c.stamp
        return c
    }

    /**
     * A private field starts (with the keyboard shown or not, so with no look at the clipboard): what is held in memory goes,
     * and the stamp of a clip kept by [openStart] that may still be on the clipboard is returned (0: none), to be forgotten.
     */
    fun privateStart(): Long {
        privateField(0L)
        val stamp = sealedOnClipboard
        sealedOnClipboard = 0L
        return stamp
    }

    /** The user deleted [clip] (or cleared it, [clip] null: every clip of the visit): it does not come back. */
    fun drop(clip: HistoryClip?) {
        pending.removeAll { c -> (clip == null || c.same(clip)).also { if (it) remember(refused, c.stamp) } }
        probation?.let { p ->
            if (clip == null || p.same(clip)) {
                remember(refused, p.stamp)
                probation = null
            }
        }
    }

    /** The setting went off, or the keyboard ends: the clips held in memory go. */
    fun clear() {
        wanted = null
        pending.clear()
        probation = null
        sealedOnClipboard = 0L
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
