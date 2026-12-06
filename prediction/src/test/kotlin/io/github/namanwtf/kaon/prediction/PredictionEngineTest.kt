package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PredictionEngineTest {
    private val en = TestDicts.engine("en")

    private fun top(typed: String, prev: String? = null) = en.predict(typed, prev, 3).suggestions.firstOrNull()?.text

    @Test fun completionsAreRankedByFrequency() {
        val s = en.suggest("th", null, 5)
        assertEquals("the", s.first())
        assertTrue(s.containsAll(listOf("that", "this")), "$s")
        assertTrue(en.suggest("xyl", null, 3).first().startsWith("xyl"), "rare prefix completes first")
    }

    @Test fun aWordTypedWithTheCurlyApostropheIsTheSameWord() {
        val p = en.predict("don\u2019t", null, 3)
        assertTrue(p.typedIsValid)
        assertNull(p.autoCorrect, "a valid word is left alone")
        assertTrue(en.predict("I\u2019m", null, 3).typedIsValid)
        val s = en.predict("couldn\u2019", null, 3).suggestions.map { it.text }
        assertTrue("couldn\u2019t" in s, "$s")
        assertTrue(s.none { it.contains('\'') }, "$s")
    }

    @Test fun typoCorrection() {
        assertEquals("the", top("teh"))
        assertEquals("receive", top("recieve"))
        assertEquals("hello", top("gello")) // adjacent key
        assertEquals("definitely", top("definately"))
        assertEquals("tomorrow", top("tomorow"))
    }

    @Test fun preservesTypedCase() {
        assertEquals("The", top("Teh"))
        assertEquals("THE", top("TEH"))
        assertEquals("the", top("teh"))
        assertTrue(en.suggest("Th", null, 3).all { it[0].isUpperCase() })
    }

    @Test fun properNounsGetTheirCapitals() {
        assertTrue(en.predict("pari", null, 5).suggestions.any { it.text == "Paris" })
        assertEquals("Paris", en.predict("parus", null, 3).suggestions.first().text)
        val p = en.predict("paris", null, 3)
        assertEquals("Paris", p.autoCorrect?.text, "typed lower-case 'paris' is re-capitalised")
        assertEquals("iPhone", en.predict("iphone", null, 1).autoCorrect?.text)
        assertEquals("I", en.predict("i", null, 1).autoCorrect?.text)
    }

    @Test fun contractions() {
        assertEquals("I'm", en.predict("im", null, 3).autoCorrect?.text)
        assertEquals("don't", en.predict("dont", null, 3).autoCorrect?.text)
        assertEquals("can't", en.predict("cant", null, 3).autoCorrect?.text) // "cant" is a word, but not here
        assertEquals("won't", en.predict("wont", null, 3).autoCorrect?.text)
        assertEquals("Don't", en.predict("Dont", null, 3, atSentenceStart = true).autoCorrect?.text)
        assertEquals("I've", en.predict("ive", null, 3).autoCorrect?.text)
        assertEquals("you're", en.predict("youre", null, 3).autoCorrect?.text)
        assertNull(en.predict("its", null, 3).autoCorrect, "'its' is a real word and stays")
        assertNull(en.predict("well", null, 3).autoCorrect)
        assertNull(en.predict("were", null, 3).autoCorrect)
    }

    @Test fun autoCorrectOnlyWhenConfident() {
        assertEquals("the", en.predict("teh", null, 3).autoCorrect?.text)
        assertEquals("their", en.predict("thier", null, 3).autoCorrect?.text)
        // valid words are never changed, even when a more frequent neighbour exists
        for (w in listOf("form", "from", "there", "their", "hello", "world", "house", "horse", "quite", "quiet", "affect", "effect", "lose", "loose", "than", "then", "to", "too", "of", "off")) {
            assertNull(en.predict(w, null, 3).autoCorrect, w)
            assertTrue(en.predict(w, null, 3).typedIsValid, w)
        }
        // too short or too far
        assertNull(en.predict("xq", null, 3).autoCorrect)
        assertNull(en.predict("zzzzzzzz", null, 3).autoCorrect)
        // numbers and URLs are left alone
        assertEquals(emptyList(), en.predict("abc123", null, 3).suggestions)
        assertEquals(emptyList(), en.predict("http://x", null, 3).suggestions)
        assertNull(en.predict("e-mail@x", null, 3).autoCorrect)
    }

    @Test fun capitalisedUnknownWordsAreAssumedToBeNames() {
        assertNull(en.predict("Naman", null, 3).autoCorrect)
        assertNull(en.predict("Teh", null, 3).autoCorrect, "mid-sentence capitalised words are not auto-corrected")
        assertEquals("The", en.predict("Teh", null, 3, atSentenceStart = true).autoCorrect?.text)
        assertNull(en.predict("TEH", null, 3).autoCorrect, "all caps may be an acronym")
        assertNull(en.predict("iPhoen", null, 3).autoCorrect, "mixed case is left alone")
    }

    @Test fun offensiveWordsAreNeverSuggestedButStillValid() {
        val p = en.predict("fuc", null, 8)
        assertTrue(p.suggestions.none { it.text.contains("fuck", true) }, "${p.suggestions}")
        assertTrue(en.predict("fuck", null, 3).typedIsValid)
        assertNull(en.predict("fuck", null, 3).autoCorrect)
        val off = TestDicts.engine("en", config = PredictionConfig(suppressOffensive = false))
        assertTrue(off.predict("fuc", null, 8).suggestions.any { it.text == "fuck" })
        assertTrue(en.suggest("sex", null, 3).isNotEmpty() || en.predict("sex", null, 3).typedIsValid)
    }

    @Test fun nextWordPredictionUsesBigrams() {
        assertEquals("you", en.nextWords("thank", 3).first().text)
        assertTrue(en.nextWords("i", 5).map { it.text }.containsAll(listOf("am", "have")), "${en.nextWords("i", 5)}")
        assertTrue(en.suggest("", "of", 3).contains("the"))
        // sentence start: capitalised starters
        val starts = en.nextWords(null, 4).map { it.text }
        assertTrue(starts.isNotEmpty() && starts.all { it[0].isUpperCase() }, "$starts")
        assertTrue("I" in starts)
        assertEquals(emptyList(), en.nextWords("qwertyuiop", 3))
    }

    @Test fun bigramContextBreaksTies() {
        // "yo" alone prefers a frequent completion; after "thank" the follower "you" wins
        assertEquals("you", en.predict("yo", "thank", 3).suggestions.first().text)
        val withCtx = en.predict("th", "in", 3).suggestions.map { it.text }
        assertTrue("the" in withCtx)
    }

    @Test fun suggestionsExcludeTypedWordAndAutoCorrectComesFirst() {
        val p = en.predict("teh", null, 3)
        assertFalse(p.suggestions.any { it.text == "teh" })
        assertEquals(p.autoCorrect, p.suggestions[0])
        val q = en.predict("hello", null, 3)
        assertFalse(q.suggestions.any { it.text == "hello" })
        assertNull(q.autoCorrect)
    }

    @Test fun multipleDictionariesAreMerged() {
        val bi = TestDicts.engine("en", "de")
        assertTrue(bi.isValidWord("hello") && bi.isValidWord("und") && bi.isValidWord("schön"))
        // a German word typed while English is primary is valid, so never auto-corrected
        assertNull(bi.predict("schön", null, 3).autoCorrect)
        assertNull(bi.predict("nicht", null, 3).autoCorrect)
        // typos in either language are corrected
        assertEquals("the", bi.predict("teh", null, 3).autoCorrect?.text)
        assertEquals("nicht", bi.predict("nicth", null, 3).suggestions.first().text)
        assertTrue(bi.suggest("gu", null, 6).any { it == "gut" } && bi.suggest("gu", null, 6).any { it == "guy" || it == "guys" || it == "guess" || it == "guide" })
    }

    @Test fun otherLanguagesWork() {
        val de = TestDicts.engine("de")
        assertEquals("nicht", de.predict("nciht", null, 3).suggestions.first().text)
        assertTrue(TestDicts.load("de").contains("straße") && TestDicts.load("de").contains("dass"))
        val fr = TestDicts.engine("fr")
        assertEquals("été", fr.predict("ete", null, 3).suggestions.first().text)
        val tr = TestDicts.engine("tr")
        assertTrue(tr.predict("Iş", null, 3).suggestions.isNotEmpty(), "Turkish dotless i lower-casing")
        val ru = TestDicts.engine("ru")
        assertEquals("привет", ru.predict("првиет", null, 3).suggestions.first().text)
        val el = TestDicts.engine("el")
        assertEquals("ευχαριστώ", el.predict("ευχαριστω", null, 3).suggestions.first().text)
        val he = TestDicts.engine("he")
        assertTrue(he.predict("של", null, 3).typedIsValid)
        val hi = TestDicts.engine("hi")
        assertTrue(hi.predict("नमस", null, 3).suggestions.any { it.text.startsWith("नमस") })
        val ar = TestDicts.engine("ar")
        assertTrue(ar.predict("مرح", null, 3).suggestions.isNotEmpty())
    }

    @Test fun accentedLookAlikesFold() {
        val es = TestDicts.engine("es")
        assertEquals("mañana", es.predict("manana", null, 3).suggestions.first().text)
        val pl = TestDicts.engine("pl")
        assertTrue(pl.predict("dziekuje", null, 3).suggestions.any { it.text == "dziękuję" }, "${pl.predict("dziekuje", null, 3).suggestions}")
    }

    @Test fun handlesWeirdInput() {
        assertEquals(emptyList(), en.suggest("", null, 0))
        assertEquals(emptyList(), en.predict("😀", null, 3).suggestions)
        assertNotNull(en.predict("a".repeat(80), null, 3))
        assertNotNull(en.predict("'", null, 3))
        assertNotNull(en.predict("ß", null, 3))
        assertNotNull(en.predict("don't", "I", 3))
    }

    @Test fun neighbourFunctionMatchesQwertyGeometry() {
        val nb = TestDicts.qwerty
        assertEquals(setOf('f', 'h', 't', 'y', 'v', 'b'), nb.of('g'))
        assertEquals(setOf('w', 'a'), nb.of('q'))
        assertEquals(setOf('q', 'e', 'a', 's'), nb.of('w'))
        assertTrue(nb.areNeighbours('é', 'w'))
        assertFalse(nb.areNeighbours('q', 'p'))
        assertTrue(neighbours(listOf('a'), listOf(KeyCentre(0f, 0f))).letters.isEmpty())
        // QWERTZ: y next to x, not next to t's far side
        val qwertz = neighboursFromRows(listOf("qwertzuiop", "asdfghjkl", "yxcvbnm"), listOf(0f, 0.25f, 0.75f))
        assertTrue(qwertz.areNeighbours('y', 'x'))
        assertTrue(qwertz.areNeighbours('z', 'u'))
        assertFalse(qwertz.areNeighbours('y', 'u'))
        // from raw key centres in pixels
        val n2 = neighbours(listOf('a', 'b', 'c'), listOf(KeyCentre(50f, 40f), KeyCentre(150f, 40f), KeyCentre(350f, 40f)))
        assertTrue(n2.areNeighbours('a', 'b'))
        assertFalse(n2.areNeighbours('b', 'c'))
    }
}
