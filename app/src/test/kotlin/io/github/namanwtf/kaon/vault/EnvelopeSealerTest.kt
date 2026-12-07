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

    private val slept = ArrayList<Long>()

    /**
     * A sealer as one process has it; [background] runs at once unless a test collects the work. By default the caller is the
     * main thread (it never waits); a wait advances the test clock.
     */
    private fun sealer(master: MasterKey, mainThread: Boolean = true, background: (Runnable) -> Unit = { it.run() }) =
        EnvelopeSealer(
            master, keyFile, now = { clock }, background = background, sleep = { slept += it; clock += it },
            onMainThread = { mainThread }, labelOf = { f -> labels[f.name] },
        )

    /** What each data file of the folder is sealed for, as `Vault.labelOf` says for the real files. */
    private val labels = mapOf("userdict_en.sealed" to "x")

    /** A wrapped data key made with [master] elsewhere, and "w" sealed with that data key. */
    private fun keyElsewhere(master: MasterKey): Pair<ByteArray, ByteArray> {
        val other = java.nio.file.Files.createTempDirectory("kaon-vault-other").toFile().also { it.deleteOnExit() }
        val s = EnvelopeSealer(master, File(other, "vault.key"), now = { clock }, background = { it.run() }, sleep = {}, onMainThread = { true })
        val sealed = s.seal("w".toByteArray(), "x")
        return File(other, "vault.key").readBytes() to sealed
    }

    /** A master key whose calls are counted, and which can fail the two ways a Keystore does. */
    private class CountingMaster(var inner: MasterKey = MemoryMasterKey()) : MasterKey {
        var wraps = 0
        var unwraps = 0
        var unavailable = false

        /** True: the master key is there, so a blob it does not open is a [MasterKeyMismatch], not an absent key. */
        var present = false
        var fast = false

        override fun wrap(key: ByteArray): ByteArray {
            if (unavailable) throw VaultUnavailable("test")
            wraps++
            return inner.wrap(key)
        }

        override fun unwrap(blob: ByteArray): ByteArray {
            if (unavailable) throw VaultUnavailable("test")
            unwraps++
            return try {
                inner.unwrap(blob)
            } catch (e: SealedDataLost) {
                if (present && e !is MasterKeyMismatch) throw MasterKeyMismatch("test", e) else throw e
            }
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
    fun aWrappedKeyOfTheWrongSizeIsReplacedOnlyInALaterRun() {
        val master = MemoryMasterKey()
        keyFile.writeBytes(master.wrap(ByteArray(16)))
        assertFailsWith<VaultUnavailable> { sealer(master).seal(ByteArray(1), "x") }
        val later = sealer(master)
        later.seal(ByteArray(1), "x")
        assertEquals(1, later.keysMade)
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

    // ---- the master key there but the data key does not open: never asked again whether it exists ----

    @Test
    fun aKeystoreThatAnswersFalseWhenAskedWhetherTheKeyExistsDoesNotCostTheDataKey() {
        val access = FakeKeystoreAccess()
        val master = KeystoreMasterKey(strongBox = false, access = access)
        val sealed = sealer(master).seal("zorblax".toByteArray(), "x")
        val good = keyFile.readBytes()
        val damaged = good.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() } // the tag no longer matches
        keyFile.writeBytes(damaged)
        access.containsAnswersFalse = true // keystore2 may log an error and answer false instead of throwing
        val one = sealer(master)
        assertFailsWith<VaultUnavailable> { one.open(sealed, "x") }
        assertEquals(0, one.keysMade, "the key was in hand: not taken for absent")
        assertContentEquals(damaged, keyFile.readBytes())
        keyFile.writeBytes(good)
        assertContentEquals("zorblax".toByteArray(), sealer(master).open(sealed, "x"))
    }

    // ---- a missing vault.key is questioned before a new one is made ----

    /** A sealed data file next to the key, as the stores write them. */
    private fun sealedDataFile(sealer: EnvelopeSealer) = File(dir, "userdict_en.sealed").also { it.writeBytes(sealer.seal("w".toByteArray(), "x")) }

    @Test
    fun aMissingKeyWhileSealedDataIsThereIsHeldAndReplacedOnlyInALaterRun() {
        val master = KeystoreMasterKey(strongBox = false, access = FakeKeystoreAccess())
        val data = sealedDataFile(sealer(master))
        keyFile.delete()
        val one = sealer(master)
        assertFailsWith<VaultUnavailable> { one.open(data.readBytes(), "x") }
        assertEquals(0, one.keysMade)
        assertFalse(keyFile.exists(), "no new key in the run that first misses it")
        val two = sealer(master)
        assertFailsWith<SealedDataLost> { two.open(data.readBytes(), "x") }
        assertEquals(1, two.keysMade)
    }

    @Test
    fun aMissingKeyIsPutBackFromAKeyWrittenJustBeforeACrash() {
        val master = KeystoreMasterKey(strongBox = false, access = FakeKeystoreAccess())
        val data = sealedDataFile(sealer(master))
        keyFile.renameTo(File(dir, "vault.key.tmp")) // synced, but the rename did not happen
        val next = sealer(master)
        assertContentEquals("w".toByteArray(), next.open(data.readBytes(), "x"))
        assertEquals(0, next.keysMade)
        assertTrue(keyFile.isFile)
    }

    @Test
    fun aMissingKeyIsPutBackFromAKeptOldOneThatStillOpens() {
        val master = KeystoreMasterKey(strongBox = false, access = FakeKeystoreAccess())
        val data = sealedDataFile(sealer(master))
        keyFile.renameTo(oldFile)
        val next = sealer(master)
        assertContentEquals("w".toByteArray(), next.open(data.readBytes(), "x"))
        assertEquals(0, next.keysMade)
    }

    @Test
    fun ofTwoKeptKeysThatStillOpenTheOneTheDataNeedsIsPutBack() {
        val master = KeystoreMasterKey(strongBox = false, access = FakeKeystoreAccess())
        val (older, _) = keyElsewhere(master)
        val (newer, data) = keyElsewhere(master)
        oldFile.writeBytes(older) // both unwrap with the same master key
        File(dir, "vault.key.old.1").writeBytes(newer)
        File(dir, "userdict_en.sealed").writeBytes(data)
        val next = sealer(master)
        assertContentEquals("w".toByteArray(), next.open(data, "x"), "the newer files are not lost to the older key")
        assertContentEquals(newer, keyFile.readBytes())
        assertContentEquals(older, oldFile.readBytes(), "kept as it was")
        assertEquals(0, next.keysMade)
    }

    @Test
    fun aKeptKeyThatOpensNoneOfTheDataIsNotPutBack() {
        val master = KeystoreMasterKey(strongBox = false, access = FakeKeystoreAccess())
        val (older, _) = keyElsewhere(master)
        val (_, data) = keyElsewhere(master) // sealed with a key that is gone
        oldFile.writeBytes(older)
        File(dir, "userdict_en.sealed").writeBytes(data)
        val one = sealer(master)
        assertFailsWith<VaultUnavailable> { one.open(data, "x") }
        assertFalse(keyFile.exists(), "not put back: it would not open the data")
        assertEquals(0, one.keysMade)
        val two = sealer(master) // a later run finds the same: only then a new key, the kept one still kept
        assertFailsWith<SealedDataLost> { two.open(data, "x") }
        assertEquals(1, two.keysMade)
        assertContentEquals(older, oldFile.readBytes())
    }

    @Test
    fun withNoSealedDataAMissingKeyIsMadeAtOnce() {
        File(dir, "userdict_en.txt").writeText("KAON-USERDICT 1\n") // the plain file of 0.1.8 needs no key
        val s = sealer(KeystoreMasterKey(strongBox = false, access = FakeKeystoreAccess()))
        s.seal(ByteArray(1), "x")
        assertEquals(1, s.keysMade)
    }

    @Test
    fun anOlderKeptKeyIsNeverOverwritten() {
        val first = sealer(MemoryMasterKey())
        first.seal(ByteArray(1), "x")
        val k1 = keyFile.readBytes()
        sealer(MemoryMasterKey()).seal(ByteArray(1), "x") // absent master key: replaced, k1 kept
        val k2 = keyFile.readBytes()
        sealer(MemoryMasterKey()).seal(ByteArray(1), "x")
        assertContentEquals(k1, oldFile.readBytes(), "the oldest stays where it was")
        assertContentEquals(k2, File(dir, "vault.key.old.1").readBytes())
        repeat(3) { sealer(MemoryMasterKey()).seal(ByteArray(1), "x") }
        assertContentEquals(k1, oldFile.readBytes())
        assertContentEquals(k2, File(dir, "vault.key.old.1").readBytes())
        assertEquals(setOf("vault.key", "vault.key.old", "vault.key.old.1", "vault.key.old.2"), dir.list()!!.toSet(), "bounded")
    }

    // ---- one hiccup at start ----

    @Test
    fun aReaderOffTheMainThreadWaitsOutTheFirstPauseInsteadOfFailing() {
        val inner = MemoryMasterKey()
        val sealed = sealer(inner).seal("zorblax".toByteArray(), "x")
        val master = CountingMaster(inner).apply { unavailable = true }
        val s = sealer(master, mainThread = false)
        assertFalse(s.warmUp(), "the warm-up when the keyboard starts fails once")
        master.unavailable = false
        clock += 1
        assertContentEquals("zorblax".toByteArray(), s.open(sealed, "x"), "the dictionary loader a moment later")
        assertEquals(1, slept.size)
        assertTrue(slept.single() <= EnvelopeSealer.RETRY_MIN_MS)
    }

    @Test
    fun theMainThreadNeverWaitsAndASecondFailureIsNotWaitedFor() {
        val inner = MemoryMasterKey()
        val sealed = sealer(inner).seal("zorblax".toByteArray(), "x")
        val master = CountingMaster(inner).apply { unavailable = true }
        assertFalse(sealer(master, mainThread = true).let { s ->
            s.warmUp()
            master.unavailable = false
            runCatching { s.open(sealed, "x") }.isSuccess
        })
        assertEquals(emptyList(), slept, "the main thread never sleeps")
        master.unavailable = true
        val bg = sealer(master, mainThread = false)
        assertFalse(bg.warmUp())
        assertFailsWith<VaultUnavailable> { bg.open(sealed, "x") } // waited once, failed again
        assertEquals(1, slept.size)
        assertFailsWith<VaultUnavailable> { bg.open(sealed, "x") } // the second pause is not waited for
        assertEquals(1, slept.size)
    }

    @Test
    fun manyPrepareCallsStartOneWarmUpAndNoneDuringThePause() {
        val inner = MemoryMasterKey()
        sealer(inner).seal(ByteArray(1), "x")
        val master = CountingMaster(inner).apply { unavailable = true }
        val work = ArrayList<Runnable>()
        val s = sealer(master) { work += it }
        repeat(300) { s.prepare() }
        assertEquals(1, work.size, "one warm-up in flight")
        work.removeAt(0).run() // it fails: the pause starts
        repeat(300) { s.prepare() }
        assertEquals(0, work.size, "none while the pause lasts")
        clock += EnvelopeSealer.RETRY_MIN_MS
        master.unavailable = false
        repeat(300) { s.prepare() }
        assertEquals(1, work.size)
        work.removeAt(0).run()
        assertTrue(s.isReady)
    }
}
