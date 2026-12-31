package io.github.namanwtf.kaon.writing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WritingDiffTest {
    private fun marked(original: String, suggestion: String): List<String> =
        WritingDiff.changes(original, suggestion).map { suggestion.substring(it) }

    @Test
    fun marksTheChangedWordsOnly() {
        assertEquals(
            listOf("Hey, are you coming tonight? I", "it's", "8."),
            marked("hey r u comming tonite? i think its at 8", "Hey, are you coming tonight? I think it's at 8."),
        )
        assertEquals(listOf("tomorrow."), marked("i will check it tomorow.", "i will check it tomorrow."))
    }

    @Test
    fun nothingIsMarkedWhenNothingChanged() {
        assertEquals(emptyList(), marked("Your order has shipped.", "Your order has shipped."))
    }

    @Test
    fun aWholeNewTextIsOneMark() {
        assertEquals(listOf("Thanks a lot!"), marked("thx", "Thanks a lot!"))
    }

    @Test
    fun paragraphsAndSpacesDoNotCount() {
        assertEquals(listOf("Thanks,"), marked("Hi Maria,\n\nthanks for the update.", "Hi Maria,\n\nThanks, for the update."))
    }

    @Test
    fun aVeryLongPairIsMarkedWhole() {
        val a = (1..400).joinToString(" ") { "w$it" }
        val b = (1..400).joinToString(" ") { "v$it" }
        assertEquals(listOf(b.indices), WritingDiff.changes(a, b))
    }

    @Test
    fun findsWhatTheSuggestionLost() {
        assertEquals(listOf("8"), WritingDiff.lost("see you at 8", "See you at nine."))
        assertEquals(listOf("1,250.00"), WritingDiff.lost("the invoice for \$1,250.00 is due", "The invoice for \$1,250 is due."))
        assertEquals(listOf("https://example.com/docs"), WritingDiff.lost("see https://example.com/docs.", "See the docs."))
        assertEquals(listOf("sam.lee@example.org"), WritingDiff.lost("mail sam.lee@example.org", "Mail Sam."))
        assertEquals(listOf("🎉"), WritingDiff.lost("happy bday 🎉", "Happy birthday!"))
        assertEquals(listOf("Priya"), WritingDiff.lost("did you send it to Priya", "Did you send it to her?"))
        assertEquals(listOf("+44 7700 900123"), WritingDiff.lost("call +44 7700 900123", "Call me."))
    }

    @Test
    fun keptDetailsAreNotReported() {
        assertTrue(WritingDiff.lost("hi John, see you at 6:45 on 12/03 🙂", "Hi John, see you at 6:45 on 12/03 🙂").isEmpty())
        // a word that only changed its capital letter is no loss
        assertTrue(WritingDiff.lost("ok I think We should go", "Ok, I think we should go.").isEmpty())
        // the start of a sentence is not a name
        assertTrue(WritingDiff.lost("Thanks. Please send it", "Please send it.").isEmpty())
    }

    /** A way of address or a Hinglish word with a capital letter is no name: rephrased, it is not reported as lost. */
    @Test
    fun hinglishWordsAndWaysOfAddressAreNoNames() {
        assertEquals(emptyList(), WritingDiff.lost("Theek hai, Kal milte hai Bhai", "theek hai kal milenge"))
        assertEquals(emptyList(), WritingDiff.lost("Yaar Didi ko bol dena", "didi ko bata dena"))
        // a real name still is
        assertEquals(listOf("Rahul"), WritingDiff.lost("bhai Rahul ko bol dena", "bhai bol dena"))
    }
}
