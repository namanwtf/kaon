package io.github.namanwtf.kaon.prediction

import java.io.InputStream
import java.util.Locale
import java.util.zip.CRC32

/** Per-word flag bits stored in a KDIC file (see `prediction/docs/kdic-format.md`). */
object WordFlags {
    /** Offensive word: never suggested as a completion/correction/next word unless the user typed it fully. */
    const val OFFENSIVE = 1

    /** Proper noun: displayed with a capital first letter ("Paris", "I'm"). */
    const val PROPER = 2

    /** Acronym: displayed in upper case ("USA"). */
    const val ACRONYM = 4
}

/** A next-word candidate from the dictionary's bigram table. [probability] is P(word | previous word), roughly. */
data class BigramFollower(val word: String, val probability: Float)

/** Thrown for malformed or truncated dictionary data. */
class KdicFormatException(message: String) : RuntimeException(message)

/**
 * A read-only KDIC dictionary: a packed pre-order trie of lower-case words with a frequency (0..255) and flags per
 * word, an optional bigram table and optional exact-case spellings. The whole file is kept as one [ByteArray] and
 * navigated in place; the only structure built at load time is the word-id -> node-offset array (4 bytes per word).
 *
 * Thread safety: instances are immutable after construction and may be shared between threads.
 *
 * Words are stored lower-cased with the language's own rules ([locale]); use [displayForm] to get the spelling to
 * show ("paris" -> "Paris").
 */
class KdicDictionary private constructor(
    val language: String,
    private val data: ByteArray,
    private val alphabet: CharArray,
    private val trieStart: Int,
    private val trieEnd: Int,
    private val bigramStart: Int,
    private val bigramEnd: Int,
    private val casedStart: Int,
    private val casedEnd: Int,
    val wordCount: Int,
) {
    /** Locale used for lower/upper-casing in this language (matters for Turkish "I"/"ı"). */
    val locale: Locale = Locale.forLanguageTag(language)

    private val minChar: Int = if (alphabet.isEmpty()) 0 else alphabet[0].code
    private val symbolTable: ByteArray
    internal val alphabetFolded: CharArray = CharArray(alphabet.size) { Folding.fold(alphabet[it]) }

    /** Offset in [data] of the node of word id `i`; ascending because ids are pre-order ranks. */
    private val termOffsets = IntArray(wordCount)

    private var startIds = IntArray(0)
    private var startWeights = IntArray(0)
    private var bigramFirstIds = IntArray(0)
    private var bigramBlob = IntArray(0)
    private var casedIds = IntArray(0)
    private var casedForms: Array<String> = emptyArray()

    init {
        val span = if (alphabet.isEmpty()) 1 else alphabet.last().code - minChar + 1
        symbolTable = ByteArray(span)
        for (i in alphabet.indices) symbolTable[alphabet[i].code - minChar] = (i + 1).toByte()
        scanTrie()
        scanBigrams()
        scanCased()
    }

    val hasBigrams: Boolean get() = bigramEnd > bigramStart

    /**
     * This dictionary with no word pairs and no sentence starters, sharing the same bytes: the same words, frequencies,
     * flags and cased forms. Returns this dictionary when it has no pairs. Made once and kept with this dictionary (its word
     * index is about the size of the dictionary's own), so an engine built again on it costs nothing more.
     */
    fun withoutPairs(): KdicDictionary = if (!hasBigrams) this else noPairs

    private val noPairs: KdicDictionary by lazy {
        KdicDictionary(language, data, alphabet, trieStart, trieEnd, bigramStart, bigramStart, casedStart, casedEnd, wordCount)
    }

    /**
     * This dictionary with the word pairs and sentence starters of [pairsFile] in place of its own: the same words,
     * frequencies, flags and cased forms. [pairsFile] is a `.kdp` file (`tools/dicts/older_pairs.py`): "KDPS", version 1,
     * the language, the CRC-32 of the word trie its pairs belong to, the length of its bigram section, the section, the
     * CRC-32 of everything before. It is refused ([KdicFormatException]) unless it is whole, for this language and for this
     * very word trie (a pair names its words by their place in the trie), and its section passes the checks of a dictionary's.
     * The bytes are copied (about the size of the dictionary).
     */
    fun withPairsFrom(pairsFile: ByteArray): KdicDictionary {
        val b = pairsFile
        try {
            if (b.size < 18 || b[0] != 'K'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != 'P'.code.toByte() ||
                b[3] != 'S'.code.toByte()
            ) {
                throw KdicFormatException("not a KDPS file")
            }
            if (b[4].toInt() != PAIRS_VERSION) throw KdicFormatException("unsupported KDPS version ${b[4]}")
            val langLen = b[5].toInt() and 0xFF
            if (String(b, 6, langLen, Charsets.US_ASCII) != language) throw KdicFormatException("pairs of another language")
            var pos = 6 + langLen
            val trieCrc = int32(b, pos).toLong() and 0xFFFFFFFFL
            val len = int32(b, pos + 4)
            pos += 8
            if (len < 0 || pos.toLong() + len + 4 != b.size.toLong()) throw KdicFormatException("length mismatch")
            val crc = CRC32().apply { update(b, 0, b.size - 4) }.value
            if (crc != (int32(b, b.size - 4).toLong() and 0xFFFFFFFFL)) throw KdicFormatException("checksum mismatch")
            val own = CRC32().apply { update(data, trieStart, trieEnd - trieStart) }.value
            if (own != trieCrc) throw KdicFormatException("pairs of another word list")
            val cased = casedEnd - casedStart
            val out = ByteArray(trieEnd + len + cased)
            System.arraycopy(data, 0, out, 0, trieEnd)
            System.arraycopy(b, pos, out, trieEnd, len)
            System.arraycopy(data, casedStart, out, trieEnd + len, cased)
            return KdicDictionary(
                language, out, alphabet, trieStart, trieEnd, trieEnd, trieEnd + len, trieEnd + len, out.size, wordCount,
            )
        } catch (e: KdicFormatException) {
            throw e
        } catch (e: RuntimeException) {
            throw KdicFormatException("truncated or corrupt pairs file")
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Public lookups

    /** True if [word] (already lower-cased with [locale]) is a word of this dictionary. */
    fun contains(word: String): Boolean = find(word) >= 0

    /** Frequency 0..255 of [word] (lower-case), or -1 if absent. Roughly 32 x the word's Zipf value. */
    fun frequency(word: String): Int {
        val p = find(word)
        return if (p < 0) -1 else freqAt(p)
    }

    /** Flags of [word] ([WordFlags]) or -1 if absent. */
    fun flags(word: String): Int {
        val p = find(word)
        return if (p < 0) -1 else flagsAt(p)
    }

    /** The spelling to show for [word]: exact-case form, capitalised or upper-cased according to its flags. */
    fun displayForm(word: String): String {
        val p = find(word)
        return if (p < 0) word else displayFormAt(p, word)
    }

    /** All words in id (alphabetical) order. Intended for tools and tests, not the typing path. */
    fun words(): List<String> = List(wordCount) { wordAtId(it) }

    /**
     * Visits every word in alphabetical order in one pass: the lower-case [word], its display spelling, frequency 0..255 and
     * [WordFlags]. For building other word lists (such as the swipe lexicon) without a lookup per word.
     */
    fun forEachEntry(visit: (word: String, display: String, frequency: Int, flags: Int) -> Unit) {
        for (id in 0 until wordCount) {
            val p = termOffsets[id]
            val w = wordAtId(id)
            visit(w, displayFormAt(p, w), freqAt(p), flagsAt(p))
        }
    }

    /** The word with id [id] (0 until [wordCount]). */
    fun wordAtId(id: Int): String {
        if (id < 0 || id >= wordCount) throw IndexOutOfBoundsException("word id $id")
        val target = termOffsets[id]
        val sb = StringBuilder()
        var q = trieStart
        while (true) {
            var p = q
            while (true) {
                val next = nextSibling(p)
                if (next < 0 || target < next) break
                p = next
            }
            sb.append(alphabet[symbolAt(p)])
            if (p == target) return sb.toString()
            q = childrenStart(p)
        }
    }

    /** Followers of [previousWord] (lower-case) from the bigram table, most likely first. Empty if none. */
    fun followersOf(previousWord: String): List<BigramFollower> {
        if (!hasBigrams) return emptyList()
        val p = find(previousWord)
        if (p < 0) return emptyList()
        val first = java.util.Arrays.binarySearch(bigramFirstIds, idAt(p))
        if (first < 0) return emptyList()
        var pos = bigramBlob[first]
        val count = readVarint(pos)
        pos += varintLength(pos)
        val out = ArrayList<BigramFollower>(count)
        var id = 0
        repeat(count) {
            id += readVarint(pos)
            pos += varintLength(pos)
            out.add(BigramFollower(wordAtId(id), weightToProbability(data[pos].toInt() and 0xFF)))
            pos++
        }
        out.sortByDescending { it.probability }
        return out
    }

    /**
     * The probability of [word] after [previousWord] (both lower-case) from the bigram table, 0 if the pair is not there. Walks
     * the follower ids of [previousWord] (stored in ascending order) and stops at [word]'s id, without spelling any word out:
     * a few hundred nanoseconds where [followersOf] builds every follower's string.
     */
    fun pairProbability(previousWord: String, word: String): Float {
        if (!hasBigrams) return 0f
        val p = find(previousWord)
        if (p < 0) return 0f
        val q = find(word)
        if (q < 0) return 0f
        val first = java.util.Arrays.binarySearch(bigramFirstIds, idAt(p))
        if (first < 0) return 0f
        val target = idAt(q)
        var pos = bigramBlob[first]
        val count = readVarint(pos)
        pos += varintLength(pos)
        var id = 0
        repeat(count) {
            id += readVarint(pos)
            pos += varintLength(pos)
            if (id == target) return weightToProbability(data[pos].toInt() and 0xFF)
            if (id > target) return 0f
            pos++
        }
        return 0f
    }

    /** The size of the dictionary's data in bytes; with [language] and [wordCount], tells one dictionary file from another. */
    val byteSize: Int get() = data.size

    /** The CRC-32 the file's header gives for its content: tells two versions of a dictionary apart without reading them. */
    val checksum: Long get() = int32(data, trieStart - 4).toLong() and 0xFFFFFFFFL

    /** Likely first words of a sentence (empty if the dictionary has none), most likely first. Built once, then shared. */
    fun sentenceStarters(): List<BigramFollower> = starters

    private val starters: List<BigramFollower> by lazy {
        java.util.Collections.unmodifiableList(
            List(startIds.size) { BigramFollower(wordAtId(startIds[it]), weightToProbability(startWeights[it])) }
                .sortedByDescending { it.probability },
        )
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Node-level API used by the search code in this module

    internal val trieBegin: Int get() = trieStart
    internal val alphabetChars: CharArray get() = alphabet

    internal fun symbolOfChar(c: Char): Int {
        val i = c.code - minChar
        if (i < 0 || i >= symbolTable.size) return -1
        return (symbolTable[i].toInt() and 0xFF) - 1
    }

    internal fun symbolAt(p: Int): Int = data[p + 1].toInt() and 0xFF
    internal fun isWordAt(p: Int): Boolean = data[p].toInt() and 0x20 != 0
    internal fun hasChildAt(p: Int): Boolean = data[p].toInt() and 0x40 != 0
    internal fun hasSiblingAt(p: Int): Boolean = data[p].toInt() and 0x80 != 0
    internal fun flagsAt(p: Int): Int = (data[p].toInt() shr 2) and 7

    internal fun freqAt(p: Int): Int = data[recordEnd(p) - 1].toInt() and 0xFF

    /** Offset of the first child of node [p] (only valid when it has children). */
    internal fun childrenStart(p: Int): Int = recordEnd(p)

    /** Offset of the next sibling of node [p], or -1 if it is the last. */
    internal fun nextSibling(p: Int): Int {
        val b0 = data[p].toInt() and 0xFF
        if (b0 and 0x80 == 0) return -1
        var q = p + 2
        var skip = 0
        if (b0 and 0x40 != 0) {
            skip = readVarint(q)
            q += varintLength(q)
        }
        if (b0 and 0x20 != 0) q++
        return q + skip
    }

    private fun recordEnd(p: Int): Int {
        val b0 = data[p].toInt() and 0xFF
        var q = p + 2
        if (b0 and 0xC0 == 0xC0) q += varintLength(q)
        if (b0 and 0x20 != 0) q++
        return q
    }

    /** Id (pre-order rank among words) of the word node at [p]. */
    internal fun idAt(p: Int): Int = java.util.Arrays.binarySearch(termOffsets, p)

    /** Offset of the node for the lower-case [word], or -1 if it is not a word of this dictionary. */
    internal fun find(word: String): Int {
        if (word.isEmpty() || trieEnd == trieStart) return -1
        var q = trieStart
        var p = -1
        for (i in word.indices) {
            val sym = symbolOfChar(word[i])
            if (sym < 0) return -1
            p = q
            while (symbolAt(p) != sym) {
                if (symbolAt(p) > sym) return -1
                p = nextSibling(p)
                if (p < 0) return -1
            }
            if (i < word.length - 1) {
                if (!hasChildAt(p)) return -1
                q = childrenStart(p)
            }
        }
        return if (isWordAt(p)) p else -1
    }

    internal fun displayFormAt(p: Int, word: String): String {
        if (casedIds.isNotEmpty()) {
            val i = java.util.Arrays.binarySearch(casedIds, idAt(p))
            if (i >= 0) return casedForms[i]
        }
        val fl = flagsAt(p)
        return when {
            fl and WordFlags.ACRONYM != 0 -> word.uppercase(locale)
            fl and WordFlags.PROPER != 0 -> capitalise(word, locale)
            else -> word
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Decoding helpers

    /** Reads an unsigned LEB128 varint of at most 5 bytes that fits in 31 bits. Reading past the end of the array throws. */
    private fun readVarint(pos: Int): Int {
        var shift = 0
        var v = 0
        var p = pos
        while (true) {
            val b = data[p++].toInt() and 0xFF
            if (shift == 28 && b > 0x07) throw KdicFormatException("varint out of range")
            v = v or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) return v
            shift += 7
            if (shift > 28) throw KdicFormatException("varint too long")
        }
    }

    private fun varintLength(pos: Int): Int {
        var n = 1
        var p = pos
        while (data[p++].toInt() and 0x80 != 0) n++
        return n
    }

    /** Cursor for the load-time scans: reads varints and bytes without ever going past [end]. */
    private inner class Cursor(var pos: Int, val end: Int) {
        val remaining: Int get() = end - pos

        fun varint(): Int {
            if (pos >= end) throw KdicFormatException("section truncated")
            val v = readVarint(pos)
            val len = varintLength(pos)
            if (pos + len > end) throw KdicFormatException("section truncated")
            pos += len
            return v
        }

        fun byte(): Int {
            if (pos >= end) throw KdicFormatException("section truncated")
            return data[pos++].toInt() and 0xFF
        }

        fun skip(n: Int) {
            if (n < 0 || n > remaining) throw KdicFormatException("section truncated")
            pos += n
        }
    }

    /**
     * Walks the whole trie once and checks everything the lookups rely on, so that no query can read out of range, loop
     * or recurse without end on a damaged file: every record lies inside the section, symbols are in the alphabet and
     * strictly ascending among siblings, a node with children is followed by them, and every sibling skip is positive
     * and equals the true size of the node's descendants. Also fills the word-id table.
     */
    private fun scanTrie() {
        if (trieEnd == trieStart) {
            if (wordCount != 0) throw KdicFormatException("trie size mismatch (0 of $wordCount words)")
            return
        }
        // one frame per open sibling group: last symbol seen, where the owner's next sibling must start (-1: none)
        var lastSym = IntArray(16)
        var expectEnd = IntArray(16)
        var ownerHasSibling = BooleanArray(16)
        var depth = 0
        lastSym[0] = -1
        expectEnd[0] = -1
        var p = trieStart
        var n = 0
        var finished = false
        while (p < trieEnd) {
            if (finished) throw KdicFormatException("data after the end of the trie")
            if (p + 2 > trieEnd) throw KdicFormatException("trie record truncated")
            val b0 = data[p].toInt() and 0xFF
            val sym = data[p + 1].toInt() and 0xFF
            if (sym >= alphabet.size) throw KdicFormatException("symbol out of range")
            if (sym <= lastSym[depth]) throw KdicFormatException("siblings not in ascending order")
            lastSym[depth] = sym
            val hasSibling = b0 and 0x80 != 0
            val hasChild = b0 and 0x40 != 0
            var q = p + 2
            var skip = 0
            if (hasSibling && hasChild) {
                if (q >= trieEnd) throw KdicFormatException("trie record truncated")
                skip = readVarint(q)
                q += varintLength(q)
                if (skip <= 0) throw KdicFormatException("bad sibling skip")
            }
            if (b0 and 0x20 != 0) {
                if (n >= wordCount) throw KdicFormatException("more words than declared")
                termOffsets[n++] = p
                q++
            }
            if (q > trieEnd) throw KdicFormatException("trie record truncated")
            if (hasChild) {
                if (q >= trieEnd) throw KdicFormatException("node declares children but the trie ends")
                if (hasSibling && (skip.toLong() + q > trieEnd)) throw KdicFormatException("sibling skip beyond the trie")
                if (++depth >= MAX_DEPTH) throw KdicFormatException("trie too deep")
                if (depth == lastSym.size) {
                    lastSym = lastSym.copyOf(depth * 2)
                    expectEnd = expectEnd.copyOf(depth * 2)
                    ownerHasSibling = ownerHasSibling.copyOf(depth * 2)
                }
                lastSym[depth] = -1
                ownerHasSibling[depth] = hasSibling
                expectEnd[depth] = if (hasSibling) q + skip else -1
            } else {
                var more = hasSibling
                while (!more) {
                    if (depth == 0) {
                        finished = true
                        break
                    }
                    if (ownerHasSibling[depth] && expectEnd[depth] != q) throw KdicFormatException("sibling skip does not match the subtree")
                    more = ownerHasSibling[depth]
                    depth--
                }
            }
            p = q
        }
        if (!finished || p != trieEnd || n != wordCount) throw KdicFormatException("trie size mismatch ($n of $wordCount words)")
    }

    /** Checks the bigram section completely (ranges, ordering, sizes) and indexes it. Allocations are bounded by the section size. */
    private fun scanBigrams() {
        if (bigramEnd <= bigramStart) return
        val c = Cursor(bigramStart, bigramEnd)
        val nStart = c.varint()
        if (nStart > c.remaining / 2) throw KdicFormatException("starter count too large")
        startIds = IntArray(nStart)
        startWeights = IntArray(nStart)
        for (i in 0 until nStart) {
            val id = c.varint()
            if (id >= wordCount) throw KdicFormatException("starter word id out of range")
            startIds[i] = id
            startWeights[i] = c.byte()
        }
        val nEntries = c.varint()
        if (nEntries > c.remaining / 2) throw KdicFormatException("entry count too large")
        bigramFirstIds = IntArray(nEntries)
        bigramBlob = IntArray(nEntries)
        var id = 0L
        for (i in 0 until nEntries) {
            val delta = c.varint()
            if (i > 0 && delta == 0) throw KdicFormatException("bigram entries not ascending")
            id += delta
            if (id >= wordCount) throw KdicFormatException("bigram word id out of range")
            val len = c.varint()
            if (len < 1 || len > c.remaining) throw KdicFormatException("bigram blob out of range")
            bigramFirstIds[i] = id.toInt()
            bigramBlob[i] = c.pos
            val blob = Cursor(c.pos, c.pos + len)
            val count = blob.varint()
            if (count > blob.remaining / 2) throw KdicFormatException("follower count too large")
            var fid = 0L
            repeat(count) {
                fid += blob.varint()
                if (fid >= wordCount) throw KdicFormatException("follower word id out of range")
                blob.byte()
            }
            if (blob.remaining != 0) throw KdicFormatException("bigram blob size mismatch")
            c.skip(len)
        }
        if (c.remaining != 0) throw KdicFormatException("bigram section size mismatch")
    }

    private fun scanCased() {
        if (casedEnd <= casedStart) return
        val c = Cursor(casedStart, casedEnd)
        val n = c.varint()
        if (n > c.remaining / 2) throw KdicFormatException("cased count too large")
        casedIds = IntArray(n)
        val forms = ArrayList<String>(n)
        var id = 0L
        for (i in 0 until n) {
            val delta = c.varint()
            if (i > 0 && delta == 0) throw KdicFormatException("cased forms not ascending")
            id += delta
            if (id >= wordCount) throw KdicFormatException("cased word id out of range")
            val len = c.varint()
            if (len > c.remaining) throw KdicFormatException("cased form out of range")
            casedIds[i] = id.toInt()
            forms.add(String(data, c.pos, len, Charsets.UTF_8))
            c.skip(len)
        }
        if (c.remaining != 0) throw KdicFormatException("cased section size mismatch")
        casedForms = forms.toTypedArray()
    }

    companion object {
        const val VERSION = 1

        /** The version of the `.kdp` files [withPairsFrom] reads. */
        const val PAIRS_VERSION = 1
        const val FILE_HAS_BIGRAMS = 1
        const val FILE_HAS_CASED = 2

        /** Parses a whole KDIC file. Verifies the checksum unless [verifyChecksum] is false. */
        @JvmStatic
        @JvmOverloads
        fun read(bytes: ByteArray, verifyChecksum: Boolean = true): KdicDictionary {
            try {
                return parse(bytes, verifyChecksum)
            } catch (e: KdicFormatException) {
                throw e
            } catch (e: RuntimeException) {
                throw KdicFormatException("truncated or corrupt dictionary")
            } catch (e: OutOfMemoryError) {
                throw KdicFormatException("corrupt dictionary (sizes out of range)")
            }
        }

        /** Reads the whole stream (it is not closed) and parses it. */
        @JvmStatic
        fun read(stream: InputStream): KdicDictionary = read(stream.readBytes())

        private fun parse(b: ByteArray, verify: Boolean): KdicDictionary {
            if (b.size < 8 || b[0] != 'K'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != 'I'.code.toByte() ||
                b[3] != 'C'.code.toByte()
            ) {
                throw KdicFormatException("not a KDIC file")
            }
            if (b[4].toInt() != VERSION) throw KdicFormatException("unsupported KDIC version ${b[4]}")
            var pos = 6
            val langLen = b[pos++].toInt() and 0xFF
            val lang = String(b, pos, langLen, Charsets.US_ASCII)
            pos += langLen
            val wordCount = int32(b, pos)
            pos += 4
            val alphaLen = b[pos++].toInt() and 0xFF
            val alphabet = CharArray(alphaLen) {
                (int16(b, pos + 2 * it)).toChar()
            }
            pos += 2 * alphaLen
            val trieLen = int32(b, pos)
            val bigramLen = int32(b, pos + 4)
            val casedLen = int32(b, pos + 8)
            val crcPos = pos + 12
            val crc = int32(b, crcPos).toLong() and 0xFFFFFFFFL
            pos += 16
            if (wordCount < 0 || trieLen < 0 || bigramLen < 0 || casedLen < 0 ||
                pos.toLong() + trieLen + bigramLen + casedLen != b.size.toLong()
            ) {
                throw KdicFormatException("length mismatch")
            }
            for (i in 1 until alphaLen) if (alphabet[i] <= alphabet[i - 1]) throw KdicFormatException("alphabet not sorted")
            if (verify && checksum(b, crcPos) != crc) throw KdicFormatException("checksum mismatch")
            // a word needs at least 3 bytes (flags, symbol, frequency): refuse sizes that cannot be true before allocating
            if (wordCount.toLong() * 3 > trieLen) throw KdicFormatException("word count does not fit the trie")
            return KdicDictionary(
                lang, b, alphabet,
                trieStart = pos, trieEnd = pos + trieLen,
                bigramStart = pos + trieLen, bigramEnd = pos + trieLen + bigramLen,
                casedStart = pos + trieLen + bigramLen, casedEnd = b.size,
                wordCount = wordCount,
            )
        }

        /** CRC-32 of every byte of the file except the four checksum bytes at [crcPos], so the header is protected too. */
        internal fun checksum(b: ByteArray, crcPos: Int): Long {
            val c = CRC32()
            c.update(b, 0, crcPos)
            c.update(b, crcPos + 4, b.size - crcPos - 4)
            return c.value
        }

        private const val MAX_DEPTH = 256

        private fun int16(b: ByteArray, p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)
        private fun int32(b: ByteArray, p: Int) =
            int16(b, p) or (int16(b, p + 2) shl 16)

        /** Decodes the stored bigram weight (1..255, = 255 + 28 * log2 p) back to a probability. */
        internal fun weightToProbability(w: Int): Float =
            Math.pow(2.0, (w - 255) / 28.0).toFloat()

        internal fun capitalise(word: String, locale: Locale): String {
            // Georgian (Mkhedruli) has no capitals: its Unicode upper case (Mtavruli) is for all-caps text only
            if (word.isEmpty() || word[0] in '\u10D0'..'\u10FA' || word[0] in '\u10FD'..'\u10FF') return word
            val first = word.substring(0, 1).uppercase(locale)
            return first + word.substring(1)
        }
    }
}
