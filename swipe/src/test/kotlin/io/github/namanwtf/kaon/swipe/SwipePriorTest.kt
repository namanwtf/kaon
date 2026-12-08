/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.ln

/** The sentence-context prior ([SwipeContextPrior]) and how [SwipeEngine.decode] applies a [SwipePrior]. */
class SwipePriorTest {

    private val freqThe = 7 * 32 + 23 // about Zipf 7.7

    @Test
    fun aWordTheTablesDoNotListGetsNothing() {
        val p = SwipeContextPrior(mapOf("are" to 0.3f))
        assertEquals(0.0, p.bonus("were", 200), 0.0)
        assertEquals(0.0, SwipeContextPrior(emptyMap()).bonus("are", 200), 0.0)
        assertTrue(SwipeContextPrior(emptyMap()).isEmpty)
    }

    @Test
    fun theBonusIsTheInterpolatedLogRatio() {
        val params = SwipeContextPrior.Params(weight = 1.0, alpha = 0.05, cap = 100.0)
        val p = SwipeContextPrior(mapOf("are" to 0.2f), params = params)
        val freq = 6 * 32 // Zipf 6: P = 1e-3
        val expected = ln(1.0 + 0.05 / 0.95 * 0.2 / 1e-3)
        assertEquals(expected, p.bonus("are", freq), 1e-6)
    }

    @Test
    fun aRareWordGainsMoreThanACommonOneForTheSamePairProbability() {
        val p = SwipeContextPrior(mapOf("off" to 0.01f, "of" to 0.01f), params = SwipeContextPrior.Params(cap = 100.0))
        assertTrue(p.bonus("off", 5 * 32) > p.bonus("of", freqThe))
    }

    @Test
    fun theBonusIsCapped() {
        val p = SwipeContextPrior(mapOf("zebra" to 0.9f))
        assertEquals(SwipeContextPrior.DEFAULT_CAP, p.bonus("zebra", 40), 1e-9)
    }

    @Test
    fun weightZeroChangesNothing() {
        val p = SwipeContextPrior(mapOf("are" to 0.9f), params = SwipeContextPrior.Params(weight = 0.0))
        assertEquals(0.0, p.bonus("are", 100), 0.0)
    }

    @Test
    fun lookupIgnoresCaseAndCurlyApostrophes() {
        val p = SwipeContextPrior(mapOf("don't" to 0.1f))
        val b = p.bonus("don't", 150)
        assertTrue(b > 0.0)
        assertEquals(b, p.bonus("Don’t", 150), 0.0)
        assertEquals("don't", SwipeContextPrior.key("DON’T"))
    }

    @Test
    fun theUsersOwnPairsCountByTheirShare() {
        val user = mapOf("kaon" to 3f, "there" to 1f)
        val p = SwipeContextPrior(emptyMap(), user, SwipeContextPrior.Params(cap = 100.0))
        val unigram = SwipeContextPrior.unigramProbability(100)
        val ratio = SwipeContextPrior.DEFAULT_ALPHA / (1 - SwipeContextPrior.DEFAULT_ALPHA)
        assertEquals(ln(1 + ratio * 0.75 / unigram), p.bonus("kaon", 100), 1e-6)
        // the larger of the dictionary's and the user's probability is used
        val both = SwipeContextPrior(mapOf("there" to 0.9f), user, SwipeContextPrior.Params(cap = 100.0))
        assertEquals(ln(1 + ratio * 0.9 / unigram), both.bonus("there", 100), 1e-5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun alphaMustBeBelowOne() {
        SwipeContextPrior.Params(alpha = 1.0)
    }

    @Test
    fun withPriorReordersStablyAndKeepsTopK() {
        val c = listOf(cand("were", -1.0), cand("we're", -1.5), cand("wear", -3.0), cand("weird", -4.0))
        val none = SwipeEngine.withPrior(c, { _, _ -> 0.0 }, 3)
        assertEquals(listOf("were", "we're", "wear"), none.map { it.surface })
        val flipped = SwipeEngine.withPrior(c, { s, _ -> if (s == "we're") 1.0 else 0.0 }, 3)
        assertEquals(listOf("we're", "were", "wear"), flipped.map { it.surface })
        assertEquals(-0.5, flipped[0].score, 1e-9)
        // a broken prior (NaN, infinity) is ignored rather than poisoning the order
        val broken = SwipeEngine.withPrior(c, { s, _ -> if (s == "wear") Double.NaN else if (s == "weird") Double.POSITIVE_INFINITY else 0.0 }, 4)
        assertEquals(c.map { it.surface }, broken.map { it.surface })
    }

    @Test
    fun decodeWithoutPriorIsUnchangedAndAZeroPriorKeepsTheOrder() {
        val layout = SwipeEngineTest.gridLayout()
        val gen = SyntheticSwipes(layout, 4242L, 0.18, 0.0)
        for (word in listOf("hello", "were", "keyboard", "the")) {
            val t = gen.generate(word)!!
            val plain = engine.decode(t.xs, t.ys, t.ts, t.size, layout, SwipeTestData.enLexicon, 6)
            val again = engine.decode(t.xs, t.ys, t.ts, t.size, layout, SwipeTestData.enLexicon, 6, null)
            assertEquals(plain.map { it.surface }, again.map { it.surface })
            val zero = engine.decode(t.xs, t.ys, t.ts, t.size, layout, SwipeTestData.enLexicon, 6) { _, _ -> 0.0 }
            assertEquals(word, plain.first().surface)
            assertEquals(plain.take(3).map { it.surface }, zero.take(3).map { it.surface })
        }
    }

    @Test
    fun aStrongPriorPicksTheSecondCandidate() {
        val layout = SwipeEngineTest.gridLayout()
        val t = SyntheticSwipes(layout, 99L, 0.18, 0.0).generate("were")!!
        val plain = engine.decode(t.xs, t.ys, t.ts, t.size, layout, SwipeTestData.enLexicon, 6)
        val second = plain[1].surface
        val boosted = engine.decode(t.xs, t.ys, t.ts, t.size, layout, SwipeTestData.enLexicon, 6) { s, _ -> if (s == second) 50.0 else 0.0 }
        assertEquals(second, boosted.first().surface)
        assertTrue(plain.first().surface in boosted.take(3).map { it.surface })
    }

    /** With the shipped dictionary: after "we", the word pairs prefer "are" to "art"; a swipe of "dont" gives "don't". */
    @Test
    fun theShippedDictionaryDrivesThePriorAndApostrophes() {
        val file = File("../app/src/main/assets/dicts/en.kdic")
        if (!file.exists()) return
        val dict = KdicDictionary.read(file.readBytes())
        val followers = dict.followersOf("we").associate { SwipeContextPrior.key(it.word) to it.probability }
        val prior = SwipeContextPrior(followers)
        assertTrue(prior.bonus("are", dict.frequency("are")) > prior.bonus("art", dict.frequency("art")))

        val g = SwipeTestData.goldenLayout
        val layout = SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f)
        val words = ArrayList<Pair<String, Int>>()
        dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) words += display to f }
        words.sortByDescending { it.second }
        val lex = SwipeLexiconBuilder.build(layout.letters, words)
        val gen = SyntheticSwipes(layout, 7L, 0.18, 0.0)
        for ((path, expect) in listOf("dont" to "don't", "cant" to "can't", "im" to "I'm")) {
            val t = gen.generate(path)!!
            val got = engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, 3).map { it.surface }
            assertTrue("$path: $got", expect in got)
        }
    }

    private fun cand(s: String, score: Double) = SwipeCandidate(s, score, 100)

    companion object {
        private val engine by lazy { SwipeEngine.withModel(SwipeTestData.modelBytes) }

        @JvmStatic
        @AfterClass
        fun tearDown() = engine.close()
    }
}
