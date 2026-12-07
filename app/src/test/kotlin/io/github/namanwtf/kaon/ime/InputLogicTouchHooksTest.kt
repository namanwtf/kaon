package io.github.namanwtf.kaon.ime

import android.text.InputType
import io.github.namanwtf.kaon.keyboard.touch.TouchKeys
import io.github.namanwtf.kaon.keyboard.touch.TouchModel
import io.github.namanwtf.kaon.keyboard.touch.TouchReplay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What the typing logic tells "Learn how you type": how each word ended (as typed? a real word?), and every change of the text
 * that was not typing a word (a backspace, an undo, the cursor moved), so a word changed afterwards is not learned.
 */
class InputLogicTouchHooksTest {
    private class Provider : SuggestionProvider {
        val words = setOf("hello", "test", "world")
        val alsoKnown = HashSet<String>()
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            if (request.composing == "tesy") listOf(Candidate("tesy", CandidateKind.TYPED), Candidate("test", CandidateKind.CORRECTION, autoCorrect = request.allowAutoCorrect)) else emptyList()
        override fun knowsWord(word: String, languageId: String) = word.lowercase() in words || word.lowercase() in alsoKnown
    }

    /** Records the calls and passes them on to [touch] as the keyboard service does. */
    private class Recorder : InputLogic.Listener {
        val finished = ArrayList<String>()
        val calls = ArrayList<String>()
        var elsewhere = 0
        var touch: TouchKeys? = null
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
        override fun onWordFinished(typed: String, asTyped: Boolean, known: Boolean) {
            finished += "$typed:$asTyped:$known"
            calls += "finished:$typed"
            touch?.onWordEnded(typed, asTyped, known)
        }
        override fun onTextChangedElsewhere() {
            elsewhere++
            calls += "elsewhere"
            touch?.onDelete()
        }
        override fun onTextEnded() {
            calls += "ended"
            touch?.onTextEnded()
        }
    }

    private var now = 10_000L
    private val recorder = Recorder()
    private val provider = Provider()
    private val logic = InputLogic(provider, recorder) { now }

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
        now += 200
    }

    private val board = TouchReplay.outer()

    /** A real touch model behind the listener, as in the keyboard. */
    private fun withTouch(): TouchModel {
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        t.bind(board.layout, board.geometry, board.areaWidthDp)
        t.recording = true
        recorder.touch = t
        return model
    }

    /** Types [s] the way the keyboard view does: each letter is a tap on its key, reported before the letter is typed. */
    private fun tapAndType(s: String) {
        val t = recorder.touch!!
        val g = board.geometry
        for (ch in s) {
            if (ch == ' ') {
                logic.onSpace()
                continue
            }
            val k = board.indexOf.getValue(ch)
            t.onTap(k, g.centerX(k), g.centerY(k))
            logic.onText(ch.toString())
        }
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
        val ed = FakeTextEditor()
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0))
        type("tesy ")
        assertEquals(listOf("tesy:false:false"), recorder.finished, "auto-corrected")
        assertEquals("test |", ed.dump())
        val offer = kotlin.test.assertNotNull(logic.undoOffer())
        val before = recorder.elsewhere
        assertTrue(logic.performUndo(offer))
        assertEquals("[tesy|]", ed.dump(), "the correction was taken back")
        assertEquals(before + 1, recorder.elsewhere)
        // the same offer again is stale: nothing changes, and nothing is reported
        assertFalse(logic.performUndo(offer))
        assertEquals("[tesy|]", ed.dump())
        assertEquals(before + 1, recorder.elsewhere)
    }

    @Test
    fun aWordTheUserGoesBackToAndRetypesIsNotLearned() {
        logic.config.autoCorrect = false
        provider.alsoKnown += "tesy"
        val model = withTouch()
        val ed = FakeTextEditor()
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0))
        tapAndType("tesy ")
        assertEquals(listOf("tesy:true:true"), recorder.finished, "a word the user means (learned, say), so its taps are kept")
        // the user selects "tesy" (a double tap) and types the word again over it
        now += 1_000
        ed.finishComposingText()
        ed.selStart = 0
        ed.selEnd = 4
        logic.onSelectionUpdate(0, 4, -1, -1)
        tapAndType("test ")
        recorder.touch!!.onInputFinished()
        assertEquals("test | ", ed.dump())
        assertEquals(4L, model.totalTaps, "only the word typed over it: ${recorder.calls}")
    }

    @Test
    fun theLastWordOfAMessageIsLearnedBeforeTheAppClearsTheField() {
        val model = withTouch()
        val ed = FakeTextEditor()
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, android.view.inputmethod.EditorInfo.IME_ACTION_SEND, null, 0))
        tapAndType("hello world")
        logic.onEnter()
        assertEquals(listOf(android.view.inputmethod.EditorInfo.IME_ACTION_SEND), ed.actions, "sent")
        // the chat app empties the field after sending, and reports it
        now += 1_000
        ed.text.setLength(0)
        ed.selStart = 0
        ed.selEnd = 0
        logic.onSelectionUpdate(0, 0, -1, -1)
        assertEquals(listOf("finished:hello", "finished:world", "ended", "elsewhere"), recorder.calls)
        assertEquals(10L, model.totalTaps, "both words, the last one too")
    }
}
