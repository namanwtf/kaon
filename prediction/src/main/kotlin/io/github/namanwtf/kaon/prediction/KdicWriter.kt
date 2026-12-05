package io.github.namanwtf.kaon.prediction

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/** One word to be written: lower-case [word], [freq] 0..255 and [flags] ([WordFlags]). */
data class WordEntry(val word: String, val freq: Int, val flags: Int = 0)

/** A bigram follower with a stored weight 1..255 (255 + 28 * log2 p). */
data class WeightedWord(val word: String, val weight: Int)

/**
 * Writes KDIC v1 files. The shipped dictionaries are produced by `tools/dicts/build_dicts.py`; this writer exists for
 * tests, tools and for building small dictionaries inside the app. Both writers produce the same format.
 */
object KdicWriter {
    fun probabilityToWeight(p: Double): Int =
        (255 + 28 * (Math.log(p) / Math.log(2.0))).let { Math.round(it).toInt().coerceIn(1, 255) }

    fun write(
        language: String,
        words: Collection<WordEntry>,
        bigrams: Map<String, List<WeightedWord>> = emptyMap(),
        starters: List<WeightedWord> = emptyList(),
        casedForms: Map<String, String> = emptyMap(),
    ): ByteArray {
        val sorted = words.sortedBy { it.word }
        for (i in 1 until sorted.size) require(sorted[i].word != sorted[i - 1].word) { "duplicate ${sorted[i].word}" }
        val alphabet = sorted.flatMap { it.word.asIterable() }.toSortedSet().toCharArray()
        require(alphabet.size <= 254) { "alphabet too large" }
        val symbol = HashMap<Char, Int>()
        alphabet.forEachIndexed { i, c -> symbol[c] = i }
        for (w in sorted) require(w.freq in 0..255 && w.word.isNotEmpty()) { "bad entry ${w.word}" }

        val root = Node()
        val ids = HashMap<String, Int>()
        sorted.forEachIndexed { i, e ->
            var n = root
            for (c in e.word) n = n.children.getOrPut(c) { Node() }
            n.entry = e
            ids[e.word] = i
        }
        val trie = serialize(root, symbol)

        var flags = 0
        val bigramBytes = ByteArrayOutputStream()
        if (bigrams.isNotEmpty() || starters.isNotEmpty()) {
            flags = flags or KdicDictionary.FILE_HAS_BIGRAMS
            val st = starters.filter { it.word in ids }
            bigramBytes.writeVarint(st.size)
            for (s in st) {
                bigramBytes.writeVarint(ids.getValue(s.word))
                bigramBytes.write(s.weight)
            }
            val entries = bigrams.entries
                .filter { it.key in ids }
                .map { (k, v) -> ids.getValue(k) to v.filter { it.word in ids }.map { ids.getValue(it.word) to it.weight }.sortedBy { it.first } }
                .filter { it.second.isNotEmpty() }
                .sortedBy { it.first }
            bigramBytes.writeVarint(entries.size)
            var prev = 0
            for ((fid, fols) in entries) {
                val blob = ByteArrayOutputStream()
                blob.writeVarint(fols.size)
                var pn = 0
                for ((nid, wt) in fols) {
                    blob.writeVarint(nid - pn)
                    blob.write(wt)
                    pn = nid
                }
                bigramBytes.writeVarint(fid - prev)
                bigramBytes.writeVarint(blob.size())
                bigramBytes.write(blob.toByteArray())
                prev = fid
            }
        }

        val casedBytes = ByteArrayOutputStream()
        val cased = casedForms.entries.filter { it.key in ids }.map { ids.getValue(it.key) to it.value }.sortedBy { it.first }
        if (cased.isNotEmpty()) {
            flags = flags or KdicDictionary.FILE_HAS_CASED
            casedBytes.writeVarint(cased.size)
            var prev = 0
            for ((id, form) in cased) {
                val enc = form.toByteArray(Charsets.UTF_8)
                casedBytes.writeVarint(id - prev)
                casedBytes.writeVarint(enc.size)
                casedBytes.write(enc)
                prev = id
            }
        }

        val body = ByteArrayOutputStream()
        body.write(trie)
        body.write(bigramBytes.toByteArray())
        body.write(casedBytes.toByteArray())
        val bodyBytes = body.toByteArray()

        // the checksum covers the whole file except its own four bytes: header first, then the three sections
        val head = ByteArrayOutputStream()
        head.write("KDIC".toByteArray(Charsets.US_ASCII))
        head.write(KdicDictionary.VERSION)
        head.write(flags)
        val lang = language.toByteArray(Charsets.US_ASCII)
        head.write(lang.size)
        head.write(lang)
        head.writeInt32(sorted.size)
        head.write(alphabet.size)
        for (c in alphabet) {
            head.write(c.code and 0xFF)
            head.write(c.code ushr 8)
        }
        head.writeInt32(trie.size)
        head.writeInt32(bigramBytes.size())
        head.writeInt32(casedBytes.size())
        val headBytes = head.toByteArray()
        val crc = CRC32().also { it.update(headBytes); it.update(bodyBytes) }.value

        val out = ByteArrayOutputStream()
        out.write(headBytes)
        out.writeInt32(crc.toInt())
        out.write(bodyBytes)
        return out.toByteArray()
    }

    private class Node {
        val children = java.util.TreeMap<Char, Node>()
        var entry: WordEntry? = null
    }

    private fun serialize(node: Node, symbol: Map<Char, Int>): ByteArray {
        val out = ByteArrayOutputStream()
        val keys = node.children.keys.toList()
        for ((i, ch) in keys.withIndex()) {
            val child = node.children.getValue(ch)
            val sub = serialize(child, symbol)
            val hasSibling = i < keys.size - 1
            val e = child.entry
            var b0 = 0
            if (hasSibling) b0 = b0 or 0x80
            if (sub.isNotEmpty()) b0 = b0 or 0x40
            if (e != null) b0 = b0 or 0x20 or ((e.flags and 7) shl 2)
            out.write(b0)
            out.write(symbol.getValue(ch))
            if (hasSibling && sub.isNotEmpty()) out.writeVarint(sub.size)
            if (e != null) out.write(e.freq)
            out.write(sub)
        }
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeVarint(value: Int) {
        var v = value
        while (v >= 0x80) {
            write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        write(v)
    }

    private fun ByteArrayOutputStream.writeInt32(v: Int) {
        write(v and 0xFF); write((v ushr 8) and 0xFF); write((v ushr 16) and 0xFF); write((v ushr 24) and 0xFF)
    }
}
