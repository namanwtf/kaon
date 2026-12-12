package io.github.namanwtf.kaon.translateengine

import io.github.namanwtf.kaon.translate.Direction
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.translate.Translator
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The real engine with a real model: the host build of libkaontranslate.so (tools/translate/build_host_engine.sh) and English
 * to Hindi (tools/translate/fetch_test_model.sh), laid out as the app keeps them. Skipped when either is missing (no native
 * toolchain, or the network blocked the model), unless -Pkaon.translateRequireReal=true (CI's translate job) makes that a
 * failure. Prints the first-translation and per-sentence latencies and the process's peak memory.
 */
class BergamotEngineTest {
    private val lib = File(System.getProperty("kaon.translateHostLib", ""))
    private val models = File(System.getProperty("kaon.translateTestModels", ""))
    private val required = System.getProperty("kaon.translateRequireReal") == "true"
    private val store = ModelStore(models)

    private fun ready(): Boolean {
        val ok = lib.isFile && store.installed(Direction("en", "hi"))
        if (required) assertTrue(ok, "the real-model test is required here: host library $lib, models in $models")
        assumeTrue("no host engine or no test model (see tools/translate/)", ok)
        return ok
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
