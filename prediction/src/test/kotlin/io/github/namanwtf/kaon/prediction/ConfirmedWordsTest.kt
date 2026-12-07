package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Learned words the user clearly means ([UserDictionary.isConfirmedWord]) and the version of the learned words. */
class ConfirmedWordsTest {
    private val keys = neighbours(
        "qwertyuiopasdfghjklzxcvbnm".toList(),
        "qwertyuiop".mapIndexed { i, _ -> KeyCentre(i * 10f + 5f, 5f) } +
            "asdfghjkl".mapIndexed { i, _ -> KeyCentre(i * 10f + 10f, 15f) } +
            "zxcvbnm".mapIndexed { i, _ -> KeyCentre(i * 10f + 20f, 25f) },
    )
    private val dictionary = setOf("the", "hello", "world", "test")

    private fun confirmed(u: UserDictionary, w: String) = u.isConfirmedWord(w, keys) { it in dictionary }

    @Test
    fun aSlipIsOneNeighbouringKeyOrOneSwapFromADictionaryWord() {
        val inDict: (String) -> Boolean = { it in dictionary }
        assertTrue(UserDictionary.oneSlipFrom("thw", keys, inDict), "w is next to e")
        assertTrue(UserDictionary.oneSlipFrom("hrllo", keys, inDict))
        assertTrue(UserDictionary.oneSlipFrom("teh", keys, inDict), "two letters swapped")
        assertFalse(UserDictionary.oneSlipFrom("thp", keys, inDict), "p is far from e")
        assertFalse(UserDictionary.oneSlipFrom("naman", keys, inDict))
        assertFalse(UserDictionary.oneSlipFrom("the", keys) { false })
    }

    @Test
    fun typedTwiceIsLearnedButNotConfirmed() {
        val u = UserDictionary(true) { 20000L }
        repeat(2) { u.learnTypedWord("Naman", knownInDictionary = false) }
        assertTrue(u.isLearnedWord("naman"))
        assertFalse(confirmed(u, "Naman"))
        repeat(UserDictionary.CONFIRMED_USES) { u.learnTypedWord("Naman", knownInDictionary = false) }
        assertTrue(confirmed(u, "Naman"))
        u.learnPick("Riya", inDictionary = false)
        assertTrue(confirmed(u, "riya"))
        repeat(2) { u.learnTypedWord("Kabir", knownInDictionary = false) }
        u.confirm("Kabir")
        assertTrue(confirmed(u, "kabir"))
        // a slip is never confirmed, picked or not
        repeat(30) { u.learnTypedWord("thw", knownInDictionary = false) }
        u.learnPick("thw", inDictionary = false)
        assertFalse(confirmed(u, "thw"))
        // a dictionary word is not a learned word
        u.learnPick("hello", inDictionary = true)
        assertFalse(confirmed(u, "hello"))
    }

    @Test
    fun aWordChosenOnEitherSideOfAMergeStaysChosen() {
        // the file, read late (sealed, Keystore slow): Kabir typed often but never chosen, Riya chosen once
        val file = UserDictionary(true) { 20000L }
        repeat(6) { file.learnTypedWord("Kabir", knownInDictionary = false) }
        file.learnPick("Riya", inDictionary = false)
        // meanwhile, in memory: Kabir swiped once (chosen, a smaller weight), Riya typed twice (not chosen, a larger weight)
        val now = UserDictionary(true) { 20000L }
        repeat(2) { now.learnTypedWord("Kabir", knownInDictionary = false) }
        now.confirm("Kabir")
        repeat(5) { now.learnTypedWord("Riya", knownInDictionary = false) }
        assertTrue(confirmed(now, "kabir"))
        assertFalse(confirmed(now, "riya"))
        now.load(file.serialize(), merge = true)
        assertTrue(confirmed(now, "kabir"), "chosen in memory, the file's larger weight won")
        assertTrue(confirmed(now, "riya"), "chosen in the file, the memory's larger weight won")
    }

    @Test
    fun theVersionChangesWhenTheLearnedWordsDoNotWhenOneIsUsed() {
        val u = UserDictionary(true) { 20000L }
        val v0 = u.wordsVersion
        u.learnTypedWord("Naman", knownInDictionary = false)
        assertEquals(v0, u.wordsVersion, "seen once: not learned yet")
        u.learnTypedWord("Naman", knownInDictionary = false)
        val v1 = u.wordsVersion
        assertTrue(v1 != v0, "learned")
        repeat(5) { u.learnTypedWord("Naman", knownInDictionary = false) }
        u.learnPick("hello", inDictionary = true)
        assertEquals(v1, u.wordsVersion, "using a word, or picking a dictionary word, changes no list of learned words")
        u.learnPick("Riya", inDictionary = false)
        val v2 = u.wordsVersion
        assertTrue(v2 != v1)
        u.forget("riya")
        assertTrue(u.wordsVersion != v2)
        val v3 = u.wordsVersion
        u.clear()
        assertTrue(u.wordsVersion != v3)
        // never the same twice, even for another dictionary read again
        val again = UserDictionary.deserialize(u.serialize()) { 20000L }
        assertTrue(again.wordsVersion > u.wordsVersion)
    }
}
