package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.audio.LazyDetector
import io.github.namanwtf.kaon.voice.engine.ModelSource
import io.github.namanwtf.kaon.voice.engine.Recognizer
import io.github.namanwtf.kaon.voice.engine.SileroVad
import io.github.namanwtf.kaon.voice.engine.Transcription
import io.github.namanwtf.kaon.voice.engine.WhisperContext
import io.github.namanwtf.kaon.voice.session.AudioSource
import io.github.namanwtf.kaon.voice.session.DictationSession
import io.github.namanwtf.kaon.voice.session.SessionConfig
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voice.text.DefaultDictationCleaner
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceError
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import org.junit.Assume.assumeTrue

/**
 * What "Show words as I speak" costs, measured with the real model (docs/VOICE.md, "Words as you speak: what it costs"). Not a
 * test: it runs only when the build is given a folder with the native library built for this computer, the two model files and
 * recordings (`./gradlew :voiceengine:testDebugUnitTest --tests '*LiveTextCostBench*' -Pkaon.voiceBench=DIR`; DIR holds
 * lib/libkaonwhisper.so, models/ggml-base-q5_1.bin, models/ggml-silero-v6.2.0.bin, the recordings in audio/ (WAV, 16 kHz mono 16 bit) and
 * audio/refs.tsv: name, then the words said). Every recording is dictated through the real [DictationSession] three times: without
 * partials, with 0.1.36's partials, and with the live previews; the audio is played at [speed] times real time (a phone slower
 * than this computer is like a faster speaker). Prints, per mode, the model's CPU time per minute of speech and the final texts.
 */
class LiveTextCostBench {
    private val dir = System.getProperty("kaon.voiceBench")?.let(::File)
    private val speed = System.getProperty("kaon.voiceBenchSpeed")?.toDoubleOrNull() ?: 1.0
    private val threads = System.getProperty("kaon.voiceBenchThreads")?.toIntOrNull() ?: 2
    private val only = System.getProperty("kaon.voiceBenchModes")?.split(',')?.toSet()
    private val model = System.getProperty("kaon.voiceBenchModel") ?: "ggml-base-q5_1.bin"

    private val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
    private fun cpuNs() = os.processCpuTime

    private class Calls {
        var previews = 0
        var finals = 0
        var previewCpu = 0L
        var finalCpu = 0L
        var previewWall = 0L
        var finalWall = 0L
    }

    /** The real model, timed: the process's CPU time around each call (the capture thread's few percent included). */
    private inner class Timed(private val inner: Recognizer, private val calls: Calls) : Recognizer {
        private fun <T> time(final: Boolean, block: () -> T): T {
            val c = cpuNs()
            val w = System.nanoTime()
            try {
                return block()
            } finally {
                val dc = cpuNs() - c
                val dw = System.nanoTime() - w
                synchronized(calls) {
                    if (final) { calls.finals++; calls.finalCpu += dc; calls.finalWall += dw } else { calls.previews++; calls.previewCpu += dc; calls.previewWall += dw }
                }
            }
        }

        override fun transcribe(pcm: FloatArray, length: Int, language: String, threads: Int, fast: Boolean, prompt: String?, ticket: Int): Transcription? =
            time(!fast) { inner.transcribe(pcm, length, language, threads, fast, prompt, ticket) }

        override fun preview(pcm: FloatArray, length: Int, language: String, threads: Int, prompt: String?, ticket: Int, window: Int): Transcription? =
            time(false) { inner.preview(pcm, length, language, threads, prompt, ticket, window) }

        override fun cancel() = inner.cancel()
        override fun abort(ticket: Int) = inner.abort(ticket)
        override fun close() = inner.close()
    }

    /** Plays a scene at [speed] times real time, in the session's 128 ms reads. */
    private inner class Paced(private val pcm: FloatArray) : AudioSource {
        private var pos = 0
        private var t0 = 0L
        @Volatile private var stopped = false
        override fun start(): Boolean { t0 = System.nanoTime(); return true }
        override fun read(buffer: FloatArray, count: Int): Int {
            if (stopped) return -1
            val due = t0 + ((pos + count) * 1e9 / 16_000 / speed).toLong()
            val wait = due - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            for (i in 0 until count) buffer[i] = if (pos + i < pcm.size) pcm[pos + i] else 0f
            pos += count
            return count
        }
        override fun stop() { stopped = true }
    }

    private fun scene(speech: FloatArray): FloatArray {
        val lead = 8_000
        val out = FloatArray(lead + speech.size + 40_000)
        for (i in speech.indices) out[lead + i] = speech[i]
        val r = Random(3)
        for (i in out.indices) out[i] += (r.nextFloat() * 2f - 1f) * 0.0005f
        return out
    }

    private data class Run(val text: String, val previews: List<Pair<Long, String>>, val calls: Calls, val sessionCpu: Long, val firstPreviewMs: Long?)

    private fun dictate(pcm: FloatArray, config: SessionConfig): Run {
        val calls = Calls()
        val texts = mutableListOf<String>()
        val previews = mutableListOf<Pair<Long, String>>()
        val done = CountDownLatch(1)
        var spoke = 0L
        val modelFile = File(dir, "models/$model")
        val vadFile = File(dir, "models/ggml-silero-v6.2.0.bin")
        val detector = LazyDetector(SileroVad.FRAME) { SileroVad.load(ModelSource.File(vadFile.path)) }
        val listener = object : SessionListener {
            override fun onReady() {}
            override fun onSpeechStarted() { spoke = System.nanoTime() }
            override fun onPartial(text: String) { synchronized(previews) { previews += (System.nanoTime() - spoke) / 1_000_000 to text } }
            override fun onFinal(text: String, language: String?, utterance: Int) { synchronized(texts) { texts += text } }
            override fun onLevel(level: Float) {}
            override fun onError(error: VoiceError, message: String?) { println("error $error $message") }
            override fun onEnded(reason: EndReason) { done.countDown() }
        }
        val c0 = cpuNs()
        val session = DictationSession(
            config = config,
            audio = Paced(scene(pcm)),
            detector = detector,
            loadRecognizer = { WhisperContext.load(ModelSource.File(modelFile.path))?.let { Timed(it, calls) } },
            cleaner = DefaultDictationCleaner(),
            listener = listener,
            onClose = { detector.close() },
        )
        session.start()
        check(done.await(600, TimeUnit.SECONDS)) { "the dictation did not end" }
        val first = previews.firstOrNull()?.first
        return Run(texts.joinToString(" "), previews.toList(), calls, cpuNs() - c0, first)
    }

    @Test
    fun measure() {
        assumeTrue("set -Pkaon.voiceBench=DIR to measure (see the class comment)", dir != null && File(dir, "audio/refs.tsv").isFile)
        val refs = File(dir, "audio/refs.tsv").readLines().filter { it.isNotBlank() }.map { it.split('\t') }
        val language = { name: String -> if (name.startsWith("hi")) "hi" else "en" }
        val base = SessionConfig(maxSeconds = 60, threads = threads)
        val modes = linkedMapOf(
            "final-only" to base.copy(partials = false),
            "0.1.36" to base.copy(partials = true),
            "live" to base.copy(partials = true, live = true),
            "live-w64" to base.copy(partials = true, live = true, liveWindowHeadroom = 64, liveMinWindow = 128),
            "live-w32" to base.copy(partials = true, live = true, liveWindowHeadroom = 32, liveMinWindow = 64),
            "live-w64-slow" to base.copy(partials = true, live = true, liveWindowHeadroom = 64, liveMinWindow = 128, liveStepMs = 1_500),
        ).filterKeys { only == null || it in only }
        // warm up: the library, the model file in the page cache, the JIT
        dictate(SpeechSample.decodeWav(File(dir, "audio/${refs.first()[0]}.wav").readBytes()), base.copy(partials = false))
        println("speed ${speed}x real time, $threads threads, model $model")
        val totals = modes.keys.associateWith { LongArray(6) } // previews, preview cpu, finals, final cpu, session cpu, speech ms
        for ((name, ref) in refs) {
            val pcm = SpeechSample.decodeWav(File(dir, "audio/$name.wav").readBytes())
            val ms = pcm.size / 16L
            for ((mode, cfg) in modes) {
                val r = dictate(pcm, cfg.copy(language = language(name)))
                val t = totals.getValue(mode)
                t[0] += r.calls.previews; t[1] += r.calls.previewCpu; t[2] += r.calls.finals; t[3] += r.calls.finalCpu; t[4] += r.sessionCpu; t[5] += ms
                val wer = if (language(name) == "en") "%.2f".format(SpeechSample.wordErrorRate(ref, r.text)) else "-"
                println("$name\t${ms}ms\t$mode\tpreviews=${r.calls.previews} (${r.calls.previewCpu / 1_000_000} ms cpu, ${r.calls.previewWall / 1_000_000} ms wall)\tfinal=${r.calls.finalCpu / 1_000_000} ms cpu (${r.calls.finalWall / 1_000_000} ms wall)\tfirst=${r.firstPreviewMs}ms\twer=$wer\t${r.text}")
                for ((at, p) in r.previews) println("\t\t+${at}ms\t$p")
            }
        }
        println("mode\tspeech s\tpreviews/min\tpreview cpu s/min\tfinal cpu s/min\tsession cpu s/min\textra over final-only")
        val ref = totals["final-only"]
        for ((mode, t) in totals) {
            val min = t[5] / 60_000.0
            val extra = if (ref != null) "%+.0f%%".format(100.0 * (t[1] + t[3] - ref[1] - ref[3]) / (ref[1] + ref[3])) else "-"
            // (the extra goes after the format: its "%" is not a conversion)
            println("$mode\t%.1f\t%.1f\t%.2f\t%.2f\t%.2f\t".format(t[5] / 1000.0, t[0] / min, t[1] / 1e9 / min, t[3] / 1e9 / min, t[4] / 1e9 / min) + extra)
        }
    }
}
