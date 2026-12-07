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
