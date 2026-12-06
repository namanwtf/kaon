package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.VerifiedApk
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The order of the install session's steps: a dismiss that arrives while the session is being created, or while the file is
 * copied, must stop the commit. The PackageInstaller itself is a fake that records the calls.
 */
class SessionFlowTest {
    private val bytes = ByteArray(10_000) { (it % 200).toByte() }
    private val file = File.createTempFile("apk", ".apk").also { it.writeBytes(bytes); it.deleteOnExit() }
    private val apk = VerifiedApk(file, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })

    private class FakeOps : SessionOps {
        val calls = ArrayList<String>()
        var beforeIdIsReturned: () -> Unit = {}
        var duringWrite: () -> Unit = {}
        val written = java.io.ByteArrayOutputStream()
        override fun create(): Int { calls += "create"; beforeIdIsReturned(); return 7 }
        override fun write(id: Int, copy: (OutputStream) -> Unit) { calls += "write"; copy(written); duringWrite() }
        override fun commit(id: Int) { calls += "commit" }
        override fun abandon(id: Int) { calls += "abandon" }
    }

    @Test
    fun withoutACancelTheSessionIsCreatedWrittenAndCommitted() {
        val ops = FakeOps()
        var stored = -1
        runInstallSession(ops, apk, { false }) { stored = it }
        assertEquals(listOf("create", "write", "commit"), ops.calls)
        assertEquals(7, stored)
        assertTrue(ops.written.toByteArray().contentEquals(bytes))
    }

    @Test
    fun aCancelThatArrivesBeforeTheSessionIdIsStoredStillStopsTheCommit() {
        // the race: cancel() runs while create() has not returned yet, so it finds no session to abandon; the flag it set
        // first is what the install thread sees right after create()
        val ops = FakeOps()
        var cancelled = false
        var storedWhenCancelRan = -1
        var stored = -1
        ops.beforeIdIsReturned = { cancelled = true; storedWhenCancelRan = stored } // dismiss(): flag first, then cancel() sees nothing stored
        assertFailsWith<CancellationException> { runInstallSession(ops, apk, { cancelled }) { stored = it } }
        assertEquals(-1, storedWhenCancelRan, "the cancel really came before the id was stored")
        assertEquals(listOf("create", "abandon"), ops.calls, "no write, no commit, and the session is abandoned")
    }

    @Test
    fun aCancelDuringTheCopyStopsTheCommit() {
        val ops = FakeOps()
        var cancelled = false
        ops.duringWrite = { cancelled = true }
        assertFailsWith<CancellationException> { runInstallSession(ops, apk, { cancelled }) { } }
        assertEquals(listOf("create", "write", "abandon"), ops.calls)
    }

    @Test
    fun aFileThatChangedIsNeverCommitted() {
        val ops = FakeOps()
        file.writeBytes(bytes.copyOf().also { it[5] = 99 })
        val error = assertFailsWith<UpdateException> { runInstallSession(ops, apk, { false }) { } }
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, error.error.kind)
        assertEquals(listOf("create", "write", "abandon"), ops.calls)
    }
}
