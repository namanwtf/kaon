package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The typing-habits part of Kaon Bench ([HabitsBench]): the simulated person with both settings off (exactly 0.1.10) and on
 * (the defaults), on the tuning text and on the evaluation text. Writes build/kaon-bench/habits.md; docs/BENCHMARK.md
 * ("Typing habits") quotes the evaluation numbers. Runs with `./gradlew kaonBench` (or KAON_HABITS_BENCH=1 for this part only).
 */
class HabitsBenchTest {
    @Test fun habits() {
        assumeTrue("run with ./gradlew kaonBench", System.getProperty("kaon.bench") == "run" || System.getenv("KAON_HABITS_BENCH") == "1")
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val rows = ArrayList<String>()
        val results = LinkedHashMap<String, HabitsBench.Result>()
        for ((name, file) in listOf("tuning" to "habits_tune_en.txt", "evaluation" to "habits_eval_en.txt")) {
            val text = HabitsBench.text(file)
            for ((label, on) in listOf("0.1.10 (both settings off)" to false, "now (defaults: both on)" to true)) {
                val r = HabitsBench(dictionaries, shorthand = on, corrections = on).run(text)
                results["$name.$on"] = r
                rows += "| $name | $label | %.1f %% | %.1f %% (%d of %d) | %.1f %% (%d of %d) | %.1f %% (%d of %d) | %.1f %% (%d of %d) | %.2f %% (%d of %d) |".format(
                    r.wer, r.shorthandRate, r.shorthandChanged, r.shorthandTyped, r.typoLearnedRate, r.typoAfterTwoFixesRight, r.typoAfterTwoFixes,
                    r.typoAllRate, r.typoAllRight, r.typoAll, r.apostropheRate, r.apostrophesRight, r.apostrophesLeftOut,
                    r.falseRate, r.falseCorrections, r.typedRight,
                )
            }
        }
        val md = buildString {
            append("| text | Kaon | committed WER | shorthand changed | personal typo right after two fixes | personal typo right, all | apostrophe left out, right | false corrections |\n")
            append("|---|---|---|---|---|---|---|---|\n")
            rows.forEach { append(it).append('\n') }
        }
        println(md)
        val out = File(System.getProperty("kaon.benchOut") ?: File(File("..").canonicalFile, "build/kaon-bench").path).also { it.mkdirs() }
        File(out, "habits.md").writeText(md)
        val before = results.getValue("evaluation.false")
        val after = results.getValue("evaluation.true")
        assertTrue(after.wer <= before.wer, "the committed word error rate is not worse")
        assertTrue(after.falseCorrections <= before.falseCorrections, "no more false corrections")
    }
}
