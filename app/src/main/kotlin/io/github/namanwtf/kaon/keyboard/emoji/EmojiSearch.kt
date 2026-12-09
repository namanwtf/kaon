package io.github.namanwtf.kaon.keyboard.emoji

import java.text.Normalizer
import java.util.Locale

/**
 * Finds emoji by what they are called. Every word of a query must match a word of the emoji's name or one of its keywords,
 * as a whole word or as the start of one ("smi" finds "smile"); name words rank above keywords, whole words above
 * prefixes, and emoji with the same score keep the order of the panel. Letters are compared without case, and Latin, Greek
 * and Cyrillic letters without accents, so a language whose names carry accents can be searched without typing them. The
 * vowel signs and other marks of Indic, Arabic and Hebrew writing are part of their words (only the optional ones are
 * folded, see [fold]).
 *
 * With names in another language ([EmojiEntry.altName], "Emoji names in your language") both languages are searched, the
 * keyboard's own language first (see [scoreBoth]); a query that is an emoji's whole name ranks that emoji first. Without them (English, and every layout with the setting off) the scores are
 * exactly those of 0.1.13.
 */
class EmojiSearch(private val entries: List<EmojiEntry>, private val locale: Locale = Locale.ROOT) {
    private class Words(val name: Array<String>, val keywords: Array<String>, val altName: Array<String>, val altKeywords: Array<String>)

    private val words: Array<Words> = Array(entries.size) { i ->
        val e = entries[i]
        val altName = if (e.altName.isEmpty()) NONE else split(e.altName)
        val altKeywords = if (e.altKeywords.isEmpty()) NONE else e.altKeywords.flatMap { split(it).asList() }.distinct().toTypedArray()
        Words(split(e.name), e.keywords.flatMap { split(it).asList() }.distinct().toTypedArray(), altName, altKeywords)
    }

    /** Names in two languages: the scores of [scoreBoth]. */
    private val bilingual = words.any { it.altName.isNotEmpty() || it.altKeywords.isNotEmpty() }

    /** The best matches, best first, at most [limit]. [accept] drops emoji (those the font cannot draw). */
    fun search(query: String, limit: Int = MAX_RESULTS, accept: (EmojiEntry) -> Boolean = { true }): List<EmojiEntry> {
        val tokens = split(query)
        if (tokens.isEmpty()) return emptyList()
        val scored = ArrayList<Hit>()
        for (i in entries.indices) {
            val e = entries[i]
            val w = words[i]
            var total = 0
            var ok = true
            for (t in tokens) {
                val s = if (bilingual) scoreBoth(w, t) else score(w, t)
                if (s == 0) {
                    ok = false
                    break
                }
                total += s
            }
            if (!ok || !accept(e)) continue
            if (bilingual && tokens.contentEquals(w.name)) total += WHOLE_NAME
            else if (bilingual && tokens.contentEquals(w.altName)) total += WHOLE_ENGLISH_NAME
            scored += Hit(total, e, if (bilingual) w.name.size else 0, if (bilingual) specificity(w, tokens) else 0f)
        }
        scored.sortWith(ORDER)
        return scored.take(limit).map { it.entry }
    }

    /**
     * One result. With two languages an equal score goes to the emoji with the shorter name ("लाल दिल" before "दिल के आकार
     * वाली आँखों वाला मुस्काता चेहरा"), then to the one whose keywords are most nearly the query (the red heart's only
     * keyword is "दिल"); with one language both are 0, so the order is score and panel order as in 0.1.13.
     */
    private class Hit(val score: Int, val entry: EmojiEntry, val nameWords: Int, val specificity: Float)

    /** The share of the emoji's own keywords that are words of the query. */
    private fun specificity(w: Words, tokens: Array<String>): Float {
        if (w.keywords.isEmpty()) return 0f
        var n = 0
        for (k in w.keywords) if (k in tokens) n++
        return n.toFloat() / w.keywords.size
    }

    /** One language (0.1.13). */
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
        return best
    }

    /**
     * Two languages, the keyboard's own first. In this order, each band above the next: a whole word of the name; the start of
     * a word of the name; a whole word of the English name; a whole keyword; the start of a keyword; then the rest of English
     * in the order of 0.1.13 (the start of an English name word, an English keyword, the start of one). So "rot" on a German
     * keyboard finds "rotes Herz" before any keyword, "Boot" is a boat and not a boot, and "dog" still finds the dog (its
     * English name) before the "Hotdog".
     */
    private fun scoreBoth(w: Words, token: String): Int {
        var best = 0
        // no bonus for the first word of the keyboard's own names: whether a language puts the thing named first ("heart with
        // arrow") or last ("लाल दिल", red heart) differs, and the shorter name wins a tie instead (see [Hit])
        for (word in w.name) {
            val s = when {
                word == token -> LOCAL_NAME
                word.startsWith(token) -> LOCAL_NAME_START
                else -> 0
            }
            if (s > best) best = s
        }
        if (best >= LOCAL_NAME_START) return best
        var englishStart = 0
        for (k in w.altName.indices) {
            val word = w.altName[k]
            if (word == token) best = maxOf(best, if (k == 0) ENGLISH_NAME + 2 else ENGLISH_NAME)
            else if (word.startsWith(token)) englishStart = maxOf(englishStart, if (k == 0) ENGLISH_NAME_START + 2 else ENGLISH_NAME_START)
        }
        if (best >= ENGLISH_NAME) return best
        for (word in w.keywords) {
            val s = when {
                word == token -> LOCAL_KEYWORD
                word.startsWith(token) -> LOCAL_KEYWORD_START
                else -> 0
            }
            if (s > best) best = s
        }
        if (best >= LOCAL_KEYWORD_START) return best
        best = maxOf(best, englishStart)
        if (best >= ENGLISH_NAME_START) return best
        for (word in w.altKeywords) {
            val s = when {
                word == token -> ENGLISH_KEYWORD
                word.startsWith(token) -> ENGLISH_KEYWORD_START
                else -> 0
            }
            if (s > best) best = s
        }
        return best
    }

    private fun split(s: String): Array<String> = fold(s).split(SEPARATORS).filter { it.isNotEmpty() }.toTypedArray()

    /**
     * Lower case; the accents of Latin, Greek and Cyrillic letters dropped ("é" is "e", "й" is "и"); and in the other scripts
     * only what is optional in writing: the Devanagari nukta ("ज़" is "ज") and candrabindu (written as anusvara, "चाँद" is
     * "चांद"), the Arabic short vowels and tanwin, and the Hebrew points. Every other mark stays in its word: a vowel sign is
     * a letter's sound, not a decoration.
     */
    private fun fold(s: String): String {
        val lower = s.lowercase(locale)
        val d = Normalizer.normalize(lower, Normalizer.Form.NFD)
        val sb = StringBuilder(d.length)
        var baseFolds = false
        var i = 0
        while (i < d.length) {
            val cp = d.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            if (type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt()) {
                when {
                    type == Character.NON_SPACING_MARK.toInt() && baseFolds -> {} // an accent on a Latin, Greek or Cyrillic letter
                    cp == DEVANAGARI_NUKTA -> {}
                    cp == DEVANAGARI_CANDRABINDU -> sb.appendCodePoint(DEVANAGARI_ANUSVARA)
                    cp in ARABIC_VOWELS || cp == ARABIC_SUPERSCRIPT_ALEF -> {}
                    cp in HEBREW_POINTS -> {}
                    else -> sb.appendCodePoint(cp)
                }
                continue
            }
            if (Character.isLetter(cp)) {
                val script = Character.UnicodeScript.of(cp)
                baseFolds = script == Character.UnicodeScript.LATIN || script == Character.UnicodeScript.GREEK || script == Character.UnicodeScript.CYRILLIC
            } else {
                baseFolds = false
            }
            sb.appendCodePoint(cp)
        }
        return sb.toString()
    }

    companion object {
        const val MAX_RESULTS = 60
        private val NONE = emptyArray<String>()

        /** Words are letters, digits and the marks that belong to letters (the vowel signs of Devanagari, Arabic vowels). */
        private val SEPARATORS = Regex("[^\\p{L}\\p{M}\\p{N}]+")

        private val ORDER = compareBy<Hit> { -it.score }.thenBy { it.nameWords }.thenByDescending { it.specificity }.thenBy { it.entry.index }

        /** Added when the query is an emoji's whole name; for its whole English name a little, never past the next band. */
        private const val WHOLE_NAME = 30
        private const val WHOLE_ENGLISH_NAME = 5

        // the bands of [scoreBoth], each above the next even with its bonuses
        private const val LOCAL_NAME = 100
        private const val LOCAL_NAME_START = 90
        private const val ENGLISH_NAME = 80
        private const val LOCAL_KEYWORD = 70
        private const val LOCAL_KEYWORD_START = 60
        private const val ENGLISH_NAME_START = 50
        private const val ENGLISH_KEYWORD = 45
        private const val ENGLISH_KEYWORD_START = 40

        private const val DEVANAGARI_NUKTA = 0x093C
        private const val DEVANAGARI_CANDRABINDU = 0x0901
        private const val DEVANAGARI_ANUSVARA = 0x0902
        private val ARABIC_VOWELS = 0x064B..0x065F
        private const val ARABIC_SUPERSCRIPT_ALEF = 0x0670
        private val HEBREW_POINTS = 0x0591..0x05C7
    }
}
