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
import io.github.namanwtf.kaon.prediction.TapPositions
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.InputStream

/**
 * The cost part of Kaon Bench (docs/BENCHMARK.md) on the emulator's Android runtime instead of a desktop JVM: the time to
 * read the English dictionary from the APK, and the CPU time of the suggestion bar's question on every key while a few
 * sentences are typed, through the keyboard's own provider. It asserts only that it ran; the numbers go to the log (tag
 * KaonBench) that the E2E workflow prints: one line for the questions as the letters alone ask them, and one for the same
 * questions with where each letter was tapped (spatial auto-correct, docs/AUTOCORRECT.md). An emulator on a CI machine is
 * not a phone either.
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
        val spatial = ArrayList<Long>()
        val taps = qwerty()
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
                        // the same question with each letter's tap: a little off the middle of its key, as a finger lands
                        taps.clearTaps()
                        for (j in 0 until k) {
                            val c = w[j]
                            taps.putTap(j, c, taps.bestKey(c, 0f, 0f), if (j % 2 == 0) 0.2f else -0.15f, 0.1f)
                        }
                        val t1 = Debug.threadCpuTimeNanos()
                        provider.suggest(SuggestionRequest(w.substring(0, k), previous, "en_qwerty", "en-US", 3, taps = if (k > 0) taps else null))
                        val dt1 = Debug.threadCpuTimeNanos() - t1
                        if (round > 0) spatial += dt1
                    }
                }
            }
        }
        provider.release()
        dir.deleteRecursively()
        times.sort()
        spatial.sort()
        val line = "KaonBench emulator: en.kdic load median %.1f ms; bar question per key CPU p50 %d us, p95 %d us (%d questions)".format(
            loads[2], times[times.size / 2] / 1000, times[(times.size * 95) / 100] / 1000, times.size,
        )
        Log.i("KaonBench", line)
        println(line)
        val spatialLine = "KaonBench emulator: with taps, bar question per key CPU p50 %d us, p95 %d us (%d questions)".format(
            spatial[spatial.size / 2] / 1000, spatial[(spatial.size * 95) / 100] / 1000, spatial.size,
        )
        Log.i("KaonBench", spatialLine)
        println(spatialLine)
        assertTrue(times.isNotEmpty())
    }

    /** The QWERTY letter keys, 100 x 150 px each without gaps (the shape is what counts, in key units). */
    private fun qwerty(): TapPositions {
        val t = TapPositions()
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val offsets = listOf(0.5f, 1.0f, 2.0f)
        for ((r, row) in rows.withIndex()) for ((i, c) in row.withIndex()) t.addKey(c, (offsets[r] + i) * 100f, (r + 0.5f) * 150f, 100f, 150f)
        return t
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
