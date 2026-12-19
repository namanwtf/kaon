package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Telex's words of another language ([KdicSuggestionProvider.telexKeepsKeys], docs/MULTILANGUAGE.md, "Vietnamese Telex"), with
 * the shipped Vietnamese and English dictionaries, as a phone with both layouts and "Type in several languages at once" (on by
 * default) holds them: the keys stay when they are the more frequent word.
 */
class TelexKeepsKeysTest {
    private fun provider(enabled: List<String>, mix: Boolean = true) =
        KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), PredictionTestSupport.store()).apply {
            onEnabledLanguages(enabled)
            onMixLanguages(mix)
            onInputStarted("vi_qwerty", incognito = false)
            suggest(SuggestionRequest("vi", emptyList(), "vi_qwerty", "vi", 3, mixLanguages = mix))
        }

    @Test
    fun englishWordsTelexWouldChangeStayEnglish() {
        val p = provider(listOf("vi_qwerty", "en_qwerty"))
        for ((keys, word) in listOf(
            "this" to "thí", "is" to "í", "was" to "ứa", "best" to "bét", "boss" to "bos", "yes" to "ýe", "with" to "ưith",
        )) assertTrue(p.telexKeepsKeys(keys, word, "vi_qwerty"), keys)
    }

    @Test
    fun vietnameseWordsStayVietnamese() {
        val p = provider(listOf("vi_qwerty", "en_qwerty"))
        for ((keys, word) in listOf(
            "vieetj" to "việt", "nguowif" to "người", "hoaf" to "hòa", "thuyr" to "thủy", "toans" to "toán", "khuyeens" to "khuyến",
            "quys" to "quý", "gif" to "gì", "giaf" to "già", "ddoongf" to "đồng", "hoawjc" to "hoặc", "muwa" to "mưa",
            // English words too, but the Vietnamese ones are more frequent: sẽ, có, cả; and đa (so "dad" gives đa)
            "sex" to "sẽ", "cos" to "có", "car" to "cả", "dad" to "đa",
        )) assertFalse(p.telexKeepsKeys(keys, word, "vi_qwerty"), keys)
    }

    @Test
    fun withoutAnotherLanguageInMemoryNothingIsKept() {
        assertFalse(provider(listOf("vi_qwerty")).telexKeepsKeys("this", "thí", "vi_qwerty"), "Vietnamese alone")
        assertFalse(provider(listOf("vi_qwerty", "en_qwerty"), mix = false).telexKeepsKeys("this", "thí", "vi_qwerty"), "nothing held for English")
    }
}
