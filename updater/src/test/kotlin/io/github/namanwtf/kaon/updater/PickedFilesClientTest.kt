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
 * The offline edition's transport: files the user picked stand in for downloads, matched by their SHA-256 (not their name), then
 * verified, unpacked and kept by the same [ModelDownloader] code as a download.
 */
class PickedFilesClientTest {

    private val speech = Random(7).nextBytes(300_000)
    private val vad = Random(8).nextBytes(20_000)
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private val dir = tempDir("imported")
    private val files = VoiceModelSource.files(hex(speech), hex(vad)).map {
        it.copy(approxBytes = if (it.name == VoiceModelSource.SPEECH) speech.size.toLong() else vad.size.toLong())
    }
    private var reads = 0

    private fun pick(name: String, bytes: ByteArray) = PickedFile(name, bytes.size.toLong()) {
        reads++
        ByteArrayInputStream(bytes)
    }

    private fun downloader(picked: List<PickedFile>, of: List<ModelFile> = files) =
        ModelDownloader(Fetcher(PickedFilesClient(of) { picked }), dir, of, freeBytes = { Long.MAX_VALUE })

    private fun kind(block: () -> Unit) = assertFailsWith<UpdateException> { block() }.error

    @Test
    fun pickedFilesAreImportedVerifiedAndNotedAsADownloadWouldBe() {
        // renamed by a browser, picked in another order, with a file that is not Kaon's among them
        val picked = listOf(pick("photo.jpg", Random(1).nextBytes(5000)), pick("ggml-silero-v6.2.0 (1).bin", vad), pick("model.bin", speech))
        downloader(picked).download(CancelToken())
        assertTrue(File(dir, VoiceModelSource.SPEECH).readBytes().contentEquals(speech))
        assertTrue(File(dir, VoiceModelSource.VAD).readBytes().contentEquals(vad))
        assertTrue(ModelDownloader.isInPlace(dir, VoiceModelSource.SPEECH, hex(speech)))
        assertTrue(ModelDownloader.isInPlace(dir, VoiceModelSource.VAD, hex(vad)))
        assertTrue(downloader(picked).missing().isEmpty())
        assertFalse(dir.listFiles().orEmpty().any { it.name.endsWith(ModelDownloader.PART) }, "no part file stays")
    }

    @Test
    fun aFileThatWasNotPickedIsNotImportedNeverAnHttpError() {
        val error = kind { downloader(listOf(pick("ggml-base-q5_1.bin", speech))).download(CancelToken()) }
        assertEquals(ErrorKind.NOT_IMPORTED, error.kind)
        assertEquals(VoiceModelSource.VAD, error.detail)
        // the file that was picked is in place and stays: the next pick only has to bring the other one
        assertTrue(ModelDownloader.isInPlace(dir, VoiceModelSource.SPEECH, hex(speech)))
        assertEquals(listOf(VoiceModelSource.VAD), downloader(emptyList()).missing().map { it.name })
    }

    @Test
    fun aFileWithTheRightNameButOtherBytesIsNotTaken() {
        val other = speech.copyOf().also { it[10] = (it[10] + 1).toByte() }
        val error = kind { downloader(listOf(pick(VoiceModelSource.SPEECH, other), pick(VoiceModelSource.VAD, vad))).download(CancelToken()) }
        assertEquals(ErrorKind.NOT_IMPORTED, error.kind)
        assertEquals(VoiceModelSource.SPEECH, error.detail)
        assertFalse(File(dir, VoiceModelSource.SPEECH).exists())
    }

    @Test
    fun onlyFilesOfTheExpectedSizeAreReadFirstAndEachIsHashedOnce() {
        val big = PickedFile("huge.iso", 10L shl 30) { error("a file far too big is never read") }
        val picked = listOf(big, pick("a", speech), pick("b", vad))
        downloader(picked).download(CancelToken())
        // each picked file: hashed once to match, then read once to copy
        assertEquals(4, reads)
    }

    @Test
    fun anUnpinnedFileIsNeverServed() {
        val unpinned = files.map { if (it.name == VoiceModelSource.VAD) it.copy(sha256 = "") else it }
        val error = kind { downloader(listOf(pick("a", speech), pick("b", vad)), unpinned).download(CancelToken()) }
        assertEquals(ErrorKind.NO_CHECKSUM, error.kind)
    }

    @Test
    fun aFileThatCannotBeReadIsNotImported() {
        val gone = PickedFile("ggml-silero-v6.2.0.bin", vad.size.toLong()) { throw IOException("gone") }
        val error = kind { downloader(listOf(pick("a", speech), gone)).download(CancelToken()) }
        assertEquals(ErrorKind.NOT_IMPORTED, error.kind)
        assertEquals(VoiceModelSource.VAD, error.detail)
    }

    @Test
    fun aReadThatBreaksOffIsNotImportedAndLeavesNoFinalFile() {
        var first = true
        val breaking = PickedFile("b", vad.size.toLong()) {
            if (first) {
                first = false
                ByteArrayInputStream(vad) // the hash pass
            } else {
                object : InputStream() {
                    var i = 0
                    override fun read(): Int = if (i < 1000) vad[i++].toInt() and 0xff else throw IOException("removed")
                }
            }
        }
        val error = kind { downloader(listOf(pick("a", speech), breaking)).download(CancelToken()) }
        assertEquals(ErrorKind.NOT_IMPORTED, error.kind)
        assertFalse(File(dir, VoiceModelSource.VAD).exists())
    }

    @Test
    fun aCompressedFileIsUnpackedAfterItsPinMatched() {
        val plain = Random(3).nextBytes(50_000)
        val gz = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(plain) } }.toByteArray()
        val pack = ModelFile("bn.kdic.gz", hex(gz), approxBytes = gz.size.toLong(), maxBytes = gz.size + 1024L, unpackTo = "bn.kdic",
            maxUnpackedBytes = plain.size.toLong(), exactBytes = plain.size.toLong())
        downloader(listOf(pick("bn.kdic.gz", gz)), listOf(pack)).download(CancelToken())
        assertTrue(File(dir, "bn.kdic").readBytes().contentEquals(plain))
        assertFalse(File(dir, "bn.kdic.gz").exists(), "the compressed copy is not kept")
        assertTrue(ModelDownloader.isInPlace(dir, "bn.kdic", hex(gz), plain.size.toLong()))
    }

    @Test
    fun aCancelEndsTheImportAsCancelled() {
        val t = CancelToken()
        val slow = PickedFile("a", speech.size.toLong()) {
            object : InputStream() {
                var i = 0
                override fun read(): Int {
                    if (i == 50_000) t.cancel()
                    return if (i < speech.size) speech[i++].toInt() and 0xff else -1
                }
            }
        }
        assertEquals(ErrorKind.CANCELLED, kind { downloader(listOf(slow, pick("b", vad))).download(t) }.kind)
        assertFalse(File(dir, VoiceModelSource.SPEECH).exists())
    }

    /**
     * The "More accurate voice" model (app/voicemodels.tsv, release voice-models-2): one file of an exact size, addressed by its
     * own release, imported from a picked file as its download would be.
     */
    @Test
    fun theMoreAccurateVoiceIsImportedFromItsReleaseByItsExactSize() {
        val small = Random(11).nextBytes(120_000)
        val accurate = VoiceModelSource.accurate("ggml-small-q5_1.bin", hex(small), small.size.toLong())
        val picked = listOf(pick("ggml-base-q5_1.bin", speech), pick("ggml-small-q5_1 (2).bin", small))
        ModelDownloader(Fetcher(PickedFilesClient(accurate) { picked }), dir, accurate,
            url = { VoiceModelSource.accurateUrl("voice-models-2", it) }, freeBytes = { Long.MAX_VALUE }).download(CancelToken())
        assertTrue(File(dir, "ggml-small-q5_1.bin").readBytes().contentEquals(small))
        assertTrue(ModelDownloader.isInPlace(dir, "ggml-small-q5_1.bin", hex(small), small.size.toLong()))
        // the base model picked with it is not this file's, and is never copied for it
        assertFalse(File(dir, VoiceModelSource.SPEECH).exists())
    }

    /**
     * Writing help (writing.tsv, release writing-help-1) asks its release for the first byte of the model before anything is
     * fetched (ModelDownloader.probe). Served from the picked files, that question finds the file or says which one is still
     * needed: never "not published" (HTTP 404), which would hide the import behind "not available yet".
     */
    @Test
    fun writingHelpsFirstQuestionIsAnsweredByThePickedFilesThenItsTwoFilesAreImported() {
        val model = Random(12).nextBytes(90_000)
        val engine = Random(13).nextBytes(30_000)
        fun exact(name: String, b: ByteArray) = ModelFile(name, hex(b), approxBytes = b.size.toLong(), maxBytes = b.size + 1024L, exactBytes = b.size.toLong())
        val modelFile = exact("granite-4.0-350m-Q4_K_M.gguf", model)
        val engineFile = exact("libkaonwriting-arm64-v8a.so", engine)
        fun dl(picked: List<PickedFile>, file: ModelFile, into: File) =
            ModelDownloader(Fetcher(PickedFilesClient(listOf(file)) { picked }), into, listOf(file),
                { WritingHelpSource.url("writing-help-1", it) }, freeBytes = { Long.MAX_VALUE })
        val nothing = kind { dl(emptyList(), modelFile, dir).probe(CancelToken()) }
        assertEquals(ErrorKind.NOT_IMPORTED, nothing.kind)
        assertEquals(modelFile.name, nothing.detail)
        val picked = listOf(pick("engine.so", engine), pick("model.gguf", model))
        dl(picked, modelFile, dir).probe(CancelToken())
        assertFalse(File(dir, modelFile.name).exists(), "the question copies nothing")
        val engineDir = File(dir, "engine")
        dl(picked, engineFile, engineDir).download(CancelToken())
        dl(picked, modelFile, dir).download(CancelToken())
        assertTrue(ModelDownloader.isInPlace(engineDir, engineFile.name, hex(engine), engine.size.toLong()))
        assertTrue(ModelDownloader.isInPlace(dir, modelFile.name, hex(model), model.size.toLong()))
    }

    @Test
    fun theClientNeverOpensAConnection() {
        // its source names no network class at all (NetworkIsolationTest checks the rest of the app)
        val root = File(System.getProperty("kaon.rootDir") ?: return)
        val text = File(root, "updater/src/main/kotlin/io/github/namanwtf/kaon/updater/PickedFiles.kt").readText()
        assertFalse(Regex("""java\.net|HttpURL|openConnection|Socket""").containsMatchIn(text))
    }
}
