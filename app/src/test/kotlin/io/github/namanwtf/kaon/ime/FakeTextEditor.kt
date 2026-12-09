package io.github.namanwtf.kaon.ime

import android.text.TextUtils

/** A small in-memory text field with a cursor, a selection and a composing region, for testing [InputLogic] on the JVM. */
class FakeTextEditor(initial: String = "", cursor: Int = initial.length) : TextEditor {
    val text = StringBuilder(initial)
    var selStart = cursor
    var selEnd = cursor
    private var compStart = -1
    private var compEnd = -1

    var capsEnabled = true
    var allCaps = false
    var actionResult = true
    val actions = ArrayList<Int>()
    var enters = 0
    var batchDepth = 0
    var maxBatchDepth = 0
    var unbalanced = false

    val composing: String get() = if (compStart < 0) "" else text.substring(compStart, compEnd)
    val cursor: Int get() = selStart

    /** Text with the cursor shown as "|" and the composing region in square brackets, for readable assertions. */
    fun dump(): String {
        val sb = StringBuilder()
        for (i in 0..text.length) {
            if (i == compStart) sb.append('[')
            if (i == selStart) sb.append('|')
            if (i == compEnd && compStart >= 0) sb.append(']')
            if (i < text.length) sb.append(text[i])
        }
        return sb.toString()
    }

    override fun beginBatchEdit() {
        batchDepth++
        maxBatchDepth = maxOf(maxBatchDepth, batchDepth)
    }

    override fun endBatchEdit() {
        if (batchDepth == 0) unbalanced = true else batchDepth--
    }

    /** Every call the logic made to the field, in order (name, and the length asked for where there is one). */
    val calls = ArrayList<String>()

    /** How often the logic asked for the text before the cursor (each is a binder call on a real field). */
    var textBeforeCalls = 0

    override fun textBefore(n: Int): CharSequence {
        calls += "textBefore:$n"
        textBeforeCalls++
        return text.substring(maxOf(0, selStart - n), selStart)
    }
    var textAfterCalls = 0
    var selectionChecks = 0

    override fun textAfter(n: Int): CharSequence {
        calls += "textAfter:$n"
        textAfterCalls++
        return text.substring(selEnd, minOf(text.length, selEnd + n))
    }

    override fun hasSelection(): Boolean {
        calls += "hasSelection"
        selectionChecks++
        return selStart != selEnd
    }
    override fun selectedText(): CharSequence? {
        calls += "selectedText"
        return if (selStart < selEnd) text.substring(selStart, selEnd) else null
    }

    private fun replaceRegion(start: Int, end: Int, with: CharSequence) {
        text.replace(start, end, with.toString())
    }

    /** The field's length limit (an InputFilter.LengthFilter): text put in is cut to what fits. */
    var maxLength = Int.MAX_VALUE

    /** True models an InputFilter that refuses to delete: text replaced by nothing stays. */
    var refusesDeletion = false

    /** The field's own change to text put in (a TextWatcher that reformats it), or null. */
    var transform: ((String) -> String)? = null

    /** True makes the next commit fail with an exception (a field whose connection breaks partway). */
    var failNextCommit = false

    override fun commitText(text: CharSequence) {
        calls += "commit"
        if (failNextCommit) {
            failNextCommit = false
            throw IllegalStateException("the field went away")
        }
        val (s, e) = if (compStart >= 0) compStart to compEnd else selStart to selEnd
        var put = transform?.invoke(text.toString()) ?: text.toString()
        val room = maxLength - (this.text.length - (e - s))
        if (put.length > room) put = put.substring(0, maxOf(0, room))
        if (refusesDeletion && put.isEmpty() && e > s) {
            // a filter that keeps the text: nothing changes, the caret goes after it
            selStart = e
            selEnd = e
            compStart = -1
            compEnd = -1
            return
        }
        replaceRegion(s, e, put)
        selStart = s + put.length
        selEnd = selStart
        compStart = -1
        compEnd = -1
        complete()
    }

    /**
     * Set, the field completes what is typed itself (a search or web field's inline autocomplete): after each text put in, the
     * rest of the first of these that starts with the whole text is added after the caret and selected. Moving the selection
     * keeps it (the field accepts its completion); typing replaces it.
     */
    var completions: List<String> = emptyList()

    private fun complete() {
        if (completions.isEmpty()) return
        expectedOverride = null
        if (selStart != text.length) return
        val typed = text.toString()
        val c = completions.firstOrNull { it.length > typed.length && it.startsWith(typed) } ?: return
        // the keyboard expects the caret after what it put in; the field's report of its completion is news to it
        expectedOverride = intArrayOf(selStart, selStart, compStart, compEnd)
        text.append(c.substring(typed.length))
        selEnd = text.length
    }

    override fun setComposingText(text: CharSequence) {
        calls += "compose"
        // a field's own completion after the word being composed goes when the word changes (it completes it again)
        if (completions.isNotEmpty() && compStart >= 0 && selStart == compEnd && selEnd > selStart) {
            this.text.delete(selStart, selEnd)
            selEnd = selStart
        }
        val (s, e) = if (compStart >= 0) compStart to compEnd else selStart to selEnd
        replaceRegion(s, e, text)
        selStart = s + text.length
        selEnd = selStart
        if (text.isEmpty()) {
            compStart = -1
            compEnd = -1
        } else {
            compStart = s
            compEnd = selStart
        }
        complete()
    }

    /** False models a field that does not take a composing region from the keyboard. */
    var composingRegionWorks = true
    var regionCalls = 0
    var deletes = 0

    override fun setComposingRegionBefore(expected: CharSequence): Boolean {
        if (!composingRegionWorks || selStart != selEnd || selStart < expected.length) return false
        if (text.substring(selStart - expected.length, selStart) != expected.toString()) return false
        compStart = selStart - expected.length
        compEnd = selStart
        regionCalls++
        return true
    }

    override fun finishComposingText() {
        compStart = -1
        compEnd = -1
    }

    override fun deleteSurroundingText(before: Int, after: Int) {
        calls += "deleteSurrounding"
        check(compStart < 0) { "deleteSurroundingText with a composing region is not modelled" }
        deletes++
        val s = maxOf(0, selStart - before)
        val e = minOf(text.length, selEnd + after)
        val width = selEnd - selStart
        text.delete(selEnd, e)
        text.delete(s, selStart)
        // as BaseInputConnection: the selection stays, moved back by what went before it
        selStart = s
        selEnd = s + width
    }

    /** True models a field whose backspace takes a whole cluster (a vowel sign with its letter), unlike Android's own fields. */
    var backspaceWholeClusters = false

    override fun sendBackspace() {
        calls += "backspace"
        if (selStart != selEnd) {
            text.delete(selStart, selEnd)
            selEnd = selStart
        } else if (selStart > 0) {
            val android = Character.charCount(Character.codePointBefore(text, selStart))
            val n = if (backspaceWholeClusters) selStart - io.github.namanwtf.kaon.gestures.Graphemes.prevBoundary(text, selStart) else android
            // the keyboard's own editor expects Android's rule, as a real one does: the field's report then tells it otherwise
            if (n != android) expectedOverride = intArrayOf(selStart - android, selStart - android, -1, -1)
            text.delete(selStart - n, selStart)
            selStart -= n
            selEnd = selStart
            if (compStart >= 0) finishComposingText()
        }
    }

    override fun sendForwardDelete() {
        if (selStart < text.length) text.deleteCharAt(selStart)
    }

    override fun sendEnter() {
        enters++
        text.replace(selStart, selEnd, "\n")
        selStart += 1
        selEnd = selStart
        finishComposingText()
    }

    override fun performEditorAction(actionId: Int): Boolean {
        actions += actionId
        return actionResult
    }

    override fun capsMode(): Int {
        if (allCaps) return TextUtils.CAP_MODE_CHARACTERS
        if (!capsEnabled) return 0
        val before = text.substring(0, selStart)
        if (before.isEmpty()) return TextUtils.CAP_MODE_SENTENCES
        if (before.endsWith("\n")) return TextUtils.CAP_MODE_SENTENCES
        val trimmed = before.trimEnd(' ')
        if (trimmed.length < before.length && trimmed.isNotEmpty() && trimmed.last() in ".?!") return TextUtils.CAP_MODE_SENTENCES
        return 0
    }

    /**
     * Where the keyboard expects the selection to be, when that is not where it is (a field that did not do what the keyboard
     * predicted): set, it is what [expectedSelection] says (selection start and end, composing start and end).
     */
    var expectedOverride: IntArray? = null

    override fun expectedSelection(out: IntArray): Boolean {
        expectedOverride?.let { it.copyInto(out); return true }
        out[0] = selStart
        out[1] = selEnd
        out[2] = compStart
        out[3] = compEnd
        return true
    }

    override fun moveCursor(delta: Int, extend: Boolean) {
        keyMoves++
        val to = (selStart + delta).coerceIn(0, text.length)
        if (extend) selEnd = maxOf(selEnd, to) else {
            selStart = to
            selEnd = to
        }
    }

    /** False models a field that does not let the keyboard set the selection: the caret then moves by key presses only. */
    var setSelectionWorks = true
    val lineMoves = ArrayList<Int>()
    var keyMoves = 0

    override fun moveCursorBy(units: Int): Boolean {
        if (!setSelectionWorks || selStart != selEnd) return false
        val to = (selStart + units).coerceIn(0, text.length)
        selStart = to
        selEnd = to
        return true
    }

    override fun moveCursorLines(lines: Int) {
        lineMoves += lines
    }

    override fun caretPosition(): Int {
        calls += "caret"
        return if (selStart == selEnd) selStart else -1
    }

    /** Every selection the keyboard set, in order (start to end). */
    val selectionsSet = ArrayList<Pair<Int, Int>>()

    /** A field that says yes to a selection and does nothing (some terminals and web fields). */
    var ignoresSetSelection = false

    override fun confirmSelection(start: Int, end: Int): Boolean = selStart == start && selEnd == end

    /** True models BaseInputConnection, whose setSelection keeps a composing span (by default the fake ends it). */
    var keepsComposingOnSetSelection = false

    /** The app marks [start]..[end] as composing itself (a span the keyboard did not make). */
    fun appComposes(start: Int, end: Int) {
        compStart = start
        compEnd = end
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        if (ignoresSetSelection) return true
        if (!setSelectionWorks) return false
        // as BaseInputConnection: a selection outside the text is answered yes and does nothing; the ends in either order
        if (start < 0 || end < 0 || start > text.length || end > text.length) return true
        if (!keepsComposingOnSetSelection) finishComposingText()
        selStart = minOf(start, end)
        selEnd = maxOf(start, end)
        selectionsSet += selStart to selEnd
        return true
    }

    /** The user moved the cursor (as an app would), ending any composing region. */
    fun userMovesCursor(to: Int) {
        selStart = to
        selEnd = to
        finishComposingText()
    }

    fun select(start: Int, end: Int) {
        selStart = start
        selEnd = end
    }

    fun compositionRange(): Pair<Int, Int> = compStart to compEnd

    /** What the field's own copy and cut put on the clipboard and its paste takes from it (a field's clipboard, for tests). */
    var clipboard: String? = null

    /** True models a field that answers its cut and does nothing (it will not copy this text, so it does not cut it). */
    var refusesCut = false

    /** False models a field without the context-menu commands (select all, cut, copy, paste). */
    var contextMenuWorks = true
    val contextActions = ArrayList<Int>()

    override fun selectionAction(action: Int): Boolean {
        contextActions += action
        if (!contextMenuWorks) return false
        when (action) {
            TextEditor.ACTION_SELECT_ALL -> {
                finishComposingText()
                selStart = 0
                selEnd = text.length
            }
            TextEditor.ACTION_COPY -> if (selStart < selEnd) clipboard = text.substring(selStart, selEnd)
            TextEditor.ACTION_CUT -> if (selStart < selEnd && !refusesCut) {
                clipboard = text.substring(selStart, selEnd)
                text.delete(selStart, selEnd)
                selEnd = selStart
            }
            TextEditor.ACTION_PASTE -> {
                val c = clipboard ?: return true
                finishComposingText()
                text.replace(selStart, selEnd, c)
                selStart += c.length
                selEnd = selStart
            }
            else -> return false
        }
        return true
    }

    /** Home and End: the start or end of the text's own line. */
    override fun moveToLineEdge(end: Boolean): Boolean {
        finishComposingText()
        var p = selStart
        if (end) {
            while (p < text.length && text[p] != '\n') p++
        } else {
            while (p > 0 && text[p - 1] != '\n') p--
        }
        selStart = p
        selEnd = p
        return true
    }
}
