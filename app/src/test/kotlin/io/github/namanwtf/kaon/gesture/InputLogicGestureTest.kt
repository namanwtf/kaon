package io.github.namanwtf.kaon.gesture

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputConnectionEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The typing side of the gestures: delete word, undo, flick words, cursor moves, and where predictions are allowed. */
class InputLogicGestureTest {

    private class Provider : SuggestionProvider {
        var respond: (SuggestionRequest) -> List<Candidate> = { emptyList() }
        val committed = ArrayList<Pair<String, String?>>()
        override fun suggest(request: SuggestionRequest) = respond(request)
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) { committed += word to previousWord }
    }

    private class Recorder : InputLogic.Listener {
        var flick: List<FlickWord> = emptyList()
        var flickCalls = 0
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
        override fun onFlickWords(words: List<FlickWord>) { flick = words; flickCalls++ }
    }

    /** A predictor that answers with whatever the test says, and remembers what it was asked. */
    private class Predictor : FlickPredictor {
        var answer: (SuggestionRequest, List<Candidate>) -> List<FlickWord> = { _, _ -> emptyList() }
        val asked = ArrayList<SuggestionRequest>()
        val prepared = ArrayList<String>()
        var released = 0
        override fun prepare(languageId: String) { prepared += languageId }
        override fun release() { released++ }
        override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> {
            asked += request
            return answer(request, candidates)
        }
    }

    private var now = 10_000L
    private val provider = Provider()
    private val recorder = Recorder()
    private val predictor = Predictor()
    private val logic = InputLogic(provider, recorder) { now }.also {
        it.flickPredictor = predictor
        it.config.flickWords = true
    }

    private fun profile(inputType: Int = InputType.TYPE_CLASS_TEXT, imeOptions: Int = 0) =
        InputProfile.from(inputType, imeOptions, null, 0)

    private fun start(ed: FakeTextEditor, profile: InputProfile = profile()) = logic.startInput(ed, profile)

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    // ---- delete word ----

    @Test
    fun deletingAWordTakesTheComposingWordToo() {
        val ed = FakeTextEditor()
        start(ed)
        type("hello world")
        assertTrue(logic.isComposing)
        logic.deleteWord()
        assertEquals("hello |", ed.dump())
        assertFalse(logic.isComposing)
    }

    @Test
    fun deletingAWordFollowsTheDeleteWordRules() {
        val ed = FakeTextEditor("one two  three   ")
        start(ed)
        logic.deleteWord()
        assertEquals("one two  |", ed.dump(), "trailing spaces go with the word")
        logic.deleteWord()
        assertEquals("one |", ed.dump())
        ed.userMovesCursor(ed.text.length)
        ed.text.setLength(0)
        ed.text.append("hi 😀😀")
        ed.userMovesCursor(ed.text.length)
        logic.deleteWord()
        assertEquals("hi 😀|", ed.dump(), "one emoji, not the run")
        logic.deleteWord()
        assertEquals("hi |", ed.dump())
        ed.text.setLength(0)
        ed.text.append("first line\n")
        ed.userMovesCursor(ed.text.length)
        logic.deleteWord()
        assertEquals("first line|", ed.dump(), "only the line break goes, not the word before it too")
    }

    @Test
    fun deletingAWordIsOneCallToTheField() {
        val ed = FakeTextEditor("alpha beta gamma")
        start(ed)
        logic.deleteWord()
        assertEquals("alpha beta |", ed.dump())
        assertEquals(0, ed.batchDepth)
        assertFalse(ed.unbalanced)
    }

    @Test
    fun deletingAWordLeavesASelectionAloneSoNothingIsLostWithoutAnUndo() {
        val ed = FakeTextEditor("alpha beta gamma")
        start(ed)
        ed.select(6, 10)
        val before = ed.dump()
        logic.deleteWord()
        assertEquals(before, ed.dump())
        assertFalse(logic.undoWordDeletion())
    }

    @Test
    fun aDeletedWordIsNotRememberedInPasswordOrIncognitoFields() {
        for (p in listOf(
            profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS),
        )) {
            val ed = FakeTextEditor("alpha beta ")
            start(ed, p)
            logic.deleteWord()
            assertEquals("alpha |", ed.dump())
            assertFalse(logic.undoWordDeletion(), "nothing is kept of what was deleted")
            assertEquals("alpha |", ed.dump())
        }
        val ed = FakeTextEditor("alpha beta ")
        logic.config.incognitoForce = true
        start(ed)
        logic.deleteWord()
        assertFalse(logic.undoWordDeletion())
        logic.config.incognitoForce = false
    }

    @Test
    fun movingTheCaretForgetsTheDeletedWord() {
        val ed = FakeTextEditor("alpha beta ")
        start(ed)
        logic.deleteWord()
        logic.moveCursor(-1)
        assertFalse(logic.undoWordDeletion())
        assertEquals("alpha| ", ed.dump())
    }

    @Test
    fun deletingAWordInAnEmptyFieldDoesNothing() {
        val ed = FakeTextEditor()
        start(ed)
        logic.deleteWord()
        assertEquals("|", ed.dump())
    }

    @Test
    fun theDeletedWordIsNotLearnedOrShownToTheProvider() {
        val ed = FakeTextEditor()
        start(ed)
        type("secret")
        logic.deleteWord()
        assertTrue(provider.committed.isEmpty())
    }

    // ---- undo ----

    @Test
    fun undoPutsTheDeletedWordBack() {
        val ed = FakeTextEditor("keep this words")
        start(ed)
        logic.deleteWord()
        assertEquals("keep this |", ed.dump())
        assertTrue(logic.undoWordDeletion())
        assertEquals("keep this words|", ed.dump())
        assertFalse(logic.undoWordDeletion(), "once only")
    }

    @Test
    fun theLogicSaysWhetherThereIsAWordToPutBack() {
        val ed = FakeTextEditor("keep this words")
        start(ed)
        assertFalse(logic.canUndoWordDeletion(), "fresh state: nothing deleted")
        logic.deleteWord()
        assertTrue(logic.canUndoWordDeletion())
        assertTrue(logic.undoWordDeletion())
        assertFalse(logic.canUndoWordDeletion(), "used up")
    }

    @Test
    fun onlyTheNewestDeletionCanBeUndone() {
        val ed = FakeTextEditor("a b c")
        start(ed)
        logic.deleteWord()
        logic.deleteWord()
        assertEquals("a |", ed.dump())
        assertTrue(logic.undoWordDeletion())
        assertEquals("a b |", ed.dump(), "the word and the space that went with it")
        assertFalse(logic.undoWordDeletion())
    }

    @Test
    fun undoIsOfferedOnlyWhileTheTextBeforeTheCursorIsAsTheDeletionLeftIt() {
        val ed = FakeTextEditor("one two")
        start(ed)
        logic.deleteWord()
        type("x") // anything typed in between
        assertFalse(logic.undoWordDeletion())
        assertEquals("one [x|]", ed.dump())

        val ed2 = FakeTextEditor("one two")
        logic.startInput(ed2, profile())
        logic.deleteWord()
        ed2.userMovesCursor(1)
        assertFalse(logic.undoWordDeletion(), "the cursor is elsewhere")

        val ed3 = FakeTextEditor("one two")
        logic.startInput(ed3, profile())
        logic.deleteWord()
        logic.onDelete(0) // a backspace in between
        assertFalse(logic.undoWordDeletion())
    }

    @Test
    fun theUndoMemoryIsGoneWhenTheFieldChanges() {
        val ed = FakeTextEditor("one two")
        start(ed)
        logic.deleteWord()
        logic.finishInput()
        logic.startInput(FakeTextEditor("one "), profile())
        assertFalse(logic.undoWordDeletion())
    }

    // ---- flick words ----

    @Test
    fun aFlickWordReplacesTheWordBeingTypedAndGetsASpace() {
        val ed = FakeTextEditor()
        start(ed)
        type("hel")
        logic.onFlickWord("hello")
        assertEquals("hello |", ed.dump())
        assertEquals(listOf<Pair<String, String?>>("hello" to null), provider.committed)
    }

    @Test
    fun aFlickWordAfterASpaceIsTypedAsTheNextWord() {
        val ed = FakeTextEditor()
        start(ed)
        type("good ")
        logic.onFlickWord("morning")
        assertEquals("good morning |", ed.dump())
        assertEquals("morning" to "good", provider.committed.last())
    }

    @Test
    fun aFlickWordRightAfterAWordAddsTheMissingSpace() {
        val ed = FakeTextEditor("so")
        start(ed)
        logic.onFlickWord("far")
        assertEquals("so far |", ed.dump())
    }

    @Test
    fun aFlickWordIsNotLearnedInAnIncognitoField() {
        val ed = FakeTextEditor()
        start(ed, profile(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        logic.onFlickWord("word")
        assertEquals("word |", ed.dump())
        assertTrue(provider.committed.isEmpty())
    }

    @Test
    fun aFlickWordIsNotLearnedInAFieldThatAsksForNoSuggestions() {
        val ed = FakeTextEditor()
        start(ed, profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        logic.onFlickWord("word")
        assertEquals("word |", ed.dump())
        assertTrue(provider.committed.isEmpty())
    }

    // ---- the previous word while a word is typed ----

    /** What the flick words were last asked with: the letters typed and the words before them. */
    private fun lastAsked() = predictor.asked.last().let { it.composing to it.previousWords }

    @Test
    fun theFlickWordsWhileTypingKnowThePreviousWord() {
        val ed = FakeTextEditor()
        start(ed)
        type("good mo")
        assertEquals("mo" to listOf("good"), lastAsked())
        type("rning, how ar")
        assertEquals("ar" to listOf("morning", "how"), lastAsked(), "the comma does not end the sentence")
        type("e you. I")
        assertEquals("I" to emptyList<String>(), lastAsked(), "a new sentence starts after the full stop")
        type("t is gre")
        assertEquals("gre" to listOf("It", "is"), lastAsked())
    }

    @Test
    fun thePreviousWordIsTheFlickedOrPickedOrCorrectedWord() {
        val ed = FakeTextEditor()
        start(ed)
        // a flicked word (replacing what was typed)
        provider.respond = { r -> if (r.composing == "mo") listOf(Candidate("mo", CandidateKind.TYPED), Candidate("morning", CandidateKind.COMPLETION)) else emptyList() }
        type("goo")
        logic.onFlickWord("good")
        type("mo")
        assertEquals("mo" to listOf("good"), lastAsked())
        // a word picked from the strip
        logic.onCandidate(1)
        type("e")
        assertEquals("e" to listOf("good", "morning"), lastAsked())
        // an auto-corrected word
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", CandidateKind.CORRECTION, autoCorrect = true)) else emptyList() }
        type("very ") // "every"
        type("teh ")
        assertEquals("good morning every the |", ed.dump())
        type("b")
        assertEquals("b" to listOf("every", "the"), lastAsked())
        logic.onFlickWord("best") // in place of the "b"
        // a word flicked after a space, with nothing typed
        logic.onFlickWord("best")
        logic.onFlickWord("day")
        type("e")
        assertEquals("e" to listOf("best", "day"), lastAsked())
    }

    // ---- which fields get words ----

    private fun answerWithG() {
        predictor.answer = { _, _ -> listOf(FlickWord("g", "good")) }
    }

    @Test
    fun aTextFieldGetsWordsAndTheyAreAskedAfterEveryEdit() {
        answerWithG()
        val ed = FakeTextEditor()
        start(ed)
        assertEquals(listOf(FlickWord("g", "good")), recorder.flick)
        val asked = predictor.asked.size
        type("a")
        assertTrue(predictor.asked.size > asked)
        assertEquals("a", predictor.asked.last().composing)
    }

    @Test
    fun theWordsAreReportedOnlyWhenTheyChange() {
        answerWithG()
        val ed = FakeTextEditor()
        start(ed)
        val calls = recorder.flickCalls
        type("abc")
        assertEquals(calls, recorder.flickCalls)
    }

    @Test
    fun theProvidersCandidatesAreHandedToThePredictor() {
        provider.respond = { listOf(Candidate("hello", CandidateKind.COMPLETION)) }
        var seen: List<Candidate> = emptyList()
        predictor.answer = { _, c -> seen = c; emptyList() }
        val ed = FakeTextEditor()
        start(ed)
        type("hel")
        assertEquals(listOf("hello"), seen.map { it.text })
    }

    @Test
    fun aPasswordFieldNeverGetsWordsAndThePredictorIsNeverAsked() {
        answerWithG()
        val ed = FakeTextEditor()
        start(ed, profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        type("abc")
        assertTrue(recorder.flick.isEmpty())
        assertTrue(predictor.asked.isEmpty(), "not even asked: nothing about a password reaches the predictor")
    }

    @Test
    fun anIncognitoFieldNeverGetsWords() {
        answerWithG()
        start(FakeTextEditor(), profile(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        assertTrue(predictor.asked.isEmpty())
        assertTrue(recorder.flick.isEmpty())
    }

    @Test
    fun theUsersNeverLearnSwitchTakesTheWordsAway() {
        answerWithG()
        val ed = FakeTextEditor()
        start(ed)
        assertTrue(recorder.flick.isNotEmpty())
        logic.config.incognitoForce = true
        logic.refresh()
        assertTrue(recorder.flick.isEmpty(), "words shown a moment ago are withdrawn")
    }

    @Test
    fun aNoSuggestionsFieldNeverGetsWords() {
        answerWithG()
        start(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        assertTrue(predictor.asked.isEmpty())
        assertTrue(recorder.flick.isEmpty())
    }

    @Test
    fun emailUrlAndNumberFieldsNeverGetWords() {
        answerWithG()
        for (type in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
        )) {
            start(FakeTextEditor(), profile(type))
            assertTrue(recorder.flick.isEmpty(), "type $type")
        }
        assertTrue(predictor.asked.isEmpty())
    }

    @Test
    fun withTheSuggestionStripOffThereAreNoWords() {
        answerWithG()
        logic.config.suggestions = false
        start(FakeTextEditor())
        assertTrue(recorder.flick.isEmpty())
        assertTrue(predictor.asked.isEmpty())
    }

    @Test
    fun switchingTheGestureOffWithdrawsTheWords() {
        answerWithG()
        start(FakeTextEditor())
        assertTrue(recorder.flick.isNotEmpty())
        logic.config.flickWords = false
        logic.refresh()
        assertTrue(recorder.flick.isEmpty())
    }

    @Test
    fun movingFromATextFieldToAPasswordFieldWithdrawsTheWordsAtOnce() {
        answerWithG()
        start(FakeTextEditor())
        assertTrue(recorder.flick.isNotEmpty())
        start(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(recorder.flick.isEmpty())
    }

    @Test
    fun thePredictorIsPreparedWhenInputStartsAndReleasedWithTheKeyboard() {
        start(FakeTextEditor())
        assertEquals(listOf("en_qwerty"), predictor.prepared)
        logic.prepareFlickWords("de_qwertz")
        assertEquals(listOf("en_qwerty", "de_qwertz"), predictor.prepared)
        logic.releaseFlickWords()
        assertEquals(1, predictor.released)
    }

    @Test
    fun nothingIsPreparedWhereTheWordsWouldNotBeUsed() {
        start(FakeTextEditor(), profile(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        start(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        logic.config.flickWords = false
        start(FakeTextEditor())
        logic.config.flickWords = true
        logic.config.suggestions = false
        start(FakeTextEditor())
        assertTrue(predictor.prepared.isEmpty(), predictor.prepared.toString())
    }

    @Test
    fun finishingTheInputWithdrawsTheWords() {
        answerWithG()
        start(FakeTextEditor())
        logic.finishInput()
        assertTrue(recorder.flick.isEmpty())
    }

    // ---- cursor moves ----

    @Test
    fun aTrackpadMoveSetsTheSelectionOnceAndEndsTheComposingWord() {
        val ed = FakeTextEditor()
        start(ed)
        type("hello wor")
        logic.moveCursor(-4)
        assertEquals("hello| wor", ed.dump())
        assertFalse(logic.isComposing)
        assertEquals(0, ed.keyMoves, "no key presses when the selection can be set")
    }

    @Test
    fun aTrackpadMoveStopsAtTheEndsOfTheText() {
        val ed = FakeTextEditor("abc", 1)
        start(ed)
        logic.moveCursor(-9)
        assertEquals("|abc", ed.dump())
        logic.moveCursor(9)
        assertEquals("abc|", ed.dump())
        logic.moveCursor(1)
        assertEquals("abc|", ed.dump())
    }

    @Test
    fun anEmojiIsOneStepOfTheTrackpad() {
        val ed = FakeTextEditor("a😀b")
        start(ed)
        logic.moveCursor(-1)
        assertEquals("a😀|b", ed.dump())
        logic.moveCursor(-1)
        assertEquals("a|😀b", ed.dump(), "one step crosses the whole emoji")
    }

    @Test
    fun aFlagAndATwoPartEmojiAreOneStepToo() {
        val ed = FakeTextEditor("x🇮🇳y👩‍👩‍👧z")
        start(ed)
        logic.moveCursor(-2) // z, then the family
        assertEquals("x🇮🇳y|👩‍👩‍👧z", ed.dump())
        logic.moveCursor(-2)
        assertEquals("x|🇮🇳y👩‍👩‍👧z", ed.dump())
    }

    @Test
    fun withoutASettableSelectionTheMoveIsSentAsKeyPresses() {
        val ed = FakeTextEditor("hello")
        ed.setSelectionWorks = false
        start(ed)
        logic.moveCursor(-2)
        assertEquals("hel|lo", ed.dump())
        assertEquals(1, ed.keyMoves)
    }

    @Test
    fun withTextSelectedTheMoveGoesThroughKeyPresses() {
        val ed = FakeTextEditor("hello")
        start(ed)
        ed.select(1, 3)
        logic.moveCursor(1)
        assertEquals(1, ed.keyMoves)
    }

    @Test
    fun linesAreMovedByTheFieldInAMultiLineField() {
        val ed = FakeTextEditor("one\ntwo", 4)
        start(ed, profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        logic.moveCursor(0, -1)
        assertEquals(listOf(-1), ed.lineMoves)
        logic.moveCursor(0, 1)
        assertEquals(listOf(-1, 1), ed.lineMoves)
    }

    @Test
    fun linesAreNotMovedInASingleLineFieldWhereUpAndDownWouldLeaveTheField() {
        val ed = FakeTextEditor("one two", 3)
        start(ed)
        logic.moveCursor(0, -1)
        logic.moveCursor(0, 2)
        assertEquals(emptyList(), ed.lineMoves)
        logic.moveCursor(2, 1)
        assertEquals("one t|wo", ed.dump(), "the columns of the same drag still move")
        assertEquals(emptyList(), ed.lineMoves)
    }

    @Test
    fun linesStopAtTheFirstAndLastLineOfTheText() {
        val multi = profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        val ed = FakeTextEditor("one\ntwo", 0)
        start(ed, multi)
        logic.moveCursor(0, -1)
        assertEquals(emptyList(), ed.lineMoves, "nothing before the caret: up would leave the field")
        val end = FakeTextEditor("one\ntwo")
        start(end, multi)
        logic.moveCursor(0, 1)
        assertEquals(emptyList(), end.lineMoves)
    }

    @Test
    fun inARightToLeftLanguageTheCaretFollowsTheFingerOnTheScreen() {
        logic.rtl = true
        val ed = FakeTextEditor("abcdef", 3)
        start(ed)
        logic.moveCursor(2) // the finger goes right: in right-to-left text that is towards the start of the text
        assertEquals("a|bcdef", ed.dump())
        logic.moveCursor(-1)
        assertEquals("ab|cdef", ed.dump())
        logic.rtl = false
        logic.moveCursor(2)
        assertEquals("abcd|ef", ed.dump())
    }

    @Test
    fun inARightToLeftLanguageTheKeyPressesStayWhatTheFingerDid() {
        logic.rtl = true
        val ed = FakeTextEditor("abcdef", 3)
        ed.setSelectionWorks = false
        start(ed)
        logic.moveCursor(1)
        assertEquals(1, ed.keyMoves)
        assertEquals("abcd|ef", ed.dump(), "arrow keys are resolved by the field: right is right")
    }

    @Test
    fun aZeroMoveDoesNothing() {
        val ed = FakeTextEditor("abc")
        start(ed)
        val calls = ed.textBeforeCalls
        logic.moveCursor(0, 0)
        assertEquals(calls, ed.textBeforeCalls)
    }

    @Test
    fun undoIsRefusedOnceTheCursorWasMovedAway() {
        val ed = FakeTextEditor("one two")
        start(ed)
        logic.deleteWord()
        logic.moveCursor(-1)
        assertFalse(logic.undoWordDeletion())
        assertEquals("one| ", ed.dump())
    }

    // ---- the real editor ----

    private class Calls {
        val selections = ArrayList<Pair<Int, Int>>()
    }

    private fun recordingConnection(calls: Calls): InputConnection =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(InputConnection::class.java)) { _, m, args ->
            when (m.name) {
                "setSelection" -> { calls.selections += (args!![0] as Int) to (args[1] as Int); true }
                else -> when (m.returnType) {
                    java.lang.Boolean.TYPE -> true
                    Integer.TYPE -> 0
                    else -> null
                }
            }
        } as InputConnection

    @Test
    fun theRealEditorSetsTheSelectionAndKeepsTrackOfIt() {
        val calls = Calls()
        val e = InputConnectionEditor(recordingConnection(calls), 0, 10, 10)
        assertTrue(e.moveCursorBy(-3))
        assertEquals(listOf(7 to 7), calls.selections)
        val out = IntArray(4)
        assertTrue(e.expectedSelection(out))
        assertEquals(listOf(7, 7, -1, -1), out.toList())
        assertTrue(e.moveCursorBy(5))
        assertEquals(12 to 12, calls.selections.last())
    }

    @Test
    fun theRealEditorRefusesWhenItDoesNotKnowWhereTheCursorIsOrTextIsSelected() {
        val calls = Calls()
        assertFalse(InputConnectionEditor(recordingConnection(calls), 0).moveCursorBy(1))
        assertFalse(InputConnectionEditor(recordingConnection(calls), 0, 2, 5).moveCursorBy(1))
        assertTrue(calls.selections.isEmpty())
    }
}
