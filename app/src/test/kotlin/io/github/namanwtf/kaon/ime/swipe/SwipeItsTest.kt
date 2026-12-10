package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.HabitsKeyboard
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.swipe.SwipeEngine
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * "Pick its or it's by the sentence", through the real swipe path (a stroke through the key centres, [SwipeTypingController],
 * the layout's real dictionary, the real [InputLogic] and [io.github.namanwtf.kaon.ime.KdicSuggestionProvider]): 0.1.28 put a
 * swiped "its" in as "it's" after any word ("the dog changed it's"); now "its" after a word that takes a noun, with "it's" next
 * on the strip, and nothing else changes.
 */
class SwipeItsTest {

    private class Swiper(val layout: String) {
        val delivered = LinkedBlockingQueue<Runnable>()
        val geo: LetterKeyGeometry = SwipeTestSupport.geometry(layout).first
        val ctl = SwipeTypingController(
            words = KdicSwipeWordSource(dictionaries),
            guard = OpenNeuralGuard,
            deliver = { delivered.put(it) },
            engineFactory = { SwipeEngine.geometricOnly() },
        ).also {
            it.allowed = true
            it.languageId = layout
            it.onLetterKeys(geo)
        }
    }

    private val swipers = HashMap<String, Swiper>()

    @AfterTest
    fun tearDown() {
        for (s in swipers.values) s.ctl.release()
    }

    private class Rig(val k: HabitsKeyboard, val swiper: Swiper) {
        val text: String get() = k.text
        val bar: List<String> get() = k.bar.map { it.text }

        fun swipe(word: String, shifted: Boolean = false): Rig {
            val c = swiper.ctl
            c.output = SwipeTypingController.Output { k.logic.onSwipeWords(it) }
            val pts = SwipeTestSupport.trace(swiper.geo, word)
            val (x0, y0, t0) = pts.first()
            c.onStrokeStart(x0, y0, t0)
            for (p in pts.subList(1, pts.size - 1)) c.onStrokePoint(p.first, p.second, p.third)
            val last = pts.last()
            assertTrue(c.onStrokeEnd(last.first, last.second, last.third, shifted), "the stroke of \"$word\" is a swipe")
            assertNotNull(swiper.delivered.poll(60, TimeUnit.SECONDS), "the swipe of \"$word\" was decoded").run()
            return this
        }

        /**
         * A swipe of "its" as the phone's decoder reads it (the bundled model: "it's" a little ahead of "its", both from the same
         * keys; on people's strokes "it's" came first on 69 of 71). The decoder of these tests has no model and reads the stroke
         * as "is", so the words are handed in as the controller hands them.
         */
        fun swipeIts(shifted: Boolean = false): Rig = also {
            k.logic.onSwipeWords(if (shifted) listOf("It's", "Its", "Is") else listOf("it's", "its", "is"))
        }

        fun type(script: String): Rig = also { k.type(script) }

        fun pick(word: String): Rig = also { k.pick(word) }
    }

    /** [twins] null: the logic's own default, which the service replaces by the preference. */
    private fun rig(
        twins: Boolean?,
        layout: String = "en_qwerty",
        enabled: List<String> = listOf(layout),
        mix: Boolean = false,
        careful: Boolean = false,
        store: UserDictionaryStore = PredictionTestSupport.store(),
    ): Rig {
        val k = HabitsKeyboard(store = store, careful = careful, language = layout)
        k.logic.enabledLanguages = enabled
        k.logic.config.mixLanguages = mix
        k.logic.config.fixApostrophes = true
        k.logic.config.fixApostrophesSwipe = true
        if (twins != null) k.logic.config.twinsBySentence = twins
        k.field()
        return Rig(k, swipers.getOrPut(layout) { Swiper(layout) })
    }

    @Test
    fun theSettingIsOnByDefaultAndTheLogicStartsAsIn0128() {
        assertTrue(KaonPrefs.Defaults.ITS_BY_SENTENCE)
        assertEquals("its_by_sentence", KaonPrefs.Keys.ITS_BY_SENTENCE)
        assertFalse(InputLogic.Config().twinsBySentence)
    }

    @Test
    fun aSwipedItsAfterAWordThatTakesANounIsIts() {
        for (careful in listOf(false, true)) {
            for (before in listOf("most of ", "the town changed ", "proud of ", "known for ", "in ", "within ")) {
                val old = rig(false, careful = careful).type(before).swipeIts()
                assertEquals("${before}it's ", old.text, "0.1.28 careful=$careful")
                val r = rig(true, careful = careful).type(before).swipeIts()
                assertEquals("${before}its ", r.text, "careful=$careful")
                assertEquals(listOf("its", "it's"), r.bar.take(2), "careful=$careful: ${r.bar}")
                // a tap brings the other back, as for any swipe
                assertEquals("${before}it's ", r.pick("it's").text, "careful=$careful")
            }
        }
    }

    @Test
    fun elsewhereTheSwipeIsAsIn0128() {
        for (careful in listOf(false, true)) {
            for (before in listOf("", "I think ", "but ", "and ", "yeah ", "the dog wagged ", "the house is nice, ", "I know. ", "because ", "like ")) {
                val old = rig(false, careful = careful).type(before).swipeIts()
                val r = rig(true, careful = careful).type(before).swipeIts()
                assertEquals(old.text, r.text, "\"$before\" careful=$careful")
                assertEquals(old.bar, r.bar, "\"$before\" careful=$careful")
            }
        }
    }

    @Test
    fun otherSwipedWordsAreUntouched() {
        val cases = listOf(
            "of " to "the", "of " to "it", "in " to "his", "we " to "were", "as " to "well", "I " to "ill", "the " to "shell",
            "of " to "course", "I " to "dont", "" to "im", "so " to "lets", "of " to "its",
        )
        for ((before, word) in cases) {
            val off = rig(false).type(before).swipe(word)
            val on = rig(true).type(before).swipe(word)
            assertEquals(off.text, on.text, "$before$word")
            assertEquals(off.bar, on.bar, "$before$word")
        }
    }

    @Test
    fun offIsExactly0128() {
        // the logic's default (what 0.1.28 ran) and the switch off give the same text, strip and learning for every case
        val cases = listOf("most of " to "its", "the town changed " to "its", "" to "its", "I think " to "its", "of " to "the", "we " to "were", "I " to "dont")
        for ((before, word) in cases) {
            val old = rig(null).type(before).let { if (word == "its") it.swipeIts() else it.swipe(word) }
            val off = rig(false).type(before).let { if (word == "its") it.swipeIts() else it.swipe(word) }
            assertEquals(old.text, off.text, "$before$word")
            assertEquals(old.bar, off.bar, "$before$word")
            val d0 = old.k.store.dictionary("en")
            val d1 = off.k.store.dictionary("en")
            assertEquals(listOf(d0.wordCount, d0.bigramTotal, d0.learnedWords()), listOf(d1.wordCount, d1.bigramTotal, d1.learnedWords()), "$before$word")
        }
    }

    @Test
    fun atTheStartOfASentenceAsIn0128() {
        for (twins in listOf(false, true)) {
            val r = rig(twins).swipeIts(shifted = true)
            assertEquals("It's ", r.text, "twins=$twins")
            assertEquals("Hi. It's ", rig(twins).type("Hi. ").swipeIts(shifted = true).text, "twins=$twins")
        }
    }

    @Test
    fun theUsersOwnPairsWin() {
        val store = PredictionTestSupport.store()
        val d = store.dictionary("en")
        repeat(4) { d.learnBigram("of", "it's", previousKnown = true, nextKnown = true) }
        store.changed("en")
        assertEquals("most of it's ", rig(true, store = store).type("most of ").swipeIts().text)
        // their pairs after another word do not count here
        assertEquals("known for its ", rig(true, store = store).type("known for ").swipeIts().text)
    }

    @Test
    fun englishOnly() {
        // the Hinglish layout (alone or with English) keeps its swipes as they were
        for ((enabled, mix) in listOf(listOf("hi_latn_qwerty") to false, listOf("hi_latn_qwerty", "en_qwerty") to true)) {
            val off = rig(false, "hi_latn_qwerty", enabled, mix).type("most of ").swipeIts()
            val on = rig(true, "hi_latn_qwerty", enabled, mix).type("most of ").swipeIts()
            assertEquals(off.text, on.text, "$enabled")
            assertEquals(off.bar, on.bar, "$enabled")
        }
        // English with Hinglish mixed in: the layout is English, so the rule applies
        assertEquals("most of its ", rig(true, "en_qwerty", listOf("en_qwerty", "hi_latn_qwerty"), true).type("most of ").swipeIts().text)
    }

    @Test
    fun typedItsAfterAWordThatTakesANounLeavesTheMiddleSlot() {
        val old = rig(false).type("the town changed its")
        assertEquals("it's", old.k.bar[1].text, "0.1.28: ${old.bar}")
        val now = rig(true).type("the town changed its")
        assertEquals("its", now.k.bar[0].text, "${now.bar}")
        assertTrue(now.k.bar[1].text != "it's", "${now.bar}")
        assertTrue("it's" in now.bar || now.bar.size < 3, "${now.bar}")
        // a space puts in what was typed, as before
        assertEquals("the town changed its ", now.type(" ").text)
        assertEquals("the town changed its ", old.type(" ").text)
        // where the sentence does not say: as before
        assertEquals(rig(false).type("I think its").bar, rig(true).type("I think its").bar)
    }

    private companion object {
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
    }
}
