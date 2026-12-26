package io.github.namanwtf.kaon.keyboard

import java.util.Locale

class LayoutParseException(val line: Int, message: String) : Exception(if (line > 0) "line $line: $message" else message)

/**
 * Parser for Kaon's compact layout text format (the .layout files in assets/layouts).
 *
 * ```
 * # comment
 * name: English (QWERTY)
 * locale: en-US
 * script: latin
 * kind: letters            letters | symbols1 | symbols2 | numeric | phone   (default letters)
 * dir: ltr                 ltr | rtl                                           (default ltr)
 * lettersLabel: ABC        label of the "back to letters" key                   (default ABC)
 * digits: 1234567890       digits used by the number row                        (default Latin)
 * letters: qwerty...       optional; must equal the letter keys in reading order (separated by spaces if a letter is two
 *                          code points)
 * flick: yes               optional: a flick layout (KeyboardLayout.flick), whose keys' popups are what a flick left, up,
 *                          right and down types
 * ---
 * q[1] w[2] e[3éèê] ...    one row per line, keys separated by white space
 * {shift}*1.5 z x c {delete}*1.5
 * ```
 *
 * Key syntax: `base [ '^' shifted ] [ '[' popups ']' ] [ '*' weight ]`.
 *  - base is one character, or `{kind}` / `{kind:arg}` with kind one of
 *    shift, delete, enter, space, lang, comma[:char], period[:char], layer:(letters|symbols|symbols2), text:STRING, gap[:weight];
 *  - `^X` gives the character typed while shift is on when it is not simply the upper case (Devanagari etc.);
 *  - popups are the characters offered on long press, one per character, `{abc}` for a longer string. A first popup that is an
 *    ASCII digit on a letter key becomes the corner hint; with other popups present it is moved to the end of the list;
 *  - a backslash escapes the next character (`\{ \[ \] \* \^ \# \\`), which is how those characters become keys.
 * A line whose first character is `#` is a comment; empty lines are ignored.
 */
object LayoutParser {
    private const val SEPARATOR = "---"

    fun parse(id: String, source: String): KeyboardLayout {
        val lines = source.replace("\r\n", "\n").split('\n')
        val header = LinkedHashMap<String, String>()
        var rowsStart = -1
        for ((i, raw) in lines.withIndex()) {
            val line = raw.trim()
            if (line == SEPARATOR) {
                rowsStart = i + 1
                break
            }
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon <= 0) throw LayoutParseException(i + 1, "expected 'name: value' or '---', got '$line'")
            header[line.substring(0, colon).trim()] = line.substring(colon + 1).trim()
        }
        if (rowsStart < 0) throw LayoutParseException(0, "missing '---' line before the rows")
        val known = setOf("name", "locale", "script", "kind", "dir", "lettersLabel", "digits", "letters", "flick")
        header.keys.firstOrNull { it !in known }?.let { throw LayoutParseException(0, "unknown header '$it'") }

        val kindId = header["kind"] ?: "letters"
        val kind = LayerKind.fromId(kindId) ?: throw LayoutParseException(0, "unknown kind '$kindId'")
        val name = header["name"] ?: throw LayoutParseException(0, "missing 'name'")
        val locale = header["locale"] ?: ""
        if (kind == LayerKind.LETTERS && locale.isEmpty()) throw LayoutParseException(0, "a letters layout needs a 'locale'")
        val rtl = when (header["dir"] ?: "ltr") {
            "ltr" -> false
            "rtl" -> true
            else -> throw LayoutParseException(0, "dir must be ltr or rtl")
        }
        val lettersLabel = header["lettersLabel"] ?: "ABC"
        val digits = header["digits"] ?: KeyboardLayout.DEFAULT_DIGITS
        if (digits.codePointCount(0, digits.length) != 10) throw LayoutParseException(0, "digits must be exactly 10 characters")
        val javaLocale = if (locale.isEmpty()) Locale.ROOT else Locale.forLanguageTag(locale)
        val ctx = Context(javaLocale, lettersLabel)

        val rows = ArrayList<RowDef>()
        for (i in rowsStart until lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val keys = tokenize(line).map { parseKey(it, i + 1, ctx) }
            if (keys.none { it.type != KeyType.GAP }) throw LayoutParseException(i + 1, "row has no keys")
            rows += RowDef(keys)
        }
        if (rows.isEmpty()) throw LayoutParseException(0, "no rows")

        val derived = rows.flatMap { r -> r.keys.filter { it.type == KeyType.LETTER }.map { it.text } }
        // one letter per code point; with spaces, one letter per word (a letter of two code points: Bengali য় is য and ়)
        val declared = header["letters"]?.let { h -> if (h.any { it.isWhitespace() }) h.split(Regex("\\s+")).filter { it.isNotEmpty() } else codePoints(h) }
        if (declared != null && declared != derived) {
            throw LayoutParseException(0, "'letters' header does not match the letter keys (expected ${derived.joinToString("")})")
        }
        val flick = when (header["flick"] ?: "no") {
            "no" -> false
            "yes" -> true
            else -> throw LayoutParseException(0, "flick must be yes or no")
        }
        return KeyboardLayout(id, name, locale, header["script"] ?: "", kind, rtl, lettersLabel, digits, derived, rows, flick)
    }

    private class Context(val locale: Locale, val lettersLabel: String)

    private fun codePoints(s: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            out += String(Character.toChars(cp))
            i += Character.charCount(cp)
        }
        return out
    }

    /** Splits a row into key tokens at unescaped white space (white space inside `[]`/`{}` groups is not allowed). */
    private fun tokenize(line: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '\\' && i + 1 < line.length -> {
                    cur.append(c).append(line[i + 1])
                    i += 2
                    continue
                }
                c.isWhitespace() -> if (cur.isNotEmpty()) {
                    out += cur.toString()
                    cur.setLength(0)
                }
                else -> cur.append(c)
            }
            i++
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    private class Cursor(val s: String) {
        var i = 0
        val atEnd get() = i >= s.length
        fun peek(): Char = s[i]
        /** One character, together with any combining marks that follow it (so "य़" written as base + nukta is one unit). */
        fun nextCodePoint(): String {
            val start = i
            i += Character.charCount(s.codePointAt(i))
            while (i < s.length && isMark(s.codePointAt(i))) i += Character.charCount(s.codePointAt(i))
            return s.substring(start, i)
        }

        /** Reads up to the closing [close] (consumed), resolving escapes. */
        fun readUntil(close: Char, line: Int): String {
            val sb = StringBuilder()
            while (!atEnd) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    sb.append(s[i + 1])
                    i += 2
                } else if (c == close) {
                    i++
                    return sb.toString()
                } else {
                    sb.append(c)
                    i++
                }
            }
            throw LayoutParseException(line, "missing '$close' in '$s'")
        }

        /** Like [readUntil] but keeps escapes, for `{kind:arg}` where only the arg is unescaped later. */
        fun readGroupRaw(close: Char, line: Int): String {
            val start = i
            while (!atEnd) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) i += 2
                else if (c == close) {
                    val raw = s.substring(start, i)
                    i++
                    return raw
                } else i++
            }
            throw LayoutParseException(line, "missing '$close' in '$s'")
        }
    }

    private fun unescape(raw: String): String {
        if ('\\' !in raw) return raw
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            if (raw[i] == '\\' && i + 1 < raw.length) {
                sb.append(raw[i + 1])
                i += 2
            } else sb.append(raw[i++])
        }
        return sb.toString()
    }

    private fun parseKey(token: String, line: Int, ctx: Context): KeyDef {
        val cur = Cursor(token)
        var kind: String? = null
        var arg: String? = null
        var baseChar: String? = null
        when (cur.peek()) {
            '{' -> {
                cur.i++
                val raw = cur.readGroupRaw('}', line)
                val colon = raw.indexOf(':')
                kind = if (colon < 0) raw else raw.substring(0, colon)
                arg = if (colon < 0) null else unescape(raw.substring(colon + 1))
            }
            '\\' -> {
                cur.i++
                if (cur.atEnd) throw LayoutParseException(line, "dangling backslash in '$token'")
                baseChar = cur.nextCodePoint()
            }
            '[', ']', '*', '^', '}' -> throw LayoutParseException(line, "'${cur.peek()}' must be escaped when it is a key, in '$token'")
            else -> baseChar = cur.nextCodePoint()
        }
        var shifted: String? = null
        var popups: List<String> = emptyList()
        var weight: Float? = null
        while (!cur.atEnd) {
            when (cur.peek()) {
                '^' -> {
                    cur.i++
                    if (cur.atEnd) throw LayoutParseException(line, "'^' needs a character in '$token'")
                    shifted = when (cur.peek()) {
                        '{' -> { cur.i++; cur.readUntil('}', line) }
                        '\\' -> { cur.i++; cur.nextCodePoint() }
                        else -> cur.nextCodePoint()
                    }
                }
                '[' -> {
                    cur.i++
                    popups = readPopups(cur, line)
                }
                '*' -> {
                    cur.i++
                    val num = token.substring(cur.i)
                    weight = num.toFloatOrNull()?.takeIf { it > 0f } ?: throw LayoutParseException(line, "bad weight '$num' in '$token'")
                    cur.i = token.length
                }
                else -> throw LayoutParseException(line, "unexpected '${cur.peek()}' in '$token'")
            }
        }

        if (baseChar != null) return typingKey(baseChar, shifted, popups, weight ?: 1f, ctx)
        if (shifted != null) throw LayoutParseException(line, "'^' only applies to character keys, in '$token'")
        if (popups.isNotEmpty() && kind !in setOf("comma", "period", "text")) {
            throw LayoutParseException(line, "popups are not supported on {$kind}")
        }
        return when (kind) {
            "shift" -> KeyDef.special(KeyType.SHIFT, weight ?: 1.5f)
            "delete" -> KeyDef.special(KeyType.DELETE, weight ?: 1.5f)
            "enter" -> KeyDef.special(KeyType.ENTER, weight ?: 1.5f)
            "space" -> KeyDef.special(KeyType.SPACE, weight ?: 4f)
            "lang" -> KeyDef.special(KeyType.LANGUAGE_SWITCH, weight ?: 1f)
            "comma" -> punctuation(KeyType.COMMA, arg ?: ",", popups, weight ?: 1f)
            "period" -> punctuation(KeyType.PERIOD, arg ?: ".", popups, weight ?: 1f)
            "text" -> {
                val text = arg?.takeIf { it.isNotEmpty() } ?: throw LayoutParseException(line, "{text:...} needs a string")
                KeyDef.text(KeyType.TEXT, text, weight ?: 1f, popups)
            }
            "gap" -> KeyDef.gap(weight ?: arg?.toFloatOrNull()?.takeIf { it > 0f } ?: 0.5f)
            "layer" -> {
                val target = when (arg) {
                    "letters" -> LayerKind.LETTERS
                    "symbols", "symbols1" -> LayerKind.SYMBOLS1
                    "symbols2" -> LayerKind.SYMBOLS2
                    else -> throw LayoutParseException(line, "unknown layer '$arg'")
                }
                val label = when (target) {
                    LayerKind.LETTERS -> ctx.lettersLabel
                    LayerKind.SYMBOLS1 -> "?123"
                    else -> "=\\<"
                }
                KeyDef.special(KeyType.LAYER_SWITCH, weight ?: 1.5f, target, label)
            }
            else -> throw LayoutParseException(line, "unknown key '{$kind}'")
        }
    }

    private fun readPopups(cur: Cursor, line: Int): List<String> {
        val out = ArrayList<String>()
        while (true) {
            if (cur.atEnd) throw LayoutParseException(line, "missing ']' in '${cur.s}'")
            when (cur.peek()) {
                ']' -> { cur.i++; return out }
                '{' -> { cur.i++; out += cur.readUntil('}', line) }
                '\\' -> {
                    cur.i++
                    if (cur.atEnd) throw LayoutParseException(line, "dangling backslash in '${cur.s}'")
                    out += cur.nextCodePoint()
                }
                else -> out += cur.nextCodePoint()
            }
        }
    }

    private fun isMark(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }

    private fun isLetterLike(cp: Int): Boolean {
        if (Character.isLetter(cp)) return true
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }
    }

    /** Upper-cases [s] unless that changes the number of characters (like the German sharp s) or does nothing useful. */
    private fun shift(s: String, locale: Locale): String {
        val up = s.uppercase(locale)
        return if (up.codePointCount(0, up.length) == s.codePointCount(0, s.length)) up else s
    }

    private fun typingKey(base: String, shifted: String?, written: List<String>, weight: Float, ctx: Context): KeyDef {
        val cp = base.codePointAt(0)
        val type = if (isLetterLike(cp)) KeyType.LETTER else KeyType.TEXT
        val shiftedText = shifted ?: if (type == KeyType.LETTER) shift(base, ctx.locale) else base
        // A layout writes the digit of a top-row key first (`e[3éèê]`) and it is shown as the key's corner hint. In the popup
        // it goes last when the key has accents: the first entry is what a long press and release types, and holding "e"
        // must give an accent, not a "3" (a swipe down on the key types the digit).
        val first = written.firstOrNull()
        val hint = if (first != null && first.length == 1 && first[0] in '0'..'9' && !(base[0] in '0'..'9')) first else null
        val popups = if (hint != null && written.size > 1) written.drop(1) + hint else written
        val shiftedPopups = if (shifted != null) popups else popups.map { shift(it, ctx.locale) }
        return KeyDef(type, displayLabel(base), base, displayLabel(shiftedText), shiftedText, popups, shiftedPopups, weight, null, hint)
    }

    /** Combining marks (Devanagari vowel signs and the like) are drawn on a dotted circle so they are visible on a key. */
    private fun displayLabel(s: String): String {
        val cp = s.codePointAt(0)
        val mark = when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }
        return if (mark) "\u25CC$s" else s
    }

    private fun punctuation(type: KeyType, text: String, popups: List<String>, weight: Float): KeyDef =
        KeyDef.text(type, text, weight, popups)
}
