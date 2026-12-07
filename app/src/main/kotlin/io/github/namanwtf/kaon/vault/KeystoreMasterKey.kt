package io.github.namanwtf.kaon.vault

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.Security
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The Keystore as [KeystoreMasterKey] uses it: replaced in tests by one that fails the ways a real Keystore does. Each call
 * throws whatever the Keystore throws; [KeystoreMasterKey] decides what that means.
 */
interface KeystoreAccess {
    /** The key under the alias, or null when the Keystore returned none. */
    fun key(): SecretKey?

    /** Whether the Keystore has an entry under the alias. */
    fun contains(): Boolean

    fun delete()

    /** Makes the key (AES-256-GCM, not exportable, no lock-screen binding), in StrongBox when [strongBox]. */
    fun generate(strongBox: Boolean): SecretKey
}

/** The Android Keystore under [alias]. */
class AndroidKeystoreAccess(private val alias: String) : KeystoreAccess {
    private fun keyStore(): KeyStore = KeyStore.getInstance(KeystoreMasterKey.PROVIDER).apply { load(null) }

    override fun key(): SecretKey? = keyStore().getKey(alias, null) as? SecretKey

    override fun contains(): Boolean = keyStore().containsAlias(alias)

    override fun delete() = keyStore().deleteEntry(alias)

    override fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) spec.setIsStrongBoxBacked(true)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KeystoreMasterKey.PROVIDER)
        generator.init(spec.build())
        return generator.generateKey()
    }
}

/**
 * The master key in the Android Keystore: AES-256-GCM, made on the phone, never exportable. In StrongBox (the phone's
 * separate security chip) when [strongBox] says the phone has one and it accepts the key, otherwise in the TEE.
 *
 * The key does not require the phone to be unlocked or the user to authenticate: the keyboard saves at the moment it is hidden,
 * which is often the moment the screen locks, and a key that stopped working then would lose what was just learned. See
 * docs/PRIVACY.md for what that means.
 *
 * What a Keystore answer means, because [EnvelopeSealer] replaces the data key only on a certain loss:
 *  - absent: the key lookup returns null **and** the Keystore says it has no entry under the alias. Only this is [SealedDataLost]
 *    for a missing key ([exists] false).
 *  - any exception from the Keystore (`UnrecoverableKeyException` included, which Android throws for many passing errors: a
 *    busy or restarting keystore, a dead binder), or a key that is listed but not returned: [VaultUnavailable], nothing lost.
 *  - the key is there but the wrapped data key does not open with it (bad tag), or the key was permanently invalidated:
 *    [MasterKeyMismatch], which says the key was in hand, so [EnvelopeSealer] does not ask the Keystore again whether it
 *    exists (keystore2 may log an error and answer false rather than throw); it waits for the same in a later process.
 *
 * Wrapped blob, version 1: version (1 byte) | IV chosen by the Keystore (12 bytes) | ciphertext with tag.
 */
class KeystoreMasterKey(
    private val strongBox: Boolean,
    private val alias: String = ALIAS,
    private val access: KeystoreAccess = AndroidKeystoreAccess(alias),
) : MasterKey {

    /** Where the key was made by this object: "strongbox", "tee", or empty when it existed already. */
    @Volatile
    var madeIn: String = ""
        private set

    /** Whether the Keystore lists a key under the alias. @throws VaultUnavailable when it throws */
    fun exists(): Boolean = try {
        access.contains()
    } catch (e: Exception) {
        throw VaultUnavailable("Keystore could not say whether the key exists", e)
    }

    override fun wrap(key: ByteArray): ByteArray {
        try {
            val k = currentKey() ?: create()
            val c = Cipher.getInstance(SealedFormat.TRANSFORMATION)
            try {
                c.init(Cipher.ENCRYPT_MODE, k)
            } catch (e: KeyPermanentlyInvalidatedException) {
                // never expected (the key is not bound to the lock screen). A new data key is being made anyway, so nothing
                // else depends on the old master key: replace it
                access.delete()
                c.init(Cipher.ENCRYPT_MODE, create())
            }
            c.updateAAD(AAD)
            val body = c.doFinal(key)
            val iv = c.iv
            if (iv == null || iv.size != SealedFormat.IV_BYTES) throw VaultUnavailable("unexpected IV from the Keystore")
            return ByteBuffer.allocate(1 + iv.size + body.size).put(VERSION).put(iv).put(body).array()
        } catch (e: VaultUnavailable) {
            throw e
        } catch (e: Exception) {
            throw VaultUnavailable("Keystore could not wrap", e)
        }
    }

    override fun unwrap(blob: ByteArray): ByteArray {
        // a blob that is not a wrapped key at all: the key file is damaged (the master key was not even asked)
        if (blob.size < 1 + SealedFormat.IV_BYTES + SealedFormat.TAG_BITS / 8 || blob[0] != VERSION) throw MasterKeyMismatch("damaged data key")
        val k = currentKey() ?: throw SealedDataLost("no master key")
        try {
            val c = Cipher.getInstance(SealedFormat.TRANSFORMATION)
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(SealedFormat.TAG_BITS, blob, 1, SealedFormat.IV_BYTES))
            c.updateAAD(AAD)
            return c.doFinal(blob, 1 + SealedFormat.IV_BYTES, blob.size - 1 - SealedFormat.IV_BYTES)
        } catch (e: AEADBadTagException) {
            throw MasterKeyMismatch("data key does not open with this master key", e)
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw MasterKeyMismatch("master key invalidated", e)
        } catch (e: Exception) {
            throw VaultUnavailable("Keystore could not unwrap", e)
        }
    }

    /** The key, or null only when it is certainly absent. @throws VaultUnavailable for anything else */
    private fun currentKey(): SecretKey? {
        val k = try {
            access.key()
        } catch (e: Exception) {
            // UnrecoverableKeyException among them: on Android it is thrown for passing Keystore errors too
            throw VaultUnavailable("Keystore could not give the key", e)
        }
        if (k != null) return k
        if (exists()) throw VaultUnavailable("the key is listed but was not returned")
        return null
    }

    private fun create(): SecretKey {
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return access.generate(strongBox = true).also { madeIn = "strongbox" }
            } catch (e: Exception) {
                // StrongBoxUnavailableException, or a chip that refuses AES-256: the TEE instead
                runCatching { access.delete() }
            }
        }
        return access.generate(strongBox = false).also { madeIn = "tee" }
    }

    companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "kaon-learned-data"
        private const val VERSION: Byte = 1
        private val AAD = "kaon-data-key-1".toByteArray(Charsets.US_ASCII)

        fun available(): Boolean = Security.getProvider(PROVIDER) != null
    }
}
