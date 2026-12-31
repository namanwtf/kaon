package io.github.namanwtf.kaon.dictation

import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import io.github.namanwtf.kaon.voiceclient.VoiceError

/** Where a dictation is. The keyboard draws the mic key and the status strip from it. */
enum class DictationPhase {
    /** Nothing is happening. */
    IDLE,

    /** The microphone is being opened (built in) or the add-on is being reached; nothing is recorded yet. */
    CONNECTING,

    /** The microphone is recording. */
    LISTENING,

    /** Recording stopped; the speech model is turning the speech into text. */
    WORKING,

    /** Something went wrong; see [DictationUi.problem]. */
    ERROR,
}

/** What the user can do about a [DictationProblem] from the keyboard. */
enum class DictationAction {
    NONE,

    /** Open the page the add-on is downloaded from. */
    GET_ADDON,

    /** Open the add-on's own screen (microphone permission, speech model). */
    OPEN_SETUP,

    /** Open Kaon's own voice setup screen: the microphone permission, then the one-time speech model download. */
    KAON_SETUP,
}

/**
 * Why a dictation did not happen. [transient] problems go away by themselves after a few seconds; the others stay until
 * the user acts, taps the mic key again or types.
 */
enum class DictationProblem(val transient: Boolean, val action: DictationAction) {
    /** The add-on is not installed. */
    ADDON_MISSING(false, DictationAction.GET_ADDON),

    /** The installed add-on is signed with another key than this keyboard, so it is not trusted. */
    ADDON_UNTRUSTED(false, DictationAction.GET_ADDON),

    /** The add-on speaks another protocol version. */
    ADDON_VERSION(false, DictationAction.GET_ADDON),

    /** The add-on has not been given the microphone permission. */
    MIC_PERMISSION(false, DictationAction.OPEN_SETUP),

    /** The add-on has no speech model. */
    NO_MODEL(false, DictationAction.OPEN_SETUP),

    /** Android delivered only silence to the add-on (microphone blocked for background use). */
    MIC_BLOCKED(false, DictationAction.OPEN_SETUP),

    /** The microphone could not be opened (another app has it, or there is none). */
    MIC_UNAVAILABLE(true, DictationAction.NONE),

    /** Nothing was said. */
    NO_SPEECH(true, DictationAction.NONE),

    /** Anything else: the add-on stopped, could not be bound, failed to load its model. */
    FAILED(true, DictationAction.NONE),

    /** Built-in voice typing: Kaon has not been given the microphone permission yet (or it was taken back). */
    NEED_MIC(false, DictationAction.KAON_SETUP),

    /** Built-in voice typing: the speech model has not been downloaded yet (the one-time download, about 57 MB). */
    NEED_MODEL(false, DictationAction.KAON_SETUP),

    /** Built-in voice typing: the downloaded speech model could not be loaded (damaged, or not enough memory): download it again. */
    MODEL_DAMAGED(false, DictationAction.KAON_SETUP),

    /** The add-on was asked to start but did not answer in time (its service could not be reached, or a phone setting blocks it). */
    ADDON_NO_ANSWER(false, DictationAction.KAON_SETUP),

    /** Built-in voice typing: Android delivered only silence (the microphone is blocked for the keyboard right now). */
    MIC_SILENCED(true, DictationAction.NONE),

    /**
     * Built-in voice typing crashed on this phone once, so it is off (until Kaon or the system is updated, or the user tries it
     * again from the setup screen or Settings, Voice typing). The button opens the setup screen, which offers Try again.
     */
    ENGINE_OFF(false, DictationAction.KAON_SETUP),

    /** The field does not take dictated text (it is not a plain text field, or the app has not connected it yet). */
    NOT_HERE(true, DictationAction.NONE),

    /** The Kaon Voice add-on stopped, could not be reached or could not load its model: Kaon's own voice typing is offered. */
    ADDON_FAILED(false, DictationAction.KAON_SETUP),

    /** Android gave the Kaon Voice add-on only silence (a microphone blocked for another app): Kaon's own voice typing is offered. */
    ADDON_MIC_SILENCED(false, DictationAction.KAON_SETUP),

    /** The last dictation is still freeing the microphone and the model (it was just cancelled): a tap a moment later works. */
    STILL_FINISHING(true, DictationAction.NONE),
}

/**
 * What the UI shows: the phase, the problem when [DictationPhase.ERROR], the running transcript while speaking (on the strip;
 * with "Show words as I speak" it goes into the field instead, as composing text the final replaces, see
 * [DictationHost.preview], and [partial] stays empty) and whether speech has been heard.
 */
data class DictationUi(
    val phase: DictationPhase = DictationPhase.IDLE,
    val problem: DictationProblem? = null,
    val partial: String = "",
    val speaking: Boolean = false,
) {
    /** True from the tap on the mic key until the dictation is over (also while an error is shown: no). */
    val busy: Boolean get() = phase == DictationPhase.CONNECTING || phase == DictationPhase.LISTENING || phase == DictationPhase.WORKING

    companion object {
        val IDLE = DictationUi()
    }
}

/**
 * The part of a dictation engine the controller needs, so the state machine is tested without Android: the built-in engine,
 * the add-on's client ([VoiceClient]), or the keyboard's choice between the two ([KeyboardVoiceEngine]).
 */
interface DictationEngine {
    fun availability(): VoiceClient.Availability

    /**
     * What has to happen before a dictation can start (the microphone permission, the speech model), or null. Asked first, on
     * every tap; the answer also decides which engine the tap uses.
     */
    fun setupNeeded(): DictationProblem? = null

    /** What the user is told for an [error] of the engine that is in use. */
    fun problemFor(error: VoiceError): DictationProblem = DictationController.problemFor(error)

    /** How long the engine may take to say it records (0: no limit); after that [noAnswerProblem] is shown. */
    fun connectTimeoutMs(): Long = 0

    fun noAnswerProblem(): DictationProblem = DictationProblem.FAILED

    /**
     * Reads what [setupNeeded] will need (files, a small preferences file) off the main thread, so that the tap itself does
     * no disk work. Called when a field starts; one short task, nothing stays running.
     */
    fun warmUp() {}

    /**
     * The engine that the next [start] uses understands [DictationOptions.textLanguage]. False by default: the Kaon Voice
     * add-on of 0.1.13 and older ignores it (VoiceProtocol.META_TEXT_LANGUAGE says which add-on does).
     */
    fun readsTextLanguage(): Boolean = false

    /** False if a dictation is already running or the add-on cannot be used. */
    fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean

    /** Ask for the transcript of what has been said so far, then end. */
    fun stop()

    /** Throw the dictation away at once and free the binding (no callbacks follow). */
    fun release()

    /**
     * The longest the engine waits for its model to turn the last words into text after [stop] (the session's own limit,
     * SessionConfig.finishTimeoutMs, for the built-in engine and the add-on alike); an interrupted dictation finishing out of
     * sight is given up a little after that ([DictationController.backgroundMaxMs]).
     */
    fun finishTimeoutMs(): Long = DictationController.ENGINE_FINISH_MS
}

/** [DictationEngine] backed by the real client. */
class VoiceClientEngine(private val client: VoiceClient) : DictationEngine {
    // Dictation is an optional add-on: whatever the package manager or the bind throws (a SecurityException, a dead binder,
    // a vendor ROM's surprise), the keyboard degrades to "no dictation", it does not go down with it.
    override fun availability(): VoiceClient.Availability =
        try { client.availability() } catch (_: Exception) { VoiceClient.Availability.NOT_INSTALLED }

    override fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean =
        try { client.start(options, callback) } catch (_: Exception) { false }

    override fun readsTextLanguage(): Boolean = try { client.readsTextLanguage() } catch (_: Exception) { false }

    override fun stop() = try { client.stop() } catch (_: Exception) {}

    override fun release() = try { client.release() } catch (_: Exception) {}
}

/** One-shot timer on the main thread; a fake in the tests. */
interface DictationTimer {
    fun postDelayed(delayMs: Long, task: Runnable)
    fun cancel(task: Runnable)
}

/** What the controller needs from the keyboard. All calls are on the main thread. */
interface DictationHost {
    /** Dictation is allowed in the current field (a plain text field: never a password). */
    fun canDictate(): Boolean

    /** The language to ask for: an ISO 639-1 code or "auto". */
    fun language(): String

    /** The layout's locale ("zh-TW", "sr-Latn-RS") for a voice pack's script; null with "Detect the language" or when unknown. */
    fun layoutLocale(): String? = null

    /** Show running transcripts while speaking (costs a little CPU in the add-on). */
    fun livePartials(): Boolean

    /**
     * "Show words as I speak" (after 0.1.36), asked at the tap with [livePartials] on: the words heard so far are shown in the
     * field ([preview]) and the built-in engine makes them from new speech ([DictationOptions.live]). False: on the strip, as in
     * 0.1.36.
     */
    fun previewInField(): Boolean = false

    /** Shows [text], the words heard so far, in the field where the final text will go; "" takes them out again. */
    fun preview(text: String) {}

    /** Writes the final text into the field. Returns false if the field refused it (it is no longer a field dictation may write to). */
    fun insert(text: String, language: String?): Boolean

    /**
     * The final text of a dictation that was interrupted ([DictationController.interrupt]: the screen went off, the keyboard
     * was hidden, the field was left) while the microphone was open or the speech was being turned into text. The host writes
     * it by itself only into the very same, untouched field (the same input connection, no edit, the same selection), and
     * otherwise keeps it in memory and offers it to the user ("Insert what you said"); never written unasked anywhere else.
     * Returns false if it was dropped.
     */
    fun insertInterrupted(text: String, language: String?): Boolean = false

    /**
     * An interrupted dictation started or stopped finishing out of sight ([DictationController.finishingInBackground] changed):
     * the host may say so on the strip ("Finishing what you said...").
     */
    fun onBackgroundChanged() {}

    /** The phase, the problem or the transcript changed. */
    fun onChanged(ui: DictationUi)

    /** The microphone level (0..1) changed; a few times per second while listening. */
    fun onLevel(level: Float)

    /**
     * Opens Kaon's voice setup screen (microphone permission, speech model download) for [problem]. False if it could not be
     * opened; the problem then stays on the strip with its button.
     */
    fun openVoiceSetup(problem: DictationProblem): Boolean = false

    /**
     * How the dictation that starts now is asked for and written ([HinglishVoice] on the Hinglish layout); taken once at the
     * tap, so a layout switched during the dictation does not change it halfway.
     */
    fun style(): DictationStyle = DictationStyle.PLAIN
}

/**
 * The dictation state machine: one tap on the mic key starts, the next stops, a tap while working cancels. Pure Kotlin
 * (the client and the clock are injected), so it is unit tested on the JVM.
 *
 * Every dictation gets a number; callbacks of an older dictation (one that was cancelled, or replaced) are ignored, so a
 * late answer from the add-on can never write into the field or change the UI after the user moved on.
 *
 * Nothing runs while idle: no polling, no timer except the one-shot that clears a transient error.
 */
class DictationController(
    private val engine: DictationEngine,
    private val host: DictationHost,
    private val timer: DictationTimer,
) {
    var ui: DictationUi = DictationUi.IDLE
        private set

    private var current = 0
    private val clearError = Runnable { dismissProblem() }

    /** The running dictation shows its words in the field ([DictationHost.previewInField]), and some are shown now. */
    private var inField = false
    private var previewing = false

    /** Takes the words shown in the field out again (the dictation ended without them, or the user typed). */
    private fun endPreview() {
        if (!previewing) return
        previewing = false
        host.preview("")
    }

    /**
     * The number of the dictation that was interrupted and finishes out of sight ([interrupt]): the microphone is closed, its
     * last words are being turned into text, and nothing of it is shown. 0: none.
     */
    private var background = 0

    /** An interrupted dictation is still turning its last words into text (out of sight, the microphone already closed). */
    val finishingInBackground: Boolean get() = background != 0 && background == current

    /** An interrupted dictation that never ends (an add-on that stopped answering) is given up after [backgroundMaxMs]. */
    private val backgroundTooLong = Runnable { dropBackground() }

    /** The engine did not say it records in time: the dictation is given up with a message (never a key that seems dead). */
    private val noAnswer = Runnable {
        if (ui.phase == DictationPhase.CONNECTING) {
            val id = current
            engine.release()
            fail(engine.noAnswerProblem(), id)
        }
    }

    /** The user tapped the mic key. */
    fun onMicTapped() {
        when (ui.phase) {
            DictationPhase.IDLE, DictationPhase.ERROR -> begin()
            DictationPhase.CONNECTING -> cancel()
            DictationPhase.LISTENING -> {
                // the add-on finishes the utterance and sends the transcript, then ends
                set(DictationUi(DictationPhase.WORKING, partial = ui.partial, speaking = ui.speaking))
                engine.stop()
            }
            DictationPhase.WORKING -> cancel()
        }
    }

    /**
     * The user typed or moved on while the microphone was open: the dictation is thrown away. While the add-on is only
     * turning speech into text it goes on (the text lands where the cursor is by then), and an error is just dismissed.
     */
    fun onUserTyped() {
        endPreview() // the key goes where the words shown were, never into them
        when (ui.phase) {
            DictationPhase.CONNECTING, DictationPhase.LISTENING -> cancel()
            DictationPhase.ERROR -> dismissProblem()
            else -> {}
        }
    }

    /**
     * The dictation is interrupted (the screen went off, the keyboard was hidden or the field was left) and "Keep what I said if
     * dictation is interrupted" is on: what was heard is kept. Listening: the microphone stops at once (as on a tap), and the
     * words heard so far are turned into text out of sight and handed to [DictationHost.insertInterrupted]. Already turning
     * speech into text: that goes on, out of sight. Nothing is shown any more either way (the keyboard goes back to idle).
     * Starting (nothing recorded yet), a problem shown, or idle: the same as [cancel]. An interrupted dictation that is already
     * finishing out of sight is left alone.
     */
    fun interrupt() {
        when (ui.phase) {
            DictationPhase.LISTENING -> {
                toBackground()
                engine.stop()
            }
            DictationPhase.WORKING -> toBackground()
            else -> if (finishingInBackground) dismissProblem() else cancel()
        }
    }

    private fun toBackground() {
        background = current
        timer.cancel(clearError)
        timer.cancel(noAnswer)
        timer.cancel(backgroundTooLong)
        timer.postDelayed(backgroundMaxMs(), backgroundTooLong)
        set(DictationUi.IDLE)
        host.onBackgroundChanged()
    }

    /**
     * How long an interrupted dictation may finish out of sight: the engine's own limit for its last transcription
     * ([DictationEngine.finishTimeoutMs]) and [BACKGROUND_GRACE_MS] for its last events, so it is never cut short of it.
     */
    fun backgroundMaxMs(): Long = engine.finishTimeoutMs() + BACKGROUND_GRACE_MS

    /** Gives up an interrupted dictation that is finishing out of sight (its words are not wanted any more). Shows nothing. */
    fun dropBackground() {
        if (!finishingInBackground) return
        background = 0
        timer.cancel(backgroundTooLong)
        current++
        engine.release()
        host.onBackgroundChanged()
    }

    /** Throws away whatever is running or shown, at once, and goes back to idle. Safe to call at any time. */
    fun cancel() {
        val wasBackground = finishingInBackground
        current++
        background = 0
        timer.cancel(backgroundTooLong)
        timer.cancel(clearError)
        timer.cancel(noAnswer)
        engine.release() // idempotent; also drops a client still shutting down after its last event
        set(DictationUi.IDLE)
        if (wasBackground) host.onBackgroundChanged()
    }

    /** Hides a shown problem. */
    fun dismissProblem() {
        timer.cancel(clearError)
        if (ui.phase == DictationPhase.ERROR) set(DictationUi.IDLE)
    }

    /** A field starts: let the engine read what the next tap needs, off the main thread ([DictationEngine.warmUp]). */
    fun warmUp() = engine.warmUp()

    /** The keyboard is going away. */
    fun release() {
        current++
        background = 0
        timer.cancel(backgroundTooLong)
        timer.cancel(clearError)
        timer.cancel(noAnswer)
        engine.release()
        endPreview()
        ui = DictationUi.IDLE
    }

    // ---- starting ----

    private fun begin() {
        timer.cancel(clearError)
        // the last dictation was interrupted and its words are still being turned into text: a new one now would throw them away
        if (finishingInBackground) return fail(DictationProblem.STILL_FINISHING)
        // a client that is still shutting down the previous dictation (the add-on's last event has not arrived) would refuse to start
        engine.release()
        if (!host.canDictate()) {
            // said, not silently ignored: a tap that does nothing looks like a broken key
            fail(DictationProblem.NOT_HERE)
            return
        }
        // built in: the microphone permission and the one-time model download come first; the setup screen opens at once
        engine.setupNeeded()?.let { problem ->
            fail(problem)
            if (problem.action == DictationAction.KAON_SETUP) host.openVoiceSetup(problem)
            return
        }
        when (engine.availability()) {
            VoiceClient.Availability.NOT_INSTALLED -> return fail(DictationProblem.ADDON_MISSING)
            VoiceClient.Availability.SIGNATURE_MISMATCH -> return fail(DictationProblem.ADDON_UNTRUSTED)
            VoiceClient.Availability.AVAILABLE -> {}
        }
        val id = ++current
        set(DictationUi(DictationPhase.CONNECTING))
        val style = host.style()
        val partials = host.livePartials()
        inField = partials && host.previewInField()
        val options = style.options(
            DictationOptions(
                language = host.language(),
                locale = host.layoutLocale(),
                partials = partials,
                continuous = false,
                maxSeconds = MAX_SECONDS,
                live = inField,
            ),
        ) { engine.readsTextLanguage() }
        val started = engine.start(options, Session(id, style))
        val wait = engine.connectTimeoutMs()
        if (started && wait > 0 && id == current && ui.phase == DictationPhase.CONNECTING) timer.postDelayed(wait, noAnswer)
        // false: another dictation of this client is still shutting down, or the bind was refused. A refused bind also
        // reports itself through the callback, which names the reason; only a silent refusal needs a generic message here.
        if (!started && id == current && ui.phase == DictationPhase.CONNECTING) fail(DictationProblem.FAILED, id)
    }

    private inner class Session(private val id: Int, private val style: DictationStyle) : VoiceClient.Callback {
        private fun live() = id == current

        /** It went out of sight once: whatever it sends afterwards is never shown. */
        private var wentHidden = false

        /** This dictation was interrupted and finishes out of sight ([interrupt]), and has not been cancelled since. */
        private fun hidden(): Boolean {
            if (!live()) return false
            if (id == background) wentHidden = true
            return wentHidden
        }

        /** It has ended (or failed): nothing of it is waited for any more. */
        private fun endHidden() {
            if (background == 0) return
            background = 0
            timer.cancel(backgroundTooLong)
            host.onBackgroundChanged()
        }

        /** One dictation inserts one transcript: a repeated final event of this session is ignored. */
        private var finalHandled = false

        /** The style dropped the final ([DictationStyle.text] gave ""): the end then says nothing was heard. */
        private var finalDropped = false

        override fun onReady() {
            if (!live() || hidden()) return
            timer.cancel(noAnswer)
            if (ui.phase == DictationPhase.CONNECTING) set(ui.copy(phase = DictationPhase.LISTENING))
        }

        override fun onSpeechStarted() {
            if (live() && !hidden() && ui.busy && !ui.speaking) set(ui.copy(speaking = true))
        }

        override fun onPartial(text: String) {
            if (!live() || hidden() || !ui.busy || !host.livePartials()) return
            if (inField) {
                // in the field: the prompt coming back is dropped here too (as for a final), the last words shown stay
                val styled = style.text(text, final = true)
                if (styled.isNotBlank()) {
                    previewing = true
                    host.preview(styled)
                }
                return
            }
            val styled = style.text(text, final = false)
            val shown = if (styled.length > MAX_PARTIAL) styled.takeLast(MAX_PARTIAL) else styled
            if (shown != ui.partial) set(ui.copy(partial = shown))
        }

        override fun onLevel(level: Float) {
            if (live() && !hidden() && ui.phase == DictationPhase.LISTENING) host.onLevel(level.coerceIn(0f, 1f))
        }

        override fun onFinal(text: String, language: String?, utterance: Int) {
            if (hidden()) {
                if (finalHandled) return
                finalHandled = true
                val styled = style.text(text, final = true)
                if (styled.isNotBlank()) host.insertInterrupted(styled, language)
                return
            }
            if (!live() || !ui.busy || finalHandled) return
            finalHandled = true
            val styled = style.text(text, final = true)
            // the words shown in the field are replaced by the final text (InputLogic.insertDictation), or taken out
            val wasShown = previewing
            previewing = false
            if (styled.isNotBlank()) host.insert(styled, language) else {
                if (wasShown) host.preview("")
                if (text.isNotBlank()) finalDropped = true
            }
            if (ui.partial.isNotEmpty()) set(ui.copy(partial = ""))
        }

        override fun onError(error: VoiceError, message: String?) {
            // out of sight: nothing is shown (the keyboard may be in another field by now); the words heard are lost
            if (hidden()) return endHidden()
            if (live() && ui.busy) fail(engine.problemFor(error), id)
        }

        override fun onEnded(reason: EndReason) {
            if (hidden()) {
                endHidden()
                timer.cancel(noAnswer)
                return
            }
            if (!live()) return
            when {
                ui.phase == DictationPhase.ERROR -> {} // the error already says why
                reason == EndReason.NO_SPEECH -> fail(DictationProblem.NO_SPEECH, id)
                // only words the style dropped (the prompt coming back on a cough): nothing was heard, as for silence
                (reason == EndReason.DONE || reason == EndReason.MAX_DURATION) && finalDropped -> fail(DictationProblem.NO_SPEECH, id)
                // an end without a reason given: the engine in use words it (the add-on's leads to Kaon's own voice typing)
                reason == EndReason.ERROR -> fail(engine.problemFor(VoiceError.INTERNAL), id)
                else -> set(DictationUi.IDLE)
            }
            timer.cancel(noAnswer)
        }
    }

    private fun fail(problem: DictationProblem, id: Int = current) {
        if (id != current) return
        set(DictationUi(DictationPhase.ERROR, problem))
        timer.cancel(noAnswer)
        timer.cancel(clearError)
        if (problem.transient) timer.postDelayed(ERROR_SHOWN_MS, clearError)
    }

    private fun set(next: DictationUi) {
        if (!next.busy) endPreview() // over, failed or gone out of sight: no words are left shown in the field
        if (next == ui) return
        ui = next
        host.onChanged(next)
    }

    companion object {
        /** Hard cap of one dictation, in seconds (the add-on clamps it to 5..300). */
        const val MAX_SECONDS = 60

        /** The engine's own limit for the last transcription (the voice session's default), see [DictationEngine.finishTimeoutMs]. */
        val ENGINE_FINISH_MS: Long = io.github.namanwtf.kaon.voice.session.SessionConfig().finishTimeoutMs

        /** Beyond the engine's limit, the time an interrupted dictation's last events may take before it is given up. */
        const val BACKGROUND_GRACE_MS = 10_000L

        /** How long a transient problem stays on the strip. */
        const val ERROR_SHOWN_MS = 4_000L

        /** The strip only has room for the end of a long transcript. */
        private const val MAX_PARTIAL = 240

        fun problemFor(error: VoiceError): DictationProblem = when (error) {
            VoiceError.ADDON_MISSING -> DictationProblem.ADDON_MISSING
            VoiceError.ADDON_UNTRUSTED, VoiceError.CALLER_REJECTED -> DictationProblem.ADDON_UNTRUSTED
            VoiceError.VERSION_MISMATCH -> DictationProblem.ADDON_VERSION
            VoiceError.MIC_PERMISSION -> DictationProblem.MIC_PERMISSION
            VoiceError.NO_MODEL -> DictationProblem.NO_MODEL
            VoiceError.MIC_SILENCED -> DictationProblem.MIC_BLOCKED
            VoiceError.MIC_FAILED -> DictationProblem.MIC_UNAVAILABLE
            VoiceError.BIND_FAILED, VoiceError.SERVICE_DIED, VoiceError.BUSY, VoiceError.MODEL_FAILED, VoiceError.INTERNAL ->
                DictationProblem.FAILED
        }
    }
}

/**
 * The language to ask the add-on for. [layoutLocale] is the active layout's locale ("en-US", "hi-IN", "ar"). A fixed
 * language is faster and more reliable for short phrases than letting the model detect it; [auto] lets it detect.
 */
fun dictationLanguage(layoutLocale: String, auto: Boolean): String {
    if (auto) return "auto"
    val code = layoutLocale.substringBefore('-').substringBefore('_').lowercase()
    return when {
        code == "fil" -> "tl" // Whisper's code for Filipino
        code == "nb" || code == "nn" -> "no"
        code.length in 2..3 && code.all { it in 'a'..'z' } -> code
        else -> "auto"
    }
}
