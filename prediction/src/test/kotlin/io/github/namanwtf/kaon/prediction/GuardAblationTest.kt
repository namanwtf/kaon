package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Which part of the 0.1.6 guards does what, on the fix rows (typo table and the guard corpus' fix rows) and on the correctly
 * spelled words of the dictionary: the short-word guard alone, the new margins alone, and both. Written to
 * `guard-ablation.txt` in the report directory; the numbers in prediction.md come from here.
 */
class GuardAblationTest {
    private class Row(val typed: String, val expected: String, val previous: String?, val starts: Boolean)

    private fun fixRows(): List<Row> {
        fun lines(name: String) = javaClass.getResourceAsStream(name)!!.bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        val typos = lines("/typos_en.tsv").map { Row(it[0], it[1], it.getOrNull(3)?.ifEmpty { null }, false) }
        val guards = lines("/guards_en.tsv").filter { it[2] in setOf("TS", "TL", "CO") && it[1] != "=" && it[1] != it[0] }
            .map { Row(it[0], it[1], it.getOrNull(3)?.ifEmpty { null }, it.getOrNull(4) == "1") }
        return (typos + guards).distinctBy { it.typed to it.expected }
    }

    private class Score(val rows: Int, val right: Int, val wrong: Int)

    private fun score(e: PredictionEngine, rows: List<Row>): Score {
        var right = 0
        var wrong = 0
        for (r in rows) {
            val a = e.predict(r.typed, r.previous, 3, r.starts).autoCorrect?.text ?: continue
            if (a == r.expected) right++ else wrong++
        }
        return Score(rows.size, right, wrong)
    }

    @Test fun whichGuardDoesWhat() {
        val rows = fixRows()
        val short = rows.filter { it.typed.length <= 4 }
        val long = rows.filter { it.typed.length > 4 }
        val en = TestDicts.load("en")
        // correctly spelled words of up to 4 letters that are not very frequent: what the short-word guard is for
        val valid = en.words().filter { it.length in 2..4 && it.none { c -> c == '\'' } && en.frequency(it) / 32f in 2.0f..5.5f }.take(3000)
        val configs = linkedMapOf(
            "0.1.5 (no guards)" to PredictionConfig(slipGuards = false),
            "short-word guard only" to PredictionConfig(slipMargin = 1.0f, unlikelySlipMargin = 1.0f, contractionMargin = 1.0f),
            "margins only" to PredictionConfig(shortWordMaxLetters = 0),
            "both (Careful auto-correct)" to PredictionConfig(),
        )
        val sb = StringBuilder("Fix rows: ${rows.size} (${short.size} of up to 4 letters, ${long.size} longer); ${valid.size} correct short dictionary words\n")
        sb.append("%-30s %18s %18s %16s %s\n".format("", "short fixes right", "long fixes right", "wrong (all)", "valid short words rewritten"))
        val results = HashMap<String, IntArray>()
        for ((name, cfg) in configs) {
            val e = PredictionEngine(listOf(en), null, TestDicts.qwerty, cfg)
            val s = score(e, short)
            val l = score(e, long)
            val rewritten = valid.count { e.predict(it, null, 3).autoCorrect?.let { a -> !a.text.equals(it, ignoreCase = true) } == true }
            results[name] = intArrayOf(s.right, l.right, s.wrong + l.wrong, rewritten)
            sb.append("%-30s %12d/%-5d %12d/%-5d %16d %d\n".format(name, s.right, s.rows, l.right, l.rows, s.wrong + l.wrong, rewritten))
        }
        File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }.resolve("guard-ablation.txt").writeText(sb.toString())
        println(sb)
        val base = results["0.1.5 (no guards)"]!!
        val both = results["both (Careful auto-correct)"]!!
        assertTrue(both[1] >= base[1] - 2, "longer words lose fixes\n$sb")
        assertTrue(both[2] <= base[2], "more wrong corrections\n$sb")
    }
}
