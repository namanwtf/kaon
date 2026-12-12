package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * "Fix missing apostrophes" measured off (exactly 0.1.24) and on (the default), "Pick its or it's by the sentence" off
 * (exactly 0.1.28) and on (the default) with the fix on, and "Fix it's/its-like pairs by the sentence" with "Light grammar
 * fixes" off (exactly 0.1.30) and on (the defaults), with the definitions of the auto-correct part
 * of Kaon Bench: every corpus (English, Hinglish, German, French) typed clean and at the three touch-noise levels, and the
 * simulated person of [HabitsBench] who leaves out 85 % of apostrophes, on the English layout and on the Hinglish layout
 * with English mixed in. Writes build/kaon-bench/apostrophes.md; docs/AUTOCORRECT.md quotes it. `./gradlew kaonBench` runs
 * the person only (a few seconds); the corpora sweep (about a quarter of an hour) runs only with KAON_APOSTROPHE_BENCH=1,
 * which also runs this test without the rest of the bench.
 */
class ApostropheBenchTest {
    private class Setting(val name: String, val fix: Boolean, val twins: Boolean, val pairs: Boolean, val grammar: Boolean)

    private companion object {
        const val V0128 = "on, its by sentence off (0.1.28)"
        const val V0130 = "on, pairs and grammar off (0.1.30)"
        val SETTINGS = listOf(
            Setting("off (0.1.24)", fix = false, twins = false, pairs = false, grammar = false),
            Setting(V0128, fix = true, twins = false, pairs = false, grammar = false),
            Setting(V0130, fix = true, twins = true, pairs = false, grammar = false),
            Setting("on", fix = true, twins = true, pairs = true, grammar = true),
        )
    }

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
            val results = HashMap<String, List<Typist.Correction>>()
            // off is 0.1.24 (none), "0.1.28" the fix alone, "0.1.30" with its by the sentence, on all (the defaults)
            for (st in SETTINGS) {
                val name = st.name
                val typist = Typist(
                    dictionaries, PredictionTestSupport.tempDir(), fixApostrophes = st.fix, twinsBySentence = st.twins,
                    pairsBySentence = st.pairs, lightGrammar = st.grammar,
                )
                val runs = ArrayList<Typist.Correction>()
                runs += typist.correct(c, null, 0)
                for ((li, level) in TouchModel.LEVELS.withIndex()) runs += typist.correct(c, level, 20261207L + 7919L * li + c.id.hashCode())
                results[name] = runs
                md.append("| ${c.id} | $name | ")
                md.append(runs.joinToString(" | ") { "%.2f / %.2f".format(it.falseCorrection, it.werAfter) }).append(" |\n")
            }
            val off = results.getValue("off (0.1.24)")
            val v0128 = results.getValue(V0128)
            val v0130 = results.getValue(V0130)
            val on = results.getValue("on")
            for (i in off.indices) {
                if (on[i].broken > v0130[i].broken) problems += "${c.id} run $i: ${on[i].broken} false corrections, ${v0130[i].broken} in 0.1.30"
                if (on[i].committedWrong > v0130[i].committedWrong) problems += "${c.id} run $i: ${on[i].committedWrong} wrong words, ${v0130[i].committedWrong} in 0.1.30"
                if (on[i].broken > off[i].broken) problems += "${c.id} run $i: ${on[i].broken} false corrections, ${off[i].broken} off"
                if (on[i].committedWrong > off[i].committedWrong) problems += "${c.id} run $i: ${on[i].committedWrong} wrong words, ${off[i].committedWrong} off"
                if (on[i].broken > v0128[i].broken) problems += "${c.id} run $i: ${on[i].broken} false corrections, ${v0128[i].broken} in 0.1.28"
                if (on[i].committedWrong > v0128[i].committedWrong) problems += "${c.id} run $i: ${on[i].committedWrong} wrong words, ${v0128[i].committedWrong} in 0.1.28"
            }
        }

        md.append("\nThe person who leaves out apostrophes (habits_eval_en.txt, n1 touch noise):\n\n")
        md.append("| keyboard | setting | committed WER | apostrophe left out, right | false corrections |\n|---|---|---|---|---|\n")
        val text = HabitsBench.text("habits_eval_en.txt")
        for ((name, layouts) in listOf("English" to listOf("en_qwerty"), "Hinglish + English" to listOf("hi_latn_qwerty", "en_qwerty"))) {
            val r = HashMap<String, HabitsBench.Result>()
            for (st in SETTINGS) {
                val setting = st.name
                val locale = if (layouts[0] == "en_qwerty") "en-US" else "hi-Latn-IN"
                val x = HabitsBench(
                    dictionaries, shorthand = true, corrections = true, fixApostrophes = st.fix, twinsBySentence = st.twins,
                    pairsBySentence = st.pairs, lightGrammar = st.grammar, layout = layouts[0], enabled = layouts, locale = locale,
                ).run(text)
                r[setting] = x
                md.append("| $name | $setting | %.2f %% | %.1f %% (%d of %d) | %.2f %% (%d of %d) |\n".format(
                    x.wer, x.apostropheRate, x.apostrophesRight, x.apostrophesLeftOut, x.falseRate, x.falseCorrections, x.typedRight,
                ))
            }
            val off = r.getValue("off (0.1.24)")
            val v0128 = r.getValue(V0128)
            val v0130 = r.getValue(V0130)
            val on = r.getValue("on")
            if (on.apostrophesRight < v0130.apostrophesRight) problems += "$name: fewer apostrophes put back than 0.1.30"
            if (on.wrong > v0130.wrong) problems += "$name: more wrong words than 0.1.30 (${on.wrong} vs ${v0130.wrong})"
            if (on.falseCorrections > v0130.falseCorrections) problems += "$name: more false corrections than 0.1.30 (${on.falseCorrections} vs ${v0130.falseCorrections})"
            if (on.apostrophesRight < off.apostrophesRight) problems += "$name: fewer apostrophes put back"
            if (on.wrong > off.wrong) problems += "$name: more wrong words (${on.wrong} vs ${off.wrong})"
            if (on.apostrophesRight < v0128.apostrophesRight) problems += "$name: fewer apostrophes put back than 0.1.28"
            if (on.wrong > v0128.wrong) problems += "$name: more wrong words than 0.1.28 (${on.wrong} vs ${v0128.wrong})"
        }
        println(md)
        val out = File(System.getProperty("kaon.benchOut") ?: File(File("..").canonicalFile, "build/kaon-bench").path).also { it.mkdirs() }
        File(out, "apostrophes.md").writeText(md.toString())
        assertTrue(problems.isEmpty(), "fixing apostrophes made something worse:\n" + problems.joinToString("\n"))
    }
}
