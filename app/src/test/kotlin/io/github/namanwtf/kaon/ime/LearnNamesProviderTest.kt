package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Learn names and places" through the suggestion provider: what the keyboard tells it, and what off leaves alone. */
class LearnNamesProviderTest {
    private fun typed(p: SuggestionProvider, vararg sentence: String) {
        for ((i, w) in sentence.withIndex()) p.onWordCommitted(w, if (i == 0) null else sentence[i - 1], "en_qwerty")
    }

    private fun train(p: SuggestionProvider) {
        p.onInputStarted("en_qwerty", false)
        p.suggest(PredictionTestSupport.request(""))
        // a name is learned at its second sighting; from then on "hi" before it counts
        typed(p, "Dinner", "with", "Naman"); typed(p, "Call", "Riya"); typed(p, "Meet", "Naman"); typed(p, "Ask", "Riya")
        typed(p, "Hi", "Naman"); typed(p, "Hi", "Riya")
        typed(p, "Arre", "wait"); typed(p, "Arre", "no")
    }

    @Test
    fun onNamesFollowHiAndASentenceStartDoesNotMakeAName() {
        val p = PredictionTestSupport.provider()
        p.onLearnNames(true)
        train(p)
        val next = p.suggest(PredictionTestSupport.request("", listOf("hi"))).map { it.text }
        assertTrue("Naman" in next && "Riya" in next, "$next")
        val arre = p.suggest(PredictionTestSupport.request("arr", listOf("so"))).map { it.text }
        assertTrue("arre" in arre && "Arre" !in arre, "$arre")
    }

    @Test
    fun offIsTheKeyboardOf018() {
        val p = PredictionTestSupport.provider()
        p.onLearnNames(false)
        train(p)
        val next = p.suggest(PredictionTestSupport.request("", listOf("hi"))).map { it.text }
        assertTrue("Naman" !in next && "Riya" !in next, "$next")
        assertTrue("Arre" in p.suggest(PredictionTestSupport.request("arr", listOf("so"))).map { it.text })
    }

    @Test
    fun aFieldThatDoesNotCapitaliseSentencesCountsTheCapital() {
        val p = PredictionTestSupport.provider()
        p.onLearnNames(true)
        p.onInputStarted("en_qwerty", false)
        p.suggest(PredictionTestSupport.request("").copy(capitaliseSentenceStart = false))
        typed(p, "Arre", "wait"); typed(p, "Arre", "no")
        val arre = p.suggest(PredictionTestSupport.request("arr", listOf("so")).copy(capitaliseSentenceStart = false)).map { it.text }
        assertTrue("Arre" in arre, "a capital typed where the field does not give one is the user's: $arre")
    }

    @Test
    fun incognitoLearnsNothing() {
        val p = PredictionTestSupport.provider()
        p.onLearnNames(true)
        p.onInputStarted("en_qwerty", true)
        p.suggest(PredictionTestSupport.request("", incognito = true))
        repeat(3) { typed(p, "Hi", "Naman") }
        p.onInputStarted("en_qwerty", false)
        val next = p.suggest(PredictionTestSupport.request("", listOf("hi"))).map { it.text }
        assertTrue("Naman" !in next, "$next")
    }
}
