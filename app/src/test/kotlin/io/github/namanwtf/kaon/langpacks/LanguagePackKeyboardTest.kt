package io.github.namanwtf.kaon.langpacks

import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.DictionarySource
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicSuggestionProvider
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.TransliteratingSuggestionProvider
import io.github.namanwtf.kaon.ime.TranslitTables
import io.github.namanwtf.kaon.keyboard.emoji.EmojiSource
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A language added after 0.1.30 without its pack (docs/MULTILANGUAGE.md, "Language packs"): its layout was switched on in 0.1.31
 * or 0.1.32, when its data was in the APK, or its pack was deleted. It types as a plain keyboard: its letters and nothing
 * else, no suggestion, no correction, a Latin-letters layout leaves the Latin letters as typed, and emoji names fall back to
 * English. Once the pack is on the phone the same keyboard reads it (after [TranslitTables.release], which a pack's arrival
 * triggers). The languages of 0.1.30 read the APK's files whether a pack is there or not, with the same suggestions.
 *
 * The APK is the shipped assets minus every file the catalog names (what app/build.gradle.kts leaves out); the packs are files
 * in a temporary folder, as `no_backup/langpacks/` holds them.
 */
class LanguagePackKeyboardTest {
    private val catalog = File("src/main/assets/" + LanguagePackCatalog.ASSET).inputStream().use { LanguagePackCatalog.parse(it) }
    private val packFiles = catalog.packs.flatMap { it.files }.map { it.path.substringAfter("app/src/main/assets/") }.toSet()
    private val folder: File = Files.createTempDirectory("langpacks").toFile()
    private var packs: Map<String, File> = emptyMap()

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    /** The APK's assets: the repository's, without the packs' files. */
    private fun apk(path: String): InputStream? = File("src/main/assets/$path").takeIf { it.isFile && path !in packFiles }?.inputStream()

    private val apkDictionaries = object : DictionarySource by PredictionTestSupport.source {
        override fun has(language: String) = "dicts/$language.kdic" !in packFiles && PredictionTestSupport.source.has(language)
        override fun open(language: String): InputStream = apk("dicts/$language.kdic") ?: throw java.io.IOException(language)
    }

    private fun source() = PackDictionarySource(apkDictionaries) { packs }

    private fun tables() = TranslitTables(
        openRules = { apk("translit/$it.rules") ?: packs["$it.rules"]?.inputStream() },
        open = { apk("translit/$it.tsv") ?: packs["$it.tsv"]?.inputStream() },
    )

    /** Puts the pack [id] where a download puts it, and returns the files the keyboard then finds. */
    private fun install(id: String): Map<String, File> {
        val store = LanguagePackStore(folder, catalog)
        for (f in catalog.pack(id)!!.files) {
            File("../" + f.path).copyTo(File(folder, f.localName), overwrite = true)
            File(folder, f.localName + ".sha256").writeText(f.sha256)
        }
        assertTrue(store.installed(id))
        return store.verifiedFiles()
    }

    private fun request(typed: String, layout: String) = SuggestionRequest(typed, emptyList(), layout, "bn-IN", 3, false, true)

    @Test
    fun withoutItsPackANewLanguageTypesAsAPlainKeyboard() {
        val dicts = KdicDictionaries(source())
        assertFalse(dicts.isAvailable("bn_inscript"))
        assertFalse(dicts.isAvailable("hr_qwertz"))
        assertTrue(dicts.isAvailable("en_qwerty") && dicts.isAvailable("hi_inscript") && dicts.isAvailable("de_qwertz"))

        val store = PredictionTestSupport.store()
        val kdic = KdicSuggestionProvider(dicts, store)
        kdic.onEnabledLanguages(listOf("en_qwerty", "bn_inscript"))
        kdic.onInputStarted("bn_inscript", false)
        // only what was typed: no word of a dictionary, nothing that a space would change
        val r = kdic.suggest(request("আম", "bn_inscript"))
        assertTrue(r.all { it.text == "আম" } && r.none { it.autoCorrect }, "$r")

        // the Latin-letters layout: no table, no rules, so a space writes nothing in Bengali script
        val tables = tables()
        assertFalse(tables.isAvailable("bn"))
        assertNull(tables.get("bn"))
        val translit = TransliteratingSuggestionProvider(KdicSuggestionProvider(dicts, store), store, tables)
        translit.onInputStarted("bn_translit_qwerty", incognito = false)
        val t = translit.suggest(request("aami", "bn_translit_qwerty"))
        assertTrue(t.none { it.autoCorrect }, "$t")
        assertEquals(Candidate("aami", CandidateKind.TYPED), t.first())
        translit.release()

        // emoji names: the pack's file is not there, so the language's names are not offered (search stays in English)
        val emoji = PackEmojiSource(object : EmojiSource {
            override fun has(file: String) = apk("emoji/$file") != null
            override fun open(file: String) = apk("emoji/$file")
        }) { packs }
        assertFalse(emoji.has("names_bn.txt"))
        assertNull(emoji.open("names_bn.txt"))
    }

    /**
     * The next-word table of a pack (`<lang>.kdp`, language-packs-2): read with its dictionary while "Next-word suggestions in
     * downloaded languages" is on; off, or without the file (a pack of language-packs-1), the dictionary is exactly the one
     * 0.1.33 read: no word pair, no sentence starter. The languages of the APK never read a pairs file.
     */
    @Test
    fun aPacksNextWordTableIsReadOnlyWhileItsSwitchIsOn() {
        packs = install("vi")
        assertTrue("vi.kdp" in packs)
        var on = true
        val dicts = KdicDictionaries(PackDictionarySource(apkDictionaries, pairs = { on }) { packs })
        val withTable = assertNotNull(dicts.get("vi_qwerty"))
        assertTrue(withTable.hasBigrams)
        assertTrue(withTable.sentenceStarters().isNotEmpty())
        on = false
        val without = assertNotNull(KdicDictionaries(PackDictionarySource(apkDictionaries, pairs = { on }) { packs }).get("vi_qwerty"))
        val asIn0133 = io.github.namanwtf.kaon.prediction.KdicDictionary.read(File(folder, "vi.kdic").readBytes())
        assertFalse(without.hasBigrams)
        assertTrue(without.sentenceStarters().isEmpty())
        assertEquals(asIn0133.words().toList(), without.words().toList())
        for (w in listOf("tôi", "của", "người")) assertEquals(asIn0133.frequency(w), without.frequency(w), w)
        // without the file (a pack downloaded from language-packs-1), the same
        on = true
        val noFile = KdicDictionaries(PackDictionarySource(apkDictionaries, pairs = { on }) { packs - "vi.kdp" }).get("vi_qwerty")
        assertFalse(assertNotNull(noFile).hasBigrams)
        // a damaged file is left out: the dictionary reads as without it
        val bad = File(folder, "bad.kdp").apply { writeBytes(File(folder, "vi.kdp").readBytes().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }) }
        val damaged = KdicDictionaries(PackDictionarySource(apkDictionaries, pairs = { on }) { packs + ("vi.kdp" to bad) }).get("vi_qwerty")
        assertFalse(assertNotNull(damaged).hasBigrams)
        // English comes from the APK, with its own pairs, whatever the switch
        assertTrue(assertNotNull(dicts.get("en_qwerty")).hasBigrams)
    }

    @Test
    fun oncePackArrivesTheSameKeyboardReadsIt() {
        val tables = tables()
        assertFalse(tables.isAvailable("bn"))
        assertTrue(tables.rules("bn")("kaonx").isEmpty())
        packs = install("bn")
        assertEquals(setOf("bn.kdic", "bn.kdp", "bn.tsv", "bn.rules", "names_bn.txt"), packs.keys)
        // what a pack's arrival does (LanguagePacks.changed, KaonPrediction lets its tables go): the files are looked for again
        tables.release()
        assertTrue(tables.isAvailable("bn"))
        assertNotNull(tables.get("bn"))
        assertTrue(tables.rules("bn")("kaonx").isNotEmpty())

        val dicts = KdicDictionaries(source())
        assertTrue(dicts.isAvailable("bn_inscript"))
        val store = PredictionTestSupport.store()
        val translit = TransliteratingSuggestionProvider(KdicSuggestionProvider(dicts, store), store, tables)
        translit.onInputStarted("bn_translit_qwerty", incognito = false)
        assertEquals("আমি", translit.suggest(request("aami", "bn_translit_qwerty")).single { it.autoCorrect }.text)
        translit.release()

        // a shared dictionary: Croatian's pack brings sh.kdic, the dictionary of Bosnian and Serbian in Latin letters too
        packs = install("hr")
        assertTrue(KdicDictionaries(source()).isAvailable("hr_qwertz") && KdicDictionaries(source()).isAvailable("bs_qwertz"))
    }

    @Test
    fun theLanguagesOf0_1_30AreReadFromTheApkWithOrWithoutPacks() {
        val typed = listOf("th", "helo", "becau", "tommorow")
        fun suggestions(): List<List<Candidate>> {
            val k = KdicSuggestionProvider(KdicDictionaries(source()), PredictionTestSupport.store())
            k.onEnabledLanguages(listOf("en_qwerty", "de_qwertz", "hi_inscript"))
            k.onInputStarted("en_qwerty", false)
            return typed.map { k.suggest(PredictionTestSupport.request(it)) }
        }
        val without = suggestions()
        assertTrue(without.all { it.size > 1 }, "$without")
        packs = install("bn") + install("hr")
        assertEquals(without, suggestions())
        // the dictionaries of 0.1.30 are opened from the APK, never from a pack folder
        for (lang in listOf("en", "de", "hi", "hi-latn", "ru")) {
            assertTrue(apkDictionaries.has(lang), lang)
            assertTrue("$lang.kdic" !in packs, lang)
        }
    }
}
