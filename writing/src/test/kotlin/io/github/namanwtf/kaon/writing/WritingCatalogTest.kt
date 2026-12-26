package io.github.namanwtf.kaon.writing

import io.github.namanwtf.kaon.translate.ModelStore
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WritingCatalogTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun parse(text: String) = WritingCatalog.parse(text.byteInputStream())

    private val pin = "a".repeat(64)

    @Test
    fun theBuiltInCatalogPinsOneModelAndBothEngines() {
        val c = WritingCatalog.BUILT_IN
        assertTrue(Regex("writing-help-[1-9][0-9]*").matches(c.release))
        assertEquals("granite-4.0-350m-Q4_K_M.gguf", c.model.name)
        assertEquals(setOf("arm64-v8a", "x86_64"), c.engines.map { it.abi }.toSet())
        for (e in c.engines) assertEquals("libkaonwriting-${e.abi}.so", e.name)
        // light: the whole download stays under 260 MB of a phone's 64-bit ABI
        assertTrue(c.downloadBytes("arm64-v8a") < 260L * 1024 * 1024, "${c.downloadBytes("arm64-v8a")} bytes")
        assertNull(c.engine("armeabi-v7a"))
    }

    @Test
    fun malformedLinesAreRefused() {
        val ok = "release\twriting-help-1\nmodel\tm\tm.gguf\t$pin\t5\nengine\tx86_64\tlibkaonwriting-x86_64.so\t$pin\t3\n"
        assertNotNull(parse(ok))
        assertFailsWith<IllegalArgumentException> { parse(ok.replace("writing-help-1", "translate-engine-1")) }
        assertFailsWith<IllegalArgumentException> { parse(ok.replace("libkaonwriting-x86_64.so", "libother.so")) }
        assertFailsWith<IllegalArgumentException> { parse(ok.replace("m.gguf\t$pin", "m.gguf\tnothex")) }
        assertFailsWith<IllegalArgumentException> { parse(ok + "model\tn\tn.gguf\t$pin\t5\n") }
        assertFailsWith<IllegalArgumentException> { parse(ok + "release\twriting-help-2\n") }
        assertFailsWith<IllegalArgumentException> { parse(ok.replace("\t3\n", "\t0\n")) }
    }

    @Test
    fun theStoreSeesFilesOnlyWithTheirPinNotesAndSizes() {
        val c = parse("release\twriting-help-1\nmodel\tm\tm.gguf\t$pin\t5\nengine\tx86_64\tlibkaonwriting-x86_64.so\t$pin\t3\n")
        val root = tmp.newFolder("writing")
        val s = WritingStore(root, c, "x86_64")
        assertFalse(s.installed())
        File(root, "m.gguf").writeText("12345")
        assertFalse(s.modelInstalled()) // no note
        File(root, "m.gguf" + ModelStore.NOTE_SUFFIX).writeText(pin)
        assertTrue(s.modelInstalled())
        assertFalse(s.installed()) // no engine yet
        val dir = File(root, "engine").apply { mkdirs() }
        File(dir, "libkaonwriting-x86_64.so").writeText("abc")
        File(dir, "libkaonwriting-x86_64.so" + ModelStore.NOTE_SUFFIX).writeText(pin)
        assertTrue(s.installed())
        assertTrue(s.bytesOnDisk() >= 8)
        // cut short on the phone: not installed
        File(root, "m.gguf").writeText("1234")
        assertFalse(s.installed())
        assertTrue(s.remove())
        assertFalse(root.exists())
        // a phone without an engine for its ABI never has writing help installed
        assertFalse(WritingStore(root, c, "armeabi-v7a").installed())
    }
}
