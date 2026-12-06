package io.github.namanwtf.kaon.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import io.github.namanwtf.kaon.dictation.VoiceSetupLauncher
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.screens.VoiceSetupScreen
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.updates.SpeechModelController

/**
 * The small screen the keyboard opens on the first tap of the microphone when voice typing is not set up yet: first the
 * microphone permission (one sentence why, Allow or Not now; when Android will not ask again, the app's settings page), then
 * the one-time speech model download (what, how big, from where, Wi-Fi recommended; Download or Cancel, with progress), then
 * "ready". It shows only the steps that are missing, and closes itself at the end; the user goes back to typing.
 *
 * Nothing is asked at install or when the keyboard starts: only from here, after the user tapped the mic. Not exported: only
 * Kaon itself can open it. It holds no state of its own that matters across a fold (the download is the process's
 * [SpeechModelController]; the permission is Android's), so being recreated on a fold or unfold just redraws it.
 */
class VoiceSetupActivity : ComponentActivity() {

    private val prefs by lazy { KaonPrefs.from(this) }
    private val speech by lazy { SpeechModelController.get(this) }

    private var micGranted by mutableStateOf(false)

    /** Android answered "no" and will not show its dialog again: only the app's settings page can allow it now. */
    private var micBlocked by mutableStateOf(false)

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        micBlocked = !granted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        micGranted = hasMic()
        micBlocked = savedInstanceState?.getBoolean(KEY_BLOCKED) ?: false
        val reason = intent?.getStringExtra(VoiceSetupLauncher.EXTRA_REASON)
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
                    onAllowMic = { askMic.launch(Manifest.permission.RECORD_AUDIO) },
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
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // back from the app's settings page, or the permission was changed meanwhile
        micGranted = hasMic()
        if (micGranted) micBlocked = false
        speech.refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_BLOCKED, micBlocked)
    }

    private fun hasMic(): Boolean = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        runCatching { startActivity(intent) }
    }

    private companion object {
        const val KEY_BLOCKED = "mic_blocked"
    }
}
