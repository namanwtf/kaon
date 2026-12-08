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
 * --tests '*SwipeContextTuning*' -i`. Prints one line per grid point; the bench ([SwipeBench]) reports the chosen point on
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
            for ((li, level) in listOf(0.18 to 0.0, 0.30 to 0.35).withIndex()) {
                val gen = SyntheticSwipes(layout, 77_000L + li, level.first, level.second)
                val cases = SentenceSwipes.decode(pairs, engine, layout, lex, gen)
                println("TUNE level=$li none ${SentenceSwipes.score(cases, dict, null)}")
                if (System.getenv("KAON_SWIPE_ERRORS") == "1") for (c in cases) {
                    val r = c.candidates.indexOfFirst { it.surface.equals(c.word, true) }
                    if (r != 0) println("ERR level=$li ${c.previous} [${c.word}] rank=$r -> " + c.candidates.take(4).joinToString { "%s:%.2f/%d".format(it.surface, it.score, it.freq) })
                }
                for (w in listOf(0.5, 1.0, 1.5, 2.0, 3.0, 4.0)) for (a in listOf(0.01, 0.05, 0.2, 0.5)) for (cap in listOf(1.5, 2.5, 4.0, 8.0)) {
                    val r = SentenceSwipes.score(cases, dict, SwipeContextPrior.Params(w, a, cap))
                    println("TUNE level=$li w=$w a=$a cap=$cap $r")
                }
            }
        } finally {
            engine.close()
        }
    }
}
