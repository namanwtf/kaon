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

    @Test
    fun topicsAndWaitingWordsAreReadAndPhrasesAreOneEntry() {
        val idx = parse("rain\t1 2 t w\nhappy birthday\t3 4\nlate\t5 p4 w\npizza\t6 p4\nweird\t1 q\n")!!
        val rain = idx.pos("rain")
        assertTrue(idx.isTopic(rain) && idx.waits(rain))
        val late = idx.pos("late")
        assertTrue(!idx.isTopic(late) && idx.waits(late))
        assertEquals(4, idx.prefixFrom(late))
        val pizza = idx.pos("pizza")
        assertTrue(!idx.isTopic(pizza) && !idx.waits(pizza))
        val phrase = idx.pos("happy birthday")
        assertTrue(phrase >= 0)
        assertEquals(3, idx.firstEmoji(phrase))
        assertEquals(4, idx.secondEmoji(phrase))
        assertEquals(-1, idx.pos("weird"), "an unknown mark drops the line")
        assertEquals(-1, idx.pos("happy"))
    }

    @Test
    fun aBlockingPhraseHasNoEmojiAndOnlyAPhraseMayBlock() {
        val idx = parse("rain check\tx\nrain\t1 t\nmoon\tx\nsun check\t2 x\nhappy birthday\t3 p6\n")!!
        val block = idx.pos("rain check")
        assertTrue(block >= 0 && idx.blocks(block))
        assertEquals(-1, idx.firstEmoji(block))
        assertTrue(!idx.blocks(idx.pos("rain")))
        assertEquals(-1, idx.pos("moon"), "a single word cannot block")
        assertEquals(-1, idx.pos("sun check"), "a blocking phrase has no emoji")
        assertEquals(6, idx.prefixFrom(idx.pos("happy birthday")), "the letters of a phrase's last word")
    }

    @Test
    fun theShippedChatFileFitsTheEmojiList() {
        val list = EmojiTestSupport.realList()
        val chat = EmojiTestSupport.file("chat_en.txt").bufferedReader().use { EmojiWordIndex.parse(it, list.setHash, list.entries.size) }
        assertNotNull(chat)
        assertTrue(chat.size in 100..300, "a few hundred entries at most: ${chat.size}")
        assertTrue(EmojiTestSupport.file("chat_en.txt").length() < 16 * 1024)
    }
}
