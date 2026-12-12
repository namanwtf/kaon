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
import io.github.namanwtf.kaon.ime.TranslateBar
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
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.state.LanguageModelState
import io.github.namanwtf.kaon.ui.state.TranslationHost
import io.github.namanwtf.kaon.ui.state.TranslationLanguage

/**
 * Settings, Translation (docs/TRANSLATE.md): the languages that can be downloaded (each with English, both ways), what each
 * costs, and Delete for those on the phone; and the *Translate button* switch. Nothing goes online by itself: only Download,
 * after a prompt with the size, does.
 */
@Composable
fun TranslationScreen(model: PrefsModel, host: TranslationHost, onBack: () -> Unit) {
    DisposableEffect(host) {
        host.refresh()
        onDispose {}
    }
    var confirmDownload by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    val calm = colors.surfaceContainer to colors.onSurface
    val primary = colors.secondaryContainer to colors.onSecondaryContainer
    val good = colors.tertiaryContainer to colors.onTertiaryContainer
    val bad = colors.errorContainer to colors.onErrorContainer
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }

    SettingsScaffold(title = stringResource(R.string.ui_translate_title), onBack = onBack) {
        BodyNote(stringResource(R.string.ui_translate_intro))
        if (!host.supported) {
            Callout(text = stringResource(R.string.ui_translate_unsupported), glyph = Glyph.INFO, container = bad.first, content = bad.second)
        }

        SectionTitle(stringResource(R.string.ui_translate_section_keyboard))
        PrefSwitchRow(model, R.string.ui_translate_button, KaonPrefs::translateButton, summary = R.string.ui_translate_button_summary)

        val languagesTitle = stringResource(R.string.ui_translate_section_languages)
        SectionTitle(languagesTitle, Modifier.settingAnchor(languagesTitle))
        val busy = host.busy
        for (lang in host.languages) {
            val name = TranslateBar.nameOf(lang.code)
            when (val s = lang.state) {
                LanguageModelState.Missing ->
                    AddonCard(stringResource(R.string.ui_translate_language_missing, name, mb(lang.downloadBytes), mb(lang.diskBytes)), Glyph.GLOBE, calm, Modifier) {
                        if (host.supported && !busy) KaonTonalButton(stringResource(R.string.ui_translate_download), { confirmDownload = lang.code })
                    }
                is LanguageModelState.Downloading ->
                    AddonCard(stringResource(R.string.ui_translate_language_downloading, name, s.percent), Glyph.UPDATE, primary, live, below = {
                        LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    }) { KaonTonalButton(stringResource(R.string.ui_translate_cancel), host::cancel) }
                is LanguageModelState.Ready ->
                    AddonCard(stringResource(R.string.ui_translate_language_ready, name, mb(s.bytes)), Glyph.CHECK, good, Modifier) {
                        KaonTonalButton(stringResource(R.string.ui_translate_delete), { confirmDelete = lang.code })
                    }
                // the release is not published yet: said calmly, as a fact, not as a fault; checked again only on a tap
                LanguageModelState.NotPublished ->
                    AddonCard(stringResource(R.string.ui_translate_not_published, name), Glyph.INFO, calm, live) {
                        if (!busy) KaonTonalButton(stringResource(R.string.ui_translate_check_again), { host.download(lang.code) })
                        KaonTextButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(lang.code) })
                    }
                is LanguageModelState.Failed ->
                    AddonCard(stringResource(R.string.ui_translate_failed, name, errorText(s.error)), Glyph.INFO, bad, live) {
                        if (!busy) KaonButton(stringResource(R.string.ui_upd_try_again), { host.download(lang.code) })
                        KaonTonalButton(stringResource(R.string.ui_upd_dismiss), { host.dismiss(lang.code) })
                    }
            }
        }
        BodyNote(stringResource(R.string.ui_translate_models_note))
    }

    confirmDownload?.let { code ->
        val lang = host.languages.firstOrNull { it.code == code }
        if (lang == null) {
            confirmDownload = null
        } else {
            AlertDialog(
                onDismissRequest = { confirmDownload = null },
                title = { Text(stringResource(R.string.ui_translate_confirm_title, TranslateBar.nameOf(code))) },
                text = { Text(stringResource(R.string.ui_translate_confirm_body, mb(lang.downloadBytes), mb(lang.diskBytes))) },
                confirmButton = {
                    KaonTextButton(stringResource(R.string.ui_translate_confirm_yes), {
                        confirmDownload = null
                        host.download(code)
                    })
                },
                dismissButton = { KaonTextButton(stringResource(R.string.ui_translate_cancel), { confirmDownload = null }) },
            )
        }
    }
    confirmDelete?.let { code ->
        val lang: TranslationLanguage? = host.languages.firstOrNull { it.code == code }
        val bytes = (lang?.state as? LanguageModelState.Ready)?.bytes ?: lang?.diskBytes ?: 0
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.ui_translate_delete_title, TranslateBar.nameOf(code))) },
            text = { Text(stringResource(R.string.ui_translate_delete_body, mb(bytes))) },
            confirmButton = {
                KaonTextButton(stringResource(R.string.ui_translate_delete_yes), {
                    confirmDelete = null
                    host.remove(code)
                })
            },
            dismissButton = { KaonTextButton(stringResource(R.string.ui_translate_cancel), { confirmDelete = null }) },
        )
    }
}

/** Megabytes, rounded up (a language is never shown as smaller than it is). */
internal fun mb(bytes: Long): Int = ((bytes + 1_048_575) / 1_048_576).toInt()
