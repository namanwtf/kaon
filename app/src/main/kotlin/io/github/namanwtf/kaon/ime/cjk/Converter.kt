package io.github.namanwtf.kaon.ime.cjk

/**
 * Kana to kanji (Japanese) or Pinyin to characters (Chinese) with a [ConversionDictionary] (docs/CJK.md). Pure and stateless;
 * a call takes well under a millisecond for a word and a few milliseconds for a long sentence (ConverterTest measures it).
 *
 * The best conversion of the whole reading is the cheapest path through the lattice of every word whose reading is a piece of
 * it (Viterbi): a word's own cost plus, for Japanese, the cost of its part of speech following the one before (Mozc's
 * connection costs), or for Chinese a fixed cost per word (fewer, longer words win). A piece no word covers is kept as typed
 * (Japanese: the kana; Chinese: the conversion stops there, and the letters after it stay to be typed on).
 */
class Converter(private val dict: ConversionDictionary, private val japanese: Boolean) {

    /** A candidate: [text] replaces the first [covers] characters of the reading. */
    data class Result(val text: String, val covers: Int)

    private val maxWord = if (japanese) MAX_WORD else MAX_WORD_CHINESE

    private class Node(val total: Int, val right: Int, val back: Node?, val text: String, val known: Boolean, val length: Int)

    /** The cheapest conversion of [reading]; for Chinese possibly of only its start ([Result.covers]). */
    fun best(reading: String): Result? {
        val n = reading.length
        if (n == 0) return null
        val ends = arrayOfNulls<ArrayList<Node>>(n + 1)
        ends[0] = arrayListOf(Node(0, 0, null, "", true, 0))
        for (i in 0 until n) {
            val from = ends[i] ?: continue
            var any = false
            for (j in i + 1..minOf(n, i + maxWord)) {
                val r = dict.find(reading, i, j)
                if (r < 0) continue
                for (w in dict.words(r, LATTICE_WORDS)) {
                    any = true
                    add(ends, i, j, from, w.text, w.cost, w.left, w.right, true)
                }
            }
            // a piece no word starts at is kept as typed, dearly (Japanese: always a way through; Chinese: it ends the conversion)
            if (!any || japanese) add(ends, i, i + 1, from, reading.substring(i, i + 1), UNKNOWN, UNKNOWN_POS, UNKNOWN_POS, false)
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
        if (japanese) return Result(parts.joinToString("") { it.text }, n)
        val sb = StringBuilder()
        var covers = 0
        for (part in parts) {
            if (!part.known) break
            sb.append(part.text)
            covers += part.length
        }
        return if (covers == 0) null else Result(sb.toString(), covers)
    }

    private fun add(ends: Array<ArrayList<Node>?>, i: Int, j: Int, from: List<Node>, text: String, cost: Int, left: Int, right: Int, known: Boolean) {
        var best: Node? = null
        var bestTotal = Int.MAX_VALUE
        for (node in from) {
            val link = if (dict.hasPos && left != UNKNOWN_POS) dict.connection(node.right, left) else SEGMENT
            val t = node.total + link + cost
            if (t < bestTotal) {
                bestTotal = t
                best = node
            }
        }
        val list = ends[j] ?: ArrayList<Node>().also { ends[j] = it }
        list += Node(bestTotal, if (right == UNKNOWN_POS) 0 else right, best, text, known, j - i)
    }

    /**
     * What the strip offers for [reading], best first, at most [max]: the best conversion (what a space commits), the words of
     * exactly the reading, the kana as typed (Japanese: hiragana and katakana), longer words that start with it, and the words
     * of its beginnings (taking one converts that much and leaves the rest to go on with).
     */
    fun candidates(reading: String, max: Int): List<Result> {
        val n = reading.length
        if (n == 0) return emptyList()
        val out = LinkedHashMap<String, Result>()
        fun offer(text: String, covers: Int) {
            if (out.size < max && text.isNotEmpty() && text !in out) out[text] = Result(text, covers)
        }
        best(reading)?.let { offer(it.text, it.covers) }
        val exact = dict.find(reading)
        if (exact >= 0) for (w in dict.words(exact, EXACT_WORDS).sortedBy { alone(it) }) offer(w.text, n)
        if (japanese) {
            offer(reading, n)
            offer(Romaji.katakana(reading), n)
        }
        // longer words that start with what is typed (ありが → ありがとう, zhongg → 中国), the cheapest of the first few
        if (n >= (if (japanese) 2 else 1)) {
            val longer = ArrayList<ConversionDictionary.Word>()
            var i = dict.lowerBound(reading)
            var scanned = 0
            while (i < dict.size && scanned < PREDICT_SCAN && dict.startsWith(i, reading)) {
                if (exact != i) dict.words(i, 1).firstOrNull()?.let { longer += it }
                i++
                scanned++
            }
            longer.sortBy { alone(it) }
            for (w in longer.take(PREDICT_WORDS)) offer(w.text, n)
        }
        // the words of the reading's beginnings, longest first
        for (len in n - 1 downTo 1) {
            val r = dict.find(reading, 0, len)
            if (r >= 0) for (w in dict.words(r, PREFIX_WORDS)) offer(w.text, len)
        }
        return out.values.toList()
    }

    /** What [w] costs as a phrase of its own: with the connections from the start and to the end (Japanese). */
    private fun alone(w: ConversionDictionary.Word): Int = w.cost + dict.connection(0, w.left) + dict.connection(w.right, 0)

    companion object {
        /** The longest reading a word of the lattice may have: in kana, and in Pinyin letters (tools/dicts/build_cjk.py). */
        const val MAX_WORD = 16
        const val MAX_WORD_CHINESE = 40
        /** Words per reading in the lattice (their cheapest; the strip offers more of the whole reading's). */
        private const val LATTICE_WORDS = 6
        private const val EXACT_WORDS = 16
        private const val PREDICT_SCAN = 400
        private const val PREDICT_WORDS = 8
        private const val PREFIX_WORDS = 3
        private const val UNKNOWN = 12000
        private const val UNKNOWN_POS = 0xFFFF
        /** The cost of one more word where there are no parts of speech (Chinese). */
        private const val SEGMENT = 2000
    }
}
