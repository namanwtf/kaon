package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.GlyphIcon
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.state.SpeechModelState

/** The steps of voice typing's setup screen; only the missing ones are shown. */
enum class VoiceSetupStep {
    /** The built-in engine is off on this phone after it crashed once: say so, with Try again. */
    ENGINE_OFF,

    /** Ask for the microphone. */
    MICROPHONE,

    /** Android will not ask again: the app's settings page is the way. */
    MICROPHONE_BLOCKED,

    /** Offer the one-time model download (and show it running, or why it stopped). */
    DOWNLOAD,

    /** All set. */
    READY,
}

/**
 * Which step the screen shows for this state. An engine that is off comes first (nothing else would help); then the
 * microphone: without it a downloaded model is of no use.
 */
fun voiceSetupStep(
    micGranted: Boolean,
    micBlocked: Boolean,
    model: SpeechModelState,
    redownload: Boolean,
    engineOff: Boolean = false,
): VoiceSetupStep = when {
    engineOff -> VoiceSetupStep.ENGINE_OFF
    !micGranted && micBlocked -> VoiceSetupStep.MICROPHONE_BLOCKED
    !micGranted -> VoiceSetupStep.MICROPHONE
    model is SpeechModelState.Ready && !redownload -> VoiceSetupStep.READY
    else -> VoiceSetupStep.DOWNLOAD
}

/**
 * A calm card over the app the user was typing in: a title, one or two sentences, and at most two buttons. The theme is the
 * user's Kaon theme (light, dark, Material You, black). On a wide screen (a foldable's inner screen, a tablet) the card keeps
 * a readable width; it scrolls on a short one (landscape on the outer screen).
 */
@Composable
fun VoiceSetupScreen(
    micGranted: Boolean,
    micBlocked: Boolean,
    model: SpeechModelState,
    redownload: Boolean,
    onAllowMic: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDismissError: () -> Unit,
    onClose: () -> Unit,
    /** The built-in engine is off after a crash on this phone ([VoiceSetupStep.ENGINE_OFF]). */
    engineOff: Boolean = false,
    /** "Try again" on that step. */
    onRetryEngine: () -> Unit = {},
    /** A trusted Kaon Voice add-on is installed and may be used until the model is downloaded. */
    addonOffered: Boolean = false,
    /** "Use the Kaon Voice app for now": remembered until the model is downloaded; the screen closes. */
    onUseAddon: () -> Unit = {},
    /**
     * A voice pack serves one of the user's languages and none is on the phone yet ("Voice packs" on): the ready step says where
     * it is (Settings, Voice typing). Nothing is downloaded from here. False: the ready step of 0.1.38.
     */
    packsOffered: Boolean = false,
) {
    val step = voiceSetupStep(micGranted, micBlocked, model, redownload, engineOff)
    // the offline edition picks the model's files first (see rememberFetch); the standard edition downloads at once
    val fetch = rememberFetch()
    val download = { fetch(onDownload) }
    val outside = remember { MutableInteractionSource() }
    // a tap beside the card is "Not now", except while a download runs (it would keep running unseen)
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = outside, indication = null) { if (!model.busy) onClose() }
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.medium).padding(10.dp),
                    ) { GlyphIcon(when (step) { VoiceSetupStep.READY -> Glyph.CHECK; VoiceSetupStep.ENGINE_OFF -> Glyph.INFO; else -> Glyph.MIC }, MaterialTheme.colorScheme.onSecondaryContainer) }
                    Text(
                        stringResource(titleOf(step)),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                when (step) {
                    VoiceSetupStep.ENGINE_OFF -> {
                        Body(stringResource(R.string.ui_voice_engine_off_body))
                        Buttons { KaonTextButton(stringResource(R.string.ui_vsetup_close), onClose); KaonButton(stringResource(R.string.ui_voice_engine_off_retry), onRetryEngine) }
                    }
                    VoiceSetupStep.MICROPHONE -> {
                        Body(stringResource(R.string.ui_vsetup_mic_body))
                        Buttons { KaonTextButton(stringResource(R.string.ui_vsetup_not_now), onClose); KaonButton(stringResource(R.string.ui_vsetup_allow), onAllowMic) }
                        if (addonOffered) UseAddon(onUseAddon)
                    }
                    VoiceSetupStep.MICROPHONE_BLOCKED -> {
                        Body(stringResource(R.string.ui_vsetup_mic_blocked_body))
                        Buttons { KaonTextButton(stringResource(R.string.ui_vsetup_not_now), onClose); KaonButton(stringResource(R.string.ui_vsetup_open_settings), onOpenAppSettings) }
                        // the add-on has its own microphone permission: someone who has it is never stuck on this step
                        if (addonOffered) UseAddon(onUseAddon)
                    }
                    VoiceSetupStep.DOWNLOAD -> {
                        DownloadStep(model, redownload, download, onCancelDownload, onDismissError, onClose)
                        if (addonOffered && !model.busy) UseAddon(onUseAddon)
                    }
                    VoiceSetupStep.READY -> {
                        Body(stringResource(R.string.ui_vsetup_ready_body))
                        if (packsOffered) Body(stringResource(R.string.ui_vsetup_ready_packs))
                        Buttons { KaonButton(stringResource(R.string.ui_vsetup_done), onClose) }
                    }
                }
            }
        }
    }
}

/** The quiet way out for someone who has the older add-on: a text button under the step's own buttons. */
@Composable
private fun UseAddon(onUseAddon: () -> Unit) {
    Buttons { KaonTextButton(stringResource(R.string.ui_vsetup_use_addon), onUseAddon) }
}

private fun titleOf(step: VoiceSetupStep): Int = when (step) {
    VoiceSetupStep.ENGINE_OFF -> R.string.ui_voice_engine_off_title
    VoiceSetupStep.MICROPHONE, VoiceSetupStep.MICROPHONE_BLOCKED -> R.string.ui_vsetup_mic_title
    VoiceSetupStep.DOWNLOAD -> R.string.ui_vsetup_model_title
    VoiceSetupStep.READY -> R.string.ui_vsetup_ready_title
}

@Composable
private fun DownloadStep(
    model: SpeechModelState,
    redownload: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDismissError: () -> Unit,
    onClose: () -> Unit,
) {
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (model) {
        is SpeechModelState.Downloading -> {
            val fraction = model.fraction
            Body(
                if (fraction == null) stringResource(R.string.ui_vsetup_downloading_unknown)
                else stringResource(R.string.ui_vsetup_downloading, (fraction * 100).toInt()),
                live,
            )
            if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Buttons { KaonTextButton(stringResource(R.string.ui_vsetup_cancel), onCancel) }
        }
        is SpeechModelState.Failed -> {
            Body(speechErrorText(model), live)
            Buttons {
                KaonTextButton(stringResource(R.string.ui_vsetup_close), { onDismissError(); onClose() })
                KaonButton(fetchLabel(R.string.ui_upd_try_again), onDownload)
            }
        }
        else -> {
            if (redownload) Body(stringResource(R.string.ui_vsetup_model_damaged))
            Body(stringResource(R.string.ui_vsetup_model_body, VoiceModels.APPROX_MEGABYTES) + whereToGet(speechFiles()))
            Buttons { KaonTextButton(stringResource(R.string.ui_vsetup_cancel), onClose); KaonButton(stringResource(R.string.ui_vsetup_download), onDownload) }
        }
    }
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

/** One plain sentence for a failed model download. */
@Composable
internal fun speechErrorText(failed: SpeechModelState.Failed): String = when (failed.error.kind) {
    io.github.namanwtf.kaon.updater.ErrorKind.CHECKSUM_MISMATCH -> stringResource(R.string.ui_vsetup_err_checksum)
    io.github.namanwtf.kaon.updater.ErrorKind.NO_CHECKSUM -> stringResource(R.string.ui_vsetup_err_unpinned)
    io.github.namanwtf.kaon.updater.ErrorKind.STORAGE ->
        if (failed.error.detail == "space") stringResource(R.string.ui_vsetup_err_space, VoiceModels.APPROX_MEGABYTES) else errorText(failed.error)
    io.github.namanwtf.kaon.updater.ErrorKind.HTTP ->
        if (failed.error.detail == "404") stringResource(R.string.ui_vsetup_err_missing) else errorText(failed.error)
    else -> errorText(failed.error)
}
