package io.github.namanwtf.kaon.prediction.translit

import java.io.InputStream

/**
 * The table of "Hindi (Latin to Devanagari)": for every Latin spelling of a Hindi word, the Devanagari words written that way,
 * each with how often that word is written that way (on the dictionaries' scale, 32 x zipf, 1..255), best first. Built by
 * `tools/dicts/build_translit.py` into `assets/translit/hi.tsv` (format there; licence CC BY-SA 4.0, see dicts/NOTICE.txt).
 * The other Indian languages' tables (`build_translit_indic.py`, `assets/translit/<lang>.tsv`) have the same format, with the
 * words in their own script: every word of a table is in one 128-letter Unicode block (Devanagari U+0900, Bengali U+0980,
 * Tamil U+0B80, ...), the block of its first word ([base]).
 *
 * Held compactly (about 0.9 MB for the 46 000 spellings): the spellings as one byte array of ASCII letters in sorted order, the
 * 24 000 Devanagari words once each, one byte per letter (the script's block, U+0900..U+097F for Devanagari, less its start), and
 * per spelling its words as numbers. A lookup is a binary search; nothing is decoded but the words it returns. Immutable, thread
 * safe.
 */
class TranslitTable private constructor(
    private val keys: ByteArray,
    /** Where spelling i starts in [keys]; one more entry than there are spellings. */
    private val keyStart: IntArray,
    /** Where the words of spelling i start in [candWord]; one more entry than there are spellings. */
    private val candStart: IntArray,
    private val candWord: CharArray,
    private val candFreq: ByteArray,
    private val words: ByteArray,
    private val wordStart: IntArray,
    /** The first code point of the Unicode block the words are in (0x900 for Devanagari). */
    val base: Int = DEVANAGARI,
) {
    /** A Devanagari word and how often it is written with the spelling asked for (32 x zipf, 1..255). */
    data class Entry(val word: String, val frequency: Int)

    /** How many spellings the table has. */
    val size: Int get() = keyStart.size - 1

    /** How many different Devanagari words it has. */
    val wordCount: Int get() = wordStart.size - 1

    private fun word(id: Int): String {
        val from = wordStart[id]
        val to = wordStart[id + 1]
        val ch = CharArray(to - from)
        for (k in ch.indices) ch[k] = (base + (words[from + k].toInt() and 0xFF)).toChar()
        return String(ch)
    }

    private fun spelling(i: Int): String = String(keys, keyStart[i], keyStart[i + 1] - keyStart[i], Charsets.US_ASCII)

    /** Compares spelling [i] with [s] (lower-case ASCII): negative if it sorts before. With [prefix], a spelling that starts with [s] is equal. */
    private fun compare(i: Int, s: String, prefix: Boolean = false): Int {
        val from = keyStart[i]
        val len = keyStart[i + 1] - from
        val n = minOf(len, s.length)
        for (k in 0 until n) {
            val d = (keys[from + k].toInt() and 0xFF) - s[k].code
            if (d != 0) return d
        }
        if (prefix && len >= s.length) return 0
        return len - s.length
    }

    /** The index of the first spelling that does not sort before [s]. */
    private fun lowerBound(s: String): Int {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compare(mid, s) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun entries(i: Int): List<Entry> {
        val out = ArrayList<Entry>(candStart[i + 1] - candStart[i])
        for (c in candStart[i] until candStart[i + 1]) out += Entry(word(candWord[c].code), candFreq[c].toInt() and 0xFF)
        return out
    }

    private fun normal(latin: String): String? {
        if (latin.isEmpty() || latin.length > MAX_SPELLING) return null
        val s = latin.lowercase(java.util.Locale.ROOT)
        return s.takeIf { w -> w.all { it in 'a'..'z' } }
    }

    /** True if [latin] (any case) is a spelling of the table. */
    fun contains(latin: String): Boolean {
        val s = normal(latin) ?: return false
        val i = lowerBound(s)
        return i < size && compare(i, s) == 0
    }

    /** The Devanagari words spelled [latin] (any case), best first; empty if none. */
    fun lookup(latin: String): List<Entry> {
        val s = normal(latin) ?: return emptyList()
        val i = lowerBound(s)
        return if (i < size && compare(i, s) == 0) entries(i) else emptyList()
    }

    /** A longer spelling that starts with what was typed, and one of its words. */
    data class Completion(val spelling: String, val entry: Entry)

    /**
     * The words of the spellings that start with [prefix] (any case) and are longer, the [limit] most frequent first. At most
     * [maxScan] spellings are read (the most frequent words of a short prefix may be missed; a longer prefix reads all).
     */
    fun completions(prefix: String, limit: Int, maxScan: Int = DEFAULT_SCAN): List<Completion> {
        val s = normal(prefix) ?: return emptyList()
        if (limit <= 0) return emptyList()
        var i = lowerBound(s)
        if (i < size && compare(i, s) == 0) i++ // the exact spelling is [lookup]'s
        val best = ArrayList<Triple<Int, Int, Int>>() // spelling, candidate, frequency
        var scanned = 0
        while (i < size && scanned < maxScan && compare(i, s, prefix = true) == 0) {
            for (c in candStart[i] until candStart[i + 1]) best += Triple(i, c, candFreq[c].toInt() and 0xFF)
            i++
            scanned++
        }
        best.sortWith(compareByDescending<Triple<Int, Int, Int>> { it.third }.thenBy { it.first })
        val seen = HashSet<Int>()
        val out = ArrayList<Completion>(limit)
        for ((k, c, f) in best) {
            if (out.size >= limit) break
            if (!seen.add(candWord[c].code)) continue // the same word under two spellings: once, with its best
            out += Completion(spelling(k), Entry(word(candWord[c].code), f))
        }
        return out
    }

    /** Every spelling with the frequency of its best word, in the table's order (for the swipe lexicon). */
    fun forEachSpelling(action: (spelling: String, frequency: Int) -> Unit) {
        for (i in 0 until size) action(spelling(i), candFreq[candStart[i]].toInt() and 0xFF)
    }

    companion object {
        private const val DEVANAGARI = 0x900
        private const val BLOCK = 0x80
        const val MAX_SPELLING = 40
        const val DEFAULT_SCAN = 4000

        /** Reads the table from [input] (the whole file). Throws [IllegalArgumentException] if the file is damaged. */
        fun read(input: InputStream): TranslitTable = parse(input.readBytes())

        /** The table of [bytes], the file as `build_translit.py` writes it. Throws [IllegalArgumentException] if it is damaged. */
        fun parse(bytes: ByteArray): TranslitTable {
            val text = String(bytes, Charsets.UTF_8)
            val keyOut = java.io.ByteArrayOutputStream(text.length / 3)
            val keyStart = IntList()
            val candStart = IntList()
            val candWord = StringBuilder()
            val candFreq = java.io.ByteArrayOutputStream()
            val wordIds = HashMap<String, Int>()
            val wordOut = java.io.ByteArrayOutputStream()
            val wordStart = IntList()
            var previous: String? = null
            var base = -1
            var pos = 0
            while (pos < text.length) {
                var end = text.indexOf('\n', pos)
                if (end < 0) end = text.length
                val line = text.substring(pos, end)
                pos = end + 1
                if (line.isEmpty() || line[0] == '#') continue
                val fields = line.split('\t')
                val key = fields[0]
                require(fields.size >= 2 && key.isNotEmpty() && key.length <= MAX_SPELLING && key.all { it in 'a'..'z' }) { "bad spelling line" }
                require(previous == null || previous < key) { "spellings out of order" }
                previous = key
                keyStart.add(keyOut.size())
                for (ch in key) keyOut.write(ch.code)
                candStart.add(candWord.length)
                for (f in 1 until fields.size) {
                    val sp = fields[f].lastIndexOf(' ')
                    require(sp > 0) { "bad entry" }
                    val w = fields[f].substring(0, sp)
                    val freq = fields[f].substring(sp + 1).toIntOrNull()
                    require(freq != null && freq in 1..255) { "bad frequency" }
                    require(w.isNotEmpty()) { "bad entry" }
                    if (base < 0) base = w[0].code and (BLOCK - 1).inv()
                    require(base in 0x900..0xD80 && w.all { it.code in base until base + BLOCK }) { "not a word of the table's script" }
                    val id = wordIds.getOrPut(w) {
                        wordStart.add(wordOut.size())
                        for (ch in w) wordOut.write(ch.code - base)
                        wordIds.size
                    }
                    require(id <= Char.MAX_VALUE.code) { "too many words" }
                    candWord.append(id.toChar())
                    candFreq.write(freq)
                }
            }
            keyStart.add(keyOut.size())
            candStart.add(candWord.length)
            wordStart.add(wordOut.size())
            val cw = CharArray(candWord.length)
            candWord.getChars(0, candWord.length, cw, 0)
            return TranslitTable(
                keyOut.toByteArray(), keyStart.toArray(), candStart.toArray(), cw, candFreq.toByteArray(), wordOut.toByteArray(),
                wordStart.toArray(), if (base < 0) DEVANAGARI else base,
            )
        }
    }

    private class IntList {
        private var a = IntArray(1024)
        private var n = 0
        fun add(v: Int) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }
        fun toArray(): IntArray = a.copyOf(n)
    }
}
