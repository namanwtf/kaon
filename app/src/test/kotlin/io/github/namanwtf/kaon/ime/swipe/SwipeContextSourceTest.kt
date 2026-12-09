package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import kotlin.test.Test
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import kotlin.test.assertEquals
import kotlin.test.assertIs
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

    /**
     * The user's habits are never turned around: the word written more often after the previous one has the larger
     * probability, and never a smaller bonus. Both can be at the cap (every follower above about 2 % is): a tie, which leaves
     * the decoder's own order, is allowed; a reversal is not.
     */
    @Test
    fun whatTheUserWritesMoreOftenAfterAWordIsNeverPutBehind() {
        val dict = assertNotNull(dicts.get("en_qwerty"))
        fun check(store: UserDictionaryStore, previous: String, more: String, less: String) {
            val prior = assertIs<SwipeContextPrior>(SwipeContextSource(dicts, store).priorFor("en_qwerty", previous))
            assertTrue(prior.probability(more) > prior.probability(less), "$previous: P($more) > P($less)")
            assertTrue(prior.bonus(more, dict.frequency(more)) >= prior.bonus(less, dict.frequency(less)), "$previous: $less not ahead of $more")
        }
        // "going to" six times and "going too" once ("too" was put ahead by the first version of the context)
        check(storeWith(Triple("going", "to", 6), Triple("going", "too", 1)), "going", "to", "too")
        check(storeWith(Triple("one", "of", 5), Triple("one", "off", 1)), "One", "of", "off")
        // and the other way round
        check(storeWith(Triple("going", "too", 6), Triple("going", "to", 1)), "going", "too", "to")
    }

    @Test
    fun theUsersShareIsOverAllTheirUsesOfThePreviousWord() {
        // ten followers of "zorblax" used twice each and one used four times: its share is 4 / 24, not a share of the top 8
        val ten = listOf("apple", "bread", "chair", "dance", "eagle", "fable", "grape", "house", "igloo", "jelly")
        val pairs = ten.map { Triple("zorblax", it, 2) } + Triple("zorblax", "quibble", 4)
        val prior = assertIs<SwipeContextPrior>(SwipeContextSource(dicts, storeWith(*pairs.toTypedArray())).priorFor("en_qwerty", "zorblax"))
        assertEquals(4.0 / 24.0, prior.probability("quibble"), 1e-6)
    }

    @Test
    fun thePreviousWordIsReadLikeTheSuggestionBarReadsIt() {
        val store = storeWith(Triple("don't", "worry", 6))
        // a curly apostrophe and a decomposed accent are the same word as the bar sees it
        val curly = assertNotNull(SwipeContextSource(dicts, store).priorFor("en_qwerty", "Don\u2019t"))
        assertTrue(curly.bonus("worry", 0) > 0.0)
    }
}
