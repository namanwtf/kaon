package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.PredictionTestSupport.request
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KdicSuggestionProviderTest {
    private val scheduler = PredictionTestSupport.ManualScheduler()
    private val dir = PredictionTestSupport.tempDir()
    private val store = PredictionTestSupport.store(dir, scheduler)
    private val dicts = KdicDictionaries(PredictionTestSupport.source)
    private val provider = PredictionTestSupport.provider(store, dicts)

    /** An executor whose tasks wait until the test runs them: the keyboard's background loads, in the order the test picks. */
    private class Held : java.util.concurrent.AbstractExecutorService() {
        val tasks = ArrayList<Runnable>()
        private var down = false
        override fun execute(command: Runnable) { tasks += command }
        fun runAll() { while (tasks.isNotEmpty()) tasks.removeAt(0).run() }
        override fun shutdown() { down = true }
        override fun shutdownNow(): List<Runnable> = emptyList<Runnable>().also { down = true }
        override fun isShutdown() = down
        override fun isTerminated() = down
        override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit) = true
    }

    @Test
    fun aSwitchBackToALayoutQueuesItsLoadAfterTheOneLeftSoNothingTypedIsLost() {
        val ex = Held()
        val keyboard = KdicSuggestionProvider(dicts, store, loadOnCaller = false, executorFactory = { ex })
        try {
            keyboard.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
            // typing German: its engine is built in the background
            keyboard.onLetterKeys(PredictionTestSupport.keys("de_qwertz"))
            keyboard.onInputStarted("de_qwertz", false)
            ex.runAll()
            assertTrue(keyboard.suggest(request("hau", language = "de_qwertz")).size > 1, "German ready")
            // to the English layout and straight back, before the English load (queued by the switch) ran: German's load is
            // queued again, after it, on the one loading thread
            keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            keyboard.onLetterKeys(PredictionTestSupport.keys("de_qwertz"))
            assertEquals(2, ex.tasks.size)
            ex.runAll() // the English load, then German's again
            assertNotNull(dicts.peek("de_qwertz"), "German's dictionary is still the one in use")
            // typing on at once: the bar is German's and every word is learned (nothing waits for a load again)
            val words = (1..5).map { "qzx" + "abcde"[it - 1] + "wort" }
            for (w in words) repeat(2) {
                assertTrue(keyboard.suggest(request("hau", language = "de_qwertz")).size > 1, "German's bar")
                keyboard.onWordCommitted(w, null, "de_qwertz")
            }
            assertEquals(5, store.dictionary("de").wordCount)
        } finally {
            keyboard.release()
        }
    }

    @AfterTest
    fun tearDown() = provider.release()

    private fun texts(list: List<Candidate>) = list.map { it.text }

    @Test
    fun aTypoIsAutoCorrectedAndTheTypedWordStaysInTheFirstSlot() {
        val out = provider.suggest(request("teh"))
        assertEquals("teh", out[0].text)
        assertEquals(CandidateKind.TYPED, out[0].kind)
        assertEquals("the", out[1].text)
        assertTrue(out[1].autoCorrect)
        assertEquals(1, out.count { it.autoCorrect })
        assertTrue(out.size <= 3)
    }

    @Test
    fun noAutoCorrectFlagWhenTheRequestForbidsIt() {
        val out = provider.suggest(request("teh", autoCorrect = false))
        assertEquals("the", out[1].text)
        assertTrue(out.none { it.autoCorrect })
    }

    @Test
    fun aValidFrequentWordIsNeverCorrected() {
        val out = provider.suggest(request("form"))
        assertTrue(out.none { it.autoCorrect })
        assertEquals("form", out[0].text)
    }

    @Test
    fun completionsComeAfterTheTypedWord() {
        val out = provider.suggest(request("tomorro"))
        assertTrue("tomorrow" in texts(out), texts(out).toString())
    }

    @Test
    fun capitalisedTypingKeepsItsCase() {
        val out = provider.suggest(request("Teh"))
        assertEquals("The", out[1].text)
    }

    @Test
    fun sentenceStartAllowsCorrectingACapitalisedWordButMidSentenceItIsAName() {
        assertTrue(provider.suggest(request("Teh")).any { it.autoCorrect })
        assertTrue(provider.suggest(request("Teh", previous = listOf("said"))).none { it.autoCorrect })
    }

    @Test
    fun numbersGetNoSuggestions() {
        assertEquals(emptyList(), provider.suggest(request("abc1")))
    }

    @Test
    fun nextWordsComeFromTheBigramsAndStartTheSentenceCapitalised() {
        val next = provider.suggest(request("", previous = listOf("thank")))
        assertTrue(next.isNotEmpty())
        assertTrue(next.all { it.kind == CandidateKind.NEXT_WORD })
        assertTrue("you" in texts(next), texts(next).toString())
        val start = provider.suggest(request(""))
        assertTrue(start.isNotEmpty())
        assertTrue(start.all { it.text.first().isUpperCase() }, texts(start).toString())
    }

    @Test
    fun anUnknownLanguageStillShowsTheTypedWord() {
        val out = provider.suggest(request("hello", language = "xx_qwerty"))
        assertEquals(listOf(Candidate("hello", CandidateKind.TYPED)), out)
        assertEquals(emptyList(), provider.suggest(request("", language = "xx_qwerty")))
    }

    @Test
    fun theLayoutGeometryMakesAdjacentKeySlipsCheaper() {
        // "heklo": k sits next to l on every QWERTY layout
        val without = provider.suggest(request("heklo"))
        provider.onLetterKeys(PredictionTestSupport.keys())
        val with = provider.suggest(request("heklo"))
        assertEquals("hello", with[1].text)
        assertTrue(with[1].autoCorrect)
        assertNotNull(without) // still answers without keys
    }

    @Test
    fun aPadWithFewLettersDoesNotReplaceTheKeys() {
        provider.onLetterKeys(PredictionTestSupport.keys())
        val g = PredictionTestSupport.keys()
        provider.onLetterKeys(io.github.namanwtf.kaon.keyboard.LetterKeyGeometry(listOf("a", "b"), g.left, g.top, g.right, g.bottom, 1f, 1f, "numeric"))
        assertEquals("hello", provider.suggest(request("heklo"))[1].text)
    }

    // ---- learning ----

    @Test
    fun unknownWordsAreLearnedAfterTwoUsesAndThenOffered() {
        provider.suggest(request("x")) // loads the dictionary
        repeat(2) { provider.onWordCommitted("zorblax", "the", "en_qwerty") }
        assertEquals(listOf("zorblax"), store.dictionary("en").learnedWords())
        assertTrue("zorblax" in texts(provider.suggest(request("zorb"))))
        // a learned word is not auto-corrected
        assertTrue(provider.suggest(request("zorblax")).none { it.autoCorrect })
    }

    @Test
    fun nothingIsLearnedInIncognitoFields() {
        provider.suggest(request("x"))
        provider.onInputStarted("en_qwerty", incognito = true)
        repeat(3) { provider.onWordCommitted("zorblax", "the", "en_qwerty") }
        provider.onSuggestionPicked("zorblax", null, "en_qwerty")
        provider.onAutoCorrectRejected("zorblax", "zorbax", "en_qwerty")
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
        assertEquals(0, store.dictionary("en").bigramTotal)
        assertTrue(scheduler.scheduled.isEmpty(), "no save was even scheduled")
    }

    @Test
    fun theRequestsIncognitoFlagSwitchesLearningOffToo() {
        provider.suggest(request("x", incognito = true))
        assertFalse(store.learningEnabled)
        repeat(3) { provider.onWordCommitted("zorblax", null, "en_qwerty") }
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
        provider.suggest(request("x", incognito = false))
        assertTrue(store.learningEnabled)
    }

    @Test
    fun aPickedWordIsLearnedAtOnceAndPairsFeedNextWordPrediction() {
        provider.suggest(request("x"))
        provider.onSuggestionPicked("zorblax", "the", "en_qwerty")
        assertEquals(listOf("zorblax"), store.dictionary("en").learnedWords())
        repeat(3) { provider.onWordCommitted("pizza", "eat", "en_qwerty") }
        assertTrue("pizza" in texts(provider.suggest(request("", previous = listOf("eat")))))
    }

    @Test
    fun rejectingAnAutoCorrectionTeachesTheTypedSpelling() {
        provider.suggest(request("x"))
        provider.onAutoCorrectRejected("zorblax", "zorbax", "en_qwerty")
        assertEquals(listOf("zorblax"), store.dictionary("en").learnedWords())
    }

    @Test
    fun aClosingApostropheIsNotPartOfTheLearnedWord() {
        provider.suggest(request("x"))
        // "teachers'" is a known word with a possessive mark: nothing to learn, and the pair is kept for the word itself
        repeat(3) { provider.onWordCommitted("teachers'", "the", "en_qwerty") }
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
        assertTrue("teachers" in texts(provider.suggest(request("", previous = listOf("the")))), "the pair the -> teachers")
        // an unknown word with such an ending may be a quote or a cut: it is not stored at all, neither whole nor shortened
        repeat(3) { provider.onWordCommitted("zorblax'", "the", "en_qwerty") }
        provider.onSuggestionPicked("quuxify\u2019", null, "en_qwerty")
        provider.onAutoCorrectRejected("flarbo'", "flarbs", "en_qwerty")
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
    }

    @Test
    fun aCutItalianWordIsNotStoredAsAShortenedWord() {
        val lang = "it_qwerty"
        provider.onInputStarted(lang, false)
        provider.suggest(SuggestionRequest("po", emptyList(), lang, "it-IT"))
        repeat(3) { provider.onWordCommitted("po'", "un", lang) }
        repeat(3) { provider.onWordCommitted("qwxzo'", "un", lang) }
        provider.onSuggestionPicked("po'", null, lang)
        assertEquals(emptyList(), store.dictionary("it").learnedWords())
    }

    @Test
    fun forgettingALearnedWordRemovesItAndItsPairs() {
        provider.suggest(request("x"))
        provider.onSuggestionPicked("zorblax", "the", "en_qwerty")
        repeat(3) { provider.onWordCommitted("zorblax", "the", "en_qwerty") }
        assertTrue("zorblax" in texts(provider.suggest(request("zorb"))))
        assertTrue(provider.forgetWord("zorblax", "en_qwerty"))
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
        assertFalse("zorblax" in texts(provider.suggest(request("zorb"))))
        assertFalse(provider.forgetWord("zorblax", "en_qwerty"), "nothing left to forget")
        assertFalse(provider.forgetWord("hello", "en_qwerty"), "a dictionary word that was never picked")
    }

    @Test
    fun aCommonWordIsNotForgettableAndItsPairsSurvive() {
        provider.suggest(request("x"))
        provider.onSuggestionPicked("the", null, "en_qwerty")
        repeat(3) { provider.onWordCommitted("the", "of", "en_qwerty") }
        repeat(3) { provider.onWordCommitted("zorblax", "the", "en_qwerty") }
        assertFalse(provider.forgetWord("the", "en_qwerty"), "a word of the dictionary is not the user's to forget")
        assertTrue(store.dictionary("en").boostFor("the") > 0f, "its pick boost stays")
        assertTrue(store.dictionary("en").bigramTotal > 0, "and so do the pairs")
        assertFalse(provider.forgetWord("tomato", "en_qwerty"), "never picked")
    }

    @Test
    fun anApostropheFormOfALearnedWordIsForgottenToo() {
        provider.suggest(request("x"))
        provider.onSuggestionPicked("zorblax", null, "en_qwerty")
        assertTrue(provider.forgetWord("zorblax'", "en_qwerty"))
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
    }

    @Test
    fun theCurlyApostropheDoesNotMakeADictionaryWordUnknown() {
        provider.suggest(request("x"))
        repeat(3) {
            provider.onWordCommitted("don\u2019t", "I", "en_qwerty")
            provider.onWordCommitted("I\u2019m", "the", "en_qwerty")
            provider.onWordCommitted("can\u2019t", "I", "en_qwerty")
        }
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
    }

    @Test
    fun manyLearnEventsScheduleOneSave() {
        provider.suggest(request("x"))
        repeat(50) { provider.onWordCommitted("word$it".replace(Regex("[0-9]"), "q"), "a", "en_qwerty") }
        assertEquals(1, scheduler.scheduled.size)
        assertEquals(30_000L, scheduler.scheduled[0].first)
    }

    // ---- lifecycle ----

    private fun field(o: Any, name: String): Any? {
        var c: Class<*>? = o.javaClass
        while (c != null) {
            c.declaredFields.firstOrNull { it.name == name }?.let { it.isAccessible = true; return it.get(o) }
            c = c.superclass
        }
        error("no field $name")
    }

    /** The table of the best words per first letter (built ahead by the warm-up) exists for the engine in use. */
    private fun warmed(p: KdicSuggestionProvider): Boolean {
        val active = assertNotNull(field(p, "active"))
        val plain = field(active, "plain\$delegate") as Lazy<*>
        if (!plain.isInitialized()) return false
        return (field(plain.value!!, "firstLetterBest\$delegate") as Lazy<*>).isInitialized()
    }

    @Test
    fun theWordsBetweenWordsAreOnlyPreparedWhenTheStripShowsWords() {
        provider.suggest(request("hello"))
        assertTrue(warmed(provider), "words shown: prepared ahead")

        val other = PredictionTestSupport.provider(PredictionTestSupport.store(PredictionTestSupport.tempDir(), scheduler), KdicDictionaries(PredictionTestSupport.source))
        try {
            other.onWordsWanted(false)
            other.suggest(request("hello"))
            assertFalse(warmed(other), "no words on the strip: nothing prepared ahead")
        } finally {
            other.release()
        }
    }

    @Test
    fun releaseFreesTheDictionaryAndSavesInTheBackground() {
        provider.suggest(request("x"))
        assertNotNull(dicts.peek("en_qwerty"))
        provider.onSuggestionPicked("zorblax", null, "en_qwerty")
        provider.release()
        assertNull(dicts.peek("en_qwerty"))
        scheduler.runAll()
        assertTrue(java.io.File(dir, "userdict_en.txt").isFile)
        // and it works again afterwards
        assertEquals("the", provider.suggest(request("teh"))[1].text)
    }

    @Test
    fun onlyTheActiveLanguageStaysInMemory() {
        provider.suggest(request("hello"))
        assertNotNull(dicts.peek("en_qwerty"))
        provider.suggest(request("hallo", language = "de_qwertz"))
        assertNull(dicts.peek("en_qwerty"))
        assertNotNull(dicts.peek("de_qwertz"))
    }

    @Test
    fun learnedDataIsKeptPerLanguage() {
        provider.suggest(request("hallo", language = "de_qwertz"))
        provider.onSuggestionPicked("zorblax", null, "de_qwertz")
        assertEquals(listOf("zorblax"), store.dictionary("de").learnedWords())
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
    }

    // ---- elision ----

    @Test
    fun frenchElisionCompletesTheWordAfterTheApostropheAndKeepsTheHead() {
        val out = provider.suggest(request("l'homm", language = "fr_azerty"))
        assertEquals("l'homm", out[0].text)
        assertTrue("l'homme" in texts(out), texts(out).toString())
        assertTrue(out.drop(1).all { it.text.startsWith("l'") })
    }

    @Test
    fun frenchElisionCorrectsTypos() {
        val out = provider.suggest(request("qu'ele", language = "fr_azerty"))
        assertTrue(out.drop(1).all { it.text.startsWith("qu'") }, texts(out).toString())
        assertTrue("qu'elle" in texts(out), texts(out).toString())
    }

    @Test
    fun justTheHeadGivesNothing() {
        assertEquals(emptyList(), provider.suggest(request("l'", language = "fr_azerty")))
    }

    @Test
    fun theWordBeforeAnElisionIsContextForTheNextOne() {
        provider.suggest(request("x", language = "fr_azerty"))
        repeat(3) { provider.onWordCommitted("l'espoir", "avec", "fr_azerty") }
        // learned as "espoir", not as the glued form
        assertTrue(store.dictionary("fr").learnedWords().none { it.contains("'") })
    }

    @Test
    fun englishApostrophesStayInsideTheWord() {
        val out = provider.suggest(request("don'"))
        assertTrue(out.drop(1).any { it.text == "don't" }, texts(out).toString())
        assertEquals("I'm", provider.suggest(request("im"))[1].text)
    }
}
