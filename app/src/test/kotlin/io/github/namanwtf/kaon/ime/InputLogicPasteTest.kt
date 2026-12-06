package io.github.namanwtf.kaon.ime

import android.text.InputType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pasting the copied text the strip offers: one edit at the cursor, never learned, and it counts as an edit. */
class InputLogicPasteTest {
    private class Provider : SuggestionProvider {
        val committed = ArrayList<String>()
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            if (request.composing.isEmpty()) emptyList() else listOf(Candidate(request.composing, CandidateKind.TYPED))

        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
            committed += word
        }
    }

    private class Recorder : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private val provider = Provider()
    private val logic = InputLogic(provider, Recorder()) { 10_000L }
    private val profile = InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0)

    @Test
    fun theTextGoesInAtTheCursorAsOneEditAndIsNotLearned() {
        val ed = FakeTextEditor()
        logic.startInput(ed, profile)
        val before = logic.edits
        assertTrue(logic.pasteText("See you at five"))
        assertEquals("See you at five|", ed.dump())
        assertEquals(before + 1, logic.edits)
        assertEquals(1, ed.maxBatchDepth)
        assertTrue(provider.committed.isEmpty(), "pasted text is never learned: ${provider.committed}")
    }

    @Test
    fun aWordBeingTypedIsFinishedFirstAndASelectionIsReplaced() {
        val ed = FakeTextEditor()
        logic.startInput(ed, profile)
        for (c in "Hi ") if (c == ' ') logic.onSpace() else logic.onText(c.toString())
        for (c in "the") logic.onText(c.toString())
        logic.pasteText("!")
        assertFalse(logic.isComposing)
        assertTrue(ed.dump().startsWith("Hi the!"), ed.dump())

        val e2 = FakeTextEditor("replace me please")
        logic.startInput(e2, profile)
        e2.select(8, 10)
        logic.pasteText("you")
        assertEquals("replace you| please", e2.dump())
    }

    @Test
    fun withoutAFieldOrTextNothingHappens() {
        assertFalse(logic.pasteText("x"))
        val ed = FakeTextEditor()
        logic.startInput(ed, profile)
        assertFalse(logic.pasteText(""))
        assertEquals("|", ed.dump())
    }

    @Test
    fun typingCountsAsEditsAndMovingTheCursorDoesNot() {
        val ed = FakeTextEditor("abc def")
        logic.startInput(ed, profile)
        val start = logic.edits
        ed.userMovesCursor(2)
        logic.onSelectionUpdate(2, 2, -1, -1)
        assertEquals(start, logic.edits, "a cursor move is no edit")
        logic.onText("x")
        assertTrue(logic.edits > start)
    }
}
