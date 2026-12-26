/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import java.util.Locale
import kotlin.math.ln

/**
 * What a next-word model knows of the words before a swipe: the two words before it (or the start of the sentence), read by
 * the "Better suggestions" download of the language. Implemented by the keyboard over its model; this library has none.
 *
 * Asked on the decoding thread, a few dozen times per swipe at most, so it must be cheap and must not block (a model mapped
 * into memory: a few binary searches per word).
 */
interface SwipeNextWordModel {
    /** False when the model does not know the word right before the swipe: it can then say nothing about the swipe. */
    val knowsPrevious: Boolean

    /** P(word | the words before), 0 when the model does not know [key] (lower case, straight apostrophe). */
    fun probability(key: String): Double

    /**
     * P(word | a word the model does not know): how likely the word is when nothing useful is known of the words before, 0
     * when the model does not know [key].
     */
    fun probabilityAfterAnyWord(key: String): Double
}

/**
 * The sentence so far as a [SwipePrior] read by a next-word model ([SwipeNextWordModel], "Read the words before with Better
 * suggestions"): how much likelier a word is after the two words before than after just any word, as a bonus or a penalty,
 *
 *     clamp(weight * ln(P / P(w | any word)), -penalty, cap)
 *
 * where P is the model's `P(w | two words before)` mixed with the built-in pair's probability as the bar mixes them
 * (`mix * P(model) + (1 - mix) * P(pair)`, the pair's being [pairs]'s: the dictionary's pairs and the user's own, the larger),
 * and `P(w | any word)` the model's probability of the word after a word it does not know
 * ([SwipeNextWordModel.probabilityAfterAnyWord]; on people's strokes and the bench's sentences this read better than the
 * word's probability on its own, swipe/docs/swipe-accuracy.md). The decoder's score already counts how common a word is; this
 * says only what the sentence adds to that, so a common word that does not fit the words before ("the" after "the") loses a
 * little and a rarer one that fits ("head" after "his") gains. [SwipeContextPrior] can only ever add, and only for the few
 * words the built-in data lists after each word; the model knows every word of its own after every word.
 *
 * Where the model knows nothing (the word before is not one of its words, or the candidate is not), the bonus is [pairs]'s,
 * exactly as without a model.
 */
class SwipeModelPrior(
    private val model: SwipeNextWordModel,
    /** The prior of the built-in pairs and the user's own, as without a model (null: none known). */
    private val pairs: SwipeContextPrior?,
    val params: Params = Params(),
    private val locale: Locale = Locale.ROOT,
) : SwipePrior {

    /**
     * @property weight natural-log points of the score per nat of the ratio (the decoder's frequency weight is 4 per ln of the
     *   0..255 frequency).
     * @property cap the largest bonus.
     * @property penalty the largest penalty (a positive number; the bonus never goes below `-penalty`).
     * @property mix the model's share in P (the rest is the built-in pair's).
     */
    data class Params(
        val weight: Double = DEFAULT_WEIGHT,
        val cap: Double = DEFAULT_CAP,
        val penalty: Double = DEFAULT_PENALTY,
        val mix: Double = DEFAULT_MIX,
    ) {
        init {
            require(weight >= 0.0 && weight.isFinite()) { "weight must be finite and >= 0" }
            require(cap >= 0.0 && cap.isFinite()) { "cap must be finite and >= 0" }
            require(penalty >= 0.0 && penalty.isFinite()) { "penalty must be finite and >= 0" }
            require(mix in 0.0..1.0) { "mix must be in 0..1" }
        }
    }

    override fun bonus(surface: String, freq: Int): Double {
        val base = pairs?.bonus(surface, freq) ?: 0.0
        if (!model.knowsPrevious) return base
        val key = SwipeContextPrior.key(surface, locale)
        val anyWord = model.probabilityAfterAnyWord(key)
        if (!(anyWord > 0.0)) return base
        val pair = pairs?.probability(surface) ?: 0.0
        val p = params.mix * model.probability(key) + (1.0 - params.mix) * pair
        if (!(p > 0.0)) return base
        val b = params.weight * ln(p / anyWord)
        if (!b.isFinite()) return base
        return b.coerceIn(-params.penalty, params.cap)
    }

    companion object {
        const val DEFAULT_WEIGHT = 0.3
        const val DEFAULT_CAP = 1.0
        const val DEFAULT_PENALTY = 0.5
        const val DEFAULT_MIX = 0.8
    }
}
