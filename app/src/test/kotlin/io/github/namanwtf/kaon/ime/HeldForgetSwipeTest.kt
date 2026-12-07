package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import io.github.namanwtf.kaon.ime.swipe.SwipeWordSource
import io.github.namanwtf.kaon.vault.FakeSealer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A learned word forgotten by a long press on the strip while its language's sealed file is held (the Keystore failed when it
 * was read): the swipe lexicon hears of it at once (the swipe words' version changes and the word is no longer offered), and
 * the removal is recorded, so that merging the file in once it opens does not bring the word back.
 */
class HeldForgetSwipeTest {
    private val dir = PredictionTestSupport.tempDir()

    private val base = object : SwipeWordSource {
        override fun isAvailable(languageId: String) = languageId.startsWith("en_")
        override fun load(languageId: String) = listOf("the" to 250, "kind" to 170, "zone" to 120)
    }

    @Test
    fun aLongPressWhileHeldTellsTheSwipeWordsAndTheMergeKeepsTheWordGone() {
        // a saved file with two learned words
        val first = UserDictionaryStore(dir, ManualScheduler(), 30_000L, sealer = FakeSealer())
        first.dictionary("en").apply { learnPick("zorblax", false); learnPick("quibble", false) }
        first.changed("en")
        first.saveNow()

        // the next run: the Keystore fails while the file is read, so "en" is held
        val flaky = FakeSealer()
        val sch = ManualScheduler()
        val store = UserDictionaryStore(dir, sch, 30_000L, sealer = flaky)
        val epoch = KaonPrediction.LearnedEpoch()
        store.addClearListener(epoch) // as the keyboard's store has it
        flaky.ready = false
        flaky.unavailable = true
        val d = store.dictionary("en")
        flaky.unavailable = false
        assertEquals(setOf("en"), store.heldLanguages())
        assertEquals(emptyList(), d.learnedWords())

        // meanwhile the user types the word again: it is learned in memory, can be swiped, and shows on the strip
        d.learnPick("zorblax", false)
        store.changed("en")
        val words = KaonPrediction.learnedSwipeWords(store, base, enabled = { true }, epoch = epoch)
        assertTrue(words.load("en_qwerty").any { it.first == "zorblax" })
        val before = words.version("en_qwerty")
        val epochBefore = epoch.get()
        assertTrue(words.offers("en_qwerty", "zorblax"))

        // the long press on the strip, on the main thread
        val opens = flaky.opens
        val provider = PredictionTestSupport.provider(store)
        assertTrue(provider.forgetWord("zorblax", "en_qwerty"))
        assertEquals(opens, flaky.opens, "nothing read or opened on the main thread")
        assertEquals(epochBefore + 1, epoch.get(), "the swipe epoch moved")
        assertTrue(words.version("en_qwerty") != before, "the next swipe builds the lexicon again")
        assertFalse(words.offers("en_qwerty", "zorblax"), "and the word is not offered before that")
        assertFalse(d.isLearnedWord("zorblax"))

        // the held file is left alone; once the key is ready it is merged in, without the removed word
        store.saveNow()
        assertEquals(listOf("quibble", "zorblax"), UserDictionaryStore(dir, ManualScheduler(), 30_000L, sealer = FakeSealer()).dictionary("en").learnedWords())
        flaky.ready = true
        store.retryHeld()
        sch.runAll()
        assertEquals(emptySet(), store.heldLanguages())
        assertEquals(listOf("quibble"), d.learnedWords(), "the removal was recorded: the merge does not bring it back")
        assertFalse(words.load("en_qwerty").any { it.first == "zorblax" })
        store.saveNow()
        assertEquals(listOf("quibble"), UserDictionaryStore(dir, ManualScheduler(), 30_000L, sealer = FakeSealer()).dictionary("en").learnedWords())
    }
}
