package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Telex's words of another language ([KdicSuggestionProvider.telexKeepsKeys], docs/MULTILANGUAGE.md, "Vietnamese Telex"), with
 * the shipped Vietnamese and English dictionaries, as a phone with both layouts and "Type in several languages at once" (on by
 * default) holds them: the keys stay when they are clearly the more frequent word, or after an English word when they are not
much less frequent.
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
    fun aWordBothLanguagesUseNeedsAClearMarginAlone() {
        val p = provider(listOf("vi_qwerty", "en_qwerty"))
        // English words a little less frequent than (or not 1.5 Zipf above) the Vietnamese word Telex makes: Vietnamese alone
        for ((keys, word) in listOf("there" to "thể", "these" to "thế", "did" to "đi", "been" to "bên", "as" to "á", "too" to "tô")) {
            assertFalse(p.telexKeepsKeys(keys, word, "vi_qwerty"), keys)
            assertFalse(p.telexKeepsKeys(keys, word, "vi_qwerty", previous = "anh"), "$keys after a Vietnamese word")
            assertFalse(p.telexKeepsKeys(keys, word, "vi_qwerty", previous = "tôi"), "$keys after a word with marks")
        }
    }

    @Test
    fun rightAfterAnEnglishWordTheBarIsLower() {
        val p = provider(listOf("vi_qwerty", "en_qwerty"))
        for ((previous, keys, word) in listOf(
            Triple("is", "there", "thể"), Triple("all", "these", "thế"), Triple("I", "did", "đi"), Triple("have", "been", "bên"),
            Triple("just", "as", "á"), Triple("me", "too", "tô"),
            // a word neither language knows (a name) stays as typed in an English sentence
            Triple("by", "natsume", "nátume"),
        )) assertTrue(p.telexKeepsKeys(keys, word, "vi_qwerty", previous), "$previous $keys")
        assertFalse(p.telexKeepsKeys("natsume", "nátume", "vi_qwerty"), "alone, Telex's word")
        // a Vietnamese word well above the bar stays Vietnamese even after an English word
        assertFalse(p.telexKeepsKeys("cos", "có", "vi_qwerty", previous = "the"))
    }

    @Test
    fun withoutAnotherLanguageInMemoryNothingIsKept() {
        assertFalse(provider(listOf("vi_qwerty")).telexKeepsKeys("this", "thí", "vi_qwerty"), "Vietnamese alone")
        assertFalse(provider(listOf("vi_qwerty", "en_qwerty"), mix = false).telexKeepsKeys("this", "thí", "vi_qwerty"), "nothing held for English")
        assertFalse(provider(listOf("vi_qwerty")).telexKeepsKeys("natsume", "nátume", "vi_qwerty", previous = "by"), "nor after any word")
    }
}
