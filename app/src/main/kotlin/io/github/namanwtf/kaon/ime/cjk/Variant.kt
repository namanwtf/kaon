package io.github.namanwtf.kaon.ime.cjk

/**
 * Simplified to Traditional characters with OpenCC's table (`zh-hant.kconv` of the Traditional Chinese pack, built by
 * tools/dicts/build_cjk.py from OpenCC's STPhrases and STCharacters, Apache-2.0): a [ConversionDictionary] whose readings are
 * Simplified phrases and characters and whose one word each is the Traditional writing. As OpenCC does it: from the start, the
 * longest phrase of the table that the text starts with, else the character as it is.
 */
object Variant {
    /** The longest phrase of the table, in characters (the build checks it). */
    const val MAX_PHRASE = 16

    fun convert(table: ConversionDictionary, text: String): String {
        val n = text.length
        if (n == 0) return text
        var sb: StringBuilder? = null
        var i = 0
        while (i < n) {
            var taken = 0
            var to: String? = null
            for (len in minOf(MAX_PHRASE, n - i) downTo 1) {
                val r = table.find(text, i, i + len)
                if (r >= 0) {
                    to = table.words(r, 1).firstOrNull()?.text
                    taken = len
                    break
                }
            }
            if (to == null) {
                sb?.append(text[i])
                i++
                continue
            }
            if (sb == null) sb = StringBuilder(n).append(text, 0, i)
            sb.append(to)
            i += taken
        }
        return sb?.toString() ?: text
    }
}
