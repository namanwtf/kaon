package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.HabitsKeyboard
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Fix it's/its-like pairs by the sentence" and "Light grammar fixes" off are Kaon 0.1.30: the text, the bar (with the word
 * a space puts in marked) and what is learned, after every step of typed and swiped sentences around the pairs (were/we're,
 * well/we'll, ill/I'll, hell/he'll, shell/she'll, id/I'd, lose/loose, then/than, affect/effect) and the grammar mistakes
 * (alot, should of), compared with the outputs the code of tag v0.1.30 gave for the same steps (`pairs_off_0130.txt`,
 * recorded by running this test on that code with KAON_PAIRS_GOLDEN_RECORD set to the file to write, and the two lines that
 * turn the switches off taken out: 0.1.30 has no such switches).
 */
class PairsOffGoldenTest {

    /** A step: "T:" types a script ([HabitsKeyboard.type]: "<" backspace), "S:" swipes, with the decoder's words, best first. */
    private class Case(val name: String, val enabled: List<String>, val mix: Boolean, val careful: Boolean, val twins: Boolean, val steps: List<String>)

    private fun cases(): List<Case> {
        val out = ArrayList<Case>()
        val before = listOf(
            "", "we ", "I think ", "oh ", "the ", "she said ", "so ", "and ", "Hey, ", "I ", "it was ", "you ", "more ",
            "rather ", "will ", "to ", "you should ", "can ", "lol ", "Well, ", "what the ",
        )
        val acts = listOf(
            "T:were ", "T:well ", "T:ill ", "T:hell ", "T:shell ", "T:id ", "T:lose ", "T:loose ", "T:then ", "T:than ",
            "T:affect ", "T:effect ", "T:alot ", "T:Alot ", "T:of ", "T:were", "T:wel ", "T:thn ", "T:were <", "T:alot <",
            "S:were,we're,wee", "S:well,we'll,wel", "S:ill,I'll,i'll", "S:lose,loose,love", "S:loose,lose,goose",
            "S:id,I'd,is", "S:hell,he'll,help", "S:shell,she'll,shall", "S:then,than,them",
        )
        for (b in before) {
            for (a in acts) {
                out += Case("plain|$b|$a", listOf("en_qwerty"), false, false, true, (if (b.isEmpty()) emptyList() else listOf("T:$b")) + a)
            }
        }
        for (b in listOf("", "I think ", "you ", "rather ", "you should ")) {
            for (a in listOf("T:were ", "T:ill ", "T:lose ", "T:than ", "T:alot ", "T:of ", "S:were,we're,wee", "S:lose,loose,love")) {
                val steps = (if (b.isEmpty()) emptyList() else listOf("T:$b")) + a
                out += Case("careful|$b|$a", listOf("en_qwerty"), false, true, true, steps)
                out += Case("twinsOff|$b|$a", listOf("en_qwerty"), false, false, false, steps)
            }
        }
        // sentences
        for (s in listOf(
            listOf("T:I think ", "T:were ", "T:going to ", "S:lose,loose,love", "T:the game. "),
            listOf("T:you should of done it "),
            listOf("T:I would of ", "T:said so "),
            listOf("T:there are alot of people "),
            listOf("T:a lot of people "),
            listOf("T:alot ", "{0}", "T: more "),
            listOf("T:it is better ", "T:then ", "T:nothing "),
            listOf("T:it will ", "S:effect,affect,effects", "T:you "),
            listOf("T:Hey, ", "S:well,we'll,wel", "T:see "),
            listOf("T:the screw is ", "S:lose,loose,love"),
            listOf("T:I could of ", "<", "<", "T:f "),
        )) {
            out += Case("sentence|${s.joinToString("/")}", listOf("en_qwerty"), false, false, true, s)
        }
        // several languages at once
        for (b in listOf("I think ", "rather ", "you should ", "")) {
            for (a in listOf("T:were ", "T:than ", "T:alot ", "T:of ", "S:lose,loose,love")) {
                out += Case("mix|$b|$a", listOf("en_qwerty", "hi_latn_qwerty"), true, false, true, (if (b.isEmpty()) emptyList() else listOf("T:$b")) + a)
            }
        }
        return out
    }

    private fun run(c: Case, pairs: Boolean = false, grammar: Boolean = false): List<String> {
        val k = HabitsKeyboard(store = PredictionTestSupport.store(), careful = c.careful, language = c.enabled.first())
        k.logic.enabledLanguages = c.enabled
        k.logic.config.mixLanguages = c.mix
        k.logic.config.fixApostrophes = true
        k.logic.config.fixApostrophesSwipe = true
        k.logic.config.twinsBySentence = c.twins
        k.logic.config.pairsBySentence = pairs
        k.logic.config.lightGrammar = grammar
        k.field()
        val lines = ArrayList<String>()
        for (step in c.steps) {
            if (step.startsWith("S:")) k.logic.onSwipeWords(step.substring(2).split(',')) else k.type(step.removePrefix("T:"))
            val bar = k.bar.joinToString(" ") { (if (it.autoCorrect) "*" else "") + it.text }
            lines += "${c.name} || $step || ${k.text.replace("\n", "\\n")} || $bar"
        }
        val d = k.store.dictionary("en")
        lines += "${c.name} || learned || ${d.wordCount} ${d.bigramTotal} ${d.learnedWords()}"
        return lines
    }

    @Test
    fun offGivesWhat0130Gave() {
        val got = cases().flatMap { run(it) }
        val record = System.getenv("KAON_PAIRS_GOLDEN_RECORD")
        if (!record.isNullOrBlank()) {
            File(record).writeText(got.joinToString("\n", postfix = "\n"))
            return
        }
        val want = File("src/test/resources/context/pairs_off_0130.txt").readLines().filter { it.isNotEmpty() }
        assertEquals(want.size, got.size, "steps")
        for (i in want.indices) assertEquals(want[i], got[i], "step ${i + 1}")
    }

    /** The recorded outputs of each case (its steps and the learned line), in the order of [cases]. */
    private fun recorded(): List<List<String>> {
        val want = File("src/test/resources/context/pairs_off_0130.txt").readLines().filter { it.isNotEmpty() }
        val out = ArrayList<List<String>>()
        var at = 0
        for (c in cases()) {
            out += want.subList(at, at + c.steps.size + 1)
            at += c.steps.size + 1
        }
        assertEquals(want.size, at, "steps")
        return out
    }

    private val token = Regex("[\\p{L}][\\p{L}'’]*")

    /** The words of a case's steps, in small letters (a swipe's words too). */
    private fun words(c: Case): Set<String> = c.steps.flatMap { st -> token.findAll(st.removePrefix("T:").removePrefix("S:")).map { it.value.lowercase() }.toList() }.toSet()

    /** Words of the pairs, and the slips the bar corrects into one, as the cases type them. */
    private val pairWords: Set<String> =
        io.github.namanwtf.kaon.prediction.ContextPairs.PAIRS.flatMap { listOf(it.first, it.second) }.toSet() + setOf("thn", "wel")

    @Test
    fun grammarAloneOnLeavesEveryCaseWithoutAGrammarWordAs0130() {
        val want = recorded()
        var compared = 0
        for ((i, c) in cases().withIndex()) {
            val w = words(c)
            if ("alot" in w || "of" in w) continue
            assertEquals(want[i], run(c, pairs = false, grammar = true), c.name)
            compared++
        }
        assertTrue(compared > 500, "$compared cases")
    }

    @Test
    fun pairsAloneOnLeaveEveryCaseWithoutAPairWordAs0130() {
        val want = recorded()
        var compared = 0
        for ((i, c) in cases().withIndex()) {
            if (words(c).any { it in pairWords }) continue
            assertEquals(want[i], run(c, pairs = true, grammar = false), c.name)
            compared++
        }
        assertTrue(compared > 50, "$compared cases")
    }
}
