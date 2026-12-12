package io.github.namanwtf.kaon.spell

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The spell checker with "Fix it's/its-like pairs by the sentence" and "Light grammar fixes" off, or on an Android before 12
 * (where an app cannot show a grammar mistake), is the spell checker of Kaon 0.1.30: every answer for sentences full of the
 * pairs and the grammar mistakes is the one the code of tag v0.1.30 gave (`spell_off_0130.txt`, recorded by running this
 * test on that code with KAON_SPELL_GOLDEN_RECORD set to the file to write, and the lines marked "not in 0.1.30" taken out).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpellSentencesOffGoldenTest {

    private val texts = listOf(
        "I think were going to be late.", "Were going home now", "well see you tomorrow", "Hey, well see.", "I think ill go",
        "I feel ill today", "hell be here soon", "what the hell", "shell call you", "she found a shell", "I think id like that",
        "his id card", "Don't loose your keys", "my shoe is lose", "It is better then nothing", "and than we left",
        "It will effect everyone", "the affect was huge", "I ate a apple.", "We waited a hour", "an university", "a one-time thing",
        "I went to the the store", "I should of known", "You could of told me!", "i think so", "Then i left.", "There are alot of people",
        "your welcome", "Your the best", "their is a problem", "Their gonna win", "Me to!", "I love you to", "It's its own thing",
        "We're here, were you?", "Is this a FBI thing", "a hour ago, an hotel", "that that is fine", "had had enough",
        "Ths sentnce has typos and a apple", "", "   ", "https://example.com a apple",
        "Je pense que c'est une erreur", "I think were, well, going",
    )

    private fun resources(layouts: List<String>, on: Boolean, pairs: Boolean = on, grammar: Boolean = on) = SpellResources(
        keyboard = KdicDictionaries(PredictionTestSupport.source),
        learnedWord = { _, _ -> false },
        settings = { SpellResources.Settings(layouts, false, pairs = pairs, grammar = grammar) }, // not in 0.1.30
        // settings = { SpellResources.Settings(layouts, false) }, // 0.1.30
        layouts = SwipeTestSupport.repo,
    )

    private fun answers(checker: KaonSpellChecker, locale: String): List<String> {
        val out = ArrayList<String>()
        for ((i, t) in checker.checkSentences(texts, locale, 5).withIndex()) {
            out += "$locale || ${texts[i]} || " + t.joinToString(" ") { "${it.start}+${it.length}:${it.answer}" }
        }
        for (t in texts.filter { it.isNotBlank() }.take(12)) {
            out += "$locale || word ${t.substringBefore(' ')} || ${checker.checkWords(listOf(t.substringBefore(' ')), locale, 5, sequential = false).single()}"
        }
        return out
    }

    private fun all(make: (List<String>) -> KaonSpellChecker): List<String> {
        val out = ArrayList<String>()
        for (layouts in listOf(listOf("en_qwerty"), listOf("en_qwerty", "fr_azerty"))) {
            val checker = make(layouts)
            for (locale in listOf("en_US", "en_GB", "fr_FR")) out += answers(checker, locale).map { "${layouts.joinToString(",")} || $it" }
        }
        return out
    }

    @Test
    fun offGivesWhat0130Gave() {
        val record = System.getenv("KAON_SPELL_GOLDEN_RECORD")
        if (!record.isNullOrBlank()) {
            val got = all { KaonSpellChecker(resources(it, on = false), isPrivate = { false }) }
            File(record).writeText(got.joinToString("\n", postfix = "\n"))
            return
        }
        val want = File("src/test/resources/context/spell_off_0130.txt").readLines().filter { it.isNotEmpty() }
        // both settings off, on an Android that shows grammar mistakes
        val off = all { KaonSpellChecker(resources(it, on = false), isPrivate = { false }, grammarShown = true) } // not in 0.1.30
        // both on, on an Android before 12
        val old = all { KaonSpellChecker(resources(it, on = true), isPrivate = { false }, grammarShown = false) } // not in 0.1.30
        for ((name, got) in listOf("off" to off, "before Android 12" to old)) { // not in 0.1.30
            assertEquals(want.size, got.size, "$name: answers") // not in 0.1.30
            for (i in want.indices) assertEquals(want[i], got[i], "$name: answer ${i + 1}") // not in 0.1.30
        } // not in 0.1.30
    }

    private val placed = Regex("(\\d+)\\+(\\d+):(\\w+)\\[([^\\]]*)\\](!?)")

    /** Each switch on its own: every answer but its grammar marks is 0.1.30's (the words a mark covers aside). */
    @Test
    fun eachSwitchAloneChangesOnlyItsGrammarMarks() {
        val want = File("src/test/resources/context/spell_off_0130.txt").readLines().filter { it.isNotEmpty() }
        for ((pairs, grammar) in listOf(true to false, false to true)) {
            val got = all { KaonSpellChecker(resources(it, on = true, pairs = pairs, grammar = grammar), isPrivate = { false }, grammarShown = true) }
            assertEquals(want.size, got.size)
            var marks = 0
            for (i in want.indices) {
                if (want[i] == got[i]) continue
                val head = want[i].substringBeforeLast(" || ")
                assertEquals(head, got[i].substringBeforeLast(" || "), "answer ${i + 1}")
                val g = placed.findAll(got[i].substringAfterLast(" || ")).toList()
                val spans = g.filter { it.groupValues[3] == "GRAMMAR" }.map { val a = it.groupValues[1].toInt(); a until a + it.groupValues[2].toInt() }
                marks += spans.size
                fun outside(m: MatchResult): Boolean {
                    val a = m.groupValues[1].toInt()
                    return spans.none { a in it }
                }
                val kept = placed.findAll(want[i].substringAfterLast(" || ")).filter(::outside).map { it.value }.toList()
                val rest = g.filter { it.groupValues[3] != "GRAMMAR" }.map { it.value }
                assertEquals(kept, rest, "pairs=$pairs grammar=$grammar, answer ${i + 1}: ${got[i]}")
            }
            assertTrue(marks > 0, "pairs=$pairs grammar=$grammar marks something")
        }
    }
}
