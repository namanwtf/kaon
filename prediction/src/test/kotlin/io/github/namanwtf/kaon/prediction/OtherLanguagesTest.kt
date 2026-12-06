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

    @Test fun mostGermanWordsAreLeftAloneWhenGermanIsEnabled() {
        val v = victims(de)
        assertTrue(v.size >= 5, "the test needs German words that English would rewrite: $v")
        val plain = engine()
        val protected = engine(de)
        var left = 0
        for (w in v) {
            assertTrue(plain.predict(w, null, 3).autoCorrect != null, w)
            assertTrue(protected.predict(w, null, 3).typedIsValid, w)
            assertTrue(protected.isValidWord(w), w)
            if (protected.predict(w, null, 3).autoCorrect == null) left++
        }
        // the frequent ones are kept; a German word is only rewritten when English has a word clearly more frequent (0.5 Zipf)
        assertTrue(left >= v.size * 0.7, "only $left of ${v.size} German words were left alone: $v")
    }

    @Test fun aGermanWordIsNotRewrittenIntoAnEqualWord() {
        // "ich" (very frequent in German) is not turned into the English "inch"
        val e = engine(de)
        assertNull(e.predict("ich", null, 3).autoCorrect)
        assertNull(e.predict("nicht", null, 3).autoCorrect)
    }

    @Test fun englishFixesSurviveOtherLanguages() {
        val id = TestDicts.load("id")
        val fil = TestDicts.load("fil")
        val nl = TestDicts.load("nl")
        val fr = TestDicts.load("fr")
        for (others in listOf(listOf(de), listOf(id), listOf(fil), listOf(nl), listOf(fr), listOf(de, id, fil))) {
            val e = engine(*others.toTypedArray())
            for ((typed, fixed) in listOf("im" to "I'm", "teh" to "the", "dont" to "don't", "thats" to "that's", "youre" to "you're", "nad" to "and", "cant" to "can't")) {
                assertEquals(fixed, e.predict(typed, null, 3).autoCorrect?.text, "$typed with ${others.size} other language(s)")
            }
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
