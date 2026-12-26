package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Type in several languages at once" changes nothing for a person with one language (docs/MULTILANGUAGE.md, principle 1):
 * whole sentences typed key by key into the real typing logic and prediction, with the mix on and with it off, give the same
 * bar after every key (every word, its kind and whether it is applied) and the same text, with exact taps and with the
 * bench's hurried-typing touch noise (n2) applied to both alike. Also with two layouts of one language (English QWERTY and
 * Dvorak), and with a second language of another alphabet (Russian), where there is nothing to mix either. Not a bench: it
 * runs with the ordinary unit tests.
 */
class OneLanguageMixExactTest {
    private class Case(val file: String, val lines: Int, val layout: String, val locale: String, val enabled: List<String>)

    private val cases = listOf(
        Case("bench/cv_en.txt", 40, "en_qwerty", "en-US", listOf("en_qwerty")),
        Case("bench/cv_es.txt", 20, "es_qwerty", "es-ES", listOf("es_qwerty")),
        Case("bench/cv_de.txt", 20, "de_qwertz", "de-DE", listOf("de_qwertz")),
        Case("bench/cv_fr.txt", 20, "fr_azerty", "fr-FR", listOf("fr_azerty")),
        Case("bench/mixed_hinglish_eval.txt", 20, "hi_latn_qwerty", "hi-Latn-IN", listOf("hi_latn_qwerty")),
        Case("bench/cv_en.txt", 15, "en_qwerty", "en-US", listOf("en_qwerty", "en_dvorak")),
        Case("bench/cv_en.txt", 15, "en_qwerty", "en-US", listOf("en_qwerty", "ru_jcuken")),
    )

    @Test
    fun oneLanguageTypesExactlyTheSameWithTheMixOnAndOff() {
        for (c in cases) {
            // nothing to mix: no other language of the same letters is switched on
            assertTrue(KdicDictionaries.mixPartners(c.layout, c.enabled) { true }.isEmpty(), "${c.enabled}")
            val on = Typist(KdicDictionaries(PredictionTestSupport.source), PredictionTestSupport.tempDir(), mix = true, wholeKey = true)
            val off = Typist(KdicDictionaries(PredictionTestSupport.source), PredictionTestSupport.tempDir(), mix = false, wholeKey = true)
            val board = on.board(c.layout)
            val sentences = BenchText.lines(c.file).take(c.lines)
            var keys = 0
            for (noise in listOf(null, TouchModel.LEVELS[1])) {
                val rnd = Random(20261226L + c.file.hashCode())
                for (s in sentences) {
                    val a = on.Field(c.layout, c.locale, c.enabled)
                    val b = off.Field(c.layout, c.locale, c.enabled)
                    for (ch in s) {
                        val k = if (noise != null && ch.isLetter()) board.keyOf(ch.lowercaseChar().toString()) else -1
                        if (k >= 0) {
                            val hit = noise!!.tap(board, k, rnd)
                            val letter = board.layout.keys[hit].text.let { if (ch.isUpperCase()) it.uppercase() else it }[0]
                            a.tap(letter, hit, board.lastX, board.lastY)
                            b.tap(letter, hit, board.lastX, board.lastY)
                        } else {
                            a.key(ch)
                            b.key(ch)
                        }
                        keys++
                        val barOn: List<Candidate> = a.bar
                        assertEquals(b.bar, barOn, "${c.enabled} ${noise?.id ?: "clean"}: the bar after '${a.text}'")
                    }
                    assertEquals(b.text, a.text, "${c.enabled} ${noise?.id ?: "clean"}: the text typed for '$s'")
                }
            }
            assertTrue(keys > 500, "${c.file}: typed $keys keys")
        }
    }
}
