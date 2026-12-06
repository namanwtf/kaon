package io.github.namanwtf.kaon.prediction

/**
 * A short-lived ranking boost for words the user has just been typing. It lives in memory only: nothing is ever written to
 * disk, and it is gone when the keyboard's process ends. It makes a rare word that was typed a minute ago easier to find
 * again ("Zanzibar" typed twice is offered on "Za") without teaching the keyboard anything permanent.
 *
 * Each [use] adds one unit to a word's weight; weights halve every [halfLifeMs]. The boost is
 * `maxBoost * min(1, perUse * weight)`: small (below one Zipf point, about a 10x frequency difference), capped, and
 * gone about an hour after the last use. At most [maxWords] words are kept; the least recently typed go first.
 *
 * Not a learning feature: it never decides what is a word, and the engine applies it only to words of the dictionaries,
 * so a typo the user typed twice is never offered because of it. Thread safe.
 *
 * @param clock milliseconds; any steady clock (injectable for tests)
 */
class SessionBoost(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val halfLifeMs: Long = 15 * 60_000L,
    private val maxBoost: Float = 0.9f,
    private val perUse: Float = 0.45f,
    private val maxWords: Int = 200,
) {
    private class Entry(var weight: Float, var at: Long)

    private val words = HashMap<String, Entry>()
    private var enabled = true

    /** False: [use] does nothing (incognito and password fields). The boost already held still applies when asked for. */
    @get:Synchronized
    @set:Synchronized
    var recording: Boolean
        get() = enabled
        set(value) {
            enabled = value
        }

    /** The user finished [word] (lower-cased by the caller with the dictionary's rules). */
    @Synchronized
    fun use(word: String) {
        if (!enabled || word.length < 2 || word.length > MAX_LENGTH) return
        val now = clock()
        val e = words[word]
        if (e == null) {
            words[word] = Entry(1f, now)
            if (words.size > maxWords) words.entries.minByOrNull { it.value.at }?.let { words.remove(it.key) }
        } else {
            e.weight = decayed(e, now) + 1f
            e.at = now
        }
    }

    /** The boost for [word], in Zipf-scale score points: 0 for a word that was not typed lately. */
    @Synchronized
    fun boostFor(word: String): Float {
        if (words.isEmpty()) return 0f
        val e = words[word] ?: return 0f
        val w = decayed(e, clock())
        if (w < MIN_WEIGHT) return 0f
        return maxBoost * minOf(1f, perUse * w)
    }

    /** Forgets one word (the user removed it from what is learned). */
    @Synchronized
    fun forget(word: String) {
        words.remove(word)
    }

    /** Forgets everything (the language changed, or the keyboard is released, or the learned words were cleared). */
    @Synchronized
    fun clear() {
        words.clear()
    }

    @get:Synchronized
    val size: Int get() = words.size

    private fun decayed(e: Entry, now: Long): Float {
        val age = (now - e.at).coerceAtLeast(0L)
        return if (age == 0L) e.weight else e.weight * Math.pow(0.5, age.toDouble() / halfLifeMs).toFloat()
    }

    private companion object {
        const val MAX_LENGTH = 32

        /** Below this weight a word counts as not typed lately. */
        const val MIN_WEIGHT = 0.05f
    }
}
