package io.github.namanwtf.kaon.voice

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.voice.model.ModelFiles
import io.github.namanwtf.kaon.voice.model.ModelStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ModelStoreTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var store: ModelStore
    private val modelsDir get() = File(app.filesDir, "models")

    /** A file that passes the ggml magic check. */
    private fun ggml(name: String, extra: Int, dir: File = app.cacheDir): File =
        File(dir, name).also { it.writeBytes(byteArrayOf(0x6c, 0x6d, 0x67, 0x67) + ByteArray(extra) { it.toByte() }) }

    @Before fun setUp() {
        store = ModelStore(app)
    }

    @Test fun importedModelIsStoredWithItsHashAndSize() {
        val src = ggml("a.bin", 100)
        val p = store.prepareImport(Uri.fromFile(src))
        assertTrue(store.commitImport(p))
        val st = store.status()
        assertEquals(ModelStore.Kind.IMPORTED, st.kind)
        assertEquals(p.sha256, st.sha256)
        assertFalse(File(modelsDir, "import.tmp").exists())
    }

    @Test fun aSecondImportReplacesTheFirstAndTheHashFollows() {
        val first = store.prepareImport(Uri.fromFile(ggml("a.bin", 100)))
        assertTrue(store.commitImport(first))
        val second = store.prepareImport(Uri.fromFile(ggml("b.bin", 200)))
        assertTrue(store.commitImport(second))
        assertEquals(second.sha256, store.status().sha256)
        assertEquals(204L, store.status().sizeBytes)
    }

    @Test fun aFailedRenameKeepsTheOldModelAndItsHash() {
        val first = store.prepareImport(Uri.fromFile(ggml("a.bin", 100)))
        assertTrue(store.commitImport(first))
        val second = store.prepareImport(Uri.fromFile(ggml("b.bin", 200)))
        second.tempFile.delete() // the temp file vanished: the rename must fail
        assertFalse(store.commitImport(second))
        val st = store.status()
        assertEquals(first.sha256, st.sha256, "the old model must keep its own hash")
        assertEquals(104L, st.sizeBytes)
    }

    @Test fun aHashRecordThatDoesNotBelongToTheFileIsIgnored() {
        val p = store.prepareImport(Uri.fromFile(ggml("a.bin", 100)))
        assertTrue(store.commitImport(p))
        File(modelsDir, "speech-imported.bin").appendBytes(byteArrayOf(1)) // file changed behind our back
        assertNull(store.status().sha256)
        assertFalse(store.status().verified)
    }

    @Test fun notAModelIsRejectedAndLeavesNoTempFile() {
        val junk = File(app.cacheDir, "x.bin").also { it.writeText("not a model at all") }
        assertFailsWith<IOException> { store.prepareImport(Uri.fromFile(junk)) }
        assertFalse(File(modelsDir, "import.tmp").exists())
    }

    @Test fun anAbortedImportRemovesItsTempFile() {
        val src = ggml("big.bin", 300_000)
        assertFailsWith<IOException> { store.prepareImport(Uri.fromFile(src)) { throw IOException("cancelled") } }
        assertFalse(File(modelsDir, "import.tmp").exists())
    }

    @Test fun leftoverTempFilesAreCleanedUp() {
        modelsDir.mkdirs()
        File(modelsDir, "import.tmp").writeText("half a model")
        store.cleanupTemp()
        assertFalse(File(modelsDir, "import.tmp").exists())
    }

    @Test fun removingTheImportedModelRemovesTheRecordToo() {
        val p = store.prepareImport(Uri.fromFile(ggml("a.bin", 100)))
        store.commitImport(p)
        store.removeImported()
        // Whether a bundled model exists depends on whether the model fetch ran before the build.
        assertNotEquals(ModelStore.Kind.IMPORTED, store.status().kind)
        assertFalse(File(modelsDir, "speech-imported.bin").exists())
        assertFalse(File(modelsDir, "speech-imported.bin.sha256").exists())
    }

    @Test fun hashingStopsAtTheSizeCap() {
        assertFailsWith<IOException> { ModelFiles.sha256(ByteArrayInputStream(ByteArray(1000)), null, 999) }
        assertEquals(1000L, ModelFiles.sha256(ByteArrayInputStream(ByteArray(1000)), null, 1000).size)
    }
}
