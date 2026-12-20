package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.HabitsKeyboard
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Also das/dass, a/à and the like" (under "Fix it's/its-like pairs by the sentence") off is Kaon 0.1.33 on German and French
 * keyboards: the text, the bar (with the word a space puts in marked) and what is learned, after every step of typed and
 * swiped words of the German and French pairs (das/dass, den/denn, wen/wenn, seid/seit, wieder/wider; a/à, son/sont, on/ont,
 * et/est, ce/se, la/là, quelle/qu'elle, peu/peut, ma/m'a, ta/t'a) after the words that ask for one of them, compared with the
 * outputs the code of tag v0.1.33 gave for the same steps (`pairs_de_fr_off_0133.txt`, recorded by running this test on that
 * code with KAON_PAIRS_DE_FR_GOLDEN_RECORD set to the file to write, and the line marked "not in 0.1.33" taken out). The
 * English switches are on, as by default: they never acted on these keyboards.
 */
class PairsDeFrOffGoldenTest {

    /** A step: "T:" types a script ([HabitsKeyboard.type]: "<" backspace), "S:" swipes, with the decoder's words, best first. */
    private class Case(val name: String, val enabled: List<String>, val mix: Boolean, val steps: List<String>)

    private fun cases(): List<Case> {
        val out = ArrayList<Case>()
        val de = listOf(
            "", "ich ", "für ", "in ", "schon ", "immer ", "selbst ", "gegen ", "ihr ", "Hallo, ", "das ist ", "und ", "es ist ",
            "mit ", "seit ", "Kommst du mit ",
        )
        val deActs = listOf(
            "T:das ", "T:dass ", "T:den ", "T:denn ", "T:wen ", "T:wenn ", "T:seid ", "T:seit ", "T:wieder ", "T:wider ", "T:dsa ",
            "T:wiedr ", "T:das", "T:das <", "T:Das ", "S:das,dass,was", "S:dass,das,dazu", "S:denn,den,dem", "S:den,denn,dem",
            "S:wenn,wen,wem", "S:wen,wenn,wem", "S:seid,seit,sei", "S:wider,wieder,weder",
        )
        for (b in de) for (a in deActs) out += Case("de|$b|$a", listOf("de_qwertz"), false, (if (b.isEmpty()) emptyList() else listOf("T:$b")) + a)
        val fr = listOf(
            "", "il ", "on ", "y ", "quant ", "dans ", "ils ", "si ", "de ", "un ", "parce ", "qu'il ", "dit-il ", "Bonjour, ",
            "et ", "ne ", "elle ", "qui ", "à ",
        )
        val frActs = listOf(
            "T:a ", "T:à ", "T:A ", "T:son ", "T:sont ", "T:on ", "T:ont ", "T:et ", "T:est ", "T:ce ", "T:se ", "T:la ", "T:là ",
            "T:quelle ", "T:qu'elle ", "T:peu ", "T:peut ", "T:ma ", "T:m'a ", "T:ta ", "T:t'a ", "T:snt ", "T:peu", "T:son <",
            "S:la,là,le", "S:là,la,le", "S:ma,m'a,me", "S:m'a,ma,me", "S:quelle,qu'elle,quelles", "S:qu'elle,quelle,quelles",
            "S:ta,t'a,te", "S:son,sont,soit", "S:sont,son,font", "S:peu,peut,peur",
        )
        for (b in fr) for (a in frActs) out += Case("fr|$b|$a", listOf("fr_azerty"), false, (if (b.isEmpty()) emptyList() else listOf("T:$b")) + a)
        // sentences
        for (s in listOf(
            listOf("T:Ich habe schon ", "T:seid ", "T:gestern ", "S:wider,wieder,weder", "T:Hunger. "),
            listOf("T:Das ist für ", "S:dass,das,dazu", "T:Kind "),
            listOf("T:il ", "T:à ", "T:dit que ", "T:ils ", "T:son ", "T:partis. "),
            listOf("T:Je pense que ", "S:quelle,qu'elle,quelles", "T:vient "),
            listOf("T:si ", "T:ont ", "T:veut. "),
            listOf("T:il ", "S:ma,m'a,me", "T:dit "),
        )) {
            val lang = if (s.first().startsWith("T:I") || s.first().startsWith("T:D")) "de_qwertz" else "fr_azerty"
            out += Case("sentence|${s.joinToString("/")}", listOf(lang), false, s)
        }
        // several languages at once
        for (b in listOf("für ", "schon ", "")) for (a in listOf("T:dass ", "T:seid ", "S:dass,das,dazu", "T:were ")) {
            out += Case("mix|de|$b|$a", listOf("de_qwertz", "en_qwerty"), true, (if (b.isEmpty()) emptyList() else listOf("T:$b")) + a)
        }
        for (b in listOf("il ", "ils ", "")) for (a in listOf("T:à ", "T:son ", "S:la,là,le", "T:were ")) {
            out += Case("mix|fr|$b|$a", listOf("fr_azerty", "en_qwerty"), true, (if (b.isEmpty()) emptyList() else listOf("T:$b")) + a)
        }
        return out
    }

    private fun run(c: Case, deFr: Boolean = false): List<String> {
        val k = HabitsKeyboard(store = PredictionTestSupport.store(), language = c.enabled.first())
        k.logic.enabledLanguages = c.enabled
        k.logic.config.mixLanguages = c.mix
        k.logic.config.fixApostrophes = true
        k.logic.config.fixApostrophesSwipe = true
        k.logic.config.twinsBySentence = true
        k.logic.config.pairsBySentence = true
        k.logic.config.lightGrammar = true
        k.logic.config.pairsDeFr = deFr // not in 0.1.33
        k.field()
        val lines = ArrayList<String>()
        for (step in c.steps) {
            if (step.startsWith("S:")) k.logic.onSwipeWords(step.substring(2).split(',')) else k.type(step.removePrefix("T:"))
            val bar = k.bar.joinToString(" ") { (if (it.autoCorrect) "*" else "") + it.text }
            lines += "${c.name} || $step || ${k.text.replace("\n", "\\n")} || $bar"
        }
        val d = k.store.dictionary(c.enabled.first().substringBefore('_'))
        lines += "${c.name} || learned || ${d.wordCount} ${d.bigramTotal} ${d.learnedWords()}"
        return lines
    }

    @Test
    fun offGivesWhat0133Gave() {
        val got = cases().flatMap { run(it) }
        val record = System.getenv("KAON_PAIRS_DE_FR_GOLDEN_RECORD")
        if (!record.isNullOrBlank()) {
            File(record).writeText(got.joinToString("\n", postfix = "\n"))
            return
        }
        val want = File("src/test/resources/context/pairs_de_fr_off_0133.txt").readLines().filter { it.isNotEmpty() }
        assertEquals(want.size, got.size, "steps")
        for (i in want.indices) assertEquals(want[i], got[i], "step ${i + 1}")
    }

    /** The recorded outputs of each case (its steps and the learned line), in the order of [cases]. */
    private fun recorded(): List<List<String>> {
        val want = File("src/test/resources/context/pairs_de_fr_off_0133.txt").readLines().filter { it.isNotEmpty() }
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

    @Test
    fun onLeavesEveryCaseWithoutAPairWordAs0133() {
        val pairWords = (io.github.namanwtf.kaon.prediction.ContextPairs.pairsFor("de") + io.github.namanwtf.kaon.prediction.ContextPairs.pairsFor("fr"))
            .flatMap { listOf(it.first, it.second) }.toSet() + setOf("dsa", "wiedr", "snt")
        val want = recorded()
        var compared = 0
        for ((i, c) in cases().withIndex()) {
            if (words(c).any { it in pairWords }) continue
            assertEquals(want[i], run(c, deFr = true), c.name)
            compared++
        }
        assertTrue(compared >= 4, "$compared cases")
    }
}
