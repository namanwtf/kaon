package io.github.namanwtf.kaon.e2e

import io.github.namanwtf.kaon.voice.audio.EndpointConfig
import io.github.namanwtf.kaon.voice.audio.Endpointer
import io.github.namanwtf.kaon.voice.audio.SpeechDetector
import io.github.namanwtf.kaon.voice.audio.SpeechGain
import io.github.namanwtf.kaon.voice.audio.TalkerGate
import io.github.namanwtf.kaon.voice.session.AudioSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.sqrt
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

    /**
     * What a detector made of a scene: frames at or above 0.5, the highest probability, when the endpointer first started
     * (ms from the recording's first sample, the scene having 1 s before it), and every start and end (ms from the scene's
     * start), and whether an utterance was still open at the end.
     */
    data class Detection(val speechFrames: Int, val maxProbability: Float, val startMs: Int?, val starts: List<Int>, val ends: List<Int>, val open: Boolean)

    /**
     * Runs [detector] over [scene] in the session's 4-frame chunks as DictationSession does (continuous): with [boost],
     * through [SpeechGain] (at most [maxGain]) before the detector and [TalkerGate] after it.
     */
    fun detect(detector: SpeechDetector, scene: FloatArray, boost: Boolean, maxGain: Float = SpeechGain.MAX_GAIN): Detection {
        val frame = detector.frameSize
        val chunk = FloatArray(frame * 4)
        val probs = FloatArray(4)
        val gain = SpeechGain(frame, maxGain)
        val talker = TalkerGate()
        val ep = Endpointer(EndpointConfig(noSpeechTimeoutMs = 600_000))
        var speech = 0
        var max = 0f
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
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
                val p = if (boost && i < gain.frames) talker.filter(probs[i], gain.frameLevel(i), gain.frameGain(i), gain.frameSyllable(i), ep.inSpeech, gain.frameSyllableOnset(i)) else probs[i]
                val e = if (boost && talker.takeStart()) ep.forceStart() else ep.onFrame(p)
                val ms = (f + i) * frame / 16
                if (e == Endpointer.Event.SPEECH_STARTED) starts += ms
                if (e == Endpointer.Event.SPEECH_ENDED || e == Endpointer.Event.MAX_LENGTH) { ends += ms; ep.reset() }
            }
            f += 4
            pos += chunk.size
        }
        return Detection(speech, max, starts.firstOrNull()?.let { it - 1_000 }, starts, ends, ep.inSpeech)
    }

    // ---- background sound (the review's scenes; the JVM's BackgroundScenes, fewer of them) ---------------------------------

    private fun rms(x: FloatArray, from: Int, to: Int): Float {
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return sqrt(s / maxOf(1, to - from)).toFloat()
    }

    private fun noise(n: Int, level: Float, seed: Int): FloatArray {
        val r = Random(seed)
        return FloatArray(n) { (r.nextFloat() * 2f - 1f) * level * 1.7320508f }
    }

    /** [talkers] copies of the recording at even offsets, looped, at RMS [level]. */
    private fun babble(pcm: FloatArray, n: Int, level: Float, talkers: Int): FloatArray {
        val out = FloatArray(n) { i -> var s = 0f; for (t in 0 until talkers) s += pcm[(i + t * (pcm.size / talkers) + 1_000 * t) % pcm.size]; s }
        val g = level / rms(out, 0, out.size)
        for (i in out.indices) out[i] *= g
        return out
    }

    private fun mix(n: Int, vararg parts: Pair<Int, FloatArray>): FloatArray {
        val out = FloatArray(n)
        for ((at, p) in parts) for (i in p.indices) if (at + i < n) out[at + i] += p[i]
        return out
    }

    /**
     * A background scene: where the user's last word ends (ms; -1: no user), and whether the boost must not start an
     * utterance in it (where Silero alone did not): a crowd must not; a few talkers at a quiet user's level are heard as a
     * user would be (docs/VOICE.md, "Background sound").
     */
    class Background(val name: String, val pcm: FloatArray, val userEndMs: Int, val noBoostedStart: Boolean = false)

    fun backgrounds(pcm: FloatArray): List<Background> {
        var last = 0
        var f = 0
        while (f + 512 <= pcm.size) { if (rms(pcm, f, f + 512) > 0.1f) last = f + 512; f += 512 }
        val lead = 16_000
        val user = FloatArray(pcm.size) { pcm[it] * 10.0.pow(-34.0 / 20).toFloat() } // speech at RMS 0.0043
        val end = lead + last
        val n20 = 20 * 16_000
        val nUser = lead + pcm.size + 15 * 16_000
        return listOf(
            Background("8 talkers at -56 dBFS", mix(n20, 0 to noise(n20, 0.0002f, 1), 0 to babble(pcm, n20, 0.0016f, 8)), -1, noBoostedStart = true),
            Background("4 talkers at -56 dBFS", mix(n20, 0 to noise(n20, 0.0002f, 1), 0 to babble(pcm, n20, 0.0016f, 4)), -1),
            Background("user, then babble 14 dB under", mix(nUser, 0 to noise(nUser, 0.0002f, 3), lead to user, lead + pcm.size to babble(pcm, 15 * 16_000, 0.00086f, 4)), end / 16),
            Background("user, then a fan 2 s after", mix(nUser, 0 to noise(nUser, 0.0002f, 7), lead to user, end + 32_000 to noise(nUser - end - 32_000, 0.003f, 8)), end / 16),
        )
    }

    /** One voice, not the user, whose speech is at RMS [level], in a faint room (-74 dBFS); 2 s of it and 3 s of the room after. */
    fun distantVoice(pcm: FloatArray, level: Float): FloatArray {
        var loud = 0f
        var f = 0
        while (f + 512 <= pcm.size) { loud = maxOf(loud, rms(pcm, f, f + 512)); f += 512 }
        var s = 0.0
        var k = 0
        f = 0
        while (f + 512 <= pcm.size) { val r = rms(pcm, f, f + 512); if (r > loud * 0.1f) { s += r.toDouble() * r; k++ }; f += 512 }
        val g = level / sqrt(s / maxOf(1, k)).toFloat()
        val lead = 16_000
        val n = lead + 2 * pcm.size + 3 * 16_000
        val v = FloatArray(2 * pcm.size) { pcm[it % pcm.size] * g }
        return mix(n, 0 to noise(n, 0.0002f, 2), lead to v)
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
