package io.github.namanwtf.kaon.keyboard.emoji

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmojiWordIndexTest {
    private fun parse(body: String, hash: String = "abc", count: Int = 10) =
        EmojiWordIndex.parse(("# a comment\nset $count $hash\n$body").reader(), hash, count)

    private fun EmojiWordIndex.pos(w: String) = find(w.toCharArray(), w.length)

    @Test
    fun wordsAreFoundWhateverTheOrderOfTheFile() {
        val idx = parse("pizza\t3\nlove\t1 2\napple\t4\n")!!
        assertEquals(3, idx.size)
        assertEquals(3, idx.firstEmoji(idx.pos("pizza")))
        assertEquals(-1, idx.secondEmoji(idx.pos("pizza")))
        assertEquals(1, idx.firstEmoji(idx.pos("love")))
        assertEquals(2, idx.secondEmoji(idx.pos("love")))
        assertEquals(-1, idx.pos("lov"))
        assertEquals(-1, idx.pos("loves"))
        assertEquals(-1, idx.pos("zzz"))
    }

    @Test
    fun prefixesAreFoundByLowerBound() {
        val idx = parse("birth\t1\nbirthday\t2\nbirthdays\t2\nbirthmark\t3\ncat\t4\n")!!
        val p = "birthd".toCharArray()
        val start = idx.lowerBound(p, p.size)
        assertTrue(idx.hasPrefix(start, p, p.size))
        assertEquals("birthday", idx.word(start))
        assertEquals("birthdays", idx.word(start + 1))
        assertTrue(!idx.hasPrefix(start + 2, p, p.size))
    }

    @Test
    fun aFileForAnotherListOrWithoutWordsIsRefused() {
        assertNull(parse("a\t1\n", hash = "abc", count = 10)?.let { EmojiWordIndex.parse("set 10 zzz\nlove\t1\n".reader(), "abc", 10) })
        assertNull(EmojiWordIndex.parse("set 9 abc\nlove\t1\n".reader(), "abc", 10))
        assertNull(EmojiWordIndex.parse("set 10 abc\n".reader(), "abc", 10))
        assertNull(EmojiWordIndex.parse("love\t1\n".reader(), "abc", 10))
    }

    @Test
    fun badLinesAreSkippedAndOutOfRangeEmojiDropTheWord() {
        val idx = parse("love\t1\nno tab here\nbad\tx\nhuge\t99\nhalf\t2 77\nok\t0\n")!!
        assertNotNull(idx.pos("love"))
        assertEquals(-1, idx.pos("bad"))
        assertEquals(-1, idx.pos("huge"))
        assertEquals(-1, idx.pos("half"))
        assertNotNull(idx.pos("ok"))
        assertEquals(2, idx.size)
    }
}
