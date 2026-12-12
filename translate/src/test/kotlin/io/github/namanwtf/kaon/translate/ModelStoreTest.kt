package io.github.namanwtf.kaon.translate

import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Test

class ModelStoreTest {
    private val root: File = Files.createTempDirectory("kaon-translate").toFile()
    private val store = ModelStore(File(root, "translate"), FakeModels.CATALOG)

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun aDirectionIsInstalledOnlyWithAllThreeFilesAndTheirPins() {
        assertFalse(store.installed(Direction("en", "hi")))
        assertFalse(store.anyInstalled())
        FakeModels.install(store, "en-hi")
        assertTrue(store.installed(Direction("en", "hi")))
        assertFalse(store.languageInstalled("hi"), "one direction is not the language")
        FakeModels.install(store, "hi-en")
        assertTrue(store.languageInstalled("hi"))
        assertEquals(listOf("hi"), store.installedLanguages())
        assertTrue(store.anyInstalled())

        val model = FakeModels.CATALOG.model(Direction("en", "hi"))!!
        val lex = store.file(model, FileKind.LEX)
        // a note for another pin (an older Kaon's file): not installed
        File(lex.path + ModelStore.NOTE_SUFFIX).writeText("b".repeat(64))
        assertFalse(store.installed(Direction("en", "hi")))
        // no note at all: not installed
        File(lex.path + ModelStore.NOTE_SUFFIX).delete()
        assertFalse(store.installed(Direction("en", "hi")))
        // an empty file with the right note: not installed
        FakeModels.install(store, "en-hi")
        lex.writeBytes(ByteArray(0))
        assertFalse(store.installed(Direction("en", "hi")))
        // cut short, or grown, with the right note: not installed (the engine must never read a truncated model)
        FakeModels.install(store, "en-hi")
        val m = store.file(model, FileKind.MODEL)
        m.writeBytes(m.readBytes().copyOf(m.length().toInt() - 1))
        assertFalse(store.installed(Direction("en", "hi")))
        m.appendBytes(byteArrayOf(10, 10))
        assertFalse(store.installed(Direction("en", "hi")))
        FakeModels.install(store, "en-hi")
        assertTrue(store.installed(Direction("en", "hi")))
    }

    @Test
    fun routesGoThroughEnglishBetweenTwoOtherLanguages() {
        assertEquals(listOf(Direction("en", "hi")), store.route("en", "hi"))
        assertEquals(listOf(Direction("hi", "en"), Direction("en", "es")), store.route("hi", "es"))
        assertNull(store.route("hi", "hi"))
        assertNull(store.route("en", "fr"), "not in the catalog")
        assertNull(store.installedRoute("hi", "es"))
        FakeModels.install(store, "hi-en")
        assertNull(store.installedRoute("hi", "es"), "English to Spanish is missing")
        FakeModels.install(store, "en-es")
        assertEquals(listOf(Direction("hi", "en"), Direction("en", "es")), store.installedRoute("hi", "es"))
    }

    @Test
    fun removeDeletesBothDirectionsAndTheirPartialFiles() {
        FakeModels.install(store, "en-hi")
        FakeModels.install(store, "hi-en")
        FakeModels.install(store, "en-es")
        File(store.dir(Direction("hi", "en")), "model.hien.intgemm.alphas.bin.gz.part").writeText("half")
        assertTrue(store.bytesOnDisk("hi") > 0)
        assertTrue(store.remove("hi"))
        assertFalse(store.dir(Direction("en", "hi")).exists())
        assertFalse(store.dir(Direction("hi", "en")).exists())
        assertEquals(0, store.bytesOnDisk("hi"))
        assertTrue(store.installed(Direction("en", "es")), "another language is untouched")
        assertTrue(store.removeAll())
        assertFalse(store.root.exists())
    }
}
