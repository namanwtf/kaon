package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * What enabling a second language costs English typing, measured on the shipped dictionaries: how many of the corpus fixes
 * (the typo table and the fix rows of the guard corpus) are lost, and how many frequent words of the other language are still
 * rewritten into English (the thing the other-language rule is there to stop: English alone rewrites all of them; with the other language enabled the rule keeps a word of the other language unless English offers a word more frequent by more than 0.5 Zipf). Written to `other-languages.txt` in the build
 * directory.
 */
class OtherLanguageMeasureTest {
    private class Row(val typed: String, val expected: String, val previous: String?, val starts: Boolean)

    private fun fixRows(): List<Row> {
        fun lines(name: String) = javaClass.getResourceAsStream(name)!!.bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        val typos = lines("/typos_en.tsv").map { Row(it[0], it[1], it.getOrNull(3)?.ifEmpty { null }, false) }
        val guards = lines("/guards_en.tsv").filter { it[2] in setOf("TS", "TL", "CO") && it[1] != "=" && it[1] != it[0] }
            .map { Row(it[0], it[1], it.getOrNull(3)?.ifEmpty { null }, it.getOrNull(4) == "1") }
        return (typos + guards).distinctBy { it.typed to it.expected }
    }

    private val en = TestDicts.load("en")

    @Test fun otherLanguagesCostFewFixes() {
        val rows = fixRows()
        val base = PredictionEngine(listOf(en), null, TestDicts.qwerty)
        fun right(e: PredictionEngine, r: Row) = e.predict(r.typed, r.previous, 3, r.starts).autoCorrect?.text == r.expected
        val baseRight = rows.filter { right(base, it) }
        val sb = StringBuilder("Fix rows: ${rows.size}, fixed with English alone: ${baseRight.size}\n")
        sb.append("%-4s %10s %22s %22s %14s\n".format("lang", "fixes lost", "typos that are L words", "foreign words English rewrites", "still rewritten"))
        val langs = listOf("de", "es", "fr", "nl", "ca", "id", "ms", "fil", "pt", "sv", "it", "da", "nb", "pl", "tr")
        var worst = 0
        var worstShare = 0.0
        for (l in langs) {
            val other = TestDicts.load(l)
            val with = PredictionEngine(listOf(en), null, TestDicts.qwerty, PredictionConfig(), null, listOf(other))
            val lost = baseRight.filter { !right(with, it) }
            // the old rule: any word of the other language blocks the correction
            val foreign = other.words().filter { it.length in 3..7 && it.none { c -> c == '\'' } && !en.contains(it) && other.frequency(it) / 32f >= 4.5f }
                .filter { base.predict(it, null, 3).autoCorrect != null }
            val still = foreign.count { with.predict(it, null, 3).autoCorrect != null }
            val alsoWords = baseRight.count { other.contains(it.typed) }
            sb.append("%-4s %10d %22d %22d %14d   %s\n".format(l, lost.size, alsoWords, foreign.size, still, lost.take(8).joinToString(" ") { it.typed }))
            worstShare = maxOf(worstShare, still.toDouble() / foreign.size)
            worst = maxOf(worst, lost.size)
        }
        File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }.resolve("other-languages.txt").writeText(sb.toString())
        println(sb)
        assertTrue(worst <= 2, "an extra language costs $worst fixes\n$sb")
        assertTrue(worstShare <= 0.3, "too many words of the other language are still rewritten: $worstShare\n$sb")
    }
}
