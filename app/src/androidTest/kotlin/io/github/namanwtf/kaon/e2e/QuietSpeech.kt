package io.github.namanwtf.kaon.e2e

import io.github.namanwtf.kaon.voice.audio.EndpointConfig
import io.github.namanwtf.kaon.voice.audio.Endpointer
import io.github.namanwtf.kaon.voice.audio.SpeechDetector
import io.github.namanwtf.kaon.voice.audio.SpeechGain
import io.github.namanwtf.kaon.voice.session.AudioSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.random.Random

/**
 * The speech for "Hear quieter speech" on the emulator (VoiceModelOnDeviceTest): `jfk.wav` from whisper.cpp's samples (MIT;
 * a public domain speech of 1961), put into this test APK's assets by the build (`speechSampleForDeviceTests` in
 * app/build.gradle.kts), never into the app. The emulator has no real microphone: the samples reach the dictation session
 * through [SceneMic], as the JVM tests feed theirs.
 */
object QuietSpeech {
    const val TEXT = "And so my fellow Americans, ask not what your country can do for you, ask what you can do for your country."

    /** 16-bit PCM mono 16 kHz WAV to floats in -1..1. */
    fun decodeWav(bytes: ByteArray): FloatArray {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "not a WAV file" }
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val len = b.getInt(pos + 4)
            if (id == "data") {
                val n = minOf(len, bytes.size - pos - 8) / 2
                return FloatArray(n) { b.getShort(pos + 8 + 2 * it) / 32768f }
            }
            pos += 8 + len + (len and 1)
        }
        error("no data chunk")
    }

    /**
     * The recording scaled by [db] decibels, with 1 s before it and 10 s after it of its own background (the 1.15 s pause after
     * "Americans", looped and scaled the same way, so the room does not jump where the speech starts), plus a faint seeded
     * white noise (-80 dBFS) so that no stretch is digital silence. The same scene as the JVM evaluation's.
     */
    fun scene(pcm: FloatArray, db: Double): FloatArray {
        val room = pcm.copyOfRange(34_304, 52_736)
        val lead = 16_000
        val out = FloatArray(lead + pcm.size + 160_000)
        val g = 10.0.pow(db / 20).toFloat()
        for (i in 0 until lead) out[i] = room[(lead - 1 - i) % room.size] * g
        for (i in lead + pcm.size until out.size) out[i] = room[(i - lead - pcm.size) % room.size] * g
        for (i in pcm.indices) out[lead + i] = pcm[i] * g
        val r = Random(7)
        for (i in out.indices) out[i] += (r.nextFloat() * 2f - 1f) * 0.0001f * 1.7320508f
        return out
    }

    /** Plays [pcm] as a microphone would, then the faint noise of its last second; never blocks. */
    class SceneMic(private val pcm: FloatArray) : AudioSource {
        private var pos = 0
        override fun start() = true
        override fun read(buffer: FloatArray, count: Int): Int {
            for (i in 0 until count) {
                val p = pos + i
                buffer[i] = if (p < pcm.size) pcm[p] else pcm[pcm.size - 16_000 + p % 16_000]
            }
            pos += count
            return count
        }
        override fun stop() {}
    }

    /** What a detector made of a scene: frames at or above 0.5, the highest probability, and when the endpointer started (ms). */
    data class Detection(val speechFrames: Int, val maxProbability: Float, val startMs: Int?)

    /** Runs [detector] over [scene] in the session's 4-frame chunks, through [SpeechGain] when [boost]. */
    fun detect(detector: SpeechDetector, scene: FloatArray, boost: Boolean): Detection {
        val frame = detector.frameSize
        val chunk = FloatArray(frame * 4)
        val probs = FloatArray(4)
        val gain = SpeechGain(frame)
        val ep = Endpointer(EndpointConfig(noSpeechTimeoutMs = 60_000))
        var speech = 0
        var max = 0f
        var start: Int? = null
        var f = 0
        var pos = 0
        detector.reset()
        while (pos + chunk.size <= scene.size) {
            System.arraycopy(scene, pos, chunk, 0, chunk.size)
            if (boost) gain.process(chunk, chunk.size)
            val n = detector.process(chunk, chunk.size, probs)
            for (i in 0 until n) {
                if (probs[i] >= 0.5f) speech++
                if (probs[i] > max) max = probs[i]
                if (ep.onFrame(probs[i]) == Endpointer.Event.SPEECH_STARTED && start == null) start = (f + i) * frame / 16 - 1_000
            }
            f += 4
            pos += chunk.size
        }
        return Detection(speech, max, start)
    }

    /** Word error rate of [hyp] against [ref] (case and punctuation ignored). */
    fun wordErrorRate(ref: String, hyp: String): Double {
        fun words(s: String) = s.lowercase().replace(Regex("[^a-z0-9' ]"), " ").split(' ').filter { it.isNotBlank() }
        val r = words(ref)
        val h = words(hyp)
        val d = Array(r.size + 1) { IntArray(h.size + 1) }
        for (i in 0..r.size) d[i][0] = i
        for (j in 0..h.size) d[0][j] = j
        for (i in 1..r.size) for (j in 1..h.size) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (r[i - 1] == h[j - 1]) 0 else 1)
        }
        return d[r.size][h.size].toDouble() / r.size
    }
}
