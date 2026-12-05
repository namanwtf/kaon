/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.random.Random

/**
 * Synthetic accuracy benchmark for the swipe engine (neural encoder and geometric fallback).
 *
 * Two seeded draws of 3000 words each from the 50k-word English test list (wordfreq-derived,
 * `en_wordfreq_50k.tsv`), restricted to key paths of at least 3 letters: one usage-weighted
 * (probability proportional to 1 / frequency rank, like running text) and one proportional to
 * the raw 0..255 frequency value (mostly rarer words). Each word is swiped once by
 * [SyntheticSwipes] on a QWERTY layout with the golden fixture's geometry scaled to 1080 x 480 px,
 * then decoded against the full test lexicon. A decode counts as correct when the exact surface
 * form is in the top-k.
 *
 * The traces are synthetic, so these numbers are NOT human swipe accuracy. The asserted floors
 * sit a few points below the measured values so that regressions fail the test; the full report
 * goes to `build/reports/swipe-accuracy.md`.
 */
class SwipeAccuracyBenchmarkTest {

    private val samples = 3000
    internal val seed = 20261205L

    internal val layout: SwipeLayout by lazy {
        val g = SwipeTestData.goldenLayout
        SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f)
    }

    internal class Sample(val word: String, val trace: SyntheticSwipes.Trace)

    /** How test words are drawn from the dictionary. */
    internal enum class Weighting(val label: String) {
        /** Probability proportional to 1/rank of the dictionary frequency (Zipf: like running text). */
        ZIPF("usage-weighted (1/frequency rank)"),

        /** Probability proportional to the raw 0..255 frequency value (mostly the long tail). */
        RAW("proportional to raw 0..255 frequency"),
    }

    internal fun sampleWords(count: Int, weighting: Weighting, seed: Long = this.seed): List<Sample> {
        val lex = SwipeTestData.enLexicon
        val entries = ArrayList<Triple<String, String, Int>>()
        lex.forEachWord { w, f ->
            val p = WordFolding.fold(w, lex::columnOf) ?: return@forEachWord
            if (p.length >= 3) entries.add(Triple(w, p, f))
        }
        // deterministic order: by frequency descending, then surface
        entries.sortWith(compareByDescending<Triple<String, String, Int>> { it.third }.thenBy { it.first })
        val cum = DoubleArray(entries.size)
        var total = 0.0
        for ((i, e) in entries.withIndex()) {
            total += when (weighting) {
                Weighting.ZIPF -> 1.0 / (i + 1)
                Weighting.RAW -> e.third.toDouble()
            }
            cum[i] = total
        }
        val rnd = Random(seed + weighting.ordinal)
        val gen = SyntheticSwipes(layout, seed + 10 + weighting.ordinal)
        val out = ArrayList<Sample>(count)
        while (out.size < count) {
            val r = rnd.nextDouble(total)
            var i = cum.binarySearch(r)
            if (i < 0) i = -i - 1
            i = minOf(i, entries.size - 1)
            val trace = gen.generate(entries[i].second) ?: continue
            out.add(Sample(entries[i].first, trace))
        }
        return out
    }

    internal class Result(val name: String, val top1: Double, val top3: Double, val top5: Double, val medianMs: Double, val p95Ms: Double)

    internal fun run(name: String, engine: SwipeEngine, data: List<Sample>): Result {
        val lex = SwipeTestData.enLexicon
        // warm up (JIT, ONNX session)
        for (s in data.take(30)) engine.decode(s.trace.xs, s.trace.ys, s.trace.ts, s.trace.size, layout, lex, 5)
        var h1 = 0
        var h3 = 0
        var h5 = 0
        val times = DoubleArray(data.size)
        for ((i, s) in data.withIndex()) {
            val t0 = System.nanoTime()
            val res = engine.decode(s.trace.xs, s.trace.ys, s.trace.ts, s.trace.size, layout, lex, 5)
            times[i] = (System.nanoTime() - t0) / 1e6
            val rank = res.indexOfFirst { it.surface == s.word }
            if (rank == 0) h1++
            if (rank in 0..2) h3++
            if (rank in 0..4) h5++
        }
        times.sort()
        val n = data.size.toDouble()
        return Result(name, h1 / n, h3 / n, h5 / n, times[times.size / 2], times[(times.size * 95) / 100])
    }

    @Test
    fun syntheticAccuracy() {
        if (System.getenv("KAON_SWIPE_TUNE") != null) {
            tuneGeometric()
            return
        }
        // "before" = the decoder as shipped before the ranking fix: original double-letter handling, no shape rescoring
        val neuralBefore = SwipeEngine(OnnxEmissionModel(SwipeTestData.modelBytes), neuralParams = SwipeScoringParams.tunedV2(), neuralShape = null)
        val geometricBefore = SwipeEngine(null, fallbackParams = SwipeScoringParams.geometric(), fallbackShape = null)
        val neuralEngine = SwipeEngine.withModel(SwipeTestData.modelBytes)
        val geometricEngine = SwipeEngine.geometricOnly()
        val tables = LinkedHashMap<Weighting, List<Result>>()
        for (w in Weighting.values()) {
            val data = sampleWords(samples, w)
            val neural = run("neural encoder (ONNX)", neuralEngine, data)
            assertTrue("neural model failed: ${neuralEngine.neuralFailure}", neuralEngine.usesNeuralModel)
            val neuralOld = run("neural encoder (ONNX), before ranking fix", neuralBefore, data)
            val geometric = run("geometric fallback", geometricEngine, data)
            val geometricOld = run("geometric fallback, before ranking fix", geometricBefore, data)
            tables[w] = listOf(neural, neuralOld, geometric, geometricOld)
            // the ranking fix must not cost overall accuracy (0.5 points of slack)
            for ((now, old) in listOf(neural to neuralOld, geometric to geometricOld)) {
                assertTrue("${now.name} top-1 ${now.top1} vs ${old.top1} (${w.label})", now.top1 >= old.top1 - 0.005)
                assertTrue("${now.name} top-3 ${now.top3} vs ${old.top3} (${w.label})", now.top3 >= old.top3 - 0.005)
                assertTrue("${now.name} top-5 ${now.top5} vs ${old.top5} (${w.label})", now.top5 >= old.top5 - 0.005)
            }
        }
        neuralEngine.close()
        neuralBefore.close()

        val report = buildReport(tables, SwipeTestData.enLexicon)
        println(report)
        val out = File("build/reports/swipe-accuracy.md")
        out.parentFile.mkdirs()
        out.writeText(report)

        val zipf = tables[Weighting.ZIPF]!!
        assertTrue("neural top-3 ${zipf[0].top3}", zipf[0].top3 > 0.93)
        assertTrue("geometric top-3 ${zipf[2].top3}", zipf[2].top3 > 0.75)
        assertTrue("neural top-3 on the long tail ${tables[Weighting.RAW]!![0].top3}", tables[Weighting.RAW]!![0].top3 > 0.85)
        // the budget is a few milliseconds per swipe on a desktop JVM (a phone is several times slower)
        assertTrue("neural median decode ${zipf[0].medianMs} ms", zipf[0].medianMs < 10.0)
    }

    private fun pct(v: Double) = String.format(Locale.ROOT, "%.1f%%", v * 100)
    private fun ms(v: Double) = String.format(Locale.ROOT, "%.2f", v)

    private fun buildReport(tables: Map<Weighting, List<Result>>, lex: SwipeLexicon): String = buildString {
        appendLine("# Swipe engine: synthetic accuracy benchmark")
        appendLine()
        appendLine("Generated by `SwipeAccuracyBenchmarkTest` (JVM unit test, ${System.getProperty("java.vm.name")} ${System.getProperty("java.version")}, ${System.getProperty("os.arch")}).")
        appendLine("These are synthetic traces, NOT human swipes (see below).")
        for ((w, results) in tables) {
            appendLine()
            appendLine("### $samples words, ${w.label}")
            appendLine()
            appendLine("| engine | top-1 | top-3 | top-5 | decode median (ms) | decode p95 (ms) |")
            appendLine("|---|---|---|---|---|---|")
            for (r in results) appendLine("| ${r.name} | ${pct(r.top1)} | ${pct(r.top3)} | ${pct(r.top5)} | ${ms(r.medianMs)} | ${ms(r.p95Ms)} |")
        }
        appendLine()
        appendLine("Method:")
        appendLine("- Words: $samples per table (seeded), key paths of 3+ letters, from the 50k-word English test list (wordfreq-derived frequencies on a 0..255 scale). Usage-weighted draws favour common words like running text does; raw-frequency draws are dominated by the rarer half of the list, whose words lose to more frequent neighbours by design of the frequency prior.")
        appendLine("- Lexicon: all ${lex.wordCount} words of that list (${lex.nodeCount} trie nodes, ~${String.format(Locale.ROOT, "%.1f", lex.approxMemoryBytes() / 1e6)} MB of trie arrays).")
        appendLine("- Layout: QWERTY with the key centres of the golden fixture, letter area 1080 x 480 px (keys 108 x 160 px).")
        appendLine("- \"before ranking fix\" rows: `SwipeScoringParams.tunedV2` (doubled letters need their own frame) and no shape rescoring; the unlabelled rows are the engine defaults (free doubled letters, shape rescoring of the best 12 candidates).")
        appendLine("- Traces: Catmull-Rom spline through the key centres, Gaussian landing noise sd 0.18 key width, corner cutting up to 25%, 6-14 key widths/s, partial minimum-jerk slow-down at keys, 0-60 ms dwell at both ends, 60-120 Hz sampling with jitter, 1 px tremor.")
        appendLine("- Correct = the exact surface form (case and apostrophes included) is among the top-k candidates.")
        appendLine("- Latency: wall time of `SwipeEngine.decode` (featurize + emissions + beam) on the JVM after warm-up, single thread.")
        appendLine()
        appendLine("Limits: the traces come from a simple motion model, not from people, so they are cleaner and more regular than real swipes and these numbers overstate real-world accuracy. They are useful to compare engine versions and parameters, not as a user-facing accuracy claim. For context only, CleverKeys' own claim for the same encoder (not measured by Kaon): 89.3% top-1 on a 2,400-swipe held-out English benchmark (CleverKeys README), with 89.31 / 93.79 / 94.50 % top-1/3/5 listed in its docs/specs/ctc-swipe-engine.md, using its own lexicon.")
    }

    /** Parameter sweep for the geometric fallback (run with KAON_SWIPE_TUNE=1). */
    private fun tuneGeometric() {
        val data = sampleWords(800, Weighting.ZIPF)
        val sb = StringBuilder()
        for (sigma in listOf(0.3)) for (blank in listOf(3.0)) for (corner in listOf(-3.0)) for (gamma in listOf(0.6, 0.9, 1.2)) for (gp in listOf(0.0, 0.25, 0.5)) for (bp in listOf(0.5, 0.9882, 1.5)) {
            val engine = SwipeEngine(
                null, GeometricEmissionModel(sigma = sigma, blankLogit = blank, cornerBlankLogit = corner),
                fallbackParams = SwipeScoringParams.geometric().copy(lambda = 3.0, gamma = gamma, gammaPrune = gp, betaPrune = bp),
            )
            val r = run("g=$gamma gp=$gp bp=$bp", engine, data)
            val line = "${r.name}: top1 ${pct(r.top1)} top3 ${pct(r.top3)} top5 ${pct(r.top5)} med ${ms(r.medianMs)}"
            println(line)
            sb.appendLine(line)
        }
        File("build/reports/swipe-tune.txt").apply { parentFile.mkdirs() }.writeText(sb.toString())
    }
}
