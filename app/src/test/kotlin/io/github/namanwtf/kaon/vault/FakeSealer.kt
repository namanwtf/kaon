package io.github.namanwtf.kaon.vault

import java.security.SecureRandom
import javax.crypto.spec.SecretKeySpec

/**
 * A software [Sealer] for tests: the real format ([SealedFormat], AES-256-GCM) with a key held in memory, and switches for the
 * failures the stores must survive.
 */
class FakeSealer(seed: Byte = 7) : Sealer {
    private var key = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES")
    private val random = SecureRandom()

    /** While true, every call fails as a Keystore that cannot be used right now does. */
    var unavailable = false

    /** While true, only opening fails that way (a Keystore that fails on and off). */
    var openUnavailable = false

    /** False: the data key is not in memory yet ([Sealer.isReady]); [prepares] counts the background warm-ups asked for. */
    var ready = true
    var prepares = 0
        private set

    override val isReady: Boolean get() = ready

    override fun prepare() {
        prepares++
    }

    var seals = 0
        private set
    var opens = 0
        private set

    /** The key is gone (the Keystore was wiped): what was sealed before never opens again. */
    fun loseKey() {
        key = SecretKeySpec(ByteArray(32) { (it * 3 + 1).toByte() }, "AES")
    }

    override fun seal(plain: ByteArray, label: String): ByteArray {
        if (unavailable) throw VaultUnavailable("test")
        seals++
        return SealedFormat.seal(key, plain, label, random)
    }

    override fun open(sealed: ByteArray, label: String): ByteArray {
        if (unavailable || openUnavailable) throw VaultUnavailable("test")
        opens++
        return SealedFormat.open(key, sealed, label)
    }
}
