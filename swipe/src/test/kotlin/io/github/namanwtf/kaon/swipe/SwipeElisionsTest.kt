/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** "Elided words in one swipe": the glued forms added to the swipe words of French, Italian and Catalan, and their context. */
class SwipeElisionsTest {

    private val fr = listOf(
        "il" to 245, "a" to 250, "est" to 240, "la" to 230, "homme" to 150, "Europe" to 140, "abord" to 160, "cest" to 100,
        "qu" to 120, "aujourd" to 90, "lune" to 60, "une" to 235, "table" to 170,
    )

    @Test
    fun aLanguageWithoutElisionKeepsItsWordsAsTheyAre() {
        val en = listOf("the" to 250, "it's" to 200, "apple" to 150)
        for (language in listOf("en", "de", "es", "pt", "hi-latn")) {
            assertFalse(SwipeElisions.applies(language))
            assertSame(en, SwipeElisions.words(language, en))
        }
        assertEquals(setOf("fr", "it", "ca"), SwipeElisions.LANGUAGES)
    }

    @Test
    fun frenchGetsTheGluedFormsBelowTheirWordAndLosesTheLoneHeads() {
        val words = SwipeElisions.words("fr", fr)
        val map = words.toMap()
        // every word of the list is still there, but the heads that are hardly ever words alone
        for ((w, f) in fr) if (w != "qu" && w != "aujourd") assertEquals(f, map[w], w)
        assertNull(map["qu"])
        assertNull(map["aujourd"])
        // the glued forms, below their word, the dictionary's capital kept
        for (w in listOf("l'homme", "d'abord", "c'est", "qu'il", "l'Europe", "d'Europe", "l'une", "qu'une")) assertTrue(w in map, w)
        assertTrue(map.getValue("l'homme") < 150)
        // no head before a consonant, and "c'" only before its own words ("c'est", not "c'une")
        assertFalse(words.any { it.first.endsWith("'table") })
        assertFalse("c'une" in map)
        // "c'est" is more common than the chat form "cest" on the same keys, and comes first; "la" before "l'a"
        assertTrue(map.getValue("c'est") > map.getValue("cest"))
        map["l'a"]?.let { assertTrue(it < map.getValue("la"), "l'a $it") }
        // every frequency in 1..255
        assertTrue(words.all { it.second in 1..255 })
    }

    @Test
    fun italianAndCatalanGetTheirOwnHeads() {
        val it = SwipeElisions.words("it", listOf("anno" to 200, "altra" to 190, "è" to 250, "dell" to 120, "arte" to 170)).toMap()
        for (w in listOf("l'anno", "dell'anno", "un'altra", "c'è", "dell'arte")) assertTrue(w in it, w)
        assertNull(it["dell"])
        val ca = SwipeElisions.words("ca", listOf("any" to 200, "home" to 180)).toMap()
        for (w in listOf("l'any", "d'any", "l'home")) assertTrue(w in ca, w)
    }

    /** The cost in memory: the swipe words of the shipped dictionaries, with and without the glued forms. */
    @Test
    fun theGluedFormsAddFewerThanThreeWordsInFiveAndTheirLexiconStaysSmall() {
        val letters = "abcdefghijklmnopqrstuvwxyz".toCharArray()
        for (language in listOf("fr", "it", "ca")) {
            val file = java.io.File("../app/src/main/assets/dicts/$language.kdic")
            assertTrue(file.isFile, "the shipped dictionary is at $file")
            val dict = io.github.namanwtf.kaon.prediction.KdicDictionary.read(file.readBytes())
            val list = ArrayList<Pair<String, Int>>(dict.wordCount)
            dict.forEachEntry { _, display, frequency, flags ->
                if (flags and io.github.namanwtf.kaon.prediction.WordFlags.OFFENSIVE == 0 && frequency > 0) list += display to frequency
            }
            val before = SwipeLexiconBuilder.build(letters, list)
            val after = SwipeLexiconBuilder.build(letters, SwipeElisions.words(language, list))
            println("SWIPE-ELISIONS $language: ${before.wordCount} -> ${after.wordCount} words, " +
                "${before.approxMemoryBytes() / 1024} -> ${after.approxMemoryBytes() / 1024} KiB")
            assertTrue(after.wordCount < before.wordCount * 8 / 5, "$language: ${before.wordCount} -> ${after.wordCount}")
            assertTrue(after.approxMemoryBytes() < before.approxMemoryBytes() * 2, language)
        }
    }

    @Test
    fun theContentOfAGluedWordIsTheWordAfterTheHead() {
        assertEquals("homme", SwipeElisions.content("l'homme", "fr"))
        assertEquals("Europe", SwipeElisions.content("L\u2019Europe", "fr"))
        assertEquals("arte", SwipeElisions.content("dell'arte", "it"))
        assertEquals("", SwipeElisions.content("qu'", "fr"))
        // not a head of the language, or no elision at all
        assertEquals("aujourd'hui", SwipeElisions.content("aujourd'hui", "fr"))
        assertEquals("l'homme", SwipeElisions.content("l'homme", "en"))
        assertEquals("it's", SwipeElisions.content("it's", "en"))
    }

    @Test
    fun thePriorAsksAboutAGluedWordByItsContent() {
        val base = SwipePrior { s, _ -> if (s == "homme") 1.5 else 0.0 }
        val prior = SwipeElisions.prior(base, "fr")!!
        assertEquals(1.5, prior.bonus("l'homme", 100))
        assertEquals(1.5, prior.bonus("homme", 100))
        assertEquals(0.0, prior.bonus("l'Europe", 100))
        // another language: the prior itself
        assertSame(base, SwipeElisions.prior(base, "en"))
        assertNull(SwipeElisions.prior(null, "fr"))
    }
}
