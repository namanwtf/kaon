package io.github.namanwtf.kaon.keyboard.emoji

import java.io.BufferedReader
import java.io.IOException
import java.io.Reader

/**
 * The words that suggest an emoji while typing, from a generated file (assets/emoji/suggest_<lang>.txt, see
 * tools/emoji/build_emoji.py): each word has one or two emoji, as positions in the emoji list. The words are kept sorted in
 * one array, so a word, or the words that start with a typed prefix, are found by binary search over the typed characters
 * with no allocation per lookup.
 *
 * The chat words and phrases (assets/emoji/chat_<lang>.txt) are read into one of these too: an entry is then one to four
 * folded words joined by one space ("happy birthday"), and may be a topic ([isTopic]).
 */
class EmojiWordIndex private constructor(
    private val words: Array<String>,
    private val first: ShortArray,
    private val second: ShortArray,
    private val prefix: ByteArray,
    private val flags: ByteArray,
    /** The words are folded with [TextFold.foldWideInto] ("@fold wide" in the file: every language but English). */
    val wide: Boolean = false,
    /** The language's negations ("@not" in the file), folded, or null for the English ones. */
    val negations: Array<String>? = null,
    /** The plural endings tried when a word is not found ("@plural" in the file), or null for English's "s". */
    val plurals: Array<String>? = null,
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

    /** Whether the entry at [position] is a topic: its emoji stays offered for a few more words of its sentence ("t" in the file). */
    fun isTopic(position: Int): Boolean = flags[position].toInt() and TOPIC != 0

    /**
     * Whether the word at [position] begins another common word ("late", later; "hi", him): its emoji waits for the space
     * instead of showing while the word is typed ("w" in the file).
     */
    fun waits(position: Int): Boolean = flags[position].toInt() and WAIT != 0

    /**
     * Whether the entry at [position] is a phrase that offers nothing ("x" in the file, no emoji: "rain check") and keeps a
     * topic word in it from counting as one; its [firstEmoji] is -1.
     */
    fun blocks(position: Int): Boolean = flags[position].toInt() and BLOCK != 0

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
        private const val MAX_LIST = 16
        private const val MAX_ENDING = 4
        private const val TOPIC = 1
        private const val WAIT = 2
        private const val BLOCK = 4

        /**
         * Reads a suggestion file. Null when it is for a different emoji list ([setHash] and [emojiCount] must match the
         * "set" line) or has no words; malformed lines are skipped, and an emoji position outside the list drops the word. Lines
         * that start with "@" describe the language ("@fold wide", "@not <words>", "@plural <endings>"; Kaon 0.1.37 skips
         * them as malformed).
         */
        fun parse(reader: Reader, setHash: String, emojiCount: Int): EmojiWordIndex? {
            val br = if (reader is BufferedReader) reader else BufferedReader(reader, 16 * 1024)
            var header = false
            val ws = ArrayList<String>(2600)
            val a = ArrayList<Int>(2600)
            val b = ArrayList<Int>(2600)
            val pf = ArrayList<Int>(2600)
            val fl = ArrayList<Int>(2600)
            var wide = false
            var negations: Array<String>? = null
            var plurals: Array<String>? = null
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
                if (line[0] == '@') {
                    val values = line.substring(tab + 1).split(' ').filter { it.isNotEmpty() && it.length <= TextFold.MAX_WORD }
                    when (line.substring(0, tab)) {
                        "@fold" -> wide = values == listOf("wide")
                        "@not" -> negations = values.take(MAX_LIST).toTypedArray()
                        "@plural" -> plurals = values.filter { it.length <= MAX_ENDING }.take(MAX_LIST).toTypedArray()
                    }
                    continue
                }
                val word = line.substring(0, tab)
                // "<emoji> [<emoji>] [p<letters>] [t] [w]", or "x" alone (a phrase that blocks)
                var i0 = -1
                var i1 = -1
                var count = 0
                var from = 0
                var flag = 0
                var bad = false
                for (tok in line.substring(tab + 1).split(' ')) {
                    when {
                        tok == "t" -> flag = flag or TOPIC
                        tok == "w" -> flag = flag or WAIT
                        tok == "x" -> flag = flag or BLOCK
                        tok.startsWith("p") -> from = tok.substring(1).toIntOrNull()?.takeIf { it in 1..MAX_PREFIX } ?: run { bad = true; 0 }
                        else -> {
                            val e = tok.toIntOrNull()
                            if (e == null || e !in 0 until emojiCount || count >= 2) bad = true
                            else if (count++ == 0) i0 = e else i1 = e
                        }
                    }
                }
                if (bad || (count == 0) != (flag == BLOCK) || (flag == BLOCK && word.indexOf(' ') < 0)) continue
                ws += word
                a += i0
                b += i1
                pf += from
                fl += flag
            }
            if (!header || ws.isEmpty()) return null
            val order = ws.indices.sortedBy { ws[it] }
            return EmojiWordIndex(
                Array(order.size) { ws[order[it]] },
                ShortArray(order.size) { a[order[it]].toShort() },
                ShortArray(order.size) { b[order[it]].toShort() },
                ByteArray(order.size) { pf[order[it]].toByte() },
                ByteArray(order.size) { fl[order[it]].toByte() },
                wide,
                negations,
                plurals,
            )
        }
    }
}
