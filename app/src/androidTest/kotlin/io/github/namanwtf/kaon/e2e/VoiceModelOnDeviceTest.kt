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
