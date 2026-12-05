/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two parts of the ranking fix in isolation: free doubled letters in the beam, shape rescoring. */
class SwipeRankingUnitTest {

    private val letters = "abcdefghijklmnopqrstuvwxyz".toCharArray()

    /** Emissions that say "h e l o" once each, separated by blanks (the encoder never emits a doubled letter twice). */
    private fun helloEmissions(): Emissions {
        val k = letters.size
        val seq = "h___e___l___o___"
        val values = FloatArray(seq.length * (k + 1)) { -12f }
        for ((t, ch) in seq.withIndex()) {
            val col = if (ch == '_') k else letters.indexOf(ch)
            values[t * (k + 1) + col] = -0.01f
        }
        return Emissions(values, seq.length, k + 1)
    }

    @Test
    fun doubledLettersNeedNoFrameWhenFree() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("hello" to 100, "help" to 100, "hell" to 100))
        val old = SwipeBeamDecoder(SwipeScoringParams.tunedV2()).decode(helloEmissions(), lex, 3)
        val free = SwipeBeamDecoder(SwipeScoringParams.tunedV3()).decode(helloEmissions(), lex, 3)
        // same frequency: the stroke "h e l o" must give hello first once the second l costs nothing
        assertEquals("hello", free.first().surface)
        val oldHello = old.first { it.surface == "hello" }.score
        val freeHello = free.first { it.surface == "hello" }.score
        assertTrue("free $freeHello vs old $oldHello", freeHello > oldHello + 1.0)
    }

    @Test
    fun theDoubleLetterPenaltyIsChargedPerExtraLetter() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("hello" to 100, "balloon" to 100, "hel" to 100))
        val e = helloEmissions()
        val a = SwipeBeamDecoder(SwipeScoringParams.tunedV2().copy(doubleLetterPenalty = 0.0)).decode(e, lex, 3).first { it.surface == "hello" }
        val b = SwipeBeamDecoder(SwipeScoringParams.tunedV2().copy(doubleLetterPenalty = 2.0)).decode(e, lex, 3).first { it.surface == "hello" }
        // one doubled letter: 2.0 nats less raw score, divided by the length normaliser 5^0.9
        assertEquals(2.0 / Math.pow(5.0, 0.9), a.score - b.score, 1e-6)
    }

    @Test
    fun aWordWithNoDoubledLetterIsUnaffected() {
        val lex = SwipeLexiconBuilder.build(letters, listOf("help" to 100, "hello" to 100))
        val e = helloEmissions()
        val old = SwipeBeamDecoder(SwipeScoringParams.tunedV2()).decode(e, lex, 3)
        val free = SwipeBeamDecoder(SwipeScoringParams.tunedV3()).decode(e, lex, 3)
        assertEquals(old.first { it.surface == "help" }.score, free.first { it.surface == "help" }.score, 1e-9)
    }

    @Test
    fun negativeDoubleLetterPenaltyIsRejected() {
        val r = runCatching { SwipeScoringParams.tunedV2().copy(doubleLetterPenalty = -1.0) }
        assertTrue(r.isFailure)
    }

    private val layout = RankingEval.layouts.getValue("1080x480")
    private val lexicon get() = SwipeTestData.enLexicon

    private fun normalised(s: RankingEval.Stroke): Pair<DoubleArray, DoubleArray> =
        DoubleArray(s.size) { layout.normalizeX(s.xs[it]).toDouble() } to DoubleArray(s.size) { layout.normalizeY(s.ys[it]).toDouble() }

    @Test
    fun shapeRescoringPrefersTheWordTheStrokeDraws() {
        val (nx, ny) = normalised(RankingEval.idealStroke("there", layout))
        // the decoder (wrongly) puts "the" first: equal frequency, a better score
        val cands = listOf(SwipeCandidate("the", 10.0, 200), SwipeCandidate("there", 9.5, 200), SwipeCandidate("then", 9.0, 200))
        val r = SwipeShapeRescorer(ShapeRescoring()).rescore(cands, nx, ny, nx.size, layout, lexicon, 3)
        assertEquals(listOf("there", "the", "then").first(), r.first().surface)
        assertEquals(3, r.size)
        // scores are the decoder's minus a non-negative shape cost
        for (c in r) assertTrue(c.score <= cands.first { it.surface == c.surface }.score + 1e-12)
    }

    @Test
    fun shapeRescoringIsANoOpWithZeroWeightOrOneCandidate() {
        val (nx, ny) = normalised(RankingEval.idealStroke("hello", layout))
        val cands = listOf(SwipeCandidate("help", 10.0, 200), SwipeCandidate("hello", 9.95, 200))
        assertEquals(cands, SwipeShapeRescorer(ShapeRescoring(weight = 0.0)).rescore(cands, nx, ny, nx.size, layout, lexicon, 5))
        assertEquals(cands.take(1), SwipeShapeRescorer(ShapeRescoring()).rescore(cands.take(1), nx, ny, nx.size, layout, lexicon, 5))
        assertEquals("hello", SwipeShapeRescorer(ShapeRescoring()).rescore(cands, nx, ny, nx.size, layout, lexicon, 5).first().surface)
    }

    @Test
    fun shapeRescoringHandlesDegenerateInput() {
        val r = SwipeShapeRescorer(ShapeRescoring())
        val cands = listOf(SwipeCandidate("help", 10.0, 200), SwipeCandidate("hello", 9.5, 200))
        // a stroke that never moves has no shape: the decoder's order stays
        val z = DoubleArray(10) { 0.5 }
        assertEquals(cands, r.rescore(cands, z, z, 10, layout, lexicon, 5))
        // candidates with letters that are not on the layout keep their score
        val odd = listOf(SwipeCandidate("héllo", 10.0, 200), SwipeCandidate("hello", 9.0, 200))
        val (nx, ny) = normalised(RankingEval.idealStroke("hello", layout))
        assertEquals(2, r.rescore(odd, nx, ny, nx.size, layout, lexicon, 5).size)
    }
}
