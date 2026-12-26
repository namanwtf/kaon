package io.github.namanwtf.kaon.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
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
    val bad = MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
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
        val s = host.state
        val text = when (s) {
            WritingHelpState.Missing -> stringResource(R.string.ui_writing_missing, mbText(host.downloadBytes), mbText(host.diskBytes))
            is WritingHelpState.Downloading -> downloadingText(stringResource(R.string.ui_writing_title), s.file, s.done, s.total)
            is WritingHelpState.Ready -> stringResource(R.string.ui_writing_stored, mbText(s.bytes))
            WritingHelpState.NotPublished -> stringResource(R.string.ui_writing_not_published)
            is WritingHelpState.Failed -> stringResource(R.string.ui_writing_failed, errorText(s.error))
        }
        PackStateCard(s, text, Glyph.PEN, host.supported, { confirmDownload = true }, get, host::cancel, { confirmDelete = true }, host::dismiss)
        BodyNote(stringResource(R.string.ui_writing_note))
    }

    if (confirmDownload) {
        ConfirmDialog(
            stringResource(R.string.ui_writing_confirm_title), writingConfirmText(host) + whereToGet(host.releaseFiles),
            stringResource(R.string.ui_writing_confirm_yes), get,
        ) { confirmDownload = false }
    }
    if (confirmDelete) {
        val bytes = (host.state as? WritingHelpState.Ready)?.bytes ?: host.diskBytes
        ConfirmDialog(
            stringResource(R.string.ui_writing_delete_title), stringResource(R.string.ui_writing_delete_body, mbText(bytes)),
            stringResource(R.string.ui_writing_delete_yes), host::remove,
        ) { confirmDelete = false }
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
