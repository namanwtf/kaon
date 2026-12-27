package io.github.namanwtf.kaon.translate

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The engine's pins (engine.tsv) and where the engine lives on the phone (docs/TRANSLATE.md, "The engine is a download"): one
 * pin per 64-bit ABI, nothing else accepted; the cheap check (note and size) and the full hash before loading.
 */
class EngineCatalogTest {
    private val root: File = Files.createTempDirectory("engine").toFile()

    @AfterTest
    fun cleanUp() {
        root.walkBottomUp().forEach { it.setWritable(true) }
        root.deleteRecursively()
    }

    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun parse(text: String, release: String = "release\ttranslate-engine-1\n") =
        EngineCatalog.parse(ByteArrayInputStream((release + text).toByteArray()))

    @Test
    fun theBuiltInCatalogPinsArm64AndX86_64Only() {
        val pins = EngineCatalog.BUILT_IN.pins
        assertEquals(listOf("arm64-v8a", "x86_64"), pins.map { it.abi }.sorted())
        for (p in pins) assertEquals("libkaontranslate-${p.abi}.so", p.name)
        assertNull(EngineCatalog.BUILT_IN.pin("armeabi-v7a"), "no engine for a 32-bit phone: translation is not offered there")
        assertNull(EngineCatalog.BUILT_IN.pin(null))
    }

    @Test
    fun aMalformedLineIsAnError() {
        val sha = "a".repeat(64)
        assertEquals(1, parse("# c\nx86_64\tlibkaontranslate-x86_64.so\t$sha\t10\n").pins.size)
        assertFailsWith<IllegalArgumentException> { parse("x86_64\tlibkaontranslate-x86_64.so\t$sha\n") }
        assertFailsWith<IllegalArgumentException> { parse("armeabi-v7a\tlibkaontranslate-armeabi-v7a.so\t$sha\t10\n") }
        assertFailsWith<IllegalArgumentException> { parse("x86_64\tlibkaontranslate-arm64-v8a.so\t$sha\t10\n") }
        assertFailsWith<IllegalArgumentException> { parse("x86_64\tlibkaontranslate-x86_64.so\t${"A".repeat(64)}\t10\n") }
        assertFailsWith<IllegalArgumentException> { parse("x86_64\tlibkaontranslate-x86_64.so\t$sha\t0\n") }
        assertFailsWith<IllegalArgumentException> {
            parse("x86_64\tlibkaontranslate-x86_64.so\t$sha\t10\nx86_64\tlibkaontranslate-x86_64.so\t$sha\t10\n")
        }
        // the release it is on: one line, a tag of the engine's kind
        assertEquals("translate-engine-3", parse("", "release\ttranslate-engine-3\n").release)
        // translate-engine-2: one Bergamot service for all open models (docs/TRANSLATE.md)
        assertEquals("translate-engine-2", EngineCatalog.BUILT_IN.release)
        assertFailsWith<IllegalArgumentException> { parse("", "") }
        assertFailsWith<IllegalArgumentException> { parse("", "release\ttranslate-models-1\n") }
        assertFailsWith<IllegalArgumentException> { parse("", "release\ttranslate-engine-1\nrelease\ttranslate-engine-1\n") }
    }

    @Test
    fun theEngineIsLoadedOnlyWhenEveryByteIsThePinnedOne() {
        val bytes = "not really a library ".repeat(100).toByteArray()
        val store = EngineStore(root, EnginePin("x86_64", "libkaontranslate-x86_64.so", hex(bytes), bytes.size.toLong()))
        assertFalse(store.installed())
        assertNull(store.verifiedFile())
        assertEquals(0L, store.bytesOnDisk())
        store.dir.mkdirs()
        store.file!!.writeBytes(bytes)
        assertFalse(store.installed(), "no pin note: not downloaded by this build")
        File(store.dir, store.pin!!.name + ModelStore.NOTE_SUFFIX).writeText(store.pin!!.sha256)
        assertTrue(store.installed())
        assertEquals(store.file, store.verifiedFile())
        assertTrue(EngineStore.readOnly(store.file!!), "the checked file is left read-only")
        assertTrue(store.bytesOnDisk() > bytes.size)
        // one byte changed, same size: the cheap check passes, the loader's check refuses it
        val changed = bytes.copyOf().also { it[7] = (it[7] + 1).toByte() }
        store.file!!.setWritable(true)
        store.file!!.writeBytes(changed)
        assertTrue(store.installed())
        assertNull(store.verifiedFile())
        // cut short: neither
        store.file!!.setWritable(true)
        store.file!!.writeBytes(bytes.copyOf(100))
        assertFalse(store.installed())
        assertTrue(store.remove())
        assertFalse(store.dir.exists())
    }

    /** translate-engine-1, which 0.1.31 to 0.1.37 downloaded, stays accepted on a phone: engine.tsv names it on `older` lines. */
    @Test
    fun theBuiltInCatalogStillAcceptsTranslateEngineOne() {
        val older = EngineCatalog.BUILT_IN.older
        assertEquals(listOf("arm64-v8a", "x86_64"), older.map { it.pin.abi }.sorted())
        assertTrue(older.all { it.release == "translate-engine-1" && it.number == 1 })
        assertEquals("f06f73f9dc162551b53f7534982eb752f66307b69c71768136e795c77e2e6db6", EngineCatalog.BUILT_IN.older("arm64-v8a").single().pin.sha256)
        assertEquals(7_884_792L, EngineCatalog.BUILT_IN.older("arm64-v8a").single().pin.bytes)
        for (abi in listOf("arm64-v8a", "x86_64")) assertFalse(EngineCatalog.BUILT_IN.older(abi).single().pin == EngineCatalog.BUILT_IN.pin(abi))
        assertTrue(EngineCatalog.BUILT_IN.older("armeabi-v7a").isEmpty())
        val sha = "a".repeat(64)
        val two = "release\ttranslate-engine-2\n"
        assertEquals(1, parse("older\ttranslate-engine-1\tx86_64\tlibkaontranslate-x86_64.so\t$sha\t10\n", two).older.size)
        // only an earlier release, once per ABI, never the current pin, and a well-formed line
        assertFailsWith<IllegalArgumentException> { parse("older\ttranslate-engine-2\tx86_64\tlibkaontranslate-x86_64.so\t$sha\t10\n", two) }
        assertFailsWith<IllegalArgumentException> { parse("older\ttranslate-engine-1\tx86_64\tlibkaontranslate-x86_64.so\t$sha\n", two) }
        assertFailsWith<IllegalArgumentException> {
            parse("x86_64\tlibkaontranslate-x86_64.so\t$sha\t10\nolder\ttranslate-engine-1\tx86_64\tlibkaontranslate-x86_64.so\t$sha\t10\n", two)
        }
        assertFailsWith<IllegalArgumentException> {
            parse("older\ttranslate-engine-1\tx86_64\tlibkaontranslate-x86_64.so\t$sha\t10\nolder\ttranslate-engine-1\tx86_64\tlibkaontranslate-x86_64.so\t${"b".repeat(64)}\t10\n", two)
        }
    }

    @Test
    fun anOlderEngineOnThePhoneIsUsedAsItIsAndThePinnedOneStaysAnUpdate() {
        val old = "engine of 0.1.37 ".repeat(100).toByteArray()
        val new = "engine of now ".repeat(100).toByteArray()
        val older = OlderEngine("translate-engine-1", EnginePin("x86_64", "libkaontranslate-x86_64.so", hex(old), old.size.toLong()))
        val store = EngineStore(root, EnginePin("x86_64", "libkaontranslate-x86_64.so", hex(new), new.size.toLong()), listOf(older))
        assertNull(store.installedPin())
        store.dir.mkdirs()
        store.file!!.writeBytes(old)
        File(store.dir, store.pin!!.name + ModelStore.NOTE_SUFFIX).writeText(older.pin.sha256)
        assertFalse(store.installed(), "not the pinned engine")
        assertEquals(older.pin, store.installedPin())
        assertEquals(older, store.olderInstalled())
        assertEquals(store.file, store.verifiedFile(), "loaded after the full check against its own pin")
        // its bytes changed: refused like any engine
        store.file!!.setWritable(true)
        store.file!!.writeBytes(old.copyOf().also { it[3] = (it[3] + 1).toByte() })
        assertNull(store.verifiedFile())
        // the pinned engine replaces it
        store.file!!.setWritable(true)
        store.file!!.writeBytes(new)
        File(store.dir, store.pin!!.name + ModelStore.NOTE_SUFFIX).writeText(store.pin!!.sha256)
        assertEquals(store.pin, store.installedPin())
        assertNull(store.olderInstalled())
        // a store that knows no older engine (writing help's) does not take it
        store.file!!.setWritable(true)
        store.file!!.writeBytes(old)
        File(store.dir, store.pin!!.name + ModelStore.NOTE_SUFFIX).writeText(older.pin.sha256)
        assertNull(EngineStore(root, store.pin).installedPin())
    }

    @Test
    fun withoutAPinNothingIsEverInstalled() {
        val store = EngineStore(root, null)
        assertNull(store.file)
        assertFalse(store.installed())
        assertNull(store.verifiedFile())
    }
}
