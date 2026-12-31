package io.github.namanwtf.kaon.e2e

import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.dictation.BuiltInEngine
import io.github.namanwtf.kaon.dictation.KeyboardVoiceEngine
import io.github.namanwtf.kaon.dictation.SpeechPackCatalog
import io.github.namanwtf.kaon.dictation.SpeechPacks
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.PickedFile
import io.github.namanwtf.kaon.updater.PickedFilesClient
import io.github.namanwtf.kaon.updates.SpeechPackController
import io.github.namanwtf.kaon.voice.engine.TinyAsrContext
import io.github.namanwtf.kaon.voice.session.AudioSource
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceError
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * "Voice packs" on the emulator (docs/VOICE.md): the real TinyASR engine for x86_64 and the English pack, dictating the repository's
 * speech recording (whisper.cpp's samples/jfk.wav, the same one "Hear quieter speech" uses) with no speech model on the phone at
 * all: a pack works alone. Only with the instrumentation argument [ARG]=true (E2E passes it); then a missing file fails the test,
 * it is never skipped.
 *
 * The files: E2E's job fetches them at CI time (tools/voice/fetch_device_test_packs.sh: the engine built from source and
 * compared with its pin, TinyASR's files from the commit the packs' release is made from, or from that release once it is
 * published; each checked against the catalog's SHA-256), and the build puts them into this test APK's assets, never into the
 * app's. They reach the app's private folder through the offline edition's import ([PickedFilesClient]), the same downloader,
 * pins, unpacking and folder as a tap on "Download voice pack". The Hindi pack, when the job fetched it, is imported and loaded too.
 *
 * Measured and logged under the tag `KaonVoicePack` (the workflow prints them): the words, their error rate against the speech's
 * text, the process's CPU time per second of audio while the pack dictates, and whether streaming previews came.
 */
@RunWith(AndroidJUnit4::class)
class VoicePackOnDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun theFilesAreInPlace() {
        assumeTrue("only with the instrumentation argument $ARG=true", InstrumentationRegistry.getArguments().getString(ARG) == "true")
        val c = SpeechPackCatalog.of(context)
        assertTrue("the app's catalog offers voice packs", c.offered)
        val packs = SpeechPacks(context)
        importPack(packs, c, ENGLISH)
        assertTrue("the English pack is verified in the app's folder", packs.ready(ENGLISH, c))
        assertTrue("with the session's own voice detector", packs.detectorReady())
        engineAndPackLoad(packs, c)
    }

    /** The engine is the pinned file and loads, and the pack opens with it; when not, the failure says which and why. */
    private fun engineAndPackLoad(packs: SpeechPacks, c: SpeechPackCatalog) {
        val pin = packs.engine(c)!!
        val engine = File(packs.dir, pin.localName)
        val files = (listOfNotNull(pin, c.vad, c.packs[ENGLISH])).joinToString { f ->
            val file = File(packs.dir, f.localName)
            val head = if (file.isFile) file.inputStream().use { i -> ByteArray(4).also { i.read(it) } }.joinToString("") { "%02x".format(it) } else "-"
            "${f.localName} ${if (file.isFile) file.length() else -1} bytes, mode %o, starts $head".format(
                try { android.system.Os.stat(file.path).st_mode and 0b111_111_111 } catch (_: Exception) { 0 })
        }
        log("files: $files; ABIs ${android.os.Build.SUPPORTED_ABIS.toList()}")
        if (!SpeechPacks.loadEngine(engine, pin)) {
            // why: the same load without the pin's checks, for its message (the library is then loaded in this process)
            val why = try { System.load(engine.absolutePath); "it loads from its own path" } catch (t: Throwable) { "$t" }
            log("the engine does not load: $why")
            throw AssertionError("the engine does not load ($why; $files)")
        }
        val vad = File(packs.dir, c.vad!!.localName).path
        val pack = File(packs.dir, c.packs.getValue(ENGLISH).localName).path
        val r = TinyAsrContext.load(pack, vad, "en", "en", 2)
        val why = TinyAsrContext.lastLoadError
        log("the engine loads (from ${TinyAsrContext.libraryPath}); the English pack ${if (r == null) "does not open: $why" else "opens"}")
        assertTrue("the English pack opens with the engine ($why; $files)", r != null)
        r?.close()
    }

    /** The pack's files from this test APK's assets, through the offline edition's import path; a missing one fails the test. */
    private fun importPack(packs: SpeechPacks, c: SpeechPackCatalog, pack: String) {
        if (packs.ready(pack, c)) return
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val files = SpeechPackController.files(packs, pack, c)
        assertEquals("the engine, both voice detectors and the pack", 4, files.size)
        val picked = files.map { f ->
            val path = "$ASSETS/${f.name}$SUFFIX"
            val size = try {
                assets.open(path).use { input -> var n = 0L; val b = ByteArray(1 shl 16); while (true) { val r = input.read(b); if (r < 0) break; n += r }; n }
            } catch (e: java.io.IOException) {
                throw AssertionError("$path is not in the test APK (it has ${assets.list(ASSETS)?.toList()}): E2E fetches it (tools/voice/fetch_device_test_packs.sh)", e)
            }
            PickedFile(f.name, size) { assets.open(path) }
        }
        val started = SystemClock.elapsedRealtime()
        ModelDownloader(Fetcher(PickedFilesClient(files) { picked }), packs.dir, files, url = { SpeechPackController.url(c, it) })
            .download(CancelToken())
        File(packs.dir, packs.engine(c)!!.localName).setReadOnly() // as the controller's onReady does
        log("import $pack: ${packs.bytesOnDisk(pack, c)} bytes on the phone in ${SystemClock.elapsedRealtime() - started} ms (pins checked)")
    }

    /** No speech model anywhere: a folder of its own, empty, so that Whisper cannot be what dictates. */
    private fun noSpeechModel(): VoiceModels {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "no-speech-model").toFile()
        return VoiceModels(dir).also { assertFalse(it.speechReady) }
    }

    private fun dictate(partials: Boolean, language: String = "en", locale: String? = "en-US"): Collect {
        val models = noSpeechModel()
        val loader = KeyboardVoiceEngine.packLoader(SpeechPacks(context), { true }) { models.speechReady }
        val pcm = QuietSpeech.decodeWav(InstrumentationRegistry.getInstrumentation().context.assets.open("jfk.wav").use { it.readBytes() })
        val scene = QuietSpeech.scene(pcm, 0.0)
        val listener = Collect()
        val maker = BuiltInEngine.files(models, packs = loader, audio = { PacedMic(scene) })
        val cpu0 = Process.getElapsedCpuTime()
        val t0 = SystemClock.elapsedRealtime()
        val session = maker.make(
            DictationOptions(language = language, locale = locale, partials = partials, continuous = true, maxSeconds = 40, threads = 4, live = partials),
            listener,
        )
        session!!.start()
        assertTrue("the dictation ends", listener.ended.await(120, TimeUnit.SECONDS))
        listener.cpuMs = Process.getElapsedCpuTime() - cpu0
        listener.wallMs = SystemClock.elapsedRealtime() - t0
        listener.audioMs = scene.size * 1000L / 16_000
        models.dir.deleteRecursively()
        return listener
    }

    @Test
    fun theEnglishPackAloneDictatesTheRecordingWithoutTheSpeechModel() {
        val l = dictate(partials = false)
        val text = l.finals.joinToString(" ")
        val w = QuietSpeech.wordErrorRate(QuietSpeech.TEXT, text)
        log(
            "dictation, English pack alone: word error %.1f%%, %d utterances, CPU %d ms for %d ms of audio (%.3f s per audio second), %d ms, errors %s, ended %s, text '%s'".format(
                w * 100, l.finals.size, l.cpuMs, l.audioMs, l.cpuMs / l.audioMs.toDouble(), l.wallMs, l.errors, l.reason, text,
            ),
        )
        assertTrue("no error: Whisper was not needed (there is none) and the pack loaded (${l.errors})", l.errors.isEmpty())
        assertTrue("speech was detected", l.speech)
        assertTrue("the words are right (word error $w, '$text')", w <= MAX_WORD_ERROR)
        assertTrue("TinyASR reports the dictation's language", l.languages.all { it == null || it == "en" })
    }

    /** "Show words as I speak": the pack streams previews while the user speaks, then the final words. */
    @Test
    fun showWordsAsISpeakStreamsWithThePack() {
        val l = dictate(partials = true)
        val text = l.finals.joinToString(" ")
        val w = QuietSpeech.wordErrorRate(QuietSpeech.TEXT, text)
        log("previews, English pack alone: ${l.partials.size} previews, first '${l.partials.firstOrNull()}', last '${l.partials.lastOrNull()}'; word error %.1f%%; CPU %d ms for %d ms of audio".format(w * 100, l.cpuMs, l.audioMs))
        assertTrue("no error (${l.errors})", l.errors.isEmpty())
        assertTrue("previews came while speaking", l.partials.any { it.isNotBlank() })
        assertTrue("the final words are right (word error $w)", w <= MAX_WORD_ERROR)
    }

    /** "Detect the language" with only packs: the layout's pack, nothing asked (the language is the layout's). */
    @Test
    fun detectingTheLanguageWithOnlyPacksUsesTheLayoutsPack() {
        val l = dictate(partials = false, language = "auto", locale = "en-US")
        val w = QuietSpeech.wordErrorRate(QuietSpeech.TEXT, l.finals.joinToString(" "))
        log("detect the language, English layout, packs only: word error %.1f%%, errors %s".format(w * 100, l.errors))
        assertTrue("no error (${l.errors})", l.errors.isEmpty())
        assertTrue("the words are right (word error $w)", w <= MAX_WORD_ERROR)
    }

    /** The Hindi pack, when the job fetched it: imported and loaded alone (no Hindi recording is in the repository to score). */
    @Test
    fun theHindiPackImportsAndLoadsAlone() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assumeTrue("the Hindi pack was not fetched", assets.list(ASSETS)?.contains("$HINDI.tzf.gz$SUFFIX") == true)
        val c = SpeechPackCatalog.of(context)
        val packs = SpeechPacks(context)
        importPack(packs, c, HINDI)
        assertTrue(packs.ready(HINDI, c))
        val r = packs.load("hi", null, "hi-IN", threads = 4, whisperDetects = false)
        assertTrue("the Hindi pack loads (${TinyAsrContext.lastLoadError})", r != null)
        r!!.use {
            val silence = FloatArray(16_000)
            val t = it.transcribe(silence, silence.size, "hi", 4, fast = false, prompt = null)
            log("Hindi pack: loads, 1 s of silence gives '${t?.text}'")
        }
    }

    /** Plays [pcm] at the speed of a microphone (16 kHz), then the faint noise of its last second. */
    private class PacedMic(private val pcm: FloatArray) : AudioSource {
        private val inner = QuietSpeech.SceneMic(pcm)
        private var start = 0L
        private var given = 0L
        override fun start(): Boolean { start = SystemClock.elapsedRealtime(); return inner.start() }
        override fun read(buffer: FloatArray, count: Int): Int {
            val due = start + (given + count) * 1000 / 16_000
            val wait = due - SystemClock.elapsedRealtime()
            if (wait > 0) SystemClock.sleep(wait)
            given += count
            return inner.read(buffer, count)
        }
        override fun stop() = inner.stop()
    }

    private class Collect : SessionListener {
        val finals = CopyOnWriteArrayList<String>()
        val partials = CopyOnWriteArrayList<String>()
        val languages = CopyOnWriteArrayList<String?>()
        val errors = CopyOnWriteArrayList<VoiceError>()
        val ended = CountDownLatch(1)
        @Volatile var speech = false
        @Volatile var reason: EndReason? = null
        var cpuMs = 0L
        var wallMs = 0L
        var audioMs = 1L
        override fun onReady() {}
        override fun onSpeechStarted() { speech = true }
        override fun onPartial(text: String) { partials += text }
        override fun onFinal(text: String, language: String?, utterance: Int) { finals += text; languages += language }
        override fun onLevel(level: Float) {}
        override fun onError(error: VoiceError, message: String?) { errors += error; log("error $error $message") }
        override fun onEnded(reason: EndReason) { this.reason = reason; ended.countDown() }
    }

    companion object {
        const val ARG = "kaonVoicePack"
        private const val TAG = "KaonVoicePack"
        private const val ASSETS = "speech-pack"

        /** Added to each file's name in the test APK (app/build.gradle.kts, SpeechPackDeviceFilesTask). */
        private const val SUFFIX = ".asset"
        private const val ENGLISH = "en-es-it-pt"
        private const val HINDI = "hi-mr-ur"

        /** TinyASR's English pack measured 4 to 6 % word error on LibriSpeech; this short speech is clean. */
        private const val MAX_WORD_ERROR = 0.15

        private fun log(line: String) {
            Log.i(TAG, line)
        }

        /** The packs leave the app's folder: the other tests start from a phone without voice typing set up. */
        @JvmStatic
        @AfterClass
        fun removeThePacks() {
            if (InstrumentationRegistry.getArguments().getString(ARG) != "true") return
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val packs = SpeechPacks(context)
            val c = SpeechPackCatalog.of(context)
            for (p in packs.onPhone(c)) packs.remove(p, c)
            packs.dir.deleteRecursively()
        }
    }
}
