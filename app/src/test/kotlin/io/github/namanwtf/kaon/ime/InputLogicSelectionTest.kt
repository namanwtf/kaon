package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How the typing logic reacts to the editor's selection reports: its own echo, late reports, and real moves. */
class InputLogicSelectionTest {

    private class Provider : SuggestionProvider {
        var respond: (SuggestionRequest) -> List<Candidate> = { emptyList() }
        val requests = ArrayList<SuggestionRequest>()
        override fun suggest(request: SuggestionRequest): List<Candidate> {
            requests += request
            return respond(request)
        }
    }

    private class Recorder : InputLogic.Listener {
        var suggestions: List<Candidate> = emptyList()
        var shift = AutoShift.NONE
        override fun onSuggestions(candidates: List<Candidate>) { suggestions = candidates }
        override fun onAutoShift(shift: AutoShift) { this.shift = shift }
    }

    private var now = 10_000L
    private val provider = Provider()
    private val recorder = Recorder()
    private val logic = InputLogic(provider, recorder) { now }

    private fun profile(inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
        InputProfile.from(inputType, 0, null, 0)

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    /** The user (or the app) moved the cursor of [ed] to [pos]. */
    private fun moveCursor(ed: FakeTextEditor, pos: Int) {
        now += 1_000 // well after the previous edit: this cannot be a late report of ours
        ed.finishComposingText()
        ed.selStart = pos
        ed.selEnd = pos
        logic.onSelectionUpdate(pos, pos, -1, -1)
    }

    // ---- R1: the flags that depend on the text before the cursor ----

    @Test
    fun theAutoSpaceAfterAPickedSuggestionIsForgottenWhenTheCursorMoves() {
        val ed = FakeTextEditor("ab cd")
        provider.respond = { r -> if (r.composing.isEmpty()) listOf(Candidate("hello", CandidateKind.NEXT_WORD)) else emptyList() }
        logic.startInput(ed, profile())
        logic.onCandidate(0)
        assertEquals("ab cd hello |", ed.dump())
        moveCursor(ed, 3) // tap after "ab "
        logic.onText(".")
        assertEquals("ab .|cd hello ", ed.dump()) // the space before the cursor is still there
    }

    @Test
    fun theSwipeUndoIsForgottenWhenTheCursorMoves() {
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        logic.onSwipeWords(listOf("hello", "hells"))
        moveCursor(ed, 0)
        moveCursor(ed, 6) // back after "hello " by tapping
        logic.onDelete(0) // an ordinary backspace, not the undo of the swipe
        assertEquals("[hello|]", ed.dump())
    }

    @Test
    fun theDoubleSpaceWindowEndsWhenTheCursorMoves() {
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("ab ")
        moveCursor(ed, 0)
        moveCursor(ed, 3)
        now += 100
        logic.onSpace()
        assertEquals("ab  |", ed.dump(), "no full stop after a cursor move")
    }

    // ---- R2: late reports ----

    @Test
    fun aLateReportForAnOlderStateDoesNotDropTheWordBeingTyped() {
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("h")
        type("e")
        now += 20
        logic.onSelectionUpdate(1, 1, 0, 1) // the report for "h" arrives after "he" was typed
        assertTrue(logic.isComposing)
        assertEquals("he", logic.composingText)
        assertEquals("[he|]", ed.dump())
        logic.onSelectionUpdate(2, 2, 0, 2)
        assertEquals("he", logic.composingText)
    }

    @Test
    fun aReportForAnOldStateLongAfterwardsIsARealMove() {
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("h")
        type("e")
        now += InputLogic.STALE_REPORT_MS + 1
        logic.onSelectionUpdate(1, 1, 0, 1)
        assertFalse(logic.isComposing)
    }

    @Test
    fun anEchoOfOurOwnEditsNeverResetsAnything() {
        val ed = FakeTextEditor("")
        provider.respond = { r -> if (r.composing.isEmpty()) listOf(Candidate("hello", CandidateKind.NEXT_WORD)) else emptyList() }
        logic.startInput(ed, profile())
        logic.onCandidate(0)
        logic.onSelectionUpdate(6, 6, -1, -1)
        logic.onText(".") // smart punctuation still removes the auto space
        assertEquals("hello.|", ed.dump())
    }

    @Test
    fun aMoveToWhereTheFieldStartedIsStillAMove() {
        val ed = FakeTextEditor("ab")
        logic.startInput(ed, profile())
        type("x")
        assertEquals("ab[x|]", ed.dump())
        logic.onSelectionUpdate(2, 2, -1, -1) // back to where it began: the base state is never a late echo
        assertFalse(logic.isComposing)
    }

    // ---- R3: the app changes the text ----

    @Test
    fun capitalisationFollowsTheTextWhenTheAppClearsTheField() {
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("hi ")
        assertEquals(AutoShift.NONE, recorder.shift)
        ed.text.setLength(0)
        ed.selStart = 0
        ed.selEnd = 0
        logic.onSelectionUpdate(0, 0, -1, -1)
        assertEquals(AutoShift.ONCE, recorder.shift)
    }

    @Test
    fun suggestionsFollowTheCursorWhenTheUserMovesWithoutComposing() {
        val ed = FakeTextEditor("ab cd")
        provider.respond = { r ->
            if (r.composing.isEmpty()) listOf(Candidate("after:" + r.previousWords.lastOrNull(), CandidateKind.NEXT_WORD)) else emptyList()
        }
        logic.startInput(ed, profile())
        assertEquals("after:cd", recorder.suggestions.single().text)
        moveCursor(ed, 2)
        assertEquals("after:ab", recorder.suggestions.single().text)
    }

    // ---- binder traffic ----

    @Test
    fun theTextBeforeTheCursorIsReadOncePerWordNotOncePerKey() {
        val ed = FakeTextEditor("so far ")
        logic.startInput(ed, profile())
        val before = ed.textBeforeCalls
        type("wonderful")
        assertTrue(ed.textBeforeCalls - before <= 2, "read ${ed.textBeforeCalls - before} times for nine letters")
        assertEquals(listOf("so", "far"), provider.requests.last().previousWords)
        assertEquals("wonderful", provider.requests.last().composing)
    }

    // ---- unknown cursor ----

    private class UnknownSelectionEditor(private val d: FakeTextEditor) : TextEditor by d {
        var synced = 0
        override fun expectedSelection(out: IntArray) = false
        override fun syncSelection(selStart: Int, selEnd: Int, compStart: Int, compEnd: Int) { synced++ }
    }

    /** Like the real editor: knows where the cursor is until an editor action runs, then not until the field reports. */
    private class ActionAwareEditor(val d: FakeTextEditor) : TextEditor by d {
        var known = true
        var synced = 0
        override fun performEditorAction(actionId: Int): Boolean {
            known = false
            return d.performEditorAction(actionId)
        }
        override fun expectedSelection(out: IntArray) = known && d.expectedSelection(out)
        override fun syncSelection(selStart: Int, selEnd: Int, compStart: Int, compEnd: Int) {
            known = true
            synced++
        }
    }

    @Test
    fun theFirstReportWhenTheFieldNeverSaidWhereItsCursorIsIsTakenAsTheTruth() {
        val fake = FakeTextEditor("")
        val ed = UnknownSelectionEditor(fake)
        provider.respond = { r -> if (r.composing.isEmpty()) listOf(Candidate("hello", CandidateKind.NEXT_WORD)) else emptyList() }
        logic.startInput(ed, profile())
        logic.onCandidate(0)
        logic.onSelectionUpdate(6, 6, -1, -1)
        assertEquals(1, ed.synced)
        // nothing tells this apart from a move, so what depended on the old position is forgotten
        logic.onText(".")
        assertEquals("hello .|", fake.dump())
    }

    @Test
    fun capitalisationFollowsTheTextWhenTheAppClearsTheFieldAfterAnEditorAction() {
        val fake = FakeTextEditor("")
        val ed = ActionAwareEditor(fake)
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_SEND, null, 0))
        type("hi")
        logic.onEnter() // Send
        assertEquals(listOf(EditorInfo.IME_ACTION_SEND), fake.actions)
        assertFalse(ed.known)
        assertEquals(AutoShift.NONE, recorder.shift)
        fake.text.setLength(0) // the app clears the field after sending
        fake.selStart = 0
        fake.selEnd = 0
        logic.onSelectionUpdate(0, 0, -1, -1)
        assertTrue(ed.known)
        assertEquals(AutoShift.ONCE, recorder.shift)
        assertEquals(1, ed.synced)
    }

    @Test
    fun suggestionsAndFlagsAreRefreshedAfterAnActionToo() {
        val fake = FakeTextEditor("")
        val ed = ActionAwareEditor(fake)
        provider.respond = { r -> if (r.composing.isEmpty()) listOf(Candidate("n:" + r.previousWords.lastOrNull(), CandidateKind.NEXT_WORD)) else emptyList() }
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND, null, 0))
        logic.onCandidate(0) // picks "n:null" and leaves an auto space behind
        logic.onEnter()
        fake.text.setLength(0)
        fake.text.append("ab ")
        fake.selStart = 3
        fake.selEnd = 3
        logic.onSelectionUpdate(3, 3, -1, -1)
        assertEquals("n:ab", recorder.suggestions.single().text)
        logic.onText(".") // the old auto space flag must not eat the space of the new text
        assertEquals("ab .|", fake.dump())
    }

    @Test
    fun anActionFollowedByAnEchoOfAnUnchangedFieldKeepsTheWordBeingTyped() {
        val fake = FakeTextEditor("")
        val ed = ActionAwareEditor(fake)
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_NEXT, null, 0))
        type("ab")
        logic.onEnter()
        type("c")
        logic.onSelectionUpdate(3, 3, 2, 3) // the report that fits the new word
        assertTrue(logic.isComposing)
        assertEquals("c", logic.composingText)
    }

    // ---- web views report no composing region ----

    @Test
    fun aReportWithoutAComposingRegionAtOurCursorIsAnEchoNotAMove() {
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("he")
        logic.onSelectionUpdate(2, 2, -1, -1) // a web view that never says what is composing
        assertTrue(logic.isComposing)
        assertEquals("he", logic.composingText)
        assertEquals("[he|]", ed.dump())
        type("y")
        assertEquals("hey", logic.composingText)
    }

    @Test
    fun aReportWithoutAComposingRegionElsewhereIsStillAMove() {
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("he")
        logic.onSelectionUpdate(0, 0, -1, -1)
        assertFalse(logic.isComposing)
    }

    // ---- our own cursor moves ----

    @Test
    fun movingTheCursorOurselvesEndsTheWordAndRefreshesEverything() {
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("hello wor")
        assertTrue(logic.isComposing)
        logic.moveCursor(-4)
        assertFalse(logic.isComposing)
        assertEquals("hello| wor", ed.dump().replace("[", "").replace("]", ""))
        // the report of that move is the field's truth, and flags from before are gone
        logic.onSelectionUpdate(5, 5, -1, -1)
        logic.onText(".")
        assertEquals("hello.| wor", ed.dump())
    }

    // ---- the real editor's bookkeeping ----

    /** An InputConnection that accepts everything and does nothing. */
    private fun silentConnection(): InputConnection =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(InputConnection::class.java)) { _, m, _ ->
            when (m.returnType) {
                java.lang.Boolean.TYPE -> true
                Integer.TYPE -> 0
                else -> null
            }
        } as InputConnection

    private fun expected(e: InputConnectionEditor): List<Int>? {
        val out = IntArray(4)
        return if (e.expectedSelection(out)) out.toList() else null
    }

    @Test
    fun theRealEditorFollowsItsOwnEdits() {
        val e = InputConnectionEditor(silentConnection(), 0, 5, 5)
        assertEquals(listOf(5, 5, -1, -1), expected(e))
        e.setComposingText("he")
        assertEquals(listOf(7, 7, 5, 7), expected(e))
        e.setComposingText("hel")
        assertEquals(listOf(8, 8, 5, 8), expected(e))
        e.commitText("hello ")
        assertEquals(listOf(11, 11, -1, -1), expected(e))
        e.deleteSurroundingText(6, 0)
        assertEquals(listOf(5, 5, -1, -1), expected(e))
        e.setComposingText("x")
        e.finishComposingText()
        assertEquals(listOf(6, 6, -1, -1), expected(e))
    }

    @Test
    fun theRealEditorReplacesASelectionWithCommittedText() {
        val e = InputConnectionEditor(silentConnection(), 0, 2, 6)
        e.commitText("ab")
        assertEquals(listOf(4, 4, -1, -1), expected(e))
    }

    @Test
    fun theRealEditorKnowsNothingWithoutAnInitialSelectionOrAfterAnAction() {
        assertEquals(null, expected(InputConnectionEditor(silentConnection(), 0)))
        val e = InputConnectionEditor(silentConnection(), 0, 1, 1)
        e.performEditorAction(EditorInfo.IME_ACTION_DONE)
        assertEquals(null, expected(e))
        e.syncSelection(3, 3, -1, -1)
        assertEquals(listOf(3, 3, -1, -1), expected(e))
    }
}
