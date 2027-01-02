package io.github.namanwtf.kaon.ui.screens

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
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
import io.github.namanwtf.kaon.ui.components.Reveal
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SegmentedChoice
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.Credits
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.DictionaryNotice
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.BuiltInVoice
import io.github.namanwtf.kaon.ui.state.NoUpdates
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.ui.state.UpdatesHost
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
    /** Downloads and installs the add-on inside the app (see [VoiceAddonCards]); [onInstall] is only the fallback, the download page in the browser. */
    addonInstall: UpdatesHost = NoUpdates,
    /** Voice typing built into the keyboard (the app passes it); null: the add-on screen exactly as in 0.1.6. */
    builtIn: BuiltInVoice? = null,
) {
    if (builtIn != null) {
        BuiltInVoiceScreen(model, state, builtIn, canInstall, canOpenSetup, onInstall, onOpenSetup, onBack, addonInstall)
        return
    }
    // Everything about the add-on's behaviour is only claimed once something reports that the add-on exists: it is
    // installed, or there is somewhere to download it from. Until then the screen just says it is not available.
    val available = state != VoiceAddonState.NOT_INSTALLED || canInstall
    SettingsScaffold(stringResource(R.string.ui_voice_title), onBack) {
        BodyNote(stringResource(if (available) R.string.ui_voice_intro else R.string.ui_voice_intro_unavailable))
        VoiceAddonCards(state, available, canOpenSetup, canOpenPage = canInstall, install = addonInstall, onOpenSetup = onOpenSetup, onOpenPage = onInstall)
        if (available) VoiceSettingsSections(model, R.string.ui_voice_privacy_title, R.string.ui_voice_privacy_body)
    }
}

/** The dictation switches, "how it works" and the privacy note: the same on both voice screens (the note's words differ). */
@Composable
private fun ColumnScope.VoiceSettingsSections(model: PrefsModel, @StringRes privacyTitle: Int, @StringRes privacyBody: Int) {
    SectionTitle(stringResource(R.string.ui_voice_section_dictation))
    SettingsGroup {
        PrefSwitchRow(model, R.string.ui_voice_key, KaonPrefs::voiceKey, summary = R.string.ui_voice_key_summary)
        RowDivider()
        PrefSwitchRow(model, R.string.ui_voice_strip_mic, KaonPrefs::stripMic, summary = R.string.ui_voice_strip_mic_summary)
        RowDivider()
        PrefSwitchRow(model, R.string.ui_voice_live, KaonPrefs::voiceLiveText, summary = R.string.ui_voice_live_summary)
        RowDivider()
        // after 0.1.36: the words in the field instead of on the strip (off is 0.1.36); only with the switch above on
        PrefSwitchRow(model, R.string.ui_voice_live_in_text, KaonPrefs::voiceLiveInText, summary = R.string.ui_voice_live_in_text_summary, enabled = model.read { voiceLiveText })
        RowDivider()
        PrefSwitchRow(model, R.string.ui_voice_quiet_speech, KaonPrefs::voiceQuietSpeech, summary = R.string.ui_voice_quiet_speech_summary)
        RowDivider()
        PrefSwitchRow(model, R.string.ui_voice_auto_language, KaonPrefs::voiceAutoLanguage, summary = R.string.ui_voice_auto_language_summary)
        // after 0.1.32: while dictating (each off is 0.1.32)
        RowDivider()
        PrefSwitchRow(model, R.string.ui_voice_stop_button, KaonPrefs::voiceStopButton, summary = R.string.ui_voice_stop_button_summary)
        RowDivider()
        PrefSwitchRow(model, R.string.ui_voice_keep_screen_on, KaonPrefs::voiceKeepScreenOn, summary = R.string.ui_voice_keep_screen_on_summary)
        RowDivider()
        PrefSwitchRow(model, R.string.ui_voice_keep_interrupted, KaonPrefs::voiceKeepInterrupted, summary = R.string.ui_voice_keep_interrupted_summary)
    }
    // after 0.1.13: the script of Hindi dictated on the Hinglish layout (Devanagari gives 0.1.13 back)
    SettingsGroup {
        val scriptTitle = stringResource(R.string.ui_voice_hindi_script)
        Column(
            Modifier.settingAnchor(scriptTitle).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(scriptTitle, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.ui_voice_hindi_script_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SegmentedChoice(
                options = listOf(
                    true to stringResource(R.string.ui_voice_script_latin),
                    false to stringResource(R.string.ui_voice_script_devanagari),
                ),
                selected = model.read { voiceHindiLatin },
                onSelect = { model.prefs.voiceHindiLatin = it },
            )
        }
    }
    SectionTitle(stringResource(R.string.ui_voice_how_title))
    BodyNote(stringResource(R.string.ui_voice_how_body))
    SectionTitle(stringResource(privacyTitle))
    SettingsGroup {
        Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            GlyphIcon(Glyph.SHIELD, MaterialTheme.colorScheme.primary, size = 28.dp)
            Text(
                stringResource(privacyBody),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * Settings, Voice typing with voice typing built in: "Voice typing for your languages" first (one card: what is on the phone
 * and the one download Kaon recommends; "stopped working" with Try again after a crash), the microphone permission, "More voice
 * options" folded away (the speech model, each voice pack, the more accurate voice, the Use voice packs switch), and below them the Kaon Voice add-on, only for people who have
 * it: while the model is not downloaded the mic key can use it if they choose so ("Use Kaon Voice for now", also offered by
 * the setup screen); once the model is there, a note says it can be uninstalled. The add-on is no longer offered for download
 * to people who do not have it.
 */
@Composable
private fun BuiltInVoiceScreen(
    model: PrefsModel,
    state: VoiceAddonState,
    builtIn: BuiltInVoice,
    canInstall: Boolean,
    canOpenSetup: Boolean,
    onInstall: () -> Unit,
    onOpenSetup: () -> Unit,
    onBack: () -> Unit,
    addonInstall: UpdatesHost,
) {
    val speech = builtIn.speech.state
    val modelReady = speech is SpeechModelState.Ready
    SettingsScaffold(stringResource(R.string.ui_voice_title), onBack) {
        BodyNote(stringResource(R.string.ui_voice_intro_builtin))
        // one card for the user's languages (Kaon picks each download), the microphone, then every other choice folded away
        VoiceEngineCard(builtIn)
        VoiceLanguagesCard(model, builtIn)
        VoiceMicCard(builtIn)
        MoreVoiceOptions(model, builtIn)
        if (state != VoiceAddonState.NOT_INSTALLED) {
            SectionTitle(stringResource(R.string.ui_voice_addon_section))
            if (modelReady) {
                AddonCard(stringResource(R.string.ui_voice_addon_not_needed), Glyph.INFO, MaterialTheme.colorScheme.surfaceContainer to MaterialTheme.colorScheme.onSurface, Modifier) {
                    KaonTonalButton(stringResource(R.string.ui_voice_addon_uninstall), builtIn.onUninstallAddon)
                }
            } else {
                BodyNote(stringResource(R.string.ui_voice_addon_fallback))
                // the user's choice (also offered by the setup screen): the mic key uses the add-on until the model is downloaded
                SettingsGroup {
                    PrefSwitchRow(model, R.string.ui_voice_use_addon, KaonPrefs::voiceUseAddon, summary = R.string.ui_voice_use_addon_summary)
                }
                VoiceAddonCards(state, true, canOpenSetup, canOpenPage = canInstall, install = addonInstall, onOpenSetup = onOpenSetup, onOpenPage = onInstall)
            }
        }
        VoiceSettingsSections(model, R.string.ui_voice_privacy_builtin_title, R.string.ui_voice_privacy_builtin_body)
    }
}

@Composable
fun PrivacyScreen(model: PrefsModel, actions: LearnedDataActions, onOpenBackground: () -> Unit, onOpenLearnedWords: (() -> Unit)? = null, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<PrivacyMessage?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var confirmPersonal by rememberSaveable { mutableStateOf(false) }
    var count by remember { mutableStateOf<Int?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current

    fun describe(result: DataActionResult, @StringRes done: Int): PrivacyMessage = when (result) {
        is DataActionResult.Done -> PrivacyMessage(done, result.detail, result.notice)
        DataActionResult.NotAvailable -> PrivacyMessage(R.string.ui_priv_not_available)
        // the reason is for logs and tests; the user gets one plain sentence, never a raw exception message
        DataActionResult.Failed -> PrivacyMessage(R.string.ui_priv_failed_generic)
        DataActionResult.Unavailable -> PrivacyMessage(R.string.ui_priv_unavailable_now)
    }

    val load = io.github.namanwtf.kaon.ui.state.LocalLoadContext.current
    fun refreshCount() {
        scope.launch { count = withContext(load) { runCatching { actions.learnedWordCount() }.getOrNull() } }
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
            RowDivider()
            PrefSwitchRow(model, R.string.ui_clipboard_suggest, KaonPrefs::clipboardSuggest, summary = R.string.ui_clipboard_suggest_summary)
            RowDivider()
            // what the keyboard may keep before the first unlock after a restart: only its look and layout (docs/PRIVACY.md)
            PrefSwitchRow(model, R.string.ui_before_unlock, KaonPrefs::workBeforeUnlock, summary = R.string.ui_before_unlock_summary)
            RowDivider()
            // what apps asking Kaon's spell checker may learn about the user's words (docs/SPELLCHECK.md): off by default
            PrefSwitchRow(model, R.string.ui_spell_accept_learned, KaonPrefs::spellAcceptLearned, summary = R.string.ui_spell_accept_learned_summary)
        }
        SettingsGroup {
            // the clipboard history (off by default, docs/PRIVACY.md "Clipboard history"): switched off, it is deleted at once
            val history = model.read { clipboardHistory }
            // on only where it was turned on, in this install: settings carried from another phone do not turn it on here
            LaunchedEffect(Unit) { if (history) io.github.namanwtf.kaon.ime.ClipboardHistoryStore.confirmOn(context, model.prefs) }
            SwitchRow(
                title = stringResource(R.string.ui_clipboard_history),
                checked = history,
                onCheckedChange = { on ->
                    if (on) io.github.namanwtf.kaon.ime.ClipboardHistoryStore.markOn(context) // its mark first, on the history's thread
                    model.prefs.clipboardHistory = on
                    if (!on) io.github.namanwtf.kaon.ime.ClipboardHistoryStore.deleteHistory(context) // queued on the history's thread
                },
                summary = stringResource(R.string.ui_clipboard_history_summary),
            )
            Reveal(history) {
                val keep = model.read { clipboardHistoryKeep }
                val label = stringResource(R.string.ui_clipboard_history_keep)
                Column(Modifier.settingAnchor(label).padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SegmentedChoice(
                        options = listOf(
                            io.github.namanwtf.kaon.ime.ClipHistoryRules.KEEP_15M to stringResource(R.string.ui_clip_keep_15m),
                            io.github.namanwtf.kaon.ime.ClipHistoryRules.KEEP_1H to stringResource(R.string.ui_clip_keep_1h),
                            io.github.namanwtf.kaon.ime.ClipHistoryRules.KEEP_1D to stringResource(R.string.ui_clip_keep_1d),
                        ),
                        selected = keep,
                        onSelect = { model.prefs.clipboardHistoryKeep = it },
                    )
                }
            }
        }
        SettingsGroup {
            PrefSwitchRow(model, R.string.ui_personal_learn, KaonPrefs::learnPersonal, summary = R.string.ui_personal_learn_summary)
            RowDivider()
            // switching learning off keeps what was learned: this is how it goes
            ActionRow(
                title = stringResource(R.string.ui_personal_delete),
                summary = stringResource(R.string.ui_personal_delete_summary),
                onClick = { if (actions.isAvailable) confirmPersonal = true else message = PrivacyMessage(R.string.ui_priv_not_available) },
                destructive = true,
            )
        }
        SettingsGroup {
            ActionRow(
                title = stringResource(R.string.ui_bg_title),
                summary = stringResource(R.string.ui_bg_intro_short),
                onClick = onOpenBackground,
            )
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
        BodyNote(stringResource(R.string.ui_priv_point_stats))
        SettingsBackupSection()
    }

    if (confirmPersonal) {
        AlertDialog(
            onDismissRequest = { confirmPersonal = false },
            title = { Text(stringResource(R.string.ui_personal_delete_title)) },
            text = { Text(stringResource(R.string.ui_personal_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmPersonal = false
                    scope.launch {
                        message = describe(
                            withContext(Dispatchers.IO) { runCatching { actions.clearPersonal() }.getOrElse { DataActionResult.Failed } },
                            R.string.ui_personal_deleted,
                        )
                    }
                }) { Text(stringResource(R.string.ui_personal_delete_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmPersonal = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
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
                        // the recent emoji and the chosen skin tones are part of what Kaon remembers
                        withContext(Dispatchers.IO) { runCatching { EmojiStore.from(context).clear() } }
                        // and so is the language of each app
                        withContext(Dispatchers.IO) { runCatching { io.github.namanwtf.kaon.ime.AppLanguages.from(context).clear() } }
                        // and the swipes kept by "Record my swipes to improve swipe typing"
                        withContext(Dispatchers.IO) { runCatching { io.github.namanwtf.kaon.ime.swipe.SwipeRecordStore.get(context).clear(context) } }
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

/**
 * The outcome line under the buttons: a string resource, an optional detail and an optional notice after it (a string resource,
 * 0 for none), resolved while composing.
 */
private data class PrivacyMessage(@StringRes val res: Int, val detail: String? = null, @StringRes val notice: Int = 0) {
    @Composable
    fun text(): String {
        val main = if (detail != null) stringResource(res) + " " + detail else stringResource(res)
        return if (notice != 0) main + (if (detail != null) ". " else " ") + stringResource(notice) else main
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
        // the translation engine's components ask for their copyright and licence texts: shown in full on a tap (64 KB)
        SectionTitle(stringResource(R.string.ui_translate_notice_title))
        BodyNote(stringResource(R.string.ui_translate_notice_intro))
        var showTranslationNotice by rememberSaveable { mutableStateOf(false) }
        if (showTranslationNotice) {
            val translationNotice = remember { io.github.namanwtf.kaon.ui.state.TranslationNotice.load(context) }
            SettingsGroup {
                Text(
                    translationNotice,
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            KaonTonalButton(stringResource(R.string.ui_translate_notice_show), { showTranslationNotice = true })
        }
        // writing help's engine (a download) asks for its copyright and licence text too: short, shown as it is
        SectionTitle(stringResource(R.string.ui_writing_notice_title))
        val writingNotice = remember { io.github.namanwtf.kaon.ui.state.WritingNotice.load(context) }
        SettingsGroup {
            Text(
                writingNotice,
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // the sticker pack (a download) carries its MIT notice: shown once it is on the phone
        val stickerNotice = remember { io.github.namanwtf.kaon.keyboard.stickers.StickerPack.notice(io.github.namanwtf.kaon.directboot.AppStorage.filesDir(context)) }
        if (stickerNotice != null) {
            SectionTitle(stringResource(R.string.ui_stickers_notice_title))
            SettingsGroup {
                Text(
                    stickerNotice,
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        KaonTonalButton(stringResource(R.string.ui_about_licence_text), { onOpenUrl(Credits.APP_LICENCE_URL) })
    }
}
