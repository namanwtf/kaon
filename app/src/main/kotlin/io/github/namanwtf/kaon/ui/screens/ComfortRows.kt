package io.github.namanwtf.kaon.ui.screens

import android.content.Context
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.AppLanguages
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.LightMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.settings.SettingsBackup
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SegmentedChoice
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SliderRow
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.components.settingAnchor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The rows of the comfort settings, each a single call on its screen (registry: ui/state/registry/ComfortEntries.kt).

/** Appearance > Size: "Letter size", under the key height. */
@Composable
fun LabelSizeRow(model: PrefsModel) {
    val size = model.read { keyLabelSize }
    SliderRow(
        title = stringResource(R.string.ui_ap_label_size),
        summary = stringResource(R.string.ui_ap_label_size_summary),
        valueText = stringResource(R.string.ui_value_percent, size),
        value = size,
        range = KaonPrefs.MIN_LABEL_SIZE..KaonPrefs.MAX_LABEL_SIZE,
        step = 5,
        onValueChange = { model.prefs.keyLabelSize = it },
    )
}

/** Appearance > Feedback: "Lighter keyboard", three choices. */
@Composable
fun LightModeRow(model: PrefsModel) {
    val title = stringResource(R.string.ui_ap_light)
    val mode = model.read { LightMode.fromId(lightMode) }
    val context = LocalContext.current
    // read once when the screen is built: the settings are not a place to watch the battery from
    val saverOn = remember { (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true }
    Column(
        Modifier.settingAnchor(title).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(stringResource(R.string.ui_ap_light_summary), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SegmentedChoice(
            options = listOf(
                LightMode.OFF to stringResource(R.string.ui_light_off),
                LightMode.BATTERY_SAVER to stringResource(R.string.ui_light_battery_saver),
                LightMode.ALWAYS to stringResource(R.string.ui_light_always),
            ),
            selected = mode,
            onSelect = { model.prefs.lightMode = it.id },
        )
        if (mode == LightMode.BATTERY_SAVER && saverOn) {
            Text(stringResource(R.string.ui_light_now_on), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Typing > Emoji: emoji names in the keyboard's language and the kaomoji tab; each row is followed by a divider. */
@Composable
fun EmojiComfortRows(model: PrefsModel) {
    PrefSwitchRow(model, R.string.ui_emoji_local_search, KaonPrefs::emojiLocalSearch, summary = R.string.ui_emoji_local_search_summary)
    RowDivider()
    PrefSwitchRow(model, R.string.ui_kaomoji_tab, KaonPrefs::kaomojiTab, summary = R.string.ui_kaomoji_tab_summary)
    RowDivider()
}

/** Languages: "Remember the language for each app" and the button that forgets them. Turning it off forgets them too. */
@Composable
fun AppLanguageSection(model: PrefsModel) {
    val context = LocalContext.current
    val store = remember { AppLanguages.from(context) }
    var count by remember { mutableIntStateOf(store.count()) }
    var forgotten by remember { mutableStateOf(false) }
    val on = model.read { rememberAppLanguage }
    SettingsGroup {
        SwitchRow(
            title = stringResource(R.string.ui_lang_per_app),
            summary = stringResource(R.string.ui_lang_per_app_summary),
            checked = on,
            onCheckedChange = {
                model.prefs.rememberAppLanguage = it
                if (!it) {
                    AppLanguages.forgetIfOff(context, model.prefs)
                    count = 0
                }
            },
        )
        RowDivider()
        ActionRow(
            title = stringResource(R.string.ui_lang_per_app_forget),
            summary = when {
                forgotten && count == 0 -> stringResource(R.string.ui_lang_per_app_forgotten)
                count == 0 -> stringResource(R.string.ui_lang_per_app_none)
                else -> stringResource(R.string.ui_lang_per_app_count, count)
            },
            onClick = {
                store.clear()
                count = 0
                forgotten = true
            },
            enabled = count > 0,
            destructive = true,
        )
    }
}

/** What the last save or restore did: a string and its numbers, turned into text where it is shown. */
private class BackupMessage(@androidx.annotation.StringRes val text: Int, val args: List<Int> = emptyList())

/** Privacy: "Your settings", save to and restore from a file the user picks. */
@Composable
fun SettingsBackupSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<BackupMessage?>(null) }
    val prefs = remember { context.applicationContext.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE) }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri) ?: return@runCatching null
                    out.use { SettingsBackup.save(prefs, it) }
                }.getOrNull()
            }
            message = if (saved == null) BackupMessage(R.string.ui_backup_failed) else BackupMessage(R.string.ui_backup_saved, listOf(saved))
        }
    }
    // the file picked to restore from, read and checked, until the user says yes
    var pending by remember { mutableStateOf<String?>(null) }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            // read and checked off the main thread; a file too big to be a settings file reads as "" (not settings)
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { SettingsBackup.read(it) ?: "" } }.getOrNull()
                    ?.let { if (SettingsBackup.isSettings(it)) it else "" }
            }
            when {
                text == null -> message = BackupMessage(R.string.ui_backup_failed)
                text.isEmpty() -> message = BackupMessage(R.string.ui_backup_not_settings)
                else -> {
                    message = null
                    pending = text
                }
            }
        }
    }
    fun restore(text: String) = scope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val layouts = LayoutRepository(AssetLayoutSource(context.assets)).languages().map { it.first }.toSet()
                SettingsBackup.restore(text, prefs, layouts)
            }.getOrNull().also { AppLanguages.forgetIfOff(context) }
        }
        message = when (result) {
            null -> BackupMessage(R.string.ui_backup_failed)
            SettingsBackup.Result.NotSettings -> BackupMessage(R.string.ui_backup_not_settings)
            is SettingsBackup.Result.Restored ->
                if (result.skipped == 0) BackupMessage(R.string.ui_backup_restored, listOf(result.applied))
                else BackupMessage(R.string.ui_backup_restored_skipped, listOf(result.applied, result.skipped))
        }
    }

    SectionTitle(stringResource(R.string.ui_backup_section))
    SettingsGroup {
        ActionRow(
            title = stringResource(R.string.ui_backup_save),
            summary = stringResource(R.string.ui_backup_save_summary),
            onClick = { saveLauncher.launch(SettingsBackup.FILE_NAME) },
        )
        RowDivider()
        ActionRow(
            title = stringResource(R.string.ui_backup_restore),
            summary = stringResource(R.string.ui_backup_restore_summary),
            // any type: a file sent by mail or chat often loses "json" on the way
            onClick = { restoreLauncher.launch(arrayOf("*/*")) },
        )
    }
    message?.let { m ->
        BodyNote(stringResource(m.text, *m.args.toTypedArray()), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }

    pending?.let { text ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.ui_backup_restore_confirm_title)) },
            text = { Text(stringResource(R.string.ui_backup_restore_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    restore(text)
                }) { Text(stringResource(R.string.ui_backup_restore_confirm_yes)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
}
