package io.github.namanwtf.kaon.updater

/**
 * A small strict JSON reader for the one document the updater reads (GitHub's "latest release"). It exists so the module needs
 * no library. Results: [Map] (String to value), [List], [String], [Long] or [Double], [Boolean] and null. Anything malformed,
 * trailing, or nested deeper than [MAX_DEPTH] throws [JsonException].
 */
internal class JsonException(message: String) : Exception(message)

internal object Json {
    const val MAX_DEPTH = 32

    fun parse(text: String): Any? {
        val r = Reader(text)
        r.skipSpace()
        val v = r.value(0)
        r.skipSpace()
        if (!r.atEnd) throw JsonException("trailing characters at ${r.pos}")
        return v
    }

    private class Reader(val s: String) {
        var pos = 0
        val atEnd get() = pos >= s.length

        fun skipSpace() {
            while (pos < s.length && (s[pos] == ' ' || s[pos] == '\n' || s[pos] == '\r' || s[pos] == '\t')) pos++
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw JsonException("nested too deeply")
            if (atEnd) throw JsonException("unexpected end")
            return when (val c = s[pos]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else throw JsonException("unexpected '$c' at $pos")
            }
        }

        fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) throw JsonException("bad literal at $pos")
            pos += word.length
            return v
        }

        fun obj(depth: Int): Map<String, Any?> {
            pos++ // {
            val m = LinkedHashMap<String, Any?>()
            skipSpace()
            if (peek() == '}') { pos++; return m }
            while (true) {
                skipSpace()
                if (peek() != '"') throw JsonException("expected a key at $pos")
                val k = str()
                skipSpace()
                if (peek() != ':') throw JsonException("expected ':' at $pos")
                pos++
                skipSpace()
                m[k] = value(depth + 1)
                skipSpace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return m }
                    else -> throw JsonException("expected ',' or '}' at $pos")
                }
            }
        }

        fun arr(depth: Int): List<Any?> {
            pos++ // [
            val l = ArrayList<Any?>()
            skipSpace()
            if (peek() == ']') { pos++; return l }
            while (true) {
                skipSpace()
                l += value(depth + 1)
                skipSpace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return l }
                    else -> throw JsonException("expected ',' or ']' at $pos")
                }
            }
        }

        fun peek(): Char = if (atEnd) throw JsonException("unexpected end") else s[pos]

        fun str(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (atEnd) throw JsonException("unterminated string")
                val c = s[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (atEnd) throw JsonException("unterminated escape")
                        when (val e = s[pos++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000c')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw JsonException("bad unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) throw JsonException("bad unicode escape")
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw JsonException("bad escape at ${pos - 1}")
                        }
                    }
                    c < ' ' -> throw JsonException("control character in string at ${pos - 1}")
                    else -> sb.append(c)
                }
            }
        }

        fun num(): Any {
            val start = pos
            if (s[pos] == '-') pos++
            val digitsFrom = pos
            while (pos < s.length && s[pos] in '0'..'9') pos++
            if (pos == digitsFrom) throw JsonException("bad number at $start")
            if (s[digitsFrom] == '0' && pos - digitsFrom > 1) throw JsonException("leading zero at $start")
            var isInt = true
            if (pos < s.length && s[pos] == '.') {
                isInt = false
                pos++
                val f = pos
                while (pos < s.length && s[pos] in '0'..'9') pos++
                if (pos == f) throw JsonException("bad number at $start")
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                isInt = false
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                val f = pos
                while (pos < s.length && s[pos] in '0'..'9') pos++
                if (pos == f) throw JsonException("bad number at $start")
            }
            val text = s.substring(start, pos)
            return if (isInt) text.toLongOrNull() ?: text.toDouble() else text.toDouble()
        }
    }
}
