package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.prediction.PredictionConfig
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Next words as a person sees them who has typed before (docs/BENCHMARK.md, "Next words: what you typed before"): each
 * corpus is typed sentence after sentence by one provider, so what was typed in the sentences before is learned for the
 * ones after (as Kaon learns on a phone), next to the new install of the rest of the bench (a fresh provider per sentence).
 * Next word top-1 / top-3, completion after 1 and 2 letters, keystroke savings, for each tuning of [variants].
 *
 *     ./gradlew :app:testDebugUnitTest --tests '*NextWordBench*' -Pkaon.benchNext=run [-Pkaon.benchNextSplit=tune]
 *         [-Pkaon.benchNextLangs=en,de]
 *
 * Measuring only (skipped unless asked); writes build/kaon-bench/next-words.tsv.
 */
class NextWordBench {
    private val root = File("..").canonicalFile
    private val m = LinkedHashMap<String, Double>()

    /** A tuning to measure ([PredictionConfig]); add one next to the default to compare. */
    private class Variant(val name: String, val config: PredictionConfig = PredictionConfig())

    private val variants: List<Variant> = listOf(Variant("default"))

    @Test fun bench() {
        assumeTrue("run with -Pkaon.benchNext=run", System.getProperty("kaon.benchNext") == "run")
        val split = System.getProperty("kaon.benchNextSplit").orEmpty()
        val only = System.getProperty("kaon.benchNextLangs").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        val corpora = when (split) {
            "tune" -> BenchText.tuneCorpora()
            else -> BenchText.corpora() + BenchText.languageCorpora()
        }.filter { c -> only.isEmpty() || KdicDictionaries.languageOf(c.layoutId) in only }
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        for (c in corpora) {
            for (learn in listOf(false, true)) {
                for (v in variants) {
                    val key = "${c.id}.${if (learn) "learn" else "new"}.${v.name}"
                    fun typist() = Typist(dictionaries, PredictionTestSupport.tempDir(), config = v.config, learnAcross = learn)
                    val p = typist().predict(c)
                    m["$key.top1"] = pct(p.nextTop1, p.nextPositions)
                    m["$key.top3"] = pct(p.nextTop3, p.nextPositions)
                    m["$key.after.top3"] = pct(p.nextAfterWordTop3, p.nextAfterWordPositions)
                    for (k in 1..2) {
                        m["$key.k$k.top1"] = pct(p.completionTop1[k], p.completionPositions[k])
                        m["$key.k$k.top3"] = pct(p.completionTop3[k], p.completionPositions[k])
                    }
                    m["$key.repeat.offered"] = pct(p.repeatOffered, p.nextAfterWordPositions)
                    m["$key.repeat.wanted"] = pct(p.repeatWanted, p.nextAfterWordPositions)
                    m["$key.ksr"] = typist().savings(c).ksr
                    println("NEXT-BENCH $key: top1 %.2f top3 %.2f after %.2f k1 %.2f/%.2f k2 %.2f/%.2f ksr %.2f repeat %.2f (%.2f)".format(
                        m["$key.top1"], m["$key.top3"], m["$key.after.top3"], m["$key.k1.top1"], m["$key.k1.top3"],
                        m["$key.k2.top1"], m["$key.k2.top3"], m["$key.ksr"], m["$key.repeat.offered"], m["$key.repeat.wanted"],
                    ))
                }
            }
        }
        val out = File(root, "build/kaon-bench").also { it.mkdirs() }
        File(out, "next-words.tsv").writeText(m.entries.joinToString("") { "${it.key}\t${it.value}\n" })
    }

    private fun pct(a: Int, b: Int) = 100.0 * a / b.coerceAtLeast(1)
}
