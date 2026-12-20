package io.github.namanwtf.kaon.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.swipe.SwipeExportProvider
import io.github.namanwtf.kaon.ime.swipe.SwipeRecordStore
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SwitchRow
import io.github.namanwtf.kaon.ui.state.LocalLoadContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Record my swipes to improve swipe typing". Turning it on first marks this install ([SwipeRecordStore.allowRecording]), then
 * stores the setting; a setting that is on without the mark (it came with a device transfer, a restore or cleared data) is shown
 * and kept off ([SwipeRecordStore.recordingOn]).
 */
@Composable
internal fun SwipeRecordSwitch(model: PrefsModel, enabled: Boolean) {
    val context = LocalContext.current
    val app = context.applicationContext ?: context
    val load = LocalLoadContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        if (model.prefs.swipeRecord && withContext(load) { runCatching { !SwipeRecordStore.get(app).recordingAllowed() }.getOrDefault(true) }) {
            model.prefs.swipeRecord = false
        }
    }
    SwitchRow(
        title = stringResource(R.string.ui_swipe_record),
        checked = model.read { swipeRecord },
        onCheckedChange = { on ->
            if (!on) {
                model.prefs.swipeRecord = false
            } else {
                scope.launch {
                    if (withContext(load) { runCatching { SwipeRecordStore.get(app).allowRecording() }.getOrDefault(false) }) model.prefs.swipeRecord = true
                }
            }
        },
        summary = stringResource(R.string.ui_swipe_record_summary),
        enabled = enabled,
    )
}

/**
 * Under "Record my swipes to improve swipe typing": how many swipes are kept, Share (one file, through the share sheet, only on
 * the user's tap) and Delete (after a confirmation). Shown whatever the setting, so swipes kept earlier can still be deleted.
 * The files are read and written off the main thread. A file made for a share has a new random name each time, replaces the
 * one before, and is deleted the next time this screen is opened once it is [SwipeRecordStore.EXPORT_KEEP_MS] old, on the next
 * share, or with the swipes: not on a timer while the screen is open, so an app that reads it later (a draft) still can.
 */
@Composable
internal fun SwipeRecordRows() {
    val context = LocalContext.current
    val app = context.applicationContext ?: context
    val load = LocalLoadContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    // a file made for an earlier share is deleted once it is old enough for the app it went to to have read it
    LaunchedEffect(Unit) { withContext(load) { runCatching { SwipeRecordStore.deleteExports(app, olderThanMs = SwipeRecordStore.EXPORT_KEEP_MS) } } }
    val summary by produceState<SwipeRecordStore.Summary?>(null, version) {
        value = withContext(load) { runCatching { SwipeRecordStore.get(app).summary() }.getOrNull() }
    }
    val count = summary?.swipes ?: 0
    RowDivider()
    ActionRow(
        title = stringResource(R.string.ui_swipe_record_share),
        summary = if (count > 0) {
            pluralStringResource(R.plurals.ui_swipe_record_count_some, count, count, Formatter.formatShortFileSize(context, summary?.bytes ?: 0L)) +
                "\n" + stringResource(R.string.ui_swipe_record_share_summary)
        } else {
            stringResource(R.string.ui_swipe_record_count_none)
        },
        onClick = {
            scope.launch {
                val file = withContext(load) {
                    runCatching {
                        val out = SwipeRecordStore.newExportFile(app)
                        if (SwipeRecordStore.get(app).exportTo(out) > 0) out else null
                    }.getOrNull()
                }
                if (file != null) share(context, file)
                version++
            }
        },
        enabled = count > 0,
    )
    RowDivider()
    ActionRow(
        title = stringResource(R.string.ui_swipe_record_delete),
        summary = null,
        onClick = { confirmDelete = true },
        enabled = count > 0,
        destructive = true,
    )
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.ui_swipe_record_delete_confirm_title)) },
            text = { Text(stringResource(R.string.ui_swipe_record_delete_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        withContext(load) { runCatching { SwipeRecordStore.get(app).clear(app) } }
                        version++
                    }
                }) { Text(stringResource(R.string.ui_swipe_record_delete_confirm_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
}

/** Offers [file] to the app the user picks, with read access for that one share. */
private fun share(context: Context, file: java.io.File) {
    val uri = runCatching { FileProvider.getUriForFile(context, context.packageName + SwipeExportProvider.SUFFIX, file) }.getOrNull() ?: return
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/json")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, SwipeRecordStore.EXPORT_NAME)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val chooser = Intent.createChooser(send, context.getString(R.string.ui_swipe_record_share_title))
    if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        // nothing can take a file: nothing to do
    }
}
