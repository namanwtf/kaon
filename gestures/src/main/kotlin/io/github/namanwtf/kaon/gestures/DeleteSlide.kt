package io.github.namanwtf.kaon.gestures

import kotlin.math.floor

/**
 * "Slide left from backspace to delete words" (0.1.7): the finger goes down on the delete key and slides left. Past the slop
 * the slide has begun (the hold repeat stops) but nothing is selected yet. The first word before the caret is selected
 * [FIRST_STEPS] of a step further, and every further step adds the word before it; sliding back right gives words back, and
 * back at the start nothing is selected. Lifting deletes the selection in one step. Pure: the caller passes the distances and
 * the text.
 *
 * Distances are counted in keys crossed: the key pitch, the distance from the centre of one letter key to the centre of the
 * next (the drawn key and the gap; 40.5 dp on a foldable's outer screen, 59.5 dp unfolded at the comfortable width). A step
 * ([stepPx], longer since 0.1.7) is one key ([STEP_KEYS]), at least [MIN_STEP_DP] and at most [MAX_STEP_DP] (a phone
 * sideways or an unfolded keyboard at full width has keys 85 dp apart: a key each would be a long slide), then scaled by the
 * sensitivity (Light divides it by 1.25, Firm by 0.8, as the other gestures; see [GestureSensitivity]). At Normal, with the slop and
 * the hysteresis, the first word comes after about 1.1 to 1.2 keys crossed, the second after 2.1 to 2.2, the third after
 * 3.1 to 3.2: a slide across 1.25 to 2 keys is one word, 3 keys two, 4 keys three.
 *
 * In a password field a unit is one character: a step is half a key ([CHAR_STEP_KEYS], at least [MIN_CHAR_STEP_DP]) and the
 * first character comes one whole step past the slop ([FIRST_CHAR_STEPS]), as in 0.1.7, so a tap that drifts is no more
 * likely to select one.
 *
 * Why not shorter: in 0.1.7 a step was half a drawn key width (18 dp on the outer screen) and the first word a whole step
 * past the slop, so the 3 to 4 keys a thumb naturally slides selected 5 to 7 words, a whole short message. The count follows
 * the finger's position only, never its speed: a fast slide whose samples jump several steps at once ends with the same
 * words as a slow one to the same place, and nothing is added beyond what the position says.
 */
object DeleteSlide {
    /** One more word per this many keys crossed (key pitches) of leftward travel, at Normal sensitivity. */
    const val STEP_KEYS = 1.0f

    /** A word step is never shorter than this (dp, at Normal sensitivity): narrow keys do not make the slide touchy. */
    const val MIN_STEP_DP = 30f

    /** No step is longer than this (dp, at Normal; the sensitivity scales it): wide keys (landscape, full width unfolded) need no long slide. */
    const val MAX_STEP_DP = 64f

    /** In a password field: one more character per this many keys crossed, and never less than [MIN_CHAR_STEP_DP]. */
    const val CHAR_STEP_KEYS = 0.5f
    const val MIN_CHAR_STEP_DP = 16f

    /** The first word is selected this fraction of a step past the slop (so a tap that drifts a little is still a tap). */
    const val FIRST_STEPS = 0.65f

    /** The first character (password field) is selected one whole step past the slop, as in 0.1.7. */
    const val FIRST_CHAR_STEPS = 1.0f

    /** A step boundary must be passed by this fraction of a step before the count changes (a finger resting on it does not flicker). */
    const val HYSTERESIS = 0.15f

    /** The most units one slide selects. */
    const val MAX_UNITS = 64

    /**
     * The length of one step in pixels, for keys [keyPitchPx] apart (centre to centre): [STEP_KEYS] of it for words,
     * [CHAR_STEP_KEYS] for characters ([byCharacter]), at least the dp floor and at most [MAX_STEP_DP], then scaled by the
     * [sensitivity] (Light shorter, Firm longer; so Firm reaches 80 dp on wide keys).
     */
    fun stepPx(keyPitchPx: Float, density: Float, sensitivity: GestureSensitivity, byCharacter: Boolean): Float {
        val base = if (byCharacter) maxOf(CHAR_STEP_KEYS * keyPitchPx, MIN_CHAR_STEP_DP * density)
        else maxOf(STEP_KEYS * keyPitchPx, MIN_STEP_DP * density)
        return (base.coerceAtMost(MAX_STEP_DP * density) / sensitivity.factor).coerceAtLeast(1f)
    }

    /** How far past the slop the first unit is selected, for a [step] from [stepPx]. */
    fun firstPx(step: Float, byCharacter: Boolean): Float = (if (byCharacter) FIRST_CHAR_STEPS else FIRST_STEPS) * step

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
