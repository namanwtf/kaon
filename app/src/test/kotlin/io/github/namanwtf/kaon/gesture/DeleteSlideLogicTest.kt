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

/** The typing side of "slide left from backspace": what is selected while the finger slides, and what the lift deletes. */
class DeleteSlideLogicTest {

    private class Provider : SuggestionProvider {
        val committed = ArrayList<String>()
        override fun suggest(request: SuggestionRequest) = emptyList<Candidate>()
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

    @Test
    fun eachUnitSelectsOneMoreWordAndSlidingBackGivesThemBack() {
        val ed = FakeTextEditor("one two, three")
        logic.startInput(ed, profile())
        assertTrue(logic.deleteSlideAvailable())
        assertTrue(logic.beginDeleteSlide())
        assertEquals(5, logic.selectForDeleteSlide(1))
        assertEquals("three", ed.selected())
        logic.selectForDeleteSlide(2)
        assertEquals(", three", ed.selected(), "the punctuation run is a unit of its own, as for delete word")
        logic.selectForDeleteSlide(3)
        assertEquals("two, three", ed.selected())
        logic.selectForDeleteSlide(2)
        assertEquals(", three", ed.selected())
        assertEquals(0, logic.selectForDeleteSlide(0))
        assertEquals("one two, three|", ed.dump(), "back at the start nothing is selected")
    }

    @Test
    fun theSelectionStopsGrowingAtTheStartOfTheText() {
        val ed = FakeTextEditor("one two")
        logic.startInput(ed, profile())
        logic.beginDeleteSlide()
        assertEquals(7, logic.selectForDeleteSlide(2))
        assertEquals(7, logic.selectForDeleteSlide(9))
        assertEquals("one two", ed.selected())
    }

    @Test
    fun theLiftDeletesInOneStepAndUndoPutsItBack() {
        val ed = FakeTextEditor("say hello there friend")
        logic.startInput(ed, profile())
        logic.beginDeleteSlide()
        logic.selectForDeleteSlide(2)
        assertTrue(logic.endDeleteSlide(delete = true))
        assertEquals("say hello |", ed.dump())
        assertEquals(1, ed.deletes, "one delete, not one per word")
        assertTrue(logic.canUndoWordDeletion())
        assertTrue(logic.undoWordDeletion())
        assertEquals("say hello there friend|", ed.dump())
    }

    @Test
    fun cancellingPutsTheCaretBackAndDeletesNothing() {
        val ed = FakeTextEditor("keep all of this")
        logic.startInput(ed, profile())
        logic.beginDeleteSlide()
        logic.selectForDeleteSlide(3)
        assertFalse(logic.endDeleteSlide(delete = false))
        assertEquals("keep all of this|", ed.dump())
        // and a lift with nothing selected (the finger came back) deletes nothing
        logic.beginDeleteSlide()
        logic.selectForDeleteSlide(1)
        logic.selectForDeleteSlide(0)
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("keep all of this|", ed.dump())
    }

    @Test
    fun theWordBeingTypedIsPartOfTheFirstUnitAndIsNotLearned() {
        val ed = FakeTextEditor()
        logic.startInput(ed, profile())
        for (ch in "good morn") if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
        provider.committed.clear()
        assertTrue(logic.beginDeleteSlide())
        logic.selectForDeleteSlide(1)
        assertEquals("morn", ed.selected())
        logic.endDeleteSlide(delete = true)
        assertEquals("good |", ed.dump())
        assertTrue(provider.committed.isEmpty(), "nothing learned from a word that was deleted")
    }

    @Test
    fun anEmojiOrASurrogatePairIsNeverSplit() {
        val ed = FakeTextEditor("hi 👍🏽")
        logic.startInput(ed, profile())
        logic.beginDeleteSlide()
        logic.selectForDeleteSlide(1)
        assertEquals("👍🏽", ed.selected())
    }

    @Test
    fun inAPasswordFieldItGoesByCharacterAndNothingIsKeptForUndo() {
        val ed = FakeTextEditor("secret pass")
        logic.startInput(ed, profile(password))
        assertTrue(logic.beginDeleteSlide())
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
        assertFalse(logic.deleteSlideAvailable())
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
        logic.beginDeleteSlide()
        assertEquals(0, logic.selectForDeleteSlide(1))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("one two|", ed.dump())
    }
}
