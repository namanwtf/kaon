package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KdicWriter
import io.github.namanwtf.kaon.prediction.WordEntry
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * "Next-word suggestions from the new language data" ([SuggestionProvider.onNextWordData]): off, the strip after a space and
 * the ranking of the suggestions while a word is typed are those of 0.1.15 in every language.
 *
 * The dictionaries of 0.1.15 had the same words, frequencies, flags and cased forms as the shipped ones; only English and
 * Hinglish had word pairs and sentence starters (checked byte for byte when the new tables were added: `tools/dicts/build_dicts.py`
 * changes only the pair section of the other languages). [as0115] writes the shipped dictionaries again without those pairs,
 * so a provider on them answers as 0.1.15 did.
 */
class NextWordDataSettingTest {
    /** The shipped dictionaries, rewritten without pairs where 0.1.15 had none. */
    private val as0115 = object : DictionarySource {
        override fun has(language: String) = PredictionTestSupport.source.has(language)
        override fun openShorthand(): InputStream? = PredictionTestSupport.source.openShorthand()
        override fun open(language: String): InputStream {
            val bytes = PredictionTestSupport.source.open(language).use { it.readBytes() }
            if (language in KdicDictionaries.PAIRS_IN_0_1_15) return ByteArrayInputStream(bytes)
            val d = KdicDictionary.read(bytes)
            val words = ArrayList<WordEntry>(d.wordCount)
            val cased = HashMap<String, String>()
            d.forEachEntry { word, display, frequency, flags ->
                words += WordEntry(word, frequency, flags)
                if (display != word) cased[word] = display
            }
            return ByteArrayInputStream(KdicWriter.write(d.language, words, casedForms = cased))
        }
    }

    /** Previous words (none: the start of a sentence) and what is typed, per layout. */
    private val cases: Map<String, Pair<List<List<String>>, List<String>>> = mapOf(
        "de_qwertz" to (listOf(emptyList<String>(), listOf("vielen"), listOf("ich"), listOf("und"), listOf("zwetschgenbaum")) to listOf("", "d", "ha", "ge", "Sch")),
        "fr_azerty" to (listOf(emptyList<String>(), listOf("je"), listOf("merci"), listOf("il"), listOf("de")) to listOf("", "p", "co", "ec")),
        "es_qwerty" to (listOf(emptyList<String>(), listOf("muchas"), listOf("yo"), listOf("de")) to listOf("", "g", "qu", "es")),
        "hi_inscript" to (listOf(emptyList<String>(), listOf("क्या"), listOf("के"), listOf("है")) to listOf("", "क", "है", "प्र")),
        "ru_jcuken" to (listOf(emptyList<String>(), listOf("я"), listOf("спасибо")) to listOf("", "п", "сп")),
    )

    private fun answers(provider: KdicSuggestionProvider, layout: String, careful: Boolean): List<List<Candidate>> {
        val (previous, typed) = cases.getValue(layout)
        val out = ArrayList<List<Candidate>>()
        for (p in previous) for (t in typed) for (caps in listOf(true, false)) {
            out += provider.suggest(
                SuggestionRequest(t, p, layout, "en-US", 3, careful = careful, capitaliseSentenceStart = caps),
            )
        }
        return out
    }

    @Test
    fun offIsTheStripAndTheRankingOf0115InTheLanguagesThatGotNewPairs() {
        val then = PredictionTestSupport.provider(PredictionTestSupport.store(), KdicDictionaries(as0115))
        val off = PredictionTestSupport.provider().also { it.onNextWordData(false) }
        val on = PredictionTestSupport.provider()
        for (layout in cases.keys) for (careful in listOf(false, true)) {
            val expected = answers(then, layout, careful)
            assertEquals(expected, answers(off, layout, careful), "$layout careful=$careful")
            // the setting does something there: on, the new pairs change some answers
            assertNotEquals(expected, answers(on, layout, careful), "$layout careful=$careful")
        }
    }

    @Test
    fun englishAndHinglishAreTheSameEitherWay() {
        val off = PredictionTestSupport.provider().also { it.onNextWordData(false) }
        val on = PredictionTestSupport.provider()
        val cases = mapOf(
            "en_qwerty" to listOf(emptyList(), listOf("thank"), listOf("i"), listOf("of"), listOf("zwxq")),
            "hi_latn_qwerty" to listOf(emptyList(), listOf("kya"), listOf("main"), listOf("aap")),
        )
        for ((layout, previous) in cases) for (p in previous) for (t in listOf("", "t", "ka", "h")) for (careful in listOf(false, true)) {
            val r = SuggestionRequest(t, p, layout, "en-US", 3, careful = careful)
            assertEquals(on.suggest(r), off.suggest(r), "$layout $p '$t' careful=$careful")
        }
    }

    @Test
    fun theSettingTakesEffectOnTheNextQuestionBothWays() {
        val provider = PredictionTestSupport.provider()
        val after = SuggestionRequest("", listOf("vielen"), "de_qwertz", "en-US", 3)
        assertTrue(provider.suggest(after).any { it.text.equals("dank", ignoreCase = true) }, provider.suggest(after).toString())
        provider.onNextWordData(false)
        val then = PredictionTestSupport.provider(PredictionTestSupport.store(), KdicDictionaries(as0115))
        assertEquals(then.suggest(after), provider.suggest(after))
        assertTrue(provider.suggest(after).none { it.text.equals("dank", ignoreCase = true) }, provider.suggest(after).toString())
        provider.onNextWordData(true)
        assertTrue(provider.suggest(after).any { it.text.equals("dank", ignoreCase = true) }, provider.suggest(after).toString())
    }

    @Test
    fun withoutPairsKeepsEveryWordAndDropsOnlyThePairs() {
        val d = KdicDictionaries(PredictionTestSupport.source).get("de_qwertz")!!
        val w = d.withoutPairs()
        assertTrue(d.hasBigrams && !w.hasBigrams)
        assertEquals(emptyList(), w.followersOf("vielen"))
        assertEquals(emptyList(), w.sentenceStarters())
        assertEquals(d.wordCount, w.wordCount)
        for (word in listOf("dank", "haus", "der", "zwetschgenbaum", "berlin")) {
            assertEquals(d.contains(word), w.contains(word), word)
            assertEquals(d.frequency(word), w.frequency(word), word)
            assertEquals(d.flags(word), w.flags(word), word)
            assertEquals(d.displayForm(word), w.displayForm(word), word)
        }
        assertTrue(w.withoutPairs() === w)
    }
}
