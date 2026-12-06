package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What reaches the suggestion bar on every path through typing, with the shipped dictionaries: the bar should show useful
 * words nearly always (completions while a word is typed, next words between words, sentence starters at the start), and
 * nothing in fields that must show nothing. Each path is checked with careful auto-correction on and off.
 */
class StripPublishingTest {
    private class Sink : InputLogic.Listener {
        var last: List<Candidate> = emptyList()
        var published = 0
        override fun onSuggestions(candidates: List<Candidate>) {
            last = candidates
            published++
        }

        override fun onAutoShift(shift: AutoShift) {}
    }

    private val text = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 0, null, 0)
    private val provider = PredictionTestSupport.provider()

    private fun logic(careful: Boolean, sink: Sink, language: String = "en_qwerty"): InputLogic {
        val l = InputLogic(provider, sink)
        l.config.carefulCorrection = careful
        l.languageId = language
        return l
    }

    private fun each(block: (careful: Boolean) -> Unit) {
        for (careful in listOf(false, true)) block(careful)
    }

    private fun InputLogic.type(s: String) {
        for (c in s) if (c == ' ') onSpace() else onText(c.toString())
    }

    private fun words(sink: Sink) = sink.last.map { it.text }

    private fun assertFull(sink: Sink, what: String) {
        assertTrue(sink.last.size >= 2, "$what: the bar shows ${words(sink)}")
        assertTrue(sink.last.all { it.text.isNotBlank() }, "$what: ${words(sink)}")
    }

    @Test
    fun anEmptyFieldShowsSentenceStarters() = each { careful ->
        val sink = Sink()
        logic(careful, sink).startInput(FakeTextEditor(), text)
        assertEquals(3, sink.last.size, "careful=$careful: ${words(sink)}")
        assertTrue(sink.last.all { it.kind == CandidateKind.NEXT_WORD })
    }

    @Test
    fun aFieldWithTextShowsWordsThatFollowIt() = each { careful ->
        val sink = Sink()
        logic(careful, sink).startInput(FakeTextEditor("I went to the "), text)
        assertEquals(3, sink.last.size, "careful=$careful: ${words(sink)}")
    }

    @Test
    fun aWordBeingTypedShowsCompletions() = each { careful ->
        val sink = Sink()
        val l = logic(careful, sink)
        l.startInput(FakeTextEditor(), text)
        l.type("thank")
        assertFull(sink, "careful=$careful typing 'thank'")
        assertTrue(words(sink).any { it.startsWith("thank", ignoreCase = true) }, "${words(sink)}")
    }

    @Test
    fun aSpaceAfterAWordShowsNextWordsEvenForAWordWithoutKnownFollowers() = each { careful ->
        for (w in listOf("thank", "the", "zebra", "quickly", "happy")) {
            val sink = Sink()
            val l = logic(careful, sink)
            l.startInput(FakeTextEditor(), text)
            l.type("$w ")
            assertEquals(3, sink.last.size, "careful=$careful after '$w ': ${words(sink)}")
        }
    }

    @Test
    fun punctuationAndASpaceStartASentenceAgain() = each { careful ->
        val sink = Sink()
        val l = logic(careful, sink)
        l.startInput(FakeTextEditor(), text)
        l.type("Hello")
        l.onText(".")
        l.onSpace()
        assertEquals(3, sink.last.size, "careful=$careful: ${words(sink)}")
        assertTrue(sink.last.all { it.text.first().isUpperCase() || it.text == "I" || !it.text.first().isLetter() }, "starters are capitalised: ${words(sink)}")
    }

    @Test
    fun pickingAWordShowsTheWordsThatFollowIt() = each { careful ->
        val sink = Sink()
        val l = logic(careful, sink)
        l.startInput(FakeTextEditor(), text)
        l.type("goo")
        val i = sink.last.indexOfFirst { it.text.isNotEmpty() }
        l.onCandidate(i)
        assertFull(sink, "careful=$careful after a pick")
    }

    @Test
    fun aFlickedOrSwipedWordShowsTheWordsThatFollowIt() = each { careful ->
        val sink = Sink()
        val l = logic(careful, sink)
        l.startInput(FakeTextEditor(), text)
        l.onFlickWord("good")
        assertFull(sink, "careful=$careful after a flicked word")
        val sink2 = Sink()
        val l2 = logic(careful, sink2)
        l2.startInput(FakeTextEditor(), text)
        l2.onSwipeWords(listOf("thank", "thanks"))
        assertFull(sink2, "careful=$careful after a swiped word")
    }

    @Test
    fun backspaceIntoAWordShowsItsCompletionsAgain() = each { careful ->
        val sink = Sink()
        val l = logic(careful, sink)
        val ed = FakeTextEditor()
        l.startInput(ed, text)
        l.type("hello ")
        l.onDelete(0)
        l.onDelete(0)
        assertFull(sink, "careful=$careful back in 'hell'")
    }

    @Test
    fun movingTheCursorShowsWordsForTheNewPlace() = each { careful ->
        val sink = Sink()
        val l = logic(careful, sink)
        val ed = FakeTextEditor("Thank you so much. See you ")
        l.startInput(ed, text)
        ed.userMovesCursor(19)
        l.onSelectionUpdate(19, 19, -1, -1)
        assertFull(sink, "careful=$careful after a cursor move")
    }

    @Test
    fun hinglishGetsWordsToo() = each { careful ->
        val sink = Sink()
        val l = logic(careful, sink, language = "hi_latn_qwerty")
        l.startInput(FakeTextEditor(), text)
        assertFull(sink, "careful=$careful Hinglish empty field")
        l.type("kya ")
        assertFull(sink, "careful=$careful Hinglish after 'kya '")
    }

    @Test
    fun otherLanguagesGetNextWordsToo() = each { careful ->
        for (lang in listOf("de_qwertz", "fr_azerty", "es_qwerty")) {
            val sink = Sink()
            val l = logic(careful, sink, language = lang)
            l.startInput(FakeTextEditor(), text)
            assertFull(sink, "careful=$careful $lang empty field")
        }
    }

    @Test
    fun aRefreshAfterTheDictionaryLoadedPublishesAgain() {
        val sink = Sink()
        val l = logic(false, sink)
        l.startInput(FakeTextEditor(), text)
        val before = sink.published
        l.refresh()
        assertTrue(sink.published > before, "the dictionary's ready signal leads to a new list")
        assertEquals(3, sink.last.size)
    }

    @Test
    fun passwordAndNoSuggestionFieldsShowNoWords() = each { careful ->
        for (type in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )) {
            val sink = Sink()
            val l = logic(careful, sink)
            l.startInput(FakeTextEditor(), InputProfile.from(type, 0, null, 0))
            l.type("hello ")
            assertTrue(sink.last.isEmpty(), "careful=$careful type=$type: ${words(sink)}")
        }
    }

    @Test
    fun incognitoFieldsGetOnlyWhatTheWordPairsGiveAsBefore() {
        val incognito = InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null, 0)
        val dict = provider
        val r = PredictionTestSupport.request("", previous = listOf("zebra"), incognito = true)
        val plain = PredictionTestSupport.request("", previous = listOf("zebra"), incognito = false)
        val inc = dict.suggest(r).map { it.text }
        val normal = dict.suggest(plain).map { it.text }
        assertEquals(3, normal.size, "a normal field fills the bar: $normal")
        assertTrue(normal.containsAll(inc), "incognito adds nothing of its own: $inc vs $normal")
        assertTrue(inc.size <= normal.size)
        val sink = Sink()
        val l = logic(false, sink)
        l.startInput(FakeTextEditor(), incognito)
        l.type("hello ")
        assertTrue(sink.last.size <= 3)
    }
}
