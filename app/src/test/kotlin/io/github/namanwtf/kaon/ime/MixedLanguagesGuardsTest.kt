package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.prediction.UserDictionary
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Type in several languages at once" never takes from the layout's language what one language had: its corrections, its
 * shorthand rules, the words the user taught, the corrections they taught and the slips they fixed (each where it belongs).
 */
class MixedLanguagesGuardsTest {
    private val storeDir = PredictionTestSupport.tempDir()
    private val store = PredictionTestSupport.store(storeDir)
    private val dicts = KdicDictionaries(PredictionTestSupport.source)
    private val provider = PredictionTestSupport.provider(store, dicts)

    @AfterTest
    fun tearDown() = provider.release()

    private fun setup(layout: String, vararg others: String) {
        provider.onEnabledLanguages(listOf(layout) + others)
        provider.onCarefulCorrection(false)
        provider.onLetterKeys(PredictionTestSupport.keys(layout))
    }

    private fun request(typed: String, previous: List<String>, layout: String = "en_qwerty", mix: Boolean = true, shorthand: Boolean = true) =
        SuggestionRequest(typed, previous, layout, "en-US", 3, spatial = true, mixLanguages = mix, shorthand = shorthand, learnCorrections = true)

    private fun auto(typed: String, previous: List<String>, layout: String = "en_qwerty", mix: Boolean = true) =
        provider.suggest(request(typed, previous, layout, mix)).firstOrNull { it.autoCorrect }?.text

    private fun bar(typed: String, previous: List<String>, mix: Boolean = true) = provider.suggest(request(typed, previous, mix = mix)).map { it.text }

    @Test
    fun anAccentTypedOnAWordOfAnotherLanguageStaysWithThreeLanguages() {
        // English, Spanish and French: "qué", "sí", "tú" are Spanish, typed with a long press, and not French "que", "si", "tu"
        setup("en_qwerty", "es_qwerty", "fr_azerty")
        for ((typed, previous) in listOf("qué" to emptyList(), "qué" to listOf("flight", "was", "cancelled"), "sí" to emptyList(), "tú" to listOf("y"))) {
            assertNull(auto(typed, previous), "$typed after $previous")
        }
        // an accent left out is still put in where the sentence is in that language, and typos are still fixed
        assertEquals("the", auto("teh", listOf("see")))
        // with one language nothing of the mix applies
        setup("en_qwerty")
        assertEquals(provider.suggest(request("qué", emptyList(), mix = false)), provider.suggest(request("qué", emptyList())))
    }

    @Test
    fun aPartnersShorthandDoesNotStopTheLayoutsCorrection() {
        setup("en_qwerty", "hi_latn_qwerty")
        // Hinglish writes "rahe" as "rhe": in an English sentence it is still a slip of "the"
        assertEquals("the", auto("rhe", listOf("I", "saw")))
        assertEquals("the", auto("rhe", emptyList()))
        // and its full forms do not push the English words off the bar
        assertEquals(bar("mt", listOf("this", "is"), mix = false).take(2), bar("mt", listOf("this", "is")).take(2))
        assertEquals(bar("tk", listOf("I", "want"), mix = false).take(2), bar("tk", listOf("I", "want")).take(2))
        // in a Hinglish sentence the Hinglish shorthand is left as typed
        assertNull(auto("rhe", listOf("wo", "log", "ghar", "pe", "nahi")))
    }

    @Test
    fun aPartnersShorthandIsNeverExpandedByItself() {
        setup("en_qwerty", "hi_latn_qwerty")
        for (previous in listOf(emptyList(), listOf("ok"), listOf("sounds", "good"), listOf("mujhe", "lagta", "hai"))) {
            // (an English correction of it in an English sentence, "pta" -> "pat", is the layout's, as with the setting off)
            for ((w, full) in listOf("mjhe" to "mujhe", "krna" to "karna", "kro" to "karo", "kch" to "kuch", "nhi" to "nahi", "pta" to "pata")) {
                val bar = provider.suggest(request(w, previous))
                assertTrue(bar.none { it.autoCorrect && it.text.lowercase() == full }, "$w after $previous: $bar")
            }
        }
        // with "Leave chat shorthand as you type it" off, the full form is made as before
        assertEquals("mujhe", provider.suggest(request("mjhe", listOf("mujhe", "lagta", "hai"), shorthand = false)).firstOrNull { it.autoCorrect }?.text)
    }

    @Test
    fun commonHinglishWordsStayAfterEnglishOnes() {
        setup("en_qwerty", "hi_latn_qwerty")
        for (previous in listOf(listOf("sounds", "good"), listOf("I", "am", "at", "home"), emptyList(), listOf("ok"))) {
            for (w in listOf("toh", "theek", "yaar", "kya", "hai", "nahi", "accha", "bahut")) {
                assertNull(auto(w, previous), "$w after $previous")
            }
        }
        // "toh" is a word Hinglish keeps as typed: never "tho", with the shorthand setting off too
        assertNull(provider.suggest(request("toh", listOf("sounds", "good"), shorthand = false)).firstOrNull { it.autoCorrect }?.text)
    }

    /** German typed on its layout, as a person who writes German does: words and word pairs learned in it. */
    private fun typeGerman() {
        val text = "ich habe heute leider keine zeit aber morgen kann ich gerne mit dir in die stadt gehen"
        provider.onInputStarted("de_qwertz", false)
        repeat(2) {
            var prev: String? = null
            for (w in text.split(' ')) {
                provider.suggest(request(w, listOfNotNull(prev), layout = "de_qwertz"))
                provider.onWordCommitted(w, prev, "de_qwertz")
                prev = w
            }
        }
        provider.onInputStarted("en_qwerty", false)
    }

    @Test
    fun germanJoinsTheMixOnlyOnceTheUserTypesIt() {
        setup("en_qwerty", "de_qwertz")
        // an English typist with the German layout switched on: as with the setting off ("habe" -> "have"), and German is not
        // on the space bar
        assertEquals("have", auto("habe", emptyList(), mix = false))
        assertEquals("have", auto("habe", emptyList()))
        assertEquals(emptyList(), provider.mixPartners("en_qwerty"))
        // once they type German, it is typed at once with English: a German word is left alone
        typeGerman()
        assertEquals(listOf("de"), provider.mixPartners("en_qwerty"))
        assertNull(auto("habe", emptyList()))
        // with the setting off nothing changed
        assertEquals("have", auto("habe", emptyList(), mix = false))
    }

    /** An executor that runs each task at once, on the caller: the keyboard's background load, step by step. */
    private class Inline : java.util.concurrent.AbstractExecutorService() {
        private var down = false
        override fun execute(command: Runnable) = command.run()
        override fun shutdown() { down = true }
        override fun shutdownNow(): List<Runnable> = emptyList<Runnable>().also { down = true }
        override fun isShutdown() = down
        override fun isTerminated() = down
        override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit) = true
    }

    @Test
    fun aColdStartWithGermanTypedBeforeBuildsTheMixWithGermanAtOnce() {
        setup("en_qwerty", "de_qwertz")
        typeGerman()
        store.saveNow()
        // a new start, as the keyboard does it: nothing read on the main thread, the load in the background (here inline)
        val dir = storeDir
        val cold = PredictionTestSupport.store(dir)
        val keyboard = KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), cold, loadOnCaller = false, executorFactory = { Inline() })
        try {
            keyboard.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
            keyboard.onCarefulCorrection(false)
            keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            keyboard.onMixLanguages(true)
            keyboard.onInputStarted("en_qwerty", false)
            // the first key already has German: a full bar, the space bar's languages as they stay
            assertEquals(listOf("de"), keyboard.mixPartners("en_qwerty"))
            val bar = keyboard.suggest(request("habe", emptyList()))
            assertTrue(bar.size > 1, "a full bar on the first key: $bar")
            assertNull(bar.firstOrNull { it.autoCorrect }, "German \"habe\" is left alone")
            assertEquals(listOf("de"), keyboard.mixPartners("en_qwerty"))
        } finally {
            keyboard.release()
        }
    }

    /** A counting executor that runs each task at once, on the caller. */
    private class Counting : java.util.concurrent.AbstractExecutorService() {
        var tasks = 0
        private var down = false
        override fun execute(command: Runnable) { tasks++; command.run() }
        override fun shutdown() { down = true }
        override fun shutdownNow(): List<Runnable> = emptyList<Runnable>().also { down = true }
        override fun isShutdown() = down
        override fun isTerminated() = down
        override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit) = true
    }

    @Test
    fun theMainThreadNeverWaitsWhileGermansLearnedDataIsRead() {
        setup("en_qwerty", "de_qwertz")
        typeGerman()
        store.saveNow()
        val reading = java.util.concurrent.CountDownLatch(1)
        val goOn = java.util.concurrent.CountDownLatch(1)
        // a slow file: German's learned data is read by the background load while the main thread goes on
        val slow = UserDictionaryStore(storeDir, PredictionTestSupport.ManualScheduler(), 30_000L, readBytes = { f ->
            if (f.name.contains("_de.")) {
                reading.countDown()
                goOn.await(10, java.util.concurrent.TimeUnit.SECONDS)
            }
            f.readBytes()
        })
        val keyboard = KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), slow, loadOnCaller = false)
        try {
            keyboard.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
            keyboard.onCarefulCorrection(false)
            keyboard.onMixLanguages(true)
            keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            keyboard.onInputStarted("en_qwerty", false)
            assertTrue(reading.await(10, java.util.concurrent.TimeUnit.SECONDS), "German's file is being read")
            // meanwhile, on the main thread: a new field, a word committed and forgotten on the German layout
            val main = Thread {
                keyboard.onInputStarted("de_qwertz", false)
                keyboard.onWordCommitted("zeit", "keine", "de_qwertz")
                keyboard.forgetWord("zeit", "de_qwertz")
                keyboard.onInputStarted("en_qwerty", false)
            }
            main.start()
            main.join(5_000)
            val waited = main.isAlive
            goOn.countDown()
            main.join(10_000)
            assertFalse(waited, "the main thread waited for a file being read")
        } finally {
            goOn.countDown()
            keyboard.release()
        }
    }

    @Test
    fun aFieldStartQueuesNothingWhileGermansLearnedDataWaitsForTheKeystore() {
        val sealer = io.github.namanwtf.kaon.vault.FakeSealer()
        val sealed = UserDictionaryStore(storeDir, PredictionTestSupport.ManualScheduler(), 30_000L, sealer = sealer)
        val typing = PredictionTestSupport.provider(sealed, dicts)
        typing.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
        typing.onCarefulCorrection(false)
        typing.onLetterKeys(PredictionTestSupport.keys("de_qwertz"))
        typing.onInputStarted("de_qwertz", false)
        repeat(2) {
            var prev: String? = null
            for (w in "ich habe heute leider keine zeit aber morgen kann ich gerne mit dir in die stadt gehen".split(' ')) {
                typing.suggest(request(w, listOfNotNull(prev), layout = "de_qwertz"))
                typing.onWordCommitted(w, prev, "de_qwertz")
                prev = w
            }
        }
        sealed.saveNow()
        typing.release()
        // the phone restarts: the Keystore cannot be used before the first unlock, German's learned data is held
        sealer.ready = false
        sealer.unavailable = true
        val cold = UserDictionaryStore(storeDir, PredictionTestSupport.ManualScheduler(), 30_000L, sealer = sealer)
        val ex = Counting()
        val keyboard = KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), cold, loadOnCaller = false, executorFactory = { ex })
        try {
            keyboard.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
            keyboard.onCarefulCorrection(false)
            keyboard.onMixLanguages(true)
            keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            keyboard.onInputStarted("en_qwerty", false)
            val first = ex.tasks
            assertTrue(first >= 1, "the first load")
            assertEquals(setOf("de"), cold.heldLanguages())
            repeat(5) {
                keyboard.onInputStarted("en_qwerty", false)
                keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            }
            assertEquals(first, ex.tasks, "nothing queued while German's data waits for the Keystore")
            // unlocked: the next field reads it, and German joins
            sealer.unavailable = false
            sealer.ready = true
            keyboard.onInputStarted("en_qwerty", false)
            assertTrue(ex.tasks > first)
            assertEquals(listOf("de"), keyboard.mixPartners("en_qwerty"))
        } finally {
            keyboard.release()
        }
    }

    @Test
    fun germanReadOnceThePhoneIsUnlockedJoinsAtTheNextRelayout() {
        val sealer = io.github.namanwtf.kaon.vault.FakeSealer()
        val sealed = UserDictionaryStore(storeDir, PredictionTestSupport.ManualScheduler(), 30_000L, sealer = sealer)
        val typing = PredictionTestSupport.provider(sealed, dicts)
        typing.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
        typing.onCarefulCorrection(false)
        typing.onLetterKeys(PredictionTestSupport.keys("de_qwertz"))
        typing.onInputStarted("de_qwertz", false)
        repeat(2) {
            var prev: String? = null
            for (w in "ich habe heute leider keine zeit aber morgen kann ich gerne mit dir in die stadt gehen".split(' ')) {
                typing.suggest(request(w, listOfNotNull(prev), layout = "de_qwertz"))
                typing.onWordCommitted(w, prev, "de_qwertz")
                prev = w
            }
        }
        sealed.saveNow()
        typing.release()
        // the phone restarts: the Keystore cannot be used before the first unlock, German's learned data is held
        sealer.ready = false
        sealer.unavailable = true
        val coldScheduler = PredictionTestSupport.ManualScheduler()
        val cold = UserDictionaryStore(storeDir, coldScheduler, 30_000L, sealer = sealer)
        val ex = Counting()
        val keyboard = KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), cold, loadOnCaller = false, executorFactory = { ex })
        try {
            keyboard.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
            keyboard.onCarefulCorrection(false)
            keyboard.onMixLanguages(true)
            keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            keyboard.onInputStarted("en_qwerty", false)
            assertEquals(emptyList(), keyboard.mixPartners("en_qwerty"))
            // unlocked: the store reads the held file in the background (as when a field starts), then the keys are laid out
            // again before any new field: German joins there and then
            sealer.unavailable = false
            sealer.ready = true
            cold.retryHeld()
            coldScheduler.runQueued()
            assertTrue(cold.isRead("de"))
            keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            assertEquals(listOf("de"), keyboard.mixPartners("en_qwerty"))
        } finally {
            keyboard.release()
        }
    }

    @Test
    fun germanNotMixedYetLearnsAsWithTheSettingOff() {
        // only the mix asks for other languages (spatial and Careful auto-correct off): German not typed yet is not held for
        // it, so a fix into a German word is learned (or not) exactly as with the setting off
        fun learned(mix: Boolean): String? {
            val s = PredictionTestSupport.store()
            val p = PredictionTestSupport.provider(s, dicts)
            try {
                p.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
                p.onCarefulCorrection(false)
                val req = SuggestionRequest("hsus", listOf("das"), "en_qwerty", "en-US", 3, spatial = false, mixLanguages = mix, learnCorrections = true)
                repeat(3) {
                    p.suggest(req)
                    p.onWordFixed("hsus", "haus", "das", false, "en_qwerty", true)
                }
                return s.dictionary("en").correctionFor("hsus")
            } finally {
                p.release()
            }
        }
        assertEquals(learned(false), learned(true))
    }

    @Test
    fun germanStaysOnceJoinedUntilMostOfWhatShowedItIsGone() {
        // the background loads run in order, at once (as on the keyboard's one loading thread): with the class's provider the
        // English load queued by the letter keys may finish after the German engine this thread builds, and then the main
        // dictionary is English's and nothing typed on the German layout is learned (a test-only order: on the keyboard
        // every engine is built on that one thread, and a switch back to German queues its load after the English one)
        val keyboard = KdicSuggestionProvider(dicts, store, executorFactory = { Inline() })
        try {
            keyboard.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
            keyboard.onCarefulCorrection(false)
            keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            keyboard.suggest(request("ha", emptyList()))
            val words = (1..10).map { "qzx" + "abcdefghij"[it - 1] + "wort" }
            // ten words learned in German (typed twice each on its layout): German joins
            keyboard.suggest(request("ha", emptyList(), layout = "de_qwertz"))
            for (w in words) repeat(2) { keyboard.onWordCommitted(w, null, "de_qwertz") }
            assertEquals(10, store.dictionary("de").wordCount)
            keyboard.suggest(request("ha", emptyList()))
            assertEquals(listOf("de"), keyboard.mixPartners("en_qwerty"))
            // five forgotten: it stays (a word or two forgotten does not rebuild the engines), below five it goes
            for (w in words.take(5)) store.forgetLearnedWord("de", w, now = true)
            keyboard.suggest(request("ha", emptyList()))
            assertEquals(listOf("de"), keyboard.mixPartners("en_qwerty"))
            store.forgetLearnedWord("de", words[5], now = true)
            keyboard.suggest(request("ha", emptyList()))
            assertEquals(emptyList(), keyboard.mixPartners("en_qwerty"))
        } finally {
            keyboard.release()
        }
    }

    @Test
    fun aSwipedWordLearnedIntoAnotherLanguageOfTheMixIsTakenBackThere() {
        setup("en_qwerty", "hi_latn_qwerty")
        val hi = store.dictionary("hi-latn")
        hi.learnBigram("mujhe", "lagta", true, true) // seen once: pending
        provider.suggest(request("lagta", listOf("kal", "mujhe")))
        // swiped after "mujhe" in a Hinglish sentence: learned into Hinglish, its pair's second sighting keeps the pair
        provider.onSwipeWordCommitted("lagta", "mujhe", "en_qwerty")
        assertEquals(listOf("lagta"), hi.followersOf("mujhe").map { it.first })
        // replaced from the bar: what it taught Hinglish goes back
        provider.onSwipeWordReplaced("lagta", "mujhe", "en_qwerty")
        assertTrue(hi.followersOf("mujhe").none { it.first == "lagta" }, "${hi.followersOf("mujhe")}")
    }

    @Test
    fun aSwipedWordIsConfirmedInTheLanguageItIsLearnedInto() {
        setup("en_qwerty", "hi_latn_qwerty")
        provider.onLearnTouch(true)
        // a word the user taught both languages: Hinglish in Hinglish sentences, English with the setting off
        repeat(2) {
            provider.suggest(request("jhakkas", listOf("mujhe", "bahut")))
            provider.onWordCommitted("jhakkas", "bahut", "en_qwerty")
        }
        repeat(3) {
            provider.suggest(request("jhakkas", listOf("it", "was"), mix = false))
            provider.onWordCommitted("jhakkas", "was", "en_qwerty")
        }
        val en = store.dictionary("en")
        val hi = store.dictionary("hi-latn")
        assertTrue(en.isLearnedWord("jhakkas"), "learned into English")
        assertTrue(hi.isLearnedWord("jhakkas"), "learned into Hinglish")
        // the last question was about another place in the text (English); the word before the swipe is "bahut", in a
        // Hinglish sentence: the swipe is learned into Hinglish, and confirmed there too
        provider.suggest(request("the", listOf("i", "think", "that", "it", "is", "really", "good", "for")))
        provider.onSwipeWordCommitted("jhakkas", "bahut", "en_qwerty")
        val none = io.github.namanwtf.kaon.prediction.KeyNeighbours.NONE
        assertTrue(hi.isConfirmedWord("jhakkas", none) { false }, "confirmed where it was learned")
        assertFalse(en.isConfirmedWord("jhakkas", none) { false }, "and not in the other language")
    }

    @Test
    fun aWordOncePickedIsNoReasonToExpandShorthandOrToChangeAWordKeptAsTyped() {
        setup("en_qwerty", "hi_latn_qwerty")
        // the user tapped "mujhe" and "tho" on the bar once: the engines boost those words and mark them as the user's
        provider.suggest(request("mujhe", listOf("ok")))
        provider.onSuggestionPicked("mujhe", "ok", "en_qwerty")
        provider.suggest(request("tho", listOf("good")))
        provider.onSuggestionPicked("tho", "good", "en_qwerty")
        for (previous in listOf(emptyList(), listOf("ok"))) {
            assertTrue(provider.suggest(request("mjhe", previous)).none { it.autoCorrect && it.text.lowercase() == "mujhe" }, "mjhe after $previous")
        }
        assertNull(auto("toh", listOf("sounds", "good")))
    }

    @Test
    fun theLayoutsOwnKeptWordsFollowTheShorthandSetting() {
        // Hinglish takes English's "-" entries ("lol", "omg"): on the English layout they are English's, and with the
        // shorthand setting off they are corrected or not as with the setting of the mix off
        setup("en_qwerty", "hi_latn_qwerty")
        for (w in listOf("lol", "lmao", "lmfao", "rofl", "omg", "haha", "hahaha", "hehe", "xd", "lolz", "omgg")) {
            val off = provider.suggest(request(w, listOf("that", "was"), mix = false, shorthand = false)).firstOrNull { it.autoCorrect }?.text
            val on = provider.suggest(request(w, listOf("that", "was"), shorthand = false)).firstOrNull { it.autoCorrect }?.text
            assertEquals(off, on, w)
        }
    }

    @Test
    fun forgettingADictionaryWordLeavesAnotherLanguagesCorrectionsIntoItAlone() {
        setup("en_qwerty", "hi_latn_qwerty")
        provider.suggest(request("the", emptyList()))
        val hi = store.dictionary("hi-latn")
        repeat(2) { hi.learnCorrection("thw", "the") }
        assertEquals("the", hi.correctionFor("thw"))
        provider.forgetWord("the", "en_qwerty")
        assertEquals("the", hi.correctionFor("thw"), "Hinglish's own correction into \"the\" is kept")
    }

    @Test
    fun theWordBeforeHelpsTellAnEnglishSlipFromAWordOfAnotherLanguage() {
        // "they were" is an English pair: "wege" and "werd" after "they" are slips of "were", not German "wegen", "werden"
        setup("en_qwerty", "de_qwertz")
        typeGerman()
        assertEquals("were", auto("wege", listOf("that", "they")))
        assertEquals("were", auto("werd", listOf("because", "they")))
    }

    @Test
    fun englishContractionsAreNotMadeOfWordsOfAnotherLayout() {
        setup("fr_azerty", "en_qwerty")
        assertNull(auto("dont", listOf("la", "femme"), "fr_azerty"), "French \"dont\"")
        setup("de_qwertz", "en_qwerty")
        assertNull(auto("Im", emptyList(), "de_qwertz"), "German \"Im\"")
        assertNull(auto("im", listOf("ich", "bin"), "de_qwertz"))
        assertNull(auto("dont", listOf("ich"), "de_qwertz"))
        // on the English layout they are English rules, with another language on or not
        setup("en_qwerty", "fr_azerty")
        assertEquals("don't", auto("dont", listOf("please")))
        assertEquals("I'm", auto("im", emptyList()))
    }

    @Test
    fun aWordTheUserTaughtIsNeverCorrectedByAnotherLanguage() {
        setup("en_qwerty", "hi_latn_qwerty", "es_qwerty")
        // learned with the setting off (0.1.13): into English
        for (w in listOf("nahii", "holaa", "vamoss", "graciass")) repeat(2) {
            provider.suggest(request(w, listOf("hello"), mix = false))
            provider.onWordCommitted(w, "hello", "en_qwerty")
        }
        for (w in listOf("nahii", "holaa", "vamoss", "graciass")) {
            assertTrue(store.dictionary("en").isLearnedWord(w), w)
            for (ctx in listOf(listOf("mujhe", "lagta", "hai"), listOf("yo", "creo", "que"), listOf("I", "think"))) {
                assertNull(auto(w, ctx), "$w after $ctx")
            }
        }
    }

    @Test
    fun aSlipFixedByHandInAPartnersSentenceIsNotLearned() {
        setup("en_qwerty", "hi_latn_qwerty")
        val ctx = listOf("mujhe", "bahut")
        for (typo in listOf("acchs", "bhot")) {
            repeat(2) {
                provider.suggest(request(typo, ctx))
                provider.onWordCommitted(typo, "bahut", "en_qwerty")
                provider.onWordFixed(typo, "accha", "bahut", false, "en_qwerty", committed = true)
            }
            assertFalse(store.dictionary("hi-latn").isLearnedWord(typo), "$typo is no Hinglish word")
            assertFalse(store.dictionary("en").isLearnedWord(typo), "$typo is no English word")
        }
    }

    @Test
    fun theUseOfATaughtCorrectionIsCountedWhereThePairIs() {
        setup("en_qwerty", "hi_latn_qwerty")
        val en = store.dictionary("en")
        repeat(2) { en.learnCorrection("nhai", "nahi") }
        val before = weight(en, "nhai", "nahi")
        val bar = provider.suggest(request("nhai", listOf("mujhe", "pata")))
        assertTrue(bar.any { it.autoCorrect && it.text == "nahi" }, bar.toString())
        provider.onWordCommitted("nahi", "pata", "en_qwerty")
        assertTrue(weight(en, "nhai", "nahi") > before, "the English pair was used")
        assertFalse(store.dictionary("hi-latn").hasCorrection("nhai", "nahi"))
    }

    @Test
    fun aTaughtCorrectionWorksAfterAnElidedArticle() {
        setup("fr_azerty", "en_qwerty")
        repeat(3) { store.dictionary("fr").learnCorrection("qzrtx", "maison") }
        val r = SuggestionRequest("l'qzrtx", listOf("je", "vois"), "fr_azerty", "fr-FR", 3, spatial = true, mixLanguages = true, shorthand = true, learnCorrections = true)
        val bar = provider.suggest(r)
        assertTrue(bar.any { it.autoCorrect && it.text == "l'maison" }, bar.toString())
        // the same as with the setting off
        assertEquals(provider.suggest(r.copy(mixLanguages = false)).firstOrNull { it.autoCorrect }?.text, "l'maison")
    }

    @Test
    fun anUndoneCorrectionAfterAnElidedArticleIsNotMadeAgain() {
        setup("fr_azerty", "en_qwerty")
        val r = SuggestionRequest("l'hmome", listOf("je", "vois"), "fr_azerty", "fr-FR", 3, spatial = true, mixLanguages = true, learnCorrections = true)
        val made = provider.suggest(r).firstOrNull { it.autoCorrect }?.text
        assertEquals("l'homme", made)
        provider.onAutoCorrectRejected("l'hmome", "l'homme", "fr_azerty")
        assertNull(provider.suggest(r).firstOrNull { it.autoCorrect })
    }

    @Test
    fun whileAWordIsTypedTheSentenceDecidesItsLanguage() {
        setup("en_qwerty", "es_qwerty")
        val ctx = listOf("I", "want", "to")
        for (prefix in listOf("en", "de", "la", "con", "se")) {
            provider.suggest(request(prefix, ctx))
            assertEquals("en", provider.currentLanguage(), prefix)
            assertFalse(provider.isOtherLanguageWord(prefix, ctx, "en_qwerty", finished = false), prefix)
        }
        // a finished word is judged by itself too
        assertTrue(provider.isOtherLanguageWord("gracias", ctx, "en_qwerty", finished = true))
        // a Spanish sentence
        provider.suggest(request("pla", listOf("vamos", "a", "la")))
        assertEquals("es", provider.currentLanguage())
    }

    @Test
    fun aNewFieldStartsWithNothingJudged() {
        setup("en_qwerty", "hi_latn_qwerty")
        provider.suggest(request("", listOf("mujhe", "lagta")))
        assertEquals("hi-latn", provider.currentLanguage())
        provider.onInputStarted("en_qwerty", false)
        assertNull(provider.currentLanguage())
        provider.suggest(request("", listOf("mujhe", "lagta")))
        provider.release()
        assertNull(provider.currentLanguage())
    }

    @Test
    fun theLanguagesTypedAtOnceAreTheOnesInMemory() {
        setup("en_qwerty", "hi_latn_qwerty", "ru_jcuken")
        provider.onMixLanguages(true)
        provider.suggest(request("a", emptyList()))
        assertEquals(listOf("hi-latn"), provider.mixPartners("en_qwerty"))
        // a layout switched to, before its dictionaries are in: the languages it will mix (the space bar does not change later)
        assertEquals(listOf("en"), provider.mixPartners("hi_latn_qwerty"))
        provider.onMixLanguages(false)
        assertEquals(emptyList(), provider.mixPartners("en_qwerty"))
        provider.onMixLanguages(true)
        provider.onEnabledLanguages(listOf("en_qwerty"))
        provider.suggest(request("a", emptyList()))
        assertEquals(emptyList(), provider.mixPartners("en_qwerty"))
    }

    @Test
    fun withTheSettingOffForgetIsAsIn0113() {
        setup("en_qwerty", "hi_latn_qwerty")
        provider.onMixLanguages(false)
        // the same word learned on the Hinglish layout and on the English one, the setting never on
        for (layout in listOf("hi_latn_qwerty", "en_qwerty")) {
            provider.onInputStarted(layout, false)
            repeat(3) {
                provider.suggest(request("jhakkas", listOf("bahut"), layout = layout, mix = false))
                provider.onWordCommitted("jhakkas", "bahut", layout)
            }
        }
        assertTrue(store.dictionary("hi-latn").isLearnedWord("jhakkas"))
        assertTrue(store.dictionary("en").isLearnedWord("jhakkas"))
        // forgotten on the English layout: gone from English only, Hinglish keeps its own word
        assertTrue(provider.forgetWord("jhakkas", "en_qwerty"))
        assertFalse(store.dictionary("en").isLearnedWord("jhakkas"))
        assertTrue(store.dictionary("hi-latn").isLearnedWord("jhakkas"))
    }

    @Test
    fun withTheSettingOnForgetTakesTheWordFromEveryLanguageOfTheMix() {
        setup("en_qwerty", "hi_latn_qwerty")
        repeat(2) {
            provider.suggest(request("jhakkas", listOf("mujhe", "bahut")))
            provider.onWordCommitted("jhakkas", "bahut", "en_qwerty")
        }
        assertTrue(store.dictionary("hi-latn").isLearnedWord("jhakkas"))
        assertTrue(provider.forgetWord("jhakkas", "en_qwerty"))
        assertFalse(store.dictionary("hi-latn").isLearnedWord("jhakkas"))
    }

    @Test
    fun withTheSettingOnForgetLooksAtEveryLanguageOfTheSameLettersNotOnlyTheFirstTwo() {
        // German switched on but not typed: the mix is French and Spanish, while German and French come first in the list
        setup("en_qwerty", "de_qwertz", "fr_azerty", "es_qwerty")
        provider.onMixLanguages(true)
        assertEquals(listOf("fr", "es"), provider.mixPartners("en_qwerty"))
        repeat(2) {
            provider.suggest(request("flurbito", listOf("pero", "estoy", "muy")))
            provider.onWordCommitted("flurbito", "muy", "en_qwerty")
        }
        assertTrue(store.dictionary("es").isLearnedWord("flurbito"), "learned into Spanish")
        assertTrue(provider.forgetWord("flurbito", "en_qwerty"))
        assertFalse(store.dictionary("es").isLearnedWord("flurbito"))
    }

    @Test
    fun forgetDropsAWordTaughtToALanguageNotReadYetWithoutReadingItsFile() {
        // an earlier session taught Italian a word, and a correction into one of Italian's own words
        val italian = store.dictionary("it")
        italian.learnPick("zorblatto", false)
        repeat(2) { italian.learnCorrection("cioa", "ciao") }
        store.changed("it")
        store.saveNow()
        assertTrue(italian.isLearnedWord("zorblatto"))
        assertTrue(("cioa" to "ciao") in italian.correctionPairs())
        var itReads = 0
        fun freshStore(scheduler: PredictionTestSupport.ManualScheduler) = UserDictionaryStore(storeDir, scheduler, 30_000L, readBytes = { f ->
            if (f.name.contains("_it.")) itReads++
            f.readBytes()
        })
        fun keyboardOn(s: UserDictionaryStore) = PredictionTestSupport.provider(s, KdicDictionaries(PredictionTestSupport.source)).also { k ->
            // Italian last, outside what the mix and spatial auto-correct hold
            k.onEnabledLanguages(listOf("en_qwerty", "de_qwertz", "fr_azerty", "es_qwerty", "it_qwerty"))
            k.onCarefulCorrection(false)
            k.onMixLanguages(true)
            k.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            k.onInputStarted("en_qwerty", false)
            k.suggest(request("ciao", listOf("the")))
        }

        // forgotten on the English layout, Italian's file not read this session
        val scheduler = PredictionTestSupport.ManualScheduler()
        val fresh = freshStore(scheduler)
        val keyboard = keyboardOn(fresh)
        try {
            assertFalse(fresh.isRead("it"))
            keyboard.forgetWord("zorblatto", "en_qwerty")
            keyboard.forgetWord("ciao", "en_qwerty")
            scheduler.runQueued()
            assertEquals(0, itReads, "nothing read for Italian on the press")
            // read later in the session: the word stays gone, Italian's own correction into "ciao" stays
            val later = fresh.dictionary("it")
            assertFalse(later.isLearnedWord("zorblatto"))
            assertTrue(("cioa" to "ciao") in later.correctionPairs())
            fresh.saveNow()
            assertFalse(freshStore(PredictionTestSupport.ManualScheduler()).dictionary("it").isLearnedWord("zorblatto"), "gone from the file")
        } finally {
            keyboard.release()
        }
    }

    @Test
    fun aWordForgottenFromALanguageNeverReadIsDroppedFromItsFileAtTheNextSave() {
        val italian = store.dictionary("it")
        italian.learnPick("zorblatto", false)
        store.changed("it")
        store.saveNow()
        val scheduler = PredictionTestSupport.ManualScheduler()
        val fresh = UserDictionaryStore(storeDir, scheduler, 30_000L)
        val keyboard = PredictionTestSupport.provider(fresh, KdicDictionaries(PredictionTestSupport.source))
        try {
            keyboard.onEnabledLanguages(listOf("en_qwerty", "de_qwertz", "fr_azerty", "es_qwerty", "it_qwerty"))
            keyboard.onCarefulCorrection(false)
            keyboard.onMixLanguages(true)
            keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            keyboard.onInputStarted("en_qwerty", false)
            keyboard.suggest(request("ciao", listOf("the")))
            keyboard.forgetWord("zorblatto", "en_qwerty")
            // Italian never read this session: the save (in the background) drops it from the file, and keeps nothing
            scheduler.runQueued()
            fresh.saveNow()
            assertFalse(fresh.isRead("it"))
            assertFalse(PredictionTestSupport.store(storeDir).dictionary("it").isLearnedWord("zorblatto"))
        } finally {
            keyboard.release()
        }
    }

    @Test
    fun withTheSettingOffForgetNotesNothingForAnotherLanguage() {
        store.dictionary("it").learnPick("zorblatto", false)
        store.changed("it")
        store.saveNow()
        var itReads = 0
        val scheduler = PredictionTestSupport.ManualScheduler()
        val fresh = UserDictionaryStore(storeDir, scheduler, 30_000L, readBytes = { f ->
            if (f.name.contains("_it.")) itReads++
            f.readBytes()
        })
        val keyboard = PredictionTestSupport.provider(fresh, KdicDictionaries(PredictionTestSupport.source))
        try {
            keyboard.onEnabledLanguages(listOf("en_qwerty", "de_qwertz", "fr_azerty", "es_qwerty", "it_qwerty"))
            keyboard.onCarefulCorrection(false)
            keyboard.onMixLanguages(false)
            keyboard.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            keyboard.onInputStarted("en_qwerty", false)
            keyboard.suggest(request("ciao", listOf("the"), mix = false))
            keyboard.forgetWord("zorblatto", "en_qwerty")
            fresh.saveInBackground()
            scheduler.runAll()
            fresh.saveNow()
            assertEquals(0, itReads, "Italian's file is not touched")
            assertTrue(PredictionTestSupport.store(storeDir).dictionary("it").isLearnedWord("zorblatto"), "Italian keeps its word, as before")
        } finally {
            keyboard.release()
        }
    }

    private fun weight(u: UserDictionary, typed: String, meant: String): Float {
        val field = UserDictionary::class.java.getDeclaredField("fixes").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val fixes = field.get(u) as Map<String, Map<String, Any>>
        val fix = fixes.getValue(typed).getValue(meant)
        return fix.javaClass.getDeclaredField("weight").apply { isAccessible = true }.getFloat(fix)
    }
}
