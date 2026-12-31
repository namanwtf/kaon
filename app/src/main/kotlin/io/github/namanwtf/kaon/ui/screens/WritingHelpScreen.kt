package io.github.namanwtf.kaon.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import io.github.namanwtf.kaon.ui.components.KaonTextButton
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.WritingHelpHost
import io.github.namanwtf.kaon.ui.state.WritingHelpState

/**
 * Settings, Writing help (docs/WRITING_HELP.md): the download (the model and this phone's engine, with their sizes: the small
 * model, or the larger one with Larger model), Delete once it is on the phone, and the *Writing help button* switch. Nothing
 * goes online by itself: only Download, after a prompt that names both files, their size and where they come from, does.
 */
@Composable
fun WritingHelpScreen(
    model: PrefsModel,
    host: WritingHelpHost,
    /** The keyboard's writing panel asked for the download: its confirmation opens at once (when there is one to make). */
    offerDownload: Boolean = false,
    onOfferShown: () -> Unit = {},
    onBack: () -> Unit,
) {
    DisposableEffect(host) {
        host.refresh()
        onDispose {}
    }
    var confirmDownload by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(offerDownload) {
        if (offerDownload) {
            if (host.supported && host.state == WritingHelpState.Missing) {
                host.select(false)
                confirmDownload = true
            }
            onOfferShown()
        }
    }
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
        // the panel's extras (off: the panel and toolbar as they first came); only with the button above on
        val withButton = model.read { writingHelpButton }
        PrefSwitchRow(model, R.string.ui_writing_before_download, KaonPrefs::writingButtonBeforeDownload, summary = R.string.ui_writing_before_download_summary, enabled = withButton)
        PrefSwitchRow(model, R.string.ui_writing_show_changes, KaonPrefs::writingShowChanges, summary = R.string.ui_writing_show_changes_summary, enabled = withButton)
        PrefSwitchRow(model, R.string.ui_writing_try_again, KaonPrefs::writingTryAgain, summary = R.string.ui_writing_try_again_summary, enabled = withButton)
        PrefSwitchRow(model, R.string.ui_writing_check_suggestions, KaonPrefs::writingCheckSuggestions, summary = R.string.ui_writing_check_suggestions_summary, enabled = withButton)
        PrefSwitchRow(model, R.string.ui_writing_selection_first, KaonPrefs::writingSelectionFirst, summary = R.string.ui_writing_selection_first_summary, enabled = withButton)

        val downloadTitle = stringResource(R.string.ui_writing_section_download)
        SectionTitle(downloadTitle, Modifier.settingAnchor(downloadTitle))
        val s = host.state
        val text = when (s) {
            WritingHelpState.Missing -> stringResource(R.string.ui_writing_missing, mbText(host.downloadBytes), mbText(host.diskBytes))
            is WritingHelpState.Downloading -> downloadingText(stringResource(R.string.ui_writing_title), s.file, s.done, s.total)
            is WritingHelpState.Ready -> stringResource(if (host.usingLarger) R.string.ui_writing_stored_larger else R.string.ui_writing_stored, mbText(s.bytes))
            WritingHelpState.NotPublished -> stringResource(R.string.ui_writing_not_published)
            is WritingHelpState.Failed -> stringResource(R.string.ui_writing_failed, errorText(s.error))
        }
        PackStateCard(
            s, text, Glyph.PEN, host.supported,
            {
                host.select(false)
                confirmDownload = true
            },
            get, host::cancel, { confirmDelete = true }, host::dismiss,
        ) {
            // the larger model, or on the phone the other model in its place (downloaded on the confirmation; the one on the
            // phone stays until it has arrived)
            if (host.largerBytes > 0 && host.supported) {
                val toLarger = s !is WritingHelpState.Ready || !host.usingLarger
                KaonTextButton(stringResource(if (toLarger) R.string.ui_writing_larger else R.string.ui_writing_smaller), {
                    host.select(toLarger)
                    confirmDownload = true
                })
            }
        }
        if (host.largerBytes > 0) BodyNote(stringResource(R.string.ui_writing_models, mbText(host.largerBytes + host.engineBytes)))
        BodyNote(stringResource(R.string.ui_writing_note))
    }

    if (confirmDownload) {
        ConfirmDialog(
            stringResource(R.string.ui_writing_confirm_title), writingConfirmText(host) + whereToGet(host.releaseFiles),
            stringResource(R.string.ui_writing_confirm_yes), get,
            // back to the model on the phone (or the first one)
            onCancel = { host.select(host.usingLarger) },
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
    val small = host.largerBytes > 0 && !host.larger
    if (host.modelMissing) parts += stringResource(if (small) R.string.ui_writing_part_model_small else R.string.ui_writing_part_model, mbText(host.modelBytes))
    if (host.engineMissing) parts += stringResource(R.string.ui_writing_part_engine, host.abi, mbText(host.engineBytes))
    val end = listOfNotNull(
        stringResource(R.string.ui_writing_confirm_total, mbText(host.downloadBytes), mbText(host.diskBytes)),
        stringResource(R.string.ui_writing_confirm_switch).takeIf { host.state is WritingHelpState.Ready },
    )
    return (parts.map { "• $it" } + end).joinToString("\n")
}
