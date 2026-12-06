package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Remembering undone corrections (kept with the learned words) and the session-only word boost. */
class RevertedAndSessionTest {
    private var day = 20_000L
    private fun dict(config: UserDictionary.Config = UserDictionary.Config()) = UserDictionary(true, config) { day }

    // ---- reverted corrections ----

    @Test fun anUndoneCorrectionIsNotMadeAgain() {
        val u = dict()
        val e = TestDicts.engine("en", user = u)
        assertEquals("the", e.predict("teh", null, 3).autoCorrect?.text)
        u.rememberReverted("teh", "the")
        val p = e.predict("teh", null, 3)
        assertNull(p.autoCorrect)
        assertEquals("the", p.suggestions.first().text, "it stays on the strip")
        assertNull(e.predict("Teh", null, 3, atSentenceStart = true).autoCorrect, "case does not matter")
        // another typo of the same word is still corrected
        assertEquals("the", e.predict("tge", null, 3).autoCorrect?.text)
    }

    @Test fun onlyThatPairIsRemembered() {
        val u = dict()
        u.rememberReverted("teh", "the")
        assertTrue(u.isReverted("teh", "the"))
        assertFalse(u.isReverted("teh", "tech"))
        assertFalse(u.isReverted("tge", "the"))
    }

    @Test fun anUndoneCapitalisationOrContractionIsRemembered() {
        val u = dict()
        val e = TestDicts.engine("en", user = u)
        assertEquals("Paris", e.predict("paris", null, 3).autoCorrect?.text)
        u.rememberReverted("paris", "Paris")
        assertNull(e.predict("paris", null, 3).autoCorrect)
        assertEquals("can't", e.predict("cant", null, 3).autoCorrect?.text)
        u.rememberReverted("cant", "can't")
        assertNull(e.predict("cant", null, 3).autoCorrect)
    }

    @Test fun nothingIsRememberedWhereLearningIsOff() {
        val u = dict()
        u.learningEnabled = false
        u.rememberReverted("teh", "the")
        assertEquals(0, u.revertedCount)
        assertFalse(u.isReverted("teh", "the"))
    }

    @Test fun onlyPlainWordsAreRemembered() {
        val u = dict()
        u.rememberReverted("pa55word", "password")
        u.rememberReverted("john@gmail.com", "john")
        u.rememberReverted("", "the")
        u.rememberReverted("a".repeat(40), "the")
        assertEquals(0, u.revertedCount)
        u.rememberReverted("don’t", "don't") // the curly apostrophe is the same word
        assertTrue(u.isReverted("don't", "don’t"))
    }

    @Test fun theMemoryIsCappedAndForgetsTheOldest() {
        val u = dict(UserDictionary.Config(maxReverted = 5))
        for (i in 0 until 8) {
            day++
            u.rememberReverted("teh" + "abcdefgh"[i], "the")
        }
        assertEquals(5, u.revertedCount)
        assertFalse(u.isReverted("tehb", "the") && u.isReverted("teha", "the"))
        assertTrue(u.isReverted("tehh", "the"))
        assertFalse(u.isReverted("teha", "the"))
    }

    @Test fun anOldUndoIsForgotten() {
        val u = dict()
        u.rememberReverted("teh", "the")
        day += 400
        u.maintain()
        assertFalse(u.isReverted("teh", "the"))
    }

    @Test fun itSurvivesSavingAndLoadingAndIsClearedWithTheLearnedData() {
        val u = dict()
        u.rememberReverted("teh", "the")
        repeat(2) { u.learnTypedWord("sasha", false) }
        val back = UserDictionary.deserialize(u.serialize(), clock = { day })
        assertTrue(back.isReverted("teh", "the"))
        assertEquals(listOf("sasha"), back.learnedWords())
        back.clear()
        assertFalse(back.isReverted("teh", "the"))
        assertEquals(0, back.revertedCount)
    }

    @Test fun anOlderFileWithoutTheseLinesStillLoads() {
        val u = dict()
        repeat(2) { u.learnTypedWord("sasha", false) }
        val text = String(u.serialize(), Charsets.UTF_8)
        assertFalse(text.lines().any { it.startsWith("R\t") })
        assertEquals(0, UserDictionary.deserialize(text.toByteArray(), clock = { day }).revertedCount)
    }

    @Test fun damagedAndHostileLinesAreIgnored() {
        val data = ("KAON-USERDICT 1\nR\tteh\n" + "R\tteh\tthe\tnot-a-number\n" + "R\t\t\t5\nR\t1234\tthe\t5\nR\tteh\tthe\t" + day + "\n").toByteArray()
        val u = UserDictionary.deserialize(data, clock = { day })
        assertEquals(1, u.revertedCount)
        assertTrue(u.isReverted("teh", "the"))
    }

    @Test fun forgettingAWordAlsoForgetsUndoneCorrectionsOfIt() {
        val u = dict()
        repeat(2) { u.learnTypedWord("sasha", false) }
        u.rememberReverted("sasha", "sasha's")
        u.forget("sasha")
        assertEquals(0, u.revertedCount)
    }

    // ---- session boost ----

    @Test fun aWordTypedJustNowIsBoostedAndTheBoostFades() {
        var t = 0L
        val s = SessionBoost(clock = { t })
        assertEquals(0f, s.boostFor("zanzibar"))
        s.use("zanzibar")
        val one = s.boostFor("zanzibar")
        assertTrue(one > 0.3f && one < 0.6f, "$one")
        s.use("zanzibar")
        val two = s.boostFor("zanzibar")
        assertTrue(two > one && two <= 0.9f + 1e-4f)
        s.use("zanzibar")
        assertEquals(0.9f, s.boostFor("zanzibar"), 1e-4f, "capped")
        t += 15 * 60_000L
        val later = s.boostFor("zanzibar")
        assertTrue(later < 0.9f && later > 0.3f, "$later") // one half-life later: the weight halved
        t += 6 * 60 * 60_000L
        assertEquals(0f, s.boostFor("zanzibar"), "gone after hours")
    }

    @Test fun theBoostIsNotRecordedWhereLearningIsOff() {
        val s = SessionBoost()
        s.recording = false
        s.use("zanzibar")
        assertEquals(0, s.size)
        assertEquals(0f, s.boostFor("zanzibar"))
    }

    @Test fun theListIsCappedAndClearable() {
        var t = 0L
        val s = SessionBoost(clock = { t }, maxWords = 10)
        for (i in 0 until 30) {
            t += 1000
            s.use("word" + ('a' + i % 26) + ('a' + i / 26))
        }
        assertEquals(10, s.size)
        assertEquals(0f, s.boostFor("wordaa"), "the oldest went first")
        s.clear()
        assertEquals(0, s.size)
    }

    @Test fun aRareWordTypedBeforeIsSuggestedFirst() {
        var t = 0L
        val s = SessionBoost(clock = { t })
        val plain = TestDicts.engine("en")
        val boosted = PredictionEngine(listOf(TestDicts.load("en")), null, TestDicts.qwerty, PredictionConfig(), s)
        // two words that compete for the same prefix: find a pair where the rarer one is not first
        val prefix = "sca"
        val base = plain.predict(prefix, null, 8).suggestions.map { it.text }
        val rare = base.last()
        assertTrue(base.first() != rare, "$base")
        s.use(rare.lowercase())
        s.use(rare.lowercase())
        s.use(rare.lowercase())
        val after = boosted.predict(prefix, null, 8).suggestions.map { it.text }
        assertTrue(after.indexOf(rare) < base.indexOf(rare), "$base -> $after")
    }

    @Test fun anUnknownWordIsNeverOfferedBecauseOfTheBoost() {
        val s = SessionBoost()
        repeat(5) { s.use("zorblaxx") }
        val e = PredictionEngine(listOf(TestDicts.load("en")), null, TestDicts.qwerty, PredictionConfig(), s)
        assertTrue(e.predict("zorbl", null, 8).suggestions.none { it.text == "zorblaxx" })
    }

    @Test fun theBoostDoesNotChangeWhatIsAutoCorrectedForOrdinaryWords() {
        val s = SessionBoost()
        repeat(3) { s.use("the") }
        val e = PredictionEngine(listOf(TestDicts.load("en")), null, TestDicts.qwerty, PredictionConfig(), s)
        assertEquals("the", e.predict("teh", null, 3).autoCorrect?.text)
        assertNull(e.predict("hello", null, 3).autoCorrect)
    }

    // ---- listing and forgetting undone corrections ----

    @Test fun undoneCorrectionsCanBeListedAndForgottenOneByOneOrByWord() {
        val u = dict()
        u.rememberReverted("cant", "can't")
        u.rememberReverted("teh", "the")
        u.rememberReverted("teh", "tech")
        assertEquals(listOf("cant" to "can't", "teh" to "tech", "teh" to "the"), u.revertedPairs())
        assertTrue(u.forgetRevertedPair("teh", "tech"))
        assertFalse(u.forgetRevertedPair("teh", "tech"))
        assertTrue(u.isReverted("teh", "the"))
        // by typed word: every correction undone for it, and nothing else (the word's own weight is not touched)
        u.learnPick("cant", true)
        assertTrue(u.forgetRevertedFor("cant"))
        assertFalse(u.isReverted("cant", "can't"))
        assertFalse(u.forgetRevertedFor("cant"))
        assertTrue(u.isReverted("teh", "the"))
        assertTrue(u.boostFor("cant") > 0f, "the word's own use stays")
    }

    @Test fun clearingAlsoDropsUndoneCorrectionsOfDictionaryWords() {
        val u = dict()
        u.rememberReverted("cant", "can't")
        u.clear()
        assertEquals(0, u.revertedCount)
        assertEquals(emptyList(), u.revertedPairs())
    }

    @Test fun theRecentWordBoostCanForgetOneWord() {
        val s = SessionBoost()
        repeat(3) { s.use("scarf") }
        assertTrue(s.boostFor("scarf") > 0f)
        s.forget("scarf")
        assertEquals(0f, s.boostFor("scarf"))
    }
}
