package io.github.namanwtf.kaon.ime

import android.annotation.SuppressLint
import android.os.Build
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.InputConnection

/**
 * The slice of [InputConnection] the typing logic needs. [InputLogic] only talks to this interface, so all of its
 * behaviour can be tested on the JVM with a fake text field.
 */
interface TextEditor {
    fun beginBatchEdit()
    fun endBatchEdit()

    /** Up to [n] characters before the cursor (or before the selection start). Empty if unknown. */
    fun textBefore(n: Int): CharSequence

    /** Up to [n] characters after the cursor. Empty if unknown. */
    fun textAfter(n: Int): CharSequence

    /** True when text is selected. */
    fun hasSelection(): Boolean

    /** The selected text, or null when nothing is selected or it is not known. Held in memory only, never logged. */
    fun selectedText(): CharSequence? = null

    /** Replaces the composing text (or the selection) with [text] and ends composing; the cursor ends after it. */
    fun commitText(text: CharSequence)

    /** Sets the underlined composing text, replacing the previous composing text. The cursor ends after it. */
    fun setComposingText(text: CharSequence)
    fun finishComposingText()
    fun deleteSurroundingText(before: Int, after: Int)

    /** Sends a backspace key press (deletes the selection if there is one). */
    fun sendBackspace()

    /** Sends a forward-delete key press. */
    fun sendForwardDelete()

    /** Types a newline as a key press (so apps see KEYCODE_ENTER). */
    fun sendEnter()

    /** Runs an IME action (IME_ACTION_GO...). Returns false if the field did not handle it. */
    fun performEditorAction(actionId: Int): Boolean

    /** Which capitals the text before the cursor asks for: a mix of CAP_MODE_* flags, 0 for none. */
    fun capsMode(): Int

    /** Moves the cursor [delta] characters (negative = left); with [extend] it extends the selection. */
    fun moveCursor(delta: Int, extend: Boolean)

    /**
     * Moves the caret by [units] UTF-16 units by setting the selection (one call whatever the distance). Returns false, and
     * does nothing, when that is not possible: no selection set at all, text selected, or the editor's position unknown.
     */
    fun moveCursorBy(units: Int): Boolean = false

    /**
     * Makes the [expected].length characters before the caret the composing text again, without rewriting them (so spans
     * and the app's own bookkeeping are kept), after checking that they really are [expected]. Returns false, and does
     * nothing, when that cannot be done safely (the editor cannot tell where its caret is, text is selected, the text
     * differs); the caller then deletes and re-inserts the word.
     *
     * Whether the field really took the region cannot be read back without an extra binder call (neither getSurroundingText
     * nor getTextBeforeCursor says anything about composing spans); [InputLogic] instead watches the field's next selection
     * report for the missing composing region, which costs nothing.
     */
    fun setComposingRegionBefore(expected: CharSequence): Boolean = false

    /** Moves the caret [lines] visual lines (negative = up) with up/down key presses, so wrapped text is followed. */
    fun moveCursorLines(lines: Int) {}

    /**
     * Where the editor expects the selection and the composing region to be after the edits made through this object:
     * fills `out[0..3]` with selection start, selection end, composing start and composing end (-1 = no composing region)
     * and returns true. Returns false when that is not known (the field never told us where its cursor is, or an edit whose
     * effect cannot be predicted was made). [InputLogic] uses it to tell the editor's echo of our own edits from the user
     * or the app moving the cursor.
     */
    fun expectedSelection(out: IntArray): Boolean = false

    /** The field reported this state: take it as the truth from now on. */
    fun syncSelection(selStart: Int, selEnd: Int, compStart: Int, compEnd: Int) {}

    /** Where the caret is (UTF-16 index in the field) when nothing is selected; -1 when text is selected or it cannot be told. */
    fun caretPosition(): Int = -1

    /** Selects [start]..[end] (equal: places the caret). False, and nothing changes, when the field does not take it. */
    fun setSelection(start: Int, end: Int): Boolean = false

    /**
     * True only when the field's selection is [start]..[end] now. Where the platform can ask the field (Android 12+) the answer
     * is the field's own, and false when it cannot say (a terminal, a web field that ignored the selection); before that it is
     * what this editor knows from its own edits and the field's reports.
     */
    fun confirmSelection(start: Int, end: Int): Boolean = false

    /**
     * Runs one of the field's own commands on its text: [ACTION_SELECT_ALL], [ACTION_CUT], [ACTION_COPY] or [ACTION_PASTE],
     * as its context menu would (so the app's own rules apply: a password field copies nothing). False when it did not.
     */
    fun selectionAction(action: Int): Boolean = false

    /** Moves the caret to the start ([end] false) or the end of its line, as the Home and End keys do. False when it cannot. */
    fun moveToLineEdge(end: Boolean): Boolean = false

    companion object {
        const val ACTION_SELECT_ALL = android.R.id.selectAll
        const val ACTION_CUT = android.R.id.cut
        const val ACTION_COPY = android.R.id.copy
        const val ACTION_PASTE = android.R.id.paste
    }
}

/**
 * [TextEditor] backed by a real [InputConnection]. [capsInputType] is the field's input type for getCursorCapsMode.
 * [initialSelStart]/[initialSelEnd] are the field's selection when the editor was created (EditorInfo.initialSelStart/End,
 * -1 if the app does not say); the editor then follows its own edits so it can tell [expectedSelection].
 *
 * Those two numbers describe the field when it was first attached. The system hands the same EditorInfo again when the
 * keyboard is shown again in the same field and when the window is reconfigured (fold, unfold, rotation), by which time
 * the caret has moved: pass them only for an EditorInfo that has not been seen before (see [forField]).
 *
 * On Android 12+ the caret is read from the field itself before the first trackpad step ([liveSelection]), so a stale or
 * missing starting point can never move the caret to the wrong place.
 */
class InputConnectionEditor(
    private val ic: InputConnection,
    private val capsInputType: Int,
    initialSelStart: Int = -1,
    initialSelEnd: Int = -1,
    private val apiLevel: Int = Build.VERSION.SDK_INT,
) : TextEditor {
    // what we expect the field to look like after our own edits; known == false until the field told us
    private var known = initialSelStart >= 0 && initialSelEnd >= 0
    private var selS = initialSelStart
    private var selE = initialSelEnd
    private var compS = -1
    private var compE = -1

    /** The caret has been compared with the field's own report (API 31+) since this editor was made. */
    private var verified = false
    private var liveS = -1
    private var liveE = -1

    override fun beginBatchEdit() { ic.beginBatchEdit() }
    override fun endBatchEdit() { ic.endBatchEdit() }
    override fun textBefore(n: Int): CharSequence = ic.getTextBeforeCursor(n, 0) ?: ""
    override fun textAfter(n: Int): CharSequence = ic.getTextAfterCursor(n, 0) ?: ""
    // while the field's selection is tracked (see [known]) there is nothing to ask: it saves a binder call per word and per
    // trackpad step, and never pulls a whole selected document through the binder just to learn that something is selected
    override fun hasSelection(): Boolean = if (known) selS != selE else !ic.getSelectedText(0).isNullOrEmpty()
    override fun selectedText(): CharSequence? = ic.getSelectedText(0)?.takeIf { it.isNotEmpty() }

    override fun commitText(text: CharSequence) {
        ic.commitText(text, 1)
        replaceRegion(text.length, composing = false)
    }

    override fun setComposingText(text: CharSequence) {
        ic.setComposingText(text, 1)
        replaceRegion(text.length, composing = text.isNotEmpty())
    }

    override fun finishComposingText() {
        ic.finishComposingText()
        compS = -1
        compE = -1
    }

    override fun deleteSurroundingText(before: Int, after: Int) {
        ic.deleteSurroundingText(before, after)
        if (known) {
            selS = (selS - before).coerceAtLeast(0)
            selE = selS
            compS = -1
            compE = -1
        }
    }

    override fun sendBackspace() {
        sendKey(KeyEvent.KEYCODE_DEL)
        if (known) {
            if (selS == selE) selS = (selS - 1).coerceAtLeast(0)
            selE = selS
            compS = -1
            compE = -1
        }
    }

    override fun sendForwardDelete() {
        sendKey(KeyEvent.KEYCODE_FORWARD_DEL)
        if (known) {
            selE = selS // a selection is deleted by it
            compS = -1
            compE = -1
        }
    }

    override fun sendEnter() {
        sendKey(KeyEvent.KEYCODE_ENTER)
        if (known) {
            selS += 1
            selE = selS
            compS = -1
            compE = -1
        }
    }

    override fun performEditorAction(actionId: Int): Boolean {
        known = false // what the app does with an action is not ours to predict
        return ic.performEditorAction(actionId)
    }

    override fun capsMode(): Int = ic.getCursorCapsMode(capsInputType)

    override fun expectedSelection(out: IntArray): Boolean {
        if (!known) return false
        out[0] = selS
        out[1] = selE
        out[2] = compS
        out[3] = compE
        return true
    }

    override fun syncSelection(selStart: Int, selEnd: Int, compStart: Int, compEnd: Int) {
        known = selStart >= 0 && selEnd >= 0
        selS = selStart
        selE = selEnd
        compS = compStart
        compE = compEnd
    }

    /** The composing region (or else the selection) was replaced by [length] characters; the cursor ends after them. */
    private fun replaceRegion(length: Int, composing: Boolean) {
        if (!known) return
        val start = if (compS >= 0) compS else minOf(selS, selE)
        selS = start + length
        selE = selS
        if (composing) {
            compS = start
            compE = selS
        } else {
            compS = -1
            compE = -1
        }
    }

    override fun moveCursor(delta: Int, extend: Boolean) {
        known = false
        val key = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        val meta = if (extend) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        repeat(kotlin.math.abs(delta)) { sendKey(key, meta) }
    }

    override fun moveCursorBy(units: Int): Boolean {
        if (!verified || !known) {
            verified = true
            // the caret as the field has it now: our own idea of it may be old (see the class comment)
            if (liveSelection()) {
                known = true
                selS = liveS
                selE = liveE
                compS = -1
                compE = -1
            }
        }
        if (!known || selS != selE) return false
        val to = (selS + units).coerceAtLeast(0)
        if (!ic.setSelection(to, to)) return false
        selS = to
        selE = to
        compS = -1
        compE = -1
        return true
    }

    /**
     * Reads the field's selection into [liveS]/[liveE] (API 31+: getSurroundingText with no text asked for, a tiny call).
     * False when the platform or the field cannot say.
     */
    @SuppressLint("NewApi") // guarded by apiLevel, which is Build.VERSION.SDK_INT outside tests
    private fun liveSelection(): Boolean {
        if (apiLevel < Build.VERSION_CODES.S) return false
        val st = try { ic.getSurroundingText(0, 0, 0) } catch (_: RuntimeException) { null } ?: return false
        if (st.offset < 0 || st.selectionStart < 0 || st.selectionEnd < 0) return false
        liveS = st.offset + minOf(st.selectionStart, st.selectionEnd)
        liveE = st.offset + maxOf(st.selectionStart, st.selectionEnd)
        return true
    }

    @SuppressLint("NewApi") // guarded by apiLevel, which is Build.VERSION.SDK_INT outside tests
    override fun setComposingRegionBefore(expected: CharSequence): Boolean {
        val n = expected.length
        if (n == 0 || apiLevel < Build.VERSION_CODES.S) return false
        val st = try { ic.getSurroundingText(n, 0, 0) } catch (_: RuntimeException) { null } ?: return false
        if (st.offset < 0 || st.selectionStart != st.selectionEnd || st.selectionStart < n) return false
        // the characters before the caret are the word, and the caret is where we think it is (when we think anything)
        if (!st.text.subSequence(st.selectionStart - n, st.selectionStart).contentEquals(expected)) return false
        val caret = st.offset + st.selectionStart
        if (known && (selS != caret || selE != caret)) return false
        if (!ic.setComposingRegion(caret - n, caret)) return false
        known = true
        selS = caret
        selE = caret
        compS = caret - n
        compE = caret
        return true
    }

    override fun caretPosition(): Int {
        // the field's own answer first (API 31+, a tiny call): our idea of the caret may be old (see the class comment)
        if (liveSelection()) {
            known = true
            selS = liveS
            selE = liveE
            return if (liveS == liveE) liveS else -1
        }
        if (known) return if (selS == selE) selS else -1
        val et = try {
            ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = 0; hintMaxLines = 0 }, 0)
        } catch (_: RuntimeException) {
            null
        } ?: return -1
        if (et.selectionStart < 0 || et.selectionStart != et.selectionEnd) return -1
        return et.startOffset + et.selectionStart
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        if (start < 0 || end < 0 || !ic.setSelection(start, end)) return false
        known = true
        selS = start
        selE = end
        compS = -1
        compE = -1
        return true
    }

    override fun confirmSelection(start: Int, end: Int): Boolean {
        if (apiLevel >= Build.VERSION_CODES.S) {
            if (!liveSelection()) return false
            known = true
            selS = liveS
            selE = liveE
            return liveS == start && liveE == end
        }
        return known && selS == start && selE == end
    }

    override fun selectionAction(action: Int): Boolean {
        // select all, cut and paste change what the field holds or where its selection is: it reports the result
        if (action != TextEditor.ACTION_COPY) known = false
        return ic.performContextMenuAction(action)
    }

    override fun moveToLineEdge(end: Boolean): Boolean {
        known = false
        sendKey(if (end) KeyEvent.KEYCODE_MOVE_END else KeyEvent.KEYCODE_MOVE_HOME)
        return true
    }

    override fun moveCursorLines(lines: Int) {
        known = false
        val key = if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
        repeat(kotlin.math.abs(lines)) { sendKey(key) }
    }

    private fun sendKey(code: Int, meta: Int = 0) {
        val now = System.currentTimeMillis()
        val down = ic.sendKeyEvent(softKeyEvent(now, KeyEvent.ACTION_DOWN, code, meta))
        val up = ic.sendKeyEvent(softKeyEvent(now, KeyEvent.ACTION_UP, code, meta))
        InputViewEvents.state { "key event sent: ${KeyEvent.keyCodeToString(code)} (connection ${System.identityHashCode(ic)}, sent $down $up)" }
    }

    companion object {
        /** Key events of an on-screen keyboard: not from a hardware device, and they must not leave touch mode in the app. */
        private const val SOFT_KEY_FLAGS = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE

        internal fun softKeyEvent(time: Long, action: Int, code: Int, meta: Int = 0) =
            KeyEvent(time, time, action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, SOFT_KEY_FLAGS)

        /**
         * The editor for a field the keyboard was just started in. [freshInfo] is false when the EditorInfo is one the
         * keyboard has already been given (shown again, or reconfigured): its initial selection is then old, so the editor
         * starts without a position and learns the real one from the field.
         */
        fun forField(
            ic: InputConnection,
            inputType: Int,
            initialSelStart: Int,
            initialSelEnd: Int,
            freshInfo: Boolean,
            apiLevel: Int = Build.VERSION.SDK_INT,
        ) = if (freshInfo) InputConnectionEditor(ic, inputType, initialSelStart, initialSelEnd, apiLevel)
        else InputConnectionEditor(ic, inputType, -1, -1, apiLevel)
    }
}
