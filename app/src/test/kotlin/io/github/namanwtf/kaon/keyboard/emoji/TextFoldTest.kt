package io.github.namanwtf.kaon.keyboard.emoji

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TextFoldTest {
    @Test
    fun caseIsIgnored() {
        assertEquals("love", TextFold.fold("LOVE"))
        assertEquals("love", TextFold.fold("Love"))
    }

    @Test
    fun apostrophesAreDroppedStraightCurlyAndModifier() {
        assertEquals("dont", TextFold.fold("don't"))
        assertEquals("dont", TextFold.fold("DON’T"))
        assertEquals("dont", TextFold.fold("donʼt"))
    }

    @Test
    fun aTrailingPossessiveIsDropped() {
        assertEquals("love", TextFold.fold("love's"))
        assertEquals("dog", TextFold.fold("Dog’s"))
        assertEquals("cats", TextFold.fold("cats"), "a plural is not a possessive")
    }

    @Test
    fun accentsAreRemoved() {
        assertEquals("cafe", TextFold.fold("café"))
        assertEquals("cafe", TextFold.fold("CAFÉ"))
        assertEquals("pinata", TextFold.fold("piñata"))
    }

    @Test
    fun digitsStayAndOtherCharactersMakeItNotAWord() {
        assertEquals("8ball", TextFold.fold("8ball"))
        assertNull(TextFold.fold("e-mail"))
        assertNull(TextFold.fold("a/b"))
        assertNull(TextFold.fold(""))
        assertNull(TextFold.fold("'"))
        assertNull(TextFold.fold("x".repeat(TextFold.MAX_WORD + 1)))
        assertNull(TextFold.fold("日本"))
    }

    @Test
    fun foldIntoReusesTheBuffer() {
        val buf = CharArray(TextFold.MAX_WORD)
        assertEquals(4, TextFold.foldInto("LoVe", buf))
        assertEquals("love", String(buf, 0, 4))
        assertEquals(3, TextFold.foldInto("cat", buf))
        assertEquals("cat", String(buf, 0, 3))
    }
}
