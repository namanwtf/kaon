package io.github.namanwtf.kaon.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssetsTest {
    private fun release(vararg names: String, tag: String = "v0.1.3"): Release = ReleaseParser.parse(
        """{"tag_name":"$tag","assets":[${names.joinToString(",") { """{"name":"$it","browser_download_url":"https://github.com/namanwtf/kaon/releases/download/$tag/$it","size":1}""" }}]}""",
    )

    private val full = release(
        "kaon-0.1.3-arm64-v8a.apk", "kaon-0.1.3-armeabi-v7a.apk", "kaon-0.1.3-x86_64.apk", "kaon-0.1.3-universal.apk",
        "kaon-voice-0.1.3-arm64-v8a.apk", "kaon-voice-0.1.3-universal.apk", "SHA256SUMS.txt",
    )

    @Test
    fun picksTheFirstAbiThePhonePrefersThatTheReleaseHas() {
        assertEquals("kaon-0.1.3-arm64-v8a.apk", AssetSelection.keyboardApk(full, listOf("arm64-v8a", "armeabi-v7a", "armeabi"))?.name)
        assertEquals("kaon-0.1.3-armeabi-v7a.apk", AssetSelection.keyboardApk(full, listOf("armeabi-v7a", "armeabi"))?.name)
        assertEquals("kaon-0.1.3-x86_64.apk", AssetSelection.keyboardApk(full, listOf("x86_64", "x86", "arm64-v8a"))?.name)
        // the phone's order wins over ours
        assertEquals("kaon-0.1.3-armeabi-v7a.apk", AssetSelection.keyboardApk(full, listOf("armeabi-v7a", "arm64-v8a"))?.name)
    }

    @Test
    fun fallsBackToTheUniversalApkAndThenToNothing() {
        assertEquals("kaon-0.1.3-universal.apk", AssetSelection.keyboardApk(full, listOf("x86", "mips"))?.name)
        assertEquals("kaon-0.1.3-universal.apk", AssetSelection.keyboardApk(full, emptyList())?.name)
        assertNull(AssetSelection.keyboardApk(release("SHA256SUMS.txt", "kaon-voice-0.1.3-arm64-v8a.apk"), listOf("arm64-v8a")))
    }

    @Test
    fun neverPicksTheAddonOrAnotherVersionsFile() {
        val r = release("kaon-voice-0.1.3-arm64-v8a.apk", "kaon-0.1.2-arm64-v8a.apk", "kaon-0.1.3-arm64-v8a.apk.sig", "my-kaon-0.1.3-arm64-v8a.apk")
        assertNull(AssetSelection.keyboardApk(r, listOf("arm64-v8a")))
    }

    @Test
    fun findsTheChecksumFileAndTheAddonVersion() {
        assertNotNull(AssetSelection.checksums(full))
        assertNull(AssetSelection.checksums(release("kaon-0.1.3-universal.apk")))
        assertEquals("0.1.3", AssetSelection.voiceVersion(full).toString())
        assertNull(AssetSelection.voiceVersion(release("kaon-0.1.3-universal.apk")))
        assertEquals("0.2.0", AssetSelection.voiceVersion(release("kaon-voice-0.1.9-universal.apk", "kaon-voice-0.2.0-arm64-v8a.apk", "kaon-voice-junk-arm64-v8a.apk")).toString())
    }

    @Test
    fun parsesSha256sumOutput() {
        val h1 = "a".repeat(64)
        val h2 = "B".repeat(64)
        val text = "$h1  kaon-0.1.3-arm64-v8a.apk\n$h2 *kaon-0.1.3-universal.apk\r\nnot a line\n${"c".repeat(63)}  short.apk\n\n"
        val m = Checksums.parse(text)
        assertEquals(setOf("kaon-0.1.3-arm64-v8a.apk", "kaon-0.1.3-universal.apk"), m.keys)
        assertEquals(h1, m["kaon-0.1.3-arm64-v8a.apk"])
        assertEquals("b".repeat(64), m["kaon-0.1.3-universal.apk"], "digests are compared in lower case")
    }

    @Test
    fun conflictingDuplicateEntriesMakeTheFileUnusable() {
        val text = "${"a".repeat(64)}  x.apk\n${"b".repeat(64)}  x.apk\n"
        assertTrue(Checksums.parse(text).isEmpty())
        assertEquals(1, Checksums.parse("${"a".repeat(64)}  x.apk\n${"a".repeat(64)}  x.apk\n").size)
    }

    @Test
    fun hashesFilesLikeSha256sum() {
        val f = tempDir("sum").resolve("f")
        f.writeBytes("abc".toByteArray())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Checksums.sha256(f))
        assertTrue(Checksums.matches(f, "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD"))
        assertTrue(!Checksums.matches(f, "0".repeat(64)))
    }
}
