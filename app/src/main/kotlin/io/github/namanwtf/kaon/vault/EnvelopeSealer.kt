package io.github.namanwtf.kaon.vault

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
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
     * @throws SealedDataLost when the master key is gone or is another one (restored to another phone, Keystore wiped)
     * @throws VaultUnavailable when the Keystore could not be used now
     */
    fun unwrap(blob: ByteArray): ByteArray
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
 *  - No [keyFile]: a new data key is made and wrapped. Files sealed before with another data key then are [SealedDataLost].
 *  - The master key is gone or another one ([SealedDataLost] from [MasterKey.unwrap]): the same, a new data key. Every older
 *    file starts fresh, once; nothing loops.
 *  - The Keystore fails now ([VaultUnavailable]): nothing is replaced; the next call tries again.
 *
 * Thread safe.
 */
class EnvelopeSealer(
    private val master: MasterKey,
    private val keyFile: File,
    private val random: SecureRandom = SecureRandom(),
) : Sealer {
    private val lock = Any()

    @Volatile
    private var dataKey: SecretKey? = null

    /** How many times a new data key was made (tests). */
    @Volatile
    var keysMade: Int = 0
        private set

    override fun seal(plain: ByteArray, label: String): ByteArray = SealedFormat.seal(key(), plain, label, random)

    override fun open(sealed: ByteArray, label: String): ByteArray {
        // a blob that is not sealed at all is damaged or foreign: do not touch the Keystore for it
        if (!SealedFormat.isSealed(sealed)) throw SealedDataLost("not a sealed blob")
        return SealedFormat.open(key(), sealed, label)
    }

    /** Unwraps (or makes) the data key now, for a caller that wants the Keystore work done on its own thread. */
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
            val k = loadOrMake()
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
                if (raw.size == KEY_BYTES) return SecretKeySpec(raw, "AES")
                // a wrapped key of the wrong size is damaged: make a new one below
            } catch (e: SealedDataLost) {
                // the master key is gone (Keystore wiped, data restored on another phone): what it protected is lost
            }
        }
        val raw = ByteArray(KEY_BYTES).also { random.nextBytes(it) }
        val blob = master.wrap(raw)
        try {
            writeAtomically(keyFile, blob)
        } catch (e: IOException) {
            throw VaultUnavailable("data key file not written", e)
        }
        keysMade++
        return SecretKeySpec(raw, "AES")
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private companion object {
        const val KEY_BYTES = 32
    }
}
