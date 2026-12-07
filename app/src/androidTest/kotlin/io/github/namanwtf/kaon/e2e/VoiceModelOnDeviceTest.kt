package io.github.namanwtf.kaon.e2e

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.UrlConnectionClient
import io.github.namanwtf.kaon.updater.VoiceModelSource
import io.github.namanwtf.kaon.voice.engine.ModelSource
import io.github.namanwtf.kaon.voice.engine.SileroVad
import io.github.namanwtf.kaon.voice.engine.WhisperContext
import io.github.namanwtf.kaon.voice.session.FileSessions
import io.github.namanwtf.kaon.voice.session.SessionConfig
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceError
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.sin

/**
 * The real speech model on an emulator, and what it costs in memory. Off unless the instrumentation argument
 * `kaonVoiceModel=true` is given (the E2E workflow's keyboard job gives it): it downloads the two model files (about 60 MB)
 * from Kaon's `voice-models-1` release with the app's own downloader, which checks them against the SHA-256 pins compiled into
 * the app, into the app's private voice folder, exactly where a tap on Download puts them. It then loads the model and
 * transcribes a short test signal, once with flash attention off and once on, sampling the process's memory meanwhile, and
 * logs the numbers under the tag `KaonVoiceMem` (the workflow prints them; docs/VOICE.md, "Memory", has the results).
 *
 * The test audio is generated here, not recorded: 0.5 s of silence, 1.5 s of a 440 Hz tone with a slow tremolo at 0.3 of full
 * scale, and 1 s of silence, 16 kHz mono. No speech and nobody's voice: what is measured is the model's memory for a 3 s
 * dictation, whose cost does not depend on what was said. The files are deleted afterwards, so the other tests see a phone
 * without the model.
 *
 * "Hear quieter speech" is measured here too, because only here are the real Silero detector and Whisper model on hand: a real
 * recording (whisper.cpp's samples/jfk.wav, in this test APK only, see [QuietSpeech]) made 20 to 38 dB quieter, as a voice
 * further from the phone, goes through the detector and through whole dictations with the gain stage off and on; the lines
 * that start with "quiet speech" in the same report hold the results (docs/VOICE.md, "Hearing quieter speech").
 */
@RunWith(AndroidJUnit4::class)
class VoiceModelOnDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun onlyWhenAsked() {
        assumeTrue(
            "the model download runs only with the instrumentation argument $ARG=true",
            InstrumentationRegistry.getArguments().getString(ARG) == "true",
        )
    }

    private fun ensureModels(): VoiceModels {
        val models = VoiceModels(context)
        if (!models.complete) {
            val started = SystemClock.elapsedRealtime()
            ModelDownloader(
                Fetcher(UrlConnectionClient()),
                models.dir,
                VoiceModelSource.files(VoiceModels.SPEECH_SHA256, VoiceModels.VAD_SHA256),
            ).download(CancelToken())
            log("download: ${models.bytesOnDisk()} bytes in ${SystemClock.elapsedRealtime() - started} ms (pins checked)")
        }
        assertTrue("both files are in place with their pin notes", models.complete)
        return models
    }

    @Test
    fun theDownloadedModelsLoadAndTranscribeWithFlashAttentionOff() = measure(flashAttention = false)

    @Test
    fun theDownloadedModelsLoadAndTranscribeWithFlashAttentionOn() = measure(flashAttention = true)

    @Test
    fun theVoiceDetectorLoadsAndRuns() {
        val models = ensureModels()
        val vad = SileroVad.load(ModelSource.File(models.vad.path))
        assertNotNull("the voice detector loads", vad)
        vad!!.use {
            val pcm = testSignal()
            val frames = (pcm.size / SileroVad.FRAME) * SileroVad.FRAME
            val out = FloatArray(frames / SileroVad.FRAME)
            assertEquals(frames / SileroVad.FRAME, it.process(pcm, frames, out))
            log("vad: ${out.size} frames, max speech probability ${"%.3f".format(out.max())}")
        }
    }

    // ---- "Hear quieter speech": the real voice detector and the real model on a recording made quieter ----------------------

    private fun jfk(): FloatArray {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("jfk.wav").use { it.readBytes() }
        return QuietSpeech.decodeWav(bytes)
    }

    /**
     * Silero (the detector the keyboard uses once the model is downloaded) over samples/jfk.wav at 0 to -38 dB, as a voice
     * further from the phone, with the gain stage off (0.1.7) and on: frames it calls speech (of 344 in the recording), its
     * highest probability, and when the endpointer (start threshold 0.5, three frames) would start the utterance.
     */
    @Test
    fun theVoiceDetectorHearsQuieterSpeechWithTheBoost() {
        val models = ensureModels()
        val pcm = jfk()
        val vad = SileroVad.load(ModelSource.File(models.vad.path))
        assertNotNull("the voice detector loads", vad)
        val found = HashMap<String, QuietSpeech.Detection>()
        vad!!.use {
            for (db in listOf(0.0, -12.0, -20.0, -26.0, -32.0, -38.0, -44.0)) for (boost in listOf(false, true)) {
                val d = QuietSpeech.detect(it, QuietSpeech.scene(pcm, db), boost)
                found["$db/$boost"] = d
                log(
                    "quiet speech, silero: %.0f dB, boost %s: %d speech frames, max probability %.3f, start %s".format(
                        db, if (boost) "on " else "off", d.speechFrames, d.maxProbability, d.startMs?.let { ms -> "$ms ms" } ?: "never",
                    ),
                )
            }
        }
        for (db in listOf(-20.0, -26.0)) assertNotNull("silero hears $db dB with the boost", found["$db/true"]!!.startMs)
    }

    /**
     * The gain stage's cap (SpeechGain.MAX_GAIN) for Silero, measured: when quiet speech starts, and whether talkers with no
     * user or a distant voice start an utterance, at caps of x8, x10, x12.6 and x16 (docs/VOICE.md, "Background sound"). Only
     * logs: the choice is made from these numbers and the JVM's.
     */
    @Test
    fun theVoiceDetectorWithTheBoostAtEachCap() {
        val models = ensureModels()
        val pcm = jfk()
        val vad = SileroVad.load(ModelSource.File(models.vad.path))
        assertNotNull("the voice detector loads", vad)
        val backgrounds = QuietSpeech.backgrounds(pcm).filter { it.userEndMs < 0 }.map { it.name to it.pcm } +
            listOf(0.0007f, 0.0005f).map { "one distant voice at RMS $it" to QuietSpeech.distantVoice(pcm, it) }
        vad!!.use {
            for (cap in listOf(8f, 10f, 12.6f, 16f)) {
                val quiet = listOf(-32.0, -38.0, -44.0).joinToString("; ") { db ->
                    val d = QuietSpeech.detect(it, QuietSpeech.scene(pcm, db), boost = true, maxGain = cap)
                    "%.0f dB %d frames, start %s".format(db, d.speechFrames, d.startMs?.let { ms -> "$ms ms" } ?: "never")
                }
                val other = backgrounds.joinToString("; ") { (name, scene) ->
                    val d = QuietSpeech.detect(it, scene, boost = true, maxGain = cap)
                    "$name: " + if (d.starts.isEmpty()) "no start" else "starts at ${d.starts.first()} ms, ${d.starts.size} utterances"
                }
                log("quiet speech, silero, cap x$cap: $quiet; $other")
            }
        }
    }

    /**
     * Silero with background sound (the review's scenes, as the JVM's BackgroundSceneEvaluationTest runs them with the energy
     * detector): talkers with no user, and babble or a fan after a quiet user, with the gain stage off (0.1.7) and on. With the
     * boost the user's last utterance must end within the hangover and half a second of their last word and nothing must
     * start after it; with a crowd and no user, the boost must not start an utterance where Silero alone did not.
     */
    @Test
    fun theVoiceDetectorWithTheBoostAndBackgroundSound() {
        val models = ensureModels()
        val pcm = jfk()
        val vad = SileroVad.load(ModelSource.File(models.vad.path))
        assertNotNull("the voice detector loads", vad)
        val problems = ArrayList<String>()
        vad!!.use {
            for (b in QuietSpeech.backgrounds(pcm)) {
                val off = QuietSpeech.detect(it, b.pcm, boost = false)
                val on = QuietSpeech.detect(it, b.pcm, boost = true)
                fun say(d: QuietSpeech.Detection): String = if (b.userEndMs < 0) {
                    if (d.starts.isEmpty()) "no start" else "starts at ${d.starts.first()} ms, ${d.starts.size} utterances${if (d.open) ", still open" else ""}"
                } else {
                    val end = d.ends.firstOrNull { e -> e >= b.userEndMs }
                    (if (end == null) "never ends" else "ends ${end - b.userEndMs} ms after the last word") +
                        d.starts.count { s -> s > b.userEndMs }.let { n -> if (n > 0) ", $n more starts" else "" }
                }
                log("quiet speech, silero, background: ${b.name}: off ${say(off)}; on ${say(on)}")
                if (b.userEndMs < 0) {
                    if (b.noBoostedStart && off.starts.isEmpty() && on.starts.isNotEmpty()) problems += "${b.name}: the boost started an utterance"
                } else {
                    val end = on.ends.firstOrNull { e -> e >= b.userEndMs }
                    if (end == null || end - b.userEndMs > 1_400 || on.starts.any { s -> s > b.userEndMs }) problems += "${b.name}: on ${say(on)}"
                }
            }
        }
        assertTrue(problems.joinToString("; "), problems.isEmpty())
    }

    /**
     * Silero with sounds the gain lifts before or during quiet speech, and with a user who puts the phone down (the third
     * review): with the boost, the user's speech must be heard at least as well as without it (the gate must not shut out
     * what Silero alone would have heard).
     */
    @Test
    fun theVoiceDetectorWithTheBoostAfterLoudSoundsAndADrop() {
        val models = ensureModels()
        val pcm = jfk()
        val vad = SileroVad.load(ModelSource.File(models.vad.path))
        assertNotNull("the voice detector loads", vad)
        val problems = ArrayList<String>()
        vad!!.use {
            for (l in QuietSpeech.lockouts(pcm)) {
                val off = QuietSpeech.heard(QuietSpeech.detect(it, l.pcm, boost = false), l.voiced)
                val d = QuietSpeech.detect(it, l.pcm, boost = true)
                val on = QuietSpeech.heard(d, l.voiced)
                log("quiet speech, silero, loud sounds: ${l.name}: off heard %.0f%%; on heard %.0f%%, %d utterances".format(100 * off, 100 * on, d.starts.size))
                if (on < off - 0.05) problems += "${l.name}: on %.2f, off %.2f".format(on, off)
            }
        }
        assertTrue(problems.joinToString("; "), problems.isEmpty())
    }

    /**
     * The whole dictation (FileSessions: the downloaded Silero and Whisper files, the session, the clean-up) on samples/jfk.wav at
     * 0 dB with "Hear quieter speech" off (0.1.7), -26 and -32 dB with it on: whether speech was detected, the transcript (all
     * utterances: continuous, so the recording's long pauses do not end it), and its word error rate against the known text.
     * One test each, so each stays inside the runner's 180 s per test (an emulator takes about 30 s for each of the three
     * utterances); three, to keep the job's time.
     */
    private fun dictate(db: Double, boost: Boolean): Pair<Boolean, Double> {
        val models = ensureModels()
        val pcm = jfk()
        val listener = Collect()
        val started = SystemClock.elapsedRealtime()
        FileSessions.create(
            speech = models.speech,
            vad = models.vad,
            config = SessionConfig(
                language = "en", partials = false, continuous = true, maxSeconds = 60, threads = 4,
                // the samples arrive at once, so every utterance waits for the model at the end
                idleAfterFinalMs = 3_000, quietSpeech = boost, finishTimeoutMs = 150_000,
            ),
            listener = listener,
            audio = QuietSpeech.SceneMic(QuietSpeech.scene(pcm, db)),
        ).start()
        assertTrue("the dictation ends", listener.ended.await(165, TimeUnit.SECONDS))
        val text = listener.finals.joinToString(" ")
        val w = QuietSpeech.wordErrorRate(QuietSpeech.TEXT, text)
        log(
            "quiet speech, dictation: %.0f dB, boost %s: speech detected %s, ended %s, %d utterances, word error %.0f%%, %d ms, text '%s'".format(
                db, if (boost) "on " else "off", listener.speech, listener.reason, listener.finals.size, w * 100,
                SystemClock.elapsedRealtime() - started, text,
            ),
        )
        return listener.speech to w
    }

    /** Asserts what the boost promises: heard, and the words right. */
    private fun dictateWithTheBoost(db: Double) {
        val (heard, w) = dictate(db, boost = true)
        assertTrue("with the boost, speech is detected at $db dB", heard)
        assertTrue("with the boost, the words are right at $db dB (word error $w)", w <= 0.25)
    }

    // full level: both settings must hear it (also the check that a freshly loaded Silero starts from a cleared state)
    // full level without the boost: also the guard that a freshly loaded Silero starts from a cleared state (it heard nothing
    // when whisper.cpp left its state uncleared); then the boost where the energy detector needs it
    @Test fun quietSpeechDictation0dBOff() { assertTrue("0 dB is heard without the boost", dictate(0.0, boost = false).first) }
    @Test fun quietSpeechDictationMinus26dBOn() = dictateWithTheBoost(-26.0)
    @Test fun quietSpeechDictationMinus32dBOn() = dictateWithTheBoost(-32.0)

    /** What one dictation reported. */
    private inner class Collect : SessionListener {
        val finals = CopyOnWriteArrayList<String>()
        val ended = CountDownLatch(1)
        @Volatile var speech = false
        @Volatile var reason: EndReason? = null
        override fun onReady() {}
        override fun onSpeechStarted() { speech = true }
        override fun onPartial(text: String) {}
        override fun onFinal(text: String, language: String?, utterance: Int) { finals += text }
        override fun onLevel(level: Float) {}
        override fun onError(error: VoiceError, message: String?) { log("quiet speech: error $error $message") }
        override fun onEnded(reason: EndReason) { this.reason = reason; ended.countDown() }
    }

    private fun measure(flashAttention: Boolean) {
        val models = ensureModels()
        System.gc()
        val baseHeap = Debug.getNativeHeapAllocatedSize()
        val basePss = pssKb()
        val sampler = Sampler().apply { start() }
        val loadStart = SystemClock.elapsedRealtime()
        val whisper = WhisperContext.load(ModelSource.File(models.speech.path), flashAttention)
        val loadMs = SystemClock.elapsedRealtime() - loadStart
        assertNotNull("the speech model loads (flash attention $flashAttention)", whisper)
        val afterLoadHeap = Debug.getNativeHeapAllocatedSize()
        val pcm = testSignal()
        val runStart = SystemClock.elapsedRealtime()
        val partial = whisper!!.transcribe(pcm, pcm.size, "en", threads = 4, fast = true, prompt = null)
        val final = whisper.transcribe(pcm, pcm.size, "en", threads = 4, fast = false, prompt = null)
        val runMs = SystemClock.elapsedRealtime() - runStart
        val meminfo = dumpsysMeminfo()
        whisper.close()
        sampler.stopAndJoin()
        val afterCloseHeap = Debug.getNativeHeapAllocatedSize()
        assertNotNull("a partial transcription returned", partial)
        assertNotNull("a final transcription returned", final)
        val mb = { b: Long -> "%.1f".format(b / 1_048_576.0) }
        log(
            "flash_attn=$flashAttention: native heap baseline ${mb(baseHeap)} MB, after load ${mb(afterLoadHeap)} MB, " +
                "peak ${mb(sampler.peakHeap)} MB (+${mb(sampler.peakHeap - baseHeap)} MB), after close ${mb(afterCloseHeap)} MB; " +
                "PSS baseline ${basePss / 1024} MB, peak ${sampler.peakPssKb / 1024} MB (+${(sampler.peakPssKb - basePss) / 1024} MB); " +
                "load $loadMs ms, partial + final $runMs ms; text '${final!!.text}'",
        )
        log("flash_attn=$flashAttention: dumpsys meminfo while loaded: $meminfo")
        assertTrue("the model's memory is freed when it is closed", afterCloseHeap - baseHeap < 16L * 1_048_576)
    }

    /** Samples the native heap every 10 ms and the process's PSS (what `dumpsys meminfo` reports) every 200 ms. */
    private class Sampler : Thread("kaon-mem-sampler") {
        @Volatile var peakHeap = 0L
        @Volatile var peakPssKb = 0L
        @Volatile private var running = true

        override fun run() {
            var n = 0
            while (running) {
                val h = Debug.getNativeHeapAllocatedSize()
                if (h > peakHeap) peakHeap = h
                if (n % 20 == 0) {
                    val p = pssKb()
                    if (p > peakPssKb) peakPssKb = p
                }
                n++
                SystemClock.sleep(10)
            }
        }

        fun stopAndJoin() {
            running = false
            join(5_000)
        }
    }

    private fun dumpsysMeminfo(): String {
        val out = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("dumpsys meminfo ${context.packageName}")
            .let { pfd -> android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() } }
        return out.lines().map { it.trim() }
            .filter { it.startsWith("Native Heap") || it.startsWith("TOTAL PSS") || it.startsWith("TOTAL RSS") || it.startsWith("TOTAL ") }
            .joinToString(" | ")
    }

    companion object {
        const val ARG = "kaonVoiceModel"
        private const val TAG = "KaonVoiceMem"

        /** Where the workflow finds the numbers (the shell's folder; the app cannot write there, the shell can). */
        const val REPORT = "/data/local/tmp/kaon-voice-mem.txt"

        private val lines = java.util.Collections.synchronizedList(ArrayList<String>())

        private fun log(line: String) {
            Log.i(TAG, line)
            lines += line
        }

        /** Writes the collected lines to [REPORT] through `dd` run by the shell (no redirection without `sh -c`). */
        private fun writeReport() {
            if (lines.isEmpty()) return
            val fds = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommandRw("dd of=$REPORT")
            try {
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(fds[1]).use { it.write((lines.joinToString("\n") + "\n").toByteArray()) }
                android.os.ParcelFileDescriptor.AutoCloseInputStream(fds[0]).use { it.readBytes() }
            } finally {
                runCatching { fds[0].close() }
                runCatching { fds[1].close() }
            }
        }

        fun pssKb(): Long = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss.toLong()

        /** 0.5 s silence, 1.5 s of a 440 Hz tone (0.3 of full scale, 3 Hz tremolo), 1 s silence; 16 kHz mono. Generated, not recorded. */
        fun testSignal(): FloatArray {
            val rate = WhisperContext.SAMPLE_RATE
            val pcm = FloatArray(rate * 3)
            for (i in rate / 2 until rate * 2) {
                val t = i.toDouble() / rate
                pcm[i] = (0.3 * (0.75 + 0.25 * sin(2 * PI * 3 * t)) * sin(2 * PI * 440 * t)).toFloat()
            }
            return pcm
        }

        @JvmStatic
        @AfterClass
        fun deleteTheModels() {
            if (InstrumentationRegistry.getArguments().getString(ARG) != "true") return
            VoiceModels(InstrumentationRegistry.getInstrumentation().targetContext).remove()
            runCatching { writeReport() }.onFailure { Log.w(TAG, "could not write $REPORT: $it") }
        }
    }
}
