/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Swipe through every key" on the InScript layouts ([SwipeKeyFolds]) and the folding it gives words. */
class SwipeKeyFoldsTest {
    // a piece of the Hindi InScript layout: each key's text and what its shift and long press type
    private val keys = listOf("ा", "ि", "्", "ं", "ब", "क", "त", "र", "स", "प", "ज")
    private val alternates = listOf(
        listOf("आ", "३"), listOf("इ"), listOf("अ"), listOf("ँ"), listOf("भ", "६"), listOf("ख"), listOf("थ"), listOf("ऱ"),
        listOf("श", "ष"), listOf("फ"), listOf("झ", "०"),
    )

    @Test
    fun anInscriptLayoutIsTheOneWithAVowelSignKey() {
        assertTrue(SwipeKeyFolds.isIndicLayout(keys))
        assertFalse(SwipeKeyFolds.isIndicLayout(('a'..'z').map { it.toString() }))
        assertFalse(SwipeKeyFolds.isIndicLayout(listOf("ب", "ت", "ث", "ج"))) // Arabic letters, no marks
        // consonants only (no vowel sign key) is not an InScript layout either
        assertFalse(SwipeKeyFolds.isIndicLayout(listOf("क", "ख", "ग")))
    }

    @Test
    fun marksAreSwipeKeysOnlyOnAnInscriptLayout() {
        assertTrue(SwipeKeyFolds.isSwipeKey("ा", indic = true))
        assertFalse(SwipeKeyFolds.isSwipeKey("ा", indic = false))
        assertTrue(SwipeKeyFolds.isSwipeKey("क", indic = false))
        assertFalse(SwipeKeyFolds.isSwipeKey("́", indic = true)) // a Latin combining accent is no Indian mark
        assertFalse(SwipeKeyFolds.isSwipeKey("ab", indic = true))
    }

    @Test
    fun shiftAndLongPressLettersFoldOntoTheirKeyAndDigitsDoNot() {
        val f = SwipeKeyFolds.folds(keys, alternates)
        assertEquals('ा', f['आ'])
        assertEquals('्', f['अ'])
        assertEquals('ं', f['ँ'])
        assertEquals('ब', f['भ'])
        assertEquals('स', f['श'])
        assertEquals('स', f['ष'])
        assertNull(f['३'])
        assertNull(f['६'])
        // nothing for a layout that is not InScript
        assertTrue(SwipeKeyFolds.folds(('a'..'z').map { it.toString() }, List(26) { listOf("1") }).isEmpty())
    }

    @Test
    fun wordsAreDrawnThroughEveryKeyTheyAreTypedWith() {
        val f = SwipeKeyFolds.folds(keys, alternates)
        val col = keys.map { it[0] }.withIndex().associate { it.value to it.index }
        fun path(w: String) = WordFolding.fold(w, { col[it] ?: -1 }, f)
        assertEquals("किताब", path("किताब"))
        assertEquals("बारत", path("भारत"))
        assertEquals("ाप", path("आप"))
        assertEquals("सबर", path("शबर"))
        // a letter with no key at all still has no path
        assertNull(path("गत"))
        // a nukta is no key and is left out: ज़ is drawn as ज
        assertEquals("ज", path("ज़"))
        // without the folds a word with a shifted letter has no path, exactly as before
        assertNull(WordFolding.fold("भारत") { col[it] ?: -1 })
        assertEquals(WordFolding.fold("किताब") { col[it] ?: -1 }, WordFolding.fold("किताब", { col[it] ?: -1 }, emptyMap()))
    }

    @Test
    fun aLexiconWithFoldsFindsItsWordsAndOneWithoutIsAsBefore() {
        val f = SwipeKeyFolds.folds(keys, alternates)
        val alphabet = keys.map { it[0] }.toCharArray()
        val words = listOf("भारत" to 200, "किताब" to 180, "आप" to 220)
        val lex = SwipeLexiconBuilder.build(alphabet, words, f)
        assertEquals(3, lex.wordCount)
        assertEquals(200, lex.frequencyOf("भारत"))
        assertEquals("बारत", lex.pathOf("भारत"))
        val old = SwipeLexiconBuilder.build(alphabet, words)
        assertEquals(1, old.wordCount) // किताब only: भ and आ are no keys
        assertTrue(old.folds.isEmpty())
    }

    @Test
    fun aLayoutKeepsOnlyFoldsOntoItsOwnKeys() {
        val l = SwipeLayout.fromKeyRects(
            charArrayOf('क', 'ा', 'ब'), floatArrayOf(0f, 10f, 20f), floatArrayOf(0f, 0f, 0f), floatArrayOf(10f, 20f, 30f), floatArrayOf(10f, 10f, 10f),
            mapOf('भ' to 'ब', 'आ' to 'ा', 'ख' to 'ग', 'क' to 'ब'),
        )
        assertEquals(mapOf('भ' to 'ब', 'आ' to 'ा'), l.folds)
        assertTrue(SwipeLayout.fromKeyRects(charArrayOf('a', 'b'), floatArrayOf(0f, 10f), floatArrayOf(0f, 0f), floatArrayOf(10f, 20f), floatArrayOf(10f, 10f)).folds.isEmpty())
    }
}
