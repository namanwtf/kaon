package io.github.namanwtf.kaon.gesture

import android.text.InputType
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The typing side of "slide left from backspace": the touch-down (which deletes, as a tap does), what is selected while the
 * finger slides, what the lift deletes, and that a cancel puts everything back as it was.
 */
class DeleteSlideLogicTest {

    private class Provider : SuggestionProvider {
        val committed = ArrayList<String>()
        val asked = ArrayList<String>()
        override fun suggest(request: SuggestionRequest): List<Candidate> { asked += request.composing; return emptyList() }
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) { committed += word }
    }

    private class Recorder : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private var now = 10_000L
    private val provider = Provider()
    private val logic = InputLogic(provider, Recorder()) { now }

    private fun profile(inputType: Int = InputType.TYPE_CLASS_TEXT) = InputProfile.from(inputType, 0, null, 0)
    private val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun FakeTextEditor.selected() = text.substring(selStart, selEnd)

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    /** The finger goes down on delete (armed, then the tap's delete, as the view does it) and slides past the slop. */
    private fun downAndSlide() {
        assertTrue(logic.armDeleteSlide())
        logic.onDelete(0)
        assertTrue(logic.beginDeleteSlide())
    }

    @Test
    fun eachUnitSelectsOneMoreWordOfTheTextAsItWasAtTouchDown() {
        val ed = FakeTextEditor("one two, three")
        logic.startInput(ed, profile())
        downAndSlide()
        assertEquals("one two, thre", ed.text.toString(), "the touch-down deleted a character, as a tap")
        assertEquals(5, logic.selectForDeleteSlide(1))
        assertEquals("three", ed.selected(), "the first word is the whole word: the touch-down's delete was taken back")
        logic.selectForDeleteSlide(2)
        assertEquals(", three", ed.selected(), "the punctuation run is a unit of its own, as for delete word")
        logic.selectForDeleteSlide(3)
        assertEquals("two, three", ed.selected())
        logic.selectForDeleteSlide(2)
        assertEquals(", three", ed.selected())
        assertEquals(0, logic.selectForDeleteSlide(0))
        assertEquals("one two, three|", ed.dump(), "back at the start nothing is selected")
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("one two, three|", ed.dump(), "and a lift there deletes nothing at all")
    }

    @Test
    fun theSelectionStopsGrowingAtTheStartOfTheText() {
        val ed = FakeTextEditor("one two")
        logic.startInput(ed, profile())
        downAndSlide()
        assertEquals(7, logic.selectForDeleteSlide(2))
        assertEquals(7, logic.selectForDeleteSlide(9))
        assertEquals("one two", ed.selected())
    }

    @Test
    fun theLiftDeletesInOneStepAndUndoPutsItBack() {
        val ed = FakeTextEditor("say hello there friend")
        logic.startInput(ed, profile())
        downAndSlide()
        logic.selectForDeleteSlide(2)
        assertEquals("there friend", ed.selected())
        assertTrue(logic.endDeleteSlide(delete = true))
        assertEquals("say hello |", ed.dump())
        assertTrue(logic.canUndoWordDeletion())
        assertTrue(logic.undoWordDeletion())
        assertEquals("say hello there friend|", ed.dump(), "undo brings back exactly what the slide deleted")
    }

    @Test
    fun cancellingPutsBackTheTextAsItWasAtTouchDown() {
        val ed = FakeTextEditor("keep all of this")
        logic.startInput(ed, profile())
        downAndSlide()
        logic.selectForDeleteSlide(3)
        assertFalse(logic.endDeleteSlide(delete = false))
        assertEquals("keep all of this|", ed.dump(), "the character the touch-down deleted is back too")
    }

    @Test
    fun aSlideThatNeverSelectedAWordIsATap() {
        val ed = FakeTextEditor("keep all of this")
        logic.startInput(ed, profile())
        downAndSlide()
        assertEquals(0, logic.selectForDeleteSlide(0))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("keep all of thi", ed.text.toString(), "a tap that drifted: one character, as always")
        assertEquals(15, ed.cursor)
    }

    @Test
    fun aSwipedWordThatTheTouchDownRemovedIsNotLost() {
        val ed = FakeTextEditor()
        logic.startInput(ed, profile())
        type("hello ")
        logic.onSwipeWords(listOf("world"))
        assertEquals("hello world |", ed.dump())
        downAndSlide()
        assertEquals("hello |", ed.dump(), "the touch-down took the swiped word back, as one backspace does")
        logic.selectForDeleteSlide(1)
        assertEquals("world ", ed.selected(), "the slide works on the text as it was")
        assertFalse(logic.endDeleteSlide(delete = false))
        assertEquals("hello world |", ed.dump(), "cancelled: the swiped word is still there")
        logic.onDelete(0)
        assertEquals("hello |", ed.dump(), "and one backspace still takes the swiped word back, as before the slide")
    }

    @Test
    fun aSwipedWordDeletedByTheSlideCanBeUndone() {
        val ed = FakeTextEditor()
        logic.startInput(ed, profile())
        type("hello ")
        logic.onSwipeWords(listOf("world"))
        downAndSlide()
        logic.selectForDeleteSlide(2)
        assertEquals("hello world ", ed.selected())
        assertTrue(logic.endDeleteSlide(delete = true))
        assertEquals("|", ed.dump())
        assertTrue(logic.undoWordDeletion())
        assertEquals("hello world |", ed.dump())
    }

    @Test
    fun aDictationThatTheTouchDownRemovedComesBackOnCancel() {
        val ed = FakeTextEditor("Note: ")
        logic.startInput(ed, profile())
        assertTrue(logic.insertDictation("buy milk"))
        val dictated = ed.text.toString()
        downAndSlide()
        assertEquals("Note: |", ed.dump(), "one backspace removed the whole dictation")
        logic.selectForDeleteSlide(1)
        assertEquals(dictated, ed.text.toString())
        logic.endDeleteSlide(delete = false)
        assertEquals("$dictated|", ed.dump())
        logic.onDelete(0)
        assertEquals("Note: |", ed.dump(), "the next backspace still removes the whole dictation")
    }

    @Test
    fun theWordBeingTypedIsTheFirstUnitAndIsNotLearned() {
        val ed = FakeTextEditor()
        logic.startInput(ed, profile())
        type("good morn")
        provider.committed.clear()
        downAndSlide()
        logic.selectForDeleteSlide(1)
        assertEquals("morn", ed.selected(), "the whole word, the letter the touch-down deleted included")
        logic.endDeleteSlide(delete = true)
        assertEquals("good |", ed.dump())
        assertTrue(provider.committed.isEmpty(), "nothing learned from a word that was deleted")
    }

    @Test
    fun cancellingLeavesTheWordBeingTypedAsItWasWithItsSuggestions() {
        val ed = FakeTextEditor()
        logic.startInput(ed, profile())
        type("good morn")
        provider.committed.clear() // "good" was learned by its space
        downAndSlide()
        logic.selectForDeleteSlide(2)
        provider.asked.clear()
        logic.endDeleteSlide(delete = false)
        assertEquals("good [morn|]", ed.dump(), "the word is composing again, whole")
        assertTrue(logic.isComposing)
        assertEquals("morn", provider.asked.lastOrNull(), "its suggestions are back")
        type("ing")
        assertEquals("good [morning|]", ed.dump())
        assertTrue(provider.committed.isEmpty(), "the unfinished word is not learned by the cancelled slide")
    }

    @Test
    fun anEmojiOrASurrogatePairIsNeverSplit() {
        val ed = FakeTextEditor("hi 👍🏽")
        logic.startInput(ed, profile())
        downAndSlide()
        logic.selectForDeleteSlide(1)
        assertEquals("👍🏽", ed.selected())
    }

    @Test
    fun inAPasswordFieldItGoesByCharacterAndNothingIsKeptForUndo() {
        val ed = FakeTextEditor("secret pass")
        logic.startInput(ed, profile(password))
        downAndSlide()
        logic.selectForDeleteSlide(1)
        assertEquals("s", ed.selected())
        logic.selectForDeleteSlide(3)
        assertEquals("ass", ed.selected())
        assertTrue(logic.endDeleteSlide(delete = true))
        assertEquals("secret p|", ed.dump())
        assertFalse(logic.canUndoWordDeletion(), "the deleted part of a password is not kept")
        assertTrue(provider.committed.isEmpty())
    }

    @Test
    fun aFieldWithASelectionKeepsTheOldBehaviour() {
        val ed = FakeTextEditor("pick some words")
        logic.startInput(ed, profile())
        ed.select(5, 9)
        assertFalse(logic.armDeleteSlide())
        assertFalse(logic.beginDeleteSlide())
        assertEquals(0, logic.selectForDeleteSlide(2))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("some", ed.selected(), "the user's selection is untouched")
        assertTrue(ed.selectionsSet.isEmpty())
    }

    @Test
    fun anEditorThatCannotSelectSelectsNothingAndDeletesNothing() {
        val ed = FakeTextEditor("one two")
        ed.setSelectionWorks = false
        logic.startInput(ed, profile())
        downAndSlide()
        assertEquals(0, logic.selectForDeleteSlide(1))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("one two|", ed.dump())
    }

    @Test
    fun aFieldThatIgnoresTheSelectionHasNothingDeleted() {
        val ed = FakeTextEditor("one two three")
        ed.ignoresSetSelection = true
        logic.startInput(ed, profile())
        downAndSlide()
        logic.selectForDeleteSlide(2)
        assertFalse(logic.endDeleteSlide(delete = true), "the field's selection is not the one the slide made")
        assertEquals("one two three|", ed.dump())
    }

    // ---- the text changes under the slide ----

    @Test
    fun theAppChangingTheFieldAbandonsTheSlide() {
        val ed = FakeTextEditor("one two three")
        logic.startInput(ed, profile())
        downAndSlide()
        logic.selectForDeleteSlide(2)
        // the app clears the field and writes something else, and reports it
        ed.text.setLength(0)
        ed.text.append("new")
        ed.userMovesCursor(3)
        logic.onSelectionUpdate(3, 3, -1, -1)
        assertEquals(0, logic.selectForDeleteSlide(3), "abandoned: nothing more is selected")
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("new|", ed.dump(), "nothing of the new text is deleted")
    }

    @Test
    fun aChangeNotYetReportedIsCaughtAtTheLift() {
        val ed = FakeTextEditor("one two three")
        logic.startInput(ed, profile())
        downAndSlide()
        logic.selectForDeleteSlide(1)
        // another touch typed over the selection before the field reported anything: "one two x"
        ed.text.replace(ed.selStart, ed.selEnd, "x")
        ed.select(9, 9)
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("one two x|", ed.dump(), "the stale selection is not deleted")

        val ed2 = FakeTextEditor("one two three")
        logic.startInput(ed2, profile())
        downAndSlide()
        logic.selectForDeleteSlide(2)
        // the selection is where the slide put it, but the text in it changed
        ed2.text.replace(4, 13, "TWO THREE")
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("one TWO THREE", ed2.text.toString())
    }

    @Test
    fun theFieldsLateReportOfTheTouchDownDeleteIsNotAChange() {
        val ed = FakeTextEditor("one two three")
        logic.startInput(ed, profile())
        downAndSlide() // the caret is at 12 after the touch-down, and "thre" is the word being typed again
        logic.selectForDeleteSlide(1)
        now += 40
        logic.onSelectionUpdate(12, 12, 8, 12) // the report of the touch-down's delete arrives only now
        logic.onSelectionUpdate(8, 13, -1, -1) // and that of the selection
        assertTrue(logic.endDeleteSlide(delete = true))
        assertEquals("one two |", ed.dump())
    }

    @Test
    fun aTextThatChangedBeforeTheFirstWordIsNotTouched() {
        val ed = FakeTextEditor("one two three")
        logic.startInput(ed, profile())
        downAndSlide()
        // the app rewrote the text between the touch-down and the first word
        ed.text.setLength(0)
        ed.text.append("something else entirely")
        ed.userMovesCursor(23)
        assertEquals(0, logic.selectForDeleteSlide(1))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("something else entirely|", ed.dump())
    }
}
