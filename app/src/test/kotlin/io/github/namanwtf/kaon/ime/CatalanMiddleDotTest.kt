package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.PredictionTestSupport.request
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import kotlin.test.Test
import kotlin.test.assertEquals

/** Catalan "l·l" words: typed with the middle dot on long press of l, kept whole in the word list and in prediction. */
class CatalanMiddleDotTest {
    @Test
    fun theMiddleDotIsAWordCharacterInsideAWordOnly() {
        assertEquals(true, TextUtil.isWordCodePoint('·'.code, inWord = true))
        assertEquals(false, TextUtil.isWordCodePoint('·'.code, inWord = false))
        assertEquals("col·le", TextUtil.trailingWord("el col·le"))
    }

    @Test
    fun theDictionaryHoldsTheWholeWordsAndTheEngineCompletesThem() {
        val dicts = KdicDictionaries(PredictionTestSupport.source)
        val d = dicts.get("ca_qwerty")!!
        for (w in listOf("col·legi", "il·lusió", "intel·ligent")) assertEquals(true, d.contains(w), w)
        val provider = KdicSuggestionProvider(dicts, PredictionTestSupport.store())
        val got = provider.suggest(request("col·leg", language = "ca_qwerty").copy(locale = "ca-ES")).map { it.text }
        assertEquals(true, got.any { it.startsWith("col·leg") && it.length > 7 }, got.toString())
    }

    @Test
    fun theLayoutOffersTheDotOnL() {
        val l = SwipeTestSupport.repo.get("ca_qwerty")
        assertEquals(listOf("·"), l.keys.first { it.text == "l" }.popups)
    }

    @Test
    fun theUkrainianListHasNoRussianOnlyLetters() {
        val d = KdicDictionaries(PredictionTestSupport.source).get("uk_jcuken")!!
        assertEquals(emptyList(), d.words().filter { w -> w.any { it in "ыэъё" } })
    }
}
