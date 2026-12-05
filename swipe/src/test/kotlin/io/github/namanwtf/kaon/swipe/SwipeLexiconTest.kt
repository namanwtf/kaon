/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeLexiconTest {

    private val az = ('a'..'z').toList().toCharArray()
    private val azSet = az.toSet()
    private fun fold(w: String, alphabet: Set<Char> = azSet) = WordFolding.fold(w) { if (it in alphabet) 0 else -1 }

    @Test
    fun foldingRules() {
        assertEquals("cafe", fold("Café"))
        assertEquals("naive", fold("naïve"))
        assertEquals("dont", fold("don't"))
        assertEquals("cooperate", fold("co-operate"))
        assertEquals("strasse", fold("Straße"))
        assertEquals("aeble", fold("æble"))
        assertEquals("oeuvre", fold("œuvre"))
        assertEquals("oe", fold("Øe"))
        assertEquals("lodz", fold("Łódź"))
        assertEquals("istanbul", fold("İstanbul"))
        assertEquals("issiz", fold("ıssız"))
        assertEquals("mp", fold("mp3"))
        assertEquals("", fold("123"))
        // a letter outside the alphabet that does not fold: the word is not typeable
        assertNull(fold("привет"))
        assertNull(fold("日本"))
        // a letter that is in the alphabet is kept as is, even if it has a diacritic
        assertEquals("über", fold("Über", azSet + 'ü'))
    }

    @Test
    fun surfacesShareKeyPathsAndKeepBestFrequency() {
        val b = SwipeLexiconBuilder(az)
        assertTrue(b.add("paris", 120))
        assertTrue(b.add("Paris", 200))
        assertTrue(b.add("don't", 180))
        assertTrue(b.add("dont", 90))
        assertTrue(b.add("cafe", 100))
        assertTrue(b.add("café", 150))
        assertTrue(b.add("café", 140)) // lower duplicate is ignored
        assertFalse(b.add("zero", 0))
        assertFalse(b.add("привет", 200))
        assertFalse(b.add("'", 200))
        val lex = b.build()
        assertEquals(6, lex.wordCount)
        assertEquals(200, lex.frequencyOf("Paris"))
        assertEquals(120, lex.frequencyOf("paris"))
        assertEquals(180, lex.frequencyOf("don't"))
        assertEquals(150, lex.frequencyOf("café"))
        assertEquals(0, lex.frequencyOf("zero"))
        assertEquals(setOf("cafe", "café"), lex.lookup("CAFE").map { it.first }.toSet())
        assertEquals(setOf("paris", "Paris"), lex.lookup("paris").map { it.first }.toSet())
        assertTrue(lex.nodeOf("pari") > 0)
        assertEquals(-1, lex.nodeOf("xyz"))
        val seen = HashSet<String>()
        lex.forEachWord { w, _ -> seen.add(w) }
        assertEquals(setOf("paris", "Paris", "don't", "dont", "cafe", "café"), seen)
    }

    @Test
    fun trieStructureIsConsistent() {
        val words = listOf("a", "ab", "abc", "abd", "b", "ba", "zz")
        val lex = SwipeLexiconBuilder.build(az, words.map { it to 100 })
        assertEquals(words.size, lex.wordCount)
        for (w in words) {
            val node = lex.nodeOf(w)
            assertTrue(node > 0)
            assertEquals(w, lex.keyPath(node))
            assertEquals(w.length, lex.depth(node))
            assertTrue(lex.isWord(node))
        }
        assertFalse(lex.isWord(lex.nodeOf("z")))
        assertEquals(2, lex.children(lex.nodeOf("ab")))
    }

    @Test
    fun englishLexiconLoads() {
        val lex = SwipeTestData.enLexicon
        assertTrue("words ${lex.wordCount}", lex.wordCount > 49_000)
        assertTrue(lex.frequencyOf("the") > lex.frequencyOf("keyboard"))
        assertTrue(lex.contains("keyboard"))
    }

    /**
     * 200k words must fit in < 15 MB of trie arrays. Real word lists share prefixes; these
     * random words (with a few capitalised and apostrophe surfaces) share fewer, so this is a
     * pessimistic case.
     */
    @Test
    fun twoHundredThousandWordsAreCompact() {
        val rnd = kotlin.random.Random(1)
        val b = SwipeLexiconBuilder(az)
        while (b.size < 200_000) {
            val len = 3 + rnd.nextInt(9)
            val w = String(CharArray(len) { 'a' + minOf(rnd.nextInt(26), rnd.nextInt(26)) })
            val surface = when (rnd.nextInt(20)) {
                0 -> w.replaceFirstChar { it.uppercaseChar() }
                1 -> w.substring(0, len - 1) + "'" + w.last()
                else -> w
            }
            b.add(surface, 1 + rnd.nextInt(255))
        }
        val lex = b.build()
        val mb = lex.approxMemoryBytes() / 1e6
        java.io.File("build/reports/swipe-trie-memory.txt").apply { parentFile.mkdirs() }
            .writeText("${lex.wordCount} words, ${lex.nodeCount} nodes, $mb MB\n")
        assertTrue("trie of ${lex.wordCount} words uses $mb MB", mb < 15.0)
    }
}
