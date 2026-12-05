package io.github.namanwtf.kaon.ime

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
}

/**
 * [TextEditor] backed by a real [InputConnection]. [capsInputType] is the field's input type for getCursorCapsMode.
 * [initialSelStart]/[initialSelEnd] are the field's selection when the editor was created (EditorInfo.initialSelStart/End,
 * -1 if the app does not say); the editor then follows its own edits so it can tell [expectedSelection].
 */
class InputConnectionEditor(
    private val ic: InputConnection,
    private val capsInputType: Int,
    initialSelStart: Int = -1,
    initialSelEnd: Int = -1,
) : TextEditor {
    // what we expect the field to look like after our own edits; known == false until the field told us
    private var known = initialSelStart >= 0 && initialSelEnd >= 0
    private var selS = initialSelStart
    private var selE = initialSelEnd
    private var compS = -1
    private var compE = -1

    override fun beginBatchEdit() { ic.beginBatchEdit() }
    override fun endBatchEdit() { ic.endBatchEdit() }
    override fun textBefore(n: Int): CharSequence = ic.getTextBeforeCursor(n, 0) ?: ""
    override fun textAfter(n: Int): CharSequence = ic.getTextAfterCursor(n, 0) ?: ""
    override fun hasSelection(): Boolean = !ic.getSelectedText(0).isNullOrEmpty()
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

    override fun sendForwardDelete() = sendKey(KeyEvent.KEYCODE_FORWARD_DEL)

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
        repeat(kotlin.math.abs(delta)) {
            val now = System.currentTimeMillis()
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0, meta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0, meta))
        }
    }

    override fun moveCursorBy(units: Int): Boolean {
        if (!known || selS != selE) return false
        val to = (selS + units).coerceAtLeast(0)
        if (!ic.setSelection(to, to)) return false
        selS = to
        selE = to
        compS = -1
        compE = -1
        return true
    }

    override fun moveCursorLines(lines: Int) {
        known = false
        val key = if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
        repeat(kotlin.math.abs(lines)) { sendKey(key) }
    }

    private fun sendKey(code: Int) {
        val now = System.currentTimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }
}
