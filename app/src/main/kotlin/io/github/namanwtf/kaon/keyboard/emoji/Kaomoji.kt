package io.github.namanwtf.kaon.keyboard.emoji

import java.io.BufferedReader
import java.io.IOException
import java.io.Reader

/** One group of the kaomoji tab: [id] names the feeling ("joy", "love"...), [items] are the faces, in the file's order. */
class KaomojiGroup(val id: String, val items: List<String>)

/**
 * The kaomoji of the emoji panel's kaomoji tab: `assets/emoji/kaomoji.txt`, a list written for Kaon (CC0 1.0, see the
 * file's header and docs/EMOJI.md), grouped by feeling. Format: the line `kaon-kaomoji 1`, then `=<group>` starts a group
 * and every other line is one kaomoji; comment lines start with `# `.
 */
object Kaomoji {
    const val FILE = "kaomoji.txt"
    private const val MAGIC = "kaon-kaomoji 1"

    /** The groups, in the order the tab shows them; the service gives each a title. */
    val GROUPS = listOf("joy", "love", "hello", "cheer", "shy", "unsure", "surprise", "sad", "angry", "sleepy", "animals")

    fun parse(reader: Reader): List<KaomojiGroup> {
        val br = if (reader is BufferedReader) reader else BufferedReader(reader, 4096)
        var header = false
        val out = ArrayList<KaomojiGroup>()
        var id: String? = null
        var items = ArrayList<String>()
        fun flush() {
            val g = id ?: return
            if (items.isNotEmpty()) out += KaomojiGroup(g, items)
        }
        while (true) {
            val line = br.readLine() ?: break
            if (line.isBlank() || line.startsWith("# ")) continue
            if (!header) {
                if (line != MAGIC) throw IOException("not a kaomoji list: $line")
                header = true
                continue
            }
            if (line.startsWith("=")) {
                flush()
                id = line.substring(1).trim()
                items = ArrayList()
                continue
            }
            if (id == null) throw IOException("kaomoji before the first group")
            items += line
        }
        flush()
        return out
    }

    /** The kaomoji tab's label, and the one used when the fonts lack its "‿" (U+203F). */
    const val TAB = "^‿^"
    const val TAB_PLAIN = "^_^"

    /** The tab's label this phone can draw. */
    fun tabLabel(probe: GlyphProbe): String = if (drawable(TAB, probe, HashMap())) TAB else TAB_PLAIN

    /**
     * The groups with only the kaomoji this phone can draw: every character of each one is asked about once (a kaomoji is
     * many glyphs, not one), the combining accents too ("•̀"), and a kaomoji with any character the fonts lack is left out,
     * so the tab never shows a box.
     */
    fun drawable(groups: List<KaomojiGroup>, probe: GlyphProbe): List<KaomojiGroup> {
        val known = HashMap<Int, Boolean>()
        return groups.mapNotNull { g -> g.items.filter { drawable(it, probe, known) }.takeIf { it.isNotEmpty() }?.let { KaomojiGroup(g.id, it) } }
    }

    private fun drawable(k: String, probe: GlyphProbe, known: HashMap<Int, Boolean>): Boolean {
        var i = 0
        while (i < k.length) {
            val cp = k.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.isWhitespace(cp)) continue
            if (!known.getOrPut(cp) { probe.canDraw(String(Character.toChars(cp))) }) return false
        }
        return true
    }
}
