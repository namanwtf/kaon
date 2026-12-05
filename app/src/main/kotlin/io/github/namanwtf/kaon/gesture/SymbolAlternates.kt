package io.github.namanwtf.kaon.gesture

import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import kotlin.math.abs

/**
 * The number or symbol a swipe down on a letter key types: "the key as it is on the symbols page".
 *
 * A key that carries a digit hint (the top row of letters: q = 1 ... p = 0) gives that digit. Any other key gives the key of
 * the first symbols page that sits at the same place: same row (counted from the first row of letters, so a number row on
 * top does not shift anything) and, in that row, the nearest typing key by horizontal position (a tie goes to the left one). So `a` gives `@`, `s` `#`,
 * and with the number row switched on `q` still gives `1` from the symbols page's digit row. Pure.
 */
object SymbolAlternates {

    fun alternateFor(layout: KeyboardLayout, keyIndex: Int, symbols: KeyboardLayout?): String? {
        val key = layout.keys.getOrNull(keyIndex) ?: return null
        key.hint?.let { return it }
        if (symbols == null || key.type != KeyType.LETTER) return null

        var rowOfKey = -1
        var fraction = 0f
        var seen = 0
        for ((r, row) in layout.rows.withIndex()) {
            var x = 0f
            for (k in row.keys) {
                if (k.type != KeyType.GAP) {
                    if (seen == keyIndex) {
                        rowOfKey = r
                        fraction = (x + k.weight * 0.5f) / row.totalWeight
                    }
                    seen++
                }
                x += k.weight
            }
        }
        if (rowOfKey < 0) return null
        val firstLetterRow = layout.rows.indexOfFirst { row -> row.keys.any { it.type == KeyType.LETTER } }
        val symbolRow = symbols.rows.getOrNull(rowOfKey - firstLetterRow) ?: return null

        var best: String? = null
        var bestDistance = Float.MAX_VALUE
        var x = 0f
        for (k in symbolRow.keys) {
            if (k.isTypingKey) {
                val d = abs((x + k.weight * 0.5f) / symbolRow.totalWeight - fraction)
                if (d < bestDistance) {
                    bestDistance = d
                    best = k.text
                }
            }
            x += k.weight
        }
        return best
    }
}
