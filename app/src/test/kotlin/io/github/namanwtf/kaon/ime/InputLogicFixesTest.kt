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
        val wordsWanted = ArrayList<Boolean>()
        override fun onWordsWanted(wanted: Boolean) { wordsWanted += wanted }
    }

    private class Recorder : InputLogic.Listener {
        var suggestionCalls = 0
        var shiftCalls = 0
        var shift = AutoShift.NONE
        var strip: List<Candidate> = emptyList()
        override fun onSuggestions(candidates: List<Candidate>) { suggestionCalls++; strip = candidates }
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

    @Test
    fun theProviderIsToldWhetherTheStripShowsWordsWhenAFieldStarts() {
        logic.startInput(null, profile())
        logic.config.suggestions = false
        logic.startInput(null, profile())
        logic.config.suggestions = true
        logic.startInput(null, profile())
        assertEquals(listOf(true, false, true), provider.wordsWanted)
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
        val ed = FakeTextEditor("world")
        logic.startInput(ed, profile())
        repeat(3) { logic.onDelete(1) } // held: the word is not reopened, and the field is left with "wo"
        assertEquals("wo|", ed.dump())
        assertFalse(logic.isComposing)
        type("rld ")
        assertEquals("world ", ed.text.toString())
        assertTrue(provider.requests.filter { it.composing == "rld" }.none { it.allowAutoCorrect })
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
        // with nothing typed the strip shows the word before the caret, so it shows where the caret is
        provider.respond = { r -> if (r.composing.isEmpty()) listOf(Candidate(r.previousWords.lastOrNull() ?: "-", CandidateKind.NEXT_WORD)) else emptyList() }
        val ed = FakeTextEditor(longText, 110)
        logic.startInput(ed, profile())
        val wordAt100 = TextUtil.previousWords(longText.substring(0, 110), 0, 1).last()
        val wordAt90 = TextUtil.previousWords(longText.substring(0, 100), 0, 1).last()
        assertTrue(wordAt100 != wordAt90)
        assertEquals(listOf(wordAt100), recorder.strip.map { it.text })
        val strip = recorder.suggestionCalls
        val shifts = recorder.shiftCalls
        val before = ed.textBeforeCalls
        val after = ed.textAfterCalls
        val checks = ed.selectionChecks
        logic.beginCursorBurst()
        repeat(10) { logic.moveCursor(-1) }
        assertEquals(100, ed.cursor)
        assertEquals(before + 1, ed.textBeforeCalls, "one read of the text before the caret for the whole drag")
        assertEquals(after + 1, ed.textAfterCalls)
        assertEquals(checks + 1, ed.selectionChecks)
        assertEquals(strip, recorder.suggestionCalls, "no strip work during the drag")
        assertEquals(listOf(wordAt100), recorder.strip.map { it.text }, "the strip is not touched during the drag")
        assertEquals(shifts, recorder.shiftCalls, "no capitalisation work during the drag")
        logic.endCursorBurst()
        assertEquals(strip + 1, recorder.suggestionCalls)
        assertEquals(shifts + 1, recorder.shiftCalls)
        assertEquals(listOf(wordAt90), recorder.strip.map { it.text }, "at the end the strip follows the caret's final place")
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
    fun forgettingAfterASwipeLeavesTheSwipedWordAloneWhenANextWordIsTapped() {
        provider.respond = { r -> if (r.composing.isEmpty()) listOf(Candidate("next", CandidateKind.NEXT_WORD)) else emptyList() }
        provider.forgettable = setOf("zorblax")
        val ed = FakeTextEditor("")
        logic.startInput(ed, profile())
        logic.onSwipeWords(listOf("zorblax", "zorbax"))
        assertEquals("zorblax |", ed.dump())
        assertEquals("zorblax", logic.onCandidateLongPress(0))
        assertEquals(listOf("next"), logic.currentCandidates.map { it.text })
        logic.onCandidate(0)
        assertEquals("zorblax next |", ed.dump(), "the next word goes after the swiped one, it does not replace it")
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

    // ---- review: emoji are not word characters ----

    @Test
    fun doubleSpaceAfterAnEmojiGivesTwoSpacesNotAFullStop() {
        for (emoji in listOf("\u2764\uFE0F", "\u2764\uFE0E", "1\uFE0F\u20E3", "\uD83D\uDC4D", "\uD83D\uDC68\u200D\uD83D\uDC69")) {
            val ed = FakeTextEditor("love you $emoji")
            logic.startInput(ed, profile())
            logic.onSpace()
            now += 200
            logic.onSpace()
            assertEquals("love you $emoji  ", ed.text.toString(), emoji)
        }
    }

    @Test
    fun aWordTypedRightAfterAnEmojiIsCorrectedAndLearnedLikeAnyOther() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", autoCorrect = r.allowAutoCorrect)) else emptyList() }
        for (emoji in listOf("\u2764\uFE0F", "1\uFE0F\u20E3", "\uD83D\uDC4D")) {
            provider.committed.clear()
            val ed = FakeTextEditor(emoji)
            logic.startInput(ed, profile())
            type("teh ")
            assertEquals(emoji + "the ", ed.text.toString(), emoji)
            assertEquals(listOf("the"), provider.committed, emoji)
        }
    }

    // ---- review: a field that ignores the composing region ----

    @Test
    fun aFieldThatIgnoredTheComposingRegionIsNotComposedInto() {
        val ed = FakeTextEditor("say hello")
        logic.startInput(ed, profile())
        // this field has reported composing regions before
        type("x")
        logic.onSelectionUpdate(ed.selStart, ed.selEnd, ed.compositionRange().first, ed.compositionRange().second)
        logic.onDelete(0) // removes the x
        logic.onDelete(0) // removes an l and reopens "hell" where it stands
        assertEquals("say [hell|]", ed.dump())
        assertTrue(logic.isComposing)
        // the field took the region but reports none: it did not take it
        logic.onSelectionUpdate(ed.selStart, ed.selEnd, -1, -1)
        assertFalse(logic.isComposing)
    }

    @Test
    fun aFieldThatNeverReportsAComposingRegionKeepsTheReopenedWord() {
        val ed = FakeTextEditor("say hello")
        logic.startInput(ed, profile())
        logic.onDelete(0)
        assertTrue(logic.isComposing)
        logic.onSelectionUpdate(ed.selStart, ed.selEnd, -1, -1)
        assertTrue(logic.isComposing, "a web view style field: its report is just the echo")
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
