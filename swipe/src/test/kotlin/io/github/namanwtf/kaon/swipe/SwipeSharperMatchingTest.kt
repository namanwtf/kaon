/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Sharper swipe matching" (swipe/docs/swipe-accuracy.md): a doubled letter counts once in a word's length, as the finger
 * draws it, and the sentence context may settle a close call with a larger bonus. [SwipeEngine.classic] is the matching of
 * Kaon 0.1.22.
 */
class SwipeSharperMatchingTest {

    private val letters = "abcdefghijklmnopqrstuvwxyz".toCharArray()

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

    /** "son" is a little more frequent than "soon"; the stroke s-o-n draws both. */
    private val sonSoon = listOf("son" to 151, "soon" to 150)

    @Test
    fun aDoubledLetterNoLongerEarnsALengthBonus() {
        val lex = SwipeLexiconBuilder.build(letters, sonSoon)
        val e = emissions("son")
        val old = SwipeBeamDecoder(SwipeScoringParams.tunedV3()).decode(e, lex, 2)
        val now = SwipeBeamDecoder(SwipeScoringParams.tunedV4()).decode(e, lex, 2)
        // 0.1.22: the second o of "soon" has no frame but counted in the length, so "soon" beat the more frequent "son"
        assertEquals("soon", old.first().surface)
        assertEquals("son", now.first().surface)
        // the two share their key visits, so only their frequencies differ now
        val diff = now.first { it.surface == "son" }.score - now.first { it.surface == "soon" }.score
        assertEquals(4.0 * (Math.log(151.0) - Math.log(150.0)), diff, 1e-6)
    }

    @Test
    fun hinglishSpellingsOfOneStrokeFollowTheirFrequency() {
        // "kam" (less) and "kaam" (work) have one stroke; the more frequent one must come first, whichever it is
        for ((words, expect) in listOf(listOf("kam" to 200, "kaam" to 190) to "kam", listOf("kam" to 190, "kaam" to 200) to "kaam")) {
            val lex = SwipeLexiconBuilder.build(letters, words)
            assertEquals(expect, SwipeBeamDecoder(SwipeScoringParams.tunedV4()).decode(emissions("kam"), lex, 2).first().surface)
        }
    }

    @Test
    fun aWordWithoutDoubledLettersScoresAsBefore() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("son" to 151, "sun" to 120, "soon" to 150))
        val e = emissions("son")
        val old = SwipeBeamDecoder(SwipeScoringParams.tunedV3()).decode(e, lex, 3)
        val now = SwipeBeamDecoder(SwipeScoringParams.tunedV4()).decode(e, lex, 3)
        for (w in listOf("son", "sun")) {
            val a = old.firstOrNull { it.surface == w }
            val b = now.firstOrNull { it.surface == w }
            assertNotNull("$w in $old", a)
            assertNotNull("$w in $now", b)
            assertEquals(w, a!!.score, b!!.score, 1e-9)
        }
    }

    @Test
    fun keyVisitsWithoutFreeDoubledLettersAreRefused() {
        val e = runCatching { SwipeScoringParams.tunedV2().copy(doubledLetterLength = DoubledLength.KEY_VISITS) }.exceptionOrNull()
        assertTrue("$e", e is IllegalArgumentException)
        // with free doubled letters it is accepted
        assertEquals(DoubledLength.KEY_VISITS, SwipeScoringParams.tunedV4().doubledLetterLength)
    }

    @Test
    fun keyVisitsCountADoubledLetterOnce() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("hello" to 100, "balloon" to 100, "hel" to 100))
        assertEquals(4, lex.visits(lex.nodeOf("hello")))
        assertEquals(5, lex.depth(lex.nodeOf("hello")))
        assertEquals(5, lex.visits(lex.nodeOf("balloon")))
        assertEquals(3, lex.visits(lex.nodeOf("hel")))
        assertEquals(0, lex.visits(0))
    }

    /** An engine over [model] with a plain a..z layout in a 1 x 1 frame (keys 0.1 wide). */
    private fun engine(model: EmissionModel) = SwipeEngine(model)

    private fun fixedModel(keys: String) = object : EmissionModel {
        override fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions = emissions(keys)
    }

    private val layout = SwipeLayout(
        letters,
        FloatArray(26) { (it % 10) * 0.1f + 0.05f },
        FloatArray(26) { (it / 10) * 0.33f + 0.17f },
    )

    /** A stroke across the s, o and n keys of [layout]. */
    private fun decode(e: SwipeEngine, lex: SwipeLexicon): List<SwipeCandidate> {
        fun cx(ch: Char) = layout.centersX[layout.indexOf(ch)]
        fun cy(ch: Char) = layout.centersY[layout.indexOf(ch)]
        val path = "son"
        val n = 30
        val xs = FloatArray(n); val ys = FloatArray(n); val ts = LongArray(n) { it * 10L }
        for (i in 0 until n) {
            val f = i / (n - 1f) * (path.length - 1)
            val a = f.toInt().coerceAtMost(path.length - 2)
            val r = f - a
            xs[i] = cx(path[a]) + r * (cx(path[a + 1]) - cx(path[a]))
            ys[i] = cy(path[a]) + r * (cy(path[a + 1]) - cy(path[a]))
        }
        return e.decode(xs, ys, ts, n, layout, lex, 2)
    }

    @Test
    fun theEngineMatchesSharperByDefaultAndAsBeforeWhenClassic() {
        val lex = SwipeLexiconBuilder.build(letters, sonSoon)
        engine(fixedModel("son")).use { e ->
            assertFalse(e.classic)
            assertEquals("son", decode(e, lex).first().surface)
            e.classic = true
            assertEquals("soon", decode(e, lex).first().surface)
            e.classic = false
            assertEquals("son", decode(e, lex).first().surface)
        }
    }

    @Test
    fun classicIsExactlyTheMatchingOf0122() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("son" to 151, "soon" to 150, "sin" to 140, "seen" to 160, "sooner" to 90))
        // 0.1.22 had none of the later switches: "Better short words" (after 0.1.26) and "Better long words" (after 0.1.27) are off
        val old = SwipeEngine(
            fixedModel("son"), neuralParams = SwipeScoringParams.tunedV3(), fallbackParams = SwipeScoringParams.geometricV3(),
            neuralShortShape = null, neuralLongWords = null, neuralReranker = null,
        )
        engine(fixedModel("son")).use { e ->
            e.classic = true
            e.shortWords = false
            e.longWords = false
            assertEquals(decode(old, lex), decode(e, lex))
        }
        old.close()
    }

    /** The model-free fallback: classic is [SwipeScoringParams.geometricV3], as in 0.1.22. */
    @Test
    fun classicIsExactlyTheMatchingOf0122OnTheFallbackToo() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("son" to 151, "soon" to 150, "sin" to 140, "seen" to 160, "sooner" to 90))
        val old = SwipeEngine(null, fallbackParams = SwipeScoringParams.geometricV3())
        SwipeEngine.geometricOnly().use { e ->
            assertFalse(e.usesNeuralModel)
            e.classic = true
            val classic = decode(e, lex)
            assertTrue(classic.isNotEmpty())
            assertEquals(decode(old, lex), classic)
            // and the default is geometricV4
            e.classic = false
            assertEquals(decode(SwipeEngine(null, fallbackParams = SwipeScoringParams.geometricV4()), lex), decode(e, lex))
        }
        old.close()
    }

    @Test
    fun theSharperContextSettlesACloseCallTheOldCapCouldNot() {
        // "of" is ahead of "off" by 0.7 points on a stroke that draws both; after "turn" the pairs say "off"
        val cands = listOf(SwipeCandidate("of", 10.0, 230), SwipeCandidate("off", 9.3, 180))
        val pairs = listOf("off" to 0.3f, "on" to 0.2f)
        val old = SwipeContextPrior.fromPairs(pairs, emptyList())!!
        val sharp = SwipeContextPrior.fromPairs(pairs, emptyList(), params = SwipeContextPrior.Params.SHARPER)!!
        assertEquals("of", SwipeEngine.withPrior(cands, old, 2).first().surface)
        assertEquals("off", SwipeEngine.withPrior(cands, sharp, 2).first().surface)
        assertEquals(1.0, SwipeContextPrior.Params.SHARPER.cap, 0.0)
        // never more than the cap, and a word the pairs do not know gets nothing
        assertTrue(sharp.bonus("off", 180) <= 1.0)
        assertEquals(0.0, sharp.bonus("of", 230), 0.0)
        // the defaults stay those of 0.1.16 to 0.1.22
        assertEquals(0.5, SwipeContextPrior.Params().cap, 0.0)
    }

    /**
     * On the lexicon the keyboard builds from the shipped English dictionary, perfect strokes of words with a doubled letter
     * still come first. (On the 50k test list "well" and "week" now come second, behind "wl" and "wk", entries the shipped
     * dictionary does not have: SwipeRankingRegressionTest.)
     */
    @Test
    fun doubledLetterWordsStayFirstOnTheShippedDictionary() {
        val file = File("../app/src/main/assets/dicts/en.kdic")
        assertTrue("the shipped English dictionary is at $file", file.isFile)
        val dict = KdicDictionary.read(file.readBytes())
        val words = ArrayList<Pair<String, Int>>()
        dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) words += display to f }
        words.sortByDescending { it.second }
        val lex = SwipeLexiconBuilder.build(SwipeTestData.goldenLayout.letters, words)
        assertEquals(0, lex.frequencyOf("wl"))
        assertEquals(0, lex.frequencyOf("wk"))
        SwipeEngine.withModel(SwipeTestData.modelBytes).use { e ->
            for ((name, l) in RankingEval.layouts) for (step in listOf(0.08, 0.16, 0.32)) {
                for (w in listOf("well", "week", "hello", "little", "coffee", "balloon", "tomorrow", "all", "see", "good", "need", "book", "pool", "will", "tell", "call", "still", "small", "feel", "keep", "meet", "school", "door", "moon", "room")) {
                    val st = RankingEval.idealStroke(w, l, step)
                    for (classic in listOf(false, true)) for (short in listOf(true, false)) for (long in listOf(true, false)) {
                        e.classic = classic
                        e.shortWords = short
                        e.longWords = long
                        val got = e.decode(st.xs, st.ys, st.ts, st.size, l, lex, 3).map { it.surface }
                        assertEquals("$w ($name, step $step, classic $classic, short words $short, long words $long): $got", w, got.first())
                    }
                }
            }
        }
    }
}
