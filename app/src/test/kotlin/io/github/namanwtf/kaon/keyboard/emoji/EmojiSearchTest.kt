package io.github.namanwtf.kaon.keyboard.emoji

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EmojiSearchTest {
    private fun entry(i: Int, name: String, vararg kw: String) = EmojiEntry(i, EmojiCategory.SMILEYS, "e$i", null, name, kw.toList())

    private val search = EmojiSearch(
        listOf(
            entry(0, "grinning face", "happy", "smile"),
            entry(1, "red heart", "love", "emotion"),
            entry(2, "smiling cat", "happy"),
            entry(3, "café", "coffee shop"),
            entry(4, "face with tears of joy", "laugh"),
            entry(5, "heart eyes", "love", "smile"),
        ),
    )

    private fun names(q: String, accept: (EmojiEntry) -> Boolean = { true }) = search.search(q, accept = accept).map { it.name }

    @Test
    fun aNameWordFindsItsEmoji() {
        assertEquals(listOf("face with tears of joy", "grinning face"), names("face"), "the first word of a name ranks above a later one")
    }

    @Test
    fun aPrefixFindsAndAWholeWordRanksAbovePrefix() {
        assertEquals(listOf("smiling cat", "grinning face", "heart eyes"), names("smil"), "name prefix, then keyword prefix, panel order")
        assertEquals(listOf("grinning face", "heart eyes"), names("smile"))
    }

    @Test
    fun nameWordsRankAboveKeywords() {
        assertEquals(listOf("heart eyes", "red heart"), names("heart"))
        assertEquals("red heart", names("love").first())
    }

    @Test
    fun everyWordOfAQueryMustMatch() {
        assertEquals(listOf("grinning face"), names("grinning smile"))
        assertEquals(emptyList(), names("grinning cat"))
    }

    @Test
    fun caseAndAccentsAreIgnored() {
        assertEquals(listOf("café"), names("CAFE"))
        assertEquals(listOf("café"), names("café"))
    }

    @Test
    fun theAcceptFilterDropsEmojiTheFontCannotDraw() {
        assertEquals(listOf("smiling cat"), names("happy") { it.index == 2 })
    }

    @Test
    fun anEmptyOrBlankQueryFindsNothing() {
        assertEquals(emptyList(), names(""))
        assertEquals(emptyList(), names("   "))
    }

    @Test
    fun resultsAreCapped() {
        val many = EmojiSearch((0 until 100).map { entry(it, "star $it") })
        assertEquals(60, many.search("star").size)
        assertEquals(5, many.search("star", limit = 5).size)
        assertTrue(many.search("star").map { it.index } == (0 until 60).toList(), "ties keep panel order")
    }
}
