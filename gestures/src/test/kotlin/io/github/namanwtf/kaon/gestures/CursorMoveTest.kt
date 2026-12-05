package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CursorMoveTest {
    private val text = "first line\nab\n\nthird line is longer\nlast"

    // line starts: first=0 (len 10), ab=11 (len 2), empty=14, third=15 (len 20), last=36 (len 4)

    @Test fun lineStartsAndEnds() {
        assertEquals(0, CursorMove.lineStart(text, 5))
        assertEquals(10, CursorMove.lineEnd(text, 5))
        assertEquals(11, CursorMove.lineStart(text, 12))
        assertEquals(13, CursorMove.lineEnd(text, 12))
        assertEquals(14, CursorMove.lineStart(text, 14))
        assertEquals(14, CursorMove.lineEnd(text, 14))
        assertEquals(36, CursorMove.lineStart(text, text.length))
        assertEquals(text.length, CursorMove.lineEnd(text, text.length))
    }

    @Test fun lineColumn() {
        assertEquals(LineColumn(0, 0), CursorMove.lineColumn(text, 0))
        assertEquals(LineColumn(0, 10), CursorMove.lineColumn(text, 10))
        assertEquals(LineColumn(1, 0), CursorMove.lineColumn(text, 11))
        assertEquals(LineColumn(1, 2), CursorMove.lineColumn(text, 13))
        assertEquals(LineColumn(3, 5), CursorMove.lineColumn(text, 20))
        assertEquals(LineColumn(4, 4), CursorMove.lineColumn(text, text.length))
        assertEquals(LineColumn(0, 0), CursorMove.lineColumn("", 0))
        assertEquals(LineColumn(0, 3), CursorMove.lineColumn("abc", 99)) // clamped
    }

    @Test fun moveCharsClampsAtTheEnds() {
        assertEquals(3, CursorMove.moveChars("abcdef", 1, 2))
        assertEquals(0, CursorMove.moveChars("abcdef", 1, -5))
        assertEquals(6, CursorMove.moveChars("abcdef", 4, 50))
        assertEquals(2, CursorMove.moveChars("abcdef", 2, 0))
        assertEquals(0, CursorMove.moveChars("", 0, 3))
    }

    @Test fun moveCharsStepsOverWholeEmojiAndCrlf() {
        val t = "a😀b👨‍👩‍👧c\r\nd"
        assertEquals(1, CursorMove.moveChars(t, 0, 1))
        assertEquals(3, CursorMove.moveChars(t, 0, 2)) // over the emoji (2 chars)
        assertEquals(4, CursorMove.moveChars(t, 0, 3))
        assertEquals(4 + 8, CursorMove.moveChars(t, 0, 4)) // over the family sequence
        assertEquals(4 + 8 + 1, CursorMove.moveChars(t, 0, 5)) // c
        assertEquals(4 + 8 + 1 + 2, CursorMove.moveChars(t, 0, 6)) // CRLF is one step
        assertEquals(0, CursorMove.moveChars(t, t.length, -7))
        assertEquals(4, CursorMove.moveChars(t, 12, -1))
        assertEquals(1, CursorMove.moveChars(t, 3, -1))
    }

    @Test fun moveCharsAcrossNewlineIsOneStep() {
        assertEquals(11, CursorMove.moveChars(text, 10, 1))
        assertEquals(10, CursorMove.moveChars(text, 11, -1))
    }

    @Test fun moveDownKeepsColumnAndClampsToShortLines() {
        val r1 = CursorMove.moveLines(text, 8, 1) // col 8 of line 0 -> "ab" has 2 chars
        assertEquals(CaretResult(13, 8), r1)
        val r2 = CursorMove.moveLines(text, r1.position, 1, r1.goalColumn) // empty line
        assertEquals(CaretResult(14, 8), r2)
        val r3 = CursorMove.moveLines(text, r2.position, 1, r2.goalColumn) // long line: back to col 8
        assertEquals(CaretResult(23, 8), r3)
        val r4 = CursorMove.moveLines(text, r3.position, -1, r3.goalColumn)
        assertEquals(14, r4.position)
    }

    @Test fun moveUpFromFirstLineGoesToStartAndDownFromLastToEnd() {
        assertEquals(0, CursorMove.moveLines(text, 5, -1).position)
        assertEquals(text.length, CursorMove.moveLines(text, 38, 1).position)
        assertEquals(0, CursorMove.moveLines(text, 20, -10).position)
        assertEquals(text.length, CursorMove.moveLines(text, 3, 10).position)
    }

    @Test fun moveSeveralLinesAtOnce() {
        assertEquals(CaretResult(15 + 3, 3), CursorMove.moveLines(text, 3, 3)) // line 3 col 3
        assertEquals(CaretResult(3, 3), CursorMove.moveLines(text, 18, -3))
    }

    @Test fun zeroLinesIsNoOp() {
        assertEquals(CaretResult(5, 5), CursorMove.moveLines(text, 5, 0))
    }

    @Test fun goalColumnSnapsToClusterBoundary() {
        val t = "abcd\nx😀yz" // second line: x, emoji (2 chars), y, z
        // goal column 2 would land inside the emoji (between its two chars): snap back before it
        val r = CursorMove.moveLines(t, 2, 1)
        assertEquals(CaretResult(5 + 1, 2), r)
    }

    @Test fun applyDoesVerticalThenHorizontalAndResetsGoal() {
        val r = CursorMove.apply(text, 8, 2, 1) // down 1 (col 8 -> clamped 13), then right 2 (to 14, then 15)
        assertEquals(CaretResult(15, null), r)
        val v = CursorMove.apply(text, 8, 0, 1)
        assertEquals(CaretResult(13, 8), v)
        val keep = CursorMove.apply(text, v.position, 0, 2, v.goalColumn)
        assertEquals(CaretResult(23, 8), keep)
    }

    @Test fun trackpadEventsApplyDirectlyToSnapshot() {
        // classifier -> CursorMove round trip
        val c = GestureClassifier()
        val sp = KeyTouch(32, KeyRect(0f, 0f, 400f, 140f), KeyType.SPACE)
        c.onDown(200f, 70f, 0, sp)
        var pos = 5
        var goal: Int? = null
        val events = c.onMove(280f, 70f, 100) + c.onMove(378f, 70f, 600) + c.onMove(378f, 280f, 1200)
        for (e in events) {
            if (e is GestureEvent.TrackpadMove) {
                val r = CursorMove.apply(text, pos, e.dxSteps, e.dySteps, goal)
                pos = r.position; goal = r.goalColumn
            }
        }
        // two characters right (5 -> 7), then 1 line down at column 7 -> clamped to "ab" end (13)
        assertEquals(13, pos)
    }

    // ---- CRLF line breaks: the caret never lands between CR and LF ---------------------------------------------------

    private fun assertNotInsideCrlf(t: String, pos: Int) {
        assertTrue(!(pos in 1 until t.length && t[pos - 1] == '\r' && t[pos] == '\n'), "caret $pos splits CRLF in ${t.replace("\r", "\\r").replace("\n", "\\n")}")
    }

    @Test fun crlfDownFromColumnTwoDoesNotLandBetweenCrAndLf() {
        val t = "ab\r\nc\r\nlonger line"
        // line 2 is "c" (start 4, end 5): goal column 2 clamps to the end of the line, before the CR
        val r = CursorMove.moveLines(t, 2, 1)
        assertEquals(5, r.position)
        assertNotInsideCrlf(t, r.position)
        assertEquals(2, r.goalColumn)
        // and the next line keeps the goal column
        assertEquals(CaretResult(9, 2), CursorMove.moveLines(t, r.position, 1, r.goalColumn))
    }

    @Test fun crlfUpAndDownNeverSplitTheBreak() {
        val t = "ab\r\nc\r\nlonger\r\n\r\nend"
        for (start in 0..t.length) for (n in -4..4) {
            if (start in 1 until t.length && t[start - 1] == '\r' && t[start] == '\n') continue // not a valid caret
            val r = CursorMove.moveLines(t, start, n)
            assertNotInsideCrlf(t, r.position)
            assertTrue(r.position in 0..t.length)
        }
    }

    @Test fun crlfEmptyLinesAreSkippedOneAtATime() {
        val t = "a\r\n\r\nb"
        assertEquals(3, CursorMove.moveLines(t, 1, 1).position) // start of the empty line
        assertEquals(5, CursorMove.moveLines(t, 3, 1).position) // start of "b"
        assertEquals(0, CursorMove.moveLines(t, 3, -1).position)
    }

    @Test fun lineEndIsBeforeTheCrOfACrlf() {
        assertEquals(2, CursorMove.lineEnd("ab\r\nc", 0))
        assertEquals(2, CursorMove.lineEnd("ab\nc", 0))
        assertEquals(1, CursorMove.lineEnd("a", 0))
    }

}
