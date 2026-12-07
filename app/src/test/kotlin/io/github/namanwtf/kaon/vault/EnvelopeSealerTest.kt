package io.github.namanwtf.kaon.vault

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EnvelopeSealerTest {
    private val dir: File = Files.createTempDirectory("kaon-vault").toFile().also { it.deleteOnExit() }
    private val keyFile = File(dir, "vault.key")

    /** A master key whose calls are counted, and which can fail the two ways a Keystore does. */
    private class CountingMaster(var inner: MasterKey = MemoryMasterKey()) : MasterKey {
        var wraps = 0
        var unwraps = 0
        var unavailable = false

        override fun wrap(key: ByteArray): ByteArray {
            if (unavailable) throw VaultUnavailable("test")
            wraps++
            return inner.wrap(key)
        }

        override fun unwrap(blob: ByteArray): ByteArray {
            if (unavailable) throw VaultUnavailable("test")
            unwraps++
            return inner.unwrap(blob)
        }
    }

    @Test
    fun theFirstUseMakesAndWrapsOneDataKeyAndKeepsOnlyTheWrappedOne() {
        val master = CountingMaster()
        val sealer = EnvelopeSealer(master, keyFile)
        val sealed = sealer.seal("zorblax".toByteArray(), "userdict:en")
        assertContentEquals("zorblax".toByteArray(), sealer.open(sealed, "userdict:en"))
        assertTrue(keyFile.isFile)
        assertEquals(1, master.wraps)
        assertEquals(1, sealer.keysMade)
        assertTrue(SealedFormat.isSealed(keyFile.readBytes()), "the data key is on disk only wrapped")
    }

    @Test
    fun theMasterKeyIsUsedOncePerProcessNotPerSave() {
        val master = CountingMaster()
        EnvelopeSealer(master, keyFile).seal(ByteArray(1), "x")
        val again = EnvelopeSealer(master, keyFile)
        repeat(50) { again.open(again.seal("w$it".toByteArray(), "x"), "x") }
        assertEquals(1, master.unwraps)
        assertEquals(1, master.wraps)
    }

    @Test
    fun aNewProcessWithTheSameMasterKeyOpensWhatWasSealed() {
        val master = MemoryMasterKey()
        val sealed = EnvelopeSealer(master, keyFile).seal("naman@example.com".toByteArray(), "personal")
        val next = EnvelopeSealer(master, keyFile)
        assertContentEquals("naman@example.com".toByteArray(), next.open(sealed, "personal"))
        assertEquals(0, next.keysMade)
    }

    @Test
    fun aLostMasterKeyMakesANewDataKeyOnceAndOldDataIsLostNotACrash() {
        val sealed = EnvelopeSealer(MemoryMasterKey(), keyFile).seal("zorblax".toByteArray(), "x")
        val master = CountingMaster(MemoryMasterKey()) // another master key: the Keystore was wiped
        val sealer = EnvelopeSealer(master, keyFile)
        assertFailsWith<SealedDataLost> { sealer.open(sealed, "x") }
        assertEquals(1, sealer.keysMade)
        // no loop: the new key is used from now on and written once
        repeat(5) { assertFailsWith<SealedDataLost> { sealer.open(sealed, "x") } }
        val fresh = sealer.seal("new".toByteArray(), "x")
        assertContentEquals("new".toByteArray(), sealer.open(fresh, "x"))
        assertEquals(1, sealer.keysMade)
        assertEquals(1, master.wraps)
    }

    @Test
    fun aDamagedKeyFileMakesANewKey() {
        val master = MemoryMasterKey()
        EnvelopeSealer(master, keyFile).seal(ByteArray(1), "x")
        keyFile.writeBytes("garbage".toByteArray())
        val sealer = EnvelopeSealer(master, keyFile)
        val sealed = sealer.seal("ok".toByteArray(), "x")
        assertContentEquals("ok".toByteArray(), EnvelopeSealer(master, keyFile).open(sealed, "x"))
        assertEquals(1, sealer.keysMade)
    }

    @Test
    fun aWrappedKeyOfTheWrongSizeIsReplaced() {
        val master = MemoryMasterKey()
        keyFile.writeBytes(master.wrap(ByteArray(16)))
        val sealer = EnvelopeSealer(master, keyFile)
        sealer.seal(ByteArray(1), "x")
        assertEquals(1, sealer.keysMade)
    }

    @Test
    fun anUnavailableKeystoreReplacesNothingAndIsTriedAgainLater() {
        val inner = MemoryMasterKey()
        val sealed = EnvelopeSealer(inner, keyFile).seal("zorblax".toByteArray(), "x")
        val before = keyFile.readBytes()
        val master = CountingMaster(inner).apply { unavailable = true }
        val sealer = EnvelopeSealer(master, keyFile)
        assertFailsWith<VaultUnavailable> { sealer.open(sealed, "x") }
        assertFailsWith<VaultUnavailable> { sealer.seal(ByteArray(1), "x") }
        assertFalse(sealer.warmUp())
        assertContentEquals(before, keyFile.readBytes(), "the wrapped key is left alone")
        assertEquals(0, sealer.keysMade)
        master.unavailable = false
        assertTrue(sealer.warmUp())
        assertContentEquals("zorblax".toByteArray(), sealer.open(sealed, "x"))
    }

    @Test
    fun anUnsealedBlobIsLostWithoutTouchingTheMasterKey() {
        val master = CountingMaster()
        val sealer = EnvelopeSealer(master, keyFile)
        assertFailsWith<SealedDataLost> { sealer.open("zorblax\t1\n".toByteArray(), "x") }
        assertEquals(0, master.wraps + master.unwraps)
        assertFalse(keyFile.exists())
    }

    @Test
    fun noTemporaryKeyFileIsLeftBehind() {
        EnvelopeSealer(MemoryMasterKey(), keyFile).seal(ByteArray(1), "x")
        assertEquals(listOf("vault.key"), dir.list()!!.sorted())
    }
}
