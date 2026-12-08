package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Smart punctuation and the space Kaon adds after a tapped suggestion: French keeps it before ! ? ; : as it keeps a typed
 * one, and a hyphen joins the word like the other joining punctuation, while a space the user typed stays.
 */
class SmartPunctuationSpaceTest {

    private class Provider : SuggestionProvider {
        var words = mapOf<String, String>()
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            words[request.composing]?.let { listOf(Candidate(it)) } ?: emptyList()
    }

    private class Recorder : InputLogic.Listener {
        var shift = AutoShift.NONE
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) { this.shift = shift }
    }

    private var now = 10_000L
    private val provider = Provider()
    private val recorder = Recorder()
    private val logic = InputLogic(provider, recorder) { now }
    private var ed = FakeTextEditor()

    private fun start(locale: String, languageId: String) {
        logic.locale = locale
        logic.languageId = languageId
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    private fun french() = start("fr-FR", "fr_azerty")
    private fun english() = start("en-US", "en_qwerty")

    private fun type(s: String) {
        for (ch in s) {
            if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
            now += 150
        }
    }

    /** Types [typed] and taps the suggestion the provider gives for it. */
    private fun tap(typed: String, word: String) {
        provider.words = mapOf(typed to word)
        type(typed)
        logic.onCandidate(0)
        now += 150
    }

    // ---- French: the space before ! ? ; : ----

    @Test
    fun frenchKeepsTheSpaceBeforeAnExclamationMarkAfterATappedSuggestion() {
        french()
        tap("bonj", "bonjour")
        type("!")
        assertEquals("bonjour !|", ed.dump())
    }

    @Test
    fun frenchKeepsTheSpaceBeforeEachOfItsHighPunctuationMarks() {
        for (mark in listOf("!", "?", ";", ":")) {
            ed = FakeTextEditor()
            french()
            tap("merc", "merci")
            type(mark)
            assertEquals("merci $mark|", ed.dump(), "French keeps the space before $mark")
        }
    }

    @Test
    fun frenchTappedAndTypedWordsGiveTheSameText() {
        french()
        type("bonjour !")
        val typed = ed.text.toString()
        ed = FakeTextEditor()
        french()
        tap("bonj", "bonjour")
        type("!")
        assertEquals(typed, ed.text.toString())
    }

    @Test
    fun inFrenchTheNextWordStillGetsItsSpaceAndACapital() {
        french()
        tap("bonj", "bonjour")
        type("!")
        assertEquals(AutoShift.ONCE, recorder.shift, "a sentence starts after the mark")
        type("Ça")
        assertEquals("bonjour ! [Ça|]", ed.dump())
    }

    @Test
    fun frenchStillPullsCommaAndFullStopToTheWord() {
        french()
        tap("bonj", "bonjour")
        type(",")
        assertEquals("bonjour,|", ed.dump())
        tap("merc", "merci")
        type(".")
        assertEquals("bonjour, merci.|", ed.dump())
    }

    @Test
    fun englishStillPullsTheExclamationMarkToTheWord() {
        english()
        tap("hel", "hello")
        type("!")
        assertEquals("hello!|", ed.dump())
    }

    @Test
    fun onlyFrenchKeepsTheSpaceBefore() {
        assertTrue(TextUtil.keepsSpaceBefore("fr-FR", '!'))
        assertTrue(TextUtil.keepsSpaceBefore("fr", ':'))
        assertFalse(TextUtil.keepsSpaceBefore("fr-FR", ','))
        assertFalse(TextUtil.keepsSpaceBefore("fr-FR", '.'))
        assertFalse(TextUtil.keepsSpaceBefore("en-US", '!'))
        assertFalse(TextUtil.keepsSpaceBefore("fil-PH", '?'))
    }

    // ---- a hyphen after a tapped suggestion ----

    @Test
    fun aHyphenAfterATappedSuggestionJoinsTheWord() {
        english()
        tap("wel", "well")
        type("-")
        assertEquals("well-|", ed.dump())
        type("known")
        assertEquals("well-[known|]", ed.dump())
    }

    @Test
    fun aHyphenAfterATypedSpaceKeepsTheSpace() {
        english()
        type("well -")
        assertEquals("well -|", ed.dump())
    }

    @Test
    fun aDashBetweenTypedWordsStays() {
        english()
        type("this is it - ok")
        assertEquals("this is it - [ok|]", ed.dump())
    }

    @Test
    fun aHyphenAfterTheConfirmingSpaceTapKeepsTheSpace() {
        english()
        tap("wel", "well")
        type(" -")
        assertEquals("well -|", ed.dump(), "the space tap made the space the user's own")
    }

    @Test
    fun aHyphenKeepsTheSpaceWithSmartPunctuationOff() {
        logic.config.smartPunctuation = false
        english()
        tap("wel", "well")
        type("-")
        assertEquals("well -|", ed.dump())
    }

    @Test
    fun aHyphenAfterATappedSuggestionJoinsInFrenchToo() {
        french()
        tap("peut", "peut")
        type("-")
        assertEquals("peut-|", ed.dump())
    }
}
