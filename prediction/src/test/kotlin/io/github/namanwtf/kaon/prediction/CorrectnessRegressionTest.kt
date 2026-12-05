package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Regressions found in review: capitalisation of ordinary words, apostrophes, German ss/ß, NFC input, data policy. */
class CorrectnessRegressionTest {
    private val en = TestDicts.engine("en")

    @Test fun ordinaryLowerCaseWordsAreNeverRewritten() {
        val words = listOf(
            "led", "ram", "un", "mason", "mars", "ken", "joe", "sally", "sam", "leo", "ben", "dan", "mike", "harry", "tom", "tony",
            "chile", "jenny", "jane", "luke", "logan", "kelly", "hr", "will", "mark", "bill", "rose", "may", "march", "august", "grace", "pat", "hope",
            "the", "and", "have", "which", "random", "bright", "stone", "baker", "turkey", "polish", "nice",
        )
        for (w in words) {
            val p = en.predict(w, null, 3)
            val a = p.autoCorrect?.text
            assertTrue(a == null || a == w, "'$w' was rewritten to '$a'")
        }
    }

    @Test fun properNounsAndAcronymsAreStillCapitalised() {
        for ((typed, expected) in listOf("london" to "London", "paris" to "Paris", "monday" to "Monday", "usa" to "USA", "nasa" to "NASA", "i" to "I", "i'm" to "I'm", "iphone" to "iPhone", "tv" to "TV")) {
            assertEquals(expected, en.predict(typed, null, 3).autoCorrect?.text, typed)
        }
    }

    @Test fun theProperNounListHasNoOrdinaryEnglishWords() {
        // every entry that would be force-capitalised must not be one of the everyday words listed in the review
        val en = TestDicts.load("en")
        for (w in listOf("led", "ram", "un", "mason", "mars", "ken", "joe", "sally", "sam", "leo", "ben", "dan")) {
            assertEquals(w, en.displayForm(w), "$w is capitalised by the dictionary")
        }
    }

    @Test fun possessivePluralsAndOtherApostropheWordsKeepTheirApostrophe() {
        for (w in listOf("parents'", "players'", "teachers'", "kids'", "dogs'", "students'", "ma'am", "friends'", "boys'", "girls'", "cats'", "o'clock", "rock'n'roll")) {
            val p = en.predict(w, null, 3)
            assertNull(p.autoCorrect, "$w -> ${p.autoCorrect?.text}")
            val p2 = en.predict(w, "the", 3, atSentenceStart = false)
            assertNull(p2.autoCorrect, "$w after 'the' -> ${p2.autoCorrect?.text}")
        }
    }

    @Test fun addingAMissingApostropheIsStillCorrected() {
        for ((typed, expected) in listOf("dont" to "don't", "cant" to "can't", "im" to "I'm", "wont" to "won't", "didnt" to "didn't", "ive" to "I've")) {
            assertEquals(expected, en.predict(typed, null, 3).autoCorrect?.text, typed)
        }
    }

    @Test fun germanSsIsNeverAutoCorrectedButEszettIsOffered() {
        val de = TestDicts.engine("de")
        for (w in listOf("weiss", "strasse", "gross", "fuss", "heiss", "grüsse")) {
            val p = de.predict(w, null, 5)
            val auto = p.autoCorrect?.text
            assertTrue(auto == null || auto == w, "$w was auto-corrected to $auto")
        }
        assertTrue(de.predict("weiss", null, 5).suggestions.any { it.text == "weiß" }, "weiß offered for weiss")
        assertTrue(de.predict("strasse", null, 5).suggestions.any { it.text == "straße" }, "straße offered for strasse")
        val weiss = de.predict("weiss", null, 5)
        assertTrue(weiss.suggestions.none { it.text == "weise" && it.text == weiss.autoCorrect?.text })
    }

    @Test fun combiningAccentsAreComposedBeforeLookup() {
        assertTrue(en.isValidWord("café"))
        val p = en.predict("café", null, 3)
        assertEquals("café", p.typed)
        assertTrue(p.typedIsValid)
        assertNull(p.autoCorrect)
        val fr = TestDicts.engine("fr")
        assertTrue(fr.isValidWord("été"))
        assertTrue(fr.predict("éte", null, 3).suggestions.any { it.text == "été" })
        assertEquals(fr.nextWords("été", 3), fr.nextWords("été", 3))
    }

    @Test fun userLearnedBigramsNeedKnownWords() {
        val u = UserDictionary(true) { 20000L }
        val engine = TestDicts.engine("en", user = u)
        repeat(5) { u.learnBigram("my", "teh", previousKnown = true, nextKnown = false) }
        repeat(5) { u.learnBigram("correct", "horsebatterystaple") }
        assertTrue(engine.nextWords("my", 5).none { it.text == "teh" })
        assertEquals(0, u.bigramTotal)
    }

    // ---- data policy ---------------------------------------------------------------------------------------------

    @Test fun excludedWordsAreNotInAnyShippedDictionary() {
        val prefixes = listOf("cla" + "ude", "an" + "thro" + "pic")
        var checked = 0
        for (lang in TestDicts.languages()) {
            val d = TestDicts.load(lang)
            d.forEachEntry { word, display, _, _ ->
                checked++
                for (p in prefixes) {
                    assertTrue(!word.lowercase().startsWith(p) && !display.lowercase().startsWith(p), "$lang contains an excluded word: $word")
                }
            }
            val bytes = java.io.File(TestDicts.dir, "$lang.kdic").readBytes()
            val text = String(bytes, Charsets.ISO_8859_1).lowercase()
            for (p in prefixes) assertTrue(!text.contains(p), "$lang.kdic contains '$p' as raw bytes")
        }
        assertTrue(checked > 1_000_000, "checked only $checked entries")
    }

    @Test fun hindiOffensiveWordsAreFlagged() {
        val hi = TestDicts.load("hi")
        var flagged = 0
        hi.forEachEntry { _, _, _, flags -> if (flags and WordFlags.OFFENSIVE != 0) flagged++ }
        assertTrue(flagged >= 10, "only $flagged Hindi words are flagged offensive")
        // the engine does not suggest them
        val engine = TestDicts.engine("hi")
        val all = hi.words().filter { hi.flags(it) and WordFlags.OFFENSIVE != 0 }
        for (w in all.take(20)) {
            val prefix = w.take(2)
            assertTrue(engine.predict(prefix, null, 8).suggestions.none { it.text == w }, "$w suggested after '$prefix'")
        }
    }

    @Test fun noJunkContractionStubsInEnglish() {
        val e = TestDicts.load("en")
        for (w in listOf("i's", "i'l", "i'v")) assertTrue(!e.contains(w), "$w should not be a word")
        for (w in listOf("i'm", "i'd", "i'll", "i've", "don't")) assertTrue(e.contains(w), "$w missing")
    }

    @Test fun forcedContractionsAreEnglishRules() {
        val other = KdicDictionary.read(KdicWriter.write("sv", listOf(WordEntry("cant", 150), WordEntry("wont", 150), WordEntry("och", 220))))
        val enDict = TestDicts.load("en")
        // English first: "cant" -> "can't"
        assertEquals("can't", PredictionEngine(listOf(enDict, other), null, TestDicts.qwerty).predict("cant", null, 3).autoCorrect?.text)
        // another language first that has the word: it stays
        val p = PredictionEngine(listOf(other, enDict), null, TestDicts.qwerty).predict("cant", null, 3)
        assertNull(p.autoCorrect)
        assertTrue(p.typedIsValid)
        // another language first that does not have the word: still corrected
        val de = TestDicts.load("de")
        assertEquals("can't", PredictionEngine(listOf(de, enDict), null, TestDicts.qwerty).predict("cant", null, 3).autoCorrect?.text)
    }

    @Test fun zeroCandidatesPerDictionaryDoesNotCrash() {
        val e = PredictionEngine(listOf(TestDicts.load("en")), null, TestDicts.qwerty, PredictionConfig(candidatesPerDictionary = 0))
        e.predict("teh", null, 3)
        e.predict("th", "the", 3)
        val e2 = PredictionEngine(listOf(TestDicts.load("en")), null, TestDicts.qwerty, PredictionConfig(candidatesPerDictionary = -3))
        e2.predict("teh", null, 3)
    }
}
