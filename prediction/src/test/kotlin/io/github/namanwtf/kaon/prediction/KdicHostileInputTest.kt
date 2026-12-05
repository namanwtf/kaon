package io.github.namanwtf.kaon.prediction

import java.util.Random
import java.util.zip.CRC32
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * A dictionary file may be damaged or forged. Whatever the bytes are, [KdicDictionary.read] must either return a
 * dictionary on which every query is safe, or throw [KdicFormatException]: never another exception, never an endless
 * loop, never an out-of-memory error. Most tests recompute the checksum after changing the bytes, so that the structural
 * checks (and not just the CRC) are what is being exercised.
 */
class KdicHostileInputTest {
    private val sample = listOf(
        WordEntry("the", 240), WordEntry("then", 200), WordEntry("they", 210), WordEntry("there", 205),
        WordEntry("i", 230, WordFlags.PROPER), WordEntry("i'm", 225, WordFlags.PROPER), WordEntry("usa", 150, WordFlags.ACRONYM),
        WordEntry("paris", 150, WordFlags.PROPER), WordEntry("iphone", 140), WordEntry("damn", 120, WordFlags.OFFENSIVE),
        WordEntry("thank", 180), WordEntry("you", 220), WordEntry("café", 130), WordEntry("a", 250),
    )

    private fun valid() = KdicWriter.write(
        "en", sample,
        bigrams = mapOf("thank" to listOf(WeightedWord("you", 255)), "i" to listOf(WeightedWord("i'm", 200), WeightedWord("the", 100))),
        starters = listOf(WeightedWord("i", 240), WeightedWord("the", 200)),
        casedForms = mapOf("iphone" to "iPhone"),
    )

    /** Where the fixed fields of a file are. */
    private class Layout(val b: ByteArray) {
        val langLen = b[6].toInt()
        val wordCountPos = 7 + langLen
        val alphaLen = b[wordCountPos + 4].toInt() and 0xFF
        val lenPos = wordCountPos + 5 + 2 * alphaLen
        val crcPos = lenPos + 12
        val bodyPos = crcPos + 4
        fun int32(p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)
        val trieLen get() = int32(lenPos)
        val bigramLen get() = int32(lenPos + 4)
        val casedLen get() = int32(lenPos + 8)
    }

    private fun put32(b: ByteArray, p: Int, v: Int) {
        for (i in 0 until 4) b[p + i] = (v ushr (8 * i)).toByte()
    }

    /** Makes the checksum of a (changed) file right again. */
    private fun recrc(b: ByteArray): ByteArray {
        if (b.size < 16) return b
        val l = try { Layout(b) } catch (e: RuntimeException) { return b }
        if (l.crcPos + 4 > b.size) return b
        val c = CRC32()
        c.update(b, 0, l.crcPos)
        c.update(b, l.crcPos + 4, b.size - l.crcPos - 4)
        put32(b, l.crcPos, c.value.toInt())
        return b
    }

    /** A file built by hand from its parts, with a correct checksum. */
    private fun raw(
        wordCount: Int, alphabet: String, trie: ByteArray, bigram: ByteArray = ByteArray(0), cased: ByteArray = ByteArray(0), lang: String = "en",
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write("KDIC".toByteArray())
        out.write(1); out.write(0); out.write(lang.length); out.write(lang.toByteArray())
        fun i32(v: Int) { for (i in 0 until 4) out.write(v ushr (8 * i)) }
        i32(wordCount)
        out.write(alphabet.length)
        for (c in alphabet) { out.write(c.code and 0xFF); out.write(c.code shr 8) }
        i32(trie.size); i32(bigram.size); i32(cased.size)
        i32(0)
        out.write(trie); out.write(bigram); out.write(cased)
        return recrc(out.toByteArray())
    }

    /** Runs [block] with a time limit: a forged file must never make a query loop. */
    private fun <T> within(seconds: Long = 10, what: String, block: () -> T): T {
        var result: Result<T>? = null
        val t = Thread { result = runCatching(block) }
        t.isDaemon = true
        t.start()
        t.join(seconds * 1000)
        if (t.isAlive) fail("$what did not finish within $seconds s (endless loop?)")
        return result!!.getOrThrow()
    }

    /** Uses every part of a dictionary that [read] accepted: none of this may throw. */
    private fun exercise(d: KdicDictionary) {
        for (w in listOf("", "a", "b", "ab", "the", "th", "zzz", "i'm", "a'b", "café", "\u0000", "￿", "x".repeat(300))) {
            d.contains(w); d.frequency(w); d.flags(w); d.displayForm(w); d.followersOf(w)
        }
        d.sentenceStarters()
        val words = d.words()
        assertEquals(d.wordCount, words.size)
        for (w in words) {
            assertTrue(d.contains(w), "listed word not found: $w")
            d.frequency(w); d.flags(w); d.displayForm(w); d.followersOf(w)
        }
        d.forEachEntry { _, _, _, _ -> }
        val engine = PredictionEngine(listOf(d), null, TestDicts.qwerty)
        for (typed in listOf("t", "th", "teh", "thnak", "i", "im", "", "zzzz", "a'b", "caf")) {
            engine.predict(typed, null, 3)
            engine.predict(typed, "the", 3)
        }
        engine.nextWords("the", 3); engine.nextWords(null, 3); engine.nextWords("i", 3)
    }

    /** The one acceptable outcomes: a clean exception, or a dictionary that is entirely safe to use. */
    private fun readSafely(bytes: ByteArray, what: String): KdicDictionary? = within(10, what) {
        val d = try {
            KdicDictionary.read(bytes)
        } catch (e: KdicFormatException) {
            return@within null
        }
        exercise(d)
        d
    }

    @Test fun theSampleItselfIsValid() {
        val d = readSafely(valid(), "valid file")
        assertEquals(sample.size, d!!.wordCount)
    }

    // ---- header ---------------------------------------------------------------------------------------------------

    @Test fun everySingleBitFlipInTheHeaderIsRejected() {
        val b = valid()
        val l = Layout(b)
        for (pos in 0 until l.bodyPos) for (bit in 0 until 8) {
            val m = b.copyOf()
            m[pos] = (m[pos].toInt() xor (1 shl bit)).toByte()
            // without a fixed-up checksum: the header is covered by it (or the file is refused earlier for another reason)
            assertFailsWith<KdicFormatException>("header bit $pos.$bit") { KdicDictionary.read(m) }
        }
    }

    @Test fun headerChangesWithARightChecksumNeverEscapeAsOtherExceptions() {
        val b = valid()
        val l = Layout(b)
        for (pos in 0 until l.crcPos) for (bit in 0 until 8) {
            val m = b.copyOf()
            m[pos] = (m[pos].toInt() xor (1 shl bit)).toByte()
            readSafely(recrc(m), "header bit $pos.$bit")
        }
    }

    @Test fun forgedWordCountsAreRefusedBeforeAnythingIsAllocated() {
        val b = valid()
        val l = Layout(b)
        for (count in listOf(1 shl 20, 1 shl 28, 1 shl 29, 1 shl 30, Int.MAX_VALUE - 1, Int.MAX_VALUE, -1, Int.MIN_VALUE, sample.size + 1, 0)) {
            val m = b.copyOf()
            put32(m, l.wordCountPos, count)
            assertFailsWith<KdicFormatException>("word count $count") { within(10, "count $count") { KdicDictionary.read(recrc(m)) } }
        }
    }

    @Test fun forgedSectionLengthsAreRefused() {
        val b = valid()
        val l = Layout(b)
        for (field in 0 until 3) for (v in listOf(-1, Int.MAX_VALUE, Int.MIN_VALUE, 1 shl 30, 0, 1)) {
            val m = b.copyOf()
            put32(m, l.lenPos + 4 * field, v)
            assertFailsWith<KdicFormatException>("length field $field = $v") { KdicDictionary.read(recrc(m)) }
        }
    }

    // ---- trie ----------------------------------------------------------------------------------------------------

    /** The words "a", "ab", "b": [a: sibling+child+word, skip, freq] [b: word, freq] [b: word, freq]. */
    private fun tinyTrie(skip: ByteArray): ByteArray = byteArrayOf(0xE0.toByte(), 0) + skip + byteArrayOf(100) +
        byteArrayOf(0x20, 1, 90) + byteArrayOf(0x20, 1, 80)

    @Test fun aCorrectSkipIsAccepted() {
        val d = KdicDictionary.read(raw(3, "ab", tinyTrie(byteArrayOf(3))))
        assertEquals(listOf("a", "ab", "b"), d.words())
        assertTrue(d.contains("b"))
        assertEquals(false, d.contains("bb"))
    }

    @Test fun forgedSiblingSkipsAreRefused() {
        val bad = listOf(
            byteArrayOf(0), byteArrayOf(1), byteArrayOf(2), byteArrayOf(4), byteArrayOf(5), byteArrayOf(127),
            byteArrayOf(0xF9.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x0F), // 32-bit "-7"
            byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x07), // 2^31 - 1
            byteArrayOf(0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x01), // too long
        )
        for (skip in bad) {
            val bytes = raw(3, "ab", tinyTrie(skip))
            assertFailsWith<KdicFormatException>("skip ${skip.toList()}") { within(10, "skip ${skip.toList()}") { KdicDictionary.read(bytes) } }
        }
    }

    @Test fun theThirteenByteLoopingTrieIsRefused() {
        // 13 bytes: a node whose skip points backwards; before the fix read() accepted it and contains("b") never returned
        val trie = byteArrayOf(0xE0.toByte(), 0, 0xF9.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x0F, 100, 0x20, 1, 90, 0x20, 1)
        assertEquals(13, trie.size)
        assertFailsWith<KdicFormatException> { within(10, "13-byte trie") { KdicDictionary.read(raw(2, "ab", trie)) } }
    }

    @Test fun inconsistentChildFlagsAreRefused() {
        // child flag set but the trie ends
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(1, "ab", byteArrayOf(0x60, 0, 100))) }
        // a child that is not announced (the next record is then an unexpected extra root)
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(2, "ab", byteArrayOf(0x20, 0, 100, 0x20, 1, 90))) }
        // siblings out of order / repeated
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(2, "ab", byteArrayOf(0xA0.toByte(), 1, 100, 0x20, 0, 90))) }
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(2, "ab", byteArrayOf(0xA0.toByte(), 0, 100, 0x20, 0, 90))) }
        // symbol outside the alphabet
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(1, "ab", byteArrayOf(0x20, 5, 100))) }
        // too many / too few words for the declared count
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(2, "ab", byteArrayOf(0x20, 0, 100))) }
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(1, "ab", byteArrayOf(0xA0.toByte(), 0, 100, 0x20, 1, 90))) }
    }

    @Test fun anEnormouslyDeepTrieIsRefusedWithoutRecursion() {
        val depth = 100_000
        val trie = ByteArray(depth * 3)
        for (i in 0 until depth) {
            trie[3 * i] = if (i == depth - 1) 0x20 else 0x60 // child, no sibling
            trie[3 * i + 1] = 0
            trie[3 * i + 2] = 50
        }
        // every node a word with a child; the last one a leaf
        assertFailsWith<KdicFormatException> { within(10, "deep trie") { KdicDictionary.read(raw(depth, "a", trie)) } }
    }

    // ---- bigram and cased sections --------------------------------------------------------------------------------

    private val hugeVarint = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x07) // 2^31 - 1
    private val overflowVarint = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x0F) // 5th byte overflows
    private val unterminated = byteArrayOf(0x80.toByte(), 0x80.toByte(), 0x80.toByte())

    private val tiny = tinyTrie(byteArrayOf(3))

    @Test fun forgedBigramCountsAreRefused() {
        for (sec in listOf(hugeVarint, overflowVarint, unterminated, byteArrayOf(5), byteArrayOf(0, 5), byteArrayOf(0, 1, 0, 0),
            byteArrayOf(1, 7, 100, 0), byteArrayOf(1, 0, 100, 1, 0, 200.toByte()), byteArrayOf(0, 0xFF.toByte()), ByteArray(40) { 0x80.toByte() })) {
            assertFailsWith<KdicFormatException>("bigram section ${sec.toList()}") {
                within(10, "bigram ${sec.toList()}") { KdicDictionary.read(raw(3, "ab", tiny, bigram = sec)) }
            }
        }
        // a well-formed entry with a huge follower count
        val entry = byteArrayOf(0, 1, 0, 1) + hugeVarint // 0 starters, 1 entry at id 0, blob of length ... (cut short)
        assertFailsWith<KdicFormatException> { within(10, "follower count") { KdicDictionary.read(raw(3, "ab", tiny, bigram = entry)) } }
        // word ids beyond the word count
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(3, "ab", tiny, bigram = byteArrayOf(1, 3, 100, 0))) }
    }

    @Test fun forgedCasedSectionsAreRefused() {
        for (sec in listOf(hugeVarint, overflowVarint, unterminated, byteArrayOf(5), byteArrayOf(1, 7, 1, 65), byteArrayOf(1, 0, 9, 65),
            byteArrayOf(2, 0, 1, 65, 0, 1, 66), byteArrayOf(1, 0, 1, 0xFF.toByte()), byteArrayOf(1, 0, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x07))) {
            val result = within(10, "cased ${sec.toList()}") { runCatching { KdicDictionary.read(raw(3, "ab", tiny, cased = sec)) } }
            val e = result.exceptionOrNull()
            assertTrue(e == null || e is KdicFormatException, "cased section ${sec.toList()}: $e")
            if (e == null) exercise(result.getOrThrow())
        }
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(3, "ab", tiny, cased = hugeVarint)) }
    }

    // ---- truncations and garbage ----------------------------------------------------------------------------------

    @Test fun everyTruncationIsRefused() {
        val b = valid()
        for (n in 0 until b.size) {
            val m = b.copyOf(n)
            assertFailsWith<KdicFormatException>("truncated to $n") { KdicDictionary.read(m) }
            assertFailsWith<KdicFormatException>("truncated to $n, checksum ignored") { KdicDictionary.read(m, verifyChecksum = false) }
        }
    }

    @Test fun truncatedSectionsWithConsistentHeadersAreRefused() {
        val b = valid()
        val l = Layout(b)
        val trie = b.copyOfRange(l.bodyPos, l.bodyPos + l.trieLen)
        val bigram = b.copyOfRange(l.bodyPos + l.trieLen, l.bodyPos + l.trieLen + l.bigramLen)
        val cased = b.copyOfRange(l.bodyPos + l.trieLen + l.bigramLen, b.size)
        val wc = sample.size
        for (k in 1..trie.size) assertFailsWith<KdicFormatException>("trie cut by $k") { KdicDictionary.read(raw(wc, alphabetOf(l), trie.copyOf(trie.size - k), bigram, cased)) }
        for (k in 1 until bigram.size) assertFailsWith<KdicFormatException>("bigrams cut by $k") { KdicDictionary.read(raw(wc, alphabetOf(l), trie, bigram.copyOf(bigram.size - k), cased)) }
        for (k in 1 until cased.size) assertFailsWith<KdicFormatException>("cased cut by $k") { KdicDictionary.read(raw(wc, alphabetOf(l), trie, bigram, cased.copyOf(cased.size - k))) }
        // extra bytes at the end of a section
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(wc, alphabetOf(l), trie, bigram + byteArrayOf(0), cased)) }
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(wc, alphabetOf(l), trie, bigram, cased + byteArrayOf(0))) }
        assertFailsWith<KdicFormatException> { KdicDictionary.read(raw(wc, alphabetOf(l), trie + byteArrayOf(0), bigram, cased)) }
    }

    private fun alphabetOf(l: Layout): String = String(CharArray(l.alphaLen) { i ->
        ((l.b[l.wordCountPos + 5 + 2 * i].toInt() and 0xFF) or ((l.b[l.wordCountPos + 6 + 2 * i].toInt() and 0xFF) shl 8)).toChar()
    })

    @Test fun randomMutationsWithARecomputedChecksumAreSafe() {
        val b = valid()
        val rnd = Random(20240607)
        var accepted = 0
        var refused = 0
        repeat(6000) { i ->
            val m = b.copyOf()
            repeat(1 + rnd.nextInt(4)) {
                val pos = rnd.nextInt(m.size)
                when (rnd.nextInt(3)) {
                    0 -> m[pos] = rnd.nextInt(256).toByte()
                    1 -> m[pos] = (m[pos].toInt() xor (1 shl rnd.nextInt(8))).toByte()
                    else -> m[pos] = (m[pos] + (if (rnd.nextBoolean()) 1 else -1)).toByte()
                }
            }
            if (readSafely(recrc(m), "mutant $i") == null) refused++ else accepted++
        }
        println("random mutants with valid checksum: $refused refused cleanly, $accepted accepted and fully queried")
        assertTrue(refused > 0)
    }

    @Test fun mutationsOfARealDictionaryAreSafe() {
        val b = TestDicts.dir.resolve("en.kdic").readBytes()
        val rnd = Random(77)
        var refused = 0
        repeat(150) { i ->
            val m = b.copyOf()
            repeat(1 + rnd.nextInt(3)) { m[rnd.nextInt(m.size)] = rnd.nextInt(256).toByte() }
            val d = within(30, "real mutant $i") {
                try {
                    KdicDictionary.read(recrc(m))
                } catch (e: KdicFormatException) {
                    null
                }
            }
            if (d == null) refused++
            else within(30, "real mutant $i queries") {
                for (w in listOf("the", "teh", "zzzz", "i", "", "caf")) { d.contains(w); d.followersOf(w) }
                PredictionEngine(listOf(d), null, TestDicts.qwerty).apply { predict("thnak", "you", 3); predict("th", null, 3); nextWords("the", 3) }
            }
        }
        assertTrue(refused > 0, "a damaged byte in the trie should usually be caught")
    }

    @Test fun randomBytesWithAValidHeaderAndChecksumAreSafe() {
        val rnd = Random(5)
        repeat(1500) { i ->
            val trie = ByteArray(rnd.nextInt(60)).also { rnd.nextBytes(it) }
            val bigram = ByteArray(rnd.nextInt(40)).also { rnd.nextBytes(it) }.takeIf { rnd.nextBoolean() } ?: ByteArray(0)
            val cased = ByteArray(rnd.nextInt(30)).also { rnd.nextBytes(it) }.takeIf { rnd.nextBoolean() } ?: ByteArray(0)
            readSafely(raw(rnd.nextInt(12), "abcdef", trie, bigram, cased), "random file $i")
        }
        repeat(300) {
            val junk = ByteArray(rnd.nextInt(200)).also { rnd.nextBytes(it) }
            if (junk.size > 4) { junk[0] = 'K'.code.toByte(); junk[1] = 'D'.code.toByte(); junk[2] = 'I'.code.toByte(); junk[3] = 'C'.code.toByte() }
            readSafely(recrc(junk), "junk")
        }
    }

    @Test fun anAcceptedFileAlwaysAnswersQueriesInBounds() {
        // Mutations that keep the structure valid (the same word set with other frequencies/flags) are accepted and safe.
        val b = valid()
        val l = Layout(b)
        val m = b.copyOf()
        m[l.bodyPos + l.trieLen - 1] = 7 // some frequency byte
        val d = readSafely(recrc(m), "frequency change")
        assertTrue(d != null)
    }
}
