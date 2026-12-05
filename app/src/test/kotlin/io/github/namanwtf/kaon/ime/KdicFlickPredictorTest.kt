package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.gesture.NoFlickWords
import io.github.namanwtf.kaon.gesture.SeedFlickPredictor
import io.github.namanwtf.kaon.ime.PredictionTestSupport.request
import io.github.namanwtf.kaon.ime.swipe.KdicSwipeWordSource
import kotlin.test.Test
import kotlin.test.assertEquals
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

    @Test
    fun aTypedPrefixGetsOneWordPerNextLetterThatContinuesIt() {
        dicts.get("en_qwerty")
        val words = predictor().predict(request("th"), emptyList())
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
        assertEquals("That", byLetter(predictor().predict(request("Th"), emptyList()))["a"])
        assertEquals("THAT", byLetter(predictor().predict(request("TH"), emptyList()))["a"])
    }

    @Test
    fun nothingTypedAfterAWordGivesTheNextWordOnItsLetter() {
        dicts.get("en_qwerty")
        val words = byLetter(predictor().predict(request("", previous = listOf("thank")), emptyList()))
        assertEquals("you", words["y"])
        for ((letter, w) in words) assertTrue(w.lowercase().startsWith(letter), "$w on $letter")
        assertTrue(words.size >= 15, "most keys have a word: ${words.keys}")
    }

    @Test
    fun theStartOfASentenceIsCapitalised() {
        dicts.get("en_qwerty")
        val words = predictor().predict(request(""), emptyList())
        assertTrue(words.isNotEmpty())
        assertTrue(words.all { it.word[0].isUpperCase() }, words.joinToString { it.word })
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
        assertEquals("that", byLetter(predictor().predict(request("th"), emptyList()))["a"])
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
}
