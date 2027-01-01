package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * "Catch slips when typing quickly" off is Kaon 0.1.33: sentences of six languages typed with heavy simulated noise
 * ([NoiseTyping]: the bench's n2 taps, and level x with missed and extra letters, swaps and missed spaces), plus hand-made
 * sentences with missed spaces, slipped names and short words typed in the middle of the keys; for each, what was typed, the
 * text the field ends with and the bar (the word a space puts in marked with *) at the end of every word. Compared with what
 * the code of tag v0.1.33 gave for the same taps (`strong_off_0133.txt`, recorded by running this test on that code with
 * KAON_STRONG_GOLDEN_RECORD set to the file to write and the `strong = false` argument below taken out: 0.1.33 has no switch).
 */
class StrongCorrectionOffGoldenTest {

    private fun typist(dictionaries: KdicDictionaries) = Typist(dictionaries, PredictionTestSupport.tempDir(), strong = false, hurried = false)

    private fun bar(f: Typist.Field) = f.bar.joinToString(" ") { (if (it.autoCorrect) "*" else "") + it.text }

    private fun run(): List<String> {
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val typist = typist(dictionaries)
        val lines = ArrayList<String>()
        for ((lang, layout) in LANGUAGES) {
            val c = BenchCorpus("$lang.golden", layout, lang, "golden", BenchText.lines("bench/tune_cv_$lang.txt").take(SENTENCES))
            for (level in listOf("n2", "x")) {
                val rnd = Random(4242L + 31L * lang.hashCode() + level.hashCode())
                for ((i, s) in c.sentences.withIndex()) {
                    val f = typist.Field(c)
                    val bars = ArrayList<String>()
                    val typed = NoiseTyping.type(f, typist.board(layout), s, level, rnd) { bars += bar(f) }
                    lines += "$lang|$level|$i || $typed || ${f.text} || ${bars.joinToString(" / ")}"
                }
            }
        }
        for ((layout, s) in HANDMADE) {
            val c = BenchCorpus("handmade", layout, layout.substringBefore('_'), "handmade", listOf(s))
            val f = typist.Field(c)
            val bars = ArrayList<String>()
            val typed = NoiseTyping.type(f, typist.board(layout), s, "clean", Random(1)) { bars += bar(f) }
            lines += "handmade|$layout || $typed || ${f.text} || ${bars.joinToString(" / ")}"
        }
        return lines
    }

    @Test
    fun offGivesWhat0133Gave() {
        val got = run()
        val record = System.getenv("KAON_STRONG_GOLDEN_RECORD")
        if (!record.isNullOrBlank()) {
            File(record).writeText(got.joinToString("\n", postfix = "\n"))
            return
        }
        val want = File("src/test/resources/strong/strong_off_0133.txt").readLines().filter { it.isNotEmpty() }
        assertEquals(want.size, got.size, "lines")
        for (i in want.indices) assertEquals(want[i], got[i], "line ${i + 1}")
    }

    companion object {
        const val SENTENCES = 30

        val LANGUAGES = listOf("en" to "en_qwerty", "de" to "de_qwertz", "fr" to "fr_azerty", "es" to "es_qwerty", "it" to "it_qwerty", "pt" to "pt_qwerty")

        /** Typed letter for letter in the middle of the keys: missed spaces, names and short words, words of other languages. */
        val HANDMADE = listOf(
            "en_qwerty" to "I think ofthe best way to go",
            "en_qwerty" to "send it tothe office and wait",
            "en_qwerty" to "We drove to Glasgow in a Gwrman car",
            "en_qwerty" to "Did you see Raoul and Annabel at the party",
            "en_qwerty" to "it js what it is and od course we go",
            "en_qwerty" to "alot of people said thanks",
            "en_qwerty" to "the hausboot was moored near the inn",
            "en_qwerty" to "We met at Starbucks with Siobhan and Niamh",
            "de_qwertz" to "Das Hausboot liegt am Ufer und ich bin im Garten",
            "de_qwertz" to "Ich habe dasist nicht gesehen",
            "fr_azerty" to "Je pense quil est la et cest bien",
            "es_qwerty" to "Creo que esuna buena idea para todos",
            "it_qwerty" to "Penso che sia una buona idea per tutti",
            "pt_qwerty" to "Eu acho que isso e uma boa ideia",
        )
    }
}
