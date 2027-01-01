package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.swipe.SwipeElisions
import java.util.concurrent.ConcurrentHashMap

/**
 * "Elided words in one swipe" (`KaonPrefs.Keys.SWIPE_ELISIONS`): on a layout of a language with elision (French, Italian,
 * Catalan) the swipe words of [base] with the glued forms added ("l'homme", "c'est", "dell'arte") and the heads that are hardly
 * ever words alone taken out ("qu"), as [SwipeElisions.words] makes them. Every other layout, and every layout with [enabled]
 * false, gets [base]'s words unchanged (0.1.39). The setting is part of [version], so the lexicon is built again (in the
 * background) when it changes; until then [offers] keeps a glued form of a lexicon built while it was on off the bar.
 *
 * Built on the swipe threads with the lexicon, once per change of the words: for French about 30 000 glued forms more.
 */
class ElidedSwipeWordSource(private val base: SwipeWordSource, private val enabled: () -> Boolean) : SwipeWordSource {
    /** Per language whose words were handed out with glued forms: the words of [base] with an apostrophe (a few hundred). */
    private val handedOut = ConcurrentHashMap<String, Set<String>>()

    private fun applies(languageId: String) = SwipeElisions.applies(KdicDictionaries.languageOf(languageId))

    override fun isAvailable(languageId: String): Boolean = base.isAvailable(languageId)

    override fun version(languageId: String): Long {
        val b = base.version(languageId)
        // odd with the glued forms, even without: the two never share a lexicon
        return if (enabled() && applies(languageId)) 2 * b + 1 else 2 * b
    }

    override fun load(languageId: String): List<Pair<String, Int>> {
        val words = base.load(languageId)
        if (!enabled() || !applies(languageId) || words.isEmpty()) return words
        handedOut[languageId] = words.mapNotNullTo(HashSet()) { (w, _) -> w.takeIf { it.indexOf('\'') >= 0 || it.indexOf('\u2019') >= 0 } }
        return SwipeElisions.words(KdicDictionaries.languageOf(languageId), words)
    }

    override fun offers(languageId: String, word: String): Boolean {
        if (!base.offers(languageId, word)) return false
        if (enabled()) return true
        val own = handedOut[languageId] ?: return true
        // the setting was turned off: a glued form this source added is not offered while the lexicon it is in is still used
        return word.indexOf('\'') < 0 || word in own || SwipeElisions.content(word, KdicDictionaries.languageOf(languageId)) == word
    }
}
