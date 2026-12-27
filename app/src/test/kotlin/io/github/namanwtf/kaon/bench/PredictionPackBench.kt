package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.prediction.KdlmModel
import io.github.namanwtf.kaon.prediction.PredictionConfig
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.lang.management.ManagementFactory
import java.nio.channels.FileChannel
import java.util.zip.GZIPInputStream

/**
 * The "Better suggestions" downloads (docs/PREDICTION_PACKS.md) on Kaon Bench's text: next word top-1 / top-3, completion and
 * keystroke savings with each language's pack and without (a new install, as the rest of the bench), the bar's CPU time per key
 * (p50 / p95, after the first 500 questions) and what a model costs to open and in heap. The packs are read from
 * tools/dicts/predpacks/ and memory-mapped as the keyboard maps them.
 *
 *     ./gradlew :app:testDebugUnitTest --tests '*PredictionPackBench*' -Pkaon.benchPacks=run [-Pkaon.benchPacksSplit=tune]
 *         [-Pkaon.benchPacksLangs=en,de] [-Pkaon.benchPacksGrid=0.8/2.0/0.3,0.7/2.5/0.4] [-Pkaon.benchPacksDir=/path]
 *
 * Measuring only (skipped unless asked); writes build/kaon-bench/prediction-packs.tsv.
 */
class PredictionPackBench {
    private val root = File("..").canonicalFile
    // -Pkaon.benchPacksDir=/path: models built elsewhere (trying a new build before it is committed)
    private val packs = System.getProperty("kaon.benchPacksDir")?.takeIf { it.isNotBlank() }?.let(::File) ?: File(root, "tools/dicts/predpacks")
    private val m = LinkedHashMap<String, Double>()

    @Test fun bench() {
        assumeTrue("run with -Pkaon.benchPacks=run", System.getProperty("kaon.benchPacks") == "run")
        val split = System.getProperty("kaon.benchPacksSplit").orEmpty()
        val only = System.getProperty("kaon.benchPacksLangs").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        val corpora = when (split) {
            "tune" -> BenchText.tuneCorpora()
            else -> BenchText.corpora().filter { it.id != "hi-latn" } + BenchText.languageCorpora()
        }.filter { c -> File(packs, "${lang(c)}.kdlm.gz").isFile && (only.isEmpty() || lang(c) in only) }
        // -Pkaon.benchPacksGrid=0.8/2.0/0.3,0.7/2.0/0.3/0.6/1: the tunings of the model's mix tried (weight/bonus/slope, then
        // optionally the completions' weight and 1 or 0 to keep the built-in pair's bonus when larger or not; default as shipped)
        val grid = System.getProperty("kaon.benchPacksGrid").orEmpty().split(',').filter { it.isNotBlank() }.map { g ->
            val v = g.split('/').map(String::toFloat)
            g to PredictionConfig(
                modelWeight = v[0], modelBonus = v[1], modelSlope = v[2],
                modelCompletionWeight = v.getOrElse(3) { v[0] },
                modelKeepsPairBonus = v.getOrNull(4)?.let { it > 0f } ?: PredictionConfig().modelKeepsPairBonus,
            )
        }.ifEmpty { listOf("" to PredictionConfig()) }
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val models = HashMap<String, KdlmModel?>()
        for (c in corpora) {
            val l = lang(c)
            val model = models.getOrPut(l) { open(l) }
            val runs = listOf(Triple(false, "", PredictionConfig())) + grid.map { (g, cfg) -> Triple(true, g, cfg) }
            for ((with, g, cfg) in runs) {
                val t = Typist(dictionaries, PredictionTestSupport.tempDir(), config = cfg, models = { if (with && it == l) model else null })
                val key = "${c.id}.${if (with) "pack" else "none"}${if (g.isEmpty()) "" else "[$g]"}"
                t.suggestNanos.clear()
                t.suggestBytes.clear()
                t.timing = true
                val p = t.predict(c)
                t.timing = false
                val times = t.suggestNanos.drop(500).sorted()
                m["$key.suggest_us_p50"] = times[times.size / 2] / 1000.0
                m["$key.suggest_us_p95"] = times[(times.size * 95) / 100] / 1000.0
                val bytes = t.suggestBytes.drop(500)
                m["$key.suggest_alloc_kb_mean"] = bytes.average() / 1024.0
                m["$key.top1"] = pct(p.nextTop1, p.nextPositions)
                m["$key.top3"] = pct(p.nextTop3, p.nextPositions)
                for (k in 1..3) {
                    m["$key.k$k.top1"] = pct(p.completionTop1[k], p.completionPositions[k])
                    m["$key.k$k.top3"] = pct(p.completionTop3[k], p.completionPositions[k])
                }
                m["$key.ksr"] = t.savings(c).ksr
                // auto-correct with the same model (its ranking of the typed word's candidates counts the words before too)
                val clean = t.correct(c, null, 0)
                val noisy = t.correct(c, TouchModel.LEVELS.first { it.id == "n1" }, 20261207L + c.id.hashCode())
                m["$key.ac.clean.false_corr"] = clean.falseCorrection
                m["$key.ac.n1.wer_after"] = noisy.werAfter
                m["$key.ac.n1.false_corr"] = noisy.falseCorrection
                println("PACK-BENCH $key: top1 %.1f top3 %.1f k2 %.1f/%.1f ksr %.1f  ac clean-false %.2f n1 wer %.2f false %.2f  p50 %.0f p95 %.0f us  alloc %.1f KB/key".format(
                    m["$key.top1"], m["$key.top3"], m["$key.k2.top1"], m["$key.k2.top3"], m["$key.ksr"],
                    clean.falseCorrection, noisy.werAfter, noisy.falseCorrection,
                    m["$key.suggest_us_p50"], m["$key.suggest_us_p95"], m["$key.suggest_alloc_kb_mean"],
                ))
            }
        }
        val out = File(root, "build/kaon-bench").also { it.mkdirs() }
        File(out, "prediction-packs.tsv").writeText(m.entries.joinToString("") { "${it.key}\t${it.value}\n" })
    }

    private fun lang(c: BenchCorpus) = KdicDictionaries.languageOf(c.layoutId)

    /** The pack of [lang] unpacked to a temporary file and mapped, as the keyboard maps a downloaded one; its cost printed. */
    private fun open(lang: String): KdlmModel {
        val file = File.createTempFile("kdlm-$lang", ".kdlm").apply { deleteOnExit() }
        GZIPInputStream(File(packs, "$lang.kdlm.gz").inputStream()).use { input -> file.outputStream().use { input.copyTo(it) } }
        val rt = Runtime.getRuntime()
        System.gc()
        val heap0 = rt.totalMemory() - rt.freeMemory()
        val cpu = ManagementFactory.getThreadMXBean()
        val t0 = cpu.currentThreadCpuTime
        val model = RandomAccessFile(file, "r").use { raf -> KdlmModel.read(raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())) }
        val openMs = (cpu.currentThreadCpuTime - t0) / 1e6
        System.gc()
        val heapKb = (rt.totalMemory() - rt.freeMemory() - heap0) / 1024.0
        m["cost.$lang.open_ms"] = openMs
        m["cost.$lang.file_kb"] = file.length() / 1024.0
        m["cost.$lang.heap_kb"] = heapKb
        println("PACK-BENCH $lang: file %.0f KB, open (checks included) %.1f ms CPU, heap %.0f KB".format(file.length() / 1024.0, openMs, heapKb))
        return model
    }

    private fun pct(a: Int, b: Int) = 100.0 * a / b.coerceAtLeast(1)
}
