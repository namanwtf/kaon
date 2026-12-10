package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** "Pick its or it's by the sentence" ([ApostropheTwins]) with the shipped English dictionary. */
class ApostropheTwinsTest {
    private val en = TestDicts.load("en")

    private fun wanted(previous: String?) = ApostropheTwins.plainWanted("its", previous, en)

    @Test
    fun prepositionsAndWordsThatTakeANounAskForIts() {
        for (p in listOf("of", "in", "for", "within", "during", "to", "Of", "with,")) assertTrue(wanted(p), p)
        // a verb the word pairs list "its" after, and verbs the pairs show taking a noun phrase
        for (p in listOf("retains", "extend", "changed", "lost", "has", "got", "took", "opened")) assertTrue(wanted(p), p)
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
    fun theUsersOwnPairsWin() {
        val weights = { w: String -> if (w == "of") listOf("it's" to 3f, "its" to 1f) else emptyList() }
        assertFalse(ApostropheTwins.plainWanted("its", "of", en, weights))
        assertTrue(ApostropheTwins.plainWanted("its", "in", en, weights))
        val more = { _: String -> listOf("it's" to 1f, "its" to 2f) }
        assertTrue(ApostropheTwins.plainWanted("its", "of", en, more))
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
        assertTrue(fixed >= 19, "only $fixed of $its its picked")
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
    }
}
