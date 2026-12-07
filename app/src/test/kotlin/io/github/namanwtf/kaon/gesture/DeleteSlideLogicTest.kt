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
 *
 * Most cases type their last word first, as a user does: the touch-down then deletes from the word being typed, which the
 * keyboard knows without asking the field, and a slide takes that delete back. A plain backspace sent to the field (the caret
 * after committed text) is not known: it stands as a tap's, and the slide works on the text as that delete left it (see the
 * "plain backspace" cases below; the touch-down asks the field nothing before it deletes, as in 0.1.6).
 */
class DeleteSlideLogicTest {

    private class Provider : SuggestionProvider {
        val committed = ArrayList<String>()
        val asked = ArrayList<String>()
        var respond: (SuggestionRequest) -> List<Candidate> = { emptyList() }
        override fun suggest(request: SuggestionRequest): List<Candidate> { asked += request.composing; return respond(request) }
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
    /** A field holding [before] and then [word] typed by the user (composing), the caret after it. */
    private fun typedField(before: String, word: String): FakeTextEditor {
        val ed = FakeTextEditor(before)
        logic.startInput(ed, profile())
        type(word)
        return ed
    }

    private fun downAndSlide() {
        assertTrue(logic.armDeleteSlide())
        logic.onDelete(0)
        assertTrue(logic.beginDeleteSlide())
    }

    @Test
    fun eachUnitSelectsOneMoreWordOfTheTextAsItWasAtTouchDown() {
        val ed = typedField("one two, ", "three")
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
        assertEquals("one two, [three|]", ed.dump(), "and a lift there deletes nothing at all (the word is being typed again)")
    }

    @Test
    fun theSelectionStopsGrowingAtTheStartOfTheText() {
        val ed = typedField("one ", "two")
        downAndSlide()
        assertEquals(7, logic.selectForDeleteSlide(2))
        assertEquals(7, logic.selectForDeleteSlide(9))
        assertEquals("one two", ed.selected())
    }

    @Test
    fun theLiftDeletesInOneStepAndUndoPutsItBack() {
        val ed = typedField("say hello there ", "friend")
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
        val ed = typedField("keep all of ", "this")
        downAndSlide()
        logic.selectForDeleteSlide(3)
        assertFalse(logic.endDeleteSlide(delete = false))
        assertEquals("keep all of [this|]", ed.dump(), "the character the touch-down deleted is back too")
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
        val ed = FakeTextEditor("hi 👍🏽 ") // the touch-down deletes the space (a plain backspace, which stands)
        logic.startInput(ed, profile())
        downAndSlide()
        logic.selectForDeleteSlide(1)
        assertEquals("👍🏽", ed.selected())
    }

    @Test
    fun inAPasswordFieldItGoesByCharacterAndNothingIsKeptForUndo() {
        // 0.1.7 review: nothing of a password is read before the touch-down's delete, so that delete (one character, a plain
        // backspace) stands as a tap's and the slide goes on from there (it used to put that character back first)
        val ed = FakeTextEditor("secret pass")
        logic.startInput(ed, profile(password))
        downAndSlide()
        assertEquals("secret pas|", ed.dump())
        logic.selectForDeleteSlide(1)
        assertEquals("s", ed.selected())
        logic.selectForDeleteSlide(3)
        assertEquals("pas", ed.selected())
        assertTrue(logic.endDeleteSlide(delete = true))
        assertEquals("secret |", ed.dump())
        assertFalse(logic.canUndoWordDeletion(), "the deleted part of a password is not kept")
        assertTrue(provider.committed.isEmpty())
        assertEquals(0, logic.deleteSlideHeldChars, "nothing of the password is held once the touch is over")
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
        val ed = typedField("one ", "two")
        ed.setSelectionWorks = false
        downAndSlide()
        assertEquals(0, logic.selectForDeleteSlide(1))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("one [two|]", ed.dump(), "the text as it was, the word being typed again")
    }

    @Test
    fun aFieldThatIgnoresTheSelectionHasNothingDeleted() {
        val ed = typedField("one two ", "three")
        ed.ignoresSetSelection = true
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
        val ed = typedField("one two ", "three")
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
        val ed = typedField("one two ", "three")
        downAndSlide()
        // the app rewrote the text between the touch-down and the first word
        ed.text.setLength(0)
        ed.text.append("something else entirely")
        ed.userMovesCursor(23)
        assertEquals(0, logic.selectForDeleteSlide(1))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("something else entirely|", ed.dump())
    }

    // ---- 0.1.7 bug hunt ----

    @Test
    fun aHoldRepeatEndsTheArmingSoNothingTheRepeatErasedEverComesBack() {
        // the finger held delete (the repeat erased a lot), then drifted left: 0.1.7 used to put back everything since touch-down
        for (typedLast in listOf(false, true)) {
            val ed = if (typedLast) typedField("one two three ", "four") else FakeTextEditor("one two three four").also { logic.startInput(it, profile()) }
            assertTrue(logic.armDeleteSlide())
            logic.onDelete(0)
            for (i in 1..8) logic.onDelete(i)
            val afterRepeat = ed.text.toString()
            assertEquals("one two ", afterRepeat.take(8))
            assertFalse(logic.beginDeleteSlide(), "no slide starts once the repeat fired")
            assertEquals(0, logic.selectForDeleteSlide(1))
            assertEquals(0, logic.selectForDeleteSlide(3))
            assertFalse(logic.endDeleteSlide(delete = false))
            assertEquals(afterRepeat, ed.text.toString(), "nothing the repeat erased came back (typed last: $typedLast)")
            assertEquals(0, logic.deleteSlideHeldChars)
        }
    }

    @Test
    fun aDictationThatFinishesDuringASlideLandsAtTheCaretAndReplacesNothing() {
        val ed = typedField("keep one ", "two")
        downAndSlide()
        logic.selectForDeleteSlide(2)
        assertEquals("one two", ed.selected())
        assertTrue(logic.insertDictation("hello"))
        assertEquals("keep one two hello |", ed.dump(), "the slide was cancelled first: its words are back, the transcript follows")
        // the finger is still on the glass: its moves and its lift do nothing more
        assertEquals(0, logic.selectForDeleteSlide(3))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("keep one two hello |", ed.dump())
        logic.onDelete(0)
        assertEquals("keep one two|", ed.dump(), "one backspace still takes the whole dictation (and the space before it) back")
    }

    /**
     * "so happy for the birthday", a slide over two words, and a second finger taps the bar: [tap] must not replace the two
     * selected words (they would be gone with no undo). The slide is cancelled first and the tap lands at the caret.
     */
    private fun tapDuringSlide(tap: (FakeTextEditor) -> Unit): FakeTextEditor {
        val ed = typedField("so happy for the ", "birthday")
        downAndSlide()
        logic.selectForDeleteSlide(2)
        assertEquals("the birthday", ed.selected())
        tap(ed)
        assertTrue(ed.text.startsWith("so happy for the birthday"), "the selected words are still there: ${ed.dump()}")
        // the finger is still on the glass: its moves and its lift do nothing more
        assertEquals(0, logic.selectForDeleteSlide(3))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertTrue(ed.text.startsWith("so happy for the birthday"), ed.dump())
        return ed
    }

    @Test
    fun aSuggestedEmojiTappedDuringASlideGoesAfterTheWordsInsteadOfReplacingThem() {
        val ed = tapDuringSlide { assertTrue(logic.insertEmoji("🎂", suggestion = true)) }
        assertEquals("so happy for the birthday 🎂 |", ed.dump())
    }

    @Test
    fun anEmojiOfThePanelTappedDuringASlideReplacesNothing() {
        val ed = tapDuringSlide { assertTrue(logic.insertEmoji("🎉")) }
        assertEquals("so happy for the birthday🎉|", ed.dump())
    }

    @Test
    fun theCopiedTextTappedDuringASlideIsPastedAtTheCaret() {
        val ed = tapDuringSlide { assertTrue(logic.pasteText(" party")) }
        assertEquals("so happy for the birthday party|", ed.dump())
    }

    @Test
    fun aWordOfTheBarTappedDuringASlideReplacesOnlyTheWordBeingTyped() {
        provider.respond = { r -> if (r.composing.startsWith("birthda")) listOf(Candidate("birthdays", io.github.namanwtf.kaon.ime.CandidateKind.COMPLETION)) else emptyList() }
        val ed = tapDuringSlide { logic.onCandidate(0) }
        assertEquals("so happy for the birthdays |", ed.dump())
    }

    @Test
    fun aFlickWordDuringASlideReplacesOnlyTheWordBeingTyped() {
        val ed = typedField("so happy for the ", "birthday")
        downAndSlide()
        logic.selectForDeleteSlide(2)
        logic.onFlickWord("party")
        assertEquals("so happy for the party |", ed.dump(), "the flick takes the word being typed, as without a slide")
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("so happy for the party |", ed.dump())
    }

    @Test
    fun aDictationDuringAClaimedSlideThatSelectedNothingYetIsInsertedNormally() {
        val ed = typedField("keep one ", "two")
        downAndSlide()
        assertTrue(logic.insertDictation("hello"))
        assertEquals("keep one tw hello |", ed.dump(), "the touch-down's delete stands, as a tap's")
        assertEquals(0, logic.selectForDeleteSlide(1))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("keep one tw hello |", ed.dump())
    }

    /** The calls [onDelete] makes to the field at touch-down, with and without the slide armed, on identical fields. */
    private fun touchDownCalls(armed: Boolean, setup: (InputLogic, FakeTextEditor) -> Unit): List<String> {
        val l = InputLogic(Provider(), Recorder()) { now }
        val ed = FakeTextEditor("say hello ")
        l.startInput(ed, profile())
        setup(l, ed)
        ed.calls.clear()
        if (armed) assertTrue(l.armDeleteSlide())
        l.onDelete(0)
        return ed.calls.toList()
    }

    @Test
    fun theTouchDownAsksTheFieldNothingMoreThanIn016() {
        val setups: List<Pair<String, (InputLogic, FakeTextEditor) -> Unit>> = listOf(
            "plain text" to { _, _ -> },
            "a word being typed" to { l, _ -> for (c in "there") l.onText(c.toString()) },
            "a swiped word" to { l, _ -> l.onSwipeWords(listOf("world")) },
            "a dictation" to { l, _ -> l.insertDictation("buy milk") },
        )
        for ((name, setup) in setups) {
            val plain = touchDownCalls(armed = false, setup)
            val armed = touchDownCalls(armed = true, setup)
            assertEquals(plain, armed, "$name: the delete is made exactly as without the slide")
            assertTrue(armed.none { it == "caret" || it == "textBefore:2048" }, "$name: $armed")
        }
    }

    @Test
    fun theFieldIsReadOnlyWhenTheSlideSelectsItsFirstWord() {
        val ed = typedField("one two ", "three")
        assertTrue(logic.armDeleteSlide())
        logic.onDelete(0)
        assertTrue(logic.beginDeleteSlide())
        ed.calls.clear()
        assertEquals(0, logic.selectForDeleteSlide(0))
        assertTrue(ed.calls.isEmpty(), "claimed, nothing selected yet: nothing read (${ed.calls})")
        logic.selectForDeleteSlide(1)
        assertEquals(1, ed.calls.count { it == "textBefore:2048" }, "${ed.calls}")
        ed.calls.clear()
        logic.selectForDeleteSlide(2)
        assertTrue(ed.calls.none { it.startsWith("textBefore") }, "read once per slide: ${ed.calls}")
        logic.endDeleteSlide(delete = false)
    }

    @Test
    fun nothingTheSlideReadOrNotedOutlivesTheTouch() {
        // a tap
        val ed = typedField("one two ", "three")
        assertTrue(logic.armDeleteSlide())
        logic.onDelete(0)
        logic.disarmDeleteSlide()
        assertEquals(0, logic.deleteSlideHeldChars)
        // a slide that deleted, and one that was cancelled
        for (delete in listOf(true, false)) {
            downAndSlide()
            logic.selectForDeleteSlide(2)
            assertTrue(logic.deleteSlideHeldChars > 0)
            logic.endDeleteSlide(delete)
            assertEquals(0, logic.deleteSlideHeldChars, "delete $delete")
        }
        // the field goes away in the middle of a slide
        type(" more")
        downAndSlide()
        logic.selectForDeleteSlide(1)
        logic.finishInput()
        assertEquals(0, logic.deleteSlideHeldChars)
        assertTrue(ed.text.isNotEmpty())
    }

    @Test
    fun aPlainBackspaceStandsAndTheSlideGoesOnFromThere() {
        // the caret after committed text: the touch-down sends a backspace to the field, which the keyboard does not read first
        val ed = FakeTextEditor("keep all of this")
        logic.startInput(ed, profile())
        downAndSlide()
        assertEquals("keep all of [thi|]", ed.dump(), "a tap's delete")
        logic.selectForDeleteSlide(1)
        assertEquals("thi", ed.selected())
        logic.selectForDeleteSlide(2)
        assertEquals("of thi", ed.selected())
        assertFalse(logic.endDeleteSlide(delete = false))
        assertEquals("keep all of [thi|]", ed.dump(), "cancelled: as the tap left it, the word being typed again")

        val ed2 = FakeTextEditor("keep all of this ")
        logic.startInput(ed2, profile())
        downAndSlide()
        logic.selectForDeleteSlide(1)
        assertEquals("this", ed2.selected())
        assertTrue(logic.endDeleteSlide(delete = true))
        assertEquals("keep all of |", ed2.dump(), "the word and its space are gone, as one slide unit deletes them")
    }

    @Test
    fun anEditBetweenTheTouchDownAndTheFirstWordAbandonsTheSlide() {
        val ed = typedField("one two ", "three")
        assertTrue(logic.armDeleteSlide())
        logic.onDelete(0)
        logic.onText("x") // a second finger typed before the slide began
        assertTrue(logic.beginDeleteSlide())
        assertEquals(0, logic.selectForDeleteSlide(1))
        assertFalse(logic.endDeleteSlide(delete = true))
        assertEquals("one two [threx|]", ed.dump(), "nothing put back in the wrong place, nothing deleted")
    }
}
