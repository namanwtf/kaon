package io.github.namanwtf.kaon.keyboard.touch

import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.BigScreen
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardGeometry
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.KeyboardMetrics
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.prediction.KeyCentre
import io.github.namanwtf.kaon.prediction.KeyNeighbours
import io.github.namanwtf.kaon.prediction.PredictionConfig
import io.github.namanwtf.kaon.prediction.PredictionEngine
import io.github.namanwtf.kaon.prediction.UserDictionary
import io.github.namanwtf.kaon.prediction.neighbours
import java.io.File
import java.util.Random

/**
 * Typing replay for "Learn how you type", on the JVM: a simulated typist taps the letters of real text on the real English
 * layout laid out like the owner's foldable (outer screen 411 dp wide, inner screen in the comfortable 600 dp keyboard), every tap
 * landing at the key's centre plus the typist's own bias plus noise, and the keyboard decides which key each tap pressed, through
 * [TouchKeys] exactly as the view asks it.
 *
 * Learning follows the keyboard's rules: the taps of a word are learned only if the word went into the field as typed, is a
 * real word (the dictionary's, or a learned word the user clearly means: every word that goes into the text is shown to a real
 * [UserDictionary], so a slip left in the text twice is learned as a word, as on the phone; see [Teaches]), and was not
 * backspaced. A word with a wrong letter is either auto-corrected or backspaced, so it
 * teaches nothing, except when the wrong letters happen to spell another real word that the auto-correction leaves alone: then the
 * typist misses it half of the times and the wrong taps are learned (as on a phone). With auto-correction off ([type]'s
 * autoCorrect false: the setting, or a name field) nothing fixes a slip: the typist leaves 70 % of them in the text.
 *
 * Measured on held-out text (never learned from): the share of letters that pressed another key than the one meant, and the share
 * of words that end right after the existing auto-correction (careful auto-correct off, the default), before learning (the keyboard
 * of 0.1.8) and after learning from the training text.
 */
object TouchReplay {
    /** A keyboard laid out like one of the screens of the owner's phone. */
    class Board(val name: String, val layout: KeyboardLayout, val geometry: KeyboardGeometry, val areaWidthDp: Float, val density: Float) {
        val indexOf: Map<Char, Int> = layout.keys.indices.filter { layout.keys[it].type == KeyType.LETTER && layout.keys[it].text.length == 1 }
            .associateBy { layout.keys[it].text[0] }

        /** The key neighbours of this board, as the keyboard publishes them. */
        val keys: KeyNeighbours by lazy {
            val letters = indexOf.keys.toList()
            neighbours(letters, letters.map { KeyCentre(geometry.centerX(indexOf.getValue(it)), geometry.centerY(indexOf.getValue(it))) })
        }

        /** The prediction engine of the keyboard, with the key neighbours of this board. */
        val engine: PredictionEngine by lazy {
            PredictionEngine(listOf(SwipeTestSupport.englishDictionary), null, keys, PredictionConfig(slipGuards = false, honourReverted = false))
        }
    }

    /** The outer screen: 411 dp wide at 2.625 px per dp, the usual 52 dp rows. */
    fun outer(): Board = board("outer screen", 411f, full = true)

    /** The inner screen unfolded: the keyboard in its default comfortable width (600 dp), rows 14 % taller. */
    fun inner(): Board = board("inner screen", 600f, full = false)

    private fun board(name: String, widthDp: Float, full: Boolean): Board {
        val density = 2.625f
        val layout = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)
        val boost = if (full) 1f else BigScreen.rowBoost(widthDp)
        val rowH = KeyboardMetrics.rowHeightPx(density, 100, layout.rows.size, 2400, boost)
        val gap = 5f * density
        val w = widthDp * density
        val g = KeyboardGeometry()
        g.layout(layout, w, 0f, w, rowH, gap, gap, gap * 0.5f, 4f * density)
        return Board(name, layout, g, widthDp, density)
    }

    /** Where a typist's taps land: [biasX], [biasY] (key widths and heights, right and down positive) plus Gaussian noise. */
    class Typist(val name: String, val biasX: Float, val biasY: Float, val noiseX: Float = 0.2f, val noiseY: Float = 0.2f, val seed: Long = 1)

    /** Which words that went in as typed teach the keyboard. */
    enum class Teaches {
        /** Any word (the first version). */
        ANY_WORD,

        /** A dictionary word or any learned word: a slip left in the text twice is learned, and then teaches (918da1a). */
        DICTIONARY_OR_LEARNED,

        /** A dictionary word, or a learned word the user clearly means and that is not a slip ([UserDictionary.isConfirmedWord]). */
        DICTIONARY_OR_CONFIRMED,
    }

    class Result(
        val letters: Int, val wrongLetters: Int, val words: Int, val wordsRight: Int, val wordsRightAfterCorrection: Int,
        /** Occurrences of a slip (a word typed with a wrong letter, left in the text) whose taps were kept for learning. */
        val slipsTaught: Int = 0,
    ) {
        val letterError get() = 100.0 * wrongLetters / maxOf(1, letters)
        val wordAccuracy get() = 100.0 * wordsRight / maxOf(1, words)
        val correctedAccuracy get() = 100.0 * wordsRightAfterCorrection / maxOf(1, words)
    }

    /** Training text: the development part of the play and the two chat sets (about 9000 words). */
    fun training(): List<List<String>> = load("flick_eval_play_en.txt").let { it.subList(0, it.size * 2 / 5) } +
        load("flick_eval_chat_en.txt") + load("flick_eval_chat2_en.txt")

    /** Held-out text: the replay chat and prose (about 2000 words), never learned from. */
    fun heldOut(): List<List<String>> = load("replay_chat_en.txt") + load("replay_prose_en.txt")

    private fun load(name: String): List<List<String>> {
        val f = listOf("../prediction/src/test/resources/$name", "prediction/src/test/resources/$name").map(::File).first { it.isFile }
        val word = Regex("[A-Za-z]+")
        return f.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line -> word.findAll(line).map { it.value.lowercase() }.toList() }.filter { it.isNotEmpty() }
    }

    /**
     * Types [sentences] on [board] with [touch] deciding the keys. With [learn] the keyboard learns as it would; [maxWords] stops
     * early (for learning curves). [measureCorrection] runs each word through the auto-correction too (slower).
     */
    fun type(
        board: Board, touch: TouchKeys, typist: Typist, sentences: List<List<String>>, rnd: Random,
        learn: Boolean, measureCorrection: Boolean = false, maxWords: Int = Int.MAX_VALUE,
        autoCorrect: Boolean = true,
        teaches: Teaches = Teaches.DICTIONARY_OR_CONFIRMED,
        /** The learned words, as the keyboard keeps them: every word that went into the text is shown to it (see [Teaches]). */
        user: UserDictionary = UserDictionary(true) { 20000L },
    ): Result {
        touch.bind(board.layout, board.geometry, board.areaWidthDp)
        touch.recording = learn
        val g = board.geometry
        var letters = 0
        var wrong = 0
        var words = 0
        var right = 0
        var rightAfter = 0
        var slipsTaught = 0
        val dict = SwipeTestSupport.englishDictionary
        val typed = StringBuilder()
        loop@ for (s in sentences) {
            var previous: String? = null
            for (w in s) {
                if (words >= maxWords) break@loop
                if (w.any { it !in board.indexOf }) { previous = w; continue }
                typed.setLength(0)
                for (c in w) {
                    val k = board.indexOf.getValue(c)
                    val x = g.centerX(k) + (typist.biasX + rnd.nextGaussian().toFloat() * typist.noiseX) * g.keyWidth(k)
                    val y = g.centerY(k) + (typist.biasY + rnd.nextGaussian().toFloat() * typist.noiseY) * g.keyHeight(k)
                    val hit = touch.keyAt(x, y)
                    letters++
                    if (hit != k) wrong++
                    val key = if (hit >= 0) board.layout.keys[hit] else null
                    if (key != null && key.type == KeyType.LETTER) {
                        typed.append(key.text)
                        touch.onTap(hit, x, y)
                    } else {
                        typed.append('?') // the space bar, shift or delete: the word is broken
                    }
                }
                words++
                val asTyped = typed.toString()
                if (asTyped == w) right++
                if (measureCorrection) {
                    val p = board.engine.predict(asTyped, previous, 3, atSentenceStart = previous == null)
                    val out = (p.autoCorrect?.text ?: asTyped).lowercase()
                    if (out == w) rightAfter++
                }
                val plain = '?' !in asTyped
                val real = plain && dict.contains(asTyped)
                // as the keyboard asks it, before the word is shown to the learned words
                val known = plain && when (teaches) {
                    Teaches.ANY_WORD -> true
                    Teaches.DICTIONARY_OR_LEARNED -> real || user.isLearnedWord(asTyped)
                    Teaches.DICTIONARY_OR_CONFIRMED -> real || user.isConfirmedWord(asTyped, board.keys) { dict.contains(it) }
                }
                val inText: String = when {
                    asTyped == w -> { touch.onWordEnded(asTyped, asTyped = true, known = known); asTyped }
                    // a wrong letter that spells another real word may go unnoticed (and is then learned, wrongly)
                    real && rnd.nextBoolean() -> { touch.onWordEnded(asTyped, asTyped = true, known = true); asTyped }
                    // nothing corrects it: most slips stay in the text
                    !autoCorrect && plain && rnd.nextDouble() < 0.7 -> {
                        if (known && learn && !real) slipsTaught++
                        touch.onWordEnded(asTyped, asTyped = true, known = known)
                        asTyped
                    }
                    else -> { touch.onDelete(); touch.onWordEnded(asTyped, asTyped = false, known = false); w }
                }
                if (learn) user.learnTypedWord(inText, dict.contains(inText))
                previous = w
            }
        }
        touch.onInputFinished()
        return Result(letters, wrong, words, right, rightAfter, slipsTaught)
    }
}
