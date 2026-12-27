package io.github.namanwtf.kaon.updater

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The one-time download of voice typing's model files: pins, resume, cancel, hosts and size caps. No network. */
class ModelDownloaderTest {

    private val speech = Random(7).nextBytes(300_000)
    private val vad = Random(8).nextBytes(20_000)
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private val speechUrl = VoiceModelSource.url(VoiceModelSource.SPEECH)
    private val vadUrl = VoiceModelSource.url(VoiceModelSource.VAD)
    private val cdn = "https://release-assets.githubusercontent.com/github-production-release-asset/"

    /** github.com redirects to the download host, which honours `Range` like GitHub's does. */
    private inner class RangeHttp : HttpClient {
        val files = HashMap<String, ByteArray>()
        val requests = ArrayList<Pair<String, Map<String, String>>>()
        var ignoreRange = false
        var cutAfter: Int = -1 // the connection breaks after this many bytes of a body (once)
        var endAfter: Int = -1 // the body simply ends after this many bytes (once), as a closed connection without a length does
        var noLength = false // no Content-Length (a body that ends when the connection closes)
        var rangeStartOffset = 0 // a 206 whose Content-Range starts somewhere else than asked
        var onBody: (() -> Unit)? = null

        fun serve(name: String, bytes: ByteArray) {
            files[name] = bytes
        }

        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requests += url to headers
            if (url.startsWith(UpdateSource.DOWNLOAD_PREFIX)) {
                val name = url.substringAfterLast('/')
                return reply(302, ByteArray(0), mapOf("Location" to "$cdn$name?sig=x"))
            }
            val name = url.removePrefix(cdn).substringBefore('?')
            val bytes = files[name] ?: return reply(404, ByteArray(0))
            val range = headers["Range"]
            if (range != null && !ignoreRange) {
                val spec = range.removePrefix("bytes=")
                val from = spec.substringBefore('-').toInt()
                val to = spec.substringAfter('-').toIntOrNull()?.coerceAtMost(bytes.size - 1) ?: (bytes.size - 1)
                if (from >= bytes.size) return reply(416, ByteArray(0))
                val said = from + rangeStartOffset
                return reply(206, bytes.copyOfRange(from, to + 1), mapOf("Content-Range" to "bytes $said-$to/${if (noLength) "*" else bytes.size}"))
            }
            return reply(200, bytes)
        }

        private fun reply(status: Int, body: ByteArray, headers: Map<String, String> = emptyMap()) = object : HttpResponse {
            override val status = status
            override val contentLength = if (noLength) -1L else body.size.toLong()
            override fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
            override val body: InputStream
                get() {
                    onBody?.invoke()
                    val end = endAfter
                    if (end >= 0) {
                        endAfter = -1
                        return ByteArrayInputStream(body.copyOf(minOf(end, body.size)))
                    }
                    val cut = cutAfter
                    if (cut < 0) return ByteArrayInputStream(body)
                    cutAfter = -1
                    return object : InputStream() {
                        var i = 0
                        override fun read(): Int {
                            if (i >= cut) throw IOException("connection reset")
                            return if (i < body.size) body[i++].toInt() and 0xff else -1
                        }
                    }
                }
            override fun close() {}
        }
    }

    private val http = RangeHttp().apply {
        serve(VoiceModelSource.SPEECH, speech)
        serve(VoiceModelSource.VAD, vad)
    }
    private val dir = tempDir("models")
    private fun downloader(
        speechPin: String = hex(speech),
        vadPin: String = hex(vad),
        files: List<ModelFile> = VoiceModelSource.files(speechPin, vadPin).map { it.copy(approxBytes = if (it.name == VoiceModelSource.SPEECH) speech.size.toLong() else vad.size.toLong()) },
        policy: HostPolicy = HostPolicy.GITHUB,
        free: Long = Long.MAX_VALUE,
    ) = ModelDownloader(Fetcher(http, policy), dir, files, freeBytes = { free })

    private fun kind(block: () -> Unit) = assertFailsWith<UpdateException> { block() }.error.kind
    private fun names() = dir.listFiles().orEmpty().map { it.name }.sorted()
    private val notes = listOf(VoiceModelSource.SPEECH, VoiceModelSource.VAD).map { it + ModelDownloader.PIN_SUFFIX }

    @Test
    fun downloadsBothFilesFromTheFixedReleaseVerifiesThemAndLeavesNothingElse() {
        val seen = ArrayList<Pair<Long, Long>>()
        downloader().download(CancelToken()) { done, all -> seen += done to all }
        assertTrue(File(dir, VoiceModelSource.SPEECH).readBytes().contentEquals(speech))
        assertTrue(File(dir, VoiceModelSource.VAD).readBytes().contentEquals(vad))
        assertEquals((listOf(VoiceModelSource.SPEECH, VoiceModelSource.VAD) + notes).sorted(), names(), "no .part file stays; each file has its pin note")
        assertEquals(hex(speech), File(dir, VoiceModelSource.SPEECH + ModelDownloader.PIN_SUFFIX).readText())
        assertTrue(ModelDownloader.isInPlace(dir, VoiceModelSource.SPEECH, hex(speech)))
        assertEquals("https://github.com/namanwtf/kaon/releases/download/voice-models-1/ggml-base-q5_1.bin", http.requests.first().first)
        assertEquals((speech.size + vad.size).toLong(), seen.last().first)
        assertTrue(seen.zipWithNext().all { (a, b) -> b.first >= a.first }, "progress only goes forward")
        assertTrue(downloader().missing().isEmpty())
    }

    @Test
    fun aHashMismatchDeletesTheFileAndNothingIsRenamed() {
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, kind { downloader(speechPin = "0".repeat(64)).download(CancelToken()) })
        assertEquals(emptyList(), names(), "neither the bad bytes nor a final file stay")
        assertFalse(File(dir, VoiceModelSource.SPEECH).exists())
    }

    @Test
    fun anUnpinnedFileIsNeverDownloaded() {
        assertEquals(ErrorKind.NO_CHECKSUM, kind { downloader(vadPin = "").download(CancelToken()) })
        assertEquals(ErrorKind.NO_CHECKSUM, kind { downloader(speechPin = "UNPINNED").download(CancelToken()) })
        assertTrue(http.requests.isEmpty(), "not a single request")
    }

    @Test
    fun aBrokenConnectionKeepsThePartAndTheNextTryAsksOnlyForTheRest() {
        http.cutAfter = 100_000
        assertEquals(ErrorKind.NETWORK, kind { downloader().download(CancelToken()) })
        val part = File(dir, VoiceModelSource.SPEECH + ModelDownloader.PART)
        assertEquals(100_000L, part.length(), "what arrived is kept")
        http.requests.clear()
        downloader().download(CancelToken())
        assertTrue(File(dir, VoiceModelSource.SPEECH).readBytes().contentEquals(speech), "the joined file is the pinned one")
        assertEquals("bytes=100000-", http.requests.first { it.first.startsWith(cdn) }.second["Range"])
        assertFalse(part.exists())
    }

    @Test
    fun aServerThatIgnoresTheRangeStartsTheFileOver() {
        http.cutAfter = 50_000
        runCatching { downloader().download(CancelToken()) }
        http.ignoreRange = true
        downloader().download(CancelToken())
        assertTrue(File(dir, VoiceModelSource.SPEECH).readBytes().contentEquals(speech), "the 200 answer replaced the part, not appended to it")
    }

    @Test
    fun aPartThatIsAlreadyCompleteIsVerifiedAndKept() {
        dir.mkdirs()
        File(dir, VoiceModelSource.SPEECH + ModelDownloader.PART).writeBytes(speech)
        downloader().download(CancelToken())
        assertTrue(File(dir, VoiceModelSource.SPEECH).readBytes().contentEquals(speech))
    }

    @Test
    fun cancelStopsAndDeletesThePartialFile() {
        val token = CancelToken()
        http.onBody = { token.cancel() }
        assertEquals(ErrorKind.CANCELLED, kind { downloader().download(token) })
        assertEquals(emptyList(), names(), "a cancelled download leaves nothing")
    }

    @Test
    fun aRedirectOffTheAllowedHostsIsRefusedAndTheStartMustBeAllowedToo() {
        val strict = HostPolicy(setOf("github.com"))
        assertEquals(ErrorKind.REDIRECT_REFUSED, kind { downloader(policy = strict).download(CancelToken()) })
        assertTrue(http.requests.none { it.first.startsWith(cdn) }, "the refused host is never asked")
        assertTrue(VoiceModelSource.url("x").startsWith("https://github.com/namanwtf/kaon/releases/download/voice-models-1/"))
        assertTrue(HostPolicy.GITHUB.allows(VoiceModelSource.url(VoiceModelSource.SPEECH)))
    }

    @Test
    fun theDownloadSourcesTakeTheReleaseTheCatalogNamesAndNothingElse() {
        val base = "https://github.com/namanwtf/kaon/releases/download/"
        assertEquals(base + "translate-models-2/m.gz", TranslationModelSource.url("translate-models-2", "m.gz"))
        assertEquals(base + "translate-engine-1/e.so", TranslationEngineSource.url("translate-engine-1", "e.so"))
        assertEquals(base + "language-packs-3/p.gz", LanguagePackSource.url("language-packs-3", "p.gz"))
        for (bad in listOf("translate-engine-1", "translate-models-0", "translate-models-1/../v1", "", "language-packs-1?x")) {
            assertFailsWith<IllegalArgumentException>(bad) { TranslationModelSource.url(bad, "m.gz") }
        }
        assertFailsWith<IllegalArgumentException> { TranslationEngineSource.url("translate-models-1", "e.so") }
        assertEquals(base + "writing-help-1/m.gguf", WritingHelpSource.url("writing-help-1", "m.gguf"))
        for (bad in listOf("writing-help-0", "writing-help-1/../v1", "translate-engine-1", "", "writing-help-1?x")) {
            assertFailsWith<IllegalArgumentException> { WritingHelpSource.url(bad, "m.gguf") }
        }
        assertEquals(base + "stickers-1/s.zip", StickersSource.url("stickers-1", "s.zip"))
        for (bad in listOf("stickers-0", "stickers-1/../v1", "writing-help-1", "", "stickers-1?x")) {
            assertFailsWith<IllegalArgumentException> { StickersSource.url(bad, "s.zip") }
        }
        assertFailsWith<IllegalArgumentException> { LanguagePackSource.url("voice-models-1", "p.gz") }
        assertTrue(HostPolicy.GITHUB.allows(LanguagePackSource.url("language-packs-1", "p.gz")))
    }

    @Test
    fun aFileBiggerThanItsCapIsRefusedAndDeleted() {
        val small = VoiceModelSource.files(hex(speech), hex(vad)).map { it.copy(maxBytes = 1_000, approxBytes = 500) }
        assertEquals(ErrorKind.TOO_LARGE, kind { downloader(files = small).download(CancelToken()) })
        assertEquals(emptyList(), names())
    }

    @Test
    fun notEnoughFreeSpaceStopsBeforeAnyRequest() {
        assertEquals(ErrorKind.STORAGE, kind { downloader(free = 1_000_000).download(CancelToken()) })
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun theRealPinsAreWellFormedAndTheCapsLeaveRoomForTheRealFiles() {
        val real = VoiceModelSource.files("a".repeat(64), "b".repeat(64))
        assertTrue(real.all { it.pinned })
        assertTrue(real.all { it.approxBytes < it.maxBytes })
        assertEquals(listOf("ggml-base-q5_1.bin", "ggml-silero-v6.2.0.bin"), real.map { it.name })
        assertFalse(ModelFile("x", "A".repeat(64), 1, 2).pinned, "pins are lower-case hex, as tools/voice/models.sha256 writes them")
    }

    @Test
    fun aFileWithoutItsNoteOrWithAnotherPinsNoteIsMissingAndReplaced() {
        downloader().download(CancelToken())
        File(dir, VoiceModelSource.SPEECH + ModelDownloader.PIN_SUFFIX).delete()
        assertEquals(listOf(VoiceModelSource.SPEECH), downloader().missing().map { it.name }, "no note: not trusted")
        File(dir, VoiceModelSource.SPEECH + ModelDownloader.PIN_SUFFIX).writeText("f".repeat(64))
        assertEquals(listOf(VoiceModelSource.SPEECH), downloader().missing().map { it.name }, "another pin's note: not trusted")
        File(dir, VoiceModelSource.SPEECH).writeBytes(ByteArray(10)) // and the file itself is not the pinned one
        http.requests.clear()
        downloader().download(CancelToken())
        assertTrue(File(dir, VoiceModelSource.SPEECH).readBytes().contentEquals(speech), "downloaded again and replaced")
        assertTrue(downloader().missing().isEmpty())
        assertFalse(ModelDownloader.isInPlace(dir, VoiceModelSource.SPEECH, ""), "an empty pin is never in place")
        assertEquals(null, ModelDownloader.recordedPin(dir, "nothing.bin"))
    }

    @Test
    fun aBodyWithoutALengthThatEndsEarlyIsKeptAsAPartAndContinued() {
        http.noLength = true
        http.endAfter = 120_000
        assertEquals(ErrorKind.NETWORK, kind { downloader().download(CancelToken()) })
        val part = File(dir, VoiceModelSource.SPEECH + ModelDownloader.PART)
        assertEquals(120_000L, part.length(), "not hashed and thrown away: kept to continue")
        http.requests.clear()
        downloader().download(CancelToken())
        assertTrue(File(dir, VoiceModelSource.SPEECH).readBytes().contentEquals(speech))
        assertEquals("bytes=120000-", http.requests.first { it.first.startsWith(cdn) }.second["Range"])
    }

    @Test
    fun aResumedAnswerThatStartsElsewhereDeletesThePartAndTheNextTryStartsClean() {
        http.cutAfter = 100_000
        runCatching { downloader().download(CancelToken()) }
        http.rangeStartOffset = 5
        assertEquals(ErrorKind.BAD_RESPONSE, kind { downloader().download(CancelToken()) })
        assertFalse(File(dir, VoiceModelSource.SPEECH + ModelDownloader.PART).exists(), "bytes that do not fit are not appended")
        http.rangeStartOffset = 0
        http.requests.clear()
        downloader().download(CancelToken())
        assertTrue(File(dir, VoiceModelSource.SPEECH).readBytes().contentEquals(speech))
        assertEquals(null, http.requests.first { it.first.startsWith(cdn) }.second["Range"], "a clean start")
    }

    @Test
    fun aPartWithForeignBytesFailsItsHashIsDeletedAndTheNextTryStartsClean() {
        dir.mkdirs()
        File(dir, VoiceModelSource.SPEECH + ModelDownloader.PART).writeBytes(Random(99).nextBytes(50_000))
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, kind { downloader().download(CancelToken()) })
        assertEquals(emptyList(), names(), "neither the foreign part nor a final file stays")
        downloader().download(CancelToken())
        assertTrue(File(dir, VoiceModelSource.SPEECH).readBytes().contentEquals(speech))
    }

    @Test
    fun aProbeAsksForOneByteOfTheFirstMissingFileAndWritesNothing() {
        downloader().probe(CancelToken())
        assertEquals(VoiceModelSource.url(VoiceModelSource.SPEECH), http.requests.first().first)
        assertEquals("bytes=0-0", http.requests.last().second["Range"], "only the first byte is asked for, through the redirect")
        assertTrue(http.requests.last().first.startsWith(cdn))
        assertEquals(emptyList(), names(), "nothing is written")
    }

    @Test
    fun aProbeOfAFileThatIsNotThereFailsAsADownloadWould() {
        http.files.remove(VoiceModelSource.SPEECH)
        val e = assertFailsWith<UpdateException> { downloader().probe(CancelToken()) }
        assertEquals(ErrorKind.HTTP, e.error.kind)
        assertEquals("404", e.error.detail)
        assertEquals(emptyList(), names())
    }

    @Test
    fun aProbeWithNothingMissingMakesNoRequest() {
        downloader().download(CancelToken())
        http.requests.clear()
        downloader().probe(CancelToken())
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun cleanPartialsKeepsFinishedFiles() {
        dir.mkdirs()
        File(dir, "a.bin").writeText("done")
        File(dir, "b.bin.part").writeText("half")
        downloader().cleanPartials()
        assertEquals(listOf("a.bin"), names())
    }
}
