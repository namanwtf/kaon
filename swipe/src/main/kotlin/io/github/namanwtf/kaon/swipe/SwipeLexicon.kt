/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import java.text.Normalizer
import java.util.Locale
import kotlin.math.ln

/**
 * Compact, array-based trie over a layout alphabet, used by [SwipeBeamDecoder].
 *
 * Every word is stored under its KEY PATH: the sequence of alphabet letters a finger has to
 * pass ([WordFolding.fold]). A node may carry several surface forms ("paris"/"Paris", "dont"/
 * "don't"), each with its own 0..255 dictionary frequency.
 *
 * Storage is a handful of primitive arrays, no per-node objects:
 *  - per node: letter column (byte), depth (byte), parent (int), first child (int), child
 *    count (byte), first surface entry (int, CSR);
 *  - per surface entry: frequency (byte) and a slice of a shared char pool; an empty slice means
 *    "the surface is the key path itself", which is the case for most words.
 * Children of a node are contiguous and sorted by column; the root is node 0.
 *
 * Build with [SwipeLexiconBuilder]. Instances are immutable and safe to share between threads.
 */
class SwipeLexicon internal constructor(
    val alphabet: CharArray,
    internal val nodeColumn: ByteArray,
    internal val nodeDepth: ByteArray,
    internal val nodeParent: IntArray,
    internal val firstChild: IntArray,
    internal val childCount: ByteArray,
    internal val entryStart: IntArray,
    internal val entryFreq: ByteArray,
    internal val poolStart: IntArray,
    internal val pool: CharArray,
    /** Letters typed with another key's shift or long press, folded onto that key ([SwipeKeyFolds]); empty for most layouts. */
    val folds: Map<Char, Char> = emptyMap(),
) {
    private val columnOfChar = HashMap<Char, Int>(alphabet.size * 2).apply {
        for (i in alphabet.indices) put(alphabet[i], i)
    }

    /** Bit per node: it has a child with the same letter (the "ll" of "hello"). */
    private val hasDoubleChild = LongArray((nodeColumn.size + 63) ushr 6).also { bits ->
        for (n in 1 until nodeColumn.size) {
            val p = nodeParent[n]
            if (p > 0 && nodeColumn[p] == nodeColumn[n]) bits[p ushr 6] = bits[p ushr 6] or (1L shl (p and 63))
        }
    }

    /** Keys a finger visits to reach each node: its depth with every doubled letter counted once ("hell" is 3). */
    private val nodeVisits = ByteArray(nodeColumn.size).also { v ->
        // breadth-first ids: a parent always comes before its children
        for (n in 1 until nodeColumn.size) {
            val p = nodeParent[n]
            v[n] = (v[p] + if (p > 0 && nodeColumn[p] == nodeColumn[n]) 0 else 1).toByte()
        }
    }

    val nodeCount: Int get() = nodeColumn.size
    val wordCount: Int get() = entryFreq.size

    fun columnOf(ch: Char): Int = columnOfChar[ch] ?: -1

    /** The key path of [word] on this lexicon's keys ([WordFolding.fold] with [folds]), or null if it cannot be drawn. */
    fun pathOf(word: String): String? = WordFolding.fold(word, this::columnOf, folds)

    internal fun depth(node: Int): Int = nodeDepth[node].toInt()
    internal fun visits(node: Int): Int = nodeVisits[node].toInt()
    internal fun column(node: Int): Int = nodeColumn[node].toInt()
    internal fun children(node: Int): Int = childCount[node].toInt() and 0xFF
    internal fun isWord(node: Int): Boolean = entryStart[node] < entryStart[node + 1]

    internal fun freq(entry: Int): Int = entryFreq[entry].toInt() and 0xFF
    internal fun logFreq(entry: Int): Double = LOG_FREQ[freq(entry)]

    /** Letters along the path from the root to [node]. */
    fun keyPath(node: Int): String {
        val d = depth(node)
        val chars = CharArray(d)
        var n = node
        var i = d - 1
        while (n > 0) {
            chars[i--] = alphabet[column(n)]
            n = nodeParent[n]
        }
        return String(chars)
    }

    internal fun surface(entry: Int, node: Int): String {
        val s = poolStart[entry]
        val e = poolStart[entry + 1]
        return if (s == e) keyPath(node) else String(pool, s, e - s)
    }

    /** The child of [node] that repeats its own letter ("hel" -> "hell"), or -1 when there is none. */
    internal fun doubleChild(node: Int): Int = if (hasDoubleChild[node ushr 6] and (1L shl (node and 63)) != 0L) child(node, column(node)) else -1

    /** Child of [node] for alphabet column [col], or -1. */
    fun child(node: Int, col: Int): Int {
        val first = firstChild[node]
        val count = children(node)
        for (i in 0 until count) if (column(first + i) == col) return first + i
        return -1
    }

    /** Node reached by a key path (in alphabet letters), or -1. */
    fun nodeOf(keyPath: CharSequence): Int {
        var node = 0
        for (ch in keyPath) {
            val col = columnOf(ch)
            if (col < 0) return -1
            node = child(node, col)
            if (node < 0) return -1
        }
        return node
    }

    /** Surface forms stored at the key path [word] folds to, with frequencies. */
    fun lookup(word: String): List<Pair<String, Int>> {
        val path = pathOf(word) ?: return emptyList()
        val node = nodeOf(path)
        if (node < 0) return emptyList()
        return (entryStart[node] until entryStart[node + 1]).map { surface(it, node) to freq(it) }
    }

    /** Frequency (1..255) of the exact surface form [word], or 0 if absent. */
    fun frequencyOf(word: String): Int = lookup(word).firstOrNull { it.first == word }?.second ?: 0

    fun contains(word: String): Boolean = frequencyOf(word) > 0

    /** Approximate heap footprint of the trie arrays, in bytes. */
    fun approxMemoryBytes(): Long {
        val n = nodeCount.toLong()
        val e = wordCount.toLong()
        return n * (1 + 1 + 1 + 4 + 4 + 1 + 4) + n / 8 + 4 + e * (1 + 4) + 4 + pool.size * 2L + alphabet.size * 2L
    }

    /** Visits every (surface, frequency) entry. */
    fun forEachWord(action: (String, Int) -> Unit) {
        for (node in 0 until nodeCount) {
            for (e in entryStart[node] until entryStart[node + 1]) action(surface(e, node), freq(e))
        }
    }

    companion object {
        /** `ln(freq + 1e-10)` for every 0..255 dictionary frequency. */
        internal val LOG_FREQ = DoubleArray(256) { ln(it + 1e-10) }
    }
}

/**
 * Collects (word, frequency) pairs and builds a [SwipeLexicon] for one alphabet.
 *
 * Words are folded with [WordFolding.fold]; words that cannot be typed on the alphabet, empty
 * key paths and frequency 0 are skipped. For a repeated surface form the highest frequency wins.
 */
class SwipeLexiconBuilder(alphabet: CharArray, folds: Map<Char, Char> = emptyMap()) {
    private val alphabet: CharArray = alphabet.copyOf()
    private val folds: Map<Char, Char> = folds.toMap()
    private val columnOf = HashMap<Char, Int>(alphabet.size * 2)
    private val best = HashMap<String, Int>()

    init {
        require(alphabet.isNotEmpty() && alphabet.size <= SwipeFeaturizer.MAX_KEYS) {
            "alphabet must have 1..${SwipeFeaturizer.MAX_KEYS} letters"
        }
        for (i in alphabet.indices) {
            require(columnOf.put(alphabet[i], i) == null) { "duplicate letter '${alphabet[i]}'" }
        }
    }

    val size: Int get() = best.size

    /** Adds a word; returns false if it was skipped. [freq] is clamped to 0..255. */
    fun add(word: String, freq: Int): Boolean {
        val f = freq.coerceIn(0, 255)
        if (f == 0 || word.isEmpty()) return false
        val path = WordFolding.fold(word, { columnOf[it] ?: -1 }, folds)
        if (path.isNullOrEmpty() || path.length > MAX_WORD_LENGTH) return false
        val prev = best[word]
        if (prev == null || prev < f) best[word] = f
        return true
    }

    fun build(): SwipeLexicon {
        val n = best.size
        val surfaces = arrayOfNulls<String>(n)
        val paths = arrayOfNulls<String>(n)
        val freqs = IntArray(n)
        var i = 0
        var totalChars = 0
        for ((w, f) in best) {
            // fold to column indices encoded as chars so that sorting follows column order
            val p = WordFolding.fold(w, { columnOf[it] ?: -1 }, folds)!!
            val sb = CharArray(p.length) { columnOf[p[it]]!!.toChar() }
            surfaces[i] = w
            paths[i] = String(sb)
            freqs[i] = f
            totalChars += p.length
            i++
        }
        val order = (0 until n).sortedWith { a, b ->
            val c = paths[a]!!.compareTo(paths[b]!!)
            if (c != 0) c else surfaces[a]!!.compareTo(surfaces[b]!!)
        }.toIntArray()

        val cap = totalChars + 1
        val nodeColumn = ByteArray(cap)
        val nodeDepth = ByteArray(cap)
        val nodeParent = IntArray(cap)
        val firstChild = IntArray(cap)
        val childCount = ByteArray(cap)
        val entryStart = IntArray(cap + 1)
        val rangeStart = IntArray(cap)
        val rangeEnd = IntArray(cap)
        val entryFreq = ByteArray(n)
        val poolStart = IntArray(n + 1)
        val pool = StringBuilder()

        nodeColumn[0] = -1
        nodeParent[0] = -1
        rangeStart[0] = 0
        rangeEnd[0] = n
        var nodes = 1
        var entries = 0
        var node = 0
        // Breadth-first: node ids are assigned in the order they are processed, so the CSR
        // entry array can be filled as we go.
        while (node < nodes) {
            val depth = nodeDepth[node].toInt()
            var s = rangeStart[node]
            val e = rangeEnd[node]
            entryStart[node] = entries
            while (s < e && paths[order[s]]!!.length == depth) {
                val idx = order[s]
                entryFreq[entries] = freqs[idx].toByte()
                val surface = surfaces[idx]!!
                if (!surfaceIsPath(surface, paths[idx]!!)) pool.append(surface)
                entries++
                poolStart[entries] = pool.length
                s++
            }
            firstChild[node] = nodes
            var count = 0
            while (s < e) {
                val col = paths[order[s]]!![depth]
                var g = s + 1
                while (g < e && paths[order[g]]!![depth] == col) g++
                val child = nodes++
                nodeColumn[child] = col.code.toByte()
                nodeDepth[child] = (depth + 1).toByte()
                nodeParent[child] = node
                rangeStart[child] = s
                rangeEnd[child] = g
                count++
                s = g
            }
            childCount[node] = count.toByte()
            node++
        }
        entryStart[nodes] = entries
        return SwipeLexicon(
            alphabet.copyOf(),
            nodeColumn.copyOf(nodes),
            nodeDepth.copyOf(nodes),
            nodeParent.copyOf(nodes),
            firstChild.copyOf(nodes),
            childCount.copyOf(nodes),
            entryStart.copyOf(nodes + 1),
            entryFreq,
            poolStart,
            pool.toString().toCharArray(),
            folds,
        )
    }

    private fun surfaceIsPath(surface: String, columns: String): Boolean {
        if (surface.length != columns.length) return false
        for (i in surface.indices) if (surface[i] != alphabet[columns[i].code]) return false
        return true
    }

    companion object {
        /** Longest key path stored; longer words are skipped. */
        const val MAX_WORD_LENGTH = 64

        /** Builds a lexicon from (word, frequency) pairs; [folds] as in [SwipeLayout.folds]. */
        fun build(alphabet: CharArray, words: Iterable<Pair<String, Int>>, folds: Map<Char, Char> = emptyMap()): SwipeLexicon {
            val b = SwipeLexiconBuilder(alphabet, folds)
            for ((w, f) in words) b.add(w, f)
            return b.build()
        }
    }
}

/**
 * Maps a word to the key path a finger traces on a layout.
 *
 * Rules: lowercase (root locale); characters in the alphabet are kept; other letters are folded
 * to base letters (a small table for ß, æ, œ, ø, ł, đ, ı, then NFD with the diacritics
 * removed); characters that are not letters (apostrophe, hyphen, period, digits, combining
 * marks) are skipped. If a letter cannot be folded into the alphabet, the word is not typeable.
 */
object WordFolding {
    private val TABLE: Map<Char, String> = mapOf(
        'ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'ł' to "l", 'đ' to "d", 'ı' to "i",
    )

    /**
     * @param columnOf alphabet column of a char, or -1.
     * @return the key path (alphabet letters), or null if the word has a letter that cannot be
     *   folded into the alphabet. May be empty (no letters at all).
     */
    fun fold(word: String, columnOf: (Char) -> Int): String? = fold(word, columnOf, emptyMap())

    /**
     * As [fold], with [folds]: a character that is not a key but is typed with a key's shift or long press (the aspirate भ on
     * shift of ब, the vowel आ on shift of ा, ष on a long press of स on the InScript layouts) is drawn through that key; so is a
     * mark typed that way (the candrabindu ँ on shift of ं). Each value of [folds] must be a key ([columnOf] >= 0). An empty
     * map folds exactly as [fold] without it.
     */
    fun fold(word: String, columnOf: (Char) -> Int, folds: Map<Char, Char>): String? {
        val lower = word.lowercase(Locale.ROOT)
        val out = StringBuilder(lower.length)
        var i = 0
        while (i < lower.length) {
            val cp = lower.codePointAt(i)
            i += Character.charCount(cp)
            if (cp < 0x10000 && columnOf(cp.toChar()) >= 0) {
                out.append(cp.toChar())
                continue
            }
            val key = if (cp < 0x10000 && folds.isNotEmpty()) folds[cp.toChar()] else null
            if (key != null) {
                out.append(key)
                continue
            }
            if (!Character.isLetter(cp)) continue
            val mapped = (if (cp < 0x10000) TABLE[cp.toChar()] else null) ?: stripDiacritics(cp)
            if (mapped.isEmpty()) return null
            for (ch in mapped) {
                if (columnOf(ch) >= 0) {
                    out.append(ch)
                    continue
                }
                out.append(folds[ch] ?: return null)
            }
        }
        return out.toString()
    }

    private fun stripDiacritics(cp: Int): String {
        val nfd = Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFD)
        val sb = StringBuilder(nfd.length)
        for (ch in nfd) {
            when (Character.getType(ch).toByte()) {
                Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> {}
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
