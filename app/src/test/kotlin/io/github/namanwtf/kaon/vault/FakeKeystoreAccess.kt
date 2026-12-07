package io.github.namanwtf.kaon.vault

import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * A Keystore for tests: one software AES-256 key under the alias, and switches for the ways a real Keystore answers. [failKey]
 * and [failContains], when set, are thrown by the next calls (as Android throws `UnrecoverableKeyException` or
 * `KeyStoreException` for passing errors).
 */
class FakeKeystoreAccess(seed: Byte = 3) : KeystoreAccess {
    var stored: SecretKey? = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES")

    /** The lookup returns null while the entry is still listed (a Keystore that misbehaves). */
    var hideKey = false
    var failKey: Exception? = null
    var failContains: Exception? = null

    var keyCalls = 0
        private set
    var generated = 0
        private set
    var deleted = 0
        private set

    override fun key(): SecretKey? {
        keyCalls++
        failKey?.let { throw it }
        return if (hideKey) null else stored
    }

    override fun contains(): Boolean {
        failContains?.let { throw it }
        return stored != null
    }

    override fun delete() {
        deleted++
        stored = null
    }

    override fun generate(strongBox: Boolean): SecretKey {
        generated++
        return SecretKeySpec(ByteArray(32) { (it * 5 + generated).toByte() }, "AES").also { stored = it }
    }
}
