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

    /**
     * The files of the "Emoji in your languages" downloads (assets/emojipacks.tsv): on disk beside the APK's, but not in the
     * APK, so [DiskSource] leaves them out unless a test asks for them (a phone without the download is Kaon 0.1.37).
     */
    val packFiles: Set<String> by lazy {
        File("src/main/assets/emojipacks.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("release\t") }
            .map { it.split('\t').last().substringAfterLast('/') }.toSet()
    }

    /** Serves the real files from disk: those of the APK, and with [packs] those of the emoji downloads too; [extra] wins over both. */
    class DiskSource(private val extra: Map<String, String> = emptyMap(), hide: Set<String> = emptySet(), packs: Boolean = false) : EmojiSource {
        private val hide = if (packs) hide else hide + (packFiles - extra.keys)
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
