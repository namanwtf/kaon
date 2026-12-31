package io.github.namanwtf.kaon.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.dictation.DictationProblem
import io.github.namanwtf.kaon.dictation.VoiceEngineGuard
import io.github.namanwtf.kaon.dictation.VoiceSetupLauncher
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.screens.VoiceSetupScreen
import io.github.namanwtf.kaon.ui.state.KaonUiHooks
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.updates.SpeechModelController

/**
 * The small screen the keyboard opens on the first tap of the microphone when voice typing is not set up yet (also after
 * the Kaon Voice add-on failed, and when the built-in engine is off after a crash, with Try again): first the microphone
 * permission (one sentence why, Allow or Not now; when Android will not ask again, the app's settings page), then the
 * one-time speech model download (what, how big, from where, Wi-Fi recommended; Download or Cancel, with progress), then
 * "ready". With "Voice packs" on, the download step offers the voice packs of the user's languages (a pack alone is enough for
 * its languages): in place of the speech model when every language has one, next to it when only some have. It shows only the
 * steps that are missing, and closes itself at the end; the user goes back to typing. Someone who
 * has the older Kaon Voice add-on is also offered "Use the Kaon Voice app for now", remembered until the model is downloaded.
 *
 * Nothing is asked at install or when the keyboard starts: only from here, after the user tapped the mic. Not exported: only
 * Kaon itself can open it. It holds no state of its own that matters across a fold (the download is the process's
 * [SpeechModelController]; the permission is Android's), so being recreated on a fold or unfold just redraws it.
 */
class VoiceSetupActivity : ComponentActivity() {

    /** Kaon's texts in the user's language while a translation is on the phone (langpacks/UiPacks); else Android's own. */
    private var uiResources: android.content.res.Resources? = null

    override fun getResources(): android.content.res.Resources {
        val base = super.getResources()
        return io.github.namanwtf.kaon.langpacks.UiPacks.resources(this, base, uiResources).also { if (it !== base) uiResources = it }
    }

    private val prefs by lazy { KaonPrefs.from(this) }

    /**
     * "Voice packs" on: the packs for the user's languages (read once, it is small), offered by the download step in place of
     * the speech model or next to it. Null when the switch is off or no pack serves a language here: the step of 0.1.38.
     */
    private val packs by lazy {
        if (!prefs.voicePacks) null
        else runCatching { io.github.namanwtf.kaon.updates.SpeechPackController.offers(this, prefs.enabledLayouts) }.getOrNull()
            ?.takeIf { it.offers.isNotEmpty() }
    }
    private val speech by lazy { SpeechModelController.get(this) }

    private var micGranted by mutableStateOf(false)

    /** The built-in engine is off after a crash here (read on create and resume; Try again clears it). */
    private var engineOff by mutableStateOf(false)

    /** A trusted Kaon Voice add-on is installed (a package lookup, on create and resume). */
    private var addonInstalled by mutableStateOf(false)

    /** Android answered "no" and will not show its dialog again: only the app's settings page can allow it now. */
    private var micBlocked by mutableStateOf(false)

    /** Final "no" or a dismissed dialog (see [MicPermissionAsk]); the verdict is remembered between visits. */
    private val micAsk by lazy { MicPermissionAsk(MicPermissionAsk.PrefsStore.of(this), SystemClock::uptimeMillis) }

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        micBlocked = micAsk.onResult(granted, rationale())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        micGranted = hasMic()
        micBlocked = (savedInstanceState?.getBoolean(KEY_BLOCKED) ?: false) || micAsk.blocked(micGranted, rationale())
        val reason = intent?.getStringExtra(VoiceSetupLauncher.EXTRA_REASON)
        // the add-on is offered for now, unless it is the add-on that just failed (its failures lead here)
        val addonFailed = reason in ADDON_FAILURES
        readState()
        setContent {
            val spec = UiThemeSpec.resolve(prefs.themeMode, isSystemInDarkTheme(), prefs.dynamicColor, prefs.amoledBlack, Build.VERSION.SDK_INT)
            // "download again" for a model that did not load: remembered across a fold, forgotten once the download started
            var redownload by rememberSaveable { mutableStateOf(reason == DictationProblem.MODEL_DAMAGED.name) }
            KaonTheme(spec) {
                VoiceSetupScreen(
                    micGranted = micGranted,
                    micBlocked = micBlocked,
                    model = speech.state,
                    redownload = redownload,
                    onAllowMic = ::requestMic,
                    onOpenAppSettings = ::openAppSettings,
                    onDownload = {
                        if (redownload) {
                            redownload = false
                            speech.remove()
                        }
                        speech.download()
                    },
                    onCancelDownload = speech::cancel,
                    onDismissError = speech::dismiss,
                    onClose = ::finish,
                    engineOff = engineOff,
                    onRetryEngine = {
                        VoiceEngineGuard.reset(this)
                        engineOff = false
                    },
                    addonOffered = addonInstalled && !addonFailed,
                    // the ready step's hint to add a pack in Settings: only when the speech model was set up and no pack is here yet
                    packsOffered = packs?.offers?.none { it.host.state is io.github.namanwtf.kaon.ui.state.SpeechModelState.Ready } == true,
                    packs = packs,
                    detectLanguage = prefs.voiceAutoLanguage,
                    onUseAddon = {
                        prefs.voiceUseAddon = true
                        finish()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // back from the app's settings page, or the permission was changed meanwhile
        micGranted = hasMic()
        // granted meanwhile, or Android would ask again (the permission was reset): back to the plain step; a final "no"
        // remembered from an earlier visit opens on the settings-page step
        val r = rationale()
        val remembered = micAsk.blocked(micGranted, r) // also forgets a verdict that no longer holds
        micBlocked = !micGranted && !r && (micBlocked || remembered)
        readState()
        speech.refresh()
        packs?.offers?.forEach { it.host.refresh() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_BLOCKED, micBlocked)
    }

    private fun readState() {
        engineOff = VoiceEngineGuard.isOff(this)
        addonInstalled = KaonUiHooks.voiceAddon(this).state().let { it == VoiceAddonState.READY || it == VoiceAddonState.NEEDS_SETUP }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) micAsk.onFocusLost()
    }

    private fun requestMic() {
        micAsk.onRequest(rationale())
        askMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun rationale(): Boolean = shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)

    private fun hasMic(): Boolean = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        runCatching { startActivity(intent) }
    }

    private companion object {
        const val KEY_BLOCKED = "mic_blocked"
        val ADDON_FAILURES = setOf(
            DictationProblem.ADDON_FAILED.name,
            DictationProblem.ADDON_MIC_SILENCED.name,
            DictationProblem.ADDON_NO_ANSWER.name,
        )
    }
}
