package io.github.namanwtf.kaon.translate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LanguagePairsTest {
    @Test
    fun nothingInstalledOffersNothing() {
        val p = LanguagePairs(emptyList())
        assertTrue(p.languages.isEmpty())
        assertFalse(p.available)
        assertNull(p.start("hi"))
        assertNull(p.keep("en" to "hi", "hi"))
    }

    @Test
    fun englishComesFirstThenTheInstalledLanguagesInOrder() {
        assertEquals(listOf("en", "hi", "es"), LanguagePairs(listOf("hi", "es")).languages)
    }

    @Test
    fun theBarStartsFromTheKeyboardsLanguageIntoEnglishOrElseFromEnglish() {
        val p = LanguagePairs(listOf("hi", "es"))
        assertEquals("hi" to "en", p.start("hi"))
        assertEquals("es" to "en", p.start("es"))
        assertEquals("en" to "hi", p.start("en"))
        assertEquals("en" to "hi", p.start("fr"))
        assertEquals("en" to "hi", p.start(null))
    }

    @Test
    fun aPairIsKeptWhileBothLanguagesAreThereAndReplacedOtherwise() {
        val p = LanguagePairs(listOf("hi", "es"))
        assertEquals("es" to "hi", p.keep("es" to "hi", "hi"))
        assertEquals("hi" to "en", p.keep("fr" to "en", "hi"))
        assertEquals("en" to "hi", p.keep("en" to "en", null))
        assertEquals("en" to "hi", p.keep(null, null))
    }

    @Test
    fun nextGoesRoundAndSkipsTheOtherSide() {
        val p = LanguagePairs(listOf("hi", "es"))
        assertEquals("es", p.next("hi", "en"))
        assertEquals("hi", p.next("es", "en"))
        assertEquals("es", p.next("en", "hi"))
        assertEquals("en", p.next("es", "hi"))
        assertEquals("hi", LanguagePairs(listOf("hi")).next("hi", "en"))
    }

    @Test
    fun theLanguageOfALayoutIsItsTwoLetterCode() {
        assertEquals("hi", LanguagePairs.languageOf("hi"))
        assertEquals("hi", LanguagePairs.languageOf("hi-latn"))
        assertEquals("en", LanguagePairs.languageOf("en_US"))
        assertEquals("pt", LanguagePairs.languageOf("PT-br"))
        assertNull(LanguagePairs.languageOf(null))
        assertNull(LanguagePairs.languageOf("emoji"))
        // Filipino is "fil" on the keyboard and "tl" in the models' codes; Japanese, Chinese as they are
        assertEquals("tl", LanguagePairs.languageOf("fil"))
        assertEquals("ja", LanguagePairs.languageOf("ja"))
        assertEquals("zh", LanguagePairs.languageOf("zh"))
        assertNull(LanguagePairs.languageOf(""))
    }
}
