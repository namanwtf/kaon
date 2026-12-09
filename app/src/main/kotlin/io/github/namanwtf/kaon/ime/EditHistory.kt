package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gestures.Graphemes

/**
 * The undo and redo history of one field: a [TextEditor] that passes everything on to [inner] and writes down what each of
 * Kaon's own edits changed, so that [undo] and [redo] can take it back and put it again.
 *
 * What is written down is the net change of each batch of edits (each key, word, paste, pick or correction is one batch in
 * [InputLogic]): where it happened, the text it removed and the text it put there. Typing steps are joined into one entry per
 * word (a word and the space or punctuation after it), a run of backspaces into one entry, and anything bigger (a correction,
 * a picked or swiped word, a paste, a deleted word) is an entry of its own. A move of the caret ends the entry being typed.
 *
 * Asking the field little: the text removed by an edit is known from the composing word, from the text before the caret that
 * [InputLogic] read anyway, or (rarely: a backspace somewhere the keyboard has not read, a selection replaced) from one small
 * read; the few characters after an edit are read once where typing or deleting starts, then carried along the word or the
 * backspace run.
 *
 * The app may change the text too (a chat app empties its field after sending, autofill, an app's own undo, a browser's
 * address completion). Every undo and redo therefore first checks that the text where it acts is still exactly what it
 * expects (by selecting it and reading it back with a few characters before it and after it); if not, nothing changes (an
 * entry of several edits is put back as it was) and the history is forgotten, and so is anything the keyboard cannot tell
 * exactly. Typing over a selection the keyboard did not make forgets the history too, and what is typed there is written down
 * as new text only: one undo takes the new word away, but the selected text it replaced is never read, so it cannot come
 * back. Letters typed into the app's own completion of the word (a selection the app makes from where the keyboard's text
 * ended) are not written down at all.
 *
 * The history is held in memory only, for one field; it is never written anywhere. [EditingTools] makes one only where the
 * keyboard may learn from what is typed (not in a password, incognito or no-suggestions field) and only while Undo or Redo
 * can be reached; [recording] stops it at once when that changes. It is forgotten when the field submits (its action key)
 * or the app empties it, and with the editor.
 */
class EditHistory(inner: TextEditor, private val clock: () -> Long = System::currentTimeMillis) : TextEditor {
    /** The field. Replaced (with the history kept) when the same field comes back after the window was rebuilt (a fold). */
    var inner: TextEditor = inner
        private set

    /** Told whenever [canUndo] or [canRedo] may have changed. */
    var onChange: (() -> Unit)? = null

    /**
     * One change: at [at], [removed] was replaced by [inserted]. [context] is the text just before it, [after] the text just
     * after it (null when not known), both as they were once it was made; [epoch] is the connection it was made in (see
     * [reattach]).
     */
    private class Edit(var at: Int, var removed: String, var inserted: String, var context: String, var after: String? = null, val epoch: Int = 0)

    private enum class Kind { TYPING, DELETING, OTHER }

    /** The batch being recorded typed over a selection (a letter replacing selected text starts a word of its own). */
    private var overSelection = false

    private class Entry(val edits: ArrayList<Edit>, var kind: Kind, var lastAt: Long) {
        /** The characters it holds (removed and inserted text), kept up to date as it grows. */
        var chars: Int = edits.sumOf { it.removed.length + it.inserted.length }
    }

    /** The characters held by the undo entries, kept as they change (so that trimming costs nothing per key). */
    private var undoChars = 0

    private val undoStack = ArrayDeque<Entry>()
    private val redoStack = ArrayDeque<Entry>()

    /** The newest entry still taking typing steps; null once the caret moved or something else was done. */
    private var open: Entry? = null
    private val batch = ArrayList<Edit>()
    private var depth = 0
    private var replaying = false

    // where the selection and the composing region are, as this history follows them (independently of [inner]'s idea)
    private var known = false
    private var selS = -1
    private var selE = -1
    private var compS = -1
    private var compE = -1
    private var compText: String? = null
    private var selText: String? = null

    // the text just before selS, as last read or written
    private val cache = StringBuilder()
    private var cacheValid = false

    private val probe = IntArray(4)

    /**
     * A paste or cut the field does itself, waiting for the field to say where its caret landed ([pendingCut] tells which);
     * [pendingS] and [pendingE] are the selection before it (a field that did nothing, as when there was nothing to paste,
     * says nothing: it is then still there).
     */
    private var pendingPaste: Edit? = null
    private var pendingCut = false
    private var pendingS = -1
    private var pendingE = -1

    /** The selection is one the keyboard made (select word, select all, the trackpad, Select): typing over it is recorded. */
    private var ownSelection = false

    /**
     * Where the text the keyboard put in last ends (written down or not), or -1: a selection the app makes from exactly there
     * is its own completion of what is being typed (a search or web field's inline autocomplete).
     */
    private var insertEnd = -1
    private var selectAllPending = false

    /** Where the caret should be after a key delete of the keyboard's own, until the field next reports (-1: none). */
    private var keyDeleteAt = -1

    /** Track was lost inside the batch being made: nothing more of it is written down (it ends with the batch). */
    private var lostInBatch = false

    /** Bumped by [reattach]: edits made over another connection are checked more strictly. */
    private var epoch = 0

    /**
     * Whether edits are written down. Off (and everything forgotten) when undo cannot be reached any more or the field may no
     * longer keep what is typed (incognito switched on); everything is then passed on untouched.
     */
    var recording = true
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                flushBatch()
                clear()
            }
            known = false
            cacheValid = false
        }

    init {
        adoptInner()
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()
    fun canRedo(): Boolean = redoStack.isNotEmpty()

    /** Forgets everything (and tells [onChange]). */
    fun clear() {
        val had = undoStack.isNotEmpty() || redoStack.isNotEmpty()
        undoStack.clear()
        redoStack.clear()
        open = null
        batch.clear()
        overSelection = false
        pendingPaste = null
        pendingCut = false
        undoChars = 0
        keyDeleteAt = -1
        if (had) onChange?.invoke()
    }

    /**
     * The same field with a new editor: after the window was rebuilt (a fold; a new connection, whose position is learned
     * afresh), or, with [samePosition], over the same connection (a language switch), where everything followed so far holds.
     */
    fun reattach(editor: TextEditor, samePosition: Boolean = false) {
        flushBatch()
        inner = editor
        open = null
        if (samePosition) return
        epoch++
        insertEnd = -1
        known = false
        cacheValid = false
        compText = null
        selText = null
        pendingPaste = null
        pendingCut = false
        ownSelection = false
        selectAllPending = false
        keyDeleteAt = -1
        adoptInner()
    }

    /** The next typing step starts a new entry (the caret was moved, or the user did something else in between). */
    fun closeEntry() {
        open = null
    }

    // ---- undo and redo ----

    /** Takes back the newest entry. False, with nothing changed, when there is none or the text there is no longer what it left. */
    fun undo(): Boolean = replay(undoStack, redoStack, forward = false)

    /** Puts back the entry taken back last. False when there is none or the text there is no longer what the undo left. */
    fun redo(): Boolean = replay(redoStack, undoStack, forward = true)

    private fun replay(from: ArrayDeque<Entry>, to: ArrayDeque<Entry>, forward: Boolean): Boolean {
        // a paste or cut of the field's own that it has not reported yet is told first (it is the newest step)
        if (pendingPaste != null) region(reg)
        val entry = from.lastOrNull() ?: return false
        flushBatch()
        open = null
        if (!known) adoptInner()
        val restoreS = selS
        val restoreE = selE
        val restoreOwn = ownSelection
        replaying = true
        var ok = true
        var finished = false
        inner.beginBatchEdit()
        try {
            // a composing span in the field (the app's own, or one the keyboard was not told of) would take the text put in
            // instead of the selection checked: it is ended first (one call per undo, none per key)
            finishComposingText()
            val order = if (forward) entry.edits.indices else entry.edits.indices.reversed()
            var done = 0
            for (i in order) {
                val e = entry.edits[i]
                val expect = if (forward) e.removed else e.inserted
                val put = if (forward) e.inserted else e.removed
                if (!placeAndCheck(e, expect)) {
                    ok = false
                    break
                }
                commitText(put)
                done++
            }
            if (!ok) {
                // a later edit's check failed: the ones already made are taken back, newest first, so the text is as it was.
                // Each only where what it put is there as it was put (a field may have cut it short or changed it): else the
                // text is left as it is, never a character of the user's taken
                var asItWas = true
                for (i in order.take(done).reversed()) {
                    val e = entry.edits[i]
                    val expect = if (forward) e.removed else e.inserted
                    val put = if (forward) e.inserted else e.removed
                    if (!placedAsPut(e, put)) {
                        asItWas = false
                        break
                    }
                    commitText(expect)
                }
                // what a check or the roll back left selected must not stay selected (the next key would replace it): the
                // selection from before comes back where the text is as it was, else (or where none is known, or the field
                // ignored it) just the caret
                val leftEnd = if (selS < selE) selE else -1
                if (!asItWas) {
                    if (leftEnd >= 0) setSelection(leftEnd, leftEnd)
                } else if (restoreS >= 0 && restoreE >= 0) {
                    setSelection(restoreS, restoreE)
                    ownSelection = restoreOwn
                    if (leftEnd >= 0 && restoreS == restoreE && inner.hasSelection()) setSelection(leftEnd, leftEnd)
                } else if (leftEnd >= 0) {
                    setSelection(leftEnd, leftEnd)
                }
            }
            finished = true
        } finally {
            replaying = false
            try {
                inner.endBatchEdit()
            } finally {
                // a field that failed partway (an exception): what the history holds can no longer be trusted
                if (!finished) clear()
            }
        }
        if (!ok) {
            clear()
            return false
        }
        from.removeLast()
        to.addLast(entry)
        undoChars += if (forward) entry.chars else -entry.chars
        onChange?.invoke()
        return true
    }

    /**
     * Selects what [e] put ([put], from [Edit.at]) to take it back, and checks it is there exactly: the selected text is
     * [put] (or, for nothing put, the caret is where it was put), with the edit's context before it and what followed it
     * after it (a put cut short may still read as [put] with the user's text after it; a deletion the field refused leaves
     * the text it kept after the caret).
     */
    private fun placedAsPut(e: Edit, put: String): Boolean {
        val at = e.at
        if (at < 0 || !setSelection(at, at + put.length)) return false
        if (put.isNotEmpty()) {
            if (inner.selectedText()?.toString() != put) return false
        } else if (e.context.isEmpty() && at > 0) {
            return false
        }
        val after = e.after
        if (after != null && inner.textAfter(CONTEXT).toString() != after) return false
        return e.context.isEmpty() || inner.textBefore(e.context.length).toString() == e.context
    }

    /**
     * Selects [Edit.at] until the end of [expect] and checks it is [expect] with the edit's context before it and, when known,
     * what followed it after it: an app may have put text there itself (a browser's address completion, which would otherwise
     * be doubled, or taken from the wrong place).
     */
    private fun placeAndCheck(e: Edit, expect: String): Boolean {
        val at = e.at
        val context = e.context
        if (at < 0 || !setSelection(at, at + expect.length)) return false
        // what follows must still be what followed the edit (an app's own text there: a completion it added, or accepted)
        val after = e.after
        if (after != null && inner.textAfter(CONTEXT).toString() != after) return false
        // the start of an empty field looks like the start of any other: only trusted over the same connection
        if (expect.isEmpty() && at == 0 && context.isEmpty() && after.isNullOrEmpty() && e.epoch != epoch) return false
        if (expect.isNotEmpty()) {
            val got = inner.selectedText() ?: return false
            if (got.toString() != expect) return false
            selText = expect
        }
        if (context.isNotEmpty()) {
            val got = inner.textBefore(context.length)
            if (got.toString() != context) return false
            cache.setLength(0)
            cache.append(got)
            cacheValid = true
        } else if (at > 0 && expect.isEmpty()) {
            // a deletion is put back only where the text before it is known to be the same
            return false
        }
        return true
    }

    // ---- recording ----

    private fun adoptInner() {
        if (inner.expectedSelection(probe)) {
            known = probe[0] >= 0 && probe[1] >= 0
            selS = minOf(probe[0], probe[1])
            selE = maxOf(probe[0], probe[1])
            compS = probe[2]
            compE = probe[3]
        } else {
            known = false
        }
        cacheValid = false
        compText = null
        selText = null
    }

    /** Where the next replacement acts: the composing region, else the selection. False when that is not known. */
    private fun region(out: IntArray): Boolean {
        keyDeleteAt = -1
        pendingPaste?.let { p ->
            // an edit before the field said what its paste or cut did: the field is asked where its selection is now
            val caret = inner.caretPosition()
            when {
                caret >= 0 -> resolvePending(p, caret, caret, -1, -1)
                pendingS < pendingE && inner.selectedText()?.toString() == p.removed -> resolvePending(p, pendingS, pendingE, -1, -1)
                else -> {
                    pendingPaste = null
                    lost()
                }
            }
            if (!known) return false
        }
        if (!known) adoptInner()
        if (!known) return false
        if (compS in 0..compE) {
            out[0] = compS
            out[1] = compE
        } else {
            out[0] = selS
            out[1] = selE
        }
        return true
    }

    private val reg = IntArray(2)

    /** The text in [a]..[b] (as it is now), or null when it is not known without asking and [mayRead] is false. */
    private fun textOf(a: Int, b: Int): String? {
        if (a == b) return ""
        if (compS == a && compE == b) compText?.let { return it }
        if (selS == a && selE == b && selS < selE) {
            selText?.let { return it }
            // a selection bigger than the history may hold is not read at all (the history is forgotten instead)
            if (b - a > MAX_CHARS) return null
            val t = inner.selectedText()?.toString() ?: return null
            if (t.length != b - a) return null
            selText = t
            return t
        }
        if (cacheValid && b <= selS) {
            val cs = selS - cache.length
            if (a >= cs) return cache.substring(a - cs, b - cs)
        }
        if (b == selS) {
            val t = inner.textBefore(b - a).toString()
            fillCache(t)
            if (t.length == b - a) return t
        }
        return null
    }

    private fun fillCache(t: CharSequence) {
        if (!known) return
        if (cacheValid && cache.length >= t.length) return
        cache.setLength(0)
        cache.append(t)
        cacheValid = true
    }

    private fun contextBefore(at: Int): String {
        if (!cacheValid || at > selS) return ""
        val cs = selS - cache.length
        val from = maxOf(cs, at - CONTEXT)
        if (from > at) return ""
        return cache.substring(from - cs, at - cs)
    }

    /** The text [a]..[b] is replaced by [text] and the caret ends after it; [composing] makes it the composing region. */
    private fun replaced(a: Int, b: Int, text: CharSequence, composing: Boolean) {
        val t = text.toString()
        // the text before the caret: what is still known of it, then the new text
        if (cacheValid) {
            val cs = selS - cache.length
            if (a in cs..selS) cache.setLength(a - cs) else cache.setLength(0)
        } else {
            cache.setLength(0)
        }
        cache.append(t)
        if (cache.length > CACHE_MAX) cache.delete(0, cache.length - CACHE_MAX)
        cacheValid = true
        selS = a + t.length
        selE = selS
        selText = null
        ownSelection = false
        if (composing && t.isNotEmpty()) {
            compS = a
            compE = selS
            compText = t
        } else {
            compS = -1
            compE = -1
            compText = null
        }
    }

    private fun record(at: Int, removed: String, inserted: String, context: String, knownAfter: String? = null) {
        if (replaying || removed == inserted || !recording || lostInBatch) return
        // an edit is undone or redone only where the text after it is still what followed it (an app may put text there,
        // a completion it may accept). That text is read once, now, or taken from the edit just before when this one ends
        // where that one ends: typing on at the end of a word, or a backspace run, changes nothing after it ([knownAfter]:
        // already read by the caller)
        val after = knownAfter ?: afterOfRun(at + removed.length) ?: inner.textAfter(CONTEXT).toString()
        val e = Edit(at, removed, inserted, context, after, epoch)
        val last = batch.lastOrNull()
        if (last == null || !merge(last, e)) batch += e
        if (depth == 0) flushBatch()
    }

    /**
     * What follows [end] when the edit recorded last (in this batch, or the entry still being typed) ends there too, so that a
     * word or a held backspace reads it once: null when it does not (then it is read). It is what was read then: an app that
     * changes the text after the caret without moving the caret is not seen here, and the undo is then refused by its check
     * (safe, not wrong); a report of a change from the field ends the entry ([syncSelection]), so the next edit reads again.
     */
    private fun afterOfRun(end: Int): String? {
        val last = batch.lastOrNull() ?: open?.takeIf { it === undoStack.lastOrNull() && clock() - it.lastAt <= PAUSE_MS }?.edits?.last()
        return last?.takeIf { it.at + it.inserted.length == end && it.epoch == epoch }?.after
    }

    /** Lost track of the text (an edit whose effect cannot be told): what was written down can no longer be trusted. */
    private fun lost() {
        if (replaying) return
        if (depth > 0) lostInBatch = true
        known = false
        cacheValid = false
        clear()
    }

    private fun flushBatch() {
        val typedOver = overSelection
        overSelection = false
        if (batch.isEmpty()) return
        val edits = ArrayList<Edit>(batch.size)
        for (e in batch) if (normalise(e)) edits += e
        batch.clear()
        if (edits.isEmpty()) return
        val now = clock()
        val hadRedo = redoStack.isNotEmpty()
        redoStack.clear()
        if (undoStack.isEmpty()) undoChars = 0
        val wasEmpty = undoStack.isEmpty()
        val e = edits.singleOrNull()
        val o = open?.takeIf { it === undoStack.lastOrNull() && now - it.lastAt <= PAUSE_MS }
        val kind = when {
            e == null -> Kind.OTHER
            e.removed.isEmpty() && Graphemes.count(e.inserted) <= TYPING_STEP -> Kind.TYPING
            // a letter typed over a selection: the word typed from there is one step with what it replaced (the letter may be
            // gone from the edit when the selection began with it: "hi" typed over with "h" is "i" deleted after the "h")
            typedOver && Graphemes.count(e.inserted) <= TYPING_STEP -> Kind.TYPING
            e.inserted.isEmpty() && Graphemes.count(e.removed) <= 1 -> Kind.DELETING
            else -> Kind.OTHER
        }
        if (e != null && o != null && joins(o, e, kind)) {
            val last = o.edits.last()
            val before = last.removed.length + last.inserted.length
            merge(last, e)
            val kept = normalise(last)
            val now2 = if (kept) last.removed.length + last.inserted.length else 0
            o.chars += now2 - before
            undoChars += now2 - before
            if (!kept) {
                o.edits.removeAt(o.edits.size - 1)
                if (o.edits.isEmpty()) {
                    undoStack.removeLast()
                    open = null
                }
            }
            o.lastAt = now
        } else {
            val entry = Entry(edits, kind, now)
            undoStack.addLast(entry)
            undoChars += entry.chars
            open = if (kind == Kind.OTHER) null else entry
        }
        trim()
        if (hadRedo || wasEmpty != undoStack.isEmpty()) onChange?.invoke()
    }

    private fun joins(o: Entry, e: Edit, kind: Kind): Boolean {
        val last = o.edits.last()
        val end = last.at + last.inserted.length
        return when (kind) {
            Kind.TYPING -> {
                o.kind == Kind.TYPING && e.at == end && e.removed.isEmpty() &&
                    // a new word after a space starts a new entry
                    !(last.inserted.isNotEmpty() && last.inserted.last().isWhitespace() && e.inserted.first().isLetterOrDigit())
            }
            Kind.DELETING -> when (o.kind) {
                // a typo taken back while typing is part of the typing
                Kind.TYPING -> e.at + e.removed.length == end && e.at >= last.at
                Kind.DELETING -> e.at + e.removed.length == last.at && last.inserted.isEmpty()
                Kind.OTHER -> false
            }
            Kind.OTHER -> false
        }
    }

    private fun trim() {
        // a single entry bigger than the whole allowance goes too
        while (undoStack.size > MAX_ENTRIES || undoChars > MAX_CHARS) {
            val gone = undoStack.removeFirst()
            undoChars -= gone.chars
            if (gone === open) open = null
        }
        if (undoStack.isEmpty()) undoChars = 0
    }

    // ---- TextEditor ----

    override fun beginBatchEdit() {
        depth++
        inner.beginBatchEdit()
    }

    override fun endBatchEdit() {
        inner.endBatchEdit()
        if (depth > 0) depth--
        if (depth == 0) {
            flushBatch()
            lostInBatch = false
        }
    }

    override fun textBefore(n: Int): CharSequence {
        val t = inner.textBefore(n)
        if (known && !replaying && recording) fillCache(t)
        return t
    }

    override fun textAfter(n: Int): CharSequence = inner.textAfter(n)
    override fun hasSelection(): Boolean = inner.hasSelection()

    override fun selectedText(): CharSequence? {
        val t = inner.selectedText()
        if (known && selS < selE && t != null && t.length == selE - selS) selText = t.toString()
        return t
    }

    override fun commitText(text: CharSequence) {
        if (!recording) return inner.commitText(text)
        if (foreignSelection()) return typedOverForeign(text, composing = false)
        if (!region(reg)) {
            inner.commitText(text)
            lost()
            return
        }
        // (after [region], which resolves a pending cut or paste: what is selected now is known)
        if (known && compS < 0 && selS != selE) overSelection = true
        val (a, b) = reg[0] to reg[1]
        val removed = textOf(a, b)
        val context = contextBefore(a)
        inner.commitText(text)
        insertEnd = a + text.length
        if (removed == null) return lostAfter(a, text, false)
        replaced(a, b, text, composing = false)
        record(a, removed, text.toString(), context)
    }

    override fun setComposingText(text: CharSequence) {
        if (!recording) return inner.setComposingText(text)
        if (foreignSelection()) return typedOverForeign(text, composing = true)
        if (!region(reg)) {
            inner.setComposingText(text)
            lost()
            return
        }
        // (after [region], which resolves a pending cut or paste: what is selected now is known)
        if (known && compS < 0 && selS != selE) overSelection = true
        val (a, b) = reg[0] to reg[1]
        val removed = textOf(a, b)
        val context = contextBefore(a)
        inner.setComposingText(text)
        insertEnd = a + text.length
        if (removed == null) return lostAfter(a, text, true)
        replaced(a, b, text, composing = true)
        record(a, removed, text.toString(), context)
    }

    /**
     * Text is selected that the keyboard did not select (the app did, or the user in the app): what it replaces is not written
     * down. An app may select text it put in itself (a browser's address completion), which would come back doubled.
     */
    private fun foreignSelection(): Boolean = pendingPaste == null && known && compS < 0 && selS != selE && !ownSelection && !replaying

    /**
     * [text] typed over a selection the keyboard did not make ([foreignSelection]): the history is forgotten, and the edit is
     * written down as [text] put in where the selection began, with nothing removed (the selected text was never read). The
     * word typed on from there joins it, so one undo takes the whole new word away and never leaves its first letter. Over the
     * app's own completion of the word being typed (a selection from where the keyboard's last text ended), nothing is written
     * down at all, as before: the history is forgotten and Undo stays greyed until the next word is typed.
     */
    private fun typedOverForeign(text: CharSequence, composing: Boolean) {
        val a = selS
        val completion = a == insertEnd
        if (composing) inner.setComposingText(text) else inner.commitText(text)
        insertEnd = a + text.length
        lost()
        // the app's completion of what is being typed (selected from where the last letter ended): each letter lands on a new
        // one, which the field may also accept when the selection moves, so nothing typed into it is written down
        if (completion) return
        // the field replaced the selection with the text: where the caret is now is known, only the old text is not
        lostInBatch = false
        known = true
        replaced(a, a, text, composing)
        // the text before it, so that a redo can check where it puts the word again (one small read, on this rare path only)
        val t = inner.textBefore(CONTEXT + text.length)
        if (t.endsWith(text)) {
            cache.setLength(0)
            cache.append(t)
            cacheValid = true
        }
        record(a, "", text.toString(), contextBefore(a))
    }

    /** An edit whose removed text could not be told: the position is still followed, the history is forgotten. */
    private fun lostAfter(a: Int, text: CharSequence, composing: Boolean) {
        cacheValid = false
        replaced(a, a, text, composing)
        cacheValid = false
        if (!replaying) {
            if (depth > 0) lostInBatch = true
            clear()
        }
    }

    override fun finishComposingText() {
        inner.finishComposingText()
        compS = -1
        compE = -1
        compText = null
    }

    override fun deleteSurroundingText(before: Int, after: Int) {
        if (!recording) return inner.deleteSurroundingText(before, after)
        insertEnd = -1
        if (!region(reg) || compS >= 0) {
            inner.deleteSurroundingText(before, after)
            lost()
            return
        }
        val tail = if (after > 0) inner.textAfter(after).toString() else ""
        val head = if (before > 0) textOf(selS - minOf(before, selS), selS) else ""
        val at = selS - (head?.length ?: 0)
        val context = contextBefore(at)
        // the field keeps its selection between the two: the text after the tail and the selected text are what the two
        // edits are checked against (read only when there is a selection or a tail; otherwise as for any deletion)
        // (only a selection known already or short enough to be worth one read: the edits around a long one are not put back)
        val selected = if (selE - selS <= SELECTION_READ || (selText != null && selE - selS == selText?.length)) textOf(selS, selE) else null
        val tailContext = if (selected != null) (contextBefore(selS) + selected).takeLast(CONTEXT) else ""
        inner.deleteSurroundingText(before, after)
        if (head == null) {
            lost()
            return
        }
        val follows = if (selected != null && (tail.isNotEmpty() || selS < selE)) inner.textAfter(CONTEXT).toString() else null
        if (tail.isNotEmpty()) record(selE, tail, "", tailContext, follows)
        if (cacheValid) cache.setLength(maxOf(0, cache.length - head.length))
        val width = selE - selS
        selS = at
        selE = at + width
        val headAfter = if (width > 0) follows?.let { (selected + it).take(CONTEXT) } else follows
        if (head.isEmpty()) return
        // around a selection not read, what follows the head is not known (what the field would tell is after the selection)
        if (width > 0 && headAfter == null) return lost()
        record(at, head, "", context, headAfter)
    }

    override fun sendBackspace() = keyDelete(forward = false)
    override fun sendForwardDelete() = keyDelete(forward = true)

    private fun keyDelete(forward: Boolean) {
        if (!recording) return if (forward) inner.sendForwardDelete() else inner.sendBackspace()
        insertEnd = -1
        if (!region(reg) || compS >= 0) {
            if (forward) inner.sendForwardDelete() else inner.sendBackspace()
            lost()
            return
        }
        if (selS < selE) {
            val removed = textOf(selS, selE)
            val at = selS
            val context = contextBefore(at)
            if (forward) inner.sendForwardDelete() else inner.sendBackspace()
            if (removed == null) return lostAfter(at, "", false)
            replaced(at, selE, "", false)
            record(at, removed, "", context)
            return
        }
        if (forward) {
            val after = inner.textAfter(GRAPHEME_LOOKAHEAD)
            inner.sendForwardDelete()
            if (after.isEmpty()) return
            val n = Graphemes.nextBoundary(after, 0)
            val removed = after.substring(0, n)
            val context = contextBefore(selS)
            // what follows it now is in what was read, when that went far enough (or to the end of the text)
            val rest = after.substring(n)
            val follows = if (rest.length >= CONTEXT || after.length < GRAPHEME_LOOKAHEAD) rest.take(CONTEXT) else null
            record(selS, removed, "", context, follows)
            selText = null
            return
        }
        if (selS == 0) {
            inner.sendBackspace()
            return
        }
        if (!cacheValid || cache.length < GRAPHEME_LOOKAHEAD.coerceAtMost(selS)) {
            val t = inner.textBefore(GRAPHEME_LOOKAHEAD)
            if (!cacheValid || cache.length < t.length) {
                cache.setLength(0)
                cache.append(t)
                cacheValid = true
            }
        }
        inner.sendBackspace()
        if (cache.isEmpty()) return lostAfter(selS, "", false)
        // what the field takes away: one code point (a vowel sign, an accent), a whole emoji (see [backspaceLength])
        val n = backspaceLength(cache)
        val removed = cache.substring(cache.length - n)
        val at = selS - n
        val context = contextBefore(at)
        replaced(at, selS, "", false)
        record(at, removed, "", context)
        keyDeleteAt = at
    }

    override fun sendEnter() {
        if (!recording) return inner.sendEnter()
        if (!region(reg) || compS >= 0) {
            inner.sendEnter()
            lost()
            return
        }
        val a = selS
        val removed = textOf(selS, selE)
        val context = contextBefore(a)
        inner.sendEnter()
        insertEnd = a + 1
        if (removed == null) return lostAfter(a, "\n", false)
        replaced(a, selE, "\n", false)
        record(a, removed, "\n", context)
    }

    override fun performEditorAction(actionId: Int): Boolean {
        // the field submits (send, search, go): what was typed in it is done with
        flushBatch()
        clear()
        known = false
        cacheValid = false
        return inner.performEditorAction(actionId)
    }

    override fun capsMode(): Int = inner.capsMode()

    override fun moveCursor(delta: Int, extend: Boolean) {
        inner.moveCursor(delta, extend)
        moved(unknown = true)
    }

    override fun moveCursorBy(units: Int): Boolean {
        val ok = inner.moveCursorBy(units)
        if (ok) {
            moved(unknown = false)
            adoptInner()
        }
        return ok
    }

    override fun moveToLineEdge(end: Boolean): Boolean {
        val ok = inner.moveToLineEdge(end)
        moved(unknown = true)
        return ok
    }

    override fun moveCursorLines(lines: Int) {
        inner.moveCursorLines(lines)
        moved(unknown = true)
    }

    override fun setComposingRegionBefore(expected: CharSequence): Boolean {
        val ok = inner.setComposingRegionBefore(expected)
        if (ok && inner.expectedSelection(probe)) {
            val same = known && probe[0] == selS && probe[1] == selE
            known = true
            selS = probe[0]
            selE = probe[1]
            compS = probe[2]
            compE = probe[3]
            compText = expected.toString().takeIf { compE - compS == expected.length }
            if (!same) {
                cacheValid = false
                open = null
            }
        }
        return ok
    }

    /**
     * The field's own state, as the editor below expects it; not while a paste of the field's own is waiting to be told
     * (the field's next selection report is then read as the field's, which is what tells the history what was pasted).
     */
    override fun expectedSelection(out: IntArray): Boolean = pendingPaste == null && inner.expectedSelection(out)

    override fun syncSelection(selStart: Int, selEnd: Int, compStart: Int, compEnd: Int) {
        inner.syncSelection(selStart, selEnd, compStart, compEnd)
        if (!recording) return
        val s = minOf(selStart, selEnd)
        val e = maxOf(selStart, selEnd)
        pendingPaste?.let { p ->
            resolvePending(p, s, e, compStart, compEnd)
            return
        }
        // only a selection the field makes from where the keyboard's text ended, before anything else, is its completion
        if (s != insertEnd) insertEnd = -1
        val deletedTo = keyDeleteAt
        keyDeleteAt = -1
        if (selectAllPending) {
            selectAllPending = false
            ownSelection = s != e
        } else if (!(known && s == selS && e == selE)) {
            ownSelection = false
        }
        if (known && s == selS && e == selE && compStart == compS && compEnd == compE) return
        // a key delete that took away more or less than written down (a field with its own rule for what a backspace takes):
        // the caret is a few characters off from where the history put it
        val offByAFew = deletedTo >= 0 && known && selS == deletedTo && s == e && s != deletedTo &&
            kotlin.math.abs(s - deletedTo) <= GRAPHEME_LOOKAHEAD
        val wasAt = if (known) selS else -1
        // the field moved the caret or changed the text: the entry being typed ends here
        flushBatch()
        open = null
        known = selStart >= 0 && selEnd >= 0
        selS = s
        selE = e
        compS = compStart
        compE = compEnd
        compText = null
        selText = null
        cacheValid = false
        if (offByAFew) return lost()
        // the app emptied the field itself (a chat's Send button): what was typed there is done with
        if (known && s == 0 && e == 0 && wasAt > 0 && inner.textAfter(1).isEmpty()) clear()
    }

    /** What the field's own paste or cut did, now that its selection is [s]..[e]. */
    private fun resolvePending(p: Edit, s: Int, e: Int, cs: Int, ce: Int) {
        pendingPaste = null
        val cut = pendingCut
        pendingCut = false
        known = s >= 0 && e >= 0
        selS = s
        selE = e
        compS = cs
        compE = ce
        compText = null
        selText = null
        cacheValid = false
        if (!known) return lost()
        // the field did nothing (nothing to paste, a cut it refused): the selection is where it was
        if (s == pendingS && e == pendingE) {
            ownSelection = ownSelection && s != e
            return
        }
        ownSelection = false
        if (cut) {
            // the field's cut leaves the caret where the selection began, the selection gone
            if (s == e && s == p.at) {
                record(p.at, p.removed, "", p.context)
                stepOfItsOwn()
            } else {
                lost()
            }
            return
        }
        // the field's paste ended with the caret after what it put in: that is the text from the paste's start to here
        val n = s - p.at
        if (s == e && n in 0..MAX_PASTE_READ) {
            val t = if (n == 0) "" else inner.textBefore(n).toString()
            if (t.length == n) {
                fillCache(t)
                record(p.at, p.removed, t, p.context)
                stepOfItsOwn()
                return
            }
        }
        lost()
    }

    /** What was just written down is an entry of its own (a paste or cut told while the next edit is being made). */
    private fun stepOfItsOwn() {
        flushBatch()
        open = null
    }

    override fun caretPosition(): Int {
        val p = inner.caretPosition()
        if (!known) adoptInner()
        return p
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        val ok = inner.setSelection(start, end)
        if (ok && recording) {
            // a selection of the keyboard's own: typing over it is written down
            ownSelection = start != end
            if (!(known && selS == minOf(start, end) && selE == maxOf(start, end) && compS < 0)) {
                moved(unknown = false)
                known = true
                selS = minOf(start, end)
                selE = maxOf(start, end)
            }
            compS = -1
            compE = -1
            compText = null
        }
        return ok
    }

    override fun confirmSelection(start: Int, end: Int): Boolean = inner.confirmSelection(start, end)

    override fun selectionAction(action: Int): Boolean {
        if (!recording) return inner.selectionAction(action)
        val cut = action == TextEditor.ACTION_CUT
        if ((action == TextEditor.ACTION_PASTE || cut) && !replaying && region(reg) && compS < 0) {
            // nothing selected: nothing to cut
            if (cut && selS == selE) return inner.selectionAction(action)
            // the field pastes or cuts itself (so the app's own rules apply: a field may refuse to copy, and then does not cut):
            // what it did is read from where its caret lands (see [resolvePending]), when it says so or before the next edit
            val at = selS
            pendingS = selS
            pendingE = selE
            val removed = textOf(selS, selE)
            val context = contextBefore(at)
            val ok = inner.selectionAction(action)
            if (ok) {
                flushBatch()
                open = null
                if (removed == null) {
                    lost()
                } else {
                    pendingPaste = Edit(at, removed, "", context, null, epoch)
                    pendingCut = cut
                }
                known = false
                cacheValid = false
                selText = null
            }
            return ok
        }
        val ok = inner.selectionAction(action)
        if (ok) {
            if (cut || action == TextEditor.ACTION_PASTE) {
                // the field changes its text itself, out of sight: what was written down no longer lines up
                lost()
            } else if (action == TextEditor.ACTION_SELECT_ALL) {
                moved(unknown = true)
                // the field's next report is the selection the keyboard asked for
                selectAllPending = true
            }
        }
        return ok
    }

    private fun moved(unknown: Boolean) {
        insertEnd = -1
        if (!replaying) {
            flushBatch()
            open = null
        }
        cacheValid = false
        selText = null
        compText = null
        if (unknown) known = false
    }

    /** True when an edit merged into [a] (which then holds both); false when they are not next to each other. */
    private fun merge(a: Edit, b: Edit): Boolean {
        val aEnd = a.at + a.inserted.length
        val bEnd = b.at + b.removed.length
        if (b.at > aEnd || bEnd < a.at) return false
        val pre = if (b.at < a.at) b.removed.substring(0, a.at - b.at) else ""
        val post = if (bEnd > aEnd) b.removed.substring(aEnd - b.at) else ""
        val keepLeft = if (b.at > a.at) a.inserted.substring(0, b.at - a.at) else ""
        val keepRight = if (bEnd < aEnd) a.inserted.substring(bEnd - a.at) else ""
        if (b.at < a.at) a.context = b.context
        // what follows the joined change: what followed [b] when it reaches as far as [a]'s end (it was read later), else [a]'s
        if (bEnd > aEnd || (bEnd == aEnd && b.after != null)) a.after = b.after
        a.removed = pre + a.removed + post
        a.inserted = keepLeft + b.inserted + keepRight
        a.at = minOf(a.at, b.at)
        return true
    }

    /** Drops what an edit removed and put back unchanged at its two ends; false when nothing is left of it. */
    private fun normalise(e: Edit): Boolean {
        val r = e.removed
        val i = e.inserted
        var p = 0
        val max = minOf(r.length, i.length)
        while (p < max && r[p] == i[p]) p++
        // never split a surrogate pair
        if (p > 0 && Character.isHighSurrogate(r[p - 1])) p--
        var s = 0
        while (s < max - p && r[r.length - 1 - s] == i[i.length - 1 - s]) s++
        if (s > 0 && Character.isLowSurrogate(r[r.length - s])) s--
        if (p > 0) {
            e.context = (e.context + r.substring(0, p)).takeLast(CONTEXT)
            e.at += p
        }
        if (s > 0) e.after = e.after?.let { (r.substring(r.length - s) + it).take(CONTEXT) }
        e.removed = r.substring(p, r.length - s)
        e.inserted = i.substring(p, i.length - s)
        return e.removed.isNotEmpty() || e.inserted.isNotEmpty()
    }

    companion object {
        /** Entries kept; older ones are dropped. */
        const val MAX_ENTRIES = 100

        /** Characters kept over all entries (removed and inserted text); the oldest entries go first. */
        const val MAX_CHARS = 20_000

        /** The longest selection read to check the text deleted around it ([deleteSurroundingText]). */
        private const val SELECTION_READ = 64

        /** A typing step adds at most this many characters (more is a word put in at once: an entry of its own). */
        private const val TYPING_STEP = 2

        /** Typing after a pause this long starts a new entry. */
        const val PAUSE_MS = 4_000L

        /** Characters before an edit checked before it is taken back or put again. */
        private const val CONTEXT = 8
        private const val CACHE_MAX = 512
        private const val GRAPHEME_LOOKAHEAD = 16

        /** A paste longer than this is not read back (and the history is forgotten). */
        private const val MAX_PASTE_READ = 4_000

        private const val VS15 = 0xFE0E
        private const val VS16 = 0xFE0F

        /**
         * How many characters at the end of [before] a backspace takes away, by Android's own rule for its text fields
         * (`BaseKeyListener`): one code point (so a Devanagari vowel sign, an Arabic or Hebrew mark, an accent goes alone),
         * except a CR LF pair, and an emoji with what belongs to it (a skin tone, a variation selector, a keycap, a ZWJ
         * sequence, a flag), which go whole. A field with a rule of its own is caught when it reports its caret.
         */
        internal fun backspaceLength(before: CharSequence): Int {
            val n = before.length
            if (n == 0) return 0
            val c = Character.codePointBefore(before, n)
            val k = Character.charCount(c)
            if (c == '\n'.code) return if (n >= 2 && before[n - 2] == '\r') 2 else 1
            val variation = c in 0xFE00..0xFE0F || c in 0xE0100..0xE01EF
            val prev = if (n > k) Character.codePointBefore(before, n - k) else -1
            val emoji = Graphemes.isEmojiBase(c) || Graphemes.isSkinTone(c) || c == 0x20E3 || c in 0xE0020..0xE007F ||
                ((c == VS15 || c == VS16) && prev >= 0 && (Graphemes.isEmojiBase(prev) || prev in '0'.code..'9'.code ||
                    prev == '#'.code || prev == '*'.code))
            if (emoji) return n - Graphemes.prevBoundary(before, n)
            // a variation selector goes with the character it varies
            if (variation && prev >= 0 && !Graphemes.isExtend(prev)) return k + Character.charCount(prev)
            return k
        }
    }
}
