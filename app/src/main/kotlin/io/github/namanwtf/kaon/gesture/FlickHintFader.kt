package io.github.namanwtf.kaon.gesture

/**
 * The fade of the flick hints on the keys, one slot per key, without any Android: time comes in as a number so the
 * behaviour is tested exactly. Plain arrays, no allocation per step.
 *
 * [wanted] is what a flick inserts (set by the owner); [shown] is what is drawn at the moment and [level] its opacity 0..1.
 * When [wanted] differs from [shown] the shown word fades out first ([OUT_MS]) and only then does the new one take its place
 * and fade in ([IN_MS]): a word never changes in place, which would flicker as the user types.
 */
class FlickHintFader {
    var wanted = arrayOfNulls<String>(0)
        private set
    var shown = arrayOfNulls<String>(0)
        private set
    var level = FloatArray(0)
        private set

    private var changed = IntArray(0)
    private var swapped = BooleanArray(0)

    /** How many slots the last [step] touched; read them with [changedAt] and [swappedAt]. */
    var changedCount = 0
        private set

    fun changedAt(k: Int) = changed[k]

    /** True if the slot's shown word was replaced by that step (so anything derived from it, such as a fitted string, is stale). */
    fun swappedAt(k: Int) = swapped[k]

    /** Makes room for [n] slots (keeping nothing: a new page has new keys) and empties all of them. */
    fun reset(n: Int) {
        if (wanted.size < n) {
            wanted = arrayOfNulls(n)
            shown = arrayOfNulls(n)
            level = FloatArray(n)
            changed = IntArray(n)
            swapped = BooleanArray(n)
        } else {
            wanted.fill(null)
            shown.fill(null)
            level.fill(0f)
        }
        changedCount = 0
    }

    fun setWanted(i: Int, word: String?) {
        wanted[i] = word
    }

    /** Every slot of [wanted] is emptied (the words are about to be set again). */
    fun clearWanted(n: Int) {
        wanted.fill(null, 0, minOf(n, wanted.size))
    }

    /**
     * Advances the first [n] slots by [dtMs] milliseconds. With [visible] false nothing is wanted on screen (the words stay
     * in [wanted] for the gesture). Returns true while anything is still changing, i.e. another step is needed.
     */
    fun step(dtMs: Float, n: Int, visible: Boolean): Boolean {
        var more = false
        changedCount = 0
        for (i in 0 until minOf(n, wanted.size)) {
            val want = if (visible) wanted[i] else null
            val cur = level[i]
            var next = cur
            var swap = false
            if (shown[i] == want) {
                if (want != null && cur < 1f) next = minOf(1f, cur + dtMs / IN_MS)
            } else if (shown[i] != null && cur > 0f) {
                next = maxOf(0f, cur - dtMs / OUT_MS)
            } else {
                // nothing is showing any more: the new word takes the slot and fades in from the next step on
                shown[i] = want
                swap = true
            }
            if (swap || next != cur) {
                level[i] = next
                changed[changedCount] = i
                swapped[changedCount] = swap
                changedCount++
            }
            if (shown[i] != want || (want != null && level[i] < 1f)) more = true
        }
        return more
    }

    companion object {
        const val IN_MS = 180f
        const val OUT_MS = 90f
    }
}
