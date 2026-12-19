/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.ApostropheTwins
import io.github.namanwtf.kaon.prediction.ContextPairs
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.HumanSwipes
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SyntheticSwipes
import io.github.namanwtf.kaon.swipe.SwipeTestData
import io.github.namanwtf.kaon.swipe.WordFolding
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test

/**
 * "Fix it's/its-like pairs by the sentence" ([ContextPairs.reorder]) on swipes of the words of whole sentences: the hand-written
 * evaluation sentences (`context_pairs_en.txt`, tune and test parts) and the repository's English corpora, each word of a
 * pair swiped with seeded synthetic strokes (two noise levels, [DRAWS] strokes each), decoded by the bundled model with the
 * sentence context and "its or it's" as in 0.1.30, then with the pairs. Counts the swipes the pairs make right that 0.1.30
 * got wrong (fixed) and the reverse (broken), and lists them. Then "Let the next word fix a swiped pair"
 * ([ContextPairs.plainMeantBefore], with the word written after as the next word) against the pairs alone. Besides the
 * strokes of [SyntheticSwipes] (kept, so the numbers compare with earlier ones) the same words are swiped with
 * [io.github.namanwtf.kaon.swipe.HumanSwipes] strokes. Run by hand (KAON_PAIRS_SWIPE_BENCH=1); output to stdout and
 * KAON_PAIRS_SWIPE_OUT if set.
 */
class PairsSwipeBench {

    private companion object {
        const val DRAWS = 5
        val CORPORA = listOf(
            "bench/cv_en.txt", "bench/tune_cv_en.txt", "replay_chat_en.txt", "replay_prose_en.txt", "replay_lower_en.txt",
            "bench/habits_eval_en.txt", "bench/habits_tune_en.txt", "flick_eval_play_en.txt", "bench/its_context_en.txt",
        )
        val TOKEN = Regex("[\\p{L}][\\p{L}'’]*[\\p{L}]|[\\p{L}]")
    }

    private val res = listOf("../prediction/src/test/resources", "prediction/src/test/resources").map(::File).first { it.isDirectory }
    private val dictFile = listOf("../app/src/main/assets/dicts/en.kdic", "app/src/main/assets/dicts/en.kdic").map(::File).first { it.isFile }

    /** One word: as written, the word before for the context (null at a sentence's start), the word before for the rules. */
    private class W(val word: String, val previous: String?, val adjacent: String?, val sentence: String) {
        /** The word written right after, and whether a hyphen (not spaces) joins them; null at the end or after a mark. */
        var next: String? = null
        var hyphen = false
    }

    private fun words(line: String): List<W> {
        val out = ArrayList<W>()
        var prev: String? = null
        var last = -1
        for (m in TOKEN.findAll(line)) {
            val between = if (last < 0) "" else line.substring(last, m.range.first)
            if (between.any { it in ".!?" }) prev = null
            val adjacent = if (last >= 0 && between.isNotEmpty() && between.all { it == ' ' }) prev else null
            if (last >= 0 && out.isNotEmpty() && (between.all { it == ' ' } && between.isNotEmpty() || between == "-")) {
                out.last().next = m.value
                out.last().hyphen = between == "-"
            }
            out += W(m.value, prev, adjacent, line)
            prev = m.value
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
        val dict = KdicDictionary.read(dictFile.readBytes())
        val list = ArrayList<Pair<String, Int>>()
        dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) list += display to f }
        list.sortByDescending { it.second }
        val g = SwipeTestData.goldenLayout
        val layout = SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f)
        val lex = SwipeLexiconBuilder.build(layout.letters, list)
        val engine = SwipeEngine.withBundledModel()
        val report = StringBuilder("# Pairs by the sentence, synthetic swipes\n")
        try {
            check(engine.usesNeuralModel) { "the bundled model did not load: ${engine.neuralFailure}" }
            val sets = listOf(
                "hand-written, tune" to part(File(res, "bench/context_pairs_en.txt"), "tune"),
                "hand-written, test" to part(File(res, "bench/context_pairs_en.txt"), "test"),
                "written right, after the review" to part(File(res, "bench/context_pairs_en.txt"), "review"),
                "corpora" to CORPORA.flatMap { f -> File(res, f).readLines().filter { it.isNotBlank() && !it.startsWith("#") } } +
                    File("../app/src/test/resources/emoji/chat_heldout_en.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore('\t') },
            )
            val priors = HashMap<String?, SwipeContextPrior?>()
            for ((name, lines) in sets) {
                var n = 0
                var before = 0
                var after = 0
                var fixed = 0
                var broken = 0
                var afterNext = 0
                var fixedNext = 0
                var brokenNext = 0
                val humanN = IntArray(1)
                val human = IntArray(3) // top-1 with 0.1.30, the pairs, the pairs and the word after
                val changed = ArrayList<String>()
                val changedNext = ArrayList<String>()
                for (line in lines) for (w in words(line)) {
                    if (ContextPairs.pairOf(w.word) == null) continue
                    val path = WordFolding.fold(w.word, lex::columnOf) ?: continue
                    if (path.toSet().size < 2) continue // a tap, not a swipe
                    for ((li, level) in listOf(0.18 to 0.0, 0.30 to 0.35, -1.0 to -1.0).withIndex()) for (d in 0 until DRAWS) {
                        val seed = 20261212L + 7919L * d + 101L * li + line.hashCode() + w.word.hashCode()
                        val isHuman = level.first < 0
                        val t = if (isHuman) {
                            HumanSwipes(layout, seed).generate(path)?.let { h -> Triple(h.xs, h.ys, h.ts) }
                        } else {
                            SyntheticSwipes(layout, seed, level.first, level.second).generate(path)?.let { h -> Triple(h.xs, h.ys, h.ts) }
                        } ?: continue
                        val cands = engine.decode(t.first, t.second, t.third, t.first.size, layout, lex, SentenceSwipes.POOL)
                        val key = w.previous?.lowercase()
                        val prior = if (priors.containsKey(key)) priors[key] else SentenceSwipes.prior(dict, w.previous, SwipeContextPrior.Params.SHARPER).also { priors[key] = it }
                        val ranked = SentenceSwipes.withPrior(cands, prior).map { it.surface }
                        val v0130 = ApostropheTwins.reorder(ranked, w.adjacent, dict)
                        val now = ContextPairs.reorder(v0130, w.adjacent)
                        val nx = w.next
                        val withNext = if (now !== v0130 && now.isNotEmpty() && nx != null &&
                            ContextPairs.plainMeantBefore(now[0], v0130[0], nx, w.hyphen)) v0130 else now
                        val want = SwipeContextPrior.key(w.word)
                        val a = v0130.firstOrNull()?.let { SwipeContextPrior.key(it) } == want
                        val b = now.firstOrNull()?.let { SwipeContextPrior.key(it) } == want
                        val c = withNext.firstOrNull()?.let { SwipeContextPrior.key(it) } == want
                        if (isHuman) {
                            humanN[0]++
                            if (a) human[0]++
                            if (b) human[1]++
                            if (c) human[2]++
                            continue
                        }
                        if (c) afterNext++
                        if (c && !b) fixedNext++
                        if (b && !c) brokenNext++
                        if (withNext !== now) changedNext += "${now[0]} -> ${withNext[0]} (${w.word}): $line"
                        n++
                        if (a) before++
                        if (b) after++
                        if (b && !a) fixed++
                        if (a && !b) broken++
                        if (now !== v0130) changed += "${v0130[0]} -> ${now[0]} (${w.word}): $line"
                    }
                }
                report.appendLine("\n## $name\n")
                report.appendLine("swipes of pair words $n: top-1 0.1.30 %.1f %% -> %.1f %%, fixed $fixed, broken $broken".format(100.0 * before / n.coerceAtLeast(1), 100.0 * after / n.coerceAtLeast(1)))
                for ((c, k) in changed.groupingBy { it }.eachCount()) report.appendLine("- $c" + if (k > 1) " (x$k)" else "")
                report.appendLine("\nwith the word after: top-1 %.1f %% -> %.1f %%, fixed $fixedNext, broken $brokenNext".format(100.0 * after / n.coerceAtLeast(1), 100.0 * afterNext / n.coerceAtLeast(1)))
                for ((c, k) in changedNext.groupingBy { it }.eachCount()) report.appendLine("- $c" + if (k > 1) " (x$k)" else "")
                val hn = humanN[0].coerceAtLeast(1)
                report.appendLine("\nhuman-like strokes (${humanN[0]}): top-1 0.1.30 %.1f %%, pairs %.1f %%, pairs and the word after %.1f %%".format(100.0 * human[0] / hn, 100.0 * human[1] / hn, 100.0 * human[2] / hn))
            }
        } finally {
            engine.close()
        }
        println(report)
        System.getenv("KAON_PAIRS_SWIPE_OUT")?.let { File(it).writeText(report.toString()) }
    }
}
