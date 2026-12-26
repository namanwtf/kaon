package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.keyboard.SpaceBarText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * "Type in several languages at once" through the real provider and dictionaries: English and Hinglish (and Spanish) on one
 * layout, chosen per word; learned words go to their language; the setting off is the 0.1.13 keyboard.
 */
class MixedLanguagesTest {
    private val dir = PredictionTestSupport.tempDir()
    private val store = PredictionTestSupport.store(dir)
    private val dicts = KdicDictionaries(PredictionTestSupport.source)
    private val provider = PredictionTestSupport.provider(store, dicts)

    @AfterTest
    fun tearDown() = provider.release()

    private fun request(composing: String, previous: List<String> = emptyList(), mix: Boolean = true, language: String = "en_qwerty") =
        SuggestionRequest(composing, previous, language, "en-US", 3, spatial = true, mixLanguages = mix)

    private fun texts(list: List<Candidate>) = list.map { it.text.lowercase() }

    private fun withHinglish() = provider.onEnabledLanguages(listOf("en_qwerty", "hi_latn_qwerty"))

    @Test
    fun hinglishWordsAreOfferedOnTheEnglishLayout() {
        withHinglish()
        val bar = provider.suggest(request("yaa", listOf("be", "late")))
        assertTrue("yaar" in texts(bar), bar.toString())
        // and English ones still
        assertTrue("tomorrow" in texts(provider.suggest(request("tomo", listOf("see", "you")))))
        // without the setting: only English, as in 0.1.13
        assertFalse("yaar" in texts(provider.suggest(request("yaa", listOf("be", "late"), mix = false))))
    }

    @Test
    fun aWordOfEitherLanguageIsNotCorrectedIntoTheOther() {
        withHinglish()
        for (w in listOf("hai", "yaar", "nahi", "kya", "accha", "bahut", "abhi")) {
            assertTrue(provider.suggest(request(w, listOf("the", "meeting"))).none { it.autoCorrect }, w)
        }
        // English typos are still fixed
        assertTrue(provider.suggest(request("teh", listOf("see"))).any { it.autoCorrect && it.text == "the" })
        assertTrue(provider.suggest(request("dont", listOf("please"))).any { it.autoCorrect && it.text == "don't" })
    }

    @Test
    fun nextWordsFollowTheLanguageOfTheSentence() {
        withHinglish()
        assertTrue("you" in texts(provider.suggest(request("", listOf("thank")))))
        val hinglish = texts(provider.suggest(request("", listOf("tum", "kya"))))
        assertTrue(hinglish.any { it in setOf("hai", "kar", "hua", "baat", "haal") }, hinglish.toString())
        assertEquals("hi-latn", provider.currentLanguage())
        provider.suggest(request("", listOf("I", "would", "like")))
        assertEquals("en", provider.currentLanguage())
    }

    @Test
    fun theWordAtTheCursorHasItsLanguage() {
        withHinglish()
        provider.suggest(request("x"))
        assertTrue(provider.isOtherLanguageWord("yaar", listOf("late"), "en_qwerty"))
        assertFalse(provider.isOtherLanguageWord("tomorrow", listOf("see", "you"), "en_qwerty"))
        // the sentence's language, not the word's: "be late" is English
        provider.suggest(request("yaar", listOf("be", "late")))
        assertEquals("en", provider.currentLanguage())
        provider.suggest(request("ya", listOf("mujhe", "lagta", "hai")))
        assertEquals("hi-latn", provider.currentLanguage())
        assertTrue(provider.knowsWord("yaar", "en_qwerty"), "a word of either language is a word")
        // off: nothing of this
        provider.suggest(request("yaar", listOf("be", "late"), mix = false))
        assertNull(provider.currentLanguage())
        assertFalse(provider.isOtherLanguageWord("yaar", listOf("late"), "en_qwerty"))
    }

    @Test
    fun learnedWordsGoToTheLanguageTheyBelongTo() {
        withHinglish()
        val hinglish = listOf("mujhe", "bahut")
        repeat(2) {
            provider.suggest(request("jhakkas", hinglish))
            provider.onWordCommitted("jhakkas", "bahut", "en_qwerty")
        }
        assertTrue(store.dictionary("hi-latn").isLearnedWord("jhakkas"), "learned as Hinglish")
        assertFalse(store.dictionary("en").isLearnedWord("jhakkas"))
        val english = listOf("this", "is")
        repeat(2) {
            provider.suggest(request("brexitish", english))
            provider.onWordCommitted("brexitish", "is", "en_qwerty")
        }
        assertTrue(store.dictionary("en").isLearnedWord("brexitish"), "learned as English")
        assertFalse(store.dictionary("hi-latn").isLearnedWord("brexitish"))
        // a long press forgets it wherever it was learned
        assertTrue(provider.forgetWord("jhakkas", "en_qwerty"))
        assertFalse(store.dictionary("hi-latn").isLearnedWord("jhakkas"))
    }

    @Test
    fun withTheSettingOffEverythingIsLearnedIntoTheLayoutsLanguage() {
        withHinglish()
        repeat(2) {
            provider.suggest(request("jhakkas", listOf("mujhe", "bahut"), mix = false))
            provider.onWordCommitted("jhakkas", "bahut", "en_qwerty")
        }
        assertTrue(store.dictionary("en").isLearnedWord("jhakkas"))
        assertFalse(store.dictionary("hi-latn").isLearnedWord("jhakkas"))
    }

    @Test
    fun spanishWorksTheSameWay() {
        provider.onEnabledLanguages(listOf("en_qwerty", "es_qwerty"))
        assertTrue(provider.suggest(request("playa", listOf("el", "domingo", "vamos", "a", "la"))).none { it.autoCorrect })
        val bar = texts(provider.suggest(request("play", listOf("el", "domingo", "vamos", "a", "la"))))
        assertTrue("playa" in bar, bar.toString())
        assertTrue(provider.suggest(request("weekedn", listOf("this"))).any { it.autoCorrect && it.text == "weekend" })
    }

    @Test
    fun aSpanishWordInAnEnglishSentenceIsOfferedWithItsAccents() {
        provider.onEnabledLanguages(listOf("en_qwerty", "es_qwerty"))
        // "see you mañana" typed on English QWERTY, which has no ñ: the Spanish spelling is on the bar
        val bar = texts(provider.suggest(request("manana", listOf("see", "you"))))
        assertTrue("mañana" in bar, bar.toString())
        // Spanish next words after Spanish words, on the English layout
        val next = texts(provider.suggest(request("", listOf("nos", "vemos"))))
        assertTrue(next.any { it in setOf("que", "en", "una", "mañana", "el", "la") }, next.toString())
        // with the setting off: the English layout's words only, as before
        assertFalse("mañana" in texts(provider.suggest(request("manana", listOf("see", "you"), mix = false))))
        // and a word of the other language is not "corrected" into English: "demain" is French, not a slip of "domain"
        provider.onEnabledLanguages(listOf("en_qwerty", "fr_azerty"))
        assertTrue(provider.suggest(request("demain", listOf("à"))).none { it.autoCorrect })
    }

    @Test
    fun theSwitchIsShownOnlyWhereItChangesSomething() {
        val shows = { enabled: List<String> -> io.github.namanwtf.kaon.ui.screens.showsMixSwitch(enabled) }
        assertFalse(shows(listOf("en_qwerty")), "one language")
        assertFalse(shows(listOf("en_qwerty", "en_dvorak")), "two layouts of one language")
        assertFalse(shows(listOf("en_qwerty", "ru_jcuken")), "different letters")
        assertTrue(shows(listOf("en_qwerty", "es_qwerty")))
        assertTrue(shows(listOf("ru_jcuken", "en_qwerty", "uk_jcuken")), "Russian and Ukrainian")
        assertTrue(shows(listOf("de_qwertz", "en_dvorak")), "the layout family does not matter")
    }

    @Test
    fun mixingHoldsNoMoreDictionariesThanBefore() {
        provider.onEnabledLanguages(listOf("en_qwerty", "hi_latn_qwerty", "es_qwerty", "fr_azerty", "de_qwertz", "it_qwerty"))
        provider.suggest(request("teh"))
        assertTrue(dicts.heldCount() <= 1 + KdicDictionaries.MAX_OTHERS, "held ${dicts.heldCount()}")
        // two languages are typed with the layout's at once: the first two of the user's list
        provider.suggest(request("", listOf("tum", "kya")))
        assertNotNull(provider.currentLanguage())
        provider.release()
        assertEquals(0, dicts.heldCount())
    }

    @Test
    fun onlyLanguagesOfTheSameAlphabetAreMixed() {
        assertEquals(listOf("hi-latn", "de"), KdicDictionaries.mixPartners("en_qwerty", listOf("en_qwerty", "ru_jcuken", "hi_latn_qwerty", "en_dvorak", "de_qwertz", "fr_azerty")) { true })
        assertEquals(listOf("en"), KdicDictionaries.mixPartners("fr_azerty", listOf("fr_azerty", "en_qwerty", "uk_jcuken")) { true })
        assertEquals(emptyList(), KdicDictionaries.mixPartners("ru_jcuken", listOf("ru_jcuken", "en_qwerty")) { true })
        assertEquals(listOf("uk"), KdicDictionaries.mixPartners("ru_jcuken", listOf("ru_jcuken", "en_qwerty", "uk_jcuken")) { true })
        assertEquals(emptyList(), KdicDictionaries.mixPartners("en_qwerty", listOf("en_qwerty", "de_qwertz")) { it != "de" }, "no dictionary, no mix")
    }

    @Test
    fun aLanguageAloneIsTypedAsBefore() {
        provider.onEnabledLanguages(listOf("en_qwerty"))
        for ((typed, previous) in listOf("teh" to listOf("see"), "tomo" to listOf("see", "you"), "" to listOf("thank"), "dont" to emptyList<String>())) {
            assertEquals(provider.suggest(request(typed, previous, mix = false)), provider.suggest(request(typed, previous, mix = true)), typed)
        }
        assertNull(provider.currentLanguage())
    }

    @Test
    fun theSpaceBarNamesTheLanguagesTypedAtOnce() {
        val base = SpaceBarText("English", "", "QWERTY")
        val mixed = SpaceBarText.mixed(base, listOf("Hinglish", "Español (QWERTY)"))
        assertEquals("English", mixed.language)
        assertEquals("Hinglish · Español", mixed.variant)
        assertEquals("English · Hinglish · Español", mixed.full)
        assertSame(base, SpaceBarText.mixed(base, emptyList()))
        // a variant that tells two layouts of one language apart stays first
        assertEquals("Dvorak · Hinglish", SpaceBarText.mixed(SpaceBarText("English", "Dvorak", "Dvorak"), listOf("Hinglish")).variant)
    }
}
