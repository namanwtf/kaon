package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.HabitsKeyboard
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * "Pick its or it's by the sentence" off is Kaon 0.1.28: the text, the bar (with the word a space puts in marked) and what is
 * learned, after every step of typed and swiped sentences around "its" and "it's", compared with the outputs the code of tag
 * v0.1.28 gave for the same steps (`its_off_0128.txt`, recorded by running this test on that code with
 * KAON_ITS_GOLDEN_RECORD set to the file to write, and the line that turns the switch off taken out: 0.1.28 has no switch).
 */
class ItsOffGoldenTest {

    /** A step: "T:" types a script ([HabitsKeyboard.type]: "<" backspace), "S:" swipes, with the decoder's words, best first. */
    private class Case(val name: String, val enabled: List<String>, val mix: Boolean, val careful: Boolean, val steps: List<String>)

    private fun cases(): List<Case> {
        val out = ArrayList<Case>()
        val before = listOf(
            "", "most of ", "the town changed ", "known for ", "proud of ", "in ", "come on ", "Come on, ", "hold on ",
            "it's over ", "The film I went to, ", "no ", "No ", "I think ", "where ", "and ", "Hi. ", "the dog wagged ",
            "opened ", "with ", "to ",
        )
        val acts = listOf(
            "T:its ", "T:its", "T:itz ", "T:itz", "T:itz <", "T:it's ", "T:it' ", "T:Its ", "T:ITS ", "T:ots ", "T:its <",
            "S:it's,its,is", "S:It's,Its,Is", "S:its,it's,is",
        )
        for (careful in listOf(false, true)) {
            for (b in before) {
                for (a in acts) {
                    out += Case("careful=$careful|$b|$a", listOf("en_qwerty"), false, careful, (if (b.isEmpty()) emptyList() else listOf("T:$b")) + a)
                }
            }
        }
        // sentences, and other swiped words
        for (s in listOf(
            listOf("T:The dog changed ", "S:it's,its,is", "T:tail. ", "S:It's,Its,Is", "T:fine "),
            listOf("T:most of ", "T:itz ", "T:are fine "),
            listOf("T:of ", "S:the,they,then"),
            listOf("T:we ", "S:were,we're,wee"),
            listOf("T:so ", "S:im,I'm,in"),
            listOf("T:I ", "S:dont,don't,done"),
        )) {
            out += Case("sentence|${s.joinToString("/")}", listOf("en_qwerty"), false, false, s)
        }
        // several languages at once
        for (b in listOf("most of ", "the town changed ", "come on ", "")) {
            for (a in listOf("T:its ", "T:itz ", "S:it's,its,is")) {
                out += Case("mix|$b|$a", listOf("en_qwerty", "hi_latn_qwerty"), true, false, (if (b.isEmpty()) emptyList() else listOf("T:$b")) + a)
            }
        }
        return out
    }

    private fun run(c: Case): List<String> {
        val k = HabitsKeyboard(store = PredictionTestSupport.store(), careful = c.careful, language = c.enabled.first())
        k.logic.enabledLanguages = c.enabled
        k.logic.config.mixLanguages = c.mix
        k.logic.config.fixApostrophes = true
        k.logic.config.fixApostrophesSwipe = true
        k.logic.config.twinsBySentence = false
        k.field()
        val lines = ArrayList<String>()
        for (step in c.steps) {
            if (step.startsWith("T:")) k.type(step.substring(2)) else k.logic.onSwipeWords(step.substring(2).split(','))
            val bar = k.bar.joinToString(" ") { (if (it.autoCorrect) "*" else "") + it.text }
            lines += "${c.name} || $step || ${k.text.replace("\n", "\\n")} || $bar"
        }
        val d = k.store.dictionary("en")
        lines += "${c.name} || learned || ${d.wordCount} ${d.bigramTotal} ${d.learnedWords()}"
        return lines
    }

    @Test
    fun offGivesWhat0128Gave() {
        val got = cases().flatMap { run(it) }
        val record = System.getenv("KAON_ITS_GOLDEN_RECORD")
        if (!record.isNullOrBlank()) {
            File(record).writeText(got.joinToString("\n", postfix = "\n"))
            return
        }
        val want = File("src/test/resources/its/its_off_0128.txt").readLines().filter { it.isNotEmpty() }
        assertEquals(want.size, got.size, "steps")
        for (i in want.indices) assertEquals(want[i], got[i], "step ${i + 1}")
    }
}
