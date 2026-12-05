package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [PredictionEngine.flickWords]: one word per next letter, in context, quickly. */
class FlickWordsTest {
    private val en = TestDicts.engine("en")

    private fun letterOf(typed: String, w: Suggestion) = w.text.lowercase()[typed.length]

    @Test fun everyWordContinuesWhatWasTypedWithItsOwnLetter() {
        for (typed in listOf("t", "th", "pro", "Th", "TH", "unc")) {
            val words = en.flickWords(typed)
            assertTrue(words.isNotEmpty(), typed)
            val letters = words.map { letterOf(typed, it) }
            assertEquals(letters.distinct(), letters, "one word per letter for '$typed'")
            for (w in words) {
                assertTrue(w.text.length > typed.length && w.text.lowercase().startsWith(typed.lowercase()), "'${w.text}' for '$typed'")
            }
        }
    }

    @Test fun caseFollowsTheTypedWord() {
        assertTrue(en.flickWords("Th").all { it.text[0] == 'T' && it.text[1] == 'h' }, "capitalised")
        assertTrue(en.flickWords("TH").all { it.text == it.text.uppercase() }, "upper case")
        assertTrue(en.flickWords("th").all { it.text[0] == 't' }, "lower case")
    }

    @Test fun theBestWordOfALetterIsTheMostFrequentOne() {
        val byLetter = en.flickWords("th").associateBy { letterOf("th", it) }
        // "that" is far more common than "thaw" or "thalamus"; "the" and "then" and "there" share the letter e
        assertEquals("that", byLetter['a']?.text)
        assertTrue(byLetter['e']?.text in listOf("the", "then", "there", "them", "these"), byLetter['e']?.text)
    }

    @Test fun nothingTypedGivesAWordForMostLetters() {
        val words = en.flickWords("")
        val firsts = words.map { it.text.lowercase()[0] }
        assertEquals(firsts.distinct(), firsts)
        assertTrue(firsts.size >= 20, "only ${firsts.size} letters have a word")
        assertTrue('t' in firsts && 'a' in firsts)
    }

    @Test fun nothingTypedAtTheStartOfASentenceIsCapitalised() {
        val words = en.flickWords("", null, atSentenceStart = true)
        assertTrue(words.isNotEmpty())
        assertTrue(words.all { it.text[0].isUpperCase() }, words.joinToString { it.text })
    }

    @Test fun thePreviousWordChangesTheChoice() {
        // after "thank" the word on the "y" key is "you"; with no context it is something else or absent
        val after = en.flickWords("", "thank").associateBy { it.text.lowercase()[0] }
        assertEquals("you", after['y']?.text)
        val afterGood = en.flickWords("", "good").associateBy { it.text.lowercase()[0] }
        assertTrue(after.mapValues { it.value.text } != afterGood.mapValues { it.value.text }, "context must matter")
        assertEquals(after['y']?.text, en.flickWords("", "Thank!").associateBy { it.text.lowercase()[0] }['y']?.text, "punctuation of the previous word is ignored")
    }

    @Test fun learnedPicksAndPairsWin() {
        var day = 20000L
        val user = UserDictionary(true) { day }
        repeat(3) { user.learnTypedWord("kaonword", false) }
        val engine = TestDicts.engine("en", user = user)
        val words = engine.flickWords("kao")
        assertEquals("kaonword", words.firstOrNull { letterOf("kao", it) == 'n' }?.text)
    }

    @Test fun offensiveAndNonLetterContinuationsAreLeftOut() {
        // "don" continues with an apostrophe ("don't"): no word on the apostrophe, which is no letter key
        for (w in en.flickWords("don")) assertTrue(w.text.lowercase()[3].isLetter(), w.text)
        assertTrue(en.flickWords("123").isEmpty())
        assertTrue(en.flickWords("a.b").isEmpty())
    }

    @Test fun otherLanguagesAndAccents() {
        val de = TestDicts.engine("de")
        val words = de.flickWords("sch")
        assertTrue(words.isNotEmpty())
        for (w in words) assertTrue(w.text.lowercase().startsWith("sch") && w.text.length > 3, w.text)
        val fr = TestDicts.engine("fr")
        assertTrue(fr.flickWords("é").isNotEmpty() || fr.flickWords("é").isNotEmpty())
    }

    @Test fun anEmptyOrSilentEngineAnswerIsEmptyNotACrash() {
        assertTrue(en.flickWords("zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz").isEmpty())
        assertTrue(en.flickWords("qxqxq").isEmpty())
    }

    @Test fun answersFast() {
        en.warmUp()
        val inputs = listOf("" to null, "t" to "of", "th" to "all", "pro" to null, "con" to "the", "x" to null)
        repeat(300) { for ((t, p) in inputs) en.flickWords(t, p) } // warm the JIT
        val start = System.nanoTime()
        var calls = 0
        repeat(300) { for ((t, p) in inputs) { en.flickWords(t, p); calls++ } }
        val perCallMs = (System.nanoTime() - start) / 1e6 / calls
        println("flickWords: %.3f ms per call".format(perCallMs))
        assertTrue(perCallMs < 5.0, "flickWords took $perCallMs ms per call")
    }
}
