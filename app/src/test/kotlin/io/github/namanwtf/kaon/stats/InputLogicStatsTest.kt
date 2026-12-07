package io.github.namanwtf.kaon.stats

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The counters as [InputLogic] feeds them: what counts as a typed, swiped, suggested and flicked word, what a correction and
 * its undo do, and that nothing is counted where nothing may be learned either (password, incognito, no-suggestion fields).
 */
class InputLogicStatsTest {

    /** "teh" is corrected to "the"; "wor" is completed to "work" and "world"; the empty word is followed by "you". */
    private class Provider : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = when (request.composing) {
            "" -> listOf(Candidate("you", CandidateKind.NEXT_WORD))
            "teh" -> listOf(Candidate("the", CandidateKind.CORRECTION, autoCorrect = request.allowAutoCorrect), Candidate("teh", CandidateKind.TYPED))
            "wor" -> listOf(Candidate("wor", CandidateKind.TYPED), Candidate("work", CandidateKind.COMPLETION), Candidate("world", CandidateKind.COMPLETION))
            else -> listOf(Candidate(request.composing, CandidateKind.TYPED))
        }
    }

    private class Listener : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private var now = 10_000L
    private val store = MemoryStatsStore()
    private val stats = TypingStats(store, { now })
    private val logic = InputLogic(Provider(), Listener()) { now }.also { it.stats = stats }
    private val ed = FakeTextEditor()

    private fun profile(inputType: Int = InputType.TYPE_CLASS_TEXT, ime: Int = 0) = InputProfile.from(inputType, ime, null, 0)

    private fun start(p: InputProfile = profile()) = logic.startInput(ed, p)

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    private fun counts() = stats.snapshot()

    @Test
    fun aWordAnEmojiFinishedCountsAsAPickedSuggestionNotACorrection() {
        start()
        type("happy birthd")
        logic.insertEmoji("🎂", suggestion = true, completeTo = "birthday")
        assertEquals(0, counts()[Counter.AUTOCORRECTED], "finishing the word the emoji was offered for is not a correction")
        assertEquals(1, counts()[Counter.WORDS_PICKED])
        assertEquals(1, counts()[Counter.TAPS_SAVED], "the letters it added, less the tap on the emoji")
        assertEquals(2, counts().wordsTyped, "happy and birthday")
    }

    @Test
    fun typedWordsAreCountedWhenTheyAreFinished() {
        start()
        type("hello wor")
        assertEquals(1, counts().wordsTyped, "the word still being typed is not counted yet")
        type("ld ")
        assertEquals(2, counts().wordsTyped)
        assertEquals(2, counts()[Counter.WORDS_TAPPED])
        assertEquals(0, counts()[Counter.TAPS_SAVED])
    }

    @Test
    fun aWordEndedByPunctuationOrEnterIsCountedToo() {
        start()
        type("one")
        logic.onText(",")
        type("two")
        logic.onEnter()
        assertEquals(2, counts().wordsTyped)
    }

    @Test
    fun numbersAndSymbolsAreNotWords() {
        start()
        type("123 ")
        logic.onText("#")
        logic.onText("4")
        type(" ")
        assertEquals(0, counts().wordsTyped)
    }

    @Test
    fun aPieceOfAWordAlreadyInTheTextIsNotAWordOfItsOwn() {
        start()
        type("work ")
        logic.moveCursor(-1, 0) // the caret is right after "work": what is typed now continues that word
        type("ing")
        logic.onSpace()
        assertEquals(1, counts().wordsTyped, "work is a word; the ing after it is a piece of it")
    }

    @Test
    fun aWordReopenedWithBackspaceAndFinishedAgainCountsAgain() {
        start()
        type("work ")
        logic.onDelete(0)
        type("ing ")
        assertEquals(2, counts().wordsTyped, "documented: a word you edit and finish again is counted again")
    }

    @Test
    fun anAutoCorrectionIsCountedAndTheWordIsStillATappedWord() {
        start()
        type("teh ")
        assertEquals("the |", ed.dump())
        assertEquals(1, counts()[Counter.AUTOCORRECTED])
        assertEquals(1, counts()[Counter.WORDS_TAPPED])
        assertEquals(0, counts()[Counter.AUTOCORRECT_UNDONE])
    }

    @Test
    fun backspaceRightAfterACorrectionCountsAsUndoneAndTheWordIsNotCountedTwice() {
        start()
        type("teh ")
        logic.onDelete(0)
        assertEquals("[teh|]", ed.dump())
        assertEquals(1, counts()[Counter.AUTOCORRECTED])
        assertEquals(1, counts()[Counter.AUTOCORRECT_UNDONE])
        assertEquals(0, counts().wordsTyped, "the word is back in the field, unfinished")
        type(" ")
        assertEquals(1, counts().wordsTyped, "finished again as typed: counted once")
        assertEquals(1, counts()[Counter.AUTOCORRECTED], "teh is not corrected again")
    }

    @Test
    fun aBackspaceThatIsNotRightAfterACorrectionIsNotAnUndo() {
        start()
        type("teh ")
        type("x")
        logic.onDelete(0)
        logic.onDelete(0)
        assertEquals(0, counts()[Counter.AUTOCORRECT_UNDONE])
    }

    @Test
    fun aWordPickedFromTheStripIsCountedWithTheLettersItSaved() {
        start()
        type("wor")
        logic.onCandidate(2) // "world": 5 letters, 3 typed, one tap
        val s = counts()
        assertEquals(1, s[Counter.WORDS_PICKED])
        assertEquals(1, s.wordsTyped)
        assertEquals(1, s[Counter.TAPS_SAVED])
        assertEquals("world |", ed.dump())
    }

    @Test
    fun aNextWordSuggestionIsAPickedWord() {
        start()
        logic.onCandidate(0) // "you" with nothing typed
        assertEquals(1, counts()[Counter.WORDS_PICKED])
        assertEquals(2, counts()[Counter.TAPS_SAVED])
    }

    @Test
    fun aFlickedWordIsCountedByItsOwnMethod() {
        start()
        type("wo")
        logic.onFlickWord("world") // 5 letters, 2 typed, one flick
        val s = counts()
        assertEquals(1, s[Counter.WORDS_FLICKED])
        assertEquals(0, s[Counter.WORDS_PICKED])
        assertEquals(2, s[Counter.TAPS_SAVED])
    }

    @Test
    fun aSwipedWordIsCountedWithItsSavedTaps() {
        start()
        logic.onSwipeWords(listOf("hello", "hells"))
        val s = counts()
        assertEquals(1, s[Counter.WORDS_SWIPED])
        assertEquals(4, s[Counter.TAPS_SAVED])
        assertEquals(1.0, s.swipeShare)
    }

    @Test
    fun aSwipeFinishesTheWordBeingTypedFirstAndCountsBoth() {
        start()
        type("ab")
        logic.onSwipeWords(listOf("hello"))
        val s = counts()
        assertEquals(1, s[Counter.WORDS_TAPPED])
        assertEquals(1, s[Counter.WORDS_SWIPED])
        assertEquals(0.5, s.swipeShare)
    }

    @Test
    fun backspaceRightAfterASwipeTakesTheSwipeBackOutOfTheNumbers() {
        start()
        logic.onSwipeWords(listOf("hello"))
        logic.onDelete(0)
        assertEquals("|", ed.dump())
        assertTrue(counts().isEmpty)
    }

    @Test
    fun swappingASwipedWordFromTheStripKeepsOneWord() {
        start()
        logic.onSwipeWords(listOf("hells", "hello", "hi"))
        logic.onCandidate(2) // "hi": 2 letters
        val s = counts()
        assertEquals(1, s[Counter.WORDS_SWIPED])
        assertEquals(0, s[Counter.WORDS_PICKED], "a swap is not a new word")
        assertEquals(1, s[Counter.TAPS_SAVED])
        assertEquals("hi |", ed.dump())
    }

    @Test
    fun dictatedWordsAreNotCounted() {
        start()
        logic.insertDictation("this was said out loud")
        assertEquals(0, counts().wordsTyped)
    }

    // ---- where nothing is counted ----

    private fun typeSomeOfEverything() {
        type("teh ")
        logic.onDelete(0)
        type(" hello ")
        logic.onSwipeWords(listOf("swiped"))
        type("wor")
        logic.onCandidate(2)
        type("wo")
        logic.onFlickWord("world")
    }

    @Test
    fun anOrdinaryFieldCountsEveryKind() {
        start()
        typeSomeOfEverything()
        val s = counts()
        assertTrue(s[Counter.WORDS_TAPPED] > 0 && s[Counter.WORDS_SWIPED] > 0 && s[Counter.WORDS_PICKED] > 0 && s[Counter.WORDS_FLICKED] > 0)
        assertTrue(s[Counter.AUTOCORRECTED] > 0 && s[Counter.AUTOCORRECT_UNDONE] > 0 && s[Counter.TAPS_SAVED] > 0)
    }

    private fun assertNothingCounted(p: InputProfile) {
        start(p)
        typeSomeOfEverything()
        assertTrue(counts().isEmpty, "counted something: ${counts()[Counter.WORDS_TAPPED]} typed")
    }

    @Test
    fun nothingIsCountedInATextPasswordField() =
        assertNothingCounted(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))

    @Test
    fun nothingIsCountedInAVisiblePasswordField() =
        assertNothingCounted(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))

    @Test
    fun nothingIsCountedInANumberPasswordField() =
        assertNothingCounted(profile(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))

    @Test
    fun nothingIsCountedInAFieldThatAsksForNoSuggestions() =
        assertNothingCounted(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))

    @Test
    fun nothingIsCountedInAFieldThatAsksForNoPersonalisedLearning() =
        assertNothingCounted(profile(ime = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))

    @Test
    fun nothingIsCountedWhenIncognitoIsForcedEverywhere() {
        logic.config.incognitoForce = true
        assertNothingCounted(profile())
    }

    @Test
    fun nothingIsCountedInEmailAndUrlFields() {
        assertNothingCounted(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertNothingCounted(profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI))
    }

    @Test
    fun leavingAnIncognitoFieldForAnOrdinaryOneCountsAgain() {
        start(profile(ime = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        type("hello ")
        assertTrue(counts().isEmpty)
        logic.finishInput()
        start()
        type("hello ")
        assertEquals(1, counts().wordsTyped)
    }

    @Test
    fun withTheMasterSwitchOffNothingIsCounted() {
        stats.enabled = false
        start()
        typeSomeOfEverything()
        assertTrue(counts().isEmpty)
        stats.enabled = true
        type("hello ")
        assertEquals(1, counts().wordsTyped)
    }

    @Test
    fun choosingTheWordAsItWasTypedFromTheStripIsATappedWord() {
        start()
        type("teh")
        logic.onCandidate(1) // the strip's "as typed" slot, not the correction
        val s = counts()
        assertEquals("teh |", ed.dump())
        assertEquals(1, s[Counter.WORDS_TAPPED])
        assertEquals(0, s[Counter.WORDS_PICKED], "nothing was suggested, so nothing was picked")
        assertEquals(0, s[Counter.TAPS_SAVED])
        assertEquals(0, s[Counter.AUTOCORRECTED])
    }

    @Test
    fun aRealSuggestionIsStillPickedNotTapped() {
        start()
        type("teh")
        logic.onCandidate(0) // "the"
        assertEquals(1, counts()[Counter.WORDS_PICKED])
        assertEquals(0, counts()[Counter.WORDS_TAPPED])
    }

    /** Runs the same keys on a keyboard with a stats object and on one without: the field and the strip must match at every step. */
    @Test
    fun withoutAStatsObjectTypingWorksAsBefore() {
        val plain = InputLogic(Provider(), Listener()) { now }
        val plainField = FakeTextEditor()
        plain.startInput(plainField, profile())
        start()
        val steps: List<Pair<String, (InputLogic) -> Unit>> = listOf(
            "finish a corrected word" to { l -> for (ch in "teh ") if (ch == ' ') l.onSpace() else l.onText(ch.toString()) },
            "undo the correction" to { l -> l.onDelete(0) },
            "finish a plain word" to { l -> for (ch in " hello ") if (ch == ' ') l.onSpace() else l.onText(ch.toString()) },
            "punctuation and enter" to { l -> l.onText("x"); l.onText(","); l.onText("y"); l.onEnter() },
            "swipe commit" to { l -> l.onSwipeWords(listOf("hells", "hello", "hi")) },
            "swap the swiped word" to { l -> l.onCandidate(2) },
            "swipe commit again" to { l -> l.onSwipeWords(listOf("swiped")) },
            "undo the swipe" to { l -> l.onDelete(0) },
            "pick a completion" to { l -> for (ch in "wor") l.onText(ch.toString()); l.onCandidate(2) },
            "pick the as-typed slot" to { l -> for (ch in "teh") l.onText(ch.toString()); l.onCandidate(1) },
            "pick a next word" to { l -> l.onCandidate(0) },
            "flick a word" to { l -> for (ch in "wo") l.onText(ch.toString()); l.onFlickWord("world") },
            "dictation" to { l -> l.insertDictation("said aloud") },
        )
        for ((name, step) in steps) {
            step(plain)
            step(logic)
            assertEquals(plainField.dump(), ed.dump(), "the text after: $name")
        }
        assertTrue(counts().wordsTyped > 0, "the with-stats keyboard did count")
    }

    @Test
    fun typingCostsNoDiskWriteUntilTheKeyboardIsDone() {
        start()
        repeat(200) { type("hello ") }
        assertEquals(200, counts().wordsTyped)
        assertEquals(0, store.writes)
        stats.flush()
        assertEquals(1, store.writes)
    }
}
