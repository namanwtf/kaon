package io.github.namanwtf.kaon.ime

import android.text.TextUtils
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.LayerKind

/** What automatic capitalisation wants the shift key to be. */
enum class AutoShift { NONE, ONCE, LOCK }

/**
 * The typing brain: turns key presses into edits of the text field. No Android classes beyond constants, so all of it is
 * unit tested with a fake [TextEditor].
 *
 *  - letters build an underlined composing word, suggestions come from the [SuggestionProvider]
 *  - space / punctuation finish the word, applying the auto-correction if there is one (backspace right after undoes it)
 *  - picking a suggestion commits it plus a space; punctuation typed right after that space replaces it
 *  - two spaces in a row type ". "
 *  - sentence starts ask the keyboard for a capital via [Listener.onAutoShift]
 *  - nothing is ever shown to the provider's learning hooks in incognito fields
 */
class InputLogic(
    private val provider: SuggestionProvider,
    private val listener: Listener,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    interface Listener {
        /** New strip contents (empty list clears it). */
        fun onSuggestions(candidates: List<Candidate>)

        /** Automatic capitalisation advice after the text changed. */
        fun onAutoShift(shift: AutoShift)
    }

    class Config {
        var autoCapitalise = true
        var autoCorrect = true
        var suggestions = true
        var doubleSpacePeriod = true
        var smartPunctuation = true
        var incognitoForce = false
    }

    val config = Config()
    var languageId: String = "en_qwerty"
    var locale: String = "en-US"

    private var editor: TextEditor? = null
    private var profile: InputProfile = InputProfile.NONE

    private val composing = StringBuilder()
    private var candidates: List<Candidate> = emptyList()

    /** The last word the user auto-corrected, while backspace can still undo it. */
    private class AutoCorrection(val typed: String, val corrected: String, val separator: String)
    private var lastAutoCorrect: AutoCorrection? = null

    /** The last word committed by a swipe (with its trailing space), while backspace can still remove it and the strip can swap it. */
    private class SwipeCommit(val word: String)
    private var lastSwipe: SwipeCommit? = null

    /** A word whose auto-correction was undone: it is not auto-corrected again while it stays the composing word. */
    private var rejectedWord: String? = null

    /** The character before the cursor is a space this logic inserted after a picked suggestion. */
    private var spaceAutoInserted = false

    /** Punctuation typed right after an auto space; the next word gets its space back. Holds that punctuation char. */
    private var pendingSpaceAfter: Char? = null

    private var lastSpaceAt = NEVER

    /**
     * The last few states (selection start/end, composing start/end) the field should have been in after our own edits,
     * newest first, so that [onSelectionUpdate] can tell the echo of our edits (the newest state, or an older one whose
     * update arrives late) from the user or the app moving the cursor. [supersededAt] is when each state stopped being the newest.
     */
    private val states = IntArray(STATE_HISTORY * 4)
    private val supersededAt = LongArray(STATE_HISTORY)
    private val stateBase = BooleanArray(STATE_HISTORY)
    private var stateCount = 0
    private val probe = IntArray(4)

    /** The words before the composing word, computed when the word starts and reused while it grows (saves a binder call per key). */
    private var previousWordsCache: List<String>? = null

    val isComposing: Boolean get() = composing.isNotEmpty()
    val composingText: String get() = composing.toString()
    val currentCandidates: List<Candidate> get() = candidates
    val incognito: Boolean get() = profile.incognito || config.incognitoForce

    private val smartText: Boolean get() = profile.layer == LayerKind.LETTERS && profile.variant == FieldVariant.TEXT

    // ---- field lifecycle ----

    fun startInput(editor: TextEditor?, profile: InputProfile) {
        this.editor?.finishComposingText()
        this.editor = editor
        this.profile = profile
        resetTransientState()
        if (editor?.expectedSelection(probe) == true) pushState(probe[0], probe[1], probe[2], probe[3], base = true)
        refreshSuggestions()
        updateAutoShift()
    }

    fun finishInput() {
        editor?.takeIf { composing.isNotEmpty() }?.finishComposingText()
        editor = null
        resetTransientState()
        publish(emptyList())
    }

    /** Re-evaluates strip and capitalisation, e.g. after a setting changed. */
    fun refresh() {
        refreshSuggestions()
        updateAutoShift()
    }

    private fun resetTransientState() {
        composing.setLength(0)
        candidates = emptyList()
        lastAutoCorrect = null
        lastSwipe = null
        rejectedWord = null
        spaceAutoInserted = false
        pendingSpaceAfter = null
        lastSpaceAt = NEVER
        previousWordsCache = null
        stateCount = 0
    }

    // ---- key input ----

    /** A character key or popup choice. [text] is already cased. */
    fun onText(text: String) {
        val ed = editor ?: return
        if (text.isEmpty()) return
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            val inWord = composing.isNotEmpty()
            if (profile.composing && TextUtil.isWordText(text, inWord)) {
                typeWordChar(ed, text)
            } else if (!profile.composing && TextUtil.isWordText(text, false)) {
                restorePendingSpace(ed, text)
                ed.commitText(text)
                clearFlagsAfterPlainCommit()
            } else {
                typeSeparator(ed, text)
            }
        }
        afterEdit()
    }

    private fun typeWordChar(ed: TextEditor, text: String) {
        if (composing.isEmpty()) {
            restorePendingSpace(ed, text)
            if (ed.hasSelection()) ed.commitText("") // typing over a selection replaces it
        }
        spaceAutoInserted = false
        lastSpaceAt = NEVER
        composing.append(text)
        ed.setComposingText(composing)
    }

    /** Anything that ends a word: punctuation, symbols, digits typed outside a word, multi-character keys. */
    private fun typeSeparator(ed: TextEditor, text: String) {
        var smartClosed = false
        if (composing.isNotEmpty()) {
            finishWord(ed, text, allowCorrection = isCorrectionTrigger(text))
        } else {
            val closes = text.length == 1 && TextUtil.SMART_CLOSERS.indexOf(text[0]) >= 0
            if (config.smartPunctuation && smartText && spaceAutoInserted && closes && ed.textBefore(1).lastOrNull() == ' ') {
                ed.deleteSurroundingText(1, 0)
                smartClosed = true
            } else if (!closes || pendingSpaceAfter == null) {
                restorePendingSpace(ed, text)
            }
        }
        ed.commitText(text)
        spaceAutoInserted = false
        pendingSpaceAfter = if (smartClosed && text.length == 1 && TextUtil.SPACE_AFTER.indexOf(text[0]) >= 0) text[0] else null
        lastSpaceAt = NEVER
    }

    /** If punctuation was typed after an auto space and the next thing is a word or an opening bracket, put the space back. */
    private fun restorePendingSpace(ed: TextEditor, next: String) {
        val p = pendingSpaceAfter ?: return
        pendingSpaceAfter = null
        if (ed.textBefore(1).lastOrNull() != p) return
        val first = next.firstOrNull() ?: return
        if (first.isLetterOrDigit() || TextUtil.OPENERS.indexOf(first) >= 0) ed.commitText(" ")
    }

    private fun clearFlagsAfterPlainCommit() {
        spaceAutoInserted = false
        pendingSpaceAfter = null
        lastSpaceAt = NEVER
    }

    fun onSpace() {
        val ed = editor ?: return
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            val now = clock()
            if (tryDoublePeriod(ed, now)) return@batch
            pendingSpaceAfter = null
            if (composing.isNotEmpty()) finishWord(ed, " ", allowCorrection = true)
            ed.commitText(" ")
            spaceAutoInserted = false
            lastSpaceAt = now
        }
        afterEdit()
    }

    /** What a double space turns into: a full stop and a space, or the Devanagari danda for Hindi. */
    private fun sentenceEnd(): String = if (locale.startsWith("hi", ignoreCase = true)) "\u0964 " else ". "

    private fun tryDoublePeriod(ed: TextEditor, now: Long): Boolean {
        if (!config.doubleSpacePeriod || !smartText || composing.isNotEmpty()) return false
        if (lastSpaceAt == NEVER || now - lastSpaceAt > DOUBLE_SPACE_MS) return false
        if (ed.hasSelection()) return false
        val before = ed.textBefore(2)
        if (before.length < 2 || before[1] != ' ') return false
        val c = before[0]
        if (!(c.isLetterOrDigit() || TextUtil.PERIOD_AFTER.indexOf(c) >= 0)) return false
        ed.deleteSurroundingText(1, 0)
        ed.commitText(sentenceEnd())
        lastSpaceAt = NEVER
        spaceAutoInserted = false
        pendingSpaceAfter = null
        return true
    }

    /** Backspace. [repeatCount] 0 for the first press, more while the key is held. */
    fun onDelete(repeatCount: Int) {
        val ed = editor ?: return
        ed.batch {
            pendingSpaceAfter = null
            spaceAutoInserted = false
            lastSpaceAt = NEVER
            when {
                composing.isNotEmpty() -> {
                    lastSwipe = null
                    deleteFromComposing(ed)
                }
                ed.hasSelection() -> {
                    lastAutoCorrect = null
                    lastSwipe = null
                    ed.sendBackspace()
                }
                repeatCount == 0 && undoSwipe(ed) -> {}
                repeatCount == 0 && undoAutoCorrect(ed) -> {}
                else -> {
                    lastAutoCorrect = null
                    lastSwipe = null
                    ed.sendBackspace()
                    if (repeatCount == 0) reopenWord(ed)
                }
            }
        }
        afterEdit()
    }

    private fun deleteFromComposing(ed: TextEditor) {
        val last = composing.codePointBefore(composing.length)
        composing.setLength(composing.length - Character.charCount(last))
        if (composing.isEmpty()) {
            ed.setComposingText("")
            ed.finishComposingText()
        } else {
            ed.setComposingText(composing)
        }
    }

    /** Backspace right after an auto-correction puts the originally typed word back as the composing word. */
    private fun undoAutoCorrect(ed: TextEditor): Boolean {
        val ac = lastAutoCorrect ?: return false
        lastAutoCorrect = null
        val tail = ac.corrected + ac.separator
        if (ed.textBefore(tail.length).toString() != tail) return false
        ed.deleteSurroundingText(tail.length, 0)
        composing.setLength(0)
        composing.append(ac.typed)
        ed.setComposingText(composing)
        rejectedWord = ac.typed
        if (!incognito) provider.onAutoCorrectRejected(ac.typed, ac.corrected, languageId)
        return true
    }

    /** Backspace right after a swiped word removes the word and its space. */
    private fun undoSwipe(ed: TextEditor): Boolean {
        val sw = lastSwipe ?: return false
        lastSwipe = null
        val tail = sw.word + " "
        if (ed.textBefore(tail.length).toString() != tail) return false
        ed.deleteSurroundingText(tail.length, 0)
        return true
    }

    /**
     * A swipe produced [words] (best first, already cased). The best one is committed followed by a space, after finishing
     * any word being typed; all of them go to the strip so a tap can swap the choice. Backspace right after removes the
     * word again. Learning happens only outside incognito fields. Does nothing unless this is a plain text field.
     */
    fun onSwipeWords(words: List<String>) {
        val ed = editor ?: return
        val best = words.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return
        if (!smartText) return
        ed.batch {
            lastAutoCorrect = null
            rejectedWord = null
            if (ed.hasSelection() && composing.isEmpty()) ed.commitText("")
            if (composing.isNotEmpty()) {
                finishWord(ed, " ", allowCorrection = true)
                ed.commitText(" ")
            } else {
                restorePendingSpace(ed, best)
                addSpaceBeforeWord(ed)
            }
            val previous = TextUtil.previousWords(ed.textBefore(WORD_LOOKBACK), 0, 1).lastOrNull()
            ed.commitText("$best ")
            lastSwipe = SwipeCommit(best)
            spaceAutoInserted = true
            pendingSpaceAfter = null
            lastSpaceAt = clock()
            if (!incognito) provider.onWordCommitted(best, previous, languageId)
            candidates = words.take(SLOTS).mapIndexed { i, w ->
                Candidate(w, if (i == 0) CandidateKind.TYPED else CandidateKind.CORRECTION)
            }
            publish(if (config.suggestions) candidates else emptyList())
        }
        updateAutoShift()
    }

    /** A strip tap right after a swipe replaces the swiped word by the tapped alternative. Returns true if it did. */
    private fun replaceSwipeWord(ed: TextEditor, cand: Candidate): Boolean {
        val sw = lastSwipe ?: return false
        if (composing.isNotEmpty()) return false
        val tail = sw.word + " "
        if (ed.textBefore(tail.length).toString() != tail) {
            lastSwipe = null
            return false
        }
        ed.batch {
            ed.deleteSurroundingText(tail.length, 0)
            ed.commitText(cand.text + " ")
            lastSwipe = SwipeCommit(cand.text)
            spaceAutoInserted = true
            lastSpaceAt = clock()
            if (!incognito) {
                val previous = TextUtil.previousWords(ed.textBefore(WORD_LOOKBACK), cand.text.length + 1, 1).lastOrNull()
                provider.onWordCommitted(cand.text, previous, languageId)
            }
        }
        updateAutoShift()
        return true
    }

    private fun addSpaceBeforeWord(ed: TextEditor) {
        val last = ed.textBefore(1).lastOrNull() ?: return
        if (!last.isWhitespace() && TextUtil.OPENERS.indexOf(last) < 0 && last != '-' && last != '/') ed.commitText(" ")
    }

    /** After deleting into a word, make the rest of the word composing again so suggestions follow the edit. */
    private fun reopenWord(ed: TextEditor) {
        if (!profile.composing || !config.suggestions && !config.autoCorrect) return
        if (ed.hasSelection()) return
        val after = ed.textAfter(1)
        if (after.isNotEmpty() && TextUtil.isWordCodePoint(Character.codePointAt(after, 0), false)) return
        val word = TextUtil.trailingWord(ed.textBefore(WORD_LOOKBACK))
        if (word.isEmpty()) return
        ed.deleteSurroundingText(word.length, 0)
        composing.setLength(0)
        composing.append(word)
        ed.setComposingText(composing)
    }

    /** Deletes the word before the cursor (or the composing word). Used by the swipe-left-on-delete gesture. */
    fun deleteWord() {
        val ed = editor ?: return
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            pendingSpaceAfter = null
            spaceAutoInserted = false
            if (composing.isNotEmpty()) {
                composing.setLength(0)
                ed.setComposingText("")
                ed.finishComposingText()
            } else if (ed.hasSelection()) {
                ed.sendBackspace()
            } else {
                val before = ed.textBefore(WORD_LOOKBACK)
                var i = before.length
                while (i > 0 && before[i - 1].isWhitespace()) i--
                if (i > 0) {
                    val wordy = TextUtil.isWordCodePoint(Character.codePointBefore(before, i), true)
                    while (i > 0) {
                        val cp = Character.codePointBefore(before, i)
                        if (cp == '\n'.code || Character.isWhitespace(cp) || TextUtil.isWordCodePoint(cp, true) != wordy) break
                        i -= Character.charCount(cp)
                    }
                }
                val n = before.length - i
                if (n > 0) ed.deleteSurroundingText(n, 0) else ed.sendBackspace()
            }
        }
        afterEdit()
    }

    fun onEnter() {
        val ed = editor ?: return
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            pendingSpaceAfter = null
            spaceAutoInserted = false
            lastSpaceAt = NEVER
            if (composing.isNotEmpty()) finishWord(ed, "\n", allowCorrection = false)
            val action = profile.enter
            if (action.kind == EnterKind.NEWLINE || action.actionId == 0) {
                ed.sendEnter()
            } else if (!ed.performEditorAction(action.actionId)) {
                ed.sendEnter()
            }
        }
        afterEdit()
    }

    /** The user tapped suggestion [index] of the strip. */
    fun onCandidate(index: Int) {
        val ed = editor ?: return
        val cand = candidates.getOrNull(index) ?: return
        if (replaceSwipeWord(ed, cand)) return
        ed.batch {
            lastAutoCorrect = null
            lastSwipe = null
            rejectedWord = null
            val before = composing.isEmpty()
            val previous = TextUtil.previousWords(ed.textBefore(WORD_LOOKBACK), composing.length, 1).lastOrNull()
            if (before) restorePendingSpace(ed, cand.text)
            val next = ed.textAfter(1)
            val spaceWanted = next.isEmpty() || !(next[0].isWhitespace() || TextUtil.SMART_CLOSERS.indexOf(next[0]) >= 0)
            // next-word suggestion right after a word without a space: add the missing space first
            if (before) {
                val last = ed.textBefore(1).lastOrNull()
                if (last != null && !last.isWhitespace() && TextUtil.OPENERS.indexOf(last) < 0 && last != '-' && last != '/') ed.commitText(" ")
            }
            composing.setLength(0)
            ed.commitText(if (spaceWanted && smartText) cand.text + " " else cand.text)
            spaceAutoInserted = spaceWanted && smartText
            pendingSpaceAfter = null
            lastSpaceAt = if (spaceAutoInserted) clock() else NEVER
            if (!incognito) provider.onWordCommitted(cand.text, previous, languageId)
        }
        afterEdit()
    }

    /**
     * The editor reported a selection ([selStart]/[selEnd]) and composing region ([candStart]/[candEnd], -1 when there is
     * none). Three cases:
     *  - it is the state our own last edit produced, or an older state of ours whose report arrives late: ignored;
     *  - the cursor is where we left it and the report carries no composing region at all (web views): also our echo;
     *  - otherwise, including when the field never told us where the cursor was or an edit was unpredictable (an editor
     *    action such as Send, after which the app often clears the field), the user or the app moved the cursor or changed
     *    the text: the composing word is dropped unless the report still fits it, everything that depends on the text
     *    before the cursor (auto space, smart punctuation, undo of a correction or a swipe, the double space window) is
     *    forgotten, and capitalisation and suggestions are recomputed for the new position. The report becomes the
     *    editor's known state.
     */
    fun onSelectionUpdate(selStart: Int, selEnd: Int, candStart: Int, candEnd: Int) {
        val ed = editor ?: return
        val now = clock()
        val known = ed.expectedSelection(probe)
        if (known) {
            if (matchesOwnState(selStart, selEnd, candStart, candEnd, now)) return
            // some editors (web views) never report a composing region: the cursor where we left it is still our echo
            if (composing.isNotEmpty() && candStart < 0 && candEnd < 0 && selStart == probe[0] && selEnd == probe[1]) return
        }
        val fits = composing.isNotEmpty() && candStart >= 0 && candEnd >= 0 && selStart == candEnd && selEnd == candEnd &&
            candEnd - candStart == composing.length
        ed.syncSelection(selStart, selEnd, candStart, candEnd)
        stateCount = 0
        pushState(selStart, selEnd, candStart, candEnd, base = true)
        if (fits) return // our expectation was off but the field agrees with the word being typed
        cursorMoved(ed)
    }

    /**
     * The text before the cursor is no longer what our edits left: drop the composing word, forget everything that
     * depends on the old position, and recompute capitalisation and suggestions for the new one.
     */
    private fun cursorMoved(ed: TextEditor) {
        if (composing.isNotEmpty()) {
            composing.setLength(0)
            ed.finishComposingText()
        }
        lastAutoCorrect = null
        lastSwipe = null
        rejectedWord = null
        spaceAutoInserted = false
        pendingSpaceAfter = null
        lastSpaceAt = NEVER
        previousWordsCache = null
        refreshSuggestions()
        updateAutoShift()
    }

    /**
     * The cursor is moved by us (the trackpad gesture): [delta] characters, negative = left. The composing word ends, and
     * the state that depended on the old position is forgotten, as for any other move.
     */
    fun moveCursor(delta: Int) {
        val ed = editor ?: return
        if (delta == 0) return
        ed.moveCursor(delta, false)
        cursorMoved(ed)
    }

    private fun matchesOwnState(selStart: Int, selEnd: Int, candStart: Int, candEnd: Int, now: Long): Boolean {
        for (k in 0 until stateCount) {
            val i = k * 4
            if (states[i] != selStart || states[i + 1] != selEnd || states[i + 2] != candStart || states[i + 3] != candEnd) continue
            if (k == 0) return true
            // an older state: only a late report if it was superseded a moment ago
            val t = supersededAt[k]
            if (t != NEVER && now - t <= STALE_REPORT_MS) return true
        }
        return false
    }

    /** Remembers the state the editor expects after our own edits. */
    private fun recordOwnState() {
        val ed = editor ?: return
        if (!ed.expectedSelection(probe)) {
            stateCount = 0
            return
        }
        pushState(probe[0], probe[1], probe[2], probe[3], base = false)
    }

    /**
     * Pushes a state as the newest. A [base] state (the start of a field, or what the field itself reported) is never
     * taken for a late echo of ours once it has been superseded.
     */
    private fun pushState(a: Int, b: Int, c: Int, d: Int, base: Boolean) {
        if (stateCount > 0 && states[0] == a && states[1] == b && states[2] == c && states[3] == d) return
        if (stateCount > 0) supersededAt[0] = if (stateBase[0]) NEVER else clock()
        val keep = minOf(stateCount, STATE_HISTORY - 1)
        System.arraycopy(states, 0, states, 4, keep * 4)
        System.arraycopy(supersededAt, 0, supersededAt, 1, keep)
        System.arraycopy(stateBase, 0, stateBase, 1, keep)
        states[0] = a; states[1] = b; states[2] = c; states[3] = d
        stateBase[0] = base
        supersededAt[0] = NEVER
        stateCount = keep + 1
    }

    // ---- helpers ----

    private fun isCorrectionTrigger(sep: String): Boolean =
        sep == " " || (sep.length == 1 && ".,!?;:".indexOf(sep[0]) >= 0)

    /** Commits the composing word, auto-correcting it if allowed and a correction exists. */
    private fun finishWord(ed: TextEditor, separator: String, allowCorrection: Boolean) {
        val typed = composing.toString()
        var out = typed
        if (allowCorrection && config.autoCorrect && profile.autoCorrect && typed != rejectedWord) {
            val fix = candidates.firstOrNull { it.autoCorrect }
            if (fix != null && fix.text != typed) out = fix.text
        }
        val previous = TextUtil.previousWords(ed.textBefore(WORD_LOOKBACK), typed.length, 1).lastOrNull()
        composing.setLength(0)
        ed.commitText(out)
        lastAutoCorrect = if (out != typed) AutoCorrection(typed, out, separator) else null
        rejectedWord = null
        if (!incognito) provider.onWordCommitted(out, previous, languageId)
    }

    private fun afterEdit() {
        refreshSuggestions()
        updateAutoShift()
    }

    private fun refreshSuggestions() {
        val ed = editor
        if (ed == null || !profile.composing || (!config.suggestions && !config.autoCorrect)) {
            candidates = emptyList()
            publish(emptyList())
            return
        }
        val typed = composing.toString()
        // the words before the one being typed do not change while it grows: ask the field once per word
        val previous = previousWordsCache?.takeIf { typed.isNotEmpty() }
            ?: TextUtil.previousWords(ed.textBefore(WORD_LOOKBACK), typed.length, 2)
        previousWordsCache = if (typed.isNotEmpty()) previous else null
        val request = SuggestionRequest(
            composing = typed,
            previousWords = previous,
            languageId = languageId,
            locale = locale,
            maxResults = SLOTS,
            incognito = incognito,
            allowAutoCorrect = config.autoCorrect && profile.autoCorrect && typed != rejectedWord,
        )
        var result = provider.suggest(request).take(SLOTS)
        if (!request.allowAutoCorrect && result.any { it.autoCorrect }) result = result.map { it.copy(autoCorrect = false) }
        candidates = result
        publish(if (config.suggestions) result else emptyList())
    }

    private fun publish(list: List<Candidate>) = listener.onSuggestions(list)

    private fun updateAutoShift() {
        val ed = editor
        if (ed == null || !config.autoCapitalise || !smartText) {
            listener.onAutoShift(AutoShift.NONE)
            return
        }
        if (composing.isNotEmpty()) return // never change case in the middle of a word
        val mode = ed.capsMode()
        var advice = when {
            mode and TextUtils.CAP_MODE_CHARACTERS != 0 -> AutoShift.LOCK
            mode and (TextUtils.CAP_MODE_WORDS or TextUtils.CAP_MODE_SENTENCES) != 0 -> AutoShift.ONCE
            else -> AutoShift.NONE
        }
        // "Hello.|" then a pending space: the next word starts a sentence even though no space is there yet
        val p = pendingSpaceAfter
        if (advice == AutoShift.NONE && p != null && TextUtil.SENTENCE_END.indexOf(p) >= 0 &&
            (profile.inputType and android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0
        ) advice = AutoShift.ONCE
        listener.onAutoShift(advice)
    }

    private inline fun TextEditor.batch(block: () -> Unit) {
        beginBatchEdit()
        try {
            block()
        } finally {
            endBatchEdit()
            recordOwnState()
        }
    }

    companion object {
        const val SLOTS = 3
        private const val STATE_HISTORY = 8

        /** A report that matches an older state of ours is a late echo only if the state was replaced less than this long ago. */
        const val STALE_REPORT_MS = 500L
        const val DOUBLE_SPACE_MS = 1100L
        private const val NEVER = Long.MIN_VALUE
        private const val WORD_LOOKBACK = 64
    }
}
