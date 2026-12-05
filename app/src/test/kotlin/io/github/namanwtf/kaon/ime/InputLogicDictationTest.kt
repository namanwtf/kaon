package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What happens to the field when the add-on delivers a transcript: where it goes, where it must not go, and the undo. */
class InputLogicDictationTest {

    private class Provider : SuggestionProvider {
        val committed = ArrayList<Pair<String, String?>>()
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            if (request.composing.isEmpty()) emptyList() else listOf(Candidate(request.composing, CandidateKind.TYPED))

        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
            committed += word to previousWord
        }
    }

    private class Recorder : InputLogic.Listener {
        var shift = AutoShift.NONE
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) { this.shift = shift }
    }

    private val provider = Provider()
    private val recorder = Recorder()
    private val logic = InputLogic(provider, recorder) { 10_000L }
    private val ed = FakeTextEditor()

    private fun profile(inputType: Int = InputType.TYPE_CLASS_TEXT, ime: Int = 0) = InputProfile.from(inputType, ime, null, 0)

    private fun start(p: InputProfile = profile(), editor: FakeTextEditor = ed) = logic.startInput(editor, p)

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    // ---- where the text goes ----

    @Test
    fun aTranscriptIsInsertedAsOnePieceWithATrailingSpace() {
        start()
        assertTrue(logic.insertDictation("Hello world."))
        assertEquals("Hello world. |", ed.dump())
        assertFalse(logic.isComposing)
    }

    @Test
    fun aSpaceIsAddedAfterAWordButNotAfterASpaceANewlineOrAnOpener() {
        start()
        type("Hi")
        logic.insertDictation("How are you?")
        assertEquals("Hi How are you? |", ed.dump())

        val e2 = FakeTextEditor("Hi ")
        start(editor = e2)
        logic.insertDictation("Fine.")
        assertEquals("Hi Fine. |", e2.dump())

        val e3 = FakeTextEditor("one\n")
        start(editor = e3)
        logic.insertDictation("Two.")
        assertEquals("one\nTwo. |", e3.dump())

        val e4 = FakeTextEditor("(")
        start(editor = e4)
        logic.insertDictation("note")
        assertEquals("(note |", e4.dump())
    }

    @Test
    fun noSpaceAfterWhenTheTextGoesOnWithASpaceOrClosingPunctuation() {
        val e = FakeTextEditor("Say now", cursor = 3)
        start(editor = e)
        logic.insertDictation("hello")
        assertEquals("Say hello| now", e.dump())
        val e2 = FakeTextEditor("Say.", cursor = 3)
        start(editor = e2)
        logic.insertDictation("hello")
        assertEquals("Say hello|.", e2.dump())
    }

    @Test
    fun theWordBeingTypedIsFinishedAsTypedNotCorrected() {
        start()
        type("teh")
        assertTrue(logic.isComposing)
        logic.insertDictation("Next part.")
        assertEquals("teh Next part. |", ed.dump())
        assertFalse(logic.isComposing)
        assertEquals("", ed.composing)
    }

    @Test
    fun aSelectionIsReplaced() {
        val e = FakeTextEditor("Hello brave world", cursor = 6)
        e.select(6, 11)
        start(editor = e)
        logic.insertDictation("kind")
        assertEquals("Hello kind| world", e.dump())
    }

    @Test
    fun dictationCanBeUsedRepeatedlyAndTypingGoesOnAfterIt() {
        start()
        logic.insertDictation("First.")
        logic.insertDictation("Second.")
        assertEquals("First. Second. |", ed.dump())
        type("ok")
        assertEquals("First. Second. [ok|]", ed.dump())
    }

    @Test
    fun nothingIsSentWhateverTheTextSays() {
        start(profile(ime = EditorInfo.IME_ACTION_SEND))
        logic.insertDictation("send it now\n")
        assertTrue(ed.actions.isEmpty(), "no editor action")
        assertEquals(0, ed.enters, "no Enter key press")
    }

    @Test
    fun lineBreaksStayInAMultiLineFieldAndBecomeSpacesInASingleLineOne() {
        start(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        logic.insertDictation("One.\nTwo.")
        assertTrue(ed.text.contains("\n"))
        assertEquals(0, ed.enters, "inserted as text, not as an Enter key")

        val single = FakeTextEditor()
        start(profile(), single)
        logic.insertDictation("One.\nTwo.")
        assertFalse(single.text.contains("\n"))
        assertEquals("One. Two. |", single.dump())
    }

    @Test
    fun theEditIsOneBalancedBatch() {
        start()
        logic.insertDictation("Hello there.")
        assertFalse(ed.unbalanced)
        assertEquals(0, ed.batchDepth)
        assertEquals(1, ed.maxBatchDepth)
    }

    @Test
    fun capitalisationAdviceFollowsTheNewText() {
        start(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES))
        logic.insertDictation("Done.")
        assertEquals(AutoShift.ONCE, recorder.shift, "a new sentence starts after the full stop")
    }

    @Test
    fun blankOrArtefactOnlyTextInsertsNothing() {
        start()
        assertFalse(logic.insertDictation(""))
        assertFalse(logic.insertDictation("   "))
        assertFalse(logic.insertDictation("[BLANK_AUDIO]"))
        assertEquals("|", ed.dump())
    }

    @Test
    fun withoutAFieldNothingHappens() {
        assertFalse(logic.insertDictation("Hello"))
        assertFalse(logic.dictationAllowed)
    }

    // ---- which fields ----

    @Test
    fun passwordFieldsNeverGetDictationAndNothingIsLearnedFromThem() {
        for (v in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            val e = FakeTextEditor()
            start(profile(InputType.TYPE_CLASS_TEXT or v), e)
            assertFalse(logic.dictationAllowed, "variation $v")
            assertFalse(logic.insertDictation("my secret phrase"))
            assertEquals("|", e.dump())
        }
        val numeric = FakeTextEditor()
        start(profile(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD), numeric)
        assertFalse(logic.insertDictation("1234"))
        assertEquals("|", numeric.dump())
        assertTrue(provider.committed.isEmpty())
    }

    @Test
    fun onlyPlainTextFieldsAllowDictation() {
        val cases = mapOf(
            "text" to (InputType.TYPE_CLASS_TEXT to true),
            "multi line" to ((InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE) to true),
            "no suggestions" to ((InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) to true),
            "person name" to ((InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME) to true),
            "email" to ((InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) to false),
            "url" to ((InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) to false),
            "number" to (InputType.TYPE_CLASS_NUMBER to false),
            "phone" to (InputType.TYPE_CLASS_PHONE to false),
            "date" to (InputType.TYPE_CLASS_DATETIME to false),
        )
        for ((name, c) in cases) {
            val e = FakeTextEditor()
            start(profile(c.first), e)
            assertEquals(c.second, logic.dictationAllowed, name)
            assertEquals(c.second, logic.insertDictation("hello there"), name)
            assertEquals(c.second, e.text.isNotEmpty(), name)
        }
    }

    @Test
    fun theProfileSaysTheSameThingTheLogicDoes() {
        assertTrue(profile().allowsDictation)
        assertFalse(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD).allowsDictation)
        assertFalse(profile(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD).allowsDictation)
        assertFalse(profile(InputType.TYPE_CLASS_PHONE).allowsDictation)
    }

    // ---- learning ----

    @Test
    fun wordsAreShownToTheProviderInAnOrdinaryField() {
        start()
        type("I said")
        provider.committed.clear()
        logic.insertDictation("hello big world.")
        // the word being typed is finished first, then the dictated words follow, each with the one before it
        assertEquals(
            listOf<Pair<String, String?>>("said" to "I", "hello" to "said", "big" to "hello", "world" to "big"),
            provider.committed,
        )
    }

    @Test
    fun nothingIsLearnedInAnIncognitoField() {
        start(profile(ime = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        provider.committed.clear()
        assertTrue(logic.insertDictation("hello big world."))
        assertEquals("hello big world. |", ed.dump())
        assertTrue(provider.committed.isEmpty())
    }

    @Test
    fun nothingIsLearnedInAFieldThatAsksForNoSuggestions() {
        start(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        provider.committed.clear()
        assertTrue(logic.insertDictation("hello big world."))
        assertEquals("hello big world. |", ed.dump())
        assertTrue(provider.committed.isEmpty())
    }

    @Test
    fun nothingIsLearnedWhenIncognitoIsForcedInTheSettings() {
        logic.config.incognitoForce = true
        start()
        assertTrue(logic.insertDictation("hello big world."))
        assertTrue(provider.committed.isEmpty())
    }

    @Test
    fun aVeryLongTranscriptOnlyTeachesItsFirstWords() {
        start()
        provider.committed.clear()
        logic.insertDictation((1..200).joinToString(" ") { "word" })
        assertEquals(60, provider.committed.size)
    }

    // ---- undo with one backspace ----

    @Test
    fun oneBackspaceRemovesTheWholeDictationIncludingItsSpaces() {
        start()
        type("Hi")
        logic.onSpace()
        logic.insertDictation("This is a longer dictated sentence.")
        logic.onDelete(0)
        assertEquals("Hi |", ed.dump())
    }

    @Test
    fun theSpaceAddedBeforeTheTextGoesToo() {
        val e = FakeTextEditor("Hello")
        start(editor = e)
        logic.insertDictation("world.")
        assertEquals("Hello world. |", e.dump())
        logic.onDelete(0)
        assertEquals("Hello|", e.dump())
    }

    @Test
    fun aSecondBackspaceDeletesOneCharacterAsUsual() {
        val e = FakeTextEditor("Hello")
        start(editor = e)
        logic.insertDictation("world.")
        logic.onDelete(0)
        logic.onDelete(0)
        assertEquals("[Hell|]", e.dump(), "one letter gone, the rest of the word is open for suggestions again")
    }

    @Test
    fun aHeldBackspaceDoesNotUndoTheDictation() {
        start()
        logic.insertDictation("Hello there.")
        logic.onDelete(3) // auto repeat, not a first press
        assertEquals("Hello there.|", ed.dump())
    }

    @Test
    fun noUndoOnceSomethingWasTypedOrTheCursorMoved() {
        start()
        logic.insertDictation("Hello there.")
        type("x")
        logic.onDelete(0)
        logic.onDelete(0)
        assertEquals("Hello there.|", ed.dump(), "the backspaces took back what was typed after, then one space")

        val e = FakeTextEditor()
        start(editor = e)
        logic.insertDictation("Hello there.")
        e.userMovesCursor(3)
        logic.onSelectionUpdate(3, 3, -1, -1)
        logic.onDelete(0)
        assertEquals("Helo there. ", e.text.toString(), "an ordinary backspace at the new cursor position")
    }

    @Test
    fun noUndoWhenTheTextBeforeTheCursorIsNotWhatWasInserted() {
        start()
        logic.insertDictation("Hello there.")
        // the app changed the text under us without a selection report
        ed.text.setCharAt(0, 'J')
        logic.onDelete(0)
        assertEquals("Jello there.|", ed.dump())
    }

    @Test
    fun aSelectionReplacedByDictationIsBroughtBackByTheUndo() {
        val e = FakeTextEditor("one two three")
        e.select(4, 7)
        start(editor = e)
        logic.insertDictation("2")
        assertEquals("one 2| three", e.dump())
        logic.onDelete(0)
        assertEquals("one two| three", e.dump())
    }

    @Test
    fun theReplacedSelectionIsForgottenOnceAnotherEditHappens() {
        val e = FakeTextEditor("one two three")
        e.select(4, 7)
        start(editor = e)
        logic.insertDictation("2")
        logic.onText("x")
        logic.onDelete(0)
        logic.onDelete(0)
        assertFalse(e.text.contains("two"), e.text.toString())
    }
}
