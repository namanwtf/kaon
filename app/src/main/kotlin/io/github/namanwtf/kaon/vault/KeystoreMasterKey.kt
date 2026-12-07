package io.github.namanwtf.kaon.vault

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.Security
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The master key in the Android Keystore: AES-256-GCM, made on the phone, never exportable. In StrongBox (the phone's
 * separate security chip) when [strongBox] says the phone has one and it accepts the key, otherwise in the TEE.
 *
 * The key does not require the phone to be unlocked or the user to authenticate: the keyboard saves at the moment it is hidden,
 * which is often the moment the screen locks, and a key that stopped working then would lose what was just learned. See
 * docs/PRIVACY.md for what that means.
 *
 * Wrapped blob, version 1: version (1 byte) | IV chosen by the Keystore (12 bytes) | ciphertext with tag.
 */
class KeystoreMasterKey(
    private val strongBox: Boolean,
    private val alias: String = ALIAS,
) : MasterKey {

    /** Where the key ended up, for the emulator test and the privacy page: "strongbox", "tee", or "" before it is made. */
    @Volatile
    var madeIn: String = ""
        private set

    override fun wrap(key: ByteArray): ByteArray {
        try {
            val k = existing() ?: create()
            val c = Cipher.getInstance(SealedFormat.TRANSFORMATION)
            try {
                c.init(Cipher.ENCRYPT_MODE, k)
            } catch (e: KeyPermanentlyInvalidatedException) {
                // never expected (the key is not bound to the lock screen), but if Android invalidated it: make a new one
                keyStore().deleteEntry(alias)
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
        if (blob.size < 1 + SealedFormat.IV_BYTES + SealedFormat.TAG_BITS / 8 || blob[0] != VERSION) throw SealedDataLost("damaged data key")
        val k = try {
            existing()
        } catch (e: UnrecoverableKeyException) {
            throw SealedDataLost("master key unrecoverable", e)
        } catch (e: Exception) {
            throw VaultUnavailable("Keystore not readable", e)
        } ?: throw SealedDataLost("no master key")
        try {
            val c = Cipher.getInstance(SealedFormat.TRANSFORMATION)
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(SealedFormat.TAG_BITS, blob, 1, SealedFormat.IV_BYTES))
            c.updateAAD(AAD)
            return c.doFinal(blob, 1 + SealedFormat.IV_BYTES, blob.size - 1 - SealedFormat.IV_BYTES)
        } catch (e: AEADBadTagException) {
            throw SealedDataLost("data key does not open with this master key", e)
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw SealedDataLost("master key invalidated", e)
        } catch (e: Exception) {
            throw VaultUnavailable("Keystore could not unwrap", e)
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun existing(): SecretKey? = keyStore().getKey(alias, null) as? SecretKey

    private fun create(): SecretKey {
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generate(inStrongBox = true).also { madeIn = "strongbox" }
            } catch (e: Exception) {
                // StrongBoxUnavailableException, or a chip that refuses AES-256: the TEE instead
                runCatching { keyStore().deleteEntry(alias) }
            }
        }
        return generate(inStrongBox = false).also { madeIn = "tee" }
    }

    private fun generate(inStrongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
        if (inStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) spec.setIsStrongBoxBacked(true)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(spec.build())
        return generator.generateKey()
    }

    companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "kaon-learned-data"
        private const val VERSION: Byte = 1
        private val AAD = "kaon-data-key-1".toByteArray(Charsets.US_ASCII)

        /** False on a system without the Android Keystore (never on a real phone; Robolectric has none). */
        fun available(): Boolean = Security.getProvider(PROVIDER) != null
    }
}
