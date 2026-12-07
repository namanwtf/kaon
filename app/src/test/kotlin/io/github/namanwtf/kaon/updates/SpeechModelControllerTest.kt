package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.ModelFile
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The speech model's download as the screens see it: idle, progress, ready, failed, cancelled, removed. No network. */
class SpeechModelControllerTest {

    private val bytes = ByteArray(100_000) { (it % 251).toByte() }
    private val pin = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val dir: File = Files.createTempDirectory("voice").toFile()
    private val models = VoiceModels(dir, speechPin = pin, vadPin = pin)
    private var readyCalls = 0

    /** Serves the file straight from "github.com" (no redirect needed for these tests). */
    private var status = 200
    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse = object : HttpResponse {
            override val status = this@SpeechModelControllerTest.status
            override val contentLength = bytes.size.toLong()
            override fun header(name: String): String? = null
            override val body: InputStream get() = ByteArrayInputStream(bytes)
            override fun close() {}
        }
    }

    private val queue = ArrayList<Runnable>()
    private fun runBackground() { while (queue.isNotEmpty()) queue.removeAt(0).run() }

    private fun controller(filePin: String = pin) = SpeechModelController(
        models = models,
        downloader = {
            ModelDownloader(Fetcher(http), dir, listOf(ModelFile(VoiceModels.SPEECH_FILE, filePin, bytes.size.toLong(), 1_000_000)), freeBytes = { Long.MAX_VALUE })
        },
        background = Executor { queue += it },
        onMain = { it() },
        onReady = { readyCalls++ },
        onRemoved = { removedCalls++ },
    )
    private var removedCalls = 0

    @Test
    fun startsFromWhatIsOnThePhone() {
        assertEquals(SpeechModelState.Missing, controller().state)
        File(dir, VoiceModels.SPEECH_FILE).writeBytes(ByteArray(10))
        assertEquals(SpeechModelState.Missing, controller().state, "a file without its pin note is not trusted")
        File(dir, VoiceModels.SPEECH_FILE + VoiceModels.NOTE_SUFFIX).writeText(pin)
        assertIs<SpeechModelState.Ready>(controller().state)
    }

    @Test
    fun aTapDownloadsVerifiesAndEndsReady() {
        val c = controller()
        c.download()
        assertIs<SpeechModelState.Downloading>(c.state)
        assertTrue(queue.isNotEmpty(), "the work is on the background thread, not on the tap's")
        assertEquals(0, readyCalls)
        runBackground()
        // the model and its pin note (the SHA-256 it was verified against, 64 characters)
        assertEquals(SpeechModelState.Ready(bytes.size.toLong() + 64), c.state)
        assertTrue(models.speechReady, "the keyboard now finds the model")
        assertEquals(1, readyCalls, "\"use the add-on for now\" ends here")
    }

    @Test
    fun aWrongFileFailsAndNothingIsKept() {
        val c = controller(filePin = "0".repeat(64))
        c.download()
        runBackground()
        val failed = assertIs<SpeechModelState.Failed>(c.state)
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, failed.error.kind)
        assertEquals(0, readyCalls, "a failed download leaves the user's choice alone")
        assertFalse(models.speechReady)
        assertEquals(0L, models.bytesOnDisk())
        c.dismiss()
        assertEquals(SpeechModelState.Missing, c.state)
    }

    @Test
    fun anHttpErrorIsShownWithItsCode() {
        status = 404
        val c = controller()
        c.download()
        runBackground()
        val failed = assertIs<SpeechModelState.Failed>(c.state)
        assertEquals(ErrorKind.HTTP, failed.error.kind)
        assertEquals("404", failed.error.detail)
    }

    @Test
    fun cancelGoesBackAtOnceAndLeavesNoPartialFile() {
        val c = controller()
        c.download()
        c.cancel()
        assertEquals(SpeechModelState.Missing, c.state, "the screen goes back at once")
        runBackground()
        assertEquals(SpeechModelState.Missing, c.state, "the cancelled work does not come back as ready or failed")
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(ModelDownloader.PART) })
    }

    @Test
    fun aSecondTapWhileDownloadingIsIgnored() {
        val c = controller()
        c.download()
        c.download()
        assertEquals(1, queue.size)
    }

    @Test
    fun removeDeletesTheModel() {
        val c = controller()
        c.download()
        runBackground()
        c.remove()
        runBackground()
        assertEquals(SpeechModelState.Missing, c.state)
        assertFalse(models.speechReady)
    }

    @Test
    fun removingTheModelIsReported() {
        val c = controller()
        c.download()
        runBackground()
        assertEquals(1, readyCalls)
        assertEquals(0, removedCalls)
        c.remove()
        runBackground()
        assertEquals(1, removedCalls, "a keyboard that is shown asks for the download again at once")
    }
}
