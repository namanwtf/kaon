package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * "Also das/dass, a/à and the like" through the real typing logic and prediction (exact taps): on German and French layouts the
 * word of a pair the word before asks for is offered in the middle slot and never put in by itself, a swipe of a pair a stroke
 * cannot tell apart follows the word before; a comma, a hyphen ("dit-il"), a capital, an English layout and the switch off
 * leave everything as in 0.1.33.
 */
class ContextFixesDeFrTypingTest {

    private fun keyboard(language: String, deFr: Boolean = true, pairs: Boolean = true): HabitsKeyboard {
        val k = HabitsKeyboard(store = PredictionTestSupport.store(), language = language)
        k.logic.config.fixApostrophes = true
        k.logic.config.fixApostrophesSwipe = true
        k.logic.config.twinsBySentence = true
        k.logic.config.pairsBySentence = pairs
        k.logic.config.lightGrammar = true
        k.logic.config.pairsDeFr = deFr
        k.field()
        return k
    }

    private fun HabitsKeyboard.middle() = bar.getOrNull(1)?.text

    @Test
    fun theOtherWordIsOfferedInTheMiddleSlotAndNeverPutIn() {
        for ((s, want) in listOf("il ma" to "m'a", "parce quelle" to "qu'elle", "Il et" to "est")) {
            val k = keyboard("fr_azerty").type(s)
            assertEquals(want, k.middle(), "$s: ${k.bar}")
            assertTrue(k.bar.none { it.autoCorrect && it.text == want }, "$s: ${k.bar}")
            k.type(" ")
            assertEquals("$s ", k.text, s)
            // off: not offered there
            assertNotEquals(want, keyboard("fr_azerty", deFr = false).type(s).middle(), s)
            assertNotEquals(want, keyboard("fr_azerty", pairs = false).type(s).middle(), s)
        }
    }

    @Test
    fun aSwipeGoesInAsTheWordAskedFor() {
        val k = keyboard("de_qwertz").type("Das ist für ")
        k.logic.onSwipeWords(listOf("dass", "das", "dazu"))
        assertEquals("Das ist für das ", k.text)
        assertEquals("dass", k.bar.getOrNull(1)?.text, k.bar.toString())
        val off = keyboard("de_qwertz", deFr = false).type("Das ist für ")
        off.logic.onSwipeWords(listOf("dass", "das", "dazu"))
        assertEquals("Das ist für dass ", off.text)
        val fr = keyboard("fr_azerty").type("dans ")
        fr.logic.onSwipeWords(listOf("là", "la", "le"))
        assertEquals("dans la ", fr.text)
    }

    /** Right sentences that review found changed: the bar, and what a swipe puts in, are as with the switch off. */
    @Test
    fun rightSentencesFoundInReviewAreLeftAsWithTheSwitchOff() {
        for ((layout, s) in listOf("de_qwertz" to "Nur seid", "de_qwertz" to "Schon seid", "de_qwertz" to "Erst seid", "de_qwertz" to "Das ist für wenn", "de_qwertz" to "Frag dich selbst wen", "fr_azerty" to "La face a")) {
            // the same bar, autocorrect included, as with the switch off (where the dictionary may offer "seit" by itself)
            assertEquals(keyboard(layout, deFr = false).type(s).bar, keyboard(layout).type(s).bar, s)
        }
        for ((before, words) in listOf("Das ist für " to listOf("wenn", "wen", "wem"), "Frag dich selbst " to listOf("wen", "wenn", "wem"))) {
            val off = keyboard("de_qwertz", deFr = false).type(before)
            off.logic.onSwipeWords(words)
            val on = keyboard("de_qwertz").type(before)
            on.logic.onSwipeWords(words)
            assertEquals("$before${words.first()} ", off.text)
            assertEquals(off.text, on.text, before)
        }
    }

    @Test
    fun theCurlyApostropheIsOfferedWhereTheTextHasIt() {
        val k = keyboard("fr_azerty").type("j’ai dit qu’il ma")
        assertEquals("m’a", k.middle(), k.bar.toString())
        assertEquals("m'a", keyboard("fr_azerty").type("j'ai dit qu'il ma").middle())
    }

    @Test
    fun aCommaAHyphenOrAnEnglishLayoutLeaveThePairAlone() {
        for (s in listOf("dit-il ma", "Il, ma", "va-t-on ma", "elle ma")) {
            assertEquals(keyboard("fr_azerty", deFr = false).type(s).bar.map { it.text }, keyboard("fr_azerty").type(s).bar.map { it.text }, s)
        }
        val k = keyboard("fr_azerty").type("dit-il ")
        k.logic.onSwipeWords(listOf("là", "la", "le"))
        assertEquals("dit-il là ", k.text)
        for (s in listOf("I think were", "rather then", "il ma")) {
            assertEquals(keyboard("en_qwerty", deFr = false).type(s).bar.map { it.text }, keyboard("en_qwerty").type(s).bar.map { it.text }, s)
        }
    }
}
