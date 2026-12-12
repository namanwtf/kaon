package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * "Fix it's/its-like pairs by the sentence" and "Light grammar fixes" through the real typing logic and prediction (exact
 * taps): the word of a pair the sentence asks for is offered in the middle slot and never put in by itself, a swipe of
 * "lose"/"loose" follows the sentence, "alot" becomes "a lot" on space, "should of" offers "have"; a comma, another
 * language and the switches off leave everything as in 0.1.30.
 */
class ContextFixesTypingTest {

    private fun keyboard(pairs: Boolean = true, grammar: Boolean = true, language: String = "en_qwerty"): HabitsKeyboard {
        val k = HabitsKeyboard(store = PredictionTestSupport.store(), language = language)
        k.logic.config.fixApostrophes = true
        k.logic.config.fixApostrophesSwipe = true
        k.logic.config.twinsBySentence = true
        k.logic.config.pairsBySentence = pairs
        k.logic.config.lightGrammar = grammar
        k.field()
        return k
    }

    private fun HabitsKeyboard.middle() = bar.getOrNull(1)?.text

    @Test
    fun theOtherWordOfAPairIsOfferedInTheMiddleSlotAndNeverPutIn() {
        val k = keyboard().type("It is better then")
        assertEquals("than", k.middle(), k.bar.toString())
        assertTrue(k.bar.none { it.autoCorrect && it.text == "than" })
        k.type(" ")
        assertEquals("It is better then ", k.text)
        val r = keyboard().type("I would rather loose")
        assertEquals("lose", r.middle(), r.bar.toString())
        val e = keyboard().type("It will effect")
        assertEquals("affect", e.middle(), e.bar.toString())
        // off: as before
        assertNotEquals("than", keyboard(pairs = false).type("It is better then").middle())
    }

    @Test
    fun aWordTypedAsTheSentenceAsksKeepsItsOtherWordOutOfTheMiddleSlot() {
        val k = keyboard().type("you were")
        assertNotEquals("we're", k.middle(), k.bar.toString())
        k.type(" ")
        assertEquals("you were ", k.text)
        // 0.1.30 offers "we're" first after any word
        assertEquals("we're", keyboard(pairs = false).type("you were").middle())
        // and where the sentence asks for "we're", it stays first
        assertEquals("we're", keyboard().type("I think were").middle())
    }

    @Test
    fun aCommaOrAnInterjectionLeavesThePairAlone() {
        for (s in listOf("It is better, then", "oh well", "Hey, well", "lol well", "ok then", "lol were", "yeah ill", "when were")) {
            assertEquals(keyboard(pairs = false).type(s).bar.map { it.text }, keyboard().type(s).bar.map { it.text }, s)
        }
    }

    @Test
    fun aSwipeOfLoseOrLooseFollowsTheSentence() {
        val k = keyboard().type("I don't want to ")
        k.logic.onSwipeWords(listOf("loose", "lose", "love"))
        assertTrue(k.text.trimEnd().endsWith("to lose"), k.text)
        val off = keyboard(pairs = false).type("I don't want to ")
        off.logic.onSwipeWords(listOf("loose", "lose", "love"))
        assertTrue(off.text.trimEnd().endsWith("to loose"), off.text)
        val loose = keyboard().type("The screw is ")
        loose.logic.onSwipeWords(listOf("loose", "lose", "love"))
        assertTrue(loose.text.trimEnd().endsWith("is loose"), loose.text)
    }

    @Test
    fun aLotIsTwoWords() {
        val k = keyboard().type("there are alot ")
        assertEquals("there are a lot ", k.text)
        k.type("of people ")
        assertEquals("there are a lot of people ", k.text)
        assertFalse("alot" in k.store.dictionary("en").learnedWords())
        // a backspace right after takes it back, as for any correction
        val undo = keyboard().type("alot <")
        assertEquals("alot", undo.text)
        // off, and in another language: as before
        assertEquals("there are alot ", keyboard(grammar = false).type("there are alot ").text)
        assertEquals("alot ", keyboard(language = "fr_azerty").type("alot ").text)
    }

    @Test
    fun ofAfterAModalOffersHave() {
        val k = keyboard().type("I should of")
        assertEquals("have", k.middle(), k.bar.toString())
        k.type(" ")
        assertEquals("I should of ", k.text, "never put in by itself: \"I could of course\"")
        assertEquals("I should have ", keyboard().type("I should of{1}").text.let { if (it.endsWith(" ")) it else "$it " })
        assertNotEquals("have", keyboard(grammar = false).type("I should of").middle())
        assertNotEquals("have", keyboard().type("the smell of").middle())
    }

    @Test
    fun aSwipedPairSwappedBackOnTheStripIsNotPutInAgain() {
        val k = keyboard().type("I think ")
        k.logic.onSwipeWords(listOf("were", "we're", "wee"))
        assertEquals("I think we're ", k.text)
        k.pick("were")
        assertEquals("I think were ", k.text)
        k.logic.onSwipeWords(listOf("going", "growing"))
        assertTrue(("were" to "we're") in k.store.dictionary("en").revertedPairs(), "the swap back is a fix undone")
        k.type("home. I think ")
        k.logic.onSwipeWords(listOf("were", "we're", "wee"))
        assertTrue(k.text.endsWith("I think were "), k.text)
        // kept, it is remembered as nothing else: no undone fix
        val kept = keyboard().type("I think ")
        kept.logic.onSwipeWords(listOf("were", "we're", "wee"))
        kept.logic.onSwipeWords(listOf("going", "growing"))
        assertTrue(kept.store.dictionary("en").revertedPairs().isEmpty())
    }

    @Test
    fun aSwipeInASentenceOfAnotherLanguageOfTheMixIsLeftAlone() {
        fun mixed(text: String): HabitsKeyboard {
            val k = HabitsKeyboard(store = PredictionTestSupport.store(), language = "en_qwerty")
            k.logic.enabledLanguages = listOf("en_qwerty", "hi_latn_qwerty")
            k.logic.config.mixLanguages = true
            k.logic.config.fixApostrophes = true
            k.logic.config.fixApostrophesSwipe = true
            k.logic.config.twinsBySentence = true
            k.logic.config.pairsBySentence = true
            k.logic.config.lightGrammar = true
            // the sentence already written
            k.field(initial = text)
            return k
        }
        // Hinglish "to" ("nahi hai to", then): the sentence is Hinglish, so the English rule says nothing
        val hi = mixed("abhi mera mood nahi hai to ")
        hi.logic.onSwipeWords(listOf("loose", "lose", "love"))
        assertTrue(hi.text.endsWith("to loose "), hi.text)
        val en = mixed("I really want to ")
        en.logic.onSwipeWords(listOf("loose", "lose", "love"))
        assertTrue(en.text.endsWith("to lose "), en.text)
    }
}
