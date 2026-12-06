package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.prediction.KdicDictionary
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The 0.1.6 prediction features through the real provider, the real dictionaries and the typing logic: undone corrections are
 * remembered, words typed lately are boosted, a word of another enabled language is left alone, code is not auto-corrected.
 */
class PredictFeaturesTest {
    private val scheduler = PredictionTestSupport.ManualScheduler()
    private val dir = PredictionTestSupport.tempDir()
    private val store = PredictionTestSupport.store(dir, scheduler)
    private val dicts = KdicDictionaries(PredictionTestSupport.source)
    private val provider = PredictionTestSupport.provider(store, dicts)

    @AfterTest
    fun tearDown() = provider.release()

    private fun texts(list: List<Candidate>) = list.map { it.text }

    /** A request with Careful auto-correct on: these tests are about the 0.1.6 behaviour (the setting is off by default). */
    private fun request(
        composing: String,
        previous: List<String> = emptyList(),
        language: String = "en_qwerty",
        incognito: Boolean = false,
        autoCorrect: Boolean = true,
    ) = SuggestionRequest(composing, previous, language, "en-US", 3, incognito, autoCorrect, careful = true)

    // ---- undone corrections ----

    @Test
    fun anUndoneCorrectionIsRememberedAndNotMadeAgain() {
        assertTrue(provider.suggest(request("teh")).any { it.autoCorrect && it.text == "the" })
        provider.onAutoCorrectRejected("teh", "the", "en_qwerty")
        val again = provider.suggest(request("teh"))
        assertTrue(again.none { it.autoCorrect }, again.toString())
        assertTrue("the" in texts(again), "still offered on the strip")
        assertTrue(provider.suggest(request("wiht")).any { it.autoCorrect }, "another typo is still corrected")
    }

    @Test
    fun theMemorySurvivesARestartAndIsClearedWithTheLearnedData() {
        provider.suggest(request("x"))
        provider.onAutoCorrectRejected("teh", "the", "en_qwerty")
        store.saveNow()
        val second = PredictionTestSupport.store(dir, PredictionTestSupport.ManualScheduler())
        assertTrue(second.dictionary("en").isReverted("teh", "the"))
        store.clearAll()
        assertFalse(store.dictionary("en").isReverted("teh", "the"))
        assertTrue(provider.suggest(request("teh")).any { it.autoCorrect })
        assertFalse(PredictionTestSupport.store(dir, PredictionTestSupport.ManualScheduler()).dictionary("en").isReverted("teh", "the"))
    }

    @Test
    fun nothingIsRememberedInIncognitoFields() {
        provider.suggest(request("x"))
        provider.onInputStarted("en_qwerty", incognito = true)
        provider.onAutoCorrectRejected("teh", "the", "en_qwerty")
        assertEquals(0, store.dictionary("en").revertedCount)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun anUndoneCapitalisationIsRememberedToo() {
        assertTrue(provider.suggest(request("paris", previous = listOf("to"))).any { it.autoCorrect && it.text == "Paris" })
        provider.onAutoCorrectRejected("paris", "Paris", "en_qwerty")
        assertTrue(provider.suggest(request("paris", previous = listOf("to"))).none { it.autoCorrect })
    }

    // ---- typing it for real ----

    private class Sink : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private var now = 10_000L
    private val logic = InputLogic(provider, Sink()) { now }
    private val ed = FakeTextEditor()

    private fun start(careful: Boolean = true) {
        logic.config.carefulCorrection = careful
        provider.onInputStarted("en_qwerty", false)
        provider.suggest(request("the"))
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    private fun type(s: String) {
        for (ch in s) {
            if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
            now += 120
        }
    }

    private fun text() = ed.text.toString()

    @Test
    fun undoingACorrectionAndKeepingTheWordStopsItBeingCorrectedForGood() {
        start()
        type("teh ")
        assertEquals("the ", text())
        logic.onDelete(0) // undo: "teh" is back as the composing word
        type(" ")
        assertEquals("teh ", text())
        assertTrue(store.dictionary("en").isReverted("teh", "the"))
        type("and teh ")
        assertEquals("teh and teh ", text(), "the same correction is not made again")
        type("wiht ")
        assertEquals("teh and teh with ", text(), "a different typo still is")
    }

    @Test
    fun anUndoneCorrectionThatIsThenEditedIsNotRemembered() {
        start()
        type("teh ")
        logic.onDelete(0)
        type("n ")
        assertEquals(0, store.dictionary("en").revertedCount)
    }

    @Test
    fun codeIsNotAutoCorrected() {
        start()
        type("my_var = teh ")
        assertEquals("my_var = teh ", text())
        type("and then teh ")
        assertEquals("my_var = teh and then the ", text(), "prose after it is corrected again")
    }

    @Test
    fun aPathOrACamelCaseNameBeforeAWordStopsCorrection() {
        start()
        type("open /usr/bin/foo teh ")
        assertEquals("open /usr/bin/foo teh ", text())
        type("call getUser teh ")
        assertTrue(text().endsWith("call getUser teh "), text())
    }

    @Test
    fun proseWithTyposIsStillCorrected() {
        start()
        type("i think teh plan is good wiht me ")
        assertEquals("I think the plan is good with me ", text())
    }

    // ---- session boost ----

    @Test
    fun aRareWordTypedBeforeIsOfferedFirst() {
        provider.suggest(request("x"))
        val before = texts(provider.suggest(request("sca")))
        val candidate = before.drop(1).lastOrNull { it != "sca" }
        assertNotNull(candidate)
        provider.suggest(request("sca"))
        repeat(3) { provider.onWordCommitted(candidate, "the", "en_qwerty") }
        val after = texts(provider.suggest(request("sca")))
        assertTrue(after.indexOf(candidate) <= before.indexOf(candidate), "$before -> $after")
        // with a wider strip the climb is visible
        val wide = SuggestionRequest("sca", listOf("the"), "en_qwerty", "en-US", 8, careful = true)
        assertTrue(texts(provider.suggest(wide)).indexOf(candidate) in 1..3, texts(provider.suggest(wide)).toString())
    }

    @Test
    fun nothingIsBoostedFromIncognitoFields() {
        provider.suggest(request("x"))
        val wide = SuggestionRequest("sca", emptyList(), "en_qwerty", "en-US", 8, careful = true)
        val before = texts(provider.suggest(wide))
        val candidate = before.last()
        provider.onInputStarted("en_qwerty", incognito = true)
        repeat(5) { provider.onWordCommitted(candidate, "the", "en_qwerty") }
        provider.onInputStarted("en_qwerty", incognito = false)
        assertEquals(before, texts(provider.suggest(wide)))
    }

    @Test
    fun theBoostIsNotWrittenToDiskAndEndsWithTheKeyboard() {
        provider.suggest(request("x"))
        repeat(5) { provider.onWordCommitted("scarf", "the", "en_qwerty") }
        store.saveNow()
        val saved = File(dir, "userdict_en.txt")
        // a pair of two dictionary words is learned as before; the boost itself is not a learned word
        assertTrue(!saved.exists() || saved.readLines().none { it.startsWith("W\tscarf") }, "no learned word from the boost")
        val wide = SuggestionRequest("sca", emptyList(), "en_qwerty", "en-US", 8, careful = true)
        val boosted = texts(provider.suggest(wide))
        provider.release()
        val fresh = PredictionTestSupport.provider(PredictionTestSupport.store(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler()), KdicDictionaries(PredictionTestSupport.source))
        val plain = texts(fresh.suggest(wide))
        fresh.release()
        assertTrue("scarf" in boosted && ("scarf" !in plain || boosted.indexOf("scarf") < plain.indexOf("scarf")), "$boosted vs $plain")
        assertEquals(plain, texts(PredictionTestSupport.provider(PredictionTestSupport.store(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler())).suggest(wide)), "a new process starts without the boost")
    }

    // ---- other enabled languages ----

    private fun germanWordsEnglishWouldRewrite(): List<String> {
        val de = KdicDictionary.read(File("src/main/assets/dicts/de.kdic").readBytes())
        val out = ArrayList<String>()
        for (w in de.words().sortedByDescending { de.frequency(it) }) {
            if (w.length !in 4..7 || w.any { !it.isLetter() } || de.frequency(w) / 32f < 4.0f) continue
            if (provider.suggest(request(w)).any { it.autoCorrect }) out += w
            if (out.size >= 5) break
        }
        return out
    }

    @Test
    fun aWordOfAnotherEnabledLanguageIsLeftAlone() {
        provider.suggest(request("x"))
        val words = germanWordsEnglishWouldRewrite()
        assertTrue(words.size >= 3, "need German words that English rewrites: $words")
        provider.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
        for (w in words) assertTrue(provider.suggest(request(w)).none { it.autoCorrect }, w)
        assertNotNull(dicts.peekOther("de"))
        // English typing is unchanged
        assertTrue(provider.suggest(request("teh")).any { it.autoCorrect && it.text == "the" })
        // switching the language off again brings the old behaviour back
        provider.onEnabledLanguages(listOf("en_qwerty"))
        for (w in words) assertTrue(provider.suggest(request(w)).any { it.autoCorrect }, w)
    }

    @Test
    fun onlyLanguagesOfTheSameWritingSystemAreLoaded() {
        provider.suggest(request("x"))
        provider.onEnabledLanguages(listOf("en_qwerty", "ru_ru", "de_qwertz", "ar_arabic"))
        provider.suggest(request("teh"))
        assertNotNull(dicts.peekOther("de"))
        assertNull(dicts.peekOther("ru"))
        assertNull(dicts.peekOther("ar"))
    }

    @Test
    fun atMostThreeOtherDictionariesAreHeldAndReleaseFreesThem() {
        provider.suggest(request("x"))
        provider.onEnabledLanguages(listOf("en_qwerty", "de_qwertz", "fr_azerty", "es_qwerty", "it_qwerty", "pt_qwerty"))
        provider.suggest(request("teh"))
        val held = listOf("de", "fr", "es", "it", "pt").count { dicts.peekOther(it) != null }
        assertEquals(KdicDictionaries.MAX_OTHERS, held)
        provider.release()
        assertTrue(listOf("de", "fr", "es", "it", "pt").all { dicts.peekOther(it) == null })
    }

    @Test
    fun theCurrentLanguageIsNeverLoadedAsAnotherOne() {
        provider.suggest(request("x"))
        provider.onEnabledLanguages(listOf("en_qwerty", "en_dvorak"))
        provider.suggest(request("teh"))
        assertNull(dicts.peekOther("en"))
    }

    @Test
    fun theSameListAgainChangesNothing() {
        provider.suggest(request("x"))
        provider.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
        provider.suggest(request("teh"))
        val de = dicts.peekOther("de")
        provider.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
        provider.suggest(request("teh"))
        assertSame(de, dicts.peekOther("de"))
    }

    @Test
    fun theTypingLogicTellsTheProviderWhichLanguagesAreOn() {
        val seen = ArrayList<List<String>>()
        val spy = object : SuggestionProvider {
            override fun suggest(request: SuggestionRequest) = emptyList<Candidate>()
            override fun onEnabledLanguages(languageIds: List<String>) { seen += languageIds }
        }
        val l = InputLogic(spy, Sink())
        l.config.carefulCorrection = true
        l.enabledLanguages = listOf("en_qwerty", "de_qwertz")
        l.startInput(FakeTextEditor(), InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0))
        assertEquals(listOf(listOf("en_qwerty", "de_qwertz")), seen)
    }

    @Test
    fun theSafeWrapperPassesTheNewCallsOn() {
        provider.suggest(request("x"))
        provider.onSuggestionPicked("zorblax", null, "en_qwerty")
        val safe = SafeSuggestionProvider(provider)
        safe.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
        assertTrue(safe.forgetWord("zorblax", "en_qwerty"), "a long press on a learned word forgets it also through the wrapper")
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
    }

    // ---- the learned words list ----

    @Test
    fun learnedWordsAreListedAndForgottenOneByOne() {
        provider.suggest(request("x"))
        provider.onSuggestionPicked("zorblax", null, "en_qwerty")
        repeat(2) { provider.onWordCommitted("quuxify", "the", "en_qwerty") }
        assertEquals(listOf(LearnedWord("en", "quuxify"), LearnedWord("en", "zorblax")), store.learnedWordList())
        assertTrue(store.forgetLearnedWord("en", "zorblax"))
        assertFalse(store.forgetLearnedWord("en", "zorblax"))
        assertEquals(listOf(LearnedWord("en", "quuxify")), store.learnedWordList())
        assertTrue(scheduler.scheduled.isNotEmpty(), "the change is saved soon")
        store.clearAll()
        assertEquals(emptyList(), store.learnedWordList())
    }

    @Test
    fun theSettingsAdapterListsAndForgets() {
        provider.suggest(request("x"))
        provider.onSuggestionPicked("zorblax", null, "en_qwerty")
        val actions = SettingsLearnedDataActions(KaonLearnedDataActions(store))
        val list = actions.learnedWords()!!
        assertEquals(listOf("zorblax"), list.map { it.word })
        assertTrue(actions.forget(list[0]) is io.github.namanwtf.kaon.ui.state.DataActionResult.Done)
        assertTrue(actions.forget(list[0]) is io.github.namanwtf.kaon.ui.state.DataActionResult.Failed, "already gone")
        assertEquals(emptyList(), actions.learnedWords())
    }

    // ---- the setting: off gives exactly the earlier behaviour ----

    private fun req(word: String, careful: Boolean, previous: List<String> = emptyList()) =
        SuggestionRequest(word, previous, "en_qwerty", "en-US", 3, careful = careful)

    @Test
    fun withCarefulCorrectionOffThePreviousBehaviourComesBack() {
        provider.onLetterKeys(PredictionTestSupport.keys())
        provider.suggest(request("x"))
        // short word with a far-away extra letter: left alone when careful, corrected as in 0.1.5 when not
        assertTrue(provider.suggest(req("wasm", true)).none { it.autoCorrect })
        assertTrue(provider.suggest(req("wasm", false)).any { it.autoCorrect && it.text == "was" })
        // an undone correction is not remembered while it is off, and is not honoured either
        val to = listOf("to")
        provider.suggest(req("x", true))
        provider.onAutoCorrectRejected("paris", "Paris", "en_qwerty")
        assertTrue(provider.suggest(req("paris", true, to)).none { it.autoCorrect })
        assertTrue(provider.suggest(req("paris", false, to)).any { it.autoCorrect && it.text == "Paris" })
        provider.onInputStarted("en_qwerty", false)
        store.clearAll()
        provider.suggest(req("x", false))
        provider.onAutoCorrectRejected("paris", "Paris", "en_qwerty")
        assertEquals(0, store.dictionary("en").revertedCount, "nothing is remembered while the setting is off")
    }

    @Test
    fun withTheSettingOffAnotherLanguageDoesNotProtectAWord() {
        provider.suggest(request("x"))
        val words = germanWordsEnglishWouldRewrite()
        provider.onEnabledLanguages(listOf("en_qwerty", "de_qwertz"))
        for (w in words) assertTrue(provider.suggest(req(w, false)).any { it.autoCorrect }, w)
        for (w in words) assertTrue(provider.suggest(req(w, true)).none { it.autoCorrect }, w)
    }

    @Test
    fun withTheSettingOffCodeIsCorrectedAsBefore() {
        start(careful = false)
        type("my_var = teh ")
        assertEquals("my_var = the ", text())
    }

    @Test
    fun withTheSettingOffRecentWordsAreNotBoosted() {
        provider.suggest(request("x"))
        val wide = SuggestionRequest("sca", emptyList(), "en_qwerty", "en-US", 8, careful = false)
        val before = texts(provider.suggest(wide))
        provider.suggest(SuggestionRequest("x", emptyList(), "en_qwerty", "en-US", 3, careful = false))
        repeat(5) { provider.onWordCommitted(before.last(), "the", "en_qwerty") }
        assertEquals(before, texts(provider.suggest(wide)))
    }

    @Test
    fun theSettingIsOffByDefaultAndExistingUsersKeepTheEarlierBehaviour() {
        assertFalse(SuggestionRequest("a", emptyList(), "en_qwerty", "en-US").careful)
        assertFalse(InputLogic.Config().carefulCorrection)
        assertFalse(io.github.namanwtf.kaon.settings.KaonPrefs.Defaults.CAREFUL_CORRECTION)
        // a default request behaves exactly like the explicit "careful = false" one, on a battery of typed words
        provider.onLetterKeys(PredictionTestSupport.keys())
        provider.onEnabledLanguages(listOf("en_qwerty", "de_qwertz", "fr_azerty"))
        val plainProvider = PredictionTestSupport.provider(PredictionTestSupport.store(), KdicDictionaries(PredictionTestSupport.source))
        plainProvider.onLetterKeys(PredictionTestSupport.keys())
        try {
            for (w in listOf("teh", "wasm", "dont", "im", "cant", "ich", "nicht", "paris", "wich", "tomorow", "gradle", "yhe", "hed", "andreas", "ths")) {
                val default = provider.suggest(SuggestionRequest(w, emptyList(), "en_qwerty", "en-US", 3))
                val off = plainProvider.suggest(SuggestionRequest(w, emptyList(), "en_qwerty", "en-US", 3, careful = false))
                assertEquals(off, default, w)
            }
            // and the guards are not in it: a short word with a far key is corrected as before
            assertTrue(provider.suggest(SuggestionRequest("wasm", emptyList(), "en_qwerty", "en-US", 3)).any { it.autoCorrect && it.text == "was" })
        } finally {
            plainProvider.release()
        }
    }

    @Test
    fun withTheSettingOffNoDictionaryOfAnotherLanguageIsRead() {
        val opened = ArrayList<String>()
        val counting = object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String): java.io.InputStream {
                opened += language
                return PredictionTestSupport.source.open(language)
            }
        }
        val d = KdicDictionaries(counting)
        val p = PredictionTestSupport.provider(PredictionTestSupport.store(), d)
        try {
            p.onCarefulCorrection(false)
            p.onEnabledLanguages(listOf("en_qwerty", "de_qwertz", "fr_azerty", "es_qwerty"))
            p.suggest(SuggestionRequest("teh", emptyList(), "en_qwerty", "en-US", 3, careful = false))
            p.suggest(SuggestionRequest("teh", emptyList(), "en_qwerty", "en-US", 3, careful = false))
            assertEquals(listOf("en"), opened, "only the language being typed is read")
            assertEquals(1, d.heldCount())
            // switched on, they are read once, on the loading path
            p.suggest(SuggestionRequest("teh", emptyList(), "en_qwerty", "en-US", 3, careful = true))
            assertEquals(setOf("en", "de", "fr", "es"), opened.toSet())
            assertEquals(4, opened.size, "nothing is read twice")
            // and off again frees them
            p.suggest(SuggestionRequest("teh", emptyList(), "en_qwerty", "en-US", 3, careful = false))
            assertEquals(1, d.heldCount())
        } finally {
            p.release()
        }
    }

    @Test
    fun threeLanguagesNeverLoadADictionaryTwiceAndHoldAtMostFour() {
        val opened = ArrayList<String>()
        val counting = object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String): java.io.InputStream {
                opened += language
                return PredictionTestSupport.source.open(language)
            }
        }
        val d = KdicDictionaries(counting)
        val p = PredictionTestSupport.provider(PredictionTestSupport.store(), d)
        try {
            p.onEnabledLanguages(listOf("en_qwerty", "de_qwertz", "fr_azerty"))
            for (layout in listOf("en_qwerty", "de_qwertz", "fr_azerty", "en_qwerty", "fr_azerty", "de_qwertz")) {
                p.suggest(SuggestionRequest("teh", emptyList(), layout, "en-US", 3, careful = true))
                assertTrue(d.heldCount() <= 1 + KdicDictionaries.MAX_OTHERS, "held ${d.heldCount()}")
            }
            assertEquals(3, opened.size, "each file was read once: $opened")
            assertEquals(3, d.heldCount())
        } finally {
            p.release()
        }
    }

    // ---- an undone correction of a word that is a word ----

    @Test
    fun anUndoneCorrectionOfADictionaryWordIsHonouredWithoutLearningTheWord() {
        provider.suggest(request("x"))
        for ((typed, fixed) in listOf("cant" to "can't", "paris" to "Paris")) {
            val previous = listOf("to")
            assertTrue(provider.suggest(request(typed, previous)).any { it.autoCorrect && it.text == fixed }, typed)
            provider.onAutoCorrectRejected(typed, fixed, "en_qwerty")
            // the typed word is a word of the dictionary: it was not turned into a learned word, so only the memory can stop it
            assertFalse(store.dictionary("en").isLearnedWord(typed), typed)
            assertTrue(store.dictionary("en").isReverted(typed, fixed), typed)
            assertTrue(provider.suggest(request(typed, previous)).none { it.autoCorrect }, "$typed stays as typed")
            // with the setting off the memory is not consulted: 0.1.5 would correct it again
            assertTrue(provider.suggest(SuggestionRequest(typed, previous, "en_qwerty", "en-US", 3, careful = false)).any { it.autoCorrect && it.text == fixed }, typed)
        }
    }

    @Test
    fun typingItForRealAnUndoneCantStaysCant() {
        start()
        type("i cant ")
        assertEquals("I can't ", text())
        logic.onDelete(0)
        type(" ")
        assertEquals("I cant ", text())
        assertFalse(store.dictionary("en").isLearnedWord("cant"))
        type("and cant ")
        assertEquals("I cant and cant ", text())
    }

    // ---- what clearing and forgetting reach ----

    @Test
    fun clearingLearnedWordsAlsoEmptiesTheRecentWordBoost() {
        provider.suggest(request("x"))
        val wide = SuggestionRequest("sca", emptyList(), "en_qwerty", "en-US", 8, careful = true)
        val before = texts(provider.suggest(wide))
        repeat(5) { provider.onWordCommitted(before.last(), "the", "en_qwerty") }
        assertNotEquals(before, texts(provider.suggest(wide)), "the boost is in effect")
        store.clearAll()
        assertEquals(before, texts(provider.suggest(wide)), "clearing the learned words also forgets the recent words")
    }

    @Test
    fun anUndoneCorrectionOfADictionaryWordCanBeListedForgottenAndCleared() {
        provider.suggest(request("x"))
        provider.onSuggestionPicked("zorblax", null, "en_qwerty")
        provider.onAutoCorrectRejected("cant", "can't", "en_qwerty")
        provider.onAutoCorrectRejected("paris", "Paris", "en_qwerty")
        assertEquals(
            listOf(LearnedWord("en", "cant", "can't"), LearnedWord("en", "paris", "paris"), LearnedWord("en", "zorblax")),
            store.learnedWordList(),
        )
        assertEquals(1, store.dictionary("en").learnedWords().size, "the undone corrections are not learned words")
        // a long press on the strip: a word of the dictionary is not forgotten, the corrections undone for it are
        assertTrue(provider.forgetWord("cant", "en_qwerty"))
        assertFalse(store.dictionary("en").isReverted("cant", "can't"))
        assertFalse(provider.forgetWord("cant", "en_qwerty"), "nothing left")
        assertTrue(provider.forgetWord("zorblax", "en_qwerty"))
        // one entry at a time from the list
        assertTrue(store.forgetLearnedWord("en", "paris", "paris"))
        assertFalse(store.forgetLearnedWord("en", "paris", "paris"))
        assertEquals(emptyList(), store.learnedWordList())
        // and all of them with "clear"
        provider.onAutoCorrectRejected("cant", "can't", "en_qwerty")
        store.clearAll()
        assertEquals(emptyList(), store.learnedWordList())
        assertEquals(0, store.dictionary("en").revertedCount)
    }

    @Test
    fun theUndoneCorrectionsTravelWithAnExportAndAnImport() {
        provider.suggest(request("x"))
        provider.onAutoCorrectRejected("cant", "can't", "en_qwerty")
        val out = java.io.ByteArrayOutputStream()
        store.exportTo(out)
        val other = PredictionTestSupport.store(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler())
        assertFalse(other.dictionary("en").isReverted("cant", "can't"))
        other.importFrom(java.io.ByteArrayInputStream(out.toByteArray()))
        assertTrue(other.dictionary("en").isReverted("cant", "can't"))
    }
}
