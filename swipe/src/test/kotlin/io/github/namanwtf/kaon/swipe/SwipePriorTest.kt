/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.ln

/** The sentence-context prior ([SwipeContextPrior]) and how [SwipeEngine.decode] applies a [SwipePrior]. */
class SwipePriorTest {

    private fun prior(vararg p: Pair<String, Float>, params: SwipeContextPrior.Params = SwipeContextPrior.Params()) =
        SwipeContextPrior(mapOf(*p), params)

    @Test
    fun aWordTheTablesDoNotListGetsNothing() {
        val p = prior("are" to 0.3f)
        assertEquals(0.0, p.bonus("were", 200), 0.0)
        assertEquals(0.0, SwipeContextPrior(emptyMap()).bonus("are", 200), 0.0)
        assertTrue(SwipeContextPrior(emptyMap()).isEmpty)
        assertNull(SwipeContextPrior.fromPairs(emptyList(), emptyList()))
    }

    @Test
    fun theBonusIsTheLogOfTheScaledProbability() {
        val p = prior("are" to 0.2f, params = SwipeContextPrior.Params(weight = 1.0, scale = 10.0, cap = 100.0))
        assertEquals(ln(1.0 + 10.0 * 0.2), p.bonus("are", 200), 1e-6)
    }

    /** The bonus follows P(w | previous) alone: a rare word gets no more than a common one for the same probability. */
    @Test
    fun theBonusDoesNotDependOnHowRareTheWordIs() {
        val p = prior("off" to 0.01f, "of" to 0.01f, params = SwipeContextPrior.Params(cap = 100.0))
        assertEquals(p.bonus("of", 7 * 32 + 23), p.bonus("off", 5 * 32), 0.0)
    }

    /** Of two followers of the same word, the likelier one never gets less, whatever the parameters and frequencies. */
    @Test
    fun theBonusIsMonotoneInTheProbability() {
        val probs = listOf(0f, 0.001f, 0.01f, 0.05f, 0.14f, 0.3f, 0.86f, 1f)
        for (w in listOf(0.25, 1.0, 4.0)) for (k in listOf(1.0, 10.0, 1000.0)) for (cap in listOf(0.25, 1.5, 5.0)) {
            val params = SwipeContextPrior.Params(w, k, cap)
            val p = SwipeContextPrior(probs.withIndex().associate { "w${it.index}" to it.value }, params)
            for (i in 1 until probs.size) {
                assertTrue("w=$w k=$k cap=$cap at ${probs[i]}", p.bonus("w$i", 10) >= p.bonus("w${i - 1}", 250))
            }
        }
    }

    @Test
    fun theBonusIsCapped() {
        val p = prior("zebra" to 0.9f)
        assertEquals(SwipeContextPrior.DEFAULT_CAP, p.bonus("zebra", 40), 1e-9)
    }

    @Test
    fun weightZeroChangesNothing() {
        val p = prior("are" to 0.9f, params = SwipeContextPrior.Params(weight = 0.0))
        assertEquals(0.0, p.bonus("are", 100), 0.0)
    }

    @Test
    fun lookupIgnoresCaseAndCurlyApostrophes() {
        val p = prior("don't" to 0.1f)
        val b = p.bonus("don't", 150)
        assertTrue(b > 0.0)
        assertEquals(b, p.bonus("Don\u2019t", 150), 0.0)
        assertEquals("don't", SwipeContextPrior.key("DON\u2019T"))
    }

    @Test
    fun turkishKeysKeepTheDotlessI() {
        val tr = java.util.Locale.forLanguageTag("tr")
        assertEquals("ılık", SwipeContextPrior.key("ILIK", tr))
        val p = nn(SwipeContextPrior.fromPairs(listOf("ılık" to 0.2f), emptyList(), tr))
        assertTrue(p.bonus("ILIK", 100) > 0.0)
    }

    /** The user's pairs count by their share of ALL the user's followers of the word, and the larger of theirs and the dictionary's wins. */
    @Test
    fun theUsersOwnPairsCountByTheirShareOfEveryUse() {
        val user = listOf("kaon" to 3f, "there" to 1f) + (1..20).map { "w$it" to 1f }
        val p = nn(SwipeContextPrior.fromPairs(emptyList(), user))
        assertEquals(3.0 / 24.0, p.probability("kaon"), 1e-6)
        val both = nn(SwipeContextPrior.fromPairs(listOf("there" to 0.9f), user))
        assertEquals(0.9, both.probability("there"), 1e-6)
    }

    /**
     * "going to" six times and "going too" once: the context must not put "too" ahead. The decoder alone already puts "to"
     * first (it is far more frequent); what is checked is that the context changes nothing here, where the first version
     * (a ratio to the word's unigram, which favoured rare words) put "too" first on all 40 strokes. Both bonuses may be at the
     * cap (a tie); the probability decides which is larger.
     */
    @Test
    fun theUsersPreferenceIsNeverTurnedAround() {
        val dict = loadDictionary()
        val lex = lexicon(dict)
        val g = SwipeTestData.goldenLayout
        val layout = SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f)
        // both settings of "Sharper swipe matching": the context's parameters with the matching they go with
        for ((params, classic) in listOf(SwipeContextPrior.Params() to true, SwipeContextPrior.Params.SHARPER to false)) {
            engine.classic = classic
            try {
                for ((prev, user, path, expect) in listOf(
                    Quad("going", listOf("to" to 6f, "too" to 1f), "to", "to"),
                    Quad("one", listOf("of" to 5f, "off" to 1f), "of", "of"),
                )) {
                    val prior = nn(SwipeContextPrior.fromPairs(dict.followersOf(prev).map { it.word to it.probability }, user, dict.locale, params))
                    val other = if (expect == "to") "too" else "off"
                    assertTrue(prior.probability(expect) > prior.probability(other))
                    assertTrue("no reversal (a tie at the cap is allowed)", prior.bonus(expect, 0) >= prior.bonus(other, 0))
                    val gen = SyntheticSwipes(layout, 41L, 0.18, 0.0)
                    var right = 0
                    var without = 0
                    repeat(40) {
                        val t = gen.generate(path)!!
                        if (engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, 3, prior).first().surface == expect) right++
                        if (engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, 3).first().surface == expect) without++
                    }
                    assertTrue("$prev $expect first $without of 40 without context (cap ${params.cap})", without >= 36)
                    assertEquals("$prev: the context takes no stroke from $expect (cap ${params.cap})", without, right)
                }
            } finally {
                engine.classic = false
            }
        }
        // the dictionary alone: after "turn" the pair says "off"
        val turn = nn(SwipeContextPrior.fromPairs(dict.followersOf("turn").map { it.word to it.probability }, emptyList(), dict.locale))
        assertTrue(turn.bonus("off", 0) > turn.bonus("of", 0))
    }

    private data class Quad(val prev: String, val user: List<Pair<String, Float>>, val path: String, val expect: String)

    @Test(expected = IllegalArgumentException::class)
    fun scaleMustBePositive() {
        SwipeContextPrior.Params(scale = 0.0)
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

    /** With the shipped dictionary: after "we", the word pairs prefer "are" to "art"; a swipe of "dont" has "don't" among the first three. */
    @Test
    fun theShippedDictionaryDrivesThePriorAndApostrophes() {
        val dict = loadDictionary()
        val prior = nn(SwipeContextPrior.fromPairs(dict.followersOf("we").map { it.word to it.probability }, emptyList(), dict.locale))
        assertTrue(prior.bonus("are", dict.frequency("are")) > prior.bonus("art", dict.frequency("art")))

        val g = SwipeTestData.goldenLayout
        val layout = SwipeLayout(g.letters, g.centersX, g.centersY, 0f, 0f, 1080f, 480f, 108f)
        val lex = lexicon(dict)
        val gen = SyntheticSwipes(layout, 7L, 0.18, 0.0)
        for ((path, expect) in listOf("dont" to "don't", "cant" to "can't", "im" to "I'm")) {
            val t = gen.generate(path)!!
            val got = engine.decode(t.xs, t.ys, t.ts, t.size, layout, lex, 3).map { it.surface }
            assertTrue("$path: $got", expect in got)
        }
    }

    private fun loadDictionary(): KdicDictionary {
        val file = File("../app/src/main/assets/dicts/en.kdic")
        assertTrue("the shipped English dictionary is at $file", file.isFile)
        return KdicDictionary.read(file.readBytes())
    }

    private fun lexicon(dict: KdicDictionary): SwipeLexicon {
        val words = ArrayList<Pair<String, Int>>()
        dict.forEachEntry { _, display, f, flags -> if (flags and WordFlags.OFFENSIVE == 0 && f > 0) words += display to f }
        words.sortByDescending { it.second }
        return SwipeLexiconBuilder.build(SwipeTestData.goldenLayout.letters, words)
    }

    private fun <T> nn(v: T?): T {
        assertTrue("expected a value", v != null)
        return v!!
    }

    private fun cand(s: String, score: Double) = SwipeCandidate(s, score, 100)

    companion object {
        private val engine by lazy { SwipeEngine.withModel(SwipeTestData.modelBytes) }

        @JvmStatic
        @AfterClass
        fun tearDown() = engine.close()
    }
}
