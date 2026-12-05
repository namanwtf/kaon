package io.github.namanwtf.kaon.voice.audio

import kotlin.math.sqrt

/**
 * Per-frame speech probability. Implementations: Silero VAD (through whisper.cpp, preferred) and
 * [EnergyVad] (fallback when the Silero model is not present or fails).
 */
interface SpeechDetector {
    /** Samples per frame at 16 kHz. */
    val frameSize: Int

    fun reset()

    /**
     * Consumes [count] samples (a multiple of [frameSize]) and writes one probability (0..1) per frame to [out].
     * Returns the number of frames written, or -1 on failure.
     */
    fun process(pcm: FloatArray, count: Int, out: FloatArray): Int
}

/**
 * Simple energy-based detector with an adaptive noise floor. Good enough to end an utterance in a quiet room;
 * Silero is far better in noise and with music/TV in the background.
 */
class EnergyVad(override val frameSize: Int = 512) : SpeechDetector {
    private var floor = INITIAL_FLOOR

    override fun reset() {
        floor = INITIAL_FLOOR
    }

    override fun process(pcm: FloatArray, count: Int, out: FloatArray): Int {
        require(count % frameSize == 0) { "count must be a multiple of $frameSize" }
        val frames = count / frameSize
        for (f in 0 until frames) {
            var sum = 0.0
            val base = f * frameSize
            for (i in 0 until frameSize) {
                val s = pcm[base + i]
                sum += s * s
            }
            val rms = sqrt(sum / frameSize).toFloat()
            // Floor falls to quiet immediately and creeps up slowly, so steady speech does not become "noise".
            floor = if (rms < floor) rms * 0.2f + floor * 0.8f else minOf(rms, floor * FLOOR_RISE)
            floor = floor.coerceIn(MIN_FLOOR, MAX_FLOOR)
            val threshold = maxOf(floor * SNR, MIN_THRESHOLD)
            val ratio = rms / threshold
            out[f] = ratio * ratio / (1f + ratio * ratio)
        }
        return frames
    }

    private companion object {
        const val INITIAL_FLOOR = 0.003f
        const val MIN_FLOOR = 0.0005f
        const val MAX_FLOOR = 0.03f
        const val FLOOR_RISE = 1.003f
        const val SNR = 3.0f
        const val MIN_THRESHOLD = 0.01f
    }
}

/** Input level helpers for the mic animation and the "system is feeding us silence" check. */
object AudioLevel {
    /** RMS scaled to 0..1 with some gain so ordinary speech moves the meter. */
    fun of(pcm: FloatArray, count: Int): Float {
        if (count <= 0) return 0f
        var sum = 0.0
        for (i in 0 until count) sum += pcm[i] * pcm[i]
        return (sqrt(sum / count).toFloat() * 6f).coerceIn(0f, 1f)
    }
}

/**
 * Android silences a microphone client that is not allowed to record in the background: the recording "works"
 * but delivers only exact zeros. A real microphone never produces seconds of exact zeros, so this flags it.
 */
class SilenceWatch(private val limitSamples: Int = 16_000 * 2) {
    private var zeros = 0

    /** Returns true once more than the limit of consecutive all-zero chunks has been seen. */
    fun onChunk(pcm: FloatArray, count: Int): Boolean {
        var allZero = true
        for (i in 0 until count) {
            if (pcm[i] != 0f) { allZero = false; break }
        }
        zeros = if (allZero) zeros + count else 0
        return zeros >= limitSamples
    }
}
