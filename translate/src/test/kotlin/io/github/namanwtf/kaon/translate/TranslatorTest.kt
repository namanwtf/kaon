package io.github.namanwtf.kaon.translate

import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Test

class TranslatorTest {
    private val root: File = Files.createTempDirectory("kaon-translate").toFile()
    private val store = ModelStore(File(root, "translate"), FakeModels.CATALOG)
    private val engine = FakeEngine(store)

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun installAll() = FakeModels.WORDS.keys.forEach { FakeModels.install(store, it) }

    @Test
    fun translatesWithTheTinyFakeModelAndKeepsTheSurroundingWhiteSpace() {
        installAll()
        val t = Translator(engine, store)
        val r = assertIs<Translator.Result.Done>(t.translate("  hello friend\n", "en", "hi"))
        assertEquals("  नमस्ते दोस्त\n", r.text)
        assertEquals(listOf(Direction("en", "hi")), engine.routes.single())
    }

    @Test
    fun twoLanguagesOtherThanEnglishGoThroughEnglish() {
        installAll()
        val r = assertIs<Translator.Result.Done>(Translator(engine, store).translate("नमस्ते दोस्त", "hi", "es"))
        assertEquals("hola amigo", r.text)
        assertEquals(listOf(Direction("hi", "en"), Direction("en", "es")), engine.routes.single())
    }

    @Test
    fun emptyTooLongAndMissingModelsNeverReachTheEngine() {
        val t = Translator(engine, store)
        assertEquals(Translator.Result.Empty, t.translate(" \n ", "en", "hi"))
        assertEquals(Translator.Result.NotInstalled, t.translate("hello", "en", "hi"))
        installAll()
        assertEquals(Translator.Result.TooLong, t.translate("a".repeat(Translator.MAX_CHARS + 1), "en", "hi"))
        assertIs<Translator.Result.Done>(t.translate("a".repeat(Translator.MAX_CHARS), "en", "hi"))
        assertEquals(1, engine.calls)
    }

    @Test
    fun hinglishThatGrowsPastTheEnginesLimitInDevanagariIsTooLongNotAFailure() {
        installAll()
        // under 2000 characters of Latin Hindi, each one-letter word written as three Devanagari characters (9 bytes in UTF-8)
        val latin = "k ".repeat(Translator.MAX_CHARS / 2).trimEnd()
        assertTrue(latin.length <= Translator.MAX_CHARS)
        val t = Translator(engine, store) { w -> if (w == "k") "क्ष" else null }
        assertEquals(Translator.Result.TooLong, t.translate(latin, "hi", "en"))
        assertEquals(0, engine.calls, "never sent to the engine")
        // a shorter one that stays within the limit is translated
        val short = "k ".repeat(Translator.MAX_CHARS / 4).trimEnd()
        assertTrue(Hinglish.toDevanagari(short) { "क्ष" }.toByteArray(Charsets.UTF_8).size <= Translator.MAX_ENGINE_BYTES)
        assertIs<Translator.Result.Done>(t.translate(short, "hi", "en"))
    }

    @Test
    fun anEngineFailureIsAResultNotACrash() {
        installAll()
        engine.failWith = "damaged"
        assertEquals(Translator.Result.Failed("damaged"), Translator(engine, store).translate("hello", "en", "hi"))
    }

    @Test
    fun hinglishIsWrittenInDevanagariBeforeItIsTranslated() {
        installAll()
        val table = mapOf("kal" to "कल", "milte" to "मिलते", "hain" to "हैं", "namaste" to "नमस्ते")
        val t = Translator(engine, store) { table[it] }
        val r = assertIs<Translator.Result.Done>(t.translate("Kal milte hain", "hi", "en"))
        assertEquals("tomorrow meet we", r.text)
        // Devanagari is left as it is, and English source text is never transliterated
        assertEquals("hello", (t.translate("नमस्ते", "hi", "en") as Translator.Result.Done).text)
        assertEquals("नमस्ते", (t.translate("hello", "en", "hi") as Translator.Result.Done).text)
    }

    @Test
    fun hinglishDetectionAndWordByWordReplacement() {
        assertTrue(Hinglish.isLatinHindi("kya haal hai?"))
        assertTrue(!Hinglish.isLatinHindi("क्या haal"))
        assertTrue(!Hinglish.isLatinHindi("123 ?"))
        assertEquals("कल, 5 बजे!", Hinglish.toDevanagari("Kal, 5 baje!") { mapOf("kal" to "कल", "baje" to "बजे")[it] })
        assertEquals("कल xyz", Hinglish.toDevanagari("kal xyz") { if (it == "kal") "कल" else null })
    }

    @Test
    fun closingFreesTheModelsAndTheyOpenAgainWhenNeeded() {
        installAll()
        val t = Translator(engine, store)
        t.translate("hello", "en", "hi")
        engine.close()
        assertEquals(1, engine.closed)
        assertIs<Translator.Result.Done>(t.translate("hello", "en", "hi"))
        assertEquals(2, engine.opened)
    }

    @Test
    fun theEngineConfigNamesTheFilesAndFirefoxsDecodingChoices() {
        val yaml = EngineConfig.yaml(File("/data/m \"x\".bin"), File("/data/v.spm"), File("/data/l.bin"))
        assertTrue(yaml.contains("models:\n  - \"/data/m \\\"x\\\".bin\""), yaml)
        assertTrue(yaml.contains("vocabs:\n  - \"/data/v.spm\"\n  - \"/data/v.spm\""), yaml)
        assertTrue(yaml.contains("shortlist:\n  - \"/data/l.bin\"\n  - false"), yaml)
        for (k in listOf("beam-size: 1", "gemm-precision: int8shiftAlphaAll", "skip-cost: true", "quiet: true", "workspace: 64")) {
            assertTrue(yaml.contains(k), k)
        }
    }
}
