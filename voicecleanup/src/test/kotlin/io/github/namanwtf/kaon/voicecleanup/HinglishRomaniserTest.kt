package io.github.namanwtf.kaon.voicecleanup

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HinglishRomaniserTest {
    private val table = mapOf("है" to "hai", "मीटिंग" to "meeting", "फोन" to "phone", "अच्छा" to "accha", "हूँ" to "hoon")
    private val r = HinglishRomaniser(table)

    @Test
    fun devanagariIsWrittenInLatinLettersWithACapitalAtTheStart() {
        assertEquals("Kal milte hain.", r.romanise("कल मिलते हैं।"))
        assertEquals("Meeting kitne baje hai?", r.romanise("मीटिंग कितने बजे है?"))
        assertEquals("Accha. Theek hai, kal.", HinglishRomaniser(table + ("ठीक" to "theek")).romanise("अच्छा। ठीक है, कल।"))
    }

    @Test
    fun theTableWinsOverTheRules() {
        assertEquals("accha", r.word("अच्छा"))
        assertEquals("achha", HinglishRomaniser().word("अच्छा")) // the rules alone
    }

    @Test
    fun theDotBelowIsPartOfTheWord() {
        assertEquals("phone", r.word("फोन"))
        assertEquals("fon", r.word("फ़ोन")) // not in this table: the rules, which read the dot as f
        assertEquals("fon", r.word("\u095Eोन")) // the precomposed letter, as some text has it, is the same word
        assertEquals("phone", HinglishRomaniser(mapOf("फ़ोन" to "phone")).word("\u095Eोन"))
    }

    @Test
    fun latinTextDigitsAndPunctuationStayAsTheyAre() {
        val latin = "Kal office mein meeting hai, 5 baje. OK?"
        assertSame(latin, r.romanise(latin))
        assertEquals("Kal 5 baje office mein meeting hai.", r.romanise("Kal ५ बजे office में मीटिंग है।"))
        assertEquals("I'm on the way, \"bas\" 10 min!", r.romanise("I'm on the way, \"बस\" १० min!"))
    }

    @Test
    fun aWordInsideASentenceKeepsItsSmallLetter() {
        assertEquals("Okay, main a raha hoon.", r.romanise("Okay, मैं आ रहा हूँ।"))
        assertEquals("Han! Main a raha hoon", r.romanise("हाँ! मैं आ रहा हूँ"))
    }

    @Test
    fun joinersAndSignsThatChangeNothingAreDropped() {
        assertEquals("kya", r.word("क्\u200Dया"))
        assertEquals("kya", r.word("क्या\u0951"))
    }

    @Test
    fun aDandaIsAFullStopOnItsWordWithASpaceAfterItBeforeAWord() {
        assertEquals("Hai.", r.romanise("है ।"))
        assertEquals("Kal milte hain. Phone karo.", r.romanise("कल मिलते हैं । फोन करो ।"))
        assertEquals("Kal. Parson.", r.romanise("कल।परसों।"))
        assertEquals("Hai. 5 baje", r.romanise("है।5 बजे"))
        assertEquals("Hai.\n", r.romanise("है।\n"))
    }

    @Test
    fun aDandaAfterAQuestionOrExclamationMarkAddsNoSecondStop() {
        assertEquals("Hai?", r.romanise("है?।"))
        assertEquals("Hai!", r.romanise("है! ।"))
        assertEquals("Hai? Kal", r.romanise("है?।कल"))
    }

    @Test
    fun anOpeningQuoteAfterADandaGetsItsSpaceAndAClosingOneDoesNot() {
        assertEquals("Hai. \"Kal\"", r.romanise("है।\"कल\""))
        assertEquals("\"Kal hai.\"", r.romanise("\"कल है।\""))
        assertEquals("\"Kal hai.\" Accha", r.romanise("\"कल है।\" अच्छा"))
    }

    @Test
    fun aJoinerInFrontOfAWordIsDroppedAndOneInAnEmojiIsKept() {
        assertEquals("Kal", r.romanise("\u200Dकल"))
        assertEquals("Kal", r.romanise("\u200Cकल"))
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69"
        assertEquals("$family kal", r.romanise("$family कल"))
    }

    @Test
    fun vedicAndExtendedSignsArePartOfTheWordAndLeftOutOfItsSpelling() {
        assertEquals("Kal milte hain.", r.romanise("क\u1CDAल मिलते हैं।"))
        assertEquals("Kal", r.romanise("कल\uA8E0"))
        assertEquals("", r.word("\u1CDA"))
    }

    @Test
    fun aDevanagariWordGluedToALatinOneIsTwoWords() {
        assertEquals("Meeting mein hai", r.romanise("Meetingमें है"))
        assertEquals("Kal meeting hai", r.romanise("कलmeeting है"))
        assertEquals("5 baje", r.romanise("5 बजे"))
        assertEquals("5 baje", r.romanise("5बजे"))
        assertEquals("10 baje", r.romanise("१०बजे"))
    }

    @Test
    fun theCandraAAndTheInvertedCandrabinduAreRead() {
        assertEquals("ap", r.word("\u0972प"))
        assertEquals(r.word("हँस"), r.word("ह\u0900स"))
    }

    @Test
    fun urduLettersAreLeftAsTheyAre() {
        val urdu = "\u06A9\u0644 \u0645\u0644\u062A\u06D2"
        assertEquals(urdu, r.romanise(urdu))
        assertEquals("$urdu kal", r.romanise("$urdu कल"))
    }

    @Test
    fun aWordTheRulesCannotReadStaysInDevanagari() {
        assertEquals("ॐ", r.word("ॐ"))
        assertEquals("Om ॐ shaanti", r.romanise("Om ॐ शांति"))
    }

    @Test
    fun anEmptyOrBlankTextStaysEmpty() {
        assertEquals("", r.romanise(""))
        assertEquals("  ", r.romanise("  "))
        assertEquals(".", r.romanise("।"))
    }

    @Test
    fun theTableIsReadSkippingCommentsAndDamagedLines() {
        val text = "# comment\n\nकल\tkal\nbroken line\nहै\tHAI\nमीटिंग\tmeeting\n\tx\nक\t\n"
        val t = HinglishRomaniser.readTable(text.byteInputStream())
        assertEquals(mapOf("कल" to "kal", "मीटिंग" to "meeting"), t)
    }

    /** The table the keyboard ships: readable, every line a pair, and spellings that are not the rules' own. */
    @Test
    fun theShippedTableIsReadInFull() {
        val file = File("../app/src/main/assets/voice/hi-latn-voice.tsv")
        assertTrue(file.isFile, "${file.absolutePath} is missing")
        val pairs = file.readLines().count { it.isNotEmpty() && !it.startsWith("#") }
        val t = file.inputStream().use { HinglishRomaniser.readTable(it) }
        assertEquals(pairs, t.size)
        assertTrue(t.size > 7_000, "${t.size} words")
        assertEquals("phone", t["फोन"])
        assertEquals("accha", t["अच्छा"])
        val sameAsRules = t.count { (deva, latin) -> DevanagariRules.best(deva) == latin }
        assertEquals(0, sameAsRules)
    }
}
