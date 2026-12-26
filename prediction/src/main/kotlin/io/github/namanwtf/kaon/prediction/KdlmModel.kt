package io.github.namanwtf.kaon.prediction

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * A next-word model of one language, the "Better suggestions" download (docs/PREDICTION_PACKS.md): a smoothed trigram model
 * (interpolated Kneser-Ney, built by `tools/dicts/build_prediction_packs.py`) in back-off form, read in place from a `.kdlm`
 * file (`prediction/docs/kdlm-format.md`). Nothing is built at load time but a table of the 64 most likely single words: the
 * file can be memory-mapped, so the model costs the pages it touches rather than its size in heap.
 *
 * P(w | a b) is the stored probability of the triple (a b w) if there is one; else the back-off weight of the context (a b)
 * (1 for a context without triples) times P(w | b), which is the stored pair's probability or b's back-off weight times the
 * single word's probability. A sentence start is the word BOS, a word the model does not know is UNK.
 *
 * Thread safety: immutable after construction (only absolute reads of [buf]); may be shared between threads.
 */
class KdlmModel private constructor(
    val language: String,
    private val buf: ByteBuffer,
    /** Number of words; ids 0 until [wordCount], then BOS and UNK. */
    val wordCount: Int,
    private val nBi: Int,
    private val nTriCtx: Int,
    private val nTri: Int,
    private val wordBytes: Int,
    private val bodyStart: Int,
) {
    private val bos = wordCount
    private val unk = wordCount + 1
    private val wordEndAt = bodyStart
    private val blobAt = wordEndAt + 4 * wordCount
    private val uniAt = blobAt + wordBytes
    private val biStartAt = uniAt + wordCount + 2
    private val biBowAt = biStartAt + 4 * (wordCount + 3)
    private val biIdAt = biBowAt + wordCount + 2
    private val biQAt = biIdAt + 2 * nBi
    private val triKeyAt = biQAt + nBi
    private val triStartAt = triKeyAt + 4 * nTriCtx
    private val triBowAt = triStartAt + 4 * (nTriCtx + 1)
    private val triIdAt = triBowAt + nTriCtx
    private val triQAt = triIdAt + 2 * nTri
    private val endAt = triQAt + nTri

    /** The words most likely on their own, most likely first: the candidates of last resort. */
    private val topWords: IntArray

    init {
        if (endAt != buf.limit()) throw KdlmFormatException("length mismatch")
        validate()
        topWords = topSingleWords(TOP)
    }

    /** Bytes of the model file. */
    val byteSize: Int get() = buf.limit()

    /** The place of the previous words in the model: the two words before the one typed or wanted ([context]). */
    class Context internal constructor(internal val owner: KdlmModel, internal val a: Int, internal val b: Int, internal val tri: Int) {
        /** Back-off weight of the two-word context: 1 when it has no triples. */
        internal var triBow: Float = 1f
    }

    /**
     * The context of the words [previous] (oldest first, lower case, as the keyboard has them: the words before in the same
     * sentence; empty at its start). Only the last two count; a word the model does not know is UNK. With [knownStart] false
     * the word before the last one is unknown (the caller only has one word), and only the pair model is used.
     */
    fun context(previous: List<String>, knownStart: Boolean = true): Context {
        val n = previous.size
        val b = if (n == 0) bos else idOrUnk(previous[n - 1])
        val a = when {
            n >= 2 -> idOrUnk(previous[n - 2])
            n == 1 && knownStart -> bos
            n == 0 -> bos
            else -> -1
        }
        val tri = if (a < 0) -1 else triIndex(a, b)
        return Context(this, a, b, tri).also { if (tri >= 0) it.triBow = deq(u8(triBowAt + tri)) }
    }

    private fun idOrUnk(w: String): Int = id(w).let { if (it < 0) unk else it }

    /** True when the model knows the lower-case [word]. */
    fun knows(word: String): Boolean = id(word) >= 0

    /** P(word | context), or 0 when the model does not know [word] (lower case). [ctx] must be one of this model's. */
    fun probability(ctx: Context, word: String): Float {
        val id = id(word)
        return if (id < 0) 0f else probability(ctx, id)
    }

    /** P(id | context) for a word id of this model (0 until [wordCount]); [ctx] must be one of this model's. */
    fun probability(ctx: Context, id: Int): Float {
        require(ctx.owner === this) { "a context of another model" }
        require(id in 0 until wordCount) { "word id out of range: $id" }
        if (ctx.tri >= 0) {
            val s = u32(triStartAt + 4 * ctx.tri)
            val e = u32(triStartAt + 4 * (ctx.tri + 1))
            val i = search(triIdAt, s, e, id)
            if (i >= 0) return deq(u8(triQAt + i))
        }
        return ctx.triBow * pairProbability(ctx.b, id)
    }

    private fun pairProbability(b: Int, id: Int): Float {
        val s = u32(biStartAt + 4 * b)
        val e = u32(biStartAt + 4 * (b + 1))
        val i = search(biIdAt, s, e, id)
        if (i >= 0) return deq(u8(biQAt + i))
        return deq(u8(biBowAt + b)) * deq(u8(uniAt + id))
    }

    /**
     * The [max] most likely next words after [ctx] whose accent-folded form starts with [foldedPrefix] (lower case, folded as
     * [Folding]; empty: every word), most likely first, with their probabilities. With a prefix only the words the context's
     * triples and pairs name are looked at (the dictionary's own search brings the others); with none, also the most likely
     * single words. A few thousand entries read at most.
     */
    fun best(ctx: Context, max: Int, foldedPrefix: String = ""): List<Scored> {
        require(ctx.owner === this) { "a context of another model" }
        if (max <= 0) return emptyList()
        val (lo, hi) = if (foldedPrefix.isEmpty()) 0 to wordCount else prefixRange(foldedPrefix)
        if (lo >= hi) return emptyList()
        val top = Top(max)
        var ts = 0
        var te = 0
        if (ctx.tri >= 0) {
            ts = lowerBound(triIdAt, u32(triStartAt + 4 * ctx.tri), u32(triStartAt + 4 * (ctx.tri + 1)), lo)
            te = lowerBound(triIdAt, ts, u32(triStartAt + 4 * (ctx.tri + 1)), hi)
            for (i in ts until te) top.offer(u16(triIdAt + 2 * i), deq(u8(triQAt + i)))
        }
        val bs = lowerBound(biIdAt, u32(biStartAt + 4 * ctx.b), u32(biStartAt + 4 * (ctx.b + 1)), lo)
        val be = lowerBound(biIdAt, bs, u32(biStartAt + 4 * (ctx.b + 1)), hi)
        var t = ts
        for (i in bs until be) {
            val id = u16(biIdAt + 2 * i)
            while (t < te && u16(triIdAt + 2 * t) < id) t++
            if (t < te && u16(triIdAt + 2 * t) == id) continue // its triple's probability is already offered
            top.offer(id, ctx.triBow * deq(u8(biQAt + i)))
        }
        if (foldedPrefix.isEmpty()) {
            for (id in topWords) if (!top.has(id)) top.offer(id, probability(ctx, id))
        }
        return top.sorted().map { Scored(wordAt(it.first), it.second) }
    }

    /** A word and its probability. */
    data class Scored(val word: String, val probability: Float)

    // -----------------------------------------------------------------------------------------------------------------
    // Words: sorted by their folded form, then as written (UTF-16 order, as Kotlin compares strings)

    /** The id of the lower-case [word], or -1. */
    fun id(word: String): Int {
        if (word.isEmpty()) return -1
        val f = fold(word)
        var lo = 0
        var hi = wordCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compareWord(mid, f, word)
            if (c == 0) return mid
            if (c < 0) lo = mid + 1 else hi = mid - 1
        }
        return -1
    }

    /** The word with id [id]. */
    fun wordAt(id: Int): String {
        val s = if (id == 0) 0 else u32(wordEndAt + 4 * (id - 1))
        val e = u32(wordEndAt + 4 * id)
        val bytes = ByteArray(e - s)
        for (i in bytes.indices) bytes[i] = buf.get(blobAt + s + i)
        return String(bytes, Charsets.UTF_8)
    }

    /** Ids [first, second) of the words whose folded form starts with [foldedPrefix]. */
    fun prefixRange(foldedPrefix: String): Pair<Int, Int> {
        var lo = 0
        var hi = wordCount
        while (lo < hi) { // first word whose folded form is not before the prefix
            val mid = (lo + hi) ushr 1
            if (comparePrefix(mid, foldedPrefix) < 0) lo = mid + 1 else hi = mid
        }
        val start = lo
        hi = wordCount
        while (lo < hi) { // first word after every word that starts with it
            val mid = (lo + hi) ushr 1
            if (comparePrefix(mid, foldedPrefix) <= 0) lo = mid + 1 else hi = mid
        }
        return start to lo
    }

    private fun compareWord(id: Int, folded: String, word: String): Int {
        val c = compareAt(id, folded, fold = true, prefix = false)
        return if (c != 0) c else compareAt(id, word, fold = false, prefix = false)
    }

    /** <0: the word's folded form comes before [prefix] (and does not start with it); 0: it starts with it; >0: after. */
    private fun comparePrefix(id: Int, prefix: String): Int = compareAt(id, prefix, fold = true, prefix = true)

    /**
     * The word [id] compared with [s] as `String.compareTo` compares (UTF-16 code units), read in place from the file's UTF-8
     * without allocating: folded first ([Folding]) when [fold]. With [prefix], a word that starts with [s] compares as 0.
     */
    private fun compareAt(id: Int, s: String, fold: Boolean, prefix: Boolean): Int {
        var p = blobAt + if (id == 0) 0 else u32(wordEndAt + 4 * (id - 1))
        val end = blobAt + u32(wordEndAt + 4 * id)
        var i = 0
        var pending = -1
        while (true) {
            val unit: Int
            if (pending >= 0) {
                unit = pending
                pending = -1
            } else if (p < end) {
                val b0 = u8(p)
                when {
                    b0 < 0x80 -> { unit = b0; p += 1 }
                    b0 < 0xE0 -> { unit = ((b0 and 0x1F) shl 6) or (u8(p + 1) and 0x3F); p += 2 }
                    b0 < 0xF0 -> { unit = ((b0 and 0x0F) shl 12) or ((u8(p + 1) and 0x3F) shl 6) or (u8(p + 2) and 0x3F); p += 3 }
                    else -> {
                        val cp = ((b0 and 0x07) shl 18) or ((u8(p + 1) and 0x3F) shl 12) or ((u8(p + 2) and 0x3F) shl 6) or (u8(p + 3) and 0x3F)
                        p += 4
                        val v = (cp - 0x10000) and 0xFFFFF
                        unit = 0xD800 + (v shr 10)
                        pending = 0xDC00 + (v and 0x3FF)
                    }
                }
            } else {
                return if (i == s.length) 0 else -1 // the word ended first: it comes before
            }
            if (i == s.length) return if (prefix) 0 else 1
            val a = if (fold) Folding.fold(unit.toChar()).code else unit
            val d = a - s[i].code
            if (d != 0) return d
            i++
        }
    }

    // -----------------------------------------------------------------------------------------------------------------
    // Reading

    private fun u8(p: Int): Int = buf.get(p).toInt() and 0xFF
    private fun u16(p: Int): Int = buf.getShort(p).toInt() and 0xFFFF
    private fun u32(p: Int): Int = buf.getInt(p)

    /** Index in [s, e) of the u16 array at [at] holding [id], or -1. */
    private fun search(at: Int, s: Int, e: Int, id: Int): Int {
        var lo = s
        var hi = e - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = u16(at + 2 * mid)
            if (v == id) return mid
            if (v < id) lo = mid + 1 else hi = mid - 1
        }
        return -1
    }

    /** First index in [s, e) of the u16 array at [at] whose value is at least [id]. */
    private fun lowerBound(at: Int, s: Int, e: Int, id: Int): Int {
        var lo = s
        var hi = e
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (u16(at + 2 * mid) < id) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun triIndex(a: Int, b: Int): Int {
        val key = (b.toLong() shl 16) or a.toLong()
        var lo = 0
        var hi = nTriCtx - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = u32(triKeyAt + 4 * mid).toLong() and 0xFFFFFFFFL
            if (v == key) return mid
            if (v < key) lo = mid + 1 else hi = mid - 1
        }
        return -1
    }

    private fun topSingleWords(n: Int): IntArray {
        val t = Top(n)
        for (id in 0 until wordCount) t.offer(id, deq(u8(uniAt + id)))
        return t.sorted().map { it.first }.toIntArray()
    }

    /**
     * Checks everything the lookups rely on, so that no question can read out of range: word ends ascending and inside the
     * blob, pair and triple ranges ascending and inside their arrays, ids ascending per context and below [wordCount], the
     * two-word contexts strictly ascending and of known words. One pass over the file.
     */
    private fun validate() {
        var prev = 0
        for (i in 0 until wordCount) {
            val e = u32(wordEndAt + 4 * i)
            if (e <= prev || e > wordBytes) throw KdlmFormatException("word table out of order")
            prev = e
        }
        if (wordCount > 0 && prev != wordBytes) throw KdlmFormatException("word blob size mismatch")
        checkRanges(biStartAt, wordCount + 2, nBi, biIdAt, "pair")
        checkRanges(triStartAt, nTriCtx, nTri, triIdAt, "triple")
        var last = -1L
        for (i in 0 until nTriCtx) {
            val k = u32(triKeyAt + 4 * i).toLong() and 0xFFFFFFFFL
            if (k <= last) throw KdlmFormatException("contexts not ascending")
            if ((k shr 16) > unk || (k and 0xFFFF) > unk) throw KdlmFormatException("context word out of range")
            last = k
        }
    }

    private fun checkRanges(startAt: Int, contexts: Int, entries: Int, idAt: Int, what: String) {
        var s = u32(startAt)
        if (s != 0) throw KdlmFormatException("$what ranges do not start at 0")
        for (c in 0 until contexts) {
            val e = u32(startAt + 4 * (c + 1))
            if (e < s || e > entries) throw KdlmFormatException("$what ranges out of order")
            var lastId = -1
            for (i in s until e) {
                val id = u16(idAt + 2 * i)
                if (id <= lastId || id >= wordCount) throw KdlmFormatException("$what ids out of order")
                lastId = id
            }
            s = e
        }
        if (s != entries) throw KdlmFormatException("$what count mismatch")
    }

    /** The [n] best (id, probability) offered, kept in a small array; ties keep the first offered. */
    private class Top(val n: Int) {
        val ids = IntArray(n)
        val ps = FloatArray(n)
        var size = 0

        fun has(id: Int): Boolean {
            for (i in 0 until size) if (ids[i] == id) return true
            return false
        }

        fun offer(id: Int, p: Float) {
            if (size == n && p <= ps[size - 1]) return
            var i = if (size < n) size++ else size - 1
            while (i > 0 && ps[i - 1] < p) {
                ids[i] = ids[i - 1]
                ps[i] = ps[i - 1]
                i--
            }
            ids[i] = id
            ps[i] = p
        }

        fun sorted(): List<Pair<Int, Float>> = List(size) { ids[it] to ps[it] }
    }

    companion object {
        const val VERSION = 1
        private const val TOP = 64
        private const val QSCALE = 25.0

        private val DEQ = FloatArray(256) { Math.pow(10.0, -it / QSCALE).toFloat() }
        private fun deq(q: Int): Float = DEQ[q]

        /** [s] accent-folded as the word list is sorted ([prefixRange] and [best] take a prefix folded so). */
        fun fold(s: String): String {
            var same = true
            for (c in s) if (Folding.fold(c) != c) { same = false; break }
            if (same) return s
            val sb = StringBuilder(s.length)
            for (c in s) sb.append(Folding.fold(c))
            return sb.toString()
        }

        /**
         * Reads a model from [buffer] (its whole content, from position 0 to its limit; a heap or a memory-mapped buffer).
         * Checks the header, the CRC-32 and the structure; a damaged or truncated file throws [KdlmFormatException].
         */
        @JvmStatic
        fun read(buffer: ByteBuffer): KdlmModel {
            val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            try {
                if (b.limit() < 32 || b.get(0) != 'K'.code.toByte() || b.get(1) != 'D'.code.toByte() ||
                    b.get(2) != 'L'.code.toByte() || b.get(3) != 'M'.code.toByte()
                ) {
                    throw KdlmFormatException("not a KDLM file")
                }
                if (b.get(4).toInt() != VERSION) throw KdlmFormatException("unsupported KDLM version ${b.get(4)}")
                val langLen = b.get(6).toInt() and 0xFF
                val lang = String(ByteArray(langLen) { b.get(7 + it) }, Charsets.US_ASCII)
                var p = 7 + langLen
                val v = b.getInt(p)
                val nBi = b.getInt(p + 4)
                val nTriCtx = b.getInt(p + 8)
                val nTri = b.getInt(p + 12)
                val wordBytes = b.getInt(p + 16)
                val crcAt = p + 20
                p = crcAt + 4
                if (v < 0 || v > MAX_WORDS || nBi < 0 || nTriCtx < 0 || nTri < 0 || wordBytes < 0) {
                    throw KdlmFormatException("sizes out of range")
                }
                val expected = p.toLong() + 4L * v + wordBytes + (v + 2) + 4L * (v + 3) + (v + 2) + 3L * nBi +
                    4L * nTriCtx + 4L * (nTriCtx + 1) + nTriCtx + 3L * nTri
                if (expected != b.limit().toLong()) throw KdlmFormatException("length mismatch")
                val stored = b.getInt(crcAt).toLong() and 0xFFFFFFFFL
                if (crc(b, crcAt) != stored) throw KdlmFormatException("checksum mismatch")
                return KdlmModel(lang, b, v, nBi, nTriCtx, nTri, wordBytes, p)
            } catch (e: KdlmFormatException) {
                throw e
            } catch (e: RuntimeException) {
                throw KdlmFormatException("truncated or corrupt model")
            }
        }

        /** Reads a model from the bytes of a whole `.kdlm` file. */
        @JvmStatic
        fun read(bytes: ByteArray): KdlmModel = read(ByteBuffer.wrap(bytes))

        private const val MAX_WORDS = 65533

        private fun crc(b: ByteBuffer, crcAt: Int): Long {
            val c = CRC32()
            val chunk = ByteArray(1 shl 16)
            val d = b.duplicate()
            fun feed(from: Int, to: Int) {
                var p = from
                while (p < to) {
                    val n = minOf(chunk.size, to - p)
                    d.position(p)
                    d.get(chunk, 0, n)
                    c.update(chunk, 0, n)
                    p += n
                }
            }
            feed(0, crcAt)
            feed(crcAt + 4, b.limit())
            return c.value
        }
    }
}

/** Thrown for a malformed or truncated `.kdlm` file. */
class KdlmFormatException(message: String) : RuntimeException(message)
