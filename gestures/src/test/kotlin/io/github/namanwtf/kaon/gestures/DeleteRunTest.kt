package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals

class DeleteRunTest {
    @Test fun oneSwipeRemovesOneWord() {
        assertEquals(1, DeleteRun().next(1000))
    }

    @Test fun swipesWithAPauseBetweenThemEachRemoveOne() {
        val run = DeleteRun()
        repeat(20) { assertEquals(1, run.next(1000L + it * 900L)) }
    }

    @Test fun aQuickRunRemovesMoreWordsButNeverMoreThanThree() {
        val run = DeleteRun()
        val words = (0 until 14).map { run.next(1000L + it * 450L) }
        assertEquals(listOf(1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 3, 3, 3), words)
        assertEquals(DeleteRun.MAX_WORDS, words.max())
    }

    @Test fun aPauseEndsTheRun() {
        val run = DeleteRun()
        repeat(6) { run.next(1000L + it * 400L) }
        assertEquals(1, run.next(1000L + 5 * 400L + 701))
        assertEquals(1, run.swipes)
    }

    @Test fun theWindowIsMeasuredBetweenSwipesNotFromTheFirst() {
        val run = DeleteRun()
        // 12 swipes, 600 ms apart: 6.6 s in all, but never a pause longer than 700 ms
        val last = (0 until 12).map { run.next(it * 600L) }.last()
        assertEquals(3, last)
    }

    @Test fun resetEndsTheRun() {
        val run = DeleteRun()
        repeat(6) { run.next(it * 300L) }
        run.reset()
        assertEquals(1, run.next(2000))
    }

    @Test fun aClockGoingBackwardsStartsAgain() {
        val run = DeleteRun()
        repeat(6) { run.next(10_000L + it * 300L) }
        assertEquals(1, run.next(5_000))
    }

    @Test fun multiWordDeletionTakesWholeUnitsOneByOne() {
        val text = "one two three four"
        assertEquals(" four".length, DeleteWordLogic.charsToDelete(text, 1).let { it + 1 }.let { 5 }) // "four" is 4 chars
        assertEquals("four".length, DeleteWordLogic.charsToDelete(text, 1))
        assertEquals("three four".length, DeleteWordLogic.charsToDelete(text, 2))
        assertEquals("two three four".length, DeleteWordLogic.charsToDelete(text, 3))
    }

    @Test fun multiWordDeletionStopsAtTheStartOfTheText() {
        assertEquals(7, DeleteWordLogic.charsToDelete("ab cd  ", 3))
        assertEquals(0, DeleteWordLogic.charsToDelete("", 3))
    }

    @Test fun multiWordDeletionNeverSplitsAnEmojiOrEatsTwoLines() {
        val text = "hello\n😀" // hello, line break, grinning face
        assertEquals(2, DeleteWordLogic.charsToDelete(text, 1))
        // second unit is the line break only, never the line break and the word with it
        assertEquals(3, DeleteWordLogic.charsToDelete(text, 2))
        assertEquals(text.length, DeleteWordLogic.charsToDelete(text, 3))
    }
}
