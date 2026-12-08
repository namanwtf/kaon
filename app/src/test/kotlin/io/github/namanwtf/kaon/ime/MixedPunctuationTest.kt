package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * French spacing when several languages are typed at once: the space a tapped word leaves before ! ? ; : stays when the
 * sentence is French and goes when it is not, whichever layout is on screen. With one language (the provider names none)
 * the layout's language decides, as in 0.1.13.
 */
class MixedPunctuationTest {
    private class Provider : SuggestionProvider {
        var words = mapOf<String, String>()
        var language: String? = null
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            words[request.composing]?.let { listOf(Candidate(it)) } ?: emptyList()
        override fun currentLanguage(): String? = language
    }

    private var now = 10_000L
    private val provider = Provider()
    private val logic = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }) { now }
    private val ed = FakeTextEditor()

    private fun start(locale: String, languageId: String) {
        logic.locale = locale
        logic.languageId = languageId
        logic.config.mixLanguages = true
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    private fun type(s: String) {
        for (ch in s) {
            if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
            now += 150
        }
    }

    private fun tap(typed: String, word: String) {
        provider.words = mapOf(typed to word)
        type(typed)
        logic.onCandidate(0)
        now += 150
    }

    @Test
    fun anEnglishSentenceOnTheFrenchLayoutHasNoSpaceBeforeTheMark() {
        start("fr-FR", "fr_azerty")
        provider.language = "en"
        tap("grea", "great")
        type("!")
        assertEquals("great!|", ed.dump())
    }

    @Test
    fun aFrenchSentenceOnTheEnglishLayoutKeepsIt() {
        start("en-US", "en_qwerty")
        provider.language = "fr"
        tap("merc", "merci")
        type("!")
        assertEquals("merci !|", ed.dump())
    }

    @Test
    fun withOneLanguageTheLayoutDecides() {
        start("fr-FR", "fr_azerty")
        provider.language = null
        tap("merc", "merci")
        type("?")
        assertEquals("merci ?|", ed.dump())
    }
}
