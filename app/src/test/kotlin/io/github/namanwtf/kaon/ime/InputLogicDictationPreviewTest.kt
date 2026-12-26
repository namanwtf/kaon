package io.github.namanwtf.kaon.ime

import android.text.InputType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Show words as I speak": the words heard so far shown in the field as composing text, replaced by the final text, or taken
 * out again leaving the field exactly as it was. Without a preview, insertDictation is 0.1.36's (InputLogicDictationTest).
 */
class InputLogicDictationPreviewTest {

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

    private fun start(e: FakeTextEditor, inputType: Int = InputType.TYPE_CLASS_TEXT) =
        logic.startInput(e, InputProfile.from(inputType, 0, null, 0))

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    @Test
    fun theWordsAreComposingTextThatTheFinalTextReplaces() {
        val e = FakeTextEditor("Hello")
        start(e)
        assertTrue(logic.showDictationPreview("how are"))
        assertEquals("Hello[ how are|]", e.dump())
        assertTrue(logic.previewing)
        logic.showDictationPreview("how are you")
        assertEquals("Hello[ how are you|]", e.dump())
        assertTrue(logic.insertDictation("how are you?"))
        assertEquals("Hello how are you? |", e.dump())
        assertFalse(logic.previewing)
        assertFalse(e.unbalanced)
        assertEquals(0, e.batchDepth)
        // the same text as without a preview, and one backspace still takes it all back
        logic.onDelete(0)
        assertEquals("Hello|", e.dump())
    }

    @Test
    fun theFinalTextIsWhatItWouldBeWithoutAPreview() {
        for (before in listOf("", "Hi", "Hi ", "one\n", "(")) {
            val plain = FakeTextEditor(before)
            start(plain)
            logic.insertDictation("Fine, thanks.")
            val shown = FakeTextEditor(before)
            start(shown)
            logic.showDictationPreview("fine")
            logic.showDictationPreview("fine thanks")
            logic.insertDictation("Fine, thanks.")
            assertEquals(plain.dump(), shown.dump(), "after '$before'")
        }
    }

    @Test
    fun cancellingLeavesTheFieldAsItWas() {
        val e = FakeTextEditor("Hello")
        start(e)
        logic.showDictationPreview("words")
        logic.endDictationPreview()
        assertEquals("Hello|", e.dump())
        assertFalse(logic.previewing)
        logic.endDictationPreview() // idempotent
        assertEquals("Hello|", e.dump())
    }

    @Test
    fun aWordBeingTypedIsFinishedAsTypedAndItsSpaceGoesAgainOnCancel() {
        val e = FakeTextEditor()
        start(e)
        type("teh")
        logic.showDictationPreview("next")
        assertEquals("teh[ next|]", e.dump(), "finished as typed, not corrected, and the words after a space")
        logic.endDictationPreview()
        assertEquals("teh|", e.dump())
    }

    @Test
    fun aSelectionIsTakenOutAndPutBackOnCancelOrReplacedByTheFinal() {
        val e = FakeTextEditor("one two three")
        e.select(4, 7)
        start(e)
        logic.showDictationPreview("2")
        assertEquals("one [2|] three", e.dump())
        logic.endDictationPreview()
        assertEquals("one two| three", e.dump())

        val f = FakeTextEditor("one two three")
        f.select(4, 7)
        start(f)
        logic.showDictationPreview("2")
        logic.insertDictation("2")
        assertEquals("one 2| three", f.dump())
        logic.onDelete(0)
        assertEquals("one two| three", f.dump(), "the undo still brings the selection back")
    }

    @Test
    fun aFinalThatComesToNothingTakesThePreviewOut() {
        val e = FakeTextEditor("Hi")
        start(e)
        logic.showDictationPreview("um")
        assertFalse(logic.insertDictation("   "))
        assertEquals("Hi|", e.dump())
    }

    @Test
    fun leavingTheFieldTakesThePreviewOutBeforeTheFieldChanges() {
        val e = FakeTextEditor("Hi")
        start(e)
        logic.showDictationPreview("words")
        logic.finishInput()
        assertEquals("Hi", e.text.toString(), "the words shown are never left behind as text")

        val f = FakeTextEditor("Hi")
        start(f)
        logic.showDictationPreview("words")
        start(FakeTextEditor())
        assertEquals("Hi", f.text.toString())
    }

    @Test
    fun noPreviewWhereDictationMayNotWriteAndNothingIsLearnedFromOne() {
        val pw = FakeTextEditor()
        start(pw, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertFalse(logic.showDictationPreview("secret"))
        assertEquals("|", pw.dump())

        val e = FakeTextEditor()
        start(e)
        logic.showDictationPreview("hello there")
        logic.endDictationPreview()
        assertTrue(provider.committed.isEmpty(), "words shown are never learned: ${provider.committed}")
    }
}
