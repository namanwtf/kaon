package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The engine with a "Better suggestions" model (docs/PREDICTION_PACKS.md): a tiny English model (the builder's test corpus,
 * "the cat sat on the mat" and the like) changes the next words and completions after its contexts, only for its own language.
 */
class PredictionEngineModelTest {
    private val tinyEn = javaClass.getResourceAsStream("/kdlm/tiny-en.kdlm")!!.use { KdlmModel.read(it.readBytes()) }
    private val en = TestDicts.load("en")

    private fun engine(model: KdlmModel?) = PredictionEngine(listOf(en), null, TestDicts.qwerty, PredictionConfig(), model = model)

    @Test
    fun theModelIsUsedOnlyForItsLanguage() {
        assertTrue(engine(tinyEn).hasModel)
        assertFalse(engine(null).hasModel)
        assertFalse(PredictionEngine(listOf(TestDicts.load("de")), null, TestDicts.qwerty, model = tinyEn).hasModel)
    }

    @Test
    fun theNextWordFollowsTheTwoWordsBefore() {
        val with = engine(tinyEn).nextWords("cat", 3, context = listOf("the", "cat")).map { it.text }
        assertEquals("sat", with.first(), with.toString())
        // the same words, all of them still real words of the dictionary
        assertTrue(with.all { en.contains(it) }, with.toString())
    }

    @Test
    fun aCompletionAfterItsContextMovesUp() {
        fun rank(m: KdlmModel?) = engine(m).predict("ma", "the", 8, false, null, 0, listOf("on", "the")).suggestions
            .indexOfFirst { it.text == "mat" }.let { if (it < 0) 99 else it }
        val with = rank(tinyEn)
        assertTrue(with < 8, "rank $with")
        assertTrue(with < rank(null), "rank $with, without the model ${rank(null)}")
    }

    @Test
    fun theStartOfASentenceIsAContextToo() {
        val start = engine(tinyEn).nextWords(null, 3, context = emptyList()).map { it.text.lowercase() }
        assertTrue("the" in start, start.toString())
    }
}
