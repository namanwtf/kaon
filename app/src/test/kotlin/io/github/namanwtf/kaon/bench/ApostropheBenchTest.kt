package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * "Fix missing apostrophes" measured off (exactly 0.1.24) and on (the default), with the definitions of the auto-correct part
 * of Kaon Bench: every corpus (English, Hinglish, German, French) typed clean and at the three touch-noise levels, and the
 * simulated person of [HabitsBench] who leaves out 85 % of apostrophes, on the English layout and on the Hinglish layout
 * with English mixed in. Writes build/kaon-bench/apostrophes.md; docs/AUTOCORRECT.md quotes it. `./gradlew kaonBench` runs
 * the person only (a few seconds); the corpora sweep (about a quarter of an hour) runs only with KAON_APOSTROPHE_BENCH=1,
 * which also runs this test without the rest of the bench.
 */
class ApostropheBenchTest {
    @Test fun apostrophes() {
        val sweep = System.getenv("KAON_APOSTROPHE_BENCH") == "1"
        assumeTrue("run with ./gradlew kaonBench", System.getProperty("kaon.bench") == "run" || sweep)
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val md = StringBuilder()
        val problems = ArrayList<String>()

        md.append("Auto-correct on the bench corpora (false corrections / committed WER, %):\n\n")
        if (!sweep) md.append("(not measured in this run: KAON_APOSTROPHE_BENCH=1 measures it)\n")
        else md.append("| corpus | setting | clean | n1 | n2 | n3 |\n|---|---|---|---|---|---|\n")
        for (c in if (sweep) BenchText.corpora() else emptyList()) {
            val results = HashMap<Boolean, List<Typist.Correction>>()
            for (fix in listOf(false, true)) {
                val typist = Typist(dictionaries, PredictionTestSupport.tempDir(), fixApostrophes = fix)
                val runs = ArrayList<Typist.Correction>()
                runs += typist.correct(c, null, 0)
                for ((li, level) in TouchModel.LEVELS.withIndex()) runs += typist.correct(c, level, 20261207L + 7919L * li + c.id.hashCode())
                results[fix] = runs
                md.append("| ${c.id} | ${if (fix) "on" else "off (0.1.24)"} | ")
                md.append(runs.joinToString(" | ") { "%.2f / %.2f".format(it.falseCorrection, it.werAfter) }).append(" |\n")
            }
            val off = results.getValue(false)
            val on = results.getValue(true)
            for (i in off.indices) {
                if (on[i].broken > off[i].broken) problems += "${c.id} run $i: ${on[i].broken} false corrections, ${off[i].broken} off"
                if (on[i].committedWrong > off[i].committedWrong) problems += "${c.id} run $i: ${on[i].committedWrong} wrong words, ${off[i].committedWrong} off"
            }
        }

        md.append("\nThe person who leaves out apostrophes (habits_eval_en.txt, n1 touch noise):\n\n")
        md.append("| keyboard | setting | committed WER | apostrophe left out, right | false corrections |\n|---|---|---|---|---|\n")
        val text = HabitsBench.text("habits_eval_en.txt")
        for ((name, layouts) in listOf("English" to listOf("en_qwerty"), "Hinglish + English" to listOf("hi_latn_qwerty", "en_qwerty"))) {
            val r = HashMap<Boolean, HabitsBench.Result>()
            for (fix in listOf(false, true)) {
                val locale = if (layouts[0] == "en_qwerty") "en-US" else "hi-Latn-IN"
                val x = HabitsBench(dictionaries, shorthand = true, corrections = true, fixApostrophes = fix, layout = layouts[0], enabled = layouts, locale = locale).run(text)
                r[fix] = x
                md.append("| $name | ${if (fix) "on" else "off (0.1.24)"} | %.2f %% | %.1f %% (%d of %d) | %.2f %% (%d of %d) |\n".format(
                    x.wer, x.apostropheRate, x.apostrophesRight, x.apostrophesLeftOut, x.falseRate, x.falseCorrections, x.typedRight,
                ))
            }
            val off = r.getValue(false)
            val on = r.getValue(true)
            if (on.apostrophesRight < off.apostrophesRight) problems += "$name: fewer apostrophes put back"
            if (on.wrong > off.wrong) problems += "$name: more wrong words (${on.wrong} vs ${off.wrong})"
        }
        println(md)
        val out = File(System.getProperty("kaon.benchOut") ?: File(File("..").canonicalFile, "build/kaon-bench").path).also { it.mkdirs() }
        File(out, "apostrophes.md").writeText(md.toString())
        assertTrue(problems.isEmpty(), "fixing apostrophes made something worse:\n" + problems.joinToString("\n"))
    }
}
