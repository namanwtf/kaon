package io.github.namanwtf.kaon.gestures

import kotlin.math.floor

/**
 * "Slide left from backspace to delete words" (0.1.7): the finger goes down on the delete key and slides left. Past the slop
 * the slide has begun (the hold repeat stops) but nothing is selected yet: the first word before the caret is selected one full
 * step ([STEP_KEY_WIDTHS] of a key width) further, so a tap that drifts a little is still a tap, and every further step adds
 * the word before it; sliding back right gives words back, and back at the start nothing is selected. Lifting deletes the selection in
 * one step. Pure: the caller passes the distances and the text.
 *
 * Half a key width per word: a thumb travels the 8 to 9 keys between the delete key and the left edge of the keyboard in one
 * comfortable slide, which gives 16 or more words, far more than a slide is used for, while each step is still wide enough
 * (18 dp on the outer screen, 27 dp unfolded) to stop on the word the user wants without a steady hand.
 */
object DeleteSlide {
    /** One more word per this many key widths of leftward travel. */
    const val STEP_KEY_WIDTHS = 0.5f

    /** A step boundary must be passed by this fraction of a step before the count changes (a finger resting on it does not flicker). */
    const val HYSTERESIS = 0.15f

    /** The most units one slide selects. */
    const val MAX_UNITS = 64

    /**
     * How many units [travel] pixels of leftward travel select, given the [current] count: 0 until one full [step] beyond the
     * [slop], then 1, and one more per [step]. A count changes only once its boundary is passed by [HYSTERESIS] of a step.
     */
    fun unitsFor(travel: Float, slop: Float, step: Float, current: Int): Int {
        fun raw(t: Float): Int = if (t < slop + step) 0 else floor((t - slop) / step).toInt().coerceAtMost(MAX_UNITS)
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
