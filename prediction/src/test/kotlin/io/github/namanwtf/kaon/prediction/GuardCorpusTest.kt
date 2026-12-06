package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Measures auto-correct on `guards_en.tsv`, a corpus of typos that should be fixed and of correct words that must not be
 * touched (short words, slang, names, brands, capitals, contractions), with the shipped English dictionary and a QWERTY
 * layout. [PredictionConfig.slipGuards] switches the 0.1.6 guards off, which gives the behaviour of 0.1.5, so the table
 * below is a before/after on the same rows, and the assertions say the guards did not make correction worse.
 */
class GuardCorpusTest {
    private class Row(val typed: String, val expected: String, val category: String, val previous: String?, val starts: Boolean)

    private fun rows(): List<Row> =
        javaClass.getResourceAsStream("/guards_en.tsv")!!.bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { l ->
                val f = l.split('\t')
                Row(f[0], if (f[1] == "=") f[0] else f[1], f[2], f.getOrNull(3)?.ifEmpty { null }, f.getOrNull(4) == "1")
            }

    /** Per category: how many rows, how many got exactly the expected result, how many were changed into something else. */
    class Result(val n: Int, val right: Int, val wrong: Int, val missed: Int, val recapitalised: Int, val wrongExamples: List<String>)

    private fun run(engine: PredictionEngine, rows: List<Row>): Map<String, Result> {
        val out = sortedMapOf<String, Result>()
        for ((cat, group) in rows.groupBy { it.category }) {
            var right = 0
            var wrong = 0
            var missed = 0
            var recap = 0
            val examples = ArrayList<String>()
            for (r in group) {
                val auto = engine.predict(r.typed, r.previous, 3, r.starts).autoCorrect?.text
                val result = auto ?: r.typed
                when {
                    result == r.expected -> right++
                    auto == null -> {
                        missed++
                        if (System.getProperty("kaon.debug").orEmpty().isNotEmpty()) println("MISS ${r.typed} -> ${r.expected}: ${engine.predict(r.typed, r.previous, 3, r.starts).suggestions.map { it.text }}")
                    }
                    auto.equals(r.typed, ignoreCase = true) -> recap++ // "spotify" -> "Spotify": the dictionary's spelling, intended
                    else -> {
                        wrong++
                        examples += "${r.typed}->$auto"
                    }
                }
            }
            out[cat] = Result(group.size, right, wrong, missed, recap, examples)
        }
        return out
    }

    private fun table(title: String, res: Map<String, Result>): String {
        val sb = StringBuilder(title).append('\n')
        for ((c, r) in res) {
            sb.append("  %-3s n=%3d  as expected %3d  changed wrongly %3d  not corrected %3d  only re-capitalised %3d".format(c, r.n, r.right, r.wrong, r.missed, r.recapitalised))
            if (r.wrongExamples.isNotEmpty()) sb.append("   wrong: ").append(r.wrongExamples.take(14).joinToString(" "))
            sb.append('\n')
        }
        return sb.toString()
    }

    @Test fun guardsDoNotMakeCorrectionWorse() {
        val rows = rows()
        val before = run(TestDicts.engine("en", config = PredictionConfig(slipGuards = false)), rows)
        val after = run(TestDicts.engine("en"), rows)
        val sb = StringBuilder("Auto-correct corpus: ${rows.size} rows (guards_en.tsv), en.kdic, QWERTY\n")
        sb.append(table("without the 0.1.6 guards (= 0.1.5)", before))
        sb.append(table("with the guards (default)", after))
        val old = TestDicts.engine("en", config = PredictionConfig(slipGuards = false))
        val now = TestDicts.engine("en")
        sb.append("rows whose result differs (typed: 0.1.5 -> 0.1.6):\n")
        for (r in rows) {
            val a = old.predict(r.typed, r.previous, 3, r.starts).autoCorrect?.text ?: r.typed
            val b = now.predict(r.typed, r.previous, 3, r.starts).autoCorrect?.text ?: r.typed
            if (a != b) sb.append("  ${r.category} ${r.typed}: $a -> $b (expected ${r.expected})\n")
        }
        File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }.resolve("guard-corpus.txt").writeText(sb.toString())
        println(sb)

        fun sum(m: Map<String, Result>, cats: List<String>, f: (Result) -> Int) = cats.sumOf { c -> m[c]?.let(f) ?: 0 }
        val typos = listOf("TS", "TL", "CO")
        val protectedWords = listOf("VS", "VN", "UC", "CV")
        // the guards may only remove wrong changes and lose a very small share of the fixes
        assertTrue(sum(after, protectedWords) { it.wrong } <= sum(before, protectedWords) { it.wrong }, "more correct words changed")
        assertTrue(sum(after, typos) { it.wrong } <= sum(before, typos) { it.wrong }, "more wrong corrections")
        val fixedBefore = sum(before, typos) { it.right }
        val fixedAfter = sum(after, typos) { it.right }
        assertTrue(fixedAfter >= fixedBefore - 2, "fixes dropped from $fixedBefore to $fixedAfter")
    }
}
