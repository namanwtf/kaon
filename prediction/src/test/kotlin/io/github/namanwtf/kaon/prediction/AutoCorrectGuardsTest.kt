package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The 0.1.6 auto-correct guards, with the shipped English dictionary and a QWERTY layout: [Slips], short words, contractions, protection. */
class AutoCorrectGuardsTest {
    private val nb = TestDicts.qwerty
    private val engine = TestDicts.engine("en")
    private fun auto(typed: String, previous: String? = null, start: Boolean = false) = engine.predict(typed, previous, 3, start).autoCorrect?.text

    // ---- which slip is it ----

    private fun kind(typed: String, word: String) = Slips.classify(typed, word, nb)

    @Test fun slipsAreClassifiedFromTheLayout() {
        assertEquals(SlipKind.TRANSPOSITION, kind("teh", "the"))
        assertEquals(SlipKind.TRANSPOSITION, kind("wiht", "with"))
        assertEquals(SlipKind.ADJACENT_KEY, kind("tge", "the")) // g is next to h
        assertEquals(SlipKind.ADJACENT_KEY, kind("thw", "the")) // w is next to e
        assertEquals(SlipKind.SUBSTITUTION, kind("tpe", "the")) // p is far from h
        assertEquals(SlipKind.SUBSTITUTION, kind("vlog", "blog")) // v is next to b, but the first letter is rarely the slip
        assertEquals(SlipKind.DOUBLED, kind("thhe", "the"))
        assertEquals(SlipKind.DOUBLED, kind("occured", "occurred"))
        assertEquals(SlipKind.MISSING_LETTER, kind("wich", "which"))
        assertEquals(SlipKind.EXTRA_LETTER, kind("wasm", "was"))
        assertEquals(SlipKind.APOSTROPHE, kind("dont", "don't"))
        assertEquals(SlipKind.SAME_WORD, kind("cafe", "café"))
        assertEquals(SlipKind.OTHER, kind("xyzzy", "the"))
        for (k in SlipKind.values()) assertEquals(k in setOf(SlipKind.SAME_WORD, SlipKind.APOSTROPHE, SlipKind.TRANSPOSITION, SlipKind.ADJACENT_KEY, SlipKind.DOUBLED), k.likely, "$k")
    }

    @Test fun withoutALayoutNothingIsAnAdjacentKey() {
        assertEquals(SlipKind.SUBSTITUTION, Slips.classify("tge", "the", KeyNeighbours.NONE))
    }

    // ---- short words ----

    @Test fun aShortWordIsOnlyFixedForALikelySlip() {
        assertEquals("the", auto("teh"))
        assertEquals("the", auto("tge"))
        assertEquals("the", auto("thhe"))
        assertEquals("with", auto("wiht"))
        // an extra letter that is not a repeat, and a first-letter slip, are left to the strip in a short word
        assertNull(auto("wasm"))
        assertNull(auto("vlog"))
    }

    @Test fun theShortWordGuardCanBeSwitchedOffAndThen0_1_5HappensAgain() {
        val old = TestDicts.engine("en", config = PredictionConfig(slipGuards = false))
        assertEquals("was", old.predict("wasm", null, 3).autoCorrect?.text)
        assertEquals("blog", old.predict("vlog", null, 3).autoCorrect?.text)
    }

    @Test fun longWordsKeepTheirMissingLetterFixes() {
        assertEquals("definitely", auto("definately"))
        assertEquals("tomorrow", auto("tomorow"))
        assertEquals("friend", auto("freind"))
    }

    @Test fun withoutLayoutInformationTheGuardsStayOut() {
        val plain = TestDicts.engine("en").let { PredictionEngine(listOf(TestDicts.load("en")), null, KeyNeighbours.NONE) }
        assertEquals("the", plain.predict("teh", null, 3).autoCorrect?.text)
        assertEquals("was", plain.predict("wasm", null, 3).autoCorrect?.text) // as in 0.1.5: no layout, no guard
    }

    // ---- contractions ----

    @Test fun contractionsAreRestoredAndValidWordsAreNotRewritten() {
        for ((typed, fixed) in listOf(
            "dont" to "don't", "im" to "I'm", "cant" to "can't", "wont" to "won't", "isnt" to "isn't", "doesnt" to "doesn't",
            "didnt" to "didn't", "ive" to "I've", "youre" to "you're", "theyre" to "they're", "thats" to "that's",
            "wouldnt" to "wouldn't", "couldnt" to "couldn't", "youve" to "you've",
        )) assertEquals(fixed, auto(typed), typed)
        for (word in listOf("its", "were", "well", "ill", "hell", "shed", "wed", "id", "shell", "lets")) assertNull(auto(word), word)
        // a plural that has a possessive spelling is not turned into it
        assertNull(auto("brides"))
    }

    @Test fun theSmallContractionMarginIsOnlyForRealContractions() {
        // pronoun and question-word contractions typed without the apostrophe
        for ((typed, fixed) in listOf("hed" to "he'd", "youd" to "you'd", "thatd" to "that'd", "thered" to "there'd", "whatd" to "what'd", "wholl" to "who'll")) {
            assertEquals(fixed, auto(typed), typed)
        }
        // a name or noun plus 's, and noise forms the dictionary happens to hold, are not made by a small lead
        for (word in listOf("andreas", "brians", "carls", "datas", "policys", "halfs", "healths", "jamess", "havnt", "shant")) {
            assertNull(auto(word), word)
        }
        // the closed list holds only the spellings above, nothing with a noun in front
        assertTrue("don't" in PredictionEngine.CONTRACTION_FORMS && "let's" in PredictionEngine.CONTRACTION_FORMS)
        assertFalse("andrea's" in PredictionEngine.CONTRACTION_FORMS || "havn't" in PredictionEngine.CONTRACTION_FORMS || "shan't" in PredictionEngine.CONTRACTION_FORMS)
        // with the guards off the 0.1.5 margin applies, as before
        val old = TestDicts.engine("en", config = PredictionConfig(slipGuards = false))
        assertEquals("don't", old.predict("dont", null, 3).autoCorrect?.text)
    }

    @Test fun onlyDictionariesThatHaveContractionsRestoreThem() {
        // the French, Italian and Catalan dictionaries have no elided forms ("c'est"): typed without the apostrophe the words
        // are left to the strip. That is a known limit, see docs/MULTILANGUAGE.md.
        assertNull(TestDicts.engine("fr").predict("cest", null, 3).autoCorrect)
    }

    // ---- protection ----

    @Test fun capitalsAndMixedCaseAreLeftAlone() {
        for (w in listOf("NASA", "HTTP", "TEH", "OK", "WHAT", "iPhone", "getUser", "eBay", "McDonald")) assertNull(auto(w, start = true), w)
        assertNull(auto("Spotifyy", start = false)) // a capitalised word in mid-sentence may be a name
    }

    @Test fun aWordTheUserLearnedIsNeverCorrected() {
        val u = UserDictionary()
        repeat(2) { u.learnTypedWord("sasha", false) }
        val e = TestDicts.engine("en", user = u)
        assertNull(e.predict("sasha", null, 3).autoCorrect)
        assertTrue(e.predict("sasha", null, 3).typedIsValid)
    }
}
