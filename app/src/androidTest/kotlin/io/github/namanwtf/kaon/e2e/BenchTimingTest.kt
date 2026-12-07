package io.github.namanwtf.kaon.e2e

import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.ime.DictionarySource
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicSuggestionProvider
import io.github.namanwtf.kaon.ime.SaveScheduler
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.prediction.KdicDictionary
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.InputStream

/**
 * The cost part of Kaon Bench (docs/BENCHMARK.md) on the emulator's Android runtime instead of a desktop JVM: the time to
 * read the English dictionary from the APK, and the CPU time of the suggestion bar's question on every key while a few
 * sentences are typed, through the keyboard's own provider. It asserts only that it ran; the numbers go to the log as one
 * line (tag KaonBench) that the E2E workflow prints. An emulator on a CI machine is not a phone either.
 */
@RunWith(AndroidJUnit4::class)
class BenchTimingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun suggestionCostOnTheDevice() {
        val assets = context.assets
        val source = object : DictionarySource {
            override fun has(language: String) = runCatching { assets.open("dicts/$language.kdic").close() }.isSuccess
            override fun open(language: String): InputStream = assets.open("dicts/$language.kdic")
        }
        // loading: read the asset and parse it, median of five
        val loads = (1..5).map {
            val t0 = System.nanoTime()
            KdicDictionary.read(source.open("en"))
            (System.nanoTime() - t0) / 1e6
        }.sorted()

        val dir = File(context.cacheDir, "bench-learned").apply { deleteRecursively(); mkdirs() }
        val none = object : SaveScheduler {
            override fun schedule(delayMs: Long, task: Runnable): Runnable = Runnable {}
            override fun run(task: Runnable) {}
            override fun shutdown() {}
        }
        val provider = KdicSuggestionProvider(KdicDictionaries(source), UserDictionaryStore(dir, none, 30_000L))
        val times = ArrayList<Long>()
        repeat(3) { round ->
            for (s in SENTENCES) {
                val words = s.split(' ')
                for ((i, w) in words.withIndex()) {
                    val previous = words.subList(maxOf(0, i - 2), i)
                    for (k in 0..w.length) {
                        val t0 = Debug.threadCpuTimeNanos()
                        provider.suggest(SuggestionRequest(w.substring(0, k), previous, "en_qwerty", "en-US", 3))
                        val dt = Debug.threadCpuTimeNanos() - t0
                        if (round > 0) times += dt // the first round warms the runtime
                    }
                }
            }
        }
        provider.release()
        dir.deleteRecursively()
        times.sort()
        val line = "KaonBench emulator: en.kdic load median %.1f ms; bar question per key CPU p50 %d us, p95 %d us (%d questions)".format(
            loads[2], times[times.size / 2] / 1000, times[(times.size * 95) / 100] / 1000, times.size,
        )
        Log.i("KaonBench", line)
        println(line)
        assertTrue(times.isNotEmpty())
    }

    private companion object {
        /** A few everyday sentences (written for Kaon, CC0), lower case, words separated by single spaces. */
        val SENTENCES = listOf(
            "i will be there in ten minutes",
            "can you send me the file when you get a chance",
            "thank you so much for the help yesterday",
            "we should leave a bit earlier tomorrow morning",
            "the meeting has been moved to thursday afternoon",
            "did you see the message i sent last night",
            "let me know if you need anything else",
            "i think the plan makes sense but the budget is low",
        )
    }
}
