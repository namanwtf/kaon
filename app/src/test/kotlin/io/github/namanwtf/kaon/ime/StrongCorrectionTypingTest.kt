package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Catch slips when typing quickly" through the typing logic, on the shipped English dictionary: a missed space is put back
 * on space as two words, backspace right after brings the typed letters back, and the two words are learned one by one (never
 * "of the" as one word). Off, the typed letters stay, as in 0.1.33.
 */
class StrongCorrectionTypingTest {
    private fun keyboard(strong: Boolean, taps: Boolean = true) = HabitsKeyboard(taps = taps).also { it.logic.config.strongCorrection = strong }.field()

    @Test
    fun aMissedSpaceIsPutBackOnSpace() {
        val k = keyboard(strong = true)
        k.type("I think ofthe ")
        assertEquals("I think of the ", k.text)
        val off = keyboard(strong = false)
        off.type("I think ofthe ")
        assertEquals("I think ofthe ", off.text)
    }

    @Test
    fun withoutTapsTheSpaceIsNotPutBack() {
        // a hardware keyboard, or a word reopened after the cursor moved: nothing shows where the letters were tapped
        val k = keyboard(strong = true, taps = false)
        k.type("I think ofthe ")
        assertEquals("I think ofthe ", k.text)
    }

    @Test
    fun backspaceRightAfterBringsTheTypedLettersBack() {
        val k = keyboard(strong = true)
        k.type("I think ofthe <")
        assertEquals("I think ofthe", k.text)
        // and a space now keeps them: the user undid the correction
        k.type(" ")
        assertEquals("I think ofthe ", k.text)
    }

    @Test
    fun theTwoWordsAreLearnedOneByOne() {
        val k = keyboard(strong = true)
        k.type("I think ofthe best way ")
        val learned = k.store.learnedWordList().map { it.word }
        assertFalse(learned.any { ' ' in it }, "$learned")
        assertTrue(k.text.startsWith("I think of the best"), k.text)
    }

    @Test
    fun aCompoundOfOrdinaryWordsStaysAsTyped() {
        val k = keyboard(strong = true)
        k.type("the dataset was big ")
        assertEquals("the dataset was big ", k.text)
    }
}
