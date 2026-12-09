package io.github.namanwtf.kaon.voicecleanup

import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * How well Devanagari transcripts come out in chat Hinglish (docs/VOICE.md, "Hinglish in Latin letters"). The sentences are
 * tools/voice/hinglish/heldout.tsv: Devanagari as speech recognition writes Hindi speech, and how the sentence is typed in
 * chat. Nothing was tuned on them. The measurement is against chat: the spelling written next to each sentence, one per
 * word. Two romanisers: the dictionary's rules alone, and the rules with the table the keyboard ships.
 *
 * "Same as the dictionary" (the words of the dictionary's Hindi list only) is not a measurement: the table holds the
 * dictionary's spelling of every word where it differs from the rules, so with the table it is 100 % by construction. It is
 * kept as a consistency check (the shipped table, its reader and the rules agree), and for the rules alone it says how many
 * words the table changes.
 */
class HinglishVoiceEvaluationTest {

    private val table: Map<String, String> = File(TABLE).inputStream().use { HinglishRomaniser.readTable(it) }
    private val rulesSpelled: Map<String, String> =
        GZIPInputStream(javaClass.getResourceAsStream("/hinglish/rules_top1.tsv.gz")!!).bufferedReader().readLines()
            .filter { it.isNotBlank() }.associate { it.split('\t').let { (d, l) -> d to l } }

    /** The dictionary's spelling of a word of its Hindi list, or null for a word that is not in it. */
    private fun dictionary(w: String): String? = table[w] ?: rulesSpelled[w]

    private class Score(val name: String) {
        var dictWords = 0
        var dictRight = 0
        var words = 0
        var chatRight = 0
        var sentences = 0
        var sentencesRight = 0
        val misses = ArrayList<String>()
        val dictMisses = ArrayList<String>()
        fun pct(a: Int, b: Int) = if (b == 0) "-" else "%.1f %%".format(100.0 * a / b)
        override fun toString() =
            "$name: chat ${pct(chatRight, words)} of $words words, sentences ${pct(sentencesRight, sentences)} of $sentences " +
                "(same as the dictionary: ${pct(dictRight, dictWords)} of $dictWords words)"
    }

    private fun sentences(file: String): List<Pair<List<String>, List<String>>> =
        File(file).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
            val (deva, chat) = line.split('\t')
            words(deva) to words(chat)
        }

    private fun words(s: String) = s.split(' ').map { w -> w.trim { !it.isLetter() && !HinglishRomaniser.isWordChar(it) }.lowercase() }.filter { it.isNotEmpty() }

    private fun score(file: String, name: String, spell: (String) -> String): Score {
        val sc = Score(name)
        for ((deva, chat) in sentences(file)) {
            assertEquals(deva.size, chat.size, "one chat word per word: $deva / $chat")
            var all = true
            for ((w, c) in deva.zip(chat)) {
                val out = spell(w)
                sc.words++
                if (out == c) sc.chatRight++ else {
                    all = false
                    sc.misses += "$w -> $out (chat $c)"
                }
                val d = dictionary(w)
                if (d != null) {
                    sc.dictWords++
                    if (out == d) sc.dictRight++ else sc.dictMisses += "$w -> $out (dictionary $d)"
                }
            }
            sc.sentences++
            if (all) sc.sentencesRight++
        }
        return sc
    }

    @Test
    fun heldOutSentences() {
        val withTable = HinglishRomaniser(table)
        val rules = score(HELD_OUT, "rules alone") { DevanagariRules.best(it) ?: it }
        val both = score(HELD_OUT, "rules and table") { withTable.word(it) }
        val inList = sentences(HELD_OUT).sumOf { (d, _) -> d.count { dictionary(it) != null } }
        val all = sentences(HELD_OUT).sumOf { it.first.size }
        println("HINGLISH held-out: $all words, $inList in the dictionary's Hindi list")
        println("HINGLISH $rules")
        println("HINGLISH $both")
        println("HINGLISH misses (rules and table): ${both.misses.joinToString("; ")}")
        // consistency, not a measurement: with the table every word of the list comes out as the dictionary spells it
        assertEquals(emptyList(), both.dictMisses, "the shipped table and the rules disagree with the dictionary")
        assertTrue(both.chatRight > rules.chatRight, "the table helps: $both / $rules")
        assertTrue(both.chatRight * 100 >= both.words * 75, "$both")
    }

    @Test
    fun developmentSentences() {
        val withTable = HinglishRomaniser(table)
        val both = score(DEV, "rules and table") { withTable.word(it) }
        println("HINGLISH dev: $both")
        println("HINGLISH dev misses: ${both.misses.joinToString("; ")}")
        assertEquals(emptyList(), both.dictMisses, "consistency: the shipped table and the rules disagree with the dictionary")
    }

    private companion object {
        const val TABLE = "../app/src/main/assets/voice/hi-latn-voice.tsv"
        const val HELD_OUT = "../tools/voice/hinglish/heldout.tsv"
        const val DEV = "../tools/voice/hinglish/dev.tsv"
    }
}
