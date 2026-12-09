package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.TranslitTables
import io.github.namanwtf.kaon.ime.Transliteration

/**
 * The swipe words of "Hindi (Latin to Devanagari)" ([Transliteration]): its keys are Latin letters and its dictionary is the
 * Devanagari Hindi one, so the words a finger can draw there are the Latin spellings of the table ([TranslitTables]), each with
 * the frequency of its best word. The keyboard writes the swiped spelling's Devanagari word
 * ([io.github.namanwtf.kaon.ime.SuggestionProvider.swipeWords]). Every other layout gets [base]'s words, unchanged.
 */
class TranslitSwipeWordSource(private val base: SwipeWordSource, private val tables: TranslitTables) : SwipeWordSource {
    override fun isAvailable(languageId: String): Boolean =
        if (Transliteration.isLayout(languageId)) tables.isAvailable() else base.isAvailable(languageId)

    override fun load(languageId: String): List<Pair<String, Int>> {
        if (!Transliteration.isLayout(languageId)) return base.load(languageId)
        val t = tables.get() ?: return emptyList()
        val out = ArrayList<Pair<String, Int>>(t.size)
        t.forEachSpelling { s, f -> out += s to f }
        out.sortByDescending { it.second }
        return out
    }

    override fun version(languageId: String): Long = if (Transliteration.isLayout(languageId)) 0L else base.version(languageId)

    override fun offers(languageId: String, word: String): Boolean =
        if (Transliteration.isLayout(languageId)) true else base.offers(languageId, word)
}
