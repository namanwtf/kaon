package io.github.namanwtf.kaon.keyboard.emoji

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The matching and frequency rules of Kaon 0.1.6 ("Fewer emoji suggestions" on), on the real English index: the switch must keep them exactly. */
class EmojiSuggesterTest {
    private val list = EmojiTestSupport.realList()
    private val index = EmojiTestSupport.realIndex(list)
    private var s = EmojiSuggester(index, fewer = true)

    private fun text(i: Int) = list.entries[i].text

    /** Types [word] letter by letter as the logic reports it; returns the emoji shown at the end. */
    private fun typeWord(word: String, starts: Boolean = false): List<String> {
        var shown = emptyList<String>()
        for (i in 1..word.length) shown = now(word.substring(0, i), false, starts)
        return shown
    }

    private fun now(word: String, completed: Boolean, starts: Boolean = false): List<String> {
        val n = s.update(word, completed, starts)
        return (0 until n).map { text(s.picks[it]) }
    }

    private fun space(word: String, starts: Boolean = false) = now(word, true, starts)

    private fun clear() = s.update("", false, false)

    @Test
    fun anExactWordSuggestsItsEmoji() {
        assertEquals(listOf("❤️", "😍"), typeWord("love"))
        s.reset()
        assertEquals(listOf("🍕"), typeWord("pizza"))
        s.reset()
        assertEquals(listOf("😊", "😄"), typeWord("happy"))
        s.reset()
        assertEquals(listOf("🎂", "🎉"), typeWord("birthday"))
    }

    @Test
    fun theFirstWordOfASentenceMayStillMatchExactly() {
        assertEquals(listOf("🍕"), typeWord("pizza", starts = true))
    }

    @Test
    fun caseDoesNotMatter() {
        assertEquals(listOf("🍕"), typeWord("PIZZA"))
        s.reset()
        assertEquals(listOf("🍕"), typeWord("Pizza"))
    }

    @Test
    fun apostrophesAndPossessivesFold() {
        assertEquals(listOf("🍕"), typeWord("pizza's"))
        s.reset()
        assertEquals(listOf("🍕"), typeWord("PIZZA’S"))
    }

    @Test
    fun aPluralFindsTheSingular() {
        assertEquals(listOf("🍕"), typeWord("pizzas"))
    }

    @Test
    fun aLongPrefixThatLeadsToOneEmojiSuggestsItAfterTheFirstWord() {
        // "birthd" is only the start of birthday
        assertEquals(listOf("🎂"), now("birthd", false, starts = false))
        s.reset()
        assertEquals(emptyList(), now("birthd", false, starts = true), "not in the first word of a sentence")
    }

    @Test
    fun aShortPrefixDoesNotSuggest() {
        assertEquals(emptyList(), now("piz", false))
        assertEquals(emptyList(), now("lov", false))
    }

    @Test
    fun aPrefixThatLeadsToDifferentEmojiDoesNotSuggest() {
        // "accordion" and "accounting" both start with "acco"
        assertEquals(emptyList(), now("acco", false))
        assertEquals(emptyList(), now("ca", false))
    }

    @Test
    fun anUnknownWordSuggestsNothing() {
        assertEquals(emptyList(), typeWord("xylophonic"))
        assertEquals(emptyList(), now("e-mail", false))
        assertEquals(emptyList(), now("a", false))
    }

    @Test
    fun aMatchedWordKeepsItsEmojiThroughItsSpace() {
        assertEquals(listOf("🍕"), typeWord("pizza"))
        assertEquals(listOf("🍕"), space("pizza"))
    }

    @Test
    fun aWordThatGrowsPastItsMatchLosesTheSuggestion() {
        assertEquals(listOf("🍕"), typeWord("pizza"))
        assertEquals(emptyList(), now("pizzas-", false))
        assertEquals(emptyList(), now("pizzaiolo", false))
    }

    @Test
    fun neverTwoWordsInARow() {
        assertEquals(listOf("🍕"), typeWord("pizza"))
        space("pizza")
        assertEquals(emptyList(), typeWord("love"), "the next word, right after")
        space("love")
        // one word in between: allowed again
        assertEquals(emptyList(), typeWord("is"))
        space("is")
        assertEquals(listOf("🍕"), typeWord("pizza"), "two words after the last one")
    }

    private fun filler(n: Int) = repeat(n) { val f = "zq$it"; typeWord(f); space(f) }

    @Test
    fun anIgnoredSuggestionPushesTheNextOneFurtherAway() {
        assertEquals(listOf("🍕"), typeWord("pizza")); space("pizza") // shown, not taken
        filler(1)
        assertEquals(listOf("🍕"), typeWord("pizza"), "after one ignored suggestion two words are enough"); space("pizza")
        filler(1)
        assertEquals(emptyList(), typeWord("pizza"), "after two ignored ones they are not")
        space("pizza")
        filler(1)
        assertEquals(listOf("🍕"), typeWord("pizza"))
    }

    @Test
    fun takingASuggestionResetsTheBackOff() {
        assertEquals(listOf("🍕"), typeWord("pizza"))
        s.chosen()
        space("pizza")
        clear() // the logic reports no word after the emoji went in
        typeWord("x1"); space("x1")
        typeWord("x2"); space("x2")
        assertEquals(listOf("🍕"), typeWord("pizza"))
    }

    @Test
    fun aChosenWordIsNotOfferedAgain() {
        typeWord("pizza")
        s.chosen()
        assertEquals(emptyList(), space("pizza"))
    }

    @Test
    fun afterASpaceOnlyAnExactMatchIsOffered() {
        // a word that came in without being typed letter by letter (a swiped word, a picked suggestion)
        assertEquals(listOf("🍕"), space("pizza"))
        s.reset()
        assertEquals(emptyList(), space("birthd"), "a prefix is not enough after the space")
    }

    @Test
    fun aSpaceChipNeedsMoreDistanceThanAWordBeingTyped() {
        assertEquals(listOf("🍕"), typeWord("pizza"))
        space("pizza")
        typeWord("is"); space("is")
        assertEquals(emptyList(), space("love"), "a chip after a space needs three words of distance")
        typeWord("so"); space("so")
        typeWord("very"); space("very")
        assertEquals(listOf("🍕"), space("pizza"))
    }

    @Test
    fun aNewFieldForgetsEverything() {
        typeWord("pizza")
        s.reset()
        assertEquals(listOf("🍕"), typeWord("pizza"))
    }

    @Test
    fun aWordThatStartsLikeTheLastOneAfterItsSpaceIsANewWord() {
        typeWord("pizza"); space("pizza")
        // "pi" begins like "pizza" but is the next word; typing on to "pizza" again is a new word, so the gap rule applies
        assertEquals(emptyList(), typeWord("pizza"))
    }

    @Test
    fun lookupsDoNotAllocate() {
        val buf = CharArray(TextFold.MAX_WORD)
        val word = "birthday"
        // warm up, then count: the folding and the binary search work on the same arrays
        repeat(1000) { s.reset(); s.update(word, false, false) }
        val before = threadAllocatedBytes()
        repeat(20_000) {
            TextFold.foldInto(word, buf)
            index.find(buf, word.length)
            index.lowerBound(buf, 6)
        }
        val used = threadAllocatedBytes() - before
        assertTrue(used < 64 * 1024, "allocated $used bytes over 20000 lookups")
    }

    private fun threadAllocatedBytes(): Long {
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        return bean.getThreadAllocatedBytes(Thread.currentThread().id)
    }
}
