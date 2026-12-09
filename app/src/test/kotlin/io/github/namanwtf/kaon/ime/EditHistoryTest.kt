package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Undo and redo of what is typed: by word, by run of backspaces, and one step for each correction, pick, paste, swipe and
 * deleted word; checked against the field before anything is changed; and the old ways of taking things back still work.
 */
class EditHistoryTest {
    private class Provider : SuggestionProvider {
        var respond: (SuggestionRequest) -> List<Candidate> = { r ->
            if (r.composing.isEmpty()) emptyList() else listOf(Candidate(r.composing, CandidateKind.TYPED))
        }
        override fun suggest(request: SuggestionRequest): List<Candidate> = respond(request)
    }

    private class Recorder : InputLogic.Listener {
        var suggestions: List<Candidate> = emptyList()
        override fun onSuggestions(candidates: List<Candidate>) { suggestions = candidates }
        override fun onAutoShift(shift: AutoShift) {}
    }

    private var now = 10_000L
    private val provider = Provider()
    private val recorder = Recorder()
    private val logic = InputLogic(provider, recorder) { now }
    private val profile = InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0)

    private val noSuggestions = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0, null, 0)

    private fun field(text: String = "", cursor: Int = text.length, p: InputProfile = profile): Pair<FakeTextEditor, EditHistory> {
        val ed = FakeTextEditor(text, cursor)
        ed.capsEnabled = false
        val h = EditHistory(ed) { now }
        logic.startInput(h, p)
        return ed to h
    }

    private fun type(s: String) {
        for (c in s) {
            now += 120
            if (c == ' ') logic.onSpace() else logic.onText(c.toString())
        }
    }

    private fun backspace(n: Int = 1) = repeat(n) {
        now += 120
        logic.onDelete(0)
    }

    @Test
    fun undoTakesBackOneWordAtATimeAndRedoPutsThemBack() {
        val (ed, _) = field()
        type("see you soon")
        assertEquals("see you soon", ed.text.toString())
        assertTrue(logic.undo())
        assertEquals("see you |", ed.dump())
        assertTrue(logic.undo())
        assertEquals("see |", ed.dump())
        assertTrue(logic.undo())
        assertEquals("|", ed.dump())
        assertFalse(logic.canUndo())
        assertFalse(logic.undo())
        assertTrue(logic.redo())
        assertEquals("see |", ed.dump())
        assertTrue(logic.redo())
        assertTrue(logic.redo())
        assertEquals("see you soon|", ed.dump())
        assertFalse(logic.canRedo())
    }

    @Test
    fun aRunOfBackspacesIsOneStep() {
        val (ed, _) = field("one two three")
        logic.onSelectionUpdate(13, 13, -1, -1)
        backspace(5)
        assertEquals("one two |", ed.dump())
        assertTrue(logic.undo())
        assertEquals("one two three|", ed.dump())
        assertTrue(logic.redo())
        assertEquals("one two |", ed.dump())
    }

    @Test
    fun aHeldBackspaceReadsWhatFollowsOnceARun() {
        val start = "hello there world"
        fun backspaces(wrapped: Boolean): FakeTextEditor {
            val ed = FakeTextEditor(start, start.length)
            ed.capsEnabled = false
            logic.startInput(if (wrapped) EditHistory(ed) { now } else ed, profile)
            logic.onSelectionUpdate(start.length, start.length, -1, -1)
            ed.textAfterCalls = 0
            ed.textBeforeCalls = 0
            repeat(5) { i ->
                now += 60
                logic.onDelete(i)
                logic.onSelectionUpdate(ed.selStart, ed.selEnd, -1, -1)
            }
            assertEquals("hello there |", ed.dump())
            return ed
        }
        val plain = backspaces(wrapped = false)
        val held = backspaces(wrapped = true)
        val reads = "text after, text before: ${plain.textAfterCalls}, ${plain.textBeforeCalls} without the history; " +
            "${held.textAfterCalls}, ${held.textBeforeCalls} with it"
        // deleting before the caret changes nothing after it: what follows is read for the first backspace only
        assertEquals(plain.textAfterCalls + 1, held.textAfterCalls, reads)
        assertTrue(held.textBeforeCalls <= plain.textBeforeCalls + 1, reads)
        assertTrue(logic.undo())
        assertEquals("hello there world|", held.dump(), "the run is still put back where what follows is the same")
    }

    @Test
    fun aRedoAtTheStartChecksWhatFollows() {
        val (ed, _) = field()
        type("hi")
        assertTrue(logic.undo())
        assertEquals("|", ed.dump())
        // the app puts text of its own after the caret (an address it completes); the caret stays at the start
        ed.text.append("xyz")
        assertFalse(logic.redo(), "the start of the field is no longer what it was")
        assertEquals("|xyz", ed.dump())
    }

    @Test
    fun aRedoAtTheStartOfAnUnchangedFieldStillWorks() {
        val (ed, _) = field("", 0)
        type("hi there")
        assertTrue(logic.undo())
        assertTrue(logic.undo())
        assertEquals("|", ed.dump())
        assertTrue(logic.redo())
        assertTrue(logic.redo())
        assertEquals("hi there|", ed.dump())
    }

    @Test
    fun aTypoTakenBackWhileTypingIsPartOfTheWord() {
        val (ed, _) = field()
        type("helx")
        backspace()
        type("lo ")
        assertEquals("hello ", ed.text.toString())
        assertTrue(logic.undo())
        assertEquals("|", ed.dump())
        assertFalse(logic.canUndo(), "typing a letter and deleting it again leaves nothing to undo")
    }

    @Test
    fun anAutoCorrectionIsItsOwnStepAndTheOldBackspaceUndoStillWorks() {
        val (ed, _) = field()
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", CandidateKind.CORRECTION, autoCorrect = true)) else emptyList() }
        type("teh ")
        assertEquals("the ", ed.text.toString())
        assertTrue(logic.undo())
        assertEquals("[teh|]", ed.dump(), "the correction is taken back, the typing stays (the word being typed again)")
        assertTrue(logic.undo())
        assertEquals("|", ed.dump())
        assertTrue(logic.redo())
        assertTrue(logic.redo())
        assertEquals("the |", ed.dump())

        // as in 0.1.13: the backspace right after a correction takes it back
        val (e2, _) = field()
        type("teh ")
        backspace()
        assertEquals("teh", e2.text.toString().trimEnd())
        assertTrue(logic.undo(), "and that too can be undone")
        assertEquals("the ", e2.text.toString())
    }

    /** What the provider and the statistics were told while one way of taking back a correction was used. */
    private class Learned(val rejected: List<String>, val committed: List<String>, val fixed: List<String>, val stats: List<Long>, val text: String)

    private fun correctionTakenBack(how: (InputLogic, FakeTextEditor) -> Unit): Learned {
        val rejected = ArrayList<String>()
        val committed = ArrayList<String>()
        val fixed = ArrayList<String>()
        val p = object : SuggestionProvider {
            override fun suggest(request: SuggestionRequest): List<Candidate> =
                if (request.composing == "teh") listOf(Candidate("the", CandidateKind.CORRECTION, autoCorrect = true)) else emptyList()
            override fun onAutoCorrectRejected(typed: String, corrected: String, languageId: String) { rejected += "$typed>$corrected" }
            override fun onWordCommitted(word: String, previousWord: String?, languageId: String) { committed += word }
            override fun onWordFixed(typed: String, meant: String, previousWord: String?, viaBar: Boolean, languageId: String, committed: Boolean) {
                fixed += "$typed>$meant"
            }
        }
        val l = InputLogic(p, Recorder()) { now }
        val stats = io.github.namanwtf.kaon.stats.TypingStats(io.github.namanwtf.kaon.stats.MemoryStatsStore(enabled = true))
        l.stats = stats
        val ed = FakeTextEditor("")
        ed.capsEnabled = false
        l.startInput(EditHistory(ed) { now }, profile)
        for (c in "teh ") {
            now += 120
            if (c == ' ') l.onSpace() else l.onText(c.toString())
        }
        assertEquals("the ", ed.text.toString())
        how(l, ed)
        assertEquals("teh", l.composingText, "the word as typed is the word being typed again")
        now += 120
        l.onSpace()
        val snap = stats.snapshot()
        val counters = io.github.namanwtf.kaon.stats.Counter.entries.map { snap[it] }
        return Learned(rejected, committed, fixed, counters, ed.text.toString())
    }

    @Test
    fun undoingACorrectionWithUndoLearnsWhatBackspaceAndTheChipLearn() {
        val byBackspace = correctionTakenBack { l, _ -> now += 120; l.onDelete(0) }
        val byChip = correctionTakenBack { l, _ -> assertTrue(l.performUndo(l.undoOffer()!!)) }
        val byUndo = correctionTakenBack { l, _ -> assertTrue(l.undo()) }
        assertEquals(listOf("teh>the"), byBackspace.rejected, "kept as typed: the correction was not wanted")
        for ((name, r) in listOf("chip" to byChip, "Undo" to byUndo)) {
            assertEquals(byBackspace.rejected, r.rejected, name)
            assertEquals(byBackspace.committed, r.committed, name)
            assertEquals(byBackspace.fixed, r.fixed, name)
            assertEquals(byBackspace.stats, r.stats, name)
            assertEquals("teh ", r.text, name)
        }
    }

    @Test
    fun aPickedSuggestionAndAPasteAreStepsOfTheirOwn() {
        val (ed, _) = field()
        provider.respond = { r -> if (r.composing.isEmpty()) emptyList() else listOf(Candidate(r.composing, CandidateKind.TYPED), Candidate("hello", CandidateKind.COMPLETION)) }
        type("hel")
        logic.onCandidate(1)
        assertTrue(ed.text.startsWith("hello"), ed.dump())
        logic.pasteText("world")
        assertTrue(logic.undo())
        assertEquals("hello |", ed.dump())
        assertTrue(logic.undo())
        assertEquals("hel|", ed.dump())
        assertTrue(logic.undo())
        assertEquals("|", ed.dump())
    }

    @Test
    fun undoWhileAWordIsBeingTypedTakesItBackWithoutCorrectingIt() {
        val (ed, _) = field("Hi ")
        logic.onSelectionUpdate(3, 3, -1, -1)
        provider.respond = { listOf(Candidate("their", CandidateKind.CORRECTION, autoCorrect = true)) }
        type("thier")
        assertTrue(logic.isComposing)
        assertTrue(logic.undo())
        assertEquals("Hi |", ed.dump())
        assertFalse(logic.isComposing)
    }

    @Test
    fun aWordDeletedBySlidingIsOneStep() {
        val (ed, _) = field("keep this word")
        logic.onSelectionUpdate(14, 14, -1, -1)
        assertTrue(logic.deleteWord())
        assertEquals("keep this |", ed.dump())
        assertTrue(logic.undo())
        assertEquals("keep this word|", ed.dump())
    }

    @Test
    fun replacingASelectionIsUndoneToTheSelectedText() {
        val (ed, _) = field("say hi there")
        // selected by the keyboard (select word, the trackpad, the editing keys)
        logic.edit { it.setSelection(4, 6) }
        logic.onSelectionUpdate(4, 6, -1, -1)
        type("hello")
        type(" ")
        assertEquals("say hello  there", ed.text.toString())
        // the word typed over the selection is one step with what it replaced
        assertTrue(logic.undo())
        assertEquals("say hi there", ed.text.toString())
        assertFalse(logic.canUndo())
        assertTrue(logic.redo())
        assertEquals("say hello  there", ed.text.toString())
    }

    @Test
    fun typingOverASelectionTheAppMadeIsUndoneAsNewTextOnly() {
        val (ed, _) = field("say hi there")
        type(" ok ")
        ed.select(4, 6) // the user selected the word in the app
        logic.onSelectionUpdate(4, 6, -1, -1)
        type("hello")
        assertEquals("say hello there ok ", ed.text.toString())
        // one undo takes the whole new word away (never a stray "h"); the selected word was never read, so it does not come back
        assertTrue(logic.undo())
        assertEquals("say | there ok ", ed.dump().replace("[", "").replace("]", ""))
        assertFalse(logic.canUndo(), "what was held before the app's selection is forgotten")
        assertTrue(logic.redo())
        assertEquals("say hello there ok ", ed.text.toString())
    }

    /** A browser completes the address in its own bar: the rest of the address, selected after the caret. */
    @Test
    fun anAddressCompletedByTheAppIsNeverDoubled() {
        val (ed, _) = field()
        val full = "google.com"
        for (c in "goo") {
            type(c.toString())
            val typed = ed.text.substring(0, ed.selStart)
            ed.text.setLength(0)
            ed.text.append(full)
            ed.finishComposingText()
            ed.select(typed.length, full.length)
            logic.onSelectionUpdate(typed.length, full.length, -1, -1)
        }
        // typed over a selection the app made: what it replaced is not held, so no undo ever puts text in twice
        while (logic.undo()) { /* everything held */ }
        val t = ed.text.toString()
        assertTrue(t.count { it == 'g' } <= 2 && t.count { it == 'o' } <= 3 && t.endsWith("le.com"), ed.dump())
    }

    /** A search or web field completes the word itself: the rest of it, selected after the caret, after every letter. */
    @Test
    fun aFieldsOwnCompletionIsNeverUndoneWrongly() {
        for (p in listOf(profile, noSuggestions)) {
            val (ed, _) = field(p = p)
            ed.completions = listOf("wikipedia")
            for (c in "wi") {
                type(c.toString())
                logic.onSelectionUpdate(ed.selStart, ed.selEnd, ed.compositionRange().first, ed.compositionRange().second)
            }
            assertEquals("wikipedia", ed.text.toString(), "$p")
            assertEquals(2 to 9, ed.selStart to ed.selEnd, "$p: the rest of the word, selected")
            // letters committed into the app's completion: nothing of it is held, as before, and Undo stays greyed. A word the
            // field keeps composing is held, but Undo finds the completion after it and changes nothing
            if (p == noSuggestions) assertFalse(logic.canUndo(), "$p: ${ed.dump()}")
            assertFalse(logic.undo())
            assertEquals("wikipedia", ed.text.toString(), "$p: never a letter taken out of the word")
        }
    }

    @Test
    fun theFirstLetterBeforeTheAppCompletedItIsNotTakenBackFromTheCompletion() {
        val (ed, _) = field(p = noSuggestions)
        ed.completions = listOf("wikipedia")
        type("w")
        logic.onSelectionUpdate(ed.selStart, ed.selEnd, -1, -1)
        assertTrue(logic.canUndo())
        // Undo moves the selection, and the field takes its completion: the "w" is no longer followed by what followed it
        assertFalse(logic.undo())
        assertEquals("wikipedia", ed.text.toString(), ed.dump())
    }

    @Test
    fun aWordIsNotTakenBackWhereTheAppPutTextAfterIt() {
        val (ed, _) = field("one ", p = noSuggestions)
        logic.onSelectionUpdate(4, 4, -1, -1)
        type("go")
        assertEquals("one go|", ed.dump())
        // the app adds its own text after the caret, the caret staying where it is
        ed.text.append("ogle.com")
        assertFalse(logic.undo())
        assertEquals("one google.com", ed.text.toString())
    }

    @Test
    fun aWordTypedOverTheAppsSelectAllIsNotRedoneOverTextTheAppPutBack() {
        val (ed, _) = field("abc")
        ed.select(0, 3) // Select all from the app's own menu
        logic.onSelectionUpdate(0, 3, -1, -1)
        type("hi")
        assertEquals("hi", ed.text.toString(), ed.dump())
        assertTrue(logic.undo())
        assertEquals("|", ed.dump())
        // the app puts its text back (its own undo), the caret at the start
        ed.text.append("abc")
        assertFalse(logic.redo(), "the start of the field is no longer what it was")
        assertEquals("abc", ed.text.toString())
    }

    @Test
    fun anEntryOfTwoEditsIsNeverHalfTakenBack() {
        // one step that changed two places: the text around a selection deleted at once (the selection stays)
        fun twoPlaces(): Pair<FakeTextEditor, EditHistory> {
            val start = "aaa bbbbbbbbbb ccc"
            val (ed, h) = field(start)
            logic.onSelectionUpdate(start.length, start.length, -1, -1)
            h.setSelection(4, 14)
            h.beginBatchEdit() // one key's edit, as [InputLogic] makes each
            h.deleteSurroundingText(4, 4)
            h.endBatchEdit()
            assertEquals("bbbbbbbbbb", ed.text.toString())
            assertEquals(0 to 10, ed.selStart to ed.selEnd)
            return ed to h
        }
        val (ok, _) = twoPlaces()
        assertTrue(logic.undo())
        assertEquals("aaa bbbbbbbbbb ccc", ok.text.toString(), "both places put back")
        // the app adds text at the end: undo puts back the first place, then finds the second changed
        val (ed, _) = twoPlaces()
        ed.text.append("zz")
        assertFalse(logic.undo())
        assertEquals("bbbbbbbbbbzz", ed.text.toString(), "the place already put back is taken away again: ${ed.dump()}")
        assertFalse(logic.canUndo())
    }

    @Test
    fun aFieldThatCutsShortWhatIsPutBackNeverLosesTheUsersText() {
        val start = "aaa bbbbbbbbbb ccc"
        val (ed, h) = field(start)
        logic.onSelectionUpdate(start.length, start.length, -1, -1)
        h.setSelection(4, 14)
        h.beginBatchEdit()
        h.deleteSurroundingText(4, 4)
        h.endBatchEdit()
        ed.text.append("zz") // the app adds text: the second place's check fails
        ed.maxLength = ed.text.length // and the field takes nothing more (a length limit)
        assertFalse(logic.undo())
        // the first place's text was cut to nothing: what sits there is the user's, and it stays
        assertEquals("bbbbbbbbbbzz", ed.text.toString(), ed.dump())
        assertFalse(logic.canUndo())
    }

    @Test
    fun aDeletionTheFieldRefusedIsNotPutBackAgain() {
        val start = "aaa bbbbbbbbbb ccc"
        val (ed, h) = field(start)
        logic.onSelectionUpdate(start.length, start.length, -1, -1)
        h.setSelection(4, 14)
        h.beginBatchEdit()
        h.deleteSurroundingText(4, 4)
        h.endBatchEdit()
        assertTrue(logic.undo())
        assertEquals(start, ed.text.toString())
        // the app changes the first place; the field now refuses deletions: redo deletes the tail (refused), finds the head
        // changed, and takes back the tail it believes it deleted: it is still there, so nothing is put in twice
        ed.text.setCharAt(2, 'x')
        ed.refusesDeletion = true
        assertFalse(logic.redo())
        assertEquals("aax bbbbbbbbbb ccc", ed.text.toString(), ed.dump())
    }

    @Test
    fun aPutBackCutShortIsNotTakenForTheUsersTextAfterIt() {
        // the selection starts with the very letters the put back will lack
        val start = "aaa a bbbbbbbb ccc"
        val (ed, h) = field(start)
        logic.onSelectionUpdate(start.length, start.length, -1, -1)
        h.setSelection(4, 14)
        h.beginBatchEdit()
        h.deleteSurroundingText(4, 4)
        h.endBatchEdit()
        assertEquals("a bbbbbbbb", ed.text.toString())
        ed.text.append("zz") // the tail's check will fail
        ed.maxLength = ed.text.length + 2 // "aaa " is cut to "aa": "aa" + "a bb..." reads "aaa " by chance
        assertFalse(logic.undo())
        assertEquals("aaa bbbbbbbbzz", ed.text.toString(), "the user's \"a \" stays: ${ed.dump()}")
        assertFalse(ed.selStart < ed.selEnd, "nothing left selected for the next key to replace: ${ed.dump()}")
    }

    @Test
    fun aFieldThatReformatsWhatIsPutBackNeverLosesTheUsersText() {
        val start = "aaa bbbbbbbbbb ccc"
        val (ed, h) = field(start)
        logic.onSelectionUpdate(start.length, start.length, -1, -1)
        h.setSelection(4, 14)
        h.beginBatchEdit()
        h.deleteSurroundingText(4, 4)
        h.endBatchEdit()
        ed.text.append("zz")
        ed.transform = { it.uppercase() } // the field rewrites what is put in
        assertFalse(logic.undo())
        // not what was put back: left as it is, and nothing of the user's text is taken with it
        assertEquals("AAA bbbbbbbbbbzz", ed.text.toString(), ed.dump())
    }

    @Test
    fun anUndoThatFailsPartwayForgetsTheHistory() {
        val (ed, h) = field()
        type("one two ")
        assertTrue(h.canUndo())
        ed.failNextCommit = true
        assertFailsWith<IllegalStateException> { h.undo() }
        assertFalse(h.canUndo(), "what it holds can no longer be trusted")
        assertFalse(h.canRedo())
    }

    @Test
    fun aComposingSpanOfTheAppsIsNotWhatAnUndoReplaces() {
        val (ed, _) = field("hello world ", p = noSuggestions)
        logic.onSelectionUpdate(12, 12, -1, -1)
        type("hi ")
        assertEquals("hello world hi |", ed.dump())
        // the app marks "hello" as composing itself and says so; its setSelection keeps the span, as Android's does
        ed.keepsComposingOnSetSelection = true
        ed.appComposes(0, 5)
        logic.onSelectionUpdate(15, 15, 0, 5)
        assertTrue(logic.undo(), ed.dump())
        assertEquals("hello world ", ed.text.toString(), "the word typed is taken back, not the app's span")
    }

    @Test
    fun aWordTheUserSelectsWhereTheirTypingEndedIsNotTakenForACompletion() {
        val (ed, _) = field("one two", cursor = 4, p = noSuggestions)
        logic.onSelectionUpdate(4, 4, -1, -1)
        type("hello ")
        assertEquals("one hello |two", ed.dump())
        // a double tap on "two": the first tap puts the caret in the word, the second selects it
        ed.select(12, 12)
        logic.onSelectionUpdate(12, 12, -1, -1)
        ed.select(10, 13)
        logic.onSelectionUpdate(10, 13, -1, -1)
        type("three")
        assertEquals("one hello three", ed.text.toString())
        assertTrue(logic.canUndo(), "typed over the user's selection: held as new text")
        assertTrue(logic.undo())
        assertEquals("one hello ", ed.text.toString())
    }

    @Test
    fun aForwardDeleteReadsWhatFollowsOnce() {
        val (ed, _) = field("abcdefghijklmnopqrstuvwxyz", cursor = 2)
        logic.onSelectionUpdate(2, 2, -1, -1)
        ed.textAfterCalls = 0
        logic.edit { it.sendForwardDelete(); true }
        assertEquals("ab|defghijklmnopqrstuvwxyz", ed.dump())
        assertEquals(1, ed.textAfterCalls, "the look-ahead for the character also gives what follows it")
        // near the end of the text, what was read reaches the end
        val (end, _) = field("abc", cursor = 1)
        logic.onSelectionUpdate(1, 1, -1, -1)
        end.textAfterCalls = 0
        logic.edit { it.sendForwardDelete(); true }
        assertEquals(1, end.textAfterCalls)
        assertTrue(logic.undo())
        assertEquals("abc", end.text.toString())
        // the app adds text after it: the character is not put back
        logic.edit { it.sendForwardDelete(); true }
        assertEquals("ab|", end.dump())
        end.text.append("zz")
        assertFalse(logic.undo())
        assertEquals("abzz", end.text.toString())
    }

    @Test
    fun aDeletionIsNotPutBackWhereTheAppPutOtherTextAfterIt() {
        val (ed, _) = field("go ", p = noSuggestions)
        logic.onSelectionUpdate(3, 3, -1, -1)
        backspace()
        assertEquals("go|", ed.dump())
        // the app adds its own text after the caret (a completion)
        ed.text.append("ogle.com")
        assertFalse(logic.undo())
        assertEquals("google.com", ed.text.toString())
    }

    @Test
    fun theAppEmptyingTheFieldForgetsTheHistory() {
        val (ed, _) = field()
        type("message sent ")
        assertTrue(logic.canUndo())
        // the chat app's Send button: the field is emptied by the app (no action key) and it says so
        ed.text.setLength(0)
        ed.userMovesCursor(0)
        logic.onSelectionUpdate(0, 0, -1, -1)
        assertFalse(logic.canUndo())
    }

    // ---- a backspace in scripts with marks: Android takes one code point, the history must take the same ----

    private fun backspaceThenUndo(start: String, p: InputProfile, times: Int = 1, regionWorks: Boolean = true) {
        val (ed, _) = field(start, p = p)
        ed.composingRegionWorks = regionWorks
        logic.onSelectionUpdate(start.length, start.length, -1, -1)
        repeat(times) { i ->
            now += 60
            logic.onDelete(i)
            logic.onSelectionUpdate(ed.selStart, ed.selEnd, -1, -1)
        }
        val mid = ed.dump()
        assertTrue(logic.undo(), "after the backspace: $mid")
        assertEquals(start, ed.text.toString(), "after the backspace it was $mid")
        assertTrue(logic.redo())
        assertEquals(mid.replace("[", "").replace("]", ""), ed.dump().replace("[", "").replace("]", ""))
    }

    @Test
    fun devanagariBackspaceIsUndoneExactly() {
        val ki = "abc \u0915\u093F" // "abc कि"
        backspaceThenUndo(ki, noSuggestions)
        backspaceThenUndo(ki, profile)
        backspaceThenUndo(ki, profile, regionWorks = false)
        backspaceThenUndo("abc \u0915\u093F \u0916\u0940 ", profile, times = 6)
        backspaceThenUndo("abc \u0915\u093F \u0916\u0940 ", noSuggestions, times = 4)
    }

    @Test
    fun arabicAndHebrewMarksAreUndoneExactly() {
        val arabic = "\u0643\u062A\u0628\u064E" // a letter with its vowel mark (fatha)
        val hebrew = "\u05E9\u05B8\u05C1" // shin with qamats and its dot
        for (p in listOf(noSuggestions, profile)) {
            backspaceThenUndo(arabic, p)
            backspaceThenUndo(hebrew, p)
            backspaceThenUndo(hebrew, p, times = 2)
            backspaceThenUndo("$arabic $hebrew", p, times = 3)
        }
    }

    @Test
    fun backspaceTakesWhatAndroidTakes() {
        assertEquals(1, EditHistory.backspaceLength("\u0915\u093F"), "a Devanagari vowel sign alone")
        assertEquals(1, EditHistory.backspaceLength("\u0628\u064E"), "an Arabic mark alone")
        assertEquals(1, EditHistory.backspaceLength("e\u0301"), "a combining accent alone")
        assertEquals(2, EditHistory.backspaceLength("a\r\n"), "CR LF together")
        assertEquals(2, EditHistory.backspaceLength("\uD83D\uDC4D"), "an emoji")
        assertEquals(4, EditHistory.backspaceLength("\uD83D\uDC4D\uD83C\uDFFD"), "with its skin tone")
        assertEquals(4, EditHistory.backspaceLength("\uD83C\uDDE9\uD83C\uDDEA"), "a flag")
        assertEquals(3, EditHistory.backspaceLength("1\uFE0F\u20E3"), "a keycap")
        assertEquals(2, EditHistory.backspaceLength("\u2764\uFE0F"), "a heart with its variation selector")
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(family.length, EditHistory.backspaceLength("a$family"), "a ZWJ sequence")
    }

    @Test
    fun aBackspaceTheFieldMeasuresDifferentlyIsNeverUndoneWrongly() {
        val start = "ab \u0915\u093F"
        val (ed, _) = field(start, p = noSuggestions)
        // a field with its own rule (some web editors) takes the whole cluster where Android takes the vowel sign
        ed.backspaceWholeClusters = true
        logic.onSelectionUpdate(5, 5, -1, -1)
        backspace()
        assertEquals("ab |", ed.dump())
        // the keyboard expected Android's rule (the vowel sign alone: the caret at 4), so the field's report is news to it
        assertEquals(4, ed.expectedOverride?.get(0))
        logic.onSelectionUpdate(ed.selStart, ed.selEnd, -1, -1)
        ed.expectedOverride = null
        assertFalse(logic.canUndo(), "the caret a cluster off from where the history put it: what it wrote down is dropped")
        assertFalse(logic.undo())
        assertEquals("ab |", ed.dump(), "never a wrong text")
    }

    @Test
    fun aSelectionBiggerThanTheHistoryIsNotRead() {
        val big = "w".repeat(EditHistory.MAX_CHARS + 10)
        val (ed, _) = field(big)
        type(" one")
        logic.edit { it.selectionAction(TextEditor.ACTION_SELECT_ALL) }
        logic.onSelectionUpdate(0, ed.text.length, -1, -1)
        ed.calls.clear()
        type("x")
        assertEquals("x", ed.text.toString())
        assertFalse(logic.canUndo(), "too big to hold: forgotten, not read")
        assertFalse("selectedText" in ed.calls, "the selection was never read: ${ed.calls}")
        assertTrue(ed.calls.none { it.startsWith("text") && it.substringAfter(':').toInt() > EditHistory.MAX_CHARS }, "${ed.calls}")
    }

    @Test
    fun oneEntryBiggerThanTheAllowanceIsNotHeld() {
        val (ed, _) = field()
        type("small ")
        assertTrue(logic.canUndo())
        logic.pasteText("p".repeat(EditHistory.MAX_CHARS + 1))
        assertTrue(ed.text.length > EditHistory.MAX_CHARS)
        // more than the history may hold: it goes, and what was behind it with it
        assertFalse(logic.canUndo())
        type("ok")
        assertTrue(logic.undo())
        assertTrue(ed.text.endsWith("p"), "the newest step is held again")
        assertFalse(logic.canUndo(), "and nothing from before the big one")
    }

    @Test
    fun textChangedByTheAppIsNeverOverwritten() {
        val (ed, _) = field()
        type("message sent")
        // the chat app empties its field after sending and says so
        ed.text.setLength(0)
        ed.userMovesCursor(0)
        logic.onSelectionUpdate(0, 0, -1, -1)
        ed.text.append("new")
        ed.userMovesCursor(3)
        logic.onSelectionUpdate(3, 3, -1, -1)
        assertFalse(logic.undo(), "the text the undo expects is gone")
        assertEquals("new|", ed.dump())
        assertFalse(logic.canUndo(), "and the history with it")
    }

    @Test
    fun theCaretMovedElsewhereStillUndoesTheRightText() {
        val (ed, _) = field()
        type("alpha beta")
        ed.userMovesCursor(2)
        logic.onSelectionUpdate(2, 2, -1, -1)
        assertTrue(logic.undo())
        assertEquals("alpha |", ed.dump())
    }

    @Test
    fun aCaretMoveEndsTheWordsStep() {
        val (ed, _) = field()
        type("one two ")
        ed.userMovesCursor(0)
        logic.onSelectionUpdate(0, 0, -1, -1)
        type("X")
        assertEquals("Xone two ", ed.text.toString())
        assertTrue(logic.undo())
        assertEquals("one two ", ed.text.toString())
        assertTrue(logic.undo())
        assertEquals("one |", ed.dump())
    }

    @Test
    fun aPauseStartsANewStep() {
        val (ed, _) = field()
        type("abc")
        now += EditHistory.PAUSE_MS + 1
        type("def")
        assertTrue(logic.undo())
        assertEquals("abc|", ed.dump())
    }

    @Test
    fun anythingNewDropsTheRedo() {
        val (ed, _) = field()
        type("one two")
        logic.undo()
        assertTrue(logic.canRedo())
        type("x")
        assertFalse(logic.canRedo())
        assertEquals("one x|", ed.dump().replace("[", "").replace("]", ""))
    }

    @Test
    fun theFieldsActionForgetsTheHistory() {
        val ed = FakeTextEditor()
        val h = EditHistory(ed) { now }
        logic.startInput(h, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH, null, 0))
        type("search me")
        assertTrue(h.canUndo())
        logic.onEnter()
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), ed.actions)
        assertFalse(logic.canUndo())
    }

    @Test
    fun aDeletionIsOnlyPutBackWhereTheTextBeforeItIsTheSame() {
        val (ed, _) = field("abc def")
        logic.onSelectionUpdate(7, 7, -1, -1)
        backspace(3)
        // the app rewrites the text before the caret
        ed.text.replace(0, 3, "xyz")
        logic.onSelectionUpdate(4, 4, -1, -1)
        assertFalse(logic.undo())
        assertEquals("xyz ", ed.text.toString())
    }

    @Test
    fun withoutAHistoryThereIsNothingToUndo() {
        val ed = FakeTextEditor("abc")
        logic.startInput(ed, profile)
        type("de")
        assertFalse(logic.canUndo())
        assertFalse(logic.undo())
        assertEquals("abcde", ed.text.toString())
    }

    @Test
    fun theHistoryCanBeHandedToTheSameFieldAfterAFold() {
        val (ed, h) = field()
        type("folded ")
        logic.finishInput()
        val again = FakeTextEditor(ed.text.toString())
        again.capsEnabled = false
        h.reattach(again)
        logic.startInput(h, profile)
        assertTrue(logic.undo())
        assertEquals("|", again.dump())
    }

    @Test
    fun typingAsksTheFieldNothingMoreThanWithoutAHistory() {
        fun run(withHistory: Boolean): List<String> {
            val ed = FakeTextEditor("Some text. ")
            ed.capsEnabled = false
            logic.startInput(if (withHistory) EditHistory(ed) { now } else ed, profile)
            type("quick brown fox jumps")
            backspace(2)
            type("ed over")
            return ed.calls.toList()
        }
        val with = run(true)
        // what follows the caret is read once, where typing starts (each undo checks it is still there); never again per key
        assertEquals(1, with.count { it.startsWith("textAfter") }, "$with")
        assertEquals(run(false), with.filterNot { it.startsWith("textAfter") })
    }

    @Test
    fun anEmojiIsTakenBackWhole() {
        val (ed, _) = field()
        assertTrue(logic.insertEmoji("👍"))
        assertTrue(logic.undo())
        assertEquals("|", ed.dump())
    }

    @Test
    fun theHistoryKeepsItsSizeInBounds() {
        val (_, h) = field()
        repeat(EditHistory.MAX_ENTRIES + 20) {
            now += EditHistory.PAUSE_MS + 1
            type("w ")
        }
        var n = 0
        while (h.canUndo() && h.undo()) n++
        assertTrue(n <= EditHistory.MAX_ENTRIES, "$n steps kept")
    }
}
