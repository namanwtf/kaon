package io.github.namanwtf.kaon.dictation

import io.github.namanwtf.kaon.ime.swipe.NeuralGuard
import io.github.namanwtf.kaon.voice.engine.ModelSource
import io.github.namanwtf.kaon.voice.engine.Recognizer
import io.github.namanwtf.kaon.voice.engine.SileroVad
import io.github.namanwtf.kaon.voice.engine.WhisperContext
import io.github.namanwtf.kaon.voice.session.FileSessions
import io.github.namanwtf.kaon.voice.session.SessionConfig
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import io.github.namanwtf.kaon.voiceclient.VoiceError
import java.util.concurrent.atomic.AtomicInteger

/**
 * Voice typing inside the keyboard's own process: the microphone, the voice detector and whisper.cpp
 * ([io.github.namanwtf.kaon.voice.session.DictationSession], from `:voiceengine`), with the model files the user downloaded
 * once ([VoiceModels]). The same engine the Kaon Voice add-on runs, without a second app and without a binding between apps.
 *
 * Lifetime, the same as in the add-on: nothing exists between dictations. A tap creates a session; the session opens the
 * microphone, loads the model on its own thread while it already records, and when it ends it releases the microphone and
 * frees the model before its last event. [release] (the keyboard hides, the field changes, the user types) cancels it at once:
 * a blocked microphone read is woken up, a running decode is stopped, and no event of it reaches the keyboard any more.
 *
 * The session's events come from its own threads; [post] moves every one of them to the keyboard's main thread, where the
 * [VoiceClient.Callback] expects them. A [guard] remembers a native crash (the process dying while the model runs) so that it
 * can never repeat: the same sentinel scheme as the swipe model's, with its own state. The sentinel is written on the session's
 * decode thread right before the model loads (never on the main thread), and a first use counts as proven only when the model
 * loaded and one transcription returned; any other ending clears the sentinel without proving anything.
 *
 * One session at a time, including its end: after [release] the cancelled session still frees its microphone and its model
 * on its own threads, and a new dictation is refused ([finishing]) until that session's last event arrived, so two models
 * are never in memory together.
 */
class BuiltInEngine(
    private val sessions: SessionMaker,
    private val post: (Runnable) -> Unit,
    private val guard: NeuralGuard? = null,
) : DictationEngine {

    /** One running dictation, as the engine needs it. */
    interface Running {
        fun start()
        fun stop()
        fun cancel()
    }

    /** Builds a session for [options] that reports to [listener]; null when the model files are not there. */
    fun interface SessionMaker {
        fun make(options: DictationOptions, listener: SessionListener): Running?
    }

    private var running: Running? = null
    private var generation = 0

    /** Sessions started whose last event (onEnded, on the session's thread) has not come yet. */
    private val open = AtomicInteger(0)

    /** May the native code run on this phone (false after it crashed here once; see [guard]). */
    val allowed: Boolean get() = guard?.mayUseNeural() ?: true

    /** A cancelled dictation is still freeing its microphone and model: a new one has to wait a moment. */
    val finishing: Boolean get() = running == null && open.get() > 0

    override fun availability(): VoiceClient.Availability = VoiceClient.Availability.AVAILABLE

    /** The engine in this app reads [DictationOptions.textLanguage] (it passes it into the session's [SessionConfig]). */
    override fun readsTextLanguage(): Boolean = true

    override fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean {
        if (running != null || open.get() > 0) return false
        val gen = ++generation
        val listener = object : SessionListener {
            @Volatile private var modelRan = false
            private fun deliver(block: () -> Unit) = post(Runnable { if (gen == generation) block() })
            override fun onReady() = deliver { callback.onReady() }
            override fun onSpeechStarted() = deliver { callback.onSpeechStarted() }
            override fun onPartial(text: String) = deliver { callback.onPartial(text) }
            override fun onFinal(text: String, language: String?, utterance: Int) = deliver { callback.onFinal(text, language, utterance) }
            override fun onLevel(level: Float) = deliver { callback.onLevel(level) }
            override fun onError(error: VoiceError, message: String?) = deliver { callback.onError(error, message) }

            // the decode thread, right before the native model loads: the sentinel is durable before any native code runs
            override fun onModelLoading() {
                guard?.let { runCatching { it.beginFirstUse() } }
            }

            override fun onModelRan() {
                modelRan = true
            }

            override fun onEnded(reason: EndReason) {
                // the session is over (microphone released, model freed): proven only if the model loaded and ran
                guardEnd(ran = modelRan)
                open.decrementAndGet()
                post(Runnable {
                    if (gen != generation) return@Runnable
                    running = null
                    callback.onEnded(reason)
                })
            }
        }
        val session = try {
            sessions.make(options, listener)
        } catch (_: Throwable) {
            null
        } ?: return false
        running = session
        open.incrementAndGet()
        return try {
            session.start()
            true
        } catch (_: Throwable) {
            running = null
            open.decrementAndGet()
            guardEnd(ran = false)
            false
        }
    }

    private fun guardEnd(ran: Boolean) {
        guard?.let { runCatching { it.endFirstUse(ran) } }
    }

    override fun stop() {
        running?.stop()
    }

    /** Cancels a running dictation at once; nothing it sends afterwards reaches the keyboard. Idempotent. */
    override fun release() {
        generation++
        val r = running
        running = null
        if (r != null) runCatching { r.cancel() }
    }

    /**
     * A voice pack for a dictation (Settings, Voice typing, "Voice packs"; docs/VOICE.md): the TinyASR recogniser for the
     * dictation's language, loaded on the session's decode thread, or null when the switch is off, no verified pack serves the
     * language, or it does not load. Null: the dictation loads Whisper exactly as in 0.1.38.
     */
    fun interface PackLoader {
        fun load(options: DictationOptions): Recognizer?

        /** The packs' own copy of the session's voice detector, for a phone without the speech model (a path, nothing read). */
        fun detector(): java.io.File? = null

        /** That copy is verified and may be used (read on the capture thread; false while the switch is off). */
        fun detectorReady(): Boolean = false
    }

    companion object {
        /** The voice pack's recogniser for [options], if [packs] gives one; never throws (a failure is Whisper's turn). */
        internal fun loadWithPack(packs: PackLoader?, options: DictationOptions): Recognizer? =
            if (packs == null) null else runCatching { packs.load(options) }.getOrNull()

        /**
         * The speech model for one dictation, loaded on the session's decode thread: the more accurate one when it is verified
         * and there is room for it (and it loads), else the base one ([base]) when it is verified, else none.
         */
        internal fun <R> loadSpeech(models: VoiceModels, base: java.io.File, roomForAccurate: () -> Boolean, load: (java.io.File) -> R?): R? {
            val accurate = models.accurate
            if (accurate != null && models.accurateReady && runCatching(roomForAccurate).getOrDefault(false)) {
                runCatching { load(accurate) }.getOrNull()?.let { return it }
            }
            return if (models.speechReady) load(base) else null
        }

        /**
         * The real sessions: the downloaded model files, the device microphone. Nothing is read here (the tap's main thread):
         * the speech model is checked and loaded on the session's decode thread, the voice detector (used only when its pin
         * note matches) on the capture thread.
         *
         * The optional, more accurate model ("More accurate voice") is used instead of the base one when it is downloaded and
         * verified and [roomForAccurate] says this phone has the memory for it right now; if it does not load, the base model is
         * loaded instead, in the same dictation. Without it, this is exactly 0.1.36's loading.
         *
         * A voice pack ([packs]) comes before both: when it serves the dictation's language and loads, the dictation runs on it
         * (the same microphone, voice detector, gain and clean-up), also when the speech model is not on the phone at all (the
         * voice detector is then the packs' own copy); otherwise the Whisper model loads as above. Without [packs], or when it
         * gives nothing, this is exactly 0.1.38's loading.
         */
        fun files(
            models: VoiceModels,
            roomForAccurate: () -> Boolean = { false },
            packs: PackLoader? = null,
            /** The microphone (the device's; the emulator tests play a recording). */
            audio: () -> io.github.namanwtf.kaon.voice.session.AudioSource = { io.github.namanwtf.kaon.voice.audio.MicCapture() },
        ): SessionMaker = SessionMaker { options, listener ->
            val session = FileSessions.create(
                speech = models.speech,
                vad = models.vad,
                loadSpeech = { base -> loadSpeech(models, base, roomForAccurate) { WhisperContext.load(ModelSource.File(it.path)) } },
                loadVad = { f ->
                    val ok = if (f == models.vad) models.vadReady else runCatching { packs?.detectorReady() == true }.getOrDefault(false)
                    if (ok) SileroVad.load(ModelSource.File(f.path)) else null
                },
                loadFirst = { loadWithPack(packs, options) },
                vadFallback = packs?.let { p -> runCatching { p.detector() }.getOrNull() },
                config = SessionConfig(
                    language = options.language,
                    partials = options.partials,
                    continuous = options.continuous,
                    maxSeconds = options.maxSeconds,
                    threads = options.threads,
                    prompt = options.prompt,
                    quietSpeech = options.quietSpeech,
                    textLanguage = options.textLanguage,
                    live = options.live,
                ),
                listener = listener,
                audio = audio(),
            )
            object : Running {
                override fun start() = session.start()
                override fun stop() = session.stop()
                override fun cancel() = session.cancel()
            }
        }
    }
}
