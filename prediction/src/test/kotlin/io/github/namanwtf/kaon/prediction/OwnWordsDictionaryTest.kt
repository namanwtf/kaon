package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The user's own words in the learned-words dictionary: known, offered, swiped, and kept apart from what was learned. */
class OwnWordsDictionaryTest {
    private var day = 20000L
    private fun dict() = UserDictionary(true, UserDictionary.Config()) { day }

    @Test fun anOwnWordIsKnownAtOnceInTheSpellingGiven() {
        val u = dict()
        u.setOwnWords(listOf("Zorblax", " kaonish ", "two words", "a@b"))
        assertTrue(u.isOwnWord("zorblax"))
        assertTrue(u.isLearnedWord("ZORBLAX"), "known: never corrected away")
        assertEquals("Zorblax", u.learnedForm("zorblax"))
        assertTrue(u.isOwnWord("Kaonish"))
        assertFalse(u.isOwnWord("two words"), "not a plain word: skipped")
        assertFalse(u.isOwnWord("a@b"))
    }

    @Test fun anOwnWordIsOfferedAsACompletionAndSwiped() {
        val u = dict()
        u.setOwnWords(listOf("Zorblax"))
        val c = u.completions("zorb").single()
        assertEquals("Zorblax", c.form)
        assertEquals(UserDictionary.OWN_ZIPF, c.zipf)
        assertTrue(u.learnedWordFrequencies().any { it.form == "Zorblax" })
    }

    @Test fun aWordBothLearnedAndOwnIsListedOnceAtTheHigherWeight() {
        val u = dict()
        repeat(2) { u.learnTypedWord("zorblax", knownInDictionary = false) }
        u.setOwnWords(listOf("Zorblax"))
        val all = u.learnedWordFrequencies().filter { it.word == "zorblax" }
        assertEquals(1, all.size)
        assertEquals("Zorblax", all[0].form)
        assertTrue(all[0].zipf >= UserDictionary.OWN_ZIPF)
    }

    @Test fun ownWordsAreNeverSavedListedClearedOrForgottenHere() {
        val u = dict()
        u.setOwnWords(listOf("Zorblax"))
        assertEquals(emptyList(), u.learnedWords(), "not a learned word: the own words have their own list")
        assertFalse(String(u.serialize(), Charsets.UTF_8).contains("orblax"), "never written into the learned words' file")
        assertFalse(u.forget("zorblax"), "removed only where it was added")
        assertTrue(u.isOwnWord("zorblax"))
        u.clear()
        assertTrue(u.isOwnWord("zorblax"), "deleting what was learned leaves the user's own words")
        day += 2000 // they never fade
        assertTrue(u.isOwnWord("zorblax"))
        u.setOwnWords(emptyList())
        assertFalse(u.isLearnedWord("zorblax"))
    }

    @Test fun aNewListChangesTheVersionSoCachesAreRebuilt() {
        val u = dict()
        val before = u.wordsVersion
        u.setOwnWords(listOf("Zorblax"))
        val after = u.wordsVersion
        assertTrue(after != before)
        u.setOwnWords(listOf("Zorblax"))
        assertEquals(after, u.wordsVersion, "the same list: nothing to rebuild")
    }
}
