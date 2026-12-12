package io.github.namanwtf.kaon.bench

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicSuggestionProvider
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.keyboard.touch.WordTaps
import io.github.namanwtf.kaon.prediction.Shorthand
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import java.util.Random

/**
 * Kaon Bench, typing habits (docs/BENCHMARK.md, "Typing habits"): one simulated person types a set of chat messages into the
 * real typing logic and prediction, in one keyboard (what is learned carries from message to message), with the n1 touch noise
 * of the auto-correct part and a fixed seed. The person
 *  - writes chat shorthand ("gng", "rn", "idk") and means it as typed; when Kaon changes it, they undo it at once;
 *  - leaves out apostrophes (85 % of the time: "dont", "its");
 *  - has recurring typos of their own ([TYPOS]), and fixes the word by hand (backspace into it, delete it, type it again) the
 *    first two times it comes out wrong; after that they leave it.
 *
 * Measured at the moment each word is committed, before any fix by hand: the word error rate of the committed text; how often
 * shorthand typed exactly was changed; how often a personal typo is right once the person has fixed it twice; and false
 * corrections (a word typed exactly as meant that was changed).
 */
class HabitsBench(
    private val dictionaries: KdicDictionaries,
    private val shorthand: Boolean,
    private val corrections: Boolean,
    /** "Fix missing apostrophes" (on by default; off is 0.1.24). */
    private val fixApostrophes: Boolean = KaonPrefs.Defaults.FIX_APOSTROPHES,
    /** "Pick its or it's by the sentence" (on by default; off is 0.1.28). */
    private val twinsBySentence: Boolean = KaonPrefs.Defaults.ITS_BY_SENTENCE,
    /** "Fix it's/its-like pairs by the sentence" (on by default; off is 0.1.30). */
    private val pairsBySentence: Boolean = KaonPrefs.Defaults.PAIRS_BY_SENTENCE,
    /** "Light grammar fixes" (on by default; off is 0.1.30). */
    private val lightGrammar: Boolean = KaonPrefs.Defaults.LIGHT_GRAMMAR,
    /** The layout typed on, and the layouts switched on (the layout first): English alone by default. */
    private val layout: String = LAYOUT,
    private val enabled: List<String> = listOf(layout),
    private val locale: String = "en-US",
) {

    class Result {
        var words = 0
        var wrong = 0
        var typedRight = 0
        var falseCorrections = 0
        var shorthandTyped = 0
        var shorthandChanged = 0
        var typoAfterTwoFixes = 0
        var typoAfterTwoFixesRight = 0
        var typoAll = 0
        var typoAllRight = 0
        var apostrophesLeftOut = 0
        var apostrophesRight = 0
        var handFixes = 0

        val wer get() = pct(wrong, words)
        val falseRate get() = pct(falseCorrections, typedRight)
        val shorthandRate get() = pct(shorthandChanged, shorthandTyped)
        val typoLearnedRate get() = pct(typoAfterTwoFixesRight, typoAfterTwoFixes)
        val typoAllRate get() = pct(typoAllRight, typoAll)
        val apostropheRate get() = pct(apostrophesRight, apostrophesLeftOut)

        private fun pct(a: Int, b: Int) = if (b == 0) 0.0 else 100.0 * a / b
    }

    private val board = TouchModel.Board(layout)
    private val keys = Shorthand.parse(File(SHORTHAND).readText()).entries("en").keys

    fun run(messages: List<String>, seed: Long = 20261208L): Result {
        val r = Result()
        val rnd = Random(seed)
        val noise = TouchModel.LEVELS[0]
        val provider = KdicSuggestionProvider(dictionaries, PredictionTestSupport.store())
        var clock = 1_000_000L
        val listener = object : InputLogic.Listener {
            override fun onSuggestions(candidates: List<Candidate>) {}
            override fun onAutoShift(shift: AutoShift) {}
        }
        val logic = InputLogic(provider, listener) { clock }
        val taps = WordTaps().also { it.bind(board.layout, board.g, "full", { i -> i }) }
        logic.wordTaps = taps
        logic.languageId = layout
        logic.locale = locale
        logic.enabledLanguages = enabled
        logic.config.chatShorthand = shorthand
        logic.config.learnCorrections = corrections
        logic.config.fixApostrophes = fixApostrophes
        logic.config.twinsBySentence = twinsBySentence
        logic.config.pairsBySentence = pairsBySentence
        logic.config.lightGrammar = lightGrammar
        logic.config.mixLanguages = enabled.size > 1
        if (enabled.size > 1) provider.onEnabledLanguages(enabled)
        provider.onLetterKeys(PredictionTestSupport.keys(layout))
        val fixes = HashMap<String, Int>()

        fun press(c: Char) {
            clock += 180
            when (c) {
                ' ' -> logic.onSpace()
                '<' -> logic.onDelete(0)
                else -> logic.onText(c.toString())
            }
        }

        /** Taps [c] with the touch noise (exact: at the key's centre); returns the letter typed. */
        fun tap(c: Char, exact: Boolean): Char {
            val k = board.keyOf(c.lowercaseChar().toString())
            if (k < 0) {
                press(c)
                return c
            }
            clock += 180
            val hit = if (exact) k else noise.tap(board, k, rnd)
            val x = if (exact) board.g.centerX(k) else board.lastX
            val y = if (exact) board.g.centerY(k) else board.lastY
            taps.onTap(hit, x, y, board.g, board.layout)
            val letter = board.layout.keys[hit].text[0]
            logic.onText(letter.toString())
            return letter
        }

        for (message in messages) {
            val editor = FakeTextEditor()
            logic.startInput(editor, InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_SEND, null, 0))
            val words = BenchText.words(message)
            var pos = 0
            for (w in words) {
                while (pos < w.start) press(message[pos++])
                val meant = w.text
                val lower = meant.lowercase()
                // what the person types for it: their own typo, or the word without its apostrophe, or the word
                val typo = TYPOS[lower]?.takeIf { (p, _) -> rnd.nextDouble() < p }?.second
                val dropped = '\'' in meant && rnd.nextDouble() < APOSTROPHE_LEFT_OUT
                val intent = typo ?: if (dropped) meant.replace("'", "") else meant
                val startLength = editor.text.length
                val typed = StringBuilder()
                for (c in intent) typed.append(if (c.isLetter()) tap(c, exact = false) else c.also { press(it) })
                pos = w.end
                val sep = if (pos < message.length) message[pos++] else ' '
                press(sep)
                val committed = BenchText.words(editor.text.substring(startLength.coerceAtMost(editor.text.length))).firstOrNull()?.text.orEmpty()
                val right = BenchText.same(committed, meant)
                r.words++
                if (!right) r.wrong++
                val exactlyMeant = typed.toString() == meant
                if (exactlyMeant) {
                    r.typedRight++
                    if (!right) r.falseCorrections++
                }
                if (lower in keys && exactlyMeant) {
                    r.shorthandTyped++
                    if (!right) r.shorthandChanged++
                }
                if (dropped && typo == null && typed.toString() == intent) {
                    r.apostrophesLeftOut++
                    if (right) r.apostrophesRight++
                }
                if (typo != null) {
                    r.typoAll++
                    if (right) r.typoAllRight++
                    val n = fixes[lower] ?: 0
                    if (n >= 2) {
                        r.typoAfterTwoFixes++
                        if (right) r.typoAfterTwoFixesRight++
                    }
                }
                // the person puts it right by hand: their own typo the first two times, shorthand Kaon changed always
                val fixTypo = typo != null && !right && (fixes[lower] ?: 0) < 2
                val undoShorthand = lower in keys && exactlyMeant && !right
                if (sep == ' ' && (fixTypo || undoShorthand)) {
                    press('<') // undoes the auto-correction, or goes back into the word
                    if (fixTypo) {
                        fixes[lower] = (fixes[lower] ?: 0) + 1
                        r.handFixes++
                        val t = editor.text
                        var n = 0
                        while (n < t.length && BenchText.isWordChar(t.toString(), t.length - 1 - n)) n++
                        repeat(n) { press('<') }
                        for (c in meant) if (c.isLetter()) tap(c, exact = true) else press(c)
                    }
                    press(' ')
                }
            }
            while (pos < message.length) press(message[pos++])
            logic.finishInput()
        }
        return r
    }

    companion object {
        const val LAYOUT = "en_qwerty"
        const val APOSTROPHE_LEFT_OUT = 0.85
        private val SHORTHAND = listOf("src/main/assets/shorthand/shorthand.txt", "app/src/main/assets/shorthand/shorthand.txt").first { File(it).isFile }

        /** The person's own recurring typos: the word, how often they make it, and how. */
        val TYPOS: Map<String, Pair<Double, String>> = mapOf(
            "because" to (1.0 to "becuase"),
            "the" to (0.2 to "teh"),
            "and" to (0.3 to "adn"),
            "receive" to (1.0 to "recieve"),
            "definitely" to (1.0 to "definately"),
            "thanks" to (1.0 to "thnaks"),
            "separate" to (1.0 to "seperate"),
            "probably" to (1.0 to "probly"),
        )

        fun text(name: String): List<String> {
            val dir = listOf("../prediction/src/test/resources/bench", "prediction/src/test/resources/bench").map(::File).first { it.isDirectory }
            return File(dir, name).readLines().map { it.trim().replace('’', '\'') }.filter { it.isNotEmpty() && !it.startsWith("#") }
        }
    }
}
