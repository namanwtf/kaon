package io.github.namanwtf.kaon.bench

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Runs with the ordinary unit tests and measures nothing, so it cannot be flaky: the committed results of Kaon Bench
 * (docs/benchmark/kaon-bench.json) must not be worse than the committed baseline (docs/benchmark/baseline.json) by more than
 * the margins of [BenchReport.HEADLINE], and docs/BENCHMARK.md must show those results. A change that makes a headline number
 * worse therefore cannot land with fresh results unless the baseline is moved on purpose (`-Pkaon.benchBaseline=update`, a
 * visible change to baseline.json in the review). The bench run itself (`./gradlew kaonBench`) makes the same check on the
 * numbers it has just measured.
 */
class BenchBaselineTest {
    private val docs = File("../docs").canonicalFile

    @Test fun committedResultsAreNotWorseThanTheBaseline() {
        val results = File(docs, "benchmark/kaon-bench.json")
        val baseline = File(docs, "benchmark/baseline.json")
        assertTrue(results.isFile && baseline.isFile, "docs/benchmark/kaon-bench.json and baseline.json are committed")
        val now = BenchReport.parse(results.readText())
        for (h in BenchReport.HEADLINE) assertTrue(h.id in now, "headline metric ${h.id} is in the results")
        val worse = BenchReport.regressions(BenchReport.parse(baseline.readText()), now)
        assertEquals(emptyList(), worse, "headline numbers worse than the baseline by more than their margin")
    }

    @Test fun theDocumentShowsTheCommittedResults() {
        val md = File(docs, "BENCHMARK.md").readText()
        assertTrue(BenchReport.BEGIN in md && BenchReport.END in md, "generated block markers")
        val meta = BenchReport.metaOf(File(docs, "benchmark/kaon-bench.json").readText())
        assertTrue("`${meta["git"]}`" in md && meta["date"]!! in md, "docs/BENCHMARK.md was generated from the committed JSON (${meta["git"]}, ${meta["date"]})")
        // and its headline cell agrees with the JSON
        val ksr = BenchReport.parse(File(docs, "benchmark/kaon-bench.json").readText())["ksr.en.kaon"]!!
        assertTrue("**%.1f %%**".format(java.util.Locale.ROOT, ksr) in md, "the keystroke savings in the document match the JSON")
    }

    @Test fun regressionsAreFound() {
        val base = mapOf("ksr.en.kaon" to 40.0, "ac.en.kaon.n1.wer_after" to 1.0)
        assertEquals(emptyList(), BenchReport.regressions(base, mapOf("ksr.en.kaon" to 39.5, "ac.en.kaon.n1.wer_after" to 1.4)))
        assertEquals(2, BenchReport.regressions(base, mapOf("ksr.en.kaon" to 38.5, "ac.en.kaon.n1.wer_after" to 1.6)).size)
        val json = BenchReport.json(mapOf("git" to "abc", "date" to "2026-01-01"), mapOf("x.y" to 1.25))
        assertEquals(mapOf("x.y" to 1.25), BenchReport.parse(json))
        assertEquals("abc", BenchReport.metaOf(json)["git"])
    }
}
