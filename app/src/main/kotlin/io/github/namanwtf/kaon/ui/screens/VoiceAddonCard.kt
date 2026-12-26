package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.state.UpdatesHost
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateOffer
import io.github.namanwtf.kaon.updater.UpdateState
import io.github.namanwtf.kaon.updater.UpdateTarget

/**
 * The card(s) at the top of Settings, Voice typing: where the Kaon Voice add-on is, and how to get or update it. [install] is
 * the add-on's download and install (a fake in tests). Nothing here asks the network by itself: the buttons do, on a tap.
 *
 * Not installed: one card, which is the "Download add-on" button, then the steps of the download in place, then (on failure) the
 * reason. Installed: the add-on's own state as before, and under it a card for the update ("Check for add-on update", "Up to
 * date", "Update add-on", and the same steps). Signed with another key: the reason and what to do, no download.
 */
@Composable
internal fun VoiceAddonCards(
    state: VoiceAddonState,
    available: Boolean,
    canOpenSetup: Boolean,
    canOpenPage: Boolean,
    install: UpdatesHost,
    onOpenSetup: () -> Unit,
    onOpenPage: () -> Unit,
) {
    val flow = install.state
    val ready = state == VoiceAddonState.READY
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer

    if (!available) {
        AddonCard(stringResource(R.string.ui_voice_unavailable), Glyph.INFO, calm, live) {}
        return
    }
    // the offline edition downloads nothing: the add-on comes from its APK on the release page, or not at all
    val offline = Edition.OFFLINE
    if (state == VoiceAddonState.NOT_INSTALLED && offline) {
        AddonCard(stringResource(OfflineWords.addon), Glyph.MIC, primary, live) {
            if (canOpenPage) KaonTextButton(stringResource(R.string.ui_voice_download_page), onOpenPage)
        }
        return
    }
    if (state == VoiceAddonState.NOT_INSTALLED) {
        if (inFlight(flow)) {
            FlowCard(flow, install, installed = false, live = live, canOpenPage = canOpenPage, onOpenPage = onOpenPage)
        } else {
            AddonCard(stringResource(R.string.ui_voice_not_installed), Glyph.MIC, primary, live) {
                KaonButton(stringResource(R.string.ui_voice_download, UpdateTarget.VOICE.approxMegabytes), install::download)
                if (canOpenPage) KaonTextButton(stringResource(R.string.ui_voice_download_page), onOpenPage)
            }
        }
        return
    }
    // an add-on is on the phone
    when (state) {
        VoiceAddonState.UNTRUSTED -> AddonCard(stringResource(R.string.ui_voice_untrusted), Glyph.INFO, primary, live) {
            if (canOpenPage) KaonTextButton(stringResource(R.string.ui_voice_download_page), onOpenPage)
        }
        VoiceAddonState.NEEDS_SETUP -> AddonCard(stringResource(R.string.ui_voice_needs_setup), Glyph.MIC, primary, live) {
            if (canOpenSetup) KaonButton(stringResource(R.string.ui_voice_open_setup), onOpenSetup)
        }
        else -> AddonCard(stringResource(R.string.ui_voice_ready), Glyph.CHECK, if (ready) good else primary, live) {}
    }
    if (state == VoiceAddonState.UNTRUSTED || offline) return
    when {
        inFlight(flow) -> FlowCard(flow, install, installed = true, live = live, canOpenPage = canOpenPage, onOpenPage = onOpenPage)
        flow is UpdateState.UpToDate ->
            AddonCard(stringResource(R.string.ui_voice_up_to_date, flow.latest), Glyph.CHECK, good, live) {
                KaonTonalButton(stringResource(R.string.ui_upd_check_again), install::check)
            }
        flow is UpdateState.Available ->
            AddonCard(availableText(flow.offer), Glyph.UPDATE, primary, live) {
                KaonButton(stringResource(R.string.ui_voice_update), install::download)
                KaonTonalButton(stringResource(R.string.ui_upd_check_again), install::check)
            }
        else -> AddonCard(stringResource(R.string.ui_voice_update_hint), Glyph.UPDATE, calm, live) {
            KaonTonalButton(stringResource(R.string.ui_voice_check_update), install::check)
        }
    }
}

private fun inFlight(s: UpdateState): Boolean =
    s is UpdateState.Checking || s is UpdateState.Downloading || s is UpdateState.Verifying || s is UpdateState.Ready ||
        s is UpdateState.NeedsInstallPermission || s is UpdateState.Installing || s is UpdateState.WaitingForConfirmation ||
        s is UpdateState.Failed

/** The steps of one download-and-install attempt: asking, downloading with progress, verifying, the installer, or the reason it stopped. */
@Composable
private fun FlowCard(flow: UpdateState, host: UpdatesHost, installed: Boolean, live: Modifier, canOpenPage: Boolean, onOpenPage: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val primary = colors.primaryContainer to colors.onPrimaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    when (flow) {
        UpdateState.Checking -> AddonCard(stringResource(R.string.ui_upd_checking), Glyph.UPDATE, primary, live) {
            KaonTonalButton(stringResource(R.string.ui_upd_cancel), host::cancel)
        }
        is UpdateState.Downloading -> {
            val fraction = if (flow.total > 0) (flow.done.toFloat() / flow.total).coerceIn(0f, 1f) else null
            val text = if (fraction == null) stringResource(R.string.ui_voice_downloading_unknown)
            else stringResource(R.string.ui_voice_downloading, (fraction * 100).toInt())
            AddonCard(text, Glyph.UPDATE, primary, live, below = {
                if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }) { KaonTonalButton(stringResource(R.string.ui_upd_cancel), host::cancel) }
        }
        is UpdateState.Verifying -> AddonCard(stringResource(R.string.ui_voice_verifying), Glyph.UPDATE, primary, live, below = {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }) { KaonTonalButton(stringResource(R.string.ui_upd_cancel), host::cancel) }
        is UpdateState.Ready -> AddonCard(stringResource(R.string.ui_voice_ready_to_install), Glyph.CHECK, good, live) {
            KaonButton(stringResource(R.string.ui_upd_install), host::install)
            KaonTonalButton(stringResource(R.string.ui_upd_discard), host::dismiss)
        }
        is UpdateState.NeedsInstallPermission -> AddonCard(stringResource(R.string.ui_voice_needs_permission), Glyph.INFO, primary, live) {
            KaonButton(stringResource(R.string.ui_upd_install), host::install)
            KaonTonalButton(stringResource(R.string.ui_upd_discard), host::dismiss)
        }
        is UpdateState.Installing -> AddonCard(stringResource(R.string.ui_voice_installing), Glyph.UPDATE, primary, live) {
            KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
        }
        is UpdateState.WaitingForConfirmation -> AddonCard(stringResource(R.string.ui_upd_waiting), Glyph.UPDATE, primary, live) {
            KaonButton(stringResource(R.string.ui_upd_show_installer), host::reopenConfirmation)
            KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
        }
        is UpdateState.Failed -> AddonCard(addonErrorText(flow.error), Glyph.INFO, bad, live) {
            // a failed download retries the download; a failed question (no offer yet) asks again: the whole download for an
            // add-on that is not installed, only the check for one that is
            val again = if (flow.offer != null || !installed) host::download else host::check
            val kind = flow.error.kind
            // trying again cannot help an old key (uninstall first), a test build, or a release that has no add-on: the page can
            val retry = kind != ErrorKind.ADDON_SIGNER_DIFFERS && kind != ErrorKind.TEST_BUILD && kind != ErrorKind.NO_ADDON
            if (retry) KaonButton(stringResource(R.string.ui_upd_try_again), again)
            else if (canOpenPage && kind != ErrorKind.ADDON_SIGNER_DIFFERS) KaonTextButton(stringResource(R.string.ui_voice_download_page), onOpenPage)
            KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
        }
        else -> Unit
    }
}

@Composable
private fun availableText(offer: UpdateOffer): String {
    val version = offer.version.toString()
    val size = offer.apk.size
    return if (size > 0) stringResource(R.string.ui_voice_update_available_size, version, "%.0f".format(size / 1_048_576.0))
    else stringResource(R.string.ui_voice_update_available, version)
}

/** The add-on's own wording where the keyboard's would say "update" or "this app"; everything else is shared with the Updates screen. */
@Composable
internal fun addonErrorText(error: UpdateError): String = when (error.kind) {
    ErrorKind.NO_MATCHING_APK -> stringResource(R.string.ui_voice_err_no_apk)
    ErrorKind.NOT_NEWER -> stringResource(R.string.ui_voice_err_not_newer)
    ErrorKind.SIGNER_MISMATCH -> stringResource(R.string.ui_voice_err_signer)
    ErrorKind.TEST_BUILD -> stringResource(R.string.ui_voice_err_test_build)
    ErrorKind.NO_STABLE_RELEASE -> stringResource(R.string.ui_upd_err_no_release)
    ErrorKind.INSTALL_FAILED ->
        if (error.detail.isNullOrBlank()) stringResource(R.string.ui_voice_err_install) else stringResource(R.string.ui_voice_err_install_detail, error.detail!!)
    else -> errorText(error)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddonCard(
    text: String,
    glyph: Glyph,
    colors: Pair<Color, Color>,
    modifier: Modifier,
    below: (@Composable () -> Unit)? = null,
    actions: @Composable () -> Unit,
) {
    Callout(
        text = text,
        glyph = glyph,
        container = colors.first,
        content = colors.second,
        modifier = modifier,
        action = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (below != null) below()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
            }
        },
    )
}
