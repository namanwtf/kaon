package io.github.namanwtf.kaon.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ReleaseParserTest {
    private fun kind(json: String) = assertFailsWith<UpdateException> { ReleaseParser.parse(json) }.error.kind

    @Test
    fun readsAPublishedRelease() {
        val r = ReleaseParser.parse(releaseJson(body = "First line\r\nSecond"))
        assertEquals("v0.1.3", r.tag)
        assertEquals("0.1.3", r.version.toString())
        assertEquals("Kaon 0.1.3", r.title)
        assertEquals("First line\nSecond", r.notes)
        assertEquals("https://github.com/namanwtf/kaon/releases/tag/v0.1.3", r.pageUrl)
        assertEquals(6, r.assets.size)
        assertEquals(11, r.assets.first { it.name == "kaon-0.1.3-arm64-v8a.apk" }.size)
    }

    @Test
    fun draftsAndPreReleasesAreNotOffered() {
        assertEquals(ErrorKind.NO_STABLE_RELEASE, kind(releaseJson(draft = true)))
        assertEquals(ErrorKind.NO_STABLE_RELEASE, kind(releaseJson(prerelease = true)))
        assertEquals(ErrorKind.NO_STABLE_RELEASE, kind(releaseJson(tag = "v0.2.0-rc.1")))
        assertEquals(ErrorKind.NO_STABLE_RELEASE, kind(releaseJson(tag = "nightly")))
    }

    @Test
    fun malformedDocumentsAreBadResponses() {
        for (s in listOf("", "not json", "[]", "null", "{", """{"tag_name":""", """{"tag_name":"v1.0.0"} trailing""", """{"name":"x"}""", """{"tag_name":"","assets":[]}""", """{"tag_name":"v1.0.0","assets":{}}""")) {
            assertEquals(ErrorKind.BAD_RESPONSE, kind(s), "'$s'")
        }
        // nested far deeper than any release document
        assertEquals(ErrorKind.BAD_RESPONSE, kind("[".repeat(500)))
    }

    @Test
    fun assetsFromElsewhereOrWithOddNamesAreIgnored() {
        val extra = """,{"name":"evil.apk","browser_download_url":"https://evil.example/kaon-0.1.3-universal.apk","size":1}""" +
            """,{"name":"other.apk","browser_download_url":"https://github.com/someoneelse/kaon/releases/download/v0.1.3/other.apk","size":1}""" +
            """,{"name":"../x.apk","browser_download_url":"https://github.com/namanwtf/kaon/releases/download/v0.1.3/x.apk","size":1}""" +
            """,{"name":"pending.apk","state":"starter","browser_download_url":"https://github.com/namanwtf/kaon/releases/download/v0.1.3/pending.apk","size":1}""" +
            """,{"name":"nourl.apk"},5,"x",{"name":7}"""
        val names = ReleaseParser.parse(releaseJson(extraAssets = extra)).assets.map { it.name }
        assertEquals(6, names.size, names.toString())
        assertTrue("evil.apk" !in names && "other.apk" !in names && "../x.apk" !in names && "pending.apk" !in names)
    }

    @Test
    fun aForeignPageLinkFallsBackToTheReleasesPage() {
        val json = releaseJson().replace("https://github.com/namanwtf/kaon/releases/tag/v0.1.3", "https://evil.example/")
        assertEquals(UpdateSource.RELEASES_PAGE, ReleaseParser.parse(json).pageUrl)
    }

    @Test
    fun notesAreTruncatedPlainText() {
        val long = "word ".repeat(1000)
        val notes = ReleaseNotes.plain(long, maxChars = 100)
        assertTrue(notes.length in 100..103, "cut near 100 characters: ${notes.length}")
        assertTrue(notes.endsWith("..."))
        assertEquals("a\n\nb", ReleaseNotes.plain("a\n\n\n\n\nb"))
        assertEquals("x y", ReleaseNotes.plain("x\u0000\u0007\ty"))
        // a pair of surrogates is never cut in half
        val emoji = "\uD83D\uDE00"
        val cut = ReleaseNotes.plain("a".repeat(9) + emoji + emoji, maxChars = 10).removeSuffix("...")
        assertTrue(!Character.isHighSurrogate(cut.last()), "ends with a lone high surrogate")
    }
}
