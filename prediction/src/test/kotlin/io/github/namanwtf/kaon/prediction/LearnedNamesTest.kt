package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Learn names and places": the capital of a sentence start is not a vote for a word's case, and the user's names come after
 * the words names follow in the user's typing. Without the new arguments everything is as in 0.1.8.
 */
class LearnedNamesTest {
    private var day = 20000L
    private fun dict() = UserDictionary(true) { day }

    @Test fun aWordTypedMostlyAtTheStartOfASentenceIsKeptInLowerCase() {
        // 0.1.8: every capital counts, so a word that usually starts a sentence becomes "Arre"
        val old = dict()
        repeat(3) { old.learnTypedWord("Arre", knownInDictionary = false) }
        old.learnTypedWord("arre", knownInDictionary = false)
        assertEquals(listOf("Arre"), old.learnedWords())

        val u = dict()
        repeat(3) { u.learnTypedWord("Arre", knownInDictionary = false, atSentenceStart = true) }
        assertEquals(listOf("arre"), u.learnedWords(), "seen only where the keyboard capitalises: lower case")
        u.learnTypedWord("arre", knownInDictionary = false)
        assertEquals(listOf("arre"), u.learnedWords())
    }

    @Test fun aNameTypedInTheMiddleOfASentenceKeepsItsCapital() {
        val u = dict()
        u.learnTypedWord("Naman", knownInDictionary = false, atSentenceStart = true)
        u.learnTypedWord("Naman", knownInDictionary = false)
        assertEquals(listOf("Naman"), u.learnedWords(), "the sighting in the middle of a sentence tells the case")
        repeat(5) { u.learnTypedWord("Naman", knownInDictionary = false, atSentenceStart = true) }
        assertEquals(listOf("Naman"), u.learnedWords(), "sentence starts do not outvote it")

        // the earlier sighting decides when the word is learned at a sentence start
        val v = dict()
        v.learnTypedWord("Riya", knownInDictionary = false)
        v.learnTypedWord("Riya", knownInDictionary = false, atSentenceStart = true)
        assertEquals(listOf("Riya"), v.learnedWords())
        val w = dict()
        w.learnTypedWord("yaar", knownInDictionary = false)
        w.learnTypedWord("Yaar", knownInDictionary = false, atSentenceStart = true)
        assertEquals(listOf("yaar"), w.learnedWords())
    }

    @Test fun aWordTypedInCapitalsOnPurposeAtASentenceStartStillCounts() {
        val u = dict()
        repeat(2) { u.learnTypedWord("NASA", knownInDictionary = false, atSentenceStart = true) }
        assertEquals(listOf("NASA"), u.learnedWords())
        val v = dict()
        repeat(2) { v.learnTypedWord("iPhone", knownInDictionary = false, atSentenceStart = true) }
        assertEquals(listOf("iPhone"), v.learnedWords())
    }

    @Test fun picksAtASentenceStartDoNotMakeANameEither() {
        val u = dict()
        u.learnPick("Arre", inDictionary = false, atSentenceStart = true)
        assertEquals(listOf("arre"), u.learnedWords())
        val old = dict()
        old.learnPick("Arre", inDictionary = false)
        assertEquals(listOf("Arre"), old.learnedWords())
    }

    private fun names(u: UserDictionary) {
        for (n in listOf("Naman", "Naman", "Naman", "Naman", "Riya", "Riya", "Riya", "Kabir", "Kabir")) u.learnTypedWord(n, knownInDictionary = false)
    }

    @Test fun namesComeAfterTheWordsNamesFollow() {
        val u = dict()
        names(u)
        assertEquals(emptyList(), u.namesAfter("hi", 2), "nothing learned yet")
        u.learnNameAfter("hi", "Naman")
        assertEquals(emptyList(), u.namesAfter("hi", 2), "once is not enough")
        u.learnNameAfter("hi", "Riya")
        val after = u.namesAfter("hi", 2)
        assertEquals(listOf("Naman", "Riya"), after.map { it.first }, "the strongest names first")
        assertEquals(2.0, u.namesAfter("hi", 3).sumOf { it.second.toDouble() }, 1e-3, "the expected counts of all names add up to the count")
        assertEquals(emptyList(), u.namesAfter("the", 2), "only after words names followed")
        // what is not a name does not count: a word in lower case, a word not learned, a word typed in lower case
        u.learnTypedWord("yaar", knownInDictionary = false)
        u.learnTypedWord("yaar", knownInDictionary = false)
        u.learnNameAfter("so", "yaar")
        u.learnNameAfter("so", "Yaar")
        u.learnNameAfter("so", "London")
        u.learnNameAfter("so", "naman")
        assertEquals(emptyList(), u.namesAfter("so", 2))
    }

    @Test fun nothingIsLearnedInIncognitoAndForgetAndClearRemoveIt() {
        val u = dict()
        names(u)
        u.learningEnabled = false
        repeat(3) { u.learnNameAfter("hi", "Naman") }
        u.learningEnabled = true
        assertEquals(emptyList(), u.namesAfter("hi", 2))
        repeat(2) { u.learnNameAfter("hi", "Naman") }
        assertTrue(u.namesAfter("hi", 2).isNotEmpty())
        u.forget("hi")
        assertEquals(emptyList(), u.namesAfter("hi", 2), "forgetting the word forgets that names follow it")
        repeat(2) { u.learnNameAfter("hi", "Naman") }
        u.forget("naman")
        assertEquals(listOf("Kabir", "Riya"), u.namesAfter("hi", 2).map { it.first }.sorted(), "a forgotten name is not offered")
        u.clear()
        assertEquals(emptyList(), u.namesAfter("hi", 2))
    }

    @Test fun theWordsNamesFollowAreSavedDecayAndAreCapped() {
        val u = dict()
        names(u)
        repeat(3) { u.learnNameAfter("with", "Riya") }
        val back = UserDictionary.deserialize(u.serialize()) { day }
        assertEquals(u.namesAfter("with", 3), back.namesAfter("with", 3))
        // an older version's file has no such lines; a damaged line is skipped
        val damaged = String(u.serialize()).replace(Regex("N\twith\t[^\n]*"), "N\twith\tnot-a-number\t1")
        assertEquals(emptyList(), UserDictionary.deserialize(damaged.toByteArray()) { day }.namesAfter("with", 3))
        day += 400 // more than three half-lives: under the threshold again
        assertEquals(emptyList(), u.namesAfter("with", 3))
        // capped: hundreds of different words before names keep at most a few hundred entries
        val v = dict()
        names(v)
        for (i in 0 until 600) v.learnNameAfter("w" + "abcdefghij"[i % 10] + "x".repeat(i / 10 + 1), "Naman")
        assertTrue(String(v.serialize()).lines().count { it.startsWith("N\t") } <= 200)
    }

    @Test fun theEngineOffersNamesOnlyWhenAsked() {
        val u = dict()
        names(u)
        repeat(4) { u.learnNameAfter("with", "Naman") }
        val en = TestDicts.engine("en", user = u)
        val old = en.nextWords("with", 3).map { it.text }
        assertTrue(old.none { it in setOf("Naman", "Riya", "Kabir") }, "0.1.8: $old")
        val now = en.nextWords("with", 3, names = true).map { it.text }
        assertEquals("Naman", now.first(), "$now")
        assertTrue(now.size == 3 && now.count { it in setOf("Naman", "Riya", "Kabir") } <= 2, "a place is left for other words: $now")
        assertEquals(en.nextWords("the", 3).map { it.text }, en.nextWords("the", 3, names = true).map { it.text }, "elsewhere unchanged")
        assertEquals(en.nextWords(null, 3).map { it.text }, en.nextWords(null, 3, names = true).map { it.text }, "the sentence start unchanged")
    }
}
