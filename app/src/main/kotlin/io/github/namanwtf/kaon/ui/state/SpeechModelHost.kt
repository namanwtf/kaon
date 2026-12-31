package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.updater.UpdateError

/** Where voice typing's built-in speech model is: not on the phone, being downloaded, on the phone, or what went wrong. */
sealed interface SpeechModelState {
    /** Not downloaded (or removed). */
    data object Missing : SpeechModelState

    /** Downloading: bytes so far of about [total] in all. */
    data class Downloading(val done: Long, val total: Long) : SpeechModelState {
        val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
    }

    /** On the phone and verified; [bytes] is the room it takes. */
    data class Ready(val bytes: Long) : SpeechModelState

    /** The last download stopped: [error] says why (a part already downloaded is kept, so Try again continues it). */
    data class Failed(val error: UpdateError) : SpeechModelState

    val busy: Boolean get() = this is Downloading
}

/**
 * What the voice screens need from the speech model's download (Settings, Voice typing, and the setup screen the keyboard
 * opens). Everything happens on a tap; nothing here runs in the keyboard service.
 */
interface SpeechModelHost {
    /** Backed by Compose state: reading it in a composable observes it. */
    val state: SpeechModelState

    /** Downloads the model files once from Kaon's GitHub release and verifies them against the pins in the app. */
    fun download()

    /** Stops a running download and deletes what it had downloaded. */
    fun cancel()

    /** Deletes the model from the phone. Voice typing then asks to download it again. */
    fun remove()

    /** Clears an error (the screen goes back to "not downloaded"). */
    fun dismiss()

    /** Looks at the files again (after the screen comes back). */
    fun refresh()
}

/** A stand-in for previews and tests: nothing downloaded, nothing happens. */
object NoSpeechModel : SpeechModelHost {
    override val state: SpeechModelState = SpeechModelState.Missing
    override fun download() {}
    override fun cancel() {}
    override fun remove() {}
    override fun dismiss() {}
    override fun refresh() {}
}

/** What Settings, Voice typing shows about voice typing built into the keyboard. */
class BuiltInVoice(
    val speech: SpeechModelHost,
    /** Kaon may use the microphone (read again each time the screen comes back). */
    val micGranted: Boolean,
    /** Opens the setup screen, which asks Android for the microphone. */
    val onAllowMic: () -> Unit,
    /** Opens Android's page of the Kaon Voice add-on, where it can be uninstalled. */
    val onUninstallAddon: () -> Unit,
    /** The built-in engine is off on this phone after it crashed once (its sentinel, see VoiceEngineGuard). */
    val engineOff: Boolean = false,
    /** "Try again": forgets that verdict; the next dictation is a guarded first use again. */
    val onRetryEngine: () -> Unit = {},
    /** The optional, more accurate speech model's download ("More accurate voice"); none in previews and most tests. */
    val accurate: SpeechModelHost = NoSpeechModel,
    /** "Voice packs" for the user's languages (read by the screen; none in previews and most tests). */
    val packs: () -> VoicePacks = { VoicePacks.NONE },
)
