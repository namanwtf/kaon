package io.github.namanwtf.kaon.dictation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import io.github.namanwtf.kaon.ime.swipe.NeuralGuard
import io.github.namanwtf.kaon.ime.swipe.NeuralStatus
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import io.github.namanwtf.kaon.voiceclient.VoiceError
import io.github.namanwtf.kaon.voice.session.ThreadPolicy

/** Which engine a tap on the mic key uses. */
enum class VoiceRoute {
    /** Voice typing built into the keyboard: the downloaded model, this app's microphone permission. */
    BUILT_IN,

    /**
     * The older, separate Kaon Voice add-on (installed, signed like this keyboard): only when the user chose it on the setup
     * screen while the model is not downloaded, or when the built-in engine is off on this phone after a crash.
     */
    ADDON,

    /** The built-in model has to be downloaded first: the setup screen (microphone, then the download). */
    NEEDS_MODEL,
}

/**
 * The keyboard's choice for one dictation.
 *
 *  - The verified model is on the phone and the engine is not switched off: built in, always (the add-on is never used then;
 *    Settings, Voice typing says it can be uninstalled).
 *  - The model is missing: Kaon's own setup (microphone, then the one-time download). The setup screen offers "Use the Kaon
 *    Voice app for now" when a trusted add-on is installed; [addonChosen] is that choice, remembered until the model is
 *    downloaded, and only then is the add-on used.
 *  - The built-in engine is off after a crash on this phone: the add-on if there is one, otherwise the built-in route, which
 *    says so (and offers Try again).
 */
fun chooseVoiceRoute(
    modelReady: Boolean,
    engineAllowed: Boolean,
    addonChosen: Boolean,
    addon: () -> VoiceClient.Availability,
): VoiceRoute = when {
    modelReady && engineAllowed -> VoiceRoute.BUILT_IN
    (!engineAllowed || addonChosen) && addon() == VoiceClient.Availability.AVAILABLE -> VoiceRoute.ADDON
    modelReady -> VoiceRoute.BUILT_IN
    else -> VoiceRoute.NEEDS_MODEL
}

/**
 * The engine the keyboard's [DictationController] talks to: picks the route on every tap ([setupNeeded]: no disk work, the
 * model's presence comes from [VoiceReadiness], read when the field started; the add-on's package lookup only when it could
 * be used) and hands the dictation to the built-in engine or to the add-on's client. The errors of each are put in the words
 * that fit it, and every failure of the add-on leads to Kaon's own setup.
 */
class KeyboardVoiceEngine(
    private val builtIn: BuiltInEngine,
    private val addon: DictationEngine,
    private val modelReady: () -> Boolean,
    private val micGranted: () -> Boolean,
    private val addonChosen: () -> Boolean = { false },
    private val warm: () -> Unit = {},
    /** Settings, Voice typing, "Hear quieter speech", read on each tap and passed to either engine with the dictation's options. */
    private val quietSpeech: () -> Boolean = { true },
) : DictationEngine {

    /** The route of the dictation that is being started or is running. */
    var route: VoiceRoute = VoiceRoute.NEEDS_MODEL
        private set

    override fun warmUp() = warm()

    override fun setupNeeded(): DictationProblem? {
        val allowed = builtIn.allowed
        route = chooseVoiceRoute(modelReady(), allowed, addonChosen()) { addon.availability() }
        return when (route) {
            VoiceRoute.ADDON -> null
            // the setup screen asks for the microphone first when it is not allowed yet, then offers the download
            VoiceRoute.NEEDS_MODEL -> DictationProblem.NEED_MODEL
            VoiceRoute.BUILT_IN -> when {
                !allowed -> DictationProblem.ENGINE_OFF
                builtIn.finishing -> DictationProblem.STILL_FINISHING
                !micGranted() -> DictationProblem.NEED_MIC
                else -> null
            }
        }
    }

    override fun availability(): VoiceClient.Availability =
        if (route == VoiceRoute.ADDON) addon.availability() else VoiceClient.Availability.AVAILABLE

    override fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean {
        val o = options.copy(quietSpeech = quietSpeech())
        return when (route) {
            VoiceRoute.ADDON -> addon.start(o, callback)
            VoiceRoute.BUILT_IN -> builtIn.start(o, callback)
            VoiceRoute.NEEDS_MODEL -> false
        }
    }

    /** Of the route [setupNeeded] chose: the built-in engine always, the add-on only when it says so (0.1.13's does not). */
    override fun readsTextLanguage(): Boolean = when (route) {
        VoiceRoute.ADDON -> addon.readsTextLanguage()
        VoiceRoute.BUILT_IN -> builtIn.readsTextLanguage()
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
        if (route == VoiceRoute.ADDON) addonProblem(error) else builtInProblem(error, micGranted())

    /** The add-on is another app: binding it can take a moment, but never this long. The built-in microphone opens at once. */
    override fun connectTimeoutMs(): Long = if (route == VoiceRoute.ADDON) ADDON_TIMEOUT_MS else BUILT_IN_TIMEOUT_MS

    override fun noAnswerProblem(): DictationProblem =
        if (route == VoiceRoute.ADDON) DictationProblem.ADDON_NO_ANSWER else DictationProblem.MIC_UNAVAILABLE

    companion object {
        const val ADDON_TIMEOUT_MS = 8_000L
        const val BUILT_IN_TIMEOUT_MS = 5_000L

        /** The crash sentinel's own preferences file (the swipe model's is separate: one does not switch off the other). */
        const val GUARD_FILE = VoiceEngineGuard.FILE

        /**
         * The keyboard's engine: the built-in one over the downloaded files (events posted on [main]), the add-on through
         * [voice]. Nothing is read or loaded here; what the first tap needs is read off the main thread by [warmUp].
         */
        fun forKeyboard(
            context: Context,
            voice: VoiceClient,
            main: Handler,
            addonChosen: () -> Boolean,
            /** The language of the layout being typed on, as a voice pack would hear it ("Voice packs": a pack alone may serve it). */
            spoken: () -> io.github.namanwtf.kaon.ui.state.SpokenLanguage? = { null },
        ): KeyboardVoiceEngine {
            val app = context.applicationContext ?: context
            val models = VoiceModels(context)
            val guard = LazyGuard { VoiceEngineGuard.get(app) }
            val readiness = VoiceReadiness({ models.speechReady }, VoiceReadiness.IO)
            val prefs = KaonPrefs.from(app) // already in memory: the keyboard reads the same preferences file all the time
            val packs = SpeechPacks(app)
            val packReadiness = PackReadiness(packs, VoiceReadiness.IO)
            return KeyboardVoiceEngine(
                builtIn = BuiltInEngine(
                    BuiltInEngine.files(
                        models, roomForAccurate = { roomForAccurate(app) },
                        packs = packLoader(packs, { prefs.voicePacks }) { models.speechReady },
                    ),
                    post = { main.post(it) },
                    guard = guard,
                ),
                addon = VoiceClientEngine(voice),
                // the speech model, or (Voice packs on) a verified pack for the language of this layout: either dictates alone
                modelReady = {
                    readiness.modelReadyForTap() ||
                        (prefs.voicePacks && spoken()?.let { packReadiness.servesForTap(it) } == true)
                },
                micGranted = { context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
                addonChosen = addonChosen,
                // the model's pin note, and the sentinel's preferences (loaded into memory, so the tap reads them from there)
                warm = {
                    readiness.refresh()
                    if (prefs.voicePacks) packReadiness.refresh()
                    VoiceReadiness.IO.execute { runCatching { guard.status() } }
                },
                quietSpeech = { prefs.voiceQuietSpeech },
            )
        }

        /**
         * The voice packs of [packs] while Settings, Voice typing, "Voice packs" is on ([on], read on the decode thread of each
         * dictation): off, no pack is looked at or loaded, and every dictation loads Whisper as in 0.1.38. [whisperDetects]: the
         * speech model is on the phone, so "Detect the language" stays Whisper's; without it the layout's pack is used.
         */
        internal fun packLoader(packs: SpeechPacks, on: () -> Boolean, whisperDetects: () -> Boolean = { true }): BuiltInEngine.PackLoader =
            object : BuiltInEngine.PackLoader {
                override fun load(options: DictationOptions): io.github.namanwtf.kaon.voice.engine.Recognizer? =
                    if (!on()) null
                    else packs.load(
                        options.language, options.textLanguage, options.locale,
                        ThreadPolicy.resolve(options.threads, Runtime.getRuntime().availableProcessors()),
                        whisperDetects = options.language != "auto" || whisperDetects(),
                    )

                override fun detector(): java.io.File = packs.detector

                override fun detectorReady(): Boolean = on() && packs.detectorReady()
            }

        /** Has this phone the memory for the more accurate speech model now (read on the session's decode thread)? */
        private fun roomForAccurate(app: Context): Boolean {
            val am = app.getSystemService(android.app.ActivityManager::class.java) ?: return false
            val info = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            return VoiceModels.roomForAccurate(info.totalMem, info.availMem, info.lowMemory, am.isLowRamDevice)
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

        /**
         * What the user is told when the add-on reports [error]: its own setup problems keep its words and its button (as in
         * 0.1.6); when it fails (it stopped, could not be bound, could not load its model, or Android silenced its microphone)
         * the button leads to Kaon's own voice typing instead.
         */
        fun addonProblem(error: VoiceError): DictationProblem = when (error) {
            VoiceError.MIC_SILENCED -> DictationProblem.ADDON_MIC_SILENCED
            VoiceError.MODEL_FAILED, VoiceError.SERVICE_DIED, VoiceError.BIND_FAILED, VoiceError.INTERNAL -> DictationProblem.ADDON_FAILED
            else -> DictationController.problemFor(error)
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
