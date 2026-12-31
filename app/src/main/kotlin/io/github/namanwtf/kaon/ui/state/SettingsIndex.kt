package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.settings.KaonPrefs
import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale
import kotlin.reflect.KProperty1

/**
 * One thing search can find, with every text already in the user's language (see [SettingsIndex.resolve]). Layout names are
 * added as items of their own, so they have no registry entry.
 */
class SearchItem(
    val id: String,
    val route: Route,
    val title: String,
    val summary: String?,
    val keywords: List<String>,
    /** The text of the row to scroll to, or null for a page. */
    val anchor: String?,
    val kind: SettingEntry.Kind,
    val group: String? = null,
    /** The row that has to be on for this one to exist, with the text to scroll to when it is off. */
    val revealedBy: Reveal? = null,
) {
    class Reveal(val anchor: String, val group: String?, val prop: KProperty1<KaonPrefs, Boolean>)

    /** What to scroll to: this row, or the switch that reveals it while that is off. */
    fun anchorFor(prefs: KaonPrefs): String? {
        val r = revealedBy
        return if (r != null && !r.prop.get(prefs)) r.anchor else anchor
    }

    /** The collapsible groups that have to be open so that [anchorFor] is on screen. */
    fun groupFor(prefs: KaonPrefs): String? {
        val r = revealedBy
        return if (r != null && !r.prop.get(prefs)) r.group else group
    }
}

/** A search result: the item, its score and where the query matched (for highlighting). */
class SearchHit(
    val item: SearchItem,
    val score: Int,
    val titleMarks: List<IntRange>,
    val summaryMarks: List<IntRange>,
)

/** What a search found: the best [hits] (at most the limit asked for) out of [total] matching rows. */
class SearchResults(val hits: List<SearchHit>, val total: Int)

/**
 * Settings search: pure Kotlin, no Android types. Matches what the user types against the title (best), the one-line
 * description, and the synonyms, ignoring case and accents. Every word typed has to match somewhere, so "key sound" finds
 * "Key sound" but not every setting with the word "key". Typing a word half way works ("vibr"), and a word with one letter
 * wrong still finds its target ("vibrte") from four letters up.
 *
 * Scores are in bands so that a title always beats a description and a description always beats a synonym: [TITLE],
 * [SUMMARY] and [KEYWORD] are far enough apart that the position inside a band never lifts a result over the next band.
 */
class SettingsIndex(items: List<SearchItem>) {

    private class Row(val item: SearchItem, val order: Int) {
        val title = fold(item.title)
        val summary = item.summary?.let(::fold)
        val keywords = item.keywords.map(::fold)
    }

    private val rows = items.mapIndexed { i, it -> Row(it, i) }

    val size: Int get() = rows.size

    /** The best [limit] results for [query]; see [find] for the number there would be without the limit. */
    fun search(query: String, limit: Int = MAX_RESULTS): List<SearchHit> = find(query, limit).hits

    /**
     * What a query finds. Every word typed should match: when some row matches all of them, only such rows are returned. When
     * none does (a question such as "how to change the theme", or one word that means nothing here), the rows that match the
     * most words are returned instead, so one stray word does not hide the answer. Little filler words ("how", "to", "the",
     * "turn", "off") are left out when something else was typed.
     */
    fun find(query: String, limit: Int = MAX_RESULTS): SearchResults {
        val terms = searchTerms(query)
        if (terms.isEmpty()) return SearchResults(emptyList(), 0)
        val found = ArrayList<SearchHit>()
        var most = 0
        for (row in rows) {
            val h = hit(row, terms) ?: continue
            if (h.matched > most) {
                most = h.matched
                found.clear()
            }
            if (h.matched == most) found += h.hit
        }
        // best first; among equals the shorter title (the more precise setting), then the order of the registry
        found.sortWith(compareByDescending<SearchHit> { it.score }.thenBy { it.item.title.length }.thenBy { rowOrder(it) })
        return SearchResults(if (found.size > limit) found.subList(0, limit) else found, found.size)
    }

    private val orderOf = rows.associate { it.item to it.order }
    private fun rowOrder(h: SearchHit) = orderOf[h.item] ?: Int.MAX_VALUE

    private class Scored(val hit: SearchHit, val matched: Int)

    /** How well [row] matches: the words that match nothing are skipped, and [Scored.matched] says how many did. */
    private fun hit(row: Row, terms: List<String>): Scored? {
        var total = 0
        var matched = 0
        val titleMarks = ArrayList<IntRange>()
        val summaryMarks = ArrayList<IntRange>()
        for (term in terms) {
            var best = 0
            var titleRange: IntRange? = null
            var summaryRange: IntRange? = null

            val t = match(row.title, term)
            if (t != null) {
                best = TITLE + t.quality
                titleRange = t.range
            }
            if (best < SUMMARY) {
                val s = row.summary?.let { match(it, term) }
                if (s != null) {
                    best = SUMMARY + s.quality
                    summaryRange = s.range
                }
            }
            if (best < KEYWORD) {
                var k = 0
                for (kw in row.keywords) {
                    val m = match(kw, term, allowSubstring = true) ?: continue
                    // a synonym that is the whole word typed is the strongest
                    val q = if (kw == term) KEYWORD_EXACT else m.quality
                    if (q > k) k = q
                }
                if (k > 0) best = KEYWORD + k
            }
            if (best == 0 && term.length >= FUZZY_MIN) {
                // one letter wrong: only against whole words of the title and the synonyms
                val w = fuzzyWord(row.title, term)
                if (w != null) {
                    best = FUZZY
                    titleRange = w
                } else if (row.keywords.any { kw -> words(kw).any { within(it.first, term) } }) {
                    best = FUZZY - 10
                }
            }
            if (best == 0) continue
            matched++
            total += best
            titleRange?.let { titleMarks += it }
            summaryRange?.let { summaryMarks += it }
        }
        if (matched == 0) return null
        return Scored(SearchHit(row.item, total, merge(titleMarks), merge(summaryMarks)), matched)
    }

    private class Match(val range: IntRange, val quality: Int)

    /** Where [term] occurs in [text] (already folded): at the start, at the start of a word, or inside a word. */
    private fun match(text: String, term: String, allowSubstring: Boolean = true): Match? {
        if (text.isEmpty()) return null
        if (text.startsWith(term)) {
            val whole = text.length == term.length || !isWordChar(text[term.length])
            return Match(0 until term.length, if (whole) Q_WHOLE_START else Q_START)
        }
        var from = 0
        while (true) {
            val i = text.indexOf(term, from)
            if (i < 0) break
            if (!isWordChar(text[i - 1])) {
                val whole = i + term.length == text.length || !isWordChar(text[i + term.length])
                return Match(i until i + term.length, if (whole) Q_WHOLE_WORD else Q_WORD)
            }
            from = i + 1
        }
        if (isThai(term)) {
            // Thai has no spaces: a word starts where the word breaker says, so that สี (colour) is found in ธีมและสี, not in เสียง
            var breaker: BreakIterator? = null
            from = 0
            while (true) {
                val i = text.indexOf(term, from)
                if (i < 0) break
                val b = breaker ?: BreakIterator.getWordInstance(THAI).also { it.setText(text); breaker = it }
                if (b.isBoundary(i) && b.isBoundary(i + term.length)) return Match(i until i + term.length, Q_WHOLE_WORD)
                from = i + 1
            }
        }
        if (allowSubstring && term.length >= SUBSTRING_MIN) {
            val i = text.indexOf(term)
            if (i >= 0) return Match(i until i + term.length, Q_INSIDE)
        }
        return null
    }

    private fun fuzzyWord(text: String, term: String): IntRange? {
        for ((w, start) in words(text)) if (within(w, term)) return start until start + w.length
        return null
    }

    companion object {
        const val MAX_RESULTS = 30

        // The bands. The span of the quality inside a band (at most 90) is below the gap between bands (100 or more).
        private const val TITLE = 1000
        private const val SUMMARY = 500
        private const val KEYWORD = 200
        private const val FUZZY = 100

        private const val Q_WHOLE_START = 90
        private const val Q_START = 80
        private const val Q_WHOLE_WORD = 70
        private const val Q_WORD = 60
        private const val Q_INSIDE = 40
        private const val KEYWORD_EXACT = 100

        private const val SUBSTRING_MIN = 3
        private const val FUZZY_MIN = 4
        private const val MAX_TERMS = 6

        /** A query is cut here: nobody types a longer one on purpose. */
        const val MAX_QUERY = 100

        /**
         * Lower case, accents removed, one character in and one out so that positions in the result match the original text.
         * Letters that are not an accent on another letter (o with a stroke, ae, l with a stroke, sharp s ...) become the plain
         * letter they are usually typed as, so "stroem" or "grosse" are not needed to find them.
         */
        fun fold(s: String): String {
            val out = StringBuilder(s.length)
            for (c in s) {
                val base = when {
                    c.code < 128 -> c
                    else -> PLAIN[c] ?: Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first()
                }
                out.append(base.lowercaseChar())
            }
            return out.toString()
        }

        private val PLAIN: Map<Char, Char> = mapOf(
            'ø' to 'o', 'Ø' to 'o', 'æ' to 'a', 'Æ' to 'a', 'œ' to 'o', 'Œ' to 'o', 'ł' to 'l', 'Ł' to 'l',
            'đ' to 'd', 'Đ' to 'd', 'ð' to 'd', 'Ð' to 'd', 'þ' to 't', 'Þ' to 't', 'ß' to 's', 'ı' to 'i',
        )

        /** Part of a word: a letter or digit, or a mark that belongs to the letter before it (Devanagari vowel signs, Arabic diacritics). */
        fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> false
        }

        /**
         * The words of a query: the first [MAX_QUERY] characters, folded, split at anything that is not part of a word, without
         * repeats. Thai has no spaces between words, so a run of Thai letters is kept whole and also split into its words
         * (Android's word breaker, which knows Thai), so that "เปลี่ยนแป้นพิมพ์" finds the rows that name only "แป้นพิมพ์".
         * Every other script is split as before.
         */
        fun terms(query: String): List<String> {
            val text = fold(query.take(MAX_QUERY))
            val out = LinkedHashSet<String>()
            var i = 0
            while (i < text.length) {
                if (isWordChar(text[i])) {
                    var j = i
                    while (j < text.length && isWordChar(text[j])) j++
                    val run = text.substring(i, j)
                    out += run
                    if (isThai(run)) out += thaiWords(run)
                    i = j
                } else i++
            }
            return out.take(MAX_TERMS)
        }

        /** Whether [s] has a Thai letter (the Thai block, U+0E00 to U+0E7F). */
        fun isThai(s: String): Boolean = s.any { it in '\u0E00'..'\u0E7F' }

        private fun thaiWords(run: String): List<String> {
            val out = ArrayList<String>()
            val breaker = BreakIterator.getWordInstance(THAI)
            breaker.setText(run)
            var start = breaker.first()
            var end = breaker.next()
            while (end != BreakIterator.DONE) {
                val w = run.substring(start, end)
                if (w.length < run.length && w.any { isWordChar(it) }) out += w
                start = end
                end = breaker.next()
            }
            return out
        }

        private val THAI: Locale = Locale.forLanguageTag("th")

        /** [terms] without the filler words ("how to change the ..."), unless nothing else was typed. */
        fun searchTerms(query: String): List<String> {
            val all = terms(query)
            val content = all.filterNot { it in FILLER }
            return content.ifEmpty { all }
        }

        /** Words that say "I want to" and not what: left out of a search that has other words. */
        private val FILLER = setOf(
            "a", "an", "the", "to", "of", "in", "on", "off", "for", "my", "me", "i", "it", "is", "be", "do", "does", "can", "could",
            "how", "what", "where", "which", "would", "should", "please", "like", "want", "need", "with", "and", "or", "this", "that",
            "turn", "change", "set", "make", "use", "switch", "enable", "disable", "show", "find", "get",
        )

        private fun words(text: String): List<Pair<String, Int>> {
            val out = ArrayList<Pair<String, Int>>()
            var i = 0
            while (i < text.length) {
                if (isWordChar(text[i])) {
                    var j = i
                    while (j < text.length && isWordChar(text[j])) j++
                    out += text.substring(i, j) to i
                    i = j
                } else i++
            }
            return out
        }

        /** True when [a] and [b] are the same but for one letter added, dropped, changed or two neighbours swapped. */
        fun within(a: String, b: String): Boolean {
            if (a == b) return true
            if (kotlin.math.abs(a.length - b.length) > 1) return false
            var i = 0
            while (i < a.length && i < b.length && a[i] == b[i]) i++
            if (i == a.length || i == b.length) return true // one is the other plus one letter at the end
            return when {
                a.length == b.length ->
                    a.substring(i + 1) == b.substring(i + 1) ||
                        (i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.substring(i + 2) == b.substring(i + 2))
                a.length > b.length -> a.substring(i + 1) == b.substring(i)
                else -> b.substring(i + 1) == a.substring(i)
            }
        }

        private fun merge(ranges: List<IntRange>): List<IntRange> {
            if (ranges.size < 2) return ranges
            val sorted = ranges.sortedBy { it.first }
            val out = ArrayList<IntRange>()
            var cur = sorted[0]
            for (r in sorted.drop(1)) {
                if (r.first <= cur.last + 1) cur = cur.first..maxOf(cur.last, r.last) else { out += cur; cur = r }
            }
            out += cur
            return out
        }

        /**
         * The items of [entries] with their texts in the user's language. [text] looks a string resource up; [available]
         * decides which entries exist on this phone (see [SettingEntry.available]).
         */
        fun resolve(
            entries: List<SettingEntry>,
            text: (Int) -> String,
            available: (SettingEntry) -> Boolean,
        ): List<SearchItem> {
            val byId = entries.associateBy { it.id }
            val out = ArrayList<SearchItem>(entries.size)
            for (e in entries) {
                if (!e.searchable || !available(e)) continue
                val parent = e.revealedBy?.let { r -> byId[r.parentId]?.let { p -> r to p } }
                out += SearchItem(
                    id = e.id,
                    route = e.route,
                    title = text(e.title),
                    summary = e.summary?.let(text),
                    keywords = e.keywords?.let { splitKeywords(text(it)) }.orEmpty(),
                    anchor = e.anchorRes?.let(text),
                    kind = e.kind,
                    group = e.group,
                    revealedBy = parent?.let { (r, p) -> SearchItem.Reveal(text(p.anchorRes ?: p.title), p.group, r.prop) },
                )
            }
            return out
        }

        fun splitKeywords(raw: String): List<String> = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
}
