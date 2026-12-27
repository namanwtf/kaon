package io.github.namanwtf.kaon.translateengine

import io.github.namanwtf.kaon.translate.Direction
import io.github.namanwtf.kaon.translate.EnginePin
import io.github.namanwtf.kaon.translate.EngineStore
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.translate.Translator
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The real engine with a real model: the host build of libkaontranslate.so (tools/translate/build_host_engine.sh) and English
 * to Hindi (tools/translate/fetch_test_model.sh), laid out as the app keeps them. Skipped when either is missing (no native
 * toolchain, or the network blocked the model), unless -Pkaon.translateRequireReal=true (CI's translate job) makes that a
 * failure. Prints the first-translation and per-sentence latencies and the process's peak memory.
 *
 * The library is loaded the way the app loads its downloaded engine: copied into an [EngineStore] (`engine/` with its pin note),
 * then taken from [EngineStore.verifiedFile], which hashes it against the pin before [BergamotEngine] may load it. A changed byte
 * is refused there and never reaches System.load.
 */
class BergamotEngineTest {
    private val hostLib = File(System.getProperty("kaon.translateHostLib", ""))
    private val models = File(System.getProperty("kaon.translateTestModels", ""))
    private val required = System.getProperty("kaon.translateRequireReal") == "true"
    private val store = ModelStore(models)

    private fun ready(): Boolean {
        val ok = hostLib.isFile && store.installed(Direction("en", "hi"))
        if (required) assertTrue(ok, "the real-model test is required here: host library $hostLib, models in $models")
        assumeTrue("no host engine or no test model (see tools/translate/)", ok)
        return ok
    }

    /** The host library installed as the app installs the engine, with a pin of its own bytes (the phone's pins are per ABI). */
    private fun installedEngine(root: File): EngineStore {
        val sha = EngineStore.sha256(hostLib)!!
        val engineStore = EngineStore(root, EnginePin("x86_64", "libkaontranslate-x86_64.so", sha, hostLib.length()))
        engineStore.dir.mkdirs()
        hostLib.copyTo(engineStore.file!!, overwrite = true)
        File(engineStore.dir, engineStore.pin!!.name + ModelStore.NOTE_SUFFIX).writeText(sha)
        engineStore.file!!.setReadOnly()
        return engineStore
    }

    private val lib: File by lazy {
        val root = File(models.parentFile, "translate-test-engine").apply { deleteRecursively() }
        val engineStore = installedEngine(root)
        // a copy with one byte changed, under the same pin, is refused before anything loads it
        val tampered = installedEngine(File(models.parentFile, "translate-test-engine-tampered").apply { deleteRecursively() })
        tampered.file!!.setWritable(true)
        val bytes = tampered.file!!.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 1).toByte()
        tampered.file!!.writeBytes(bytes)
        assertTrue(tampered.installed(), "the cheap check (note and size) cannot see a changed byte")
        assertEquals(null, tampered.verifiedFile(), "a changed byte must be refused before loading")
        tampered.root.deleteRecursively()
        assertNotNull(engineStore.verifiedFile(), "the installed engine verifies against its pin")
    }

    @Test
    fun translatesEnglishToHindiOnTheRealEngineAndReportsItsCost() {
        ready()
        val engine = BergamotEngine(store, libraryPath = lib.absolutePath)
        assertTrue(engine.available())
        val translator = Translator(engine, store)
        val route = listOf(Direction("en", "hi"))

        val rssBefore = statusMb("VmRSS:")
        val t0 = System.nanoTime()
        val first = engine.translate("Hello, how are you?", route)
        val firstMs = (System.nanoTime() - t0) / 1e6
        assertTrue(first.any { it in 'ऀ'..'ॿ' }, "Devanagari comes back: $first")

        val sentences = listOf(
            "I will call you when I reach the office.",
            "Can you send me the photos from yesterday?",
            "The meeting has been moved to Thursday afternoon.",
            "Please don't forget to buy milk on your way home.",
            "We are going to the beach this weekend if the weather is good.",
            "My phone battery is almost dead, I will text you later.",
            "Thank you so much for your help with the project.",
            "The train was late again this morning.",
            "Let's have dinner together next week.",
            "I'm not feeling well today, so I will work from home.",
        )
        val times = sentences.map { s ->
            val t = System.nanoTime()
            val r = assertIs<Translator.Result.Done>(translator.translate(s, "en", "hi"))
            assertTrue(r.text.any { it in 'ऀ'..'ॿ' }, r.text)
            (System.nanoTime() - t) / 1e6
        }
        val paragraph = sentences.joinToString(" ")
        val tp = System.nanoTime()
        assertIs<Translator.Result.Done>(translator.translate(paragraph, "en", "hi"))
        val paragraphMs = (System.nanoTime() - tp) / 1e6
        val peakMb = statusMb("VmHWM:")
        val rssAfter = statusMb("VmRSS:")
        println(
            "Bergamot en-hi on this host: first translation (model load + one sentence) %.0f ms; one sentence per call: median %.1f ms, max %.1f ms; a paragraph of 10 sentences %.0f ms; resident memory %s MB before the model, %s MB after (the engine's share), process peak %s MB (JVM included)"
                .format(firstMs, times.sorted()[times.size / 2], times.max(), paragraphMs, rssBefore ?: "?", rssAfter ?: "?", peakMb ?: "?"),
        )
        // white space around the text is kept, nothing else is added
        val spaced = assertIs<Translator.Result.Done>(translator.translate("  Good morning\n", "en", "hi"))
        assertTrue(spaced.text.startsWith("  ") && spaced.text.endsWith("\n"))
        // the native side refuses more than 4 x 2000 + 8 bytes itself, whoever calls it (the Kotlin side refuses first)
        assertFailsWith<io.github.namanwtf.kaon.translate.TranslationException> { engine.translate("é".repeat(4005), route) }
        engine.close()
        assertEquals(emptySet(), engine.openDirections())
        // a phone short of memory runs the engine with a 32 MB workspace (TranslationModels.lowMemory): the paragraph still works
        val small = BergamotEngine(store, libraryPath = lib.absolutePath, workspaceMb = 32)
        val smallDone = assertIs<Translator.Result.Done>(Translator(small, store).translate(paragraph, "en", "hi"))
        assertTrue(smallDone.text.any { it in 'ऀ'..'ॿ' })
        small.close()
        // closed models open again on the next call
        assertTrue(engine.translate("Thank you", route).isNotBlank())
        engine.close()
    }

    /**
     * Japanese both ways (fetch_test_model.sh en-ja ja-en, in CI's translate job): Mozilla's English to Japanese model reads
     * English with one vocabulary and writes Japanese with another (srcvocab, trgvocab), which the engine is given separately;
     * Japanese has no space between sentences, which the translation must neither lose (into English) nor add (into Japanese);
     * Japanese to Hindi goes through English.
     */
    @Test
    fun translatesJapaneseBothWaysWithItsTwoVocabularies() {
        ready()
        val ok = store.installed(Direction("en", "ja")) && store.installed(Direction("ja", "en"))
        if (required) assertTrue(ok, "the Japanese test models are required here, in $models")
        assumeTrue("no Japanese test model", ok)
        val engine = BergamotEngine(store, libraryPath = lib.absolutePath)
        val translator = Translator(engine, store)
        fun japanese(s: String) = s.any { it in '\u3040'..'\u30ff' || it in '\u4e00'..'\u9fff' }
        val t0 = System.nanoTime()
        val ja = assertIs<Translator.Result.Done>(translator.translate("Good morning. Where is the station? Thank you!", "en", "ja")).text
        val firstMs = (System.nanoTime() - t0) / 1e6
        assertTrue(japanese(ja), ja)
        assertFalse(Regex("[。？！][ \u3000]").containsMatchIn(ja), "no space between Japanese sentences: $ja")
        val en = assertIs<Translator.Result.Done>(translator.translate("おはようございます。駅はどこですか？ありがとう！", "ja", "en")).text
        assertTrue(en.count { it == ' ' } >= 4 && !Regex("[.?!][A-Za-z]").containsMatchIn(en), "English sentences keep their spaces: $en")
        // both directions stay open (one Bergamot service for both, translate-engine-2): switching back loads nothing
        assertEquals(setOf(Direction("en", "ja"), Direction("ja", "en")), engine.openDirections())
        val tBack = System.nanoTime()
        assertTrue(japanese(assertIs<Translator.Result.Done>(translator.translate("Thank you.", "en", "ja")).text))
        val backMs = (System.nanoTime() - tBack) / 1e6
        val t1 = System.nanoTime()
        val hi = assertIs<Translator.Result.Done>(translator.translate("駅はどこですか？", "ja", "hi")).text
        val pivotMs = (System.nanoTime() - t1) / 1e6
        assertTrue(hi.any { it in 'ऀ'..'ॿ' }, "Japanese to Hindi through English: $hi")
        // the two models of the route are open together; the next translation through English loads nothing
        assertEquals(setOf(Direction("ja", "en"), Direction("en", "hi")), engine.openDirections())
        val t2 = System.nanoTime()
        assertTrue(assertIs<Translator.Result.Done>(translator.translate("ありがとう。", "ja", "hi")).text.any { it in 'ऀ'..'ॿ' })
        val pivotAgainMs = (System.nanoTime() - t2) / 1e6
        println("Bergamot en-ja on this host: first translation (model load + three sentences) %.0f ms -> %s; ja-en -> %s; back to en-ja, still open, %.0f ms; ja-hi through English %.0f ms (en-hi loaded) -> %s, again %.0f ms (nothing loaded)"
            .format(firstMs, ja, en, backMs, pivotMs, hi, pivotAgainMs))
        engine.close()
    }

    /**
     * How translate-engine-1 (kept on a phone from 0.1.37) is run: one model open at a time. A direct route works as it did, a
     * switch of direction closes the one model and opens the other, and a route through English runs its two models one after
     * the other instead of failing. Against the host build of whichever engine the sources make (the Kotlin side is the same).
     */
    @Test
    fun oneModelAtATimeIsHowTheOlderEngineRuns() {
        ready()
        val ok = store.installed(Direction("en", "ja")) && store.installed(Direction("ja", "en"))
        if (required) assertTrue(ok, "the Japanese test models are required here, in $models")
        assumeTrue("no Japanese test model", ok)
        val engine = BergamotEngine(store, libraryPath = lib.absolutePath, oneModelAtATime = true)
        val translator = Translator(engine, store)
        val hi = assertIs<Translator.Result.Done>(translator.translate("Where is the station?", "en", "hi")).text
        assertTrue(hi.any { it in 'ऀ'..'ॿ' }, hi)
        assertEquals(setOf(Direction("en", "hi")), engine.openDirections())
        val en = assertIs<Translator.Result.Done>(translator.translate("おはようございます。", "ja", "en")).text
        assertTrue(en.any { it in 'a'..'z' }, en)
        assertEquals(setOf(Direction("ja", "en")), engine.openDirections(), "the other direction was closed first")
        val t = System.nanoTime()
        val pivot = assertIs<Translator.Result.Done>(translator.translate("駅はどこですか？", "ja", "hi")).text
        val pivotMs = (System.nanoTime() - t) / 1e6
        assertTrue(pivot.any { it in 'ऀ'..'ॿ' }, "through English, one model after the other: $pivot")
        assertEquals(setOf(Direction("en", "hi")), engine.openDirections())
        println("one model at a time (translate-engine-1's way): ja-hi through English %.0f ms -> %s".format(pivotMs, pivot))
        engine.close()
    }

    @Test
    fun aCutShortModelNeverReachesTheEngine() {
        ready()
        val copy = File(models.parentFile, "translate-test-damaged").apply { deleteRecursively() }
        models.copyRecursively(copy)
        try {
            val damaged = ModelStore(copy)
            val m = File(copy, "en-hi").listFiles()!!.first { it.name.startsWith("model.") && !it.name.endsWith(".sha256") }
            // cut short: the pin note still says it is fine. The engine would crash on it (it reads the model without bounds
            // checks), so the store's size check must refuse it before the engine sees it.
            m.writeBytes(m.readBytes().copyOf(4096))
            assertFalse(damaged.installed(Direction("en", "hi")))
            val engine = BergamotEngine(damaged, libraryPath = lib.absolutePath)
            assertFailsWith<io.github.namanwtf.kaon.translate.TranslationException> {
                engine.translate("Hello", listOf(Direction("en", "hi")))
            }
            assertIs<Translator.Result.NotInstalled>(Translator(engine, damaged).translate("Hello", "en", "hi"))
            engine.close()
        } finally {
            copy.deleteRecursively()
        }
    }

    private fun statusMb(field: String): Long? = try {
        File("/proc/self/status").readLines().firstOrNull { it.startsWith(field) }
            ?.split(Regex("\\s+"))?.get(1)?.toLong()?.div(1024)
    } catch (_: Exception) {
        null
    }
}
