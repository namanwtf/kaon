package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.HabitsKeyboard
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Let the next word fix a swiped pair" off is Kaon 0.1.33: the text and the bar (with the word a space puts in marked) after
 * every step of sentences where a swiped pair word (ill/I'll, hell/he'll, shell/she'll, well/we'll, id/I'd, were/we're,
 * lose/loose, then/than) is followed by a typed or swiped word, and what is learned at the end (the steps taken again in a new
 * field and the field ended, so that what counts once seen twice shows), compared with what the code of v0.1.33 (53c13f20)
 * gave for the same steps (`word_after_off_0133.txt`, recorded on a checkout of that commit with only this harness copied in:
 * `cases`, `run` without the line that sets the switch, which 0.1.33 does not have, and `learned`, writing to the file named
 * by KAON_WORD_AFTER_GOLDEN_RECORD).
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
            // right contractions before a verb (ending in -ing or -ed or not) stay
            listOf("T:I think ", "S:ill,I'll,i'll", "T:bring snacks "),
            listOf("T:I think ", "S:ill,I'll,i'll", "T:swing by "),
            listOf("T:I think ", "S:ill,I'll,i'll", "T:string it "),
            listOf("T:I think ", "S:ill,I'll,i'll", "T:embed it "),
            listOf("T:I think ", "S:ill,I'll,i'll", "S:bring,being,brings", "T:snacks "),
            listOf("T:I guess ", "S:id,I'd,is", "T:bring it "),
            listOf("T:maybe ", "S:shell,she'll,shall", "T:bring it "),
            listOf("T:I hope ", "S:well,we'll,wel", "T:bring it "),
            listOf("T:I think ", "S:hell,he'll,help", "T:string it "),
            listOf("T:I hope ", "S:well,we'll,wel", "T:need it "),
            listOf("T:I think ", "S:ill,I'll,i'll", "T:number them "),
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
        fun step(step: String) {
            if (step.startsWith("S:")) k.logic.onSwipeWords(step.substring(2).split(',')) else k.type(step.removePrefix("T:"))
        }
        for (st in c.steps) {
            step(st)
            val bar = k.bar.joinToString(" ") { (if (it.autoCorrect) "*" else "") + it.text }
            lines += "${c.name} || $st || ${k.text.replace("\n", "\\n")} || $bar"
        }
        // what was learned, made visible: a dictionary word and a word pair count only once seen twice, so the field ends, the
        // same steps are taken once more in a new field, and the field ends again before the learned data is read
        k.field()
        for (st in c.steps) step(st)
        k.field()
        lines += "${c.name} || learned || ${learned(k, c)}"
        return lines
    }

    /** The learned data of every language of [c]: counts, learned words, and the learned followers of each word of its steps. */
    private fun learned(k: HabitsKeyboard, c: Case): String {
        val words = c.steps.flatMap { it.drop(2).split(Regex("[^\\p{L}'’]+")) }.map { it.lowercase() }.filter { it.isNotEmpty() }.distinct().sorted()
        return c.enabled.map { io.github.namanwtf.kaon.ime.KdicDictionaries.languageOf(it) }.distinct().joinToString(" | ") { lang ->
            val d = k.store.dictionary(lang)
            val followers = words.mapNotNull { w ->
                d.followersOf(w, 8).takeIf { it.isNotEmpty() }?.joinToString(",", "$w>") { (f, x) -> "$f:" + "%.3f".format(java.util.Locale.ROOT, x) }
            }
            "$lang ${d.wordCount} ${d.bigramTotal} ${d.learnedWords()} ${d.revertedPairs()} $followers"
        }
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
        // a word's ending is no reason (only words on fixed lists are): "scripting" leaves "she'll" as the rule made it
        assertEquals("maybe she'll scripting is fun ", last("T:maybe ", "S:shell,she'll,shall", "T:scripting is fun "))
        // right contractions stay
        assertEquals("I think I'll call you ", last("T:I think ", "S:ill,I'll,i'll", "S:call,cell,all", "T:you "))
        assertEquals("maybe she'll be fine ", last("T:maybe ", "S:shell,she'll,shall", "T:be fine "))
        assertEquals("it was a loose-fitting ", last("T:it was a ", "S:lose,loose,love", "T:-fitting "))
        // a word the user chose stays: swapped on the strip, or typed again after a backspace
        assertEquals("I think I'll of ", last("T:I think ", "S:ill,I'll,i'll", "{1}", "{0}", "T:of "))
        assertEquals("I think ill of ", last("T:I think ", "S:ill,I'll,i'll", "<", "T:ill of "))
    }

    private fun keyboard(on: Boolean = true, initial: String = ""): HabitsKeyboard {
        val k = HabitsKeyboard(store = PredictionTestSupport.store())
        k.logic.config.fixApostrophes = true
        k.logic.config.fixApostrophesSwipe = true
        k.logic.config.twinsBySentence = true
        k.logic.config.pairsBySentence = true
        k.logic.config.lightGrammar = true
        k.logic.config.pairsWordAfter = on
        k.field(initial = initial)
        return k
    }

    private fun HabitsKeyboard.swiped(words: String): HabitsKeyboard = also { it.logic.onSwipeWords(words.split(',')) }

    @Test
    fun rightContractionsBeforeAVerbStayAsTyped() {
        val cases = listOf(
            Triple("I think ", "ill,I'll,i'll", listOf("bring snacks ", "swing by ", "string it ", "embed it ", "bring ", "need it ", "number them ", "script it ")),
            Triple("I guess ", "id,I'd,is", listOf("bring it ", "need it ")),
            Triple("maybe ", "shell,she'll,shall", listOf("bring it ", "string it ", "scripting ")),
            Triple("I hope ", "well,we'll,wel", listOf("bring it ", "embed it ")),
            Triple("I think ", "hell,he'll,help", listOf("string it ", "bring it ", "no longer works ", "no doubt agree ")),
            // a "be" contraction takes "of", "and", "or"
            Triple("I hope ", "were,we're,wee", listOf("of help ")),
            Triple("I think ", "were,we're,wee", listOf("of the same mind ")),
            Triple("glad ", "were,we're,wee", listOf("of use ")),
        )
        var contractions = 0
        for ((before, swipe, nexts) in cases) for (next in nexts) {
            val k = keyboard().type(before).swiped(swipe)
            val after = k.text
            if ('\'' in after) contractions++
            assertEquals(after + next, k.type(next).text, "$before[$swipe] $next")
            // and swiped
            val s = keyboard().type(before).swiped(swipe)
            val word = next.trim().split(' ').first()
            assertEquals(after + "$word ", s.swiped("$word,${word}s,${word}er").text, "$before[$swipe] swiped $word")
        }
        assertTrue(contractions >= 10, "the pairs rule made the contractions these sentences are about: $contractions")
    }

    @Test
    fun theWordAfterJudgesOnlyTheSwipedWordWhereItWasPut() {
        // the cursor moved to the same contraction elsewhere: neither is touched
        val k = keyboard(initial = "so I'll \nI think ")
        k.swiped("ill,I'll,i'll")
        assertEquals("so I'll \nI think I'll ", k.text)
        k.editor.userMovesCursor(8)
        k.logic.onSelectionUpdate(8, 8, -1, -1)
        k.type("of ")
        assertEquals("so I'll of \nI think I'll ", k.text)
        // away and back to the swiped word: no longer judged either
        val back = keyboard().type("don't think ").swiped("ill,I'll,i'll")
        val end = back.text.length
        back.editor.userMovesCursor(3)
        back.logic.onSelectionUpdate(3, 3, -1, -1)
        back.editor.userMovesCursor(end)
        back.logic.onSelectionUpdate(end, end, -1, -1)
        assertEquals("don't think I'll of ", back.type("of ").text)
        // a paste, an emoji or a new line in between: not the word after
        val paste = keyboard().type("don't think ").swiped("ill,I'll,i'll")
        paste.logic.pasteText("")
        paste.logic.pasteText("x")
        paste.type("<of ")
        assertEquals("don't think I'll of ", paste.text)
        val emoji = keyboard().type("don't think ").swiped("ill,I'll,i'll")
        emoji.logic.insertEmoji("🙂")
        emoji.type("<of ")
        assertTrue(emoji.text.contains("I'll"), emoji.text)
        // another language in between
        val lang = keyboard().type("don't think ").swiped("ill,I'll,i'll")
        lang.logic.languageId = "de_qwertz"
        lang.logic.languageId = "en_qwerty"
        assertEquals("don't think I'll of ", lang.type("of ").text)
    }

    @Test
    fun backspaceRightAfterAWordPutBackRestoresTheContraction() {
        val k = keyboard().type("don't think ").swiped("ill,I'll,i'll").type("of ")
        assertEquals("don't think ill of ", k.text)
        assertEquals("don't think I'll of ", k.type("<").text)
        assertEquals("don't think I'll of", k.type("<").text, "only the first backspace")
        // swiped word after: the same
        // a swiped word after: the first backspace takes the swipe back as usual and puts the contraction back with it
        val s = keyboard().type("do you think ").swiped("hell,he'll,help").swiped("exists,exist,exits")
        assertEquals("do you think hell exists ", s.text)
        assertEquals("do you think he'll ", s.type("<").text)
        assertEquals("do you think he'll", s.type("<").text, "then one letter at a time, as after any word")
        // not once something else was typed
        val t = keyboard().type("don't think ").swiped("ill,I'll,i'll").type("of me ")
        assertEquals("don't think ill of me", t.type("<").text)
    }

    /** Once anything else is done after the word put back, backspace no longer restores the contraction. */
    @Test
    fun aRestoreWaitingDoesNotOutliveLaterEdits() {
        fun putBack() = keyboard().type("don't think ").swiped("ill,I'll,i'll").type("of ").also { assertEquals("don't think ill of ", it.text) }
        // the delete-word gesture, then backspace
        val gesture = putBack()
        gesture.type("^")
        val afterGesture = gesture.text
        assertEquals(afterGesture.dropLast(1), gesture.type("<").text, "plain backspace: $afterGesture")
        assertTrue("I'll" !in gesture.text, gesture.text)
        // the next word started (and backspaced while composing)
        val composing = putBack().type("me")
        assertEquals("don't think ill of m", composing.type("<").text)
        assertEquals("don't think ill of ", composing.type("<").text)
        assertEquals("don't think ill of", composing.type("<").text, "the restore is over once a new word started")
        // the word after deleted, the deletion taken back, then backspace
        val undo = putBack()
        undo.type("^")
        undo.logic.undoWordDeletion()
        val back = undo.text
        assertEquals(back.dropLast(1), undo.type("<").text, "after the undo: $back")
        assertTrue("I'll" !in undo.text, undo.text)
        // the word after deleted and typed again
        val again = putBack().type("^of ")
        assertEquals("don't think ill of ", again.text)
        assertEquals("don't think ill of", again.type("<").text)
    }

    /** Enter (or Send) ends the chance to restore, as it ends a fix's undo. */
    @Test
    fun enterEndsTheRestore() {
        val k = keyboard().type("don't think ").swiped("ill,I'll,i'll").type("of")
        k.logic.onEnter()
        assertTrue("I'll" !in k.type("<").text, k.text)
    }

    @Test
    fun learningFollowsTheWordAsItEndsUp() {
        fun followers(on: Boolean, script: (HabitsKeyboard) -> Unit): List<String> {
            val k = keyboard(on)
            repeat(2) { script(k); k.field() }
            return k.store.dictionary("en").followersOf("think").map { it.first.lowercase() }
        }
        val putBack: (HabitsKeyboard) -> Unit = { it.type("don't think ").swiped("ill,I'll,i'll").type("of me ") }
        assertTrue("i'll" in followers(false, putBack), "off: what 0.1.33 learned")
        assertFalse("i'll" in followers(true, putBack), "on: the contraction put back is not learned after \"think\"")
        val restored: (HabitsKeyboard) -> Unit = { it.type("don't think ").swiped("ill,I'll,i'll").type("of <me ") }
        assertTrue("i'll" in followers(true, restored), "restored by backspace: learned again")
        val kept: (HabitsKeyboard) -> Unit = { it.type("I think ").swiped("ill,I'll,i'll").type("bring it ") }
        assertTrue("i'll" in followers(true, kept), "a contraction kept is learned as before")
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
