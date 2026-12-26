package io.github.namanwtf.kaon.swipe

import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Read the words before with Better suggestions": the prior a next-word model gives a swiped word. */
class SwipeModelPriorTest {

    /** A model that knows [after] (P after the words before) and [any] (P after an unknown word). */
    private class FakeModel(
        val after: Map<String, Double>, val any: Map<String, Double>, override val knowsPrevious: Boolean = true,
    ) : SwipeNextWordModel {
        var asked = 0
        override fun probability(key: String): Double { asked++; return after[key] ?: 0.0 }
        override fun probabilityAfterAnyWord(key: String): Double { asked++; return any[key] ?: 0.0 }
    }

    private val pairs = SwipeContextPrior(mapOf("hero" to 0.05f, "help" to 0.01f), SwipeContextPrior.Params.SHARPER)

    @Test
    fun aWordLikelierAfterTheWordsBeforeGainsAndOneLessLikelyLoses() {
        val m = FakeModel(after = mapOf("hero" to 0.02, "help" to 0.0005), any = mapOf("hero" to 0.001, "help" to 0.005))
        val prior = SwipeModelPrior(m, null)
        val p = SwipeModelPrior.Params()
        // no built-in pairs: the model's share of P only (the pairs' share is 0)
        assertEquals(minOf(p.cap, p.weight * ln(p.mix * 0.02 / 0.001)), prior.bonus("hero", 120), 1e-9)
        assertEquals(maxOf(-p.penalty, p.weight * ln(p.mix * 0.0005 / 0.005)), prior.bonus("help", 200), 1e-9)
        assertTrue(prior.bonus("hero", 120) > 0.0 && prior.bonus("help", 200) < 0.0)
    }

    @Test
    fun theBonusIsCappedBothWays() {
        val m = FakeModel(after = mapOf("a" to 0.9, "b" to 1e-9), any = mapOf("a" to 1e-6, "b" to 0.5))
        val prior = SwipeModelPrior(m, null)
        assertEquals(SwipeModelPrior.DEFAULT_CAP, prior.bonus("a", 100), 1e-12)
        assertEquals(-SwipeModelPrior.DEFAULT_PENALTY, prior.bonus("b", 100), 1e-12)
    }

    @Test
    fun theBuiltInPairsAreMixedInAsTheBarMixesThem() {
        val m = FakeModel(after = mapOf("hero" to 0.02), any = mapOf("hero" to 0.001))
        val prior = SwipeModelPrior(m, pairs)
        val p = SwipeModelPrior.Params()
        val mixed = p.mix * 0.02 + (1 - p.mix) * 0.05f.toDouble()
        assertEquals(minOf(p.cap, maxOf(-p.penalty, p.weight * ln(mixed / 0.001))), prior.bonus("hero", 120), 1e-6)
        // the user's curly apostrophe and capitals are looked up as the pairs look them up
        assertEquals(prior.bonus("hero", 120), prior.bonus("Hero", 120), 1e-12)
    }

    @Test
    fun whereTheModelKnowsNothingThePairsDecideExactlyAsWithoutIt() {
        // the word before is not one of the model's words: nothing is asked of it
        val blind = FakeModel(after = mapOf("hero" to 0.02), any = mapOf("hero" to 0.001), knowsPrevious = false)
        val prior = SwipeModelPrior(blind, pairs)
        for (w in listOf("hero", "help", "table")) assertEquals(pairs.bonus(w, 100), prior.bonus(w, 100))
        assertEquals(0, blind.asked)
        // a word the model does not know: the pairs' bonus
        val m = FakeModel(after = emptyMap(), any = emptyMap())
        val q = SwipeModelPrior(m, pairs)
        for (w in listOf("hero", "help", "table")) assertEquals(pairs.bonus(w, 100), q.bonus(w, 100))
        assertEquals(0.0, SwipeModelPrior(m, null).bonus("table", 100))
    }

    @Test
    fun theEngineAddsItToTheBestCandidatesOnly() {
        val c = listOf(SwipeCandidate("help", 0.0, 200), SwipeCandidate("hero", -0.4, 120), SwipeCandidate("held", -2.0, 150))
        val m = FakeModel(after = mapOf("hero" to 0.02, "help" to 0.0005, "held" to 0.001), any = mapOf("hero" to 0.001, "help" to 0.005, "held" to 0.002))
        val out = SwipeEngine.withPrior(c, SwipeModelPrior(m, null), 3)
        assertEquals(listOf("hero", "help", "held"), out.map { it.surface })
    }

    @Test(expected = IllegalArgumentException::class)
    fun aMixOutsideZeroToOneIsRefused() {
        SwipeModelPrior.Params(mix = 1.5)
    }
}
