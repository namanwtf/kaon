package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The user's own corrections in [UserDictionary] ("Learn from your corrections"): counted, kept, ranked, undone, stored. */
class UserCorrectionsTest {
    private var day = 20_000L
    private fun dict(config: UserDictionary.Config = UserDictionary.Config()) = UserDictionary(config = config, clock = { day })

    @Test
    fun aPairIsKeptTheSecondTimeAndSeenOnceStaysInMemoryOnly() {
        val u = dict()
        assertFalse(u.learnCorrection("teh", "the"))
        assertNull(u.correctionFor("teh"))
        assertFalse(String(u.serialize()).contains("teh"), "seen once: never written")
        assertTrue(u.learnCorrection("Teh", "The"), "any case")
        assertEquals("the", u.correctionFor("teh"))
        assertEquals("the", u.correctionFor("TEH"))
        assertEquals(listOf("teh" to "the"), u.correctionPairs())
    }

    @Test
    fun onlyWordsOfLettersAndApostrophes() {
        val u = dict()
        for ((a, b) in listOf("t3h" to "the", "teh" to "th3", "naman@gmial" to "naman@gmail", "a" to "an", "teh" to "teh", "'teh" to "the", "teh'" to "the", "re-do" to "redo")) {
            repeat(3) { u.learnCorrection(a, b) }
        }
        assertEquals(emptyList(), u.correctionPairs())
        repeat(2) { u.learnCorrection("dont", "don’t") }
        assertEquals(listOf("dont" to "don't"), u.correctionPairs(), "the curly apostrophe is the straight one")
    }

    @Test
    fun nothingIsLearnedWhileLearningIsOff() {
        val u = dict()
        u.learningEnabled = false
        repeat(3) { u.learnCorrection("teh", "the") }
        assertEquals(0, u.correctionCount)
    }

    @Test
    fun undoneTwiceAPairIsForgottenAndRememberedAsUndone() {
        val u = dict()
        repeat(2) { u.learnCorrection("teh", "the") }
        assertFalse(u.rejectCorrection("teh", "the"), "one undo keeps it")
        assertEquals("the", u.correctionFor("teh"))
        assertTrue(u.rejectCorrection("teh", "the"), "the second forgets it")
        assertNull(u.correctionFor("teh"))
        assertTrue(u.isReverted("teh", "the"))
        // fixed by hand again twice: the user's again
        repeat(2) { u.learnCorrection("teh", "the") }
        assertEquals("the", u.correctionFor("teh"))
        assertFalse(u.isReverted("teh", "the"))
    }

    @Test
    fun aFixBetweenTwoUndosStartsTheCountAgain() {
        val u = dict()
        repeat(2) { u.learnCorrection("teh", "the") }
        u.rejectCorrection("teh", "the")
        u.learnCorrection("teh", "the")
        assertFalse(u.rejectCorrection("teh", "the"))
        assertEquals("the", u.correctionFor("teh"))
    }

    @Test
    fun theStrongerPairWinsAndPairsDecayLikeLearnedWords() {
        val u = dict()
        repeat(2) { u.learnCorrection("form", "from") }
        repeat(4) { u.learnCorrection("form", "forum") }
        assertEquals("forum", u.correctionFor("form"))
        day += 2_000 // many half-lives without use
        u.serialize()
        assertEquals(0, u.correctionCount, "decayed below the floor: forgotten")
    }

    @Test
    fun atMostTheConfiguredNumberOfPairsTheWeakestAndOldestGo() {
        val u = dict(UserDictionary.Config(maxCorrections = 3))
        val words = listOf("aa", "bb", "cc", "dd", "ee")
        for ((i, w) in words.withIndex()) {
            day += 1
            repeat(2 + (if (w == "aa") 3 else 0)) { u.learnCorrection(w + "x", w + "y") }
            assertTrue(u.correctionCount <= 3, "after $i")
        }
        assertEquals("aay", u.correctionFor("aax"), "the most used stays")
        assertEquals("eey", u.correctionFor("eex"), "the newest stays")
        assertNull(u.correctionFor("bbx"), "the weakest oldest goes")
    }

    @Test
    fun forgettingAPairAWordOrEverything() {
        val u = dict()
        repeat(2) { u.learnCorrection("teh", "the") }
        repeat(2) { u.learnCorrection("adn", "and") }
        repeat(2) { u.learnCorrection("nad", "and") }
        assertTrue(u.forgetCorrection("teh", "the"))
        assertNull(u.correctionFor("teh"))
        assertTrue(u.forgetCorrectionsTo("and"), "holding the corrected word")
        assertEquals(0, u.correctionCount)
        repeat(2) { u.learnCorrection("teh", "the") }
        u.clear()
        assertEquals(0, u.correctionCount)
    }

    @Test
    fun thePairsAreWrittenAsTheirOwnLineTypeAndReadBack() {
        val u = dict()
        repeat(2) { u.learnCorrection("teh", "the") }
        repeat(3) { u.learnCorrection("becuase", "because") }
        u.rejectCorrection("becuase", "because")
        u.learnTypedWord("zorblax", false); u.learnTypedWord("zorblax", false)
        val bytes = u.serialize()
        val text = String(bytes)
        assertTrue(text.lines().any { it.startsWith("C\tteh\tthe\t") }, text)
        val v = UserDictionary.deserialize(bytes, clock = { day })
        assertEquals(u.correctionPairs(), v.correctionPairs())
        assertEquals("the", v.correctionFor("teh"))
        assertTrue(v.rejectCorrection("becuase", "because"), "the undo already counted is kept: the next one forgets it")
        assertEquals(listOf("zorblax"), v.learnedWords())
    }

    @Test
    fun aReaderThatDoesNotKnowALineTypeSkipsItAndKeepsTheRest() {
        // 0.1.10 reads a file line by line and acts only on the types it knows (W, B, R, N), as this reader does with "Q":
        // a file with C lines is read by it as if they were not there
        val text = "KAON-USERDICT 1\nW\tgood\tgood\t3.0\t$day\t0\t0\t3\nC\tteh\tthe\t2.000\t$day\t0\nQ\tteh\tthe\nW\tfine\tfine\t2.0\t$day\t0\t0\t2\n"
        val u = UserDictionary.deserialize(text.toByteArray(), clock = { day })
        assertEquals(listOf("fine", "good"), u.learnedWords())
        assertEquals("the", u.correctionFor("teh"))
    }

    @Test
    fun damagedOrHostileCorrectionLinesAreSkipped() {
        val text = "KAON-USERDICT 1\nC\tteh\nC\tt3h\tthe\t2\t$day\t0\nC\tteh\tteh\t2\t$day\t0\nC\tteh\tthe\tNaN\t$day\t0\nC\tTEH\tthe\t2\t$day\t0\nC\tadn\tand\t2\t$day\t9\n"
        val u = UserDictionary.deserialize(text.toByteArray(), clock = { day })
        assertEquals(listOf("adn" to "and"), u.correctionPairs())
        assertTrue(u.rejectCorrection("adn", "and"), "an out-of-range undo count is read as one short of forgetting")
    }

    @Test
    fun aSlipLearnedOnlyFromTypingIsUnlearnedButAWordUsedOnPurposeStays() {
        val u = dict()
        repeat(2) { u.learnTypedWord("Priay", false) }
        assertTrue(u.isLearnedWord("priay"))
        assertTrue(u.unlearnSlip("Priay"))
        assertFalse(u.isLearnedWord("priay"))
        repeat(UserDictionary.CONFIRMED_USES + 1) { u.learnTypedWord("kaon", false) }
        assertFalse(u.unlearnSlip("kaon"), "typed many times: the user means it")
        u.learnPick("zorblax", false)
        assertFalse(u.unlearnSlip("zorblax"), "picked: the user means it")
        u.learnTypedWord("teh", false)
        assertTrue(u.unlearnSlip("teh"), "a sighting not learned yet is dropped too")
    }
}
