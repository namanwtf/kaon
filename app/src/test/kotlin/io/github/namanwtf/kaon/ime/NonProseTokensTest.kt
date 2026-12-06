package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Auto-correct and forced capitalisation must not run on the pieces of e-mail addresses, URLs, handles and numbers with
 * units: the word before the cursor is judged on its own, so "gmail" of "john@gmail.com" used to become "Gmail". These run the
 * real dictionary (en.kdic) through the real provider.
 */
class NonProseTokensTest {
    private val dicts = KdicDictionaries(PredictionTestSupport.source)
    private val store = PredictionTestSupport.store()
    private val provider = PredictionTestSupport.provider(store, dicts)
    private val recorder = object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }
    private var now = 10_000L
    private val logic = InputLogic(provider, recorder) { now }
    private val ed = FakeTextEditor()

    @AfterTest
    fun tearDown() = provider.release()

    private fun start() {
        provider.onInputStarted("en_qwerty", false)
        // make sure the dictionary is loaded before the first key
        provider.suggest(PredictionTestSupport.request("the"))
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    private fun type(s: String) {
        for (ch in s) {
            if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
            now += 120
        }
    }

    private fun text() = ed.text.toString()

    @Test
    fun theControlsStillWork() {
        start()
        type("teh ")
        assertEquals("the ", text())
        type("gmail ")
        assertEquals("the Gmail ", text()) // a lone word is still capitalised like the dictionary spells it
    }

    @Test
    fun theDomainOfAnEmailAddressIsLeftAlone() {
        start()
        type("write me at john@gmail.com ")
        assertEquals("write me at john@gmail.com ", text())
    }

    @Test
    fun theHostOfAUrlIsLeftAlone() {
        start()
        type("see www.youtube.com ")
        assertEquals("see www.youtube.com ", text())
    }

    @Test
    fun aUnitGluedToANumberIsNotCapitalised() {
        start()
        type("the delay is 5ms ")
        assertEquals("the delay is 5ms ", text())
        type("and 3pm ")
        assertEquals("the delay is 5ms and 3pm ", text())
    }

    @Test
    fun hashtagsAndHandlesAreNotCorrected() {
        start()
        type("#teh @teh ")
        assertEquals("#teh @teh ", text())
    }

    @Test
    fun theWordAfterAHyphenSlashOrUnderscoreIsNotCorrected() {
        start()
        type("a/teh a_teh a-teh ")
        assertEquals("a/teh a_teh a-teh ", text())
    }

    @Test
    fun iDotEDotIsNotCapitalised() {
        start()
        type("so i.e. this ")
        assertEquals("so i.e. this ", text())
    }

    @Test
    fun aLoneIBeforeABracketIsAListMarkerNotThePronoun() {
        start()
        type("i) ii) then i ")
        assertEquals("i) ii) then I ", text())
    }

    @Test
    fun aLoneIStillBecomesCapitalOnASpaceAndTitlesStillGetTheirCapitalBeforeAPeriod() {
        start()
        type("then i am ")
        assertEquals("then I am ", text())
        type("mr. smith ")
        assertEquals("then I am Mr. smith ", text())
    }

    @Test
    fun theFirstPieceOfABareHostIsStillJudgedAsAWord() {
        // "google" cannot be known to be a host until the period: documented limit, the dictionary spelling wins
        start()
        type("google.com ")
        assertEquals("Google.com ", text())
    }
}
