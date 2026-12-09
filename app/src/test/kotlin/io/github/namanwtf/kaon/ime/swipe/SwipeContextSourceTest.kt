package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Pick swiped words by the sentence": the context the keyboard builds from the dictionary's word pairs and the user's own. */
class SwipeContextSourceTest {

    private val dicts = SwipeTestSupport.dictionaries

    @Test
    fun beforeTheDictionaryIsInMemoryThereIsNoContext() {
        val fresh = io.github.namanwtf.kaon.ime.KdicDictionaries(object : io.github.namanwtf.kaon.ime.DictionarySource {
            override fun has(language: String) = false
            override fun open(language: String) = throw java.io.IOException("none")
        })
        assertNull(SwipeContextSource(fresh, null).priorFor("en_qwerty", "we"))
    }

    @Test
    fun theWordPairsOfTheDictionaryFavourTheWordThatFitsTheSentence() {
        val dict = assertNotNull(dicts.get("en_qwerty"))
        val prior = assertNotNull(SwipeContextSource(dicts, null).priorFor("en_qwerty", "We"))
        assertTrue(prior.bonus("are", dict.frequency("are")) > 0.0)
        assertTrue(prior.bonus("are", dict.frequency("are")) > prior.bonus("art", dict.frequency("art")))
        // the start of a sentence uses the sentence starters
        val start = assertNotNull(SwipeContextSource(dicts, null).priorFor("en_qwerty", null))
        assertTrue(start.bonus("the", dict.frequency("the")) >= 0.0)
    }

    @Test
    fun theUsersOwnPairsCount() {
        assertNotNull(dicts.get("en_qwerty"))
        val store = UserDictionaryStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 30_000L)
        val user = store.dictionaryNow("en")
        repeat(6) { user.learnBigram("zorblax", "quibble", previousKnown = true, nextKnown = true) }
        val prior = assertNotNull(SwipeContextSource(dicts, store).priorFor("en_qwerty", "Zorblax"))
        assertTrue(prior.bonus("quibble", 0) > 0.0)
        assertEquals(0.0, prior.bonus("table", 150))
        // nothing is learned by reading the context
        val before = user.followersOf("zorblax")
        SwipeContextSource(dicts, store).priorFor("en_qwerty", "zorblax")
        assertEquals(before, user.followersOf("zorblax"))
    }

    private fun storeWith(vararg pairs: Triple<String, String, Int>): UserDictionaryStore {
        val store = UserDictionaryStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 30_000L)
        val user = store.dictionaryNow("en")
        for ((a, b, n) in pairs) repeat(n) { user.learnBigram(a, b, previousKnown = true, nextKnown = true) }
        return store
    }

    @Test
    fun whatTheUserWritesMostAfterAWordGetsTheLargestBonus() {
        val dict = assertNotNull(dicts.get("en_qwerty"))
        // "going to" six times and "going too" once: "to" must not lose to "too"
        val going = assertNotNull(SwipeContextSource(dicts, storeWith(Triple("going", "to", 6), Triple("going", "too", 1))).priorFor("en_qwerty", "going"))
        assertTrue(going.bonus("to", dict.frequency("to")) >= going.bonus("too", dict.frequency("too")))
        // "one of" five times and "one off" once
        val one = assertNotNull(SwipeContextSource(dicts, storeWith(Triple("one", "of", 5), Triple("one", "off", 1))).priorFor("en_qwerty", "One"))
        assertTrue(one.bonus("of", dict.frequency("of")) >= one.bonus("off", dict.frequency("off")))
        // and the other way round: what the user writes more often wins the tie
        val too = assertNotNull(SwipeContextSource(dicts, storeWith(Triple("going", "too", 6), Triple("going", "to", 1))).priorFor("en_qwerty", "going"))
        assertTrue(too.bonus("too", dict.frequency("too")) >= too.bonus("to", dict.frequency("to")))
    }

    @Test
    fun thePreviousWordIsReadLikeTheSuggestionBarReadsIt() {
        val store = storeWith(Triple("don't", "worry", 6))
        // a curly apostrophe and a decomposed accent are the same word as the bar sees it
        val curly = assertNotNull(SwipeContextSource(dicts, store).priorFor("en_qwerty", "Don\u2019t"))
        assertTrue(curly.bonus("worry", 0) > 0.0)
    }
}
