package io.github.namanwtf.kaon.prediction

import java.text.Normalizer

/**
 * Accent folding used for matching what the user typed against dictionary words: "e" matches "é", "l" matches "ł",
 * Greek letters match their accented forms, Russian "е" matches "ё". Scripts where the combining marks carry meaning
 * (Devanagari, Arabic, Hebrew...) are left untouched.
 */
internal object Folding {
    private val table = CharArray(0x0250) { it.toChar() }
    private val greek = CharArray(0x0400 - 0x0370) { (0x0370 + it).toChar() }

    init {
        for (i in 0xC0 until 0x250) table[i] = base(i.toChar())
        for (i in greek.indices) greek[i] = base((0x0370 + i).toChar())
        greek['ς'.code - 0x370] = 'σ'
        // letters that do not decompose
        table['ø'.code] = 'o'; table['Ø'.code] = 'O'
        table['đ'.code] = 'd'; table['Đ'.code] = 'D'
        table['ł'.code] = 'l'; table['Ł'.code] = 'L'
        table['ħ'.code] = 'h'; table['ı'.code] = 'i'
        // keep "ß" and ligatures as they are: they are not accents
        table['ß'.code] = 'ß'; table['æ'.code] = 'æ'; table['œ'.code] = 'œ'; table['Æ'.code] = 'Æ'; table['Œ'.code] = 'Œ'
        table['ð'.code] = 'ð'; table['þ'.code] = 'þ'
    }

    private fun base(c: Char): Char {
        val d = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
        return if (d.length > 1 && Character.getType(d[1]) == Character.NON_SPACING_MARK.toInt()) d[0] else c
    }

    fun fold(c: Char): Char = when {
        c.code < 0x250 -> table[c.code]
        c.code in 0x370 until 0x400 -> greek[c.code - 0x370]
        c == 'ё' -> 'е'
        c == 'Ё' -> 'Е'
        else -> c
    }
}
