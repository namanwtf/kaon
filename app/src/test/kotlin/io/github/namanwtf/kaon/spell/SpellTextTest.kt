package io.github.namanwtf.kaon.spell

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

/** The words the spell checker looks at, where they are, and what it never checks; the locale and alphabet rules. */
class SpellTextTest {
    private fun checked(text: String) = SpellText.tokens(text).filter { it.checked }.map { it.text }
    private fun skipped(text: String) = SpellText.tokens(text).filter { !it.checked }.map { it.text }

    @Test
    fun wordsComeWithTheirPlaceInTheText() {
        val text = "Hello, wrld! (it's) \"quoted\""
        val t = SpellText.tokens(text)
        assertEquals(listOf("Hello", "wrld", "it's", "quoted"), t.map { it.text })
        for (tok in t) assertEquals(tok.text, text.substring(tok.start, tok.end))
        assertEquals(7, t[1].start)
        assertEquals(11, t[1].end)
    }

    @Test
    fun linksAddressesMentionsAndTagsAreSkippedWhole() {
        val text = "see https://example.com/a?b=c or www.kaon.app, mail me@example.org, ping @naman about #kaon and example.com."
        assertEquals(listOf("see", "or", "mail", "ping", "about", "and"), checked(text))
        assertEquals(listOf("https://example.com/a?b=c", "www.kaon.app", "me@example.org", "@naman", "#kaon", "example.com"), skipped(text))
    }

    @Test
    fun numbersWordsWithDigitsCapitalsAndBrandsAreNotChecked() {
        assertEquals(emptyList(), checked("1,000 3.14 2nd mp3 NASA OK USB iPhone McDonald JavaScript a I"))
        assertEquals(listOf("O'Brien", "Paris", "Hello"), checked("O'Brien Paris Hello"))
    }

    @Test
    fun apostrophesAndMiddleDotsStayInsideAWordHyphensSplit() {
        assertEquals(listOf("don't", "l'homme", "col·lega", "well", "known", "rock’n’roll"), checked("don't l'homme col·lega well-known rock’n’roll"))
        // an apostrophe at the edge is punctuation: 'quoted' is the word quoted
        assertEquals(listOf("quoted"), checked("'quoted'"))
    }

    @Test
    fun devanagariVowelSignsBelongToTheirWord() {
        assertEquals(listOf("नमस्ते", "दुनिया"), checked("नमस्ते, दुनिया।"))
    }

    @Test
    fun aVeryLongRunIsNotAWord() {
        assertEquals(emptyList(), checked("a".repeat(SpellText.MAX_WORD + 1)))
        assertEquals(1, checked("b".repeat(SpellText.MAX_WORD)).size)
    }

    @Test
    fun theCapStopsTheTokenizer() {
        assertEquals(3, SpellText.tokens("one two three four five", max = 3).size)
    }

    // ---- locales and alphabets ----

    @Test
    fun localesMapToKaonsDictionaries() {
        assertEquals("en", SpellLanguages.ofLocale("en_US"))
        assertEquals("en", SpellLanguages.ofLocale("en-GB"))
        assertEquals("de", SpellLanguages.ofLocale("de"))
        assertEquals("he", SpellLanguages.ofLocale("iw_IL"))
        assertEquals("he", SpellLanguages.ofLocale("he"))
        assertEquals("nb", SpellLanguages.ofLocale("no_NO"))
        assertEquals("id", SpellLanguages.ofLocale("in_ID"))
        assertEquals("fil", SpellLanguages.ofLocale("fil_PH"))
        assertEquals("fil", SpellLanguages.ofLocale("tl"))
        assertEquals("pt", SpellLanguages.ofLocale("pt_BR"))
        assertEquals("hi", SpellLanguages.ofLocale("hi_IN"))
        // Hinglish: the subtype's own locale, the language tag, and Java's form of it
        assertEquals("hi-latn", SpellLanguages.ofLocale("hi_ZZ"))
        assertEquals("hi-latn", SpellLanguages.ofLocale("hi-Latn"))
        assertEquals("hi-latn", SpellLanguages.ofLocale("hi-Latn-IN"))
        assertEquals("hi-latn", SpellLanguages.ofLocale("hi_IN_#Latn"))
        // a Latin-script tag of a Latin language changes nothing
        assertEquals("en", SpellLanguages.ofLocale("en_Latn_US"))
        assertNull(SpellLanguages.ofLocale(""))
        assertNull(SpellLanguages.ofLocale(null))
        assertNull(SpellLanguages.ofLocale("_US"))
    }

    @Test
    fun theWordsAlphabetPicksTheDictionary() {
        assertEquals("latn", SpellLanguages.scriptOfWord("hello"))
        assertEquals("cyrl", SpellLanguages.scriptOfWord("привет"))
        assertEquals("deva", SpellLanguages.scriptOfWord("नमस्ते"))
        assertEquals("grek", SpellLanguages.scriptOfWord("γεια"))
        assertEquals("hebr", SpellLanguages.scriptOfWord("שלום"))
        assertEquals("arab", SpellLanguages.scriptOfWord("مرحبا"))
        assertNull(SpellLanguages.scriptOfWord("你好"))
    }

    @Test
    fun onlySwitchedOnLanguagesAreChecked() {
        val enabled = SpellLanguages.enabledLanguages(listOf("en_qwerty", "en_dvorak", "hi_latn_qwerty", "ru_jcuken")) { true }
        assertEquals(listOf("en", "hi-latn", "ru"), enabled)
        // the session's language, with the other switched-on languages of its alphabet as known words
        assertEquals(SpellLanguages.Plan("en", listOf("hi-latn")), SpellLanguages.plan("en", "latn", enabled))
        assertEquals(SpellLanguages.Plan("hi-latn", listOf("en")), SpellLanguages.plan("hi-latn", "latn", enabled))
        // a word in another alphabet: the first switched-on language of that alphabet
        assertEquals(SpellLanguages.Plan("ru", emptyList()), SpellLanguages.plan("en", "cyrl", enabled))
        // German is not switched on: German text is not checked (nor with English words)
        assertNull(SpellLanguages.plan("de", "latn", enabled))
        // no alphabet switched on: not checked
        assertNull(SpellLanguages.plan("en", "grek", enabled))
        // Hindi in Devanagari asked, Latin words: Kaon's first Latin language
        assertEquals(SpellLanguages.Plan("en", listOf("hi-latn")), SpellLanguages.plan("hi", "latn", enabled))
        // no session language: the first switched-on language of the word's alphabet
        assertEquals(SpellLanguages.Plan("en", listOf("hi-latn")), SpellLanguages.plan(null, "latn", enabled))
    }

    @Test
    fun atMostTwoOtherLanguagesCount() {
        val plan = SpellLanguages.plan("en", "latn", listOf("en", "de", "fr", "es"))!!
        assertEquals(listOf("de", "fr"), plan.others)
        assertTrue(SpellText.isCheckable("word"))
        assertFalse(SpellText.isCheckable("w"))
    }
}
