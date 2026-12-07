package io.github.namanwtf.kaon.voice

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.random.Random

/**
 * A real speech recording for the tests: `samples/jfk.wav` of the whisper.cpp submodule (third_party/whisper.cpp, MIT
 * licence; the recording itself is a public domain speech of 1961). 11 s, 16 kHz mono, 16 bit. The build copies it out of the
 * submodule (task speechSampleForTests in voiceengine/build.gradle.kts) and names it in the system property
 * kaon.speechSample. Only tests read it; it is never packaged.
 */
object SpeechSample {
    const val TEXT = "And so my fellow Americans, ask not what your country can do for you, ask what you can do for your country."

    /** The samples, or null when the build had no submodule to take them from (run tools/voice/checkout_whisper.sh). */
    val jfk: FloatArray? by lazy {
        System.getProperty("kaon.speechSample")?.let(::File)?.takeIf { it.isFile }?.let { decodeWav(it.readBytes()) }
    }

    /** 16-bit PCM mono WAV to floats in -1..1. */
    fun decodeWav(bytes: ByteArray): FloatArray {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "not a WAV file" }
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val len = b.getInt(pos + 4)
            if (id == "fmt ") {
                require(b.getShort(pos + 8).toInt() == 1 && b.getShort(pos + 10).toInt() == 1) { "not mono PCM" }
                require(b.getInt(pos + 12) == 16_000 && b.getShort(pos + 22).toInt() == 16) { "not 16 kHz 16 bit" }
            }
            if (id == "data") {
                val n = minOf(len, bytes.size - pos - 8) / 2
                return FloatArray(n) { b.getShort(pos + 8 + 2 * it) / 32768f }
            }
            pos += 8 + len + (len and 1)
        }
        error("no data chunk")
    }

    /** The recording's own background (its tape hiss) in the 1.15 s pause after "Americans": samples 34 304 to 52 736. */
    fun room(pcm: FloatArray): FloatArray = pcm.copyOfRange(34_304, 52_736)

    /**
     * [pcm] scaled by [db] decibels, after [leadMs] and followed by [tailMs] of [room] (looped; silence when null) scaled the
     * same way, so the background does not jump where the speech starts, with white noise of RMS [noiseRms] (seeded, so
     * every run is the same) added everywhere.
     */
    fun scene(
        pcm: FloatArray,
        db: Double,
        noiseRms: Float = 0f,
        leadMs: Int = 1_000,
        tailMs: Int = 10_000,
        room: FloatArray? = jfk?.let { room(it) },
        seed: Int = 7,
    ): FloatArray {
        val lead = leadMs * 16
        val out = FloatArray(lead + pcm.size + tailMs * 16)
        val g = 10.0.pow(db / 20).toFloat()
        if (room != null && room.isNotEmpty()) {
            for (i in 0 until lead) out[i] = room[(lead - 1 - i) % room.size] * g
            for (i in lead + pcm.size until out.size) out[i] = room[(i - lead - pcm.size) % room.size] * g
        }
        for (i in pcm.indices) out[lead + i] = pcm[i] * g
        if (noiseRms > 0f) {
            val r = Random(seed)
            val a = noiseRms * 1.7320508f // uniform in -a..a has RMS a / sqrt(3)
            for (i in out.indices) out[i] += (r.nextFloat() * 2f - 1f) * a
        }
        return out
    }

    /** Word error rate of [hyp] against [ref]: word-level edit distance over the reference's word count (case and punctuation ignored). */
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
