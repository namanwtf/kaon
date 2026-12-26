package io.github.namanwtf.kaon.writing

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WritingResultTest {
    private fun clean(raw: String, original: String = "i has a apple") = WritingResult.clean(raw, original)

    @Test
    fun aPlainAnswerIsKept() {
        assertEquals("I have an apple.", clean("I have an apple."))
        assertEquals("I have an apple.", clean("  I have an apple.\n"))
        assertEquals("Line one.\nLine two.", clean("Line one.\nLine two."))
    }

    @Test
    fun introductionsGo() {
        assertEquals("I have an apple.", clean("Here is the corrected text:\nI have an apple."))
        assertEquals("I have an apple.", clean("Here's the rewritten version: I have an apple."))
        assertEquals("I have an apple.", clean("Sure! Here is the text:\n\nI have an apple."))
        assertEquals("I have an apple.", clean("Corrected text: I have an apple."))
        assertEquals("I have an apple.", clean("Sure!\nI have an apple."))
        assertEquals("Dear Sir, I have an apple.", clean("Formal version:\nDear Sir, I have an apple."))
    }

    @Test
    fun aColonInTheTextItselfStays() {
        assertEquals("Shopping list: apples, pears.", clean("Shopping list: apples, pears.", "shopping list apples pears"))
        assertEquals("Here we go: three, two, one.", clean("Here we go: three, two, one.", "here we go three two one"))
    }

    @Test
    fun notesAfterTheAnswerGo() {
        assertEquals("I have an apple.", clean("I have an apple.\n\nNote: I changed \"has\" to \"have\"."))
        assertEquals("I have an apple.", clean("I have an apple.\n\nI corrected the verb and the article."))
        assertEquals("I have an apple.", clean("I have an apple.\n\nChanges made:\n- has -> have"))
        // a second paragraph of the text itself stays
        assertEquals("Hi Sam.\n\nSee you soon.", clean("Hi Sam.\n\nSee you soon.", "hi sam\n\nsee you soon"))
    }

    @Test
    fun wrappingGoes() {
        assertEquals("I have an apple.", clean("\"I have an apple.\""))
        assertEquals("I have an apple.", clean("“I have an apple.”"))
        assertEquals("I have an apple.", clean("```\nI have an apple.\n```"))
        assertEquals("I have an apple.", clean("<text>\nI have an apple.\n</text>"))
        assertEquals("I have an apple.", clean("I have an apple.<|end_of_text|>"))
    }

    @Test
    fun quotesTheTextHadStay() {
        assertEquals("\"Go,\" she said.", clean("\"Go,\" she said.", "\"go\" she said"))
        assertEquals("\"To be or not to be.\"", clean("\"To be or not to be.\"", "\"to be or not to be\""))
        // two quoted parts are not one pair around everything
        assertEquals("\"a\" and \"b\"", clean("\"a\" and \"b\"", "a and b"))
    }

    @Test
    fun nothingLeftIsNull() {
        assertNull(clean(""))
        assertNull(clean("   \n"))
        assertNull(clean("<|end_of_text|>"))
        assertNull(clean("Here is the corrected text:"))
        assertNull(clean("\"\""))
    }

    @Test
    fun sameIgnoresSpacesAtTheEndsAndRuns() {
        assertTrue(WritingResult.same("I have an apple.", " I have  an apple. "))
        assertFalse(WritingResult.same("I have an apple.", "I have an apple"))
        assertFalse(WritingResult.same("Line\nTwo", "Line Two"))
    }
}

class WritingResultAckTest {
    @Test
    fun anAcknowledgementAloneIsNothingUnlessTheTextIsOne() {
        assertNull(WritingResult.clean("Sure!", "hello there"))
        assertEquals("Sure, see you at five.", WritingResult.clean("Sure, see you at five.", "sure see you at 5"))
        assertEquals("Okay.", WritingResult.clean("Okay.", "okay"))
        assertEquals("Here is my plan: rest.", WritingResult.clean("Here is my plan: rest.", "here is my plan rest"))
    }
}
