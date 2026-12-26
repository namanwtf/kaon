package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.state.BuiltInVoice
import io.github.namanwtf.kaon.ui.state.SpeechModelState

/**
 * Settings, Voice typing: the speech model (not on the phone with "Download speech model", downloading with progress and
 * Cancel, on the phone with "Remove speech model", or why the last download stopped) and, when Kaon may not use the
 * microphone yet, a card that asks for it. Nothing here goes online by itself: only the Download button does.
 */
@Composable
internal fun SpeechModelCards(builtIn: BuiltInVoice) {
    val host = builtIn.speech
    val state = host.state
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    // the offline edition: Android's file picker first, then the same "download" from the files picked (see rememberFetch)
    val fetch = rememberFetch()
    val get = { fetch(host::download) }

    SectionTitle(stringResource(R.string.ui_voice_section_model))
    if (builtIn.engineOff) {
        AddonCard(
            stringResource(R.string.ui_voice_engine_off_title) + "\n" + stringResource(R.string.ui_voice_engine_off_body),
            Glyph.INFO,
            bad,
            live,
        ) { KaonButton(stringResource(R.string.ui_voice_engine_off_retry), builtIn.onRetryEngine) }
    }
    when (state) {
        SpeechModelState.Missing ->
            AddonCard(stringResource(R.string.ui_voice_model_missing, VoiceModels.APPROX_MEGABYTES) + whereToGet(speechFiles()), Glyph.MIC, primary, live) {
                KaonButton(stringResource(R.string.ui_voice_model_download), get)
            }
        is SpeechModelState.Downloading -> {
            val fraction = state.fraction
            val text = if (fraction == null) stringResource(R.string.ui_vsetup_downloading_unknown)
            else stringResource(R.string.ui_vsetup_downloading, (fraction * 100).toInt())
            AddonCard(text, Glyph.UPDATE, primary, live, below = {
                if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }) { KaonTonalButton(stringResource(R.string.ui_vsetup_cancel), host::cancel) }
        }
        is SpeechModelState.Ready ->
            AddonCard(stringResource(R.string.ui_voice_model_ready, "%.0f".format(state.bytes / 1_048_576.0)), Glyph.CHECK, good, live) {
                KaonTonalButton(stringResource(R.string.ui_voice_model_remove), { confirmRemove = true })
            }
        is SpeechModelState.Failed ->
            AddonCard(speechErrorText(state), Glyph.INFO, bad, live) {
                KaonButton(fetchLabel(R.string.ui_upd_try_again), get)
                KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
            }
    }
    if (!builtIn.micGranted) {
        AddonCard(stringResource(R.string.ui_voice_mic_needed), Glyph.MIC, calm, Modifier) {
            KaonTonalButton(stringResource(R.string.ui_voice_mic_allow), builtIn.onAllowMic)
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.ui_voice_model_remove)) },
            text = { Text(stringResource(R.string.ui_voice_model_remove_confirm, VoiceModels.APPROX_MEGABYTES)) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_voice_model_remove_yes), {
                    confirmRemove = false
                    host.remove()
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_vsetup_cancel), { confirmRemove = false }) },
        )
    }
}

/** Voice typing's two model files as the offline edition names them: assets of the release voice-models-1. */
internal fun speechFiles(): List<io.github.namanwtf.kaon.ui.state.ReleaseFile> =
    listOf(io.github.namanwtf.kaon.updater.VoiceModelSource.SPEECH, io.github.namanwtf.kaon.updater.VoiceModelSource.VAD)
        .map { io.github.namanwtf.kaon.ui.state.ReleaseFile(it, io.github.namanwtf.kaon.updater.VoiceModelSource.TAG) }
