package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Pins the German and French pairs by the sentence ("Also das/dass, a/à and the like", [ContextPairs.PAIRS_DE], [ContextPairs.PAIRS_FR]). */
class ContextPairsDeFrTest {

    private fun want(word: String, previous: String?, language: String) = ContextPairs.wanted(word, previous, language)

    @Test
    fun theWordBeforeAsksForOneWordOfAPair() {
        assertEquals("das", want("dass", "für", "de"))
        assertEquals("den", want("denn", "in", "de"))
        assertEquals("wen", want("wenn", "gegen", "de"))
        assertEquals("wenn", want("wen", "außer", "de"))
        assertEquals("seit", want("seid", "ist", "de"))
        assertEquals("wieder", want("wider", "immer", "de"))
        assertEquals("à", want("a", "quant", "fr"))
        assertEquals("a", want("à", "il", "fr"))
        assertEquals("a", want("à", "qu’il", "fr")) // a typographic apostrophe in the word before
        assertEquals("sont", want("son", "ils", "fr"))
        assertEquals("son", want("sont", "dans", "fr"))
        assertEquals("ont", want("on", "ils", "fr"))
        assertEquals("on", want("ont", "si", "fr"))
        assertEquals("est", want("et", "il", "fr"))
        assertEquals("se", want("ce", "il", "fr"))
        assertEquals("ce", want("se", "dans", "fr"))
        assertEquals("la", want("là", "dans", "fr"))
        assertEquals("qu'elle", want("quelle", "parce", "fr"))
        assertEquals("quelle", want("qu'elle", "de", "fr"))
        assertEquals("peut", want("peu", "il", "fr"))
        assertEquals("peu", want("peut", "un", "fr"))
        assertEquals("m'a", want("ma", "il", "fr"))
        assertEquals("ma", want("m’a", "pour", "fr"))
        assertEquals("t'a", want("ta", "on", "fr"))
    }

    /** Sentences that are right with either word after the word before: nothing is asked for (found in review, never on a list). */
    @Test
    fun aWordBeforeThatFitsBothWordsAsksForNothing() {
        val de = listOf(
            "so" to "das", "glaube" to "das", "ist" to "dass", "ohne" to "dass", "um" to "dass", "auf" to "dass", "an" to "wenn",
            "aus" to "denn", "mit" to "denn", "was" to "den", "ist" to "den", "sei" to "den", "es" to "denn", "aber" to "wen",
            "als" to "wen", "auch" to "wen", "nur" to "wen", "immer" to "wen", "ohne" to "wenn", "sogar" to "wen", "ihr" to "seit",
            "und" to "seid", "das" to "seid", "auch" to "wider", "und" to "wider", "nicht" to "war",
            // found in review: the verb comes second after these ("Nur seid vorsichtig.", "Erst seid ihr dran."), chat writes
            // "für wenn du Zeit hast", and "Frag dich selbst wen"
            "schon" to "seid", "bereits" to "seid", "erst" to "seid", "nur" to "seid", "für" to "wenn", "selbst" to "wen",
        )
        for ((prev, word) in de) assertNull(want(word, prev, "de"), "$prev $word")
        val fr = listOf(
            "elle" to "à", "qui" to "à", "ça" to "à", "cela" to "à", "grâce" to "a", "suite" to "a", "né" to "a", "commence" to "a",
            "commencé" to "a", "pense" to "a", "penser" to "a", "moment" to "ou", "là" to "ou", "jour" to "ou", "ce" to "son",
            "qui" to "son", "en" to "son", "vers" to "sont", "contre" to "sont", "après" to "sont", "devant" to "sont",
            "quand" to "ont", "comme" to "ont", "où" to "ont", "puis" to "ont", "comment" to "ont", "pourquoi" to "ont",
            "qui" to "on", "dont" to "ont", "elle" to "et", "tout" to "et", "cela" to "et", "ceci" to "et", "ça" to "et",
            "où" to "et", "qui" to "et", "ça" to "ce", "elle" to "ce", "qui" to "ce", "va" to "ce", "c'est" to "se",
            "jusqu'à" to "se", "par" to "là", "de" to "là", "et" to "là", "après" to "là", "telle" to "quelle", "dit" to "quelle",
            "avant" to "quelle", "bien" to "quelle", "alors" to "quelle", "pour" to "quelle", "crois" to "quelle", "faut" to "quelle",
            "petit" to "peut", "fort" to "peut", "bien" to "peut", "ce" to "peut", "qui" to "peu", "elle" to "peu", "ça" to "peu",
            "qui" to "ma", "ça" to "ma", "elle" to "ma", "face" to "a",
        )
        for ((prev, word) in fr) assertNull(want(word, prev, "fr"), "$prev $word")
    }

    @Test
    fun onlyGermanAndFrenchAndEnglishIsAsBefore() {
        assertTrue(ContextPairs.appliesMore("de") && ContextPairs.appliesMore("fr") && ContextPairs.appliesMore("de-ch"))
        for (l in listOf("en", "en-gb", "es", "it", "nl", "hi-latn", "fil", "pt")) {
            assertTrue(!ContextPairs.appliesMore(l), l)
            assertNull(ContextPairs.wanted("dass", "für", l))
            assertNull(ContextPairs.wanted("a", "quant", l))
        }
        // English keeps its lists and reads none of these
        assertSame(ContextPairs.PAIRS, ContextPairs.pairsFor("en"))
        assertNull(ContextPairs.pairOf("dass"))
        assertNull(ContextPairs.pairOf("dass", "en"))
        assertEquals("we're", ContextPairs.wanted("were", "think"))
    }

    @Test
    fun aSwipeOfAPairAStrokeCannotTellApartGoesInAsTheWordAskedFor() {
        assertEquals(listOf("das", "dass", "was"), ContextPairs.reorder(listOf("dass", "das", "was"), "für", "de"))
        assertEquals(listOf("la", "là", "le"), ContextPairs.reorder(listOf("là", "la", "le"), "dans", "fr"))
        val words = listOf("dass", "das", "was")
        assertSame(words, ContextPairs.reorder(words, "glaube", "de"))
        assertSame(words, ContextPairs.reorder(words, null, "de"))
        assertSame(words, ContextPairs.reorder(words, "für", "en"))
        // a pair a stroke tells apart is not reordered (seid / seit end on other keys)
        val seid = listOf("seid", "seit", "sei")
        assertSame(seid, ContextPairs.reorder(seid, "ist", "de"))
        // typed only: wen / wenn (review: "Das ist für wenn du Zeit hast", "Frag dich selbst wen"), and the French pairs with an
        // apostrophe, whose elided word the dictionary does not have
        for ((w, prev) in listOf(listOf("wenn", "wen", "wem") to "für", listOf("wen", "wenn", "wem") to "selbst", listOf("wenn", "wen", "wem") to "gegen")) {
            assertSame(w, ContextPairs.reorder(w, prev, "de"), "$prev $w")
        }
        for ((w, prev) in listOf(listOf("quelle", "qu'elle") to "parce", listOf("ma", "m'a") to "il", listOf("ta", "t'a") to "on")) {
            assertSame(w, ContextPairs.reorder(w, prev, "fr"), "$prev $w")
        }
        assertEquals(3, ContextPairs.PAIRS_DE.plus(ContextPairs.PAIRS_FR).count { it.swipe }, "das/dass, den/denn, la/là only")
    }

    private fun sentence(line: String, language: String): String {
        val ws = ContextFixesBench.words(line)
        return ContextFixesBench.apply(line, ws, SentenceCheck.checkPairs(line, ws, language))
    }

    @Test
    fun theSpellCheckerMarksTheOtherWordOfAPair() {
        assertEquals("Il a dit non.", sentence("Il à dit non.", "fr"))
        assertEquals("Ils sont partis.", sentence("Ils son partis.", "fr"))
        assertEquals("Quant à moi.", sentence("Quant a moi.", "fr"))
        assertEquals("Il m'a dit oui.", sentence("Il ma dit oui.", "fr"))
        assertEquals("Ich habe es für das Kind gekauft.", sentence("Ich habe es für dass Kind gekauft.", "de"))
        assertEquals("Sie lebt seit Montag hier.", sentence("Sie lebt seid Montag hier.", "de"))
        assertEquals("Er ist seit Montag krank.", sentence("Er ist seid Montag krank.", "de"))
        // found in review: right sentences that were marked
        for (s in listOf("Nur seid vorsichtig.", "Schon seid ihr wieder da.", "Erst seid ihr dran.", "Das ist für wenn du Zeit hast", "Frag dich selbst wen du fragst")) {
            assertEquals(s, sentence(s, "de"))
        }
        assertEquals("La face a changé.", sentence("La face a changé.", "fr"))
        // not after a word joined to the one before by a hyphen, nor across a comma, nor a word in capitals
        for (s in listOf("Dit-il à sa sœur.", "Va-t-on à Paris ?", "Il, à vrai dire, part.", "On Et tous.", "telle quelle", "Ce son est beau.")) {
            assertEquals(s, sentence(s, "fr"))
        }
        assertEquals("Ich glaube, dass es klappt.", sentence("Ich glaube, dass es klappt.", "de"))
        assertEquals(emptyList(), SentenceCheck.checkPairs("Il à dit", ContextFixesBench.words("Il à dit"), "en"))
        // the curly apostrophe where the text has it, the straight one where it has that or none
        assertEquals("J’ai dit qu’il m’a vu.", sentence("J’ai dit qu’il ma vu.", "fr"))
        assertEquals("Il m’a vu, j’ai dit.", sentence("Il ma vu, j’ai dit.", "fr"))
        assertEquals("J'ai dit qu'il m'a vu.", sentence("J'ai dit qu'il ma vu.", "fr"))
    }

    @Test
    fun theEngineOffersTheWordAskedForAndLeavesEverythingElse() {
        val fr = TestDicts.engine("fr")
        val p = fr.predict("ma", "il", 3, false)
        assertSame(p, fr.withSentencePairs(p, "il"), "without the switch, as 0.1.33")
        assertSame(p, fr.withSentencePairs(p, "il", more = false, glued = false))
        assertSame(p, fr.withSentencePairs(p, "il", more = true, glued = true), "after dit-il")
        val q = fr.withSentencePairs(p, "il", more = true, glued = false)
        assertEquals("m'a", q.suggestions.first().text)
        assertNull(q.autoCorrect, "a typed word is never replaced")
        // the curly apostrophe where the word before has it ("j’ai dit qu’il ma"); the other words as the bar had them
        val typed = fr.predict("ma", "qu’il", 3, false)
        val curly = fr.withSentencePairs(typed, "qu’il", more = true, glued = false)
        val straight = fr.withSentencePairs(typed, "qu'il", more = true, glued = false)
        assertEquals("m’a", curly.suggestions.first().text)
        assertEquals("m'a", straight.suggestions.first().text)
        assertEquals(straight.suggestions.drop(1), curly.suggestions.drop(1))
        // capitalised after a word: a name or a title, left alone
        val cap = fr.predict("Ma", "il", 3, false)
        assertSame(cap, fr.withSentencePairs(cap, "il", more = true, glued = false))
        // English: the same as before whatever the switch
        val en = TestDicts.engine("en")
        val e = en.predict("were", "think", 3, false)
        assertEquals(en.withSentencePairs(e, "think"), en.withSentencePairs(e, "think", more = true, glued = true))
        assertEquals(en.swipePairs(listOf("were", "we're"), "think"), en.swipePairs(listOf("were", "we're"), "think", more = false, glued = true))
        val de = TestDicts.engine("de")
        assertEquals(listOf("das", "dass", "was"), de.swipePairs(listOf("dass", "das", "was"), "für", more = true, glued = false))
        assertEquals(listOf("dass", "das", "was"), de.swipePairs(listOf("dass", "das", "was"), "für", more = false, glued = false))
    }
}
