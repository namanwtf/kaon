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

    // 0.1.6 rule ("Fill every key with a word"); the contextual default leaves keys without evidence empty (FlickContextTest)
    @Test fun nothingTypedGivesAWordForMostLetters() {
        val words = en.flickWords("", fillEveryKey = true)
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

    private fun userAt(day: Long = 20000L) = UserDictionary(true) { day }

    private fun byLetter(typed: String, words: List<Suggestion>) = words.associateBy { letterOf(typed, it) }

    @Test fun learnedNewWordsWin() {
        val user = userAt()
        repeat(3) { user.learnTypedWord("kaonword", false) }
        val words = TestDicts.engine("en", user = user).flickWords("kao")
        assertEquals("kaonword", words.firstOrNull { letterOf("kao", it) == 'n' }?.text)
    }

    @Test fun aDictionaryWordTheUserPicksOftenTakesItsLetterFromAMoreFrequentOne() {
        // "this" is the most frequent word that continues "th" with an i; "think" and "thing" are less frequent
        assertEquals("this", byLetter("th", en.flickWords("th"))['i']?.text)
        for (word in listOf("think", "thing")) {
            val user = userAt()
            repeat(3) { user.learnPick(word, true) }
            assertEquals(word, byLetter("th", TestDicts.engine("en", user = user).flickWords("th"))['i']?.text, "picks of $word")
        }
    }

    @Test fun aDictionaryPairTheUserTypesOftenWins() {
        for ((previous, word) in listOf("bring" to "thing", "under" to "think")) {
            assertTrue(byLetter("th", en.flickWords("th", previous))['i']?.text != word, "no pair yet: $word after $previous")
            val user = userAt()
            repeat(3) { user.learnBigram(previous, word, previousKnown = true, nextKnown = true) }
            val words = TestDicts.engine("en", user = user).flickWords("th", previous)
            assertEquals(word, byLetter("th", words)['i']?.text, "$word after $previous")
        }
    }

    @Test fun theTypedWordItselfIsNeverOffered() {
        for (typed in listOf("the", "that", "The", "THAT", "think", "i", "a")) {
            for (w in en.flickWords(typed)) {
                assertTrue(w.text.length > typed.length, "'${w.text}' for '$typed'")
                assertTrue(!w.text.equals(typed, ignoreCase = true), "'${w.text}' for '$typed'")
            }
        }
        assertTrue(en.flickWords("th").none { it.text.length <= 2 })
    }

    @Test fun offensiveWordsAreLeftOut() {
        val allowed = TestDicts.engine("en", config = PredictionConfig(suppressOffensive = false, flickTypedPlainWords = false))
        // the control: these are the words, and they are there when offensive words (and the never-unprompted list) are allowed
        assertTrue(allowed.flickWords("fuc").any { it.text == "fuck" }, allowed.flickWords("fuc").joinToString { it.text })
        assertTrue(allowed.flickWords("bitc").any { it.text == "bitch" })
        for (typed in listOf("fuc", "bitc", "shi", "")) {
            val texts = en.flickWords(typed).map { it.text }
            assertTrue(texts.none { it == "fuck" || it == "bitch" || it == "shit" }, "$typed: $texts")
        }
    }

    @Test fun offensiveWordsFromTheUsersOwnPairsAreLeftOutToo() {
        val user = userAt()
        repeat(3) { user.learnBigram("shut", "fuck", previousKnown = true, nextKnown = true) }
        val allowed = TestDicts.engine("en", user = user, config = PredictionConfig(suppressOffensive = false))
        assertTrue(allowed.flickWords("fuc", "shut").any { it.text == "fuck" }, "the pair is learned: ${allowed.flickWords("fuc", "shut")}")
        val engine = TestDicts.engine("en", user = user)
        assertTrue(engine.flickWords("fuc", "shut").none { it.text == "fuck" }, engine.flickWords("fuc", "shut").joinToString { it.text })
        assertTrue(engine.predict("fuc", "shut", 8).suggestions.none { it.text == "fuck" })
    }

    @Test fun nonLetterContinuationsAreLeftOut() {
        // "don" continues with an apostrophe ("don't"): no word on the apostrophe, which is no letter key
        for (w in en.flickWords("don")) assertTrue(w.text.lowercase()[3].isLetter(), w.text)
        assertTrue(en.flickWords("123").isEmpty())
        assertTrue(en.flickWords("a.b").isEmpty())
    }

    @Test fun rareNamesAndCodesDoNotFillLetterSlots() {
        // the 0.1.6 rule: it fills keys from frequency, so this is where junk could get in
        fun texts(e: PredictionEngine, typed: String) = e.flickWords(typed, fillEveryKey = true).map { it.text.lowercase() }
        val fr = TestDicts.engine("fr")
        val i = texts(en, "i")
        for (junk in listOf("ix", "iwo", "izmir", "ike")) assertTrue(junk !in i, "$junk in $i")
        val l = texts(fr, "l")
        for (junk in listOf("lnh", "lfp", "lj", "lx")) assertTrue(junk !in l, "$junk in $l")
        // the real words of the other keys are still there
        assertTrue(i.size >= 10, "$i")
        for (real in listOf("in", "is", "it", "if", "idea", "image")) assertTrue(real in i, "$real missing in $i")
        for (real in listOf("la", "le", "lui", "loi")) assertTrue(real in l, "$real missing in $l")
        // a letter that only has junk shows nothing
        for (every in listOf(true, false)) {
            assertTrue(en.flickWords("i", fillEveryKey = every).none { letterOf("i", it) == 'z' })
            assertTrue(en.flickWords("th", fillEveryKey = every).none { letterOf("th", it) == 'w' }, "thwart is too rare: ${texts(en, "th")}")
        }
    }

    // the floor of the 0.1.6 rule, in its score scale (the contextual rule has its own threshold: FlickContextTest)
    @Test fun theQualityFloorHoldsForEveryPrefix() {
        for ((lang, prefixes) in listOf("en" to listOf("", "a", "s", "t", "th", "pro", "un", "x"), "fr" to listOf("", "l", "d", "ec"), "de" to listOf("", "e", "sch"))) {
            val engine = TestDicts.engine(lang)
            for (p in prefixes) {
                val words = engine.flickWords(p, fillEveryKey = true)
                if (words.isEmpty()) continue
                val best = words.maxOf { it.score }
                for (w in words) assertTrue(w.score >= best - 3.5f - 0.01f && w.score >= 2.5f, "$lang '$p': ${w.text} ${w.score} vs best $best")
            }
        }
    }

    // the 0.1.6 rule ("Fill every key with a word")
    @Test fun mostKeysStayFilledWhereRealWordsExist() {
        for ((lang, min) in listOf("en" to 20, "fr" to 24, "de" to 24, "es" to 24, "ru" to 24, "hi" to 30)) {
            val words = TestDicts.engine(lang).flickWords("", fillEveryKey = true)
            assertTrue(words.size >= min, "$lang: only ${words.size} first letters have a word")
        }
        assertTrue(en.flickWords("s", fillEveryKey = true).size >= 12, en.flickWords("s", fillEveryKey = true).joinToString { it.text })
        assertTrue(en.flickWords("a", fillEveryKey = true).size >= 12)
    }

    @Test fun hindiVowelSignsAreLettersOfTheirOwn() {
        val hi = TestDicts.engine("hi")
        val words = hi.flickWords("\u0915")
        val byNext = words.associateBy { it.text[1] }
        for (w in listOf("\u0915\u093e", "\u0915\u0947", "\u0915\u0940", "\u0915\u094b")) {
            assertEquals(w, byNext[w[1]]?.text, "$w is offered on its vowel sign: ${words.joinToString { it.text }}")
        }
        // the signs are marks, not letters in the Unicode sense: this is what the old check rejected
        assertTrue(!Character.isLetter('\u093e'))
        // and with nothing typed the first letters come as before (0.1.6 rule; Hindi has no word pairs, so the contextual
        // rule shows words there only from the user's own pairs)
        assertTrue(hi.flickWords("", fillEveryKey = true).size >= 30)
    }

    @Test fun accentsDoNotHideContinuations() {
        val fr = TestDicts.engine("fr")
        val ec = fr.flickWords("ec").map { it.text }
        assertTrue("\u00e9cole" in ec, ec.toString())
        assertTrue(fr.continues("ec", "\u00e9cole") && fr.continues("EC", "\u00e9cole") && fr.continues("\u00e9c", "ecole"))
        assertTrue(!fr.continues("ec", "ec") && !fr.continues("ec", "erreur") && !fr.continues("ecoles", "\u00e9cole"))
        val de = TestDicts.engine("de")
        val ub = de.flickWords("ub").map { it.text }
        assertTrue("\u00fcber" in ub, ub.toString())
        for (w in ub) assertTrue(de.continues("ub", w), w)
    }

    @Test fun otherLanguagesAndAccents() {
        val de = TestDicts.engine("de")
        val words = de.flickWords("sch")
        assertTrue(words.isNotEmpty())
        for (w in words) assertTrue(w.text.lowercase().startsWith("sch") && w.text.length > 3, w.text)
        val fr = TestDicts.engine("fr")
        val accented = fr.flickWords("\u00e9", fillEveryKey = true)
        assertTrue(accented.size >= 8, accented.joinToString { it.text })
        for (w in fr.flickWords("\u00e9")) assertTrue(fr.continues("\u00e9", w.text), w.text)
        for (w in accented) assertTrue(fr.continues("\u00e9", w.text), w.text)
        assertTrue(accented.any { it.text.startsWith("\u00e9") }, "words that start with the accented letter itself")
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
