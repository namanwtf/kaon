package io.github.namanwtf.kaon.swipe

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The file format of recorded swipes (docs/GESTURES.md, "Recorded swipes"): what is written reads back the same. */
class SwipeRecordsTest {
    private val layout = SwipeLayout(
        "qwertyuiop".toCharArray(),
        FloatArray(10) { (it + 0.5f) / 10f },
        FloatArray(10) { 0.1666f },
        originX = 12f, originY = 340f, width = 1056f, height = 470f, keyWidth = 105.6f,
    )

    private fun record(word: String = "were", offered: List<String> = listOf("were", "we're", "wee")): SwipeRecord {
        val xs = floatArrayOf(170.04f, 300.26f, 420.5f, 300.33f)
        val ys = floatArrayOf(420.11f, 425.0f, 418.94f, 422.2f)
        val ts = longArrayOf(1_000_000L, 1_000_016L, 1_000_040L, 1_000_090L)
        return assertNotNull(SwipeRecord.of("en_qwerty", "en", word, offered, layout, xs, ys, ts, 4))
    }

    @Test
    fun aRecordReadsBackTheSame() {
        val r = record()
        val back = assertNotNull(SwipeRecords.decode(SwipeRecords.encode(r)))
        assertEquals("en_qwerty", back.layoutId)
        assertEquals("en", back.language)
        assertEquals("were", back.word)
        assertEquals(listOf("were", "we're", "wee"), back.offered)
        assertEquals("qwertyuiop", back.letters)
        assertContentEquals(r.centersX, back.centersX)
        assertContentEquals(r.centersY, back.centersY)
        assertEquals(1056f, back.boxWidth)
        assertEquals(470f, back.boxHeight)
        assertEquals(105.6f, back.keyWidth)
        assertContentEquals(r.xs, back.xs)
        assertContentEquals(r.ys, back.ys)
        assertContentEquals(intArrayOf(0, 16, 40, 90), back.ts, "times from the first point")
        assertEquals(SwipeRecords.encode(r), SwipeRecords.encode(back), "the same line again")
    }

    @Test
    fun theLineIsTheDocumentedSampleThatTheReplayToolReads() {
        // tools/bench/testdata/recorded_swipes_sample.jsonl is read by tools/bench/test_replay_swipes.py: the writer here and
        // the reader there agree
        val sample = listOf("../tools/bench/testdata/recorded_swipes_sample.jsonl", "tools/bench/testdata/recorded_swipes_sample.jsonl")
            .map { java.io.File(it) }.first { it.isFile }.readLines()
        assertEquals(SwipeRecords.HEADER, sample[0])
        assertEquals(sample[1], SwipeRecords.encode(record()))
    }

    @Test
    fun pointsAreKeptInTheFrameOfTheLetterKeysToATenthOfAPixel() {
        val r = record()
        assertEquals(158f, r.xs[0], "170.04 - 12")
        assertEquals(80.1f, r.ys[0], "420.11 - 340, to a tenth")
        val l = r.layout()
        assertEquals(0f, l.originX)
        assertEquals(0.5f / 10f, l.centersX[0])
        assertEquals(1056f, l.width)
    }

    @Test
    fun quotesAndOtherCharactersInWordsSurvive() {
        for (w in listOf("we're", "say \"hi\"", "back\\slash", "naïve", "नमस्ते", "tab\there")) {
            val back = assertNotNull(SwipeRecords.decode(SwipeRecords.encode(record(word = w, offered = listOf(w)))), w)
            assertEquals(w, back.word)
            assertEquals(listOf(w), back.offered)
        }
    }

    @Test
    fun theHeaderAndLinesThatAreNotSwipesAreNotRecords() {
        assertTrue(SwipeRecords.isHeader(SwipeRecords.HEADER))
        assertEquals("{\"format\":\"kaon-swipes\",\"version\":1}", SwipeRecords.HEADER)
        assertNull(SwipeRecords.decode(SwipeRecords.HEADER))
        assertNull(SwipeRecords.decode(""))
        assertNull(SwipeRecords.decode("not json"))
        assertNull(SwipeRecords.decode("{\"layout\":\"en_qwerty\"}"))
        val line = SwipeRecords.encode(record())
        assertTrue(!SwipeRecords.isHeader(line))
        assertNull(SwipeRecords.decode(line.dropLast(3)), "a cut line")
    }

    @Test
    fun anEmptyStrokeOrWordIsNoRecord() {
        assertNull(SwipeRecord.of("en_qwerty", "en", "were", emptyList(), layout, FloatArray(0), FloatArray(0), LongArray(0), 0))
        assertNull(SwipeRecord.of("en_qwerty", "en", "", emptyList(), layout, floatArrayOf(1f), floatArrayOf(1f), longArrayOf(1L), 1))
    }
}
