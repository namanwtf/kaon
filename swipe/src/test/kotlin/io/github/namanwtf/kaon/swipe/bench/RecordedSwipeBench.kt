package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLexicon
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeRecord
import io.github.namanwtf.kaon.swipe.SwipeRecords
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test

/**
 * Replays a file of swipes recorded on a phone ("Record my swipes to improve swipe typing", docs/GESTURES.md, "Recorded
 * swipes") through the swipe decoder of this checkout: each stroke on the letter keys it was drawn on, with the bundled model
 * and the bundled dictionary of the record's language, against the word the user kept. Reports top-1 and top-3, how often the
 * phone itself had the word first (the words the record says it offered), by category, and the decode time.
 *
 * No sentence context: the file holds no text around the words. Records of a language without a bundled dictionary (a
 * downloaded pack) are counted and skipped. Run by hand: KAON_SWIPE_RECORDED=/path/to/kaon-swipes.jsonl (or through
 * tools/bench/replay_swipes.py); output to stdout and KAON_SWIPE_RECORDED_OUT if set. The file is never read otherwise and
 * never committed.
 */
class RecordedSwipeBench {

    private val dicts = listOf("../app/src/main/assets/dicts", "app/src/main/assets/dicts").map(::File).first { it.isDirectory }

    private class Tally {
        var n = 0
        var top1 = 0
        var top3 = 0
        var phone1 = 0

        fun add(r1: Boolean, r3: Boolean, p1: Boolean) {
            n++
            if (r1) top1++
            if (r3) top3++
            if (p1) phone1++
        }

        fun row(name: String) =
            "| $name | $n | ${pct(top1)} | ${pct(top3)} | ${pct(phone1)} |"

        private fun pct(k: Int) = if (n == 0) "-" else "%.1f %%".format(100.0 * k / n)
    }

    @Test
    fun replay() {
        val path = System.getenv("KAON_SWIPE_RECORDED")
        assumeTrue("run by hand with KAON_SWIPE_RECORDED=<exported file>", !path.isNullOrBlank())
        val file = File(path!!)
        require(file.isFile) { "no file at $path" }
        val lines = file.readLines()
        require(lines.isNotEmpty() && SwipeRecords.isHeader(lines.first())) { "not a file of recorded swipes (no header line)" }
        val records = ArrayList<SwipeRecord>()
        var bad = 0
        for (l in lines.drop(1)) {
            if (l.isBlank()) continue
            val r = SwipeRecords.decode(l)
            if (r == null) bad++ else records += r
        }

        val engine = SwipeEngine.withBundledModel()
        val dictionaries = HashMap<String, KdicDictionary?>()
        val lexicons = HashMap<String, SwipeLexicon>()
        val tallies = LinkedHashMap<String, Tally>()
        fun tally(name: String) = tallies.getOrPut(name) { Tally() }
        val missedExamples = ArrayList<String>()
        val times = ArrayList<Double>()
        var noDictionary = 0
        val report = StringBuilder("# Recorded swipes replayed\n\n")
        try {
            report.appendLine("file: ${records.size} swipes" + (if (bad > 0) ", $bad lines not read" else "") +
                "; model: " + (if (engine.usesNeuralModel) "bundled" else "none (${engine.neuralFailure})"))
            for (r in records) {
                val dict = dictionaries.getOrPut(r.language) {
                    File(dicts, "${r.language}.kdic").takeIf { it.isFile }?.let { KdicDictionary.read(it.readBytes()) }
                }
                if (dict == null) {
                    noDictionary++
                    continue
                }
                val layout = r.layout()
                val lex = lexicons.getOrPut(r.language + "|" + String(layout.letters)) {
                    val list = ArrayList<Pair<String, Int>>()
                    dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) list += display to f }
                    list.sortByDescending { it.second }
                    SwipeLexiconBuilder.build(layout.letters, list)
                }
                val t0 = System.nanoTime()
                val cands = engine.decode(r.xs, r.ys, r.ts, r.xs.size, layout, lex)
                times += (System.nanoTime() - t0) / 1e6
                val want = SwipeContextPrior.key(r.word)
                val keys = cands.map { SwipeContextPrior.key(it.surface) }
                val r1 = keys.firstOrNull() == want
                val r3 = want in keys.take(3)
                val p1 = r.offered.firstOrNull()?.let { SwipeContextPrior.key(it) } == want
                val letters = r.word.count { it.isLetter() }
                tally("all").add(r1, r3, p1)
                tally("language ${r.language}").add(r1, r3, p1)
                tally("layout ${r.layoutId}").add(r1, r3, p1)
                tally(when {
                    letters <= 2 -> "1-2 letters"
                    letters <= 4 -> "3-4 letters"
                    letters <= 6 -> "5-6 letters"
                    else -> "7+ letters"
                }).add(r1, r3, p1)
                if (r.word.zipWithNext().any { (a, b) -> a == b && a.isLetter() }) tally("double letter").add(r1, r3, p1)
                if ('\'' in r.word || '’' in r.word) tally("apostrophe").add(r1, r3, p1)
                if (r.word.firstOrNull()?.isUpperCase() == true) tally("capitalised").add(r1, r3, p1)
                if (!lex.contains(want)) tally("not in the dictionary").add(r1, r3, p1)
                if (!p1) tally("phone had another word first (fixed by the user)").add(r1, r3, p1)
                val ms = r.ts.last() - r.ts.first()
                if (letters > 0 && ms.toDouble() / letters < 120) tally("fast (< 120 ms a letter)").add(r1, r3, p1)
                if (!r1 && missedExamples.size < 40) missedExamples += "${r.word}: ${keys.take(3).joinToString(", ")}"
            }
        } finally {
            engine.close()
        }
        report.appendLine()
        report.appendLine("| set | swipes | top-1 | top-3 | phone's first word |")
        report.appendLine("|---|---|---|---|---|")
        for ((name, t) in tallies) report.appendLine(t.row(name))
        if (noDictionary > 0) report.appendLine("\n$noDictionary swipes skipped: no bundled dictionary for their language")
        if (times.isNotEmpty()) {
            times.sort()
            report.appendLine("\ndecode time: median %.2f ms, p95 %.2f ms".format(times[times.size / 2], times[(times.size * 95 / 100).coerceAtMost(times.size - 1)]))
        }
        if (missedExamples.isNotEmpty()) {
            report.appendLine("\nmissed (word kept: decoder's first three):")
            for (m in missedExamples) report.appendLine("- $m")
        }
        println(report)
        System.getenv("KAON_SWIPE_RECORDED_OUT")?.takeIf { it.isNotBlank() }?.let { File(it).writeText(report.toString()) }
    }
}
