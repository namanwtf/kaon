/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.ContextPairs
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SyntheticSwipes
import io.github.namanwtf.kaon.swipe.WordFolding
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test

/**
 * "Also das/dass, a/à and the like" ([ContextPairs.reorder] with a language) on swipes of the words of whole German and French
 * sentences: the repository's sample (`bench/pairs_de.txt`, `bench/pairs_fr.txt`, tune and test parts; with
 * KAON_PAIRS_CORPUS_DIR every sentence of each full half `tools/bench/make_pairs_sample.py --out` wrote, there only the words
 * the rule speaks for: elsewhere it changes nothing), each word of a pair a stroke cannot tell from its other word swiped with seeded synthetic strokes on the language's
 * layout (de_qwertz, fr_azerty; two noise levels, [DRAWS] strokes each), decoded by the bundled model with the sentence
 * context as in 0.1.33, then with the pairs. Counts the swipes the pairs make right that 0.1.33 got wrong (fixed) and the
 * reverse (broken), and lists the changes. Run by hand (KAON_PAIRS_SWIPE_BENCH=1); output to stdout and KAON_PAIRS_SWIPE_OUT
 * if set.
 */
class PairsDeFrSwipeBench {

    private companion object {
        const val DRAWS = 3
        val TOKEN = Regex("[\\p{L}][\\p{L}'’]*[\\p{L}]|[\\p{L}]")
    }

    private val res = listOf("../prediction/src/test/resources", "prediction/src/test/resources").map(::File).first { it.isDirectory }

    /** One word: as written, the word before for the context (null at a sentence's start), the word before for the rules. */
    private class W(val word: String, val previous: String?, val adjacent: String?)

    private fun words(raw: String): List<W> {
        val line = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC)
        val out = ArrayList<W>()
        var prev: String? = null
        var last = -1
        var prevStart = -1
        for (m in TOKEN.findAll(line)) {
            val between = if (last < 0) "" else line.substring(last, m.range.first)
            if (between.any { it in ".!?" }) prev = null
            val glued = prevStart > 0 && line[prevStart - 1] == '-'
            val adjacent = if (last >= 0 && between.isNotEmpty() && between.all { it == ' ' } && !glued) prev else null
            out += W(m.value, prev, adjacent)
            prev = m.value
            prevStart = m.range.first
            last = m.range.last + 1
        }
        return out
    }

    private fun part(file: File, part: String): List<String> {
        val out = ArrayList<String>()
        var cur = ""
        for (l in file.readLines()) {
            if (l.startsWith("#") || l.isBlank()) continue
            if (l.startsWith("[") && l.endsWith("]")) { cur = l.trim('[', ']'); continue }
            if (cur == part) out += l
        }
        return out
    }

    @Test
    fun pairs() {
        assumeTrue("run by hand with KAON_PAIRS_SWIPE_BENCH=1", System.getenv("KAON_PAIRS_SWIPE_BENCH") == "1")
        val report = StringBuilder("# Pairs by the sentence in German and French, synthetic swipes\n")
        val dir = System.getenv("KAON_PAIRS_CORPUS_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
        val engine = SwipeEngine.withBundledModel()
        try {
            check(engine.usesNeuralModel) { "the bundled model did not load: ${engine.neuralFailure}" }
            for ((lang, layoutName) in listOf("de" to "de_qwertz", "fr" to "fr_azerty")) {
                val dictFile = listOf("../app/src/main/assets/dicts/$lang.kdic", "app/src/main/assets/dicts/$lang.kdic").map(::File).first { it.isFile }
                val dict = KdicDictionary.read(dictFile.readBytes())
                val list = ArrayList<Pair<String, Int>>()
                dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) list += display to f }
                list.sortByDescending { it.second }
                val layout = BenchLayouts.load(layoutName)!!
                val lex = SwipeLexiconBuilder.build(layout.letters, list)
                val swipeable = ContextPairs.pairsFor(lang).filter { it.swipe }.flatMap { listOf(it.first, it.second) }.toSet()
                fun hasSwipeable(l: String) = TOKEN.findAll(l).any { it.value.lowercase() in swipeable }
                val sets = if (dir != null) listOf(
                    "full tune" to File(dir, "${lang}_tune.txt").readLines().filter(::hasSwipeable),
                    "full test" to File(dir, "${lang}_test.txt").readLines().filter(::hasSwipeable),
                ) else listOf(
                    "sample tune" to part(File(res, "bench/pairs_$lang.txt"), "tune"),
                    "sample test" to part(File(res, "bench/pairs_$lang.txt"), "test"),
                )
                val priors = HashMap<String?, SwipeContextPrior?>()
                for ((name, lines) in sets) {
                    var n = 0
                    var before = 0
                    var after = 0
                    var fixed = 0
                    var broken = 0
                    val changed = ArrayList<String>()
                    for (line in lines) for (w in words(line)) {
                        if (w.word.lowercase() !in swipeable) continue
                        if (dir != null && ContextPairs.wanted(w.word, w.adjacent, lang) == null) continue
                        val path = WordFolding.fold(w.word, lex::columnOf) ?: continue
                        if (path.toSet().size < 2) continue // a tap, not a swipe
                        for ((li, level) in listOf(0.18 to 0.0, 0.30 to 0.35).withIndex()) for (d in 0 until DRAWS) {
                            val gen = SyntheticSwipes(layout, 20261219L + 7919L * d + 101L * li + line.hashCode() + w.word.hashCode(), level.first, level.second)
                            val t = gen.generate(path) ?: continue
                            val cands = engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, SentenceSwipes.POOL)
                            val key = w.previous?.lowercase()
                            val prior = if (priors.containsKey(key)) priors[key] else SentenceSwipes.prior(dict, w.previous, SwipeContextPrior.Params.SHARPER).also { priors[key] = it }
                            val v0133 = SentenceSwipes.withPrior(cands, prior).map { it.surface }
                            if (v0133.isEmpty()) continue
                            val now = ContextPairs.reorder(v0133, w.adjacent, lang)
                            val want = SwipeContextPrior.key(w.word)
                            val a = SwipeContextPrior.key(v0133[0]) == want
                            val b = SwipeContextPrior.key(now[0]) == want
                            n++
                            if (a) before++
                            if (b) after++
                            if (b && !a) fixed++
                            if (a && !b) broken++
                            if (now !== v0133) changed += "${v0133[0]} -> ${now[0]} (${w.word}, after ${w.adjacent}): ${line.take(90)}"
                        }
                    }
                    report.appendLine("\n## $lang, $name\n")
                    report.appendLine("swipes of pair words $n: top-1 0.1.33 %.1f %% -> %.1f %%, fixed $fixed, broken $broken".format(100.0 * before / n.coerceAtLeast(1), 100.0 * after / n.coerceAtLeast(1)))
                    for ((c, k) in changed.groupingBy { it }.eachCount().entries.take(60)) report.appendLine("- $c" + if (k > 1) " (x$k)" else "")
                }
                priors.clear()
            }
        } finally {
            engine.close()
        }
        println(report)
        System.getenv("KAON_PAIRS_SWIPE_OUT")?.let { File(it).writeText(report.toString()) }
    }
}
