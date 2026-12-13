package io.github.namanwtf.kaon.langpacks

import io.github.namanwtf.kaon.ime.AddedLayouts
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.translate.EngineCatalog
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The catalog compiled into the app (assets/langpacks.tsv, written by tools/dicts/language_packs.py) against the files it pins:
 * every file of every pack is the one in the repository, byte for byte (CI's dicts job rebuilds those from their inputs, and
 * `language_packs.py --check` checks the compressed pins too); the packs are exactly the languages added after 0.1.30; and no
 * file of a pack is one a language of 0.1.30 reads, so whoever never adds a new language reads exactly what the APK carried.
 */
class LanguagePackCatalogTest {
    private val repo = File("..").canonicalFile
    private val catalog = File("src/main/assets/" + LanguagePackCatalog.ASSET).inputStream().use { LanguagePackCatalog.parse(it) }

    private fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun everyPinIsTheFileInTheRepository() {
        val files = catalog.packs.flatMap { it.files }
        assertTrue(files.size >= 50, "${files.size}")
        for (f in files) {
            val file = File(repo, f.path)
            assertTrue(file.isFile, "${f.path} is missing")
            assertEquals(f.unpackedBytes, file.length(), f.path)
            assertEquals(f.unpackedSha256, sha256(file), f.path)
        }
    }

    @Test
    fun thePacksAreExactlyTheLanguagesAddedAfter0_1_30AndTheirLayoutsStayInTheApk() {
        assertEquals(AddedLayouts.AFTER_0_1_30, catalog.layouts)
        val layoutFiles = File("src/main/assets/layouts").list()!!.map { it.removeSuffix(".layout") }.toSet()
        for (l in catalog.layouts) assertTrue(l in layoutFiles, "$l has no layout file")
        // a pack has the dictionary of its layouts and the emoji names of its language
        for (p in catalog.packs) {
            val dicts = p.files.filter { it.kind == PackFileKind.DICTIONARY }.map { it.localName }
            assertEquals(p.layouts.map { KdicDictionaries.languageOf(it) + ".kdic" }.distinct(), dicts, p.id)
            assertEquals(1, p.files.count { it.kind == PackFileKind.EMOJI }, p.id)
        }
    }

    @Test
    fun noFileOfAPackIsReadByALanguageOf0_1_30() {
        val packFiles = catalog.packs.flatMap { it.files }.map { it.path.substringAfter("app/src/main/assets/") }.toSet()
        val old = File("src/main/assets/layouts").list()!!.map { it.removeSuffix(".layout") }.filter { it !in AddedLayouts.AFTER_0_1_30 }
        assertTrue(old.size >= 30, "$old")
        for (l in old) {
            assertTrue("dicts/${KdicDictionaries.languageOf(l)}.kdic" !in packFiles, "$l reads a pack's dictionary")
            val lang = l.substringBefore('_')
            for (name in listOf("translit/$lang.tsv", "translit/$lang.rules", "emoji/names_$lang.txt")) {
                assertTrue(name !in packFiles, "$l reads $name, which is in a pack")
            }
        }
    }

    @Test
    fun theEngineCatalogPinsBothSixtyFourBitAbis() {
        assertEquals(setOf("arm64-v8a", "x86_64"), EngineCatalog.BUILT_IN.pins.map { it.abi }.toSet())
        for (p in EngineCatalog.BUILT_IN.pins) assertTrue(p.bytes in 4_000_000L..12_000_000L, "$p")
    }
}
