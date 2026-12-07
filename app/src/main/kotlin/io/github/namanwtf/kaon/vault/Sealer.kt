package io.github.namanwtf.kaon.vault

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Seals and opens what Kaon learns, so that it is never on the disk in plain text (see docs/PRIVACY.md). Every blob is
 * AES-256-GCM: confidential and tamper-evident. The [label] names what the blob is ("userdict:en", "personal", ...) and is
 * bound into it, so a file renamed or copied over another one does not open.
 *
 * Failures come in two kinds, and callers must tell them apart:
 *  - [SealedDataLost]: this blob can never be opened (the key is gone, the phone is another one, the file is damaged). Start
 *    that file fresh.
 *  - [VaultUnavailable]: the key could not be used right now. Keep what is on the disk untouched and try again later.
 */
interface Sealer {
    /** @throws VaultUnavailable */
    fun seal(plain: ByteArray, label: String): ByteArray

    /** @throws SealedDataLost when [sealed] can never be opened; @throws VaultUnavailable when it may open later */
    fun open(sealed: ByteArray, label: String): ByteArray

    /**
     * True when [seal] and [open] answer at once, without a call to the Keystore that may take long. Code on the main thread
     * checks this first and, when false, calls [prepare] and uses what it already has.
     */
    val isReady: Boolean get() = true

    /** Gets the key ready on a background thread (once at a time); [isReady] turns true when it is. */
    fun prepare() {}
}

/** A sealed blob that can never be opened: the key that sealed it is gone, or the blob is damaged. */
open class SealedDataLost(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The key could not be used now (the keystore refused or failed): nothing is lost, try again later. */
class VaultUnavailable(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The format of a sealed blob, version 1:
 *
 *     "KAONSEAL" (8 bytes) | version 1 (1 byte) | IV (12 bytes) | AES-256-GCM ciphertext with its 16-byte tag
 *
 * The additional authenticated data is the 9-byte header followed by the label in UTF-8.
 */
object SealedFormat {
    val MAGIC: ByteArray = "KAONSEAL".toByteArray(Charsets.US_ASCII)
    const val VERSION: Byte = 1
    const val IV_BYTES = 12
    const val TAG_BITS = 128
    const val HEADER_BYTES = 8 + 1
    /** Bytes a sealed blob adds to its content. */
    const val OVERHEAD = HEADER_BYTES + IV_BYTES + TAG_BITS / 8

    /** True if [bytes] starts like a sealed blob (whatever its version); a plain file of 0.1.8 never does. */
    fun isSealed(bytes: ByteArray): Boolean = bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    fun aad(label: String): ByteArray = MAGIC + byteArrayOf(VERSION) + label.toByteArray(Charsets.UTF_8)

    /** AES-256-GCM with [key] in software: a fresh random IV for every blob. */
    fun seal(key: SecretKey, plain: ByteArray, label: String, random: SecureRandom): ByteArray {
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        c.updateAAD(aad(label))
        val body = c.doFinal(plain)
        return ByteBuffer.allocate(HEADER_BYTES + IV_BYTES + body.size).put(MAGIC).put(VERSION).put(iv).put(body).array()
    }

    /** Opens a blob made by [seal] with [key]. A wrong key, a wrong label or a damaged blob is [SealedDataLost]. */
    fun open(key: SecretKey, sealed: ByteArray, label: String): ByteArray {
        if (!isSealed(sealed)) throw SealedDataLost("not a sealed blob")
        if (sealed.size < OVERHEAD) throw SealedDataLost("sealed blob too short")
        if (sealed[MAGIC.size] != VERSION) throw SealedDataLost("unknown sealed version")
        val iv = sealed.copyOfRange(HEADER_BYTES, HEADER_BYTES + IV_BYTES)
        return try {
            val c = Cipher.getInstance(TRANSFORMATION)
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            c.updateAAD(aad(label))
            c.doFinal(sealed, HEADER_BYTES + IV_BYTES, sealed.size - HEADER_BYTES - IV_BYTES)
        } catch (e: AEADBadTagException) {
            throw SealedDataLost("sealed blob does not open with this key", e)
        } catch (e: GeneralSecurityException) {
            // software AES with a key we hold: anything else is a damaged blob as well
            throw SealedDataLost("sealed blob does not open", e)
        }
    }

    const val TRANSFORMATION = "AES/GCM/NoPadding"
}

/**
 * Some learned data cannot be read now (the Keystore failed, so the file is held): an action that would show, export or merge
 * into it is refused rather than working on the part that could be read, which would look like all of it. Nothing was changed.
 */
class LearnedDataUnavailable(message: String) : java.io.IOException(message)
