package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.WritingHelpHost
import io.github.namanwtf.kaon.ui.state.WritingHelpState

/**
 * Settings, Writing help (docs/WRITING_HELP.md): the download (the model and this phone's engine, with their sizes), Delete once
 * it is on the phone, and the *Writing help button* switch. Nothing goes online by itself: only Download, after a prompt that
 * names both files, their size and where they come from, does.
 */
@Composable
fun WritingHelpScreen(model: PrefsModel, host: WritingHelpHost, onBack: () -> Unit) {
    DisposableEffect(host) {
        host.refresh()
        onDispose {}
    }
    var confirmDownload by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    // the offline edition: Android's file picker first, then the "download" from the files picked (see rememberFetch)
    val fetch = rememberFetch()
    val get = { fetch(host::download) }

    SettingsScaffold(title = stringResource(R.string.ui_writing_title), onBack = onBack) {
        BodyNote(stringResource(R.string.ui_writing_intro))
        if (!host.supported) {
            Callout(text = stringResource(R.string.ui_writing_unsupported), glyph = Glyph.INFO, container = bad.first, content = bad.second)
        }

        SectionTitle(stringResource(R.string.ui_writing_section_keyboard))
        PrefSwitchRow(model, R.string.ui_writing_button, KaonPrefs::writingHelpButton, summary = R.string.ui_writing_button_summary)

        val downloadTitle = stringResource(R.string.ui_writing_section_download)
        SectionTitle(downloadTitle, Modifier.settingAnchor(downloadTitle))
        when (val s = host.state) {
            WritingHelpState.Missing ->
                AddonCard(stringResource(R.string.ui_writing_missing, mbText(host.downloadBytes), mbText(host.diskBytes)), Glyph.PEN, calm, Modifier) {
                    if (host.supported) KaonTonalButton(stringResource(R.string.ui_writing_download), { confirmDownload = true })
                }
            is WritingHelpState.Downloading ->
                AddonCard(
                    downloadingText(stringResource(R.string.ui_writing_title), s.file, s.done, s.total),
                    Glyph.UPDATE, primary, live,
                    below = { LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth()) },
                ) { KaonTonalButton(stringResource(R.string.ui_writing_cancel), host::cancel) }
            is WritingHelpState.Ready ->
                AddonCard(stringResource(R.string.ui_writing_stored, mbText(s.bytes)), Glyph.CHECK, good, Modifier) {
                    KaonTonalButton(stringResource(R.string.ui_writing_delete), { confirmDelete = true })
                }
            // the release is not published yet: said calmly, as a fact, not as a fault; checked again only on a tap
            WritingHelpState.NotPublished ->
                AddonCard(stringResource(R.string.ui_writing_not_published), Glyph.INFO, calm, live) {
                    KaonTonalButton(fetchLabel(R.string.ui_writing_check_again), get)
                    KaonTextButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
                }
            is WritingHelpState.Failed ->
                AddonCard(stringResource(R.string.ui_writing_failed, errorText(s.error)), Glyph.INFO, bad, live) {
                    KaonButton(fetchLabel(R.string.ui_upd_try_again), get)
                    KaonTonalButton(stringResource(R.string.ui_upd_dismiss), host::dismiss)
                }
        }
        BodyNote(stringResource(R.string.ui_writing_note))
    }

    if (confirmDownload) {
        AlertDialog(
            onDismissRequest = { confirmDownload = false },
            title = { Text(stringResource(R.string.ui_writing_confirm_title)) },
            text = { Text(writingConfirmText(host) + whereToGet(host.releaseFiles)) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_writing_confirm_yes), {
                    confirmDownload = false
                    get()
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_writing_cancel), { confirmDownload = false }) },
        )
    }
    if (confirmDelete) {
        val bytes = (host.state as? WritingHelpState.Ready)?.bytes ?: host.diskBytes
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.ui_writing_delete_title)) },
            text = { Text(stringResource(R.string.ui_writing_delete_body, mbText(bytes))) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_writing_delete_yes), {
                    confirmDelete = false
                    host.remove()
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_writing_cancel), { confirmDelete = false }) },
        )
    }
}

/** The confirmation of the download: each part still missing with its size and source, then the total and where it is kept. */
@Composable
internal fun writingConfirmText(host: WritingHelpHost): String {
    val parts = ArrayList<String>()
    if (host.modelMissing) parts += stringResource(R.string.ui_writing_part_model, mbText(host.modelBytes))
    if (host.engineMissing) parts += stringResource(R.string.ui_writing_part_engine, host.abi, mbText(host.engineBytes))
    return (parts.map { "• $it" } + stringResource(R.string.ui_writing_confirm_total, mbText(host.downloadBytes), mbText(host.diskBytes))).joinToString("\n")
}
