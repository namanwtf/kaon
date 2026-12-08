package io.github.namanwtf.kaon.vault

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * The key that protects the data key. Kaon's real one lives in the Android Keystore ([KeystoreMasterKey]): it never leaves the
 * secure hardware, so it cannot be copied off the phone.
 */
interface MasterKey {
    /** Encrypts the data key [key]. Creates the master key when there is none. @throws VaultUnavailable */
    fun wrap(key: ByteArray): ByteArray

    /**
     * Decrypts a data key made by [wrap].
     * @throws MasterKeyMismatch when the master key is there but does not open the blob (it was in hand: no need to ask again)
     * @throws SealedDataLost when the master key is certainly absent, or the blob is not a wrapped key at all
     * @throws VaultUnavailable when the Keystore could not be used now
     */
    fun unwrap(blob: ByteArray): ByteArray

    /** True when [unwrap] never waits on secure hardware (a key in memory): then the main thread need not wait for a warm-up. */
    val isFast: Boolean get() = false
}

/** The master key is there, but the wrapped data key does not open with it (a damaged file, or a Keystore that misbehaves). */
class MasterKeyMismatch(message: String, cause: Throwable? = null) : SealedDataLost(message, cause)

/**
 * A master key that lives only in this process: for a phone (or a test machine) without the Android Keystore. What is sealed
 * with it opens until the process ends; after that it is [SealedDataLost] and starts fresh. Nothing is ever written in plain
 * text because of it.
 */
class MemoryMasterKey(private val random: SecureRandom = SecureRandom()) : MasterKey {
    private val key: SecretKey = SecretKeySpec(ByteArray(32).also { random.nextBytes(it) }, "AES")

    override fun wrap(key: ByteArray): ByteArray = SealedFormat.seal(this.key, key, LABEL, random)

    /** A key in memory never outlives its process: a data key it does not open was wrapped by one that is gone (absent). */
    override fun unwrap(blob: ByteArray): ByteArray = SealedFormat.open(key, blob, LABEL)

    override val isFast: Boolean get() = true

    private companion object {
        const val LABEL = "kaon-data-key"
    }
}

/**
 * Envelope encryption: one random AES-256 data key encrypts every learned-data file in software (AES-256-GCM, see
 * [SealedFormat]); the data key itself is stored only wrapped by the [master] key, in [keyFile]. The data key is unwrapped once
 * per process, so saving costs no Keystore round trip (StrongBox in particular is slow), and the master key never leaves the
 * Keystore.
 *
 * [keyFile] is the one thing every learned file depends on, so it is replaced only when the data it protects is certainly
 * gone:
 *  - The Keystore fails now ([VaultUnavailable]), whatever the reason: nothing is replaced; the next call tries again, after a
 *    pause that doubles while it keeps failing ([RETRY_MIN_MS] to [RETRY_MAX_MS]), so a failing Keystore is not asked again on
 *    every keystroke. A reader off the main thread that arrives during the first pause waits it out (at most [RETRY_MIN_MS])
 *    and tries once more, rather than failing at once: one hiccup when the keyboard starts costs nothing.
 *  - The master key is certainly absent ([SealedDataLost] from [MasterKey.unwrap]): a new data key; the old wrapped one is kept
 *    as `vault.key.old` (an existing one is not overwritten: `.old.1`, `.old.2`, then the last slot is reused). Every older
 *    file starts fresh, once; nothing loops.
 *  - The master key is there but does not open [keyFile] ([MasterKeyMismatch], or a key of the wrong size): held like a
 *    failure in this process, and noted in `vault.key.lost`; only when it happens again in a later process is a new data key
 *    made (the old one kept as above).
 *  - No [keyFile]: a key written just before a crash (`vault.key.tmp`) or kept from before (`vault.key.old`...) is put back,
 *    newest first, but only one that opens at least one of the sealed data files there ([labelOf] names what each file is
 *    sealed for): an older kept key that merely unwraps would make the newer files unreadable. With no such key, when sealed
 *    data files are there (they need the key that is missing), it is held under the same two-run rule; with no sealed data
 *    (a new install, or the plain files of 0.1.8) the newest kept key that unwraps is put back, or else a data key is made.
 *
 * [isReady] tells the main thread whether the data key is in memory; [prepare] unwraps it on one shared background thread.
 *
 * Thread safe.
 */
class EnvelopeSealer(
    private val master: MasterKey,
    private val keyFile: File,
    private val random: SecureRandom = SecureRandom(),
    private val now: () -> Long = { System.nanoTime() / 1_000_000L },
    private val background: (Runnable) -> Unit = { r -> EXECUTOR.execute(r) },
    private val sleep: (Long) -> Unit = { ms -> Thread.sleep(ms) },
    private val onMainThread: () -> Boolean = ::isMainThread,
    /** The label a sealed data file of the folder was sealed with, or null when unknown (see [Vault.labelOf]). */
    private val labelOf: (File) -> String? = { null },
) : Sealer {
    private val lock = Any()

    @Volatile
    private var dataKey: SecretKey? = null

    /** This process (one sealer per process and folder, see [Vault]): what `vault.key.lost` is compared with. */
    private val process = UUID.randomUUID().toString()

    @Volatile
    private var retryAt = Long.MIN_VALUE
    private var retryDelay = RETRY_MIN_MS
    private var failures = 0
    private val warming = AtomicBoolean(false)

    /** How many data keys this sealer made (a new install, or after the old data was certainly lost). */
    @Volatile
    var keysMade: Int = 0
        private set

    override val isReady: Boolean get() = dataKey != null || master.isFast

    /** Unwraps the data key in the background: once at a time, and not while the pause after a failure lasts. */
    override fun prepare() {
        if (dataKey != null || now() < retryAt || !warming.compareAndSet(false, true)) return
        try {
            background(Runnable {
                try {
                    warmUp()
                } finally {
                    warming.set(false)
                }
            })
        } catch (e: RuntimeException) {
            warming.set(false) // the executor refused (the process is going away): nothing to do
        }
    }

    override fun seal(plain: ByteArray, label: String): ByteArray = SealedFormat.seal(key(), plain, label, random)

    override fun open(sealed: ByteArray, label: String): ByteArray {
        // a blob that is not sealed at all is damaged or foreign: do not touch the Keystore for it
        if (!SealedFormat.isSealed(sealed)) throw SealedDataLost("not a sealed blob")
        return SealedFormat.open(key(), sealed, label)
    }

    /** Unwraps the data key now, on the calling thread (a background one). False when the Keystore could not be used. */
    fun warmUp(): Boolean = try {
        key()
        true
    } catch (e: VaultUnavailable) {
        false
    }

    private fun key(): SecretKey {
        dataKey?.let { return it }
        var waited = false
        while (true) {
            val wait = synchronized(lock) {
                dataKey?.let { return it }
                val t = now()
                if (t < retryAt) {
                    // the first pause, off the main thread: wait it out once (a warm-up that failed a moment ago)
                    if (!waited && failures == 1 && retryAt - t <= RETRY_MIN_MS && !onMainThread()) {
                        retryAt - t
                    } else {
                        throw VaultUnavailable("the Keystore failed a moment ago; waiting before asking again")
                    }
                } else {
                    val k = try {
                        loadOrMake()
                    } catch (e: VaultUnavailable) {
                        failures++
                        retryAt = now() + retryDelay
                        retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
                        throw e
                    }
                    failures = 0
                    retryDelay = RETRY_MIN_MS
                    retryAt = Long.MIN_VALUE
                    dataKey = k
                    return k
                }
            }
            waited = true
            sleep(wait)
        }
    }

    private fun loadOrMake(): SecretKey {
        val wrapped = read(keyFile)
        if (wrapped == null) {
            // no data key: one written just before a crash, or one kept from before, is put back, newest first, if it opens
            // the data that is there (an older key that merely unwraps would cost the newer files)
            val data = sealedDataFiles()
            for (candidate in listOf(tmpFile()) + oldFiles().reversed()) {
                val blob = read(candidate) ?: continue
                val raw = try {
                    master.unwrap(blob)
                } catch (e: SealedDataLost) {
                    continue
                }
                if (raw.size != KEY_BYTES) continue
                val key = SecretKeySpec(raw, "AES")
                if (data.isNotEmpty() && data.none { opens(key, it) }) continue
                writeKeyFile(blob)
                lostMark().delete()
                return key
            }
            // sealed files need the key that is missing (a passing file-system error, or a lost file): wait for a later run
            if (data.isNotEmpty() && !failedInEarlierProcess()) {
                throw VaultUnavailable("the data key is missing while sealed data is there; kept, and tried again in a later run")
            }
        } else {
            val raw: ByteArray? = try {
                master.unwrap(wrapped)
            } catch (e: MasterKeyMismatch) {
                null // the master key is there (it was in hand): never asked again whether it exists
            } catch (e: SealedDataLost) {
                ABSENT // the master key is certainly absent: a new data key below
            }
            if (raw != null && raw.size == KEY_BYTES) {
                lostMark().delete()
                return SecretKeySpec(raw, "AES")
            }
            // the master key is there but the data key does not open (or is of the wrong size): replace it only in a later run
            if (raw !== ABSENT && !failedInEarlierProcess()) {
                throw VaultUnavailable("the data key did not open; kept, and tried again in a later run")
            }
        }
        val raw = ByteArray(KEY_BYTES).also { random.nextBytes(it) }
        val blob = master.wrap(raw)
        try {
            writeKeyFile(blob)
        } catch (e: IOException) {
            throw VaultUnavailable("data key file not written", e)
        }
        lostMark().delete()
        keysMade++
        return SecretKeySpec(raw, "AES")
    }

    /** The bytes of [f], or null when there is none. @throws VaultUnavailable when it is there but cannot be read now */
    private fun read(f: File): ByteArray? = try {
        if (f.isFile) f.readBytes() else null
    } catch (e: IOException) {
        throw VaultUnavailable("data key file unreadable", e)
    }

    private fun tmpFile() = File(keyFile.parentFile, keyFile.name + ".tmp")

    private fun lostMark() = File(keyFile.parentFile, keyFile.name + ".lost")

    /** Where replaced data keys are kept, oldest first: `vault.key.old`, `.old.1`, `.old.2`. */
    private fun oldFiles(): List<File> = (0 until OLD_KEPT).map { i -> File(keyFile.parentFile, keyFile.name + ".old" + (if (i == 0) "" else ".$i")) }

    /** The files of the folder sealed with the data key (not the key's own files, nor the plain files of 0.1.8). */
    private fun sealedDataFiles(): List<File> {
        val files = keyFile.parentFile?.listFiles() ?: return emptyList()
        return files.filter { f ->
            f.isFile && !f.name.startsWith(keyFile.name) && runCatching {
                java.io.FileInputStream(f).use { input ->
                    val head = ByteArray(SealedFormat.HEADER_BYTES)
                    input.read(head) == head.size && SealedFormat.isSealed(head)
                }
            }.getOrDefault(false)
        }
    }

    /** True when [key] opens [file] (with the label [labelOf] gives it; false when that is unknown or the file is unreadable). */
    private fun opens(key: SecretKey, file: File): Boolean {
        val label = labelOf(file) ?: return false
        return try {
            if (file.length() > MAX_CHECKED_BYTES) return false
            SealedFormat.open(key, file.readBytes(), label)
            true
        } catch (e: SealedDataLost) {
            false
        } catch (e: IOException) {
            false
        }
    }

    /**
     * True when an earlier process already found the data key unusable; otherwise notes this process in the mark (once) and
     * returns false.
     */
    private fun failedInEarlierProcess(): Boolean {
        val mark = lostMark()
        val noted = try {
            if (mark.isFile) mark.readText().trim() else null
        } catch (e: IOException) {
            null
        }
        if (noted != null && noted.isNotEmpty() && noted != process) return true
        if (noted == null) runCatching { writeSynced(mark, process.toByteArray()) }
        return false
    }

    /**
     * Writes the new wrapped key: synced to the disk, then renamed into place (a key file there at that moment is kept, see
     * the class comment), then the folder synced so that the rename itself survives a power cut.
     */
    private fun writeKeyFile(blob: ByteArray) {
        keyFile.parentFile?.mkdirs()
        val tmp = tmpFile()
        writeSynced(tmp, blob)
        if (keyFile.isFile) {
            val olds = oldFiles()
            val slot = olds.firstOrNull { !it.exists() } ?: olds.last() // the oldest ones are never overwritten
            Files.move(keyFile.toPath(), slot.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        try {
            Files.move(tmp.toPath(), keyFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), keyFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        SealedFile.syncDirectory(keyFile.parentFile)
    }

    private fun writeSynced(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
    }

    companion object {
        private const val KEY_BYTES = 32
        private const val OLD_KEPT = 3

        /** A sealed file larger than this is not read just to check a kept key (the learned files are far smaller). */
        private const val MAX_CHECKED_BYTES = 8L * 1024 * 1024
        private val ABSENT = ByteArray(0)
        const val RETRY_MIN_MS = 2_000L
        const val RETRY_MAX_MS = 300_000L

        /** One background thread for every warm-up, which ends by itself after a few idle seconds. */
        private val EXECUTOR = ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
            Thread(r, "kaon-vault").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }

        /** Runs [task] on the same one background thread as the key's warm-up (it ends by itself when idle). */
        fun runInBackground(task: Runnable) = EXECUTOR.execute(task)

        private fun isMainThread(): Boolean =
            runCatching { android.os.Looper.getMainLooper()?.isCurrentThread == true }.getOrDefault(false)
    }
}
