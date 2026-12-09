package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.gesture.NoFlickWords
import io.github.namanwtf.kaon.gesture.SeedFlickPredictor
import io.github.namanwtf.kaon.ime.PredictionTestSupport.request
import io.github.namanwtf.kaon.ime.swipe.KdicSwipeWordSource
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The flick-up words from the real engine and the shipped dictionaries. */
class KdicFlickPredictorTest {
    private val dicts = KdicDictionaries(PredictionTestSupport.source)
    private val store = PredictionTestSupport.store()
    private val marker = object : FlickPredictor {
        var calls = 0
        override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> {
            calls++
            return listOf(FlickWord("q", "quokka"))
        }
    }

    private fun predictor(fallback: FlickPredictor = marker) = KdicFlickPredictor(dicts, store, fallback)

    private fun byLetter(words: List<FlickWord>) = words.associate { it.letter to it.word }

    /**
     * Inside a sentence ("... know th"). With nothing before it, "th" would start a sentence, where the contextual words prefer
     * the usual first words of a message ("Thanks" on the a key rather than "that"): these tests are about the mechanics.
     */
    private val mid = listOf("know")

    @Test
    fun theNewLanguageDataUsesTheNewTablesAndTopsUpTheKeysAndOffIsThe0115Fill() {
        dicts.get("de_qwertz")
        val on = predictor(NoFlickWords) // the default
        val off = predictor(NoFlickWords).also { it.setNextWordData(false) }
        fun de(previous: List<String>) = request("", previous = previous, language = "de_qwertz")
        // after a word the German table does not know: the keys are not left empty, they get the 0.1.15 fill
        val unknownOn = on.predict(de(listOf("zwetschgenbaum")), emptyList())
        assertTrue(unknownOn.size >= 12, unknownOn.toString())
        assertEquals(off.predict(de(listOf("zwetschgenbaum")), emptyList()), unknownOn)
        // after "vielen" the table puts "dank" on d; off, d has the most frequent d word, as in 0.1.15
        assertEquals("dank", byLetter(on.predict(de(listOf("vielen")), emptyList()))["d"])
        val vielenOff = byLetter(off.predict(de(listOf("vielen")), emptyList()))
        assertEquals("der", vielenOff["d"], vielenOff.toString())
        // the other keys keep a word either way
        assertTrue(on.predict(de(listOf("vielen")), emptyList()).size >= 12)
        // and the setting can be turned on again
        off.setNextWordData(true)
        assertEquals("dank", byLetter(off.predict(de(listOf("vielen")), emptyList()))["d"])

        // English (word pairs already in 0.1.15) is the same either way: after a word its table does not know, nothing
        val enOff = predictor(NoFlickWords).also { it.setNextWordData(false) }
        for (previous in listOf(listOf("thank"), listOf("zwxq"), emptyList(), mid)) {
            for (typed in listOf("", "th")) {
                assertEquals(on.predict(request(typed, previous = previous), emptyList()), enOff.predict(request(typed, previous = previous), emptyList()), "$previous '$typed'")
            }
        }
        assertEquals(emptyList(), on.predict(request("", previous = listOf("zwxq")), emptyList()))
    }

    @Test
    fun aTypedPrefixGetsOneWordPerNextLetterThatContinuesIt() {
        dicts.get("en_qwerty")
        val words = predictor().predict(request("th", previous = mid), emptyList())
        assertTrue(words.isNotEmpty())
        assertEquals(words.size, words.map { it.letter }.toSet().size, "one word per letter")
        for (w in words) {
            assertTrue(w.word.startsWith("th") && w.word.length > 2, w.word)
            assertEquals(w.word[2].toString(), w.letter, w.word)
        }
        assertEquals("that", byLetter(words)["a"])
        assertEquals(0, marker.calls, "the engine answered, not the fallback")
    }

    @Test
    fun theCaseOfWhatWasTypedIsKept() {
        dicts.get("en_qwerty")
        assertEquals("That", byLetter(predictor().predict(request("Th", previous = mid), emptyList()))["a"])
        assertEquals("THAT", byLetter(predictor().predict(request("TH", previous = mid), emptyList()))["a"])
    }

    @Test
    fun nothingTypedAfterAWordGivesTheNextWordOnItsLetter() {
        // the 0.1.6 rule, behind the "Fill every key with a word" setting: most keys have a word
        dicts.get("en_qwerty")
        val every = predictor().also { it.setFillEveryKey(true) }
        val words = byLetter(every.predict(request("", previous = listOf("thank")), emptyList()))
        assertEquals("you", words["y"])
        for ((letter, w) in words) assertTrue(w.lowercase().startsWith(letter), "$w on $letter")
        assertTrue(words.size >= 15, "most keys have a word: ${words.keys}")
    }

    @Test
    fun byDefaultOnlyWordsThatFitTheSentenceAreShown() {
        dicts.get("en_qwerty")
        val p = predictor()
        val words = byLetter(p.predict(request("", previous = listOf("thank")), emptyList()))
        assertEquals("you", words["y"])
        for ((letter, w) in words) assertTrue(w.lowercase().startsWith(letter), "$w on $letter")
        // only the words the pairs speak for after "thank" (you, god, everyone...), not a word on every key
        assertTrue(words.size in 1..13, "only the likely next words: $words")
        for (junk in listOf("zone", "xi", "quite", "even", "very", "right")) assertTrue(junk !in words.values, "$junk: $words")
        // the start of a sentence: the common first words, capitalised; keys without one stay empty
        val start = byLetter(p.predict(request(""), emptyList()))
        assertEquals("I", start["i"])
        assertEquals("The", start["t"])
        for (k in listOf("z", "x", "q", "v")) assertEquals(null, start[k], "$k: $start")
        // switching the setting brings the 0.1.6 rule back at once
        p.setFillEveryKey(true)
        assertEquals("Zone", byLetter(p.predict(request(""), emptyList()))["z"])
        p.setFillEveryKey(false)
        assertEquals(null, byLetter(p.predict(request(""), emptyList()))["z"])
    }

    @Test
    fun theStripsBestWordIsTheWordOfItsKey() {
        dicts.get("en_qwerty")
        val p = predictor()
        // whatever the engine would put on the o key, the strip's best word "those" is there, and first
        val strip = listOf(Candidate("th", CandidateKind.TYPED), Candidate("those", CandidateKind.COMPLETION), Candidate("that", CandidateKind.COMPLETION))
        val words = p.predict(request("th"), strip)
        assertEquals(FlickWord("o", "those"), words.first())
        assertEquals(1, words.count { it.letter == "o" })
        assertEquals(words.size, words.map { it.word.lowercase() }.toSet().size, "no word twice")
        // nothing typed: the first next word of the strip
        val next = p.predict(request("", previous = listOf("thank")), listOf(Candidate("you", CandidateKind.NEXT_WORD), Candidate("for", CandidateKind.NEXT_WORD)))
        assertEquals(FlickWord("y", "you"), next.first())
        // a correction does not continue what was typed: it changes nothing
        val typo = listOf(Candidate("thw", CandidateKind.TYPED), Candidate("the", CandidateKind.CORRECTION, autoCorrect = true))
        assertTrue(p.predict(request("thw"), typo).none { it.word == "the" })
        // the same with the 0.1.6 rule
        p.setFillEveryKey(true)
        assertEquals(FlickWord("o", "those"), p.predict(request("th"), strip).first())
        assertEquals(1, p.predict(request("th"), strip).count { it.letter == "o" })
    }

    @Test
    fun theStartOfASentenceIsCapitalised() {
        dicts.get("en_qwerty")
        val words = predictor().predict(request(""), emptyList())
        assertTrue(words.isNotEmpty())
        assertTrue(words.all { it.word[0].isUpperCase() }, words.joinToString { it.word })
    }

    @Test
    fun aFieldThatDoesNotCapitaliseGetsLowerCaseSentenceStarts() {
        dicts.get("en_qwerty")
        for (every in listOf(false, true)) {
            val p = predictor().also { it.setFillEveryKey(every) }
            val words = byLetter(p.predict(request("").copy(capitaliseSentenceStart = false), emptyList()))
            assertEquals("the", words["t"], "$every: $words")
            assertEquals("I", words["i"], "the pronoun keeps its capital: $words")
        }
    }

    @Test
    fun theTableForFillingEveryKeyIsBuiltOnlyWhenTheSettingIsOn() {
        val ex = ManualExecutor()
        val p = KdicFlickPredictor(dicts, store, marker) { ex }
        p.prepare("en_qwerty")
        ex.runAll()
        assertTrue(p.isBuilt)
        // turning the setting on builds the table in the background, once; turning it off and on again does no harm
        p.setFillEveryKey(true)
        assertEquals(1, ex.queued.size, "one background task for the table")
        p.setFillEveryKey(true)
        assertEquals(1, ex.queued.size, "already on: nothing more")
        ex.runAll()
        assertEquals("Zone", byLetter(p.predict(request(""), emptyList()))["z"])
        p.setFillEveryKey(false)
        assertEquals(0, ex.queued.size, "turning it off builds nothing")
        // with no engine yet nothing is queued: prepare builds what the setting needs
        val q = KdicFlickPredictor(dicts, store, marker) { ex }
        q.setFillEveryKey(true)
        assertEquals(0, ex.queued.size)
    }

    @Test
    fun learnedWordsShowUpOnTheirKey() {
        dicts.get("en_qwerty")
        val user = store.dictionary("en")
        repeat(3) { user.learnTypedWord("kaonzy", false) }
        assertEquals("kaonzy", byLetter(predictor().predict(request("kao"), emptyList()))["n"])
    }

    @Test
    fun askingNeverLearnsAnything() {
        dicts.get("en_qwerty")
        val p = predictor()
        repeat(5) { p.predict(request("kaonzz"), emptyList()); p.predict(request("th", previous = listOf("kaonzz")), emptyList()) }
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
    }

    @Test
    fun anIncognitoRequestGetsNoWordsAndTouchesNothing() {
        val counting = object : FlickPredictor {
            var calls = 0
            override fun predict(request: SuggestionRequest, candidates: List<Candidate>): List<FlickWord> { calls++; return emptyList() }
        }
        val p = predictor(counting)
        assertEquals(emptyList(), p.predict(request("th", incognito = true), emptyList()))
        assertEquals(0, counting.calls)
        assertEquals(null, dicts.peek("en_qwerty"), "it loaded nothing")
    }

    @Test
    fun theDictionaryIsLoadedOnDemandSoTheFirstHintsAreThere() {
        assertEquals(null, dicts.peek("en_qwerty"))
        assertEquals("that", byLetter(predictor().predict(request("th", previous = mid), emptyList()))["a"])
        assertNotNull(dicts.peek("en_qwerty"))
        assertEquals(0, marker.calls)
    }

    @Test
    fun aLanguageWithoutADictionaryUsesTheFallback() {
        val words = predictor().predict(request("th", language = "xx_qwerty"), emptyList())
        assertEquals(listOf(FlickWord("q", "quokka")), words)
        assertEquals(1, marker.calls)
    }

    @Test
    fun theSeedFallbackWorksFromTheWordList() {
        val seed = SeedFlickPredictor(KdicSwipeWordSource(dicts))
        val words = byLetter(seed.predict(request(""), emptyList()))
        assertNotNull(words["t"])
        assertTrue(words.size >= 20, "${words.keys}")
    }

    @Test
    fun elidedWordsKeepTheirHead() {
        dicts.get("fr_azerty")
        val words = predictor(NoFlickWords).predict(request("l'h", language = "fr_azerty"), emptyList())
        assertTrue(words.isNotEmpty())
        for (w in words) {
            assertTrue(w.word.startsWith("l'h") && w.word.length > 3, w.word)
            assertEquals(w.word[3].toString(), w.letter)
        }
        assertEquals(emptyList(), predictor(NoFlickWords).predict(request("l'", language = "fr_azerty"), emptyList()))
    }

    @Test
    fun accentsAreFoldedWhenCheckingThatAWordContinuesWhatWasTyped() {
        // "ec" is the start of "\u00e9cole" once accents are ignored, and the key of the next letter is o
        dicts.get("fr_azerty")
        val fr = byLetter(predictor(NoFlickWords).predict(request("ec", language = "fr_azerty"), emptyList()))
        assertEquals("\u00e9cole", fr["o"], fr.toString())
        assertEquals("\u00e9crit", fr["r"])
        for ((letter, w) in fr) {
            assertEquals(w[2].toString(), letter, w)
            assertTrue(w.length > 2)
        }
        // the case of what was typed is kept in front of the letter that follows
        assertEquals("\u00c9cole", byLetter(predictor(NoFlickWords).predict(request("Ec", language = "fr_azerty"), emptyList()))["o"])

        dicts.get("de_qwertz")
        val de = byLetter(predictor(NoFlickWords).predict(request("ub", language = "de_qwertz"), emptyList()))
        assertEquals("\u00fcber", de["e"], de.toString())
        // a less likely completion is on its key with the 0.1.6 rule (the contextual one shows only the likely ones)
        val deEvery = byLetter(predictor(NoFlickWords).also { it.setFillEveryKey(true) }.predict(request("ub", language = "de_qwertz"), emptyList()))
        assertEquals("\u00fcbrigens", deEvery["r"], deEvery.toString())

        dicts.get("es_qwerty")
        // after a word none of whose followers starts with "ac" (at a sentence start Spanish's starters now leave only
        // "actualmente" on the keys)
        val es = byLetter(predictor(NoFlickWords).predict(request("ac", previous = listOf("la"), language = "es_qwerty"), emptyList()))
        assertEquals("acci\u00f3n", es["c"], es.toString())
        for ((letter, w) in es) assertEquals(CaseText.lower(w[2].toString(), java.util.Locale.ROOT), letter, w)
        // at a sentence start, as before the new language data (the setting off)
        val esOff = byLetter(predictor(NoFlickWords).also { it.setNextWordData(false) }.predict(request("ac", language = "es_qwerty"), emptyList()))
        assertEquals("acci\u00f3n", esOff["c"], esOff.toString())
        for ((letter, w) in esOff) assertEquals(CaseText.lower(w[2].toString(), java.util.Locale.ROOT), letter, w)
        // and with the 0.1.6 rule
        val esEvery = byLetter(predictor(NoFlickWords).also { it.setFillEveryKey(true) }.predict(request("ac", language = "es_qwerty"), emptyList()))
        assertEquals("\u00e1cido", esEvery["i"], esEvery.toString())
    }

    @Test
    fun aPrefixThatIsNotTheStartOfTheWordIsNotOffered() {
        dicts.get("fr_azerty")
        for (w in predictor(NoFlickWords).predict(request("ec", language = "fr_azerty"), emptyList())) {
            assertEquals(w.word.substring(0, 2).lowercase().replace('\u00e9', 'e'), "ec", w.word)
        }
    }

    @Test
    fun aDictionaryWordTheUserKeepsPickingTakesItsKey() {
        dicts.get("en_qwerty")
        // "know th": that, the; nothing on i, where no word is likely enough (0.1.7: "this")
        val before = byLetter(predictor().predict(request("th", previous = mid), emptyList()))
        assertTrue(before["i"] != "think", before.toString())
        val user = store.dictionary("en")
        repeat(3) { user.learnPick("think", true) }
        assertEquals("think", byLetter(predictor().predict(request("th", previous = mid), emptyList()))["i"])
        // the 0.1.6 rule too
        val every = predictor().also { it.setFillEveryKey(true) }
        assertEquals("think", byLetter(every.predict(request("th"), emptyList()))["i"])
        assertEquals(emptyList(), user.learnedWords(), "a dictionary word is not a learned new word")
    }

    @Test
    fun aContractionOrANameTypedInLowerCaseStillGetsItsKey() {
        // the typed letters are evidence of their own: "I'm" on m after "I'" or "i'", "Tuesday" after "on tue"
        dicts.get("en_qwerty")
        assertEquals("I'm", byLetter(predictor().predict(request("I'"), emptyList()))["m"])
        assertEquals("I'm", byLetter(predictor().predict(request("i'", previous = listOf("so")), emptyList()))["m"])
        assertEquals("Tuesday", byLetter(predictor().predict(request("tue", previous = listOf("on")), emptyList()))["s"])
    }

    @Test
    fun aDictionaryPairTheUserTypesOftenTakesItsKey() {
        dicts.get("en_qwerty")
        val user = store.dictionary("en")
        repeat(3) { user.learnBigram("bring", "thing", previousKnown = true, nextKnown = true) }
        assertEquals("thing", byLetter(predictor().predict(request("th", previous = listOf("bring")), emptyList()))["i"])
        // not after another word ("give th": only "the" is likely enough; 0.1.7 put "this" on i)
        assertTrue(byLetter(predictor().predict(request("th", previous = listOf("give")), emptyList()))["i"] != "thing")
    }

    @Test
    fun rareNamesAndCodesDoNotFillKeys() {
        dicts.get("en_qwerty")
        for (every in listOf(true, false)) {
            val p = predictor().also { it.setFillEveryKey(every) }
            // inside a sentence: at its start the contextual rule gives the common first words (It, Is, If, In) most of "i"
            val words = byLetter(p.predict(request("i", previous = if (every) emptyList() else mid), emptyList()))
            for (junk in listOf("ix", "iwo", "izmir")) assertFalse(junk in words.values, "$junk in ${words.values}")
            // the 0.1.6 rule fills most keys; the contextual one the keys of the words likely here ("know i": if, in, is)
            assertTrue(words.size >= (if (every) 10 else 3), words.toString())
            assertEquals("in", words["n"])
            dicts.get("fr_azerty")
            val fr = byLetter(p.predict(request("l", language = "fr_azerty"), emptyList()))
            for (junk in listOf("lnh", "lfp")) assertFalse(junk in fr.values, "$junk in ${fr.values}")
            assertEquals("la", fr["a"])
        }
    }

    @Test
    fun aDamagedDictionaryFallsBackWithoutCrashing() {
        val damaged = object : DictionarySource {
            override fun has(language: String) = language == "en"
            override fun open(language: String): InputStream = ByteArrayInputStream("this is not a dictionary".toByteArray())
        }
        val p = KdicFlickPredictor(KdicDictionaries(damaged), store, marker)
        assertEquals(listOf(FlickWord("q", "quokka")), p.predict(request("th"), emptyList()))
        assertEquals(1, marker.calls)
        assertFalse(p.isBuilt)
        p.prepare("en_qwerty") // a background build of a damaged file is not an error either
        p.release()
    }

    @Test
    fun withNoUsableDictionaryTheSeedFallbackHasNothingToGoOn() {
        // the seed list is read from the same dictionary files: no dictionary, no words, and the flick types the key
        val none = object : DictionarySource {
            override fun has(language: String) = false
            override fun open(language: String): InputStream = error("no file")
        }
        val d = KdicDictionaries(none)
        val p = KdicFlickPredictor(d, store, SeedFlickPredictor(KdicSwipeWordSource(d)))
        assertEquals(emptyList(), p.predict(request("th"), emptyList()))
        assertEquals(emptyList(), p.predict(request(""), emptyList()))
    }

    /** Runs what it is given only when the test says so, to see what happens on which thread. */
    private class ManualExecutor : AbstractExecutorService() {
        val queued = ArrayList<Runnable>()
        var shutdowns = 0
        private var down = false
        override fun execute(command: Runnable) {
            if (down) throw java.util.concurrent.RejectedExecutionException()
            queued += command
        }
        fun runAll() { while (queued.isNotEmpty()) queued.removeAt(0).run() }
        override fun shutdown() { shutdowns++; down = true }
        override fun shutdownNow(): MutableList<Runnable> { shutdowns++; down = true; return queued.toMutableList().also { queued.clear() } }
        override fun isShutdown() = down
        override fun isTerminated() = down
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    @Test
    fun prepareBuildsTheEngineOnTheBackgroundThreadNotAtTheFirstQuestion() {
        val ex = ManualExecutor()
        val p = KdicFlickPredictor(dicts, store, marker) { ex }
        assertFalse(p.isBuilt)
        p.prepare("en_qwerty")
        assertFalse(p.isBuilt, "nothing is built on the calling thread")
        assertEquals(1, ex.queued.size)
        ex.runAll()
        assertTrue(p.isBuilt, "the background task built it")
        assertNotNull(dicts.peek("en_qwerty"))
        assertEquals("that", byLetter(p.predict(request("th", previous = mid), emptyList()))["a"])
        assertEquals(0, marker.calls)
        // a language without a dictionary is not prepared at all
        val before = ex.queued.size
        p.prepare("xx_qwerty")
        assertEquals(before, ex.queued.size)
    }

    @Test
    fun releaseDropsTheEngineAndTheDictionaryItHeld() {
        val ex = ManualExecutor()
        val p = KdicFlickPredictor(dicts, store, marker) { ex }
        p.predict(request("th"), emptyList())
        assertTrue(p.isBuilt)
        p.release()
        assertFalse(p.isBuilt)
        dicts.release()
        // asking again after the keyboard is shown again builds a fresh one
        assertEquals("that", byLetter(p.predict(request("th", previous = mid), emptyList()))["a"])
        assertTrue(p.isBuilt)
    }

    @Test
    fun aPreparationThatIsStillQueuedWhenTheKeyboardIsHiddenBuildsNothing() {
        val ex = ManualExecutor()
        val p = KdicFlickPredictor(dicts, store, marker) { ex }
        p.prepare("en_qwerty")
        val task = ex.queued.single()
        p.release()
        assertEquals(1, ex.shutdowns)
        task.run() // the task was already running when the keyboard went away
        assertFalse(p.isBuilt, "it must not hold a dictionary nobody asked for")
        assertEquals(null, dicts.peek("en_qwerty"))
        // and a new input starts a new thread
        val made = ArrayList<ManualExecutor>()
        val q = KdicFlickPredictor(dicts, store, marker) { ManualExecutor().also { made += it } }
        q.prepare("en_qwerty"); q.release(); q.prepare("en_qwerty")
        assertEquals(2, made.size)
        assertEquals(1, made[1].queued.size)
    }

    // ---- through the typing logic: which fields get words at all ----

    private class Recorder : InputLogic.Listener {
        var flick: List<FlickWord> = emptyList()
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
        override fun onFlickWords(words: List<FlickWord>) { flick = words }
    }

    private fun typeInto(profile: InputProfile, text: String, ex: ManualExecutor): Pair<Recorder, KdicFlickPredictor> {
        val recorder = Recorder()
        val predictor = KdicFlickPredictor(dicts, store, NoFlickWords) { ex }
        val logic = InputLogic(PredictionTestSupport.provider(store, dicts), recorder).also {
            it.flickPredictor = predictor
            it.config.flickWords = true
        }
        logic.startInput(FakeTextEditor(), profile)
        for (ch in text) logic.onText(ch.toString())
        return recorder to predictor
    }

    @Test
    fun aPlainTextFieldPublishesWordsThroughTheRealPredictor() {
        val ex = ManualExecutor()
        val (recorder, predictor) = typeInto(InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0), "you know th", ex)
        assertEquals("that", byLetter(recorder.flick)["a"], recorder.flick.toString())
        assertEquals(1, ex.queued.size, "input start prepared the predictor on the background thread")
        assertTrue(predictor.isBuilt)
    }

    @Test
    fun withAutoCapitalisationOffTheWordsOfAnEmptyFieldAreLowerCase() {
        // a field that asks for sentence capitals; the user switched auto-capitalisation off: neither the flick-up words nor the
        // strip's words (its top-up included) start with a capital ("I" is a capital word in itself)
        val profile = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 0, null, 0)
        fun run(autoCaps: Boolean, language: String = "en_qwerty"): Pair<List<String>, List<String>> {
            val flick = ArrayList<FlickWord>()
            val strip = ArrayList<Candidate>()
            val recorder = object : InputLogic.Listener {
                override fun onSuggestions(candidates: List<Candidate>) { strip.clear(); strip += candidates }
                override fun onAutoShift(shift: AutoShift) {}
                override fun onFlickWords(words: List<FlickWord>) { flick.clear(); flick += words }
            }
            val logic = InputLogic(PredictionTestSupport.provider(store, dicts), recorder).also {
                it.flickPredictor = KdicFlickPredictor(dicts, store, NoFlickWords) { ManualExecutor() }
                it.config.flickWords = true
                it.config.autoCapitalise = autoCaps
                it.languageId = language
            }
            logic.startInput(FakeTextEditor(), profile)
            return flick.map { it.word } to strip.map { it.text }
        }
        fun capitalised(w: String) = w != "I" && w != w.lowercase()
        val (flickOn, stripOn) = run(autoCaps = true)
        assertTrue(flickOn.any(::capitalised) && stripOn.any(::capitalised), "the test sees capitals where they belong: $flickOn $stripOn")
        val (flick, strip) = run(autoCaps = false)
        assertTrue(flick.isNotEmpty() && strip.isNotEmpty(), "words to look at: $flick $strip")
        assertTrue(flick.none(::capitalised), "flick-up words: $flick")
        assertTrue(strip.none(::capitalised), "the strip's words, the top-up included: $strip")
        // German has no sentence starters: the strip is all top-up words there, and its best word is also a flick word
        val (flickDeOn, stripDeOn) = run(autoCaps = true, language = "de_qwertz")
        assertTrue(stripDeOn.any(::capitalised), "capitals where they belong: $flickDeOn $stripDeOn")
        val (flickDe, stripDe) = run(autoCaps = false, language = "de_qwertz")
        assertTrue(stripDe.isNotEmpty(), "top-up words to look at")
        assertTrue(stripDe.none { it != it.lowercase() && it.lowercase() in setOf("der", "die", "das", "ich", "und", "ist", "es", "wir", "ein", "eine", "in", "zu", "nicht", "sie") }, "German top-up: $stripDe")
        assertTrue(flickDe.none { it != it.lowercase() && it.lowercase() in setOf("der", "die", "das", "ich", "und", "ist", "es", "wir", "ein", "eine", "in", "zu", "nicht", "sie") }, "German flick words: $flickDe")
    }

    @Test
    fun incognitoAndPasswordFieldsPublishNoWordsAndNeverTouchThePredictor() {
        val fields = mapOf(
            "incognito" to InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null, 0),
            "password" to InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0, null, 0),
        )
        for ((name, profile) in fields) {
            val ex = ManualExecutor()
            val (recorder, predictor) = typeInto(profile, "th", ex)
            assertEquals(emptyList(), recorder.flick, name)
            assertFalse(predictor.isBuilt, "$name: the engine was never built")
            assertEquals(0, ex.queued.size, "$name: nothing was prepared")
        }
    }

    @Test
    fun digitsAndPunctuationGetNothingAndAnswersAreFast() {
        dicts.get("en_qwerty")
        val p = predictor()
        assertEquals(emptyList(), p.predict(request("abc1"), emptyList()))
        p.predict(request(""), emptyList())
        val inputs = listOf(request(""), request("t"), request("th", previous = listOf("all")), request("pro"), request("con", previous = listOf("the")))
        repeat(200) { for (r in inputs) p.predict(r, emptyList()) }
        val t0 = System.nanoTime()
        var n = 0
        repeat(200) { for (r in inputs) { p.predict(r, emptyList()); n++ } }
        val ms = (System.nanoTime() - t0) / 1e6 / n
        println("flick predictor: %.3f ms per call".format(ms))
        assertTrue(ms < 5.0, "took $ms ms per call")
    }

    @Test
    fun withSeveralLanguagesTheWordsFollowTheLanguageOfTheSentence() {
        dicts.get("en_qwerty")
        dicts.getOthers("en_qwerty", listOf("hi_latn_qwerty"))
        val p = predictor()
        var language: String? = null
        p.setLanguageHint { language }
        val english = byLetter(p.predict(request("bah", previous = listOf("kal")), emptyList()))
        language = "hi-latn"
        val hinglish = byLetter(p.predict(request("bah", previous = listOf("kal")), emptyList()))
        assertEquals("bahut", hinglish["u"], "the Hinglish word on its key: $hinglish")
        assertTrue(english["u"] != "bahut", "the layout's language without the hint: $english")
        // a language whose dictionary is not held falls back to the layout's words
        language = "de"
        assertEquals(english, byLetter(p.predict(request("bah", previous = listOf("kal")), emptyList())))
        // and the layout's own language is the layout's engine
        language = "en"
        assertEquals(english, byLetter(p.predict(request("bah", previous = listOf("kal")), emptyList())))
    }
}
