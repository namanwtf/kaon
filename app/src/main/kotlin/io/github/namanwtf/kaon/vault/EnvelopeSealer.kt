package io.github.namanwtf.kaon.vault

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.UUID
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
     * @throws SealedDataLost when the master key is absent, or does not open the blob
     * @throws VaultUnavailable when the Keystore could not be used now
     */
    fun unwrap(blob: ByteArray): ByteArray

    /**
     * Whether a master key that may have wrapped the stored data key still exists. False only when that is certain (the
     * Keystore says there is no key under the alias). @throws VaultUnavailable when the Keystore cannot say now
     */
    fun exists(): Boolean

    /** True when [unwrap] never waits on secure hardware (a key in memory): then the main thread need not wait for a warm-up. */
    val isFast: Boolean get() = false
}

/**
 * A master key that lives only in this process: for a phone (or a test machine) without the Android Keystore. What is sealed
 * with it opens until the process ends; after that it is [SealedDataLost] and starts fresh. Nothing is ever written in plain
 * text because of it.
 */
class MemoryMasterKey(private val random: SecureRandom = SecureRandom()) : MasterKey {
    private val key: SecretKey = SecretKeySpec(ByteArray(32).also { random.nextBytes(it) }, "AES")

    override fun wrap(key: ByteArray): ByteArray = SealedFormat.seal(this.key, key, LABEL, random)

    override fun unwrap(blob: ByteArray): ByteArray = SealedFormat.open(key, blob, LABEL)

    /** A key in memory never outlives its process: a data key it does not open was wrapped by one that is gone. */
    override fun exists(): Boolean = false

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
 *  - No [keyFile]: a new data key is made and wrapped (written with a sync to the disk before the rename).
 *  - The Keystore fails now ([VaultUnavailable]), whatever the reason: nothing is replaced; the next call tries again, after a
 *    pause that doubles while it keeps failing ([RETRY_MIN_MS] to [RETRY_MAX_MS]), so a failing Keystore is not asked again on
 *    every keystroke.
 *  - The master key is certainly absent ([MasterKey.exists] false): a new data key; the old wrapped one is kept as
 *    `vault.key.old`. Every older file starts fresh, once; nothing loops.
 *  - The master key is there but does not open [keyFile] (damaged, or a Keystore that misbehaves): held like a failure now in
 *    this process, and noted in `vault.key.lost`; only when it happens again in a later process is a new data key made (the
 *    old one again kept as `vault.key.old`).
 *
 * [isReady] tells the main thread whether the data key is in memory; [prepare] unwraps it on a background thread.
 *
 * Thread safe.
 */
class EnvelopeSealer(
    private val master: MasterKey,
    private val keyFile: File,
    private val random: SecureRandom = SecureRandom(),
    private val now: () -> Long = { System.nanoTime() / 1_000_000L },
    private val background: (Runnable) -> Unit = { r -> Thread(r, "kaon-vault").apply { isDaemon = true }.start() },
) : Sealer {
    private val lock = Any()

    @Volatile
    private var dataKey: SecretKey? = null

    /** This process (one sealer per process and folder, see [Vault]): what `vault.key.lost` is compared with. */
    private val process = UUID.randomUUID().toString()

    private var retryAt = Long.MIN_VALUE
    private var retryDelay = RETRY_MIN_MS
    private val warming = AtomicBoolean(false)

    /** How many data keys this sealer made (a new install, or after the old data was certainly lost). */
    @Volatile
    var keysMade: Int = 0
        private set

    override val isReady: Boolean get() = dataKey != null || master.isFast

    override fun prepare() {
        if (dataKey != null || !warming.compareAndSet(false, true)) return
        background(Runnable {
            try {
                warmUp()
            } finally {
                warming.set(false)
            }
        })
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
        synchronized(lock) {
            dataKey?.let { return it }
            if (now() < retryAt) throw VaultUnavailable("the Keystore failed a moment ago; waiting before asking again")
            val k = try {
                loadOrMake()
            } catch (e: VaultUnavailable) {
                retryAt = now() + retryDelay
                retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
                throw e
            }
            retryDelay = RETRY_MIN_MS
            retryAt = Long.MIN_VALUE
            dataKey = k
            return k
        }
    }

    private fun loadOrMake(): SecretKey {
        val wrapped = try {
            if (keyFile.isFile) keyFile.readBytes() else null
        } catch (e: IOException) {
            throw VaultUnavailable("data key file unreadable", e)
        }
        if (wrapped != null) {
            try {
                val raw = master.unwrap(wrapped)
                if (raw.size == KEY_BYTES) {
                    lostMark().delete()
                    return SecretKeySpec(raw, "AES")
                }
                // a wrapped key of the wrong size is damaged: handled as a key that does not open, below
            } catch (e: SealedDataLost) {
                // below
            }
            // the data key does not open. Replace it only when the old data is certainly gone.
            if (master.exists() && !failedInEarlierProcess()) {
                throw VaultUnavailable("the data key did not open; kept, and tried again in a later run")
            }
        }
        val raw = ByteArray(KEY_BYTES).also { random.nextBytes(it) }
        val blob = master.wrap(raw)
        try {
            writeKeyFile(blob, keepOld = wrapped != null)
        } catch (e: IOException) {
            throw VaultUnavailable("data key file not written", e)
        }
        lostMark().delete()
        keysMade++
        return SecretKeySpec(raw, "AES")
    }

    private fun lostMark() = File(keyFile.parentFile, keyFile.name + ".lost")

    /**
     * True when an earlier process already found the data key unopenable; otherwise notes this process in the mark (once) and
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

    /** Writes the new wrapped key: synced to the disk, then (keeping the previous one as `.old`) renamed into place. */
    private fun writeKeyFile(blob: ByteArray, keepOld: Boolean) {
        keyFile.parentFile?.mkdirs()
        val tmp = File(keyFile.parentFile, keyFile.name + ".tmp")
        writeSynced(tmp, blob)
        if (keepOld && keyFile.isFile) {
            Files.move(keyFile.toPath(), File(keyFile.parentFile, keyFile.name + ".old").toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        try {
            Files.move(tmp.toPath(), keyFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), keyFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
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
        const val RETRY_MIN_MS = 2_000L
        const val RETRY_MAX_MS = 300_000L
    }
}
