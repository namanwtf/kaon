package io.github.namanwtf.kaon.gestures

/** Result of a caret move: the new position and the "goal column" to keep when moving vertically again. */
data class CaretResult(val position: Int, val goalColumn: Int?)

data class LineColumn(val line: Int, val column: Int)

/**
 * Line/column math over a text snapshot, used to turn [GestureEvent.TrackpadMove] steps into a new caret position
 * (the app then calls `setSelection`). Positions are UTF-16 indexes like Android's; horizontal steps move by whole
 * clusters (an emoji or a CRLF is one step); lines are separated by `\n` only (an IME cannot see soft-wrap, so
 * "line" means logical line / paragraph; callers wanting visual lines should fall back to this anyway).
 *
 * The snapshot is normally `textBeforeCursor + textAfterCursor` limited to a few hundred chars; moves clamp at the
 * snapshot edges, which is exactly what the user sees when the field is longer than the window.
 *
 * Vertical movement keeps a goal column (like every text editor): moving down through a short line and onto a long
 * line returns to the original column. Pass the previous [CaretResult.goalColumn] while the same trackpad drag
 * continues, and `null` at the start of a drag.
 */
object CursorMove {

    fun lineStart(text: CharSequence, position: Int): Int {
        var i = position.coerceIn(0, text.length)
        while (i > 0 && text[i - 1] != '\n') i--
        return i
    }

    /** Index where the line's text ends (before its line break; a CRLF counts as one break, so this is the CR). */
    fun lineEnd(text: CharSequence, position: Int): Int {
        var i = position.coerceIn(0, text.length)
        while (i < text.length && text[i] != '\n') i++
        if (i < text.length && i > 0 && text[i - 1] == '\r') i--
        return i
    }

    /** Length of the line break that starts at [index] (2 for CRLF, 1 for LF), 0 at the end of the text. */
    private fun breakLength(text: CharSequence, index: Int): Int = when {
        index >= text.length -> 0
        text[index] == '\r' && index + 1 < text.length && text[index + 1] == '\n' -> 2
        else -> 1
    }

    /** 0-based line and column (UTF-16 units from the line start). */
    fun lineColumn(text: CharSequence, position: Int): LineColumn {
        val p = position.coerceIn(0, text.length)
        var line = 0
        for (i in 0 until p) if (text[i] == '\n') line++
        return LineColumn(line, p - lineStart(text, p))
    }

    /** Move by [steps] clusters (negative = left), clamped to the text. */
    fun moveChars(text: CharSequence, position: Int, steps: Int): Int {
        var p = position.coerceIn(0, text.length)
        if (steps > 0) {
            repeat(steps) { if (p < text.length) p = Graphemes.nextBoundary(text, p) }
        } else {
            repeat(-steps) { if (p > 0) p = Graphemes.prevBoundary(text, p) }
        }
        return p
    }

    /**
     * Move by [lines] logical lines (negative = up). On the first line, moving up goes to the start of the text; on
     * the last line, moving down goes to the end (as in common editors). The column is the goal column when given,
     * else the current one; it is clamped to the target line and snapped back to a cluster boundary.
     */
    fun moveLines(text: CharSequence, position: Int, lines: Int, goalColumn: Int? = null): CaretResult {
        val p = position.coerceIn(0, text.length)
        val goal = goalColumn ?: (p - lineStart(text, p))
        var pos = p
        if (lines < 0) {
            repeat(-lines) {
                val ls = lineStart(text, pos)
                if (ls == 0) return CaretResult(0, goal)
                pos = lineStart(text, ls - 1) // start of previous line
            }
        } else {
            repeat(lines) {
                val le = lineEnd(text, pos)
                if (le >= text.length) return CaretResult(text.length, goal)
                pos = le + breakLength(text, le) // start of next line
            }
        }
        if (lines == 0) return CaretResult(p, goal)
        // pos is the start of the target line
        val target = lineStart(text, pos)
        val end = lineEnd(text, target)
        var col = (target + goal).coerceAtMost(end)
        if (col > target && col <= end) {
            // snap to a cluster boundary at or before col
            var b = target
            while (true) {
                val n = Graphemes.nextBoundary(text, b)
                if (n > col || n <= b) break
                b = n
            }
            col = b
        }
        return CaretResult(col, goal)
    }

    /**
     * Apply a [GestureEvent.TrackpadMove]: vertical movement first (keeping the goal column), then horizontal. Any
     * horizontal movement resets the goal column (the user chose a new column).
     */
    fun apply(text: CharSequence, position: Int, dxSteps: Int, dySteps: Int, goalColumn: Int? = null): CaretResult {
        var pos = position.coerceIn(0, text.length)
        var goal = goalColumn
        if (dySteps != 0) {
            val r = moveLines(text, pos, dySteps, goal)
            pos = r.position
            goal = r.goalColumn
        }
        if (dxSteps != 0) {
            pos = moveChars(text, pos, dxSteps)
            goal = null
        }
        return CaretResult(pos, goal)
    }
}
