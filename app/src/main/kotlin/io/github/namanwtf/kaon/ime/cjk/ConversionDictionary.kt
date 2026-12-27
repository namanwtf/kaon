package io.github.namanwtf.kaon.ime.cjk

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * A conversion dictionary of the Japanese or Chinese pack (`ja.kconv`, `zh.kconv`, written by tools/dicts/build_cjk.py, format
 * there): readings (hiragana, or toneless Pinyin letters) to the words written for them, each with a cost, cheapest first, and
 * for Japanese each word's part of speech on both sides and the cost of one part of speech following another (Mozc's
 * connection costs). Read straight from the file, memory-mapped: nothing is copied onto the heap, and only the pages a lookup
 * touches are ever read from flash. Thread safe (every read is absolute).
 */
class ConversionDictionary private constructor(private val b: ByteBuffer) {
    /** Number of readings. */
    val size: Int = b.getInt(8)
    /** Whether the words carry their part of speech and a connection table follows ([connection]). */
    val hasPos: Boolean = b.getShort(6).toInt() and 1 != 0
    private val records = b.getInt(12)
    private val matrix = b.getInt(16)
    private val dim = b.getShort(20).toInt() and 0xFFFF
    private val scale = b.getShort(22).toInt() and 0xFFFF

    class Word(val text: String, val cost: Int, val left: Int, val right: Int)

    private fun recordAt(i: Int): Int = records + b.getInt(HEADER + 4 * i)

    /** The reading of record [i]. */
    fun readingAt(i: Int): String {
        val p = recordAt(i)
        val n = b.get(p).toInt() and 0xFF
        val sb = StringBuilder(n)
        for (k in 0 until n) sb.append(b.getChar(p + 1 + 2 * k))
        return sb.toString()
    }

    /** Compares the reading of record [i] with [key] from [from] to [to]. */
    private fun compareAt(i: Int, key: CharSequence, from: Int, to: Int): Int {
        val p = recordAt(i)
        val n = b.get(p).toInt() and 0xFF
        val m = to - from
        for (k in 0 until minOf(n, m)) {
            val c = b.getChar(p + 1 + 2 * k)
            val d = key[from + k]
            if (c != d) return c.compareTo(d)
        }
        return n - m
    }

    /** The first record whose reading is not less than [key]. */
    fun lowerBound(key: CharSequence, from: Int = 0, to: Int = key.length): Int {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareAt(mid, key, from, to) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** The record of exactly [key] (from [from] to [to]), or -1. */
    fun find(key: CharSequence, from: Int = 0, to: Int = key.length): Int {
        if (to <= from) return -1
        val i = lowerBound(key, from, to)
        return if (i < size && compareAt(i, key, from, to) == 0) i else -1
    }

    /** Whether the reading of record [i] starts with [prefix]. */
    fun startsWith(i: Int, prefix: CharSequence): Boolean {
        val p = recordAt(i)
        val n = b.get(p).toInt() and 0xFF
        if (n < prefix.length) return false
        for (k in prefix.indices) if (b.getChar(p + 1 + 2 * k) != prefix[k]) return false
        return true
    }

    /** Whether the reading of record [i] has [c] at [from] or after it. */
    fun hasAt(i: Int, c: Char, from: Int): Boolean {
        val p = recordAt(i)
        val n = b.get(p).toInt() and 0xFF
        for (k in from until n) if (b.getChar(p + 1 + 2 * k) == c) return true
        return false
    }

    /** The words of record [i], cheapest first, at most [max]. */
    fun words(i: Int, max: Int = Int.MAX_VALUE): List<Word> {
        var p = recordAt(i)
        val n = b.get(p).toInt() and 0xFF
        p += 1 + 2 * n
        val count = b.get(p).toInt() and 0xFF
        p++
        val out = ArrayList<Word>(minOf(count, max))
        for (k in 0 until count) {
            if (out.size >= max) break
            val cost = b.getShort(p).toInt() and 0xFFFF
            p += 2
            var left = 0
            var right = 0
            if (hasPos) {
                left = b.getShort(p).toInt() and 0xFFFF
                right = b.getShort(p + 2).toInt() and 0xFFFF
                p += 4
            }
            val len = b.get(p).toInt() and 0xFF
            p++
            val sb = StringBuilder(len)
            for (c in 0 until len) sb.append(b.getChar(p + 2 * c))
            p += 2 * len
            out += Word(sb.toString(), cost, left, right)
        }
        return out
    }

    /** The cost of a word whose left part of speech is [left] after one whose right part is [right] (0: the sentence's ends). */
    fun connection(right: Int, left: Int): Int {
        if (!hasPos || right >= dim || left >= dim) return 0
        return (b.get(matrix + right * dim + left).toInt() and 0xFF) * scale
    }

    companion object {
        private const val HEADER = 24
        private val MAGIC = byteArrayOf('K'.code.toByte(), 'C'.code.toByte(), 'N'.code.toByte(), 'V'.code.toByte())

        /** Maps [file] (null if it is not a conversion dictionary of this version). */
        fun open(file: File): ConversionDictionary? = try {
            RandomAccessFile(file, "r").use { raf ->
                val map = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
                of(map)
            }
        } catch (_: Exception) {
            null
        }

        /** Over [bytes] (tests). */
        fun of(bytes: ByteArray): ConversionDictionary? = of(ByteBuffer.wrap(bytes))

        private fun of(buf: ByteBuffer): ConversionDictionary? {
            val b = buf.order(ByteOrder.LITTLE_ENDIAN)
            if (b.capacity() < HEADER) return null
            for (i in 0 until 4) if (b.get(i) != MAGIC[i]) return null
            if (b.getShort(4).toInt() != 1) return null
            val d = ConversionDictionary(b)
            val end = b.capacity()
            if (d.size < 0 || HEADER + 4L * d.size > end || d.records > end) return null
            if (d.hasPos && d.matrix.toLong() + d.dim.toLong() * d.dim > end) return null
            return d
        }
    }
}
