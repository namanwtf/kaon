package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.PredictionTestSupport.request
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.prediction.MixConfig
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

    /** A keyboard just started (or just switched): the loads are queued in [ex] and have not run. */
    private fun startedKeyboard(ex: Held, layout: String = "en_qwerty", incognito: Boolean = false): KdicSuggestionProvider {
        val k = KdicSuggestionProvider(dicts, store, loadOnCaller = false, executorFactory = { ex })
        k.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
        k.onLetterKeys(PredictionTestSupport.keys(layout))
        k.onInputStarted(layout, incognito)
        return k
    }

    /** Typed and committed with the bar as it is while loading: the typed word only. */
    private fun typeWhileLoading(k: KdicSuggestionProvider, words: List<String>, layout: String = "en_qwerty", incognito: Boolean = false) {
        var prev: String? = null
        for (w in words) {
            assertEquals(listOf(w), k.suggest(request(w, listOfNotNull(prev), language = layout, incognito = incognito)).map { it.text }, "still loading")
            k.onWordCommitted(w, prev, layout)
            prev = w
        }
    }

    @Test
    fun wordsTypedBeforeTheLoadRunsAreLearnedAfterItInTheOrderTyped() {
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            typeWhileLoading(k, listOf("zorblax", "zorblax", "the", "zorblax", "the", "zorblax"))
            assertEquals(0, store.dictionary("en").wordCount, "nothing learned before the dictionary is held")
            ex.runAll()
            k.suggest(request("")) // the keyboard asks again once the load is done
            val en = store.dictionary("en")
            assertTrue(en.isLearnedWord("zorblax"))
            // the pair learned as typed: "the zorblax" seen twice, after "zorblax" was learned
            assertTrue(en.followersOf("the").any { it.first == "zorblax" }, "${en.followersOf("the")}")
            // and not learned twice: committing on afterwards counts on from there
            assertEquals(1, en.wordCount)
        } finally {
            k.release()
        }
    }

    @Test
    fun wordsTypedRightAfterASwitchAreLearnedInTheLanguageSwitchedTo() {
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            ex.runAll()
            k.onLetterKeys(PredictionTestSupport.keys("de_qwertz"))
            k.onInputStarted("de_qwertz", false)
            typeWhileLoading(k, listOf("qzxwort", "qzxwort"), layout = "de_qwertz")
            ex.runAll()
            k.suggest(request("", language = "de_qwertz"))
            assertTrue(store.dictionary("de").isLearnedWord("qzxwort"))
            assertFalse(store.dictionary("en").isLearnedWord("qzxwort"))
        } finally {
            k.release()
        }
    }

    @Test
    fun aPasswordFieldsWordsAreNeverKeptAndItDropsWhatWaited() {
        val ex = Held()
        val k = startedKeyboard(ex, incognito = true) // a password field (no learning): its provider is told incognito
        try {
            typeWhileLoading(k, listOf("hunter2x", "hunter2x", "zorblax", "zorblax"), incognito = true)
            // a plain field next: nothing of the password field is learned
            k.onInputStarted("en_qwerty", false)
            typeWhileLoading(k, listOf("flurbo", "flurbo"))
            // then a password field again before the load ran: what waited from the plain field goes too
            k.onInputStarted("en_qwerty", true)
            ex.runAll()
            k.onInputStarted("en_qwerty", false)
            k.suggest(request(""))
            val en = store.dictionary("en")
            assertEquals(0, en.wordCount, "${en.learnedWords()}")
        } finally {
            k.release()
        }
    }

    @Test
    fun clearingEverythingLearnedDropsTheWordsWaitingForTheLoad() {
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            typeWhileLoading(k, listOf("zorblax", "zorblax"))
            store.clearAll()
            ex.runAll()
            k.suggest(request(""))
            assertFalse(store.dictionary("en").isLearnedWord("zorblax"))
        } finally {
            k.release()
        }
    }

    @Test
    fun aWordForgottenWhileItWaitedIsNotLearned() {
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            typeWhileLoading(k, listOf("zorblax", "zorblax", "flurbo", "flurbo"))
            k.forgetWord("zorblax", "en_qwerty") // a long press on the typed word, still loading
            ex.runAll()
            k.suggest(request(""))
            val en = store.dictionary("en")
            assertFalse(en.isLearnedWord("zorblax"))
            assertTrue(en.isLearnedWord("flurbo"))
        } finally {
            k.release()
        }
    }

    @Test
    fun aForgetThatRemovesNothingKeepsTheWaitingWords() {
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            typeWhileLoading(k, listOf("zorblax", "zorblax"))
            // a long press on a word that was never learned, nor waits: nothing was removed
            assertFalse(k.forgetWord("flurbo", "en_qwerty"))
            assertFalse(store.forgetLearnedWord("en", "flurbo"))
            ex.runAll()
            k.suggest(request(""))
            assertTrue(store.dictionary("en").isLearnedWord("zorblax"))
        } finally {
            k.release()
        }
    }

    @Test
    fun atMost64WordsWaitTheFirstOnes() {
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            val words = (0 until 40).map { "zq" + ('a' + it / 26) + ('a' + it % 26) + "lex" }
            typeWhileLoading(k, words.flatMap { listOf(it, it) }) // 80 commits
            ex.runAll()
            k.suggest(request(""))
            val en = store.dictionary("en")
            assertEquals(32, en.wordCount, "the first 64 commits: 32 words seen twice")
            assertTrue(en.isLearnedWord(words[31]))
            assertFalse(en.isLearnedWord(words[32]))
        } finally {
            k.release()
        }
    }

    @Test
    fun aTypoCommittedWhileLoadingAndFixedByHandIsNotLearned() {
        store.dictionary("en").learnTypedWord("teh", false) // seen once before: one more sighting would make it a word
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            typeWhileLoading(k, listOf("teh"))
            // backspaced into and fixed by hand, still loading
            k.onWordFixed("teh", "the", null, false, "en_qwerty", committed = true)
            k.onWordCommitted("the", null, "en_qwerty")
            ex.runAll()
            k.suggest(request(""))
            assertFalse(store.dictionary("en").isLearnedWord("teh"))
        } finally {
            k.release()
        }
    }

    @Test
    fun withSuggestionsAndAutoCorrectOffWordsTypedWhileTheKeysChangedDuringTheLoadAreLearnedOnceTheRebuildLands() {
        val base = PredictionTestSupport.keys("en_qwerty")
        // the keyboard laid out again (other letters on the keys) while the load runs: the engine is built with the old keys
        val relaid = LetterKeyGeometry(base.letters.reversed(), base.left, base.top, base.right, base.bottom, base.viewWidth, base.viewHeight, base.layoutId)
        var keyboard: KdicSuggestionProvider? = null
        val source = object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String): java.io.InputStream {
                if (language == "en") keyboard?.onLetterKeys(relaid)
                return PredictionTestSupport.source.open(language)
            }
        }
        val ex = Held()
        val k = KdicSuggestionProvider(KdicDictionaries(source), store, loadOnCaller = false, executorFactory = { ex })
        keyboard = k
        var loads = 0
        k.setReadyListener { loads++ } // the service posts to the main thread and calls onLoadDone (below)
        val logic = InputLogic(k, object : InputLogic.Listener {
            override fun onSuggestions(candidates: List<Candidate>) = Unit
            override fun onAutoShift(shift: AutoShift) = Unit
        })
        logic.config.suggestions = false
        logic.config.autoCorrect = false
        try {
            k.onEnabledLanguages(listOf("en_qwerty"))
            k.onLetterKeys(base)
            logic.startInput(FakeTextEditor(), InputProfile.from(android.text.InputType.TYPE_CLASS_TEXT, android.view.inputmethod.EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
            for (ch in "zorblax zorblax ") if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
            assertEquals(2, k.pendingWordCount)
            ex.runAll()
            assertEquals(1, loads)
            k.onLoadDone()
            assertFalse(store.dictionary("en").isLearnedWord("zorblax"), "not with the engine of the old keys")
            assertEquals(1, ex.tasks.size, "the rebuild is asked for, though the bar never asks")
            ex.runAll()
            assertEquals(2, loads)
            k.onLoadDone()
            assertTrue(store.dictionary("en").isLearnedWord("zorblax"))
            assertEquals(0, k.pendingWordCount)
        } finally {
            k.release()
        }
    }

    @Test
    fun askedAgainTheMomentItIsToldTheKeyboardGetsTheRebuildForTheKeysLaidOutDuringTheLoad() {
        val base = PredictionTestSupport.keys("en_qwerty")
        // the keyboard laid out again while the load runs (the field restarted): the engine is built with the old keys
        val relaid = LetterKeyGeometry(base.letters.reversed(), base.left, base.top, base.right, base.bottom, base.viewWidth, base.viewHeight, base.layoutId)
        var keyboard: KdicSuggestionProvider? = null
        var relayouts = 0
        val source = object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String): java.io.InputStream {
                if (language == "en" && relayouts++ == 0) keyboard?.onLetterKeys(relaid)
                return PredictionTestSupport.source.open(language)
            }
        }
        val ex = Held()
        val k = KdicSuggestionProvider(KdicDictionaries(source), store, loadOnCaller = false, executorFactory = { ex })
        keyboard = k
        var loads = 0
        val offered = ArrayList<Int>()
        // told, the keyboard asks again at once: on a phone the main thread can get there before the load is marked over
        k.setReadyListener {
            loads++
            offered += k.suggest(request("th")).size
        }
        try {
            k.onEnabledLanguages(listOf("en_qwerty"))
            k.onLetterKeys(base)
            ex.runAll()
            assertEquals(2, loads, "the question asked on being told starts the load with the keys on screen ($offered)")
            assertTrue(offered.last() > 1, "words once it is built: $offered")
            assertEquals(0, ex.tasks.size)
        } finally {
            k.release()
        }
    }

    @Test
    fun anotherLayoutsStaleEngineIsNotRebuiltWhileTheUserTypesOnThisOne() {
        var keyboard: KdicSuggestionProvider? = null
        // the switch to German comes while the English load runs: English's engine lands built for keys no longer on screen
        val source = object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String): java.io.InputStream {
                if (language == "en") keyboard?.let {
                    it.onLetterKeys(PredictionTestSupport.keys("de_qwertz"))
                    it.onInputStarted("de_qwertz", false)
                }
                return PredictionTestSupport.source.open(language)
            }
        }
        val ex = Held()
        val d = KdicDictionaries(source)
        val k = KdicSuggestionProvider(d, store, loadOnCaller = false, executorFactory = { ex })
        try {
            k.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
            k.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            k.onInputStarted("en_qwerty", false)
            typeWhileLoading(k, listOf("zorblax", "zorblax"))
            keyboard = k
            ex.tasks.removeAt(0).run() // English's load: the switch to German queues German's after it
            k.onLoadDone() // English's engine is there (the ready listener), stale
            assertEquals(1, ex.tasks.size, "German's load only: English's is not queued again while German is typed")
            ex.runAll()
            k.onLoadDone()
            assertTrue(k.suggest(SuggestionRequest("hau", emptyList(), "de_qwertz", "de-DE", 3)).size > 1, "German's bar")
            assertNotNull(d.peek("de_qwertz"), "German's dictionary in use")
            assertEquals(2, k.pendingWordCount, "English's words wait for English")
            assertFalse(store.dictionary("en").isLearnedWord("zorblax"))
        } finally {
            k.release()
        }
    }

    @Test
    fun withSeveralLanguagesAtOnceAGermanWordTypedBeforeTheEngineIsBuiltWithNothingWaitingIsLearnedAsGerman() {
        val ex = Held()
        val k = KdicSuggestionProvider(dicts, store, loadOnCaller = false, mixConfig = MixConfig(typedFirst = emptySet()), executorFactory = { ex })
        try {
            k.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
            k.onMixLanguages(true)
            k.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            k.onInputStarted("en_qwerty", false)
            // the English dictionary is read but the engine (the mix) is not built yet, and nothing waits
            assertNotNull(dicts.get("en_qwerty"))
            assertEquals(0, k.pendingWordCount)
            var prev: String? = null
            for (w in listOf("ich", "habe", "qzxwort", "ich", "habe", "qzxwort")) {
                k.onWordCommitted(w, prev, "en_qwerty")
                prev = w
            }
            assertFalse(store.dictionary("en").isLearnedWord("qzxwort"), "not learned without the mix's judgement")
            ex.runAll()
            k.onLoadDone()
            assertEquals(0, k.pendingWordCount)
            assertTrue(store.dictionary("de").isLearnedWord("qzxwort"), "learned as German")
            assertFalse(store.dictionary("en").isLearnedWord("qzxwort"))
        } finally {
            k.release()
        }
    }

    @Test
    fun aSwipeWhileTypedWordsWaitIsNotLearnedThoughTheLoadLandsBeforeItIsReplaced() {
        store.dictionary("en").learnTypedWord("zorblax", false) // seen once before: one more use would make it a word
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            typeWhileLoading(k, listOf("flurbo", "flurbo"))
            k.onSwipeWordCommitted("zorblax", "flurbo", "en_qwerty")
            ex.runAll()
            k.suggest(request("")) // the load lands, and the bar asks again, before the user taps the alternative
            k.onSwipeWordReplaced("zorblax", "flurbo", "en_qwerty")
            val en = store.dictionary("en")
            assertTrue(en.isLearnedWord("flurbo"))
            assertFalse(en.isLearnedWord("zorblax"))
            assertEquals(0, k.pendingWordCount)
        } finally {
            k.release()
        }
    }

    @Test
    fun aSwipedWordReplacedWhileLoadingIsNotLearned() {
        store.dictionary("en").learnTypedWord("zorblax", false)
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            k.onSwipeWordCommitted("zorblax", "the", "en_qwerty")
            k.onSwipeWordReplaced("zorblax", "the", "en_qwerty") // another word of the bar in its place
            k.onWordCommitted("flurbo", "the", "en_qwerty")
            k.onWordCommitted("flurbo", "the", "en_qwerty")
            ex.runAll()
            k.suggest(request(""))
            val en = store.dictionary("en")
            assertFalse(en.isLearnedWord("zorblax"))
            assertTrue(en.isLearnedWord("flurbo"))
        } finally {
            k.release()
        }
    }

    @Test
    fun wordsTypedBeforeASwitchWaitForTheirOwnLayoutsEngineNotTheDictionaryHeldForAnother() {
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            typeWhileLoading(k, listOf("zorblax", "zorblax"))
            // to German before the English load ran: both loads run, German's last, and with spatial auto-correct on (the
            // default) English stays held next to it as another language: still not the engine the words are judged by
            k.onLetterKeys(PredictionTestSupport.keys("de_qwertz"))
            k.onInputStarted("de_qwertz", false)
            val german = SuggestionRequest("ha", emptyList(), "de_qwertz", "de-DE", 3, spatial = true)
            k.suggest(german)
            ex.runAll()
            k.suggest(german)
            assertFalse(store.dictionary("en").isLearnedWord("zorblax"), "not learned while typing on German")
            assertEquals(2, k.pendingWordCount)
            // back to English: learned once its engine is built
            k.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            k.onInputStarted("en_qwerty", false)
            val english = SuggestionRequest("", emptyList(), "en_qwerty", "en-US", 3, spatial = true)
            k.suggest(english)
            ex.runAll()
            k.suggest(english)
            assertTrue(store.dictionary("en").isLearnedWord("zorblax"))
            assertEquals(0, k.pendingWordCount)
        } finally {
            k.release()
        }
    }

    @Test
    fun withSeveralLanguagesAtOnceGermanWordsTypedBeforeTheEngineIsBuiltAreLearnedAsGerman() {
        val ex = Held()
        // German in the mix from the start (not only once typed), so the engine built is English and German at once
        val k = KdicSuggestionProvider(dicts, store, loadOnCaller = false, mixConfig = MixConfig(typedFirst = emptySet()), executorFactory = { ex })
        fun mixed(typed: String, previous: String?) =
            SuggestionRequest(typed, listOfNotNull(previous), "en_qwerty", "en-US", 3, spatial = true, mixLanguages = true)
        try {
            k.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
            k.onMixLanguages(true)
            k.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            k.onInputStarted("en_qwerty", false)
            val words = listOf("ich", "habe", "qzxwort", "ich", "habe", "qzxwort")
            var prev: String? = null
            for (w in words) {
                assertEquals(listOf(w), k.suggest(mixed(w, prev)).map { it.text }, "still loading")
                k.onWordCommitted(w, prev, "en_qwerty")
                prev = w
            }
            // the background load has read the English dictionary but not built the engine (the mix) yet, and a word is
            // committed in that moment: none of them is learned as English for want of the mix
            assertNotNull(dicts.get("en_qwerty"))
            k.onWordCommitted("habe", "ich", "en_qwerty")
            assertFalse(store.dictionary("en").isLearnedWord("qzxwort"), "not judged without the mix")
            ex.runAll()
            k.suggest(mixed("", "habe"))
            assertEquals(listOf("de"), k.mixPartners("en_qwerty"))
            assertEquals(0, k.pendingWordCount)
            assertTrue(store.dictionary("de").isLearnedWord("qzxwort"), "learned as German")
            assertFalse(store.dictionary("en").isLearnedWord("qzxwort"))
        } finally {
            k.release()
        }
    }

    @Test
    fun aTypoFixedByHandRightAfterAQuickSwitchBackIsNotLearned() {
        store.dictionary("en").learnTypedWord("teh", false) // seen once before: one more sighting would make it a word
        val ex = Held()
        val k = startedKeyboard(ex)
        val english = SuggestionRequest("", emptyList(), "en_qwerty", "en-US", 3, spatial = true)
        val german = SuggestionRequest("ha", emptyList(), "de_qwertz", "de-DE", 3, spatial = true)
        try {
            k.suggest(english)
            ex.runAll()
            // English to German (English stays held next to it as another language) and straight back: English's load queued
            k.onLetterKeys(PredictionTestSupport.keys("de_qwertz"))
            k.onInputStarted("de_qwertz", false)
            k.suggest(german)
            ex.runAll()
            k.suggest(german)
            k.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            k.onInputStarted("en_qwerty", false)
            k.suggest(SuggestionRequest("teh", emptyList(), "en_qwerty", "en-US", 3, spatial = true))
            k.onWordCommitted("teh", null, "en_qwerty")
            k.suggest(english)
            // backspaced into and fixed by hand, the load still queued
            k.onWordFixed("teh", "the", null, false, "en_qwerty", committed = true)
            k.onWordCommitted("the", null, "en_qwerty")
            ex.runAll()
            k.suggest(english)
            assertFalse(store.dictionary("en").isLearnedWord("teh"))
            assertEquals(0, k.pendingWordCount)
        } finally {
            k.release()
        }
    }

    @Test
    fun hidingTheKeyboardBeforeTheLoadEndsDropsTheWaitingWords() {
        val ex = Held()
        val k = startedKeyboard(ex)
        try {
            typeWhileLoading(k, listOf("zorblax", "zorblax"))
            k.onHidden()
            assertEquals(0, k.pendingWordCount)
            ex.runAll()
            k.onInputStarted("en_qwerty", false)
            k.suggest(request(""))
            assertFalse(store.dictionary("en").isLearnedWord("zorblax"))
        } finally {
            k.release()
        }
    }

    @Test
    fun wordsWaitingForADictionaryThatFailsToLoadAreDropped() {
        val broken = object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String): java.io.InputStream =
                if (language == "en") throw java.io.IOException("damaged") else PredictionTestSupport.source.open(language)
        }
        val ex = Held()
        val k = KdicSuggestionProvider(KdicDictionaries(broken), store, loadOnCaller = false, executorFactory = { ex })
        try {
            k.onEnabledLanguages(listOf("en_qwerty"))
            k.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            k.onInputStarted("en_qwerty", false)
            typeWhileLoading(k, listOf("zorblax", "zorblax"))
            assertEquals(2, k.pendingWordCount)
            ex.runAll() // the file cannot be read
            k.suggest(request("zo"))
            assertEquals(0, k.pendingWordCount, "not kept, and not tried again on every word")
        } finally {
            k.release()
        }
    }

    @Test
    fun forgettingAWaitingWordAlsoForgetsThePairsStartingFromItAndMatchesItsLearnedForm() {
        // a name the user writes ("Arunix", learned with its capital), with "Learn names" on
        repeat(2) { store.dictionary("en").learnTypedWord("Arunix", false) }
        val ex = Held()
        val k = startedKeyboard(ex)
        k.onLearnNames(true)
        try {
            typeWhileLoading(k, listOf("zorblax", "Arunix", "flurbo", "zorblax", "Arunix", "flurbo"))
            assertTrue(k.forgetWord("zorblax", "en_qwerty"), "a waiting word was forgotten")
            ex.runAll()
            k.suggest(request(""))
            val en = store.dictionary("en")
            assertFalse(en.isLearnedWord("zorblax"))
            assertTrue(en.isLearnedWord("flurbo"))
            assertTrue(en.followersOf("zorblax").isEmpty(), "no pair from the forgotten word")
            assertTrue(en.namesAfter("zorblax", 3).isEmpty(), "no name learned after the forgotten word: ${en.namesAfter("zorblax", 3)}")
        } finally {
            k.release()
        }
        // French, where "d'Arunix" is learned as "Arunix": forgetting the learned form takes the waiting word too
        val ex2 = Held()
        val f = KdicSuggestionProvider(dicts, store, loadOnCaller = false, executorFactory = { ex2 })
        try {
            f.onEnabledLanguages(listOf("fr_azerty"))
            f.onLetterKeys(PredictionTestSupport.keys("fr_azerty"))
            f.onInputStarted("fr_azerty", false)
            f.onWordCommitted("d'zorblix", null, "fr_azerty")
            f.onWordCommitted("d'zorblix", null, "fr_azerty")
            assertEquals(2, f.pendingWordCount)
            assertTrue(f.forgetWord("Zorblix", "fr_azerty"))
            assertEquals(0, f.pendingWordCount)
        } finally {
            f.release()
        }
    }

    @Test
    fun wordsLearnedFromTheWaitingListInTheMomentEverythingIsClearedDoNotComeBack() {
        // a clear from Settings (another thread): the learned data is gone, and before the keyboard hears of it, the
        // keyboard's thread learns the waiting words (here: a listener told first does that, at exactly that moment)
        var keyboard: KdicSuggestionProvider? = null
        store.addClearListener(object : UserDictionaryStore.ClearListener {
            override fun onForgotten(word: String) = Unit
            override fun onClearedAll() {
                keyboard?.suggest(request(""))
            }
        })
        val ex = Held()
        val k = startedKeyboard(ex)
        keyboard = k
        try {
            typeWhileLoading(k, listOf("zorblax", "zorblax"))
            ex.runAll()
            store.clearAll()
            assertFalse(store.dictionary("en").isLearnedWord("zorblax"), "typed before everything was cleared")
            assertEquals(0, k.pendingWordCount)
        } finally {
            k.release()
        }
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
