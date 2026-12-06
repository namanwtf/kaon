package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.UpdateException
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The installer step copies the verified file into the session and checks, on the copied bytes, that it is that file. */
class ApkCopyTest {
    private val bytes = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun file(content: ByteArray) = File.createTempFile("apk", ".apk").also { it.writeBytes(content); it.deleteOnExit() }

    @Test
    fun theVerifiedFileIsCopiedWhole() {
        val out = ByteArrayOutputStream()
        assertEquals(bytes.size.toLong(), copyVerified(file(bytes), out, hex(bytes)))
        assertTrue(out.toByteArray().contentEquals(bytes))
    }

    @Test
    fun theDigestIsComparedWithoutRegardToCase() {
        copyVerified(file(bytes), ByteArrayOutputStream(), hex(bytes).uppercase())
    }

    @Test
    fun aFileChangedAfterTheCheckIsRefused() {
        val verified = hex(bytes)
        val swapped = bytes.copyOf().also { it[1234] = (it[1234] + 1).toByte() }
        val error = assertFailsWith<UpdateException> { copyVerified(file(swapped), ByteArrayOutputStream(), verified) }
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, error.error.kind)
    }

    @Test
    fun aTruncatedOrExtendedFileIsRefused() {
        val verified = hex(bytes)
        for (changed in listOf(bytes.copyOf(bytes.size - 1), bytes + byteArrayOf(0))) {
            assertEquals(ErrorKind.CHECKSUM_MISMATCH, assertFailsWith<UpdateException> { copyVerified(file(changed), ByteArrayOutputStream(), verified) }.error.kind)
        }
    }
}
