package io.github.namanwtf.kaon.vault

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The reusable helper for a store that reads and writes whole files (bytes in, bytes out, and the move from plain files). */
class SealedFileTest {
    private val dir: File = Files.createTempDirectory("kaon-sealed-file").toFile().also { it.deleteOnExit() }
    private val file = File(dir, "touch_model.txt")
    private val sealer = FakeSealer()
    private val sealed = SealedFile(sealer, "touch", HEADER)
    private val data = "KAON-TOUCH 1\nq\t0.12\t-0.30\t41\n".toByteArray()

    @Test
    fun writtenSealedAndReadBack() {
        sealed.write(file, data)
        assertTrue(SealedFormat.isSealed(file.readBytes()))
        assertFalse("KAON-TOUCH" in String(file.readBytes(), Charsets.ISO_8859_1))
        assertContentEquals(data, sealed.read(file))
        assertEquals(listOf("touch_model.txt"), dir.list()!!.toList(), "no temporary file is left")
    }

    @Test
    fun aPlainFileIsReturnedAsItIsAndStoredSealedOnce() {
        file.writeBytes(data)
        assertContentEquals(data, sealed.read(file))
        assertTrue(SealedFormat.isSealed(file.readBytes()))
        assertEquals(1, sealer.seals)
        assertContentEquals(data, sealed.read(file))
        assertEquals(1, sealer.seals, "moved once")
    }

    @Test
    fun aPlainFileThatCannotBeSealedNowStaysPlain() {
        file.writeBytes(data)
        sealer.unavailable = true
        assertContentEquals(data, sealed.read(file))
        assertContentEquals(data, file.readBytes())
    }

    @Test
    fun aFileThatNeverOpensAgainFailsSoTheStoreStartsFreshAndReplacesIt() {
        sealed.write(file, data)
        val other = FakeSealer().apply { loseKey() }
        val after = SealedFile(other, "touch", HEADER)
        assertFailsWith<IOException> { after.read(file) }
        after.write(file, "fresh".toByteArray())
        assertContentEquals("fresh".toByteArray(), after.read(file))
    }

    @Test
    fun aFileOfAnotherUseDoesNotOpen() {
        SealedFile(sealer, "personal", HEADER).write(file, data)
        assertFailsWith<IOException> { sealed.read(file) }
    }

    @Test
    fun aFileThatCannotBeOpenedNowIsNeverReplacedUntilItOpens() {
        sealed.write(file, data)
        val before = file.readBytes()
        sealer.unavailable = true
        assertFailsWith<IOException> { sealed.read(file) }
        sealer.unavailable = false
        assertFailsWith<IOException> { sealed.write(file, "empty model".toByteArray()) }
        assertContentEquals(before, file.readBytes())
        assertContentEquals(data, sealed.read(file))
        sealed.write(file, "new".toByteArray())
        assertContentEquals("new".toByteArray(), sealed.read(file))
    }

    @Test
    fun aFileThatIsThereButCannotBeReadNowIsHeldLikeOneTheKeystoreCouldNotOpen() {
        sealed.write(file, data)
        val before = file.readBytes()
        val aside = File(dir, "aside")
        assertTrue(file.renameTo(aside))
        file.mkdirs() // something is there, and reading it fails with an I/O error (a passing storage error)
        val e = assertFailsWith<IOException> { sealed.read(file) }
        assertFalse(e is LearnedDataDamaged, "not taken for a damaged file")
        assertTrue(file.delete())
        assertTrue(aside.renameTo(file)) // the storage answers again
        assertFailsWith<IOException>("not written over before it was read") { sealed.write(file, "empty model".toByteArray()) }
        assertContentEquals(before, file.readBytes())
        assertContentEquals(data, sealed.read(file))
        sealed.write(file, "new".toByteArray())
        assertContentEquals("new".toByteArray(), sealed.read(file))
    }

    @Test
    fun aMissingFileIsNotHeld() {
        assertFailsWith<IOException> { sealed.read(file) }
        sealed.write(file, data)
        assertContentEquals(data, sealed.read(file))
    }

    @Test
    fun aFailingSealIsAnIoErrorAndWritesNothing() {
        sealer.unavailable = true
        assertFailsWith<IOException> { sealed.write(file, data) }
        assertFalse(file.exists())
    }

    @Test
    fun aFileHeldByOneObjectIsHeldForEveryObjectOfTheSamePath() {
        sealed.write(file, data)
        val before = file.readBytes()
        sealer.unavailable = true
        assertFailsWith<IOException> { sealed.read(file) }
        sealer.unavailable = false
        // the store makes a new helper (as SealedFile.of does each time): it must not write over the held file either
        val another = SealedFile(sealer, "touch", HEADER)
        assertFailsWith<IOException> { another.write(file, "empty model".toByteArray()) }
        assertContentEquals(before, file.readBytes())
        assertContentEquals(data, another.read(file))
        sealed.write(file, "new".toByteArray())
    }

    @Test
    fun aZeroedFileIsDamagedAndNeverSealedAsIfItWereData() {
        file.writeBytes(ByteArray(64))
        assertFailsWith<IOException> { sealed.read(file) }
        assertContentEquals(ByteArray(64), file.readBytes())
        assertEquals(0, sealer.seals)
    }

    @Test
    fun aTruncatedFileIsDamagedAndNeverSealedAsIfItWereData() {
        for (bytes in listOf("KAON-TOU".toByteArray(), ByteArray(0), "q\t0.12\n".toByteArray())) {
            file.writeBytes(bytes)
            assertFailsWith<IOException>(String(bytes)) { sealed.read(file) }
            assertContentEquals(bytes, file.readBytes())
        }
        // a sealed file cut short does not open, and is not taken for plain text either
        sealed.write(file, data)
        val cut = file.readBytes().copyOf(20)
        file.writeBytes(cut)
        val seals = sealer.seals
        assertFailsWith<IOException> { sealed.read(file) }
        assertEquals(seals, sealer.seals)
    }

    @Test
    fun plainTextMustBeValidUtf8InTheStoresOwnFormat() {
        file.writeBytes("KAON-TOUCH 1\n".toByteArray() + byteArrayOf(0xC3.toByte(), 0x28))
        assertFailsWith<IOException> { sealed.read(file) }
        file.writeBytes("KAON-TOUCH 12\nq\t1\n".toByteArray())
        assertFailsWith<IOException> { sealed.read(file) }
        assertEquals(0, sealer.seals)
        file.writeBytes("KAON-TOUCH 1\r\nq\t1\r\n".toByteArray())
        assertContentEquals("KAON-TOUCH 1\r\nq\t1\r\n".toByteArray(), sealed.read(file))
    }

    private companion object {
        const val HEADER = "KAON-TOUCH 1"
    }
}
