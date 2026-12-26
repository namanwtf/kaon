package io.github.namanwtf.kaon.ui.state

import android.content.Context

/**
 * The attribution text of the keyboard's word lists (`assets/dicts/NOTICE.txt`): the sources and their licences, which
 * must be reachable by the user (CC BY-SA 4.0 and the other terms ask for credit). The settings show it as it is shipped.
 */
object DictionaryNotice {
    const val ASSET = "dicts/NOTICE.txt"

    /** The notice, line breaks reflowed for a narrow screen; a short fallback pointing at the licences if it cannot be read. */
    fun load(context: Context): String = try {
        reflow(context.assets.open(ASSET).use { it.readBytes() }.toString(Charsets.UTF_8))
    } catch (e: java.io.IOException) {
        FALLBACK
    }

    /**
     * The shipped file is wrapped at about 120 columns. Continuation lines (indented, not starting a list item) are joined
     * to the line above so the text wraps to the screen; blank lines, numbered items and "-" items stay as they are.
     */
    fun reflow(raw: String): String {
        val lines = ArrayList<String>()
        for (line in raw.replace("\r\n", "\n").split('\n')) {
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> lines.add("")
                lines.isEmpty() || lines.last().isEmpty() || startsItem(trimmed) -> lines.add(trimmed)
                else -> lines[lines.lastIndex] = lines.last() + " " + trimmed
            }
        }
        return lines.joinToString("\n").trim()
    }

    private fun startsItem(trimmed: String): Boolean =
        trimmed.startsWith("- ") || NUMBERED.matches(trimmed)

    private val NUMBERED = Regex("""\d+\. .*""")

    private const val FALLBACK =
        "The word lists come from wordfreq (CC BY-SA 4.0), Google Books Ngrams, SymSpell (MIT), SCOWL, OpenSubtitles, " +
            "SUBTLEX, Wikipedia and the LDNOOBW list (CC BY 4.0). The full text is in the file assets/dicts/NOTICE.txt " +
            "of the source code: https://github.com/namanwtf/kaon"
}

/**
 * The licence notices of the offline translation engine (`assets/translate/NOTICE.txt`, written from the engine's sources by
 * tools/translate/make_notice.py): every component compiled into it, with its copyright and licence text, and the full
 * texts of the MPL-2.0 and the Apache License 2.0. Shown on the open-source licences screen, as shipped.
 */
object TranslationNotice {
    const val ASSET = "translate/NOTICE.txt"

    /** The notice as shipped (its line breaks kept: licence texts are laid out by line); a pointer to the source if it cannot be read. */
    fun load(context: Context): String = try {
        context.assets.open(ASSET).use { it.readBytes() }.toString(Charsets.UTF_8).trim()
    } catch (e: java.io.IOException) {
        "The translation engine's licences are in its source: https://github.com/mozilla/translations"
    }
}

/** The licence of writing help's engine (llama.cpp, MIT; docs/WRITING_HELP.md): a short text, shown in the licences screen. */
object WritingNotice {
    const val ASSET = "writing/NOTICE.txt"

    fun load(context: Context): String = try {
        context.assets.open(ASSET).use { it.readBytes() }.toString(Charsets.UTF_8).trim()
    } catch (e: java.io.IOException) {
        "The writing help engine is llama.cpp, under the MIT License: https://github.com/ggml-org/llama.cpp"
    }
}
