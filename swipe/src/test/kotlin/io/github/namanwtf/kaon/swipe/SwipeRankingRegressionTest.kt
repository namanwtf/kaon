/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Ranking regression for common words, found by the first emulator run: swiping "hello" and
 * "there" typed "help" and "the". Everything here is SYNTHETIC (no human strokes): ideal
 * polylines through the key centres, as the emulator test injects them, and seeded noisy strokes
 * from [SyntheticSwipes]. See [RankingEval] for the word set and `docs/swipe-accuracy.md`.
 */
class SwipeRankingRegressionTest {

    companion object {
        private val model by lazy { SwipeTestData.modelBytes }

        /** The decoder before the ranking fix: original doubled-letter handling, no shape rescoring. */
        private val before by lazy {
            SwipeEngine(OnnxEmissionModel(model), neuralParams = SwipeScoringParams.tunedV2(), neuralShape = null)
        }
        private val after by lazy { SwipeEngine.withModel(model) }

        @JvmStatic
        @AfterClass
        fun tearDown() {
            before.close()
            after.close()
        }

        /**
         * Words with an unambiguous stroke that must come out first on a perfect stroke. The rest of
         * [RankingEval.allWords] must be in the top 3 on average, but a few are geometrically
         * ambiguous: too/to and off/of have the same stroke, tree/tee and top/to differ by one key
         * visit on a straight line, and so on.
         */
        private val mustBeFirst = listOf(
            "hello", "there", "little", "coffee", "balloon", "tomorrow", "all", "see", "good", "need", "book", "pool",
            "the", "then", "these", "they", "them", "he", "her", "here", "hear", "car", "care", "card", "tool", "help", "hell",
            "will", "well", "tell", "call", "still", "small", "feel", "keep", "meet", "week", "school", "door", "moon", "room",
            "world", "would", "quick", "this", "thus", "for", "form", "were", "was", "war", "warm", "his",
        )
    }

    /**
     * Words of [mustBeFirst] that may come second on the 50k test list, behind an entry of that list the shipped English
     * dictionary does not have. Since "Sharper swipe matching" a doubled letter no longer earns a length bonus, and that bonus
     * was what put "well" ahead of "wl" and "week" ahead of "wk" (the encoder reads the short w-to-e hop at the start weakly).
     */
    private val notWordsOfTheShippedDictionary = mapOf("well" to "wl", "week" to "wk")

    private val lexicon get() = SwipeTestData.enLexicon

    private fun top(engine: SwipeEngine, layout: SwipeLayout, lex: SwipeLexicon, word: String, step: Double = 0.16): List<String> {
        val s = RankingEval.idealStroke(word, layout, step)
        return engine.decode(s.xs, s.ys, s.ts, s.size, layout, lex, 5).map { it.surface }
    }

    @Test
    fun regressionSetIsCommonWordsAndAtLeastSixty() {
        assertTrue("${RankingEval.allWords.size} words", RankingEval.allWords.size >= 60)
        for (w in RankingEval.allWords) assertTrue("'$w' is in the lexicon", lexicon.frequencyOf(w) > 0)
        for (w in listOf("hello", "little", "coffee", "balloon", "tomorrow", "off", "all", "see", "too", "good", "need", "book", "pool")) {
            assertTrue("repeated-letter word $w", w in RankingEval.doubleLetterWords)
        }
        for (g in listOf("the", "there", "then", "these", "he", "her", "here", "car", "care", "card", "to", "too", "top")) {
            assertTrue("prefix word $g", g in RankingEval.allWords)
        }
        // the only words no stroke can tell from a more frequent word
        assertEquals(setOf("off", "too"), RankingEval.allWords.filter { RankingEval.pathAmbiguous(it, lexicon) }.toSet())
    }

    /** The emulator case: perfect key-centre strokes of "hello" and "there" on both geometries, slow to fast. */
    @Test
    fun helloAndThereWinOnPerfectStrokes() {
        for ((name, layout) in RankingEval.layouts) for (step in listOf(0.04, 0.08, 0.16, 0.32, 0.64)) {
            for (w in listOf("hello", "there")) {
                val got = top(after, layout, lexicon, w, step)
                assertEquals("$w on $name step $step: $got", w, got.first())
            }
        }
    }

    @Test
    fun theRankingFixHelpsTheEmulatorCase() {
        // documents the bug on the same input: before the fix both lose to a neighbour
        val layout = RankingEval.layouts.getValue("1080x480")
        assertEquals("help", top(before, layout, lexicon, "hello").first())
        assertEquals("the", top(before, layout, lexicon, "there").first())
    }

    @Test
    fun wordsWithAnUnambiguousStrokeWinOnPerfectStrokesOnBothLexicons() {
        val lexicons = listOfNotNull("50k test list" to lexicon, RankingEval.appSeedLexicon()?.let { "app seed list" to it })
        for ((lname, lex) in lexicons) for ((name, layout) in RankingEval.layouts) for (step in listOf(0.08, 0.16, 0.32)) {
            for (w in mustBeFirst) {
                if (lex.frequencyOf(w) == 0) continue
                val got = top(after, layout, lex, w, step)
                val junk = if (lname == "50k test list") notWordsOfTheShippedDictionary[w] else null
                if (junk != null && got.first() == junk) {
                    // second, behind an entry of the test list the keyboard never offers (SwipeSharperMatchingTest checks the
                    // word is first on the shipped dictionary)
                    assertEquals("$w ($lname, $name, step $step): $got", w, got[1])
                    continue
                }
                assertEquals("$w ($lname, $name, step $step): $got", w, got.first())
            }
        }
    }

    /** "Sharper swipe matching" off (the matching of 0.1.22): every word of [mustBeFirst] first, with no exception. */
    @Test
    fun withTheMatchingOf0122EveryUnambiguousStrokeWinsWithNoException() {
        val lexicons = listOfNotNull("50k test list" to lexicon, RankingEval.appSeedLexicon()?.let { "app seed list" to it })
        after.classic = true
        after.shortWords = false // came after 0.1.22
        after.longWords = false // as did this
        try {
            for ((lname, lex) in lexicons) for ((name, layout) in RankingEval.layouts) for (step in listOf(0.08, 0.16, 0.32)) {
                for (w in mustBeFirst) {
                    if (lex.frequencyOf(w) == 0) continue
                    val got = top(after, layout, lex, w, step)
                    assertEquals("$w ($lname, $name, step $step, classic): $got", w, got.first())
                }
            }
        } finally {
            after.classic = false
            after.shortWords = true
            after.longWords = true
        }
    }

    @Test
    fun ambiguousStrokesStayInTheTopThree() {
        val layout = RankingEval.layouts.getValue("1080x480")
        for (w in listOf("too", "off", "tree", "top", "three", "cart")) {
            val got = top(after, layout, lexicon, w)
            assertTrue("$w: $got", w in got.take(3))
        }
    }

    @Test
    fun rankingSetBeforeAndAfter() {
        val report = StringBuilder()
        report.appendLine("# Swipe ranking regression set (synthetic strokes)")
        report.appendLine()
        report.appendLine("${RankingEval.allWords.size} common words (${RankingEval.doubleLetterWords.size} with repeated letters, ${RankingEval.prefixWords.size} prefix or one-key neighbours); " +
            "top-1 / top-3. Ideal = perfect key-centre polyline at 0.08 / 0.16 / 0.32 key widths per 8 ms (3 strokes per word); noisy = 10 seeded human-like strokes per word " +
            "(landing noise, corner cutting or overshoot, speed variation, dwell, jitter, tremor). Synthetic, not human data.")
        val dbl = RankingEval.doubleLetterWords.toSet()
        val pre = RankingEval.prefixWords.toSet()
        var firstLayoutSummary: List<Triple<String, RankingEval.Score, RankingEval.Score>>? = null
        for ((name, layout) in RankingEval.layouts) {
            val ideal = listOf(0.08, 0.16, 0.32).flatMap { st -> RankingEval.allWords.map { it to RankingEval.idealStroke(it, layout, st) } }
            val noisy = RankingEval.noisyStrokes(RankingEval.allWords, layout, 10, 20261206L)
            report.appendLine()
            report.appendLine("## Layout $name")
            report.appendLine()
            report.appendLine("| strokes / words | before (top-1 / top-3) | after (top-1 / top-3) |")
            report.appendLine("|---|---|---|")
            val rows = ArrayList<Triple<String, RankingEval.Score, RankingEval.Score>>()
            for ((sname, items) in listOf("ideal" to ideal, "noisy" to noisy)) {
                for ((wname, filter) in listOf<Pair<String, (String) -> Boolean>>(
                    "all words" to { true }, "repeated letters" to { it in dbl }, "prefix / neighbours" to { it in pre },
                )) {
                    val b = RankingEval.score(before, layout, lexicon, items, filter)
                    val a = RankingEval.score(after, layout, lexicon, items, filter)
                    report.appendLine("| $sname, $wname | ${b.fmt()} | ${a.fmt()} |")
                    rows += Triple("$sname, $wname", b, a)
                }
            }
            if (firstLayoutSummary == null) firstLayoutSummary = rows
            // the fix must be a clear improvement, not just a trade
            val idealAll = rows.first { it.first == "ideal, all words" }
            val noisyAll = rows.first { it.first == "noisy, all words" }
            assertTrue("$name ideal top-1 ${idealAll.third.p1()}", idealAll.third.p1() >= 0.88)
            assertTrue("$name ideal top-3 ${idealAll.third.p3()}", idealAll.third.p3() >= 0.97)
            assertTrue("$name noisy top-1 ${noisyAll.third.p1()}", noisyAll.third.p1() >= 0.85)
            assertTrue("$name noisy top-3 ${noisyAll.third.p3()}", noisyAll.third.p3() >= 0.96)
            assertTrue("$name noisy top-1 gain", noisyAll.third.p1() >= noisyAll.second.p1() + 0.05)
            assertTrue("$name ideal top-1 gain", idealAll.third.p1() >= idealAll.second.p1() + 0.10)
        }
        // geometric fallback, first layout only
        val layout = RankingEval.layouts.getValue("1080x480")
        val geoBefore = SwipeEngine(null, fallbackParams = SwipeScoringParams.geometric(), fallbackShape = null)
        val geoAfter = SwipeEngine.geometricOnly()
        val noisy = RankingEval.noisyStrokes(RankingEval.allWords, layout, 10, 20261206L)
        val ideal = listOf(0.08, 0.16, 0.32).flatMap { st -> RankingEval.allWords.map { it to RankingEval.idealStroke(it, layout, st) } }
        report.appendLine()
        report.appendLine("## Geometric fallback, layout 1080x480")
        report.appendLine()
        report.appendLine("| strokes / words | before | after |")
        report.appendLine("|---|---|---|")
        for ((sname, items) in listOf("ideal" to ideal, "noisy" to noisy)) {
            val b = RankingEval.score(geoBefore, layout, lexicon, items)
            val a = RankingEval.score(geoAfter, layout, lexicon, items)
            report.appendLine("| $sname, all words | ${b.fmt()} | ${a.fmt()} |")
            assertTrue("geometric $sname top-1", a.p1() >= b.p1())
            assertTrue("geometric $sname top-3", a.p3() >= b.p3() - 0.005)
        }
        val out = File("build/reports/swipe-ranking.md")
        out.parentFile.mkdirs()
        out.writeText(report.toString())
        println(report)
    }

    @Test
    fun perSwipeLatencyStaysInBudget() {
        val layout = RankingEval.layouts.getValue("1080x480")
        val strokes = RankingEval.noisyStrokes(RankingEval.allWords, layout, 3, 99L).map { it.second }
        for (s in strokes.take(30)) after.decode(s.xs, s.ys, s.ts, s.size, layout, lexicon, 5)
        val tAfter = DoubleArray(strokes.size)
        val tBefore = DoubleArray(strokes.size)
        for ((i, s) in strokes.withIndex()) {
            var t0 = System.nanoTime()
            after.decode(s.xs, s.ys, s.ts, s.size, layout, lexicon, 5)
            tAfter[i] = (System.nanoTime() - t0) / 1e6
            t0 = System.nanoTime()
            before.decode(s.xs, s.ys, s.ts, s.size, layout, lexicon, 5)
            tBefore[i] = (System.nanoTime() - t0) / 1e6
        }
        tAfter.sort(); tBefore.sort()
        val msg = String.format(Locale.ROOT, "decode median %.2f ms (before %.2f), p95 %.2f ms (before %.2f)",
            tAfter[tAfter.size / 2], tBefore[tBefore.size / 2], tAfter[tAfter.size * 95 / 100], tBefore[tBefore.size * 95 / 100])
        println("LATENCY $msg")
        assertTrue(msg, tAfter[tAfter.size / 2] < 10.0)
    }
}
