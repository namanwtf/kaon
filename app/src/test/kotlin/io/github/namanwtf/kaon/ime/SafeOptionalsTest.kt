package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.FlickWord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SafeOptionalsTest {

    private val request = SuggestionRequest(composing = "helo", previousWords = emptyList(), languageId = "en_qwerty", locale = "en")

    private class Exploding : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = throw NoClassDefFoundError("x")
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) = throw OutOfMemoryError()
        override fun onInputStarted(languageId: String, incognito: Boolean) = throw IllegalStateException()
        override fun release() = throw UnsatisfiedLinkError()
    }

    @Test
    fun aProviderThatThrowsAnythingStillAnswers() {
        val p = SafeSuggestionProvider(Exploding())
        assertEquals(listOf(Candidate("helo", CandidateKind.TYPED)), p.suggest(request))
        assertTrue(p.suggest(request.copy(composing = "")).isEmpty())
        p.onWordCommitted("a", null, "en_qwerty")
        p.onInputStarted("en_qwerty", false)
        p.release()
    }

    @Test
    fun aFlickPredictorThatThrowsAnythingGivesNoWords() {
        val inner = object : FlickPredictor {
            override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> = throw LinkageError()
            override fun prepare(languageId: String) = throw IllegalStateException()
            override fun release() = throw OutOfMemoryError()
            override fun setFillEveryKey(on: Boolean) = throw IllegalStateException()
        }
        val p = SafeFlickPredictor(inner)
        assertTrue(p.predict(request, emptyList()).isEmpty())
        p.prepare("en_qwerty")
        p.release()
        p.setFillEveryKey(true)
    }

    @Test
    fun theFillEveryKeySettingPassesThrough() {
        var got: Boolean? = null
        val p = SafeFlickPredictor(object : FlickPredictor {
            override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> = emptyList()
            override fun setFillEveryKey(on: Boolean) { got = on }
        })
        p.setFillEveryKey(true)
        assertEquals(true, got)
    }

    @Test
    fun theLearnNamesSettingPassesThrough() {
        var got: Boolean? = null
        val p = SafeSuggestionProvider(object : SuggestionProvider {
            override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
            override fun onLearnNames(on: Boolean) { got = on }
        })
        p.onLearnNames(true)
        assertEquals(true, got)
        SafeSuggestionProvider(object : SuggestionProvider {
            override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
            override fun onLearnNames(on: Boolean) = throw IllegalStateException()
        }).onLearnNames(false)
    }

    @Test
    fun healthyProvidersPassThrough() {
        val p = SafeSuggestionProvider(StubSuggestionProvider())
        assertEquals("helo", p.suggest(request).first().text)
        assertEquals(7, orElse(0) { 7 })
        assertEquals(0, orElse(0) { throw AssertionError() })
    }

    @Test
    fun aFixByHandPassesThroughAndAFailureIsSwallowed() {
        var got: String? = null
        val p = SafeSuggestionProvider(object : SuggestionProvider {
            override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
            override fun onWordFixed(typed: String, meant: String, previousWord: String?, viaBar: Boolean, languageId: String, committed: Boolean) {
                got = "$typed>$meant/$previousWord/$viaBar/$languageId/$committed"
            }
        })
        p.onWordFixed("teh", "the", "on", true, "en_qwerty", committed = true)
        assertEquals("teh>the/on/true/en_qwerty/true", got)
        SafeSuggestionProvider(object : SuggestionProvider {
            override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
            override fun onWordFixed(typed: String, meant: String, previousWord: String?, viaBar: Boolean, languageId: String, committed: Boolean) = throw OutOfMemoryError()
        }).onWordFixed("teh", "the", null, false, "en_qwerty")
    }
}
