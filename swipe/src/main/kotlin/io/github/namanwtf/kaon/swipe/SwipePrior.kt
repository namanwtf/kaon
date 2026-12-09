/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import java.util.Locale
import kotlin.math.ln
import kotlin.math.min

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
 * The sentence so far as a [SwipePrior]: a word that is likely after the previous word gains a little, so "were" and "we're",
 * "its" and "it's", "of" and "off", which a stroke cannot tell apart, follow the sentence.
 *
 * [probabilities] holds `P(w | previous)` for the words known to follow the previous word (keys: [key]). The bonus is
 *
 *     min(cap, weight * ln(1 + scale * P(w | previous)))
 *
 * and a word not listed gets nothing. It grows with `P(w | previous)` alone and never with how rare the word is: of two
 * candidates after the same word, the more likely follower always gets at least the bonus of the less likely one, so the
 * context can promote a word that fits the sentence over one that does not, but never turn the user's own preference
 * around ("going to" six times and "going too" once keeps "to" ahead of "too"). [cap] keeps a strong pair from outvoting a
 * stroke that clearly drew another word.
 *
 * Build it with [fromPairs] from the dictionary's word pairs and the user's own (the data the strip's next words use).
 */
class SwipeContextPrior(
    private val probabilities: Map<String, Float>,
    val params: Params = Params(),
    private val locale: Locale = Locale.ROOT,
) : SwipePrior {

    /**
     * @property weight natural-log points per unit of `ln(1 + scale * P)` (the decoder's own frequency weight is 4 per ln of
     *   the 0..255 frequency).
     * @property scale how fast the bonus rises with `P(w | previous)`: 1 / scale is the probability at which it reaches
     *   `weight * ln 2`.
     * @property cap the largest bonus.
     */
    data class Params(val weight: Double = DEFAULT_WEIGHT, val scale: Double = DEFAULT_SCALE, val cap: Double = DEFAULT_CAP) {
        init {
            require(weight >= 0.0 && weight.isFinite()) { "weight must be finite and >= 0" }
            require(scale > 0.0 && scale.isFinite()) { "scale must be finite and > 0" }
            require(cap >= 0.0 && cap.isFinite()) { "cap must be finite and >= 0" }
        }

        companion object {
            /**
             * "Sharper swipe matching": the cap doubled to 1.0, chosen on strokes drawn by people (the FUTO swipe-1 validation
             * split; swipe/docs/swipe-accuracy.md). The defaults ([Params()]) are those of Kaon 0.1.16 to 0.1.22.
             */
            @JvmField
            val SHARPER = Params(cap = SHARPER_CAP)
        }
    }

    /** True when nothing is known about the context: the prior changes no score. */
    val isEmpty: Boolean get() = probabilities.isEmpty()

    /** `P(w | previous)` as this prior sees it (0 when the word is not listed). */
    fun probability(surface: String): Double = probabilities[key(surface, locale)]?.toDouble() ?: 0.0

    override fun bonus(surface: String, freq: Int): Double {
        if (isEmpty || params.weight == 0.0) return 0.0
        val p = probability(surface)
        if (p <= 0.0) return 0.0
        return min(params.cap, params.weight * ln(1.0 + params.scale * p))
    }

    companion object {
        const val DEFAULT_WEIGHT = 1.0
        const val DEFAULT_SCALE = 30.0
        const val DEFAULT_CAP = 0.5

        /** The cap of [Params.SHARPER]. */
        const val SHARPER_CAP = 1.0

        /** How words are looked up: lower case in [locale] (Turkish keeps its dotless i), curly apostrophes straight. */
        @JvmStatic
        @JvmOverloads
        fun key(word: String, locale: Locale = Locale.ROOT): String = word.replace('\u2019', '\'').lowercase(locale)

        /**
         * The prior after one previous word: [dictionary] is the dictionary's followers with their probability, [user] the
         * user's own followers of the same word with their weight, ALL of them (not a top few: the probability of each is
         * its weight over the total, so the share is over every use of the previous word the user's pairs know). Where both
         * know a word the larger probability counts. Returns null when neither knows anything.
         */
        @JvmStatic
        fun fromPairs(
            dictionary: Iterable<Pair<String, Float>>,
            user: Iterable<Pair<String, Float>>,
            locale: Locale = Locale.ROOT,
            params: Params = Params(),
        ): SwipeContextPrior? {
            val map = HashMap<String, Float>()
            for ((w, p) in dictionary) {
                if (!(p > 0f)) continue
                val k = key(w, locale)
                if (p > (map[k] ?: 0f)) map[k] = p
            }
            var total = 0.0
            for ((_, weight) in user) if (weight > 0f) total += weight
            if (total > 0.0) for ((w, weight) in user) {
                if (!(weight > 0f)) continue
                val k = key(w, locale)
                val p = (weight / total).toFloat()
                if (p > (map[k] ?: 0f)) map[k] = p
            }
            return if (map.isEmpty()) null else SwipeContextPrior(map, params, locale)
        }
    }
}
