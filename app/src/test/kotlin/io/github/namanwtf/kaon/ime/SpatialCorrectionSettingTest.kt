package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.bench.BenchText
import io.github.namanwtf.kaon.bench.TouchModel
import io.github.namanwtf.kaon.keyboard.touch.WordTaps
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Use where you tap to correct words" through the real typing logic and prediction: off is exactly 0.1.9 (letters only) on a
 * fixed corpus typed with noisy taps, keystroke by keystroke; on, the same taps correct more words.
 */
class SpatialCorrectionSettingTest {
    private val dictionaries = KdicDictionaries(PredictionTestSupport.source)
    private val board = TouchModel.Board("en_qwerty")

    /** One sentence per field; [taps]: a [WordTaps] the view reports to (null: none, as 0.1.9 was wired). */
    private class Field(dictionaries: KdicDictionaries, board: TouchModel.Board, taps: WordTaps?, spatial: Boolean, careful: Boolean) {
        val editor = FakeTextEditor()
        val bars = ArrayList<List<Candidate>>()
        private val provider = KdicSuggestionProvider(dictionaries, PredictionTestSupport.store())
        private val listener = object : InputLogic.Listener {
            override fun onSuggestions(candidates: List<Candidate>) { bars += candidates }
            override fun onAutoShift(shift: AutoShift) {}
        }
        private var clock = 1_000_000L
        val logic = InputLogic(provider, listener) { clock }
        private val board = board
        private val wordTaps = taps

        init {
            logic.languageId = "en_qwerty"
            logic.enabledLanguages = listOf("en_qwerty")
            logic.config.carefulCorrection = careful
            logic.config.spatialCorrection = spatial
            logic.wordTaps = taps
            taps?.bind(board.layout, board.g, "full", { it })
            provider.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            logic.startInput(editor, InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
        }

        fun tap(c: Char, key: Int, x: Float, y: Float) {
            clock += 180
            wordTaps?.onTap(key, x, y, board.g, board.layout)
            logic.onText(c.toString())
        }

        fun key(c: Char) {
            clock += 180
            if (c == ' ') logic.onSpace() else logic.onText(c.toString())
        }
    }

    /** Types every sentence with the same seeded taps; returns the text of each field and every bar shown. */
    private fun run(sentences: List<String>, taps: Boolean, spatial: Boolean, careful: Boolean = false): Pair<List<String>, List<List<Candidate>>> {
        val rnd = Random(4242L)
        val texts = ArrayList<String>()
        val bars = ArrayList<List<Candidate>>()
        val noise = TouchModel.LEVELS[1]
        for (s in sentences) {
            val f = Field(dictionaries, board, if (taps) WordTaps() else null, spatial, careful)
            for (c in s) {
                val k = if (c.isLetter()) board.keyOf(c.lowercaseChar().toString()) else -1
                if (k < 0) {
                    f.key(c)
                    continue
                }
                val hit = noise.tap(board, k, rnd)
                val letter = board.layout.keys[hit].text[0].let { if (c.isUpperCase()) it.uppercaseChar() else it }
                f.tap(letter, hit, board.lastX, board.lastY)
            }
            texts += f.editor.text.toString()
            bars += f.bars
        }
        return texts to bars
    }

    private val corpus: List<String> by lazy {
        File("../prediction/src/test/resources/bench/tune_cv_en.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.take(60)
    }

    private fun wordsRight(texts: List<String>): Int = texts.indices.sumOf { i ->
        val want = BenchText.words(corpus[i]).map { it.text }
        val got = BenchText.words(texts[i]).map { it.text }
        if (want.size != got.size) 0 else want.indices.count { BenchText.same(want[it], got[it]) }
    }

    @Test
    fun offIsExactly019KeystrokeByKeystroke() {
        for (careful in listOf(false, true)) {
            val old = run(corpus, taps = false, spatial = false, careful = careful)
            val off = run(corpus, taps = true, spatial = false, careful = careful)
            assertEquals(old.first, off.first, "the text typed (careful $careful)")
            assertEquals(old.second, off.second, "every bar shown (careful $careful)")
            // with no tap known (the view reports none) the setting changes nothing either
            val noTaps = run(corpus, taps = false, spatial = true, careful = careful)
            assertEquals(old.first, noTaps.first)
            assertEquals(old.second, noTaps.second)
        }
    }

    @Test
    fun onCorrectsMoreOfTheSameSlips() {
        val off = run(corpus, taps = true, spatial = false)
        val on = run(corpus, taps = true, spatial = true)
        val total = corpus.sumOf { BenchText.words(it).size }
        val rightOff = wordsRight(off.first)
        val rightOn = wordsRight(on.first)
        assertTrue(rightOn > rightOff, "words right: off $rightOff, on $rightOn of $total")
    }

    @Test
    fun onIsTheDefault() {
        assertTrue(KaonPrefs.Defaults.SPATIAL_CORRECTION)
        assertTrue(InputLogic.Config().spatialCorrection)
        assertEquals("spatial_correction", KaonPrefs.Keys.SPATIAL_CORRECTION)
    }
}
