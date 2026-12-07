package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Putting emoji into the text, the Undo offers, and the word the emoji suggestions are asked about. */
class InputLogicEmojiTest {
    private class Provider : SuggestionProvider {
        val committed = ArrayList<String>()
        var respond: (SuggestionRequest) -> List<Candidate> = { emptyList() }
        override fun suggest(request: SuggestionRequest): List<Candidate> = respond(request)
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) { committed += word }
    }

    private class Recorder : InputLogic.Listener {
        class Ctx(val word: String, val completed: Boolean, val starts: Boolean, val sentence: List<String> = emptyList())
        val contexts = ArrayList<Ctx>()
        var strip: List<Candidate> = emptyList()
        override fun onSuggestions(candidates: List<Candidate>) { strip = candidates }
        override fun onAutoShift(shift: AutoShift) {}
        override fun onEmojiContext(word: String, completed: Boolean, startsSentence: Boolean, sentence: List<String>) { contexts += Ctx(word, completed, startsSentence, sentence) }
        val last get() = contexts.lastOrNull()
    }

    private val provider = Provider()
    private val recorder = Recorder()
    private var now = 10_000L
    private val logic = InputLogic(provider, recorder) { now }.also { it.config.emojiContext = true }
    private val ed = FakeTextEditor()

    private fun profile(inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
        InputProfile.from(inputType, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0)

    private fun start(p: InputProfile = profile(), editor: FakeTextEditor = ed) = logic.startInput(editor, p)

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    // ---- inserting emoji ----

    @Test
    fun anEmojiIsInsertedWhole() {
        start()
        assertTrue(logic.insertEmoji("👨‍👩‍👧‍👦"))
        assertEquals("👨‍👩‍👧‍👦|", ed.dump())
        assertTrue(logic.insertEmoji("🇮🇳"))
        assertTrue(logic.insertEmoji("❤️"))
        assertEquals("👨‍👩‍👧‍👦🇮🇳❤️|", ed.dump())
    }

    @Test
    fun theWordBeingTypedIsFinishedAsTypedWithoutASpaceAndWithoutCorrection() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", CandidateKind.CORRECTION, autoCorrect = true)) else emptyList() }
        start()
        type("teh")
        logic.insertEmoji("😀")
        assertEquals("teh😀|", ed.dump())
        assertFalse(logic.isComposing)
    }

    @Test
    fun theWordIsLearnedAsTypedButTheEmojiNeverIs() {
        start()
        type("hello")
        logic.insertEmoji("😀")
        assertEquals(listOf("hello"), provider.committed)
    }

    @Test
    fun nothingIsLearnedInFieldsThatMustNotBeLearnedFrom() {
        for (t in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )) {
            val e = FakeTextEditor()
            start(profile(t), e)
            assertFalse(logic.learningAllowed)
            type("secret")
            logic.insertEmoji("😀")
            assertEquals("secret😀|", e.dump())
        }
        assertEquals(emptyList(), provider.committed)
    }

    @Test
    fun aSelectionIsReplaced() {
        val e = FakeTextEditor("abc def")
        start(editor = e)
        e.select(0, 3)
        logic.insertEmoji("😀")
        assertEquals("😀| def", e.dump())
    }

    @Test
    fun withoutAFieldNothingHappens() {
        logic.startInput(null, profile())
        assertFalse(logic.insertEmoji("😀"))
        start()
        assertFalse(logic.insertEmoji(""))
    }

    @Test
    fun everyEditIsInsideBalancedBatchEdits() {
        start()
        type("hi")
        logic.insertEmoji("😀")
        logic.insertEmoji("😀", suggestion = true)
        assertEquals(0, ed.batchDepth)
        assertFalse(ed.unbalanced)
    }

    @Test
    fun anEmojiBreaksTheAutoSpaceAndTheDoubleSpace() {
        start()
        type("hi ")
        logic.insertEmoji("😀")
        type(" ")
        assertEquals("hi 😀 |", ed.dump(), "a space after the emoji is a plain space, not a period")
    }

    // ---- emoji suggested for a word ----

    @Test
    fun aSuggestedEmojiGoesAfterTheWordedWordWithSpacesLikeAPickedSuggestion() {
        start()
        type("love")
        logic.insertEmoji("❤️", suggestion = true)
        assertEquals("love ❤️ |", ed.dump())
        assertEquals(listOf("love"), provider.committed, "the word is kept and learned as typed")
    }

    @Test
    fun afterTheSpaceThereIsNoSecondSpace() {
        start()
        type("love ")
        logic.insertEmoji("❤️", suggestion = true)
        assertEquals("love ❤️ |", ed.dump())
    }

    @Test
    fun theSpaceAfterTheEmojiGoesAgainWhenPunctuationFollows() {
        start()
        type("love")
        logic.insertEmoji("❤️", suggestion = true)
        logic.onText(".")
        assertEquals("love ❤️.|", ed.dump())
    }

    @Test
    fun noSpaceIsAddedBeforeTextThatFollowsDirectlyAfterACloser() {
        val e = FakeTextEditor("love, you", cursor = 4)
        start(editor = e)
        logic.insertEmoji("❤️", suggestion = true)
        assertEquals("love ❤️|, you", e.dump(), "the comma is a closer: no space before it")
    }

    @Test
    fun aSpaceFollowsWhenWordsFollow() {
        val e = FakeTextEditor("love you", cursor = 4)
        start(editor = e)
        logic.insertEmoji("❤️", suggestion = true)
        assertEquals("love ❤️| you", e.dump(), "the existing space after the cursor serves")
    }

    @Test
    fun inAnEmptyFieldNoSpaceIsPutBeforeTheEmoji() {
        start()
        logic.insertEmoji("🍕", suggestion = true)
        assertEquals("🍕 |", ed.dump())
    }

    @Test
    fun noSpaceIsPutAfterAnOpenerOrInsideAUrlField() {
        val e = FakeTextEditor("(")
        start(editor = e)
        logic.insertEmoji("🍕", suggestion = true)
        assertEquals("(🍕 |", e.dump())
    }

    // ---- the word the suggestions are asked about ----

    @Test
    fun theWordBeingTypedIsReportedAsItGrows() {
        start()
        type("lov")
        assertEquals("lov", recorder.last!!.word)
        assertFalse(recorder.last!!.completed)
        type("e")
        assertEquals("love", recorder.last!!.word)
    }

    @Test
    fun unchangedStateIsNotReportedAgain() {
        start()
        type("love")
        val n = recorder.contexts.size
        logic.refresh()
        logic.refresh()
        assertEquals(n, recorder.contexts.size)
    }

    @Test
    fun afterTheSpaceTheFinishedWordIsReportedAsCompleted() {
        start()
        type("love ")
        assertEquals("love", recorder.last!!.word)
        assertTrue(recorder.last!!.completed)
    }

    @Test
    fun theFirstWordOfASentenceIsMarked() {
        start()
        type("love")
        assertTrue(recorder.last!!.starts)
        type(" is")
        assertFalse(recorder.last!!.starts)
        type(" good. ")
        type("pizza")
        assertTrue(recorder.last!!.starts, "after a full stop a new sentence starts")
    }

    @Test
    fun aCompletedWordIsMarkedByItsPlaceToo() {
        start()
        type("love ")
        assertTrue(recorder.last!!.starts)
        type("it ")
        assertFalse(recorder.last!!.starts)
    }

    @Test
    fun noWordAfterAnEmojiOrPunctuation() {
        start()
        type("love")
        logic.insertEmoji("❤️", suggestion = true)
        assertEquals("", recorder.last!!.word, "the emoji is not a word")
        type("hi.")
        assertEquals("", recorder.last!!.word)
    }

    @Test
    fun anEmptyFieldReportsNoWord() {
        start()
        assertEquals("", recorder.last?.word ?: "")
    }

    @Test
    fun nothingIsReportedWhileTheSettingIsOff() {
        logic.config.emojiContext = false
        start()
        type("love ")
        assertTrue(recorder.contexts.isEmpty())
    }

    @Test
    fun turningTheSettingOffClearsTheWord() {
        start()
        type("love")
        logic.config.emojiContext = false
        logic.refresh()
        assertEquals("", recorder.last!!.word)
    }

    @Test
    fun nothingIsReportedWhenSuggestionsAreOff() {
        logic.config.suggestions = false
        start()
        type("love")
        assertTrue(recorder.contexts.all { it.word.isEmpty() })
    }

    @Test
    fun nothingIsReportedInPasswordIncognitoNoSuggestionUrlAndEmailFields() {
        val types = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
        )
        for (t in types) {
            recorder.contexts.clear()
            val e = FakeTextEditor()
            start(profile(t), e)
            type("love ")
            type("pizza")
            assertTrue(recorder.contexts.all { it.word.isEmpty() }, "a word was reported for input type $t: ${recorder.contexts.map { it.word }}")
        }
    }

    @Test
    fun nothingIsReportedInIncognito() {
        logic.config.incognitoForce = true
        start()
        type("love ")
        assertTrue(recorder.contexts.all { it.word.isEmpty() })
    }

    @Test
    fun aWordGluedToANumberOrASymbolIsNotReported() {
        start()
        type("3d")
        assertEquals("", recorder.last?.word ?: "")
    }

    // ---- what the Undo chip can take back ----

    @Test
    fun noOfferWithNothingToUndo() {
        start()
        type("hello ")
        assertNull(logic.undoOffer())
    }

    @Test
    fun aDeletedWordIsOfferedAndPutBackByTheOffer() {
        val e = FakeTextEditor("alpha beta ")
        start(editor = e)
        logic.deleteWord()
        val offer = logic.undoOffer()
        assertNotNull(offer)
        assertEquals(UndoKind.WORD_DELETION, offer.kind)
        assertTrue(logic.performUndo(offer))
        assertEquals("alpha beta |", e.dump())
        assertNull(logic.undoOffer())
    }

    @Test
    fun anAutoCorrectionIsOfferedAndTakenBack() {
        provider.respond = { r -> if (r.composing == "teh") listOf(Candidate("the", CandidateKind.CORRECTION, autoCorrect = true)) else emptyList() }
        start()
        type("teh ")
        assertEquals("the |", ed.dump())
        val offer = logic.undoOffer()
        assertNotNull(offer)
        assertEquals(UndoKind.AUTO_CORRECTION, offer.kind)
        assertTrue(logic.performUndo(offer))
        assertEquals("teh", ed.text.toString().trimEnd(), "the word is back as typed")
    }

    @Test
    fun anOfferGoesWhenTheUserTypesOrMoves() {
        val e = FakeTextEditor("alpha beta ")
        start(editor = e)
        logic.deleteWord()
        val offer = logic.undoOffer()!!
        type("x")
        assertNull(logic.undoOffer())
        assertFalse(logic.performUndo(offer), "a stale offer does nothing")
        assertEquals("alpha x|", e.dump().replace("[", "").replace("]", ""))
    }

    @Test
    fun anOfferGoesWhenTheCursorMoves() {
        val e = FakeTextEditor("alpha beta ")
        start(editor = e)
        logic.deleteWord()
        logic.moveCursor(-1)
        assertNull(logic.undoOffer())
    }

    @Test
    fun noOfferInPasswordAndNoSuggestionFields() {
        for (t in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )) {
            val e = FakeTextEditor("alpha beta ")
            start(profile(t), e)
            logic.deleteWord()
            assertNull(logic.undoOffer())
        }
    }

    @Test
    fun aSecondDeletionReplacesTheOffer() {
        val e = FakeTextEditor("alpha beta gamma")
        start(editor = e)
        logic.deleteWord()
        val first = logic.undoOffer()!!
        logic.deleteWord()
        val second = logic.undoOffer()!!
        assertFalse(first === second)
        assertFalse(logic.performUndo(first))
        assertTrue(logic.performUndo(second))
    }

    // ---- the sentence for phrases, and finishing a word an emoji was offered for ----

    @Test
    fun theWordsBeforeTheOneAtTheCursorComeWithItWithinTheSentence() {
        start()
        type("Hi there. I am going to sle")
        assertEquals("sle", recorder.last!!.word)
        assertEquals(listOf("I", "am", "going", "to"), recorder.last!!.sentence, "the sentence before the word, not the one before it")
        type("ep ")
        assertEquals("sleep", recorder.last!!.word)
        assertTrue(recorder.last!!.completed)
        assertEquals(listOf("I", "am", "going", "to"), recorder.last!!.sentence, "after its space the word itself is not among them")
        type("now and then ok so")
        assertEquals(listOf("going", "to", "sleep", "now", "and", "then", "ok").takeLast(5), recorder.last!!.sentence, "the last five")
    }

    @Test
    fun theSentenceIsReadOncePerWordNotPerLetter() {
        start()
        type("happy birthd")
        val words = recorder.contexts.filter { it.word.startsWith("b") }
        assertTrue(words.size >= 6)
        assertTrue(words.all { it.sentence === words[0].sentence }, "one list for the whole word")
    }

    @Test
    fun anEmojiForABeginningFinishesTheWordInTheCaseItWasTyped() {
        start()
        type("happy Birthd")
        assertTrue(logic.insertEmoji("🎂", suggestion = true, completeTo = "birthday"))
        assertEquals("happy Birthday 🎂 |", ed.dump())
        assertEquals("Birthday", provider.committed.last(), "learned as the word it became, as a picked suggestion is")
        assertNull(logic.undoOffer(), "a completion is not a correction to undo")
        val ed2 = FakeTextEditor()
        start(editor = ed2)
        type("HAPPY BIRT")
        logic.insertEmoji("🎂", suggestion = true, completeTo = "birthday")
        assertEquals("HAPPY BIRTHDAY 🎂 |", ed2.dump())
        val ed3 = FakeTextEditor()
        start(editor = ed3)
        type("piz")
        logic.insertEmoji("🎂", suggestion = true, completeTo = "birthday")
        assertEquals("piz 🎂 |", ed3.dump(), "a completion that does not fit is not used")
    }

    @Test
    fun noWordIsCompletedNorReportedWhenLettersFollowTheCursor() {
        val ed2 = FakeTextEditor("happy day", cursor = 6)
        start(editor = ed2)
        type("birt")
        assertEquals("", recorder.last?.word ?: "", "birt|day is a piece of a longer word: no emoji for it")
        logic.insertEmoji("🎂", suggestion = true, completeTo = "birthday")
        assertFalse(ed2.text.contains("birthday"), ed2.dump())
        assertTrue(ed2.text.startsWith("happy birt"), ed2.dump())
        // with a space behind the cursor the word is a word of its own again
        val ed3 = FakeTextEditor("happy  day", cursor = 6)
        start(editor = ed3)
        type("birthd")
        assertEquals("birthd", recorder.last!!.word)
        logic.insertEmoji("🎂", suggestion = true, completeTo = "birthday")
        assertTrue(ed3.text.startsWith("happy birthday 🎂"), ed3.dump())
    }

    @Test
    fun noWordOfTheFieldOutlivesIt() {
        start()
        type("so tired after wo")
        assertEquals(listOf("so", "tired", "after"), recorder.last!!.sentence)
        logic.finishInput()
        val last = recorder.last!!
        assertEquals("", last.word, "the emoji suggestions are told there is no word")
        assertTrue(last.sentence.isEmpty(), "and no sentence")
        val n = recorder.contexts.size
        logic.finishInput()
        assertEquals(n, recorder.contexts.size, "once is enough")
    }

    // ---- a slide from delete, and swiped words ----

    @Test
    fun noEmojiIsOfferedWhileASlideSelectsWordsAndACancelBringsTheWordBack() {
        start()
        type("so happy for the birthday")
        assertEquals("birthday", recorder.last!!.word)
        assertTrue(logic.armDeleteSlide())
        logic.onDelete(0)
        assertTrue(logic.beginDeleteSlide())
        logic.selectForDeleteSlide(2)
        assertEquals("", recorder.last!!.word, "the word is selected, not typed: no chip for it")
        assertFalse(logic.endDeleteSlide(delete = false))
        assertEquals("birthday", recorder.last!!.word, "cancelled: the word is being typed again")
        assertEquals(listOf("so", "happy", "for", "the"), recorder.last!!.sentence)
    }

    @Test
    fun aSwipedWordIsTheWordTheEmojiSuggestionsFollowAndTheStripKeepsTheSwipesWords() {
        val asked = ArrayList<SuggestionRequest>()
        provider.respond = { r -> asked += r; emptyList() }
        start()
        type("pizza ")
        assertEquals("pizza", recorder.last!!.word)
        logic.onSwipeWords(listOf("tonight", "tonights"))
        assertEquals("pizza tonight |", ed.dump())
        val c = recorder.last!!
        assertEquals("tonight", c.word, "the pizza's chip goes: the word before the cursor is the swiped one")
        assertTrue(c.completed)
        assertEquals(listOf("pizza"), c.sentence)
        assertEquals(listOf("tonight", "tonights"), recorder.strip.map { it.text }, "a tap still swaps the swiped word")
        assertEquals(listOf("pizza", "tonight"), asked.last().previousWords, "the next words (flick up) follow the swiped word")
    }

    @Test
    fun aSwipedPhraseGetsItsEmoji() {
        val list = io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport.realList()
        val index = io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport.realIndex(list)
        val chat = io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport.file("chat_en.txt").bufferedReader().use {
            io.github.namanwtf.kaon.keyboard.emoji.EmojiWordIndex.parse(it, list.setHash, list.entries.size)
        }
        val s = io.github.namanwtf.kaon.keyboard.emoji.EmojiSuggester(index, chat)
        start()
        type("happy ")
        logic.onSwipeWords(listOf("birthday"))
        val c = recorder.last!!
        val n = s.update(c.word, c.completed, c.starts, c.sentence)
        assertTrue(n > 0, "something is offered for the swiped birthday")
        assertEquals("🎂", list.entries[s.picks[0]].text)
    }

    @Test
    fun completeAsTyped() {
        assertEquals("Birthday", TextUtil.completeAsTyped("Birthd", "birthday"))
        assertEquals("BIRTHDAY", TextUtil.completeAsTyped("BIRTHD", "birthday"))
        assertEquals("birthday", TextUtil.completeAsTyped("birthd", "birthday"))
        assertNull(TextUtil.completeAsTyped("birthday", "birthday"))
        assertNull(TextUtil.completeAsTyped("pizz", "birthday"))
        assertNull(TextUtil.completeAsTyped("", "birthday"))
    }
}
