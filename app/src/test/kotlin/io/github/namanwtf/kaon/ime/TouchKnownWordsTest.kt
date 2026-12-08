package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which words may teach "Learn how you type" ([SuggestionProvider.knowsWord], on the real dictionaries): dictionary words in any
 * case or apostrophe, and learned words only once the user clearly means them, never a slip of a dictionary word.
 */
class TouchKnownWordsTest {
    private val store = PredictionTestSupport.store()
    private val p = PredictionTestSupport.provider(store)

    private fun start(languageId: String = "en_qwerty") {
        p.onInputStarted(languageId, false)
        p.onLetterKeys(PredictionTestSupport.keys(languageId))
        p.suggest(PredictionTestSupport.request("", language = languageId))
    }

    private fun commit(word: String, previous: String = "in") = p.onWordCommitted(word, previous, "en_qwerty")

    private fun knows(word: String, languageId: String = "en_qwerty") = p.knowsWord(word, languageId)

    @Test
    fun dictionaryWordsInAnyCaseAndWithEitherApostrophe() {
        start()
        for (w in listOf("hello", "Hello", "HELLO", "don't", "don’t", "Don’t", "teachers'")) assertTrue(knows(w), w)
        assertFalse(knows("hrllo"))
        assertFalse(knows(""))
    }

    @Test
    fun anElidedWordIsKnownByWhatFollowsTheApostrophe() {
        start("fr_azerty")
        assertTrue(knows("l'homme", "fr_azerty"))
        assertTrue(knows("l’homme", "fr_azerty"))
        assertTrue(knows("L’Homme", "fr_azerty"))
        assertFalse(knows("l'hpmme", "fr_azerty"))
    }

    @Test
    fun aLearnedWordTeachesOnlyOnceTheUserMeansIt() {
        start()
        val user = store.dictionary("en")
        repeat(2) { commit("Koramangala") }
        assertTrue(user.isLearnedWord("koramangala"), "learned after two sightings, as before")
        assertFalse(knows("Koramangala"), "but two sightings do not tell a name from a slip left in the text")
        repeat(7) { commit("Koramangala") }
        assertTrue(knows("Koramangala"), "typed many times")
        assertTrue(knows("koramangala"))

        commit("Vellore")
        p.onSuggestionPicked("Vellore", "in", "en_qwerty")
        assertTrue(knows("Vellore"), "picked from the strip")

        repeat(2) { commit("Zorblax") }
        p.onLearnTouch(true) // a swipe is noted only while a learning switch that uses it is on (see below)
        p.onWordSwiped("Zorblax", "en_qwerty")
        assertTrue(knows("Zorblax"), "swiped")
    }

    @Test
    fun withBothLearningSwitchesOffASwipeChangesNothingAndSavesNothing() {
        val scheduler = PredictionTestSupport.ManualScheduler()
        val s = PredictionTestSupport.store(scheduler = scheduler)
        val q = PredictionTestSupport.provider(s)
        q.onLearnTouch(false)
        q.onLearnNames(false)
        q.onInputStarted("en_qwerty", false)
        q.onLetterKeys(PredictionTestSupport.keys())
        q.suggest(PredictionTestSupport.request(""))
        repeat(2) { q.onWordCommitted("Zorblax", "in", "en_qwerty") }
        s.saveNow()
        val before = s.dictionary("en").serialize()
        q.onWordSwiped("Zorblax", "en_qwerty")
        assertFalse(q.knowsWord("Zorblax", "en_qwerty"), "not noted as chosen")
        assertEquals(String(before), String(s.dictionary("en").serialize()), "nothing learned changed")
        assertEquals(0, scheduler.scheduled.size, "no save scheduled")
        // either switch on: noted, as the switch uses it
        q.onLearnNames(true)
        q.onWordSwiped("Zorblax", "en_qwerty")
        assertTrue(q.knowsWord("Zorblax", "en_qwerty"))
    }

    @Test
    fun aSlipOfADictionaryWordNeverTeachesHoweverOftenItIsLeftInTheText() {
        start()
        val user = store.dictionary("en")
        for (slip in listOf("thw", "hrllo", "teh", "wodl")) {
            repeat(20) { commit(slip) }
            p.onSuggestionPicked(slip, "in", "en_qwerty")
            assertTrue(user.isLearnedWord(slip), slip)
            assertFalse(knows(slip), "$slip is one key or one swap from a dictionary word")
        }
    }

    @Test
    fun whatIsKnownSurvivesASave() {
        start()
        commit("Vellore")
        p.onSuggestionPicked("Vellore", "in", "en_qwerty")
        val again = io.github.namanwtf.kaon.prediction.UserDictionary()
        again.load(store.dictionary("en").serialize())
        assertTrue(again.isConfirmedWord("vellore", io.github.namanwtf.kaon.prediction.KeyNeighbours.NONE) { false })
    }

    // ---- names: a suggestion tap counts once ----

    @Test
    fun oneTapOnANameCountsAsOneWordAfterTheWordBefore() {
        p.onLearnNames(true)
        start()
        commit("Naman", "with")
        commit("Naman", "call") // learned now
        // the user picks "Naman" from the strip after "meet", as the keyboard reports it: committed, then picked
        p.onWordCommitted("Naman", "meet", "en_qwerty")
        p.onSuggestionPicked("Naman", "meet", "en_qwerty")
        val user = store.dictionary("en")
        assertEquals(emptyList(), user.namesAfter("meet", 3), "one pick is one name after \"meet\", not the two the bar asks for")
        val strip = p.suggest(PredictionTestSupport.request("", listOf("meet"))).map { it.text }
        assertFalse("Naman" in strip, "$strip")
    }

    @Test
    fun pickingANameCountsNoMoreThanTypingIt() {
        fun learnedBy(pick: Boolean): List<Pair<String, Float>> {
            val s = PredictionTestSupport.store()
            val q = PredictionTestSupport.provider(s)
            q.onLearnNames(true)
            q.onInputStarted("en_qwerty", false)
            q.suggest(PredictionTestSupport.request(""))
            q.onWordCommitted("Naman", "with", "en_qwerty")
            q.onWordCommitted("Naman", "call", "en_qwerty")
            for (w in listOf("Naman", "you", "Naman", "them")) {
                q.onWordCommitted(w, "meet", "en_qwerty")
                if (pick) q.onSuggestionPicked(w, "meet", "en_qwerty")
            }
            return s.dictionary("en").namesAfter("meet", 3)
        }
        assertEquals(learnedBy(pick = false), learnedBy(pick = true))
    }

    // ---- forgetting from the strip reaches everything that holds the word ----

    @Test
    fun aLongPressOnALearnedSuggestionTellsTheStoresListeners() {
        val forgotten = ArrayList<String>()
        store.addClearListener(object : UserDictionaryStore.ClearListener {
            override fun onForgotten(word: String) { forgotten += word }
            override fun onClearedAll() {}
        })
        val logic = InputLogic(p, object : InputLogic.Listener {
            override fun onSuggestions(candidates: List<Candidate>) {}
            override fun onAutoShift(shift: AutoShift) {}
        }) { 10_000L }
        val ed = FakeTextEditor("")
        logic.startInput(ed, InputProfile.from(android.text.InputType.TYPE_CLASS_TEXT, 0, null, 0))
        p.onLetterKeys(PredictionTestSupport.keys())
        repeat(3) { commit("Zorblax") }
        for (c in "zorb") logic.onText(c.toString())
        val i = logic.currentCandidates.indexOfFirst { it.text.equals("zorblax", ignoreCase = true) }
        assertTrue(i >= 0, logic.currentCandidates.toString())
        assertEquals("zorblax", logic.onCandidateLongPress(i)?.lowercase())
        assertEquals(listOf("zorblax"), forgotten.map { it.lowercase() }, "the swipe lexicon's epoch and the recent words hear of it")
        assertFalse(store.dictionary("en").isLearnedWord("zorblax"))
    }

    @Test
    fun clearingEverythingTellsTheListenersOnlyOnceTheWordsAreGone() {
        start()
        repeat(2) { commit("Koramangala") }
        val seen = ArrayList<Boolean>()
        store.addClearListener(object : UserDictionaryStore.ClearListener {
            override fun onForgotten(word: String) {}
            override fun onClearedAll() { seen += store.dictionary("en").isLearnedWord("koramangala") }
        })
        store.clearAll()
        assertEquals(listOf(false), seen, "a lexicon built on the news must not hold the cleared words")
    }
}
