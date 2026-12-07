package io.github.namanwtf.kaon.voice.audio

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * "Hear quieter speech": a small automatic gain for the microphone's samples, applied to each captured chunk before the
 * voice detector, the level meter and the utterance buffer see it.
 *
 * Why: the microphone is opened with Android's `VOICE_RECOGNITION` source, which the Android compatibility rules want
 * unprocessed (no automatic gain, no noise suppression) and calibrated so that a loud 90 dB SPL tone reads about -22 dBFS
 * (RMS 0.076). A voice at arm's length is around 60-65 dB SPL at the phone, so it arrives at RMS 0.002-0.005: under the
 * energy detector's fixed minimum (0.01) and far below what the speech detector and the model were made for.
 *
 * How, per frame of [frameSize] samples (32 ms), with no allocation:
 *  - a noise floor: the quietest frame RMS of the last 1.5 s or so (the minimum over eight blocks of six frames), so it
 *    follows a quieter room at once and a steadily louder one (a fan switched on) within 1.5 s. Digital silence (a microphone
 *    that is still starting delivers exact zeros) tells nothing about the room and is left out;
 *  - a speech level: an envelope of the syllable peaks, fast to rise and slower to fall. A syllable is a run of frames that
 *    stand clearly above that floor ([VOICED_SNR], about 10 dB) and above an absolute minimum ([MIN_VOICED]), and that is
 *    followed within [DIP_FRAMES] frames (0.5 s) by a frame at least 6 dB below its peak ([DIP]): speech rises and falls
 *    several times a second, a steady noise does not, so a noise that starts (a fan switched on) is never taken for a voice,
 *    not even in the 1.5 s the floor needs to catch up with it. Pauses and steady noise leave the speech level alone, so they
 *    never raise the gain;
 *  - the room's level: the average RMS of the frames that are not clearly above the floor (pauses, breaths, steady noise);
 *  - a gain that brings that speech level to [TARGET] (the level of the calibration tone above, a loud close voice), never
 *    below 1 (loud and close speech passes untouched, sample for sample), never above [MAX_GAIN] (+24 dB), never so high that
 *    the room would come out above [NOISE_CEILING] (so the pauses are never pumped up towards speech) and never so high that
 *    the frame's peak would pass [PEAK_CEILING];
 *  - the gain moves by at most [RISE] per frame up and [FALL] per frame down, interpolated sample by sample across the frame,
 *    so there is no zipper noise; whatever a sample still overshoots goes through a soft limiter (never louder than 1, never
 *    quieter than the sample was before the gain).
 *
 * Before the first syllable the gain is exactly 1. Nothing is stored: the state is a handful of numbers, gone with the
 * dictation.
 */
class SpeechGain(private val frameSize: Int = 512) {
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

/**
 * Brings a finished utterance (or a partial) to a healthy level before the speech model hears it: the loudest 32 ms frame
 * is scaled to [TARGET] RMS (about the level of clear studio speech), the peak never above [PEAK_CEILING] (no clipping), at
 * most [MAX_GAIN]. Never makes anything quieter, and leaves alone a buffer that holds no speech-like level: one whose loudest
 * frame is under [MIN_SPEECH], or less than [MIN_RANGE] times its quietest frame (steady noise, no words). In place, no
 * allocation.
 */
object UtteranceLevel {
    const val TARGET = 0.25f
    const val PEAK_CEILING = 0.9f
    const val MAX_GAIN = 10f
    const val MIN_SPEECH = 0.003f
    const val MIN_RANGE = 4f

    /** Scales the first [length] samples of [pcm] in place; returns the gain applied (1 when left alone). */
    fun normalise(pcm: FloatArray, length: Int, frame: Int = 512): Float {
        if (length <= 0) return 1f
        var loudest = 0f
        var quietest = Float.MAX_VALUE
        var peak = 0f
        var base = 0
        while (base < length) {
            val n = minOf(frame, length - base)
            var sum = 0.0
            for (i in base until base + n) {
                val s = pcm[i]
                sum += s * s
                val a = abs(s)
                if (a > peak) peak = a
            }
            val rms = sqrt(sum / n).toFloat()
            if (rms > loudest) loudest = rms
            if (rms < quietest) quietest = rms
            base += n
        }
        if (loudest < MIN_SPEECH || loudest < quietest * MIN_RANGE) return 1f
        val g = minOf(TARGET / loudest, PEAK_CEILING / peak, MAX_GAIN)
        if (g <= 1f) return 1f
        for (i in 0 until length) pcm[i] *= g
        return g
    }
}
