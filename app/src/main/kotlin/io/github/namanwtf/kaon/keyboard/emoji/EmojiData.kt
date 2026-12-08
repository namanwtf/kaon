package io.github.namanwtf.kaon.keyboard.emoji

import java.io.BufferedReader
import java.io.IOException
import java.io.Reader
import java.security.MessageDigest

/** The nine groups of the panel, in the order they are shown (the names are the ids used in `assets/emoji/emoji.txt`). */
enum class EmojiCategory(val id: String, val tabGlyph: String) {
    SMILEYS("smileys", "😀"),
    PEOPLE("people", "👋"),
    ANIMALS("animals", "🐻"),
    FOOD("food", "🍔"),
    ACTIVITIES("activities", "⚽"),
    TRAVEL("travel", "🚗"),
    OBJECTS("objects", "💡"),
    SYMBOLS("symbols", "🔣"),
    FLAGS("flags", "🏁");

    companion object {
        fun fromId(id: String): EmojiCategory? = entries.firstOrNull { it.id == id }
    }
}

/**
 * One emoji of the list. [text] is the fully qualified sequence (surrogates, joiners and variation selectors intact);
 * [tones] holds the five uniform skin-tone variants (light to dark) or is null when the emoji has none. [name] and
 * [keywords] are in the language of the names file that was loaded; both can be empty when there is none.
 */
class EmojiEntry(
    val index: Int,
    val category: EmojiCategory,
    val text: String,
    val tones: Array<String>?,
    var name: String = "",
    var keywords: List<String> = emptyList(),
    /** The English name and keywords while [name] and [keywords] are in another language (searched too, ranked after them). */
    var altName: String = "",
    var altKeywords: List<String> = emptyList(),
)

/** What `assets/emoji/emoji.txt` holds: every emoji with its category, in panel order. */
class EmojiList(val entries: List<EmojiEntry>, val setHash: String) {
    private val byText: Map<String, EmojiEntry> by lazy {
        val m = HashMap<String, EmojiEntry>(entries.size * 2)
        for (e in entries) {
            m[e.text] = e
            e.tones?.forEach { m[it] = e }
        }
        m
    }

    /** The entry whose base sequence or one of whose skin-tone variants is [text] (a recent emoji, for example), or null. */
    fun find(text: String): EmojiEntry? = byText[text]

    fun inCategory(c: EmojiCategory): List<EmojiEntry> = entries.filter { it.category == c }

    /** Fills names and keywords from a names file (see [parseNames]); false when the file is for another emoji list. */
    fun applyNames(names: ParsedNames): Boolean {
        if (names.count != entries.size || names.hash != setHash || names.lines.size != entries.size) return false
        for (i in entries.indices) {
            entries[i].name = names.lines[i].first
            entries[i].keywords = names.lines[i].second
            entries[i].altName = ""
            entries[i].altKeywords = emptyList()
        }
        return true
    }

    /**
     * Puts the names of another language in front of the English ones already applied: an emoji named there gets that name
     * and keywords, its English ones becoming the second choice of the search; an emoji with an empty line keeps English.
     * False (nothing changed) when the file is for another emoji list.
     */
    fun applyLocalNames(names: ParsedNames): Boolean {
        if (names.count != entries.size || names.hash != setHash || names.lines.size != entries.size) return false
        for (i in entries.indices) {
            val (name, kws) = names.lines[i]
            if (name.isEmpty()) continue
            val e = entries[i]
            e.altName = e.name
            e.altKeywords = e.keywords
            e.name = name
            e.keywords = kws
        }
        return true
    }
}

class ParsedNames(val count: Int, val hash: String, val lines: List<Pair<String, List<String>>>)

/** Reads the data files written by `tools/emoji/build_emoji.py`. Pure Kotlin, so it is tested on the JVM. */
object EmojiParser {
    private const val MAGIC = "kaon-emoji 1"
    private const val VS16 = '️'

    /** Reads `emoji.txt`: `=category` lines and one emoji per line, with the five skin-tone variants after a tab. */
    fun parseList(reader: Reader): EmojiList {
        val br = if (reader is BufferedReader) reader else BufferedReader(reader, 16 * 1024)
        var header = false
        var category: EmojiCategory? = null
        val out = ArrayList<EmojiEntry>(2100)
        val digest = StringBuilder(out.size * 4)
        while (true) {
            val line = br.readLine() ?: break
            // a comment is "# " and a space: the keycap emoji for the number sign starts with a bare #
            if (line.isEmpty() || line.startsWith("# ")) continue
            if (!header) {
                if (line != MAGIC) throw IOException("not an emoji list: $line")
                header = true
                continue
            }
            if (line[0] == '=') {
                category = EmojiCategory.fromId(line.substring(1)) ?: throw IOException("unknown emoji category: $line")
                continue
            }
            val cat = category ?: throw IOException("emoji before the first category")
            val tab = line.indexOf('\t')
            val text = if (tab < 0) line else line.substring(0, tab)
            val tones = if (tab < 0) null else line.substring(tab + 1).split(' ').toTypedArray().also {
                if (it.size != 5 || it.any(String::isEmpty)) throw IOException("an emoji needs five skin tone variants: $line")
            }
            if (out.isNotEmpty()) digest.append('\n')
            digest.append(text)
            out += EmojiEntry(out.size, cat, text, tones)
        }
        if (!header) throw IOException("empty emoji list")
        return EmojiList(out, sha1Prefix(digest.toString()))
    }

    /** Reads a names file: line `set <count> <hash>` then one `name<TAB>keyword|keyword` line per emoji. */
    fun parseNames(reader: Reader): ParsedNames {
        val br = if (reader is BufferedReader) reader else BufferedReader(reader, 16 * 1024)
        var count = -1
        var hash = ""
        val lines = ArrayList<Pair<String, List<String>>>(2100)
        while (true) {
            val line = br.readLine() ?: break
            if (line.isEmpty() && count < 0) continue
            if (line.startsWith("# ")) continue
            if (count < 0) {
                val p = line.split(' ')
                if (p.size != 3 || p[0] != "set") throw IOException("not an emoji names file: $line")
                count = p[1].toIntOrNull() ?: throw IOException("bad count: $line")
                hash = p[2]
                continue
            }
            val tab = line.indexOf('\t')
            val name = if (tab < 0) line else line.substring(0, tab)
            val kw = if (tab < 0 || tab == line.length - 1) emptyList() else line.substring(tab + 1).split('|')
            lines += name to kw
        }
        if (count < 0) throw IOException("empty names file")
        return ParsedNames(count, hash, lines)
    }

    internal fun sha1Prefix(s: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(12)
        for (i in 0 until 6) sb.append("%02x".format(d[i]))
        return sb.toString()
    }
}
