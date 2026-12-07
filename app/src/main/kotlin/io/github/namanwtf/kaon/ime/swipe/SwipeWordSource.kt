package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.WordFlags

/** Where swipe typing gets its words. */
interface SwipeWordSource {
    /** Cheap check: are there words for this layout id (such as "en_qwerty")? Swipe typing stays off when not. */
    fun isAvailable(languageId: String): Boolean

    /** (word, frequency 0..255) pairs. Called on the swipe worker thread; may take a few milliseconds. */
    fun load(languageId: String): List<Pair<String, Int>>

    /**
     * Changes when [load] would give other words (a word learned or forgotten, a setting changed): the lexicon is built again,
     * in the background, while the one built before is still used. Cheap.
     */
    fun version(languageId: String): Long = 0L

    /**
     * False for a word a lexicon built earlier may hold but that must not be offered any more (a learned word the user removed,
     * or every learned word once the setting is off): results are filtered with it at once, before the lexicon is built again.
     * Called on the swipe thread for the few words a swipe produces.
     */
    fun offers(languageId: String, word: String): Boolean = true
}

/**
 * The swipe lexicon's words are the prediction dictionary of the layout's language, so every language that has a dictionary
 * and a letter layout can swipe. Frequencies are the dictionary's own 0..255 values; words flagged offensive are left out
 * (a swipe never produces them), proper nouns and acronyms come with their capitals ("Paris", "NASA").
 *
 * The dictionary is shared with the suggestion provider ([KdicDictionaries]), so the file is read once.
 */
class KdicSwipeWordSource(private val dictionaries: KdicDictionaries) : SwipeWordSource {
    override fun isAvailable(languageId: String): Boolean = dictionaries.isAvailable(languageId)

    override fun load(languageId: String): List<Pair<String, Int>> =
        dictionaries.get(languageId)?.let { words(it) } ?: emptyList()

    companion object {
        /** The swipe words of [dictionary], most frequent first. */
        fun words(dictionary: KdicDictionary): List<Pair<String, Int>> {
            val out = ArrayList<Pair<String, Int>>(dictionary.wordCount)
            dictionary.forEachEntry { _, display, frequency, flags ->
                if (flags and WordFlags.OFFENSIVE == 0 && frequency > 0) out += display to frequency
            }
            out.sortByDescending { it.second }
            return out
        }
    }
}
