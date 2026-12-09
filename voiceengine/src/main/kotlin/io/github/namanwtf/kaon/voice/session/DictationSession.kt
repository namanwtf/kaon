package io.github.namanwtf.kaon.voice.session

import io.github.namanwtf.kaon.voice.audio.AudioLevel
import io.github.namanwtf.kaon.voice.audio.EndpointConfig
import io.github.namanwtf.kaon.voice.audio.Endpointer
import io.github.namanwtf.kaon.voice.audio.EnergyVad
import io.github.namanwtf.kaon.voice.audio.PcmBuffer
import io.github.namanwtf.kaon.voice.audio.SilenceWatch
import io.github.namanwtf.kaon.voice.audio.SpeechDetector
import io.github.namanwtf.kaon.voice.audio.SpeechGain
import io.github.namanwtf.kaon.voice.audio.TalkerGate
import io.github.namanwtf.kaon.voice.audio.UtteranceLevel
import io.github.namanwtf.kaon.voice.engine.Recognizer
import io.github.namanwtf.kaon.voice.text.DictationTextCleaner
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceError
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** 16 kHz mono float PCM source (the microphone in production). */
interface AudioSource {
    /** Opens the device and starts recording. */
    fun start(): Boolean

    /** Blocks until [count] samples are available. Returns the number read, or <= 0 on failure. */
    fun read(buffer: FloatArray, count: Int): Int

    fun stop()

    /**
     * Unblocks a [read] that is waiting on the device, from any thread, without releasing it ([stop] does that,
     * on the capture thread). Used by cancel and by the wall-clock watchdog.
     */
    fun abort() = stop()
}

interface SessionListener {
    fun onReady()
    fun onSpeechStarted()
    fun onPartial(text: String)
    fun onFinal(text: String, language: String?, utterance: Int)
    fun onLevel(level: Float)
    fun onError(error: VoiceError, message: String?)

    /** Exactly once, last. */
    fun onEnded(reason: EndReason)

    /**
     * On the decode thread, right before the speech model is loaded (not called when the session ended first). The keyboard's
     * built-in engine writes its crash sentinel here, durably and off the main thread.
     */
    fun onModelLoading() {}

    /** At most once: the loaded model returned from a transcription (with or without text), so loading and running it worked. */
    fun onModelRan() {}
}

data class SessionConfig(
    val language: String = "auto",
    val partials: Boolean = true,
    val continuous: Boolean = false,
    val maxSeconds: Int = 60,
    val threads: Int = 2,
    val prompt: String? = null,
    val endpoint: EndpointConfig = EndpointConfig(),
    /** First partial after this much speech, then one every [partialStepMs] (only when the model keeps up). */
    val partialFirstMs: Int = 1_200,
    val partialStepMs: Int = 1_500,
    /** In continuous mode: silence after an utterance that ends the whole dictation. */
    val idleAfterFinalMs: Int = 6_000,
    /** How long to wait for the model to finish the last transcription. */
    val finishTimeoutMs: Long = 120_000,
    /** How long a cancelled session waits for the aborted model run to return before handing the model to a releaser thread. */
    val cancelWaitMs: Long = 10_000,
    /** Wall-clock safety net: the dictation is ended this long after [maxSeconds] even if the microphone stalls. */
    val watchdogGraceMs: Long = 3_000,
    /**
     * "Hear quieter speech" (Settings, Voice typing; on by default): each captured chunk goes through [SpeechGain] before the
     * voice detector, the level meter and the utterance buffer, and every utterance (partials too) is brought to a healthy level
     * ([UtteranceLevel]) before the model hears it; what the gain lifted starts an utterance only on a syllable and, once the
     * user's level is known, sound more than 12 dB under it (from 256 ms after the user's last frame within it) reaches the
     * detector without the gain and counts exactly as with the switch off, unless it is one clear voice carrying straight on
     * from the user's last syllable, taken for the user further away ([TalkerGate]). So the gain only ever adds speech the
     * detector would not have heard. As the user's lifted tail can end an utterance a little later than without the gain,
     * the frames of the chunk after an end are kept for the next utterance (0.1.7 drops them). Off: the samples reach the
     * detector and the model exactly as the microphone delivered them, and the endpointer gets the detector's probabilities,
     * as in 0.1.7.
     */
    val quietSpeech: Boolean = true,
    /**
     * The language the clean-up treats the text as (fillers, repeated words, question marks), when it is not the one the model
     * was asked for: "hinglish" while the model is asked for "en" with a Hinglish prompt, so that Hindi words keep their
     * doubling ("bahut bahut") and "kya ..." gets its question mark. Null: the language the model reports, as before.
     */
    val textLanguage: String? = null,
)

/**
 * One dictation: records, finds the utterance boundaries, runs the model, delivers partial and final text.
 *
 * Threads: a capture thread (microphone + voice-activity detection, cheap) and a single decode thread (model
 * load and transcription, heavy). The microphone starts first and keeps buffering while the model loads, so
 * the first words are not lost. The model is closed before [SessionListener.onEnded] is delivered.
 *
 * Android-free on purpose: the microphone, the model and the detector are injected, so the whole flow is
 * unit-tested on the JVM with fakes.
 */
class DictationSession(
    private val config: SessionConfig,
    private val audio: AudioSource,
    detector: SpeechDetector,
    private val loadRecognizer: () -> Recognizer?,
    private val cleaner: DictationTextCleaner,
    private val listener: SessionListener,
    /** Called once at the end, e.g. to free the native detector. */
    private val onClose: () -> Unit = {},
) {
    private var detector: SpeechDetector = detector
    private val cancelled = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val ended = AtomicBoolean(false)

    @Volatile private var recognizer: Recognizer? = null
    @Volatile private var modelFailed = false
    /** Also the abort ticket of a partial decode (never 0, which means "no ticket"). */
    @Volatile private var generation = 1
    private val watchdogFired = AtomicBoolean(false)
    @Volatile private var watchdog: ScheduledExecutorService? = null
    private val lifecycleLock = Any()
    private var over = false // guarded by lifecycleLock: the session no longer wants a model
    private val partialQueued = AtomicBoolean(false)
    private val delivered = AtomicInteger(0)

    private val decoder: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-voice-decode") }
    private var captureThread: Thread? = null

    fun start() {
        check(started.compareAndSet(false, true)) { "already started" }
        // One-shot timer, alive only for this session: if the microphone stalls (a blocked read never returns),
        // the dictation still ends and the microphone is released. It exists before the capture thread starts,
        // so run() can always shut it down, however quickly the session ends.
        watchdog = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "kaon-voice-watchdog").apply { isDaemon = true } }
            .also {
                it.schedule({
                    watchdogFired.set(true)
                    abortAudio()
                }, config.maxSeconds * 1000L + config.watchdogGraceMs, TimeUnit.MILLISECONDS)
            }
        captureThread = Thread(::run, "kaon-voice-capture").also { it.start() }
    }

    /** "I am done": finish the current utterance now and end. */
    fun stop() {
        stopRequested.set(true)
    }

    /** Throw everything away and end. */
    fun cancel() {
        cancelled.set(true)
        recognizer?.cancel()
        abortAudio() // a capture thread blocked in a microphone read must not keep the microphone open
    }

    private fun abortAudio() {
        try { audio.abort() } catch (_: Throwable) {}
    }

    /** Test helper: blocks until the capture thread has finished. */
    fun join(timeoutMs: Long): Boolean {
        val t = captureThread ?: return true
        t.join(timeoutMs)
        return !t.isAlive
    }

    // --- capture thread ----------------------------------------------------------------------------

    private fun run() {
        var reason = EndReason.DONE
        try {
            if (!audio.start()) {
                emitError(VoiceError.MIC_FAILED, "microphone could not be opened")
                reason = EndReason.ERROR
                return
            }
            emit { listener.onReady() }
            decoder.execute(::loadModel)
            reason = loop()
        } catch (t: Throwable) {
            emitError(VoiceError.INTERNAL, t.message)
            reason = EndReason.ERROR
        } finally {
            watchdog?.shutdownNow()
            try { audio.stop() } catch (_: Throwable) {}
            reason = finishDecoding(reason)
            try { onClose() } catch (_: Throwable) {}
            if (ended.compareAndSet(false, true)) listener.onEnded(reason)
        }
    }

    private fun loadModel() {
        if (cancelled.get()) return
        try { listener.onModelLoading() } catch (_: Throwable) {}
        // A library that does not load (UnsatisfiedLinkError) or a model that does not fit in memory is an Error, not an
        // Exception: thrown on this executor's thread it would end the whole process (the keyboard, when it runs in-process).
        val r = try {
            loadRecognizer()
        } catch (t: Throwable) {
            null
        }
        if (r == null) {
            modelFailed = true
            emitError(VoiceError.MODEL_FAILED, "the speech model could not be loaded")
        } else {
            adopt(r)
        }
    }

    /** Takes ownership of a freshly loaded model, or closes it if the session is already over (late load). */
    private fun adopt(r: Recognizer) {
        val keep = synchronized(lifecycleLock) {
            if (cancelled.get() || over) false else { recognizer = r; true }
        }
        if (!keep) closeQuietly(r)
    }

    private fun closeQuietly(r: Recognizer) {
        try { r.close() } catch (_: Throwable) {}
    }

    private fun loop(): EndReason {
        // a detector with memory (Silero's LSTM) starts every dictation from a cleared state, not from the last one's
        detector.reset()
        val frame = detector.frameSize
        val chunk = FloatArray(frame * CHUNK_FRAMES)
        val probs = FloatArray(CHUNK_FRAMES)
        val buffer = PcmBuffer()
        val endpointer = Endpointer(config.endpoint)
        val silence = SilenceWatch()
        val gain = if (config.quietSpeech) SpeechGain(frame) else null
        val talker = if (config.quietSpeech) TalkerGate() else null
        // with the gain: the chunk as the microphone delivered it, and what the detector hears of it (TalkerGate.prepare)
        val raw = if (gain != null) FloatArray(chunk.size) else chunk
        val heard = if (gain != null) FloatArray(chunk.size) else chunk
        val preroll = endpointer.prerollSamples(frame)
        // with the gain a start can come after the phrase's first syllable (TalkerGate.startBack): keep enough to reach back to it
        val waitingKeep = if (talker != null) preroll + TalkerGate.MAX_BACK * frame else preroll
        val maxSamples = config.maxSeconds.toLong() * SAMPLE_RATE
        val firstPartial = config.partialFirstMs * SAMPLE_RATE / 1000
        val stepPartial = config.partialStepMs * SAMPLE_RATE / 1000
        val tailTrim = (config.endpoint.hangoverMs - TAIL_KEEP_MS).coerceAtLeast(0) * SAMPLE_RATE / 1000
        var total = 0L
        var utterances = 0
        var lastPartialSize = 0

        // keep: the samples at the end of the buffer to keep for the next utterance (0: none, as 0.1.7)
        fun deliver(trimTail: Boolean, keep: Int = 0) {
            utterances++
            val end = if (trimTail) (buffer.size - tailTrim).coerceAtLeast(frame) else buffer.size
            submitFinal(buffer.snapshot(), end, utterances)
            buffer.keepLast(keep)
            lastPartialSize = 0
        }

        while (true) {
            if (cancelled.get()) return EndReason.CANCELLED
            if (modelFailed) return EndReason.ERROR

            val n = readFully(chunk)
            if (n < chunk.size) {
                if (watchdogFired.get() && !cancelled.get()) { // wall-clock limit reached while the mic stalled
                    if (endpointer.inSpeech) deliver(trimTail = false)
                    return EndReason.MAX_DURATION
                }
                emitError(VoiceError.MIC_FAILED, "microphone stopped delivering audio")
                return EndReason.ERROR
            }
            total += n
            if (silence.onChunk(chunk, n)) {
                emitError(VoiceError.MIC_SILENCED, "the system is blocking microphone input")
                return EndReason.ERROR
            }
            if (gain != null && talker != null) {
                System.arraycopy(chunk, 0, raw, 0, n)
                gain.process(chunk, n)
                // a lifted frame well under the user's level reaches the detector as it came from the microphone, so the
                // gain can only add speech: never take away what the detector would have heard with the switch off
                talker.prepare(gain, raw, chunk, heard, n, frame)
            }
            emit { listener.onLevel(AudioLevel.of(chunk, n)) }

            var got = detector.process(heard, n, probs)
            if (got < 0) { // the neural detector failed: carry on with the energy detector
                detector = EnergyVad(frame)
                got = detector.process(heard, n, probs)
            }
            buffer.append(chunk, n)

            var event = Endpointer.Event.NONE
            var forced = -1 // the frame of a start TalkerGate asked for
            var at = got // the frame of the event
            for (i in 0 until got) {
                // with the gain: what it lifted starts an utterance only after a syllable, and sound well under the user's own voice
                // counts only as the detector heard it without the gain (TalkerGate)
                val p = if (gain != null && talker != null && i < gain.frames) {
                    talker.filter(probs[i], gain, i, endpointer.inSpeech)
                } else {
                    probs[i]
                }
                val force = talker != null && talker.takeStart()
                if (force) forced = i
                // the frames its phrase reached back count towards the utterance's length
                val e = if (force) endpointer.forceStart(((talker?.startBack ?: 0) - i).coerceAtLeast(0)) else endpointer.onFrame(p)
                if (e != Endpointer.Event.NONE) { event = e; at = i; break }
            }

            when (event) {
                Endpointer.Event.SPEECH_STARTED -> {
                    // an ordinary start keeps what 0.1.7 kept before it; one TalkerGate asked for keeps the same from where its
                    // phrase began
                    val back = if (forced >= 0 && talker != null) (talker.startBack - forced).coerceAtLeast(0) * frame else 0
                    buffer.keepLast(preroll + back + n)
                    emit { listener.onSpeechStarted() }
                }
                Endpointer.Event.SPEECH_ENDED, Endpointer.Event.MAX_LENGTH -> {
                    // with the gain the chunk's frames after a speech end stay for the next utterance's preroll: speech the gate
                    // accepted can end an utterance later than without it, and that must not cost the next one its first frames.
                    // A cut at the maximum length trims no tail, so those frames are already in this utterance: keep none, as 0.1.7
                    val ended = event == Endpointer.Event.SPEECH_ENDED
                    deliver(trimTail = ended, keep = if (talker != null && ended) (n - (at + 1) * frame).coerceAtLeast(0) else 0)
                    if (!config.continuous) return EndReason.DONE
                    endpointer.reset()
                    endpointer.setNoSpeechTimeoutMs(config.idleAfterFinalMs)
                }
                Endpointer.Event.NO_SPEECH_TIMEOUT ->
                    return if (utterances == 0) EndReason.NO_SPEECH else EndReason.DONE
                Endpointer.Event.NONE -> {}
            }

            if (stopRequested.get()) {
                if (endpointer.inSpeech) deliver(trimTail = false)
                return EndReason.DONE
            }
            if (total >= maxSamples) {
                if (endpointer.inSpeech) deliver(trimTail = false)
                return EndReason.MAX_DURATION
            }

            if (!endpointer.inSpeech) {
                buffer.keepLast(waitingKeep)
            } else if (config.partials && !partialQueued.get() && modelFailed.not()) {
                val due = if (lastPartialSize == 0) buffer.size >= firstPartial else buffer.size - lastPartialSize >= stepPartial
                if (due) {
                    lastPartialSize = buffer.size
                    submitPartial(buffer.snapshot())
                }
            }
        }
    }

    private fun readFully(chunk: FloatArray): Int {
        var got = 0
        while (got < chunk.size) {
            if (cancelled.get()) return got
            val tmp = if (got == 0) chunk else FloatArray(chunk.size - got)
            val r = audio.read(tmp, chunk.size - got)
            if (r <= 0) return got
            if (got != 0) System.arraycopy(tmp, 0, chunk, got, r)
            got += r
        }
        return got
    }

    // --- decode thread -----------------------------------------------------------------------------

    private fun submitPartial(pcm: FloatArray) {
        val gen = generation // doubles as the abort ticket
        partialQueued.set(true)
        decoder.execute {
            try {
                if (cancelled.get() || gen != generation) return@execute
                val rec = recognizer ?: return@execute
                if (config.quietSpeech) UtteranceLevel.normalise(pcm, pcm.size)
                val res = rec.transcribe(pcm, pcm.size, config.language, config.threads, true, config.prompt, gen)
                if (res != null) modelRan()
                if (res != null && gen == generation && !cancelled.get()) {
                    val text = cleaner.clean(res.text, config.textLanguage ?: res.language)
                    if (text.isNotEmpty()) emit { listener.onPartial(text) }
                }
            } catch (t: Throwable) {
                // A failed partial is not an error: the final decides.
            } finally {
                partialQueued.set(false)
            }
        }
    }

    private fun submitFinal(pcm: FloatArray, length: Int, index: Int) {
        val stale = generation
        generation = stale + 1 // queued partials of this utterance become stale
        recognizer?.abort(stale) // and a running one is stopped; the final below (ticket 0) is not affected
        decoder.execute {
            if (cancelled.get()) return@execute
            val rec = recognizer ?: return@execute
            try {
                if (config.quietSpeech) UtteranceLevel.normalise(pcm, length)
                val res = rec.transcribe(pcm, length, config.language, config.threads, false, config.prompt)
                if (res != null) modelRan()
                if (res != null && !cancelled.get()) {
                    val text = cleaner.clean(res.text, config.textLanguage ?: res.language)
                    if (text.isNotEmpty()) {
                        delivered.incrementAndGet()
                        emit { listener.onFinal(text, res.language, index) }
                    }
                }
            } catch (t: Throwable) {
                emitError(VoiceError.INTERNAL, t.message)
            }
        }
    }

    /**
     * Waits for the model to finish (or aborts it when cancelled), frees it, and decides the end reason.
     * If the decode thread does not finish in time the model is still always released: a daemon thread closes it
     * as soon as the aborted decode returns, so nothing leaks until process death.
     */
    private fun finishDecoding(reason: EndReason): EndReason {
        if (cancelled.get() || reason == EndReason.ERROR) {
            recognizer?.cancel()
            decoder.shutdownNow()
        } else {
            decoder.shutdown()
        }
        val finished = try {
            decoder.awaitTermination(if (cancelled.get()) config.cancelWaitMs else config.finishTimeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            false
        }
        val rec = synchronized(lifecycleLock) {
            over = true
            recognizer.also { recognizer = null }
        }
        if (rec != null) {
            if (finished) {
                closeQuietly(rec)
            } else {
                decoder.shutdownNow()
                rec.cancel() // stop the decode that is still running
                Thread({ closeQuietly(rec) }, "kaon-voice-release").apply { isDaemon = true }.start()
            }
        }
        return when {
            cancelled.get() -> EndReason.CANCELLED
            reason == EndReason.DONE && delivered.get() == 0 -> EndReason.NO_SPEECH
            reason == EndReason.MAX_DURATION && delivered.get() == 0 -> EndReason.NO_SPEECH
            else -> reason
        }
    }

    private val ran = AtomicBoolean(false)

    private fun modelRan() {
        if (ran.compareAndSet(false, true)) try { listener.onModelRan() } catch (_: Throwable) {}
    }

    private inline fun emit(block: () -> Unit) {
        if (!cancelled.get() && !ended.get()) block()
    }

    private fun emitError(error: VoiceError, message: String?) {
        emit { listener.onError(error, message) }
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        /** 4 frames x 32 ms = 128 ms per read: low latency, few JNI calls. */
        const val CHUNK_FRAMES = 4
        /** Silence kept at the end of an utterance sent to the model. */
        const val TAIL_KEEP_MS = 250
    }
}
