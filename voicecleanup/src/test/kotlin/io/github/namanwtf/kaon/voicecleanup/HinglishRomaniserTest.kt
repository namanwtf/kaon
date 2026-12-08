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
