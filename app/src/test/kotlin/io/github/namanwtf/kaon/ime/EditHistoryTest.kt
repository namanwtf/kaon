package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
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

    private fun field(text: String = "", cursor: Int = text.length): Pair<FakeTextEditor, EditHistory> {
        val ed = FakeTextEditor(text, cursor)
        ed.capsEnabled = false
        val h = EditHistory(ed) { now }
        logic.startInput(h, profile)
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
        assertEquals("teh|", ed.dump(), "the correction is taken back, the typing stays")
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
        ed.select(4, 6)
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
        assertEquals(run(false), run(true))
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
