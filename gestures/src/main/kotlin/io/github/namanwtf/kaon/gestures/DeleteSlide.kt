package io.github.namanwtf.kaon.gestures

import kotlin.math.floor

/**
 * "Slide left from backspace to delete words" (0.1.7): the finger goes down on the delete key and slides left. Past the slop
 * the slide has begun (the hold repeat stops) but nothing is selected yet. The first word before the caret is selected
 * [FIRST_STEPS] of a step further, and every further step adds the word before it; sliding back right gives words back, and
 * back at the start nothing is selected. Lifting deletes the selection in one step. Pure: the caller passes the distances and
 * the text.
 *
 * How long a step is ([stepPx], longer since 0.1.7): one key width per word ([STEP_KEY_WIDTHS]), never less than
 * [MIN_STEP_DP], so a short slide means one word and each further word takes a clear, deliberate movement. At Normal
 * sensitivity that is 35.6 dp on a foldable's outer screen (keys 35.6 dp wide) and 54.5 dp unfolded (the comfortable width).
 * With the slop and the hysteresis the first word comes after about 1.2 key widths of travel on the outer screen (1.1
 * unfolded), the second after 2.2, the third after 3.2: a slide of 1.25 to 2 keys is one word, 2.5 to 3 two, 3.5 to 4 three.
 * Light divides the step by 1.25 and Firm by 0.8, as the other gestures (see [GestureSensitivity]). In a password field a unit
 * is one character, and a step is half a key width ([CHAR_STEP_KEY_WIDTHS], at least [MIN_CHAR_STEP_DP]).
 *
 * Why not shorter: in 0.1.7 a step was half a key width (18 dp on the outer screen), so the natural 3 to 4 keys a thumb slides
 * selected 5 to 7 words, a whole short message. The count follows the finger's position only, never its speed: a fast slide
 * whose samples jump several steps at once ends with the same words as a slow one to the same place, and nothing is added
 * beyond what the position says.
 */
object DeleteSlide {
    /** One more word per this many key widths of leftward travel (at Normal sensitivity). */
    const val STEP_KEY_WIDTHS = 1.0f

    /** A word step is never shorter than this (dp, at Normal sensitivity): narrow keys do not make the slide touchy. */
    const val MIN_STEP_DP = 30f

    /** In a password field: one more character per this many key widths, and never less than [MIN_CHAR_STEP_DP]. */
    const val CHAR_STEP_KEY_WIDTHS = 0.5f
    const val MIN_CHAR_STEP_DP = 16f

    /** The first unit is selected this fraction of a step past the slop (so a tap that drifts a little is still a tap). */
    const val FIRST_STEPS = 0.6f

    /** A step boundary must be passed by this fraction of a step before the count changes (a finger resting on it does not flicker). */
    const val HYSTERESIS = 0.15f

    /** The most units one slide selects. */
    const val MAX_UNITS = 64

    /**
     * The length of one step in pixels: [STEP_KEY_WIDTHS] of [keyWidthPx] for words, [CHAR_STEP_KEY_WIDTHS] for characters
     * ([byCharacter]), at least the dp floor, then scaled by the [sensitivity] (Light shorter, Firm longer).
     */
    fun stepPx(keyWidthPx: Float, density: Float, sensitivity: GestureSensitivity, byCharacter: Boolean): Float {
        val base = if (byCharacter) maxOf(CHAR_STEP_KEY_WIDTHS * keyWidthPx, MIN_CHAR_STEP_DP * density)
        else maxOf(STEP_KEY_WIDTHS * keyWidthPx, MIN_STEP_DP * density)
        return maxOf(1f, base / sensitivity.factor)
    }

    /** How far past the slop the first unit is selected, for a [step] from [stepPx]. */
    fun firstPx(step: Float): Float = FIRST_STEPS * step

    /**
     * How many units [travel] pixels of leftward travel select, given the [current] count: 0 until [first] beyond the [slop],
     * then 1, and one more per [step]. A count changes only once its boundary is passed by [HYSTERESIS] of a step. Only the
     * position counts: the answer for a travel is the same however fast the finger got there.
     */
    fun unitsFor(travel: Float, slop: Float, first: Float, step: Float, current: Int): Int {
        fun raw(t: Float): Int {
            val past = t - slop - first
            return if (past < 0f) 0 else (1 + floor(past / step).toInt()).coerceAtMost(MAX_UNITS)
        }
        val h = HYSTERESIS * step
        val up = raw(travel - h)
        if (up > current) return up
        val down = raw(travel + h)
        if (down < current) return down
        return current
    }

    /**
     * Fills [out] with the number of UTF-16 chars the first k units before the caret take, for k = 0.. (out[0] = 0) and returns
     * the largest k it could fill (the text before the caret may run out first; at most [MAX_UNITS] and out.size - 1).
     * A unit is a word by the rules of [DeleteWordLogic] (trailing spaces go with the word, a line break, an emoji or a
     * punctuation run on its own), or with [byCharacter] (password fields) one character: a whole grapheme cluster, so an
     * emoji or a surrogate pair is never split.
     */
    fun boundaries(textBeforeCursor: CharSequence, byCharacter: Boolean, out: IntArray): Int {
        if (out.isEmpty()) return -1
        out[0] = 0
        val limit = minOf(MAX_UNITS, out.size - 1)
        var end = textBeforeCursor.length
        var k = 0
        val prefix = Slice(textBeforeCursor, 0, end) // a view, so no unit copies the text before it
        while (k < limit && end > 0) {
            prefix.end = end
            val n = if (byCharacter) end - Graphemes.prevBoundary(textBeforeCursor, end)
            else DeleteWordLogic.charsToDelete(prefix)
            if (n <= 0) break
            end -= n
            k++
            out[k] = textBeforeCursor.length - end
        }
        return k
    }

    /** Chars [start] until [end] of [base], without copying them (sub-sequences are views too). */
    private class Slice(private val base: CharSequence, private val start: Int, var end: Int) : CharSequence {
        override val length: Int get() = end - start
        override fun get(index: Int): Char = base[start + index]
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = Slice(base, start + startIndex, start + endIndex)
        override fun toString(): String = base.subSequence(start, end).toString()
    }
}
