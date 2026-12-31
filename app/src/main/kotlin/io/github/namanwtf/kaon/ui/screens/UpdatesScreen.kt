package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.TranslateBar
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.DownloadItem
import io.github.namanwtf.kaon.ui.state.DownloadsHost
import io.github.namanwtf.kaon.ui.state.NoDownloads
import io.github.namanwtf.kaon.ui.state.UpdatesHost
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateOffer
import io.github.namanwtf.kaon.updater.UpdateState

/**
 * Settings, Updates: the only screen that can make the app go online, and only on a tap. [host] is the updater (a fake in
 * tests); [versionName] is the installed version; [onOpenUrl] opens a web page in the browser (the release page).
 */
@Composable
fun UpdatesScreen(
    host: UpdatesHost,
    versionName: String,
    onOpenUrl: (String) -> Unit,
    onBack: () -> Unit,
    /** Takes the user to Settings, Voice typing, where the add-on is installed and updated; when null the release page is offered instead. */
    onOpenVoice: (() -> Unit)? = null,
    /** What Kaon downloaded on a tap and keeps (language packs, translation, speech model): the list at the end, with Delete. */
    downloads: DownloadsHost = NoDownloads,
) {
    if (Edition.OFFLINE) {
        OfflineUpdatesScreen(versionName, onBack, downloads)
        return
    }
    val state = host.state
    SettingsScaffold(stringResource(R.string.ui_upd_title), onBack) {
        BodyNote(stringResource(R.string.ui_upd_intro))
        if (!host.canSelfUpdate) BodyNote(stringResource(R.string.ui_upd_test_build))
        StatusCard(state, host, versionName)

        val offer = offerOf(state)
        if (offer != null && offer.release.notes.isNotBlank()) {
            SectionTitle(stringResource(R.string.ui_upd_notes_title))
            SettingsGroup {
                Text(
                    offer.release.notes,
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        val voice = offer?.newerVoiceAddon
        if (voice != null) {
            Callout(
                text = stringResource(if (onOpenVoice != null) R.string.ui_upd_voice_inapp else R.string.ui_upd_voice, voice.toString()),
                glyph = Glyph.INFO,
                container = MaterialTheme.colorScheme.surfaceContainer,
                content = MaterialTheme.colorScheme.onSurface,
                action = {
                    // the release page stays, as before; Voice typing is an addition
                    if (onOpenVoice != null) KaonButton(stringResource(R.string.ui_upd_open_voice), onOpenVoice)
                    KaonTonalButton(stringResource(R.string.ui_upd_open_release), { onOpenUrl(offer.release.pageUrl) })
                },
            )
        }

        SectionTitle(stringResource(R.string.ui_upd_section_options))
        SettingsGroup {
            SwitchRow(
                title = stringResource(R.string.ui_upd_auto),
                checked = host.checkOnOpen,
                onCheckedChange = { host.checkOnOpen = it },
                summary = stringResource(R.string.ui_upd_auto_summary),
            )
        }
        SectionTitle(stringResource(R.string.ui_upd_section_sent))
        BodyNote(stringResource(R.string.ui_upd_sent_body))

        DownloadsSection(downloads)
    }
}

/**
 * Settings, Updates in the offline edition (docs/UPDATES.md, "The offline edition"): it has no internet permission, so there is
 * no check, no switch and nothing sent; the screen says where new versions are and lists what was imported, with Delete.
 */
@Composable
private fun OfflineUpdatesScreen(versionName: String, onBack: () -> Unit, downloads: DownloadsHost) {
    SettingsScaffold(stringResource(R.string.ui_upd_title), onBack) {
        Callout(
            text = stringResource(OfflineWords.updates, versionName),
            glyph = Glyph.INFO,
            container = MaterialTheme.colorScheme.surfaceContainer,
            content = MaterialTheme.colorScheme.onSurface,
        )
        SectionTitle(stringResource(R.string.ui_upd_section_sent))
        BodyNote(stringResource(OfflineWords.sentBody))
        DownloadsSection(downloads)
    }
}

/**
 * "What's downloaded" (docs/UPDATES.md): each thing Kaon downloaded on a tap, the room it takes, where it came from, and Delete
 * (after a confirmation). Reading the list never goes online.
 */
@Composable
internal fun DownloadsSection(host: DownloadsHost) {
    DisposableEffect(host) {
        host.refresh()
        onDispose {}
    }
    var confirm by remember { mutableStateOf<DownloadItem?>(null) }
    val title = stringResource(R.string.ui_downloads_title)
    SectionTitle(title, Modifier.settingAnchor(title))
    BodyNote(stringResource(R.string.ui_downloads_intro))
    val items = host.items
    SettingsGroup {
        if (items.isEmpty()) {
            Text(
                stringResource(R.string.ui_downloads_none),
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items.forEachIndexed { index, item ->
            if (index > 0) RowDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        stringResource(R.string.ui_downloads_item, downloadName(item), mbText(item.bytes)),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(downloadSource(item), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                KaonTextButton(stringResource(R.string.ui_translate_delete), { confirm = item })
            }
        }
    }
    confirm?.let { item ->
        // the last translation language takes the engine with it (TranslationModelsController.remove): said here too
        val engineToo = (item as? DownloadItem.Translation)?.engineGoesToo ?: 0L
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.ui_downloads_delete_title, downloadName(item))) },
            text = {
                Text(
                    if (engineToo > 0) stringResource(R.string.ui_translate_delete_body_last, mbText(item.bytes), mbText(engineToo))
                    else stringResource(R.string.ui_downloads_delete_body, mbText(item.bytes)),
                )
            },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_translate_delete_yes), {
                    confirm = null
                    host.remove(item)
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_translate_cancel), { confirm = null }) },
        )
    }
}

@Composable
private fun downloadName(item: DownloadItem): String = when (item) {
    is DownloadItem.Pack -> stringResource(R.string.ui_downloads_pack, packName(item.id), packParts(item.kinds))
    is DownloadItem.Translation -> stringResource(
        if (item.needsEngine) R.string.ui_downloads_translation_waiting else R.string.ui_downloads_translation, TranslateBar.nameOf(item.code), item.files,
    )
    is DownloadItem.Engine -> stringResource(R.string.ui_downloads_engine, item.abi)
    is DownloadItem.Speech -> stringResource(R.string.ui_downloads_speech)
    is DownloadItem.VoicePack -> stringResource(R.string.ui_downloads_voice_pack, voiceLanguageNames(item.languages))
    is DownloadItem.Writing -> stringResource(R.string.ui_downloads_writing)
    is DownloadItem.Stickers -> stringResource(R.string.ui_stickers_pack)
    is DownloadItem.Prediction -> stringResource(if (item.emoji) R.string.ui_downloads_emoji else R.string.ui_downloads_prediction, packName(item.id))
    is DownloadItem.Translated -> stringResource(R.string.ui_downloads_ui, io.github.namanwtf.kaon.langpacks.UiPacks.nameOf(item.tag))
}

@Composable
private fun downloadSource(item: DownloadItem): String = stringResource(
    when (item) {
        is DownloadItem.Pack -> R.string.ui_downloads_from_packs
        is DownloadItem.Translation -> R.string.ui_downloads_from_models
        is DownloadItem.Engine -> R.string.ui_downloads_from_engine
        is DownloadItem.Speech -> R.string.ui_downloads_from_speech
        is DownloadItem.VoicePack -> R.string.ui_downloads_from_voice_pack
        is DownloadItem.Writing -> R.string.ui_downloads_from_writing
        is DownloadItem.Stickers -> R.string.ui_downloads_from_stickers
        is DownloadItem.Prediction -> if (item.emoji) R.string.ui_downloads_from_emoji else R.string.ui_downloads_from_prediction
        is DownloadItem.Translated -> R.string.ui_downloads_from_ui
    },
    item.release,
)

private fun offerOf(state: UpdateState): UpdateOffer? = when (state) {
    is UpdateState.Available -> state.offer
    is UpdateState.Downloading -> state.offer
    is UpdateState.Verifying -> state.offer
    is UpdateState.Ready -> state.offer
    is UpdateState.NeedsInstallPermission -> state.offer
    is UpdateState.Installing -> state.offer
    is UpdateState.WaitingForConfirmation -> state.offer
    is UpdateState.Failed -> state.offer
    else -> null
}

@Composable
private fun StatusCard(state: UpdateState, host: UpdatesHost, versionName: String) {
    val primary = MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    val calm = MaterialTheme.colorScheme.surfaceContainer to MaterialTheme.colorScheme.onSurface
    val good = MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    val bad = MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }

    when (state) {
        UpdateState.Idle -> Card(
            stringResource(R.string.ui_upd_installed, versionName), Glyph.UPDATE, calm, live,
        ) { KaonButton(stringResource(R.string.ui_upd_check), host::check) }

        UpdateState.Checking -> Card(stringResource(R.string.ui_upd_checking), Glyph.UPDATE, calm, live) {
            KaonTonalButton(stringResource(R.string.ui_upd_cancel), host::cancel)
        }

        is UpdateState.UpToDate -> Card(
            stringResource(R.string.ui_upd_up_to_date, state.latest, versionName), Glyph.CHECK, good, live,
        ) { KaonTonalButton(stringResource(R.string.ui_upd_check_again), host::check) }

        is UpdateState.Available -> Card(availableText(state.offer, versionName), Glyph.UPDATE, primary, live) {
            if (host.canSelfUpdate) KaonButton(stringResource(R.string.ui_upd_download), host::download)
            KaonTonalButton(stringResource(R.string.ui_upd_check_again), host::check)
        }

        is UpdateState.Downloading -> {
            val fraction = if (state.total > 0) (state.done.toFloat() / state.total).coerceIn(0f, 1f) else null
            val text = when {
                fraction == null -> stringResource(R.string.ui_upd_downloading_unknown)
                state.done >= state.total -> stringResource(R.string.ui_upd_checking_download)
                else -> stringResource(R.string.ui_upd_downloading, (fraction * 100).toInt())
            }
            Card(text, Glyph.UPDATE, primary, live, below = {
                if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }) { KaonTonalButton(stringResource(R.string.ui_upd_cancel), host::cancel) }
        }

        is UpdateState.Verifying -> Card(stringResource(R.string.ui_upd_checking_download), Glyph.UPDATE, primary, live, below = {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }) { KaonTonalButton(stringResource(R.string.ui_upd_cancel), host::cancel) }

        is UpdateState.Ready -> Card(stringResource(R.string.ui_upd_ready), Glyph.CHECK, good, live) {
            KaonButton(stringResource(R.string.ui_upd_install), host::install)
            KaonTonalButton(stringResource(R.string.ui_upd_discard), host::dismiss)
        }

        is UpdateState.NeedsInstallPermission -> Card(stringResource(R.string.ui_upd_needs_permission), Glyph.INFO, primary, live) {
            KaonButton(stringResource(R.string.ui_upd_install), host::install)
            KaonTonalButton(stringResource(R.string.ui_upd_discard), host::dismiss)
        }

        is UpdateState.Installing -> Card(stringResource(R.string.ui_upd_installing), Glyph.UPDATE, primary, live) {
            KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
        }

        is UpdateState.WaitingForConfirmation -> Card(stringResource(R.string.ui_upd_waiting), Glyph.UPDATE, primary, live) {
            KaonButton(stringResource(R.string.ui_upd_show_installer), host::reopenConfirmation)
            KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
        }

        is UpdateState.Failed -> Card(errorText(state.error), Glyph.INFO, bad, live) {
            KaonButton(stringResource(R.string.ui_upd_try_again), if (state.offer != null && host.canSelfUpdate) host::download else host::check)
            KaonTonalButton(stringResource(R.string.ui_upd_cancel), host::dismiss)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Card(
    text: String,
    glyph: Glyph,
    colors: Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color>,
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

@Composable
private fun availableText(offer: UpdateOffer, installed: String): String {
    val version = offer.release.version.toString()
    val size = offer.apk.size
    return if (size > 0) stringResource(R.string.ui_upd_available_size, version, installed, "%.0f".format(size / 1_048_576.0))
    else stringResource(R.string.ui_upd_available, version, installed)
}

@Composable
internal fun errorText(error: UpdateError): String = when (error.kind) {
    ErrorKind.NETWORK -> stringResource(R.string.ui_upd_err_network)
    ErrorKind.HTTP -> stringResource(R.string.ui_upd_err_http, error.detail ?: "?")
    ErrorKind.RATE_LIMITED -> stringResource(R.string.ui_upd_err_rate)
    ErrorKind.BAD_RESPONSE -> stringResource(R.string.ui_upd_err_bad_response)
    ErrorKind.TOO_LARGE -> stringResource(R.string.ui_upd_err_too_large)
    ErrorKind.REDIRECT_REFUSED -> stringResource(R.string.ui_upd_err_redirect)
    ErrorKind.NO_STABLE_RELEASE -> stringResource(R.string.ui_upd_err_no_release)
    ErrorKind.NO_MATCHING_APK -> stringResource(R.string.ui_upd_err_no_apk)
    ErrorKind.NO_CHECKSUM -> stringResource(R.string.ui_upd_err_no_checksum)
    ErrorKind.CHECKSUM_MISMATCH -> stringResource(R.string.ui_upd_err_checksum)
    ErrorKind.UNREADABLE_APK -> stringResource(R.string.ui_upd_err_unreadable)
    ErrorKind.WRONG_PACKAGE -> stringResource(R.string.ui_upd_err_package, error.detail ?: "?")
    ErrorKind.NOT_NEWER -> stringResource(R.string.ui_upd_err_not_newer)
    ErrorKind.SIGNER_MISMATCH -> stringResource(R.string.ui_upd_err_signer)
    ErrorKind.STORAGE -> stringResource(R.string.ui_upd_err_storage)
    ErrorKind.CANCELLED -> stringResource(R.string.ui_upd_err_cancelled)
    ErrorKind.TEST_BUILD -> stringResource(R.string.ui_upd_err_test_build)
    ErrorKind.NO_ADDON -> stringResource(R.string.ui_voice_err_no_addon)
    ErrorKind.ADDON_SIGNER_DIFFERS -> stringResource(R.string.ui_voice_err_old_key)
    ErrorKind.INSTALL_FAILED ->
        if (error.detail.isNullOrBlank()) stringResource(R.string.ui_upd_err_install) else stringResource(R.string.ui_upd_err_install_detail, error.detail!!)
    // the offline edition only: a file was not among those picked (the standard edition never has this error)
    ErrorKind.NOT_IMPORTED -> if (Edition.OFFLINE) stringResource(OfflineWords.notImported, error.detail ?: "?") else stringResource(R.string.ui_upd_err_storage)
}
