package io.github.namanwtf.kaon.langpacks

import io.github.namanwtf.kaon.ime.AddedLayouts
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.cjk.Cjk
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
        // a pack has the dictionary of its layouts and the emoji names of its language (Korean, Japanese and Chinese: no emoji
        // names, docs/CJK.md; Traditional Chinese: the Chinese dictionary and OpenCC's table)
        for (p in catalog.packs) {
            val dicts = p.files.filter { it.kind == PackFileKind.DICTIONARY }.map { it.localName }
            if (p.layouts.all { Cjk.isLayout(it) }) {
                assertEquals(if (p.id == "zh-hant") listOf("zh.kconv", "zh-hant.kconv") else dicts.take(1), dicts, p.id)
                assertEquals(1, dicts.size - (if (p.id == "zh-hant") 1 else 0), p.id)
                assertEquals(0, p.files.count { it.kind == PackFileKind.EMOJI }, p.id)
                continue
            }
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

    /**
     * A file a phone downloaded from language-packs-1 keeps its pin in every later release, so the pack still counts as there
     * after an update of Kaon (a newer release only adds files: the next-word tables, Malayalam's and Punjabi's Latin-letters
     * tables), and those it adds are optional for the layouts that already were.
     */
    @Test
    fun everyFileOfTheFirstReleaseKeepsItsPinAndWhatCameLaterIsOnlyAdded() {
        val first = File(repo, "tools/downloads/manifests/language-packs-1.tsv").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        assertTrue(first.size >= 50)
        for ((name, sha, bytes) in first) {
            val f = catalog.packs.flatMap { it.files }.firstOrNull { it.name == name }
            assertTrue(f != null, "$name is gone")
            assertEquals(sha, f.sha256, name)
            assertEquals(bytes.toLong(), f.bytes, name)
        }
        val firstNames = first.map { it[0] }.toSet()
        for (p in catalog.packs) for (f in p.files.filter { it.name !in firstNames }) {
            // only the Latin-letters layouts that came with them need the added tables (ml_ and pa_translit_qwerty), and the
            // languages that came later (Korean) their own files
            val needs = p.layouts.filter { l -> f in p.neededFor(l) }
            assertTrue(needs.all { it.endsWith("_translit_qwerty") || Cjk.isLayout(it) }, "${f.name} is needed by $needs")
        }
    }

    /**
     * Every file of the first release may come from there while the catalog's own release is not published (its `fallback`
     * line, docs/UPDATES.md "Language packs from the first release"), with the same pin; a file added later never does.
     */
    @Test
    fun everyFileOfTheFirstReleaseCanComeFromThereAndNothingElse() {
        val first = File(repo, "tools/downloads/manifests/language-packs-1.tsv").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.associateBy { it[0] }
        for (f in catalog.packs.flatMap { it.files }) {
            val old = first[f.name]
            if (old != null && old[1] == f.sha256 && old[2].toLong() == f.bytes) {
                assertEquals(LanguagePackCatalog.FIRST_RELEASE, catalog.fallbackFor(f), f.name)
            } else {
                assertEquals(null, catalog.fallbackFor(f), f.name)
            }
        }
        assertEquals(first.keys, catalog.fallbacks.keys)
        assertTrue(catalog.packs.flatMap { it.files }.filter { it.kind == PackFileKind.NEXT_WORDS }.none { catalog.fallbackFor(it) != null })
    }

    /**
     * Updating keeps what is on the phone (docs/UPDATES.md): every file of the last published releases whose pin changed since
     * (language-packs-3's Chinese dictionary, prediction-packs-1's English, German, French and Portuguese models) has an `older`
     * line naming exactly that release's file, so a phone that downloaded it keeps using it; no other file has one.
     */
    @Test
    fun everyFileWhosePinChangedSinceThePublishedReleaseKeepsItsOlderVersion() {
        for ((flavor, earlier) in listOf(PackFlavor.LANGUAGE to "language-packs-3", PackFlavor.PREDICTION to "prediction-packs-1")) {
            val c = File("src/main/assets/" + flavor.asset).inputStream().use { LanguagePackCatalog.parse(it, flavor) }
            val manifest = File(repo, "tools/downloads/manifests/$earlier.tsv").readLines()
                .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.associateBy { it[0] }
            val changed = c.packs.flatMap { it.files }.distinctBy { it.name }.filter { f ->
                val old = manifest[f.name]
                old != null && (old[1] != f.sha256 || old[2].toLong() != f.bytes)
            }.map { it.name }.toSet()
            assertTrue(changed.isNotEmpty(), "$earlier: nothing changed")
            for (f in c.packs.flatMap { it.files }) {
                val older = c.olderFor(f)
                if (f.name in changed) {
                    val o = older.singleOrNull { it.release == earlier }
                    assertTrue(o != null, "${f.name} has no older line for $earlier: $older")
                    assertEquals(manifest.getValue(f.name)[1], o.sha256, f.name)
                    assertEquals(manifest.getValue(f.name)[2].toLong(), o.bytes, f.name)
                    assertTrue(o.unpackedBytes > 0 && o.sha256 != f.sha256, f.name)
                } else {
                    assertEquals(emptyList(), older, f.name)
                }
            }
        }
        val packs = File("src/main/assets/" + PackFlavor.LANGUAGE.asset).inputStream().use { LanguagePackCatalog.parse(it) }
        assertEquals(setOf("zh.kconv.gz"), packs.olders.keys)
        val models = File("src/main/assets/" + PackFlavor.PREDICTION.asset).inputStream().use { LanguagePackCatalog.parse(it, PackFlavor.PREDICTION) }
        assertEquals(setOf("en.kdlm.gz", "de.kdlm.gz", "fr.kdlm.gz", "pt.kdlm.gz"), models.olders.keys)
    }

    /** An `older` line names an earlier version of a file the catalog pins, of another release; anything else is refused. */
    @Test
    fun aMalformedOlderLineIsRefused() {
        val pin = "a".repeat(64)
        val other = "b".repeat(64)
        val base = "release\tlanguage-packs-4\nzh\tzh_pinyin\tdictionary\tzh.kconv.gz\t$pin\t10\t$pin\t20\tapp/src/main/assets/dicts/zh.kconv\n"
        fun parse(extra: String) = LanguagePackCatalog.parse((base + extra).byteInputStream())
        val ok = parse("older\tlanguage-packs-3\tzh.kconv.gz\t$other\t9\t19\n")
        val zh = ok.pack("zh")!!.files.single()
        assertEquals(listOf(LanguagePackCatalog.Older("language-packs-3", "zh.kconv.gz", other, 9, 19)), ok.olderFor(zh))
        for (bad in listOf(
            "older\tlanguage-packs-4\tzh.kconv.gz\t$other\t9\t19\n", // its own release
            "older\tlanguage-packs-3\tzh.kconv.gz\t$pin\t10\t20\n", // the pinned version
            "older\tlanguage-packs-3\tja.kconv.gz\t$other\t9\t19\n", // a file it does not pin
            "older\tlanguage-packs-3\tzh.kconv.gz\t$other\t9\n", // no unpacked size
            "older\tprediction-packs-1\tzh.kconv.gz\t$other\t9\t19\n", // another catalog's release
            "older\tlanguage-packs-3\tzh.kconv.gz\t$other\t9\t19\nolder\tlanguage-packs-3\tzh.kconv.gz\t$other\t9\t19\n",
        )) {
            assertTrue(runCatching { parse(bad) }.isFailure, bad)
        }
    }

    /** Every pack whose dictionary has a next-word table carries it (`<lang>.kdp`, from language-packs-2 on). */
    @Test
    fun everyPackCarriesTheNextWordTableOfItsDictionary() {
        for (p in catalog.packs) {
            if (p.layouts.all { Cjk.isLayout(it) }) continue // no next-word table yet (docs/CJK.md, "Limits")
            val dict = p.files.single { it.kind == PackFileKind.DICTIONARY }.localName.removeSuffix(".kdic")
            assertEquals(listOf("$dict.kdp"), p.files.filter { it.kind == PackFileKind.NEXT_WORDS }.map { it.localName }, p.id)
        }
        assertTrue(catalog.release != LanguagePackCatalog.FIRST_RELEASE, "new pins need a new release: ${catalog.release}")
    }

    @Test
    fun theEngineCatalogPinsBothSixtyFourBitAbis() {
        assertEquals(setOf("arm64-v8a", "x86_64"), EngineCatalog.BUILT_IN.pins.map { it.abi }.toSet())
        for (p in EngineCatalog.BUILT_IN.pins) assertTrue(p.bytes in 4_000_000L..12_000_000L, "$p")
    }
}
