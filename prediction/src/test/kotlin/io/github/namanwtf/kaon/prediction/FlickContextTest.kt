package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The contextual flick-up words (the default of [PredictionEngine.flickWords]) on small fixed dictionaries, so every number
 * is known: the context beats plain frequency, a key without evidence stays empty, no word is on two keys, the start of a
 * sentence, the user's own pairs. The real-dictionary cases at the end are the ones the owner saw on the phone.
 */
class FlickContextTest {
    private fun z(zipf: Double) = Math.round(zipf * 32).toInt()
    private fun w(p: Double) = KdicWriter.probabilityToWeight(p)

    /** "you" is the most frequent y-word, but after "bright" the pairs say "yellow"; nothing follows "bright" on z or x. */
    private val dict = KdicDictionary.read(
        KdicWriter.write(
            "en",
            listOf(
                WordEntry("the", z(7.5)), WordEntry("you", z(6.8)), WordEntry("year", z(5.5)), WordEntry("yellow", z(4.5)),
                WordEntry("yard", z(3.6)), WordEntry("bright", z(4.8)), WordEntry("thank", z(5.0)), WordEntry("light", z(5.2)),
                WordEntry("zone", z(4.5)), WordEntry("xi", z(4.0)), WordEntry("i", z(7.2)), WordEntry("we", z(6.6)),
                WordEntry("zebra", z(3.5)), WordEntry("kaon", z(2.0)), WordEntry("sun", z(5.0)), WordEntry("star", z(4.9)),
            ),
            bigrams = mapOf(
                "bright" to listOf(WeightedWord("yellow", w(0.3)), WeightedWord("light", w(0.25)), WeightedWord("sun", w(0.1)), WeightedWord("star", w(0.01))),
                "thank" to listOf(WeightedWord("you", w(0.8)), WeightedWord("the", w(0.05))),
            ),
            starters = listOf(WeightedWord("i", w(0.4)), WeightedWord("the", w(0.3)), WeightedWord("we", w(0.2))),
        ),
    )

    private fun engine(user: UserDictionary? = null) = PredictionEngine(listOf(dict), user)
    private fun userAt() = UserDictionary(true) { 20000L }
    private fun byKey(typed: String, words: List<Suggestion>) = words.associate { it.text.lowercase()[typed.length] to it.text }

    @Test fun theContextBeatsFrequency() {
        val ctx = byKey("", engine().flickWords("", "bright"))
        assertEquals("yellow", ctx['y'], "the pair, not the most frequent y-word")
        assertEquals("light", ctx['l'])
        // the 0.1.6 rule kept the frequent word there
        assertEquals("you", byKey("", engine().flickWords("", "bright", fillEveryKey = true))['y'])
        // after another word the same key has another word
        assertEquals("you", byKey("", engine().flickWords("", "thank"))['y'])
    }

    @Test fun theBestWordComesFirst() {
        val words = engine().flickWords("", "thank")
        assertEquals("you", words.first().text)
        val scores = words.map { it.score }
        assertEquals(scores.sortedDescending(), scores)
    }

    @Test fun keysWithoutEvidenceStayEmpty() {
        val ctx = byKey("", engine().flickWords("", "bright"))
        for (k in listOf('z', 'x', 't', 'i', 'w', 'k')) assertNull(ctx[k], "$k: ${ctx[k]}")
        // a pair too weak for the threshold is left out as well: "star" has 1 % of the followers of "bright"
        assertNull(ctx['s'].takeIf { it == "star" })
        assertEquals("sun", ctx['s'])
        // the 0.1.6 rule fills them from frequency
        val every = byKey("", engine().flickWords("", "bright", fillEveryKey = true))
        assertEquals("zone", every['z'])
        // a word nothing is known about: no pairs, so nothing at all
        assertEquals(emptyList(), engine().flickWords("", "zebra"))
    }

    @Test fun theThresholdAlsoHoldsWithLettersTyped() {
        // "yard" is a real y-word, but far too rare next to "you" and "year" to be the word being typed (under 0.1 %)
        val y = byKey("y", engine().flickWords("y"))
        assertEquals("you", y['o'])
        assertEquals("year", y['e'])
        assertNull(y['a'], "yard: $y")
        assertEquals("yard", byKey("y", engine().flickWords("y", fillEveryKey = true))['a'], "0.1.6 shows it")
        // the context changes the word being typed too: after "bright" the e key of "y" is "yellow"
        assertEquals("yellow", byKey("y", engine().flickWords("y", "bright"))['e'])
    }

    @Test fun noWordIsOnTwoKeysAndOneWordPerKey() {
        val user = userAt()
        repeat(3) { user.learnBigram("bright", "Yellow", previousKnown = true, nextKnown = true) }
        for ((typed, previous) in listOf("" to "bright", "" to "thank", "y" to "bright", "" to null, "t" to null, "s" to "bright")) {
            for (every in listOf(false, true)) {
                val words = engine(user).flickWords(typed, previous, previous == null, every)
                val texts = words.map { it.text.lowercase() }
                assertEquals(texts.distinct(), texts, "'$typed' after $previous")
                val keys = texts.map { it[typed.length] }
                assertEquals(keys.distinct(), keys, "'$typed' after $previous")
            }
        }
    }

    @Test fun theStartOfASentenceShowsSentenceStartersOnly() {
        val words = engine().flickWords("", null, atSentenceStart = true)
        assertEquals(listOf("I", "The", "We"), words.map { it.text })
        // "you" and "zone" are frequent words, but not ones that start sentences here
        assertTrue(words.none { it.text.lowercase() in listOf("you", "zone", "xi", "year") })
        // the 0.1.6 rule filled every key
        assertTrue(engine().flickWords("", null, atSentenceStart = true, fillEveryKey = true).any { it.text == "Zone" })
        // with nothing known about where the text is (no previous word and not a sentence start), nothing
        assertEquals(emptyList(), engine().flickWords("", null, atSentenceStart = false))
        // a typed capital keeps its case
        assertEquals("The", byKey("T", engine().flickWords("T", null, atSentenceStart = true))['h'])
    }

    @Test fun theUsersOwnPairsCount() {
        val user = userAt()
        // a word that no dictionary pair supports after "bright": shown once the user typed the pair a few times
        assertNull(byKey("", engine(user).flickWords("", "bright"))['z'])
        repeat(4) { user.learnBigram("bright", "zone", previousKnown = true, nextKnown = true) }
        assertEquals("zone", byKey("", engine(user).flickWords("", "bright"))['z'])
        assertTrue(engine(user).flickWords("", "bright").first { it.text == "zone" }.fromUser)
        // and words of their own that start sentences
        repeat(4) { user.learnBigram("", "zebra", previousKnown = false, nextKnown = true) }
        assertEquals("Zebra", byKey("", engine(user).flickWords("", null, atSentenceStart = true))['z'])
        // a learned word that is in no dictionary, after a word
        repeat(3) { user.learnTypedWord("kaonzy", false) }
        repeat(4) { user.learnBigram("bright", "kaonzy", previousKnown = true, nextKnown = false) }
        assertEquals("kaonzy", byKey("", engine(user).flickWords("", "bright"))['k'])
    }

    @Test fun aPairTheUserKeepsTypingBeatsTheDictionaryPair() {
        val user = userAt()
        repeat(6) { user.learnBigram("bright", "year", previousKnown = true, nextKnown = true) }
        assertEquals("year", byKey("", engine(user).flickWords("", "bright"))['y'])
    }

    @Test fun askingLearnsNothing() {
        val user = userAt()
        repeat(5) { engine(user).flickWords("", "bright"); engine(user).flickWords("ye", "bright") }
        assertEquals(emptyList(), user.followersOf("bright"))
        assertEquals(emptyList(), user.learnedWords())
    }

    @Test fun aSwitchedOffUserDictionaryAddsNothingButIsStillRead() {
        // incognito fields switch learning off (the typing logic does not ask there at all; see KdicFlickPredictorTest)
        val user = userAt()
        user.learningEnabled = false
        repeat(4) { user.learnBigram("bright", "zone", previousKnown = true, nextKnown = true) }
        assertNull(byKey("", engine(user).flickWords("", "bright"))['z'])
    }

    @Test fun offensiveWordsStayOut() {
        val d = KdicDictionary.read(
            KdicWriter.write(
                "en", listOf(WordEntry("shut", z(5.0)), WordEntry("up", z(6.5)), WordEntry("fuck", z(5.0), WordFlags.OFFENSIVE)),
                bigrams = mapOf("shut" to listOf(WeightedWord("up", w(0.6)), WeightedWord("fuck", w(0.3)))),
            ),
        )
        val user = userAt()
        repeat(4) { user.learnBigram("shut", "fuck", previousKnown = true, nextKnown = true) }
        val words = PredictionEngine(listOf(d), user).flickWords("", "shut").map { it.text }
        assertEquals(listOf("up"), words)
    }

    @Test fun sentenceStartWordsStayLowerCaseWhereTheFieldDoesNotCapitalise() {
        assertEquals(listOf("i", "the", "we"), engine().flickWords("", null, atSentenceStart = true, capitalise = false).map { it.text.lowercase() })
        assertEquals("the", byKey("", engine().flickWords("", null, atSentenceStart = true, capitalise = false))['t'])
        assertEquals("the", byKey("", engine().flickWords("", null, atSentenceStart = true, fillEveryKey = true, capitalise = false))['t'])
        // a typed capital still decides the case of what follows it
        assertEquals("The", byKey("T", engine().flickWords("T", null, atSentenceStart = true, capitalise = false))['h'])
    }

    @Test fun fillerWordsAlwaysFillTheStrip() {
        // "zebra" has no pairs: the contextual keys are empty, the strip's filler still has words, best first
        assertEquals(emptyList(), engine().flickWords("", "zebra"))
        val filler = engine().fillerWords("zebra", atSentenceStart = false, max = 3)
        assertEquals(3, filler.size)
        assertEquals(listOf("the", "i", "you"), filler.map { it.text.lowercase() })
        assertTrue(filler.all { it.kind == SuggestionKind.NEXT_WORD })
        assertEquals(filler.map { it.text }, engine().flickWords("", "zebra", fillEveryKey = true).take(3).map { it.text })
        assertEquals(listOf("I", "The"), engine().fillerWords(null, atSentenceStart = true, max = 2).map { it.text })
        assertEquals(emptyList(), engine().fillerWords("zebra", atSentenceStart = false, max = 0))
    }

    // ---- other languages ------------------------------------------------------------------------------------------------

    @Test fun hinglishUsesItsOwnPairsAndStarters() {
        val d = TestDicts.load("hi-latn")
        val hi = TestDicts.engine("hi-latn")
        val after = hi.flickWords("", "kya")
        val followers = d.followersOf("kya").map { it.word }.toSet()
        assertTrue(after.isNotEmpty())
        for (s in after) assertTrue(s.text.lowercase() in followers, "${s.text} after kya")
        // the most common follower of "kya" is on its key
        assertEquals("hai", byKey("", after)['h'])
        val start = hi.flickWords("", null, atSentenceStart = true)
        val starters = d.sentenceStarters().map { it.word }.toSet()
        assertTrue(start.size >= 5, start.toString())
        for (s in start) assertTrue(s.text.lowercase() in starters && s.text[0].isUpperCase(), s.text)
    }

    @Test fun aLanguageWithoutWordPairsShowsItsMostFrequentWords() {
        // Malay has no pair table and no starters (too little openly licensed text, tools/dicts/README.md step 7b; German was
        // the example until it got one): with nothing typed its most frequent words fill the keys, one per letter, as in
        // 0.1.6, but only the function words (not 0.1.6's long tail), and never a name
        val msDict = TestDicts.load("ms")
        assertTrue(!msDict.hasBigrams, "Malay ships no pair table")
        val ms = TestDicts.engine("ms")
        val after = ms.flickWords("", "dan")
        val texts = after.map { it.text }
        for (w in listOf("yang", "tak", "boleh", "untuk", "ini", "saya")) assertTrue(w in texts, "$w missing in $texts")
        assertTrue(after.size in 12..26, "$texts")
        for (s in after) {
            val node = msDict.find(s.text.lowercase(msDict.locale))
            assertTrue(node >= 0 && msDict.freqAt(node) / 32f >= ms.config.flickFallbackZipf, s.text)
            assertEquals(0, msDict.flagsAt(node) and (WordFlags.PROPER or WordFlags.ACRONYM), s.text)
        }
        val letters = after.map { it.text[0].lowercaseChar() }
        assertEquals(letters.distinct(), letters)
        // capitalised at the start of a sentence, unless the field does not capitalise
        assertEquals("Yang", ms.flickWords("", null, atSentenceStart = true).first().text)
        assertEquals("yang", ms.flickWords("", null, atSentenceStart = true, capitalise = false).first().text)
        // the typed letters are evidence of their own (only the likely completions)
        val sa = ms.flickWords("sa")
        assertTrue(sa.isNotEmpty(), sa.toString())
        for (s in sa) assertTrue(s.text.lowercase().startsWith("sa"), s.text)
        // and the user's own pairs come first and take their key
        val user = UserDictionary(true, locale = msDict.locale) { 20000L }
        repeat(4) { user.learnBigram("selamat", "pagi", previousKnown = true, nextKnown = true) }
        val selamat = PredictionEngine(listOf(msDict), user).flickWords("", "selamat")
        assertEquals("pagi", selamat.first().text)
        assertEquals(listOf("pagi"), selamat.filter { it.text.startsWith("p") }.map { it.text })
    }

    @Test fun everyLanguageFillsSomeKeysAtASentenceStart() {
        // with its pair table (most languages since 0.1.13) or without one (Malay, Filipino)
        for (lang in listOf("fr", "es", "it", "pt", "nl", "pl", "ru", "tr", "sv", "de", "ms", "fil")) {
            val words = TestDicts.engine(lang).flickWords("", null, atSentenceStart = true)
            assertTrue(words.size >= 8, "$lang: $words")
        }
    }

    // ---- the shipped English dictionary --------------------------------------------------------------------------------

    private val en = TestDicts.engine("en")

    @Test fun theOwnersSentenceStart() {
        // 0.1.6 showed Quite, Zone, Xi, Even, Right, Up, Of, Get, Know, Like, Very at the start of a message
        val words = en.flickWords("", null, atSentenceStart = true)
        val texts = words.map { it.text }
        for (bad in listOf("Quite", "Zone", "Xi", "Even", "Right", "Up", "Of", "Get", "Know", "Like", "Very")) assertTrue(bad !in texts, "$bad in $texts")
        for (good in listOf("I", "The", "We", "You", "Hi", "Can", "Do", "Please", "My", "So")) assertTrue(good in texts, "$good missing in $texts")
        val keys = byKey("", words)
        for (k in listOf('z', 'x', 'q', 'v', 'k', 'e', 'r', 'u')) assertNull(keys[k], "$k: ${keys[k]}")
        assertTrue(words.size in 10..16, "$texts")
    }

    @Test fun realSentencesGetSentenceWords() {
        fun keys(previous: String) = byKey("", en.flickWords("", previous))
        assertEquals("you", keys("thank")['y'])
        assertEquals("to", keys("want")['t'])
        assertEquals("am", keys("I")['a'])
        assertEquals("course", keys("of")['c'])
        // and not the frequent words of unrelated letters
        for (previous in listOf("thank", "want", "I", "of", "going")) {
            val k = keys(previous)
            // the thresholds are low (the keys should help build the sentence), but only words the pairs speak for show
            assertTrue(k.size <= 18, "$previous: $k")
            for (junk in listOf("zone", "xi", "quite", "even", "very")) assertTrue(junk !in k.values, "$previous: $k")
        }
    }
    // ---- while a word is typed: only likely completions ----

    @Test fun typedLettersShowOnlyTheLikelyCompletions() {
        // the screens the owner would see (FlickReplayTest): "I feel better al", "... unmixed deli", "to Bu"
        val en = TestDicts.engine("en")
        val v017 = TestDicts.engine("en", config = PredictionConfig(flickMinTyped = 0.001f, flickMinTypedMore = 0.001f))
        val al = en.flickWords("al", "better").map { it.text }
        assertTrue(al.size <= 5 && "all" in al && "already" in al, "$al")
        for (odd in listOf("alan", "alex", "alfred", "album", "aluminum", "algorithm")) assertTrue(odd !in al, "$odd in $al")
        assertTrue(v017.flickWords("al", "better").size >= 12, "0.1.7 filled most keys")
        val deli = en.flickWords("deli", "unmixed").map { it.text }
        for (odd in listOf("delia", "delilah", "delimited", "delirium", "delinquent")) assertTrue(odd !in deli, "$odd in $deli")
        assertTrue(en.flickWords("Bu", "to").size <= 4, en.flickWords("Bu", "to").toString())
        // one letter: at least 4 % likely; more letters: 3 %
        for ((typed, previous) in listOf("a" to "the", "c" to "the", "re" to "years", "che" to "is")) {
            val min = if (typed.length == 1) en.config.flickMinTyped else en.config.flickMinTypedMore
            for (s in en.flickWords(typed, previous)) assertTrue(s.score >= min, "$typed: $s")
        }
    }

    @Test fun namesDaysMonthsAndContractionsTypedInLowerCaseStillGetTheirKey() {
        // the typed letters are evidence of their own: a word the dictionary writes with a capital is an ordinary word
        // when its letters are typed, also in lower case (many people chat that way)
        val en = TestDicts.engine("en")
        fun key(typed: String, previous: String?, start: Boolean = false) =
            en.flickWords(typed, previous, atSentenceStart = start).associate { it.text.lowercase()[typed.length] to it.text }
        assertEquals("I'm", key("I'", null, start = true)['m'], "sentence start")
        assertEquals("I'm", key("i'", "so")['m'], "mid-sentence, lower case")
        assertEquals("Saturday", key("sat", "on")['u'])
        assertEquals("Tuesday", key("tue", "on")['s'])
        assertEquals("January", key("ja", "in")['n'])
        assertEquals("shipping", key("ship", "free")['p'])
        assertEquals("white", key("whi", "the")['t'])
    }
}
