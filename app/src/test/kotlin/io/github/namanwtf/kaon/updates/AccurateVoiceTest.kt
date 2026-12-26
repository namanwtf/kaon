package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.dictation.BuiltInEngine
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.VoiceModelSource
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "More accurate voice": the optional larger speech model. Its pin and release come from app/voicemodels.tsv; it is downloaded
 * into its own folder on a tap, says "not available yet" while its release is not published, is used in place of the base
 * model only when it is verified and the phone has the memory, and goes when the base model is removed. No network.
 */
class AccurateVoiceTest {

    private val bytes = ByteArray(50_000) { (it % 241).toByte() }
    private val pin = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val dir: File = Files.createTempDirectory("voice").toFile()
    private val name = "ggml-small-q5_1.bin"
    private val models = VoiceModels(dir, speechPin = pin, vadPin = pin, accuratePin = pin, accurateName = name)

    private var status = 200
    private val asked = ArrayList<String>()
    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            asked += url
            return object : HttpResponse {
                override val status = this@AccurateVoiceTest.status
                override val contentLength = bytes.size.toLong()
                override fun header(name: String): String? = null
                override val body: InputStream get() = ByteArrayInputStream(bytes)
                override fun close() {}
            }
        }
    }

    private val queue = ArrayList<Runnable>()
    private fun runBackground() { while (queue.isNotEmpty()) queue.removeAt(0).run() }

    private fun controller() = SpeechModelController(
        models = models,
        downloader = {
            ModelDownloader(
                Fetcher(http), models.accurateDir, VoiceModelSource.accurate(name, pin, bytes.size.toLong()),
                url = { VoiceModelSource.accurateUrl("voice-models-2", it) }, freeBytes = { Long.MAX_VALUE },
            )
        },
        background = Executor { queue += it },
        onMain = { it() },
        ready = { models.accurateReady },
        bytes = { models.accurateBytesOnDisk() },
        delete = { models.removeAccurate() },
    )

    private fun placeBase() {
        File(dir, VoiceModels.SPEECH_FILE).writeBytes(bytes)
        File(dir, VoiceModels.SPEECH_FILE + VoiceModels.NOTE_SUFFIX).writeText(pin)
    }

    @Test
    fun theCatalogPinsOneFileOnANewReleaseAndTheBuildOffersIt() {
        assertEquals("voice-models-2", VoiceModels.ACCURATE_TAG)
        assertEquals("ggml-small-q5_1.bin", VoiceModels.ACCURATE_FILE)
        assertEquals(190_085_487L, VoiceModels.ACCURATE_BYTES)
        assertTrue(Regex("[0-9a-f]{64}").matches(VoiceModels.ACCURATE_SHA256))
        assertTrue(VoiceModels.ACCURATE_OFFERED)
        assertEquals(181, VoiceModels.ACCURATE_MEGABYTES, "the size the button shows")
    }

    @Test
    fun onlyItsOwnReleasesAreEverPutIntoALink() {
        assertEquals("https://github.com/namanwtf/kaon/releases/download/voice-models-2/x.bin", VoiceModelSource.accurateUrl("voice-models-2", "x.bin"))
        for (bad in listOf("voice-models-1", "voice-models-0", "prediction-packs-2", "voice-models-2/../x", "")) {
            assertFailsWith<IllegalArgumentException>(bad) { VoiceModelSource.accurateUrl(bad, "x.bin") }
        }
    }

    @Test
    fun aTapDownloadsIntoItsOwnFolderAndTheBaseModelIsNotTouched() {
        placeBase()
        val c = controller()
        assertEquals(SpeechModelState.Missing, c.state)
        c.download()
        assertTrue(asked.isEmpty(), "nothing is asked before the background thread runs")
        runBackground()
        assertIs<SpeechModelState.Ready>(c.state)
        assertTrue(models.accurateReady)
        assertEquals(listOf("https://github.com/namanwtf/kaon/releases/download/voice-models-2/$name"), asked)
        assertTrue(File(models.accurateDir, name).isFile)
        assertTrue(models.speechReady, "the base model is still there")
        c.remove()
        runBackground()
        assertEquals(SpeechModelState.Missing, c.state)
        assertFalse(models.accurateDir.exists())
        assertTrue(models.speechReady, "removing it leaves the base model")
    }

    @Test
    fun anUnpublishedReleaseIsAFailureTheScreenSaysIsNotAvailableYet() {
        status = 404
        val c = controller()
        c.download()
        runBackground()
        val failed = assertIs<SpeechModelState.Failed>(c.state)
        assertEquals(ErrorKind.HTTP, failed.error.kind)
        assertEquals("404", failed.error.detail, "AccurateVoiceCard shows ui_voice_accurate_not_published for this")
        assertFalse(models.accurateReady)
        assertEquals(1, asked.size, "asked once, on the tap; never again by itself")
    }

    @Test
    fun removingTheBaseModelRemovesItTooAndItsRoomIsCounted() {
        placeBase()
        val c = controller()
        c.download()
        runBackground()
        assertTrue(models.bytesOnDisk() >= 2L * bytes.size, "the base card counts both")
        models.remove()
        assertFalse(models.speechReady)
        assertFalse(models.accurateReady)
        assertFalse(models.accurateDir.exists())
    }

    @Test
    fun aFileWithoutItsNoteOrForAnotherPinIsNotTrusted() {
        models.accurateDir.mkdirs()
        File(models.accurateDir, name).writeBytes(bytes)
        assertFalse(models.accurateReady)
        File(models.accurateDir, name + VoiceModels.NOTE_SUFFIX).writeText("0".repeat(64))
        assertFalse(models.accurateReady)
        File(models.accurateDir, name + VoiceModels.NOTE_SUFFIX).writeText(pin)
        assertTrue(models.accurateReady)
        assertFalse(VoiceModels(dir, pin, pin, accuratePin = "", accurateName = name).accurateReady, "a build without a pin trusts nothing")
        assertNull(VoiceModels(dir, pin, pin, accuratePin = pin, accurateName = "").accurate)
    }

    // ---- which model a dictation loads ----

    private fun accurateOnPhone() {
        placeBase()
        models.accurateDir.mkdirs()
        File(models.accurateDir, name).writeBytes(bytes)
        File(models.accurateDir, name + VoiceModels.NOTE_SUFFIX).writeText(pin)
    }

    @Test
    fun theAccurateModelIsLoadedWhenItIsThereAndThePhoneHasRoom() {
        accurateOnPhone()
        val base = File(dir, VoiceModels.SPEECH_FILE)
        assertEquals(name, BuiltInEngine.loadSpeech(models, base, { true }) { it.name })
        assertEquals(VoiceModels.SPEECH_FILE, BuiltInEngine.loadSpeech(models, base, { false }) { it.name }, "short of memory: the base model")
        // it does not load: the base model, in the same dictation
        assertEquals(VoiceModels.SPEECH_FILE, BuiltInEngine.loadSpeech(models, base, { true }) { if (it.name == name) null else it.name })
        assertEquals(VoiceModels.SPEECH_FILE, BuiltInEngine.loadSpeech(models, base, { true }) { if (it.name == name) error("oom") else it.name })
    }

    @Test
    fun withoutItTheBaseModelIsLoadedAsIn0136() {
        placeBase()
        val base = File(dir, VoiceModels.SPEECH_FILE)
        var roomAsked = false
        assertEquals(VoiceModels.SPEECH_FILE, BuiltInEngine.loadSpeech(models, base, { roomAsked = true; true }) { it.name })
        assertFalse(roomAsked, "no memory check without the file")
        File(dir, VoiceModels.SPEECH_FILE + VoiceModels.NOTE_SUFFIX).delete()
        assertNull(BuiltInEngine.loadSpeech(models, base, { true }) { it.name }, "an unverified base model is never loaded")
    }

    @Test
    fun theMemoryCheckWantsABigPhoneWithRoomNow() {
        val gb = 1L shl 30
        assertTrue(VoiceModels.roomForAccurate(totalMem = 6 * gb, availMem = 2 * gb, lowMemory = false, lowRamDevice = false))
        assertFalse(VoiceModels.roomForAccurate(3 * gb, 2 * gb, false, false), "3 GB phones use the base model")
        assertFalse(VoiceModels.roomForAccurate(8 * gb, 500L shl 20, false, false), "not enough free now")
        assertFalse(VoiceModels.roomForAccurate(8 * gb, 4 * gb, true, false), "Android says memory is short")
        assertFalse(VoiceModels.roomForAccurate(8 * gb, 4 * gb, false, true), "a low-RAM phone")
    }
}
