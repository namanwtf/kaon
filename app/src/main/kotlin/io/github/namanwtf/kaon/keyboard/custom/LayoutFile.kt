package io.github.namanwtf.kaon.keyboard.custom

import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.LayoutParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * The file of a custom layout: what is kept on the phone for each one, and what is shared or imported. A small UTF-8 text file
 * in the format of Kaon's own layouts (`assets/layouts/<id>.layout`), with three header lines of its own:
 *
 * ```
 * # Kaon keyboard layout
 * kaon-layout: 1
 * name: My English
 * base: en_qwerty
 * ---
 * q[1] w[2] e[3éèêëē] r[4] t[5] y[6] u[7] i[8] o[9] p[0]
 * {gap:0.5} a s d f g h j k l {gap:0.5}
 * {shift}*1.5 z x c v b n m {delete}*1.5
 * {layer:symbols} {lang} {comma} {space} {period}[,?!] {enter}
 * ```
 *
 * `base` names the built-in layout it was made from: its language (dictionary, suggestions, swipe words, spell checking,
 * transliteration), script, writing direction and digits are the base's and cannot be set by the file. The rows use the key
 * syntax of [DraftTokens]. Reading is strict ([read], [parse]): at most [LayoutLimits.MAX_FILE_BYTES] bytes, valid UTF-8, no
 * control characters, only these headers, at most [LayoutLimits.MAX_LINES] lines, and only the keys a language layout has;
 * anything else refuses the whole file. Nothing in a file is ever run: it is data that becomes key labels. See
 * docs/MULTILANGUAGE.md, "Your own layouts".
 */
object LayoutFile {
    const val FORMAT_KEY = "kaon-layout"
    const val VERSION = 1

    /** The extension of a layout file (a plain text file, so that any app can show or send it). */
    const val EXTENSION = ".txt"

    sealed class Result {
        data class Read(val draft: LayoutDraft) : Result()
        data class Refused(val reason: Reason, val line: Int = 0) : Result()
    }

    /**
     * Why a file is refused: [NOT_A_LAYOUT] (too big, not text, not a Kaon layout, or a header missing), [NEWER] (a newer format
     * or a base layout this version does not have), [BAD_LINE] (a header or a row that cannot be read, or too many rows; the
     * line is given).
     */
    enum class Reason { NOT_A_LAYOUT, NEWER, BAD_LINE }

    /** The file text of [draft]. */
    fun write(draft: LayoutDraft): String = buildString {
        append("# Kaon keyboard layout (format: docs/MULTILANGUAGE.md, \"Your own layouts\")\n")
        append(FORMAT_KEY).append(": ").append(VERSION).append('\n')
        append("name: ").append(oneLine(draft.name)).append('\n')
        append("base: ").append(draft.base).append('\n')
        append("---\n")
        append(draft.rowsText()).append('\n')
    }

    /**
     * Reads a file from [input], at most [LayoutLimits.MAX_FILE_BYTES] bytes (a longer one is refused without reading the rest).
     * [isBase] tells the ids of the built-in language layouts.
     */
    fun read(input: InputStream, isBase: (String) -> Boolean): Result {
        val bytes = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            bytes.write(buf, 0, n)
            if (bytes.size() > LayoutLimits.MAX_FILE_BYTES) return Result.Refused(Reason.NOT_A_LAYOUT)
        }
        val text = decode(bytes.toByteArray()) ?: return Result.Refused(Reason.NOT_A_LAYOUT)
        return parse(text, isBase)
    }

    /** Strict UTF-8, or null. */
    fun decode(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    /** Reads the text of a file. [isBase] tells the ids of the built-in language layouts. */
    fun parse(source: String, isBase: (String) -> Boolean): Result {
        if (source.length > LayoutLimits.MAX_FILE_BYTES) return Result.Refused(Reason.NOT_A_LAYOUT)
        val text = source.removePrefix("\uFEFF")
        // tabs and line ends only: no other control character anywhere, no lone surrogate
        if (text.any { (it < ' ' && it != '\n' && it != '\r' && it != '\t') || it == '\u007F' }) return Result.Refused(Reason.NOT_A_LAYOUT)
        if (text.codePoints().anyMatch { Character.getType(it) == Character.SURROGATE.toInt() }) return Result.Refused(Reason.NOT_A_LAYOUT)
        val lines = text.replace("\r\n", "\n").split('\n')
        if (lines.size > LayoutLimits.MAX_LINES + 1) return Result.Refused(Reason.NOT_A_LAYOUT)
        lines.indexOfFirst { it.length > LayoutLimits.MAX_LINE_CHARS }.takeIf { it >= 0 }?.let { return Result.Refused(Reason.NOT_A_LAYOUT, it + 1) }

        val header = HashMap<String, String>()
        var rowsAt = -1
        for ((i, raw) in lines.withIndex()) {
            val line = raw.trim()
            if (line == "---") {
                rowsAt = i + 1
                break
            }
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon <= 0) return Result.Refused(if (header.isEmpty()) Reason.NOT_A_LAYOUT else Reason.BAD_LINE, i + 1)
            val key = line.substring(0, colon).trim()
            if (key !in HEADERS) return Result.Refused(if (header.isEmpty()) Reason.NOT_A_LAYOUT else Reason.BAD_LINE, i + 1)
            if (header.put(key, line.substring(colon + 1).trim()) != null) return Result.Refused(Reason.BAD_LINE, i + 1)
        }
        val version = header[FORMAT_KEY] ?: return Result.Refused(Reason.NOT_A_LAYOUT)
        val v = version.toIntOrNull() ?: return Result.Refused(Reason.NOT_A_LAYOUT)
        if (v > VERSION) return Result.Refused(Reason.NEWER)
        if (v < 1) return Result.Refused(Reason.NOT_A_LAYOUT)
        if (rowsAt < 0) return Result.Refused(Reason.NOT_A_LAYOUT)
        val name = header["name"] ?: return Result.Refused(Reason.NOT_A_LAYOUT)
        val base = header["base"] ?: return Result.Refused(Reason.NOT_A_LAYOUT)
        if (CustomLayoutIds.isCustom(base)) return Result.Refused(Reason.NOT_A_LAYOUT)
        if (!isBase(base)) return Result.Refused(Reason.NEWER)

        val rows = ArrayList<List<DraftKey>>()
        for (i in rowsAt until lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if (rows.size >= LayoutLimits.MAX_ROWS) return Result.Refused(Reason.BAD_LINE, i + 1)
            val tokens = DraftTokens.tokenize(line)
            // a generous bound before any key is read (gaps included); the exact limits are LayoutRules'
            if (tokens.size > LayoutLimits.MAX_KEYS_PER_ROW * 2) return Result.Refused(Reason.BAD_LINE, i + 1)
            rows += try {
                tokens.map { DraftTokens.parse(it, i + 1) }
            } catch (e: DraftFormatException) {
                return Result.Refused(Reason.BAD_LINE, i + 1)
            }
        }
        return Result.Read(LayoutDraft(name, base, rows))
    }

    private val HEADERS = setOf(FORMAT_KEY, "name", "base")

    private fun oneLine(s: String) = s.replace(Regex("[\\r\\n]+"), " ").trim()
}

/** Turns a custom layout into the layout the keyboard draws: its rows with the base layout's language, script and digits. Pure. */
object CustomLayoutCompiler {
    /** The text `LayoutParser` reads for [draft] made from [base]. */
    fun layoutText(draft: LayoutDraft, base: KeyboardLayout): String = buildString {
        append("name: ").append(draft.name.replace(Regex("[\\r\\n]+"), " ").trim()).append('\n')
        append("locale: ").append(base.locale).append('\n')
        append("script: ").append(base.script).append('\n')
        append("dir: ").append(if (base.rtl) "rtl" else "ltr").append('\n')
        append("lettersLabel: ").append(base.lettersLabel).append('\n')
        append("digits: ").append(base.digits).append('\n')
        if (base.flick) append("flick: yes\n") // a layout made from the Japanese 12 keys flicks as they do
        append("---\n")
        append(draft.rowsText()).append('\n')
    }

    /** The layout of [draft] with the id [id], or null when it has a problem ([LayoutRules]) or does not parse. */
    fun compile(id: String, draft: LayoutDraft, base: KeyboardLayout?): KeyboardLayout? {
        if (base == null || LayoutRules.validate(draft, base).isNotEmpty()) return null
        return parse(id, draft, base)
    }

    /** The layout of [draft] as it stands, problems or not (the editor's preview), or null if the keyboard could not read it. */
    fun parse(id: String, draft: LayoutDraft, base: KeyboardLayout): KeyboardLayout? =
        runCatching { LayoutParser.parse(id, layoutText(draft, base)) }.getOrNull()
}
