package io.github.namanwtf.kaon.ui.screens

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.Callout
import io.github.namanwtf.kaon.ui.components.Glyph
import io.github.namanwtf.kaon.ui.components.GlyphIcon
import io.github.namanwtf.kaon.ui.components.KaonButton
import io.github.namanwtf.kaon.ui.components.KaonTonalButton
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.state.Credits
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.DictionaryNotice
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun VoiceScreen(
    model: PrefsModel,
    state: VoiceAddonState,
    canInstall: Boolean,
    canOpenSetup: Boolean,
    onInstall: () -> Unit,
    onOpenSetup: () -> Unit,
    onBack: () -> Unit,
) {
    // Everything about the add-on's behaviour is only claimed once something reports that the add-on exists: it is
    // installed, or there is somewhere to download it from. Until then the screen just says it is not available.
    val available = state != VoiceAddonState.NOT_INSTALLED || canInstall
    SettingsScaffold(stringResource(R.string.ui_voice_title), onBack) {
        BodyNote(stringResource(if (available) R.string.ui_voice_intro else R.string.ui_voice_intro_unavailable))
        val (message, glyph) = when {
            !available -> R.string.ui_voice_unavailable to Glyph.INFO
            state == VoiceAddonState.NOT_INSTALLED -> R.string.ui_voice_not_installed to Glyph.MIC
            state == VoiceAddonState.NEEDS_SETUP -> R.string.ui_voice_needs_setup to Glyph.MIC
            state == VoiceAddonState.UNTRUSTED -> R.string.ui_voice_untrusted to Glyph.INFO
            else -> R.string.ui_voice_ready to Glyph.CHECK
        }
        val ready = state == VoiceAddonState.READY
        Callout(
            text = stringResource(message),
            glyph = glyph,
            container = when {
                ready -> MaterialTheme.colorScheme.tertiaryContainer
                !available -> MaterialTheme.colorScheme.surfaceContainer
                else -> MaterialTheme.colorScheme.secondaryContainer
            },
            content = when {
                ready -> MaterialTheme.colorScheme.onTertiaryContainer
                !available -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSecondaryContainer
            },
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            action = {
                when (state) {
                    VoiceAddonState.NOT_INSTALLED, VoiceAddonState.UNTRUSTED ->
                        if (canInstall) KaonButton(stringResource(R.string.ui_voice_install), onInstall)
                    VoiceAddonState.NEEDS_SETUP ->
                        if (canOpenSetup) KaonButton(stringResource(R.string.ui_voice_open_setup), onOpenSetup)
                    VoiceAddonState.READY -> Unit
                }
            },
        )
        if (available) {
            SectionTitle(stringResource(R.string.ui_voice_section_dictation))
            SettingsGroup {
                PrefSwitchRow(model, R.string.ui_voice_key, KaonPrefs::voiceKey, summary = R.string.ui_voice_key_summary)
                RowDivider()
                PrefSwitchRow(model, R.string.ui_voice_live, KaonPrefs::voiceLiveText, summary = R.string.ui_voice_live_summary)
                RowDivider()
                PrefSwitchRow(model, R.string.ui_voice_auto_language, KaonPrefs::voiceAutoLanguage, summary = R.string.ui_voice_auto_language_summary)
            }
            SectionTitle(stringResource(R.string.ui_voice_how_title))
            BodyNote(stringResource(R.string.ui_voice_how_body))
            SectionTitle(stringResource(R.string.ui_voice_privacy_title))
            SettingsGroup {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    GlyphIcon(Glyph.SHIELD, MaterialTheme.colorScheme.primary, size = 28.dp)
                    Text(
                        stringResource(R.string.ui_voice_privacy_body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
fun PrivacyScreen(model: PrefsModel, actions: LearnedDataActions, onOpenLearnedWords: (() -> Unit)? = null, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<PrivacyMessage?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var count by remember { mutableStateOf<Int?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current

    fun describe(result: DataActionResult, @StringRes done: Int): PrivacyMessage = when (result) {
        is DataActionResult.Done -> PrivacyMessage(done, result.detail)
        DataActionResult.NotAvailable -> PrivacyMessage(R.string.ui_priv_not_available)
        // the reason is for logs and tests; the user gets one plain sentence, never a raw exception message
        DataActionResult.Failed -> PrivacyMessage(R.string.ui_priv_failed_generic)
    }

    fun refreshCount() {
        scope.launch { count = withContext(Dispatchers.IO) { runCatching { actions.learnedWordCount() }.getOrNull() } }
    }
    androidx.compose.runtime.LaunchedEffect(actions) { refreshCount() }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri) ?: return@runCatching DataActionResult.Failed
                    out.use { actions.export(it) }
                }.getOrElse { DataActionResult.Failed }
            }.let { describe(it, R.string.ui_priv_done_export) }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching {
                    val input = context.contentResolver.openInputStream(uri) ?: return@runCatching DataActionResult.Failed
                    input.use { actions.import(it) }
                }.getOrElse { DataActionResult.Failed }
            }.let { describe(it, R.string.ui_priv_done_import) }
            refreshCount()
        }
    }

    SettingsScaffold(stringResource(R.string.ui_privacy_title), onBack) {
        Callout(
            text = stringResource(R.string.ui_priv_headline),
            glyph = Glyph.SHIELD,
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        SettingsGroup {
            PrivacyPoint(R.string.ui_priv_point_network)
            RowDivider()
            PrivacyPoint(R.string.ui_priv_point_learning)
            RowDivider()
            PrivacyPoint(R.string.ui_priv_point_incognito)
            RowDivider()
            PrivacyPoint(R.string.ui_priv_point_none)
        }
        SettingsGroup {
            PrefSwitchRow(model, R.string.ui_priv_incognito, KaonPrefs::incognitoForce, summary = R.string.ui_priv_incognito_summary)
        }

        SectionTitle(stringResource(R.string.ui_priv_section_learned))
        BodyNote(
            stringResource(if (actions.isAvailable) R.string.ui_priv_learned_intro else R.string.ui_priv_learned_intro_unavailable),
        )
        count?.let { BodyNote(stringResource(R.string.ui_priv_learned_count, it)) }
        SettingsGroup {
            if (onOpenLearnedWords != null && actions.isAvailable) {
                ActionRow(
                    title = stringResource(R.string.ui_learned_open),
                    summary = stringResource(R.string.ui_learned_open_summary),
                    onClick = onOpenLearnedWords,
                )
                RowDivider()
            }
            ActionRow(
                title = stringResource(R.string.ui_priv_clear),
                summary = stringResource(R.string.ui_priv_clear_summary),
                onClick = { if (actions.isAvailable) confirmClear = true else message = PrivacyMessage(R.string.ui_priv_not_available) },
                destructive = true,
            )
            RowDivider()
            ActionRow(
                title = stringResource(R.string.ui_priv_export),
                summary = stringResource(R.string.ui_priv_export_summary),
                onClick = { if (actions.isAvailable) exportLauncher.launch("kaon-learned-words.txt") else message = PrivacyMessage(R.string.ui_priv_not_available) },
            )
            RowDivider()
            ActionRow(
                title = stringResource(R.string.ui_priv_import),
                summary = stringResource(R.string.ui_priv_import_summary),
                onClick = { if (actions.isAvailable) importLauncher.launch(arrayOf("*/*")) else message = PrivacyMessage(R.string.ui_priv_not_available) },
            )
        }
        AnimatedVisibility(message != null) {
            val m = message
            Callout(
                text = if (m == null) "" else m.text(),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                content = MaterialTheme.colorScheme.onSurface,
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.ui_priv_clear_confirm_title)) },
            text = { Text(stringResource(R.string.ui_priv_clear_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        message = describe(
                            withContext(Dispatchers.IO) { runCatching { actions.clear() }.getOrElse { DataActionResult.Failed } },
                            R.string.ui_priv_done_clear,
                        )
                        refreshCount()
                    }
                }) { Text(stringResource(R.string.ui_priv_clear_confirm_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
}

/** The outcome line under the buttons: a string resource and an optional detail (resolved while composing). */
private data class PrivacyMessage(@StringRes val res: Int, val detail: String? = null) {
    @Composable
    fun text(): String = when {
        detail != null -> stringResource(res) + " " + detail
        else -> stringResource(res)
    }
}

@Composable
private fun PrivacyPoint(@StringRes text: Int) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        GlyphIcon(Glyph.CHECK, MaterialTheme.colorScheme.tertiary)
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun AboutScreen(
    versionName: String,
    onOpenLicences: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    SettingsScaffold(stringResource(R.string.ui_about_title), onBack) {
        Callout(
            text = stringResource(R.string.ui_about_version, versionName),
            glyph = Glyph.INFO,
            container = MaterialTheme.colorScheme.surfaceContainer,
            content = MaterialTheme.colorScheme.onSurface,
        )
        BodyNote(stringResource(R.string.ui_about_licence))
        SettingsGroup {
            ActionRow(
                stringResource(R.string.ui_about_source),
                stringResource(R.string.ui_about_source_summary),
                onClick = { onOpenUrl(Credits.SOURCE_URL) },
            )
            RowDivider()
            ActionRow(
                stringResource(R.string.ui_about_licence_text),
                Credits.APP_LICENCE,
                onClick = { onOpenUrl(Credits.APP_LICENCE_URL) },
            )
            RowDivider()
            ActionRow(
                stringResource(R.string.ui_about_oss),
                stringResource(R.string.ui_about_oss_summary),
                onClick = onOpenLicences,
            )
        }
        SectionTitle(stringResource(R.string.ui_about_credits))
        SettingsGroup {
            Credits.all.forEachIndexed { i, credit ->
                if (i > 0) RowDivider()
                ActionRow(credit.name, "${credit.licence}: ${credit.usedFor}", onClick = { onOpenUrl(credit.url) })
            }
        }
        SettingsGroup {
            ActionRow(
                stringResource(R.string.ui_about_reset),
                stringResource(R.string.ui_about_reset_summary),
                onClick = { confirmReset = true },
                destructive = true,
            )
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.ui_about_reset_confirm_title)) },
            text = { Text(stringResource(R.string.ui_about_reset_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    onReset()
                }) { Text(stringResource(R.string.ui_about_reset_confirm_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
}

@Composable
fun LicencesScreen(onOpenUrl: (String) -> Unit, onBack: () -> Unit) {
    SettingsScaffold(stringResource(R.string.ui_licences_title), onBack) {
        BodyNote(stringResource(R.string.ui_licences_intro))
        Credits.all.forEach { credit ->
            SettingsGroup {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.ui_open_link)) { onOpenUrl(credit.url) }
                        .heightIn(min = 72.dp)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(credit.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        stringResource(R.string.ui_licence_line, credit.licence),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(credit.usedFor, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(credit.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // the word lists need their own attribution (CC BY-SA 4.0 and others): shown in full, as shipped with the dictionaries
        SectionTitle(stringResource(R.string.ui_dict_notice_title))
        BodyNote(stringResource(R.string.ui_dict_notice_intro))
        val context = androidx.compose.ui.platform.LocalContext.current
        val notice = remember { DictionaryNotice.load(context) }
        SettingsGroup {
            Text(
                notice,
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        KaonTonalButton(stringResource(R.string.ui_about_licence_text), { onOpenUrl(Credits.APP_LICENCE_URL) })
    }
}
