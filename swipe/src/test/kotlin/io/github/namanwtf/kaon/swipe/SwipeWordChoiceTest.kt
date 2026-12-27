/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Sharper word choice" (swipe/docs/swipe-accuracy.md, "A learned word choice (after 0.1.37)"): the decoder's best words put in
 * order once more by [SwipeReranker]. [SwipeEngine.rerank] false is the matching of Kaon 0.1.37, which the golden files hold
 * ([SwipeMatchingGoldenTest] decodes with it off).
 */
class SwipeWordChoiceTest {

    private val model: ByteArray by lazy { checkNotNull(OnnxEmissionModel.bundledModelBytes()) { "bundled model missing" } }

    private fun lines(e: SwipeEngine, top: Int = SwipeMatchingGolden.TOP_K, classic: Boolean = false): List<String> {
        val params = if (classic) SwipeContextPrior.Params() else SwipeContextPrior.Params.SHARPER
        return SwipeMatchingGolden.cases.map { k ->
            val prior = k.prior?.let { SwipeContextPrior(it, params) }
            val got = e.decode(k.stroke.xs, k.stroke.ys, k.stroke.ts, k.stroke.size, k.layout, k.lexicon, top, prior)
            assertEquals(k.name, null, e.lastDecodeError)
            (listOf(k.name) + got.map { "${it.surface} ${it.freq} ${it.score}" }).joinToString("\t")
        }
    }

    @Test
    fun onByDefaultWithTheShippedWeights() {
        SwipeEngine.geometricOnly().use { assertTrue(it.rerank) }
        val w = SwipeReranker.WEIGHTS
        assertEquals(SwipeReranker.FEATURES, w.size)
        assertTrue(w.all { it.isFinite() && Math.abs(it) < 2.0 })
        assertEquals("a doubled letter counts for nothing of its own", 0.0, w[8], 0.0)
        assertEquals("the apostrophe counts for nothing (the people's strokes had none)", 0.0, w[9], 0.0)
        assertEquals("a capital counts for nothing of its own (I'd, I'm)", 0.0, w[10], 0.0)
        // a stroke right through some word's keys makes the shape count more again
        assertTrue(w[SwipeReranker.OWN_FEATURES] < 0.0 && w[SwipeReranker.OWN_FEATURES + 1] < 0.0)
        assertTrue(runCatching { SwipeReranker(DoubleArray(3)) }.exceptionOrNull() is IllegalArgumentException)
    }

    /** Off, and the engine without a reranker, are the same matching, bit for bit, for every switch of the matching. */
    @Test
    fun offIsTheMatchingOf0137() {
        for (classic in listOf(false, true)) for (short in listOf(false, true)) for (long in listOf(false, true)) {
            val off = SwipeEngine.withModel(model).also { it.rerank = false; it.classic = classic; it.shortWords = short; it.longWords = long }
            val none = SwipeEngine(OnnxEmissionModel(model), neuralReranker = null).also { it.classic = classic; it.shortWords = short; it.longWords = long }
            off.use { a -> none.use { b -> assertEquals("classic $classic short $short long $long", lines(b, classic = classic), lines(a, classic = classic)) } }
        }
    }

    /** All weights 0 keeps the order and the scores of 0.1.37: the reranker adds nothing of its own. */
    @Test
    fun zeroWeightsKeepTheOrderAndTheScores() {
        SwipeEngine(OnnxEmissionModel(model), neuralReranker = DoubleArray(SwipeReranker.FEATURES)).use { zero ->
            SwipeEngine.withModel(model).also { it.rerank = false }.use { off ->
                for (top in listOf(1, 3, SwipeMatchingGolden.TOP_K)) assertEquals("top $top", lines(off, top), lines(zero, top))
            }
        }
    }

    /**
     * On changes the order of some lists of the golden cases, only with the encoder's sharper matching: the model-free fallback
     * and the matching of 0.1.22 are as before.
     */
    @Test
    fun onReordersSomeListsOfTheSharperMatchingOnly() {
        val on = SwipeEngine.withModel(model).use { lines(it) }
        val off = SwipeEngine.withModel(model).also { it.rerank = false }.use { lines(it) }
        val changed = on.indices.count { on[it] != off[it] }
        assertTrue("word choice changed $changed of ${on.size} lists", changed > 0)
        assertTrue("every case has candidates", on.all { it.split('\t').size > 1 })
        SwipeEngine.withModel(model).also { it.classic = true }.use { a ->
            SwipeEngine.withModel(model).also { it.classic = true; it.rerank = false }.use { b -> assertEquals(lines(b, classic = true), lines(a, classic = true)) }
        }
        SwipeEngine.geometricOnly().use { a ->
            SwipeEngine.geometricOnly().also { it.rerank = false }.use { b -> assertEquals(lines(b), lines(a)) }
        }
    }

    /** The features of a stroke drawn through a word's key centres: it starts and ends on its keys, at its keys' length. */
    @Test
    fun aStrokeOnTheKeysStartsAndEndsOnThem() {
        val letters = "abcdefghijklmnopqrstuvwxyz".toCharArray()
        val layout = SwipeLayout(letters, FloatArray(26) { (it % 10) * 0.1f + 0.05f }, FloatArray(26) { (it / 10) * 0.33f + 0.17f })
        val lex = SwipeLexiconBuilder.build(letters, listOf("ace" to 200, "acee" to 10, "bad" to 100))
        val rr = SwipeReranker()
        fun at(ch: Char) = layout.indexOf(ch)
        val path = "ace"
        val n = 31
        val nx = DoubleArray(n)
        val ny = DoubleArray(n)
        val nt = DoubleArray(n) { it * 10.0 }
        for (i in 0 until n) {
            val f = i / (n - 1.0) * (path.length - 1)
            val a = minOf(f.toInt(), path.length - 2)
            val r = f - a
            nx[i] = layout.centersX[at(path[a])] + r * (layout.centersX[at(path[a + 1])] - layout.centersX[at(path[a])])
            ny[i] = layout.centersY[at(path[a])] + r * (layout.centersY[at(path[a + 1])] - layout.centersY[at(path[a])])
        }
        val s = rr.stroke(nx, ny, nt, n, layout)
        val f = DoubleArray(SwipeReranker.FEATURES)
        assertTrue(rr.features("ace", 200, -1.0, 0.0, 0.0, s, layout, lex, f, 0))
        assertEquals("keys visited", 3.0, f[4], 0.0)
        assertEquals("start", 0.0, f[5], 1e-6)
        assertEquals("end", 0.0, f[6], 1e-6)
        assertEquals("length", 0.0, f[7], 1e-6)
        assertEquals("no doubled letter", 0.0, f[8], 0.0)
        assertTrue(rr.features("acee", 10, -1.0, 0.0, 0.0, s, layout, lex, f, 0))
        assertEquals("a doubled letter is one key", 3.0, f[4], 0.0)
        assertEquals("doubled", 1.0, f[8], 0.0)
        // "bad" starts a key from "ace" and ends at its own key
        assertTrue(rr.features("bad", 100, -1.0, 0.0, 0.0, s, layout, lex, f, 0))
        assertTrue(f[5] > 0.9)
        // a word the layout cannot draw keeps its score
        assertFalse(rr.features("aλe", 100, -1.0, 0.0, 0.0, s, layout, lex, f, 0))
        val kept = rr.rerank(
            listOf(SwipeCandidate("aλe", 1.0, 100), SwipeCandidate("ace", 0.5, 200)),
            emptyMap(), emptyMap(), s, layout, lex, 2,
        )
        assertEquals(1.0, kept.first { it.surface == "aλe" }.score, 0.0)
    }

    /**
     * A short stroke, and a list whose best word has an apostrophe, keep the order of Kaon 0.1.37, whatever the weights: there
     * the learned numbers read "I'd" as "is" and "id" as "is" ([SwipeReranker.keepsOrder]).
     */
    @Test
    fun aShortStrokeAndAnApostropheKeepTheOrder() {
        val letters = "abcdefghijklmnopqrstuvwxyz".toCharArray()
        val layout = SwipeLayout(letters, FloatArray(26) { (it % 10) * 0.1f + 0.05f }, FloatArray(26) { (it / 10) * 0.33f + 0.17f })
        val lex = SwipeLexiconBuilder.build(letters, listOf("ace" to 10, "bad" to 250, "id" to 10, "is" to 250))
        // all the weight on the word's frequency: the commoner word first wherever the word choice runs
        val rr = SwipeReranker(DoubleArray(SwipeReranker.FEATURES).also { it[0] = 10.0 })
        fun stroke(length: Double) = SwipeReranker.Stroke(0.0, 0.0, 2.0, 0.0, length, 300.0)
        val long = stroke(ShapeRescoring.SHORT_STROKE + 3.0)
        val short = stroke(ShapeRescoring.SHORT_STROKE - 0.5)
        val list = listOf(SwipeCandidate("ace", 1.0, 10), SwipeCandidate("bad", 0.5, 250))
        assertEquals("bad", rr.rerank(list, emptyMap(), emptyMap(), long, layout, lex, 2)[0].surface)
        assertEquals(list, rr.rerank(list, emptyMap(), emptyMap(), short, layout, lex, 2))
        val id = listOf(SwipeCandidate("id", 1.0, 10), SwipeCandidate("is", 0.5, 250))
        assertEquals(id, rr.rerank(id, emptyMap(), emptyMap(), short, layout, lex, 2))
        for (word in listOf("I'd", "I\u2019d")) {
            val apostrophe = listOf(SwipeCandidate(word, 1.0, 10), SwipeCandidate("is", 0.5, 250))
            assertTrue(word, rr.keepsOrder(word, long))
            assertEquals(apostrophe, rr.rerank(apostrophe, emptyMap(), emptyMap(), long, layout, lex, 2))
        }
        assertFalse(rr.keepsOrder("ace", long))
        assertTrue(rr.keepsOrder("ace", short))
    }

    /**
     * The emulator case, a little off the keys: a stroke right through the keys of "there" or "hello", moved by up to a tenth of a
     * key and a row in any direction (a keyboard's key centres are never exactly where a test, or a finger, aims), is still read
     * as that word, at the start of a sentence (where "the" has the sentence's whole bonus) as after nothing, on the keyboard of
     * a phone (108 px keys, rows 137 px apart) as on the benchmark's. A gate that let the shape count again only on a stroke
     * right on the keys read the stroke moved by 0.1 key as "the".
     */
    @Test
    fun aStrokeALittleOffTheKeysIsReadAsOnThem() {
        val rows = listOf("qwertyuiop" to 57f, "asdfghjkl" to 106f, "zxcvbnm" to 216f)
        val letters = ArrayList<Char>()
        val cx = ArrayList<Float>()
        val cy = ArrayList<Float>()
        rows.forEachIndexed { r, (keys, x0) ->
            keys.forEachIndexed { i, ch -> letters += ch; cx += (x0 + 108f * i) / 1080f; cy += (68f + 137f * r) / 411f }
        }
        val phone = SwipeLayout(letters.toCharArray(), cx.toFloatArray(), cy.toFloatArray(), 0f, 10f, 1080f, 411f, 108f)
        val starters = SwipeContextPrior.fromPairs(listOf("the" to 0.45f, "it" to 0.4f, "there" to 0.05f, "hello" to 0.02f), emptyList())
        SwipeEngine.withModel(model).use { e ->
            for ((name, layout) in RankingEval.layouts + ("phone" to phone)) for (prior in listOf(null, starters)) {
                for (w in listOf("there", "hello")) for (dx in listOf(-0.1f, 0f, 0.1f)) for (dy in listOf(-0.1f, 0f, 0.1f)) {
                    val s = RankingEval.idealStroke(w, layout, 0.146)
                    val xs = FloatArray(s.size) { s.xs[it] + dx * layout.keyWidth }
                    val ys = FloatArray(s.size) { s.ys[it] + dy * layout.keyWidth * 1.27f }
                    val got = e.decode(xs, ys, s.ts, s.size, layout, SwipeTestData.enLexicon, 3, prior).map { it.surface }
                    assertEquals("$w on $name moved ($dx, $dy), prior ${prior != null}: $got", w, got.first())
                }
            }
        }
    }
}
