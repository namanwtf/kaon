package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import kotlin.test.Test
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Pick swiped words by the sentence": the context the keyboard builds from the dictionary's word pairs and the user's own. */
class SwipeContextSourceTest {

    private val dicts = SwipeTestSupport.dictionaries

    @Test
    fun beforeTheDictionaryIsInMemoryThereIsNoContext() {
        val fresh = io.github.namanwtf.kaon.ime.KdicDictionaries(object : io.github.namanwtf.kaon.ime.DictionarySource {
            override fun has(language: String) = false
            override fun open(language: String) = throw java.io.IOException("none")
        })
        assertNull(SwipeContextSource(fresh, null).priorFor("en_qwerty", "we"))
    }

    @Test
    fun theWordPairsOfTheDictionaryFavourTheWordThatFitsTheSentence() {
        val dict = assertNotNull(dicts.get("en_qwerty"))
        val prior = assertNotNull(SwipeContextSource(dicts, null).priorFor("en_qwerty", "We"))
        assertTrue(prior.bonus("are", dict.frequency("are")) > 0.0)
        assertTrue(prior.bonus("are", dict.frequency("are")) > prior.bonus("art", dict.frequency("art")))
        // the start of a sentence uses the sentence starters
        val start = assertNotNull(SwipeContextSource(dicts, null).priorFor("en_qwerty", null))
        assertTrue(start.bonus("the", dict.frequency("the")) >= 0.0)
    }

    @Test
    fun theUsersOwnPairsCount() {
        assertNotNull(dicts.get("en_qwerty"))
        val store = UserDictionaryStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 30_000L)
        val user = store.dictionaryNow("en")
        repeat(6) { user.learnBigram("zorblax", "quibble", previousKnown = true, nextKnown = true) }
        val prior = assertNotNull(SwipeContextSource(dicts, store).priorFor("en_qwerty", "Zorblax"))
        assertTrue(prior.bonus("quibble", 0) > 0.0)
        assertEquals(0.0, prior.bonus("table", 150))
        // nothing is learned by reading the context
        val before = user.followersOf("zorblax")
        SwipeContextSource(dicts, store).priorFor("en_qwerty", "zorblax")
        assertEquals(before, user.followersOf("zorblax"))
    }

    private fun storeWith(vararg pairs: Triple<String, String, Int>): UserDictionaryStore {
        val store = UserDictionaryStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 30_000L)
        val user = store.dictionaryNow("en")
        for ((a, b, n) in pairs) repeat(n) { user.learnBigram(a, b, previousKnown = true, nextKnown = true) }
        return store
    }

    /**
     * The user's habits are never turned around: the word written more often after the previous one has the larger
     * probability, and never a smaller bonus. Both can be at the cap (every follower above about 2 % is): a tie, which leaves
     * the decoder's own order, is allowed; a reversal is not.
     */
    @Test
    fun whatTheUserWritesMoreOftenAfterAWordIsNeverPutBehind() {
        val dict = assertNotNull(dicts.get("en_qwerty"))
        fun check(store: UserDictionaryStore, previous: String, more: String, less: String) {
            val prior = assertIs<SwipeContextPrior>(SwipeContextSource(dicts, store).priorFor("en_qwerty", previous))
            assertTrue(prior.probability(more) > prior.probability(less), "$previous: P($more) > P($less)")
            assertTrue(prior.bonus(more, dict.frequency(more)) >= prior.bonus(less, dict.frequency(less)), "$previous: $less not ahead of $more")
        }
        // "going to" six times and "going too" once ("too" was put ahead by the first version of the context)
        check(storeWith(Triple("going", "to", 6), Triple("going", "too", 1)), "going", "to", "too")
        check(storeWith(Triple("one", "of", 5), Triple("one", "off", 1)), "One", "of", "off")
        // and the other way round
        check(storeWith(Triple("going", "too", 6), Triple("going", "to", 1)), "going", "too", "to")
    }

    @Test
    fun theUsersShareIsOverAllTheirUsesOfThePreviousWord() {
        // ten followers of "zorblax" used twice each and one used four times: its share is 4 / 24, not a share of the top 8
        val ten = listOf("apple", "bread", "chair", "dance", "eagle", "fable", "grape", "house", "igloo", "jelly")
        val pairs = ten.map { Triple("zorblax", it, 2) } + Triple("zorblax", "quibble", 4)
        val prior = assertIs<SwipeContextPrior>(SwipeContextSource(dicts, storeWith(*pairs.toTypedArray())).priorFor("en_qwerty", "zorblax"))
        assertEquals(4.0 / 24.0, prior.probability("quibble"), 1e-6)
    }

    @Test
    fun thePreviousWordIsReadLikeTheSuggestionBarReadsIt() {
        val store = storeWith(Triple("don't", "worry", 6))
        // a curly apostrophe and a decomposed accent are the same word as the bar sees it
        val curly = assertNotNull(SwipeContextSource(dicts, store).priorFor("en_qwerty", "Don\u2019t"))
        assertTrue(curly.bonus("worry", 0) > 0.0)
    }
    /**
     * "Next-word suggestions from the new language data" off: the dictionary's pairs of the languages that got them after
     * 0.1.15 are not read (German here), as on the strip; English (and Hinglish) read theirs either way; the user's own pairs
     * count either way.
     */
    @Test
    fun withTheNewLanguageDataOffOnlyThePairsOf0115AndTheUsersOwnAreRead() {
        // one language is in memory at a time: German first, English further down
        assertNotNull(dicts.get("de_qwertz"))
        var on = true
        val source = SwipeContextSource(dicts, null, nextWordData = { on })
        assertNotNull(source.priorFor("de_qwertz", "ich"))
        assertNotNull(source.priorFor("de_qwertz", null))
        on = false
        assertNull(source.priorFor("de_qwertz", "ich"))
        assertNull(source.priorFor("de_qwertz", null))
        // English had its pairs in 0.1.15: the same either way
        assertNotNull(dicts.get("en_qwerty"))
        val en = assertIs<SwipeContextPrior>(source.priorFor("en_qwerty", "We"))
        on = true
        val enOn = assertIs<SwipeContextPrior>(source.priorFor("en_qwerty", "We"))
        assertEquals(enOn.probability("are"), en.probability("are"))
        // the user's own German pairs still count with it off
        assertNotNull(dicts.get("de_qwertz"))
        val store = UserDictionaryStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 30_000L)
        repeat(6) { store.dictionaryNow("de").learnBigram("zorblax", "quibble", previousKnown = true, nextKnown = true) }
        val prior = assertNotNull(SwipeContextSource(dicts, store, nextWordData = { false }).priorFor("de_qwertz", "zorblax"))
        assertTrue(prior.bonus("quibble", 0) > 0.0)
    }

    /** "Sharper swipe matching" gives the context its larger cap; off, the cap of 0.1.22. */
    @Test
    fun theParametersComeFromTheSettingAtEachStroke() {
        val dict = assertNotNull(dicts.get("en_qwerty"))
        var sharper = true
        val source = SwipeContextSource(dicts, null, params = { if (sharper) SwipeContextPrior.Params.SHARPER else SwipeContextPrior.Params() })
        val now = assertNotNull(source.priorFor("en_qwerty", "going"))
        sharper = false
        val old = assertNotNull(source.priorFor("en_qwerty", "going"))
        val f = dict.frequency("to")
        assertEquals(SwipeContextPrior.Params().cap, old.bonus("to", f), 1e-9)
        assertTrue(now.bonus("to", f) > old.bonus("to", f), "a likely follower gets more than the old cap")
        assertTrue(now.bonus("to", f) <= SwipeContextPrior.SHARPER_CAP + 1e-9)
        // the default keeps the parameters of 0.1.22
        assertEquals(old.bonus("to", f), assertNotNull(SwipeContextSource(dicts, null).priorFor("en_qwerty", "going")).bonus("to", f), 1e-9)
    }

    // ------------------------------------------------------------------ "Read the words before with Better suggestions"

    private val english: io.github.namanwtf.kaon.prediction.KdlmModel by lazy {
        val gz = listOf("../tools/dicts/predpacks", "tools/dicts/predpacks").map { java.io.File(it, "en.kdlm.gz") }.first { it.isFile }
        io.github.namanwtf.kaon.prediction.KdlmModel.read(java.util.zip.GZIPInputStream(gz.inputStream()).use { it.readBytes() })
    }

    @Test
    fun offTheModelIsNeverAskedForAndThePriorIsThatOf0136() {
        val dict = assertNotNull(dicts.get("en_qwerty"))
        var asked = 0
        val off = SwipeContextSource(dicts, null, modelContext = { false }, models = { asked++; english })
        val plain = SwipeContextSource(dicts, null)
        for (before in listOf(listOf("the", "war"), listOf("we"), emptyList())) {
            val prev = before.lastOrNull()
            val a = assertIs<SwipeContextPrior>(off.priorFor("en_qwerty", prev, before))
            val b = assertIs<SwipeContextPrior>(plain.priorFor("en_qwerty", prev))
            for (w in listOf("hero", "help", "are", "were", "we're", "the", "to", "too")) assertEquals(b.bonus(w, dict.frequency(w)), a.bonus(w, dict.frequency(w)), w)
        }
        // on, but only the word before known (the service off): the same, and nothing asked
        val on = SwipeContextSource(dicts, null, modelContext = { true }, models = { asked++; english })
        assertIs<SwipeContextPrior>(on.priorFor("en_qwerty", "war"))
        assertEquals(0, asked, "no model is looked for")
    }

    @Test
    fun withoutAnOpenDownloadNothingChanges() {
        val dict = assertNotNull(dicts.get("en_qwerty"))
        val source = SwipeContextSource(dicts, null, modelContext = { true }, models = { null })
        val a = assertIs<SwipeContextPrior>(source.priorFor("en_qwerty", "we", listOf("we")))
        val b = assertIs<SwipeContextPrior>(SwipeContextSource(dicts, null).priorFor("en_qwerty", "we"))
        assertEquals(b.bonus("are", dict.frequency("are")), a.bonus("are", dict.frequency("are")))
        // nor with the new language data off (the bar does not use the model then either)
        val dataOff = SwipeContextSource(dicts, null, nextWordData = { false }, modelContext = { true }, models = { english })
        assertIs<SwipeContextPrior>(dataOff.priorFor("en_qwerty", "we", listOf("we")))
        // nor a model of another language
        val other = SwipeContextSource(dicts, null, modelContext = { true }, models = { lang -> if (lang == "de") english else null })
        assertIs<SwipeContextPrior>(other.priorFor("en_qwerty", "we", listOf("we")))
    }

    @Test
    fun withTheDownloadTheTwoWordsBeforePickTheWord() {
        val dict = assertNotNull(dicts.get("en_qwerty"))
        val source = SwipeContextSource(dicts, null, modelContext = { true }, models = { english })
        val prior = assertIs<io.github.namanwtf.kaon.swipe.SwipeModelPrior>(source.priorFor("en_qwerty", "of", listOf("one", "of")))
        fun b(w: String) = prior.bonus(w, dict.frequency(w))
        // "one of the", not "one of they"; and a word that does not fit loses a little
        assertTrue(b("the") > b("they"), "the ${b("the")} they ${b("they")}")
        assertTrue(b("they") < 0.0, "they ${b("they")}")
        assertTrue(b("the") <= io.github.namanwtf.kaon.swipe.SwipeModelPrior.DEFAULT_CAP)
        // the words before are read as the strip reads them: capitals, a curly apostrophe and a full stop make no difference
        val same = assertIs<io.github.namanwtf.kaon.swipe.SwipeModelPrior>(source.priorFor("en_qwerty", "Of", listOf("One", "Of")))
        assertEquals(b("the"), same.bonus("the", dict.frequency("the")), 1e-12)
        // at the start of a sentence the model reads the start
        val start = assertIs<io.github.namanwtf.kaon.swipe.SwipeModelPrior>(source.priorFor("en_qwerty", null, emptyList()))
        assertTrue(start.bonus("the", dict.frequency("the")) > start.bonus("of", dict.frequency("of")))
        // after a word the model does not know, the pairs decide exactly as without it
        val unknown = assertIs<io.github.namanwtf.kaon.swipe.SwipeModelPrior>(source.priorFor("en_qwerty", "zorblaxq", listOf("zorblaxq")))
        val pairs = SwipeContextSource(dicts, null).priorFor("en_qwerty", "zorblaxq")
        for (w in listOf("the", "is", "are")) assertEquals(pairs?.bonus(w, dict.frequency(w)) ?: 0.0, unknown.bonus(w, dict.frequency(w)))
    }
}
