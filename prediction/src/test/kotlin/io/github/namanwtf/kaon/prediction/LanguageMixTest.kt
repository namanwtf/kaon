package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Typing several languages at once ([LanguageMix]): which language a word is in, and how the engines' answers merge. */
class LanguageMixTest {
    private val en = TestDicts.load("en")
    private val hi = TestDicts.load("hi-latn")
    private val es = TestDicts.load("es")
    private val de = TestDicts.load("de")
    private val fr = TestDicts.load("fr")

    private fun mixOf(vararg d: KdicDictionary) = LanguageMix(d.map { LanguageMix.Lang(it.language, it) })

    private fun engine(d: KdicDictionary) = PredictionEngine(listOf(d), null, TestDicts.qwerty)

    /** What the keyboard does: every language asked, the answers merged with the shares the sentence gives. */
    private fun predict(mix: LanguageMix, typed: String, previous: List<String>, max: Int = 3): Prediction {
        val shares = mix.context(previous)
        val results = mix.languages.map { engine(it.dictionary).predict(typed, previous.lastOrNull(), max + 2, previous.isEmpty()) }
        return mix.merge(typed, results, mix.languages.map { typed }, mix.languages.map { "" }, shares, max, TestDicts.qwerty)
    }

    private fun next(mix: LanguageMix, previous: List<String>, max: Int = 3): List<String> {
        val shares = mix.context(previous)
        return mix.mergeWords(mix.languages.map { engine(it.dictionary).nextWords(previous.lastOrNull(), max + 2) }, shares, max).map { it.text.lowercase() }
    }

    @Test fun anAccentTheUserTypedIsToldApartFromOneLeftOut() {
        val es = java.util.Locale.forLanguageTag("es")
        assertTrue(LanguageMix.dropsTypedAccent("qué", "que", es))
        assertTrue(LanguageMix.dropsTypedAccent("Sí", "si", es))
        assertTrue(LanguageMix.dropsTypedAccent("perchè", "perché", es), "an accent changed")
        assertTrue(!LanguageMix.dropsTypedAccent("que", "qué", es), "an accent put in")
        assertTrue(!LanguageMix.dropsTypedAccent("qué", "qué", es))
        assertTrue(!LanguageMix.dropsTypedAccent("tú", "te", es), "another letter")
        assertTrue(LanguageMix.dropsTypedAccent("más", "mas", es), "más -> mas drops it")
    }

    @Test fun calibrationPutsTheDictionariesOnOneScale() {
        // Hinglish counts its English words on top of its Hindi ones: more than the whole, so it is scaled down
        assertTrue(LanguageMix.calibrationOf(hi) > LanguageMix.calibrationOf(en) + 0.1f)
        for (d in listOf(en, es, de, fr)) assertTrue(Math.abs(LanguageMix.calibrationOf(d)) < 0.1f, d.language)
        // worked out once per dictionary
        assertEquals(LanguageMix.calibrationOf(en), LanguageMix.calibrationOf(en))
    }

    @Test fun theSentenceSaysWhichLanguageComesNext() {
        val mix = mixOf(en, hi)
        val start = mix.context(emptyList())
        assertEquals(0, mix.likeliest(start), "the layout's language leads at the start")
        assertEquals(1f, start.sum(), 1e-4f)
        assertEquals(1, mix.likeliest(mix.context(listOf("mujhe", "nahi"))), "after Hinglish words")
        assertEquals(0, mix.likeliest(mix.context(listOf("I", "would", "like", "to"))), "after English words")
        // a sentence that switched: the last words count most
        assertEquals(1, mix.likeliest(mix.context(listOf("the", "meeting", "kal", "subah"))))
        // words no language knows (a name, a number) change nothing
        val before = mix.context(listOf("mujhe"))
        val after = mix.context(listOf("mujhe", "5"))
        assertEquals(before[1], after[1], 1e-4f)
    }

    @Test fun eachWordGetsItsLanguage() {
        val mix = mixOf(en, hi)
        assertEquals(1, mix.languageOf("yaar", listOf("late")), "yaar is Hinglish even after an English word")
        assertEquals(0, mix.languageOf("meeting", emptyList()), "an English word is English")
        assertEquals(1, mix.languageOf("hai", listOf("kal", "meeting")))
        assertEquals(0, mix.languageOf("tomorrow", listOf("see", "you")))
        // a new word goes with the sentence
        assertEquals(1, mix.languageOf("zxqvw", listOf("mujhe", "nahi", "pata")))
        assertEquals(0, mix.languageOf("zxqvw", listOf("I", "do", "not", "know")))
        val es2 = mixOf(en, es)
        assertEquals(1, es2.languageOf("playa", listOf("vamos", "a", "la")))
        assertEquals(0, es2.languageOf("weekend", listOf("this")))
        // a language without word pairs (Spanish with "Next-word suggestions from the new language data" off) is judged too
        val esNoPairs = mixOf(en, es.withoutPairs())
        assertEquals(1, esNoPairs.languageOf("playa", listOf("vamos", "a", "la")))
        assertEquals(0, esNoPairs.languageOf("weekend", listOf("this")))
        assertEquals(1, esNoPairs.languageOf("cansada", listOf("estoy", "muy")))
    }

    @Test fun aWordOfEitherLanguageIsNeverTurnedIntoTheOther() {
        val mix = mixOf(en, hi)
        for (w in listOf("hai", "yaar", "nahi", "accha", "kya", "bahut", "abhi", "mujhe", "theek")) {
            assertNull(predict(mix, w, listOf("the", "meeting")).autoCorrect, "$w in an English sentence")
            assertNull(predict(mix, w, listOf("kal")).autoCorrect, "$w in a Hinglish sentence")
        }
        assertNull(predict(mix, "theek", listOf("kal", "sab")).autoCorrect)
        for (w in listOf("meeting", "late", "please", "tomorrow", "office")) assertNull(predict(mix, w, listOf("kal", "subah")).autoCorrect, w)
        val es2 = mixOf(en, es)
        for (w in listOf("playa", "leche", "mañana", "gracias", "cansada")) assertNull(predict(es2, w, listOf("this", "is")).autoCorrect, w)
        assertNull(predict(es2, "cansada", listOf("estoy", "muy")).autoCorrect)
    }

    @Test fun typosAreStillFixedInEitherLanguage() {
        val mix = mixOf(en, hi)
        assertEquals("the", predict(mix, "teh", listOf("see"))?.autoCorrect?.text?.lowercase())
        assertEquals("tomorrow", predict(mix, "tomorow", listOf("see", "you")).autoCorrect?.text)
        // English rules hold although Hinglish writes these without the apostrophe too
        assertEquals("don't", predict(mix, "dont", listOf("please")).autoCorrect?.text)
        assertEquals("I'm", predict(mix, "im", emptyList()).autoCorrect?.text)
        // a Hinglish slip is fixed into the Hinglish word
        val fixed = predict(mix, "bahit", listOf("mujhe")).suggestions.map { it.text }
        assertTrue("bahut" in fixed, fixed.toString())
    }

    @Test fun bothLanguagesAreOffered() {
        val mix = mixOf(en, hi)
        val hinglish = predict(mix, "yaa", listOf("late", "be", "don't")).suggestions.map { it.text.lowercase() }
        assertTrue("yaar" in hinglish, hinglish.toString())
        val english = predict(mix, "tomo", listOf("see", "you")).suggestions.map { it.text.lowercase() }
        assertTrue("tomorrow" in english, english.toString())
        // a word both offer is offered once
        val both = predict(mix, "meet", listOf("kal")).suggestions.map { it.text.lowercase() }
        assertEquals(both.distinct(), both)
    }

    @Test fun aCapitalOfOneLanguageIsNotForcedOnAWordOfTheOther() {
        val mix = mixOf(en, de)
        // "hand" is English; German writes "Hand"
        assertNull(predict(mix, "hand", listOf("my", "left")).autoCorrect)
    }

    @Test fun nextWordsFollowTheSentence() {
        val mix = mixOf(en, hi)
        assertTrue(next(mix, listOf("thank")).contains("you"))
        val afterKya = next(mix, listOf("tum", "kya"))
        assertTrue(afterKya.any { it in setOf("hai", "kar", "hua", "baat", "haal") }, afterKya.toString())
    }

    @Test fun oneLanguageIsTheEnginesOwnAnswer() {
        val mix = mixOf(en)
        val e = engine(en)
        for (w in listOf("teh", "helo", "tomo", "dont")) {
            val p = e.predict(w, "see", 5, false)
            val m = mix.merge(w, listOf(p), listOf(w), listOf(""), mix.context(listOf("see")), 3)
            assertEquals(p.autoCorrect?.text, m.autoCorrect?.text, w)
            assertEquals(p.suggestions.take(3).map { it.text }, m.suggestions.map { it.text }, w)
        }
        assertNotNull(mix.context(emptyList()))
    }

    @Test fun aPairIsLookedUpWithoutSpellingTheFollowersOut() {
        for (prev in listOf("the", "i", "thank", "going")) {
            val followers = en.followersOf(prev)
            assertTrue(followers.isNotEmpty(), prev)
            for (f in followers) assertEquals(f.probability, en.pairProbability(prev, f.word), 1e-6f, "$prev ${f.word}")
        }
        assertEquals(0f, en.pairProbability("thank", "zebra"))
        assertEquals(0f, en.pairProbability("qqqq", "you"))
        assertEquals(0f, es.withoutPairs().pairProbability("de", "la"), "no pairs in this dictionary")
    }

    @Test fun theCaseOfTheWordsBeforeDoesNotMatter() {
        val mix = mixOf(en, hi)
        val lower = mix.context(listOf("mujhe", "lagta", "hai"))
        val upper = mix.context(listOf("Mujhe", "Lagta", "HAI"))
        for (i in lower.indices) assertEquals(lower[i], upper[i], 1e-5f)
        assertEquals(mix.context(listOf("thank", "you")).toList(), mix.context(listOf("Thank", "you")).toList())
    }

    @Test fun theCalibrationOfADictionaryReadAgainIsNotWorkedOutAgain() {
        val again = KdicDictionary.read(java.io.File(TestDicts.dir, "en.kdic").readBytes())
        assertTrue(again !== en)
        assertEquals(LanguageMix.calibrationOf(en), LanguageMix.calibrationOf(again))
    }

    @Test fun languageOfWithTheSharesGivesTheSameAnswer() {
        val mix = mixOf(en, hi)
        for ((w, prev) in listOf("yaar" to listOf("be", "late"), "meeting" to listOf("kal"), "hai" to emptyList(), "the" to listOf("mujhe"))) {
            assertEquals(mix.languageOf(w, prev), mix.languageOf(w, prev.lastOrNull(), mix.context(prev)), w)
        }
    }

    @Test fun aSlipIsJudgedByItsKindNotByTheEnginesScore() {
        val mix = mixOf(en, hi)
        // one key next to the meant one, in an English sentence: fixed though the typo is a Hinglish word
        for (previous in listOf(listOf("i", "have"), listOf("the", "meeting"), listOf("over"))) {
            assertEquals("been", predict(mix, "beej", previous).autoCorrect?.text, "beej after $previous")
        }
        // A is nowhere near E: "yaar" is no slip of "year"
        assertNull(predict(mix, "yaar", listOf("the", "meeting")).autoCorrect)
        // German words one key from English ones, in an English sentence
        val deMix = mixOf(en, de)
        for (previous in listOf(listOf("it", "is"), listOf("we", "need"))) {
            assertEquals("very", predict(deMix, "verh", previous).autoCorrect?.text)
            assertEquals("more", predict(deMix, "mord", previous).autoCorrect?.text)
        }
    }

    @Test fun englishContractionsOnlyOnTheEnglishLayout() {
        // French layout, English typed at once: "dont" is a French word
        val frEn = mixOf(fr, en)
        assertNull(predict(frEn, "dont", listOf("la", "femme")).autoCorrect)
        val deEn = mixOf(de, en)
        assertNull(predict(deEn, "im", listOf("ich", "bin")).autoCorrect)
        // English layout: the English rule as with one language
        assertEquals("don't", predict(mixOf(en, fr), "dont", listOf("please")).autoCorrect?.text)
    }

    @Test fun aLearnedWordIsOnlyChangedByTheUsersOwnCorrection() {
        val user = UserDictionary()
        repeat(3) { user.learnTypedWord("holaa", false) }
        assertTrue(user.isLearnedWord("holaa"))
        val mix = LanguageMix(listOf(LanguageMix.Lang("en", en, user), LanguageMix.Lang("es", es)))
        val shares = mix.context(listOf("yo", "creo", "que"))
        val results = mix.languages.map { engine(it.dictionary).predict("holaa", "que", 5, false) }
        assertNotNull(results[1].autoCorrect, "Spanish alone would correct it")
        assertNull(mix.merge("holaa", results, listOf("holaa", "holaa"), listOf("", ""), shares, 3).autoCorrect)
        // the user's own pair still applies
        val own = Prediction("holaa", listOf(Suggestion("hola", Float.MAX_VALUE, SuggestionKind.CORRECTION, fromUser = true)), Suggestion("hola", Float.MAX_VALUE, SuggestionKind.CORRECTION, fromUser = true), true)
        assertEquals("hola", mix.merge("holaa", listOf(own, results[1]), listOf("holaa", "holaa"), listOf("", ""), shares, 3).autoCorrect?.text)
        // a word the user only picked or typed (boosted by their dictionary, so marked as theirs) is no taught correction
        val picked = Suggestion("hola", 6f, SuggestionKind.CORRECTION, fromUser = true)
        val boosted = Prediction("holaa", listOf(picked), picked, false)
        assertNull(mix.merge("holaa", listOf(boosted, results[1]), listOf("holaa", "holaa"), listOf("", ""), shares, 3).autoCorrect)
    }
}
