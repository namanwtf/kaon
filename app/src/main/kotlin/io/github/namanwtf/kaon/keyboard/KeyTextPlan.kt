package io.github.namanwtf.kaon.keyboard

/**
 * Where the text of a letter key goes, so that the big letter, the small digit in the corner and the small flick word under
 * the letter can never touch each other. One plan for the whole page: every letter key has the same height, so every key gets
 * the same baselines (a row never looks uneven), and a key only ever differs by how wide its own text is.
 *
 * All numbers are pixels measured from the top of a key. The inks are given as fractions of the text size (how far a
 * character reaches above and below its baseline); [KeyboardView] measures them from the real font and layout.
 *
 * What is done when a key is too small for everything (checked in this order, the first that makes it fit wins):
 *  1. the flick word shrinks, down to [MIN_HINT_DP];
 *  2. the digit shrinks, down to [MIN_DIGIT_DP];
 *  3. the letter shrinks, down to [MIN_LETTER_SCALE] of its size;
 *  4. the flick word is dropped for the whole page ([hintFits] false; the flick itself still works and shows its bubble) and
 *     the letter goes back to the middle of the key.
 */
internal class KeyTextPlan {
    /** What a text reaches above and below its baseline, in fractions of its size. */
    class Ink(
        val letterAbove: Float, val letterBelow: Float,
        val digitAbove: Float,
        val hintAbove: Float, val hintBelow: Float,
    )

    var letterSize = 0f
        private set
    var letterBaseline = 0f
        private set
    var digitSize = 0f
        private set
    var digitBaseline = 0f
        private set
    var hintSize = 0f
        private set
    var hintBaseline = 0f
        private set

    /** False when the flick word does not fit under the letter at a readable size on this page: it is not drawn. */
    var hintFits = false
        private set

    /** Pixels from the bottom edge of the key the digit and flick word keep. */
    private val noPad = 0f

    /**
     * @param keyHeight the key's height
     * @param density pixels per dp
     * @param letterSize0 the letter's size before any shrinking
     * @param wantHint a flick word may be drawn on the letters of this page
     * @param hasDigit some letter key of this page has a digit in its corner
     */
    fun compute(keyHeight: Float, density: Float, letterSize0: Float, wantHint: Boolean, hasDigit: Boolean, ink: Ink) {
        val pad = maxOf(1.5f * density, 0.045f * keyHeight)
        val gap = maxOf(1f * density, 0.03f * keyHeight)
        val hintBottomPad = maxOf(pad, 0.1f * keyHeight)
        var sl = letterSize0
        var sd = if (hasDigit) letterSize0 * DIGIT_RATIO else 0f
        var sf = letterSize0 * HINT_RATIO
        val sfMin = minOf(MIN_HINT_DP * density, sf)
        val sdMin = minOf(MIN_DIGIT_DP * density, sd)
        val slMin = letterSize0 * MIN_LETTER_SCALE

        // the height all of it needs (digit, letter, hint stacked, with the gaps between and the paddings)
        fun need(withHint: Boolean): Float {
            var h = pad
            if (hasDigit) h += ink.digitAbove * sd + gap
            h += (ink.letterAbove + ink.letterBelow) * sl
            if (withHint) h += gap + (ink.hintAbove + ink.hintBelow) * sf + hintBottomPad - pad
            return h + pad
        }

        var withHint = wantHint
        if (withHint) {
            var fits = need(true) <= keyHeight
            if (!fits && sf > sfMin) {
                // solve for the hint size that makes it fit exactly, then clamp
                sf = (sf - (need(true) - keyHeight) / (ink.hintAbove + ink.hintBelow)).coerceIn(sfMin, sf)
                fits = need(true) <= keyHeight
            }
            if (!fits && hasDigit && sd > sdMin) {
                sd = (sd - (need(true) - keyHeight) / ink.digitAbove).coerceIn(sdMin, sd)
                fits = need(true) <= keyHeight
            }
            if (!fits && sl > slMin) {
                sl = (sl - (need(true) - keyHeight) / (ink.letterAbove + ink.letterBelow)).coerceIn(slMin, sl)
                fits = need(true) <= keyHeight
            }
            withHint = fits
        }
        hintFits = withHint
        if (!withHint) {
            // no flick word: the digit may still not fit above the letter on a very short key
            sf = 0f
            if (hasDigit) {
                var fits = need(false) <= keyHeight
                if (!fits && sd > sdMin) {
                    sd = (sd - (need(false) - keyHeight) / ink.digitAbove).coerceIn(sdMin, sd)
                    fits = need(false) <= keyHeight
                }
                if (!fits && sl > slMin) sl = (sl - (need(false) - keyHeight) / (ink.letterAbove + ink.letterBelow)).coerceIn(slMin, sl)
            }
        }
        letterSize = sl
        digitSize = sd
        hintSize = sf

        digitBaseline = pad + ink.digitAbove * sd
        val letterInkH = (ink.letterAbove + ink.letterBelow) * sl
        val digitBottom = if (hasDigit) digitBaseline + gap else pad
        if (withHint) {
            val hintInkH = (ink.hintAbove + ink.hintBelow) * sf
            val hintTop = keyHeight - hintBottomPad - hintInkH
            hintBaseline = hintTop + ink.hintAbove * sf
            // the letter's ink as close to 45 % of the key height as the neighbours allow
            val lo = digitBottom
            val hi = hintTop - gap - letterInkH
            val top = (0.45f * keyHeight - letterInkH * 0.5f).coerceIn(minOf(lo, hi), maxOf(lo, hi))
            letterBaseline = top + ink.letterAbove * sl
        } else {
            hintBaseline = 0f
            // the middle of the key, as it always was; only moved down when the digit would touch it
            val mid = keyHeight * 0.5f - letterInkH * 0.5f
            val top = if (hasDigit) maxOf(mid, digitBottom) else mid
            letterBaseline = top + ink.letterAbove * sl
        }
    }

    companion object {
        /** Size of the digit and of the flick word relative to the letter: as drawn before the plan existed. */
        const val DIGIT_RATIO = 0.5f
        const val HINT_RATIO = 0.46f
        const val MIN_HINT_DP = 8f
        const val MIN_DIGIT_DP = 6.5f
        const val MIN_LETTER_SCALE = 0.85f

        /** What the ink of Latin text reaches (cap height, ascenders, descenders), used when a font cannot be measured. */
        val LATIN = Ink(letterAbove = 0.74f, letterBelow = 0.23f, digitAbove = 0.74f, hintAbove = 0.76f, hintBelow = 0.24f)
    }
}
