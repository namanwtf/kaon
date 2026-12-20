package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.bench.BenchCorpus
import io.github.namanwtf.kaon.bench.BenchText
import io.github.namanwtf.kaon.bench.Typist
import io.github.namanwtf.kaon.prediction.KdlmModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Without a "Better suggestions" download (docs/PREDICTION_PACKS.md) the keyboard is exactly as before: the whole typing path
 * (bar, completions, next words, auto-correct, keystroke savings) gives the same answers whether the provider has no model
 * source at all (as in 0.1.33), a source with nothing downloaded, or a model of another language than the one typed. The
 * engine itself is compared with 0.1.33's answers in :prediction (NoModelGoldenTest).
 */
class PredictionPackOffTest {
    private val dictionaries = KdicDictionaries(PredictionTestSupport.source)
    private val foreign = KdlmModel.read(File("../prediction/src/test/resources/kdlm/tiny.kdlm").readBytes()) // language "xx"

    private fun measure(t: Typist, c: BenchCorpus): List<Any> {
        val p = t.predict(c)
        val s = t.savings(c)
        val clean = t.correct(c, null, 0)
        return listOf(
            p.nextPositions, p.nextTop1, p.nextTop3, p.nextAfterWordTop1, p.nextAfterWordTop3,
            p.completionPositions.toList(), p.completionTop1.toList(), p.completionTop3.toList(),
            s.keystrokesUsed, s.picks, s.textDiffers, clean.committedWrong, clean.broken, clean.typedValidKept,
        )
    }

    @Test
    fun withoutAModelOfTheLanguageTypedNothingChanges() {
        for (c in BenchText.corpora().filter { it.id in setOf("en.cv", "de.cv", "fr.cv") }) {
            val small = BenchCorpus(c.id, c.layoutId, c.locale, c.title, c.sentences.take(25))
            val before = measure(Typist(dictionaries, PredictionTestSupport.tempDir()), small)
            val none = measure(Typist(dictionaries, PredictionTestSupport.tempDir(), models = { null }), small)
            val other = measure(Typist(dictionaries, PredictionTestSupport.tempDir(), models = { foreign }), small)
            assertTrue((before[0] as Int) > 100, "${c.id}: ${before[0]} words")
            assertEquals(before, none, c.id)
            assertEquals(before, other, c.id)
        }
    }
}
