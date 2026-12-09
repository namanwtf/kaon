package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gestures.CursorMove

/**
 * Selecting text from the keyboard: one end of the selection (the anchor) stays where the selection started, the other (the
 * focus) is moved by the trackpad (with a second finger down, or shift held) or by the editing keys in Select mode.
 *
 * Positions are worked out on a window of the text around the focus and set with one `setSelection` per step: key presses
 * with shift do not select in most fields (the shift has to be held in the field's own key state). The window is read when a
 * selection starts and read again, on the side the focus is heading for, when the focus comes near its edge. Lines are the
 * text's own lines (an input method cannot see where the field wraps them).
 *
 * Used from inside [InputLogic.edit], which ends the word being typed and forgets what depended on the caret.
 */
class TextSelection {
    private var anchor = -1
    private var focus = -1
    private var win = ""
    private var winStart = 0
    private var moreBefore = false
    private var moreAfter = false
    private var goal: Int? = null
    private val probe = IntArray(4)

    /** Forgets the selection being made; the next step starts from the field's selection as it is then. */
    fun reset() {
        anchor = -1
        focus = -1
        goal = null
    }

    /** True while a selection made here has both ends apart. */
    val active: Boolean get() = anchor >= 0 && anchor != focus

    /**
     * Moves the focus [columns] characters (whole clusters; negative = left, mirrored with [rtl]) and [rows] lines. False when
     * the field's position is not known or it did not take the selection.
     */
    fun move(ed: TextEditor, columns: Int, rows: Int, rtl: Boolean = false): Boolean {
        if (!ensure(ed)) return false
        var to = focus
        if (rows != 0) {
            to = rowsFrom(ed, to, rows)
        }
        if (columns != 0) {
            val steps = if (rtl) -columns else columns
            if (steps < 0 && to - winStart < MARGIN && moreBefore) extendBefore(ed)
            if (steps > 0 && winStart + win.length - to < MARGIN && moreAfter) extendAfter(ed)
            to = winStart + CursorMove.moveChars(win, to - winStart, steps)
            goal = null
        }
        return select(ed, to)
    }

    /** Moves the focus to the start ([end] false) or the end of its line. */
    fun toLineEdge(ed: TextEditor, end: Boolean): Boolean {
        if (!ensure(ed)) return false
        var p = focus - winStart
        if (!end) {
            while (CursorMove.lineStart(win, p) == 0 && moreBefore && winStart > 0) {
                extendBefore(ed)
                p = focus - winStart
            }
            p = CursorMove.lineStart(win, p)
        } else {
            while (CursorMove.lineEnd(win, p) == win.length && moreAfter) {
                extendAfter(ed)
                p = focus - winStart
            }
            p = CursorMove.lineEnd(win, p)
        }
        goal = null
        return select(ed, winStart + p)
    }

    private fun rowsFrom(ed: TextEditor, from: Int, rows: Int): Int {
        if (rows < 0 && moreBefore) extendBefore(ed)
        if (rows > 0 && moreAfter) extendAfter(ed)
        val r = CursorMove.moveLines(win, from - winStart, rows, goal)
        goal = r.goalColumn
        return winStart + r.position
    }

    private fun select(ed: TextEditor, to: Int): Boolean {
        if (to == focus) return true
        val ok = ed.setSelection(minOf(anchor, to), maxOf(anchor, to))
        if (ok) focus = to
        return ok
    }

    /** Picks up the field's selection (or caret) unless it is still the one made here. */
    private fun ensure(ed: TextEditor): Boolean {
        if (anchor >= 0 && ed.expectedSelection(probe) && minOf(probe[0], probe[1]) == minOf(anchor, focus) &&
            maxOf(probe[0], probe[1]) == maxOf(anchor, focus)
        ) {
            return true
        }
        goal = null
        val caret = ed.caretPosition()
        if (caret >= 0) {
            anchor = caret
            focus = caret
        } else if (ed.expectedSelection(probe) && probe[0] >= 0 && probe[1] >= 0) {
            // a selection made elsewhere: its start stays, its end moves
            anchor = minOf(probe[0], probe[1])
            focus = maxOf(probe[0], probe[1])
        } else {
            reset()
            return false
        }
        readAround(ed)
        return true
    }

    /** Reads the text around the selection into the window. */
    private fun readAround(ed: TextEditor) {
        val s = minOf(anchor, focus)
        val e = maxOf(anchor, focus)
        val before = ed.textBefore(LOOK)
        val middle = if (e > s) ed.selectedText()?.toString()?.takeIf { it.length == e - s } else ""
        val after = ed.textAfter(LOOK)
        if (middle == null) {
            // the selected text cannot be read: work from its end only
            anchor = s
            win = after.toString()
            winStart = e
            moreBefore = s > 0
            moreAfter = after.length >= LOOK
            return
        }
        win = StringBuilder(before.length + middle.length + after.length).append(before).append(middle).append(after).toString()
        winStart = s - before.length
        moreBefore = before.length >= LOOK
        moreAfter = after.length >= LOOK
    }

    /** More text before the window: the field tells the text before the selection's start, so only while the focus is it. */
    private fun extendBefore(ed: TextEditor) {
        if (focus > anchor) return
        val before = ed.textBefore(LOOK)
        val keep = win.substring((focus - winStart).coerceIn(0, win.length))
        win = before.toString() + keep
        winStart = focus - before.length
        moreBefore = before.length >= LOOK
    }

    /** More text after the window: the field tells the text after the selection's end, so only while the focus is it. */
    private fun extendAfter(ed: TextEditor) {
        if (focus < anchor) return
        val after = ed.textAfter(LOOK)
        win = win.substring(0, (focus - winStart).coerceIn(0, win.length)) + after
        moreAfter = after.length >= LOOK
    }

    companion object {
        private const val LOOK = 256
        private const val MARGIN = 16

        /**
         * Selects the word at the caret (or the one just before it, after a space); with text already selected it grows to
         * whole words. False when there is no word there or the field did not take it.
         */
        fun selectWord(ed: TextEditor): Boolean {
            val before = ed.textBefore(WORD_LOOK)
            val selected = if (ed.hasSelection()) ed.selectedText()?.toString() ?: return false else ""
            val after = ed.textAfter(WORD_LOOK)
            val probe = IntArray(4)
            val caret = ed.caretPosition()
            val start = when {
                caret >= 0 -> caret
                ed.expectedSelection(probe) && probe[0] >= 0 -> minOf(probe[0], probe[1])
                else -> return false
            }
            var a = before.length
            var b = before.length + selected.length
            val text = StringBuilder().append(before).append(selected).append(after)
            if (selected.isEmpty() && (a == 0 || !isWordChar(text, a - 1)) && (b >= text.length || !isWordChar(text, b))) {
                // between words: the one before the caret, past the spaces
                while (a > 0 && text[a - 1].isWhitespace()) a--
                b = a
            }
            while (a > 0 && isWordChar(text, a - 1)) a--
            while (b < text.length && isWordChar(text, b)) b++
            if (a == b) return false
            val base = start - before.length
            return ed.setSelection(base + a, base + b)
        }

        private fun isWordChar(text: CharSequence, i: Int): Boolean {
            val c = text[i]
            if (c.isLetterOrDigit() || c == '_' || Character.getType(c) == Character.NON_SPACING_MARK.toInt() ||
                Character.getType(c) == Character.COMBINING_SPACING_MARK.toInt()
            ) {
                return true
            }
            if (Character.isSurrogate(c)) return Character.isLetter(Character.codePointAt(text, if (Character.isLowSurrogate(c) && i > 0) i - 1 else i))
            // an apostrophe inside a word ("don't") belongs to it
            if ((c == '\'' || c == '’') && i > 0 && i + 1 < text.length && text[i - 1].isLetter() && text[i + 1].isLetter()) return true
            return false
        }

        private const val WORD_LOOK = 64
    }
}
