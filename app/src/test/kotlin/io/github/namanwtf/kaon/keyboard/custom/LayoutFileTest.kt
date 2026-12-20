package io.github.namanwtf.kaon.keyboard.custom

import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.LayoutSource
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The layout file: what is written, and the strict reading of what is imported (limits, characters, headers, keys). */
class LayoutFileTest {
    private val dir = File("src/main/assets/layouts")
    private val assets = object : LayoutSource {
        override fun ids() = dir.listFiles { f -> f.name.endsWith(".layout") }!!.map { it.name.removeSuffix(".layout") }.sorted()
        override fun read(id: String): String? = File(dir, "$id.layout").takeIf { it.exists() }?.readText(Charsets.UTF_8)
    }
    private val bases = LayoutRepository(assets).languageIds.toSet()
    private val isBase: (String) -> Boolean = { it in bases }

    private fun parse(text: String) = LayoutFile.parse(text, isBase)
    private fun refused(text: String): LayoutFile.Reason = assertIs<LayoutFile.Result.Refused>(parse(text), text.take(200)).reason

    private val good = """
        # a comment
        kaon-layout: 1
        name: My English
        base: en_qwerty
        ---
        q[1] w[2] e[3é] r t y u i o p
        {gap:0.5} a s d f g h j k l {gap:0.5}
        {shift}*1.5 z x c v b n m {delete}*1.5
        {layer:symbols} {lang} {comma} {space} {period}[,?!] {enter}
    """.trimIndent()

    @Test
    fun aWrittenFileReadsBackAsTheSameDraftForEveryLanguage() {
        for (id in bases) {
            val draft = LayoutDraft.copyOf(id, assets.read(id)!!, "Mine: $id")
            val text = LayoutFile.write(draft)
            assertTrue(text.toByteArray().size <= LayoutLimits.MAX_FILE_BYTES, id)
            assertEquals(LayoutFile.Result.Read(draft), parse(text), id)
            assertEquals(LayoutFile.Result.Read(draft), LayoutFile.read(text.byteInputStream()) { it in bases }, id)
        }
    }

    @Test
    fun aDocumentedExampleReads() {
        val read = assertIs<LayoutFile.Result.Read>(parse(good))
        assertEquals("My English", read.draft.name)
        assertEquals("en_qwerty", read.draft.base)
        assertEquals(4, read.draft.rows.size)
        // Windows line ends and a byte order mark are fine
        assertEquals(read, parse("\uFEFF" + good.replace("\n", "\r\n")))
    }

    @Test
    fun aNameWithLineBreaksIsWrittenOnOneLine() {
        val d = assertIs<LayoutFile.Result.Read>(parse(good)).draft.renamed("two\nlines")
        assertEquals("two lines", assertIs<LayoutFile.Result.Read>(parse(LayoutFile.write(d))).draft.name)
    }

    @Test
    fun sizeLimitsRefuseBeforeReadingTheRest() {
        val big = good + "\n#" + "x".repeat(LayoutLimits.MAX_FILE_BYTES)
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(big))
        // the stream is not read to its end: a file that never ends is refused after the limit
        var served = 0L
        val endless = object : InputStream() {
            override fun read(): Int { served++; return 'a'.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int { java.util.Arrays.fill(b, off, off + len, 'a'.code.toByte()); served += len; return len }
        }
        assertEquals(LayoutFile.Result.Refused(LayoutFile.Reason.NOT_A_LAYOUT), LayoutFile.read(endless, isBase))
        assertTrue(served <= LayoutLimits.MAX_FILE_BYTES + 8192, "read $served bytes")
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good + "\n" + "#\n".repeat(LayoutLimits.MAX_LINES)))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good + "\n#" + "x".repeat(LayoutLimits.MAX_LINE_CHARS)))
    }

    @Test
    fun onlyText() {
        val bad = byteArrayOf(0xC3.toByte(), 0x28) // not UTF-8
        assertEquals(LayoutFile.Result.Refused(LayoutFile.Reason.NOT_A_LAYOUT), LayoutFile.read(ByteArrayInputStream(good.toByteArray() + bad), isBase))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good.replace("My English", "My\u0000English")))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good.replace("z x", "z \u001B x")))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good.replace("z x", "z \uD800 x")))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good + "\u007F"))
    }

    @Test
    fun theHeadersAreStrict() {
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused("hello world"))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused("{\"format\": \"kaon-settings\"}"))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good.replace("kaon-layout: 1\n", "")))
        assertEquals(LayoutFile.Reason.NEWER, refused(good.replace("kaon-layout: 1", "kaon-layout: 2")))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good.replace("kaon-layout: 1", "kaon-layout: one")))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good.replace("kaon-layout: 1", "kaon-layout: 0")))
        // the base decides language, script, direction and digits: a file cannot set them
        for (h in listOf("locale: fr-FR", "script: latin", "dir: rtl", "digits: 0123456789", "kind: symbols1", "letters: qwerty", "lettersLabel: x")) {
            assertEquals(LayoutFile.Reason.BAD_LINE, refused(good.replace("base: en_qwerty", "base: en_qwerty\n$h")), h)
        }
        assertEquals(LayoutFile.Reason.BAD_LINE, refused(good.replace("base: en_qwerty", "base: en_qwerty\nname: again")))
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good.replace("name: My English\n", "")))
        assertEquals(LayoutFile.Reason.BAD_LINE, refused(good.replace("---", "--")))
    }

    @Test
    fun theBaseMustBeABuiltInLanguageLayout() {
        for (b in listOf("xx_qwerty", "symbols1", "numeric", "phone", "../en_qwerty", "")) {
            assertEquals(LayoutFile.Reason.NEWER, refused(good.replace("base: en_qwerty", "base: $b")), b)
        }
        assertEquals(LayoutFile.Reason.NOT_A_LAYOUT, refused(good.replace("base: en_qwerty", "base: en_qwerty_custom1")))
    }

    @Test
    fun rowsAndKeysAreLimitedAndOnlyTheKeysOfALanguageLayout() {
        assertEquals(LayoutFile.Reason.BAD_LINE, refused(good + "\nа б\nв г\nд е"))
        assertEquals(LayoutFile.Reason.BAD_LINE, refused(good + "\n" + List(LayoutLimits.MAX_KEYS_PER_ROW * 2 + 1) { "ж" }.joinToString(" ")))
        for (k in listOf("{text:https://example.com}", "{layer:symbols2}", "{mic}", "a[b", "]", "a*", "{gap:-1}")) {
            assertEquals(LayoutFile.Reason.BAD_LINE, refused(good.replace("{enter}", "{enter} $k")), k)
        }
    }

    @Test
    fun aFileThatReadsCanStillBreakTheRulesAndIsNotUsed() {
        // two space bars read as keys, but the rules refuse the layout: the editor shows why and does not save it
        val d = assertIs<LayoutFile.Result.Read>(parse(good.replace("{enter}", "{enter} {space}"))).draft
        val base = LayoutRepository(assets).get("en_qwerty")
        assertTrue(LayoutRules.validate(d, base).any { it.kind == LayoutProblem.Kind.SPECIAL })
        assertEquals(null, CustomLayoutCompiler.compile("en_qwerty_custom1", d, base))
    }
}
