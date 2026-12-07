package io.github.namanwtf.kaon.ime

import android.text.InputType
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the typing logic tells "Learn how you type": how each word ended (as typed? a real word?), and every change of the text
 * that was not typing a word (a backspace, an undo, the cursor moved), so a word changed afterwards is not learned.
 */
class InputLogicTouchHooksTest {
    private class Provider : SuggestionProvider {
        val words = setOf("hello", "test", "world")
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            if (request.composing == "tesy") listOf(Candidate("tesy", CandidateKind.TYPED), Candidate("test", CandidateKind.CORRECTION, autoCorrect = request.allowAutoCorrect)) else emptyList()
        override fun knowsWord(word: String, languageId: String) = word.lowercase() in words
    }

    private class Recorder : InputLogic.Listener {
        val finished = ArrayList<String>()
        var elsewhere = 0
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
        override fun onWordFinished(typed: String, asTyped: Boolean, known: Boolean) { finished += "$typed:$asTyped:$known" }
        override fun onTextChangedElsewhere() { elsewhere++ }
    }

    private var now = 10_000L
    private val recorder = Recorder()
    private val logic = InputLogic(Provider(), recorder) { now }

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
        now += 200
    }

    @Test
    fun aWordSaysWhetherItIsARealWord() {
        logic.config.autoCorrect = false
        logic.startInput(FakeTextEditor(), InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0))
        type("hello hrllo ")
        assertEquals(listOf("hello:true:true", "hrllo:true:false"), recorder.finished)
    }

    @Test
    fun backspaceUndoAndAMovedCursorAreReported() {
        logic.config.autoCorrect = false
        val ed = FakeTextEditor()
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0))
        type("hello ")
        assertEquals(0, recorder.elsewhere, "typing a word is not a change elsewhere")
        // the user taps into the text
        now += 1_000
        ed.finishComposingText()
        ed.selStart = 1
        ed.selEnd = 1
        logic.onSelectionUpdate(1, 1, -1, -1)
        assertEquals(1, recorder.elsewhere, "the cursor moved")
        logic.onDelete(0)
        assertEquals(2, recorder.elsewhere, "a backspace")
    }

    @Test
    fun aWordReplacedByAPickedCorrectionEndsAsNotTyped() {
        logic.config.autoCorrect = false
        logic.startInput(FakeTextEditor(), InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0))
        type("tesy")
        logic.onCandidate(1) // "test"
        assertEquals(listOf("tesy:false:false"), recorder.finished)
    }

    @Test
    fun anUndoIsReported() {
        logic.startInput(FakeTextEditor(), InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0))
        type("tesy ")
        assertEquals(listOf("tesy:false:false"), recorder.finished, "auto-corrected")
        val offer = kotlin.test.assertNotNull(logic.undoOffer())
        val before = recorder.elsewhere
        logic.performUndo(offer)
        assertEquals(before + 1, recorder.elsewhere)
    }
}
