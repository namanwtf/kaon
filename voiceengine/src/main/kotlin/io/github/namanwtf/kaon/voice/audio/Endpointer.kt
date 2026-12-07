package io.github.namanwtf.kaon.voice.audio

/** Timing and thresholds for end-of-speech detection. All durations in milliseconds of audio (not wall clock). */
data class EndpointConfig(
    val frameMs: Int = 32,
    /** A frame counts as speech start when its probability reaches this... */
    val startThreshold: Float = 0.5f,
    /** ...and as speech while it stays above this (hysteresis). */
    val endThreshold: Float = 0.35f,
    /** Consecutive speech frames needed to confirm the start of an utterance (filters clicks). */
    val startFrames: Int = 3,
    /** Silence after speech that ends the utterance. */
    val hangoverMs: Int = 900,
    /** No speech at all for this long: give up. */
    val noSpeechTimeoutMs: Int = 8_000,
    /** An utterance is cut here (the model works on 30 s windows). */
    val maxUtteranceMs: Int = 28_000,
    /** Audio kept from before the confirmed start so the first word is not clipped. */
    val prerollMs: Int = 320,
)

/** Turns a stream of per-frame speech probabilities into utterance boundaries. Pure logic, no Android. */
class Endpointer(private val config: EndpointConfig = EndpointConfig()) {

    enum class Event { NONE, SPEECH_STARTED, SPEECH_ENDED, NO_SPEECH_TIMEOUT, MAX_LENGTH }

    var inSpeech = false
        private set

    /** Frames of non-speech since the last speech frame, or since the start while waiting. */
    private var quietFrames = 0
    private var runFrames = 0
    private var speechFrames = 0
    private var waitedFrames = 0

    private val hangoverFrames = frames(config.hangoverMs)
    private var timeoutFrames = frames(config.noSpeechTimeoutMs)
    private val maxFrames = frames(config.maxUtteranceMs)

    /** Frames spent in the current utterance (speech and short pauses inside it). */
    val utteranceFrames: Int get() = speechFrames

    fun onFrame(probability: Float): Event {
        if (!inSpeech) {
            waitedFrames++
            if (probability >= config.startThreshold) {
                runFrames++
                if (runFrames >= config.startFrames) {
                    inSpeech = true
                    quietFrames = 0
                    speechFrames = runFrames
                    return Event.SPEECH_STARTED
                }
            } else {
                runFrames = 0
            }
            return if (waitedFrames >= timeoutFrames) Event.NO_SPEECH_TIMEOUT else Event.NONE
        }
        speechFrames++
        if (probability >= config.endThreshold) quietFrames = 0 else quietFrames++
        if (quietFrames >= hangoverFrames) return Event.SPEECH_ENDED
        if (speechFrames >= maxFrames) return Event.MAX_LENGTH
        return Event.NONE
    }

    /**
     * Starts an utterance now, as [startFrames][EndpointConfig.startFrames] frames of speech would have (used when the
     * evidence for speech came later than its frames: [TalkerGate] confirms a lifted syllable when it has fallen again).
     * [backFrames] more frames before them are kept for the utterance (its phrase began earlier); they count towards
     * [maxUtteranceMs][EndpointConfig.maxUtteranceMs], so the utterance still fits the model's window.
     */
    fun forceStart(backFrames: Int = 0): Event {
        if (inSpeech) return Event.NONE
        inSpeech = true
        quietFrames = 0
        runFrames = 0
        speechFrames = config.startFrames + backFrames.coerceAtLeast(0)
        return Event.SPEECH_STARTED
    }

    /** Changes the "nobody is talking" timeout, e.g. after the first utterance of a continuous dictation. */
    fun setNoSpeechTimeoutMs(ms: Int) {
        timeoutFrames = frames(ms)
    }

    /** Back to "waiting for speech" for the next utterance (continuous dictation). */
    fun reset() {
        inSpeech = false
        quietFrames = 0
        runFrames = 0
        speechFrames = 0
        waitedFrames = 0
    }

    /** Samples to keep while waiting for speech so the confirmed start is not clipped. */
    fun prerollSamples(frameSize: Int): Int = (frames(config.prerollMs) + config.startFrames) * frameSize

    private fun frames(ms: Int) = (ms + config.frameMs - 1) / config.frameMs
}

/** Growable 16 kHz sample buffer for the current utterance. */
class PcmBuffer(initialCapacity: Int = 16_000 * 4) {
    var data = FloatArray(initialCapacity)
        private set
    var size = 0
        private set

    fun append(src: FloatArray, count: Int) {
        if (size + count > data.size) data = data.copyOf(maxOf(data.size * 2, size + count))
        System.arraycopy(src, 0, data, size, count)
        size += count
    }

    /** Drops everything except the last [keep] samples. */
    fun keepLast(keep: Int) {
        if (size <= keep) return
        System.arraycopy(data, size - keep, data, 0, keep)
        size = keep
    }

    fun clear() {
        size = 0
    }

    fun snapshot(): FloatArray = data.copyOf(size)
}
