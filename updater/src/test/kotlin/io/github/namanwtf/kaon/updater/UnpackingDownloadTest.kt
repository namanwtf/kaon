package io.github.namanwtf.kaon.updater

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Translation's model files (docs/TRANSLATE.md): gzip files from the release translate-models-1, verified by the pin of the
 * compressed bytes, then unpacked. A wrong checksum is refused, a broken download is continued or discarded. No network.
 */
class UnpackingDownloadTest {
    private val raw = Random(11).nextBytes(200_000).let { r -> ByteArray(400_000) { i -> if (i % 3 == 0) r[i / 2] else 0 } }
    private val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(raw) } }.toByteArray()
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private val name = "model.enhi.intgemm.alphas.bin.gz"
    private val local = "model.enhi.intgemm.alphas.bin"
    private val cdn = "https://objects.githubusercontent.com/github-production-release-asset/"

    private inner class Http : HttpClient {
        val requests = ArrayList<Pair<String, Map<String, String>>>()
        var body = gz
        var cutAfter = -1

        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requests += url to headers
            if (url.startsWith(UpdateSource.DOWNLOAD_PREFIX)) return reply(302, ByteArray(0), mapOf("Location" to cdn + url.substringAfterLast('/')))
            val range = headers["Range"]
            if (range != null) {
                val from = range.removePrefix("bytes=").removeSuffix("-").toInt()
                return reply(206, body.copyOfRange(from, body.size), mapOf("Content-Range" to "bytes $from-${body.size - 1}/${body.size}"))
            }
            return reply(200, body)
        }

        private fun reply(status: Int, bytes: ByteArray, headers: Map<String, String> = emptyMap()) = object : HttpResponse {
            override val status = status
            override val contentLength = bytes.size.toLong()
            override fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
            override val body: InputStream
                get() {
                    val cut = cutAfter
                    if (cut < 0 || bytes.size <= cut) return ByteArrayInputStream(bytes)
                    cutAfter = -1
                    return object : InputStream() {
                        var i = 0
                        override fun read(): Int {
                            if (i >= cut) throw IOException("connection reset")
                            return bytes[i++].toInt() and 0xff
                        }
                    }
                }
            override fun close() {}
        }
    }

    private val http = Http()
    private val dir = tempDir("translate-model")
    private fun file(pin: String = hex(gz), maxUnpacked: Long = raw.size.toLong()) =
        ModelFile(name, pin, approxBytes = gz.size.toLong(), maxBytes = 1L shl 20, unpackTo = local, maxUnpackedBytes = maxUnpacked)
    private fun downloader(f: ModelFile = file()) =
        ModelDownloader(Fetcher(http, HostPolicy.GITHUB), dir, listOf(f), url = { TranslationModelSource.url("translate-models-1", it) }, freeBytes = { Long.MAX_VALUE })
    private fun kind(block: () -> Unit) = assertFailsWith<UpdateException> { block() }.error.kind
    private fun names() = dir.listFiles().orEmpty().map { it.name }.sorted()

    @Test
    fun aVerifiedDownloadIsUnpackedAndOnlyTheUnpackedFileAndItsNoteStay() {
        downloader().download(CancelToken())
        assertTrue(File(dir, local).readBytes().contentEquals(raw))
        assertEquals(listOf(local, local + ModelDownloader.PIN_SUFFIX), names())
        assertEquals(hex(gz), File(dir, local + ModelDownloader.PIN_SUFFIX).readText(), "the note records the verified download's pin")
        assertTrue(ModelDownloader.isInPlace(dir, local, hex(gz)))
        assertTrue(downloader().missing().isEmpty())
        assertEquals("https://github.com/namanwtf/kaon/releases/download/translate-models-1/$name", http.requests.first().first)
    }

    @Test
    fun aBadChecksumIsRejectedAndNothingIsUnpacked() {
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, kind { downloader(file(pin = hex(raw))).download(CancelToken()) })
        assertEquals(emptyList(), names())
        // bytes that are not the pinned file, from a release that changed: the same
        http.body = gz.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, kind { downloader().download(CancelToken()) })
        assertEquals(emptyList(), names())
    }

    @Test
    fun aPartialDownloadIsResumedWithARangeRequest() {
        http.cutAfter = gz.size / 2
        assertEquals(ErrorKind.NETWORK, kind { downloader().download(CancelToken()) })
        assertEquals(gz.size / 2L, File(dir, name + ModelDownloader.PART).length(), "what arrived is kept")
        assertFalse(File(dir, local).exists())
        http.requests.clear()
        downloader().download(CancelToken())
        assertEquals("bytes=${gz.size / 2}-", http.requests.first { it.first.startsWith(cdn) }.second["Range"])
        assertTrue(File(dir, local).readBytes().contentEquals(raw))
        assertEquals(listOf(local, local + ModelDownloader.PIN_SUFFIX), names())
    }

    @Test
    fun aPartialDownloadWithForeignBytesIsDiscardedAndTheNextTryStartsClean() {
        dir.mkdirs()
        File(dir, name + ModelDownloader.PART).writeBytes(ByteArray(1000) { 7 })
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, kind { downloader().download(CancelToken()) })
        assertEquals(emptyList(), names(), "the bad part is gone")
        http.requests.clear()
        downloader().download(CancelToken())
        assertEquals(null, http.requests.first { it.first.startsWith(cdn) }.second["Range"], "a clean start")
        assertTrue(File(dir, local).readBytes().contentEquals(raw))
    }

    @Test
    fun aCancelledDownloadLeavesNothing() {
        val t = CancelToken()
        assertEquals(ErrorKind.CANCELLED, kind { downloader().download(t) { done, _ -> if (done > 0) t.cancel() } })
        assertEquals(emptyList(), names())
    }

    @Test
    fun moreUnpackedBytesThanTheCatalogSaysIsRefused() {
        assertEquals(ErrorKind.TOO_LARGE, kind { downloader(file(maxUnpacked = raw.size - 1L)).download(CancelToken()) })
        assertEquals(emptyList(), names(), "neither the download nor a half unpacked file stays")
    }

    @Test
    fun anOldNoteOfTheSameNameIsReplacedNotTrusted() {
        dir.mkdirs()
        File(dir, local).writeBytes(byteArrayOf(1, 2, 3))
        File(dir, local + ModelDownloader.PIN_SUFFIX).writeText("f".repeat(64))
        assertEquals(listOf(file()), downloader().missing())
        downloader().download(CancelToken())
        assertTrue(File(dir, local).readBytes().contentEquals(raw))
    }

    @Test
    fun aDamagedFileWithItsNoteIntactIsFetchedAgainByTheNextDownload() {
        val exact = file().copy(exactBytes = raw.size.toLong())
        downloader(exact).download(CancelToken())
        assertTrue(downloader(exact).missing().isEmpty())
        // cut short on the phone (a full disk, a crash while copying), the note still there
        val f = File(dir, local)
        f.writeBytes(raw.copyOf(raw.size - 1))
        assertTrue(File(dir, local + ModelDownloader.PIN_SUFFIX).isFile)
        assertEquals(listOf(local), downloader(exact).missing().map { it.localName }, "not in place: Try again repairs it")
        assertFalse(ModelDownloader.isInPlace(dir, local, hex(gz), raw.size.toLong()))
        assertTrue(ModelDownloader.isInPlace(dir, local, hex(gz)), "without a known size only the note is asked (voice typing's files)")
        val before = http.requests.size
        downloader(exact).download(CancelToken())
        assertTrue(http.requests.size > before, "fetched again")
        assertTrue(f.readBytes().contentEquals(raw), "and whole")
        assertTrue(downloader(exact).missing().isEmpty())
        // grown, too
        f.appendBytes(byteArrayOf(1))
        assertEquals(1, downloader(exact).missing().size)
    }

    @Test
    fun verifiedBytesThatUnpackToAnotherSizeAreRefused() {
        val wrong = file().copy(exactBytes = raw.size + 10L, maxUnpackedBytes = raw.size + 10L)
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, kind { downloader(wrong).download(CancelToken()) })
        assertFalse(File(dir, local).exists(), "nothing of it stays")
        assertFalse(File(dir, local + ModelDownloader.PIN_SUFFIX).exists())
    }
}
