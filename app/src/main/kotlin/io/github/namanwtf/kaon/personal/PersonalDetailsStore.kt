package io.github.namanwtf.kaon.personal

import io.github.namanwtf.kaon.ime.SaveScheduler
import io.github.namanwtf.kaon.ime.ThreadSaveScheduler
import io.github.namanwtf.kaon.vault.SealedDataLost
import io.github.namanwtf.kaon.vault.SealedFormat
import io.github.namanwtf.kaon.vault.Sealer
import io.github.namanwtf.kaon.vault.VaultUnavailable
import java.io.File
import java.io.IOException

/**
 * The learned personal details on the disk: one sealed file, `personal.sealed` in [dir] (AES-256-GCM through [sealer], see
 * docs/PRIVACY.md). It is never written in plain text, never exported and never sent anywhere.
 *
 *  - The file is read on the [scheduler]'s thread when the keyboard first needs it ([prepare]); [onReady] is told when it is in.
 *    Until then nothing is offered, and what the user commits waits in memory ([observe]).
 *  - A change is written once, [saveDelayMs] after it (the same debounce as the learned words), on the scheduler's thread, via
 *    a temporary file and an atomic rename; also when the keyboard is hidden ([saveInBackground]).
 *  - A file that can never be opened again (the key is gone, it is damaged) starts fresh and is replaced at the next save.
 *  - A file that cannot be opened now (the Keystore failed) is **held**: nothing is written over it. What the user commits
 *    meanwhile is learned in memory, and what they remove is noted. The read is tried again when a matching field starts
 *    ([prepare]) or the settings ask ([loaded]), at most every [RETRY_MIN_MS] at first and less often while it keeps failing
 *    (up to [RETRY_MAX_MS]); once it works, the file and what was learned meanwhile are merged and saved. [release] tries once
 *    more and otherwise lets go of the held copy, so the next start reads the file afresh.
 *
 * Thread safe.
 */
class PersonalDetailsStore(
    private val dir: File,
    private val sealer: Sealer,
    private val scheduler: SaveScheduler = ThreadSaveScheduler(),
    private val saveDelayMs: Long = SAVE_DELAY_MS,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val clock: () -> Long = { System.currentTimeMillis() / 86_400_000L },
) {
    private val lock = Any()
    private val ioLock = Any()
    private var details: PersonalDetails? = null
    private var loading = false
    private var dirty = false
    private var held = false
    private var retryAt = 0L
    private var retryDelay = RETRY_MIN_MS
    private var pendingSave: Runnable? = null
    private var clears = 0L

    /** What was committed before the file was read: applied when it is in. */
    private val waiting = ArrayList<Pair<PersonalKind, String>>()

    /** What the user removed while the file was held: removed from it too once it is read. */
    private val removedWhileHeld = ArrayList<Pair<PersonalKind, String>>()

    /** Told (on the scheduler's thread) when the file has been read. */
    @Volatile
    var onReady: Runnable? = null

    /** True while the file could not be opened (see the class comment). */
    val isHeld: Boolean get() = synchronized(lock) { held }

    /** The details, or null while they are not read yet. Starts the read. */
    fun peek(): PersonalDetails? {
        synchronized(lock) { details?.let { return it } }
        prepare()
        return null
    }

    /** Reads the file in the background, if it is not read or being read; tries a held file again when its pause is over. */
    fun prepare() {
        synchronized(lock) {
            if (loading) return
            if (details != null && !(held && nowMs() >= retryAt)) return
            loading = true
        }
        scheduler.run { load() }
    }

    /** Reads the file now, on the calling thread (the settings screen, off the main thread); tries a held file again. */
    fun loaded(): PersonalDetails {
        synchronized(lock) {
            val d = details
            if (d != null && !(held && nowMs() >= retryAt && !loading)) return d
            if (d != null) loading = true
        }
        return load()
    }

    private fun load(): PersonalDetails {
        val epoch = synchronized(lock) { clears }
        val d = PersonalDetails(clock = clock)
        var rewrite = false
        var hold = false
        val f = file()
        if (f.isFile) {
            try {
                if (f.length() > PersonalDetails.MAX_FILE_BYTES + SealedFormat.OVERHEAD) throw SealedDataLost("too large")
                d.load(sealer.open(f.readBytes(), LABEL))
            } catch (e: VaultUnavailable) {
                hold = true
            } catch (e: IOException) {
                hold = true
            } catch (e: Exception) {
                rewrite = true // SealedDataLost or a damaged file: start fresh, replaced at the next save
            }
        }
        val ready: PersonalDetails
        synchronized(lock) {
            loading = false
            val existing = details
            if (existing != null && !held) return existing // read twice at once: the first one counts
            if (clears != epoch) {
                d.clear()
                hold = false
            }
            if (existing != null) {
                // a held file read again
                if (hold) {
                    retryAt = nowMs() + retryDelay
                    retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
                    return existing
                }
                existing.absorb(d) // what was learned meanwhile, and the file
                for ((kind, value) in removedWhileHeld) existing.forget(kind, value)
                removedWhileHeld.clear()
                held = false
                retryDelay = RETRY_MIN_MS
                if (dirty || rewrite) markDirty()
                ready = existing
            } else {
                held = hold
                if (hold) {
                    retryAt = nowMs() + retryDelay
                    retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
                }
                for ((kind, value) in waiting) if (d.observe(kind, value)) rewrite = true
                waiting.clear()
                details = d
                ready = d
                if (rewrite) markDirty()
            }
        }
        onReady?.run()
        return ready
    }

    /** The user committed [value] in a field of [kind]: learned on its second time (see [PersonalDetails.observe]). */
    fun observe(kind: PersonalKind, value: String) {
        synchronized(lock) {
            val d = details
            if (d == null) {
                if (waiting.size < MAX_WAITING) waiting += kind to value
            } else if (d.observe(kind, value)) {
                markDirty()
            }
        }
        if (synchronized(lock) { details == null }) prepare()
    }

    /** The best learned values of [kind] starting with [typed]; empty while the file is not read yet. */
    fun offers(kind: PersonalKind, typed: String, limit: Int): List<String> = peek()?.offers(kind, typed, limit).orEmpty()

    // ---- the settings screen (off the main thread) ----

    fun all(): List<PersonalDetail> = readable().all()

    /** [loaded], or [LearnedDataUnavailable] when the file is held: what is in memory then is not all that was learned. */
    private fun readable(): PersonalDetails {
        val d = loaded()
        if (isHeld) throw io.github.namanwtf.kaon.vault.LearnedDataUnavailable("learned details cannot be read now")
        return d
    }

    fun count(): Int = readable().size

    fun forget(kind: PersonalKind, value: String): Boolean {
        loaded()
        return forgetLoaded(kind, value)
    }

    /** Forgets [value] of [kind] from what is in memory (without reading the file): a chip held on the strip. */
    fun forgetLoaded(kind: PersonalKind, value: String): Boolean {
        synchronized(lock) {
            val d = details ?: return false
            val removed = d.forget(kind, value)
            if (held) removedWhileHeld += kind to value
            if (removed) markDirty()
            return removed
        }
    }

    /** Forgets everything, in memory and on the disk (the file is deleted). */
    fun clear() {
        synchronized(ioLock) {
            synchronized(lock) {
                details?.clear()
                waiting.clear()
                removedWhileHeld.clear()
                dirty = false
                held = false
                retryDelay = RETRY_MIN_MS
                clears++
                pendingSave?.run()
                pendingSave = null
                file().delete()
                tmpFile().delete()
            }
        }
    }

    /** Learning was switched off: what was seen only once (memory only) is forgotten too. */
    fun dropPending() {
        synchronized(lock) {
            details?.dropPending()
            waiting.clear()
        }
    }

    // ---- saving ----

    private fun markDirty() {
        dirty = true
        if (pendingSave == null) pendingSave = scheduler.schedule(saveDelayMs, Runnable { saveNow() })
    }

    /** Writes what changed, now, on the calling thread. */
    fun saveNow() {
        synchronized(ioLock) {
            val bytes = synchronized(lock) {
                pendingSave?.run()
                pendingSave = null
                if (!dirty || held) return
                dirty = false
                details?.serialize() ?: return
            }
            try {
                writeAtomically(sealer.seal(bytes, LABEL))
            } catch (e: IOException) {
                synchronized(lock) { dirty = true } // again with the next change
            } catch (e: VaultUnavailable) {
                synchronized(lock) { dirty = true }
            }
        }
    }

    /** The keyboard is hidden: write what changed in the background, keep everything in memory. */
    fun saveInBackground() {
        val has = synchronized(lock) {
            pendingSave?.run()
            pendingSave = null
            dirty && !held
        }
        if (has) scheduler.run { saveNow() }
    }

    /**
     * The system is short of memory (or the keyboard goes): save, then let go of what is in memory (read again next time). A held
     * file is tried once more first; if it still cannot be opened, the copy in memory is let go of all the same.
     */
    fun release() {
        synchronized(lock) {
            pendingSave?.run()
            pendingSave = null
        }
        scheduler.run {
            val retry = synchronized(lock) {
                if (held && details != null && !loading) {
                    loading = true
                    true
                } else {
                    false
                }
            }
            if (retry) load()
            saveNow()
            synchronized(lock) {
                if (!loading && (held || !dirty)) {
                    details = null
                    held = false
                    dirty = false
                    removedWhileHeld.clear()
                    retryDelay = RETRY_MIN_MS
                }
            }
            scheduler.shutdown()
        }
    }

    private fun file() = File(dir, FILE_NAME)

    private fun tmpFile() = File(dir, "$FILE_NAME.tmp")

    /** Through a temporary file, synced to the disk, and an atomic rename. */
    private fun writeAtomically(bytes: ByteArray) = io.github.namanwtf.kaon.vault.SealedFile.writeAtomically(file(), bytes)

    companion object {
        const val FILE_NAME = "personal.sealed"
        const val LABEL = "personal"
        const val SAVE_DELAY_MS = 30_000L
        const val RETRY_MIN_MS = 30_000L
        const val RETRY_MAX_MS = 600_000L
        private const val MAX_WAITING = 16
    }
}
