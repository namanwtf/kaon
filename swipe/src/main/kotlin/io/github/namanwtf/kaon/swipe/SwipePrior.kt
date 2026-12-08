/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import java.util.Locale
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/**
 * A score adjustment for one decoded word, in the units of [SwipeCandidate.score] (natural-log points). [SwipeEngine.decode]
 * adds it to each of its best candidates after the shape rescoring and sorts them again. It is asked for a few candidates per
 * swipe only, on the decoding thread, so it must be cheap and must not block.
 */
fun interface SwipePrior {
    /** The adjustment for [surface] (as the lexicon spells it), whose dictionary frequency is [freq] (0..255). */
    fun bonus(surface: String, freq: Int): Double
}

/**
 * The sentence so far as a [SwipePrior]: a word that is likely after the previous word gains what the next-word tables say
 * about it, so "were" and "we're", "its" and "it's", "of" and "off", which a stroke cannot tell apart, follow the sentence.
 *
 * The decoder already carries a frequency prior, `lambda * ln(freq)`; this adds the bigram in the form of an interpolated
 * language model: the word's probability becomes `alpha * P(w | previous) + (1 - alpha) * P(w)` instead of `P(w)`, so the
 * bonus is
 *
 *     weight * ln(1 + alpha / (1 - alpha) * P(w | previous) / P(w))
 *
 * capped at [cap]. A word the tables do not list after the previous word gets nothing (the constant `ln(1 - alpha)` that
 * the formula gives every other word would change no order). `P(w)` comes from the dictionary frequency, which is Zipf x 32
 * (`P = 10^(freq / 32 - 9)`). The user's own word pairs (the same encrypted table the bar's next words use) count as
 * `P(w | previous)` too, by the share of their weight among the user's followers of that word; the larger of the two is used.
 *
 * Keys of [next] and [user] are lower case with straight apostrophes (see [key]).
 */
class SwipeContextPrior(
    private val next: Map<String, Float>,
    private val user: Map<String, Float> = emptyMap(),
    val params: Params = Params(),
) : SwipePrior {

    /**
     * @property weight natural-log points per unit of the log ratio (the decoder's own frequency weight is 4).
     * @property alpha the share of the bigram in the interpolated probability.
     * @property cap the largest bonus, so a strong pair cannot outvote a stroke that clearly drew another word.
     */
    data class Params(val weight: Double = DEFAULT_WEIGHT, val alpha: Double = DEFAULT_ALPHA, val cap: Double = DEFAULT_CAP) {
        init {
            require(weight >= 0.0 && weight.isFinite()) { "weight must be finite and >= 0" }
            require(alpha > 0.0 && alpha < 1.0) { "alpha must be in (0, 1)" }
            require(cap >= 0.0 && cap.isFinite()) { "cap must be finite and >= 0" }
        }
    }

    private val ratio = params.alpha / (1.0 - params.alpha)
    private val userTotal = user.values.sum().toDouble()

    /** True when nothing is known about the context: the prior changes no score. */
    val isEmpty: Boolean get() = next.isEmpty() && user.isEmpty()

    override fun bonus(surface: String, freq: Int): Double {
        if (isEmpty || params.weight == 0.0) return 0.0
        val k = key(surface)
        var p = next[k]?.toDouble() ?: 0.0
        val u = user[k]
        if (u != null && userTotal > 0.0) p = maxOf(p, u / userTotal)
        if (p <= 0.0) return 0.0
        val unigram = unigramProbability(freq)
        return min(params.cap, params.weight * ln(1.0 + ratio * p / unigram))
    }

    companion object {
        const val DEFAULT_WEIGHT = 1.0
        const val DEFAULT_ALPHA = 0.01
        const val DEFAULT_CAP = 1.5

        /** The probability a 0..255 dictionary frequency stands for (Zipf x 32; a missing frequency counts as Zipf 2). */
        @JvmStatic
        fun unigramProbability(freq: Int): Double = 10.0.pow((if (freq > 0) freq else 64) / 32.0 - 9.0)

        /** How words are looked up: lower case (root locale), curly apostrophes straight. */
        @JvmStatic
        fun key(word: String): String = word.replace('’', '\'').lowercase(Locale.ROOT)
    }
}
