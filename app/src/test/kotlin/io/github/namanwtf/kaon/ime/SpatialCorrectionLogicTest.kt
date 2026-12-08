package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.bench.TouchModel
import io.github.namanwtf.kaon.keyboard.touch.WordTaps
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Spatial auto-correct through the real typing logic, provider and [WordTaps] (taps on the bench's QWERTY board): a word of
 * another enabled language is never corrected because of its taps, and taps never outlive the word they were made in.
 */
class SpatialCorrectionLogicTest {
    private val dictionaries = KdicDictionaries(PredictionTestSupport.source)
    private val board = TouchModel.Board("en_qwerty")

    private inner class Field(spatial: Boolean, careful: Boolean, enabled: List<String>) {
        val editor = FakeTextEditor()
        val provider = KdicSuggestionProvider(dictionaries, PredictionTestSupport.store())
        private val listener = object : InputLogic.Listener {
            override fun onSuggestions(candidates: List<Candidate>) {}
            override fun onAutoShift(shift: AutoShift) {}
        }
        private var clock = 1_000_000L
        val logic = InputLogic(provider, listener) { clock }
        val taps = WordTaps()

        init {
            logic.languageId = "en_qwerty"
            logic.enabledLanguages = enabled
            logic.config.carefulCorrection = careful
            logic.config.spatialCorrection = spatial
            logic.wordTaps = taps
            taps.bind(board.layout, board.g, "full") { it }
            provider.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
            logic.startInput(editor, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
        }

        /** Taps [c] at ([dx], [dy]) key units from the centre of its key. */
        fun tap(c: Char, dx: Float = 0f, dy: Float = 0f) {
            clock += 180
            val k = board.keyOf(c.toString())
            taps.onTap(k, board.g.centerX(k) + dx * board.g.keyWidth(k), board.g.centerY(k) + dy * board.g.keyHeight(k), board.g, board.layout)
            logic.onText(c.toString())
        }

        /** Taps [c] [fraction] of the way from the centre of its key towards the centre of [towards]'s key. */
        fun tapTowards(c: Char, towards: Char, fraction: Float) {
            val (dx, dy) = direction(c, towards)
            tap(c, dx * fraction, dy * fraction)
        }

        fun space() {
            clock += 180
            logic.onSpace()
        }

        val text: String get() = editor.text.toString()
    }

    /** From the centre of [a]'s key to the centre of [b]'s, in key units. */
    private fun direction(a: Char, b: Char): Pair<Float, Float> {
        val ka = board.keyOf(a.toString())
        val kb = board.keyOf(b.toString())
        return (board.g.centerX(kb) - board.g.centerX(ka)) / board.g.keyWidth(ka) to (board.g.centerY(kb) - board.g.centerY(ka)) / board.g.keyHeight(ka)
    }

    /** Types [word] with its letter [index] tapped [fraction] of the way towards [towards]; the committed word. */
    private fun type(word: String, index: Int, towards: Char, fraction: Float, spatial: Boolean, careful: Boolean, enabled: List<String>): String {
        val f = Field(spatial, careful, enabled)
        for ((i, c) in word.withIndex()) if (i == index) f.tapTowards(c, towards, fraction) else f.tap(c)
        f.space()
        return f.text.trim()
    }

    private class Slip(val word: String, val index: Int, val towards: Char, val layout: String)

    @Test
    fun aTwoLetterWordOfAnotherEnabledLanguageIsNeverCorrectedByItsTaps() {
        // each is a word of the other language and one neighbouring key from an English word ("ik" -> "ok")
        val slips = listOf(
            Slip("ik", 0, 'o', "nl_qwerty"), Slip("zo", 0, 's', "nl_qwerty"), Slip("ek", 1, 'l', "hi_latn_qwerty"),
            Slip("ao", 0, 's', "pt_qwerty"), Slip("os", 0, 'i', "pt_qwerty"), Slip("oj", 1, 'n', "sv_qwerty"),
            Slip("kr", 0, 'o', "sv_qwerty"), Slip("ob", 1, 'n', "de_qwertz"), Slip("os", 0, 'i', "es_qwerty"),
            Slip("os", 0, 'i', "fr_azerty"),
        )
        val wrong = ArrayList<String>()
        for (s in slips) for (careful in listOf(false, true)) for (fraction in listOf(0.3f, 0.45f)) {
            val enabled = listOf("en_qwerty", s.layout)
            val out = type(s.word, s.index, s.towards, fraction, spatial = true, careful = careful, enabled = enabled)
            if (out != s.word) wrong += "${s.layout} ${s.word} -> $out (careful $careful, tap $fraction of the way)"
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun aSlipTheTapsShowIsStillCorrectedInEnglishAlone() {
        // "od" is no word: the d on the edge of f makes it "of"
        assertEquals("of", type("od", 1, 'f', 0.45f, spatial = true, careful = false, enabled = listOf("en_qwerty")))
        assertEquals("od", type("od", 1, 'f', 0.45f, spatial = false, careful = false, enabled = listOf("en_qwerty")))
    }

    @Test
    fun aWordPutBackForEditingHasNoTaps() {
        val out = listOf(false, true).map { spatial ->
            val f = Field(spatial, careful = false, enabled = listOf("en_qwerty"))
            f.tap('o'); f.tap('d'); f.space() // "od" with centred taps: stays
            f.tap('o'); f.tapTowards('d', 'f', 0.45f) // a second "od", the d on the edge of f
            f.logic.deleteWord(1) // swipe-left delete takes it away
            f.logic.onDelete(0) // backspace into the first "od": it is composing again
            f.space()
            f.text
        }
        assertEquals("od ", out[0])
        assertEquals(out[0], out[1], "with the setting on, as with it off")
    }

    @Test
    fun tapsAreForgottenWhenTheWordIsReplacedOrLeft() {
        // picked from the bar
        Field(true, false, listOf("en_qwerty")).run {
            tap('h'); tap('e'); tap('l')
            logic.onCandidate(logic.currentCandidates.indexOfFirst { it.text != "hel" })
            assertEquals(0, taps.evidence.length, "after a pick: '$text'")
        }
        // the cursor moved away (the space bar's trackpad)
        Field(true, false, listOf("en_qwerty")).run {
            space()
            tap('c'); tap('a'); tap('t')
            logic.moveCursor(-1)
            assertEquals(0, taps.evidence.length, "after a cursor move: '$text'")
        }
        // the word deleted by a swipe to the left
        Field(true, false, listOf("en_qwerty")).run {
            tap('d'); tap('o'); tap('g')
            logic.deleteWord(1)
            assertEquals(0, taps.evidence.length, "after a word deletion: '$text'")
        }
        // backspace keeps the taps of the letters that are left
        Field(true, false, listOf("en_qwerty")).run {
            tap('d'); tap('o'); tap('g')
            logic.onDelete(0)
            assertEquals(2, taps.evidence.length)
            assertEquals(2, taps.tapsInWord)
        }
    }
}
