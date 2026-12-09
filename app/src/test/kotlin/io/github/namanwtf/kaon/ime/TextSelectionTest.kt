package io.github.namanwtf.kaon.ime

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Selecting from the keyboard: the anchor stays, the focus moves by characters, lines and line edges, and whole words. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TextSelectionTest {

    private fun FakeTextEditor.sel() = text.substring(selStart, selEnd)

    @Test
    fun movingRightSelectsFromTheCaret() {
        val ed = FakeTextEditor("hello world", cursor = 6)
        val s = TextSelection()
        assertTrue(s.move(ed, 3, 0))
        assertEquals("wor", ed.sel())
        assertTrue(s.active)
        assertTrue(s.move(ed, 2, 0))
        assertEquals("world", ed.sel())
        // back past the anchor: the selection flips to the other side
        assertTrue(s.move(ed, -7, 0))
        assertEquals("o ", ed.sel())
        assertEquals(4 to 6, ed.selStart to ed.selEnd)
    }

    @Test
    fun movingLeftFromTheCaretAndBackToItSelectsNothing() {
        val ed = FakeTextEditor("one two", cursor = 7)
        val s = TextSelection()
        s.move(ed, -3, 0)
        assertEquals("two", ed.sel())
        s.move(ed, 3, 0)
        assertEquals(7 to 7, ed.selStart to ed.selEnd)
        assertFalse(s.active)
    }

    @Test
    fun anEmojiIsSelectedWhole() {
        val ed = FakeTextEditor("a👍🏽b", cursor = 1)
        val s = TextSelection()
        s.move(ed, 1, 0)
        assertEquals("👍🏽", ed.sel())
    }

    @Test
    fun rowsMoveToTheSameColumnOnTheNextLine() {
        val ed = FakeTextEditor("first line\nsecond line\nthird", cursor = 3)
        val s = TextSelection()
        s.move(ed, 0, 1)
        assertEquals("st line\nsec", ed.sel())
        s.move(ed, 0, 1)
        assertEquals("st line\nsecond line\nthi", ed.sel())
    }

    @Test
    fun lineEdgesSelectToTheStartOrEndOfTheLine() {
        val ed = FakeTextEditor("one\ntwo three\nfour", cursor = 8)
        val s = TextSelection()
        assertTrue(s.toLineEdge(ed, end = true))
        assertEquals("three", ed.sel())
        s.reset()
        ed.select(8, 8)
        assertTrue(s.toLineEdge(ed, end = false))
        assertEquals("two ", ed.sel())
    }

    @Test
    fun aLongTextIsReadInWindows() {
        val long = "x".repeat(1000)
        val ed = FakeTextEditor(long, cursor = 500)
        val s = TextSelection()
        repeat(40) { s.move(ed, 10, 0) }
        assertEquals(500 to 900, ed.selStart to ed.selEnd)
        assertTrue(ed.textAfterCalls in 2..5, "read again near the edge only: ${ed.textAfterCalls}")
    }

    @Test
    fun aSelectionMadeElsewhereKeepsItsStartAndMovesItsEnd() {
        val ed = FakeTextEditor("hello world", cursor = 0)
        ed.select(0, 5)
        val s = TextSelection()
        s.move(ed, 1, 0)
        assertEquals("hello ", ed.sel())
    }

    @Test
    fun aFieldThatRefusesTheSelectionReportsIt() {
        val ed = FakeTextEditor("hello", cursor = 0)
        ed.setSelectionWorks = false
        assertFalse(TextSelection().move(ed, 2, 0))
    }

    @Test
    fun selectWordPicksTheWordAtTheCaret() {
        val ed = FakeTextEditor("say don't go", cursor = 6)
        assertTrue(TextSelection.selectWord(ed))
        assertEquals("don't", ed.sel())
    }

    @Test
    fun selectWordAfterASpacePicksTheWordBefore() {
        val ed = FakeTextEditor("hello world ", cursor = 12)
        assertTrue(TextSelection.selectWord(ed))
        assertEquals("world", ed.sel())
    }

    @Test
    fun selectWordKeepsCombiningMarksInTheWord() {
        val ed = FakeTextEditor("नमस्ते दोस्त", cursor = 2)
        assertTrue(TextSelection.selectWord(ed))
        assertEquals("नमस्ते", ed.sel())
    }

    @Test
    fun selectWordGrowsASelectionToWholeWords() {
        val ed = FakeTextEditor("the quick fox", cursor = 0)
        ed.select(5, 11)
        assertTrue(TextSelection.selectWord(ed))
        assertEquals("quick fox", ed.sel())
    }

    @Test
    fun selectWordInAnEmptyFieldDoesNothing() {
        val ed = FakeTextEditor("", cursor = 0)
        assertFalse(TextSelection.selectWord(ed))
        assertTrue(ed.selectionsSet.isEmpty())
    }
}
