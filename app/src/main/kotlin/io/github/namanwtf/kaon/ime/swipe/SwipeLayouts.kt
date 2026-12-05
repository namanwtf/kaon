package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.swipe.SwipeLayout

/** Converts what the keyboard view publishes about its letter keys into the geometry the swipe engine consumes. */
object SwipeLayouts {
    /** A layout with fewer letter keys than this is a pad or a script the encoder cannot use; swipe typing stays off. */
    const val MIN_LETTERS = 10

    /**
     * Builds the engine layout from the letter keys in view coordinates. Keys whose label is not a single letter (clusters,
     * popups-only keys) and empty rectangles are skipped; duplicates are dropped by [SwipeLayout.fromKeyRects].
     * Returns null when too few usable letter keys remain.
     */
    fun fromGeometry(g: LetterKeyGeometry): SwipeLayout? {
        val n = g.letters.size
        if (n < MIN_LETTERS || g.left.size < n || g.top.size < n || g.right.size < n || g.bottom.size < n) return null
        val letters = CharArray(n)
        val left = FloatArray(n)
        val top = FloatArray(n)
        val right = FloatArray(n)
        val bottom = FloatArray(n)
        var m = 0
        for (i in 0 until n) {
            val s = g.letters[i]
            if (s.length != 1 || !s[0].isLetter()) continue
            if (!(g.right[i] > g.left[i] && g.bottom[i] > g.top[i])) continue
            letters[m] = s[0].lowercaseChar()
            left[m] = g.left[i]
            top[m] = g.top[i]
            right[m] = g.right[i]
            bottom[m] = g.bottom[i]
            m++
        }
        if (m < MIN_LETTERS) return null
        return try {
            SwipeLayout.fromKeyRects(letters.copyOf(m), left.copyOf(m), top.copyOf(m), right.copyOf(m), bottom.copyOf(m))
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
