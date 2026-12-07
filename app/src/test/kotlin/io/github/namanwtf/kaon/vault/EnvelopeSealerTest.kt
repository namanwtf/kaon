package io.github.namanwtf.kaon.vault

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.security.UnrecoverableKeyException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EnvelopeSealerTest {
    private val dir: File = Files.createTempDirectory("kaon-vault").toFile().also { it.deleteOnExit() }
    private val keyFile = File(dir, "vault.key")
    private val oldFile = File(dir, "vault.key.old")
    private var clock = 1_000_000L

    /** A sealer as one process has it; [background] runs at once unless a test collects the work. */
    private fun sealer(master: MasterKey, background: (Runnable) -> Unit = { it.run() }) =
        EnvelopeSealer(master, keyFile, now = { clock }, background = background)

    /** A master key whose calls are counted, and which can fail the two ways a Keystore does. */
    private class CountingMaster(var inner: MasterKey = MemoryMasterKey()) : MasterKey {
        var wraps = 0
        var unwraps = 0
        var unavailable = false

        /** What [exists] answers; null: as [inner] does. */
        var present: Boolean? = null
        var fast = false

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

        override fun exists(): Boolean {
            if (unavailable) throw VaultUnavailable("test")
            return present ?: inner.exists()
        }

        override val isFast: Boolean get() = fast
    }

    @Test
    fun theFirstUseMakesAndWrapsOneDataKeyAndKeepsOnlyTheWrappedOneInTheKeystoreFormat() {
        val master = KeystoreMasterKey(strongBox = false, access = FakeKeystoreAccess())
        val sealer = sealer(master)
        val sealed = sealer.seal("zorblax".toByteArray(), "userdict:en")
        assertContentEquals("zorblax".toByteArray(), sealer.open(sealed, "userdict:en"))
        assertEquals(1, sealer.keysMade)
        // the real wrapped format: version 1 | 12-byte IV | 32-byte key and 16-byte tag, encrypted
        val onDisk = keyFile.readBytes()
        assertEquals(1 + 12 + 48, onDisk.size)
        assertEquals(1.toByte(), onDisk[0])
        assertEquals(32, master.unwrap(onDisk).size)
        // and a new process with the same Keystore opens it
        assertContentEquals("zorblax".toByteArray(), sealer(master).open(sealed, "userdict:en"))
    }

    @Test
    fun theMasterKeyIsUsedOncePerProcessNotPerSave() {
        val master = CountingMaster()
        sealer(master).seal(ByteArray(1), "x")
        val again = sealer(master)
        repeat(50) { again.open(again.seal("w$it".toByteArray(), "x"), "x") }
        assertEquals(1, master.unwraps)
        assertEquals(1, master.wraps)
    }

    @Test
    fun aNewProcessWithTheSameMasterKeyOpensWhatWasSealed() {
        val master = MemoryMasterKey()
        val sealed = sealer(master).seal("naman@example.com".toByteArray(), "personal")
        val next = sealer(master)
        assertContentEquals("naman@example.com".toByteArray(), next.open(sealed, "personal"))
        assertEquals(0, next.keysMade)
    }

    @Test
    fun onePassingKeystoreErrorKeepsTheDataKeyAndEverythingOpensAfterwards() {
        val access = FakeKeystoreAccess()
        val master = KeystoreMasterKey(strongBox = false, access = access)
        val sealed = sealer(master).seal("zorblax".toByteArray(), "userdict:en")
        val before = keyFile.readBytes()
        // the next process meets a Keystore that is restarting
        access.failKey = UnrecoverableKeyException("keystore busy")
        val next = sealer(master)
        assertFailsWith<VaultUnavailable> { next.open(sealed, "userdict:en") }
        assertFailsWith<VaultUnavailable> { next.seal(ByteArray(1), "userdict:en") }
        assertContentEquals(before, keyFile.readBytes(), "the wrapped data key is left alone")
        assertFalse(oldFile.exists())
        assertEquals(0, next.keysMade)
        assertEquals(0, access.generated)
        access.failKey = null
        clock += EnvelopeSealer.RETRY_MIN_MS
        assertContentEquals("zorblax".toByteArray(), next.open(sealed, "userdict:en"))
    }

    @Test
    fun aCertainlyAbsentMasterKeyMakesANewDataKeyAtOnceAndKeepsTheOldOne() {
        val sealed = sealer(MemoryMasterKey()).seal("zorblax".toByteArray(), "x")
        val first = keyFile.readBytes()
        val master = CountingMaster(MemoryMasterKey()) // another master key, and none listed: the Keystore was wiped
        val sealer = sealer(master)
        assertFailsWith<SealedDataLost> { sealer.open(sealed, "x") }
        assertEquals(1, sealer.keysMade)
        assertContentEquals(first, oldFile.readBytes(), "the old wrapped key is kept as vault.key.old")
        // no loop: the new key is used from now on and written once
        repeat(5) { assertFailsWith<SealedDataLost> { sealer.open(sealed, "x") } }
        val fresh = sealer.seal("new".toByteArray(), "x")
        assertContentEquals("new".toByteArray(), sealer.open(fresh, "x"))
        assertEquals(1, sealer.keysMade)
        assertEquals(1, master.wraps)
    }

    @Test
    fun aDataKeyThatDoesNotOpenWhileTheMasterKeyIsThereIsHeldAndReplacedOnlyInALaterProcess() {
        val sealed = sealer(MemoryMasterKey()).seal("zorblax".toByteArray(), "x")
        val first = keyFile.readBytes()
        val master = CountingMaster(MemoryMasterKey()).apply { present = true }
        val one = sealer(master)
        assertFailsWith<VaultUnavailable> { one.open(sealed, "x") }
        clock += EnvelopeSealer.RETRY_MAX_MS
        assertFailsWith<VaultUnavailable> { one.seal(ByteArray(1), "x") }
        assertContentEquals(first, keyFile.readBytes(), "not replaced in the process that first saw it")
        assertEquals(0, one.keysMade)
        assertEquals(0, master.wraps)
        // the next run sees it again: now the old data is taken as gone, and its key kept as vault.key.old
        val two = sealer(master)
        assertFailsWith<SealedDataLost> { two.open(sealed, "x") }
        assertEquals(1, two.keysMade)
        assertContentEquals(first, oldFile.readBytes())
        assertFalse(File(dir, "vault.key.lost").exists(), "the mark goes with the new key")
        assertContentEquals("ok".toByteArray(), two.open(two.seal("ok".toByteArray(), "x"), "x"))
    }

    @Test
    fun aDataKeyThatOpensAgainClearsTheMark() {
        val inner = MemoryMasterKey()
        val sealed = sealer(inner).seal("zorblax".toByteArray(), "x")
        val master = CountingMaster(inner).apply { present = true }
        val good = keyFile.readBytes()
        keyFile.writeBytes(byteArrayOf(9, 9, 9))
        assertFailsWith<VaultUnavailable> { sealer(master).open(sealed, "x") }
        assertTrue(File(dir, "vault.key.lost").isFile)
        keyFile.writeBytes(good) // it was a passing fault after all
        assertContentEquals("zorblax".toByteArray(), sealer(master).open(sealed, "x"))
        assertFalse(File(dir, "vault.key.lost").exists())
        // so a later failure starts counting again
        keyFile.writeBytes(byteArrayOf(9, 9, 9))
        assertFailsWith<VaultUnavailable> { sealer(master).open(sealed, "x") }
    }

    @Test
    fun aDamagedKeyFileWithNoMasterKeyMakesANewKey() {
        val master = MemoryMasterKey()
        sealer(master).seal(ByteArray(1), "x")
        keyFile.writeBytes("garbage".toByteArray())
        val sealer = sealer(master)
        val sealed = sealer.seal("ok".toByteArray(), "x")
        assertContentEquals("ok".toByteArray(), sealer(master).open(sealed, "x"))
        assertEquals(1, sealer.keysMade)
        assertContentEquals("garbage".toByteArray(), oldFile.readBytes())
    }

    @Test
    fun aWrappedKeyOfTheWrongSizeIsReplaced() {
        val master = MemoryMasterKey()
        keyFile.writeBytes(master.wrap(ByteArray(16)))
        val sealer = sealer(master)
        sealer.seal(ByteArray(1), "x")
        assertEquals(1, sealer.keysMade)
    }

    @Test
    fun anUnavailableKeystoreReplacesNothingAndIsAskedAgainOnlyAfterAPauseThatGrows() {
        val inner = MemoryMasterKey()
        val sealed = sealer(inner).seal("zorblax".toByteArray(), "x")
        val before = keyFile.readBytes()
        val master = CountingMaster(inner).apply { unavailable = true }
        val sealer = sealer(master)
        assertFailsWith<VaultUnavailable> { sealer.open(sealed, "x") }
        master.unavailable = false
        // within the pause the Keystore is not asked at all
        assertFailsWith<VaultUnavailable> { sealer.seal(ByteArray(1), "x") }
        assertFalse(sealer.warmUp())
        assertEquals(0, master.unwraps)
        assertContentEquals(before, keyFile.readBytes(), "the wrapped key is left alone")
        assertEquals(0, sealer.keysMade)
        // the pause doubles while it keeps failing
        master.unavailable = true
        clock += EnvelopeSealer.RETRY_MIN_MS
        assertFalse(sealer.warmUp())
        master.unavailable = false
        clock += EnvelopeSealer.RETRY_MIN_MS
        assertFalse(sealer.warmUp(), "still within the doubled pause")
        assertEquals(0, master.unwraps)
        clock += EnvelopeSealer.RETRY_MIN_MS
        assertTrue(sealer.warmUp())
        assertContentEquals("zorblax".toByteArray(), sealer.open(sealed, "x"))
        assertEquals(1, master.unwraps)
    }

    @Test
    fun theMainThreadIsToldWhetherTheKeyIsReadyAndPrepareUnwrapsItInTheBackgroundOnce() {
        val inner = MemoryMasterKey()
        val sealed = sealer(inner).seal("zorblax".toByteArray(), "x")
        val master = CountingMaster(inner)
        val work = ArrayList<Runnable>()
        val sealer = sealer(master) { work += it }
        assertFalse(sealer.isReady)
        sealer.prepare()
        sealer.prepare()
        assertEquals(1, work.size, "one warm-up at a time")
        assertEquals(0, master.unwraps, "nothing on the calling thread")
        work.single().run()
        assertTrue(sealer.isReady)
        assertEquals(1, master.unwraps)
        assertContentEquals("zorblax".toByteArray(), sealer.open(sealed, "x"))
        sealer.prepare()
        assertEquals(1, work.size, "ready: nothing more to do")
    }

    @Test
    fun aKeyInMemoryIsAlwaysReady() {
        assertTrue(sealer(MemoryMasterKey()).isReady)
    }

    @Test
    fun anUnsealedBlobIsLostWithoutTouchingTheMasterKey() {
        val master = CountingMaster()
        val sealer = sealer(master)
        assertFailsWith<SealedDataLost> { sealer.open("zorblax\t1\n".toByteArray(), "x") }
        assertEquals(0, master.wraps + master.unwraps)
        assertFalse(keyFile.exists())
    }

    @Test
    fun noTemporaryKeyFileIsLeftBehind() {
        sealer(MemoryMasterKey()).seal(ByteArray(1), "x")
        assertEquals(listOf("vault.key"), dir.list()!!.sorted())
    }
}
