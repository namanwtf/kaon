package io.github.namanwtf.kaon.prediction

import java.io.File
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Measures "Also das/dass, a/à and the like" ([ContextPairs.PAIRS_DE], [ContextPairs.PAIRS_FR]) on text written as it should be:
 * the repository's sample (`bench/pairs_de.txt`, `bench/pairs_fr.txt`: Common Voice, a tune and a test part), or with
 * KAON_PAIRS_CORPUS_DIR the full halves `tools/bench/make_pairs_sample.py --out` wrote (Common Voice and Universal
 * Dependencies). Each text is read as written and with its commas taken out (as chat is written: "ich glaube dass").
 *
 * For every word of a pair with a word right before it (spaces only between; not after a word joined to the one before it by
 * a hyphen, nor for a word in capitals or joined to more of a word, as the keyboard and the spell checker read it): the rule
 * asks for the word written (a right fix, had the other word been typed or swiped), for the other word (a wrong change) or
 * says nothing (a missed case). [SentenceCheck.checkPairs] must mark exactly the wrong ones. Prints a report (and writes it to
 * KAON_PAIRS_DE_FR_OUT if set); docs/AUTOCORRECT.md quotes it. The sample's test part must have no wrong change
 * ([sampleHasNoWrongChange]).
 */
class ContextPairsDeFrBench {

    private val res = File("src/test/resources/bench")

    private class Tally { var n = 0; var right = 0; var wrong = 0; val wrongs = ArrayList<String>() }

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

    /** Per pair word, what the rule says on [lines] of [language]; also checks [SentenceCheck.checkPairs] against it. */
    private fun tally(lines: List<String>, language: String): Map<String, Tally> {
        val out = LinkedHashMap<String, Tally>()
        for (p in ContextPairs.pairsFor(language)) { out[p.first] = Tally(); out[p.second] = Tally() }
        for (raw in lines) {
            val line = nfc(raw)
            val ws = ContextFixesBench.words(line)
            var wrongHere = 0
            for ((i, w) in ws.withIndex()) {
                val pair = ContextPairs.pairOf(w.text, language) ?: continue
                val word = ContextPairs.clean(w.text)
                if (i == 0 || !w.joined || w.text.any { it.isUpperCase() }) continue
                if (w.end < line.length && line[w.end].let { it == '-' || it == '\'' || it == '’' }) continue
                val p = ws[i - 1]
                if (p.start > 0 && line[p.start - 1].let { it == '-' || it == '\u2010' }) continue
                val t = out.getValue(word)
                t.n++
                val want = ContextPairs.wanted(w.text, p.text, language) ?: continue
                if (want == word) t.right++ else { t.wrong++; wrongHere++; t.wrongs += "${p.text} ${w.text} | ${line.take(140)}" }
                check(pair.other(word) != word)
            }
            assertEquals(wrongHere, SentenceCheck.checkPairs(line, ws, language).size, line)
        }
        return out
    }

    private fun part(file: File, part: String): List<String> = ContextFixesBench.part(file, part)

    private fun noCommas(lines: List<String>) = lines.map { it.replace(",", "") }

    private fun table(title: String, sets: List<Pair<String, List<String>>>, language: String, sb: StringBuilder) {
        val tallies = sets.map { (name, lines) -> name to tally(lines, language) }
        sb.appendLine("\n### $title\n")
        sb.appendLine("| word | " + tallies.joinToString(" | ") { "${it.first}: after a word / fixes / wrong / missed" } + " |")
        sb.appendLine("|---|" + tallies.joinToString("") { "---|" })
        for (w in tallies.first().second.keys) {
            sb.appendLine("| $w | " + tallies.joinToString(" | ") { (_, t) -> t.getValue(w).let { "${it.n} / ${it.right} / ${it.wrong} / ${it.n - it.right - it.wrong}" } } + " |")
        }
        for ((name, t) in tallies) for ((w, x) in t) for (s in x.wrongs) sb.appendLine("- $name, wrong for \"$w\": $s")
    }

    @Test
    fun report() {
        val sb = StringBuilder("# Pairs by the sentence in German and French\n")
        val dir = System.getenv("KAON_PAIRS_CORPUS_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
        for (lang in listOf("de", "fr")) {
            val sample = File(res, "pairs_$lang.txt")
            val sets = ArrayList<Pair<String, List<String>>>()
            if (dir != null) {
                val tune = File(dir, "${lang}_tune.txt").readLines().filter { it.isNotBlank() }
                val test = File(dir, "${lang}_test.txt").readLines().filter { it.isNotBlank() }
                sets += "tune" to tune
                sets += "tune, no commas" to noCommas(tune)
                sets += "test" to test
                sets += "test, no commas" to noCommas(test)
                table("$lang, full corpora (tune ${tune.size}, test ${test.size} sentences)", sets, lang, sb)
            } else {
                val tune = part(sample, "tune")
                val test = part(sample, "test")
                sets += "tune" to tune
                sets += "tune, no commas" to noCommas(tune)
                sets += "test" to test
                sets += "test, no commas" to noCommas(test)
                table("$lang, the repository's sample", sets, lang, sb)
            }
        }
        println(sb)
        System.getenv("KAON_PAIRS_DE_FR_OUT")?.let { File(it).writeText(sb.toString()) }
    }

    @Test
    fun sampleHasNoWrongChange() {
        for (lang in listOf("de", "fr")) {
            val test = part(File(res, "pairs_$lang.txt"), "test")
            for (lines in listOf(test, noCommas(test))) {
                val wrong = tally(lines, lang).flatMap { it.value.wrongs }
                assertEquals(emptyList(), wrong, lang)
            }
        }
    }
}
