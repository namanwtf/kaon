package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What happens to the text when a swipe delivers words. */
class InputLogicSwipeTest {

    private class Provider : SuggestionProvider {
        val committed = ArrayList<Pair<String, String?>>()
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            if (request.composing.isEmpty()) emptyList() else listOf(Candidate(request.composing, CandidateKind.TYPED))

        val replaced = ArrayList<Pair<String, String?>>()
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
            committed += word to previousWord
        }

        override fun onSwipeWordReplaced(swiped: String, previousWord: String?, languageId: String) {
            replaced += swiped to previousWord
        }
    }

    private class Recorder : InputLogic.Listener {
        var suggestions: List<Candidate> = emptyList()
        var shift = AutoShift.NONE
        override fun onSuggestions(candidates: List<Candidate>) { suggestions = candidates }
        override fun onAutoShift(shift: AutoShift) { this.shift = shift }
    }

    private var now = 10_000L
    private val provider = Provider()
    private val recorder = Recorder()
    private val logic = InputLogic(provider, recorder) { now }
    private val ed = FakeTextEditor()

    private fun profile(inputType: Int = InputType.TYPE_CLASS_TEXT, ime: Int = 0) =
        InputProfile.from(inputType, ime, null, 0)

    private fun start(p: InputProfile = profile()) = logic.startInput(ed, p)

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    @Test
    fun theContextOfASwipeIsTheWordBeforeTheCursorWithinTheSentence() {
        start()
        assertEquals(null, logic.swipeContextWord(), "an empty field: the start of a sentence")
        type("we")
        assertEquals("we", logic.swipeContextWord(), "the word being typed")
        type(" ")
        assertEquals("we", logic.swipeContextWord())
        logic.onSwipeWords(listOf("are"))
        assertEquals("are", logic.swipeContextWord(), "a swiped word is the context of the next one")
        type("here. ")
        assertEquals(null, logic.swipeContextWord(), "a new sentence")
    }

    @Test
    fun aWordSwipedAfterATypedElisionHeadJoinsItWithElidedWordsOn() {
        logic.languageId = "fr_azerty"
        logic.config.swipeElisions = true
        start()
        type("je vois l'")
        logic.onSwipeWords(listOf("homme", "hommes"))
        assertEquals("je vois l'homme |", ed.dump())
        assertEquals(listOf("homme", "hommes"), recorder.suggestions.map { it.text })
        // a glued form swiped after the head takes no second head ("qu'" + "qu'il" is "qu'il")
        type("qu’")
        logic.onSwipeWords(listOf("qu'il", "quil"))
        assertEquals("je vois l'homme qu’il |", ed.dump())
        type("d'")
        logic.onSwipeWords(listOf("abord"))
        assertEquals("je vois l'homme qu’il d'abord |", ed.dump())
        // an apostrophe that ends no head of the language ("aujourd'"), or another word: a space as before
        type("aujourd'")
        logic.onSwipeWords(listOf("hui"))
        assertEquals("je vois l'homme qu’il d'abord aujourd' hui |", ed.dump())
    }

    @Test
    fun withElidedWordsOffOrOnALayoutWithoutElisionASpaceGoesInAfterTheHeadAsIn0139() {
        for ((layout, on) in listOf("fr_azerty" to false, "en_qwerty" to true, "de_qwertz" to true)) {
            logic.languageId = layout
            logic.config.swipeElisions = on
            val field = FakeTextEditor()
            logic.startInput(field, profile())
            type("l'")
            logic.onSwipeWords(listOf("homme"))
            assertEquals("l' homme |", field.dump(), "$layout, on: $on")
        }
        logic.languageId = "en_qwerty"
    }

    @Test
    fun theBestWordIsCommittedWithATrailingSpace() {
        start()
        logic.onSwipeWords(listOf("hello", "hells", "hallo"))
        assertEquals("hello |", ed.dump())
        assertFalse(logic.isComposing)
    }

    @Test
    fun theStripOffersTheResults() {
        start()
        logic.onSwipeWords(listOf("hello", "hells", "hallo", "extra"))
        assertEquals(listOf("hello", "hells", "hallo"), recorder.suggestions.map { it.text })
        assertTrue(recorder.suggestions.none { it.autoCorrect })
    }

    @Test
    fun theStripStaysEmptyWhenSuggestionsAreOff() {
        logic.config.suggestions = false
        start()
        logic.onSwipeWords(listOf("hello", "hells"))
        assertEquals("hello |", ed.dump())
        assertTrue(recorder.suggestions.isEmpty())
    }

    @Test
    fun consecutiveSwipesAreSeparatedBySingleSpaces() {
        start()
        logic.onSwipeWords(listOf("hello"))
        logic.onSwipeWords(listOf("world"))
        assertEquals("hello world |", ed.dump())
    }

    @Test
    fun aWordBeingTypedIsFinishedFirstAndSeparated() {
        start()
        type("so")
        logic.onSwipeWords(listOf("hello"))
        assertEquals("so hello |", ed.dump())
    }

    @Test
    fun aSwipeAfterPunctuationGetsASpaceButNotAfterAnOpenerOrSpace() {
        start()
        type("hi,")
        logic.onSwipeWords(listOf("you"))
        assertEquals("hi, you |", ed.dump())

        val e2 = FakeTextEditor()
        logic.startInput(e2, profile())
        logic.onText("(")
        logic.onSwipeWords(listOf("see"))
        assertEquals("(see |", e2.dump())
    }

    @Test
    fun backspaceRightAfterASwipeRemovesTheWordAndItsSpace() {
        start()
        type("so ")
        logic.onSwipeWords(listOf("hello", "hells"))
        logic.onDelete(0)
        assertEquals("so |", ed.dump())
        logic.onDelete(0) // the next backspace is an ordinary one: it eats the space and reopens the word
        assertEquals("[so|]", ed.dump())
    }

    @Test
    fun backspaceUndoOnlyWorksRightAfterTheSwipe() {
        start()
        logic.onSwipeWords(listOf("hello"))
        type("a")
        logic.onDelete(0) // removes the composing "a"
        logic.onDelete(0) // an ordinary backspace: removes the space (and reopens the word), it does not delete the word
        assertEquals("[hello|]", ed.dump())
    }

    @Test
    fun holdingBackspaceKeepsDeletingNormallyAfterTheUndo() {
        start()
        type("ab ")
        logic.onSwipeWords(listOf("hello"))
        logic.onDelete(0)
        logic.onDelete(1)
        assertEquals("ab|", ed.dump())
    }

    @Test
    fun tappingAnAlternativeReplacesTheSwipedWord() {
        start()
        type("so ")
        logic.onSwipeWords(listOf("hello", "hells", "hallo"))
        logic.onCandidate(1)
        assertEquals("so hells |", ed.dump())
        // the strip still offers the same choices, and a second change works too
        assertEquals(listOf("hello", "hells", "hallo"), recorder.suggestions.map { it.text })
        logic.onCandidate(2)
        assertEquals("so hallo |", ed.dump())
        logic.onDelete(0)
        assertEquals("so |", ed.dump())
    }

    @Test
    fun replacingASwipedWordTakesBackThePairItTaught() {
        start()
        type("going ")
        logic.onSwipeWords(listOf("too", "to"))
        assertEquals(("too" to "going"), provider.committed.last())
        logic.onCandidate(1)
        assertEquals("going to |", ed.dump())
        assertEquals(listOf<Pair<String, String?>>("too" to "going"), provider.replaced, "the wrong pair is taken back")
        assertEquals(("to" to "going"), provider.committed.last(), "and the right one learned")
    }

    @Test
    fun theContextOfASwipeIsReadWithoutAskingTheAppAgain() {
        logic.keepSwipeContext = true // swipe typing with the sentence context on
        start()
        type("we are ")
        val calls = ed.textBeforeCalls
        assertEquals("are", logic.swipeContextWord())
        assertEquals(calls, ed.textBeforeCalls, "the words before the cursor are known already")
        logic.onSwipeWords(listOf("here"))
        val after = ed.textBeforeCalls
        assertEquals("here", logic.swipeContextWord())
        assertEquals(after, ed.textBeforeCalls)
    }

    @Test
    fun withSwipeTypingOffTheContextIsStillRightWhenAsked() {
        logic.keepSwipeContext = false // nothing kept per key
        start()
        type("we are ")
        assertEquals("are", logic.swipeContextWord())
    }

    @Test
    fun tappingTheSwipedWordItselfChangesNothing() {
        start()
        type("so ")
        logic.onSwipeWords(listOf("hello", "hells"))
        val committed = provider.committed.size
        logic.onCandidate(0)
        assertEquals("so hello |", ed.dump())
        assertTrue(provider.replaced.isEmpty())
        assertEquals(committed, provider.committed.size)
    }

    @Test
    fun anAlternativeIsNotAppliedWhenTheTextChangedMeanwhile() {
        start()
        logic.onSwipeWords(listOf("hello", "hells"))
        logic.onText("x")
        // the strip now shows suggestions for "x"; the stale alternatives are gone and nothing is replaced
        assertEquals("hello [x|]", ed.dump())
    }

    @Test
    fun typingAfterASwipeContinuesNormally() {
        start()
        logic.onSwipeWords(listOf("hello"))
        type("wo")
        assertEquals("hello [wo|]", ed.dump())
    }

    @Test
    fun aSpaceTapAfterASwipeOnlyConfirmsTheSpaceTheSwipeAdded() {
        start()
        logic.onSwipeWords(listOf("hello"))
        now += 300
        logic.onSpace()
        assertEquals("hello |", ed.dump())
    }

    @Test
    fun twoSpaceTapsAfterASwipeMakeAPeriod() {
        start()
        logic.onSwipeWords(listOf("hello"))
        now += 300
        logic.onSpace()
        now += 200
        logic.onSpace()
        assertEquals("hello. |", ed.dump())
    }

    @Test
    fun aSpaceTapAfterAnAlternativeWasPickedFromTheStripDoesNotMakeAPeriod() {
        start()
        logic.onSwipeWords(listOf("hello", "hullo"))
        logic.onCandidate(1)
        now += 100
        logic.onSpace()
        assertEquals("hullo |", ed.dump())
    }

    @Test
    fun aSpaceTapAfterAFlickedWordDoesNotMakeAPeriod() {
        start()
        logic.onFlickWord("hello")
        now += 100
        logic.onSpace()
        assertEquals("hello |", ed.dump())
    }

    @Test
    fun punctuationAfterASwipeReplacesTheAutoSpace() {
        start()
        logic.onSwipeWords(listOf("hello"))
        logic.onText(".")
        assertEquals("hello.|", ed.dump())
    }

    @Test
    fun aSwipeOverASelectionReplacesIt() {
        val e = FakeTextEditor("abc def")
        e.selStart = 4
        e.selEnd = 7
        logic.startInput(e, profile())
        logic.onSwipeWords(listOf("xyz"))
        assertEquals("abc xyz |", e.dump())
    }

    @Test
    fun wordsAreLearnedWithTheirPreviousWord() {
        start()
        type("so ")
        logic.onSwipeWords(listOf("hello", "hells"))
        assertEquals("hello" to "so", provider.committed.last())
    }

    @Test
    fun nothingIsLearnedInIncognitoFields() {
        start(profile(ime = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        logic.onSwipeWords(listOf("hello", "hells"))
        assertEquals("hello |", ed.dump())
        assertTrue(provider.committed.isEmpty())
        logic.onCandidate(1)
        assertEquals("hells |", ed.dump())
        assertTrue(provider.committed.isEmpty())
    }

    @Test
    fun nothingIsLearnedWhenIncognitoIsForced() {
        logic.config.incognitoForce = true
        start()
        logic.onSwipeWords(listOf("hello"))
        assertTrue(provider.committed.isEmpty())
    }

    @Test
    fun nothingIsLearnedInAFieldThatAsksForNoSuggestions() {
        start(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        logic.onSwipeWords(listOf("hello", "hells"))
        assertEquals("hello |", ed.dump())
        assertTrue(provider.committed.isEmpty())
        logic.onCandidate(1)
        assertEquals("hells |", ed.dump())
        assertTrue(provider.committed.isEmpty())
    }

    @Test
    fun swipedWordsAreStillLearnedInAnOrdinaryField() {
        start()
        logic.onSwipeWords(listOf("hello"))
        assertEquals(listOf<Pair<String, String?>>("hello" to null), provider.committed)
    }

    @Test
    fun swipeWordsAreIgnoredInFieldsThatAreNotPlainText() {
        for (type in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_NUMBER,
        )) {
            val e = FakeTextEditor()
            logic.startInput(e, profile(type))
            logic.onSwipeWords(listOf("hello"))
            assertEquals("|", e.dump(), "type $type")
        }
    }

    @Test
    fun emptyOrBlankResultsDoNothing() {
        start()
        logic.onSwipeWords(emptyList())
        logic.onSwipeWords(listOf(""))
        assertEquals("|", ed.dump())
    }

    @Test
    fun withoutAnEditorNothingHappens() {
        logic.onSwipeWords(listOf("hello"))
        assertEquals("|", ed.dump())
    }

    @Test
    fun editsAreBatched() {
        start()
        type("so")
        logic.onSwipeWords(listOf("hello"))
        logic.onCandidate(0)
        assertFalse(ed.unbalanced)
        assertEquals(0, ed.batchDepth)
    }

    @Test
    fun theUndoStateDoesNotSurviveAFieldChange() {
        start()
        logic.onSwipeWords(listOf("hello"))
        val e = FakeTextEditor("hello ")
        logic.startInput(e, profile())
        logic.onDelete(0)
        assertEquals("[hello|]", e.dump()) // an ordinary backspace, not an undo of the old swipe
    }

    @Test
    fun doubleSpaceInHindiTypesTheDanda() {
        logic.locale = "hi-IN"
        start()
        type("ab")
        logic.onSpace()
        now += 200
        logic.onSpace()
        assertEquals("ab\u0964 |", ed.dump())
    }
}
