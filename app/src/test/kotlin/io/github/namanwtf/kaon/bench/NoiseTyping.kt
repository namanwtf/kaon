package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.keyboard.KeyType
import java.util.Random

/**
 * Types a sentence with simulated noise into a [Typist.Field] (NoiseBench, StrongCorrectionOffGoldenTest). Levels: `clean`
 * (every letter in the middle of its key), the bench's [TouchModel] levels `n1`, `n2`, `n3`, and `x`: n2 plus the slips a tap
 * model alone does not make, each per letter or per space: a letter left out inside a word, two letters swapped, a letter of
 * the bottom row tapped low (a space), an extra tap on the same key (a doubled letter or a neighbour), a space not registered
 * ("ofthe") and a space tapped high that types the letter above the space bar ("ofvthe").
 */
object NoiseTyping {
    /** Level x, per space: not registered; tapped high (the letter above the space bar). */
    const val P_SPACE_DROP = 0.015
    const val P_SPACE_HIGH = 0.015

    /** Level x, per letter: left out (inside a word), swapped with the next, a bottom-row letter typed as a space, an extra tap. */
    const val P_OMIT = 0.01
    const val P_SWAP = 0.01
    const val P_LOW_SPACE = 0.005
    const val P_EXTRA = 0.01

    /** Types [s] and returns what was typed; [wordEnd] is called before each key that ends a word (the bar then shows its fate). */
    fun type(f: Typist.Field, board: TouchModel.Board, s: String, level: String, rnd: Random, wordEnd: () -> Unit = {}): String {
        val touch = when (level) {
            "clean" -> null
            "x" -> TouchModel.LEVELS.first { it.id == "n2" }
            else -> TouchModel.LEVELS.first { it.id == level }
        }
        val space = board.layout.keys.indices.firstOrNull { board.layout.keys[it].type == KeyType.SPACE }
        val bottomRow = board.layout.keys.indices.filter { board.layout.keys[it].type == KeyType.LETTER }.maxOfOrNull { board.g.top[it] }
        val typed = StringBuilder(s.length)
        fun ending() {
            if (typed.isNotEmpty() && typed.last().isLetter()) wordEnd()
        }
        fun tapLetter(ch: Char, k: Int) {
            val hitKey = if (touch == null) k else touch.tap(board, k, rnd)
            val x = if (touch == null) board.g.centerX(k) else board.lastX
            val y = if (touch == null) board.g.centerY(k) else board.lastY
            val hit = board.layout.keys[hitKey].text
            val t = if (ch.isUpperCase()) hit.uppercase()[0] else hit[0]
            typed.append(t)
            f.tap(t, hitKey, x, y)
        }
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            val k = if (ch.isLetter()) board.keyOf(ch.lowercaseChar().toString()) else -1
            if (level == "x" && ch == ' ' && space != null) {
                val u = rnd.nextDouble()
                if (u < P_SPACE_DROP) {
                    i++
                    continue
                }
                if (u < P_SPACE_DROP + P_SPACE_HIGH) {
                    val x = board.g.left[space] + rnd.nextFloat() * board.g.keyWidth(space)
                    val y = board.g.top[space] - 0.2f * 150f
                    val hit = board.g.keyAt(x, y)
                    if (hit >= 0 && board.layout.keys[hit].type == KeyType.LETTER) {
                        val t = board.layout.keys[hit].text[0]
                        typed.append(t)
                        f.tap(t, hit, x, y)
                        i++
                        continue
                    }
                }
            }
            if (k < 0) {
                ending()
                typed.append(ch)
                f.key(ch)
                i++
                continue
            }
            if (level == "x") {
                val u = rnd.nextDouble()
                val inWord = i > 0 && s[i - 1].isLetter() && i + 1 < s.length && s[i + 1].isLetter()
                if (u < P_OMIT && inWord) {
                    i++
                    continue
                }
                val next = s.getOrNull(i + 1)
                val nk = if (next != null && next.isLetter()) board.keyOf(next.lowercaseChar().toString()) else -1
                if (u < P_OMIT + P_SWAP && nk >= 0 && next != ch) {
                    tapLetter(next!!, nk)
                    tapLetter(ch, k)
                    i += 2
                    continue
                }
                if (u < P_OMIT + P_SWAP + P_LOW_SPACE && board.g.top[k] == bottomRow && i > 0 && s[i - 1].isLetter()) {
                    ending()
                    typed.append(' ')
                    f.key(' ')
                    i++
                    continue
                }
                tapLetter(ch, k)
                if (u > 1 - P_EXTRA) tapLetter(ch, k)
                i++
                continue
            }
            tapLetter(ch, k)
            i++
        }
        ending()
        return typed.toString()
    }
}
