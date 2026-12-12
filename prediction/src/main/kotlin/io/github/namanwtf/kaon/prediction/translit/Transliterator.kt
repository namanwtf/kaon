package io.github.namanwtf.kaon.prediction.translit

/**
 * The Devanagari words for a word typed in Latin letters on "Hindi (Latin to Devanagari)": the table's words for that spelling
 * ([TranslitTable], so the common spelling wins: "hai" is है, "mein" and "me" are में), the rules' spelling ([LatinToDevanagari],
 * for a word the table does not have), and the words of longer spellings that start with what was typed ("namas" offers नमस्ते).
 * [table] may be null (not read yet, or damaged): the rules alone then.
 *
 * Scores are on the Zipf scale (the table's frequency / 32). The user's learning adds to a word ([choices]' `user`): a word they
 * picked before, or a word they taught the keyboard (a name written by the rules), so it comes first next time. That learning
 * belongs to the Devanagari word, not to a spelling, so it may reorder words of about the same frequency ("gaye": गये over
 * गए) but never lifts a word of the table above one of the same spelling that is [BOOST_REACH] or more more common: picking
 * डॉ for "dr" does not make "do" write डॉ in place of दो.
 *
 * The other Indian languages' layouts give their own table and rules ([rules]: [IndicRules.transliterate]); the default is
 * Hindi's [LatinToDevanagari], so Hindi is as before.
 */
class Transliterator(
    private val table: TranslitTable?,
    private val rules: (String) -> List<String> = LatinToDevanagari::transliterate,
) {

    /**
     * What a typed word gives.
     *
     * @property best the word a space writes: the best word of the table for exactly this spelling, or the rules' spelling (with
     *   the user's learning counted); null if the word cannot be written in Devanagari (not letters a-z)
     * @property ranked every word offered, best first, [best] first of all
     * @property bestFromTable true if [best] is a word of the table for exactly this spelling, false if only the rules wrote it
     */
    class Result(val best: String?, val ranked: List<String>, val bestFromTable: Boolean = false)

    private class Scored(val text: String, var score: Float, val writesTyped: Boolean, val fromTable: Boolean = false)

    /**
     * The choices for [typed] (any case), at most [max]. [user] gives the extra Zipf score the user's learning gives a Devanagari
     * word (0 for none).
     */
    fun choices(typed: String, max: Int, user: (String) -> Float = { 0f }): Result {
        if (max <= 0 || !LatinToDevanagari.accepts(typed)) return Result(null, emptyList())
        val all = LinkedHashMap<String, Scored>()
        fun put(word: String, score: Float, writesTyped: Boolean, fromTable: Boolean = false) {
            val s = all[word]
            if (s == null) {
                all[word] = Scored(word, score, writesTyped, fromTable)
            } else if (score > s.score && (writesTyped || !s.writesTyped)) {
                s.score = score // (a longer spelling never raises a word written for this one: what a space writes is judged here)
            }
        }
        val exact = table?.lookup(typed).orEmpty()
        for (e in exact) {
            val base = e.frequency / ZIPF
            // the user's learning stays below every word of this spelling that is far more common
            val ceiling = exact.filter { it.frequency / ZIPF >= base + BOOST_REACH }.minOfOrNull { it.frequency / ZIPF }
            val score = base + user(e.word)
            put(e.word, if (ceiling != null) minOf(score, maxOf(base, ceiling - CEILING_GAP)) else score, writesTyped = true, fromTable = true)
        }
        val ruled = rules(typed)
        for ((i, w) in ruled.withIndex()) {
            if (all.containsKey(w)) continue
            put(w, (if (i == 0) RULE_SCORE else RULE_SCORE - 0.5f) + user(w), writesTyped = true)
        }
        if (typed.length >= MIN_COMPLETION_PREFIX && table != null) {
            for (c in table.completions(typed, COMPLETIONS)) {
                put(c.entry.word, c.entry.frequency / ZIPF - COMPLETION_PENALTY + user(c.entry.word), writesTyped = false)
            }
        }
        val best = all.values.filter { it.writesTyped }.maxByOrNull { it.score }
        val ranked = ArrayList<String>(max)
        if (best != null) ranked += best.text
        for (s in all.values.sortedByDescending { it.score }) {
            if (ranked.size >= max) break
            if (s !== best) ranked += s.text
        }
        return Result(best?.text, ranked, best?.fromTable == true)
    }

    companion object {
        private const val ZIPF = 32f

        /** The rules' spelling of a word the table does not have: below every word of the table written that way. */
        const val RULE_SCORE = 1.0f

        /** A longer word ranks this much (Zipf) below a word of the same frequency written exactly as typed. */
        const val COMPLETION_PENALTY = 1.5f

        /** Longer words are offered from this many letters on. */
        const val MIN_COMPLETION_PREFIX = 2

        private const val COMPLETIONS = 6

        /** The user's learning lifts a word of the table above words of the same spelling up to this much more common (Zipf). */
        const val BOOST_REACH = 1.0f

        private const val CEILING_GAP = 0.01f
    }
}
