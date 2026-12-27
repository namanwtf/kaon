/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Better long words" (swipe/docs/swipe-accuracy.md, "Long words (after 0.1.27)"): when the decoder's best word visits at
 * least [LongWords.LONG_VISITS] keys, the encoder's part of the final score counts [LongWords.LONG_CTC_WEIGHT] times as much.
 * [SwipeEngine.longWords] false is the matching of Kaon 0.1.27.
 */
class SwipeLongWordsTest {

    private val letters = "abcdefghijklmnopqrstuvwxyz".toCharArray()

    /** A plain a..z layout in a 1 x 1 frame: ten keys a row, keys 0.1 wide, rows 0.33 apart (key units: 0.1 across, 0.33 down). */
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
        // a little doubt on every frame, so that the words differ in their CTC score
        for (t in 0 until seq.length) for (c in 0 until k) if (values[t * (k + 1) + c] == -12f) values[t * (k + 1) + c] = -4f - (c % 5)
        return Emissions(values, seq.length, k + 1)
    }

    private fun fixedModel(keys: String) = object : EmissionModel {
        override fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions = emissions(keys)
    }

    /** A stroke through the centres of [path]'s keys on [grid]. */
    private fun decode(e: SwipeEngine, lex: SwipeLexicon, path: String, topK: Int = 6): List<SwipeCandidate> {
        fun cx(ch: Char) = grid.centersX[grid.indexOf(ch)]
        fun cy(ch: Char) = grid.centersY[grid.indexOf(ch)]
        val n = 60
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
    fun onByDefaultAndTheShippedValues() {
        SwipeEngine.geometricOnly().use { assertTrue(it.longWords) }
        assertEquals(7, LongWords.LONG_VISITS)
        assertEquals(1.5, LongWords.LONG_CTC_WEIGHT, 0.0)
        val long = LongWords()
        assertEquals(LongWords(7, 1.5), long)
        for (visits in listOf(0, 2, 6)) assertEquals(1.0, long.ctcWeightFor(visits), 0.0)
        for (visits in listOf(7, 9, 20)) assertEquals(1.5, long.ctcWeightFor(visits), 0.0)
        assertTrue(runCatching { LongWords(ctcWeight = 0.0) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { LongWords(ctcWeight = Double.NaN) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { LongWords(minVisits = 0) }.exceptionOrNull() is IllegalArgumentException)
    }

    /**
     * The decoder's weight multiplies the CTC part alone, for every word, once the best word is long enough: none, a weight of
     * 1 or a best word below the limit is the plain score, and the change is linear in the weight.
     */
    @Test
    fun theDecoderWeightScalesTheEncoderScoreAlone() {
        val words = listOf("jaz" to 150, "jab" to 140, "jay" to 130, "faz" to 120, "jazz" to 110, "ja" to 100)
        val lex = SwipeLexiconBuilder.build(letters, words)
        val d = SwipeBeamDecoder(SwipeScoringParams.tunedV4())
        val e = emissions("jaz")
        val plain = d.decode(e, lex, 6).associate { it.surface to it.score }
        assertEquals(plain, d.decode(e, lex, 6, null).associate { it.surface to it.score })
        assertEquals(plain, d.decode(e, lex, 6, LongWords(1, 1.0)).associate { it.surface to it.score })
        // "jaz" visits three keys: a limit of four leaves it alone
        assertEquals(plain, d.decode(e, lex, 6, LongWords(4, 1.5)).associate { it.surface to it.score })
        val a = d.decode(e, lex, 6, LongWords(3, 1.15)).associate { it.surface to it.score }
        val b = d.decode(e, lex, 6, LongWords(3, 1.3)).associate { it.surface to it.score }
        assertTrue(plain.size >= 3)
        for ((w, s) in plain) {
            // (score(k) - score(1)) / (k - 1) is the CTC part, the same for any k; it is negative (a log-probability)
            val ctcA = (a.getValue(w) - s) / 0.15
            val ctcB = (b.getValue(w) - s) / 0.3
            assertEquals(w, ctcA, ctcB, 1e-9)
            assertTrue("$w: $ctcA", ctcA < 0.0)
        }
    }

    /**
     * A long word is decoded with the heavier CTC part; a short word exactly as before, also when its keys lie far apart
     * (a long stroke: "jaj" draws 18 key widths); the matching of 0.1.22 always as before.
     */
    @Test
    fun aLongWordWeighsTheEncoderMoreAndAShortOneAsBefore() {
        for ((path, long) in listOf("complex" to true, "harvesting" to true, "jaj" to false, "an" to false, "sip" to false, "jajzab" to false)) {
            val words = listOf(path to 150, path.substring(0, path.length - 1) + "e" to 140, "q" + path.substring(1) to 130, path.reversed() to 120)
            val lex = SwipeLexiconBuilder.build(letters, words)
            SwipeEngine(fixedModel(path), neuralShape = null, neuralShortShape = null).use { e ->
                for (classic in listOf(false, true)) {
                    e.classic = classic
                    e.longWords = false
                    val off = decode(e, lex, path).associate { it.surface to it.score }
                    e.longWords = true
                    val on = decode(e, lex, path).associate { it.surface to it.score }
                    assertTrue("$path: $off", off.size >= 2)
                    assertEquals(path, off.keys, on.keys)
                    if (long && !classic) {
                        for ((w, s) in off) assertTrue("$path, $w: $s -> ${on.getValue(w)}", on.getValue(w) < s)
                    } else {
                        assertEquals("$path, classic $classic", off, on)
                    }
                }
            }
        }
    }

    /** The engine of 0.1.27, with the encoder's model and the shipped English dictionary. */
    private fun engines(model: EmissionModel) =
        SwipeEngine(model).also { it.rerank = false } to SwipeEngine(model, neuralLongWords = null, neuralReranker = null)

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
        "is", "on", "the", "and", "you", "that", "have", "from", "hello", "people", "little", "because", "tomorrow", "something",
        "everything", "understand", "keyboard", "beautiful", "important", "different", "following", "government", "information",
        "development", "experience", "community", "available", "according", "president", "situation", "particular", "relationship",
        "photographs", "businessmen", "complaints", "guaranteed", "concluded", "management", "yesterday", "wonderful", "restaurant",
    )

    /** Off is the matching of 0.1.27 to the last candidate and score, sharper or classic, short words on or off, clean and sloppy. */
    @Test
    fun offIsExactlyTheMatchingOf0127() {
        val model = OnnxEmissionModel(SwipeTestData.modelBytes)
        val (e, old) = engines(model)
        var differs = 0
        var strokes = 0
        for ((name, l) in RankingEval.layouts) for (w in words) {
            val ideal = RankingEval.idealStroke(w, l, 0.16)
            for (st in listOf(ideal, sloppy(ideal, l, 0.3, -0.2, 0.25), sloppy(ideal, l, -0.25, 0.3, 0.4))) {
                for (classic in listOf(false, true)) for (short in listOf(true, false)) {
                    e.classic = classic
                    old.classic = classic
                    e.shortWords = short
                    old.shortWords = short
                    e.longWords = false
                    val want = old.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 6)
                    assertEquals("$w ($name, classic $classic, short $short)", want, e.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 6))
                    // the old engine has no long-word weight at all: its switch changes nothing
                    old.longWords = !old.longWords
                    assertEquals("$w ($name, classic $classic, short $short)", want, old.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 6))
                    e.longWords = true
                    val on = e.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 6)
                    // the matching of 0.1.22 is never changed by it
                    if (classic) assertEquals("$w ($name, classic, short $short)", want, on)
                    if (on != want) differs++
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
        val lex = SwipeLexiconBuilder.build(letters, listOf("complex" to 150, "complet" to 140, "comple" to 130, "an" to 120, "on" to 110))
        SwipeEngine.geometricOnly().use { e ->
            assertFalse(e.usesNeuralModel)
            for (path in listOf("complex", "an")) {
                e.longWords = false
                val off = decode(e, lex, path)
                e.longWords = true
                assertEquals(path, off, decode(e, lex, path))
            }
        }
    }

    /** An engine built without the long-word weight decodes as 0.1.27 whatever the switch says. */
    @Test
    fun noLongWordsMeansThePlainScore() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("complex" to 150, "complet" to 140, "qomplex" to 130, "xelpmoc" to 120))
        val none = SwipeEngine(fixedModel("complex"), neuralLongWords = null)
        val off = SwipeEngine(fixedModel("complex")).also { it.longWords = false }
        assertEquals(decode(off, lex, "complex"), decode(none, lex, "complex"))
        SwipeEngine(fixedModel("complex")).use { on -> assertNotEquals(decode(off, lex, "complex").map { it.score }, decode(on, lex, "complex").map { it.score }) }
        none.close()
        off.close()
    }

    /** A word that comes first on a clean stroke with the switch off still does with it on, on the shipped dictionary. */
    @Test
    fun wordsStayFirstOnCleanStrokes() {
        val lost = ArrayList<String>()
        SwipeEngine.withModel(SwipeTestData.modelBytes).use { e ->
            for ((name, l) in RankingEval.layouts) for (w in words) for (step in listOf(0.08, 0.16, 0.32)) {
                val st = RankingEval.idealStroke(w, l, step)
                e.longWords = false
                val off = e.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 3).map { it.surface }
                e.longWords = true
                val on = e.decode(st.xs, st.ys, st.ts, st.size, l, shipped, 3).map { it.surface }
                if (off.firstOrNull() == w && on.firstOrNull() != w) lost += "$w ($name, $step): off $off, on $on"
            }
        }
        assertEquals(lost.joinToString("\n"), 0, lost.size)
    }
}
