package io.github.namanwtf.kaon.keyboard.emoji

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmojiSupportTest {
    private val list = EmojiTestSupport.realList()

    private fun tmp(): File = File.createTempFile("emoji-support", ".bin").also { it.deleteOnExit() }

    @Test
    fun theFlagsFollowTheProbe() {
        val probe = EmojiTestSupport.FakeProbe { it == "😀" || it == "🇮🇳" }
        val flags = EmojiSupport.compute(list, probe)
        assertEquals(list.entries.size, flags.size)
        assertFalse(flags[position("😀")])
        assertFalse(flags[position("🇮🇳")])
        assertTrue(flags[position("❤️")])
        assertEquals(list.entries.size, probe.calls)
    }

    private fun position(t: String) = EmojiTestSupport.position(list, t)

    @Test
    fun encodeAndDecodeRoundTrip() {
        val flags = BooleanArray(1923) { it % 3 != 0 }
        val bytes = EmojiSupport.encode("k", flags)
        assertContentEquals(flags, EmojiSupport.decode(bytes, "k", 1923))
        assertTrue(bytes.size < 400, "one bit per emoji: ${bytes.size} bytes")
    }

    @Test
    fun aStoredAnswerForAnotherBuildOrSizeOrDamagedIsRefused() {
        val bytes = EmojiSupport.encode("key-a", BooleanArray(20) { true })
        assertNull(EmojiSupport.decode(bytes, "key-b", 20))
        assertNull(EmojiSupport.decode(bytes, "key-a", 21))
        assertNull(EmojiSupport.decode(bytes.copyOf(bytes.size - 1), "key-a", 20))
        assertNull(EmojiSupport.decode(ByteArray(0), "key-a", 20))
        assertNull(EmojiSupport.decode("garbage\n".toByteArray(), "key-a", 20))
    }

    @Test
    fun theKeyChangesWithTheOsBuildTheListAndTheFont() {
        val base = EmojiSupport.cacheKey(34, "fp", "h", "font:1")
        assertTrue(base != EmojiSupport.cacheKey(35, "fp", "h", "font:1"))
        assertTrue(base != EmojiSupport.cacheKey(34, "fp2", "h", "font:1"))
        assertTrue(base != EmojiSupport.cacheKey(34, "fp", "h2", "font:1"))
        assertTrue(base != EmojiSupport.cacheKey(34, "fp", "h", "font:2"))
    }

    @Test
    fun theProbeRunsOnceAndTheAnswerIsReadFromTheFileAfterwards() {
        val file = tmp()
        val probe = EmojiTestSupport.FakeProbe { it == "😀" }
        val first = EmojiSupport.load(list, "key", file, probe)
        assertEquals(list.entries.size, probe.calls)
        val second = EmojiSupport.load(list, "key", file, probe)
        assertEquals(list.entries.size, probe.calls, "no second probing")
        assertContentEquals(first, second)
        // another OS build: probed again
        EmojiSupport.load(list, "other", file, probe)
        assertEquals(2 * list.entries.size, probe.calls)
    }

    @Test
    fun withoutAFileTheProbeStillWorks() {
        val probe = EmojiTestSupport.FakeProbe()
        assertNotNull(EmojiSupport.load(list, "k", null, probe))
    }

    @Test
    fun aFileThatCannotBeWrittenIsIgnored() {
        val dir = File.createTempFile("dir", "x").also { it.delete(); it.mkdir(); it.deleteOnExit() }
        val blocked = File(dir, "a/b") // "a" will be a file, so the folder cannot be made
        File(dir, "a").writeText("x")
        val flags = EmojiSupport.load(list, "k", blocked, EmojiTestSupport.FakeProbe())
        assertEquals(list.entries.size, flags.size)
    }

    @Test
    fun theFontStampOfAFolderWithoutEmojiFontsIsEmpty() {
        assertEquals("", EmojiSupport.fontStamp(listOf(File("/nonexistent-dir"))))
        val dir = File.createTempFile("fonts", "d").also { it.delete(); it.mkdir(); it.deleteOnExit() }
        File(dir, "NotoColorEmoji.ttf").also { it.writeText("12345"); it.deleteOnExit() }
        File(dir, "Roboto.ttf").also { it.writeText("x"); it.deleteOnExit() }
        val stamp = EmojiSupport.fontStamp(listOf(dir))
        assertTrue(stamp.startsWith("NotoColorEmoji.ttf:5:"), stamp)
        assertFalse("Roboto" in stamp)
    }
}
