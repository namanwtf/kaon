/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

/**
 * One swipe as "Record my swipes to improve swipe typing" keeps it (docs/GESTURES.md, "Recorded swipes"): the stroke, the letter
 * keys it was drawn on, the words the swipe offered and the word the user kept.
 *
 * @property layoutId the keyboard layout (`en_qwerty`).
 * @property language the dictionary the swipe was decoded with (`en`, `hi-latn`).
 * @property word the word the user kept: the swiped word, the one picked on the strip instead, or the word typed or swiped
 *   right after taking the swipe back with backspace.
 * @property offered the words the swipe decoder offered, best first (at most a few), before the keyboard reordered them for the strip.
 * @property letters the letter keys, in the order of [centersX] and [centersY].
 * @property centersX key centres in the frame of the letter keys (0..1 across the box of the letter keys), as [SwipeLayout].
 * @property centersY the same, down.
 * @property boxWidth width of the box of the letter keys, in px.
 * @property boxHeight its height, in px.
 * @property keyWidth a letter key's width, in px.
 * @property xs the stroke's points in px from the left of the box of the letter keys.
 * @property ys in px from its top.
 * @property ts milliseconds from the stroke's first point.
 */
class SwipeRecord(
    val layoutId: String,
    val language: String,
    val word: String,
    val offered: List<String>,
    val letters: String,
    val centersX: FloatArray,
    val centersY: FloatArray,
    val boxWidth: Float,
    val boxHeight: Float,
    val keyWidth: Float,
    val xs: FloatArray,
    val ys: FloatArray,
    val ts: IntArray,
) {
    init {
        require(letters.length == centersX.size && letters.length == centersY.size) { "a centre for every key" }
        require(xs.size == ys.size && xs.size == ts.size) { "x, y and t for every point" }
    }

    /** The keys as the engine takes them, with the box at (0, 0): [xs] and [ys] can be decoded as they are. */
    fun layout(): SwipeLayout = SwipeLayout(letters.toCharArray(), centersX, centersY, 0f, 0f, boxWidth, boxHeight, keyWidth)

    companion object {
        /**
         * The record of a stroke ([xs], [ys] in px, [ts] in ms, first [n] points) drawn on [layout] (any origin). Points are kept
         * to a tenth of a pixel. Null if the stroke has no point or a word is empty.
         */
        fun of(
            layoutId: String, language: String, word: String, offered: List<String>, layout: SwipeLayout,
            xs: FloatArray, ys: FloatArray, ts: LongArray, n: Int,
        ): SwipeRecord? {
            if (n <= 0 || n > xs.size || n > ys.size || n > ts.size || word.isEmpty()) return null
            val t0 = ts[0]
            return SwipeRecord(
                layoutId, language, word, offered, String(layout.letters), layout.centersX.copyOf(), layout.centersY.copyOf(),
                layout.width, layout.height, layout.keyWidth,
                FloatArray(n) { tenth(xs[it] - layout.originX) }, FloatArray(n) { tenth(ys[it] - layout.originY) },
                IntArray(n) { (ts[it] - t0).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() },
            )
        }

        private fun tenth(v: Float): Float = if (v.isFinite()) Math.round(v * 10f) / 10f else 0f
    }
}

/**
 * The file format of recorded swipes, version [VERSION]: UTF-8 text, one JSON object per line. The first line is the header,
 * `{"format":"kaon-swipes","version":1}`; every other line is one swipe:
 *
 *     {"layout":"en_qwerty","lang":"en","word":"hello","offered":["hello","help","hell"],
 *      "keys":"qwertyuiopasdfghjklzxcvbnm","cx":[0.05,...],"cy":[0.1667,...],"box":[1080,480],"kw":108,
 *      "pts":[x0,y0,t0,x1,y1,t1,...]}
 *
 * `keys`, `cx`, `cy`, `box` and `kw` are [SwipeRecord.letters], [SwipeRecord.centersX], [SwipeRecord.centersY], the box of the
 * letter keys in px and a key's width in px; `pts` the points, x and y in px from the box's top left, t in ms from the first
 * point. A reader skips lines it cannot read and keys it does not know, so later versions may add keys.
 */
object SwipeRecords {
    const val FORMAT = "kaon-swipes"
    const val VERSION = 1

    /** The first line of a file. */
    val HEADER: String = "{\"format\":\"$FORMAT\",\"version\":$VERSION}"

    /** One line (without its line break) for [r]. */
    fun encode(r: SwipeRecord): String {
        val sb = StringBuilder(64 + r.xs.size * 18)
        sb.append("{\"layout\":").str(r.layoutId)
        sb.append(",\"lang\":").str(r.language)
        sb.append(",\"word\":").str(r.word)
        sb.append(",\"offered\":[")
        r.offered.forEachIndexed { i, w -> if (i > 0) sb.append(','); sb.str(w) }
        sb.append("],\"keys\":").str(r.letters)
        sb.append(",\"cx\":[")
        r.centersX.forEachIndexed { i, v -> if (i > 0) sb.append(','); sb.num(v, 10000f) }
        sb.append("],\"cy\":[")
        r.centersY.forEachIndexed { i, v -> if (i > 0) sb.append(','); sb.num(v, 10000f) }
        sb.append("],\"box\":[").num(r.boxWidth, 10f).append(',').num(r.boxHeight, 10f)
        sb.append("],\"kw\":").num(r.keyWidth, 10f)
        sb.append(",\"pts\":[")
        for (i in r.xs.indices) {
            if (i > 0) sb.append(',')
            sb.num(r.xs[i], 10f).append(',').num(r.ys[i], 10f).append(',').append(r.ts[i])
        }
        sb.append("]}")
        return sb.toString()
    }

    /** True if [line] is the header of this format (any version). */
    fun isHeader(line: String): Boolean = try {
        (Json(line).value() as? Map<*, *>)?.get("format") == FORMAT
    } catch (_: IllegalArgumentException) {
        false
    }

    /** The swipe of [line], or null for the header, an empty line or a line that is not a swipe of this format. */
    fun decode(line: String): SwipeRecord? {
        if (line.isBlank()) return null
        val o = try {
            Json(line).value() as? Map<*, *>
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        return try {
            val keys = o["keys"] as? String ?: return null
            val cx = floats(o["cx"]) ?: return null
            val cy = floats(o["cy"]) ?: return null
            val box = floats(o["box"])?.takeIf { it.size == 2 } ?: return null
            val pts = floats(o["pts"])?.takeIf { it.size % 3 == 0 && it.isNotEmpty() } ?: return null
            val n = pts.size / 3
            SwipeRecord(
                layoutId = o["layout"] as? String ?: return null,
                language = o["lang"] as? String ?: return null,
                word = (o["word"] as? String)?.takeIf { it.isNotEmpty() } ?: return null,
                offered = (o["offered"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                letters = keys,
                centersX = cx,
                centersY = cy,
                boxWidth = box[0],
                boxHeight = box[1],
                keyWidth = (o["kw"] as? Double)?.toFloat() ?: return null,
                xs = FloatArray(n) { pts[3 * it] },
                ys = FloatArray(n) { pts[3 * it + 1] },
                ts = IntArray(n) { pts[3 * it + 2].toInt() },
            )
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun floats(v: Any?): FloatArray? {
        val l = v as? List<*> ?: return null
        return FloatArray(l.size) { ((l[it] as? Double) ?: return null).toFloat() }
    }

    private fun StringBuilder.str(s: String): StringBuilder {
        append('"')
        for (ch in s) {
            when {
                ch == '"' -> append("\\\"")
                ch == '\\' -> append("\\\\")
                ch < ' ' -> append("\\u").append(String.format(java.util.Locale.ROOT, "%04x", ch.code))
                else -> append(ch)
            }
        }
        return append('"')
    }

    /** [v] rounded to 1 / [scale], without a trailing ".0". */
    private fun StringBuilder.num(v: Float, scale: Float): StringBuilder {
        val r = Math.round((if (v.isFinite()) v else 0f) * scale)
        if (r % scale.toLong() == 0L) return append(r / scale.toLong())
        val neg = r < 0
        val a = kotlin.math.abs(r)
        val digits = scale.toLong().toString().length - 1
        val whole = a / scale.toLong()
        var frac = (a % scale.toLong()).toString().padStart(digits, '0')
        frac = frac.trimEnd('0')
        if (neg) append('-')
        return append(whole).append('.').append(frac)
    }

    /** A small JSON reader for these lines: objects, arrays, strings, numbers (as Double), true, false, null. */
    private class Json(private val s: String) {
        private var i = 0

        fun value(): Any? {
            val v = read()
            skip()
            require(i == s.length) { "text after the value" }
            return v
        }

        private fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }

        private fun read(): Any? {
            skip()
            require(i < s.length) { "end of text" }
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("unexpected '$c'")
            }
        }

        private fun word(w: String, v: Any?): Any? {
            require(s.startsWith(w, i)) { "bad literal" }
            i += w.length
            return v
        }

        private fun obj(): Map<String, Any?> {
            i++
            val m = HashMap<String, Any?>()
            skip()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                skip()
                require(i < s.length && s[i] == '"') { "a key" }
                val k = str()
                skip()
                require(i < s.length && s[i] == ':') { "a colon" }
                i++
                m[k] = read()
                skip()
                require(i < s.length) { "end of text" }
                if (s[i] == ',') { i++; continue }
                require(s[i] == '}') { "a comma or a brace" }
                i++
                return m
            }
        }

        private fun arr(): List<Any?> {
            i++
            val l = ArrayList<Any?>()
            skip()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                l += read()
                skip()
                require(i < s.length) { "end of text" }
                if (s[i] == ',') { i++; continue }
                require(s[i] == ']') { "a comma or a bracket" }
                i++
                return l
            }
        }

        private fun str(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                require(i < s.length) { "end of text in a string" }
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(i < s.length) { "end of text in a string" }
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000c')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(i + 4 <= s.length) { "short escape" }
                                sb.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> throw IllegalArgumentException("bad escape")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun num(): Double {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            return s.substring(start, i).toDoubleOrNull() ?: throw IllegalArgumentException("bad number")
        }
    }
}
