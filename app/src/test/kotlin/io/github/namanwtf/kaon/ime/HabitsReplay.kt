package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.bench.TouchModel
import io.github.namanwtf.kaon.keyboard.touch.WordTaps
import java.io.File
import java.security.MessageDigest
import java.util.Random

/**
 * Types a script ([SCRIPT]) keystroke by keystroke into the real typing logic and prediction, every line in a new field of
 * the same keyboard (one provider, one store of learned words, so what is learned carries from line to line), and records
 * the text each field ends with and every bar shown. Letters are tapped with the bench's n1 noise and a fixed seed; "<" is a
 * backspace, "{n}" taps slot n of the bar, "{Ln}" holds it, "^" is the delete-word gesture and "|" is Enter.
 */
object HabitsReplay {
    val SCRIPT: List<String> by lazy {
        File("src/test/resources/habits/settings_corpus_en.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
    }

    class Result(val texts: List<String>, val barDigests: List<String>) {
        /** One line per script line: the text, a tab, the digest of every bar shown while it was typed. */
        fun lines(): List<String> = texts.indices.map { texts[it].replace("\n", "\\n") + "\t" + barDigests[it] }
    }

    fun run(script: List<String> = SCRIPT, configure: (InputLogic) -> Unit = {}): Result {
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val board = TouchModel.Board("en_qwerty")
        val provider = KdicSuggestionProvider(dictionaries, PredictionTestSupport.store())
        val bars = ArrayList<List<Candidate>>()
        val listener = object : InputLogic.Listener {
            override fun onSuggestions(candidates: List<Candidate>) { bars += candidates }
            override fun onAutoShift(shift: AutoShift) {}
        }
        var clock = 1_000_000L
        val logic = InputLogic(provider, listener) { clock }
        val taps = WordTaps()
        taps.bind(board.layout, board.g, "full", { it })
        logic.languageId = "en_qwerty"
        logic.enabledLanguages = listOf("en_qwerty")
        logic.wordTaps = taps
        configure(logic)
        provider.onLetterKeys(PredictionTestSupport.keys("en_qwerty"))
        val rnd = Random(20261208L)
        val noise = TouchModel.LEVELS[0]
        val texts = ArrayList<String>()
        val digests = ArrayList<String>()
        for (line in script) {
            val editor = FakeTextEditor()
            bars.clear()
            logic.startInput(editor, InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_SEND, null, 0))
            var i = 0
            while (i < line.length) {
                val c = line[i]
                clock += 180
                when {
                    c == '{' -> {
                        val end = line.indexOf('}', i)
                        val token = line.substring(i + 1, end)
                        if (token.startsWith("L")) logic.onCandidateLongPress(token.substring(1).toInt()) else logic.onCandidate(token.toInt())
                        i = end
                    }
                    c == '<' -> logic.onDelete(0)
                    c == '^' -> logic.deleteWord()
                    c == '|' -> logic.onEnter()
                    c == ' ' -> logic.onSpace()
                    c.isLetter() -> {
                        val k = board.keyOf(c.lowercaseChar().toString())
                        val hit = noise.tap(board, k, rnd)
                        val letter = board.layout.keys[hit].text[0].let { if (c.isUpperCase()) it.uppercaseChar() else it }
                        taps.onTap(hit, board.lastX, board.lastY, board.g, board.layout)
                        logic.onText(letter.toString())
                    }
                    else -> logic.onText(c.toString())
                }
                i++
            }
            logic.finishInput()
            texts += editor.text.toString()
            digests += digest(bars.joinToString("\n") { b -> b.joinToString("|") { "${it.text}/${it.kind}/${it.autoCorrect}" } })
        }
        return Result(texts, digests)
    }

    private fun digest(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
}
