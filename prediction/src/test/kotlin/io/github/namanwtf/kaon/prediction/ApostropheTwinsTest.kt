package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** "Pick its or it's by the sentence" ([ApostropheTwins]) with the shipped English dictionary. */
class ApostropheTwinsTest {
    private companion object {
        /** The hand-made "its" the rule picks at least. */
        const val HAND_FIXED = 10

        val FIRES_AFTER = listOf(
            "achieve", "adopted", "against", "among", "attacked", "attend", "became", "become", "becomes", "becoming",
            "between", "beyond", "buying", "caught", "changed", "chose", "considered", "contain", "contains", "covers",
            "create", "creating", "despite", "destroyed", "develop", "developing", "dropped", "during", "earned", "enter",
            "entered", "experienced", "facing", "follow", "for", "formed", "from", "gained", "had", "has", "having", "improve",
            "include", "includes", "including", "increasing", "into", "introduced", "joined", "launched", "maintain", "meet",
            "of", "onto", "opened", "operate", "paying", "per", "perform", "performing", "prepare", "reach", "reached",
            "received", "reduce", "regarding", "remained", "remains", "returns", "scored", "seeking", "sharing", "spending",
            "studied", "suffered", "supporting", "survive", "throughout", "to", "toward", "towards", "turning", "unlike",
            "upon", "uses", "via", "visited", "with", "within", "without", "write", "wrote",
        )
    }

    private val en = TestDicts.load("en")

    private fun wanted(previous: String?) = ApostropheTwins.plainWanted("its", previous, en)

    @Test
    fun prepositionsAndWordsThatTakeANounAskForIts() {
        for (p in listOf("of", "for", "within", "during", "to", "Of", "with,", "from", "into", "despite", "throughout")) assertTrue(wanted(p), p)
        // verbs the word pairs show taking a noun phrase
        for (p in listOf("changed", "has", "opened", "received", "includes", "reached", "joined")) assertTrue(wanted(p), p)
    }

    @Test
    fun prepositionsThatEndAPhrasalVerbInChatAreLeftAlone() {
        // "come on it's fine", "hold on it's", "come in it's cold", "it's over it's done", "how about it's"
        for (p in listOf(
            "on", "in", "over", "about", "at", "inside", "outside", "up", "down", "off", "out", "around", "along", "through", "by",
            "near", "behind", "across", "under", "past", "away", "back", "above", "below",
        )) assertFalse(wanted(p), p)
        for (phrase in listOf("come on it's fine", "hold on it's", "come in it's cold", "it's over it's done", "hang on it's mine")) {
            assertEquals(0, itsPicked(phrase), phrase)
        }
    }

    @Test
    fun conjunctionsAndChatWordsNeverAskForIts() {
        for (p in listOf(
            // subordinators, wh-words and conjunctions
            "where", "how", "what", "who", "whether", "unless", "though", "although", "while", "once", "until", "till", "then",
            "cuz", "cause", "because", "if", "when", "that", "and", "but", "so", "or",
            // chat words that stand on their own
            "no", "ok", "okay", "yes", "yeah", "hey", "wow", "omg", "lol", "please", "also", "just", "still", "damn", "tho", "oh",
            "well", "now", "actually", "really", "No", "OK",
        )) {
            assertFalse(wanted(p), p)
            // whatever the user's own pairs hold
            assertFalse(ApostropheTwins.plainWanted("its", p, en, { listOf("its" to 30f) }), p)
        }
        for (phrase in listOf("No it's not", "ok it's fine", "omg it's here", "where it's at", "lol it's true", "well it's late")) {
            assertEquals(0, itsPicked(phrase), phrase)
        }
    }

    /**
     * Every word among the 3000 most common of the English dictionary after which the rule picks "its", as reviewed by hand:
     * prepositions and verbs that take an object. A change of the rule, the word pairs or the lists shows here first.
     */
    @Test
    fun theWordsTheRuleFiresAfterAmongTheMostCommon() {
        val all = ArrayList<Pair<String, Int>>()
        en.forEachEntry { w, _, f, _ -> if (w.all { it in 'a'..'z' }) all += w to f }
        val top = all.sortedByDescending { it.second }.take(3000).map { it.first }
        val fires = top.filter { wanted(it) }.toSortedSet()
        assertEquals(FIRES_AFTER.toSortedSet(), fires)
    }

    @Test
    fun wordsThatMayStartASentencePartAreLeftAlone() {
        // null: the start of a sentence, or a mark before the word
        assertFalse(wanted(null))
        assertFalse(wanted(""))
        for (p in listOf(
            "think", "said", "know", "hope", "guess", "sure", "because", "but", "and", "so", "if", "when", "now", "maybe", "yeah",
            "like", "as", "since", "after", "before", "than", "fact", "course", "is", "however", "well", "oh", "honestly",
        )) assertFalse(wanted(p), p)
    }

    @Test
    fun theUsersOwnPairsWinOnlyByAClearMargin() {
        // twice the learn threshold (2): 4
        assertEquals(4f, ApostropheTwins.userMinWeight(UserDictionary.Config().learnThreshold))
        fun with(its: Float, twin: Float) = { w: String -> if (w == "of") listOf("it's" to twin, "its" to its) else emptyList() }
        assertFalse(ApostropheTwins.plainWanted("its", "of", en, with(0f, 4f)))
        assertFalse(ApostropheTwins.plainWanted("its", "of", en, with(2f, 4f)))
        assertFalse(ApostropheTwins.plainWanted("its", "of", en, with(1f, 9f)))
        // the few "of it's" pairs 0.1.28 may have taught: not enough
        assertTrue(ApostropheTwins.plainWanted("its", "of", en, with(0f, 3f)))
        assertTrue(ApostropheTwins.plainWanted("its", "of", en, with(1f, 3f)))
        // not twice "its"
        assertTrue(ApostropheTwins.plainWanted("its", "of", en, with(3f, 5f)))
        // pairs after another word do not count
        assertTrue(ApostropheTwins.plainWanted("its", "for", en, with(0f, 9f)))
        // through the engine, with the user dictionary's own threshold
        val user = UserDictionary()
        repeat(3) { user.learnBigram("of", "it's", previousKnown = true, nextKnown = true) }
        assertTrue(TestDicts.engine("en", user = user).plainWanted("its", "of"))
        user.learnBigram("of", "it's", previousKnown = true, nextKnown = true)
        assertFalse(TestDicts.engine("en", user = user).plainWanted("its", "of"))
    }

    @Test
    fun reorderPutsItsFirstOnlyWhereItsIsFoundAndAskedFor() {
        assertEquals(listOf("its", "it's", "it"), ApostropheTwins.reorder(listOf("it's", "its", "it"), "of", en))
        assertEquals(listOf("Its", "It's"), ApostropheTwins.reorder(listOf("It's", "Its"), "of", en))
        val noTwin = listOf("it's", "it")
        assertSame(noTwin, ApostropheTwins.reorder(noTwin, "of", en))
        val start = listOf("it's", "its")
        assertSame(start, ApostropheTwins.reorder(start, null, en))
        val think = listOf("it's", "its")
        assertSame(think, ApostropheTwins.reorder(think, "think", en))
        // "its" first already, and any other word first: untouched
        val plain = listOf("its", "it's")
        assertSame(plain, ApostropheTwins.reorder(plain, "think", en))
        val other = listOf("is", "its", "it's")
        assertSame(other, ApostropheTwins.reorder(other, "of", en))
        assertSame(emptyList(), ApostropheTwins.reorder(emptyList(), "of", en))
    }

    /**
     * The hand-made sentences (bench/its_context_en.txt, written before the rule): every "it's" stays "it's", and most "its"
     * after a word come out right. A swipe of either gives "it's" first without the rule, so each "its" picked here is a swipe
     * fixed and each "it's" turned into "its" would be one broken.
     */
    @Test
    fun handMadeSentences() {
        var its = 0
        var fixed = 0
        var contractions = 0
        var broken = 0
        val token = Regex("[\\p{L}][\\p{L}'’]*|[.!?,;:]")
        for (line in File("src/test/resources/bench/its_context_en.txt").readLines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            var prev: String? = null
            for (m in token.findAll(line.replace('’', '\''))) {
                val w = m.value
                if (w.length == 1 && w[0] in ".!?,;:") {
                    prev = null
                    continue
                }
                when (w.lowercase()) {
                    "its" -> { its++; if (ApostropheTwins.reorder(listOf("it's", "its"), prev, en).first() == "its") fixed++ }
                    "it's" -> { contractions++; if (ApostropheTwins.reorder(listOf("it's", "its"), prev, en).first() == "its") broken++ }
                }
                prev = w
            }
        }
        assertEquals(24, its)
        assertEquals(36, contractions)
        assertEquals(0, broken, "an it's turned into its")
        assertTrue(fixed >= HAND_FIXED, "only $fixed of $its its picked")
    }

    /** How many "its" the rule picks in [phrase], each "it's" or "its" swiped (the decoder gives "it's" first). */
    private fun itsPicked(phrase: String): Int {
        var prev: String? = null
        var n = 0
        for (w in phrase.split(' ')) {
            if (w.lowercase() == "it's" || w.lowercase() == "its") {
                if (ApostropheTwins.reorder(listOf("it's", "its"), prev, en).first() == "its") n++
            }
            prev = w
        }
        return n
    }

    @Test
    fun englishOnly() {
        assertTrue(ApostropheTwins.applies("en"))
        assertTrue(ApostropheTwins.applies("en-GB"))
        assertFalse(ApostropheTwins.applies("hi-latn"))
        assertFalse(ApostropheTwins.applies("de"))
        val de = TestDicts.engine("de")
        assertFalse(de.plainWanted("its", "of"))
        val words = listOf("it's", "its")
        assertSame(words, de.swipeTwins(words, "of"))
    }

    @Test
    fun typedItsKeepsTheMiddleSlotFreeOfItsContractionAfterAWordThatTakesANoun() {
        val engine = TestDicts.engine("en")
        val p = engine.withMissingApostrophes(engine.predict("its", "changed", 3, false), listOf("the", "town", "changed"))
        // 0.1.28: "it's" first (the middle slot), never put in by itself
        assertEquals("it's", p.suggestions.first().text)
        assertEquals(null, p.autoCorrect)
        // with the rule: second, the rest as it was, still no auto-correction
        val now = engine.withTwinsBySentence(p, "changed")
        assertEquals(listOf(p.suggestions[1], p.suggestions[0]) + p.suggestions.drop(2), now.suggestions)
        assertEquals(null, now.autoCorrect)
        // where the sentence does not say, as before
        val think = engine.withMissingApostrophes(engine.predict("its", "think", 3, false), listOf("i", "think"))
        assertSame(think, engine.withTwinsBySentence(think, "think"))
        assertSame(think, engine.withTwinsBySentence(think, null))
    }

    @Test
    fun aSlipCorrectedIntoItsContractionBecomesItsAfterAPreposition() {
        val engine = TestDicts.engine("en")
        val p = Prediction(
            "itz",
            listOf(Suggestion("it's", 5f, SuggestionKind.CORRECTION), Suggestion("its", 4.9f, SuggestionKind.CORRECTION), Suggestion("it", 4f, SuggestionKind.CORRECTION)),
            Suggestion("it's", 5f, SuggestionKind.CORRECTION),
            false,
        )
        val r = engine.withTwinsBySentence(p, "of")
        assertEquals(listOf("its", "it's", "it"), r.suggestions.map { it.text })
        assertEquals("its", r.autoCorrect?.text)
        // elsewhere, or typed as either twin, nothing changes
        assertSame(p, engine.withTwinsBySentence(p, "think"))
        assertSame(p, engine.withTwinsBySentence(p, null))
        val typedIts = p.copy(typed = "its")
        assertSame(typedIts, engine.withTwinsBySentence(typedIts, "of"))
        val typedTwin = p.copy(typed = "it's")
        assertSame(typedTwin, engine.withTwinsBySentence(typedTwin, "of"))
        // typed with an apostrophe already: what the user typed says which
        for (t in listOf("it'", "it’", "it's", "it’s", "IT'S")) {
            val q = p.copy(typed = t)
            assertSame(q, engine.withTwinsBySentence(q, "of"), t)
        }
        // capitals: the same
        val caps = Prediction(
            "Itz",
            listOf(Suggestion("It's", 5f, SuggestionKind.CORRECTION), Suggestion("Its", 4.9f, SuggestionKind.CORRECTION)),
            Suggestion("It's", 5f, SuggestionKind.CORRECTION),
            false,
        )
        assertEquals("Its", engine.withTwinsBySentence(caps, "of").autoCorrect?.text)
        // any other first word: untouched, without reading the word pairs
        val other = p.copy(suggestions = listOf(Suggestion("item", 5f, SuggestionKind.CORRECTION)) + p.suggestions, autoCorrect = null)
        assertSame(other, engine.withTwinsBySentence(other, "of"))
    }
}
