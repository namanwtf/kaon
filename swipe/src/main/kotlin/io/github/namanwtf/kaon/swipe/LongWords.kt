/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

/**
 * "Better long words" (swipe/docs/swipe-accuracy.md, "Long words (after 0.1.27)"): when the decoder's best word visits at
 * least [minVisits] keys, the encoder's part of every word's final score counts [ctcWeight] times as much against the length
 * bonus and the frequency ([SwipeBeamDecoder.decode]). People's long words are read right more often when the encoder's
 * reading of the stroke counts more; where the best word is shorter, the stroke is decoded as before.
 *
 * The best word is the one the plain final score puts first, and its length is the decoder's: key visits (a doubled letter
 * once, [DoubledLength.KEY_VISITS]), as the finger draws them. Gating by it rather than by the stroke's drawn length keeps
 * short words whose keys lie far apart ("gaye", "apne" on QWERTY) out of it.
 */
data class LongWords(
    val minVisits: Int = LONG_VISITS,
    val ctcWeight: Double = LONG_CTC_WEIGHT,
) {
    init {
        require(minVisits >= 1) { "minVisits must be >= 1" }
        require(ctcWeight > 0.0 && ctcWeight.isFinite()) { "ctcWeight must be finite and > 0" }
    }

    /** The CTC weight when the best word visits [visits] keys: [ctcWeight] from [minVisits] on, else 1.0. */
    fun ctcWeightFor(visits: Int): Double = if (visits >= minVisits) ctcWeight else 1.0

    companion object {
        /** From this many key visits of the decoder's best word on, the stroke counts as a long word. */
        const val LONG_VISITS = 7

        /** The CTC weight for a long word. */
        const val LONG_CTC_WEIGHT = 1.5
    }
}
