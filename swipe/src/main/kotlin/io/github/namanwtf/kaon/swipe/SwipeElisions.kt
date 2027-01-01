/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import java.util.Locale

/**
 * "Elided words in one swipe" (French, Italian, Catalan): a word glued to the article, pronoun or preposition before it by an
 * apostrophe ("l'homme", "c'est", "qu'il", "dell'arte", "c'è", "l'any") can be swiped in one stroke through all its letters.
 *
 * The dictionaries hold the words, not the glued forms (they are built from text split at the apostrophe), so a stroke through
 * l-h-o-m-m-e found nothing, and one through c-e-s-t found the apostrophe-less "cest" of chat text. [words] adds to the swipe
 * words of such a language, for each elision head, the words it is glued to, at the dictionary frequency of the word lowered
 * by the head's offset (32 units are a factor of ten): heads before a noun ("l", "d", "dell") take every word that starts
 * with a vowel or an h except a list of frequent words that never follow one ("et", "avec"; "anche"); the others ("c", "j",
 * "n", "qu") only the words listed for them ("c'est", "j'ai", "qu'il"). The lists and offsets come from counts of Common Voice
 * text (tools/dicts/swipe_elisions.py, [SwipeElisionData]). A head that is in the dictionary but is nearly always a head
 * ("qu", "jusqu", "dell") is no longer a swipe on its own: "qui" was read as "qu".
 *
 * [prior] reads a glued word by its word in the sentence context ("de l'homme" as "de homme", as the next-word data counts
 * it), and [content] gives the word after the head for the word before the next swipe.
 *
 * Off (or in any other language), the swipe words and the context are those of Kaon 0.1.39.
 */
object SwipeElisions {
    /** One elision head: [offset] lowers the frequency of the word after it; [words] null takes any word but [never]. */
    private class Head(val head: String, val offset: Int, val words: Set<String>?, val never: Set<String>)

    private class Rules(val heads: List<Head>, val alone: Set<String>, val behind: Set<String>)

    private fun set(s: String?): Set<String> = s.orEmpty().split(' ').filter { it.isNotEmpty() }.toHashSet()

    private val rules: Map<String, Rules> by lazy {
        SwipeElisionData.HEADS.mapValues { (lang, heads) ->
            val shared = set(SwipeElisionData.NEVER[lang])
            Rules(
                heads.map { (h, off, list) ->
                    Head(h, off, list?.let { set(it) }, SwipeElisionData.NEVER["$lang/$h"]?.let { set(it) } ?: shared)
                },
                set(SwipeElisionData.ALONE[lang]),
                set(SwipeElisionData.BEHIND[lang]),
            )
        }
    }

    /** The dictionary languages with elided words: French, Italian, Catalan. */
    val LANGUAGES: Set<String> get() = SwipeElisionData.HEADS.keys

    fun applies(language: String): Boolean = language in SwipeElisionData.HEADS

    /**
     * The least frequency of a word that gets glued forms: rarer words (about a tenth of French ones) gain nothing on the tuning
     * sentences and would cost a fifth of the word tree.
     */
    private const val MIN_BASE = 90

    private const val VOWELS = "aeiouyhàâäéèêëîïôöùûüœæáíóúìò"

    /** The keys of [word] on a keyboard of the letters a to z (accents and apostrophes off), as the lexicon folds it. */
    private fun keys(word: String): String = WordFolding.fold(word) { if (it in 'a'..'z') 0 else -1 } ?: word

    /**
     * The swipe words [words] ((word, frequency 1..255), as the swipe word source gives them) of dictionary language
     * [language] with the glued forms added and the heads that are nearly never words left out; [words] itself for a language
     * without elision.
     *
     * A glued form on the same keys as a word of the list ("l'a" and "la", "l'une" and "lune", "c'est" and "cest") comes
     * after it (one frequency step below), unless the text counted shows the glued form more often ("cest", "lune": the
     * BEHIND list), where it comes first (one step above). A glued form already in the list keeps the higher frequency.
     */
    fun words(language: String, words: List<Pair<String, Int>>): List<Pair<String, Int>> = words(language, words, MIN_BASE)

    /** [words] with the glued forms of words of frequency [minBase] or more only (the lab compares floors). */
    internal fun words(language: String, words: List<Pair<String, Int>>, minBase: Int): List<Pair<String, Int>> {
        val r = rules[language] ?: return words
        val locale = Locale.forLanguageTag(language)
        val out = ArrayList<Pair<String, Int>>(words.size * 3 / 2)
        // the highest frequency of the words on each path: of those the glued forms go after, and of those they go before
        val ahead = HashMap<String, Int>(words.size * 2)
        val behind = HashMap<String, Int>()
        for (p in words) {
            val low = p.first.lowercase(locale)
            if (low in r.alone) continue
            out += p
            val k = keys(p.first)
            val m = if (low in r.behind) behind else ahead
            if ((m[k] ?: 0) < p.second) m[k] = p.second
        }
        for ((w, f) in words) {
            if (f <= 0 || f < minBase || w.isEmpty() || w.indexOf('\'') >= 0 || w.indexOf('\u2019') >= 0) continue
            val low = w.lowercase(locale)
            if (VOWELS.indexOf(low[0]) < 0) continue
            var k: String? = null
            for (h in r.heads) {
                val takes = if (h.words == null) low !in h.never else low in h.words
                if (!takes) continue
                var g = (f + h.offset).coerceIn(1, 255)
                if (k == null) k = keys(w)
                val path = h.head + k
                behind[path]?.let { g = maxOf(g, (it + 1).coerceAtMost(255)) }
                ahead[path]?.let { g = minOf(g, (it - 1).coerceAtLeast(1)) }
                // every form of the word as the dictionary spells it ("l'Europe", "d'Italia")
                out += (h.head + "'" + w) to g
            }
        }
        return out
    }

    /**
     * Every elision head of each language, as the keyboard splits a typed word (the app's `Elision`, kept equal by a test),
     * also those too rare in the counted text to get words of their own here.
     */
    val ELISION_HEADS: Map<String, Set<String>> = mapOf(
        "fr" to setOf("l", "d", "j", "n", "s", "c", "m", "t", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu", "presqu", "quelqu"),
        "it" to setOf(
            "l", "un", "dell", "nell", "sull", "all", "dall", "quest", "quell", "c", "v", "m", "t", "s", "d", "anch", "com",
            "dov", "cos", "sant", "bell", "quant", "tutt", "nient", "gl",
        ),
        "ca" to setOf("l", "d", "m", "t", "s", "n"),
    )

    /**
     * [surface] without its elision head ("l'homme" -> "homme", "L’Europe" -> "Europe"); [surface] when it has none or
     * [language] has no elision. A lone head ("l'") gives "".
     */
    fun content(surface: String, language: String): String {
        val heads = ELISION_HEADS[language] ?: return surface
        val at = surface.indexOfFirst { it == '\'' || it == '\u2019' }
        if (at < 1) return surface
        val head = surface.substring(0, at).lowercase(Locale.ROOT)
        return if (head in heads) surface.substring(at + 1) else surface
    }

    /**
     * [base] asked about a glued word by the word after its head ("l'homme" as "homme"), as the next-word data counts it; [base]
     * itself for a language without elision.
     */
    fun prior(base: SwipePrior?, language: String): SwipePrior? {
        if (base == null || !applies(language)) return base
        return ElidedPrior(base, language)
    }

    private class ElidedPrior(val base: SwipePrior, val language: String) : SwipePrior {
        override fun bonus(surface: String, freq: Int): Double = base.bonus(content(surface, language), freq)
    }
}
