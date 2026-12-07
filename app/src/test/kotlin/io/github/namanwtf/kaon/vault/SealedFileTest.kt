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
    private val sealed = SealedFile(sealer, "touch")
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
        val after = SealedFile(other, "touch")
        assertFailsWith<IOException> { after.read(file) }
        after.write(file, "fresh".toByteArray())
        assertContentEquals("fresh".toByteArray(), after.read(file))
    }

    @Test
    fun aFileOfAnotherUseDoesNotOpen() {
        SealedFile(sealer, "personal").write(file, data)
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
    fun aFailingSealIsAnIoErrorAndWritesNothing() {
        sealer.unavailable = true
        assertFailsWith<IOException> { sealed.write(file, data) }
        assertFalse(file.exists())
    }
}
