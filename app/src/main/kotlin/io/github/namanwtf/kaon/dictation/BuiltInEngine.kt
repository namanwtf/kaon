package io.github.namanwtf.kaon.dictation

import io.github.namanwtf.kaon.ime.swipe.NeuralGuard
import io.github.namanwtf.kaon.voice.session.FileSessions
import io.github.namanwtf.kaon.voice.session.SessionConfig
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import io.github.namanwtf.kaon.voiceclient.VoiceError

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
 * can never repeat: the same sentinel scheme as the swipe model's, with its own state.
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

    /** May the native code run on this phone (false after it crashed here once; see [guard]). */
    val allowed: Boolean get() = guard?.mayUseNeural() ?: true

    override fun availability(): VoiceClient.Availability = VoiceClient.Availability.AVAILABLE

    override fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean {
        if (running != null) return false
        val gen = ++generation
        var modelRan = false
        val listener = object : SessionListener {
            private fun deliver(block: () -> Unit) = post(Runnable { if (gen == generation) block() })
            override fun onReady() = deliver { callback.onReady() }
            override fun onSpeechStarted() = deliver { callback.onSpeechStarted() }
            override fun onPartial(text: String) {
                modelRan = true
                deliver { callback.onPartial(text) }
            }
            override fun onFinal(text: String, language: String?, utterance: Int) {
                modelRan = true
                deliver { callback.onFinal(text, language, utterance) }
            }
            override fun onLevel(level: Float) = deliver { callback.onLevel(level) }
            override fun onError(error: VoiceError, message: String?) = deliver { callback.onError(error, message) }
            override fun onEnded(reason: EndReason) {
                // the session is over (microphone released, model freed): it no longer counts as a first use that might crash
                guardEnd(ran = modelRan || reason != EndReason.ERROR)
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
        guard?.let { runCatching { it.beginFirstUse() } }
        return try {
            session.start()
            true
        } catch (_: Throwable) {
            running = null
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

    companion object {
        /** The real sessions: the downloaded model files, the device microphone. */
        fun files(models: VoiceModels): SessionMaker = SessionMaker { options, listener ->
            if (!models.speechReady) return@SessionMaker null
            val session = FileSessions.create(
                speech = models.speech,
                vad = models.vad,
                config = SessionConfig(
                    language = options.language,
                    partials = options.partials,
                    continuous = options.continuous,
                    maxSeconds = options.maxSeconds,
                    threads = options.threads,
                    prompt = options.prompt,
                ),
                listener = listener,
            )
            object : Running {
                override fun start() = session.start()
                override fun stop() = session.stop()
                override fun cancel() = session.cancel()
            }
        }
    }
}
