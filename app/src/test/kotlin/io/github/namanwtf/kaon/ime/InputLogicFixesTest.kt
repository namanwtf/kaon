package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Typing-core fixes: word fragments, reopening a word, the trackpad drag, Hindi double space. */
class InputLogicFixesTest {

    private class Provider : SuggestionProvider {
        val forgotten = ArrayList<String>()
        var forgettable = setOf<String>()
        override fun forgetWord(word: String, languageId: String): Boolean {
            forgotten += word
            return word in forgettable
        }
        var respond: (SuggestionRequest) -> List<Candidate> = { emptyList() }
        val requests = ArrayList<SuggestionRequest>()
        val committed = ArrayList<String>()
        override fun suggest(request: SuggestionRequest): List<Candidate> {
            requests += request
            return respond(request)
        }
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
            committed += word
        }
    }

    private class Recorder : InputLogic.Listener {
        var suggestionCalls = 0
        var shiftCalls = 0
        var shift = AutoShift.NONE
        override fun onSuggestions(candidates: List<Candidate>) { suggestionCalls++ }
        override fun onAutoShift(shift: AutoShift) { shiftCalls++; this.shift = shift }
    }

    private var now = 10_000L
    private val provider = Provider()
    private val recorder = Recorder()
    private val logic = InputLogic(provider, recorder) { now }

    private fun profile() = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0)

    private fun type(s: String) {
        for (ch in s) {
            if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
            now += 150
        }
    }

    // ---- M3: a fragment next to a word ----

    @Test
    fun theEndingTypedAfterAWordIsNotAutoCorrectedOrLearnedOnItsOwn() {
        provider.respond = { r -> if (r.composing == "ing") listOf(Candidate("in", autoCorrect = r.allowAutoCorrect)) else emptyList() }
        val ed = FakeTextEditor("work")
        logic.startInput(ed, profile())
        type("ing ")
        assertEquals("working ", ed.text.toString())
        assertTrue(provider.requests.filter { it.composing.isNotEmpty() }.none { it.allowAutoCorrect }, "no auto-correct for the fragment")
        assertTrue("ing" !in provider.committed, provider.committed.toString())
    }

    @Test
    fun aWordTypedAfterASpaceIsStillCorrectedAndLearned() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = r.allowAutoCorrect)) else emptyList() }
        val ed = FakeTextEditor("work ")
        logic.startInput(ed, profile())
        type("teh ")
        assertEquals("work the ", ed.text.toString())
        assertEquals(listOf("the"), provider.committed)
    }

    @Test
    fun theRestOfAWordTypedAfterHoldingBackspaceIsNotJudgedAlone() {
        provider.respond = { r -> if (r.composing == "rld") listOf(Candidate("old", autoCorrect = r.allowAutoCorrect)) else emptyList() }
        val ed = FakeTextEditor("wo")
        logic.startInput(ed, profile())
        type("rld ")
        assertEquals("world ", ed.text.toString())
    }

    @Test
    fun aWordAfterAnOpeningQuoteIsJudgedAsAWord() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = r.allowAutoCorrect)) else emptyList() }
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("'teh ")
        assertEquals("'the ", ed.text.toString())
    }

    // ---- M5: reopening a word ----

    @Test
    fun backspaceThroughAWordMarksTheRestComposingWithoutRewritingIt() {
        val ed = FakeTextEditor("say hello")
        logic.startInput(ed, profile())
        logic.onDelete(0)
        assertEquals("say [hell|]", ed.dump())
        assertEquals(1, ed.regionCalls)
        assertEquals(0, ed.deletes, "the word was not deleted and typed again")
        assertTrue(logic.isComposing)
        type("o")
        assertEquals("say [hello|]", ed.dump())
    }

    @Test
    fun aFieldThatCannotTakeAComposingRegionStillGetsTheWordRewritten() {
        val ed = FakeTextEditor("say hello").also { it.composingRegionWorks = false }
        logic.startInput(ed, profile())
        logic.onDelete(0)
        assertEquals("say [hell|]", ed.dump())
        assertEquals(1, ed.deletes)
    }

    // ---- M8: a trackpad drag ----

    private val longText = "The quick brown fox jumps over the lazy dog. ".repeat(6)

    @Test
    fun aDragReadsTheTextAroundTheCaretOnceAndRefreshesOnlyAtTheEnd() {
        val ed = FakeTextEditor(longText, 100)
        logic.startInput(ed, profile())
        val strip = recorder.suggestionCalls
        val shifts = recorder.shiftCalls
        val before = ed.textBeforeCalls
        val after = ed.textAfterCalls
        val checks = ed.selectionChecks
        logic.beginCursorBurst()
        repeat(10) { logic.moveCursor(-1) }
        assertEquals(90, ed.cursor)
        assertEquals(before + 1, ed.textBeforeCalls, "one read of the text before the caret for the whole drag")
        assertEquals(after + 1, ed.textAfterCalls)
        assertEquals(checks + 1, ed.selectionChecks)
        assertEquals(strip, recorder.suggestionCalls, "no strip work during the drag")
        assertEquals(shifts, recorder.shiftCalls, "no capitalisation work during the drag")
        logic.endCursorBurst()
        assertEquals(strip + 1, recorder.suggestionCalls)
        assertEquals(shifts + 1, recorder.shiftCalls)
    }

    @Test
    fun aDragFollowsTheCaretAcrossWhatWasReadAndOverWholeEmoji() {
        val ed = FakeTextEditor("a👍 b ".repeat(30), 0)
        logic.startInput(ed, profile())
        logic.beginCursorBurst()
        repeat(40) { logic.moveCursor(1) }
        // 40 clusters of "a", thumbs-up, " ", "b", " " (5 per group, the emoji is one step)
        val expected = "a👍 b ".repeat(30).let { t ->
            var p = 0
            repeat(40) { p += if (t.codePointAt(p) > 0xFFFF) 2 else 1 }
            p
        }
        assertEquals(expected, ed.cursor)
        logic.endCursorBurst()
    }

    @Test
    fun aDragEndsAtTheEdgesOfTheText() {
        val ed = FakeTextEditor("abc", 1)
        logic.startInput(ed, profile())
        logic.beginCursorBurst()
        repeat(5) { logic.moveCursor(-1) }
        assertEquals(0, ed.cursor)
        repeat(5) { logic.moveCursor(1) }
        assertEquals(3, ed.cursor)
        logic.endCursorBurst()
    }

    @Test
    fun theFieldMovingItsOwnCaretDuringADragMakesTheNextStepReadAgain() {
        val ed = FakeTextEditor(longText, 100)
        logic.startInput(ed, profile())
        logic.beginCursorBurst()
        logic.moveCursor(-1)
        val before = ed.textBeforeCalls
        ed.userMovesCursor(10)
        logic.onSelectionUpdate(10, 10, -1, -1)
        logic.moveCursor(1)
        assertEquals(11, ed.cursor)
        assertTrue(ed.textBeforeCalls > before)
        logic.endCursorBurst()
    }

    @Test
    fun typingDuringADragOrALostEndDoesNotLeaveAStaleStrip() {
        val ed = FakeTextEditor(longText, 100)
        logic.startInput(ed, profile())
        logic.beginCursorBurst()
        logic.moveCursor(-1)
        val strip = recorder.suggestionCalls
        type("x")
        assertTrue(recorder.suggestionCalls > strip, "an edit refreshes the strip at once")
        logic.endCursorBurst()
    }

    @Test
    fun withoutADragEveryStepStillRefreshes() {
        val ed = FakeTextEditor(longText, 100)
        logic.startInput(ed, profile())
        val strip = recorder.suggestionCalls
        logic.moveCursor(-1)
        logic.moveCursor(-1)
        assertEquals(strip + 2, recorder.suggestionCalls)
    }

    @Test
    fun aDragWithTextSelectedUsesTheArrowKeysAndCollapsesIt() {
        val ed = FakeTextEditor("hello world", 0)
        ed.select(2, 5)
        logic.startInput(ed, profile())
        logic.beginCursorBurst()
        logic.moveCursor(1)
        assertTrue(ed.keyMoves > 0)
        logic.endCursorBurst()
    }

    // ---- L1, L6 ----

    @Test
    fun aWordIsCorrectedBeforeAClosingBracketOrQuote() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = r.allowAutoCorrect)) else emptyList() }
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("(teh) \"teh\" \u201Cteh\u201D teh\u2026")
        assertEquals("(the) \"the\" \u201Cthe\u201D the\u2026", ed.text.toString())
    }

    @Test
    fun theWordTypedAfterASwipeIsPredictedFromTheSwipedWord() {
        provider.respond = { emptyList() }
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("ab")
        provider.requests.clear()
        logic.onSwipeWords(listOf("hello"))
        type("w")
        assertEquals(listOf("hello"), provider.requests.last { it.composing == "w" }.previousWords.takeLast(1))
    }

    // ---- M2: forgetting a learned word from the strip ----

    @Test
    fun aLongPressOnALearnedSuggestionForgetsItAndRefreshesTheStrip() {
        provider.respond = { r -> if (r.composing == "zor") listOf(Candidate("zor", CandidateKind.TYPED), Candidate("zorblax", CandidateKind.COMPLETION)) else emptyList() }
        provider.forgettable = setOf("zorblax")
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("zor")
        val calls = recorder.suggestionCalls
        assertEquals("zorblax", logic.onCandidateLongPress(1))
        assertEquals(listOf("zorblax"), provider.forgotten)
        assertTrue(recorder.suggestionCalls > calls)
        assertEquals("[zor|]", ed.dump(), "the text is not touched")
    }

    @Test
    fun aLongPressOnAWordThereIsNothingToForgetDoesNothing() {
        provider.respond = { r -> if (r.composing == "zor") listOf(Candidate("zor", CandidateKind.TYPED), Candidate("zorro", CandidateKind.COMPLETION)) else emptyList() }
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("zor")
        assertEquals(null, logic.onCandidateLongPress(1))
        assertEquals(null, logic.onCandidateLongPress(2), "no such slot")
    }

    // ---- M10: Hindi ----

    @Test
    fun doubleSpaceAfterAHindiWordThatEndsInAVowelSignGivesTheDanda() {
        logic.locale = "hi-IN"
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        type("मैं घर में") // मैं घर में
        logic.onSpace()
        now += 200
        logic.onSpace()
        assertEquals("मैं घर में। ", ed.text.toString())
    }

    @Test
    fun aDandaAfterAPickedHindiWordTakesTheAutoSpaceAndTheNextWordGetsItBack() {
        logic.locale = "hi-IN"
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        logic.onSwipeWords(listOf("है"))
        logic.onText("।")
        assertEquals("है।", ed.text.toString())
        logic.onText("क")
        assertEquals("है। क", ed.text.toString())
        assertFalse(ed.text.contains("  "))
    }
}
