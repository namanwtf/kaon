/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Better short words" (swipe/docs/swipe-accuracy.md, "Short words (after 0.1.26)"): a stroke shorter than
 * [ShapeRescoring.SHORT_STROKE] key units weighs its shape [ShapeRescoring.SHORT_WEIGHT] instead of
 * [ShapeRescoring.DEFAULT_WEIGHT]. [SwipeEngine.shortWords] false is the matching of Kaon 0.1.26.
 */
class SwipeShortWordsTest {

    private val letters = "abcdefghijklmnopqrstuvwxyz".toCharArray()

    /** A plain a..z layout in a 1 x 1 frame: ten keys a row, keys 0.1 wide, rows 0.33 apart. */
    private val grid = SwipeLayout(
        letters,
        FloatArray(26) { (it % 10) * 0.1f + 0.05f },
        FloatArray(26) { (it / 10) * 0.33f + 0.17f },
    )

    /** Emissions that read [keys] once each, separated by blanks, in [letters] order. */
    private fun emissions(keys: String): Emissions {
        val k = letters.size
        val seq = keys.map { "${it}___" }.joinToString("")
        val values = FloatArray(seq.length * (k + 1)) { -12f }
        for ((t, ch) in seq.withIndex()) {
            val col = if (ch == '_') k else letters.indexOf(ch)
            values[t * (k + 1) + col] = -0.01f
        }
        return Emissions(values, seq.length, k + 1)
    }

    private fun fixedModel(keys: String) = object : EmissionModel {
        override fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions = emissions(keys)
    }

    /** A stroke through the centres of [path]'s keys on [grid]. */
    private fun decode(e: SwipeEngine, lex: SwipeLexicon, path: String, topK: Int = 6): List<SwipeCandidate> {
        fun cx(ch: Char) = grid.centersX[grid.indexOf(ch)]
        fun cy(ch: Char) = grid.centersY[grid.indexOf(ch)]
        val n = 40
        val xs = FloatArray(n); val ys = FloatArray(n); val ts = LongArray(n) { it * 10L }
        for (i in 0 until n) {
            val f = i / (n - 1f) * (path.length - 1)
            val a = f.toInt().coerceAtMost(path.length - 2)
            val r = f - a
            xs[i] = cx(path[a]) + r * (cx(path[a + 1]) - cx(path[a]))
            ys[i] = cy(path[a]) + r * (cy(path[a + 1]) - cy(path[a]))
        }
        return e.decode(xs, ys, ts, n, grid, lex, topK)
    }

    @Test
    fun onByDefaultAndTheShippedWeights() {
        SwipeEngine.geometricOnly().use { assertTrue(it.shortWords) }
        assertEquals(5.0, ShapeRescoring.SHORT_STROKE, 0.0)
        assertEquals(2.0, ShapeRescoring.SHORT_WEIGHT, 0.0)
        // the plain rescoring rescores every stroke alike, as 0.1.26 did
        val plain = ShapeRescoring()
        assertEquals(0.0, plain.shortStroke, 0.0)
        for (len in listOf(0.5, 2.0, 4.99, 5.0, 12.0)) assertEquals(3.0, plain.weightFor(len), 0.0)
        val short = plain.withBetterShortWords()
        assertEquals(2.0, short.weightFor(2.0), 0.0)
        assertEquals(2.0, short.weightFor(4.99), 0.0)
        assertEquals(3.0, short.weightFor(5.0), 0.0)
        assertEquals(3.0, short.weightFor(12.0), 0.0)
        // everything else of the rescoring is kept
        assertEquals(plain.copy(shortStroke = 5.0, shortWeight = 2.0), short)
        assertTrue(runCatching { ShapeRescoring(shortWeight = -1.0) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { ShapeRescoring(shortStroke = Double.NaN) }.exceptionOrNull() is IllegalArgumentException)
    }

    /** On a short stroke the shape's penalty is two thirds of the 0.1.26 one (weight 2 for 3); on a long stroke it is the same. */
    @Test
    fun aShortStrokeWeighsItsShapeLessAndALongOneAsBefore() {
        for ((path, short) in listOf("an" to true, "sip" to true, "jaz" to false, "apz" to false)) {
            val words = listOf(path to 150, path.substring(0, path.length - 1) + "e" to 140, "q" + path.substring(1) to 130, path.reversed() to 120)
            val lex = SwipeLexiconBuilder.build(letters, words)
            val free = SwipeEngine(fixedModel(path), neuralShape = null)
            // "Sharper word choice" (after 0.1.37) off: the shape's own penalty is what is measured
            val e = SwipeEngine(fixedModel(path)).also { it.rerank = false }
            val withoutShape = decode(free, lex, path).associate { it.surface to it.score }
            e.shortWords = false
            val off = decode(e, lex, path).associate { it.surface to it.score }
            e.shortWords = true
            val on = decode(e, lex, path).associate { it.surface to it.score }
            assertTrue("$path: $off", off.size >= 2)
            assertEquals(path, off.keys, on.keys)
            var penalised = 0
            for ((w, d) in withoutShape) {
                val a = off.getValue(w) - d
                val b = on.getValue(w) - d
                if (a < -1e-9) penalised++
                if (short) assertEquals("$path, $w", a * 2 / 3, b, 1e-9) else assertEquals("$path, $w", a, b, 0.0)
            }
            assertTrue("$path: some candidate pays for its shape", penalised > 0)
            free.close()
            e.close()
        }
    }

    /** The engine of 0.1.26, with the encoder's model and the shipped English dictionary ("Better long words" came later). */
    private fun engines(model: EmissionModel) =
        SwipeEngine(model).also { it.longWords = false; it.rerank = false } to
            SwipeEngine(model, neuralShortShape = null, neuralLongWords = null, neuralReranker = null)

    private val shipped: SwipeLexicon by lazy {
        val file = File("../app/src/main/assets/dicts/en.kdic")
        assertTrue("the shipped English dictionary is at $file", file.isFile)
        val dict = KdicDictionary.read(file.readBytes())
        val words = ArrayList<Pair<String, Int>>()
        dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) words += display to f }
        words.sortByDescending { it.second }
        SwipeLexiconBuilder.build(SwipeTestData.goldenLayout.letters, words)
    }

    /** [s] moved by ([dx], [dy]) key widths and its last point pushed [over] key widths further on, as people's strokes are. */
    private fun sloppy(s: RankingEval.Stroke, l: SwipeLayout, dx: Double, dy: Double, over: Double): RankingEval.Stroke {
        val k = l.keyWidth
        val xs = FloatArray(s.size) { (s.xs[it] + dx * k).toFloat() }
        val ys = FloatArray(s.size) { (s.ys[it] + dy * k).toFloat() }
        val n = s.size
        val ex = s.xs[n - 1] - s.xs[maxOf(0, n - 3)]
        val ey = s.ys[n - 1] - s.ys[maxOf(0, n - 3)]
        val len = Math.hypot(ex.toDouble(), ey.toDouble())
        if (len > 1e-6) {
            xs[n - 1] += (ex / len * over * k).toFloat()
            ys[n - 1] += (ey / len * over * k).toFloat()
        }
        return RankingEval.Stroke(xs, ys, s.ts)
    }

    private val words = listOf(
        "is", "in", "on", "of", "it", "to", "as", "at", "an", "us", "we", "me", "he", "go", "so", "no", "up", "my", "by", "do", "if",
        "or", "am", "be", "the", "and", "you", "for", "has", "had", "was", "its", "are", "but", "not", "all", "can", "her", "him",
        "one", "our", "out", "see", "she", "two", "way", "who", "boy", "did", "get", "how", "man", "new", "now", "old", "say",
        "that", "this", "with", "have", "from", "they", "will", "your", "what", "when", "four", "were", "them", "then", "jam", "jan",
        "hello", "people", "little", "because", "tomorrow", "something", "everything", "understand", "keyboard", "beautiful",
    )

    /** Off is the matching of 0.1.26 to the last candidate and score, sharper or classic, on clean and sloppy strokes. */
    @Test
    fun offIsExactlyTheMatchingOf0126() {
        val model = OnnxEmissionModel(SwipeTestData.modelBytes)
        val (e, old) = engines(model)
        var differs = 0
        var strokes = 0
        for ((name, l) in RankingEval.layouts) for (w in words) {
            val ideal = RankingEval.idealStroke(w, l, 0.16)
            for (st in listOf(ideal, sloppy(ideal, l, 0.3, -0.2, 0.25), sloppy(ideal, l, -0.25, 0.3, 0.4))) {
                for (classic in listOf(false, true)) {
                    e.classic = classic
                    old.classic = classic
                    e.shortWords = false
                    val want = old.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 6)
                    assertEquals("$w ($name, classic $classic)", want, e.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 6))
                    // the old engine has no short-word rescoring at all: its switch changes nothing
                    old.shortWords = !old.shortWords
                    assertEquals("$w ($name, classic $classic)", want, old.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 6))
                    e.shortWords = true
                    if (e.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 6) != want) differs++
                    strokes++
                }
            }
        }
        // and on is a different matching (else this test would prove nothing)
        assertTrue("on changed $differs of $strokes candidate lists", differs > 0)
        old.close()
        e.close()
    }

    /** The fallback without the encoder is the same with the switch on or off. */
    @Test
    fun theFallbackIsUnchanged() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("an" to 150, "on" to 140, "in" to 130, "am" to 120, "jaz" to 100, "jab" to 90))
        SwipeEngine.geometricOnly().use { e ->
            assertFalse(e.usesNeuralModel)
            for (path in listOf("an", "jaz")) {
                e.shortWords = false
                val off = decode(e, lex, path)
                e.shortWords = true
                assertEquals(path, off, decode(e, lex, path))
            }
        }
    }

    /** An engine built without a shape rescoring has none for short strokes either. */
    @Test
    fun noShapeMeansNoShortShape() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("an" to 150, "ae" to 140, "qn" to 130, "na" to 120))
        val free = SwipeEngine(fixedModel("an"), neuralShape = null)
        val off = SwipeEngine(fixedModel("an"), neuralShape = null).also { it.shortWords = false }
        assertEquals(decode(off, lex, "an"), decode(free, lex, "an"))
        free.close()
        off.close()
    }

    /**
     * A word that comes first on a clean stroke with the switch off still does with it on, on the shipped dictionary. (At a
     * short weight of 1.5 "us" became "is" and "st" became "at": [ShapeRescoring.SHORT_WEIGHT].)
     */
    @Test
    fun commonShortWordsStayFirstOnCleanStrokes() {
        val lost = ArrayList<String>()
        SwipeEngine.withModel(SwipeTestData.modelBytes).use { e ->
            for ((name, l) in RankingEval.layouts) for (w in words) for (step in listOf(0.08, 0.16, 0.32)) {
                val st = RankingEval.idealStroke(w, l, step)
                e.shortWords = false
                val off = e.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 3).map { it.surface }
                e.shortWords = true
                val on = e.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 3).map { it.surface }
                if (off.firstOrNull() == w && on.firstOrNull() != w) lost += "$w ($name, $step): off $off, on $on"
            }
        }
        assertEquals(lost.joinToString("\n"), 0, lost.size)
    }
}
