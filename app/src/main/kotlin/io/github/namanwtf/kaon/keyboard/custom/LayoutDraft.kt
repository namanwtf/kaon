package io.github.namanwtf.kaon.keyboard.custom

import java.util.Locale

/** What a key of a layout being edited is. [token] is how it is written in a layout file (null: a character key). */
enum class DraftKind(val token: String?, val defaultWidth: Float) {
    CHARACTER(null, 1f),
    GAP("gap", 0.5f),
    SHIFT("shift", 1.5f),
    DELETE("delete", 1.5f),
    ENTER("enter", 1.5f),
    SPACE("space", 4f),
    LANGUAGE("lang", 1f),
    COMMA("comma", 1f),
    PERIOD("period", 1f),
    SYMBOLS("layer:symbols", 1.5f);

    /** Keys that do something other than type a character: the editor keeps them (it can change their width only). */
    val isSpecial: Boolean get() = this != CHARACTER && this != GAP
}

/**
 * One key of a [LayoutDraft].
 *
 * @property main for [DraftKind.CHARACTER] the character typed (one character, with any combining marks); for
 *   [DraftKind.COMMA] and [DraftKind.PERIOD] the character instead of "," or "." ("" for the usual one); "" otherwise
 * @property shifted the character typed with shift when it is not simply the capital of [main] (InScript), or null
 * @property popups the long-press characters as the layout writes them (a top-row digit first: it is shown as the corner hint)
 * @property width the width relative to the row, or null for the kind's usual width ([DraftKind.defaultWidth])
 */
data class DraftKey(
    val kind: DraftKind,
    val main: String = "",
    val shifted: String? = null,
    val popups: List<String> = emptyList(),
    val width: Float? = null,
) {
    val effectiveWidth: Float get() = width ?: kind.defaultWidth

    companion object {
        fun character(main: String, popups: List<String> = emptyList(), width: Float? = null, shifted: String? = null) =
            DraftKey(DraftKind.CHARACTER, main, shifted, popups, width)
    }
}

/**
 * A custom layout as the user edits it: a name, the built-in layout it was copied from ([base], whose language, script,
 * direction and digits it keeps) and its rows of keys. Immutable: every edit returns a new draft. Pure.
 */
data class LayoutDraft(val name: String, val base: String, val rows: List<List<DraftKey>>) {

    /** The rows in the layout file syntax (the rows part of `assets/layouts/<id>.layout`), one line per row. */
    fun rowsText(): String = rows.joinToString("\n") { row -> row.joinToString(" ") { DraftTokens.format(it) } }

    fun renamed(name: String) = copy(name = name)

    fun withKey(row: Int, index: Int, key: DraftKey) = editRow(row) { it[index] = key }

    fun insertKey(row: Int, index: Int, key: DraftKey) = editRow(row) { it.add(index.coerceIn(0, it.size), key) }

    /** Removes a character key or a gap; the special keys (shift, space, enter ...) stay. */
    fun removeKey(row: Int, index: Int): LayoutDraft {
        if (rows[row][index].kind.isSpecial) return this
        return editRow(row) { it.removeAt(index) }
    }

    /** Moves a key [delta] places along its row (clamped). */
    fun moveKey(row: Int, index: Int, delta: Int): LayoutDraft {
        val to = (index + delta).coerceIn(0, rows[row].size - 1)
        if (to == index) return this
        return editRow(row) { it.add(to, it.removeAt(index)) }
    }

    /** Adds an empty row of one key under [after] (-1: at the top). */
    fun insertRow(after: Int, key: DraftKey): LayoutDraft {
        val next = rows.toMutableList()
        next.add((after + 1).coerceIn(0, rows.size), listOf(key))
        return copy(rows = next)
    }

    /** Removes a row that holds no special key. */
    fun removeRow(row: Int): LayoutDraft {
        if (rows[row].any { it.kind.isSpecial }) return this
        return copy(rows = rows.filterIndexed { i, _ -> i != row })
    }

    /** True if the first row is a number row: only the digit keys of [digits] (the base layout's digits). */
    fun hasNumberRow(digits: String): Boolean {
        val set = digitList(digits).toSet()
        val first = rows.firstOrNull() ?: return false
        return first.isNotEmpty() && first.all { it.kind == DraftKind.CHARACTER && it.main in set }
    }

    /**
     * Puts a number row of [digits] on top, as Kaon's "Number row" setting does: the digits leave the long-press lists of the
     * keys below (they would be on the keyboard twice). Nothing if there is one already.
     */
    fun withNumberRow(digits: String): LayoutDraft {
        if (hasNumberRow(digits)) return this
        val list = digitList(digits)
        val stripped = rows.map { row -> row.map { k -> if (k.popups.any { it in list }) k.copy(popups = k.popups.filter { it !in list }) else k } }
        return copy(rows = listOf(list.map { DraftKey.character(it) }) + stripped)
    }

    /** Takes the number row away (the digits do not come back on the long press; add them there if wanted). */
    fun withoutNumberRow(digits: String): LayoutDraft = if (hasNumberRow(digits)) copy(rows = rows.drop(1)) else this

    private inline fun editRow(row: Int, edit: (MutableList<DraftKey>) -> Unit): LayoutDraft {
        val next = rows.toMutableList()
        next[row] = rows[row].toMutableList().also(edit)
        return copy(rows = next)
    }

    companion object {
        fun digitList(digits: String): List<String> = digits.codePoints().toArray().map { String(Character.toChars(it)) }

        /** Reads the rows of a layout file ([rowsText] or the rows of a built-in layout). Throws [DraftFormatException]. */
        fun parseRows(name: String, base: String, rowsText: String): LayoutDraft {
            val rows = ArrayList<List<DraftKey>>()
            for ((i, raw) in rowsText.replace("\r\n", "\n").split('\n').withIndex()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                rows += DraftTokens.tokenize(line).map { DraftTokens.parse(it, i + 1) }
            }
            return LayoutDraft(name, base, rows)
        }

        /**
         * A copy of the built-in layout whose file text is [layoutText] (an `assets/layouts/<id>.layout` file), named [name]. Throws
         * [DraftFormatException] when it uses a key a custom layout cannot have (none of the language layouts do).
         */
        fun copyOf(base: String, layoutText: String, name: String): LayoutDraft {
            val lines = layoutText.replace("\r\n", "\n").split('\n')
            val at = lines.indexOfFirst { it.trim() == "---" }
            if (at < 0) throw DraftFormatException(0, "no rows")
            return parseRows(name, base, lines.drop(at + 1).joinToString("\n"))
        }
    }
}

class DraftFormatException(val line: Int, message: String) : Exception(if (line > 0) "line $line: $message" else message)

/**
 * The key syntax of Kaon's layout files (see `LayoutParser`), read into [DraftKey]s and written back. Only what a language layout
 * uses is accepted: character keys (with a shifted form, long-press characters and a width), gaps, and the keys shift, delete,
 * enter, space, the globe, comma, period and the symbols page. Text keys (`{text:...}`) and other pages are refused.
 */
object DraftTokens {
    private const val ESCAPE_KEY = "{}[]*^\\#"
    private const val ESCAPE_POPUP = "{}[]\\"

    /** Splits a row into key tokens at unescaped white space, as `LayoutParser` does. */
    fun tokenize(line: String): List<String> {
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

    /** One key token. Throws [DraftFormatException] (with [line]) for anything `LayoutParser` would refuse or a custom layout cannot have. */
    fun parse(token: String, line: Int = 0): DraftKey {
        val cur = Cursor(token, line)
        var kind = DraftKind.CHARACTER
        var main = ""
        var width: Float? = null
        when (cur.peek()) {
            '{' -> {
                cur.i++
                val raw = cur.readGroupRaw('}')
                val colon = raw.indexOf(':')
                val name = if (colon < 0) raw else raw.substring(0, colon)
                val arg = if (colon < 0) null else unescape(raw.substring(colon + 1))
                kind = when (name) {
                    "shift" -> DraftKind.SHIFT
                    "delete" -> DraftKind.DELETE
                    "enter" -> DraftKind.ENTER
                    "space" -> DraftKind.SPACE
                    "lang" -> DraftKind.LANGUAGE
                    "comma" -> DraftKind.COMMA
                    "period" -> DraftKind.PERIOD
                    "gap" -> DraftKind.GAP
                    "layer" -> if (arg == "symbols" || arg == "symbols1") DraftKind.SYMBOLS else cur.fail("only {layer:symbols} can be on a letters layout")
                    else -> cur.fail("the key {$name} is not available in a custom layout")
                }
                when (kind) {
                    DraftKind.COMMA, DraftKind.PERIOD -> if (arg != null) {
                        if (arg.isEmpty()) cur.fail("{$name:} needs a character")
                        main = arg
                    }
                    DraftKind.GAP -> if (arg != null) width = width(arg) ?: cur.fail("bad gap width '$arg'")
                    DraftKind.SYMBOLS -> {}
                    else -> if (arg != null) cur.fail("{$name} takes no argument")
                }
            }
            '\\' -> {
                cur.i++
                if (cur.atEnd) cur.fail("dangling backslash")
                main = cur.nextGrapheme()
            }
            '[', ']', '*', '^', '}' -> cur.fail("'${cur.peek()}' must be escaped when it is a key")
            else -> main = cur.nextGrapheme()
        }
        var shifted: String? = null
        var popups: List<String> = emptyList()
        while (!cur.atEnd) {
            when (cur.peek()) {
                '^' -> {
                    cur.i++
                    if (cur.atEnd) cur.fail("'^' needs a character")
                    if (kind != DraftKind.CHARACTER) cur.fail("'^' only applies to character keys")
                    if (shifted != null) cur.fail("two shifted characters")
                    shifted = when (cur.peek()) {
                        '{' -> { cur.i++; cur.readUntil('}') }
                        '\\' -> { cur.i++; if (cur.atEnd) cur.fail("dangling backslash"); cur.nextGrapheme() }
                        else -> cur.nextGrapheme()
                    }
                }
                '[' -> {
                    cur.i++
                    if (kind != DraftKind.CHARACTER && kind != DraftKind.COMMA && kind != DraftKind.PERIOD) cur.fail("this key has no long-press characters")
                    if (popups.isNotEmpty()) cur.fail("two long-press lists")
                    popups = readPopups(cur)
                }
                '*' -> {
                    cur.i++
                    val num = token.substring(cur.i)
                    width = width(num) ?: cur.fail("bad width '$num'")
                    cur.i = token.length
                }
                else -> cur.fail("unexpected '${cur.peek()}'")
            }
        }
        return DraftKey(kind, main, shifted, popups, width)
    }

    /** The token of [key]: `parse(format(key)) == key` for every key [parse] can return. */
    fun format(key: DraftKey): String {
        val sb = StringBuilder()
        when (key.kind) {
            DraftKind.CHARACTER -> {
                if (key.main.isNotEmpty() && key.main[0] in ESCAPE_KEY) sb.append('\\')
                sb.append(key.main)
                key.shifted?.let { s ->
                    sb.append('^')
                    if (isOneGrapheme(s)) {
                        if (s[0] in ESCAPE_KEY) sb.append('\\')
                        sb.append(s)
                    } else {
                        sb.append('{').append(escapeAll(s, "}\\")).append('}')
                    }
                }
            }
            DraftKind.GAP -> sb.append(if (key.width != null) "{gap:${number(key.width)}}" else "{gap}")
            DraftKind.COMMA, DraftKind.PERIOD -> {
                sb.append('{').append(key.kind.token)
                if (key.main.isNotEmpty()) sb.append(':').append(escapeAll(key.main, "}\\"))
                sb.append('}')
            }
            else -> sb.append('{').append(key.kind.token).append('}')
        }
        if (key.popups.isNotEmpty()) {
            sb.append('[')
            for (p in key.popups) {
                // a lone mark is braced: bare, it would join the character before it
                if (isOneGrapheme(p) && !isMark(p.codePointAt(0))) {
                    if (p[0] in ESCAPE_POPUP) sb.append('\\')
                    sb.append(p)
                } else {
                    sb.append('{').append(escapeAll(p, "}\\")).append('}')
                }
            }
            sb.append(']')
        }
        if (key.width != null && key.kind != DraftKind.GAP) sb.append('*').append(number(key.width))
        return sb.toString()
    }

    /** A plain decimal width above 0 ("1.5", "2", ".25"; not "1.5f", "1e1", "0x1p0", "NaN"), or null. */
    private fun width(s: String): Float? = s.takeIf { WIDTH.matches(it) }?.toFloat()?.takeIf { it > 0f }

    private val WIDTH = Regex("[0-9]{1,3}(\\.[0-9]{1,4})?|\\.[0-9]{1,4}")

    /** A width as written in a file: "1.5", "2", "0.25". */
    fun number(f: Float): String {
        val s = String.format(Locale.ROOT, "%.2f", f).trimEnd('0').trimEnd('.')
        return if (s.isEmpty() || s == "-0") "0" else s
    }

    /** True if [s] is one character with any combining marks after it (one key label). */
    fun isOneGrapheme(s: String): Boolean = s.isNotEmpty() && Cursor(s, 0).let { it.nextGrapheme(); it.atEnd }

    /** The characters of [s], each with the combining marks that follow it. */
    fun graphemes(s: String): List<String> {
        val out = ArrayList<String>()
        val c = Cursor(s, 0)
        while (!c.atEnd) out += c.nextGrapheme()
        return out
    }

    private fun escapeAll(s: String, chars: String): String {
        if (s.none { it in chars }) return s
        val sb = StringBuilder()
        for (c in s) {
            if (c in chars) sb.append('\\')
            sb.append(c)
        }
        return sb.toString()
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

    private fun readPopups(cur: Cursor): List<String> {
        val out = ArrayList<String>()
        while (true) {
            if (cur.atEnd) cur.fail("missing ']'")
            when (cur.peek()) {
                ']' -> { cur.i++; return out }
                '{' -> { cur.i++; out += cur.readUntil('}') }
                '\\' -> {
                    cur.i++
                    if (cur.atEnd) cur.fail("dangling backslash")
                    out += cur.nextGrapheme()
                }
                else -> out += cur.nextGrapheme()
            }
        }
    }

    private class Cursor(val s: String, val line: Int) {
        var i = 0
        val atEnd get() = i >= s.length
        fun peek(): Char = s[i]
        fun fail(message: String): Nothing = throw DraftFormatException(line, "$message in '$s'")

        fun nextGrapheme(): String {
            val start = i
            i += Character.charCount(s.codePointAt(i))
            while (i < s.length && isMark(s.codePointAt(i))) i += Character.charCount(s.codePointAt(i))
            return s.substring(start, i)
        }

        fun readUntil(close: Char): String {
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
            fail("missing '$close'")
        }

        fun readGroupRaw(close: Char): String {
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
            fail("missing '$close'")
        }
    }

    internal fun isMark(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }
}
