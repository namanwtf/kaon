package io.github.namanwtf.kaon.dictation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import io.github.namanwtf.kaon.ime.swipe.NeuralGuard
import io.github.namanwtf.kaon.ime.swipe.NeuralGuards
import io.github.namanwtf.kaon.ime.swipe.NeuralStatus
import io.github.namanwtf.kaon.ime.swipe.PersistentNeuralGuard
import io.github.namanwtf.kaon.ime.swipe.PrefsGuardState
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import io.github.namanwtf.kaon.voiceclient.VoiceError

/** Which engine a tap on the mic key uses. */
enum class VoiceRoute {
    /** Voice typing built into the keyboard: the downloaded model, this app's microphone permission. */
    BUILT_IN,

    /** The older, separate Kaon Voice add-on (installed, signed like this keyboard), while the built-in model is not there. */
    ADDON,

    /** Neither: the built-in model has to be downloaded first. */
    NEEDS_MODEL,
}

/**
 * The keyboard's choice for one dictation. Built in when its model is downloaded; the add-on, exactly as before, for people who
 * already have it and have not downloaded the model; otherwise the one-time model download is offered. Never the add-on once
 * the built-in model is ready (Settings, Voice typing then says the add-on can be uninstalled).
 */
fun chooseVoiceRoute(builtInModelReady: Boolean, addon: () -> VoiceClient.Availability): VoiceRoute = when {
    builtInModelReady -> VoiceRoute.BUILT_IN
    addon() == VoiceClient.Availability.AVAILABLE -> VoiceRoute.ADDON
    else -> VoiceRoute.NEEDS_MODEL
}

/**
 * The engine the keyboard's [DictationController] talks to: picks the route on every tap ([setupNeeded], cheap: one file lookup,
 * and the add-on's package lookup only when the model is not there) and hands the dictation to the built-in engine or to the
 * add-on's client. The errors of each are put in the words that fit it: the built-in engine's model and microphone problems
 * lead to Kaon's own setup screen, the add-on's to the add-on's screen, as in 0.1.6.
 */
class KeyboardVoiceEngine(
    private val builtIn: BuiltInEngine,
    private val addon: DictationEngine,
    private val modelReady: () -> Boolean,
    private val micGranted: () -> Boolean,
) : DictationEngine {

    /** The route of the dictation that is being started or is running. */
    var route: VoiceRoute = VoiceRoute.NEEDS_MODEL
        private set

    override fun setupNeeded(): DictationProblem? {
        route = chooseVoiceRoute(modelReady()) { addon.availability() }
        return when (route) {
            VoiceRoute.ADDON -> null
            // the setup screen asks for the microphone first when it is not allowed yet, then offers the download
            VoiceRoute.NEEDS_MODEL -> DictationProblem.NEED_MODEL
            VoiceRoute.BUILT_IN -> when {
                !builtIn.allowed -> DictationProblem.ENGINE_OFF
                !micGranted() -> DictationProblem.NEED_MIC
                else -> null
            }
        }
    }

    override fun availability(): VoiceClient.Availability =
        if (route == VoiceRoute.ADDON) addon.availability() else VoiceClient.Availability.AVAILABLE

    override fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean = when (route) {
        VoiceRoute.ADDON -> addon.start(options, callback)
        VoiceRoute.BUILT_IN -> builtIn.start(options, callback)
        VoiceRoute.NEEDS_MODEL -> false
    }

    override fun stop() {
        if (route == VoiceRoute.ADDON) addon.stop() else builtIn.stop()
    }

    /** Both, always: a dictation of either kind must never outlive a hide, a field change or a cancel. */
    override fun release() {
        builtIn.release()
        addon.release()
    }

    override fun problemFor(error: VoiceError): DictationProblem =
        if (route == VoiceRoute.ADDON) DictationController.problemFor(error) else builtInProblem(error, micGranted())

    /** The add-on is another app: binding it can take a moment, but never this long. The built-in microphone opens at once. */
    override fun connectTimeoutMs(): Long = if (route == VoiceRoute.ADDON) ADDON_TIMEOUT_MS else BUILT_IN_TIMEOUT_MS

    override fun noAnswerProblem(): DictationProblem =
        if (route == VoiceRoute.ADDON) DictationProblem.ADDON_NO_ANSWER else DictationProblem.MIC_UNAVAILABLE

    companion object {
        const val ADDON_TIMEOUT_MS = 8_000L
        const val BUILT_IN_TIMEOUT_MS = 5_000L

        /** The crash sentinel's own preferences file (the swipe model's is separate: one does not switch off the other). */
        const val GUARD_FILE = "kaon_voice_guard"

        /**
         * The keyboard's engine: the built-in one over the downloaded files (events posted on [main]), the add-on through
         * [voice]. Nothing is read or loaded here; the guard's small preferences file is first read on a mic tap.
         */
        fun forKeyboard(context: Context, voice: VoiceClient, main: Handler): KeyboardVoiceEngine {
            val app = context.applicationContext ?: context
            val models = VoiceModels(context)
            val guard = LazyGuard {
                PersistentNeuralGuard(
                    PrefsGuardState(app.getSharedPreferences(GUARD_FILE, Context.MODE_PRIVATE)),
                    cpuHasSme = { false }, // whisper.cpp is built without the matrix kernels the swipe model's runtime picks
                    stamp = NeuralGuards.stampOf(app),
                )
            }
            return KeyboardVoiceEngine(
                builtIn = BuiltInEngine(BuiltInEngine.files(models), post = { main.post(it) }, guard = guard),
                addon = VoiceClientEngine(voice),
                modelReady = { models.speechReady },
                micGranted = { context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
            )
        }

        /** What the user is told when the built-in engine reports [error]. */
        fun builtInProblem(error: VoiceError, micGranted: Boolean): DictationProblem = when (error) {
            VoiceError.MIC_PERMISSION -> DictationProblem.NEED_MIC
            // a microphone that does not open while the permission is missing (taken back meanwhile) is the permission
            VoiceError.MIC_FAILED -> if (micGranted) DictationProblem.MIC_UNAVAILABLE else DictationProblem.NEED_MIC
            VoiceError.MIC_SILENCED -> DictationProblem.MIC_SILENCED
            VoiceError.NO_MODEL -> DictationProblem.NEED_MODEL
            VoiceError.MODEL_FAILED -> DictationProblem.MODEL_DAMAGED
            else -> DictationProblem.FAILED
        }
    }
}

/** A [NeuralGuard] built on first use, so that creating the keyboard reads nothing. */
private class LazyGuard(make: () -> NeuralGuard) : NeuralGuard {
    private val real by lazy(make)
    override fun mayUseNeural() = real.mayUseNeural()
    override fun status(): NeuralStatus = real.status()
    override val proven: Boolean get() = real.proven
    override fun beginFirstUse() = real.beginFirstUse()
    override fun endFirstUse(ran: Boolean) = real.endFirstUse(ran)
}
