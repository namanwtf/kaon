package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.swipe.SwipeKeyFolds
import io.github.namanwtf.kaon.swipe.SwipeLayout

/** Converts what the keyboard view publishes about its letter keys into the geometry the swipe engine consumes. */
object SwipeLayouts {
    /** A layout with fewer letter keys than this is a pad or a script the encoder cannot use; swipe typing stays off. */
    const val MIN_LETTERS = 10

    /**
     * Builds the engine layout from the letter keys in view coordinates. Keys whose label is not a single letter (clusters,
     * popups-only keys) and empty rectangles are skipped; duplicates are dropped by [SwipeLayout.fromKeyRects].
     * Returns null when too few usable letter keys remain.
     *
     * [everyKey] ("Swipe through every key", on an Indian-script InScript layout only, [SwipeKeyFolds]): the keys of the vowel
     * signs, the virama and the anusvara are swipe keys too, and a letter on a key's shift or long press folds onto that key
     * ([SwipeLayout.folds]). Off, and on every other layout, the layout is exactly the one of 0.1.39.
     */
    fun fromGeometry(g: LetterKeyGeometry, everyKey: Boolean = false): SwipeLayout? {
        val n = g.letters.size
        if (n < MIN_LETTERS || g.left.size < n || g.top.size < n || g.right.size < n || g.bottom.size < n) return null
        val indic = everyKey && SwipeKeyFolds.isIndicLayout(g.letters)
        val letters = CharArray(n)
        val texts = ArrayList<String>(n)
        val alternates = ArrayList<List<String>>(n)
        val left = FloatArray(n)
        val top = FloatArray(n)
        val right = FloatArray(n)
        val bottom = FloatArray(n)
        var m = 0
        for (i in 0 until n) {
            val s = g.letters[i]
            if (!SwipeKeyFolds.isSwipeKey(s, indic)) continue
            if (!(g.right[i] > g.left[i] && g.bottom[i] > g.top[i])) continue
            letters[m] = s[0].lowercaseChar()
            left[m] = g.left[i]
            top[m] = g.top[i]
            right[m] = g.right[i]
            bottom[m] = g.bottom[i]
            if (indic) {
                texts += s
                alternates += g.alternates.getOrNull(i).orEmpty()
            }
            m++
        }
        if (m < MIN_LETTERS) return null
        return try {
            val folds = if (indic) SwipeKeyFolds.folds(texts, alternates) else emptyMap()
            SwipeLayout.fromKeyRects(letters.copyOf(m), left.copyOf(m), top.copyOf(m), right.copyOf(m), bottom.copyOf(m), folds)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
