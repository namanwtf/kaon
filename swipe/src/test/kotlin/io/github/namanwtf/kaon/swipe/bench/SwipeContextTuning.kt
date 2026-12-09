/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import io.github.namanwtf.kaon.swipe.SwipeTestData
import io.github.namanwtf.kaon.swipe.SyntheticSwipes
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * How the parameters of [SwipeContextPrior] were chosen: a grid over the TUNING text only (Common Voice tuning split and the
 * typing-habits tuning text, never the held-out text of the bench). Run by hand: `KAON_SWIPE_TUNE=run ./gradlew :swipe:test
 * --tests '*SwipeContextTuning*' -i`. Prints one line per grid point and the ten best points (top-1 gained over both noise levels, then fewest words broken); the bench ([SwipeBench]) reports the chosen point on
 * the held-out text.
 */
class SwipeContextTuning {
    @Test fun grid() {
        assumeTrue("set KAON_SWIPE_TUNE=run", System.getenv("KAON_SWIPE_TUNE") == "run")
        val g = SwipeTestData.goldenLayout
        val layout = SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f)
        val dictDir = File("../app/src/main/assets/dicts")
        val corpus = File("../prediction/src/test/resources")
        val dict = KdicDictionary.read(File(dictDir, "en.kdic").readBytes())
        val words = ArrayList<Pair<String, Int>>()
        dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) words += display to f }
        words.sortByDescending { it.second }
        val lex = SwipeLexiconBuilder.build(layout.letters, words)
        val lines = listOf("bench/tune_cv_en.txt", "bench/habits_tune_en.txt").flatMap { SentenceSwipes.lines(File(corpus, it)) }
        val pairs = SentenceSwipes.pairs(lines)
        val engine = SwipeEngine.withBundledModel()
        try {
            val grid = ArrayList<SwipeContextPrior.Params>()
            for (w in listOf(0.25, 0.5, 1.0, 1.5, 2.0, 3.0, 4.0)) for (k in listOf(1.0, 3.0, 10.0, 30.0, 100.0, 300.0, 1000.0)) {
                for (cap in listOf(0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 5.0)) grid += SwipeContextPrior.Params(w, k, cap)
            }
            val total = HashMap<SwipeContextPrior.Params, IntArray>() // top-1 gained, broken, summed over the levels
            for ((li, level) in listOf(0.18 to 0.0, 0.30 to 0.35).withIndex()) {
                val gen = SyntheticSwipes(layout, 77_000L + li, level.first, level.second)
                val cases = SentenceSwipes.decode(pairs, engine, layout, lex, gen)
                val none = SentenceSwipes.score(cases, dict, null)
                println("TUNE level=$li none $none")
                if (System.getenv("KAON_SWIPE_ERRORS") == "1") for (c in cases) {
                    val r = c.candidates.indexOfFirst { SwipeContextPrior.key(it.surface) == SwipeContextPrior.key(c.word) }
                    if (r != 0) println("ERR level=$li ${c.previous} [${c.word}] rank=$r -> " + c.candidates.take(4).joinToString { "%s:%.2f/%d".format(it.surface, it.score, it.freq) })
                }
                for (p in grid) {
                    val r = SentenceSwipes.score(cases, dict, p)
                    println("TUNE level=$li w=${p.weight} k=${p.scale} cap=${p.cap} $r")
                    val t = total.getOrPut(p) { IntArray(2) }
                    t[0] += r.top1 - none.top1
                    t[1] += r.broken
                }
            }
            // the most top-1 gained over both levels; of equal gains the fewest words broken, then the smaller cap and weight
            val best = grid.sortedWith(
                compareByDescending<SwipeContextPrior.Params> { total[it]!![0] }.thenBy { total[it]!![1] }.thenBy { it.cap }.thenBy { it.weight },
            ).take(10)
            for (p in best) println("BEST w=${p.weight} k=${p.scale} cap=${p.cap} gained ${total[p]!![0]} broken ${total[p]!![1]}")
        } finally {
            engine.close()
        }
    }
}
