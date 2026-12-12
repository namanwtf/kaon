package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InputLogicTest {

    private class FakeProvider : SuggestionProvider {
        var respond: (SuggestionRequest) -> List<Candidate> = { emptyList() }
        val requests = ArrayList<SuggestionRequest>()
        val committed = ArrayList<Pair<String, String?>>()
        val rejected = ArrayList<Pair<String, String>>()

        override fun suggest(request: SuggestionRequest): List<Candidate> {
            requests += request
            return respond(request)
        }

        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
            committed += word to previousWord
        }

        override fun onAutoCorrectRejected(typed: String, corrected: String, languageId: String) {
            rejected += typed to corrected
        }
    }

    private class Recorder : InputLogic.Listener {
        var suggestions: List<Candidate> = emptyList()
        var shift = AutoShift.NONE
        override fun onSuggestions(candidates: List<Candidate>) { suggestions = candidates }
        override fun onAutoShift(shift: AutoShift) { this.shift = shift }
    }

    private var now = 10_000L
    private val provider = FakeProvider()
    private val recorder = Recorder()
    private val logic = InputLogic(provider, recorder) { now }
    private val ed = FakeTextEditor()

    private fun textProfile(inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
        InputProfile.from(inputType, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0)

    private fun start(profile: InputProfile = textProfile(), editor: FakeTextEditor = ed) {
        logic.startInput(editor, profile)
    }

    private fun type(s: String) {
        for (ch in s) when (ch) {
            ' ' -> logic.onSpace()
            else -> logic.onText(ch.toString())
        }
    }

    @Test
    fun lettersBecomeComposingText() {
        start()
        type("hel")
        assertEquals("[hel|]", ed.dump())
        assertTrue(logic.isComposing)
    }

    @Test
    fun aZeroWidthJoinerOrNonJoinerTypedInAWordStaysInTheWord() {
        start()
        logic.onText("ক")
        logic.onText("্")
        logic.onText("\u200C")
        logic.onText("ষ")
        assertEquals("[ক্\u200Cষ|]", ed.dump())
        assertTrue(logic.isComposing)
        assertEquals("ক্\u200Cষ", provider.requests.last().composing)
        logic.onText("\u200D")
        assertEquals("[ক্\u200Cষ\u200D|]", ed.dump())
        // outside a word it is typed as it always was, as text that starts no word
        logic.onSpace()
        logic.onText("\u200C")
        assertFalse(logic.isComposing)
    }

    @Test
    fun aWordWithAJoinerIsNotAutoCorrectedOnSpace() {
        // the dictionaries have no joiners: the joined form would be offered for ক্‌ষ, and a space must not take the joiner out
        provider.respond = { r -> if (r.composing == "ক্\u200Cষ") listOf(Candidate("ক্ষ", CandidateKind.CORRECTION, autoCorrect = true)) else emptyList() }
        logic.languageId = "bn_inscript"
        start()
        for (t in listOf("ক", "্", "\u200C", "ষ")) logic.onText(t)
        logic.onSpace()
        assertEquals("ক্\u200Cষ |", ed.dump())
        // a word without a joiner is corrected as before
        provider.respond = { r -> if (r.composing == "কষ") listOf(Candidate("কষা", CandidateKind.CORRECTION, autoCorrect = true)) else emptyList() }
        for (t in listOf("ক", "ষ")) logic.onText(t)
        logic.onSpace()
        assertEquals("ক্\u200Cষ কষা |", ed.dump())
    }

    @Test
    fun backspaceIntoAWordWithAJoinerReopensAllOfItOnTheNewLayoutsOnly() {
        fun reopened(layout: String, text: String): String {
            val e = FakeTextEditor(text)
            logic.languageId = layout
            start(editor = e)
            logic.onDelete(0)
            return e.dump()
        }
        assertEquals("[ক্\u200Cষ|]", reopened("bn_inscript", "ক্\u200Cষ "))
        assertEquals("আমি [ক্\u200Dষ|]", reopened("bn_inscript", "আমি ক্\u200Dষ "))
        // every layout of 0.1.30 (Hindi included) as before: the joiner ends the word
        assertEquals("क्\u200C[ष|]", reopened("hi_inscript", "क्\u200Cष "))
        assertEquals("ক্\u200C[ষ|]", reopened("en_qwerty", "ক্\u200Cষ "))
        // a joiner that is not between two letters (an emoji sequence) is no part of a word
        assertEquals("\uD83D\uDC68\u200D[ক|]", reopened("bn_inscript", "\uD83D\uDC68\u200Dক "))
        assertEquals("\u200C[ক|]", reopened("bn_inscript", "\u200Cক "))
    }

    @Test
    fun spaceCommitsTheWordAndAddsASpace() {
        start()
        type("hello ")
        assertEquals("hello |", ed.dump())
        assertFalse(logic.isComposing)
    }

    @Test
    fun everyEditIsInsideBalancedBatchEdits() {
        start()
        type("hi there. ok")
        logic.onDelete(0)
        logic.onEnter()
        assertEquals(0, ed.batchDepth)
        assertFalse(ed.unbalanced)
    }

    @Test
    fun autoCorrectReplacesTheWordWhenSpaceIsTyped() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", CandidateKind.CORRECTION, autoCorrect = true)) else emptyList() }
        start()
        type("teh ")
        assertEquals("the |", ed.dump())
    }

    @Test
    fun autoCorrectAlsoRunsBeforePunctuation() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = true)) else emptyList() }
        start()
        type("teh")
        logic.onText(".")
        assertEquals("the.|", ed.dump())
    }

    @Test
    fun autoCorrectIsSkippedWhenTurnedOff() {
        provider.respond = { listOf(Candidate("the", autoCorrect = true)) }
        logic.config.autoCorrect = false
        start()
        type("teh ")
        assertEquals("teh |", ed.dump())
        assertFalse(provider.requests.last().allowAutoCorrect)
    }

    @Test
    fun autoCorrectIsSkippedInFieldsThatForbidIt() {
        provider.respond = { listOf(Candidate("Bob", autoCorrect = true)) }
        start(InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME, 0, null, 0))
        type("bpb ")
        assertEquals("bpb |", ed.dump())
    }

    @Test
    fun enterDoesNotAutoCorrect() {
        provider.respond = { listOf(Candidate("the", autoCorrect = true)) }
        start()
        type("teh")
        logic.onEnter()
        assertEquals("teh\n|", ed.dump())
    }

    @Test
    fun backspaceAfterAutoCorrectBringsBackWhatWasTyped() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = true)) else emptyList() }
        start()
        type("teh ")
        logic.onDelete(0)
        assertEquals("[teh|]", ed.dump())
        assertTrue(provider.rejected.isEmpty(), "nothing is learned at the undo itself")
        type(" ")
        assertEquals(listOf("teh" to "the"), provider.rejected, "only when the word is finished as typed")
    }

    @Test
    fun anUndoneCorrectionThatIsFixedByHandIsNeverReportedAsAChosenWord() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = true)) else emptyList() }
        start()
        type("teh ")
        repeat(4) { logic.onDelete(0) } // the undo, then the three letters
        type("the ")
        assertEquals("the |", ed.dump())
        assertTrue(provider.rejected.isEmpty())
        assertTrue(provider.committed.none { it.first == "teh" }, provider.committed.toString())
    }

    @Test
    fun anUndoneCorrectionThatIsExtendedIsNotReported() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = true)) else emptyList() }
        start()
        type("teh ")
        logic.onDelete(0)
        type("n ")
        assertTrue(provider.rejected.isEmpty())
    }

    @Test
    fun anUndoneCorrectionIsNotAppliedAgainToTheSameWord() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = true)) else emptyList() }
        start()
        type("teh ")
        logic.onDelete(0)
        type(" ")
        assertEquals("teh |", ed.dump())
    }

    @Test
    fun undoOnlyWorksRightAfterTheCorrection() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = true)) else emptyList() }
        start()
        type("teh x")
        logic.onDelete(0) // removes the x
        logic.onDelete(0) // plain backspace: removes the space and reopens "the", no undo of the correction
        assertEquals("[the|]", ed.dump())
        assertTrue(provider.rejected.isEmpty())
    }

    @Test
    fun backspaceInsideTheWordShortensIt() {
        start()
        type("abc")
        logic.onDelete(0)
        assertEquals("[ab|]", ed.dump())
        logic.onDelete(0)
        logic.onDelete(0)
        assertEquals("|", ed.dump())
        assertFalse(logic.isComposing)
    }

    @Test
    fun backspaceOnPlainTextDeletesOneCharacter() {
        val e = FakeTextEditor("12 +")
        start(editor = e)
        logic.onDelete(0)
        assertEquals("12 |", e.dump())
    }

    @Test
    fun backspaceIntoAWordReopensItForSuggestions() {
        val e = FakeTextEditor("say hello")
        start(editor = e)
        logic.onDelete(0)
        assertEquals("say [hell|]", e.dump())
        assertEquals("hell", provider.requests.last().composing)
        assertEquals(listOf("say"), provider.requests.last().previousWords)
    }

    @Test
    fun backspaceDeletesASelection() {
        val e = FakeTextEditor("hello world")
        e.select(0, 5)
        start(editor = e)
        logic.onDelete(0)
        assertEquals("| world", e.dump())
    }

    @Test
    fun tappingASuggestionReplacesTheWordAndAddsASpace() {
        provider.respond = { r -> if (r.composing == "hel") listOf(Candidate("hel", CandidateKind.TYPED), Candidate("hello")) else emptyList() }
        start()
        type("hel")
        logic.onCandidate(1)
        assertEquals("hello |", ed.dump())
        assertEquals(listOf<Pair<String, String?>>("hello" to null), provider.committed)
    }

    @Test
    fun pickingANextWordSuggestionAfterASpaceAppendsIt() {
        provider.respond = { r -> if (r.composing.isEmpty() && r.previousWords == listOf("thank")) listOf(Candidate("you", CandidateKind.NEXT_WORD)) else emptyList() }
        start()
        type("thank ")
        assertEquals("you", recorder.suggestions.single().text)
        logic.onCandidate(0)
        assertEquals("thank you |", ed.dump())
    }

    @Test
    fun pickingANextWordWithoutATrailingSpaceAddsTheMissingSpace() {
        val e = FakeTextEditor("thank")
        provider.respond = { listOf(Candidate("you", CandidateKind.NEXT_WORD)) }
        start(editor = e)
        logic.onCandidate(0)
        assertEquals("thank you |", e.dump())
    }

    @Test
    fun punctuationAfterASuggestionSwallowsTheAutoSpace() {
        provider.respond = { r -> if (r.composing == "hel") listOf(Candidate("hello")) else emptyList() }
        start()
        type("hel")
        logic.onCandidate(0)
        logic.onText(",")
        assertEquals("hello,|", ed.dump())
    }

    @Test
    fun theSpaceComesBackWhenAWordFollowsThatPunctuation() {
        provider.respond = { r -> if (r.composing == "hel") listOf(Candidate("hello")) else emptyList() }
        start()
        type("hel")
        logic.onCandidate(0)
        logic.onText(",")
        type("w")
        assertEquals("hello, [w|]", ed.dump())
    }

    @Test
    fun smartPunctuationCanBeTurnedOff() {
        provider.respond = { r -> if (r.composing == "hel") listOf(Candidate("hello")) else emptyList() }
        logic.config.smartPunctuation = false
        start()
        type("hel")
        logic.onCandidate(0)
        logic.onText(",")
        assertEquals("hello ,|", ed.dump())
    }

    @Test
    fun punctuationAfterATypedSpaceKeepsTheSpace() {
        start()
        type("hi ")
        logic.onText("!")
        assertEquals("hi !|", ed.dump())
    }

    @Test
    fun twoQuickSpacesMakeAPeriodAndASpace() {
        start()
        type("done")
        logic.onSpace()
        now += 200
        logic.onSpace()
        assertEquals("done. |", ed.dump())
    }

    @Test
    fun doubleSpaceIsTooSlowAfterAWhile() {
        start()
        type("done")
        logic.onSpace()
        now += 2000
        logic.onSpace()
        assertEquals("done  |", ed.dump())
    }

    @Test
    fun doubleSpaceDoesNothingAfterPunctuation() {
        start()
        type("done.")
        logic.onSpace()
        now += 100
        logic.onSpace()
        assertEquals("done.  |", ed.dump())
    }

    @Test
    fun doubleSpacePeriodCanBeTurnedOff() {
        logic.config.doubleSpacePeriod = false
        start()
        type("done")
        logic.onSpace()
        now += 100
        logic.onSpace()
        assertEquals("done  |", ed.dump())
    }

    @Test
    fun aSpaceTapAfterAPickedSuggestionOnlyConfirmsItsSpace() {
        provider.respond = { r -> if (r.composing == "hel") listOf(Candidate("hello")) else emptyList() }
        start()
        type("hel")
        logic.onCandidate(0)
        now += 100
        logic.onSpace()
        assertEquals("hello |", ed.dump(), "one tap must neither add a second space nor make a full stop")
    }

    @Test
    fun twoSpaceTapsAfterAPickedSuggestionMakeThePeriod() {
        provider.respond = { r -> if (r.composing == "hel") listOf(Candidate("hello")) else emptyList() }
        start()
        type("hel")
        logic.onCandidate(0)
        now += 100
        logic.onSpace()
        now += 100
        logic.onSpace()
        assertEquals("hello. |", ed.dump())
    }

    @Test
    fun aSpaceTapAfterAPickedSuggestionIsNotAFullStopEvenWhenQuick() {
        provider.respond = { r -> if (r.composing == "hel") listOf(Candidate("hello")) else emptyList() }
        start()
        type("hel")
        logic.onCandidate(0)
        logic.onSpace()
        assertFalse(ed.text.contains('.'), ed.dump())
    }

    @Test
    fun capitalisationIsAskedForAtTheStartOfAField() {
        start()
        assertEquals(AutoShift.ONCE, recorder.shift)
    }

    @Test
    fun capitalisationFollowsTheEndOfASentence() {
        start()
        type("hello")
        type(".")
        type(" ")
        assertEquals(AutoShift.ONCE, recorder.shift)
        type("a")
        type("b")
        type(" ")
        assertEquals(AutoShift.NONE, recorder.shift)
    }

    @Test
    fun capitalisationIsNotChangedInTheMiddleOfAWord() {
        start()
        assertEquals(AutoShift.ONCE, recorder.shift)
        recorder.shift = AutoShift.NONE
        type("H")
        assertEquals(AutoShift.NONE, recorder.shift) // left alone while composing
    }

    @Test
    fun capitalisationCanBeSwitchedOff() {
        logic.config.autoCapitalise = false
        start()
        assertEquals(AutoShift.NONE, recorder.shift)
    }

    @Test
    fun allCapsFieldsAskForCapsLock() {
        val e = FakeTextEditor()
        e.allCaps = true
        start(editor = e)
        assertEquals(AutoShift.LOCK, recorder.shift)
    }

    @Test
    fun capitalisationAfterSmartPunctuationAlreadyExpectsACapital() {
        provider.respond = { r -> if (r.composing == "hel") listOf(Candidate("hello")) else emptyList() }
        start()
        type("hel")
        logic.onCandidate(0)
        logic.onText(".")
        assertEquals("hello.|", ed.dump())
        assertEquals(AutoShift.ONCE, recorder.shift)
    }

    @Test
    fun nothingIsLearnedInIncognitoFields() {
        // a field where words are composed and suggestions are asked for, so there really is something to learn
        start(InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null, 0))
        type("secret")
        assertTrue(logic.isComposing)
        assertTrue(provider.requests.isNotEmpty() && provider.requests.all { it.incognito })
        type(" ")
        assertTrue(provider.committed.isEmpty())
        assertTrue(logic.incognito)
    }

    @Test
    fun passwordFieldsAreIncognitoAndNeverComposed() {
        start(InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0, null, 0))
        type("secret ")
        assertEquals("secret |", ed.dump())
        assertFalse(logic.isComposing)
        assertTrue(provider.committed.isEmpty())
        assertTrue(provider.requests.isEmpty())
        assertTrue(logic.incognito)
    }

    @Test
    fun nothingIsLearnedWhenTheAppAsksForNoPersonalisedLearning() {
        start(InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null, 0))
        assertTrue(logic.incognito)
        type("hello ")
        assertTrue(provider.committed.isEmpty())
        assertTrue(provider.requests.isEmpty() || provider.requests.all { it.incognito })
    }

    @Test
    fun forcedIncognitoStopsLearningInNormalFields() {
        logic.config.incognitoForce = true
        start()
        type("hello ")
        assertTrue(provider.committed.isEmpty())
        assertTrue(provider.requests.all { it.incognito })
    }

    @Test
    fun finishedWordsAreHandedToTheProviderWithTheWordBefore() {
        start()
        type("good morning ")
        assertEquals(listOf("good" to null, "morning" to "good"), provider.committed)
    }

    @Test
    fun undoneCorrectionsAreNotReportedInIncognito() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = true)) else emptyList() }
        logic.config.incognitoForce = true
        start()
        type("teh ")
        logic.onDelete(0)
        type(" ")
        assertTrue(provider.rejected.isEmpty())
    }

    @Test
    fun enterRunsTheFieldsActionAndSendsNoNewline() {
        start(InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH, null, 0))
        type("cats")
        logic.onEnter()
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), ed.actions)
        assertEquals(0, ed.enters)
        assertEquals("cats|", ed.dump())
    }

    @Test
    fun enterFallsBackToANewlineWhenTheActionIsRefused() {
        ed.actionResult = false
        start(InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND, null, 0))
        logic.onEnter()
        assertEquals(1, ed.enters)
    }

    @Test
    fun enterInAMultiLineFieldTypesANewline() {
        start(InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_DONE, null, 0))
        type("a")
        logic.onEnter()
        assertEquals(1, ed.enters)
        assertTrue(ed.actions.isEmpty())
        assertEquals("a\n|", ed.dump())
    }

    @Test
    fun movingTheCursorAwayDropsTheComposingState() {
        provider.respond = { r -> if (r.composing.isEmpty()) emptyList() else listOf(Candidate(r.composing + "x", CandidateKind.COMPLETION)) }
        start()
        type("abc")
        assertEquals("abcx", recorder.suggestions.single().text)
        logic.onSelectionUpdate(0, 0, -1, -1) // the user tapped to the start of the field
        assertFalse(logic.isComposing)
        assertEquals("abc|", ed.dump(), "the word stays in the field but is no longer being composed")
        assertTrue(recorder.suggestions.isEmpty(), "the strip no longer offers completions of the dropped word")
    }

    @Test
    fun selectionUpdatesCausedByOurOwnEditsAreIgnored() {
        start()
        type("abc")
        logic.onSelectionUpdate(3, 3, 0, 3)
        assertTrue(logic.isComposing)
        assertEquals("abc", logic.composingText)
    }

    @Test
    fun fieldsWithoutComposingTypeStraightIn() {
        start(InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0, null, 0))
        type("me@x")
        assertEquals("me@x|", ed.dump())
        assertFalse(logic.isComposing)
        assertTrue(recorder.suggestions.isEmpty())
    }

    @Test
    fun digitsDoNotStartAWordButStayInsideOne() {
        start()
        type("12")
        assertFalse(logic.isComposing)
        assertEquals("12|", ed.dump())
        type(" ab1")
        assertEquals("12 [ab1|]", ed.dump())
    }

    @Test
    fun anApostropheInsideAWordKeepsItTogether() {
        start()
        type("don't")
        assertEquals("[don't|]", ed.dump())
    }

    @Test
    fun aLeadingApostropheDoesNotStartAWord() {
        start()
        type("'hi")
        assertEquals("'[hi|]", ed.dump())
    }

    @Test
    fun combiningMarksStayInTheWord() {
        start()
        type("क")
        logic.onText("ा")
        assertEquals("[का|]", ed.dump())
    }

    @Test
    fun typingOverASelectionReplacesIt() {
        val e = FakeTextEditor("hello world")
        e.select(6, 11)
        start(editor = e)
        logic.onText("x")
        assertEquals("hello [x|]", e.dump())
    }

    @Test
    fun aMultiCharacterKeyEndsTheWordAndIsTypedWhole() {
        start()
        type("example")
        logic.onText(".com")
        assertEquals("example.com|", ed.dump())
        assertFalse(logic.isComposing)
    }

    @Test
    fun deleteWordRemovesTheWordBeforeTheCursor() {
        val e = FakeTextEditor("one two three")
        start(editor = e)
        logic.deleteWord()
        assertEquals("one two |", e.dump())
        logic.deleteWord()
        assertEquals("one |", e.dump())
    }

    @Test
    fun deleteWordRemovesAPunctuationRunAsOneUnit() {
        val e = FakeTextEditor("wow!!!")
        start(editor = e)
        logic.deleteWord()
        assertEquals("wow|", e.dump())
    }

    @Test
    fun deleteWordClearsTheComposingWord() {
        start()
        type("hello")
        logic.deleteWord()
        assertEquals("|", ed.dump())
        assertFalse(logic.isComposing)
    }

    @Test
    fun suggestionsAreTrimmedToThreeSlots() {
        provider.respond = { listOf(Candidate("a"), Candidate("b"), Candidate("c"), Candidate("d")) }
        start()
        type("x")
        assertEquals(listOf("a", "b", "c"), recorder.suggestions.map { it.text })
    }

    @Test
    fun suggestionsCanBeHiddenWhileCorrectionStillWorks() {
        provider.respond = { listOf(Candidate("the", autoCorrect = true)) }
        logic.config.suggestions = false
        start()
        type("teh")
        assertTrue(recorder.suggestions.isEmpty())
        type(" ")
        assertEquals("the |", ed.dump())
    }

    @Test
    fun theProviderIsToldWhichWordsCameBefore() {
        start()
        type("see you soon. ok bye")
        val last = provider.requests.last()
        assertEquals("bye", last.composing)
        assertEquals(listOf("ok"), last.previousWords)
    }

    @Test
    fun leavingTheFieldFinishesTheWordAndClearsTheStrip() {
        start()
        type("abc")
        logic.finishInput()
        assertEquals("abc|", ed.dump())
        assertTrue(recorder.suggestions.isEmpty())
    }

    @Test
    fun spaceWithoutAnyWordJustTypesASpace() {
        start()
        logic.onSpace()
        assertEquals(" |", ed.dump())
    }
}
