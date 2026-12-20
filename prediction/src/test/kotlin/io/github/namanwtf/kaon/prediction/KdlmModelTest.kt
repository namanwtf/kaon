package io.github.namanwtf.kaon.prediction

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The reader of the "Better suggestions" models (KdlmModel, prediction/docs/kdlm-format.md) against a file written by the
 * builder itself (tools/dicts/test_build_prediction_packs.py --write): the format is checked from both sides. And files that
 * are damaged, cut short or forged are refused, never read out of range.
 */
class KdlmModelTest {
    private val bytes: ByteArray = javaClass.getResourceAsStream("/kdlm/tiny.kdlm")!!.use { it.readBytes() }
    private val model = KdlmModel.read(bytes)
    private val words = (0 until model.wordCount).map(model::wordAt)

    @Test
    fun readsTheBuildersFile() {
        assertEquals("xx", model.language)
        assertEquals(13, model.wordCount)
        assertEquals(bytes.size, model.byteSize)
        for ((i, w) in words.withIndex()) assertEquals(i, model.id(w), w)
        assertEquals(-1, model.id("unicorn"))
        assertEquals(-1, model.id(""))
    }

    @Test
    fun everyContextIsADistribution() {
        val contexts = listOf(emptyList(), listOf("the"), listOf("the", "cat"), listOf("on", "the"), listOf("zebra", "sat"), listOf("unicorn", "the"))
        for (c in contexts) {
            val ctx = model.context(c)
            val total = words.sumOf { model.probability(ctx, it).toDouble() }
            assertTrue(abs(total - 1.0) < 0.12, "$c sums to $total")
        }
        // with the word before unknown: the pair model alone, a distribution too
        val one = model.context(listOf("the"), knownStart = false)
        val total = words.sumOf { model.probability(one, it).toDouble() }
        assertTrue(abs(total - 1.0) < 0.12, "pairs after 'the' sum to $total")
    }

    @Test
    fun theWordsSeenAfterAContextComeFirst() {
        val best = model.best(model.context(listOf("the", "cat")), 3)
        assertEquals("sat", best.first().word)
        assertTrue(best.zipWithNext().all { (a, b) -> a.probability >= b.probability }, best.toString())
        val ctx = model.context(listOf("the", "cat"))
        for (s in best) assertEquals(model.probability(ctx, s.word), s.probability, 1e-6f, s.word)
        assertEquals(0f, model.probability(ctx, "unicorn"))
    }

    @Test
    fun aPrefixKeepsToItsWordsWithAccentsIgnored() {
        val (lo, hi) = model.prefixRange("th")
        assertEquals(listOf("the", "then", "there"), (lo until hi).map(model::wordAt).sorted())
        val e = model.prefixRange("e")
        assertEquals(setOf("été", "élan"), (e.first until e.second).map(model::wordAt).toSet())
        val ctx = model.context(listOf("the"))
        assertTrue(model.best(ctx, 5, "th").all { it.word.startsWith("th") })
        assertTrue(model.best(ctx, 5, "zz").isEmpty())
        assertTrue(model.best(ctx, 0).isEmpty())
    }

    @Test
    fun aWrongIdOrAnotherModelsContextIsRefused() {
        val ctx = model.context(listOf("the"))
        assertFailsWith<IllegalArgumentException> { model.probability(ctx, model.wordCount) }
        assertFailsWith<IllegalArgumentException> { model.probability(ctx, -1) }
        val other = KdlmModel.read(bytes.copyOf())
        assertFailsWith<IllegalArgumentException> { other.probability(ctx, 0) }
        assertFailsWith<IllegalArgumentException> { other.best(ctx, 3) }
    }

    @Test
    fun theWordsAreComparedInPlaceAsStringsCompare() {
        // ids and prefix ranges read from the mapped bytes are those a plain String comparison gives
        for ((i, w) in words.withIndex()) {
            assertEquals(i, model.id(w), w)
            assertEquals(-1, model.id(w + "x"), w)
        }
        for (prefix in listOf("", "t", "th", "the", "thez", "e", "a", "z", "zz", "é", "m", "ma")) {
            val folded = KdlmModel.fold(prefix)
            val want = words.indices.filter { KdlmModel.fold(words[it]).startsWith(folded) }
            val (lo, hi) = model.prefixRange(folded)
            assertEquals(want, (lo until hi).toList(), prefix)
        }
    }

    @Test
    fun aDamagedFileIsRefused() {
        // every cut, and a flipped bit anywhere: never read, always KdlmFormatException
        for (n in bytes.indices) assertFailsWith<KdlmFormatException>("cut at $n") { KdlmModel.read(bytes.copyOf(n)) }
        for (i in bytes.indices) {
            val b = bytes.copyOf()
            b[i] = (b[i].toInt() xor 0x10).toByte()
            assertFailsWith<KdlmFormatException>("bit flipped at $i") { KdlmModel.read(b) }
        }
        assertFailsWith<KdlmFormatException> { KdlmModel.read(bytes + byteArrayOf(0)) }
    }

    @Test
    fun aForgedFileWithAGoodChecksumIsRefused() {
        val header = 7 + bytes[6]
        val v = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(header)
        // a word count beyond what ids can name
        assertFailsWith<KdlmFormatException> { KdlmModel.read(resealed(bytes.copyOf()) { it.putInt(header, 70000) }) }
        // a pair id at or past the number of words (the first pair after the first word with any)
        val wordBytes = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(header + 16)
        val body = header + 24
        val biStart = body + 4 * v + wordBytes + (v + 2)
        val biId = biStart + 4 * (v + 3) + (v + 2)
        assertFailsWith<KdlmFormatException> { KdlmModel.read(resealed(bytes.copyOf()) { it.putShort(biId, 0xFFFF.toShort()) }) }
        // pair ranges out of order
        assertFailsWith<KdlmFormatException> { KdlmModel.read(resealed(bytes.copyOf()) { it.putInt(biStart + 4, 1 shl 30) }) }
        // the word table out of order
        assertFailsWith<KdlmFormatException> { KdlmModel.read(resealed(bytes.copyOf()) { it.putInt(body, 0) }) }
        // unchanged but resealed: still fine (the test's own sealing is right)
        KdlmModel.read(resealed(bytes.copyOf()) {})
    }

    @Test
    fun aMemoryMappedLikeBufferWithAnOffsetReadsTheSame() {
        val direct = ByteBuffer.allocateDirect(bytes.size).put(bytes)
        direct.flip()
        val m = KdlmModel.read(direct)
        val ctx = m.context(listOf("the", "cat"))
        assertEquals(model.best(model.context(listOf("the", "cat")), 5), m.best(ctx, 5))
    }

    /** [b] changed by [edit] with its CRC-32 computed again, as a forger would. */
    private fun resealed(b: ByteArray, edit: (ByteBuffer) -> Unit): ByteArray {
        val buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        edit(buf)
        val crcAt = 7 + b[6] + 20
        val c = CRC32()
        c.update(b, 0, crcAt)
        c.update(b, crcAt + 4, b.size - crcAt - 4)
        buf.putInt(crcAt, c.value.toInt())
        return b
    }
}
