package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A word that is real in another enabled language is not "corrected" into the main one (and nothing else changes). */
class OtherLanguagesTest {
    private val en = TestDicts.load("en")
    private val de = TestDicts.load("de")
    private val es = TestDicts.load("es")

    private fun engine(vararg others: KdicDictionary) = PredictionEngine(listOf(en), null, TestDicts.qwerty, PredictionConfig(), null, others.toList())

    /** Frequent words of [other] that are not words of English and that English would turn into something else. */
    private fun victims(other: KdicDictionary): List<String> {
        val plain = engine()
        return other.words().filter { it.length in 3..7 && it.none { c -> c == '\'' } && !en.contains(it) && other.frequency(it) / 32f >= 4.0f }
            .filter { w -> plain.predict(w, null, 3).autoCorrect != null }
            .sortedByDescending { other.frequency(it) }.take(40)
    }

    @Test fun germanWordsAreLeftAloneWhenGermanIsEnabled() {
        val v = victims(de)
        assertTrue(v.size >= 5, "the test needs German words that English would rewrite: $v")
        val plain = engine()
        val protected = engine(de)
        for (w in v) {
            assertTrue(plain.predict(w, null, 3).autoCorrect != null, w)
            assertNull(protected.predict(w, null, 3).autoCorrect, w)
            assertTrue(protected.predict(w, null, 3).typedIsValid, w)
            assertTrue(protected.isValidWord(w), w)
        }
    }

    @Test fun suggestionsAndCorrectionsOfEnglishDoNotChange() {
        val plain = engine()
        val two = engine(de, es)
        for (typed in listOf("teh", "wiht", "tomorow", "definately", "wich", "sca", "th", "hello", "thx")) {
            val a = plain.predict(typed, "the", 3)
            val b = two.predict(typed, "the", 3)
            assertEquals(a.suggestions.map { it.text }, b.suggestions.map { it.text }, typed)
            if (!de.contains(typed) && !es.contains(typed)) assertEquals(a.autoCorrect?.text, b.autoCorrect?.text, typed)
        }
    }

    @Test fun anEnglishTypoThatIsNotAWordElsewhereIsStillFixed() {
        val e = engine(de, es)
        assertEquals("the", e.predict("teh", null, 3).autoCorrect?.text)
        assertEquals("definitely", e.predict("definately", null, 3).autoCorrect?.text)
    }

    @Test fun contractionsStayEnglishRules() {
        val e = engine(de)
        assertEquals("don't", e.predict("dont", null, 3).autoCorrect?.text)
        assertEquals("can't", e.predict("cant", null, 3).autoCorrect?.text)
    }
}
