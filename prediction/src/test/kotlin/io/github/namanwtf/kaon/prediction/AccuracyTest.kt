package io.github.namanwtf.kaon.prediction

import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Measures typo-correction accuracy on `typos_en.tsv`: 450+ hand-written realistic English typos (transpositions,
 * adjacent-key slips, doubled/missed/extra letters, common misspellings, missing apostrophes) with the expected
 * correction. The file is split in two halves: `dev` was used while tuning the weights, `test` was held out and only
 * looked at after the parameters were frozen. Both are reported; the assertions use the held-out half.
 *
 *  * top-1 / top-3: the expected word is the first / among the first three suggestions.
 *  * auto-correct: the replacement the engine would apply when the user types a space: right, wrong, or none.
 */
class AccuracyTest {
    private data class Row(val typo: String, val expected: String, val category: String, val prev: String?, val split: String)

    private fun rows(): List<Row> =
        javaClass.getResourceAsStream("/typos_en.tsv")!!.bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { l ->
                val f = l.split('\t')
                Row(f[0], f[1], f[2], f.getOrNull(3)?.ifEmpty { null }, f[4])
            }

    private class Stats {
        var n = 0; var top1 = 0; var top3 = 0; var autoRight = 0; var autoWrong = 0; var autoNone = 0
        fun pct(x: Int) = if (n == 0) "-" else "%.1f%%".format(100.0 * x / n)
        override fun toString() = "n=$n top1=${pct(top1)} top3=${pct(top3)} autoRight=${pct(autoRight)} autoWrong=${pct(autoWrong)} noAuto=${pct(autoNone)}"
    }

    private fun evaluate(rows: List<Row>, engine: PredictionEngine, failures: MutableList<String>? = null): Pair<Stats, Map<String, Stats>> {
        val all = Stats()
        val byCat = sortedMapOf<String, Stats>()
        for (r in rows) {
            val p = engine.predict(r.typo, r.prev, 3)
            val texts = p.suggestions.map { it.text }
            val s = byCat.getOrPut(r.category) { Stats() }
            for (st in listOf(all, s)) {
                st.n++
                if (texts.firstOrNull() == r.expected) st.top1++
                if (r.expected in texts) st.top3++
                val a = p.autoCorrect?.text
                when {
                    a == null -> st.autoNone++
                    a == r.expected -> st.autoRight++
                    else -> st.autoWrong++
                }
            }
            if (failures != null && texts.firstOrNull() != r.expected) {
                failures.add("${r.typo}${r.prev?.let { " (after $it)" } ?: ""} -> expected ${r.expected}, got $texts auto=${p.autoCorrect?.text}")
            }
        }
        return all to byCat
    }

    @Test fun typoCorrectionAccuracy() {
        val engine = TestDicts.engine("en")
        val which = System.getProperty("kaon.split").orEmpty()
        val all = rows()
        val sb = StringBuilder()
        sb.appendLine("English typo table: ${all.size} typos (${all.count { it.split == "dev" }} dev, ${all.count { it.split == "test" }} held-out test)")
        var testStats: Stats? = null
        for (split in listOf("dev", "test")) {
            if (which.isNotEmpty() && which != split) continue
            val part = all.filter { it.split == split }
            val failures = ArrayList<String>()
            val (stats, cats) = evaluate(part, engine, if (split == "dev") failures else null)
            sb.appendLine("[$split] $stats")
            for ((c, s) in cats) sb.appendLine("   $c: $s")
            if (split == "dev") failures.forEach { sb.appendLine("   dev miss: $it") }
            if (split == "test") testStats = stats
        }
        val (allStats, _) = evaluate(all, engine)
        if (which.isEmpty()) sb.appendLine("[all] $allStats")
        println(sb)
        File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }.resolve("typo-accuracy.txt").writeText(sb.toString())
        val t = testStats ?: return
        assertTrue(t.top3 >= t.n * 0.90, "held-out top-3 too low: $t")
        assertTrue(t.top1 >= t.n * 0.78, "held-out top-1 too low: $t")
        assertTrue(t.autoWrong <= t.n * 0.04, "too many wrong auto-corrections: $t")
    }

    /** What happens to a correctly typed word when the user presses space. */
    private class Outcome(val word: String, val zipf: Float, val auto: String?) {
        /** The same word, only re-capitalised by the dictionary ("i" -> "I", "london" -> "London"): intended. */
        val recapitalised get() = auto != null && auto != word && auto.lowercase() == word
        /** Turned into a different word: a false positive. */
        val replaced get() = auto != null && auto != word && !recapitalised
        val weight get() = Math.pow(10.0, zipf.toDouble())
    }

    private fun outcomes(engine: PredictionEngine, words: List<String>, en: KdicDictionary): List<Outcome> =
        words.parallelStream().map { w -> Outcome(w, en.frequency(w) / 32f, engine.predict(w, null, 3).autoCorrect?.text) }.toList()

    private fun rate(n: Int, of: Int) = if (of == 0) 0.0 else 100.0 * n / of

    private class FalsePositiveReport(
        val all: Int, val replaced: Int, val recapitalised: Int, val weightedPercent: Double,
        val rare: Int, val rareReplaced: Int, val top: Int, val topReplaced: Int, val examples: List<String>,
    ) {
        val rareRate get() = if (rare == 0) 0.0 else 100.0 * rareReplaced / rare
    }

    private fun report(os: List<Outcome>, protectZipf: Float): FalsePositiveReport {
        val replaced = os.filter { it.replaced }
        val total = os.sumOf { it.weight }
        val rare = os.filter { it.zipf < protectZipf }
        val top = os.sortedByDescending { it.zipf }.take(8000)
        return FalsePositiveReport(
            os.size, replaced.size, os.count { it.recapitalised }, 100.0 * replaced.sumOf { it.weight } / total,
            rare.size, rare.count { it.replaced }, top.size, top.count { it.replaced },
            replaced.sortedByDescending { it.weight }.take(12).map { "${it.word}->${it.auto}" },
        )
    }

    /**
     * How often a CORRECT word is changed when the user presses space, measured on every non-offensive word of the
     * English dictionary typed exactly as spelled (the comparison is against the typed string, so a capitalisation
     * rewrite counts as a change; it is reported separately because "london" -> "London" is intended), and on a list of
     * valid words that the dictionary does not contain. Also shows how the rare-word margin trades this against typo accuracy.
     */
    @Test fun correctlyTypedWordsAreNotAutoCorrected() {
        val en = TestDicts.load("en")
        val words = en.words().filter { en.flags(it) and WordFlags.OFFENSIVE == 0 }
        val sb = StringBuilder()
        val typoRows = rows()

        fun typoLine(engine: PredictionEngine): String {
            val (s, _) = evaluate(typoRows, engine)
            return "typo table (n=${s.n}): top1=${s.pct(s.top1)} top3=${s.pct(s.top3)} autoRight=${s.pct(s.autoRight)} autoWrong=${s.pct(s.autoWrong)}"
        }

        val config = PredictionConfig()
        val engine = TestDicts.engine("en", config = config)
        val r = report(outcomes(engine, words, en), config.validWordProtectZipf)
        sb.appendLine("Correctly typed words changed by auto-correct (typed string compared with the replacement), en.kdic, ${r.all} non-offensive words:")
        sb.appendLine("  every word:                  ${r.replaced} replaced by another word (%.3f%% of words); %d more only re-capitalised (intended)".format(rate(r.replaced, r.all), r.recapitalised))
        sb.appendLine("  frequency-weighted tokens:   %.3f%% of all typed word occurrences would be replaced".format(r.weightedPercent))
        sb.appendLine("  rare words (zipf < %.1f):     %d of %d replaced (%.2f%%)".format(config.validWordProtectZipf, r.rareReplaced, r.rare, r.rareRate))
        sb.appendLine("  the %d most frequent words:  %d replaced".format(r.top, r.topReplaced))
        sb.appendLine("  most frequent victims: ${r.examples}")

        val oov = javaClass.getResourceAsStream("/oov_en.txt")!!.bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.filter { !en.contains(it) }
        val oovChanged = oov.mapNotNull { w -> engine.predict(w, null, 3).autoCorrect?.text?.takeIf { it != w }?.let { w to it } }
        sb.appendLine("  valid words missing from the dictionary: ${oovChanged.size} of ${oov.size} replaced (%.1f%%): %s".format(rate(oovChanged.size, oov.size), oovChanged.take(12).joinToString { "${it.first}->${it.second}" }))

        sb.appendLine("Lower rare-word margins (default ${config.rareValidMargin}; a rare valid word is replaced only by a word this many zipf points more frequent):")
        for (m in listOf(2.0f, 2.5f)) {
            val c = PredictionConfig(rareValidMargin = m)
            val e = TestDicts.engine("en", config = c)
            val rr = report(outcomes(e, words, en), c.validWordProtectZipf)
            val oc = oov.count { w -> e.predict(w, null, 3).autoCorrect?.text?.let { it != w } == true }
            sb.appendLine("  margin %.1f: weighted %.3f%%, rare words %.2f%% (%d), missing-from-dictionary %d/%d; %s".format(m, rr.weightedPercent, rr.rareRate, rr.rareReplaced, oc, oov.size, typoLine(e)))
        }
        println(sb)
        File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }.resolve("false-positives.txt").writeText(sb.toString())

        assertTrue(r.weightedPercent < 0.15, "frequency-weighted false-positive rate ${r.weightedPercent}% ${r.examples}")
        assertTrue(r.topReplaced <= 8000 * 0.001, "${r.topReplaced} of the ${r.top} most frequent words are replaced ${r.examples}")
        assertTrue(r.rareRate < 3.0, "rare-word false-positive rate ${r.rareRate}%")
    }

    @Test fun syntheticTyposOnFrequentWords() {
        // A broader, automatically generated sanity check (NOT the headline number): one random slip per word.
        val engine = TestDicts.engine("en")
        val en = TestDicts.load("en")
        val words = en.words().filter { it.length in 5..10 && it.all { c -> c in 'a'..'z' } && en.flags(it) and WordFlags.OFFENSIVE == 0 }
            .sortedByDescending { en.frequency(it) }.take(3000)
        val rnd = Random(42)
        val rowsKb = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        fun neighbourChars(c: Char): List<Char> = TestDicts.qwerty.of(c).toList()
        val kinds = listOf("adjacent", "transpose", "drop", "double", "insert")
        val stats = kinds.associateWith { Stats() }
        for (w in words) {
            val kind = kinds[rnd.nextInt(kinds.size)]
            val pos = 1 + rnd.nextInt(w.length - 2) // never the first letter
            val typo = when (kind) {
                "adjacent" -> neighbourChars(w[pos]).takeIf { it.isNotEmpty() }?.let { w.substring(0, pos) + it[rnd.nextInt(it.size)] + w.substring(pos + 1) }
                "transpose" -> if (w[pos] != w[pos + 1]) w.substring(0, pos) + w[pos + 1] + w[pos] + w.substring(pos + 2) else null
                "drop" -> w.removeRange(pos, pos + 1)
                "double" -> w.substring(0, pos + 1) + w[pos] + w.substring(pos + 1)
                else -> w.substring(0, pos) + rowsKb.joinToString("")[rnd.nextInt(26)] + w.substring(pos)
            } ?: continue
            if (typo == w || en.contains(typo)) continue // the typo happens to be another real word
            val st = stats.getValue(kind)
            val p = engine.predict(typo, null, 3)
            val texts = p.suggestions.map { it.text }
            st.n++
            if (texts.firstOrNull() == w) st.top1++
            if (w in texts) st.top3++
            when (p.autoCorrect?.text) { null -> st.autoNone++; w -> st.autoRight++; else -> st.autoWrong++ }
        }
        val sb = StringBuilder("Synthetic single-slip typos on the 3000 most frequent 5-10 letter words (not the first letter):\n")
        var n = 0; var top3 = 0; var top1 = 0
        for ((k, s) in stats) { sb.appendLine("   $k: $s"); n += s.n; top3 += s.top3; top1 += s.top1 }
        sb.appendLine("   all: n=$n top1=%.1f%% top3=%.1f%%".format(100.0 * top1 / n, 100.0 * top3 / n))
        println(sb)
        File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }.resolve("synthetic-accuracy.txt").writeText(sb.toString())
        assertTrue(top3 >= n * 0.85, "synthetic top-3 $top3/$n")
    }
}
