package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.HabitsKeyboard
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Let the next word fix a swiped pair" off is Kaon 0.1.33: the text, the bar (with the word a space puts in marked) and what
 * is learned, after every step of sentences where a swiped pair word (ill/I'll, hell/he'll, shell/she'll, well/we'll, id/I'd,
 * were/we're, lose/loose, then/than) is followed by a typed or swiped word, compared with what the code of tag v0.1.33 gave
 * for the same steps (`word_after_off_0133.txt`, recorded by running this test on that code with KAON_WORD_AFTER_GOLDEN_RECORD
 * set to the file to write, and the line that turns the switch off taken out: 0.1.33 has no such switch).
 */
class WordAfterOffGoldenTest {

    /** A step: "T:" types a script ([HabitsKeyboard.type]: "<" backspace), "S:" swipes, with the decoder's words, best first. */
    private class Case(val name: String, val enabled: List<String>, val mix: Boolean, val careful: Boolean, val steps: List<String>)

    private fun cases(): List<Case> {
        val out = ArrayList<Case>()
        val before = listOf("", "I think ", "don't think ", "do you think ", "maybe ", "I hope ", "a ", "the ", "it was ", "to ", "you ", "if ")
        val swipes = listOf(
            "S:ill,I'll,i'll", "S:hell,he'll,help", "S:shell,she'll,shall", "S:well,we'll,wel", "S:id,I'd,is", "S:were,we're,wee",
            "S:lose,loose,love", "S:loose,lose,goose", "S:then,than,them",
        )
        val after = listOf(
            "T:of me ", "T:exists ", "T:is null ", "T:yeah ", "T:call you ", "T:be fine ", "T:-lose situation ", "-", "T:scripting ",
            "T:known ", "T:worth it ", "S:of,if,or", "S:exists,exist,exits", "S:lose,loose,love", "T:of", "<", "T:. ", "T:, of ",
        )
        for (b in before) for (s in swipes) for (a in after) {
            val steps = (if (b.isEmpty()) emptyList() else listOf("T:$b")) + s + (if (a == "-") listOf("T:-", "S:lose,loose,love", "T:situation ") else listOf(a))
            out += Case("plain|$b|$s|$a", listOf("en_qwerty"), false, false, steps)
        }
        for (b in listOf("I think ", "a ", "")) for (s in listOf("S:ill,I'll,i'll", "S:hell,he'll,help", "S:lose,loose,love")) {
            for (a in listOf("T:of me ", "T:exists ", "-", "S:of,if,or")) {
                val steps = (if (b.isEmpty()) emptyList() else listOf("T:$b")) + s + (if (a == "-") listOf("T:-", "S:lose,loose,love") else listOf(a))
                out += Case("careful|$b|$s|$a", listOf("en_qwerty"), false, true, steps)
                out += Case("mix|$b|$s|$a", listOf("en_qwerty", "hi_latn_qwerty"), true, false, steps)
            }
        }
        for (s in listOf(
            listOf("T:don't think ", "S:ill,I'll,i'll", "T:of me"),
            listOf("T:do you think ", "S:hell,he'll,help", "S:exists,exist,exits", "T:? "),
            listOf("T:it was a ", "S:lose,loose,love", "T:-", "S:lose,loose,love", "S:situation,situations,station"),
            listOf("T:I think ", "S:ill,I'll,i'll", "S:call,cell,all", "T:you "),
            listOf("T:I think ", "S:ill,I'll,i'll", "{1}", "T:of "),
            listOf("T:I think ", "S:ill,I'll,i'll", "<", "T:ill of "),
            listOf("T:maybe ", "S:shell,she'll,shall", "T:scripting is fun "),
        )) {
            out += Case("sentence|${s.joinToString("/")}", listOf("en_qwerty"), false, false, s)
        }
        return out
    }

    private fun run(c: Case, on: Boolean = false): List<String> {
        val k = HabitsKeyboard(store = PredictionTestSupport.store(), careful = c.careful, language = c.enabled.first())
        k.logic.enabledLanguages = c.enabled
        k.logic.config.mixLanguages = c.mix
        k.logic.config.fixApostrophes = true
        k.logic.config.fixApostrophesSwipe = true
        k.logic.config.twinsBySentence = true
        k.logic.config.pairsBySentence = true
        k.logic.config.lightGrammar = true
        k.logic.config.pairsWordAfter = on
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

    private fun recorded(): List<List<String>> {
        val want = File("src/test/resources/context/word_after_off_0133.txt").readLines().filter { it.isNotEmpty() }
        val out = ArrayList<List<String>>()
        var at = 0
        for (c in cases()) {
            out += want.subList(at, at + c.steps.size + 1)
            at += c.steps.size + 1
        }
        assertEquals(want.size, at, "steps")
        return out
    }

    private fun textOf(line: String) = line.split(" || ")[2]

    @Test
    fun theSettingIsOnByDefaultAndTheLogicStartsAsIn0133() {
        assertEquals("pairs_word_after", io.github.namanwtf.kaon.settings.KaonPrefs.Keys.PAIRS_WORD_AFTER)
        assertTrue(io.github.namanwtf.kaon.settings.KaonPrefs.Defaults.PAIRS_WORD_AFTER)
        assertFalse(io.github.namanwtf.kaon.ime.InputLogic.Config().pairsWordAfter)
    }

    @Test
    fun onTheKnownWrongSentencesComeOutRight() {
        fun last(vararg steps: String) = textOf(run(Case("x", listOf("en_qwerty"), false, false, steps.toList()), on = true).dropLast(1).last())
        assertEquals("don't think ill of me", last("T:don't think ", "S:ill,I'll,i'll", "T:of me"))
        assertEquals("do you think hell exists? ", last("T:do you think ", "S:hell,he'll,help", "S:exists,exist,exits", "T:? "))
        assertEquals("it was a lose-lose situation ", last("T:it was a ", "S:lose,loose,love", "T:-", "S:lose,loose,love", "S:situation,situations,station"))
        assertEquals("maybe shell scripting is fun ", last("T:maybe ", "S:shell,she'll,shall", "T:scripting is fun "))
        // right contractions stay
        assertEquals("I think I'll call you ", last("T:I think ", "S:ill,I'll,i'll", "S:call,cell,all", "T:you "))
        assertEquals("maybe she'll be fine ", last("T:maybe ", "S:shell,she'll,shall", "T:be fine "))
        assertEquals("it was a loose-fitting ", last("T:it was a ", "S:lose,loose,love", "T:-fitting "))
        // a word the user chose stays: swapped on the strip, or typed again after a backspace
        assertEquals("I think I'll of ", last("T:I think ", "S:ill,I'll,i'll", "{1}", "{0}", "T:of "))
        assertEquals("I think ill of ", last("T:I think ", "S:ill,I'll,i'll", "<", "T:ill of "))
    }

    @Test
    fun onChangesOnlyAPairWordTheWordAfterRulesOut() {
        val want = recorded()
        val swaps = io.github.namanwtf.kaon.prediction.ContextPairs.PAIRS.filter { it.swipe }
        var changed = 0
        for ((i, c) in cases().withIndex()) {
            val got = run(c, on = true)
            if (got == want[i]) continue
            changed++
            for (j in c.steps.indices) {
                val was = textOf(want[i][j])
                val now = textOf(got[j])
                if (was == now) continue
                val ok = swaps.any { p ->
                    listOf(p.first to p.second, p.second to p.first).any { (from, to) ->
                        val cap = from.replaceFirstChar { it.uppercaseChar() }
                        Regex("(?<![\\p{L}'])${Regex.escape(from)}(?=[ -])").replace(was, to) == now ||
                            (from.startsWith("i'") && was.replace(cap, to) == now)
                    }
                }
                assertTrue(ok, "${c.name} step ${j + 1}: '$was' became '$now'")
            }
        }
        assertTrue(changed in 20..2000, "$changed cases changed")
    }

    @Test
    fun offGivesWhat0133Gave() {
        val got = cases().flatMap { run(it) }
        val record = System.getenv("KAON_WORD_AFTER_GOLDEN_RECORD")
        if (!record.isNullOrBlank()) {
            File(record).writeText(got.joinToString("\n", postfix = "\n"))
            return
        }
        val want = File("src/test/resources/context/word_after_off_0133.txt").readLines().filter { it.isNotEmpty() }
        assertEquals(want.size, got.size, "steps")
        for (i in want.indices) assertEquals(want[i], got[i], "step ${i + 1}")
    }
}
