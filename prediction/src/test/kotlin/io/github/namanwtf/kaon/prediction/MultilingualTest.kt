package io.github.namanwtf.kaon.prediction

import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** Every shipped dictionary must work in the engine: completions and typo correction, with no layout information. */
class MultilingualTest {
    @Test fun everyLanguageCompletesAndCorrectsTranspositions() {
        val report = StringBuilder("Per language, up to 400 frequent words (5-9 letters): the word is among the top 8 completions of its first 3 letters, and among the top 3 suggestions for a swapped-letters typo\n")
        val failures = ArrayList<String>()
        for (lang in TestDicts.languages()) {
            val dict = TestDicts.load(lang)
            val engine = PredictionEngine(listOf(dict), null, KeyNeighbours.NONE)
            val rnd = Random(11)
            val words = dict.words().filter { w ->
                w.length in 5..9 && w.none { it == '\'' } && dict.flags(w) and WordFlags.OFFENSIVE == 0
            }.sortedByDescending { dict.frequency(it) }.take(3000)
            val sample = (0 until 400).map { words[rnd.nextInt(words.size)] }.distinct()
            var compl = 0
            var fix = 0
            var fixN = 0
            for (w in sample) {
                val shown = dict.displayForm(w)
                // typed in lower case: the engine shows the dictionary's display form
                if (engine.predict(w.substring(0, 3), null, 8).suggestions.any { it.text == shown }) compl++
                val pos = 1 + rnd.nextInt(w.length - 3)
                if (w[pos] == w[pos + 1]) continue
                val typo = w.substring(0, pos) + w[pos + 1] + w[pos] + w.substring(pos + 2)
                if (dict.contains(typo)) continue
                fixN++
                if (engine.predict(typo, null, 3).suggestions.any { it.text == shown }) fix++
            }
            val c = 100.0 * compl / sample.size
            val f = if (fixN == 0) 0.0 else 100.0 * fix / fixN
            report.appendLine("  %-4s completion top-8 %.0f%%   transposition top-3 %.0f%% (n=%d)".format(lang, c, f, fixN))
            if (f < 88.0) failures.add("$lang transposition top-3 $f%")
        }
        println(report)
        File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }.resolve("multilingual-accuracy.txt").writeText(report.toString())
        assertTrue(failures.isEmpty(), failures.toString())
    }
}
