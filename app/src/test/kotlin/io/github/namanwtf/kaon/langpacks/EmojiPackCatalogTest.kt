package io.github.namanwtf.kaon.langpacks

import io.github.namanwtf.kaon.keyboard.emoji.EmojiParser
import io.github.namanwtf.kaon.keyboard.emoji.EmojiWordIndex
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.updater.EmojiPackSource
import io.github.namanwtf.kaon.updater.LanguagePackSource
import io.github.namanwtf.kaon.updater.PredictionPackSource
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The catalog of the "Emoji in your languages" downloads (assets/emojipacks.tsv, docs/EMOJI.md) against the files it pins:
 * every pin is the file in app/src/main/assets/emoji/ (tools/emoji/emoji_packs.py --check compares the compressed bytes in
 * CI), every pack serves layouts of the APK and holds a language's two lists, every list reads against the emoji list, and
 * the catalog is its own (its own tags, never the language packs' or the prediction packs').
 */
class EmojiPackCatalogTest {
    private val catalog = File("src/main/assets/" + PackFlavor.EMOJI.asset).inputStream().use { LanguagePackCatalog.parse(it, PackFlavor.EMOJI) }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test
    fun everyPinIsAFileOfTheRepositoryAndReads() {
        assertEquals("emoji-packs-1", catalog.release)
        assertTrue(catalog.packs.map { it.id }.containsAll(listOf("es", "fr", "de", "it", "pt", "hi", "hi-latn")), catalog.packs.map { it.id }.toString())
        val list = File("src/main/assets/emoji/emoji.txt").bufferedReader().use { EmojiParser.parseList(it) }
        val layouts = File("src/main/assets/layouts").list()!!.map { it.substringBefore('.') }.toSet()
        for (p in catalog.packs) {
            assertTrue(p.layouts.all { it in layouts }, "${p.id}: ${p.layouts}")
            val words = p.files.filter { it.kind == PackFileKind.EMOJI_WORDS }.map { it.localName }
            assertEquals(2, words.size, p.id)
            assertTrue(words[0].startsWith("suggest_") && words[1].startsWith("chat_"), words.toString())
            for (f in p.files) {
                val raw = File("src/main/assets/emoji/${f.localName}").readBytes()
                assertEquals(f.unpackedBytes, raw.size.toLong(), f.localName)
                assertEquals(f.unpackedSha256, sha256(raw), f.localName)
                assertTrue(f.bytes in 100 until raw.size, "${f.localName}: ${f.bytes} compressed")
                if (f.kind == PackFileKind.EMOJI_WORDS) {
                    assertNotNull(EmojiWordIndex.parse(raw.inputStream().reader(), list.setHash, list.entries.size), f.localName)
                }
            }
        }
        // a pack is small: a few KB to download (Korean's, with its emoji names, about 42 KB)
        assertTrue(catalog.packs.all { it.downloadBytes < 64 * 1024 }, catalog.packs.map { it.id to it.downloadBytes }.toString())
    }

    @Test
    fun theFilesStayOutOfTheApkAndTheCatalogsDoNotMix() {
        // app/build.gradle.kts leaves every file the catalog names out of the APK: it reads this catalog
        val gradle = File("build.gradle.kts").readText()
        assertTrue("src/main/assets/emojipacks.tsv" in gradle && "emojiPackFiles" in gradle)
        assertFailsWith<IllegalArgumentException> {
            File("src/main/assets/" + PackFlavor.EMOJI.asset).inputStream().use { LanguagePackCatalog.parse(it, PackFlavor.LANGUAGE) }
        }
        assertFailsWith<IllegalArgumentException> {
            File("src/main/assets/" + PackFlavor.LANGUAGE.asset).inputStream().use { LanguagePackCatalog.parse(it, PackFlavor.EMOJI) }
        }
        assertFailsWith<IllegalArgumentException> { EmojiPackSource.url("language-packs-1", "suggest_de.txt.gz") }
        assertFailsWith<IllegalArgumentException> { LanguagePackSource.url(catalog.release, "suggest_de.txt.gz") }
        assertFailsWith<IllegalArgumentException> { PredictionPackSource.url(catalog.release, "suggest_de.txt.gz") }
        assertTrue(EmojiPackSource.url(catalog.release, "suggest_de.txt.gz").endsWith("/${catalog.release}/suggest_de.txt.gz"))
    }

    @Test
    fun aLineThatIsNotAnEmojiListIsRefused() {
        val pin = "0".repeat(64)
        fun parse(line: String) = LanguagePackCatalog.parse("release\temoji-packs-1\n$line\n".byteInputStream(), PackFlavor.EMOJI)
        parse("de\tde_qwertz\temojiwords\tsuggest_de.txt.gz\t$pin\t10\t$pin\t20\tapp/src/main/assets/emoji/suggest_de.txt")
        assertFailsWith<IllegalArgumentException> { parse("de\tde_qwertz\tdictionary\tde.kdic.gz\t$pin\t10\t$pin\t20\tapp/src/main/assets/dicts/de.kdic") }
        assertFailsWith<IllegalArgumentException> { parse("de\tde_qwertz\temojiwords\tsuggest_de.txt.gz\t$pin\t10\t$pin\t20\tapp/src/main/assets/dicts/suggest_de.txt") }
        assertFailsWith<IllegalArgumentException> { parse("de\tde_qwertz\temojiwords\tchat_de.txt.gz\t$pin\t10\t$pin\t20\tapp/src/main/assets/emoji/suggest_de.txt") }
        assertFailsWith<IllegalArgumentException> {
            LanguagePackCatalog.parse("release\tlanguage-packs-3\n".byteInputStream(), PackFlavor.EMOJI)
        }
    }

    @Test
    fun aStoreKeepsOnlyVerifiedFiles() {
        val root = kotlin.io.path.createTempDirectory("emojipacks").toFile()
        try {
            val store = LanguagePackStore(root, catalog)
            assertTrue(store.verifiedFiles().isEmpty())
            val f = catalog.pack("de")!!.files.first()
            File(root, f.localName).writeBytes(File("src/main/assets/emoji/${f.localName}").readBytes())
            // without its pin note the file does not count
            assertTrue(store.verifiedFiles().isEmpty())
            File(root, f.localName + ModelStore.NOTE_SUFFIX).writeText(f.sha256)
            assertEquals(setOf(f.localName), store.verifiedFiles().keys)
        } finally {
            root.deleteRecursively()
        }
    }
}
