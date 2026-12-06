package io.github.namanwtf.kaon.keyboard.emoji

import java.io.File
import java.io.InputStream
import java.util.concurrent.Executor

/** The real emoji files of the app, and small stand-ins for the parts that need a phone. */
object EmojiTestSupport {
    private val dir = File("src/main/assets/emoji")

    fun file(name: String) = File(dir, name)

    fun realList(): EmojiList {
        val list = file("emoji.txt").bufferedReader().use { EmojiParser.parseList(it) }
        val names = file("names_en.txt").bufferedReader().use { EmojiParser.parseNames(it) }
        check(list.applyNames(names)) { "names_en.txt does not fit emoji.txt" }
        return list
    }

    fun realIndex(list: EmojiList = realList()): EmojiWordIndex =
        file("suggest_en.txt").bufferedReader().use { EmojiWordIndex.parse(it, list.setHash, list.entries.size) }
            ?: error("suggest_en.txt does not fit emoji.txt")

    /** The emoji at the position of [text] in the list. */
    fun position(list: EmojiList, text: String): Int = (list.find(text) ?: error("not in the list: $text")).index

    val direct = Executor { it.run() }

    /** Serves the real files from disk. */
    class DiskSource(private val extra: Map<String, String> = emptyMap(), private val hide: Set<String> = emptySet()) : EmojiSource {
        override fun has(file: String) = file !in hide && (file in extra || EmojiTestSupport.file(file).isFile)
        override fun open(file: String): InputStream? {
            if (file in hide) return null
            extra[file]?.let { return it.byteInputStream() }
            return EmojiTestSupport.file(file).takeIf { it.isFile }?.inputStream()
        }
    }

    class FakeProbe(private val deny: (String) -> Boolean = { false }) : GlyphProbe {
        var calls = 0
        override fun canDraw(text: String): Boolean {
            calls++
            return !deny(text)
        }
    }

    fun repository(
        probe: GlyphProbe = FakeProbe(),
        cache: File? = null,
        source: EmojiSource = DiskSource(),
    ) = EmojiRepository(source, cache, direct, { it.run() }, probe) { Triple(34, "test-build", "font") }
}
