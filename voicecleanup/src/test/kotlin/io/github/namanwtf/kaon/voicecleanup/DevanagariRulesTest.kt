package io.github.namanwtf.kaon.voicecleanup

import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Kotlin port of the dictionary's spelling rules gives what the Python rules give (tools/dicts/hinglish_rules.py). */
class DevanagariRulesTest {

    /**
     * Every word of the Hinglish dictionary's Hindi list (23,814, the 7,545 words of the voice table among them) with the
     * Python rules' first choice; an empty spelling is a word the rules cannot read.
     */
    @Test
    fun thePortSpellsEveryWordOfTheListAsThePythonRulesDo() {
        val stream = javaClass.getResourceAsStream("/hinglish/rules_top1.tsv.gz") ?: error("rules_top1.tsv.gz is missing")
        val pairs = GZIPInputStream(stream).bufferedReader(Charsets.UTF_8).readLines().filter { it.isNotBlank() }.map {
            val (deva, latin) = it.split('\t')
            deva to latin
        }
        assertTrue(pairs.size > 23_000, "the fixture has ${pairs.size} words")
        val wrong = pairs.filter { (deva, latin) -> DevanagariRules.best(deva) != latin.ifEmpty { null } }
        assertEquals(emptyList(), wrong.take(20).map { (d, l) -> "$d: python $l, kotlin ${DevanagariRules.best(d)}" }, "${wrong.size} of ${pairs.size} differ")
    }

    @Test
    fun theRulesOfTheDictionary() {
        val cases = mapOf(
            "कमल" to "kamal", "करना" to "karna", "लड़की" to "ladki", "समझना" to "samajhna", // the unspoken inherent vowel
            "बात" to "baat", "काम" to "kaam", "क्या" to "kya", "था" to "tha", "भी" to "bhi", // long vowels
            "हैं" to "hain", "नहीं" to "nahi", "लोगों" to "logon", "कहाँ" to "kahan", // nasal endings
            "लिये" to "liye", "गये" to "gaye", "पहले" to "pahle", "सत्य" to "satya",
        )
        for ((deva, latin) in cases) assertEquals(latin, DevanagariRules.best(deva), deva)
    }

    @Test
    fun aWordWithACharacterTheRulesDoNotCoverHasNoSpelling() {
        assertNull(DevanagariRules.best("ॐ"))
        assertNull(DevanagariRules.best("कab"))
        assertNull(DevanagariRules.best(""))
        assertNull(DevanagariRules.best("ाक")) // a vowel sign with no consonant before it
    }
}
