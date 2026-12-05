package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the typing logic tells the provider: field start, picks, and nothing at all in incognito fields. */
class InputLogicProviderHooksTest {
    private class Recording : SuggestionProvider {
        val started = ArrayList<Pair<String, Boolean>>()
        val picked = ArrayList<String>()
        val committed = ArrayList<String>()
        override fun suggest(request: SuggestionRequest) = listOf(Candidate("hello", CandidateKind.COMPLETION))
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) { committed += word }
        override fun onSuggestionPicked(word: String, previousWord: String?, languageId: String) { picked += word }
        override fun onInputStarted(languageId: String, incognito: Boolean) { started += languageId to incognito }
    }

    private class Sink : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private val provider = Recording()
    private val logic = InputLogic(provider, Sink()).also { it.languageId = "fr_azerty" }

    private fun profile(inputType: Int, imeOptions: Int = 0) = InputProfile.from(inputType, imeOptions, null, 0)

    @Test
    fun tellsTheProviderWhichLanguageAndWhetherTheFieldIsIncognito() {
        logic.startInput(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT))
        logic.startInput(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        logic.startInput(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        logic.config.incognitoForce = true
        logic.startInput(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT))
        assertEquals(
            listOf("fr_azerty" to false, "fr_azerty" to true, "fr_azerty" to true, "fr_azerty" to true),
            provider.started,
        )
    }

    @Test
    fun aFieldThatAsksForNoSuggestionsIsStartedAsNotLearning() {
        logic.startInput(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        assertEquals(listOf("fr_azerty" to true), provider.started)
    }

    @Test
    fun tappingASuggestionIsReportedAsAPick() {
        logic.startInput(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT))
        logic.onText("h")
        logic.onCandidate(0)
        assertEquals(listOf("hello"), provider.picked)
        assertEquals(listOf("hello"), provider.committed)
    }

    @Test
    fun noPickIsReportedInIncognitoFields() {
        logic.startInput(FakeTextEditor(), profile(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        logic.onText("h")
        logic.onCandidate(0)
        assertTrue(provider.picked.isEmpty())
        assertTrue(provider.committed.isEmpty())
    }
}
