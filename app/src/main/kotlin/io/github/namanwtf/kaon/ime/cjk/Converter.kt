package io.github.namanwtf.kaon.ime.cjk

/**
 * Kana to kanji (Japanese) or Pinyin to characters (Chinese) with a [ConversionDictionary] (docs/CJK.md). Pure and stateless;
 * a call takes well under a millisecond for a word and a few milliseconds for a long sentence (ConverterTest measures it).
 *
 * The best conversion of the whole reading is the cheapest path through the lattice of every word whose reading is a piece of
 * it (Viterbi): a word's own cost plus, for Japanese, the cost of its part of speech following the one before (Mozc's
 * connection costs), or for Chinese a fixed cost per word (fewer, longer words win). A piece no word covers is kept as typed
 * (Japanese: the kana; Chinese: the conversion stops there, and the letters after it stay to be typed on).
 *
 * **Learned** conversions (the words the user picked for a reading, `learned`: reading to word) come first for exactly their
 * reading, and in a longer reading their piece costs less than any word of the dictionary for it, so a sentence takes them too.
 *
 * **Chinese** also reads: an apostrophe the user typed between syllables (xi'an: the dictionary keeps such words under their
 * reading with the apostrophe, and an apostrophe is otherwise only a break between two words), and the initials of words'
 * syllables (zg for 中国, nh for 你好: a reading of consonants only is looked up in capitals, where the dictionary keeps its
 * words by their initials; a reading with a vowel is syllables, so a syllable being typed is never taken for initials). [variant] (Traditional characters, [Variant]) rewrites what the dictionary gives, never a learned word.
 */
class Converter(
    private val dict: ConversionDictionary,
    private val japanese: Boolean,
    private val variant: ConversionDictionary? = null,
) {

    /** A candidate: [text] replaces the first [covers] characters of the reading. */
    data class Result(val text: String, val covers: Int)

    private val maxWord = if (japanese) MAX_WORD else MAX_WORD_CHINESE

    /** [raw]: written as it is (a learned word, a piece kept as typed); else the dictionary's, rewritten by [variant]. */
    private class Node(
        val total: Int, val right: Int, val back: Node?, val text: String, val known: Boolean, val length: Int, val raw: Boolean,
    )

    /**
     * The cheapest conversion of [reading]; for Chinese possibly of only its start ([Result.covers]). [shortcuts]: a Chinese
     * reading of consonants only is read as initials (off: as letters only, as in 0.1.37).
     */
    fun best(reading: String, learned: Map<String, String> = emptyMap(), shortcuts: Boolean = true): Result? {
        val n = reading.length
        if (n == 0) return null
        // a Chinese reading of consonants only is initials, kept in capitals (zg -> ZG: 中国, zgr -> ZGR: 中国人, nhzg: 你好 中国)
        val initials = if (shortcuts && !japanese && consonants(reading, 0, n, 2)) reading.uppercase() else null
        val ends = arrayOfNulls<ArrayList<Node>>(n + 1)
        ends[0] = arrayListOf(Node(0, 0, null, "", true, 0, true))
        for (i in 0 until n) {
            val from = ends[i] ?: continue
            var any = false
            if (!japanese && reading[i] == '\'') {
                // an apostrophe between two words: nothing of its own
                add(ends, i, i + 1, from, "", 0, UNKNOWN_POS, UNKNOWN_POS, known = true, raw = true, link = 0)
                continue
            }
            for (j in i + 1..minOf(n, i + maxWord)) {
                val r = dict.find(reading, i, j)
                if (r >= 0) {
                    for (w in dict.words(r, LATTICE_WORDS)) {
                        any = true
                        add(ends, i, j, from, w.text, w.cost, w.left, w.right, known = true, raw = false)
                    }
                }
                if (initials != null && j - i >= 2) {
                    val a = dict.find(initials, i, j)
                    if (a >= 0) for (w in dict.words(a, INITIALS_WORDS)) {
                        any = true
                        add(ends, i, j, from, w.text, w.cost, w.left, w.right, known = true, raw = false)
                    }
                }
                if (learned.isNotEmpty()) {
                    val t = learned[reading.substring(i, j)]
                    if (t != null) {
                        any = true
                        addLearned(ends, i, j, from, t, r)
                    }
                }
            }
            // a piece no word starts at is kept as typed, dearly (Japanese: always a way through; Chinese: it ends the conversion)
            if (!any || japanese) add(ends, i, i + 1, from, reading.substring(i, i + 1), UNKNOWN, UNKNOWN_POS, UNKNOWN_POS, known = false, raw = true)
        }
        val last = ends[n]?.minByOrNull { it.total + dict.connection(it.right, 0) } ?: return null
        val parts = ArrayList<Node>()
        var p: Node = last
        while (true) {
            val back = p.back ?: break
            parts += p
            p = back
        }
        parts.reverse()
        val sb = StringBuilder()
        var covers = 0
        for (part in parts) {
            if (!japanese && !part.known) break
            sb.append(if (part.raw) part.text else written(part.text))
            covers += part.length
        }
        if (japanese) return Result(sb.toString(), n)
        // a trailing apostrophe alone converts to nothing: it stays with what is typed on
        while (covers > 0 && reading[covers - 1] == '\'' && sb.isEmpty()) covers--
        return if (covers == 0 || sb.isEmpty()) null else Result(sb.toString(), covers)
    }

    /** A learned word for the piece [i]..[j] (record [r] of the dictionary, or -1): cheaper than any word the dictionary has for it. */
    private fun addLearned(ends: Array<ArrayList<Node>?>, i: Int, j: Int, from: List<Node>, text: String, r: Int) {
        if (r < 0) {
            add(ends, i, j, from, text, LEARNED_ALONE, UNKNOWN_POS, UNKNOWN_POS, known = true, raw = true)
            return
        }
        val words = dict.words(r)
        val cheapest = words.firstOrNull()
        val same = words.firstOrNull { it.text == text } ?: cheapest
        val cost = maxOf(0, (cheapest?.cost ?: LEARNED_ALONE) - LEARNED_BONUS)
        add(ends, i, j, from, text, cost, same?.left ?: UNKNOWN_POS, same?.right ?: UNKNOWN_POS, known = true, raw = true)
    }

    private fun add(
        ends: Array<ArrayList<Node>?>, i: Int, j: Int, from: List<Node>, text: String, cost: Int, left: Int, right: Int,
        known: Boolean, raw: Boolean, link: Int = -1,
    ) {
        var best: Node? = null
        var bestTotal = Int.MAX_VALUE
        for (node in from) {
            val l = if (link >= 0) link else if (dict.hasPos && left != UNKNOWN_POS) dict.connection(node.right, left) else SEGMENT
            val t = node.total + l + cost
            if (t < bestTotal) {
                bestTotal = t
                best = node
            }
        }
        val list = ends[j] ?: ArrayList<Node>().also { ends[j] = it }
        // an apostrophe carries the part of speech before it on
        val r = if (right == UNKNOWN_POS) (if (link == 0) best?.right ?: 0 else 0) else right
        list += Node(bestTotal, r, best, text, known, j - i, raw)
    }

    /** A dictionary word as the layout writes it: through [variant] (Traditional characters), else as it is. */
    private fun written(text: String): String = if (variant == null) text else Variant.convert(variant, text)

    /**
     * What the strip offers for [reading], best first, at most [max]: the word the user picked for exactly this reading before
     * ([learned]), the best conversion (what a space commits), the words of exactly the reading (for a Chinese reading of
     * consonants only, the words of those initials), the kana as typed (Japanese: hiragana and katakana), longer words that
     * start with it, and the words of its beginnings (taking one converts that much and leaves the rest to go on with).
     */
    fun candidates(reading: String, max: Int, learned: Map<String, String> = emptyMap(), shortcuts: Boolean = true): List<Result> {
        val n = reading.length
        if (n == 0) return emptyList()
        val out = LinkedHashMap<String, Result>()
        fun offer(text: String, covers: Int) {
            if (out.size < max && text.isNotEmpty() && text !in out) out[text] = Result(text, covers)
        }
        fun offerWord(text: String, covers: Int) = offer(written(text), covers)
        learned[reading]?.let { offer(it, n) }
        best(reading, learned, shortcuts)?.let { offer(it.text, it.covers) }
        val exact = dict.find(reading)
        if (exact >= 0) for (w in dict.words(exact, EXACT_WORDS).sortedBy { alone(it) }) offerWord(w.text, n)
        // Chinese initials (zg: 中国, 这个 ...), and the longer words whose initials start so (zgr: 中国人)
        val initials = if (shortcuts && !japanese && n >= 2 && consonants(reading, 0, n, 2)) reading.uppercase() else null
        if (initials != null) {
            val a = dict.find(initials)
            if (a >= 0) for (w in dict.words(a, EXACT_WORDS)) offerWord(w.text, n)
            for (w in longer(initials, a)) offerWord(w.text, n)
        }
        if (japanese) {
            offer(reading, n)
            offer(Romaji.katakana(reading), n)
        }
        // longer words that start with what is typed (ありが → ありがとう, zhongg → 中国), the cheapest of the first few
        if (n >= (if (japanese) 2 else 1)) for (w in longer(reading, exact)) offerWord(w.text, n)
        // the words of the reading's beginnings, longest first
        for (len in n - 1 downTo 1) {
            learned[reading.substring(0, len)]?.let { offer(it, len) }
            val r = dict.find(reading, 0, len)
            if (r >= 0) for (w in dict.words(r, PREFIX_WORDS)) offerWord(w.text, len)
        }
        return out.values.toList()
    }

    /**
     * The cheapest words of the first readings after [prefix] that start with it (not [exact], its own record). A Chinese reading
     * written with an apostrophe the prefix does not have (xi'an after xi) is not one: the same word is there without it.
     */
    private fun longer(prefix: String, exact: Int): List<ConversionDictionary.Word> {
        val longer = ArrayList<ConversionDictionary.Word>()
        var i = dict.lowerBound(prefix)
        var scanned = 0
        while (i < dict.size && scanned < PREDICT_SCAN && dict.startsWith(i, prefix)) {
            if (!japanese && dict.hasAt(i, '\'', prefix.length)) {
                i++
                continue
            }
            if (exact != i) dict.words(i, 1).firstOrNull()?.let { longer += it }
            i++
            scanned++
        }
        longer.sortBy { alone(it) }
        return if (longer.size > PREDICT_WORDS) longer.subList(0, PREDICT_WORDS) else longer
    }

    /** What [w] costs as a phrase of its own: with the connections from the start and to the end (Japanese). */
    private fun alone(w: ConversionDictionary.Word): Int = w.cost + dict.connection(0, w.left) + dict.connection(w.right, 0)

    companion object {
        /** The longest reading a word of the lattice may have: in kana, and in Pinyin letters (tools/dicts/build_cjk.py). */
        const val MAX_WORD = 16
        const val MAX_WORD_CHINESE = 40
        /** Words per reading in the lattice (their cheapest; the strip offers more of the whole reading's). */
        private const val LATTICE_WORDS = 6
        private const val INITIALS_WORDS = 3
        private const val EXACT_WORDS = 16
        private const val PREDICT_SCAN = 400
        private const val PREDICT_WORDS = 8
        private const val PREFIX_WORDS = 3
        private const val UNKNOWN = 12000
        private const val UNKNOWN_POS = 0xFFFF
        /** The cost of one more word where there are no parts of speech (Chinese). */
        private const val SEGMENT = 2000
        /** How much cheaper a learned word is than the cheapest word of its reading, and its cost where the reading has none. */
        private const val LEARNED_BONUS = 1500
        private const val LEARNED_ALONE = 3000

        /** Whether [s] from [from] to [to] is at least [min] Pinyin consonants (no vowel, no apostrophe): initials, not syllables. */
        internal fun consonants(s: CharSequence, from: Int, to: Int, min: Int): Boolean {
            if (to - from < min) return false
            for (k in from until to) {
                val c = s[k]
                if (c !in 'a'..'z' || c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u' || c == 'v') return false
            }
            return true
        }
    }
}
