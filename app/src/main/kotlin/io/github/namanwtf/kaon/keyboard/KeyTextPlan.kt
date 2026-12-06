package io.github.namanwtf.kaon.keyboard

/**
 * Where the text of a letter key goes, so that the big letter, the small digit in the corner and the small flick word under
 * the letter can never touch each other.
 *
 * Two placements, for the whole page (every letter key has the same height, so a row never looks uneven):
 *  * the PLAIN placement is for a key that shows no flick word. It is exactly where the letter and its digit were before flick
 *    words existed: the letter centred on the key by the font's own metrics at its own size, the digit in the top right corner at
 *    half the size. Nothing is moved or shrunk because hints are switched on. Only on a key so short that the digit and the letter
 *    would touch ([plainAdjusted]) are they moved apart, as little as needed, and only for keys that carry a digit;
 *  * the WORD placement is for a key that shows a word. The word sits at the bottom of the key; the letter stays where it was
 *    and is moved up only as far as needed to clear the word, never over the digit.
 *
 * A key blends from one placement to the other with its word's fade, so nothing jumps.
 *
 * All numbers are pixels measured from the top of a key. The inks are given as fractions of the text size (how far a
 * character reaches above and below its baseline); [KeyboardView] measures them from the real font, with samples of the script
 * of the layout and of the words on the keys (Latin, Cyrillic, Greek, Devanagari, Arabic, Hebrew).
 *
 * What is done when a key with a word is too small for everything (checked in this order, the first that makes it fit wins):
 *  1. the flick word shrinks, down to [MIN_HINT_DP];
 *  2. the digit shrinks, down to [MIN_DIGIT_DP];
 *  3. the letter shrinks, down to [MIN_LETTER_SCALE] of its size;
 *  4. the flick word is not drawn on this page ([hintFits] false). The flick itself still works, and its cue bubble above the
 *     finger still shows the word, so nothing is lost but the small text on the key; the letters stay in the plain placement.
 */
internal class KeyTextPlan {
    /** What a text reaches above and below its baseline, in fractions of its size. */
    class Ink(
        val letterAbove: Float, val letterBelow: Float,
        val digitAbove: Float,
        val hintAbove: Float, val hintBelow: Float,
        /** Baseline offset from the middle of the key per unit of size when the font centres a letter (-(ascent + descent) / 2). */
        val letterMid: Float = 0.35f,
        /** How far the font's ascent reaches above the baseline of the digit, per unit of size. */
        val digitAscent: Float = 0.93f,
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

    // The placement of a key that shows no word. Equal to what the keyboard always did, unless [plainAdjusted].
    var plainLetterSize = 0f
        private set
    var plainLetterBaseline = 0f
        private set
    var plainDigitSize = 0f
        private set
    var plainDigitBaseline = 0f
        private set

    /** True when, on this page, the digit and the letter of a plain key would touch, so the plain keys that carry a digit were moved apart. */
    var plainAdjusted = false
        private set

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
        val letterH = ink.letterAbove + ink.letterBelow
        var sd = if (hasDigit) letterSize0 * DIGIT_RATIO else 0f
        var sf = letterSize0 * HINT_RATIO
        val sfMin = minOf(MIN_HINT_DP * density, sf)
        val sdMin = minOf(MIN_DIGIT_DP * density, sd)
        val slMin = letterSize0 * MIN_LETTER_SCALE

        // ---- the plain placement: where the letter and the digit always were
        val mainDigitBase = ink.digitAscent * sd + 0.08f * keyHeight
        val mainLetterBase = keyHeight * 0.5f + ink.letterMid * letterSize0
        plainAdjusted = hasDigit && mainDigitBase > mainLetterBase - ink.letterAbove * letterSize0 - 0.5f * gap
        plainLetterSize = letterSize0
        plainLetterBaseline = mainLetterBase
        plainDigitSize = sd
        plainDigitBaseline = mainDigitBase
        if (plainAdjusted) {
            // a very short key: the digit above the letter, the letter in the middle or lower, shrunk only if there is no other way
            var pd = sd
            var pl = letterSize0
            fun needPlain() = pad + ink.digitAbove * pd + gap + letterH * pl + pad
            if (needPlain() > keyHeight && pd > sdMin) pd = (pd - (needPlain() - keyHeight) / ink.digitAbove).coerceIn(sdMin, pd)
            if (needPlain() > keyHeight && pl > slMin) pl = (pl - (needPlain() - keyHeight) / letterH).coerceIn(slMin, pl)
            val digitBase = pad + ink.digitAbove * pd
            val inkH = letterH * pl
            val mid = keyHeight * 0.5f - inkH * 0.5f
            plainLetterSize = pl
            plainDigitSize = pd
            plainDigitBaseline = digitBase
            plainLetterBaseline = maxOf(mid, digitBase + gap) + ink.letterAbove * pl
        }

        // ---- the placement of a key that shows a word
        var sl = letterSize0
        // the height all of it needs (digit, letter, hint stacked, with the gaps between and the paddings)
        fun need(): Float {
            var h = pad
            if (hasDigit) h += ink.digitAbove * sd + gap
            h += letterH * sl
            h += gap + (ink.hintAbove + ink.hintBelow) * sf + hintBottomPad - pad
            return h + pad
        }

        var fits = false
        if (wantHint) {
            fits = need() <= keyHeight
            if (!fits && sf > sfMin) {
                // solve for the hint size that makes it fit exactly, then clamp
                sf = (sf - (need() - keyHeight) / (ink.hintAbove + ink.hintBelow)).coerceIn(sfMin, sf)
                fits = need() <= keyHeight
            }
            if (!fits && hasDigit && sd > sdMin) {
                sd = (sd - (need() - keyHeight) / ink.digitAbove).coerceIn(sdMin, sd)
                fits = need() <= keyHeight
            }
            if (!fits && sl > slMin) {
                sl = (sl - (need() - keyHeight) / letterH).coerceIn(slMin, sl)
                fits = need() <= keyHeight
            }
        }
        hintFits = fits
        if (!fits) {
            // no word is drawn on this page: every key is a plain key
            letterSize = plainLetterSize
            letterBaseline = plainLetterBaseline
            digitSize = plainDigitSize
            digitBaseline = plainDigitBaseline
            hintSize = 0f
            hintBaseline = 0f
            return
        }
        letterSize = sl
        digitSize = sd
        hintSize = sf

        digitBaseline = pad + ink.digitAbove * sd
        val letterInkH = letterH * sl
        val digitBottom = if (hasDigit) digitBaseline + gap else pad
        val hintInkH = (ink.hintAbove + ink.hintBelow) * sf
        val hintTop = keyHeight - hintBottomPad - hintInkH
        hintBaseline = hintTop + ink.hintAbove * sf
        // the letter where it always was, moved up only as far as the word needs
        val lo = digitBottom
        val hi = hintTop - gap - letterInkH
        val plainTop = keyHeight * 0.5f + ink.letterMid * sl - ink.letterAbove * sl
        val top = maxOf(minOf(plainTop, hi), minOf(lo, hi))
        letterBaseline = top + ink.letterAbove * sl
        // the digit also stays where it was whenever the letter leaves it room
        if (hasDigit && sd == plainDigitSize && !plainAdjusted && mainDigitBase <= top - 0.5f * gap) digitBaseline = mainDigitBase
    }

    companion object {
        /** Size of the digit and of the flick word relative to the letter: as drawn before the plan existed. */
        const val DIGIT_RATIO = 0.5f
        const val HINT_RATIO = 0.46f
        const val MIN_HINT_DP = 8f
        const val MIN_DIGIT_DP = 6.5f
        const val MIN_LETTER_SCALE = 0.85f

        /** What the ink of Latin text reaches (cap height, ascenders, descenders), used when a font cannot be measured. */
        val LATIN = Ink(letterAbove = 0.74f, letterBelow = 0.23f, digitAbove = 0.74f, hintAbove = 0.76f, hintBelow = 0.24f, letterMid = 0.35f, digitAscent = 0.93f)
    }
}
