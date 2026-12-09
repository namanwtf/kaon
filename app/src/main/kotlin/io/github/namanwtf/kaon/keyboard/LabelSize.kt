package io.github.namanwtf.kaon.keyboard

/**
 * "Key label size": one percentage for the text on the keys. The letter of a key is [BASE_FRACTION] of the row height at
 * 100 %, exactly as in 0.1.13; the digit in the corner, the flick-up word, the space bar, the popups and the key preview are
 * all sized from the letter, so they follow. The text plan ([KeyTextPlan]) still makes every label fit its key (a narrow
 * key of the split keyboard or of one-handed mode shrinks a big label to its width), so no label can overflow, whatever
 * the percentage. Icons (shift, delete, globe) grow by half as much, so a big label does not sit next to a small icon.
 */
object LabelSize {
    const val MIN = 80
    const val MAX = 140
    const val DEFAULT = 100

    /** The letter's size at 100 %: 40 % of the row height (0.1.13). */
    const val BASE_FRACTION = 0.40f

    fun scale(percent: Int): Float = percent.coerceIn(MIN, MAX) / 100f

    fun letterSize(rowHeight: Float, percent: Int): Float = rowHeight * BASE_FRACTION * scale(percent)

    /** Icons follow half of the change: 1 at 100 %, 1.2 at 140 %, 0.9 at 80 %. */
    fun iconScale(percent: Int): Float = 1f + (scale(percent) - 1f) * 0.5f

    /**
     * The emoji of the emoji panel follow the labels, within their cells: [base] is the share of the cell an emoji takes at
     * 100 %, and it never takes more than [MAX_EMOJI_SHARE] of it.
     */
    fun emojiShare(base: Float, percent: Int): Float = minOf(base * scale(percent), MAX_EMOJI_SHARE)

    const val MAX_EMOJI_SHARE = 0.8f
}
