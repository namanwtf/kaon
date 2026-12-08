package io.github.namanwtf.kaon.keyboard.emoji

import java.text.Normalizer
import java.util.Locale

/**
 * Finds emoji by what they are called. Every word of a query must match a word of the emoji's name or one of its keywords,
 * as a whole word or as the start of one ("smi" finds "smile"); name words rank above keywords, whole words above
 * prefixes, and emoji with the same score keep the order of the panel. Letters are compared without case and accents, so
 * a language whose names carry accents can be searched without typing them.
 */
class EmojiSearch(private val entries: List<EmojiEntry>, private val locale: Locale = Locale.ROOT) {
    private class Words(val name: Array<String>, val keywords: Array<String>, val altName: Array<String>, val altKeywords: Array<String>)

    private val words: Array<Words> = Array(entries.size) { i ->
        val e = entries[i]
        val altName = if (e.altName.isEmpty()) NONE else split(e.altName)
        val altKeywords = if (e.altKeywords.isEmpty()) NONE else e.altKeywords.flatMap { split(it).asList() }.distinct().toTypedArray()
        Words(split(e.name), e.keywords.flatMap { split(it).asList() }.distinct().toTypedArray(), altName, altKeywords)
    }

    /** The best matches, best first, at most [limit]. [accept] drops emoji (those the font cannot draw). */
    fun search(query: String, limit: Int = MAX_RESULTS, accept: (EmojiEntry) -> Boolean = { true }): List<EmojiEntry> {
        val tokens = split(query)
        if (tokens.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, EmojiEntry>>()
        for (i in entries.indices) {
            val e = entries[i]
            var total = 0
            var ok = true
            for (t in tokens) {
                val s = score(words[i], t)
                if (s == 0) {
                    ok = false
                    break
                }
                total += s
            }
            if (ok && accept(e)) scored += total to e
        }
        scored.sortWith(compareBy<Pair<Int, EmojiEntry>> { -it.first }.thenBy { it.second.index })
        return scored.take(limit).map { it.second }
    }

    private fun score(w: Words, token: String): Int {
        var best = 0
        for (k in w.name.indices) {
            val word = w.name[k]
            val s = when {
                word == token -> if (k == 0) 105 else 100
                word.startsWith(token) -> if (k == 0) 85 else 80
                else -> 0
            }
            if (s > best) best = s
        }
        if (best >= 80) return best
        for (word in w.keywords) {
            val s = when {
                word == token -> 60
                word.startsWith(token) -> 40
                else -> 0
            }
            if (s > best) best = s
        }
        if (best >= 40) return best
        // the English words of an emoji named in another language: found too, after the words of that language (its English
        // name before its English keywords, as for the names themselves)
        for (word in w.altName) {
            val s = when {
                word == token -> 35
                word.startsWith(token) -> 25
                else -> 0
            }
            if (s > best) best = s
        }
        for (word in w.altKeywords) {
            val s = when {
                word == token -> 30
                word.startsWith(token) -> 20
                else -> 0
            }
            if (s > best) best = s
        }
        return best
    }

    private fun split(s: String): Array<String> = fold(s).split(SEPARATORS).filter { it.isNotEmpty() }.toTypedArray()

    private fun fold(s: String): String {
        val lower = s.lowercase(locale)
        val d = Normalizer.normalize(lower, Normalizer.Form.NFD)
        val sb = StringBuilder(d.length)
        for (c in d) if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) sb.append(c)
        return sb.toString()
    }

    companion object {
        const val MAX_RESULTS = 60
        private val NONE = emptyArray<String>()
        private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
    }
}
