package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.LearnedNamesReplay
import io.github.namanwtf.kaon.prediction.UserDictionary
import io.github.namanwtf.kaon.prediction.UserWord
import io.github.namanwtf.kaon.swipe.SwipeEngine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Learned words reach swipe typing ("Learn names and places"); off, the swipe words are the dictionary's alone. */
class LearnedSwipeWordSourceTest {
    private val base = object : SwipeWordSource {
        override fun isAvailable(languageId: String) = languageId.startsWith("en_")
        override fun load(languageId: String) = listOf("the" to 250, "Paris" to 180, "kind" to 170, "zone" to 120)
    }

    @Test
    fun learnedWordsAreAddedInFrequencyOrderAndDictionaryWordsKeepTheirEntry() {
        val learned = listOf(UserWord("naman", "Naman", 5.2f, false), UserWord("paris", "paris", 4f, false), UserWord("x", "x", 3.4f, false))
        val src = LearnedSwipeWordSource(base, enabled = { true }) { learned }
        assertEquals(listOf("the" to 250, "Paris" to 180, "kind" to 170, "Naman" to 166, "zone" to 120), src.load("en_qwerty"))
        assertTrue(src.isAvailable("en_qwerty"))
        assertEquals(1, LearnedSwipeWordSource.frequencyOf(0f))
        assertEquals(255, LearnedSwipeWordSource.frequencyOf(9f))
    }

    @Test
    fun offTheWordsAreExactlyTheDictionarys() {
        var asked = 0
        val words = base.load("en_qwerty")
        val src = LearnedSwipeWordSource(object : SwipeWordSource by base {
            override fun load(languageId: String) = words
        }, enabled = { false }) { asked++; listOf(UserWord("naman", "Naman", 5f, false)) }
        assertSame(words, src.load("en_qwerty"))
        assertEquals(0, asked, "the learned words are not even read")
    }

    @Test
    fun forgettingOrClearingChangesTheVersionSoTheLexiconIsBuiltAgain() {
        var on = true
        var epoch = 0L
        val src = LearnedSwipeWordSource(base, enabled = { on }, epoch = { epoch }) { emptyList() }
        val first = src.version("en_qwerty")
        epoch++ // a name was forgotten, or everything learned was cleared
        val forgotten = src.version("en_qwerty")
        assertTrue(forgotten != first)
        on = false // the setting was switched off
        val off = src.version("en_qwerty")
        assertTrue(off != forgotten && off != first)
        on = true
        assertEquals(forgotten, src.version("en_qwerty"))
    }

    @Test
    fun theDictionarysOwnVersionCountsWhileTheSettingIsOn() {
        var baseVersion = 1L
        val versioned = object : SwipeWordSource by base {
            override fun version(languageId: String) = baseVersion
        }
        val src = LearnedSwipeWordSource(versioned, enabled = { true }, epoch = { 7L }) { emptyList() }
        val first = src.version("en_qwerty")
        baseVersion = 2 // the dictionary was updated
        assertTrue(src.version("en_qwerty") != first)
    }

    @Test
    fun aWordLearnedNowChangesTheVersionAUseOfOneDoesNot() {
        val user = UserDictionary(true) { 20000L }
        val src = LearnedSwipeWordSource(base, enabled = { true }, epoch = { user.wordsVersion }) { user.learnedWordFrequencies() }
        val v0 = src.version("en_qwerty")
        user.learnTypedWord("Koramangala", knownInDictionary = false)
        assertEquals(v0, src.version("en_qwerty"), "seen once")
        user.learnTypedWord("Koramangala", knownInDictionary = false)
        val v1 = src.version("en_qwerty")
        assertTrue(v1 != v0, "learned: the next swipe reads the words again")
        assertTrue(src.load("en_qwerty").any { it.first == "Koramangala" })
        repeat(20) { user.learnTypedWord("Koramangala", knownInDictionary = false) }
        assertEquals(v1, src.version("en_qwerty"), "typing it again builds nothing")

        // what a rebuild costs, on the swipe thread (never on a touch): the whole English list plus the learned words
        val geo = SwipeTestSupport.geometry().first
        val letters = geo.letters.joinToString("").lowercase().toCharArray()
        val dictionary = object : SwipeWordSource {
            override fun isAvailable(languageId: String) = true
            override fun load(languageId: String) = KdicSwipeWordSource.words(SwipeTestSupport.englishDictionary)
        }
        val learned = LearnedSwipeWordSource(dictionary, enabled = { true }, epoch = { user.wordsVersion }) { user.learnedWordFrequencies() }
        repeat(2) { io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder.build(letters, learned.load("en_qwerty")) } // warm up
        val t0 = System.nanoTime()
        val words = learned.load("en_qwerty")
        io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder.build(letters, words)
        println("== swipe: the lexicon is built again in %d ms (%d words), in the background after a word is learned".format((System.nanoTime() - t0) / 1_000_000, words.size))

        // what the user feels: the swipe right after a word is learned, on the whole English list, against a swipe without it
        var latch = CountDownLatch(1)
        val ctl = SwipeTypingController(
            words = learned, guard = OpenNeuralGuard, deliver = { it.run() },
            engineFactory = { SwipeEngine.geometricOnly() }, executorFactory = { SwipeTypingController.singleThread() },
        ).also { controllers += it }
        ctl.output = SwipeTypingController.Output { latch.countDown() }
        ctl.allowed = true
        ctl.languageId = "en_qwerty"
        ctl.onLetterKeys(geo)
        fun timedSwipe(w: String): Long {
            latch = CountDownLatch(1)
            val pts = SwipeTestSupport.trace(geo, w)
            val t = System.nanoTime()
            ctl.onStrokeStart(pts[0].first, pts[0].second, pts[0].third)
            for (p in pts.subList(1, pts.size - 1)) ctl.onStrokePoint(p.first, p.second, p.third)
            val last = pts.last()
            assertTrue(ctl.onStrokeEnd(last.first, last.second, last.third, false))
            assertTrue(latch.await(20, TimeUnit.SECONDS))
            return (System.nanoTime() - t) / 1_000_000
        }
        repeat(5) { timedSwipe("people") } // warm up
        val plain = (0 until 5).map { timedSwipe("people") }.sorted()[2]
        val afterLearning = (0 until 5).map {
            repeat(2) { _ -> user.learnTypedWord("Vellore$it".filter(Char::isLetter) + "abcde"[it], knownInDictionary = false) }
            val ms = timedSwipe("people")
            Thread.sleep(600) // let the rebuild finish before the next word, as when typing
            ms
        }.sorted()[2]
        println("== swipe: a swipe takes %d ms (median), %d ms right after a word is learned".format(plain, afterLearning))
    }

    @Test
    fun aRemovedWordIsNotOfferedFromTheMomentItIsRemoved() {
        var learnedNow = true
        var on = true
        val src = LearnedSwipeWordSource(base, enabled = { on }, isLearned = { _, w -> learnedNow && w == "Naman" }) {
            listOf(UserWord("naman", "Naman", 5.2f, false))
        }
        assertTrue(src.offers("en_qwerty", "Naman"), "nothing handed out yet")
        src.load("en_qwerty")
        assertTrue(src.offers("en_qwerty", "Naman"))
        assertTrue(src.offers("en_qwerty", "Paris"), "a dictionary word is never filtered")
        learnedNow = false // forgotten, or everything cleared
        assertFalse(src.offers("en_qwerty", "Naman"))
        learnedNow = true
        on = false // the setting switched off
        assertFalse(src.offers("en_qwerty", "Naman"))
        assertTrue(src.offers("en_qwerty", "the"))
    }

    @Test
    fun aForgottenWordIsNeverSwipedEvenBeforeTheLexiconIsBuiltAgain() {
        var learnedNow = true
        var version = 0L
        val gate = CountDownLatch(1)
        var loads = 0
        val dictionary = object : SwipeWordSource {
            override fun isAvailable(languageId: String) = true
            override fun load(languageId: String): List<Pair<String, Int>> {
                if (loads++ > 0) gate.await(30, TimeUnit.SECONDS) // the second build takes long
                return SwipeTestSupport.englishWords
            }
        }
        val src = LearnedSwipeWordSource(dictionary, enabled = { true }, epoch = { version }, isLearned = { _, _ -> learnedNow }) {
            if (learnedNow) listOf(UserWord("koramangala", "Koramangala", 5.5f, false)) else emptyList()
        }
        var latch = CountDownLatch(1)
        var got: List<String>? = null
        val ctl = SwipeTypingController(
            words = src, guard = OpenNeuralGuard, deliver = { it.run() },
            engineFactory = { SwipeEngine.geometricOnly() }, executorFactory = { SwipeTypingController.singleThread() },
        ).also { controllers += it }
        ctl.output = SwipeTypingController.Output { w -> got = w; latch.countDown() }
        ctl.allowed = true
        ctl.languageId = "en_qwerty"
        ctl.onLetterKeys(geo)
        fun swipe(): List<String>? {
            latch = CountDownLatch(1)
            got = null
            val pts = SwipeTestSupport.trace(geo, "koramangala")
            ctl.onStrokeStart(pts[0].first, pts[0].second, pts[0].third)
            for (p in pts.subList(1, pts.size - 1)) ctl.onStrokePoint(p.first, p.second, p.third)
            val last = pts.last()
            assertTrue(ctl.onStrokeEnd(last.first, last.second, last.third, false))
            latch.await(20, TimeUnit.SECONDS)
            return got
        }
        try {
            assertEquals("Koramangala", swipe()?.firstOrNull(), "learned: swiped")
            learnedNow = false // the user removes it
            version++
            val after = swipe()
            assertNotNull(after, "the swipe did not wait for the lexicon to be built again")
            assertFalse(after.any { it.equals("Koramangala", ignoreCase = true) }, "never offered once removed: $after")
        } finally {
            gate.countDown()
        }
    }

    // ---- measured: the learned names of the names replay, swiped through their keys on the real English dictionary ----

    private val geo = SwipeTestSupport.geometry().first
    private val controllers = ArrayList<SwipeTypingController>()

    @AfterTest
    fun tearDown() = controllers.forEach { it.release() }

    private fun swipeAll(source: SwipeWordSource, words: List<String>): Int {
        var latch = CountDownLatch(1)
        var got: List<String>? = null
        val ctl = SwipeTypingController(
            words = source, guard = OpenNeuralGuard, deliver = { it.run() },
            engineFactory = { SwipeEngine.geometricOnly() }, executorFactory = { SwipeTypingController.singleThread() },
        ).also { controllers += it }
        ctl.output = SwipeTypingController.Output { w -> got = w; latch.countDown() }
        ctl.allowed = true
        ctl.languageId = "en_qwerty"
        ctl.onLetterKeys(geo)
        var hits = 0
        for (w in words) {
            latch = CountDownLatch(1)
            got = null
            val pts = SwipeTestSupport.trace(geo, w)
            ctl.onStrokeStart(pts[0].first, pts[0].second, pts[0].third)
            for (p in pts.subList(1, pts.size - 1)) ctl.onStrokePoint(p.first, p.second, p.third)
            val last = pts.last()
            if (!ctl.onStrokeEnd(last.first, last.second, last.third, false)) continue
            latch.await(20, TimeUnit.SECONDS)
            if (got.orEmpty().any { it.equals(w, ignoreCase = true) }) hits++
        }
        return hits
    }

    @Test
    fun learnedNamesCanBeSwiped() {
        val user = UserDictionary(true) { 20000L }
        val all = LearnedNamesReplay.sentences()
        for (s in all.subList(0, all.size * 6 / 10)) for (w in s) user.learnTypedWord(w, SwipeTestSupport.englishDictionary.contains(w.lowercase()))
        val names = LearnedNamesReplay.NAMES.filter { user.isLearnedWord(it) }.sorted()
        val dictionary = object : SwipeWordSource {
            override fun isAvailable(languageId: String) = true
            override fun load(languageId: String) = KdicSwipeWordSource.words(SwipeTestSupport.englishDictionary)
        }
        val before = swipeAll(dictionary, names)
        val after = swipeAll(LearnedSwipeWordSource(dictionary, enabled = { true }) { user.learnedWordFrequencies() }, names)
        val common = listOf("hello", "world", "people", "thanks", "tomorrow", "dinner", "traffic", "station")
        val commonBefore = swipeAll(dictionary, common)
        val commonAfter = swipeAll(LearnedSwipeWordSource(dictionary, enabled = { true }) { user.learnedWordFrequencies() }, common)
        println("== swipe: learned names among the three words %d/%d off (0.1.8), %d/%d on; common words %d/%d -> %d/%d".format(before, names.size, after, names.size, commonBefore, common.size, commonAfter, common.size))
        assertTrue(names.size >= 8, "the replay's names are learned: $names")
        assertTrue(after >= names.size - 1 && after > before, "names swiped: $before -> $after of ${names.size}")
        assertTrue(commonAfter >= commonBefore, "common words are not pushed out")
    }
}
