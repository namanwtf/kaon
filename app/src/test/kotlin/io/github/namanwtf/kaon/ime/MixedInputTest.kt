package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the typing logic tells the provider when several languages are typed at once, and what it does not. */
class MixedInputTest {
    private class Provider : SuggestionProvider {
        val requests = ArrayList<SuggestionRequest>()
        val mixCalls = ArrayList<Boolean>()
        override fun suggest(request: SuggestionRequest): List<Candidate> {
            requests += request
            return emptyList()
        }
        override fun onMixLanguages(on: Boolean) {
            mixCalls += on
        }
    }

    private val provider = Provider()
    private val logic = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }) { 10_000L }
    private fun start(mix: Boolean) {
        logic.languageId = "en_qwerty"
        logic.locale = "en-US"
        logic.config.mixLanguages = mix
        logic.startInput(FakeTextEditor(), InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    @Test
    fun theSettingIsToldWhenAFieldStarts() {
        start(true)
        start(false)
        assertEquals(listOf(true, false), provider.mixCalls)
    }

    @Test
    fun sixWordsBeforeTheCursorWithTheMixAndTwoWithout() {
        start(true)
        type("one two three four five six seven eig")
        assertEquals(listOf("two", "three", "four", "five", "six", "seven"), provider.requests.last().previousWords)
        start(false)
        type("one two three four five six seven eig")
        assertEquals(listOf("six", "seven"), provider.requests.last().previousWords)
    }

    @Test
    fun aWordCutOffByTheTextTheFieldGaveIsNoWordOfTheSentence() {
        start(true)
        // 69 characters before the cursor: the field gives the last 64, which begin inside the long word
        type("x".repeat(50) + "word hello there fi")
        assertEquals(listOf("hello", "there"), provider.requests.last().previousWords)
        assertEquals(listOf("my"), TextUtil.previousWords("lothere my ", 0, 6, cutAtStart = true))
        // a text known to be whole keeps its first word
        assertEquals(listOf("lothere", "my"), TextUtil.previousWords("lothere my ", 0, 6))
    }

    @Test
    fun aWholeFirstWordIsKeptWhenTheTextIsExactlyAsLongAsTheLookBack() {
        start(true)
        // 64 characters before the cursor, the field's whole text: its first word is a word
        val first = "w".repeat(62 - " hello there ".length)
        type("$first hello there fi")
        assertEquals(listOf(first, "hello", "there"), provider.requests.last().previousWords)
    }
}
