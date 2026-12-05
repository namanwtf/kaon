package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gesture.FlickCase
import io.github.namanwtf.kaon.gesture.SeedFlickPredictor
import io.github.namanwtf.kaon.ime.PredictionTestSupport.request
import io.github.namanwtf.kaon.ime.swipe.SwipeResults
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.ime.swipe.SwipeWordSource
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.swipe.SwipeCandidate
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Casing follows the language being typed, not the device: with the device in English, Turkish "iyi" still capitalises to
 * "İyi" and "ılık" to "ILIK", and English words are not touched by any of it.
 */
class TurkishCasingTest {
    private val tr = Locale.forLanguageTag("tr-TR")
    private lateinit var saved: Locale

    @BeforeTest
    fun deviceIsEnglish() {
        saved = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @AfterTest
    fun restore() = Locale.setDefault(saved)

    private fun c(s: String) = SwipeCandidate(s, 0.0, 100)

    @Test
    fun caseTextFollowsTheLanguage() {
        assertEquals("İyi", CaseText.capitalizeFirst("iyi", tr))
        assertEquals("Iyi", CaseText.capitalizeFirst("iyi", Locale.ENGLISH))
        assertEquals("Iyi", CaseText.capitalizeFirst("iyi", Locale.ROOT))
        assertEquals("ILIK", CaseText.upper("ılık", tr))
        assertEquals("istanbul", CaseText.lower("İstanbul", tr))
        assertEquals("ılık", CaseText.lower("ILIK", tr))
        assertEquals("i", CaseText.lower("I", Locale.ENGLISH), "English I stays i")
        assertEquals("Straße".length, CaseText.capitalizeFirst("straße", Locale.GERMAN).length)
        assertEquals("Ss", CaseText.capitalizeFirst("ß", Locale.GERMAN))
        assertEquals("", CaseText.capitalizeFirst("", tr))
    }

    @Test
    fun localeOfReadsLayoutIdsAndTags() {
        assertEquals("tr", CaseText.localeOf("tr_q").language)
        assertEquals("tr", CaseText.localeOf("tr-TR").language)
        assertEquals("en", CaseText.localeOf("en_qwerty").language)
        assertEquals(Locale.ROOT, CaseText.localeOf(""))
    }

    @Test
    fun aShiftedSwipeCapitalisesByTheLanguage() {
        assertEquals(listOf("İyi", "Ilık"), SwipeResults.format(listOf(c("iyi"), c("ılık")), true, locale = tr))
        assertEquals(listOf("Iyi"), SwipeResults.format(listOf(c("iyi")), true), "no locale: unchanged behaviour")
        assertEquals(listOf("It", "In"), SwipeResults.format(listOf(c("it"), c("in")), true, locale = Locale.ENGLISH))
        assertEquals(listOf("iyi"), SwipeResults.format(listOf(c("iyi")), false, locale = tr))
    }

    @Test
    fun aShiftedFlickWordCapitalisesByTheLanguage() {
        assertEquals("İyi", FlickCase.apply("iyi", ShiftState.ONCE, tr))
        assertEquals("İYİ", FlickCase.apply("iyi", ShiftState.LOCKED, tr))
        assertEquals("ILIK", FlickCase.apply("ılık", ShiftState.LOCKED, tr))
        assertEquals("iyi", FlickCase.apply("iyi", ShiftState.OFF, tr))
        assertEquals("İyi", FlickCase.shifted("iyi", tr))
        assertEquals("Iyi", FlickCase.apply("iyi", ShiftState.ONCE))
        assertEquals("GOOD", FlickCase.apply("good", ShiftState.LOCKED, Locale.ENGLISH))
    }

    private val source = object : SwipeWordSource {
        override fun isAvailable(languageId: String) = true
        override fun load(languageId: String) = listOf("iyi" to 250, "ılık" to 200, "istanbul" to 100)
    }

    private fun seedRequest(composing: String, lang: String, tag: String) =
        io.github.namanwtf.kaon.ime.SuggestionRequest(composing, emptyList(), lang, tag)

    @Test
    fun theSeedFlickKeepsTurkishCapitalsAndPicksTheDotlessKey() {
        val p = SeedFlickPredictor(source)
        fun m(composing: String) = p.predict(seedRequest(composing, "tr_q", "tr-TR"), emptyList()).associate { it.letter to it.word }
        assertEquals("İyi", m("İ")["y"])
        assertEquals("ILIK", m("IL")["ı"], "all capitals: the word is capitalised throughout and sits on the dotless i key")
        assertEquals("ılık", m("ı")["l"])
        assertEquals("iyi", m("i")["y"])
    }

    @Test
    fun theSeedFlickIsUnchangedForEnglish() {
        val en = object : SwipeWordSource {
            override fun isAvailable(languageId: String) = true
            override fun load(languageId: String) = listOf("it" to 250, "in" to 200, "ice" to 100)
        }
        val p = SeedFlickPredictor(en)
        val m = p.predict(seedRequest("I", "en_qwerty", "en-US"), emptyList()).associate { it.letter to it.word }
        assertEquals("It", m["t"])
        assertEquals("In", m["n"])
        assertEquals("ICE", p.predict(seedRequest("IC", "en_qwerty", "en-US"), emptyList()).first().word)
    }

    @Test
    fun theRealEngineKeepsTurkishCapitalsInFlickWords() {
        val dicts = KdicDictionaries(PredictionTestSupport.source)
        dicts.get("tr_q")
        val p = KdicFlickPredictor(dicts, PredictionTestSupport.store(), SeedFlickPredictor(source))
        val words = p.predict(request("İ", language = "tr_q").copy(locale = "tr-TR"), emptyList())
        assertEquals(true, words.isNotEmpty())
        for (w in words) {
            assertEquals(true, w.word.startsWith("İ"), w.word)
            assertEquals(CaseText.lower(w.word[1].toString(), tr), w.letter, w.word)
        }
        val caps = p.predict(request("IL", language = "tr_q").copy(locale = "tr-TR"), emptyList())
        for (w in caps) {
            assertEquals(w.word, CaseText.upper(w.word, tr), "all capitals stay capitals: ${w.word}")
            assertEquals(CaseText.lower(w.word[2].toString(), tr), w.letter, w.word)
        }
    }
}
