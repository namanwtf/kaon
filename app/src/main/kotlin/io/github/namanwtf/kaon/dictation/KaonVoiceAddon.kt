package io.github.namanwtf.kaon.dictation

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import io.github.namanwtf.kaon.ui.state.VoiceAddon
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.state.VoiceAddonStatus
import io.github.namanwtf.kaon.voiceclient.AddonStatus
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import io.github.namanwtf.kaon.voiceclient.VoiceProtocol

/** What the add-on probe can say; the real one wraps [VoiceClient], tests use a fake. */
interface AddonProbe {
    fun availability(): VoiceClient.Availability

    /** The add-on package this keyboard may talk to, or null. */
    fun resolvePackage(): String?

    /** Asks the add-on for its model and microphone state (binds it for a moment); null if that is not possible. */
    fun query(onResult: (AddonStatus?) -> Unit)

    fun release()
}

class VoiceClientProbe(private val client: VoiceClient) : AddonProbe {
    override fun availability() = client.availability()
    override fun resolvePackage() = client.resolvePackage()
    override fun query(onResult: (AddonStatus?) -> Unit) = client.queryStatus(onResult)
    override fun release() = client.release()
}

/**
 * [VoiceAddonStatus] for the settings: is the Kaon Voice add-on installed, signed with the same key as this keyboard, and
 * does it have its microphone permission and a speech model.
 *
 * [state] is a package lookup only (the add-on's presence and signature), plus the answer of the last [refresh]. The
 * add-on's own readiness cannot be read without asking it: [refresh] binds it for a moment (the settings call it when
 * they come to the front, never in a loop). Until the first answer arrives an installed, trusted add-on counts as ready:
 * if it is not, the settings update within a moment of the answer, and the keyboard itself tells the user when a
 * dictation fails for that reason.
 */
class KaonVoiceAddonStatus(private val probe: AddonProbe) : VoiceAddonStatus {
    constructor(context: Context) : this(VoiceClientProbe(VoiceClient(context)))

    @Volatile
    private var lastStatus: AddonStatus? = null

    override fun state(): VoiceAddonState = when (probe.availability()) {
        VoiceClient.Availability.NOT_INSTALLED -> VoiceAddonState.NOT_INSTALLED
        VoiceClient.Availability.SIGNATURE_MISMATCH -> VoiceAddonState.UNTRUSTED
        VoiceClient.Availability.AVAILABLE -> lastStatus.let { if (it == null || (it.modelReady && it.micGranted)) VoiceAddonState.READY else VoiceAddonState.NEEDS_SETUP }
    }

    override fun refresh(onChanged: () -> Unit) {
        if (probe.availability() != VoiceClient.Availability.AVAILABLE) {
            lastStatus = null
            return
        }
        probe.query { status ->
            // a failed query (the add-on could not be bound) keeps what was known
            if (status != null && status != lastStatus) {
                lastStatus = status
                onChanged()
            }
        }
    }

    override fun onboardingIntent(): Intent? {
        val pkg = probe.resolvePackage() ?: return null
        return VoiceClient.onboardingIntent(pkg)
    }

    /** The releases page: the keyboard only opens this link in the user's browser, it makes no network request itself. */
    override fun installUrl(): String = VoiceAddon.RELEASES_URL

    override fun release() = probe.release()

    /** The add-on's page in Android's settings (Uninstall is there): no permission is needed to open it, unlike an uninstall request. */
    override fun appInfoIntent(): Intent? {
        if (probe.availability() == VoiceClient.Availability.NOT_INSTALLED) return null
        val pkg = probe.resolvePackage() ?: VoiceProtocol.ADDON_PACKAGE
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
    }
}
