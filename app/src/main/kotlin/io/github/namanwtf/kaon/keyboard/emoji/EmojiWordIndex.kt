package io.github.namanwtf.kaon.keyboard.emoji

import java.io.BufferedReader
import java.io.IOException
import java.io.Reader

/**
 * The words that suggest an emoji while typing, from a generated file (assets/emoji/suggest_<lang>.txt, see
 * tools/emoji/build_emoji.py): each word has one or two emoji, as positions in the emoji list. The words are kept sorted in
 * one array, so a word, or the words that start with a typed prefix, are found by binary search over the typed characters
 * with no allocation per lookup.
 */
class EmojiWordIndex private constructor(
    private val words: Array<String>,
    private val first: ShortArray,
    private val second: ShortArray,
    private val prefix: ByteArray,
) {
    val size: Int get() = words.size

    /** The word at [position] (for tests and tools). */
    fun word(position: Int): String = words[position]

    /** The position of the word [buf]`[0 until len]`, or -1. */
    fun find(buf: CharArray, len: Int): Int {
        val p = lowerBound(buf, len)
        return if (p < words.size && words[p].length == len && startsWith(words[p], buf, len)) p else -1
    }

    /** The first position whose word is not before [buf]`[0 until len]` (the start of the words that begin with it). */
    fun lowerBound(buf: CharArray, len: Int): Int {
        var lo = 0
        var hi = words.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compare(words[mid], buf, len) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** Whether the word at [position] begins with [buf]`[0 until len]`. */
    fun hasPrefix(position: Int, buf: CharArray, len: Int): Boolean = position < words.size && startsWith(words[position], buf, len)

    fun firstEmoji(position: Int): Int = first[position].toInt()

    /** The second emoji of the word, or -1. */
    fun secondEmoji(position: Int): Int = second[position].toInt()

    /**
     * The number of typed letters from which the word may be suggested before it is finished ("p6" in the file: "birthd" for
     * birthday), or 0 when it is suggested only when it is complete. The generator sets it so that no common word merely
     * begins like it.
     */
    fun prefixFrom(position: Int): Int = prefix[position].toInt()

    private fun startsWith(w: String, buf: CharArray, len: Int): Boolean {
        if (w.length < len) return false
        for (i in 0 until len) if (w[i] != buf[i]) return false
        return true
    }

    /** Compares the word with the typed characters like String.compareTo does. */
    private fun compare(w: String, buf: CharArray, len: Int): Int {
        val n = minOf(w.length, len)
        for (i in 0 until n) {
            val d = w[i] - buf[i]
            if (d != 0) return d
        }
        return w.length - len
    }

    companion object {
        private const val MAX_PREFIX = 40

        /**
         * Reads a suggestion file. Null when it is for a different emoji list ([setHash] and [emojiCount] must match the
         * "set" line) or has no words; malformed lines are skipped, and an emoji position outside the list drops the word.
         */
        fun parse(reader: Reader, setHash: String, emojiCount: Int): EmojiWordIndex? {
            val br = if (reader is BufferedReader) reader else BufferedReader(reader, 16 * 1024)
            var header = false
            val ws = ArrayList<String>(2600)
            val a = ArrayList<Int>(2600)
            val b = ArrayList<Int>(2600)
            val pf = ArrayList<Int>(2600)
            while (true) {
                val line = try { br.readLine() } catch (_: IOException) { return null } ?: break
                if (line.isEmpty() || line.startsWith("# ")) continue
                if (!header) {
                    val parts = line.split(' ')
                    if (parts.size != 3 || parts[0] != "set" || parts[1].toIntOrNull() != emojiCount || parts[2] != setHash) return null
                    header = true
                    continue
                }
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val word = line.substring(0, tab)
                val nums = line.substring(tab + 1).split(' ')
                // "<emoji> [<emoji>] [p<letters>]"
                val last = nums.last()
                val from = if (last.startsWith("p")) last.substring(1).toIntOrNull()?.takeIf { it in 1..MAX_PREFIX } ?: continue else 0
                val count = nums.size - if (last.startsWith("p")) 1 else 0
                if (count !in 1..2) continue
                val i0 = nums[0].toIntOrNull() ?: continue
                val i1 = if (count > 1) nums[1].toIntOrNull() ?: continue else -1
                if (i0 !in 0 until emojiCount || (i1 != -1 && i1 !in 0 until emojiCount)) continue
                ws += word
                a += i0
                b += i1
                pf += from
            }
            if (!header || ws.isEmpty()) return null
            val order = ws.indices.sortedBy { ws[it] }
            return EmojiWordIndex(
                Array(order.size) { ws[order[it]] },
                ShortArray(order.size) { a[order[it]].toShort() },
                ShortArray(order.size) { b[order[it]].toShort() },
                ByteArray(order.size) { pf[order[it]].toByte() },
            )
        }
    }
}
