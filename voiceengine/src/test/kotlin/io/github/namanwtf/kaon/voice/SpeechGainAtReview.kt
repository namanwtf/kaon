package io.github.namanwtf.kaon.voice

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The gain stage exactly as it was at the review of "Hear quieter speech" (commit 2ba0259), before the fixes for
 * background sound: only so that [BackgroundSceneEvaluationTest] can show the same scenes before and after. Not used by the
 * app.
 */
class SpeechGainAtReview(private val frameSize: Int = 512) {
    /** The gain at the end of the last frame processed. */
    var gain: Float = 1f
        private set

    /** The noise floor estimate (frame RMS), or a negative number before the first frame that is not digital silence. */
    var noiseFloor: Float = -1f
        private set

    /** The speech level estimate (an envelope of the syllables' loudest frame RMS), 0 until the first syllable. */
    var speechLevel: Float = 0f
        private set

    /** The room's level: the average RMS of the frames that are not voiced, or a negative number before the first one. */
    var roomLevel: Float = -1f
        private set

    // the syllable being followed: its loudest frame so far (0 = none) and its age in frames
    private var syllablePeak = 0f
    private var syllableAge = 0
    // after a syllable is confirmed its falling edge is not the start of the next one: that starts when the level rises again
    private var falling = false
    private var lastRms = 0f

    // the noise floor's minimum statistics: the quietest frame of each of the last BLOCKS blocks, and of the current one
    private val blockMin = FloatArray(BLOCKS)
    private var blocks = 0
    private var nextBlock = 0
    private var currentMin = Float.MAX_VALUE
    private var currentFrames = 0

    fun reset() {
        gain = 1f
        noiseFloor = -1f
        speechLevel = 0f
        roomLevel = -1f
        syllablePeak = 0f
        syllableAge = 0
        falling = false
        lastRms = 0f
        blocks = 0
        nextBlock = 0
        currentMin = Float.MAX_VALUE
        currentFrames = 0
    }

    private fun updateFloor(rms: Float) {
        if (rms < DIGITAL_SILENCE) return
        if (rms < currentMin) currentMin = rms
        var floor = currentMin
        for (b in 0 until blocks) if (blockMin[b] < floor) floor = blockMin[b]
        noiseFloor = floor
        if (++currentFrames == BLOCK_FRAMES) {
            blockMin[nextBlock] = currentMin
            nextBlock = (nextBlock + 1) % BLOCKS
            if (blocks < BLOCKS) blocks++
            currentMin = Float.MAX_VALUE
            currentFrames = 0
        }
    }

    /** Applies the gain to the first [count] samples of [pcm], in place. */
    fun process(pcm: FloatArray, count: Int) {
        var base = 0
        while (base < count) {
            val n = minOf(frameSize, count - base)
            processFrame(pcm, base, n)
            base += n
        }
    }

    private fun processFrame(pcm: FloatArray, base: Int, n: Int) {
        var sum = 0.0
        var peak = 0f
        for (i in base until base + n) {
            val s = pcm[i]
            sum += s * s
            val a = abs(s)
            if (a > peak) peak = a
        }
        val rms = sqrt(sum / n).toFloat()

        updateFloor(rms)
        val f = maxOf(noiseFloor, FLOOR_MIN)
        val voiced = noiseFloor >= 0f && rms >= MIN_VOICED && rms >= f * VOICED_SNR
        if (syllablePeak > 0f) {
            syllableAge++
            if (rms <= syllablePeak * DIP) {
                // it fell again: a syllable, not a noise that switched on
                val p = syllablePeak
                val s = speechLevel
                speechLevel = when {
                    s == 0f -> p
                    p > s -> s + (p - s) * ATTACK
                    else -> s + (p - s) * RELEASE
                }
                syllablePeak = 0f
                falling = true
            } else if (syllableAge > DIP_FRAMES) {
                syllablePeak = 0f // no fall within half a second: steady, not speech
            }
        }
        if (falling && rms > lastRms) falling = false
        lastRms = rms
        if (voiced) {
            if (!falling) {
                if (syllablePeak == 0f) syllableAge = 0
                if (rms > syllablePeak) syllablePeak = rms
            }
        } else if (rms >= DIGITAL_SILENCE) {
            roomLevel = if (roomLevel < 0f) rms else roomLevel + (rms - roomLevel) * ROOM_SMOOTHING
        }

        var target = if (speechLevel > 0f) TARGET / speechLevel else 1f
        target = minOf(target, MAX_GAIN, NOISE_CEILING / maxOf(f, roomLevel))
        if (peak > 0f) target = minOf(target, PEAK_CEILING / peak)
        if (target < 1f) target = 1f

        val start = gain
        val next = if (target > start) minOf(target, start * RISE) else maxOf(target, start * FALL)
        gain = next
        if (start == 1f && next == 1f) return // untouched, bit for bit

        val step = (next - start) / n
        for (k in 0 until n) {
            val i = base + k
            val g = start + step * (k + 1)
            val x = pcm[i]
            val y = x * g
            pcm[i] = if (abs(y) <= KNEE) y else limit(x, y)
        }
    }

    private fun limit(x: Float, y: Float): Float {
        val a = abs(y)
        val soft = KNEE + (1f - KNEE) * tanh((a - KNEE) / (1f - KNEE))
        val out = maxOf(soft, abs(x)) // never quieter than the sample was
        return if (y < 0f) -out else out
    }

    companion object {
        /** Speech level the gain aims for: about -22 dBFS, a loud close voice on a calibrated voice-recognition microphone. */
        const val TARGET = 0.08f
        /** At most +24 dB. */
        const val MAX_GAIN = 16f
        /** The room is never lifted above this (-46 dBFS): half the energy detector's fixed minimum. */
        const val NOISE_CEILING = 0.005f
        /** A frame's peak is not lifted above this. */
        const val PEAK_CEILING = 0.9f
        /** Above this the soft limiter takes over. */
        const val KNEE = 0.8f
        /** A frame quieter than this (-66 dBFS) is never speech, whatever the floor. */
        const val MIN_VOICED = 0.0005f
        /** A voiced frame stands this far above the noise floor (about 10 dB). */
        const val VOICED_SNR = 3f
        /** Floor used for the ratios when the input is digital silence. */
        const val FLOOR_MIN = 0.0001f
        /** A frame quieter than this (-100 dBFS) is digital silence, not a room. */
        const val DIGITAL_SILENCE = 0.00001f
        /** The noise floor is the quietest frame of the last [BLOCKS] blocks of [BLOCK_FRAMES] frames (about 1.5 s). */
        const val BLOCKS = 8
        const val BLOCK_FRAMES = 6
        /** The room's level follows each frame that is not voiced by this much (about 10 frames, a third of a second). */
        const val ROOM_SMOOTHING = 0.1f
        /** A syllable ends with a frame at most this fraction of its peak (-6 dB)... */
        const val DIP = 0.5f
        /** ...within this many frames (0.5 s), or it was not one. */
        const val DIP_FRAMES = 16
        /** The speech level follows a louder syllable half way and a quieter one by an eighth (about eight syllables, 1.5 s). */
        const val ATTACK = 0.5f
        const val RELEASE = 0.125f
        /** The gain rises and falls by at most 6 dB per frame (4 frames, 128 ms, from 1 to [MAX_GAIN]). */
        const val RISE = 2f
        const val FALL = 0.5f
    }
}

