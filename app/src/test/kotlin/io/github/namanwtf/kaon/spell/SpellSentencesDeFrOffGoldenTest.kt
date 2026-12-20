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
 * The spell checker with "Also das/dass, a/à and the like" off (the pairs by the sentence and the light grammar on, as by default)
 * is the spell checker of Kaon 0.1.33 for German and French text: every answer for sentences full of the German and French
 * pairs is the one the code of tag v0.1.33 gave (`spell_de_fr_off_0133.txt`, recorded by running this test on that code with
 * KAON_SPELL_DE_FR_GOLDEN_RECORD set to the file to write, and the lines marked "not in 0.1.33" taken out).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpellSentencesDeFrOffGoldenTest {

    private val texts = listOf(
        "Ich habe es für dass Kind gekauft.", "Wir haben schon seid Montag Ferien.", "Das war immer wider so.",
        "Er kommt für denn Abend.", "Ich frage selbst wen er lügt.", "Ihr seid toll.", "Ich glaube, dass es klappt.",
        "Für wen ist das?", "Was ist denn los?", "Das ist seit gestern so.", "Hallo, das ist dass Haus von ihr.",
        "Il à dit non.", "Ils son partis.", "Elle aime son chien.", "Quant a moi, je reste.", "Si ont veut, on peut.",
        "Ils on mangé.", "Il et grand.", "Il ce lave.", "Dans se cas, non.", "Je vais à là gare.", "Parce quelle est partie.",
        "De qu'elle couleur ?", "Il peu venir.", "Un peut de sel.", "Il ma dit oui.", "Pour m'a mère.", "Dit-il à sa sœur.",
        "telle quelle", "à un moment ou à un autre", "Ce son est beau.", "", "   ", "I think were going", "Ich habe es fur dass Kind.",
    )

    private fun resources(layouts: List<String>, deFr: Boolean) = SpellResources(
        keyboard = KdicDictionaries(PredictionTestSupport.source),
        learnedWord = { _, _ -> false },
        settings = { SpellResources.Settings(layouts, false, pairs = true, grammar = true, deFr = deFr) }, // not in 0.1.33
        // settings = { SpellResources.Settings(layouts, false, pairs = true, grammar = true) }, // 0.1.33
        layouts = SwipeTestSupport.repo,
    )

    private fun answers(checker: KaonSpellChecker, locale: String): List<String> {
        val out = ArrayList<String>()
        for ((i, t) in checker.checkSentences(texts, locale, 5).withIndex()) {
            out += "$locale || ${texts[i]} || " + t.joinToString(" ") { "${it.start}+${it.length}:${it.answer}" }
        }
        return out
    }

    private fun all(make: (List<String>) -> KaonSpellChecker): List<String> {
        val out = ArrayList<String>()
        for (layouts in listOf(listOf("de_qwertz"), listOf("fr_azerty"), listOf("de_qwertz", "fr_azerty", "en_qwerty"))) {
            val checker = make(layouts)
            for (locale in listOf("de_DE", "fr_FR", "en_US")) out += answers(checker, locale).map { "${layouts.joinToString(",")} || $it" }
        }
        return out
    }

    @Test
    fun offGivesWhat0133Gave() {
        val record = System.getenv("KAON_SPELL_DE_FR_GOLDEN_RECORD")
        val got = all { KaonSpellChecker(resources(it, deFr = false), isPrivate = { false }, grammarShown = true) }
        if (!record.isNullOrBlank()) {
            File(record).writeText(got.joinToString("\n", postfix = "\n"))
            return
        }
        val want = File("src/test/resources/context/spell_de_fr_off_0133.txt").readLines().filter { it.isNotEmpty() }
        assertEquals(want.size, got.size, "answers")
        for (i in want.indices) assertEquals(want[i], got[i], "answer ${i + 1}")
    }

    /** Right sentences that review found marked: on, their answers are the answers with the switch off, with no grammar mark. */
    @Test
    fun rightSentencesFoundInReviewAreNotMarked() {
        val right = listOf(
            "Nur seid vorsichtig.", "Schon seid ihr wieder da.", "Erst seid ihr dran.", "Das ist für wenn du Zeit hast.",
            "Frag dich selbst wen du fragst.", "La face a changé.",
        )
        fun text(c: KaonSpellChecker, locale: String) = c.checkSentences(right, locale, 5).map { t -> t.joinToString(" ") { "${it.start}+${it.length}:${it.answer}" } }
        for (layouts in listOf(listOf("de_qwertz"), listOf("fr_azerty"))) {
            val on = KaonSpellChecker(resources(layouts, deFr = true), isPrivate = { false }, grammarShown = true)
            val off = KaonSpellChecker(resources(layouts, deFr = false), isPrivate = { false }, grammarShown = true)
            for (locale in listOf("de_DE", "fr_FR")) {
                val got = text(on, locale)
                assertEquals(text(off, locale), got, "$layouts $locale")
                assertTrue(got.none { "GRAMMAR" in it }, "$layouts $locale: $got")
            }
        }
    }

    /** A word with an apostrophe is offered with the curly one in text written with it. */
    @Test
    fun theCurlyApostropheIsOfferedInTextWrittenWithIt() {
        val checker = KaonSpellChecker(resources(listOf("fr_azerty"), deFr = true), isPrivate = { false }, grammarShown = true)
        val (curly, straight) = checker.checkSentences(listOf("J’ai dit qu’il ma vu.", "J'ai dit qu'il ma vu."), "fr_FR", 5)
        assertEquals(listOf("m’a"), curly.single { it.answer.verdict == KaonSpellChecker.Verdict.GRAMMAR }.answer.suggestions)
        assertEquals(listOf("m'a"), straight.single { it.answer.verdict == KaonSpellChecker.Verdict.GRAMMAR }.answer.suggestions)
    }

    /** On: German and French texts get grammar marks for the pairs, and nothing else changes; English text is as before. */
    @Test
    fun onChangesOnlyGrammarMarksOfGermanAndFrenchText() {
        val want = File("src/test/resources/context/spell_de_fr_off_0133.txt").readLines().filter { it.isNotEmpty() }
        val got = all { KaonSpellChecker(resources(it, deFr = true), isPrivate = { false }, grammarShown = true) }
        assertEquals(want.size, got.size)
        var marks = 0
        for (i in want.indices) {
            if (want[i] == got[i]) continue
            assertTrue(" || en_US || " !in want[i], "English text is as before: ${got[i]}")
            val before = Regex("(\\d+)\\+(\\d+):(\\w+)").findAll(want[i].substringAfterLast(" || ")).map { it.value }.toList()
            val after = Regex("(\\d+)\\+(\\d+):(\\w+)").findAll(got[i].substringAfterLast(" || ")).map { it.value }.toList()
            val changed = after.filter { it !in before }
            assertTrue(changed.all { it.endsWith(":GRAMMAR") }, "only grammar marks are new: ${got[i]}")
            marks += changed.size
        }
        assertTrue(marks >= 10, "$marks marks")
    }
}
