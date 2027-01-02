package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * "More slips caught when typing in a hurry" off is Kaon 0.1.39: sentences of six languages typed with heavy simulated noise
 * ([NoiseTyping]: the bench's n2 and n3 taps, and level x with missed and extra letters, swaps and missed spaces), plus
 * hand-made sentences with slipped nouns, names and rare words; for each, what was typed, the text the field ends with and
 * the bar (the word a space puts in marked with *) at the end of every word, with every other setting at its default.
 * Compared with what the code of v0.1.39 (commit 34aa84ac) gave for the same taps (`hurried_off_0139.txt`, recorded by
 * running this test on that code with KAON_HURRIED_GOLDEN_RECORD set to the file to write and the `hurried = false`
 * argument below taken out: 0.1.39 has no switch).
 */
class HurriedCorrectionOffGoldenTest {

    private fun typist(dictionaries: KdicDictionaries) = Typist(dictionaries, PredictionTestSupport.tempDir(), hurried = false)

    private fun bar(f: Typist.Field) = f.bar.joinToString(" ") { (if (it.autoCorrect) "*" else "") + it.text }

    private fun run(): List<String> {
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val typist = typist(dictionaries)
        val lines = ArrayList<String>()
        for ((lang, layout) in StrongCorrectionOffGoldenTest.LANGUAGES) {
            val c = BenchCorpus("$lang.golden", layout, lang, "golden", BenchText.lines("bench/tune_cv_$lang.txt").drop(SKIP).take(SENTENCES))
            for (level in listOf("n2", "n3", "x")) {
                val rnd = Random(3939L + 31L * lang.hashCode() + level.hashCode())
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
    fun offGivesWhat0139Gave() {
        val got = run()
        val record = System.getenv("KAON_HURRIED_GOLDEN_RECORD")
        if (!record.isNullOrBlank()) {
            File(record).writeText(got.joinToString("\n", postfix = "\n"))
            return
        }
        val want = File("src/test/resources/hurried/hurried_off_0139.txt").readLines().filter { it.isNotEmpty() }
        assertEquals(want.size, got.size, "lines")
        for (i in want.indices) assertEquals(want[i], got[i], "line ${i + 1}")
    }

    companion object {
        /** Other sentences than [StrongCorrectionOffGoldenTest]'s. */
        const val SKIP = 30
        const val SENTENCES = 30

        /** Typed letter for letter in the middle of the keys: slipped nouns and rare words, names, words of other languages. */
        val HANDMADE = listOf(
            "en_qwerty" to "the cittages by the sea were quiet",
            "en_qwerty" to "We met Birte and Arne at the Maik party",
            "en_qwerty" to "a vrry hapoy ending for evrryone",
            "de_qwertz" to "Die Mrnschen von Birte und Arne sind im Gartwn",
            "de_qwertz" to "Ich habe Lutz und Maik mit Malte gesehen",
            "de_qwertz" to "Das Hausboot liegt am Ufrr und die Sonne scheint",
            "fr_azerty" to "Les enfamts jouent dans le jardim",
            "es_qwerty" to "Los niñod juegan en el parqur",
            "it_qwerty" to "I bambimi giocano nel giardimo",
            "pt_qwerty" to "As criamças brincam no jardin",
        )
    }
}
